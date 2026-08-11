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

        // 0. BiblioCraft clipboard (写字板) GuiBiblioTextField.
        //    It mirrors GuiTextField's API but extends Gui, so the GuiTextField
        //    scan below cannot match it. Try it FIRST so it is never shadowed.
        //    NOTE: writeText() filters through ChatAllowedCharacters (ASCII),
        //    so Chinese would be stripped; setText() does NOT filter.
        try {
            Class<?> btfClazz;
            try {
                btfClazz = Class.forName("jds.bibliocraft.gui.GuiBiblioTextField");
            } catch (Throwable t1) {
                // GTNH isolates mod classes; retry with the game loader.
                btfClazz = Class.forName("jds.bibliocraft.gui.GuiBiblioTextField",
                        false, Thread.currentThread().getContextClassLoader());
            }
            Class<?> cl = screen.getClass();
            while (cl != null && cl != Object.class) {
                for (Field field : cl.getDeclaredFields()) {
                    try {
                        field.setAccessible(true);
                        Object btf = field.get(screen);
                        if (btf == null) continue;
                        if (!btfClazz.isAssignableFrom(btf.getClass())) continue;
                        boolean vis = (Boolean) btf.getClass().getMethod("getVisible").invoke(btf);
                        boolean foc = (Boolean) btf.getClass().getMethod("isFocused").invoke(btf);
                        LOG.info("BiblioText field '{}' on {}: vis={}, foc={}", field.getName(), cl.getSimpleName(), vis, foc);
                        if (!vis || !foc) continue;
                        String cur = (String) btf.getClass().getMethod("getText").invoke(btf);
                        if (cur == null) cur = "";
                        btf.getClass().getMethod("setText", String.class).invoke(btf, cur + text);
                        LOG.info("Wrote '{}' to BiblioCraft textfield '{}' on {}", text, field.getName(), cl.getSimpleName());
                        return true;
                    } catch (Throwable t) {
                        LOG.info("BiblioText scan field '{}': {}", field.getName(), t.toString());
                    }
                }
                cl = cl.getSuperclass();
            }
            LOG.info("BiblioText scan found no focused GuiBiblioTextField on {}", screen.getClass().getSimpleName());
        } catch (Throwable t) {
            LOG.info("BiblioText scan failed: {}", t.toString());
        }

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

        // 2.5. LP SearchBar / GuiSearchBar (LogisticsPipes)
        //      These implement logisticspipes.utils.gui.ISearchBar but are NOT
        //      subclasses of GuiTextField, so the scans above cannot find them.
        //      The LP orderer (GuiOrderer) declares its field as ISearchBar, and
        //      GuiRequestTable declares it as GuiSearchBar (extends NEI TextField,
        //      which internally wraps a GuiTextField).
        try {
            Class<?> isbClazz = Class.forName("logisticspipes.utils.gui.ISearchBar");
            clazz = screen.getClass();
            while (clazz != null && clazz != Object.class) {
                for (Field field : clazz.getDeclaredFields()) {
                    try {
                        field.setAccessible(true);
                        Object value = field.get(screen);
                        if (value == null) continue;
                        if (!isbClazz.isAssignableFrom(value.getClass())) continue;
                        if (!(Boolean) value.getClass().getMethod("isFocused").invoke(value)) continue;
                        if (tryWriteToLpSearchBar(value, text)) {
                            LOG.info("Wrote '{}' to LP SearchBar field '{}' on {}", text, field.getName(), clazz.getSimpleName());
                            return true;
                        }
                    } catch (Throwable ignored) {}
                }
                clazz = clazz.getSuperclass();
            }
        } catch (Throwable ignored) {}

        // 3. Check NEI search field (LayoutManager.searchField)
        //    IMPORTANT: NEI's TextField.setText() internally calls
        //    GuiTextField.setText() and then setCursorPositionZero(),
        //    which always moves the caret back to the LEFT-most position.
        //    That makes the input look "reversed" and makes Backspace
        //    delete the left-most character instead of the right-most one.
        //    We must restore the caret to after the inserted text.
        try {
            Class<?> layoutMgr = Class.forName("codechicken.nei.LayoutManager");
            Field sfField = layoutMgr.getField("searchField");
            Object searchField = sfField.get(null);
            if (searchField != null) {
                GuiTextField tf = getWrappedTextField(searchField);
                if (tf != null && tf.getVisible() && tf.isFocused()) {
                    java.lang.reflect.Method setText = searchField.getClass().getMethod("setText", String.class);
                    java.lang.reflect.Method onTextChange = searchField.getClass().getMethod("onTextChange", String.class);
                    String cur = (String) searchField.getClass().getMethod("text").invoke(searchField);
                    if (cur == null) cur = "";

                    // Insert at the current caret position instead of blindly appending
                    int caret = tf.getCursorPosition();
                    if (caret < 0) caret = 0;
                    if (caret > cur.length()) caret = cur.length();
                    String newText = cur.substring(0, caret) + text + cur.substring(caret);

                    setText.invoke(searchField, newText);
                    onTextChange.invoke(searchField, newText);

                    // Restore the caret to just after the inserted text so that
                    // Backspace / Delete work from the correct (right) end.
                    int newCaret = caret + text.length();
                    int maxLen = tf.getText().length();
                    if (newCaret > maxLen) newCaret = maxLen;
                    tf.setCursorPosition(newCaret);
                    tf.setSelectionPos(newCaret);
                    LOG.info("Wrote '{}' to NEI search field (caret {}->{}), triggered search", text, caret, newCaret);
                    return true;
                }
            }
        } catch (Throwable ignored) {}

        LOG.warn("No focused GuiTextField found on {}", screen.getClass().getSimpleName());
        return false;
    }

    /**
     * Try to write text to the vanilla writable book (书与笔 / 记事本).
     * GuiScreenBook does not use GuiTextField; its current page text is stored
     * in an NBTTagList and edited through private helper methods:
     *   - func_146456_p(): get current page text
     *   - func_146457_a(String): set current page text
     *   - func_146461_i(): add a new (empty) page
     * Only writable (unsigned) books can be edited (field_146475_i).
     *
     * The vanilla append helper func_146459_b silently drops text that would
     * overflow the page (118px width / 256 chars), so we implement our own
     * page-splitting writer that creates a new page when the current one is full.
     */
    private static boolean tryWriteToBook(GuiScreen screen, String text) {
        if (screen == null || text == null || text.isEmpty()) return false;
        if (!screen.getClass().getName().equals("net.minecraft.client.gui.GuiScreenBook")) return false;
        try {
            Field unsignedField = findField(screen.getClass(), "bookIsUnsigned", "field_146475_i");
            if (unsignedField != null) {
                unsignedField.setAccessible(true);
                if (!(Boolean) unsignedField.get(screen)) {
                    LOG.info("Book is signed, cannot edit");
                    return false;
                }
            }

            // If the player is currently editing the book TITLE, append there instead.
            // (MCP: bookGettingSigned = field_146480_s)
            Field titleModeField = findField(screen.getClass(), "bookGettingSigned", "field_146480_s");
            if (titleModeField != null) {
                titleModeField.setAccessible(true);
                if ((Boolean) titleModeField.get(screen)) {
                    Field titleField = findField(screen.getClass(), "bookTitle", "field_146482_z");
                    if (titleField != null) {
                        titleField.setAccessible(true);
                        String title = (String) titleField.get(screen);
                        if (title == null) title = "";
                        for (int i = 0; i < text.length() && title.length() < 16; i++) {
                            char c = text.charAt(i);
                            if (c != 167 && c >= 32 && c != 127) title += c;
                        }
                        titleField.set(screen, title);
                        java.lang.reflect.Method updateButtons = findMethod(screen.getClass(), "func_146464_h");
                        if (updateButtons != null) updateButtons.invoke(screen);
                        LOG.info("Wrote '{}' to book title", text);
                        return true;
                    }
                }
            }

            // Preferred path: call pageInsertIntoCurrent (func_146459_b), which
            // is the exact same method lwjgl3ify's MixinGuiScreenBook uses. It
            // enforces the page width limit and auto-inserts text into the
            // current page. lwjgl3ify filters out non-ASCII (so Chinese is
            // rejected there), but calling it directly from here bypasses that
            // filter and lets Chinese characters go through.
            java.lang.reflect.Method pageInsert = findMethod(screen.getClass(), "func_146459_b");
            if (pageInsert != null) {
                pageInsert.setAccessible(true);
                pageInsert.invoke(screen, (Object) text);
                LOG.info("Wrote '{}' to book via pageInsertIntoCurrent", text);
                return true;
            }

            // Fallback: manual page-split writing (kept for safety).
            java.lang.reflect.Method getPageText = findMethod(screen.getClass(), "func_146456_p");
            java.lang.reflect.Method setPageText = findMethod(screen.getClass(), "func_146457_a");
            java.lang.reflect.Method addNewPage = findMethod(screen.getClass(), "func_146461_i");
            java.lang.reflect.Method updateButtons = findMethod(screen.getClass(), "func_146464_h");
            if (getPageText == null || setPageText == null) return false;
            setPageText.setAccessible(true);

            net.minecraft.client.gui.FontRenderer fr = Minecraft.getMinecraft().fontRenderer;
            int pos = 0;
            int safety = 0;
            while (pos < text.length() && safety++ < 60) {
                String cur = (String) getPageText.invoke(screen);
                if (cur == null) cur = "";
                int end = pos;
                while (end < text.length()) {
                    String test = cur + text.substring(pos, end + 1);
                    if (test.length() >= 256) break;
                    if (fr.splitStringWidth(test + "\u00a70" + "_", 118) > 118) break;
                    end++;
                }
                if (end == pos) {
                    if (addNewPage == null) break;
                    addNewPage.invoke(screen);
                    if (updateButtons != null) updateButtons.invoke(screen);
                    continue;
                }
                setPageText.invoke(screen, cur + text.substring(pos, end));
                pos = end;
            }
            LOG.info("Wrote '{}' to book page(s) (fallback)", text);
            return true;
        } catch (Throwable t) {
            LOG.warn("Book page write failed: {}", t.toString());
            return false;
        }
    }

    /**
     * Dispatch committed text through lwjgl3ify's InputEvents.injectTextEvent.
     * Reaches modularui2 text fields and any other GUI that registers a
     * KeyboardListener (their onTextInput is invoked with the text).
     */
    private static boolean tryLwjgl3ifyInjectTextEvent(String text) {
        try {
            ClassLoader cl = ClassLoader.getSystemClassLoader();
            Class<?> eventsClass = cl.loadClass("me.eigenraven.lwjgl3ify.api.InputEvents");
            Class<?> textEventClass = cl.loadClass("me.eigenraven.lwjgl3ify.api.InputEvents$TextEvent");
            Object event = textEventClass.getConstructor(String.class).newInstance(text);
            eventsClass.getMethod("injectTextEvent", textEventClass).invoke(null, event);
            return true;
        } catch (Throwable e) {
            LOG.warn("injectTextEvent failed: {}", e.toString());
            return false;
        }
    }

    /**
     * Legacy fallback: append to lwjgl3ify's TextFieldHandler.textBuffer.
     * Requires a focused GuiTextField (tracked by lwjgl3ify itself); the buffer
     * is flushed into that field on the next writeText() call.
     */
    private static void tryLwjgl3ifyTextFieldHandler(String text) {
        try {
            ClassLoader cl = ClassLoader.getSystemClassLoader();
            Class<?> handlerClass = cl.loadClass("me.eigenraven.lwjgl3ify.client.TextFieldHandler");
            Class<?> textEventClass = cl.loadClass("me.eigenraven.lwjgl3ify.api.InputEvents$TextEvent");
            Class<?> guiTextFieldClass = Class.forName("net.minecraft.client.gui.GuiTextField");
            handlerClass.getMethod("beginTextInput").invoke(null);
            try {
                Object event = textEventClass.getConstructor(String.class).newInstance(text);
                handlerClass.getMethod("onTextInput", textEventClass).invoke(null, event);
            } finally {
                handlerClass.getMethod("endTextInput", guiTextFieldClass).invoke(null, new Object[]{null});
            }
            LOG.info("TextFieldHandler buffer path used for '{}'", text);
        } catch (Throwable e) {
            LOG.warn("TextFieldHandler path failed: {}", e.toString());
        }
    }

    /**
     * Clear lwjgl3ify's pending IME text buffer. Prevents the buffered text from
     * being double-inserted by lwjgl3ify after we already wrote it directly.
     */
    private static void clearLwjgl3ifyTextBuffer() {
        try {
            Class<?> handlerClass = Class.forName("me.eigenraven.lwjgl3ify.client.TextFieldHandler",
                    false, ClassLoader.getSystemClassLoader());
            Field f = handlerClass.getField("textBuffer");
            StringBuilder sb = (StringBuilder) f.get(null);
            sb.setLength(0);
        } catch (Throwable ignored) {}
    }

    /**
     * Force the Windows IME conversion mode for the game window.
     * Uses ImmGetContext + ImmSetConversionStatus from imm32.dll through the
     * Panama Foreign Function & Memory API (Java 22+).
     *
     * @param nativeMode true  -> Native (Chinese) mode   IME_CMODE_NATIVE
     *                   false -> AlphaNumeric (English)  IME_CMODE_ALPHANUMERIC
     */
    public static void forceInputMode(boolean nativeMode) {
        try {
            long hWnd = getWindowHandle();
            if (hWnd == 0) {
                LOG.warn("forceInputMode: no window handle available");
                return;
            }
            Linker linker = Linker.nativeLinker();
            try (Arena arena = Arena.ofConfined()) {
                SymbolLookup imm32 = SymbolLookup.libraryLookup("imm32", arena);
                // HIMC ImmGetContext(HWND)
                MethodHandle getCtx = linker.downcallHandle(
                        imm32.find("ImmGetContext").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                // BOOL ImmSetConversionStatus(HIMC, DWORD fdwConversion, DWORD fdwSentence)
                MethodHandle setConv = linker.downcallHandle(
                        imm32.find("ImmSetConversionStatus").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT,
                                ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));

                MemorySegment himc = (MemorySegment) getCtx.invoke(MemorySegment.ofAddress(hWnd));
                if (himc.address() == 0) {
                    LOG.warn("forceInputMode: ImmGetContext returned NULL");
                    return;
                }
                int conversion = nativeMode ? 0x0001 : 0x0000; // IME_CMODE_NATIVE / ALPHANUMERIC
                int sentence = 0x0001;                          // IME_SMODE_AUTOMATIC
                setConv.invoke(himc, conversion, sentence);
                LOG.info("Forced IME mode to {}", nativeMode ? "Native" : "AlphaNumeric");
            }
        } catch (Throwable e) {
            LOG.warn("forceInputMode failed: {}", e.toString());
        }
    }

    /** Find a field by trying MCP name first then SRG name. */
    private static Field findField(Class<?> clazz, String mcpName, String srgName) {
        Class<?> c = clazz;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredField(mcpName);
            } catch (NoSuchFieldException ignored) {}
            try {
                return c.getDeclaredField(srgName);
            } catch (NoSuchFieldException ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    /** Find a declared method by name (walks class hierarchy). */
    private static java.lang.reflect.Method findMethod(Class<?> clazz, String name) {
        Class<?> c = clazz;
        while (c != null && c != Object.class) {
            try {
                java.lang.reflect.Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
            c = c.getSuperclass();
        }
        return null;
    }

    /** Check if a wrapper object reports itself as focused and visible. */
    private static boolean isWrapperFocused(Object wrapper) {
        try {
            return (Boolean) wrapper.getClass().getMethod("isFocused").invoke(wrapper)
                && (Boolean) wrapper.getClass().getMethod("isVisible").invoke(wrapper);
        } catch (Throwable e) { return false; }
    }

    /**
     * Write committed text into a LogisticsPipes ISearchBar implementation.
     *
     * LP has two concrete classes:
     *  - GuiSearchBar extends codechicken.nei.TextField (internally wraps a
     *    GuiTextField in its protected "field" member). We write through that.
     *  - SearchBar stores its text in public String fields searchinput1
     *    (and optional searchinput2 for right-aligned text). We append there.
     */
    private static boolean tryWriteToLpSearchBar(Object searchBar, String text) {
        if (searchBar == null || text == null || text.isEmpty()) return false;
        try {
            // Path A: GuiSearchBar -> extract the wrapped GuiTextField.
            // (Has its own width/filter logic through the NEI TextField.)
            GuiTextField tf = getWrappedTextField(searchBar);
            if (tf != null) {
                int caret = tf.getCursorPosition();
                String cur = tf.getText();
                if (cur == null) cur = "";
                if (caret < 0) caret = 0;
                if (caret > cur.length()) caret = cur.length();
                String newText = cur.substring(0, caret) + text + cur.substring(caret);
                tf.setText(newText);
                tf.setCursorPosition(caret + text.length());
                tf.setSelectionPos(caret + text.length());
                try {
                    searchBar.getClass().getMethod("onTextChange", String.class).invoke(searchBar, newText);
                } catch (Throwable ignored2) {}
                LOG.info("Wrote '{}' to LP GuiSearchBar (inner GuiTextField)", text);
                return true;
            }

            // Path B: LP SearchBar -> use handleKey(char, keyCode) per character.
            // This keeps LP's own width-check (searchWidth) and caret/backspace
            // logic intact, exactly as if the player typed the characters.
            java.lang.reflect.Method hk = null;
            try {
                hk = searchBar.getClass().getMethod("handleKey", char.class, int.class);
            } catch (NoSuchMethodException ignored) {}
            if (hk != null) {
                for (int i = 0; i < text.length(); i++) {
                    hk.invoke(searchBar, text.charAt(i), 0);
                }
                LOG.info("Wrote '{}' to LP SearchBar via handleKey", text);
                return true;
            }

            // Path C: fall back to the public searchinput1 field.
            Field input1 = null;
            try {
                input1 = searchBar.getClass().getField("searchinput1");
            } catch (NoSuchFieldException ignored) {}
            if (input1 != null) {
                String cur = (String) input1.get(searchBar);
                if (cur == null) cur = "";
                input1.set(searchBar, cur + text);
                LOG.info("Wrote '{}' to LP SearchBar.searchinput1 (field fallback)", text);
                return true;
            }
        } catch (Throwable t) {
            LOG.warn("LP SearchBar write failed: {}", t.toString());
        }
        return false;
    }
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
                                LOG.info("Commit screen: {}", currentScreen.getClass().getName());

                                // Method 1: Find focused/visible GuiTextField directly via
                                // reflection and write text at the caret (chat, creative
                                // search, anvil rename, sign, command block, AE2 terminals,
                                // and the NEI search field with its caret restore).
                                // This is the RELIABLE path and gives us caret control.
                                if (tryWriteToFocusedTextField(currentScreen, text)) {
                                    clearLwjgl3ifyTextBuffer();
                                    LOG.info("Direct write succeeded for '{}'", text);
                                    return;
                                }

                                // Method 2: Vanilla writable book (书与笔 / 记事本).
                                // GuiScreenBook does not use a GuiTextField, so we have to
                                // append the committed text to the current page directly.
                                if (tryWriteToBook(currentScreen, text)) {
                                    clearLwjgl3ifyTextBuffer();
                                    LOG.info("Book page write succeeded for '{}'", text);
                                    return;
                                }

                                // Method 3: Broadcast through lwjgl3ify InputEvents.
                                // Dispatches to any KeyboardListener on the current screen
                                // (modularui2 text fields, etc.) and to registered listeners.
                                if (tryLwjgl3ifyInjectTextEvent(text)) {
                                    LOG.info("InputEvents.injectTextEvent dispatched '{}'", text);
                                    return;
                                }

                                // Method 4: Legacy lwjgl3ify TextFieldHandler buffer path
                                // (only used when the focused GuiTextField was not found by
                                // our own reflection scan).
                                tryLwjgl3ifyTextFieldHandler(text);

                                // If we couldn't find any supported input control, the
                                // screen doesn't support IME text injection. Don't force it.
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
                    // If no text field is focused (e.g. an inventory screen is
                    // open), do NOT let this callback re-show the 中/英
                    // indicator; OverlayScreen.draw() also forces it off every
                    // frame as a second line of defense.
                    if (ClientProxy.Screen.isOverlayHidden()) {
                        ClientProxy.Screen.WInputMode.setActive(false);
                        return;
                    }
                    ClientProxy.Screen.WInputMode.setMode(arg0);
                    // When switching back to AlphaNumeric (English), clear any
                    // leftover composition / candidate widgets so they never
                    // cover text that was already typed.
                    if (arg0 == InputMode.AlphaNumeric) {
                        ClientProxy.Screen.PreEdit.setContent(null, -1);
                        ClientProxy.Screen.CandidateList.setContent(null, -1);
                    }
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
