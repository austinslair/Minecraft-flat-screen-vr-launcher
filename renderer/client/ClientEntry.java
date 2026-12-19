package dev.voxyquest.runtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** OpenJDK process only. Use an isolated official demo profile until account integration. */
public final class ClientEntry {
    private static void stage(String value) throws Exception {
        Files.writeString(Path.of("client-stage"),value);
        Files.writeString(Path.of("client-history"),value+"\n",java.nio.file.StandardOpenOption.CREATE,
                          java.nio.file.StandardOpenOption.APPEND);
        System.err.println("VoxyClient "+value);
    }
    public static String run(){
        try {
            var root=Path.of(System.getProperty("user.dir"));
            var game=Files.createDirectories(root.resolve("demo"));
            var assets=Files.createDirectories(root.resolve("assets"));
            var names=new Properties();
            try(var input=ClientEntry.class.getResourceAsStream("/client.properties")){
                names.load(input);
            }
            Files.deleteIfExists(root.resolve("client-history"));
            stage("Starting LWJGL core");
            var memory=Class.forName("org.lwjgl.system.MemoryUtil");
            var alloc=memory.getMethod("memAlloc",int.class);
            var free=memory.getMethod("memFree",java.nio.Buffer.class);
            var data=(java.nio.ByteBuffer)alloc.invoke(null,64);
            try{
                data.putLong(0,0x123456789abcdefL);
                if(!data.isDirect() || data.getLong(0)!=0x123456789abcdefL)
                    throw new IllegalStateException("Invalid JNI buffer");
            } finally { free.invoke(null,data); }
            stage("LWJGL core loaded");
            var main=Class.forName("net.minecraft.client.main.Main").getMethod("main",String[].class);
            String[] args={"--demo","--version","1.21.11","--username","VoxyTest","--accessToken","0",
                "--gameDir",game.toString(),"--assetsDir",assets.toString(),"--assetIndex",names.getProperty("assetIndex")};
            stage("Starting Minecraft 1.21.11 demo");
            main.invoke(null,(Object)args);
            stage("Minecraft client returned");
            return "Minecraft client returned";
        } catch(Throwable failure){
            failure.printStackTrace();
            Throwable cause=failure;
            while(cause.getCause()!=null && cause.getCause()!=cause) cause=cause.getCause();
            String error=cause.toString();
            try{stage(error);}catch(Exception ignored){}
            return error;
        }
    }
}
