package dev.voxyquest.runtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

/**
 * Minecraft prepares textures, models and chunks on three threads here, so that playing stays
 * smooth and cool. A loading screen has no such needs. Use every core Android gives us there.
 */
public final class Workers {
    private static ForkJoinPool pool;
    private static int usual,most;
    private static Boolean now;
    private Workers(){}

    /** Render thread, or the startup thread before there is one. */
    public static synchronized void loading(boolean all){
        if(now!=null && now==all) return;
        try{
            if(pool==null && !find()) return; // Not started yet. The next frame asks again.
            now=all;
            if(most>usual) pool.setParallelism(all?most:usual);
        }catch(RuntimeException | java.io.IOException unknown){now=all;}
    }
    private static boolean find() throws java.io.IOException {
        Thread[] all=new Thread[Thread.activeCount()+32];
        int count=Thread.enumerate(all);
        for(int i=0;i<count;i++)
            if(all[i] instanceof ForkJoinWorkerThread worker && worker.getName().startsWith("Worker-Main") && worker.getPool()!=null) pool=worker.getPool();
        if(pool==null) return false;
        usual=pool.getParallelism();
        // The virtual machine is told about four cores. The headset may allow more.
        int cores=0;
        for(String line:Files.readAllLines(Path.of("/proc/self/status")))
            if(line.startsWith("Cpus_allowed:")) for(char c:line.substring(13).trim().toCharArray()) if(c!=',') cores+=Integer.bitCount(Character.digit(c,16));
        most=Math.min(6,Integer.getInteger("voxy.workers",cores-1));
        System.err.println("VoxyClient workers "+usual+", "+Math.max(usual,most)+" while loading");
        return true;
    }
}
