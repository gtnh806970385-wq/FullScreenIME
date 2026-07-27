package com.fullscreenime.mixins;

import com.fullscreenime.ClientProxy;
import com.fullscreenime.FullScreenIME;
import com.fullscreenime.IMStates;
import net.minecraft.client.gui.GuiTextField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiTextField.class)
public class MixinGuiTextField {
    @Shadow public int xPosition;
    @Shadow public int yPosition;

    @Inject(method = "drawTextBox", at = @At(value = "HEAD"))
    void onDrawTextBox(CallbackInfo ci) {
        try {
            GuiTextField self = (GuiTextField) (Object) this;
            if (self.getVisible() && self.isFocused()) {
                FullScreenIME.LOG.info("Caret: x={}, y={}", xPosition, yPosition);
                ClientProxy.Screen.setCaretPos(xPosition, yPosition + 12);
                if (IMStates.ActiveControl != this) {
                    ClientProxy.INSTANCE.onControlFocus(this, true);
                }
            }
        } catch (Throwable t) {
            FullScreenIME.LOG.error("MixinGuiTextField error", t);
        }
    }
}
