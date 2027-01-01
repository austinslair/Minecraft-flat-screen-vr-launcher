package voxybridge;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/**
 * Runs ViaProxy with Geyser beside the game, in the same Java. ViaProxy translates between the newest
 * Minecraft, which Geyser speaks, and this one. Both come from their makers when a world is first opened.
 */
final class Translator {
    private static final String VIAPROXY = "https://github.com/ViaVersion/ViaProxy/releases/download/v3.5.1/ViaProxy-3.5.1.jar";
    private static final String GEYSER = "https://download.geysermc.org/v2/projects/geyser/versions/2.13.0/builds/1361/downloads/viaproxy";
    private static final String VIAPROXY_SUM = "@VIAPROXY@", GEYSER_SUM = "@GEYSER@";
    private static Object config;

    /** Starts it once. Later worlds only change where it leads. */
    static synchronized void open(Path game, int port, java.util.function.Consumer<String> tell) throws Exception {
        var world = new InetSocketAddress("127.0.0.1", port);
        if (config != null) {
            config.getClass().getMethod("setTargetAddress", SocketAddress.class).invoke(config, world);
            return;
        }

        Path folder = Files.createDirectories(game.resolve("bedrock")), plugins = Files.createDirectories(folder.resolve("plugins"));
        Path extensions = Files.createDirectories(plugins.resolve("Geyser/extensions")), proxy = folder.resolve("ViaProxy.jar");
        if (!Files.exists(proxy) || !Files.exists(plugins.resolve("Geyser.jar"))) tell.accept("Getting Geyser and ViaProxy, about 100 MB. This is only needed once.");
        get(VIAPROXY, VIAPROXY_SUM, proxy);
        get(GEYSER, GEYSER_SUM, plugins.resolve("Geyser.jar"));
        Extensions.copy(game.resolve("mods"), extensions);
        try (InputStream own = Translator.class.getResourceAsStream("/voxylan.jar")) {
            Files.copy(own, extensions.resolve("voxylan.jar"), StandardCopyOption.REPLACE_EXISTING);
        }
        Path looks = folder.resolve("looks.zip");
        System.getProperties().put("voxybridge.looks", net.minecraft.client.Minecraft.getInstance().submit(() -> {
            try { return new ArrayList<>(Looks.make(looks)); } catch (Throwable error) { error.printStackTrace(); return new ArrayList<String>(); }
        }).get());
        System.setProperty("voxybridge.pack", looks.toString());
        Path settings = plugins.resolve("Geyser/config.yml");
        // The game lets in who comes from this device, see Login. Geyser still checks the login of every Bedrock player.
        if (!Files.exists(settings)) Files.writeString(settings, "java:\n  auth-type: offline\nmotd:\n  passthrough-motd: false\nenable-metrics: false\nnotify-on-new-bedrock-update: false\n");

        // What ViaProxy's own start does, except that it expects a program of its own.
        tell.accept("Starting the translator for Bedrock players.");
        URL[] jar = {proxy.toUri().toURL()};
        ClassLoader above = ClassLoader.getPlatformClassLoader();
        var first = new URLClassLoader(jar, above);
        String transform = "net.lenni0451.classtransform.";
        Class<?> provider = first.loadClass(transform + "utils.tree.IClassProvider"), managerType = first.loadClass(transform + "TransformerManager");
        Object manager = managerType.getConstructor(provider).newInstance(first.loadClass(transform + "additionalclassprovider.GuavaClassPathProvider").getConstructor(ClassLoader.class).newInstance(first));
        managerType.getMethod("addTransformerPreprocessor", first.loadClass(transform + "transformer.IAnnotationHandlerPreprocessor"))
            .invoke(manager, first.loadClass(transform + "mixinstranslator.MixinsTranslator").getConstructor().newInstance());
        managerType.getMethod("addTransformer", String.class).invoke(manager, "net.raphimc.viaproxy.injection.mixins.**");
        // Java's own classes, and those that change others as they load, have to be the same on both sides.
        var shared = new ClassLoader(above) {
            @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                if (name.startsWith("net.lenni0451.classtransform.") || name.startsWith("org.objectweb.asm.")) return first.loadClass(name);
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> priority = first.loadClass(transform + "utils.loader.EnumLoaderPriority");
        var loader = (ClassLoader) first.loadClass(transform + "utils.loader.InjectionClassLoader").getConstructor(managerType, ClassLoader.class, URL[].class).newInstance(manager, shared, jar);
        loader.getClass().getMethod("setPriority", priority).invoke(loader, priority.getField("PARENT_FIRST").get(null));
        Class<?> main = loader.loadClass("net.raphimc.viaproxy.ViaProxy");
        PrintStream out = System.out, err = System.err;
        // Where ViaProxy keeps its files. It only asks for this while it starts.
        // Its own settings also write down every packet.
        Path logs = folder.resolve("log4j2.xml");
        Files.writeString(logs, "<Configuration><Appenders><RollingRandomAccessFile name=\"F\" fileName=\"" + folder.resolve("logs/latest.log") + "\" filePattern=\"" + folder.resolve("logs/old-%i.log")
            + "\"><PatternLayout pattern=\"[%d{HH:mm:ss}] [%t/%level] (%logger{1}) %msg{nolookups}%n\"/><Policies><OnStartupTriggeringPolicy/><SizeBasedTriggeringPolicy size=\"2MB\"/></Policies><DefaultRolloverStrategy max=\"1\"/>"
            + "</RollingRandomAccessFile></Appenders><Loggers><Root level=\"info\"><AppenderRef ref=\"F\"/></Root></Loggers></Configuration>");
        String usual = System.setProperty("log4j2.configurationFile", logs.toUri().toString());
        String here = System.setProperty("user.dir", folder.toString());
        var failed = new Throwable[1];
        // Its start does not return.
        var run = new Thread(() -> {
            try {
                main.getMethod("injectedMain", String.class, String[].class).invoke(null, "VoxyQuest", new String[] {"cli", "--bind-address", "127.0.0.1:25570",
                    "--target-address", "127.0.0.1:" + port, "--backend-version", "@VERSION@"});
            } catch (Throwable error) {
                failed[0] = error;
            }
        }, "ViaProxy");
        run.setDaemon(true);
        run.setPriority(Thread.MIN_PRIORITY);
        run.setContextClassLoader(loader);
        run.start();
        try {
            // Set by voxylan/Lan.java once Bedrock players can find the world.
            for (int wait = 0; System.getProperty("voxybridge.state") == null; wait++) {
                if (failed[0] != null) throw new IOException("The translator did not start", failed[0]);
                if (wait == 900) throw new IOException("Geyser did not start within three minutes");
                Thread.sleep(200);
            }
        } finally {
            System.setProperty("user.dir", here);
            if (usual == null) System.clearProperty("log4j2.configurationFile"); else System.setProperty("log4j2.configurationFile", usual);
            System.setOut(out);
            System.setErr(err);
        }
        String state = System.getProperty("voxybridge.state");
        if (!state.equals("ready")) throw new IOException(state);
        config = main.getMethod("getConfig").invoke(null);
    }

    private static void get(String from, String sum, Path to) throws Exception {
        if (Files.exists(to) && sum(to).equals(sum)) return;
        Path part = to.resolveSibling(to.getFileName() + ".part");
        var connection = (HttpURLConnection) URI.create(from).toURL().openConnection();
        connection.setRequestProperty("User-Agent", "generic-client/1.0");
        connection.setConnectTimeout(20_000);
        connection.setReadTimeout(60_000);
        try (InputStream in = connection.getInputStream()) {
            Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
        }
        if (!sum(part).equals(sum)) throw new IOException("Unexpected file from " + URI.create(from).getHost());
        Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String sum(Path file) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] part = new byte[1 << 16];
            for (int read; (read = in.read(part)) > 0;) digest.update(part, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
