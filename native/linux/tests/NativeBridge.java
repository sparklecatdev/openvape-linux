package gg.vape.runtime;
import java.lang.reflect.Method;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Test double: never constructs Vape or starts its profile API. */
public final class NativeBridge {
    private static int keys, buttons;
    private static boolean started;
    public static native int scb(Class<?> type, byte[] bytes);
    public static native void smd(int mask, int message);
    public static native short gks(int key);
    public static native String gkn(long metadata);
    public static native int mvk(int key, int mode);
    public static native void cpy(String text);
    public static native byte[] gcb(Class<?> type);
    public static native byte[] gfb(String name);
    public static native void trs(int step);
    public static native Object inv(Method method, Object receiver, Object[] args);
    public static native String gat();
    public static native int dsv2(int a, String b, double c, double d, int e, float f);
    public static native int ss_2(String text);
    public static native int mfv2(int a, int b, String text);
    public static native void ss(String text);
    public static native void sce(String text);
    public static boolean om(int event, long first, long second) {
        if (event == 256 || event == 257) keys++;
        if (event == 513 || event == 514) buttons++;
        return event == 256 || event == 513; // Cancel presses, allow releases.
    }
    public static void wh(long handle) {}
    public static void start() throws Exception {
        check("Client thread".equals(Thread.currentThread().getName()), "game-thread scheduling");
        check("0".equals(gat()), "standalone token");
        check(gcb(NativeBridge.class).length > 4, "class capture");
        check(gfb("gg/vape/runtime/NativeBridge.class").length > 4, "resource lookup");
        check(mvk(65, 0) == 30 && mvk(30, 3) == 65, "key translation");
        check("A".equals(gkn(30L << 16)), "key name");
        check(gks(65) == 256 && gks(1) == 256, "key/button state");
        check(((Integer)inv(String.class.getMethod("length"), "abc", new Object[0])) == 3,
                "nonvirtual method invocation");
        try { smd(1, 513); throw new AssertionError("synthetic mouse should fail explicitly"); }
        catch (UnsupportedOperationException expected) {}
        started = true;
    }
    public static void verify() {
        check(started, "start completed");
        check(keys == 2 && buttons == 2, "both event streams delivered");
        check(Keyboard.gameEvents == 1 && Mouse.gameEvents == 1, "canceled events consumed; releases retained");
    }
    private static void check(boolean condition, String context) {
        if (!condition) throw new AssertionError(context);
    }
}
