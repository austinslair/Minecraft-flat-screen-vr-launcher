package dev.voxyquest.tests;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.Properties;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** Runs only in the disposable Xvfb desktop session. */
final class WorldProbe {
    private final Executor game;
    private final Properties names;
    private final Rectangle bounds;
    private final Robot robot;

    WorldProbe(Executor game, Properties names, Rectangle bounds) throws Exception {
        this.game=game;
        this.names=names;
        this.bounds=bounds;
        robot=new Robot();
    }

    private <T> T render(Callable<T> task) throws Exception {
        var result=new FutureTask<>(task);
        game.execute(result);
        return result.get(45,TimeUnit.SECONDS);
    }

    private void capture(String name) throws Exception {
        ImageIO.write(robot.createScreenCapture(bounds),"png",Path.of(name+".png").toFile());
    }

    private void play() throws Exception {
        // Center of Play Demo World in the pinned 854 x 480 test window.
        robot.mouseMove(bounds.x+bounds.width/2,bounds.y+bounds.height/2-4);
        Thread.sleep(300);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        Thread.sleep(200);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        var mc=game.getClass();
        var level=mc.getField(names.getProperty("level"));
        var player=mc.getField(names.getProperty("player"));
        var screen=mc.getField(names.getProperty("screen"));
        var overlay=mc.getMethod(names.getProperty("getOverlay"));
        String last="";
        long ready=0;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(210);
        while (System.nanoTime()<deadline) {
            Thread.sleep(500);
            String state=render(()->{
                Object ui=screen.get(game);
                if(ui!=null) return ui.getClass().getName();
                return level.get(game)!=null && player.get(game)!=null && overlay.invoke(game)==null
                        ? "playing":"loading";
            });
            if (!state.equals(last)) {
                System.out.println("Demo state "+state);
                if (state.equals(names.getProperty("demo"))) {
                    robot.keyPress(KeyEvent.VK_ESCAPE);
                    Thread.sleep(150);
                    robot.keyRelease(KeyEvent.VK_ESCAPE);
                }
                last=state;
            }
            if (!state.equals("playing")) { ready=0; continue; }
            if (ready==0) ready=System.nanoTime();
            if(System.nanoTime()-ready>TimeUnit.SECONDS.toNanos(6)) return;
        }
        throw new AssertionError("Demo world failed to open: "+last);
    }

    private double[] position() throws Exception {
        return render(()->{
            Object player=game.getClass().getField(names.getProperty("player")).get(game);
            if(player==null || game.getClass().getField(names.getProperty("screen")).get(game)!=null)
                throw new IllegalStateException("Gameplay interrupted");
            return new double[]{(double)player.getClass().getMethod(names.getProperty("getX")).invoke(player),
                                (double)player.getClass().getMethod(names.getProperty("getZ")).invoke(player)};
        });
    }
    void run() throws Exception {
        try {
            play();
            capture("spawn");
            // The client switched targets during world load. Bind the current one.
            int spawn=render(()->TitleFrame.verify(game,names));
            Files.writeString(Path.of("timings.txt"),"Minecraft 1.21.11 demo, Xvfb / Mesa CPU rendering, 854x480. GLFW swap intervals including two 256x256 panel draws. No headset.\n");
            double[] start=position();
            render(()->{FrameTimes.begin();return null;});
            Thread.sleep(12000);
            FrameTimes.report("standing",render(FrameTimes::end));
            render(()->{FrameTimes.begin();return null;});
            robot.keyPress(KeyEvent.VK_W);
            robot.keyPress(KeyEvent.VK_SPACE);
            try { Thread.sleep(15000); }
            finally {
                robot.keyRelease(KeyEvent.VK_SPACE);
                robot.keyRelease(KeyEvent.VK_W);
            }
            FrameTimes.report("moving",render(FrameTimes::end));
            var end=position();
            double distance=Math.hypot(start[0]-end[0],start[1]-end[1]);
            Files.writeString(Path.of("timings.txt"),"Horizontal displacement: "+distance+" blocks\n",StandardOpenOption.APPEND);
            if (!(distance>0.5)) throw new AssertionError("No verified movement");
            int moved=render(()->TitleFrame.verify(game,names));
            if (moved==spawn) throw new AssertionError("World image did not change");
            capture("world");
            var atlas=render(()->SectionProbe.atlas(game));
            SectionProbe.verify(atlas);
        } catch(Throwable error) {
            capture("failure");
            throw error;
        } finally {
            render(()->{FrameTimes.end();TitleFrame.close();return null;});
        }
    }
}
