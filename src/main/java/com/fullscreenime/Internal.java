package com.fullscreenime;

import com.fullscreenime.mixins.MixinGuiScreen;
import codechicken.nei.guihook.GuiContainerManager;
import cpw.mods.fml.common.Loader;
import ingameime.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.LWJGLUtil;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;

import net.minecraft.client.gui.GuiTextField;

import static com.fullscreenime.FullScreenIME.LOG;

/**
 * Internal class for managing native input method library and InputContext.
 * Handles DLL loading, InputContext creation/destruction, and callback wiring.
 */
public class Internal {
    public static boolean LIBRARY_LOADED = false;
    public static InputContext InputCtx = null;

    static PreEditCallbackImpl preEditCallbackProxy = null;
    static CommitCallbackImpl commitCallbackProxy = null;
    static CandidateListCallbackImpl candidateListCallbackProxy = null;
    static InputModeCallbackImpl inputModeCallbackProxy = null;

    static PreEditCallback preEditCallback = null;
    static CommitCallback commitCallback = null;
    static CandidateListCallback candidateListCallback = null;
    static InputModeCallback inputModeCallback = null;

    private static void tryLoadLibrary(String libName) {
        if (!LIBRARY_LOADED) try {
            InputStream lib = IngameIME.class.getClassLoader().getResourceAsStream(libName);
            if (lib == null) throw new RuntimeException("Required library resource not exist: " + libName);
            Path path = Files.createTempFile("IngameIME-Native", null);
            Files.copy(lib, path, StandardCopyOption.REPLACE_EXISTING);
            System.load(path.toString());
            LIBRARY_LOADED = true;
            LOG.info("Library [{}] has loaded!", libName);
        } catch (Throwable e) {
            LOG.warn("Try to load library [{}] but failed: {}", libName, e.getClass().getSimpleName());
        }
        else LOG.info("Library has loaded, skip loading of [{}]", libName);
    }

    /**
     * Get Windows window handle. Tries multiple methods:
     * 1. LWJGL3 GLFW native (lwjgl3ify)
     * 2. JNA FindWindow by title (most reliable)
     * 3. LWJGL2 legacy method
     */
    private static long getWindowHandle() {
        // Method 1: Try GLFW native Win32 conversion
        try {
            Method getWindow = Display.class.getMethod("getWindow");
            long glfwWindow = (long) getWindow.invoke(null);
            LOG.info("GLFW window handle: {}", glfwWindow);
            if (glfwWindow != 0) {
                try {
                    // Try system classloader first (bypasses RfbSystemClassLoader isolation)
                    ClassLoader cl = ClassLoader.getSystemClassLoader();
                    Class<?> NativeWin32 = cl.loadClass("org.lwjgl.glfw.GLFWNativeWin32");
                    Method m = NativeWin32.getMethod("glfwGetWin32Window", long.class);
                    long hwnd = (long) m.invoke(null, glfwWindow);
                    if (hwnd != 0) {
                        LOG.info("Win32 handle via GLFWNativeWin32: {}", hwnd);
                        return hwnd;
                    }
                } catch (Throwable t) {
                    LOG.warn("GLFWNativeWin32 failed: {}", t.toString());
                }
            }
        } catch (Throwable t) {
            LOG.warn("LWJGL3 getWindow failed: {}", t.toString());
        }

        // Method 2: Try LWJGL2 legacy WindowsDisplay
        try {
            Method getImplementation = Display.class.getDeclaredMethod("getImplementation");
            getImplementation.setAccessible(true);
            Object impl = getImplementation.invoke(null);
            Class<?> clsWindowsDisplay = Class.forName("org.lwjgl.opengl.WindowsDisplay");
            Method getHwnd = clsWindowsDisplay.getDeclaredMethod("getHwnd");
            getHwnd.setAccessible(true);
            long hwnd = (Long) getHwnd.invoke(impl);
            if (hwnd != 0) {
                LOG.info("Win32 handle via LWJGL2: {}", hwnd);
                return hwnd;
            }
        } catch (Throwable t) {
            LOG.warn("LWJGL2 getHwnd failed: {}", t.toString());
        }

        // Method 3: Panama FindWindowA via java.lang.foreign (Java 22+)
        try {
            String title = "GT: New Horizons 2.9.x";
            try {
                Method getTitle = Display.class.getMethod("getTitle");
                String t = (String) getTitle.invoke(null);
                if (t != null && !t.isEmpty()) title = t;
            } catch (Throwable ignored) {}

            Linker linker = Linker.nativeLinker();
            try (Arena arena = Arena.ofConfined()) {
                SymbolLookup user32 = SymbolLookup.libraryLookup("user32", arena);
                MemorySegment findWindowAddr = user32.find("FindWindowA").get();
                MethodHandle findWindow = linker.downcallHandle(findWindowAddr,
                        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                MemorySegment titleSeg = arena.allocateFrom(title);
                MemorySegment hwndSeg = (MemorySegment) findWindow.invoke(MemorySegment.NULL, titleSeg);
                long hwnd = hwndSeg.address();
                if (hwnd != 0) {
                    LOG.info("Win32 handle via Panama FindWindow: {}", hwnd);
                    return hwnd;
                }
            }
        } catch (Throwable t) {
            LOG.warn("Panama FindWindow failed: {}", t.toString());
        }

        LOG.error("All window handle detection methods failed!");
        return 0;
    }

    /**
     * Destroy the current InputContext.
     * Called before fullscreen toggle to release the old window handle.
     */
    public static void destroyInputCtx() {
        if (InputCtx != null) {
            InputCtx.delete();
            InputCtx = null;
            LOG.info("InputContext has destroyed!");
        }
    }

    /**
     * Create a new InputContext for the current game window.
     * Uses lwjgl3ify detection for GTNH compatibility.
     * Forces UiLess mode in fullscreen (exclusive fullscreen can't show system IME window).
     */
    public static void createInputCtx() {
        if (!LIBRARY_LOADED) {
            LOG.error("Library not loaded, cannot create InputContext!");
            return;
        }

        try {
            LOG.info("Using IngameIME-Native: {}", InputContext.getVersion());
        } catch (Throwable t) {
            LOG.warn("Could not get native version: {}", t.getMessage());
        }

        // Get window handle using multiple detection methods
        long hWnd = getWindowHandle();

        if (hWnd == 0) {
            LOG.error("InputContext could not init as the hWnd is NULL!");
            return;
        }

        // Force UiLess in fullscreen - system IME window can't render in exclusive fullscreen
        try {
            if (Minecraft.getMinecraft().isFullScreen()) {
                Config.UiLess_Windows.set(true);
            }
        } catch (Throwable t) {
            LOG.warn("Could not detect fullscreen state: {}", t.getMessage());
        }

        API api = Config.API_Windows.getString().equals("TextServiceFramework")
                ? API.TextServiceFramework : API.Imm32;
        boolean uiLess = Config.UiLess_Windows.getBoolean();
        LOG.info("Using API: {}, UiLess: {}", api, uiLess);

        try {
            InputCtx = IngameIME.CreateInputContextWin32(hWnd, api, uiLess);
        } catch (Throwable t) {
            LOG.error("Exception creating InputContext", t);
            return;
        }

        if (InputCtx == null) {
            LOG.error("Failed to create InputContext!");
            return;
        }

        LOG.info("InputContext has created!");

        setupCallbacks();

        // Free unused native objects
        System.gc();
    }

    /**
     * Try to write text directly to the focused/visible GuiTextField on the given screen.
     * Walks the class hierarchy using reflection to find all GuiTextField fields.
     * Returns true if text was successfully written to a focused text field.
     */
    private static boolean tryWriteToFocusedTextField(GuiScreen screen, String text) {
        if (screen == null || text == null || text.isEmpty()) return false;

        // 1. Walk class hierarchy to find all GuiTextField fields on the screen
        Class<?> clazz = screen.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                if (!GuiTextField.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    GuiTextField tf = (GuiTextField) field.get(screen);
                    if (tf != null && tf.getVisible() && tf.isFocused()) {
                        tf.writeText(text);
                        postWriteTrigger(screen, tf);
                        LOG.info("Wrote '{}' to GuiTextField field '{}' on {}", text, field.getName(), clazz.getSimpleName());
                        return true;
                    }
                } catch (Throwable ignored) {}
            }
            clazz = clazz.getSuperclass();
        }

        // 2. Check wrapper-pattern text fields (AE, etc.)
        //    Look for objects that implement isFocused/isVisible and have setText
        clazz = screen.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                try {
                    field.setAccessible(true);
                    Object wrapper = field.get(screen);
                    if (wrapper == null) continue;
                    if (!isWrapperFocused(wrapper)) continue;

                    // Try setText(String) first (most wrappers)
                    try {
                        java.lang.reflect.Method setText = wrapper.getClass().getMethod("setText", String.class);
                        String newText = (String) wrapper.getClass().getMethod("getText").invoke(wrapper);
                        setText.invoke(wrapper, newText + text);
                        // Also trigger onTextChange if available
                        try {
                            wrapper.getClass().getMethod("onTextChange", String.class)
                                    .invoke(wrapper, wrapper.getClass().getMethod("getText").invoke(wrapper));
                        } catch (Throwable ignored2) {}
                        LOG.info("Wrote '{}' to wrapper via setText on {}", text, field.getName());
                        return true;
                    } catch (Throwable e1) {
                        // Fallback: extract GuiTextField "field" and use writeText
                        GuiTextField tf = getWrappedTextField(wrapper);
                        if (tf != null) {
                            tf.writeText(text);
                            try { wrapper.getClass().getMethod("onTextChange", String.class).invoke(wrapper, tf.getText()); } catch (Throwable ignored2) {}
                            LOG.info("Wrote '{}' to wrapper field '{}' on {}", text, field.getName(), clazz.getSimpleName());
                            return true;
                        }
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
                GuiTextField tf = getWrappedTextField(searchField);
                if (tf != null && tf.getVisible() && tf.isFocused()) {
                    java.lang.reflect.Method setText = searchField.getClass().getMethod("setText", String.class);
                    java.lang.reflect.Method onTextChange = searchField.getClass().getMethod("onTextChange", String.class);
                    String newText = ((String) searchField.getClass().getMethod("text").invoke(searchField)) + text;
                    setText.invoke(searchField, newText);
                    onTextChange.invoke(searchField, newText);
                    LOG.info("Wrote '{}' to NEI search field (triggered search)", text);
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        LOG.warn("No focused GuiTextField found on {}", screen.getClass().getSimpleName());
        return false;
    }

    /** Check if a wrapper object reports itself as focused and visible. */
    private static boolean isWrapperFocused(Object wrapper) {
        try {
            return (Boolean) wrapper.getClass().getMethod("isFocused").invoke(wrapper)
                && (Boolean) wrapper.getClass().getMethod("isVisible").invoke(wrapper);
        } catch (Throwable e) { return false; }
    }

    /** Get the protected GuiTextField "field" from a wrapper object, or null. */
    private static GuiTextField getWrappedTextField(Object wrapper) {
        if (wrapper == null) return null;
        try {
            Class<?> wc = wrapper.getClass();
            while (wc != null && wc != Object.class) {
                try {
                    Field f = wc.getDeclaredField("field");
                    f.setAccessible(true);
                    Object val = f.get(wrapper);
                    if (val instanceof GuiTextField) return (GuiTextField) val;
                } catch (NoSuchFieldException e) {
                    // Not in this class, try superclass
                }
                wc = wc.getSuperclass();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Trigger screen-specific update after writing text to a GuiTextField. */
    private static void postWriteTrigger(GuiScreen screen, GuiTextField tf) {
        // Creative inventory search update
        if (!screen.getClass().getName().equals("net.minecraft.client.gui.inventory.GuiContainerCreative")) return;
        try {
            java.lang.reflect.Method ucs = findMethod(screen.getClass(),
                    new String[]{"updateCreativeSearch", "func_147053_i"});
            if (ucs != null) {
                ucs.invoke(screen);
                LOG.info("Triggered creative search update");
            }
        } catch (Throwable t) {
            LOG.warn("Creative search trigger failed: {}", t.toString());
        }
    }

    /** Find a no-arg method by trying multiple names (MCP + SRG). */
    private static java.lang.reflect.Method findMethod(Class<?> clazz, String[] names) {
        for (String name : names) {
            try {
                java.lang.reflect.Method m = clazz.getDeclaredMethod(name);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }

    private static void setupCallbacks() {
        // Set up PreEdit callback (composition string display)
        preEditCallbackProxy = new PreEditCallbackImpl() {
            @Override
            protected void call(CompositionState arg0, PreEditContext arg1) {
                try {
                    LOG.info("PreEdit State: {}", arg0);

                    if (arg0 == CompositionState.Begin) ClientProxy.Screen.WInputMode.setActive(false);

                    if (arg1 != null)
                        ClientProxy.Screen.PreEdit.setContent(arg1.getContent(), arg1.getSelStart());
                    else
                        ClientProxy.Screen.PreEdit.setContent(null, -1);
                } catch (Throwable e) {
                    LOG.error("Exception thrown during PreEdit callback", e);
                }
            }
        };
        preEditCallback = new PreEditCallback(preEditCallbackProxy);

        // Set up Commit callback (sends typed text to Minecraft)
        commitCallbackProxy = new CommitCallbackImpl() {
            @Override
            protected void call(String arg0) {
                try {
                    LOG.info("Commit: '{}'", arg0);
                    if (arg0 == null || arg0.isEmpty()) return;
                    final GuiScreen screen = Minecraft.getMinecraft().currentScreen;
                    if (screen == null) {
                        LOG.warn("Commit ignored: no active screen");
                        return;
                    }
                    final String text = arg0;
                    Minecraft.getMinecraft().func_152344_a(new Runnable() {
                        public void run() {
                            try {
                                GuiScreen currentScreen = Minecraft.getMinecraft().currentScreen;
                                if (currentScreen == null) {
                                    LOG.warn("Commit runnable: screen became null");
                                    return;
                                }

                                // Method 1: Try lwjgl3ify's TextFieldHandler.onTextInput (GLFW IME path!)
                                try {
                                    ClassLoader cl = ClassLoader.getSystemClassLoader();
                                    Class<?> handlerClass = cl.loadClass(
                                            "me.eigenraven.lwjgl3ify.client.TextFieldHandler");
                                    Class<?> textEventClass = cl.loadClass(
                                            "me.eigenraven.lwjgl3ify.api.InputEvents$TextEvent");
                                    handlerClass.getMethod("beginTextInput").invoke(null);
                                    Object event = textEventClass.getConstructor(String.class)
                                            .newInstance(text);
                                    handlerClass.getMethod("onTextInput", textEventClass)
                                            .invoke(null, event);
                                    LOG.info("TextFieldHandler.onTextInput succeeded for '{}'", text);
                                    return;
                                } catch (Throwable e) {
                                    LOG.warn("TextFieldHandler failed: {} — trying direct field injection", e.toString());
                                }

                                // Method 2: Find focused GuiTextField directly via reflection and write text
                                if (tryWriteToFocusedTextField(currentScreen, text)) {
                                    LOG.info("Direct writeText succeeded for '{}'", text);
                                    return;
                                }

                                // No Method 3 — if we couldn't find a GuiTextField or NEI field,
                                // the screen doesn't support IME text injection. Don't force it.
                            } catch (Throwable e) {
                                LOG.error("Commit runnable error", e);
                            }
                        }
                    });
                } catch (Throwable e) {
                    LOG.error("Exception thrown during Commit callback", e);
                }
            }
        };
        commitCallback = new CommitCallback(commitCallbackProxy);

        // Set up CandidateList callback (candidate words display)
        candidateListCallbackProxy = new CandidateListCallbackImpl() {
            @Override
            protected void call(CandidateListState arg0, CandidateListContext arg1) {
                try {
                    if (arg1 != null)
                        ClientProxy.Screen.CandidateList.setContent(
                                new ArrayList<>(arg1.getCandidates()), arg1.getSelection());
                    else
                        ClientProxy.Screen.CandidateList.setContent(null, -1);
                } catch (Throwable e) {
                    LOG.error("Exception thrown during CandidateList callback", e);
                }
            }
        };
        candidateListCallback = new CandidateListCallback(candidateListCallbackProxy);

        // Set up InputMode callback (Alpha/Native indicator)
        inputModeCallbackProxy = new InputModeCallbackImpl() {
            @Override
            protected void call(InputMode arg0) {
                try {
                    ClientProxy.Screen.WInputMode.setMode(arg0);
                } catch (Throwable e) {
                    LOG.error("Exception thrown during InputMode callback", e);
                }
            }
        };
        inputModeCallback = new InputModeCallback(inputModeCallbackProxy);

        // Register all callbacks
        InputCtx.setCallback(preEditCallback);
        InputCtx.setCallback(commitCallback);
        InputCtx.setCallback(candidateListCallback);
        InputCtx.setCallback(inputModeCallback);
    }

    /**
     * Load the native library for the current platform.
     */
    static void loadLibrary() {
        boolean isWindows = LWJGLUtil.getPlatform() == LWJGLUtil.PLATFORM_WINDOWS;

        if (!isWindows) {
            LOG.info("Unsupported platform: {}", LWJGLUtil.getPlatformName());
            return;
        }

        // Try loading in priority order: ARM64, x64, x86
        tryLoadLibrary("IngameIME_Java-arm64.dll");
        tryLoadLibrary("IngameIME_Java-x64.dll");
        tryLoadLibrary("IngameIME_Java-x86.dll");

        if (!LIBRARY_LOADED) {
            LOG.error("Unsupported arch: {}", System.getProperty("os.arch"));
        }
    }

    /**
     * Get current activation state of the input method.
     */
    public static boolean getActivated() {
        if (InputCtx != null) return InputCtx.getActivated();
        else return false;
    }

    /**
     * Set the activation state of the input method.
     */
    public static void setActivated(boolean activated) {
        if (InputCtx != null && getActivated() != activated) {
            InputCtx.setActivated(activated);
            LOG.info("IM active state: {}", activated);
        }
    }
}
