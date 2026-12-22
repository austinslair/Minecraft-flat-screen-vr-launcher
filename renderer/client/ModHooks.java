package dev.voxyquest.runtime;

import java.lang.instrument.ClassFileTransformer;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;
import java.util.Map;
import jdk.internal.org.objectweb.asm.*;

/**
 * Lets mods such as Sodium draw with their own OpenGL calls. They expect Minecraft's
 * desktop device, so point their uses of it at GlBridge. Only active with user mods.
 */
public final class ModHooks implements ClassFileTransformer {
    static final String ACTIVE="voxy.mods";
    private static final String BRIDGE="dev/voxyquest/runtime/GlBridge";
    private static final String STATE="com/mojang/blaze3d/opengl/GlStateManager";
    private static final String TEXTURE="net/minecraft/class_10868",DEVICE="net/minecraft/class_10865",SAMPLER="net/minecraft/class_12134",BUFFER="net/minecraft/class_10859";
    // The renderer's own objects extend the same parents.
    private static final Map<String,String> PARENT=Map.of(TEXTURE,"com/mojang/blaze3d/textures/GpuTexture",
        DEVICE,"com/mojang/blaze3d/systems/GpuDevice",SAMPLER,"net/minecraft/class_12137",BUFFER,"com/mojang/blaze3d/buffers/GpuBuffer");
    // Interfaces that mods add to the desktop classes to reach a private field.
    private static final Map<String,String> ACCESSOR=Map.of(
        "net/caffeinemc/mods/sodium/mixin/core/GlCommandEncoderAccessor","com/mojang/blaze3d/systems/CommandEncoder",
        "xaero/map/core/IWorldMapGlBuffer",PARENT.get(BUFFER));
    private static String parent(String type){return PARENT.getOrDefault(type,ACCESSOR.getOrDefault(type,type));}
    private static final byte[][] MARKS={
        "class_10868".getBytes(StandardCharsets.US_ASCII),"class_10865".getBytes(StandardCharsets.US_ASCII),
        "class_12134".getBytes(StandardCharsets.US_ASCII),"class_10859".getBytes(StandardCharsets.US_ASCII)};

    private static boolean mentions(byte[] code){
        for(int i=code.length-11;i>=0;i--){
            if(code[i]!='c' || code[i+5]!='_' || code[i+6]!='1') continue;
            for(byte[] mark:MARKS) if(java.util.Arrays.equals(code,i,i+11,mark,0,11)) return true;
        }
        return false;
    }
    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,ProtectionDomain domain,byte[] bytes){
        if(name==null || !Boolean.getBoolean(ACTIVE)) return null;
        if(name.equals(STATE)) return state(bytes);
        // UniversalCraft, inside Essential and other mods, reads private fields of the desktop classes.
        if(name.endsWith("/universal/render/FboCacheFix")) return replace(bytes,"track",null);
        if(name.endsWith("/universal/render/UGpuBufferImplKt")) return replace(bytes,"getGlId","id");
        // The desktop device itself is never created.
        if(name.equals(BUFFER) || name.startsWith("net/minecraft/class_1086") || name.startsWith("net/minecraft/class_1087") || name.startsWith(SAMPLER)
            || name.startsWith("com/mojang/") || name.startsWith("java/") || name.startsWith("jdk/") || !mentions(bytes)) return null;
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean[] changed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,exceptions)){
                    boolean target; // The next framebuffer and viewport calls belong to foreignTarget.
                    private void bridge(String call,String args){
                        changed[0]=true;
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,BRIDGE,call,args,false);
                    }
                    @Override public void visitTypeInsn(int op,String owner){
                        if(op==Opcodes.INSTANCEOF && PARENT.containsKey(owner)){
                            // Mods ask this to find out whether OpenGL is in use.
                            bridge("desktop","(Ljava/lang/Object;)Z");
                            return;
                        }
                        if(op==Opcodes.CHECKCAST && !parent(owner).equals(owner)){changed[0]=true;owner=parent(owner);}
                        super.visitTypeInsn(op,owner);
                    }
                    @Override public void visitFrame(int kind,int locals,Object[] local,int stack,Object[] values){
                        super.visitFrame(kind,locals,plain(local),stack,plain(values));
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(op!=Opcodes.INVOKESTATIC){
                            if(owner.equals(TEXTURE) && call.equals("method_68427") || owner.equals(SAMPLER) && call.equals("method_75285")){
                                bridge("id","(Ljava/lang/Object;)I");
                                return;
                            }
                            if(owner.equals(TEXTURE) && call.equals("method_68424")){
                                bridge("modes","(Ljava/lang/Object;I)V");
                                return;
                            }
                            if(owner.equals("xaero/map/core/IWorldMapGlBuffer")){
                                bridge("id","(Ljava/lang/Object;)I");
                                return;
                            }
                            if(owner.equals(DEVICE) && call.equals("method_68401")){
                                bridge("self","(Ljava/lang/Object;)Ljava/lang/Object;");
                                return;
                            }
                            if(owner.equals(TEXTURE) && call.equals("method_68426")){
                                target=true;
                                bridge("framebuffer","(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)I");
                                return;
                            }
                            if(ACCESSOR.containsKey(owner)){
                                if(call.endsWith("applyPipelineState")) bridge("pipeline","(Ljava/lang/Object;Ljava/lang/Object;)V");
                                else bridge("lastProgram","(Ljava/lang/Object;Ljava/lang/Object;)V");
                                return;
                            }
                            // Everything else belongs to the shared parent.
                            if(PARENT.containsKey(owner) && op==Opcodes.INVOKEVIRTUAL){
                                changed[0]=true;
                                iface=owner.equals(DEVICE);
                                if(iface) op=Opcodes.INVOKEINTERFACE;
                                owner=parent(owner);
                            }
                        }else if(target && owner.equals(STATE) && call.equals("_glBindFramebuffer")){
                            target=false;
                            bridge("bindFramebuffer",args);
                            return;
                        }
                        super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
            }
        },0);
        return changed[0]?writer.toByteArray():null;
    }
    /** Every method of this name with one argument does nothing, or asks GlBridge instead. */
    private static byte[] replace(byte[] bytes,String target,String bridge){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean[] changed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                var out=super.visitMethod(flags,method,desc,sig,exceptions);
                if(!method.equals(target) || Type.getArgumentTypes(desc).length!=1 || !desc.endsWith(bridge==null?")V":")I")) return out;
                changed[0]=true;
                int first=(flags&Opcodes.ACC_STATIC)!=0?0:1;
                out.visitCode();
                if(bridge!=null){
                    out.visitVarInsn(Opcodes.ALOAD,first);
                    out.visitMethodInsn(Opcodes.INVOKESTATIC,BRIDGE,bridge,"(Ljava/lang/Object;)I",false);
                }
                out.visitInsn(bridge==null?Opcodes.RETURN:Opcodes.IRETURN);
                out.visitMaxs(1,first+1);
                out.visitEnd();
                return null;
            }
        },0);
        return changed[0]?writer.toByteArray():null;
    }
    private static Object[] plain(Object[] types){
        if(types==null) return null;
        var out=types.clone();
        for(int i=0;i<out.length;i++) if(out[i] instanceof String s) out[i]=parent(s);
        return out;
    }

    // GlStateManager remembers what it set and skips repeats. The renderer changes the
    // same state without it, so make every call reach OpenGL.
    private record Direct(String owner,String call,String args,int... constants){}
    private static Direct toggle(boolean on,int cap){return new Direct("GL11",on?"glEnable":"glDisable","(I)V",cap);}
    private static final Map<String,Direct> DIRECT=Map.ofEntries(
        Map.entry("_disableScissorTest()V",toggle(false,0x0c11)),Map.entry("_enableScissorTest()V",toggle(true,0x0c11)),
        Map.entry("_disableDepthTest()V",toggle(false,0x0b71)),Map.entry("_enableDepthTest()V",toggle(true,0x0b71)),
        Map.entry("_disableBlend()V",toggle(false,0x0be2)),Map.entry("_enableBlend()V",toggle(true,0x0be2)),
        Map.entry("_disableCull()V",toggle(false,0x0b44)),Map.entry("_enableCull()V",toggle(true,0x0b44)),
        Map.entry("_disablePolygonOffset()V",toggle(false,0x8037)),Map.entry("_enablePolygonOffset()V",toggle(true,0x8037)),
        Map.entry("_scissorBox(IIII)V",new Direct("GL11","glScissor","(IIII)V")),
        Map.entry("_depthFunc(I)V",new Direct("GL11","glDepthFunc","(I)V")),
        Map.entry("_depthMask(Z)V",new Direct("GL11","glDepthMask","(Z)V")),
        Map.entry("_blendFuncSeparate(IIII)V",new Direct("GL14","glBlendFuncSeparate","(IIII)V")),
        Map.entry("_colorMask(ZZZZ)V",new Direct("GL11","glColorMask","(ZZZZ)V")),
        Map.entry("_polygonOffset(FF)V",new Direct("GL11","glPolygonOffset","(FF)V")),
        Map.entry("_activeTexture(I)V",new Direct("GL13","glActiveTexture","(I)V")),
        Map.entry("_bindTexture(I)V",new Direct("GL11","glBindTexture","(II)V",0x0de1)),
        Map.entry("_glBindFramebuffer(II)V",new Direct("GL30","glBindFramebuffer","(II)V")));
    private static byte[] state(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                var out=super.visitMethod(flags,method,desc,sig,exceptions);
                var direct=DIRECT.get(method+desc);
                if(direct==null) return out;
                found[0]++;
                out.visitCode();
                for(int value:direct.constants) out.visitLdcInsn(value);
                var args=Type.getArgumentTypes(desc);
                for(int i=0;i<args.length;i++) out.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD),i);
                out.visitMethodInsn(Opcodes.INVOKESTATIC,"org/lwjgl/opengl/"+direct.owner,direct.call,direct.args,false);
                out.visitInsn(Opcodes.RETURN);
                out.visitMaxs(args.length+direct.constants.length,args.length);
                out.visitEnd();
                return null;
            }
        },0);
        if(found[0]!=DIRECT.size()) throw new IllegalStateException("Unsupported GlStateManager");
        return writer.toByteArray();
    }
}
