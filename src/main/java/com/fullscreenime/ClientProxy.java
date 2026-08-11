package com.fullscreenime;

import com.fullscreenime.gui.OverlayScreen;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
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

    /** Last GUI screen we saw, used to detect screen open/close without mixins. */
    private static GuiScreen LastScreen = null;
    private static boolean ScreenTracked = false;

    /** True while we manually enabled SDL text input for the clipboard. */
    private static boolean ClipboardInputActive = false;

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

    /**
     * Translate LP SupplyMode/PatternMode enum buttons BEFORE they are drawn.
     * Doing it in Post caused a one-frame flash: after a mode switch
     * actionPerformed resets the button text to the enum name (e.g. "Bulk50"),
     * that frame renders English, and only the NEXT frame shows Chinese. In Pre
     * the Chinese label is in place before the button renders - no flicker.
     */
    @SubscribeEvent
    public void onRenderScreenPre(GuiScreenEvent.DrawScreenEvent.Pre event) {
        translateLPEnumButtons(event);
    }

    /**
     * Detect GUI screen changes (including returning to gameplay, where
     * DrawScreenEvent does not fire) without relying on mixins.
     * Whenever the screen changes, reset the IME to AlphaNumeric (English)
     * mode so every newly opened window starts English and the player can
     * switch to Chinese manually with the IME hotkey (e.g. Shift).
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        GuiScreen currentScreen = Minecraft.getMinecraft().currentScreen;
        if (!ScreenTracked) {
            ScreenTracked = true;
            LastScreen = currentScreen;
            return;
        }
        if (currentScreen != LastScreen) {
            LastScreen = currentScreen;
            if (Config.ForceEnglishOnOpen.getBoolean()) {
                Internal.forceInputMode(false);
            }
            // BiblioCraft clipboard (写字板): its GuiBiblioTextField is not a
            // GuiTextField, so lwjgl3ify's MixinGuiTextField never calls
            // SDL_StartTextInput -> the OS IME stays inactive and IngameIME
            // receives no commits. Start text input when the clipboard opens,
            // and make sure the IME context stays active.
            if (currentScreen != null
                    && currentScreen.getClass().getName().equals("jds.bibliocraft.gui.GuiClipboard")) {
                try {
                    // Use the thread context class loader (game class loader),
                    // NOT the system class loader - TextFieldHandler references
                    // net.minecraft classes which are only visible to the game
                    // loader. The system loader would throw NoClassDefFoundError.
                    Class<?> tfh = Class.forName("me.eigenraven.lwjgl3ify.client.TextFieldHandler",
                            false, Thread.currentThread().getContextClassLoader());
                    tfh.getMethod("beginTextInput").invoke(null);
                    LOG.info("Clipboard opened: started OS text input");
                } catch (Throwable t) {
                    LOG.warn("Clipboard: beginTextInput failed: {}", t.toString());
                }
                // Ensure the IME context is active so commits are delivered.
                Internal.setActivated(true);
                ClipboardInputActive = true;
                LOG.info("Clipboard opened: IME context active={}", Internal.getActivated());
            } else if (ClipboardInputActive) {
                // We manually started SDL text input for the clipboard; pair it
                // with endTextInput(null) so the text-input depth returns to 0.
                // IMPORTANT: only do this when WE started it. For ordinary
                // screens with GuiTextField (NEI search box, command block,
                // books...) lwjgl3ify's MixinGuiTextField manages begin/end
                // text input itself - an unconditional endTextInput here would
                // cancel its input and break Chinese everywhere else.
                try {
                    Class<?> tfh = Class.forName("me.eigenraven.lwjgl3ify.client.TextFieldHandler",
                            false, Thread.currentThread().getContextClassLoader());
                    tfh.getMethod("endTextInput", net.minecraft.client.gui.GuiTextField.class)
                            .invoke(null, new Object[]{null});
                    LOG.info("Clipboard closed: stopped OS text input");
                } catch (Throwable t) {
                    LOG.warn("Clipboard close: endTextInput failed: {}", t.toString());
                }
                ClipboardInputActive = false;
            }
        }
    }

    /**
     * LP GUI buttons show SupplyMode/PatternMode enum names (e.g. "Bulk50") because
     * the enum's toString() returns the constant name. Those names are also field
     * identifiers, so a constant-pool string replacement can't translate them safely.
     * Translate them at render time instead (client-only display).
     */
    private static final String[][] LP_ENUM_BUTTONS = {
        { "Bulk50", "\u00a76半库存补给" },
        { "Bulk100", "\u00a76满库存补给" },
        { "Partial", "\u00a76部分补给" },
        { "Full", "\u00a76完全补给" },
        { "Infinite", "\u00a76无限补给" },
    };

    private void translateLPEnumButtons(GuiScreenEvent.DrawScreenEvent event) {
        try {
            GuiScreen screen = event.gui;
            if (screen == null) return;
            if (!screen.getClass().getName().startsWith("logisticspipes.")) return;
            // buttonList is protected in GuiScreen. In the reobfuscated jar the
            // field is named field_146292_n (MCP: buttonList), so try both.
            java.lang.reflect.Field listField;
            try {
                listField = GuiScreen.class.getDeclaredField("buttonList");
            } catch (NoSuchFieldException e) {
                listField = GuiScreen.class.getDeclaredField("field_146292_n");
            }
            listField.setAccessible(true);
            java.util.List<?> buttons = (java.util.List<?>) listField.get(screen);
            if (buttons == null) return;
            for (Object obj : buttons) {
                if (!(obj instanceof GuiButton)) continue;
                GuiButton btn = (GuiButton) obj;
                if (btn.displayString == null) continue;
                for (String[] pair : LP_ENUM_BUTTONS) {
                    if (btn.displayString.equals(pair[0])) {
                        btn.displayString = pair[1];
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            // Never break the game over a translation.
        }
    }

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        INSTANCE = this;
        Config.synchronizeConfiguration(event.getSuggestedConfigurationFile());
        ClientRegistry.registerKeyBinding(KeyBind);
        Internal.loadLibrary();
        Internal.createInputCtx();

        // Default ON: activate the IME at startup so no F6 is needed.
        // The IME stays active; AlphaNumeric (English) is the default mode.
        if (Config.DefaultOn.getBoolean()) {
            IMEventHandler = IMStates.OpenedManual;
            Internal.setActivated(true);
            if (Config.ForceEnglishOnOpen.getBoolean()) {
                Internal.forceInputMode(false);
            }
            LOG.info("FullScreenIME enabled by default (DefaultOn=true), mode forced to English");
        }

        MinecraftForge.EVENT_BUS.register(this);
        // 1.7.10: TickEvent is also (and primarily) posted on the FML bus;
        // register on both so the screen-change detection always runs.
        FMLCommonHandler.instance().bus().register(this);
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
