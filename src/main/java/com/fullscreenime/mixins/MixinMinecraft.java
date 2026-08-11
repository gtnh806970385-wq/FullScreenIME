package com.fullscreenime.mixins;

import com.fullscreenime.ClientProxy;
import com.fullscreenime.Internal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinMinecraft {
    /**
     * Before fullscreen toggle: destroy input context.
     * This is critical for exclusive fullscreen mode (全屏独占).
     */
    @Inject(method = "toggleFullscreen", at = @At(value = "HEAD"))
    void preToggleFullscreen(CallbackInfo ci) {
        Internal.destroyInputCtx();
    }

    /**
     * After fullscreen toggle: recreate input context with new window handle.
     */
    @Inject(method = "toggleFullscreen", at = @At(value = "RETURN"))
    void postToggleFullscreen(CallbackInfo ci) {
        Internal.createInputCtx();
    }

    /**
     * Track GUI screen changes to manage input method state.
     * When screen opens: activate tracking.
     * When screen closes (null): disable input method.
     */
    @Inject(method = "displayGuiScreen", at = @At(value = "RETURN"))
    void postDisplayScreen(GuiScreen guiScreenIn, CallbackInfo ci) {
        // Reset caret position when screen changes
        ClientProxy.Screen.setCaretPos(0, 0, 0);

        // Enable/disable input method based on screen state
        GuiScreen currentScreen = Minecraft.getMinecraft().currentScreen;
        if (currentScreen == null) {
            ClientProxy.INSTANCE.onScreenClose();
        } else {
            ClientProxy.INSTANCE.onScreenOpen(currentScreen);
        }
    }
}
