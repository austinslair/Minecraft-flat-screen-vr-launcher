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
    private static volatile boolean packetBudget;
    private static final String SECTIONS="method_72157",SECTIONS_ARGS="(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;";
    /** Minecraft had its own matrix classes before 1.19.3. */
    private static boolean jomlWorld(ClassReader reader){
        boolean[] found={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                if(method.equals("method_22710") && desc.contains("Lorg/joml/Matrix4f;")) found[0]=true;
                return null;
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return found[0];
    }
    private static final String ECHO="dev/voxyquest/vivecraft/QuestEcho",TICKS="dev/voxyquest/vivecraft/QuestTicks",LOOP="dev/voxyquest/runtime/QuestLoop",LONGS="it/unimi/dsi/fastutil/longs/LongOpenHashSet";
    /** Every place that QuestEcho needs is there exactly once, so no mod has changed it. */
    private static boolean echoes(ClassReader reader){
        int[] found=new int[5];
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                if(method.equals("method_72917") || method.equals("method_74314")) found[0]++;
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(call.equals("method_73002") && owner.equals("net/minecraft/class_11684"))
                            found[method.equals("method_62214")?1:method.equals("method_62213")?2:0]++;
                        if(method.equals("method_22710") && call.equals("method_74283") && owner.equals("net/minecraft/class_702")) found[3]++;
                        if(method.equals("method_22710") && call.equals("method_32133")) found[4]++;
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        boolean all=found[0]==2 && found[1]==1 && found[2]==1 && found[3]==1 && found[4]==1;
        System.err.println("VoxyClient second eye "+(all?"repeats":"draws again")+" "+java.util.Arrays.toString(found));
        return all;
    }
    /** 1.21.11 only, and only when no mod has added its own code to that method. */
    private static boolean listsSections(ClassReader reader){
        if(Boolean.getBoolean("voxy.separateSections")) return false;
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                if(!method.equals(SECTIONS) || !desc.equals(SECTIONS_ARGS)) return null;
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitTypeInsn(int op,String owner){ // Only 1.21.11 has this class.
                        if(owner.equals("net/minecraft/class_11282$class_12294") && found[0]==0) found[0]=1;
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals(reader.getClassName())) found[0]=2;
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return found[0]==1;
    }
    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,ProtectionDomain domain,byte[] bytes){
        if(name==null) return null;
        boolean toggle=name.startsWith(VR+"settings/VRSettings$VrOptions$");
        boolean world=name.equals("net/minecraft/class_761");
        boolean chunks=name.equals("net/minecraft/class_846");
        boolean game=name.equals("net/minecraft/class_310");
        boolean packets=name.equals("net/minecraft/class_11980"); // Since 1.21.9.
        if(packets) packetBudget=true;
        // The client asks the server for as many chunks as it reads in 7 ms of one tick.
        // Read over several frames, the same number takes longer on the clock.
        boolean batch=packetBudget && name.equals("net/minecraft/class_8760");
        boolean level=name.equals("net/minecraft/class_638");
        boolean state=name.equals(VR+"VRState");
        boolean classic=Boolean.getBoolean("voxy.classic"); // Vivecraft's own OpenGL code runs as it is.
        boolean graphics=!classic && name.equals(VR+"render/helpers/graphics/GraphicsHelper");
        boolean renderer=!classic && name.equals(VR+"provider/VRRenderer");
        boolean input=name.equals(VR+"provider/openvr_lwjgl/VRInputAction");
        boolean mirror=name.equals(VR+"render/helpers/ShaderHelper");
        boolean items=name.equals(VR+"render/VivecraftItemRendering");
        // Vanilla classes that take most of the time when a lot happens at once. The code for them
        // is made for 1.21.11 and only there with it.
        boolean lamp=name.equals("net/minecraft/class_3558");
        boolean body=name.equals("net/minecraft/class_1297");
        boolean wood=name.equals("net/minecraft/class_4719");
        boolean client=name.equals("net/minecraft/class_638");
        boolean network=name.equals("net/minecraft/class_634");
        boolean section=name.equals("net/minecraft/class_846$class_851");
        if(!section && !client && !network && !lamp && !body && !wood && !items && !batch && !packets && !level && !world && !chunks && !mirror && !input && !toggle && !game && !state && !graphics && !renderer)return null;
        boolean spread=!classic && loader!=null && loader.getResource(TICKS+".class")!=null;
        if(!spread && (section || network || lamp || body || wood)) return null;
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,0);
        boolean lists=world && listsSections(reader);
        boolean modern=world && jomlWorld(reader);
        boolean echo=world && spread && echoes(reader);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                var out=super.visitMethod(flags,method,desc,sig,exceptions);
                // A kind of wood is the key for every sign on every frame. Its hash went through
                // all of its sounds. Its name alone does as well.
                if(wood && method.equals("hashCode") && desc.equals("()I")){
                    out.visitCode();
                    out.visitVarInsn(Opcodes.ALOAD,0);
                    out.visitMethodInsn(Opcodes.INVOKEVIRTUAL,name,"comp_1299","()Ljava/lang/String;",false);
                    out.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/lang/String","hashCode","()I",false);
                    out.visitInsn(Opcodes.IRETURN);
                    out.visitMaxs(1,1);
                    out.visitEnd();
                    return null;
                }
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
                String type=VR+"render/VivecraftItemRendering$VivecraftItemTransformType;";
                boolean held=items && method.equals("applyFirstPersonItemTransforms");
                if(held && !desc.equals("(Lnet/minecraft/class_4587;L"+type+"ZLnet/minecraft/class_742;FFLnet/minecraft/class_1799;Lnet/minecraft/class_1268;)V"))
                    throw new IllegalStateException("Unsupported Vivecraft item transform");
                return new MethodVisitor(Opcodes.ASM9,out){
                    boolean uploads,lights;
                    @Override public void visitLdcInsn(Object value){
                        super.visitLdcInsn(batch && value.equals(7000000.)?(Object)25000000.:value);
                    }
                    @Override public void visitInsn(int op){
                        if(op==Opcodes.IRETURN && lamp && method.equals("method_15516")) super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"lightDone","()V",false);
                        super.visitInsn(op);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(body && method.equals("method_20736")?Math.max(stack,5):echo || spread && (world || game || client)?stack+3:stack,locals);}
                    @Override public void visitCode(){
                        super.visitCode();
                        if(spread && game && method.equals("method_1574") && desc.equals("()V"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"tick","()V",false);
                        if(spread && client && method.equals("method_18646") && desc.equals("(Lnet/minecraft/class_1297;)V")){
                            var now=new Label();
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"later","(Lnet/minecraft/class_638;Lnet/minecraft/class_1297;)Z",false);
                            super.visitJumpInsn(Opcodes.IFEQ,now);
                            super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(now);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        if(section && method.equals("method_72050") && desc.startsWith("(Ljava/util/Map;")){
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"prepare","(Ljava/util/Map;)V",false);
                        }
                        if(body && method.equals("method_20736") && desc.equals("(Lnet/minecraft/class_1297;Lnet/minecraft/class_243;Lnet/minecraft/class_238;Lnet/minecraft/class_1937;Ljava/util/List;)Lnet/minecraft/class_243;")){
                            var look=new Label();
                            for(int i=0;i<5;i++) super.visitVarInsn(Opcodes.ALOAD,i);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"free",desc.replace(")Lnet/minecraft/class_243;",")Z"),false);
                            super.visitJumpInsn(Opcodes.IFEQ,look);
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitInsn(Opcodes.ARETURN);
                            super.visitLabel(look);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        boolean sea=body && method.equals("method_5692") && desc.equals("(Lnet/minecraft/class_6862;D)Z");
                        if(sea || body && method.equals("method_65037") && desc.startsWith("(Ljava/util/List;") && desc.endsWith(")V")){
                            var look=new Label();
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            if(!sea) super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,sea?"dry":"untouched",
                                sea?"(Lnet/minecraft/class_1297;)Z":"(Lnet/minecraft/class_1297;Ljava/util/List;)Z",false);
                            super.visitJumpInsn(Opcodes.IFEQ,look);
                            if(sea) super.visitInsn(Opcodes.ICONST_0);
                            super.visitInsn(sea?Opcodes.IRETURN:Opcodes.RETURN);
                            super.visitLabel(look);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        if(echo && (method.equals("method_72917") || method.equals("method_74314")) && desc.endsWith(")V")){
                            var needed=new Label();
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"skip","()Z",false);
                            super.visitJumpInsn(Opcodes.IFEQ,needed);
                            super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(needed);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        if(lists && method.equals(SECTIONS)){
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,name,"field_45616","Lit/unimi/dsi/fastutil/objects/ObjectArrayList;");
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestTerrain","list",
                                "(Ljava/util/List;Lorg/joml/Matrix4fc;)Lnet/minecraft/class_11532;",false);
                            super.visitInsn(Opcodes.ARETURN);
                            super.visitLabel(new Label());
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        if(modern && desc.startsWith("(Lnet/minecraft/class_4184;Lnet/minecraft/class_4604;Z") && desc.endsWith("Z)V")
                                && (flags&Opcodes.ACC_STATIC)==0 && (method.equals("method_74752") || method.equals("method_3273"))){
                            var needed=new Label();
                            super.visitVarInsn(Opcodes.ALOAD,2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestCull","share",
                                "(Lnet/minecraft/class_4604;)Lnet/minecraft/class_4604;",false);
                            super.visitVarInsn(Opcodes.ASTORE,2);
                            super.visitVarInsn(Opcodes.ALOAD,2);
                            super.visitJumpInsn(Opcodes.IFNONNULL,needed);
                            super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(needed);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        if(!held) return;
                        var original=new Label();
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitVarInsn(Opcodes.ALOAD,1);
                        super.visitVarInsn(Opcodes.ALOAD,6);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestItems","apply",
                            "(Lnet/minecraft/class_4587;L"+type+"Lnet/minecraft/class_1799;)Z",false);
                        super.visitJumpInsn(Opcodes.IFEQ,original);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(original);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                    }
                    @Override public void visitFieldInsn(int op,String owner,String field,String descriptor){
                        lights=level && method.equals("method_38534") && op==Opcodes.GETFIELD && descriptor.equals("Ljava/util/Deque;");
                        uploads=chunks && method.equals("method_22761") && op==Opcodes.GETFIELD &&
                            owner.equals(name) && field.equals("field_4443");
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
                        if(lamp && method.equals("method_15516") && owner.equals(LONGS) && call.equals("iterator")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"changed","(L"+LONGS+";"+args.substring(1),false);
                            return;
                        }
                        if(spread && game && method.equals("method_1574") && owner.equals("net/minecraft/class_702") && call.equals("method_3057")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"particles","(Lnet/minecraft/class_702;)V",false);
                            return;
                        }
                        if(spread && world && method.equals("method_72917") && owner.equals(name) && call.equals("method_72914")){
                            super.visitInsn(Opcodes.DUP2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"part","(Lnet/minecraft/class_1297;F)F",false);
                            super.visitInsn(Opcodes.SWAP);
                            super.visitInsn(Opcodes.POP);
                        }
                        if(client && spread && owner.equals("net/minecraft/class_761") && (method.equals("method_8413") && call.equals("method_8570") || method.equals("method_16109") && call.equals("method_21596"))){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,call.equals("method_8570")?"blockChanged":"blockLooks","(L"+owner+";"+args.substring(1),false);
                            return;
                        }
                        if(network && method.equals("method_11100") && owner.equals("net/minecraft/class_2637") && call.equals("method_30621")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"change","(L"+owner+";"+args.substring(1),false);
                            return;
                        }
                        if(body && method.equals("method_17835") && owner.equals("net/minecraft/class_1937") && call.equals("method_20743")
                                && args.equals("(Lnet/minecraft/class_1297;Lnet/minecraft/class_238;)Ljava/util/List;")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"others","(Lnet/minecraft/class_1937;"+args.substring(1),false);
                            return;
                        }
                        if(echo && owner.equals("net/minecraft/class_11684") && call.equals("method_73002") && args.equals("()V")
                                && (method.equals("method_62214") || method.equals("method_62213"))){
                            super.visitInsn(method.equals("method_62214")?Opcodes.ICONST_0:Opcodes.ICONST_1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"draw","(Lnet/minecraft/class_11684;I)V",false);
                            return;
                        }
                        if(echo && method.equals("method_22710") && owner.equals("net/minecraft/class_702") && call.equals("method_74283")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"particles","(Lnet/minecraft/class_702;"+args.substring(1),false);
                            return;
                        }
                        if(echo && method.equals("method_22710") && owner.equals(name) && call.equals("method_32133")){
                            super.visitMethodInsn(op,owner,call,args,iface);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"begin","(Lnet/minecraft/class_4604;)Lnet/minecraft/class_4604;",false);
                            return;
                        }
                        // Keep Vivecraft's own priority and handed-binding checks. Supply
                        // the active Quest provider where SteamVR normally supplies origins.
                        if(input && method.equals("isEnabled") && owner.equals(VR+"provider/openvr_lwjgl/MCOpenVR")){
                            owner=PROVIDER;
                            if(call.equals("get")){
                                call="current";
                                args="()L"+PROVIDER+";";
                            }
                        }
                        if(world && owner.equals("net/minecraft/class_846") && call.equals("method_3627")
                                && args.equals("(Lnet/minecraft/class_846$class_851;Lnet/minecraft/class_6850;)V")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "rebuild","(Lnet/minecraft/class_846;"+args.substring(1),false);
                            return;
                        }
                        if(world && owner.equals("net/minecraft/class_846") && call.equals("method_22761") && args.equals("()V")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "upload","(Lnet/minecraft/class_846;)V",false);
                            return;
                        }
                        if(lights && owner.equals("java/util/Deque") && call.equals("poll") && args.equals("()Ljava/lang/Object;")){
                            lights=false;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "nextLight","(Ljava/util/Deque;)Ljava/lang/Object;",false);
                            return;
                        }
                        lights=false;
                        if(world && owner.equals("net/minecraft/class_3568") && call.equals("method_15516") && args.equals("()I")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "light","(Lnet/minecraft/class_3568;)I",false);
                            return;
                        }
                        if(world && method.equals("method_3269") && owner.equals("net/minecraft/class_846$class_851") &&
                                call.equals("method_3672") && args.equals("()Z")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "wanted","(Lnet/minecraft/class_846$class_851;)Z",false);
                            return;
                        }
                        if(uploads && owner.equals("java/util/Queue") && call.equals("poll") && args.equals("()Ljava/lang/Object;")){
                            uploads=false;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "nextUpload","(Ljava/util/Queue;)Ljava/lang/Object;",false);
                            return;
                        }
                        uploads=false;
                        if(packets && method.equals("method_74449") && owner.equals("java/util/Queue") && call.equals("isEmpty")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop","packetsDone","(Ljava/util/Queue;)Z",false);
                            return;
                        }
                        // Frames are timed elsewhere. This only gave the core to a chunk builder.
                        if(game && method.equals("method_1523") && owner.equals("java/lang/Thread") && call.equals("yield") && args.equals("()V")) return;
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
