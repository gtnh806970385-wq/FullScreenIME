package com.fullscreenime;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * State machine for input method activation states.
 *
 * Disabled:     Input method is off.
 * OpenedManual: User manually toggled input method on (stays on until toggle or mouse move).
 * OpenedAuto:   Input method auto-activated by text field focus (turns off when losing focus).
 */
public enum IMStates implements IMEventHandler {
    Disabled {
        @Override
        public IMStates onControlFocus(@Nonnull Object control, boolean focused) {
            if (focused) {
                ActiveControl = control;
                FullScreenIME.LOG.info("IME Opened by control focus: {}", ActiveControl.getClass());
                Internal.setActivated(true);
                return OpenedAuto;
            } else {
                return this;
            }
        }

        @Override
        public IMStates onToggleKey() {
            FullScreenIME.LOG.info("IME Turned on by toggle key");
            Internal.setActivated(true);
            return OpenedManual;
        }
    },

    OpenedManual {
        @Override
        public IMStates onControlFocus(@Nonnull Object control, boolean focused) {
            // Ignore all focus events when manually opened
            return this;
        }

        @Override
        public IMStates onMouseMove() {
            if (!Config.TurnOffOnMouseMove.getBoolean()) return this;
            FullScreenIME.LOG.info("IME Turned off by mouse move");
            Internal.setActivated(false);
            return Disabled;
        }
    },

    OpenedAuto {
        @Override
        public IMStates onControlFocus(@Nonnull Object control, boolean focused) {
            // Only respond to active control's focus events
            if (!focused && control != ActiveControl) return this;

            if (!focused) {
                FullScreenIME.LOG.info("IME Turned off by losing control focus: {}", ActiveControl.getClass());
                Internal.setActivated(false);
                return Disabled;
            }

            // Update active focused control
            if (ActiveControl != control) {
                ActiveControl = control;
                FullScreenIME.LOG.info("IME Opened by control focus: {}", ActiveControl.getClass());
                Internal.setActivated(true);
                ClientProxy.Screen.WInputMode.setActive(true);
            }
            return this;
        }
    };

    @Nullable
    public static Object ActiveScreen = null;
    @Nullable
    public static Object ActiveControl = null;

    @Override
    public IMStates onScreenClose() {
        if (ActiveScreen != null) FullScreenIME.LOG.info("Screen closed: {}", ActiveScreen.getClass());
        Internal.setActivated(false);
        ActiveScreen = null;
        return Disabled;
    }

    @Override
    public IMStates onScreenOpen(Object screen) {
        if (ActiveScreen == screen) return this;
        ActiveScreen = screen;
        if (ActiveScreen != null) FullScreenIME.LOG.info("Screen Opened: {}", ActiveScreen.getClass());
        return this;
    }

    @Override
    public IMStates onMouseMove() {
        return this;
    }

    @Override
    public IMStates onToggleKey() {
        FullScreenIME.LOG.info("IME Turned off by toggle key");
        Internal.setActivated(false);
        return Disabled;
    }
}
