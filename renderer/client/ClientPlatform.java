package dev.voxyquest.runtime;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Properties;
import jdk.internal.org.objectweb.asm.*;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Redirect the pinned client window and device constructors in memory.
 * Do not alter the signed jar or the remaining RenderSystem initialization.
 */
public final class ClientPlatform implements ClassFileTransformer {
    private static final String CREATE="(IILjava/lang/CharSequence;JJ)J";
    private static final String PLATFORM="dev/voxyquest/runtime/ClientPlatform";
    private static final String RENDER="com/mojang/blaze3d/systems/RenderSystem";
    private static final String DEVICE="(JIZLjava/lang/Object;Z)Lcom/mojang/blaze3d/systems/GpuDevice;";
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
        boolean backend=RENDER.equals(name);
        if("gfj".equals(name) || "ger".equals(name) || "hob".equals(name))
            return vrHooks(name,bytes);
        if(!backend && !windowClass.equals(name)) return null;
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        var visitor=new ClassVisitor(Opcodes.ASM9,writer){
            int redirects;
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                // GLFW supplies events only. presentTexture already swapped the EGL surface.
                var target=new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                    @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                        if(op==Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/glfw/GLFW")){
                            if(call.equals("glfwSwapBuffers") && descriptor.equals("(J)V")){
                                super.visitInsn(Opcodes.POP2);
                                return;
                            }
                            if(call.equals("glfwSwapInterval") && descriptor.equals("(I)V")){
                                super.visitInsn(Opcodes.POP);
                                return;
                            }
                        }
                        super.visitMethodInsn(op,owner,call,descriptor,iface);
                    }
                };
                if(backend){
                    if(!method.equals("initRenderer") || !desc.equals("(JIZLfyy;Z)V")) return target;
                    // Remove only NEW/DUP and replace the matching constructor
                    // with a factory of the same stack effect.
                    return new MethodVisitor(Opcodes.ASM9,target){
                        boolean allocating,dup;
                        @Override public void visitTypeInsn(int op,String type){
                            if(op==Opcodes.NEW && type.equals("fxe")){
                                allocating=dup=true;
                            }else super.visitTypeInsn(op,type);
                        }
                        @Override public void visitInsn(int op){
                            if(dup && op==Opcodes.DUP){dup=false;return;}
                            super.visitInsn(op);
                        }
                        @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                            if(allocating && !dup && op==Opcodes.INVOKESPECIAL && owner.equals("fxe")
                                && call.equals("<init>") && descriptor.equals(desc)){
                                allocating=false;
                                redirects++;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","device",DEVICE,false);
                            }else super.visitMethodInsn(op,owner,call,descriptor,iface);
                        }
                    };
                }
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
        if(visitor.redirects!=1) throw new IllegalStateException("Unsupported client constructor in "+name);
        return writer.toByteArray();
    }

    // The following call sites are specific to the verified 1.21.11 client.
    private static byte[] vrHooks(String name,byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        String bridge="dev/voxyquest/runtime/LiveVr";
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(name.equals("gfj") && method.equals("d") && desc.equals("(Z)V")){
                    return new MethodVisitor(Opcodes.ASM9,out){
                        @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                            if(owner.equals("hob") && call.equals("a") && args.equals("(Lgez;Z)V")){
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,bridge,"render","(Ljava/lang/Object;Ljava/lang/Object;Z)V",false);
                            }else super.visitMethodInsn(op,owner,call,args,iface);
                        }
                    };
                }
                if(name.equals("ger") && method.equals("a") && desc.endsWith(";ZZF)V")){
                    return new MethodVisitor(Opcodes.ASM9,out){
                        @Override public void visitInsn(int op){
                            if(op==Opcodes.RETURN){
                                super.visitVarInsn(Opcodes.ALOAD,0);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,bridge,"camera","(Ljava/lang/Object;)V",false);
                            }
                            super.visitInsn(op);
                        }
                    };
                }
                if(name.equals("hob") && method.equals("b") && desc.equals("(F)Lorg/joml/Matrix4f;")){
                    return new MethodVisitor(Opcodes.ASM9,out){
                        @Override public void visitInsn(int op){
                            if(op==Opcodes.ARETURN){
                                super.visitInsn(Opcodes.DUP);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,bridge,"projection","(Lorg/joml/Matrix4f;)V",false);
                            }
                            super.visitInsn(op);
                        }
                    };
                }
                return out;
            }
        },0);
        return writer.toByteArray();
    }

    static long window;
    public static void dispatchPointer(){
        for(int event;(event=Gles.nextPointer())>=0;){
            int action=event>>>24;
            int x=(event>>>12)&4095,y=event&4095;
            if(action>=3){
                var keys=glfwSetKeyCallback(window,null);
                if(keys!=null){
                    glfwSetKeyCallback(window,keys);
                    keys.invoke(window,x,0,action==3?GLFW_PRESS:action==4?GLFW_RELEASE:GLFW_REPEAT,y);
                }
                continue;
            }
            // The event-only GLFW window has no OS cursor. Deliver input on the game thread.
            var cursor=glfwSetCursorPosCallback(window,null);
            if(cursor!=null){
                glfwSetCursorPosCallback(window,cursor);
                cursor.invoke(window,x,y);
            }
            if(action==2) continue;
            var mouse=glfwSetMouseButtonCallback(window,null);
            if(mouse!=null){
                glfwSetMouseButtonCallback(window,mouse);
                mouse.invoke(window,GLFW_MOUSE_BUTTON_LEFT,action==0?GLFW_PRESS:GLFW_RELEASE,0);
            }
        }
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
        window=handle;
        return handle;
    }
}
