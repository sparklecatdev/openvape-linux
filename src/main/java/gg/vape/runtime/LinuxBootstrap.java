package gg.vape.runtime;

import java.lang.reflect.Method;

/** Forge 1.8.9 / Java 8 only. No game startup on the Attach Listener thread. */
public final class LinuxBootstrap {
    private LinuxBootstrap() {}

    public static void validateRuntime() {
        if (!"Linux".equals(System.getProperty("os.name")) ||
                !"1.8".equals(System.getProperty("java.specification.version")) ||
                !"64".equals(System.getProperty("sun.arch.data.model")))
            throw new IllegalStateException("Requires Linux x86_64 / Java 8");
    }

    public static void validate() throws Exception {
        validateRuntime();
        Class<?> forge = Class.forName("net.minecraftforge.common.ForgeVersion");
        if (!"1.8.9".equals(forge.getField("mcVersion").get(null)))
            throw new IllegalStateException("Requires Forge Minecraft 1.8.9");
    }

    private static Method method(Class<?> type, String srg, String dev, Class<?>... parameters)
            throws NoSuchMethodException {
        try { return type.getMethod(srg, parameters); }
        catch (NoSuchMethodException absent) { return type.getMethod(dev, parameters); }
    }

    public static void schedule() throws Exception {
        validate();
        Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft");
        Object game = method(minecraft, "func_71410_x", "getMinecraft").invoke(null);
        Method queue = method(minecraft, "func_152344_a", "addScheduledTask", Runnable.class);
        queue.invoke(game, new Runnable() {
            public void run() {
                Thread thread = Thread.currentThread();
                ClassLoader previous = thread.getContextClassLoader();
                thread.setContextClassLoader(LinuxBootstrap.class.getClassLoader());
                try {
                    NativeBridge.start();
                    LinuxInputBridge.install();
                    System.err.println("[Vape421 Linux] NativeBridge.start and input hooks completed");
                } catch (Throwable error) {
                    System.err.println("[Vape421 Linux] Bootstrap failed; restart the test instance");
                    error.printStackTrace();
                } finally {
                    thread.setContextClassLoader(previous);
                }
            }
        });
    }
}
