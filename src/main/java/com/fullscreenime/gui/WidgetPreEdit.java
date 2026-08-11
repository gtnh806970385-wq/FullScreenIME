package com.fullscreenime.gui;

import com.fullscreenime.ClientProxy;
import com.fullscreenime.Internal;
import ingameime.PreEditRect;
import net.minecraft.client.Minecraft;

/**
 * Widget that displays the pre-edit (composition) string from the IME.
 * Shows the composing text with a cursor indicator.
 */
public class WidgetPreEdit extends Widget {
    private final int CursorWidth = 3;
    private String Content = null;
    private int Cursor = -1;

    public void setContent(String content, int cursor) {
        Cursor = cursor;
        Content = content;
        isDirty = true;
        layout();
    }

    @Override
    public void layout() {
        if (!isDirty) return;
        if (isActive()) {
            Width = Minecraft.getMinecraft().fontRenderer.getStringWidth(Content) + CursorWidth;
            Height = Minecraft.getMinecraft().fontRenderer.FONT_HEIGHT;
        } else {
            Width = Height = 0;
        }
        super.layout();

        // NOTE: the candidate list position is NOT set here any more. The full
        // overlay layout (preedit + candidates + mode label, with up/down
        // flipping for small windows) is owned by OverlayScreen.setCaretPos().

        // Update the native IME's preedit rectangle position. Only meaningful
        // while there is an actual composition; setting an empty rect here
        // would move the system IME candidate window to a stale/zero position.
        if (!Internal.LIBRARY_LOADED || Internal.InputCtx == null) return;
        if (!isActive()) return;
        PreEditRect rect = new PreEditRect();
        rect.setX(X);
        rect.setY(Y);
        rect.setHeight(Height);
        rect.setWidth(Width);
        Internal.InputCtx.setPreEditRect(rect);
    }

    @Override
    public boolean isActive() {
        return Content != null && !Content.isEmpty();
    }

    @Override
    public void draw() {
        if (!isActive()) return;
        super.draw();
        // Defensively clamp the caret position: some IMEs report selStart = -1
        // or out-of-range, which would crash substring() below.
        int cur = Cursor;
        if (cur < 0) cur = 0;
        if (cur > Content.length()) cur = Content.length();
        String beforeCursor = Content.substring(0, cur);
        String afterCursor = Content.substring(cur);
        int x = Minecraft.getMinecraft().fontRenderer.drawString(
                beforeCursor, X + Padding, Y + Padding, TextColor);
        // Draw cursor line
        drawRect(x + 1, Y + Padding, x + 2, Y + Padding + Height, TextColor);
        Minecraft.getMinecraft().fontRenderer.drawString(
                afterCursor, x + CursorWidth, Y + Padding, TextColor);
    }
}
