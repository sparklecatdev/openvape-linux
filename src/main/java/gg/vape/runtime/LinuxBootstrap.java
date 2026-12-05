package gg.vape.runtime;

import java.lang.reflect.Method;

/** Validates the Linux mod runtime and schedules startup for the legacy attach path. */
public final class LinuxBootstrap {
    private LinuxBootstrap() {}

    public static void validateRuntime() {
        String architecture = System.getProperty("os.arch");
        if (!"Linux".equals(System.getProperty("os.name"))
                || !("amd64".equals(architecture) || "x86_64".equals(architecture))
                || !"64".equals(System.getProperty("sun.arch.data.model"))) {
            throw new IllegalStateException("OpenVape requires Linux x86_64");
        }
        String javaVersion = System.getProperty("java.specification.version");
        if (isForgeCompat()) {
            if (javaVersion.startsWith("1.") || Integer.parseInt(javaVersion) < 25) {
                throw new IllegalStateException("OpenVape with ForgeCompat requires Java 25 or newer");
            }
        } else if (!"1.8".equals(javaVersion)) {
            throw new IllegalStateException("OpenVape with Forge 1.8.9 requires Java 8");
        }
    }

    public static boolean isForgeCompat() {
        return ForgeCompatRuntime.PRESENT;
    }

    private static final class ForgeCompatRuntime {
        private static final boolean PRESENT =
                LinuxBootstrap.class.getClassLoader().getResource(
                        "org/polyfrost/forgecompat/ForgeCompat.class") != null;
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
