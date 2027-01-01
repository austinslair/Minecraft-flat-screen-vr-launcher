package dev.voxyquest.runtime;

import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import jdk.internal.org.objectweb.asm.*;

/**
 * Loading Minecraft's classes takes most of the startup, on one thread. Remember which
 * classes the last start used, and load them on the other cores a little ahead of the game.
 * Nothing is initialized here, so the game still runs its own code in its own order.
 *
 * Fabric asks Mixin about every class while it holds the lock of that class, and Mixin has
 * one lock for everything and loads classes itself. Two threads can then wait for each other.
 * So only classes without mixins are loaded here. They skip Mixin, which would return them
 * unchanged, and each waits until all its parents need Mixin no more. The list is from the
 * last start, and a mod may have changed since. So a class that asks for anything else while
 * it loads is given up here, before this thread waits for a lock. The game loads it later.
 */
public final class Preload {
    static final String MENU="voxy.menu",DELEGATE="net/fabricmc/loader/impl/launch/knot/KnotClassDelegate";
    static volatile Instrumentation vm;
    private static final ConcurrentLinkedQueue<String> order=new ConcurrentLinkedQueue<>();
    private static final Set<String> seen=ConcurrentHashMap.newKeySet(),plain=ConcurrentHashMap.newKeySet();
    private static volatile boolean patched;
    private static boolean begun;
    private static Path file;
    private record Entry(String name,String[] parents){}
    private static Map<String,Entry> known=Map.of();
    // The same goes for Forge and NeoForge, where Mixin sees every class at another place. See
    // aside. A list for the first start comes with the app.
    static boolean forge;
    private Preload(){}

    static byte[] patch(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,0);
        int[] found={0,0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                MethodVisitor out=super.visitMethod(flags,method,desc,sig,errors);
                if(method.equals("loadClass") && desc.equals("(Ljava/lang/String;Z)Ljava/lang/Class;")) return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitCode(){
                        super.visitCode();
                        found[1]++;
                        super.visitVarInsn(Opcodes.ALOAD,1);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Preload","enter","(Ljava/lang/String;)V",false);
                    }
                };
                if(!method.equals("getPostMixinClassByteArray") || !desc.startsWith("(Ljava/lang/String;")) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                        super.visitMethodInsn(op,owner,call,descriptor,iface);
                        if(!call.equals("canTransformClass") || !descriptor.equals("(Ljava/lang/String;)Z")) return;
                        found[0]++;
                        super.visitVarInsn(Opcodes.ALOAD,1);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Preload","mixin","(ZLjava/lang/String;)Z",false);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+1,locals);}
                };
            }
        },0);
        if(found[0]!=1 || found[1]!=1) return null; // Another Fabric Loader. Start without this.
        patched=true;
        return writer.toByteArray();
    }
    /** Fabric's question whether Mixin has to look at a class. */
    public static boolean mixin(boolean could,String name){
        if(!could || plain.contains(name)) return false;
        if(target()!=null) throw new NoClassDefFoundError(name);
        return true;
    }
    // Forge has this class twice. The one that watches belongs to Java's own loader.
    private static volatile java.lang.reflect.Method watching;
    /** Whether Mixin need not look at a class of Forge or NeoForge. Called in its place. */
    public static boolean aside(Object type){
        try{
            if(watching==null) watching=ClassLoader.getSystemClassLoader().loadClass("dev.voxyquest.runtime.Preload").getMethod("mixin",boolean.class,String.class);
            return !(boolean)watching.invoke(null,true,type.toString().replace('/','.').replaceAll("^L|;$",""));
        }catch(java.lang.reflect.InvocationTargetException given){
            if(given.getCause() instanceof Error e) throw e;
            throw new IllegalStateException(given);
        }catch(ReflectiveOperationException failed){throw new IllegalStateException(failed);}
    }
    static byte[] patchForge(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        int[] found={0,0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                // First the game asks whether Mixin wants a class at all, and then hands it over. Both take
                // Mixin's lock, while the thread has the lock of that class. Another thread in Mixin may
                // wait for just that one, such as a class of MixinExtras. So both are answered before.
                boolean asks=method.equals("handlesClass") && desc.startsWith("(Lorg/objectweb/asm/Type;") && desc.endsWith(")Ljava/util/EnumSet;");
                boolean gives=method.equals("processClass") && desc.endsWith("Lorg/objectweb/asm/Type;Ljava/lang/String;)Z");
                if(!asks && !gives) return out;
                found[asks?1:0]++;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitCode(){
                        super.visitCode();
                        var look=new Label();
                        super.visitVarInsn(Opcodes.ALOAD,asks?1:3);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Preload","aside","(Ljava/lang/Object;)Z",false);
                        super.visitJumpInsn(Opcodes.IFEQ,look);
                        if(asks){
                            super.visitLdcInsn(Type.getObjectType("cpw/mods/modlauncher/serviceapi/ILaunchPluginService$Phase"));
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"java/util/EnumSet","noneOf","(Ljava/lang/Class;)Ljava/util/EnumSet;",false);
                            super.visitInsn(Opcodes.ARETURN);
                        }else{
                            super.visitInsn(Opcodes.ICONST_0);
                            super.visitInsn(Opcodes.IRETURN);
                        }
                        super.visitLabel(look);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                        super.visitInsn(Opcodes.NOP);
                    }
                };
            }
        },0);
        if(found[0]!=1 || found[1]<1) return null; // Another Mixin. Start without this.
        patched=true;
        return writer.toByteArray();
    }
    /** Fabric is about to take the lock of this class. */
    public static void enter(String name){
        String target=target();
        if(target==null || name.equals(target) || name.startsWith("java.") || settled(name,0)) return;
        skipped.incrementAndGet();
        throw new NoClassDefFoundError(name);
    }
    private static final java.util.concurrent.atomic.AtomicInteger skipped=new java.util.concurrent.atomic.AtomicInteger(),ahead=new java.util.concurrent.atomic.AtomicInteger();
    /** One of the threads here, and the class that it loads. */
    private static final class Helper extends Thread{
        String target;
        Helper(Runnable job,String name){super(job,name);}
    }
    private static String target(){return Thread.currentThread() instanceof Helper h?h.target:null;}

    /** Every class that Fabric defines passes here, on the thread that loads it, after Mixin. */
    static void loaded(ClassLoader loader,String name,java.security.ProtectionDomain domain){
        name=name.replace('/','.');
        // Mixin also makes classes up, under the same names every time. They come from no
        // file, so only Mixin can load them.
        // Java gives them a source without a location.
        boolean made=made(name) || domain==null || domain.getCodeSource()==null || domain.getCodeSource().getLocation()==null;
        if(seen.add(name) && !made) order.add(name);
        if(name.equals("net.minecraft.client.main.Main")) begin(loader);
    }
    /** Mixin ends their names with $ and 32 hex digits. Lists of earlier versions have some. */
    private static boolean made(String name){
        int at=name.length()-33;
        if(at<1 || name.charAt(at)!='$') return false;
        for(int i=at+1;i<name.length();i++) if(Character.digit(name.charAt(i),16)<0) return false;
        return true;
    }
    private static synchronized void begin(ClassLoader loader){
        String folder=System.getProperty("voxy.game");
        if(begun || folder==null || !patched) return;
        begun=true;
        file=Path.of(folder,".voxy-classes");
        Path used=Path.of(folder,".voxy-classes-used"),trouble=Path.of(folder,".voxy-classes-trouble");
        List<Entry> start=new ArrayList<>(),world=new ArrayList<>();
        try{
            // A start with the list that never reached the menu left this file. Perhaps a mod
            // can not take it, so do without for 2, then 4, then 8 starts and so on.
            int failed=0,wait=0;
            if(Files.isRegularFile(trouble)){
                String[] f=Files.readString(trouble).trim().split(" ");
                failed=Integer.parseInt(f[0]);wait=Integer.parseInt(f[1]);
            }
            if(Files.deleteIfExists(used)){failed=Math.min(failed+1,10);wait=1<<failed;}
            if(wait>0) Files.writeString(trouble,failed+" "+(wait-1));
            else if(Files.isRegularFile(file) || forge && given(file)){
                Files.move(file,used,StandardCopyOption.REPLACE_EXISTING);
                var into=start;
                known=new HashMap<>();
                for(String line:Files.readAllLines(used)){
                    if(line.equals("-")){into=world;continue;}
                    String[] f=line.split(" ");
                    if(made(f[0])) continue;
                    Entry e=new Entry(f[0],Arrays.copyOfRange(f,1,f.length));
                    into.add(e);known.put(e.name,e);
                }
            }
        }catch(java.io.IOException | RuntimeException unreadable){start.clear();world.clear();System.err.println("VoxyClient preload: "+unreadable);}
        int threads=Math.max(1,Math.min(3,Runtime.getRuntime().availableProcessors()-1));
        run("Preload",()->{
            if(!start.isEmpty()){
                System.err.println("VoxyClient preload: "+start.size()+" classes");
                sort(loader);
                var queue=new ConcurrentLinkedQueue<>(start);
                for(int i=1;i<threads;i++) run("Preload-"+i,()->load(loader,queue,false));
                load(loader,queue,false);
            }
        });
        run("Worker-Preload",()->{
            while(!Boolean.getBoolean(MENU)) Thread.sleep(500);
            int count=order.size();
            if(Files.deleteIfExists(used)) Files.deleteIfExists(trouble);
            if(!known.isEmpty()) ClientEntry.time("Loaded "+ahead+" of "+start.size()+" classes ahead");
            if(skipped.get()>0) System.err.println("VoxyClient preload: left "+skipped+" to the game");
            save(loader,count,world); // Whoever leaves from here keeps the list for the world.
            // The first world needs thousands more. Get them while the player is in the menu.
            int before=ahead.get();
            load(loader,new ConcurrentLinkedQueue<>(world),true);
            if(!world.isEmpty()) ClientEntry.time("Loaded "+(ahead.get()-before)+" of "+world.size()+" classes of the world ahead");
            for(int seconds:new int[]{20,20,40,80,160}){
                Thread.sleep(seconds*1000L);
                save(loader,count,List.of());
            }
        });
    }
    private static boolean given(Path file) throws java.io.IOException {
        try(var in=Preload.class.getResourceAsStream("/classes.txt")){
            if(in==null) return false;
            Files.copy(in,file);
            return true;
        }
    }
    private interface Job{void run() throws Exception;}
    private static void run(String name,Job job){
        Thread t=new Helper(()->{try{job.run();}catch(Exception | LinkageError stop){System.err.println("VoxyClient preload: "+stop);}},name);
        t.setDaemon(true);
        t.start();
    }
    private static Object field(Object of,String name) throws ReflectiveOperationException {
        var field=of.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(of);
    }
    /** Ask Mixin itself which classes it leaves alone. No other lock is held here. */
    private static void sort(ClassLoader loader) throws Exception {
        if(forge){
            var mixins=Class.forName("org.spongepowered.asm.mixin.Mixins",true,loader);
            var all=new HashSet<String>();
            var packages=new ArrayList<String>();
            var ours=Set.of(Preload.class.getModule());
            vm.redefineModule(mixins.getModule(),Set.of(),Map.of(),Map.of("org.spongepowered.asm.mixin",ours,"org.spongepowered.asm.mixin.transformer",ours,"org.spongepowered.asm.mixin.extensibility",ours),Set.of(),Map.of());
            // Mixins.getConfigs only has those that nobody has read yet, and that is none by now.
            // Mixin's own list has the ones that it uses, and those that it will.
            var environment=Class.forName("org.spongepowered.asm.mixin.MixinEnvironment",true,mixins.getClassLoader());
            Object processor=field(environment.getMethod("getActiveTransformer").invoke(environment.getMethod("getCurrentEnvironment").invoke(null)),"processor");
            var configs=new ArrayList<Object>((List<?>)field(processor,"configs"));
            configs.addAll((List<?>)field(processor,"pendingConfigs"));
            for(Object handle:(Set<?>)mixins.getMethod("getConfigs").invoke(null)){
                var get=handle.getClass().getMethod("getConfig");
                get.setAccessible(true);
                configs.add(get.invoke(handle));
            }
            var api=Class.forName("org.spongepowered.asm.mixin.extensibility.IMixinConfig",false,mixins.getClassLoader());
            for(Object inside:configs){
                for(Object target:(Set<?>)api.getMethod("getTargets").invoke(inside)) all.add(((String)target).replace('/','.'));
                String own=(String)api.getMethod("getMixinPackage").invoke(inside);
                if(own!=null && !own.isEmpty()) packages.add(own); // Some mod leaves it empty, which would fit everything.
            }
            if(all.isEmpty()) return; // Not known. Then nothing is loaded ahead.
            next:for(String name:known.keySet()){
                for(String p:packages) if(name.startsWith(p)) continue next;
                if(!all.contains(name)) plain.add(name);
            }
            return;
        }
        Object delegate=null;
        for(var f:loader.getClass().getDeclaredFields()) if(f.getType().getName().equals(DELEGATE.replace('/','.'))){
            f.setAccessible(true);delegate=f.get(loader);
        }
        var field=delegate.getClass().getDeclaredField("mixinTransformer");
        field.setAccessible(true);
        Object mixin=field.get(delegate);
        Class<?> environment=Class.forName("org.spongepowered.asm.mixin.MixinEnvironment",true,mixin.getClass().getClassLoader());
        Object now=environment.getMethod("getCurrentEnvironment").invoke(null);
        var could=mixin.getClass().getMethod("couldTransformClass",environment,String.class);
        could.setAccessible(true);
        for(String name:known.keySet()) if(!(boolean)could.invoke(mixin,now,name)) plain.add(name);
    }
    /** True once loading this class can no longer lead to Mixin. */
    private static boolean settled(String name,int depth){
        Entry e=known.get(name);
        if(e==null) return seen.contains(name);
        if(depth>40 || !plain.contains(name) && !seen.contains(name)) return false;
        for(String parent:e.parents) if(!settled(parent,depth+1)) return false;
        return true;
    }
    private static void load(ClassLoader loader,Queue<Entry> queue,boolean menu) throws InterruptedException {
        int waiting=0,rounds=0;
        for(Entry e;(e=queue.poll())!=null;){
            if(!menu && Boolean.getBoolean(MENU)) return;
            if(seen.contains(e.name) || !plain.contains(e.name)) continue;
            if(!settled(e.name,0)){
                queue.add(e);
                if(++waiting>queue.size()){
                    if(menu && ++rounds>20) return;
                    waiting=0;Thread.sleep(15);
                }
                continue;
            }
            waiting=0;
            var self=(Helper)Thread.currentThread();
            self.target=e.name;
            try{Class.forName(e.name,false,loader);ahead.incrementAndGet();}
            catch(ClassNotFoundException | LinkageError | RuntimeException gone){} // A removed mod. The game reports what it really misses.
            finally{self.target=null;}
        }
    }
    private static void save(ClassLoader loader,int menu,List<Entry> later) throws java.io.IOException {
        Map<String,Class<?>> all=new HashMap<>();
        for(Class<?> c:vm.getAllLoadedClasses()) if(c.getClassLoader()==loader && !c.isArray()) all.put(c.getName(),c);
        StringBuilder out=new StringBuilder();
        int count=0;
        for(String name:order){
            if(count++==menu) out.append("-\n");
            Class<?> c=all.get(name);
            if(c==null) continue;
            out.append(name);
            var parents=new ArrayList<>(List.of(c.getInterfaces()));
            if(c.getSuperclass()!=null) parents.add(c.getSuperclass());
            for(var p:parents) if(p.getClassLoader()==loader) out.append(' ').append(p.getName());
            out.append('\n');
        }
        if(!later.isEmpty()){
            if(count<=menu) out.append("-\n");
            for(Entry e:later) if(!seen.contains(e.name)) out.append(e.name).append(e.parents.length>0?" ":"").append(String.join(" ",e.parents)).append('\n');
        }
        Path part=file.resolveSibling(".voxy-classes.part");
        Files.writeString(part,out);
        Files.move(part,file,StandardCopyOption.REPLACE_EXISTING);
    }
}
