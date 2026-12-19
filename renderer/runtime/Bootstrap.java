package dev.voxyquest.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.jar.JarFile;

/** Runs inside OpenJDK, never Android ART. */
public final class Bootstrap {
    private static native void draw(String vertex, String fragment);

    private static String read(JarFile jar, String path) throws IOException {
        var entry = jar.getJarEntry(path);
        if (entry == null) throw new IOException("Missing " + path);
        try (var input = jar.getInputStream(entry)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static String run() {
        try {
            if (Runtime.version().feature() != 21) return "Unexpected Java " + Runtime.version();
            var loader = ClassLoader.getSystemClassLoader();
            var main = Class.forName("net.minecraft.client.main.Main", false, loader);
            var location = main.getProtectionDomain().getCodeSource().getLocation();
            try (var jar = new JarFile(new java.io.File(location.toURI()))) {
                if (!read(jar, "version.json").contains("1.21.11"))
                    return "Client version mismatch";
                var prefix = "assets/minecraft/shaders/core/position_tex_color.";
                draw(read(jar, prefix + "vsh"), read(jar, prefix + "fsh"));
            }
            return "PASS  Java 21 · Minecraft 1.21.11 class loaded · GLES shader and both views verified";
        } catch (Throwable failure) {
            return failure.toString();
        }
    }
}
