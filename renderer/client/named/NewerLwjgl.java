package dev.voxyquest.runtime;

import java.nio.*;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryUtil;
import org.objectweb.asm.*;

/**
 * Minecraft 26 comes with LWJGL 3.4. The app has one set of native libraries, of LWJGL 3.3.
 * These are the few calls the game makes that 3.3 does not have.
 */
public final class NewerLwjgl {
    private static final String TRACKER="com/mojang/blaze3d/audio/CallbackDeviceTracker";
    /** The methods to add. Those that return an object return null, the others are below. */
    private static final Map<String,List<String>> MISSING=Map.of(
        "org/lwjgl/glfw/GLFW",List.of(
            // Text that is still being typed. Android's keyboard shows that itself.
            "glfwSetPreeditCallback(JLorg/lwjgl/glfw/GLFWPreeditCallbackI;)Lorg/lwjgl/glfw/GLFWPreeditCallback;",
            "glfwSetIMEStatusCallback(JLorg/lwjgl/glfw/GLFWIMEStatusCallbackI;)Lorg/lwjgl/glfw/GLFWIMEStatusCallback;",
            "glfwSetPreeditCursorRectangle(JIIII)V"),
        "org/lwjgl/system/MemoryUtil",List.of("memFree(Ljava/nio/ByteBuffer;)V","memFree(Ljava/nio/IntBuffer;)V",
            "memFree(Ljava/nio/FloatBuffer;)V","memFree(Ljava/nio/ShortBuffer;)V","memFree(Ljava/nio/LongBuffer;)V"),
        "org/lwjgl/stb/STBImageResize",List.of("nstbir_resize_uint8_linear(JIIIJIIII)J"),
        "org/lwjgl/util/tinyfd/TinyFileDialogs",List.of("tinyfd_messageBox(Ljava/lang/CharSequence;Ljava/lang/CharSequence;Ljava/lang/CharSequence;Ljava/lang/CharSequence;I)I"),
        TRACKER,List.of());
    private NewerLwjgl(){}
    static boolean changes(String name){return name!=null && MISSING.containsKey(name);}
    static byte[] add(String name,byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!name.equals(TRACKER) || !method.equals("isSupported") || !desc.endsWith(")Z")) return out;
                // Without this it asks for the list of sound devices now and then, as before.
                out.visitCode();
                out.visitInsn(Opcodes.ICONST_0);
                out.visitInsn(Opcodes.IRETURN);
                out.visitMaxs(1,Type.getArgumentsAndReturnSizes(desc)>>2);
                out.visitEnd();
                return null;
            }
            @Override public void visitEnd(){
                for(String all:MISSING.get(name)){
                    int at=all.indexOf('(');
                    String desc=all.substring(at);
                    var out=super.visitMethod(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC,all.substring(0,at),desc,null,null);
                    var result=Type.getReturnType(desc);
                    int size=0;
                    out.visitCode();
                    if(result.getSort()==Type.OBJECT) out.visitInsn(Opcodes.ACONST_NULL);
                    else{
                        for(var argument:Type.getArgumentTypes(desc)){
                            out.visitVarInsn(argument.getOpcode(Opcodes.ILOAD),size);
                            size+=argument.getSize();
                        }
                        out.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/NewerLwjgl",all.substring(0,at),desc,false);
                    }
                    out.visitInsn(result.getOpcode(Opcodes.IRETURN));
                    out.visitMaxs(Math.max(2,size),Type.getArgumentsAndReturnSizes(desc)>>2);
                    out.visitEnd();
                }
                super.visitEnd();
            }
        },0);
        return writer.toByteArray();
    }
    public static void glfwSetPreeditCursorRectangle(long window,int x,int y,int w,int h){}
    public static void memFree(ByteBuffer buffer){MemoryUtil.memFree((Buffer)buffer);}
    public static void memFree(IntBuffer buffer){MemoryUtil.memFree((Buffer)buffer);}
    public static void memFree(FloatBuffer buffer){MemoryUtil.memFree((Buffer)buffer);}
    public static void memFree(ShortBuffer buffer){MemoryUtil.memFree((Buffer)buffer);}
    public static void memFree(LongBuffer buffer){MemoryUtil.memFree((Buffer)buffer);}
    public static long nstbir_resize_uint8_linear(long in,int w,int h,int stride,long out,int toW,int toH,int toStride,int channels){
        return org.lwjgl.stb.STBImageResize.nstbir_resize_uint8(in,w,h,stride,out,toW,toH,toStride,channels)!=0?out:0;
    }
    public static int tinyfd_messageBox(CharSequence title,CharSequence text,CharSequence type,CharSequence icon,int button){
        System.err.println(title+": "+text); // There is no window for it.
        return button;
    }
}
