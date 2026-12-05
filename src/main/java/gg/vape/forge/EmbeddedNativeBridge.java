package gg.vape.forge;

import gg.vape.runtime.LinuxBootstrap;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/** Loads the bridge bundled in this mod; no external injector or agent needed. */
public final class EmbeddedNativeBridge {
    private static boolean loaded;
    private EmbeddedNativeBridge() {}

    public static synchronized void load() throws IOException {
        if (loaded) return;
        LinuxBootstrap.validateRuntime();
        Path directory = Files.createTempDirectory("openvape-forge189-",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        directory.toFile().deleteOnExit();
        Path library = directory.resolve("libVape421Native.so");
        library.toFile().deleteOnExit();
        try (InputStream input = EmbeddedNativeBridge.class.getResourceAsStream(
                "/native/linux-x86_64/libVape421Native.so")) {
            if (input == null) throw new IOException("Mod JAR is missing its Linux native bridge");
            Files.copy(input, library, StandardCopyOption.REPLACE_EXISTING);
        }
        System.load(library.toAbsolutePath().toString());
        loaded = true;
    }
}
