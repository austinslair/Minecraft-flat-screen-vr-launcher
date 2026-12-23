package dev.voxyquest.bench;

/** Starts the game like the app does. */
public final class Start {
    public static void main(String[] args){
        String game=java.nio.file.Path.of("game").toAbsolutePath().toString();
        System.err.println(dev.voxyquest.runtime.ClientEntry.run(new String[]{game,"26.3","Bench","00000000000000000000000000000001","none","false"}));
    }
}
