package gg.vape.runtime;

import gg.vape.input.KeyboardCodeUtil;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.ByteArrayInputStream;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.CtMethod;
import javassist.LoaderClassPath;
import javassist.expr.ExprEditor;
import javassist.expr.MethodCall;
import javassist.CannotCompileException;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/** Experimental in-window LWJGL 2 input; no X11-global input or Win32 hooks. */
public final class LinuxInputBridge {
    private static boolean installed;
    private static boolean focused;
    private LinuxInputBridge() {}

    private static int legacyKey(int virtualKey) {
        for (int key = 1; key < 256; ++key)
            if (KeyboardCodeUtil.convertLegacyKeyCode(key) == virtualKey) return key;
        return 0;
    }

    public static short keyState(int virtualKey) {
        if (!Display.isCreated() || !Display.isActive()) return 0;
        int button = virtualKey == 1 ? 0 : virtualKey == 2 ? 1 :
                virtualKey == 4 ? 2 : virtualKey == 5 ? 3 : virtualKey == 6 ? 4 : -1;
        if (button >= 0) return (short)(Mouse.isCreated() && button < Mouse.getButtonCount() &&
                Mouse.isButtonDown(button) ? 0x100 : 0);
        if (!Keyboard.isCreated()) return 0;
        if (virtualKey == 16) return (short)(Keyboard.isKeyDown(42) || Keyboard.isKeyDown(54) ? 0x100 : 0);
        if (virtualKey == 17) return (short)(Keyboard.isKeyDown(29) || Keyboard.isKeyDown(157) ? 0x100 : 0);
        if (virtualKey == 18) return (short)(Keyboard.isKeyDown(56) || Keyboard.isKeyDown(184) ? 0x100 : 0);
        int key = legacyKey(virtualKey);
        return (short)(key != 0 && Keyboard.isKeyDown(key) ? 0x100 : 0);
    }

    private static int scanToLegacy(int scan) {
        return (scan & 0x7f) | ((scan & 0x100) != 0 ? 0x80 : 0);
    }

    public static int mapKey(int code, int mode) {
        if (mode == 0 || mode == 4) {
            int legacy = legacyKey(code);
            return (legacy & 0x7f) | (legacy >= 128 ? 0x100 : 0);
        }
        if (mode == 1 || mode == 3)
            return KeyboardCodeUtil.convertLegacyKeyCode(scanToLegacy(code));
        if (mode == 2) {
            if ((code >= 'A' && code <= 'Z') || (code >= '0' && code <= '9') || code == 32)
                return code;
            switch (code) {
                case 186: return ';'; case 187: return '='; case 188: return ',';
                case 189: return '-'; case 190: return '.'; case 191: return '/';
                case 192: return '`'; case 219: return '['; case 220: return '\\';
                case 221: return ']'; case 222: return '\''; default: return 0;
            }
        }
        return 0;
    }

    public static String keyName(long metadata) {
        String name = Keyboard.getKeyName(scanToLegacy((int)(metadata >>> 16) & 0x1ff));
        return name == null ? "Unknown" : name;
    }

    public static void copyText(String text) {
        if (text != null) Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(text), null);
    }

    public static void pollFocus() {
        boolean active = Display.isActive();
        if (active != focused) {
            focused = active;
            NativeBridge.om(active ? 7 : 8, 0, 0);
        }
    }

    public static boolean keyboardEvent() {
        int key = Keyboard.getEventKey();
        boolean down = Keyboard.getEventKeyState();
        int virtualKey = KeyboardCodeUtil.convertLegacyKeyCode(key);
        long metadata = ((long)(key & 0x7f) << 16) | (key >= 128 ? 0x1000000L : 0);
        boolean handled = virtualKey != 0 && NativeBridge.om(down ? 256 : 257, virtualKey, metadata);
        char character = Keyboard.getEventCharacter();
        if (down && character != 0) handled |= NativeBridge.om(258, character, metadata);
        return handled;
    }

    public static boolean mouseEvent() {
        long position = (Mouse.getEventX() & 0xffffL) |
                ((long)(Display.getHeight() - 1 - Mouse.getEventY()) & 0xffffL) << 16;
        boolean handled = NativeBridge.om(512, 0, position);
        int button = Mouse.getEventButton();
        boolean down = Mouse.getEventButtonState();
        if (button >= 0 && button <= 2) {
            int message = new int[] {513, 516, 519}[button] + (down ? 0 : 1);
            handled |= NativeBridge.om(message, 0, position);
        } else if (button == 3 || button == 4) {
            // KeyboardCodeUtil expects high word 2 for button 3, 1 for button 4.
            handled |= NativeBridge.om(down ? 523 : 524, (button == 3 ? 2L : 1L) << 16, position);
        }
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) handled |= NativeBridge.om(522, (wheel & 0xffffL) << 16, position);
        return handled;
    }

    public static synchronized void install() throws Exception {
        if (installed) return;
        final Class<?> game = Class.forName("net.minecraft.client.Minecraft");
        byte[] original = NativeBridge.gcb(game);
        if (original == null) throw new IllegalStateException("Unable to capture Minecraft bytecode");
        ClassPool pool = new ClassPool(false);
        pool.appendSystemPath();
        pool.insertClassPath(new LoaderClassPath(LinuxInputBridge.class.getClassLoader()));
        // The recovery rewrites Forge's resource routing during startup. Cache
        // our real class definition directly so the compiler can resolve this
        // callback even when LaunchClassLoader no longer serves its resource.
        byte[] helperBytes = NativeBridge.gcb(LinuxInputBridge.class);
        if (helperBytes == null) throw new IllegalStateException("Unable to capture Linux input helper bytecode");
        CtClass helper = pool.makeClass(new ByteArrayInputStream(helperBytes));
        CtClass type = pool.makeClass(new ByteArrayInputStream(original));
        try {
            CtMethod tick;
            try { tick = type.getDeclaredMethod("func_71407_l"); }
            catch (javassist.NotFoundException absent) { tick = type.getDeclaredMethod("runTick"); }
            final int[] sites = new int[2];
            // '#' forces a static class reference in Javassist. Minecraft has
            // an obfuscated class named 'gg', which otherwise shadows package gg.
            tick.insertBefore("{ gg.vape.runtime.LinuxInputBridge#pollFocus(); }");
            tick.instrument(new ExprEditor() {
                public void edit(MethodCall call) throws CannotCompileException {
                    if (!"next".equals(call.getMethodName()) || !"()Z".equals(call.getSignature())) return;
                    String callback;
                    if ("org.lwjgl.input.Keyboard".equals(call.getClassName())) {
                        sites[0]++; callback = "keyboardEvent";
                    } else if ("org.lwjgl.input.Mouse".equals(call.getClassName())) {
                        sites[1]++; callback = "mouseEvent";
                    } else return;
                    // Consume canceled events while leaving the rest of LWJGL's queue intact.
                    call.replace("{ $_ = $proceed($$); while ($_ && gg.vape.runtime.LinuxInputBridge"
                            + "#" + callback + "()) { $_ = $proceed($$); } }");
                }
            });
            if (sites[0] != 1 || sites[1] != 1)
                throw new IllegalStateException("Unexpected Forge input layout: keyboard=" + sites[0] + ", mouse=" + sites[1]);
            int result = NativeBridge.scb(game, type.toBytecode());
            if (result != 0) throw new IllegalStateException("Input class redefine failed: " + result);
            installed = true;
            initializeFocus();
        } finally {
            type.detach();
            helper.detach();
        }
    }

    public static void initializeFocus() {
        focused = Display.isActive();
        NativeBridge.wh(0); // Linux has no Win32 window handle.
        if (!focused) NativeBridge.om(8, 0, 0);
    }
}
