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

        // Reposition candidate list to the right of preedit box (with 4px gap)
        // Falls back to below if it would go off-screen
        WidgetCandidateList list = ClientProxy.Screen.CandidateList;
        int desiredX = X + Width + 4;
        list.setPos(desiredX, Y);
        if (list.X != desiredX) {
            // Right side off-screen, fallback to below
            list.setPos(X, Y + Height);
        }

        // Update the native IME's preedit rectangle position
        if (!Internal.LIBRARY_LOADED || Internal.InputCtx == null) return;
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
        String beforeCursor = Content.substring(0, Cursor);
        String afterCursor = Content.substring(Cursor);
        int x = Minecraft.getMinecraft().fontRenderer.drawString(
                beforeCursor, X + Padding, Y + Padding, TextColor);
        // Draw cursor line
        drawRect(x + 1, Y + Padding, x + 2, Y + Padding + Height, TextColor);
        Minecraft.getMinecraft().fontRenderer.drawString(
                afterCursor, x + CursorWidth, Y + Padding, TextColor);
    }
}
