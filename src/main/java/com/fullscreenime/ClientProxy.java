package com.fullscreenime;

import com.fullscreenime.gui.OverlayScreen;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import javax.annotation.Nonnull;

import static com.fullscreenime.FullScreenIME.LOG;
import static org.lwjgl.input.Keyboard.KEY_F6;

public class ClientProxy extends CommonProxy implements IMEventHandler {
    public static ClientProxy INSTANCE = null;
    public static OverlayScreen Screen = new OverlayScreen();
    public static KeyBinding KeyBind = new KeyBinding("fullscreenime.key.desc", KEY_F6, "FullScreenIME");
    public static IMEventHandler IMEventHandler = IMStates.Disabled;
    private static boolean IsKeyDown = false;

    @SubscribeEvent
    public void onRenderScreen(GuiScreenEvent.DrawScreenEvent.Post event) {
        ClientProxy.Screen.draw();

        // Toggle key detection (press and release)
        if (Keyboard.isKeyDown(ClientProxy.KeyBind.getKeyCode())) {
            IsKeyDown = true;
        } else if (IsKeyDown) {
            IsKeyDown = false;
            onToggleKey();
        }

        // Auto turn off on mouse move for manual mode (threshold 20px)
        if (Config.TurnOffOnMouseMove.getBoolean()) {
            if (IMEventHandler == IMStates.OpenedManual
                    && (Math.abs(Mouse.getDX()) > 20 || Math.abs(Mouse.getDY()) > 20)) {
                onMouseMove();
            }
        }
    }

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        INSTANCE = this;
        Config.synchronizeConfiguration(event.getSuggestedConfigurationFile());
        ClientRegistry.registerKeyBinding(KeyBind);
        Internal.loadLibrary();
        Internal.createInputCtx();
        MinecraftForge.EVENT_BUS.register(this);
        LOG.info("FullScreenIME ClientProxy initialized successfully!");
    }

    // IMEventHandler delegation to current state
    @Override
    public IMStates onScreenClose() {
        IMEventHandler = IMEventHandler.onScreenClose();
        return null;
    }

    @Override
    public IMStates onControlFocus(@Nonnull Object control, boolean focused) {
        IMEventHandler = IMEventHandler.onControlFocus(control, focused);
        return null;
    }

    @Override
    public IMStates onScreenOpen(Object screen) {
        IMEventHandler = IMEventHandler.onScreenOpen(screen);
        return null;
    }

    @Override
    public IMStates onToggleKey() {
        IMEventHandler = IMEventHandler.onToggleKey();
        // Visual feedback in chat so user knows IME state
        if (Minecraft.getMinecraft().thePlayer != null) {
            String msg = IMEventHandler == IMStates.Disabled
                    ? "\u00a7c[FullScreenIME] \u8f93\u5165\u6cd5\u5df2\u5173\u95ed"  // 输入法已关闭
                    : "\u00a7a[FullScreenIME] \u8f93\u5165\u6cd5\u5df2\u5f00\u542f"; // 输入法已开启
            Minecraft.getMinecraft().thePlayer.addChatMessage(
                    new net.minecraft.util.ChatComponentText(msg));
        }
        return null;
    }

    @Override
    public IMStates onMouseMove() {
        IMEventHandler = IMEventHandler.onMouseMove();
        return null;
    }
}
