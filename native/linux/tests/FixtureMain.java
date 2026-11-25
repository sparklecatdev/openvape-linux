import java.io.File;
import net.minecraft.launchwrapper.LaunchClassLoader;

public final class FixtureMain {
    public static void main(String[] args) throws Exception {
        LaunchClassLoader loader = new LaunchClassLoader(new java.net.URL[] {
                new File(args[0]).toURI().toURL() });
        Thread.currentThread().setName("Client thread");
        Thread.currentThread().setContextClassLoader(loader);
        System.out.println("FIXTURE_READY");
        loader.loadClass("net.minecraft.client.Minecraft").getMethod("loop").invoke(null);
    }
}
