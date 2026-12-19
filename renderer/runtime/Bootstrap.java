package dev.voxyquest.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.jar.JarFile;
import java.util.Properties;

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

    private static int initialize() throws Exception {
        var names = new Properties();
        try (var input = Bootstrap.class.getResourceAsStream("/client.properties")) {
            names.load(input);
        }
        for (String step : new String[]{"version","bootstrap"}) {
            var type = Class.forName(names.getProperty(step));
            type.getMethod(names.getProperty(step+"Member")).invoke(null);
        }
        var registries = Class.forName(names.getProperty("registries"));
        var blocks = (Iterable<?>)registries.getField(names.getProperty("registriesMember")).get(null);
        int count = 0;
        for (var block : blocks) if (block != null) count++;
        if (count != 1166) throw new IllegalStateException("Unexpected 1.21.11 registry size: "+count);
        var loader = ClassLoader.getSystemClassLoader();
        Class.forName(names.getProperty("game"), false, loader);
        Class.forName(names.getProperty("title"), false, loader);
        new Overworld(names).generate();
        return count;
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
            int count = initialize();
            return "PASS  Java 21 · Minecraft 1.21.11 bootstrap · "+count+" blocks registered · GLES passed";
        } catch (Throwable failure) {
            failure.printStackTrace();
            while (failure.getCause()!=null && failure.getCause()!=failure) failure=failure.getCause();
            return failure.toString();
        }
    }
}
