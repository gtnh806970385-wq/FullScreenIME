package com.fullscreenime.gui;

import com.fullscreenime.Internal;
import ingameime.InputContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;

/**
 * Main overlay screen that renders all input method UI elements.
 * Contains PreEdit (composition string), CandidateList (候选词),
 * and InputMode indicator (中/英).
 */
public class OverlayScreen extends Widget {
    public WidgetPreEdit PreEdit = new WidgetPreEdit();
    public WidgetCandidateList CandidateList = new WidgetCandidateList();
    public WidgetInputMode WInputMode = new WidgetInputMode();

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

        // Find focused GuiTextField and update caret position
        updateCaretFromFocusedField();

        GL11.glDisable(GL11.GL_DEPTH_TEST);
        PreEdit.draw();
        CandidateList.draw();
        WInputMode.draw();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    /**
     * Scan the current screen's class hierarchy for a focused GuiTextField,
     * then extract its xPosition/yPosition via reflection (tries MCP then SRG names).
     */
    private void updateCaretFromFocusedField() {
        GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        if (screen == null) return;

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
                        setCaretPos(x, y + 12);
                        return;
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
                        setCaretPos(x, y + 12);
                        return;
                    }
                } catch (Throwable ignored) {}
            }
            clazz = clazz.getSuperclass();
        }

        // 3. Check NEI search field (LayoutManager.searchField)
        try {
            Class<?> layoutMgr = Class.forName("codechicken.nei.LayoutManager");
            Field sfField = layoutMgr.getField("searchField");
            Object searchField = sfField.get(null);
            if (searchField != null) {
                // Use NEI wrapper's focused() method
                if (!(Boolean) searchField.getClass().getMethod("focused").invoke(searchField)) return;
                // Get position: prefer wrapper's x/y fields, fallback to GuiTextField
                int x = 0, y = 0;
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
                    }
                }
                if (x != 0 || y != 0) {
                    setCaretPos(x, y + 12);
                }
            }
        } catch (Throwable ignored) {}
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

    /**
     * Set the caret position (from text field), updates PreEdit and InputMode widget positions.
     */
    public void setCaretPos(int x, int y) {
        PreEdit.setPos(x, y);
        WInputMode.setPos(x, y);
    }
}
