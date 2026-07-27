package com.fullscreenime.mixins;

import net.minecraft.util.ChatAllowedCharacters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatAllowedCharacters.class)
public class MixinChatAllowedCharacters {
    static {
        System.out.println("[FullScreenIME] MixinChatAllowedCharacters LOADED - Chinese filter bypass active");
    }

    @Inject(method = "func_71566_a", at = @At("HEAD"), cancellable = true)
    private static void allowAllCharacters(char character, CallbackInfoReturnable<Boolean> cir) {
        // Allow Chinese characters (CJK Unified Ideographs)
        if (character >= 0x4E00 && character <= 0x9FFF) cir.setReturnValue(true);
        // Allow CJK Extension A
        else if (character >= 0x3400 && character <= 0x4DBF) cir.setReturnValue(true);
        // Allow full-width punctuation
        else if (character >= 0xFF00 && character <= 0xFFEF) cir.setReturnValue(true);
        // Allow general punctuation used in Chinese
        else if (character >= 0x3000 && character <= 0x303F) cir.setReturnValue(true);
    }
}