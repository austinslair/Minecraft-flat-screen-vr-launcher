package dev.voxyquest.runtime;

import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import jdk.internal.org.objectweb.asm.ClassWriter;
import static jdk.internal.org.objectweb.asm.Opcodes.*;

/**
 * Until the menu, most code runs only a few times. Optimizing it fully took half of all CPU
 * time, on cores that loading needs. So stop at HotSpot's light level, which still counts
 * calls, and lift the limit in the menu. What the game uses is then optimized as always.
 *
 * HotSpot offers this switch to its own tests only, through a class that has to have this name.
 */
final class Warmup {
    private static final String API="jdk/test/whitebox/WhiteBox";
    private Warmup(){}

    static void begin(Instrumentation vm){
        try{
            Path jar=Files.createTempFile("vm",".jar");
            try(var out=new JarOutputStream(Files.newOutputStream(jar))){
                out.putNextEntry(new JarEntry(API+".class"));
                out.write(api());
            }
            vm.appendToBootstrapClassLoaderSearch(new JarFile(jar.toFile()));
            Files.delete(jar); // It stays open.
            Class<?> type=Class.forName(API.replace('/','.'),true,null);
            type.getMethod("registerNatives").invoke(null);
            var set=type.getMethod("setIntxVMFlag",String.class,long.class);
            Object box=type.getConstructor().newInstance();
            Thread end=new Thread(()->{
                try{
                    // A start that hangs somewhere must not stay slow.
                    for(int i=0;i<720 && !Boolean.getBoolean(Preload.MENU);i++) Thread.sleep(250);
                }catch(InterruptedException stop){}
                try{set.invoke(box,"TieredStopAtLevel",4L);}
                catch(ReflectiveOperationException failed){System.err.println("VoxyClient warmup: "+failed.getCause());}
            },"Warmup");
            end.setDaemon(true);
            end.start();
            set.invoke(box,"TieredStopAtLevel",2L);
        }catch(Exception | LinkageError different){
            System.err.println("VoxyClient warmup: "+different); // Starts as before, only slower.
        }
    }
    private static byte[] api(){
        var w=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        w.visit(V21,ACC_PUBLIC|ACC_FINAL|ACC_SUPER,API,null,"java/lang/Object",null);
        var init=w.visitMethod(ACC_PUBLIC,"<init>","()V",null,null);
        init.visitCode();
        init.visitVarInsn(ALOAD,0);
        init.visitMethodInsn(INVOKESPECIAL,"java/lang/Object","<init>","()V",false);
        init.visitInsn(RETURN);
        init.visitMaxs(0,0);
        init.visitEnd();
        w.visitMethod(ACC_PUBLIC|ACC_STATIC|ACC_NATIVE,"registerNatives","()V",null,null).visitEnd();
        w.visitMethod(ACC_PUBLIC|ACC_NATIVE,"setIntxVMFlag","(Ljava/lang/String;J)V",null,null).visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }
}
