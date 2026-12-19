package dev.voxyquest.tests;

import java.lang.instrument.ClassFileTransformer;
import java.nio.file.*;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.Locale;
import jdk.internal.org.objectweb.asm.*;

/** CI only. Observe return from GLFW swaps without touching Minecraft classes. */
public final class FrameTimes implements ClassFileTransformer {
    private static final long[] intervals = new long[32768];
    private static long previous;
    private static int count;
    private static boolean measuring;

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                                      ProtectionDomain domain, byte[] bytes) {
        if (!"org/lwjgl/glfw/GLFW".equals(name)) return null;
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassVisitor(Opcodes.ASM8,writer) {
            @Override public MethodVisitor visitMethod(int flags,String name,String desc,String signature,String[] errors) {
                var target=super.visitMethod(flags,name,desc,signature,errors);
                if (!name.equals("glfwSwapBuffers") || !desc.equals("(J)V")) return target;
                return new MethodVisitor(Opcodes.ASM8,target) {
                    @Override public void visitInsn(int op) {
                        if (op==Opcodes.RETURN)
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/tests/FrameTimes","swap","()V",false);
                        super.visitInsn(op);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }

    // All operations on the sample buffer run on the render thread.
    public static void swap() {
        if (!measuring || count==intervals.length) return;
        TitleFrame.present();
        long now=System.nanoTime();
        if (previous!=0) intervals[count++]=now-previous;
        previous=now;
    }
    static void begin() {
        previous=0;
        count=0;
        measuring=true;
    }
    static long[] end() {
        measuring=false;
        return Arrays.copyOf(intervals,count);
    }
    static void report(String phase,long[] samples) throws Exception {
        if (samples.length<10) throw new AssertionError("Too few swaps for "+phase+": "+samples.length);
        var csv=new StringBuilder("interval_ns\n");
        for(long n:samples) csv.append(n).append('\n');
        Files.writeString(Path.of(phase+".csv"),csv);
        Arrays.sort(samples);
        int n=samples.length;
        String line=String.format(Locale.ROOT,
            "%s | %d swap intervals | median %.2f ms | p95 %.2f ms | p99 %.2f ms | max %.2f ms | over 8.33 ms %d | over 50 ms %d%n",
            phase,n,samples[(n-1)/2]/1e6,samples[(int)Math.ceil(.95*n)-1]/1e6,
            samples[(int)Math.ceil(.99*n)-1]/1e6,samples[n-1]/1e6,
            Arrays.stream(samples).filter(t->t>1_000_000_000L/120).count(),
            Arrays.stream(samples).filter(t->t>50_000_000L).count());
        System.out.print(line);
        Files.writeString(Path.of("timings.txt"),line,StandardOpenOption.APPEND);
    }
}
