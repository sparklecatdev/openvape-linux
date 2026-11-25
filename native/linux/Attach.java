import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Properties;

/** Small explicit-PID launcher. Never chooses a process automatically. */
public final class Attach {
    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !args[0].matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("Usage: Attach PID /absolute/libVape421Native.so probe|/absolute/payload.jar");
        }
        Object uid = Files.getAttribute(Paths.get("/proc/self"), "unix:uid");
        Object targetUid = Files.getAttribute(Paths.get("/proc", args[0]), "unix:uid");
        if (!uid.equals(targetUid) || ((Number)uid).longValue() == 0)
            throw new IllegalArgumentException("Run as the same non-root user as the target JVM");
        File library = new File(args[1]).getCanonicalFile();
        if (!new File(args[1]).isAbsolute() || !library.isFile())
            throw new IllegalArgumentException("Expected an absolute shared-library path");
        String options = args[2];
        if (!"probe".equals(options)) {
            File payload = new File(options).getCanonicalFile();
            if (!new File(options).isAbsolute() || !payload.isFile())
                throw new IllegalArgumentException("Expected an absolute payload JAR path");
            options = payload.toString();
        }
        Class<?> api = Class.forName("com.sun.tools.attach.VirtualMachine");
        Object vm = api.getMethod("attach", String.class).invoke(null, args[0]);
        try {
            Properties properties = (Properties)api.getMethod("getSystemProperties").invoke(vm);
            if (!"probe".equals(options) &&
                    (!"1.8".equals(properties.getProperty("java.specification.version")) ||
                    !"64".equals(properties.getProperty("sun.arch.data.model")) ||
                    !"Linux".equals(properties.getProperty("os.name"))))
                throw new IllegalArgumentException("Payload mode requires Linux and a 64-bit Java 8 target");
            api.getMethod("loadAgentPath", String.class, String.class).invoke(vm, library.toString(), options);
            System.out.println("probe".equals(options) ? "Probe completed; see target stderr." :
                    "Bootstrap queued. Success is reported separately in the game log.");
        } catch (InvocationTargetException error) {
            throw new RuntimeException("Attach failed: " + error.getCause(), error.getCause());
        } finally {
            api.getMethod("detach").invoke(vm);
        }
    }
}
