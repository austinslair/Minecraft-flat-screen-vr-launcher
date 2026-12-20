package dev.voxyquest.runtime;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import jdk.internal.org.objectweb.asm.*;

/** Runtime-only adaptations for the pinned release. Do not rewrite the upstream jar. */
public final class VivecraftHooks implements ClassFileTransformer {
    public static void premain(String args,java.lang.instrument.Instrumentation vm){vm.addTransformer(new VivecraftHooks());}
    private static final String VR="org/vivecraft/client_vr/";
    private static final String PROVIDER="dev/voxyquest/vivecraft/QuestProvider";
    private static final String GRAPHICS="dev/voxyquest/vivecraft/QuestGraphics";
    private static boolean provider(String owner){
        return owner.equals(VR+"provider/nullvr/NullVR") || owner.equals(VR+"provider/openvr_lwjgl/MCOpenVR");
    }
    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,ProtectionDomain domain,byte[] bytes){
        if(name==null) return null;
        boolean toggle=name.startsWith(VR+"settings/VRSettings$VrOptions$");
        boolean game=name.equals("net/minecraft/class_310");
        boolean state=name.equals(VR+"VRState");
        boolean graphics=name.equals(VR+"render/helpers/graphics/GraphicsHelper");
        boolean renderer=name.equals(VR+"provider/VRRenderer");
        boolean input=name.equals(VR+"provider/openvr_lwjgl/VRInputAction");
        boolean mirror=name.equals(VR+"render/helpers/ShaderHelper");
        if(!mirror && !input && !toggle && !game && !state && !graphics && !renderer)return null;
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                var out=super.visitMethod(flags,method,desc,sig,exceptions);
                // The Quest provider presents its own two eye textures. In VR the
                // desktop display is detached and its mirror would be discarded.
                if(mirror && method.equals("drawMirror") && desc.equals("()V")){
                    out.visitCode();
                    out.visitInsn(Opcodes.RETURN);
                    out.visitMaxs(0,0);
                    out.visitEnd();
                    return null;
                }
                if(graphics && method.equals("getHelper")){
                    out.visitCode();
                    out.visitTypeInsn(Opcodes.NEW,GRAPHICS);
                    out.visitInsn(Opcodes.DUP);
                    out.visitMethodInsn(Opcodes.INVOKESPECIAL,GRAPHICS,"<init>","()V",false);
                    out.visitInsn(Opcodes.ARETURN);
                    out.visitMaxs(2,0);
                    out.visitEnd();
                    return null;
                }
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitFieldInsn(int op,String owner,String field,String descriptor){
                        if(toggle && method.equals("onOptionChange") && op==Opcodes.PUTSTATIC &&
                           owner.equals(VR+"VRState") && field.equals("VR_ENABLED") && descriptor.equals("Z")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "requestFromSettings","(Z)V",false);
                            return;
                        }
                        super.visitFieldInsn(op,owner,field,descriptor);
                    }
                    @Override public void visitTypeInsn(int op,String owner){
                        super.visitTypeInsn(op,state && op==Opcodes.NEW && provider(owner)?PROVIDER:owner);
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        // Keep Vivecraft's own priority and handed-binding checks. Supply
                        // the active Quest provider where SteamVR normally supplies origins.
                        if(input && method.equals("isEnabled") && owner.equals(VR+"provider/openvr_lwjgl/MCOpenVR")){
                            owner=PROVIDER;
                            if(call.equals("get")){
                                call="current";
                                args="()L"+PROVIDER+";";
                            }
                        }
                        if(game && owner.equals(name) && call.equals("method_1523") && args.equals("(Z)V")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop","step","(Ljava/lang/Object;Z)V",false);
                            return;
                        }
                        if(state && call.equals("<init>") && provider(owner)) owner=PROVIDER;
                        if(renderer && owner.equals(VR+"VRTextureTarget$Builder") && call.equals("withTexId")){
                            // Pop only the fixed ID, leaving the builder on the stack.
                            // build() now uses RenderTarget.resize and the custom GpuDevice.
                            super.visitInsn(Opcodes.POP);
                            return;
                        }
                        super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }
}
