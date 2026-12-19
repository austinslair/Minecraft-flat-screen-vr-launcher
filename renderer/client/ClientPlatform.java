package dev.voxyquest.runtime;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Properties;
import jdk.internal.org.objectweb.asm.*;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Keep the signed client on disk unchanged. Only the pinned Window constructor
 * needs its request redirected to an event-only window. OpenXR owns the visuals.
 */
public final class ClientPlatform implements ClassFileTransformer {
    private static final String CREATE="(IILjava/lang/CharSequence;JJ)J";
    private static final String PLATFORM="dev/voxyquest/runtime/ClientPlatform";
    private final String windowClass;
    private ClientPlatform(String name){windowClass=name.replace('.','/');}

    public static void premain(String ignored,Instrumentation vm) throws Exception {
        Properties names=new Properties();
        try(var in=ClientPlatform.class.getResourceAsStream("/client.properties")){
            names.load(in);
        }
        vm.addTransformer(new ClientPlatform(names.getProperty("window")));
    }

    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,
                                      ProtectionDomain domain,byte[] bytes) {
        if(!windowClass.equals(name)) return null;
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        var visitor=new ClassVisitor(Opcodes.ASM9,writer){
            int redirects;
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var target=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.equals("<init>")) return target;
                return new MethodVisitor(Opcodes.ASM9,target){
                    @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                        if(op==Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/glfw/GLFW") &&
                                call.equals("glfwCreateWindow") && descriptor.equals(CREATE)){
                            redirects++;
                            super.visitMethodInsn(op,PLATFORM,"create",CREATE,false);
                        } else super.visitMethodInsn(op,owner,call,descriptor,iface);
                    }
                };
            }
        };
        reader.accept(visitor,0);
        if(visitor.redirects!=1) throw new IllegalStateException("Unsupported Window constructor");
        return writer.toByteArray();
    }

    public static long create(int width,int height,CharSequence title,long monitor,long shared) throws Exception {
        if(shared!=0 || monitor!=0 || glfwGetPlatform()!=GLFW_PLATFORM_NULL)
            throw new IllegalArgumentException("Expected a single logical game window");
        glfwWindowHint(GLFW_CLIENT_API,GLFW_NO_API);
        long handle=glfwCreateWindow(width,height,title,0,0);
        if(handle==0) throw new IllegalStateException("Minecraft window creation failed");
        int[] w={0},h={0};
        glfwGetFramebufferSize(handle,w,h);
        if(w[0]!=width || h[0]!=height || glfwGetWindowAttrib(handle,GLFW_CLIENT_API)!=GLFW_NO_API){
            glfwDestroyWindow(handle);
            throw new IllegalStateException("Incorrect game window configuration");
        }
        ClientEntry.stage("Minecraft event window "+width+"x"+height);
        return handle;
    }
}
