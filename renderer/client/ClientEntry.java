package dev.voxyquest.runtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import static org.lwjgl.glfw.GLFW.*;
import org.lwjgl.glfw.GLFWWindowSizeCallback;

/** OpenJDK process only. The account and game directory come only from the private launcher service. */
public final class ClientEntry {
    public static void stage(String value) throws Exception {
        Files.writeString(Path.of("client-stage"),value);
        Files.writeString(Path.of("client-history"),value+"\n",java.nio.file.StandardOpenOption.CREATE,
                          java.nio.file.StandardOpenOption.APPEND);
        System.err.println("VoxyClient "+value);
        time(value);
    }
    /**
     * A mod's thread may go on after the game has ended, like one that plays music. Java waits for
     * it, and after 15 seconds Minecraft takes that for a crash. So do what is left to do without
     * them. host.cpp knows the answer, and the app then ends this process.
     */
    private static String leftovers(){
        try{
            String names="";
            for(int i=0;i<20;i++){
                names=Thread.getAllStackTraces().keySet().stream().filter(t->!t.isDaemon() && t!=Thread.currentThread() && !t.getName().equals("DestroyJavaVM"))
                    .map(t->t.getName().replaceAll("[^\\w .-]","").replaceAll("(.{40}).+","$1")).sorted().distinct().limit(8).collect(java.util.stream.Collectors.joining(", "));
                if(names.isEmpty()) return "";
                Thread.sleep(100);
            }
            time("Still running after the game: "+names);
            Preload.vm.redefineModule(Object.class.getModule(),java.util.Set.of(),java.util.Map.of(),
                java.util.Map.of("java.lang",java.util.Set.of(ClientEntry.class.getModule())),java.util.Set.of(),java.util.Map.of());
            var hooks=Class.forName("java.lang.ApplicationShutdownHooks").getDeclaredMethod("runHooks");
            hooks.setAccessible(true);
            var last=new Thread(()->{try{hooks.invoke(null);}catch(ReflectiveOperationException failed){failed.printStackTrace();}},"Last things");
            last.setDaemon(true);
            last.start();
            last.join(8000);
            time("Ended without them"+(last.isAlive()?", and one task was not done":""));
            return LEFT;
        }catch(Exception | LinkageError failed){
            failed.printStackTrace();
            return "";
        }
    }
    private static final String LEFT=", with threads left";
    // Seconds since Java started. Fabric loads a second copy of this class, so
    // the start time lives in a system property.
    public static void time(String value) throws java.io.IOException {
        if(value.startsWith("GLES cache") || value.startsWith("GLES uniform") || value.startsWith("GLES sampler")) return;
        long begin=Long.getLong("voxy.begin",0);
        if(begin==0) System.setProperty("voxy.begin",Long.toString(begin=System.currentTimeMillis()));
        long ms=System.currentTimeMillis()-begin;
        Files.writeString(Path.of("client-timing"),ms/1000+"."+ms/100%10+" "+value+"\n",
            java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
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
    /** How much of the device's memory is still free, in MB, or -1. */
    public static long free(){
        try(var lines=Files.lines(Path.of("/proc/meminfo"))){
            return lines.filter(l->l.startsWith("MemAvailable:")).mapToLong(l->Long.parseLong(l.replaceAll("[^0-9]",""))/1024).findFirst().orElse(-1);
        }catch(java.io.IOException | RuntimeException hidden){return -1;}
    }
    /**
     * Android closes the whole game at once when the headset runs out of memory. Java meanwhile holds
     * on to what it cleaned up long ago, which can be more than a gigabyte. So when little is left,
     * clean up beside the game and give all of that back.
     */
    /** Says when and why Java stopped the game for more than 50 ms to clean up. */
    private static void stands(java.lang.management.GarbageCollectorMXBean bean){
        if(bean.getName().endsWith("Cycles") || !(bean instanceof javax.management.NotificationEmitter out)) return;
        try{out.addNotificationListener((said,own)->{
            try{
                var info=com.sun.management.GarbageCollectionNotificationInfo.from((javax.management.openmbean.CompositeData)said.getUserData());
                long took=info.getGcInfo().getDuration();
                if(took>50) time("Java stood still for "+took+" ms: "+info.getGcAction()+", "+info.getGcCause());
            }catch(java.io.IOException | RuntimeException hidden){}
        },null,null);}catch(RuntimeException without){}
    }
    private static void guardMemory(){
        var thread=new Thread(()->{
            var vm=Runtime.getRuntime();
            long least=Long.getLong("voxy.memoryLow",450);
            boolean own=false;
            for(var bean:java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()){
                own|=bean.getName().startsWith("Shenandoah");
                stands(bean);
            }
            for(int wait=1;;){
                try{Thread.sleep(wait*1000L);}catch(InterruptedException stop){return;}
                wait=1;
                long free=free(),held=vm.totalMemory()>>20;
                if(free<0) return;
                if(free>=least || held<1200) continue; // It starts with 1024 and keeps those.
                // Shenandoah gives it back by itself, see host.cpp. Asked for all at once it held on to
                // more until it was done, and on a headset the game stood still for 0.7 seconds.
                if(own){
                    try{time("Memory low, "+free+" MB free, Java has "+held+" MB");}catch(java.io.IOException full){}
                    wait=60;
                    continue;
                }
                System.gc();
                try{Thread.sleep(4000);}catch(InterruptedException stop){return;}
                long now=vm.totalMemory()>>20;
                // Not again and again when all of it is in use.
                wait=held-now<200?60:20;
                try{time("Memory low, "+free+" MB free. Java gave back "+(held-now)+" of "+held+" MB, "+free()+" MB free");}catch(java.io.IOException full){}
            }
        },"Memory guard");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }
    /**
     * On a computer the game starts inside of its own folder. Many mods count on that and open
     * "config/..." without saying where. This process starts in a folder that all instances of a
     * version share, so there these names lead to the instance that is about to run.
     */
    private static void gather(Path root,Path game){
        for(String name:new String[]{"config","mods","saves","resourcepacks","shaderpacks","screenshots","schematics","options.txt","servers.dat"}) try{
            Path here=root.resolve(name),there=game.resolve(name);
            if(!name.contains(".")) Files.createDirectories(there);
            if(Files.isSymbolicLink(here)) Files.delete(here);
            else if(Files.exists(here)){
                // Mods have left settings here. Bring what the instance does not have, and keep the rest.
                try(var all=Files.walk(here)){
                    for(Path from:all.filter(Files::isRegularFile).toList()){
                        Path to=there.resolve(here.relativize(from).toString()).normalize();
                        if(Files.exists(to)) continue;
                        Files.createDirectories(to.getParent());
                        Files.move(from,to);
                    }
                }
                Path old=root.resolve("old-"+name);
                for(int i=2;Files.exists(old);i++) old=root.resolve("old-"+name+"-"+i);
                if(Files.exists(here)) Files.move(here,old);
            }
            Files.createSymbolicLink(here,there);
        }catch(java.io.IOException failed){
            System.err.println("Could not connect "+name+": "+failed); // Everything but those mods still works.
        }
    }
    public static String run(String[] session){
        try {
            guardMemory();
            var root=Path.of(System.getProperty("user.dir"));
            Path game;
            if(session==null) game=Files.createDirectories(root.resolve("demo"));
            else{
                if(session.length!=6 || !("true".equals(session[5]) || "false".equals(session[5])))
                    throw new IllegalArgumentException("Invalid launcher session");
                game=Path.of(session[0]).toRealPath();
                if(!Files.isDirectory(game)) throw new IllegalArgumentException("Missing instance");
            }
            System.setProperty("voxy.game",game.toString());
            gather(root,game);
            var assets=Files.createDirectories(root.resolve("assets"));
            // Java has no desktop to draw on here. It keeps its first answer to this question, so ask
            // before a mod sets the property to false and AWT looks for its missing X11 library.
            System.setProperty("java.awt.headless","true");
            java.awt.GraphicsEnvironment.isHeadless();
            var names=new Properties();
            try(var input=ClientEntry.class.getResourceAsStream("/client.properties")){
                names.load(input);
            }
            Files.deleteIfExists(root.resolve("client-history"));
            // The system loader already owns bootstrap.jar. Giving Knot its manifest
            // also imports a second copy of Fabric's entrypoint API.
            StringBuilder cp=new StringBuilder(root.resolve("client.jar").toString());
            String loader=names.getProperty("loader"); // Forge or NeoForge, see forge/ForgeSetup.java. They have a list of their own.
            if(loader==null) try(var stream=ClientEntry.class.getResourceAsStream("/META-INF/MANIFEST.MF")){
                for(String path:new java.util.jar.Manifest(stream).getMainAttributes().getValue("Class-Path").split(" "))
                    if(!path.isEmpty()) cp.append(java.io.File.pathSeparator).append(root.resolve(path));
            }
            System.setProperty("java.class.path",cp.toString());
            String version=names.getProperty("minecraftVersion","1.21.11");
            var mods=new java.util.StringJoiner(java.io.File.pathSeparator);
            Path vivecraft=root.resolve("vivecraft.jar"); // The newest Minecraft may have none yet.
            if(Files.isRegularFile(vivecraft)) mods.add(vivecraft.toString());
            mods.add(root.resolve("voxyxr.jar").toString());
            // Mods may draw with desktop OpenGL. GlBridge then has to create its context.
            System.setProperty("org.lwjgl.opengl.explicitInit","true");
            try(var jars=Files.list(Files.createDirectories(game.resolve("mods")))){
                if("true".equals(names.getProperty("classic")) || jars.map(p->p.getFileName().toString()).anyMatch(n->!n.startsWith(".") && n.endsWith(".jar") && !n.equalsIgnoreCase("Vivecraft.jar")))
                    System.setProperty(ModHooks.ACTIVE,"true");
            }
            if(session!=null){
                if(!version.equals(session[1].replaceAll("-.*",""))) throw new IllegalArgumentException("Wrong instance version");
                // Select the official Vivecraft build in memory. Leave the launcher's
                // legacy Vivecraft and all user archives untouched on disk.
                System.setProperty("fabric.modsFolder",Files.createDirectories(root.resolve("managed-mods")).toString());
                try(var jars=Files.list(Files.createDirectories(game.resolve("mods")))){
                    for(Path jar:jars.sorted().toList()){
                        String name=jar.getFileName().toString();
                        if(name.startsWith(".") || !name.endsWith(".jar") || name.equalsIgnoreCase("Vivecraft.jar")
                           || !Files.isRegularFile(jar)) continue;
                        if(jar.toString().contains(java.io.File.pathSeparator)) throw new IllegalArgumentException("Unsupported mod path");
                        mods.add(jar.toString());
                    }
                }
            }
            // Sodium for older versions insists on the exact LWJGL release of that version. The app has 3.3.3 for all.
            if(System.getProperty("sodium.checks.issue2561")==null) System.setProperty("sodium.checks.issue2561","false");
            System.setProperty("fabric.addMods",mods.toString());
            // The launcher lists Sodium here when Voxy GLES draws the world. See Mods.resting.
            Path rest=game.resolve("voxyquest-resting");
            var resting=Files.isRegularFile(rest)?Files.readAllLines(rest).stream().filter(s->s.matches("[a-z][a-z0-9_-]{1,63}")).toList():java.util.List.<String>of();
            if(!resting.isEmpty()) System.setProperty("fabric.debug.disableModIds",String.join(",",resting));
            try(var jars=Files.list(game.resolve("mods"))){
                time("Mods: "+String.join(", ",jars.map(p->p.getFileName().toString()).filter(n->n.endsWith(".jar")).sorted().limit(80).toList())
                    +(resting.isEmpty()?"":". Resting: "+String.join(", ",resting)));
            }
            if(Boolean.getBoolean("voxy.quick")) time("Quick compiler, for playing in a window");
            System.setProperty("fabric.gameJarPath",root.resolve("client.jar").toString());
            var args=new java.util.ArrayList<String>();
            java.lang.reflect.Method main;
            if(loader!=null){
                var prepare=Class.forName("dev.voxyquest.runtime.ForgeSetup").getDeclaredMethod("prepare",Path.class,Path.class,Properties.class,java.util.List.class);
                main=(java.lang.reflect.Method)prepare.invoke(null,root,game,names,args);
                stage("Starting "+loader+" with Vivecraft 1.3.19");
            }else{
                stage(Files.isRegularFile(vivecraft)?"Starting Fabric Loader with Vivecraft 1.3.19":"Starting Fabric Loader");
                main=Class.forName("net.fabricmc.loader.impl.launch.knot.KnotClient").getMethod("main",String[].class);
            }
            boolean demo=session==null || Boolean.parseBoolean(session[5]);
            if(demo) args.add("--demo");
            java.util.Collections.addAll(args,"--version",version,"--gameDir",game.toString(),
                "--assetsDir",assets.toString(),"--assetIndex",names.getProperty("assetIndex"));
            if(version.startsWith("26.") && !version.startsWith("26.1")) java.util.Collections.addAll(args,"--graphicsBackend","opengl");
            // A world or server picked in the launcher. Only for this start.
            Path pick=game.resolve("voxyquest-open");
            if(Files.isRegularFile(pick)){
                String goal=Files.readString(pick);
                Files.delete(pick);
                String name=goal.substring(goal.indexOf(':')+1);
                boolean old=version.startsWith("1.18") || version.startsWith("1.19");
                if(goal.startsWith("world:") && !old && Files.isRegularFile(game.resolve("saves").resolve(name).resolve("level.dat")))
                    java.util.Collections.addAll(args,"--quickPlaySingleplayer",name);
                if(goal.startsWith("server:") && name.matches("[A-Za-z0-9][A-Za-z0-9._-]*(:[0-9]{1,5})?")){
                    if(!old) java.util.Collections.addAll(args,"--quickPlayMultiplayer",name);
                    else{
                        java.util.Collections.addAll(args,"--server",name.replaceAll(":.*",""));
                        if(name.contains(":")) java.util.Collections.addAll(args,"--port",name.replaceAll(".*:",""));
                    }
                }
            }
            if(session==null) java.util.Collections.addAll(args,"--username","VoxyTest","--accessToken","0");
            else{
                if(!demo && (session[2].isBlank() || !session[3].matches("[0-9a-fA-F]{32}") || session[4].isBlank()))
                    throw new IllegalStateException("Sign in again");
                java.util.Collections.addAll(args,"--username",session[2],"--uuid",session[3],
                    "--accessToken",session[4],"--userType","msa","--versionType","release");
            }
            if(version.equals("1.21.11")) Class.forName("io.netty.channel.unix.UnixChannel",false,ClientEntry.class.getClassLoader());
            stage("Starting Minecraft "+version+(demo?" demo":" instance"));
            main.invoke(null,(Object)args.toArray(String[]::new));
            stage("Minecraft client returned");
            return "Minecraft client returned"+leftovers();
        } catch(Throwable failure){
            if(session==null || Boolean.getBoolean("voxy.trace")) failure.printStackTrace();
            Throwable cause=failure;
            while(cause.getCause()!=null && cause.getCause()!=cause) cause=cause.getCause();
            String error=session==null?cause.toString():cause.getClass().getName()+" while launching instance";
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
