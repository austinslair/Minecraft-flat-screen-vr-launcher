package dev.voxyquest.tests;

import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** CI only. The signed client on disk remains unchanged. */
public final class TitleProbe {
    public static void premain(String args, Instrumentation vm) throws Exception {
        vm.addTransformer(new FrameTimes());
        vm.addTransformer(new SectionProbe());
        Thread.ofPlatform().daemon().start(() -> {
            try {
                observe(vm);
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.exit(1);
            }
        });
    }

    private static void observe(Instrumentation vm) throws Exception {
        var names = new Properties();
        try (var input = Files.newInputStream(Path.of("client.properties"))) {
            names.load(input);
        }
        // Let the game initialize its own classes on the render thread.
        while (!loaded(vm, names.getProperty("title"))) Thread.sleep(500);
        Class<?> mc = Class.forName(names.getProperty("client"));
        var screen = mc.getField(names.getProperty("screen"));
        var overlay = mc.getMethod(names.getProperty("getOverlay"));
        var stop = mc.getMethod(names.getProperty("stop"));
        var instance = mc.getMethod(names.getProperty("getInstance"));
        long readySince = 0;
        while (true) {
            Thread.sleep(250);
            Executor game = (Executor) instance.invoke(null);
            if (game == null) continue;
            var check = new FutureTask<>(() -> {
                Object active = screen.get(game);
                return active == null ? "none" : active.getClass().getName()
                    + (overlay.invoke(game) == null ? "" : " (loading)");
            });
            game.execute(check);
            String state = check.get(45, TimeUnit.SECONDS);
            if (!state.equals(names.getProperty("title"))) {
                readySince = 0;
                System.out.println("Client screen " + state);
                continue;
            }
            if (readySince == 0) readySince = System.nanoTime();
            if (System.nanoTime() - readySince < 3_000_000_000L) continue;
            System.out.println("Verified Minecraft 1.21.11 TitleScreen with no loading overlay");
            System.load(Path.of("libmesh.so").toAbsolutePath().toString());
            var samples = new java.util.HashSet<Integer>();
            for (int i = 0; i < 6; i++) {
                var frame = new FutureTask<>(() -> TitleFrame.verify(game, names));
                game.execute(frame);
                samples.add(frame.get(10, TimeUnit.SECONDS));
                Thread.sleep(350);
            }
            if (samples.size() < 2) throw new AssertionError("Frozen title panorama");
            System.out.println("Distinct live title frames " + samples.size());
            // Capture the displayed client window only in the isolated Xvfb test.
            var window = new FutureTask<>(() -> {
                var handle = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
                int[] x={0},y={0},w={0},h={0};
                org.lwjgl.glfw.GLFW.glfwGetWindowPos(handle,x,y);
                org.lwjgl.glfw.GLFW.glfwGetWindowSize(handle,w,h);
                return new java.awt.Rectangle(x[0],y[0],w[0],h[0]);
            });
            game.execute(window);
            System.setProperty("java.awt.headless","false");
            var screenshot = new java.awt.Robot().createScreenCapture(window.get(10,TimeUnit.SECONDS));
            javax.imageio.ImageIO.write(screenshot, "png", Path.of("Minecraft-1.21.11.png").toFile());
            Files.createFile(Path.of("title.ready"));
            new WorldProbe(game,names,window.get()).run();
            Files.createFile(Path.of("world.ready"));
            var close = new FutureTask<>(() -> stop.invoke(game));
            game.execute(close);
            close.get(10, TimeUnit.SECONDS);
            return;
        }
    }

    private static boolean loaded(Instrumentation vm, String name) {
        for (Class<?> type : vm.getAllLoadedClasses())
            if (type.getName().equals(name)) return true;
        return false;
    }
}
