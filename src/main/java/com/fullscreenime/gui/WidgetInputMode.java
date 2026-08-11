package com.fullscreenime.gui;

import ingameime.InputMode;
import net.minecraft.client.Minecraft;

import static com.fullscreenime.Config.AlphaModeText;
import static com.fullscreenime.Config.NativeModeText;

/**
 * Widget that shows the current input mode (中/英 indicator).
 * DrawInline=false puts it one line below the pre-edit box, exactly like the
 * composition/candidate UI, so it never covers the typed characters.
 */
public class WidgetInputMode extends Widget {
    public final long ActiveTime = 10000;
    private long LastActive = 0;
    private InputMode Mode = InputMode.AlphaNumeric;

    public WidgetInputMode() {
        Padding = 5;
        DrawInline = true;
    }

    @Override
    public boolean isActive() {
        // Show while recently activated (focus gained or mode change). Both
        // English and Chinese labels show, so the player always knows the mode.
        return System.currentTimeMillis() - LastActive <= ActiveTime;
    }

    public void setActive(boolean active) {
        if (active) LastActive = System.currentTimeMillis();
        else LastActive = 0;
    }

    public InputMode getMode() {
        return Mode;
    }

    public void setMode(InputMode mode) {
        // Avoid relayout spam: only update when the mode actually changed.
        if (mode != Mode) {
            Mode = mode;
            isDirty = true;
            layout();
        }
        setActive(true);
    }

    @Override
    public void layout() {
        if (!isDirty) return;

        Height = Minecraft.getMinecraft().fontRenderer.FONT_HEIGHT;

        if (Mode == InputMode.AlphaNumeric)
            Width = Minecraft.getMinecraft().fontRenderer.getStringWidth(AlphaModeText.getString());
        else
            Width = Minecraft.getMinecraft().fontRenderer.getStringWidth(NativeModeText.getString());

        super.layout();
    }

    @Override
    public void draw() {
        if (!isActive()) return;
        super.draw();

        if (Mode == InputMode.AlphaNumeric)
            Minecraft.getMinecraft().fontRenderer.drawString(
                    AlphaModeText.getString(), X + Padding, Y + Padding, TextColor);
        else
            Minecraft.getMinecraft().fontRenderer.drawString(
                    NativeModeText.getString(), X + Padding, Y + Padding, TextColor);
    }
}
