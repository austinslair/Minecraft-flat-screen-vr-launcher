package dev.voxyquest.runtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import static org.lwjgl.glfw.GLFW.*;
import org.lwjgl.glfw.GLFWWindowSizeCallback;

/** OpenJDK process only. Use an isolated official demo profile until account integration. */
public final class ClientEntry {
    public static void stage(String value) throws Exception {
        Files.writeString(Path.of("client-stage"),value);
        Files.writeString(Path.of("client-history"),value+"\n",java.nio.file.StandardOpenOption.CREATE,
                          java.nio.file.StandardOpenOption.APPEND);
        System.err.println("VoxyClient "+value);
    }
    private static void verifyEvents() throws Exception {
        glfwInitHint(GLFW_PLATFORM,GLFW_PLATFORM_NULL);
        if(!glfwInit()) throw new IllegalStateException("GLFW event initialization failed");
        if(Boolean.getBoolean("voxy.quest")) return; // Keep the null platform initialized for the real window.
        long window=0;
        try{
            if(glfwGetPlatform()!=GLFW_PLATFORM_NULL) throw new IllegalStateException("Unexpected window system");
            glfwWindowHint(GLFW_CLIENT_API,GLFW_NO_API);
            window=glfwCreateWindow(640,360,"VoxyQuest",0,0);
            if(window==0) throw new IllegalStateException("Event window creation failed");
            int[] size={0,0};
            try(var callback=GLFWWindowSizeCallback.create((handle,w,h)->{size[0]=w;size[1]=h;})){
                glfwSetWindowSizeCallback(window,callback);
                try {
                    glfwSetWindowSize(window,854,480);
                    glfwPollEvents();
                    if(size[0]!=854 || size[1]!=480) throw new IllegalStateException("Missing size callback");
                } finally {glfwSetWindowSizeCallback(window,null);}
            }
        } finally {
            if(window!=0) glfwDestroyWindow(window);
            glfwTerminate();
        }
        stage("GLFW event callback passed");
    }

    public static void initializePlatform() throws Exception {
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
            verifyEvents();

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
            // The system loader already owns bootstrap.jar. Giving Knot its manifest
            // also imports a second copy of Fabric's entrypoint API.
            StringBuilder cp=new StringBuilder(root.resolve("client.jar").toString());
            try(var stream=ClientEntry.class.getResourceAsStream("/META-INF/MANIFEST.MF")){
                for(String path:new java.util.jar.Manifest(stream).getMainAttributes().getValue("Class-Path").split(" "))
                    if(!path.isEmpty()) cp.append(java.io.File.pathSeparator).append(root.resolve(path));
            }
            System.setProperty("java.class.path",cp.toString());
            System.setProperty("fabric.addMods",root.resolve("vivecraft.jar")+java.io.File.pathSeparator+root.resolve("voxyxr.jar"));
            System.setProperty("fabric.gameJarPath",root.resolve("client.jar").toString());
            stage("Starting Fabric Loader with Vivecraft 1.3.19");
            var main=Class.forName("net.fabricmc.loader.impl.launch.knot.KnotClient").getMethod("main",String[].class);
            String version=names.getProperty("minecraftVersion","1.21.11");
            String[] args={"--demo","--version",version,"--username","VoxyTest","--accessToken","0",
                "--gameDir",game.toString(),"--assetsDir",assets.toString(),"--assetIndex",names.getProperty("assetIndex")};
            if(version.equals("1.21.11")) Class.forName("io.netty.channel.unix.UnixChannel",false,ClientEntry.class.getClassLoader());
            stage("Starting Minecraft "+version+" demo");
            main.invoke(null,(Object)args);
            stage("Minecraft client returned");
            return "Minecraft client returned";
        } catch(Throwable failure){
            failure.printStackTrace();
            Throwable cause=failure;
            while(cause.getCause()!=null && cause.getCause()!=cause) cause=cause.getCause();
            String error=cause.toString();
            for(var frame:cause.getStackTrace()){
                if(frame.getClassName().startsWith("java.")) continue;
                try{ stage("Frame "+frame.getClassName()+"."+frame.getMethodName()); }
                catch(Exception ignored){}
            }
            try{stage(error);}catch(Exception ignored){}
            return error;
        }
    }
}
