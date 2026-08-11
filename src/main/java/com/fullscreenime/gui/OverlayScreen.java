package com.fullscreenime.gui;

import com.fullscreenime.Internal;
import com.fullscreenime.FullScreenIME;
import ingameime.InputContext;
import ingameime.PreEditRect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static com.fullscreenime.FullScreenIME.LOG;

/**
 * Main overlay screen that renders all input method UI elements.
 * Contains PreEdit (composition string), CandidateList (候选词),
 * and InputMode indicator (中/英).
 */
public class OverlayScreen extends Widget {
    public WidgetPreEdit PreEdit = new WidgetPreEdit();
    public WidgetCandidateList CandidateList = new WidgetCandidateList();
    public WidgetInputMode WInputMode = new WidgetInputMode();

    /**
     * True while no text field is focused; suppresses the 中/英 indicator even
     * though draw() refreshes the mode from the native context every frame.
     */
    private boolean hideModeIndicator = false;

    @Override
    public boolean isActive() {
        InputContext inputCtx = Internal.InputCtx;
        return inputCtx != null && inputCtx.getActivated();
    }

    @Override
    public void layout() {
        // Root overlay doesn't need layout calculation
    }

    @Override
    public void draw() {
        if (!isActive()) return;

        // Find a focused text field and place the preedit/candidate widgets at
        // the caret. Returns true only when an actual text input is focused.
        boolean textFieldFocused = updateCaretFromFocusedField();

        if (textFieldFocused) {
            // Keep the 中/英 indicator in sync with the REAL IME mode. The
            // InputMode callback is not guaranteed to fire (Imm32 + UiLess),
            // so we poll the native context directly every frame.
            try {
                if (Internal.InputCtx != null) {
                    WInputMode.setMode(Internal.InputCtx.getInputMode());
                }
            } catch (Throwable ignored) {}
            // Anchor the OS IME candidate window to the caret every frame. The
            // PreEdit callback is not guaranteed to fire on this system (the
            // log shows Commit callbacks only), so the native PreEditRect would
            // stay stale and the system candidate window would float at the
            // top-left corner of the screen.
            try {
                if (Internal.InputCtx != null) {
                    PreEditRect rect = new PreEditRect();
                    int pw = PreEdit.Width > 0 ? PreEdit.Width : 8;
                    int ph = PreEdit.Height > 0 ? PreEdit.Height : 8;
                    rect.setX(PreEdit.X);
                    rect.setY(PreEdit.Y);
                    rect.setWidth(pw);
                    rect.setHeight(ph);
                    Internal.InputCtx.setPreEditRect(rect);
                }
            } catch (Throwable ignored) {}
        } else {
            // No text field focused: force the indicator off on EVERY frame so
            // it can never linger over a screen that has no text input.
            WInputMode.setActive(false);
            hideModeIndicator = true;
        }

        // NOTE: Do NOT clear PreEdit/CandidateList here based on
        // WInputMode.getMode(). The InputMode callback is not guaranteed to
        // fire in all IME setups (e.g. Imm32 + UiLess), so getMode() can stay
        // at its initial AlphaNumeric value forever. Clearing here would erase
        // the Chinese candidate list every frame, making candidates invisible.
        // Content visibility is fully controlled by the PreEdit/CandidateList
        // callbacks, which pass null when there is nothing to show.

        // Every frame the caret/field position is owned by setCaretPos, which
        // lays out preedit + candidates + mode label with up/down flipping, so
        // nothing here needs to reposition the candidate list.

        GL11.glDisable(GL11.GL_DEPTH_TEST);
        PreEdit.draw();
        CandidateList.draw();
        WInputMode.draw();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    /**
     * @return true while no text field is focused (the 中/英 indicator must not
     *         be shown, regardless of what the InputMode callback does).
     */
    public boolean isOverlayHidden() {
        return hideModeIndicator;
    }

    /**
     * Place the 中/英 mode indicator just below the text field (one line under
     * the pre-edit box), aligned with the composition/candidate UI so it never
     * covers the typed characters. When the field is near the bottom of the
     * screen and there is no room below, it is placed ABOVE the field with a
     * small gap, never overlapping the text inside the field.
     */
    private void positionModeIndicatorNearCaret(int x, int y, int fieldHeight) {
        WInputMode.layout(); // ensure Width/Height reflect the mode text
        int gap = 3;
        int fontH = Minecraft.getMinecraft().fontRenderer.FONT_HEIGHT;
        int belowY = y + fieldHeight + gap + fontH; // one line below the field
        int my = belowY;
        // If the label would run off the bottom, place it above the field.
        ScaledResolution res = new ScaledResolution(
                Minecraft.getMinecraft(),
                Minecraft.getMinecraft().displayWidth,
                Minecraft.getMinecraft().displayHeight);
        int screenH = res.getScaledHeight();
        if (my + WInputMode.Height > screenH) {
            my = y - WInputMode.Height - gap;
            if (my < 0) my = 0;
        }
        WInputMode.setPos(x, my);
        WInputMode.setActive(true);
    }

    /**
     * Scan the current screen's class hierarchy for a focused GuiTextField,
     * then extract its xPosition/yPosition via reflection (tries MCP then SRG names).
     */
    private boolean updateCaretFromFocusedField() {
        GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        if (screen == null) {
            // No GUI open (in-game): hide all IME overlay widgets so the
            // 中/英 indicator does not linger at a stale position.
            setCaretPos(0, 0, 0);
            return false;
        }

        // 0. Vanilla writable book (书与笔 / 记事本): place the IME overlay
        //    below the page text area (left page), which starts at
        //    x = (width-192)/2 + 36, y = 34 and is ~100px tall.
        if (screen.getClass().getName().equals("net.minecraft.client.gui.GuiScreenBook")) {
            int x = (screen.width - 192) / 2 + 36;
            setCaretPos(x, 34, 100);
            return true;
        }

        // 0.5. BiblioCraft clipboard (写字板): handled FIRST because its text
        //      fields (GuiBiblioTextField) are NOT GuiTextField subclasses and
        //      the generic scans below could shadow or miss them.
        if (screen.getClass().getName().equals("jds.bibliocraft.gui.GuiClipboard")) {
            if (tryPositionForBiblio(screen)) return true;
            // Clipboard open but no field focused: anchor to the first task
            // line of the book page so candidates never land at (0,0).
            int x = screen.width / 2 - 52;
            setCaretPos(x, 29, 12);
            return true;
        }

        // 1. Check screen's own GuiTextField fields
        Class<?> clazz = screen.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                if (!GuiTextField.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    GuiTextField tf = (GuiTextField) field.get(screen);
                    if (tf != null && tf.getVisible() && tf.isFocused()) {
                        int x = readIntField(tf, "xPosition", "field_146209_f");
                        int y = readIntField(tf, "yPosition", "field_146210_g");
                        int h = readIntField(tf, "height", "field_146219_i");
                        // Place the IME UI at the actual text caret, not the
                        // field's top-left corner.
                        setCaretPos(x + caretOffsetX(tf), y, h);
                        return true;
                    }
                } catch (Throwable ignored) {}
            }
            clazz = clazz.getSuperclass();
        }

        // 2. Check wrapper-pattern objects (AE MEGuiTextField, etc.)
        //    These wrap a GuiTextField but expose x/y or xPos/yPos directly
        clazz = screen.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                try {
                    field.setAccessible(true);
                    Object wrapper = field.get(screen);
                    if (wrapper == null) continue;
                    if (!isWrapperFocused(wrapper)) continue;
                    int x = 0, y = 0;
                    // Try xPos()/yPos() methods first (AE style)
                    try {
                        x = (Integer) wrapper.getClass().getMethod("xPos").invoke(wrapper);
                        y = (Integer) wrapper.getClass().getMethod("yPos").invoke(wrapper);
                    } catch (Throwable e1) {
                        // Fallback to public x/y fields
                        try { x = wrapper.getClass().getField("x").getInt(wrapper); } catch (Throwable ignored2) {}
                        try { y = wrapper.getClass().getField("y").getInt(wrapper); } catch (Throwable ignored2) {}
                    }
                    if (x != 0 || y != 0) {
                        setCaretPos(x, y, readWrapperHeight(wrapper));
                        return true;
                    }
                } catch (Throwable ignored) {}
            }
            clazz = clazz.getSuperclass();
        }

        // 2.5. LP SearchBar / GuiSearchBar (LogisticsPipes)
        //      These implement ISearchBar and have their own position fields
        //      (SearchBar: left/top/heigth) or wrap a GuiTextField (GuiSearchBar).
        try {
            Class<?> isbClazz = Class.forName("logisticspipes.utils.gui.ISearchBar");
            clazz = screen.getClass();
            while (clazz != null && clazz != Object.class) {
                for (Field field : clazz.getDeclaredFields()) {
                    try {
                        field.setAccessible(true);
                        Object value = field.get(screen);
                        if (value == null) continue;
                        if (!isbClazz.isAssignableFrom(value.getClass())) continue;
                        if (!(Boolean) value.getClass().getMethod("isFocused").invoke(value)) continue;
                        // GuiSearchBar: read from the wrapped GuiTextField.
                        try {
                            Field guiField = value.getClass().getSuperclass().getDeclaredField("field");
                            guiField.setAccessible(true);
                            Object tf = guiField.get(value);
                            if (tf instanceof GuiTextField) {
                                int x = readIntField(tf, "xPosition", "field_146209_f");
                                int y = readIntField(tf, "yPosition", "field_146210_g");
                                int h = readIntField(tf, "height", "field_146219_i");
                                if (x != 0 || y != 0) {
                                    setCaretPos(x + caretOffsetX(tf), y, h);
                                    return true;
                                }
                            }
                        } catch (Throwable ignoredInner) {}
                        // SearchBar: read left/top/heigth fields directly.
                        int x = readIntField(value, "left", "left");
                        int y = readIntField(value, "top", "top");
                        int h = readIntField(value, "heigth", "heigth");
                        if (x != 0 || y != 0) {
                            setCaretPos(x, y, h > 0 ? h : 20);
                            return true;
                        }
                    } catch (Throwable ignored) {}
                }
                clazz = clazz.getSuperclass();
            }
        } catch (Throwable ignored) {}

        // 3. Check NEI search field (LayoutManager.searchField)
        try {
            Class<?> layoutMgr = Class.forName("codechicken.nei.LayoutManager");
            Field sfField = layoutMgr.getField("searchField");
            Object searchField = sfField.get(null);
            if (searchField != null) {
                // Use NEI wrapper's focused() method
                if (!(Boolean) searchField.getClass().getMethod("focused").invoke(searchField)) return false;
                // Get position: prefer wrapper's x/y fields, fallback to GuiTextField
                int x = 0, y = 0, h = 20;
                try { x = searchField.getClass().getField("x").getInt(searchField); } catch (Throwable ignored) {}
                try { y = searchField.getClass().getField("y").getInt(searchField); } catch (Throwable ignored) {}
                if (x == 0 && y == 0) {
                    // Fallback: extract GuiTextField from wrapper
                    Field guiField = searchField.getClass().getSuperclass().getDeclaredField("field");
                    guiField.setAccessible(true);
                    GuiTextField tf = (GuiTextField) guiField.get(searchField);
                    if (tf != null) {
                        x = readIntField(tf, "xPosition", "field_146209_f");
                        y = readIntField(tf, "yPosition", "field_146210_g");
                        h = readIntField(tf, "height", "field_146219_i");
                    }
                }
                if (x != 0 || y != 0) {
                    setCaretPos(x, y, h);
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        // Nothing focused: hide the IME overlay widgets so the indicator does
        // not linger over the screen when the player is not in a text input.
        setCaretPos(0, 0, 0);
        return false;
    }

    /**
     * Anchor the IME overlay to a focused GuiBiblioTextField on the BiblioCraft
     * clipboard. Returns true (and sets the caret) when a focused field is
     * found. GuiBiblioTextField is a clone of GuiTextField but extends Gui, so
     * it can never be matched by the generic GuiTextField scans.
     */
    private boolean tryPositionForBiblio(GuiScreen screen) {
        try {
            Class<?> btfClazz;
            try {
                btfClazz = Class.forName("jds.bibliocraft.gui.GuiBiblioTextField");
            } catch (Throwable t1) {
                // GTNH isolates mod classes; retry with the game loader.
                btfClazz = Class.forName("jds.bibliocraft.gui.GuiBiblioTextField",
                        false, Thread.currentThread().getContextClassLoader());
            }
            Class<?> clazz = screen.getClass();
            while (clazz != null && clazz != Object.class) {
                for (Field field : clazz.getDeclaredFields()) {
                    try {
                        field.setAccessible(true);
                        Object btf = field.get(screen);
                        if (btf == null) continue;
                        if (!btfClazz.isAssignableFrom(btf.getClass())) continue;
                        // GuiBiblioTextField exposes getVisible()/isFocused().
                        boolean vis = (Boolean) btf.getClass().getMethod("getVisible").invoke(btf);
                        boolean foc = (Boolean) btf.getClass().getMethod("isFocused").invoke(btf);
                        if (!vis || !foc) continue;
                        // GuiClipboard creates the fields with ABSOLUTE screen
                        // coordinates (initGui: x = width/2 - 64 + 12, y = 29)
                        // and draws them without GL translation, so xPos/yPos
                        // ARE screen coordinates. Do NOT add book offsets.
                        int bx = readIntField(btf, "xPos", "xPos");
                        int by = readIntField(btf, "yPos", "yPos");
                        int bh = readIntField(btf, "height", "height");
                        // Fallback if the private fields could not be read.
                        if (bx == 0 && by == 0) {
                            bx = screen.width / 2 - 52;
                            by = 29;
                        }
                        int caretX = caretOffsetX(btf);
                        int sx = bx + caretX;
                        int sy = by;
                        LOG.info("Clipboard caret: field={} bx={} by={} bh={} caretX={} sx={} sy={}",
                                field.getName(), bx, by, bh, caretX, sx, sy);
                        if (sx != 0 || sy != 0) {
                            setCaretPos(sx, sy, bh > 0 ? bh : 12);
                            return true;
                        }
                    } catch (Throwable ignored) {}
                }
                clazz = clazz.getSuperclass();
            }
            LOG.info("Clipboard scan: no focused GuiBiblioTextField on {}",
                    screen.getClass().getName());
        } catch (Throwable t) {
            LOG.info("Clipboard scan failed: {}", t.toString());
        }
        return false;
    }

    /** Check if a wrapper object reports itself as focused and visible. */
    private static boolean isWrapperFocused(Object wrapper) {
        try {
            return (Boolean) wrapper.getClass().getMethod("isFocused").invoke(wrapper)
                && (Boolean) wrapper.getClass().getMethod("isVisible").invoke(wrapper);
        } catch (Throwable e) { return false; }
    }

    /** Read an int field from an object, trying MCP name first then SRG name. */
    private static int readIntField(Object obj, String mcpName, String srgName) {
        try {
            Field f = obj.getClass().getDeclaredField(mcpName);
            f.setAccessible(true);
            return f.getInt(obj);
        } catch (Throwable e1) {
            try {
                Field f = obj.getClass().getDeclaredField(srgName);
                f.setAccessible(true);
                return f.getInt(obj);
            } catch (Throwable e2) {
                return 0;
            }
        }
    }

    /** Read a String field from an object, trying MCP name first then SRG name. */
    private static String readStringField(Object obj, String mcpName, String srgName) {
        try {
            Field f = obj.getClass().getDeclaredField(mcpName);
            f.setAccessible(true);
            Object v = f.get(obj);
            return v == null ? "" : (String) v;
        } catch (Throwable e1) {
            try {
                Field f = obj.getClass().getDeclaredField(srgName);
                f.setAccessible(true);
                Object v = f.get(obj);
                return v == null ? "" : (String) v;
            } catch (Throwable e2) {
                return "";
            }
        }
    }

    /**
     * Compute the caret's x offset INSIDE a text field, mirroring
     * GuiTextField.drawTextBox: 4 + width(text.substring(lineScrollOffset,
     * cursorPosition)). The caller adds this to the field's left edge so the
     * IME overlay follows the blinking caret instead of the field corner.
     */
    private static int caretOffsetX(Object tf) {
        try {
            String text = readStringField(tf, "text", "field_146218_j");
            int cursor = -1;
            // 1) Prefer the getter (works for GuiTextField AND the BiblioCraft
            //    clone, which both expose getCursorPosition()).
            try {
                Object cv = tf.getClass().getMethod("getCursorPosition").invoke(tf);
                if (cv instanceof Integer) cursor = (Integer) cv;
            } catch (Throwable ignored) {}
            // 2) Fallback to the field (MCP then SRG name).
            if (cursor < 0) cursor = readIntField(tf, "cursorPosition", "field_146226_r");
            int scroll = readIntField(tf, "lineScrollOffset", "field_146225_q");
            if (cursor < 0) cursor = 0;
            if (cursor > text.length()) cursor = text.length();
            if (scroll < 0) scroll = 0;
            if (scroll > cursor) scroll = cursor;
            return 4 + Minecraft.getMinecraft().fontRenderer.getStringWidth(text.substring(scroll, cursor));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Read a wrapper's height (for caret positioning below the field). */
    private static int readWrapperHeight(Object wrapper) {
        try {
            Field f = wrapper.getClass().getField("height");
            return f.getInt(wrapper);
        } catch (Throwable e1) {
            try {
                Method m = wrapper.getClass().getMethod("getHeight");
                return (Integer) m.invoke(wrapper);
            } catch (Throwable e2) {
                return 20;
            }
        }
    }

    /**
     * Set the caret position (bottom of the focused text field).
     *
     * Layout strategy so that the composition/candidate UI is ALWAYS close to
     * the text field (easy to read) but NEVER covers the typed characters:
     *   1. PreEdit + CandidateList are placed BELOW the text field by default.
     *   2. If there is not enough room below, everything is moved ABOVE the
     *      text field.
     *   3. The 中/英 mode indicator follows the caret (below the field), so the
     *      player always sees the current input mode; it never stays at 0,0.
     *
     * @param x           left edge of the text field
     * @param y           top edge of the text field
     * @param fieldHeight height of the text field
     */
    public void setCaretPos(int x, int y, int fieldHeight) {
        if (x <= 0 && y <= 0 && fieldHeight <= 0) {
            // No focused field: hide the composition widgets and the mode
            // indicator entirely.
            hideModeIndicator = true;
            PreEdit.setPos(0, 0);
            WInputMode.setPos(0, 0);
            WInputMode.setActive(false);
            // Clear any leftover candidate list so it cannot linger at a
            // stale (0,0) position in the top-left corner of the screen.
            CandidateList.setContent(null, -1);
            return;
        }
        hideModeIndicator = false;

        int gap = 3;
        // Make sure the mode label has measured its own size.
        WInputMode.layout();

        int preH = PreEdit.Height > 0 ? PreEdit.Height : 0;
        int listH = CandidateList.isActive() && CandidateList.Height > 0 ? CandidateList.Height : 0;
        int modeH = WInputMode.Height > 0 ? WInputMode.Height : 8;
        int total = preH + listH + modeH;
        if (preH > 0) total += gap;
        if (listH > 0) total += gap;
        total += gap; // gap between the mode label and the block above it

        ScaledResolution res = new ScaledResolution(
                Minecraft.getMinecraft(),
                Minecraft.getMinecraft().displayWidth,
                Minecraft.getMinecraft().displayHeight);
        int screenH = res.getScaledHeight();

        int belowY = y + fieldHeight + gap;
        boolean placeBelow = belowY + total <= screenH;

        if (placeBelow) {
            // BELOW the field (top to bottom): preedit, candidates, mode label.
            // The 中/英 label goes LAST so it can never cover the candidates;
            // nothing overlaps the typed text inside the field.
            PreEdit.setPos(x, belowY);
            if (CandidateList.isActive()) {
                CandidateList.setPos(x, belowY + preH + gap);
            }
            WInputMode.setPos(x, belowY + preH + gap + listH + gap);
        } else {
            // Not enough room below (small windows): put the whole block ABOVE
            // the field. Top to bottom: mode label, candidates, preedit (the
            // preedit ends up closest to the field, right next to the caret).
            int aboveY = y - total;
            if (aboveY < 0) aboveY = 0;
            WInputMode.setPos(x, aboveY);
            if (CandidateList.isActive()) {
                CandidateList.setPos(x, aboveY + modeH + gap);
            }
            PreEdit.setPos(x, aboveY + modeH + gap + listH + gap);
        }
        WInputMode.setActive(true);
    }
}
