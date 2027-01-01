package dev.voxyquest.runtime;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import jdk.internal.org.objectweb.asm.*;

/**
 * Prepares Forge or NeoForge and finds its start. The game jar they need has Minecraft's code in it,
 * so the player's own copy is changed here, once, with the tools of the official installer.
 * install.py has worked out the steps already.
 */
final class ForgeSetup {
    private ForgeSetup(){}
    private static List<String> lines(String resource) throws IOException {
        try(var in=ForgeSetup.class.getResourceAsStream(resource)){return new String(in.readAllBytes(),"UTF-8").lines().toList();}
    }
    /**
     * The tools read and write their jars a few bytes at a time, each a call to Android, and compress
     * them as well as they can. That was most of the wait. They get buffers and compress quickly.
     */
    private static final class Quicker implements java.lang.instrument.ClassFileTransformer {
        private static final String OUT="java/util/zip/ZipOutputStream",JAR_OUT="java/util/jar/JarOutputStream",IN="java/util/zip/ZipInputStream",JAR_IN="java/util/jar/JarInputStream";
        @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,java.security.ProtectionDomain domain,byte[] bytes){
            if(name==null || !(name.startsWith("net/minecraftforge/") || name.startsWith("net/neoforged/"))) return null;
            var reader=new ClassReader(bytes);
            var writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    var out=super.visitMethod(flags,method,desc,sig,errors);
                    if(method.equals("<init>")) return out; // It may be the parent's constructor there.
                    return new MethodVisitor(Opcodes.ASM9,out){
                        @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                            boolean make=op==Opcodes.INVOKESPECIAL && call.equals("<init>");
                            boolean writes=make && (owner.equals(OUT) || owner.equals(JAR_OUT)) && args.equals("(Ljava/io/OutputStream;)V");
                            boolean reads=make && (owner.equals(IN) || owner.equals(JAR_IN)) && args.equals("(Ljava/io/InputStream;)V");
                            if(writes || reads){
                                String buffer="java/io/Buffered"+(writes?"Output":"Input")+"Stream";
                                super.visitTypeInsn(Opcodes.NEW,buffer);
                                super.visitInsn(Opcodes.DUP_X1);
                                super.visitInsn(Opcodes.SWAP);
                                super.visitLdcInsn(1<<18);
                                super.visitMethodInsn(Opcodes.INVOKESPECIAL,buffer,"<init>",args.replace(")","I)"),false);
                            }
                            super.visitMethodInsn(op,owner,call,args,iface);
                            if(writes){
                                super.visitInsn(Opcodes.DUP);
                                super.visitInsn(Opcodes.ICONST_1);
                                super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,OUT,"setLevel","(I)V",false);
                            }
                        }
                    };
                }
            },0);
            return writer.toByteArray();
        }
    }
    private static void install(Path root,String name,String made) throws Exception {
        Path marker=root.resolve("installed");
        // The build, and the size of what came out of it.
        Path game=root.resolve(made);
        String done=name+" "+(Files.isRegularFile(game)?Files.size(game):0);
        if(Files.isRegularFile(marker) && Files.isRegularFile(game) && Files.readString(marker).equals(done)) return;
        Files.deleteIfExists(marker);
        ClientEntry.stage("Installing "+name);
        try(var zip=new ZipFile(root.resolve("installer.jar").toFile())){
            for(var e:Collections.list(zip.entries())){
                if(e.isDirectory()) continue;
                Path to=e.getName().startsWith("maven/")?root.resolve("libraries").resolve(e.getName().substring(6)):
                    e.getName().startsWith("data/")?root.resolve("installer").resolve(e.getName()):null;
                if(to==null) continue;
                if(!to.normalize().startsWith(root)) throw new IOException("Unexpected file in the installer");
                Files.createDirectories(to.getParent());
                try(var in=zip.getInputStream(e)){Files.copy(in,to,StandardCopyOption.REPLACE_EXISTING);}
            }
        }
        var quicker=new Quicker();
        Preload.vm.addTransformer(quicker);
        // They also say what they do with every class. Errors still come through.
        var said=System.out;
        System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
        try{run(root,name);}
        finally{System.setOut(said);Preload.vm.removeTransformer(quicker);}
        if(!Files.isRegularFile(game)) throw new IOException(name+" could not be installed");
        Files.writeString(marker,name+" "+Files.size(game));
        // Java looked through its list of jars before this one was there, and does not look twice.
        // Instrumentation has a call for that, but its native half crashes in the Java for Android.
        // This is what it would end up in.
        var system=ClassLoader.getSystemClassLoader();
        Preload.vm.redefineModule(Object.class.getModule(),Set.of(),Map.of(),Map.of("jdk.internal.loader",Set.of(ForgeSetup.class.getModule())),Set.of(),Map.of());
        var append=system.getClass().getDeclaredMethod("appendToClassPathForInstrumentation",String.class);
        append.setAccessible(true);
        append.invoke(system,game.toString());
        ClientEntry.time(name+" is installed");
    }
    private static void run(Path root,String name) throws Exception {
        var before=Thread.currentThread().getContextClassLoader();
        int count=0;
        var steps=lines("/install.txt");
        for(String line:steps){
            ClientEntry.stage("Installing "+name+", step "+ ++count+" of "+steps.size());
            String[] step=line.replace("{root}",root.toString()).split("\t");
            var jars=new ArrayList<URL>();
            for(String jar:step[1].split(":")) jars.add(Path.of(jar).toUri().toURL());
            for(String arg:step) if(arg.startsWith(root+"/")) Files.createDirectories(Path.of(arg.split(":")[0]).getParent());
            try(var loader=new URLClassLoader(jars.toArray(URL[]::new),ClassLoader.getPlatformClassLoader())){
                Thread.currentThread().setContextClassLoader(loader);
                loader.loadClass(step[0]).getMethod("main",String[].class).invoke(null,(Object)Arrays.copyOfRange(step,2,step.length));
            }finally{Thread.currentThread().setContextClassLoader(before);}
        }
    }
    /**
     * Its settings, complete and without the loading window, which belongs to a desktop. There is one
     * window here, and the game makes it. See settings.py for why nothing may be missing.
     */
    private static void settle(Path game) throws IOException {
        Path file=Files.createDirectories(game.resolve("config")).resolve("fml.toml");
        var known=new LinkedHashMap<String,String>();
        for(String line:lines("/fml.txt")) known.put(line.substring(0,line.indexOf(" = ")),line);
        var top=new ArrayList<String>();
        var rest=new ArrayList<String>();
        for(String line:Files.isRegularFile(file)?Files.readAllLines(file):List.<String>of()){
            if(!rest.isEmpty() || line.startsWith("[")){rest.add(line);continue;}
            int at=line.indexOf('=');
            String key=at<0 || line.trim().startsWith("#")?"":line.substring(0,at).trim();
            // What the player set stays. Earlier versions of this app also wrote the window where it is not known.
            if(key.equals("earlyWindowControl")) continue;
            known.remove(key);
            top.add(line);
        }
        top.addAll(known.values());
        top.addAll(rest); // The sections come last.
        Files.write(file,top);
    }
    /** Files that the loader takes as mods beside those of the player. */
    private static void manage(Path root,String name) throws IOException {
        // Most look for them as in a Maven folder. For the other see ModFinder.
        for(String place:new String[]{"managed/voxyquest/"+name+"/1/"+name+"-1.jar","managed/mods/"+name+".jar"}){
            Path jar=root.resolve(name+".jar"),link=root.resolve(place);
            Files.createDirectories(link.getParent());
            Files.deleteIfExists(link);
            if(Files.isRegularFile(jar)) Files.createSymbolicLink(link,jar);
        }
    }
    static Method prepare(Path root,Path game,Properties names,List<String> args) throws Exception {
        install(root,names.getProperty("loader"),names.getProperty("patched"));
        settle(game);
        Files.copy(root.resolve("bootstrap.jar"),root.resolve("voxyquest-runtime.jar"),StandardCopyOption.REPLACE_EXISTING);
        manage(root,"vivecraft");manage(root,"voxyxr");
        System.setProperty("voxy.managed",root.resolve("managed/mods").toString());
        var path=new StringJoiner(java.io.File.pathSeparator);
        for(String jar:lines("/classpath.txt")) path.add(root.resolve(jar).toString());
        System.setProperty("java.class.path",path.toString());
        for(String arg:names.getProperty("arguments").split("\t")) args.add(arg.replace("{root}",root.toString()));
        return Class.forName(names.getProperty("mainClass")).getMethod("main",String[].class);
    }
}
