package dev.voxyquest.runtime;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import jdk.internal.org.objectweb.asm.*;

/** Runtime-only adaptations for the pinned release. Do not rewrite the upstream jar. */
public final class VivecraftHooks implements ClassFileTransformer {
    public static void premain(String args,java.lang.instrument.Instrumentation vm){vm.addTransformer(new VivecraftHooks());}
    private static final String SHAPES="dev/voxyquest/vivecraft/QuestShapes";
    private static final String LATE="dev/voxyquest/vivecraft/LateSections"; // classic/LateSections.java
    private static final String PARTS="dev/voxyquest/vivecraft/QuestSections"; // classic/QuestSections.java
    private static final String VR="org/vivecraft/client_vr/";
    private static final String PROVIDER="dev/voxyquest/vivecraft/QuestProvider";
    private static final String GRAPHICS="dev/voxyquest/vivecraft/QuestGraphics";
    private static boolean provider(String owner){
        return owner.equals(VR+"provider/nullvr/NullVR") || owner.equals(VR+"provider/openvr_lwjgl/MCOpenVR");
    }
    private static final String SECTIONS="method_72157",SECTIONS_ARGS="(Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;";
    /** Minecraft had its own matrix classes before 1.19.3. */
    private static final String ECHO="dev/voxyquest/vivecraft/QuestEcho",TICKS="dev/voxyquest/vivecraft/QuestTicks",LOOP="dev/voxyquest/runtime/QuestLoop",LONGS="it/unimi/dsi/fastutil/longs/LongOpenHashSet";
    private static boolean has(ClassReader reader,String wanted){
        boolean[] found={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                if(method.equals(wanted)) found[0]=true;
                return null;
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return found[0];
    }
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
    private static final String EXTRACTOR="net/minecraft/client/renderer/extract/LevelExtractor";
    /** Since 1.21.8, and only when no mod has added its own code to that method. */
    private static boolean listsSections(ClassReader reader){
        if(Boolean.getBoolean("voxy.separateSections")) return false;
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                if(!method.equals(SECTIONS) || !desc.equals(SECTIONS_ARGS)) return null;
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitTypeInsn(int op,String owner){
                        if((owner.equals("net/minecraft/class_11282$class_12294") || owner.equals("net/minecraft/class_11282$class_11283")) && found[0]==0) found[0]=1;
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals(reader.getClassName())) found[0]=2;
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return found[0]==1 || OWN_SHAPES && !madeOnce(reader);
    }
    /**
     * Until 1.19.3 the game prepares every converter for worlds of older versions when it starts.
     * That took all cores and most of the memory for minutes. Each is also prepared when it is
     * needed, which is all that newer versions do for most of them.
     */
    private static byte[] converters(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean[] found={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                var out=super.visitMethod(flags,method,desc,sig,exceptions);
                if(!method.startsWith("build") || !desc.startsWith("(Ljava/util/concurrent/Executor;)")) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(call.equals("runAsync") && args.startsWith("(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)")){
                            found[0]=true;
                            super.visitInsn(Opcodes.POP2);
                            super.visitInsn(Opcodes.ACONST_NULL);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,owner,"completedFuture","(Ljava/lang/Object;)Ljava/util/concurrent/CompletableFuture;",false);
                        }else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
            }
        },0);
        return found[0]?writer.toByteArray():null;
    }
    // Minecraft 26 keeps the shapes of chunks in a class that this app replaces, so only QuestTerrain
    // can list them. But a mod may have put its own code into that method, as Fabric API does to hear
    // when it ends. Then the method stays, looks at no chunk, and what it made is exchanged at once.
    private static final boolean OWN_SHAPES=VivecraftHooks.class.getResource("/UberGpuBuffer.bin")!=null;
    private static final String LISTED="net/minecraft/class_11532";
    private static boolean made(String owner,String call){
        return call.equals("<init>") && (owner.equals(LISTED) || owner.equals(LISTED+"$DrawSeparate"));
    }
    private static boolean madeOnce(ClassReader reader){
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                if(!method.equals(SECTIONS) || !desc.equals(SECTIONS_ARGS)) return null;
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){if(made(owner,call)) found[0]++;}
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return found[0]==1;
    }
    /** Where a world is opened or prepared, see QuestLoop.hold. */
    private static byte[] waits(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(op==Opcodes.INVOKEVIRTUAL && call.equals("method_18857") && args.equals("(Ljava/util/function/BooleanSupplier;)V"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"hold","(Lnet/minecraft/class_1255;Ljava/util/function/BooleanSupplier;)V",false);
                        else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }
    /** The atlas goes through its moving pictures a part at a time. See QuestLoop.sprites. */
    private static byte[] pictures(byte[] bytes){
        var reader=new ClassReader(bytes);
        int[] found={0,0};
        boolean[] older={false}; // Until 1.21.4 a picture takes the texture that is bound.
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                if(!method.equals("method_4612") || !desc.equals("()V")) return null;
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals("java/util/List") && call.equals("iterator")) found[0]++;
                        if(owner.equals("net/minecraft/class_1058$class_7770")){found[1]++;older[0]=args.equals("()V");}
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(found[0]!=1 || found[1]!=1) return null; // Another version, or a mod has a way of its own.
        final boolean flips=older[0] && Boolean.getBoolean("voxy.classic");
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.equals("method_4612") || !desc.equals("()V")) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(!owner.equals("java/util/List") || !call.equals("iterator")){super.visitMethodInsn(op,owner,call,args,iface);return;}
                        if(flips){
                            super.visitInsn(Opcodes.DUP);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"net/minecraft/class_1059","method_4624","()I",false);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,FLIPS,"begin","(Ljava/util/List;Ljava/lang/Object;I)V",false);
                        }
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitLdcInsn(method);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"sprites","(Ljava/util/List;Ljava/lang/Object;Ljava/lang/String;)Ljava/util/Iterator;",false);
                    }
                    @Override public void visitInsn(int op){
                        if(flips && op==Opcodes.RETURN) super.visitMethodInsn(Opcodes.INVOKESTATIC,FLIPS,"end","()V",false);
                        super.visitInsn(op);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+4,locals);}
                };
            }
        },0);
        return writer.toByteArray();
    }
    private static final String FLIPS="dev/voxyquest/vivecraft/Flipbook",PICTURE="net/minecraft/class_7764",MIXER="net/minecraft/class_7764$class_4728",
        STATE="net/minecraft/class_7764$class_7765",FRAMES="net/minecraft/class_7764$class_5790",FRAME="net/minecraft/class_7764$class_5791",IMAGES="[Lnet/minecraft/class_1011;";
    /** Lets Flipbook have a frame first, or the mix of two. The game's own way stays for what it refuses. */
    private static byte[] flips(byte[] bytes,boolean mixed){
        String method=mixed?"method_24128":"method_45811",desc=mixed?"(IIL"+STATE+";)V":"(IIII"+IMAGES+")V";
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean[] found={false};
        // Since 1.21.4 a frame is a record.
        final boolean record=new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1).contains("comp_3445");
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String name,String takes,String sig,String[] errors){
                var out=super.visitMethod(flags,name,takes,sig,errors);
                if(!name.equals(method) || !takes.equals(desc)) return out;
                found[0]=true;
                return new MethodVisitor(Opcodes.ASM9,out){
                    private void own(String field,String type){
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        if(mixed) super.visitFieldInsn(Opcodes.GETFIELD,MIXER,"field_21757","L"+PICTURE+";");
                        if(field!=null) super.visitFieldInsn(Opcodes.GETFIELD,PICTURE,field,type);
                    }
                    private void state(String field){
                        super.visitVarInsn(Opcodes.ALOAD,3);
                        super.visitFieldInsn(Opcodes.GETFIELD,STATE,field,"I");
                    }
                    private void frames(String field,String type){
                        super.visitVarInsn(Opcodes.ALOAD,3);
                        super.visitFieldInsn(Opcodes.GETFIELD,STATE,"field_40546","L"+FRAMES+";");
                        super.visitFieldInsn(Opcodes.GETFIELD,FRAMES,field,type);
                    }
                    /** Which picture this frame shows, or for how long. */
                    private void frame(boolean next,boolean time){
                        frames("field_28472","Ljava/util/List;");
                        state("field_40544");
                        if(next){
                            super.visitInsn(Opcodes.ICONST_1);
                            super.visitInsn(Opcodes.IADD);
                            frames("field_28472","Ljava/util/List;");
                            super.visitMethodInsn(Opcodes.INVOKEINTERFACE,"java/util/List","size","()I",true);
                            super.visitInsn(Opcodes.IREM);
                        }
                        super.visitMethodInsn(Opcodes.INVOKEINTERFACE,"java/util/List","get","(I)Ljava/lang/Object;",true);
                        super.visitTypeInsn(Opcodes.CHECKCAST,FRAME);
                        super.visitFieldInsn(Opcodes.GETFIELD,FRAME,record?time?"comp_3446":"comp_3445":time?"field_28476":"field_28475","I");
                    }
                    @Override public void visitCode(){
                        super.visitCode();
                        own(null,null);
                        own("field_40540",IMAGES);own("field_40537","I");own("field_40538","I");
                        if(mixed) frames("field_28473","I");
                        super.visitVarInsn(Opcodes.ILOAD,1);
                        super.visitVarInsn(Opcodes.ILOAD,2);
                        if(mixed){
                            frame(false,false);frame(true,false);state("field_40545");frame(false,true);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,FLIPS,"mix","(Ljava/lang/Object;"+IMAGES+"IIIIIIIII)Z",false);
                        }else{
                            super.visitVarInsn(Opcodes.ILOAD,3);
                            super.visitVarInsn(Opcodes.ILOAD,4);
                            super.visitVarInsn(Opcodes.ALOAD,5);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,FLIPS,"frame","(Ljava/lang/Object;"+IMAGES+"IIIIII"+IMAGES+")Z",false);
                        }
                        var usual=new Label();
                        super.visitJumpInsn(Opcodes.IFEQ,usual);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(usual);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(Math.max(stack,14),locals);}
                };
            }
        },0);
        return found[0]?writer.toByteArray():null;
    }
    private static byte[] marks(byte[] bytes,boolean task){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean[] found={false}; // Until 1.21.1 a section takes its place as three numbers.
        String[] outer={null}; // Where a task has its section.
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public FieldVisitor visitField(int flags,String own,String desc,String sig,Object value){
                if(desc.equals("Lnet/minecraft/class_846$class_851;")) outer[0]=own;
                return super.visitField(flags,own,desc,sig,value);
            }
            @Override public void visitEnd(){
                if(!task) for(String field:new String[]{"voxyStamp","voxyStood","voxyHolds"}) super.visitField(Opcodes.ACC_PUBLIC,field,"I",null,null);
                super.visitEnd();
            }
            @Override public MethodVisitor visitMethod(int flags,String own,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,own,desc,sig,errors);
                found[0]|=own.equals("method_3653") && desc.equals("(III)V");
                boolean marks=own.equals("method_3654") && desc.equals("(Z)V") || own.equals("method_3675") && desc.equals("()V");
                return new MethodVisitor(Opcodes.ASM9,out){
                    // The mesh of a section is the only thing that is kept like this here.
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        super.visitMethodInsn(op,owner,call,args,iface);
                        if(owner.equals("java/util/concurrent/atomic/AtomicReference") && call.equals("set")){
                            found[0]|=task;
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            if(task) super.visitFieldInsn(Opcodes.GETFIELD,reader.getClassName(),outer[0],"Lnet/minecraft/class_846$class_851;");
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"meshed","(Ljava/lang/Object;)V",false);
                        }
                    }
                    @Override public void visitCode(){
                        super.visitCode();
                        if(!marks) return;
                        if(own.equals("method_3654")) super.visitVarInsn(Opcodes.ILOAD,1);
                        else super.visitInsn(Opcodes.ICONST_0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/Visible","mark","(Z)V",false);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(Math.max(stack,1),locals);}
                };
            }
        },0);
        return found[0]?writer.toByteArray():null;
    }
    /** The list of sections in view is not emptied before it is known that another one is needed. */
    private static byte[] keeps(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String own,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,own,desc,sig,errors);
                String asks=own.equals("method_3269")?"unbuilt":own.equals("method_22710")?"furnished":null;
                if(asks!=null) return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals("it/unimi/dsi/fastutil/objects/ObjectArrayList") && call.equals("iterator"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/Visible",asks,"(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;",false);
                        else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
                if(!own.equals("method_38551") || !desc.equals("(Lnet/minecraft/class_4604;)V")) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals("it/unimi/dsi/fastutil/objects/ObjectArrayList") && call.equals("clear")){
                            found[0]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/Visible","empty","(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;)V",false);
                        }else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
            }
        },0);
        return found[0]==1?writer.toByteArray():null;
    }
    private static final String STEADY="dev/voxyquest/vivecraft/Steady",TARGET="net/minecraft/class_276",COLOURS="net/minecraft/class_6491";
    /** See Steady. */
    private static byte[] steady(byte[] bytes,String name){
        boolean target=name.equals(TARGET),draws=name.equals("net/minecraft/class_757");
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String own,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,own,desc,sig,errors);
                boolean leaves=target && own.equals("method_1230") && desc.endsWith(")V") || draws && own.equals("method_3192") && desc.endsWith("Z)V");
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitCode(){
                        super.visitCode();
                        if(!leaves) return;
                        found[0]++;
                        var goes=new Label();
                        if(target) super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,STEADY,target?"stays":"drawn",target?"(L"+TARGET+";)Z":"()Z",false);
                        super.visitJumpInsn(Opcodes.IFEQ,goes);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(goes);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                        super.visitInsn(Opcodes.NOP); // There may be a frame right behind.
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(!target && !draws && op==Opcodes.INVOKESTATIC && owner.equals(COLOURS) && call.equals("method_24895")){
                            found[0]++;
                            super.visitMethodInsn(op,STEADY,name.equals("net/minecraft/class_638")?"sky":"fog",args,false);
                        }else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(Math.max(stack,1),locals);}
                };
            }
        },0);
        return found[0]==0?null:writer.toByteArray();
    }
    /** The search gives its result to Visible as well, on its own thread. */
    private static byte[] searched(byte[] bytes,String name){
        boolean inside=name.equals("net/minecraft/class_8679");
        String storage="net/minecraft/class_8679$class_6600",method=inside?"method_52825":"method_34808",first=inside?"(L"+storage+";":"(Ljava/util/LinkedHashSet;";
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String own,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,own,desc,sig,errors);
                if(!own.equals(method) || !desc.startsWith(first) || !desc.endsWith(")V") || (flags&Opcodes.ACC_STATIC)!=0) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitInsn(int op){
                        if(op==Opcodes.RETURN){
                            found[0]++;
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            if(inside) super.visitFieldInsn(Opcodes.GETFIELD,storage,"field_34819","Ljava/util/LinkedHashSet;");
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/Visible","searched","(Ljava/util/LinkedHashSet;)V",false);
                        }
                        super.visitInsn(op);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+1,locals);}
                };
            }
        },0);
        return found[0]==0?null:writer.toByteArray();
    }
    /** See Visible. */
    private static byte[] visible(byte[] bytes,String name){
        String method=name.equals("net/minecraft/class_8679")?"method_52828":"method_38551",near="dev/voxyquest/vivecraft/Visible";
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0,0,0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String own,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,own,desc,sig,errors);
                if(!own.equals(method) || !desc.startsWith("(Lnet/minecraft/class_4604;")) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals("java/util/LinkedHashSet") && call.equals("iterator")){
                            found[0]++;
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,near,"iterator","(Ljava/util/LinkedHashSet;Lnet/minecraft/class_4604;)Ljava/util/Iterator;",false);
                        }else if(call.equals("method_40051") && args.equals("()Lnet/minecraft/class_238;")) found[1]++; // The section itself stays.
                        else if(owner.equals("net/minecraft/class_4604") && call.equals("method_23093")){
                            found[2]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,near,"test","(Lnet/minecraft/class_4604;Lnet/minecraft/class_846$class_851;)Z",false);
                        }else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+1,locals);}
                };
            }
        },0);
        return found[0]==1 && found[1]==1 && found[2]==1?writer.toByteArray():null;
    }
    private static final String WATER="net/minecraft/class_6350$class_5832",SKY="dev/voxyquest/vivecraft/OpenSky",PLACE="net/minecraft/class_6910$class_6912",BLOCK="Lnet/minecraft/class_2680;";
    /** See OpenSky. Since 1.19.3 the game asks about the middle first, which that counts on. */
    private static byte[] sky(byte[] bytes){
        String asks="(L"+PLACE+";D)"+BLOCK;
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0,0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public void visitEnd(){super.visitField(Opcodes.ACC_PUBLIC,"voxySky","[Ljava/lang/Object;",null,null);super.visitEnd();}
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(method.equals("<init>")) return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitInsn(int op){
                        if(op==Opcodes.RETURN){
                            found[0]++;
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,WATER,"field_28817","[J");
                            super.visitInsn(Opcodes.ARRAYLENGTH);
                            super.visitTypeInsn(Opcodes.ANEWARRAY,"java/lang/Object");
                            super.visitFieldInsn(Opcodes.PUTFIELD,WATER,"voxySky","[Ljava/lang/Object;");
                        }
                        super.visitInsn(op);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(Math.max(stack,2),locals);}
                };
                if(!method.equals("method_38317") || !desc.equals(asks)) return out;
                found[1]++;
                return new MethodVisitor(Opcodes.ASM9,out){
                    private void own(String field,String type){super.visitVarInsn(Opcodes.ALOAD,0);super.visitFieldInsn(Opcodes.GETFIELD,WATER,field,type);}
                    private void place(String axis){super.visitVarInsn(Opcodes.ALOAD,1);super.visitMethodInsn(Opcodes.INVOKEINTERFACE,PLACE,axis,"()I",true);}
                    @Override public void visitCode(){
                        super.visitCode();
                        Label usual=new Label(),none=new Label();
                        super.visitVarInsn(Opcodes.DLOAD,2);
                        super.visitInsn(Opcodes.DCONST_0);
                        super.visitInsn(Opcodes.DCMPL);
                        super.visitJumpInsn(Opcodes.IFGT,usual); // Rock.
                        own("voxySky","[Ljava/lang/Object;");own("field_28817","[J");
                        own("field_34579","Lnet/minecraft/class_6574;");own("field_34580","Lnet/minecraft/class_6350$class_6565;");own("field_34578","Lnet/minecraft/class_6568;");
                        own("field_28822","I");own("field_28823","I");own("field_28824","I");own("field_28825","I");own("field_28826","I");
                        place("comp_371");place("comp_372");place("comp_373");
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,SKY,"at","([Ljava/lang/Object;[JLnet/minecraft/class_6574;Lnet/minecraft/class_6350$class_6565;Lnet/minecraft/class_6568;IIIIIIII)"+BLOCK,false);
                        super.visitInsn(Opcodes.DUP);
                        super.visitJumpInsn(Opcodes.IFNULL,none);
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitInsn(Opcodes.ICONST_0);
                        super.visitFieldInsn(Opcodes.PUTFIELD,WATER,"field_28820","Z");
                        super.visitInsn(Opcodes.ARETURN);
                        super.visitLabel(none);
                        super.visitFrame(Opcodes.F_SAME1,0,null,1,new Object[]{"net/minecraft/class_2680"});
                        super.visitInsn(Opcodes.POP);
                        super.visitLabel(usual);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(Math.max(stack,14),locals);}
                };
            }
        },0);
        return found[0]==1 && found[1]==1?writer.toByteArray():null;
    }
    /** See Strongholds. Both calls have to be there, and the place that comes before them. */
    private static byte[] strongholds(byte[] bytes){
        String place="(Lnet/minecraft/class_6880;Lnet/minecraft/class_6871;)Ljava/util/concurrent/CompletableFuture;";
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        int[] found={0,0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.equals("method_46710") || !desc.equals(place)) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    private final java.util.ArrayList<Integer> at=new java.util.ArrayList<>(); // x, then z.
                    private boolean rounded;
                    @Override public void visitInsn(int op){super.visitInsn(op);rounded=op==Opcodes.L2I;}
                    @Override public void visitVarInsn(int op,int slot){
                        super.visitVarInsn(op,slot);
                        if(rounded && op==Opcodes.ISTORE) at.add(slot);
                        rounded=false;
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        rounded=false;
                        if(call.equals("supplyAsync") && args.equals("(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;") && at.size()==2){
                            found[0]++;
                            super.visitVarInsn(Opcodes.ILOAD,at.get(0));
                            super.visitVarInsn(Opcodes.ILOAD,at.get(1));
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,RINGS,"one","(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;II)Ljava/util/concurrent/CompletableFuture;",false);
                        }else if(call.equals("method_33791") && args.equals("(Ljava/util/List;)Ljava/util/concurrent/CompletableFuture;")){
                            found[1]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,RINGS,"all","(Ljava/util/List;)Ljava/util/concurrent/CompletableFuture;",false);
                        }else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+2,locals);}
                };
            }
        },0);
        return found[0]==1 && found[1]==1?writer.toByteArray():null;
    }
    private static final String RINGS="dev/voxyquest/vivecraft/Strongholds";
    private static final String TURNS="net/minecraft/class_11285";
    /** Asks Gles.ready instead of waiting for the GPU. */
    private static byte[] turns(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(!call.equals("awaitCompletion") || !args.equals("(J)Z")){super.visitMethodInsn(op,owner,call,args,iface);return;}
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitFieldInsn(Opcodes.GETFIELD,TURNS,"field_60114","[Lcom/mojang/blaze3d/buffers/GpuBuffer;");
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitFieldInsn(Opcodes.GETFIELD,TURNS,"field_60116","I");
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","ready","(L"+owner+";J[Lcom/mojang/blaze3d/buffers/GpuBuffer;I)Z",false);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+2,locals);}
                };
            }
        },0);
        return writer.toByteArray();
    }
    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,ProtectionDomain domain,byte[] bytes){
        if(name==null) return null;
        if(name.equals("com/mojang/datafixers/DataFixerBuilder")) return converters(bytes);
        if(name.equals(Panel.HELPER)) return Panel.patch(loader,bytes,"renderAndSubmit");
        if(name.equals("net/minecraft/class_310")){
            byte[] calmer=Panel.patch(loader,bytes,"renderFrame");
            if(calmer!=null) bytes=calmer;
        }
        if(name.startsWith(Lights.MOD)) return Lights.patch(loader,name.substring(Lights.MOD.length()),bytes);
        if(name.equals("net/minecraft/class_7196") || name.equals("net/minecraft/class_525")) return waits(bytes);
        if(name.equals(TURNS)) return turns(bytes);
        if(name.equals("net/minecraft/class_1059")) return pictures(bytes);
        if(Boolean.getBoolean("voxy.classic") && name.equals("net/minecraft/class_846$class_851")){byte[] marked=marks(bytes,false);if(marked!=null) bytes=marked;}
        if(Boolean.getBoolean("voxy.classic") && name.equals("net/minecraft/class_846$class_849")){
            var reader=new ClassReader(bytes);
            var writer=new ClassWriter(reader,0);
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public void visitEnd(){super.visitField(Opcodes.ACC_PUBLIC,"voxyLayers","I",null,null);super.visitEnd();}
            },0);
            return writer.toByteArray(); // See QuestSections.layers.
        }
        if(Boolean.getBoolean("voxy.classic") && name.equals("net/minecraft/class_846$class_851$class_4578")) return marks(bytes,true); // Until 1.20.4 it takes its mesh here.
        if(Boolean.getBoolean("voxy.classic") && (name.equals("net/minecraft/class_8679") || name.equals("net/minecraft/class_761"))){
            byte[] faster=visible(bytes,name);
            if(faster!=null) System.setProperty("voxy.visible","true"); // See Visible.empty.
            if(faster!=null){byte[] told=searched(faster,name);if(told!=null) faster=told;}
            // Since 1.21.2 a frame is a graph of steps, and Visible is not needed.
            if(name.equals("net/minecraft/class_761") && !new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1).contains("net/minecraft/class_9909")){
                byte[] keeps=keeps(faster==null?bytes:faster);
                if(keeps!=null) faster=keeps;
            }
            if(name.equals("net/minecraft/class_8679")) return faster;
            if(faster!=null) bytes=faster;
        }
        if(Boolean.getBoolean("voxy.classic") && (name.equals(TARGET) || name.equals("net/minecraft/class_757") || name.equals("net/minecraft/class_758"))) return steady(bytes,name);
        if(Boolean.getBoolean("voxy.classic") && name.equals("net/minecraft/class_638")){byte[] calmer=steady(bytes,name);if(calmer!=null) bytes=calmer;}
        if(name.equals(WATER) && Boolean.getBoolean("voxy.openSky") && !Boolean.getBoolean("voxy.allSky")) return sky(bytes);
        if(name.equals("net/minecraft/class_7869") && Boolean.getBoolean("voxy.classic") && !Boolean.getBoolean("voxy.allStrongholds")) return strongholds(bytes);
        if(Boolean.getBoolean("voxy.classic") && (name.equals(PICTURE) || name.equals(MIXER))) return flips(bytes,!name.equals(PICTURE));
        boolean toggle=name.startsWith(VR+"settings/VRSettings$VrOptions$");
        boolean world=name.equals("net/minecraft/class_761");
        boolean chunks=name.equals("net/minecraft/class_846");
        boolean game=name.equals("net/minecraft/class_310");
        boolean packets=name.equals("net/minecraft/class_11980"); // Since 1.21.9.
        // The client asks the server for as many chunks as it reads in 7 ms of one tick.
        // Read over several frames, the same number takes longer on the clock.
        boolean batch=name.equals("net/minecraft/class_8760");
        boolean state=name.equals(VR+"VRState");
        boolean classic=Boolean.getBoolean("voxy.classic"); // Vivecraft's own OpenGL code runs as it is.
        boolean graphics=!classic && name.equals(VR+"render/helpers/graphics/GraphicsHelper");
        boolean renderer=!classic && name.equals(VR+"provider/VRRenderer");
        boolean input=name.equals(VR+"provider/openvr_lwjgl/VRInputAction");
        boolean mirror=name.equals(VR+"render/helpers/ShaderHelper");
        boolean items=name.equals(VR+"render/VivecraftItemRendering");
        // Vanilla classes that take most of the time when a lot happens at once.
        boolean lamp=name.equals("net/minecraft/class_3558");
        boolean body=name.equals("net/minecraft/class_1297");
        boolean wood=name.equals("net/minecraft/class_4719");
        boolean client=name.equals("net/minecraft/class_638");
        boolean network=name.equals("net/minecraft/class_634");
        boolean section=name.equals("net/minecraft/class_846$class_851");
        boolean dust=name.equals("net/minecraft/class_702");
        // Until 1.21.4 every layer of a chunk section has a vertex buffer of its own.
        boolean buffer=classic && (name.equals("net/minecraft/class_291") || name.equals("net/minecraft/class_846$class_10896"));
        boolean order=classic && name.equals("com/mojang/blaze3d/systems/RenderSystem$class_5590");
        boolean view=classic && name.equals("net/minecraft/class_4604");
        if(!view && !order && !buffer && !section && !client && !network && !lamp && !body && !wood && !items && !batch && !packets && !dust && !world && !chunks && !mirror && !input && !toggle && !game && !state && !graphics && !renderer)return null;
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,0);
        boolean lists=world && listsSections(reader);
        boolean echo=world && !classic && echoes(reader);
        boolean shapes=dust || world && has(reader,"method_22977");
        boolean[] planes={false}; // Until 1.19.2 that is all a frustum keeps.
        final boolean shared=world && OWN_SHAPES && !lists;
        if(shared) System.err.println("VoxyClient lists the chunks inside of a mod's code");
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public void visitEnd(){
                if(view && planes[0]) super.visitField(Opcodes.ACC_PUBLIC,"voxyMatrix","Ljava/lang/Object;",null,null);
                if(buffer) for(String field:new String[]{"voxyKind","voxyMesh","voxyIndex","voxyUsed","voxyArea"}) super.visitField(Opcodes.ACC_PUBLIC,field,"I",null,null);
                super.visitEnd();
            }
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] exceptions){
                // In 1.18.2 the first of these only calls the second one, perhaps later.
                boolean filled=buffer && (method.equals("method_1352") && !desc.equals("(Lnet/minecraft/class_287;)V") || method.equals("method_60829") || method.equals("method_22644"));
                // 1.21.5: the layer comes first.
                boolean late=classic && section && (method.equals("method_68532") || method.equals("method_68535"))
                    && desc.startsWith("(Lnet/minecraft/class_1921;") && (flags&Opcodes.ACC_STATIC)==0;
                boolean seen=view && method.equals("method_23092") && desc.equals("(Lnet/minecraft/class_1159;Lnet/minecraft/class_1159;)V");
                planes[0]|=seen;
                boolean grows=order && method.equals("method_31920") && desc.equals("(I)V");
                boolean layers=classic && world && method.equals("method_3251");
                // Here every layer of a section gets its vertex buffer, whether it will have anything in it or not.
                boolean names=classic && section && method.equals("<init>");
                boolean single=buffer && name.equals("net/minecraft/class_291");
                boolean makes=single && method.equals("<init>"),closes=single && method.equals("close") && desc.equals("()V");
                var made=super.visitMethod(flags,method,desc,sig,exceptions);
                // Essential works out how the player stands and adds its hats and wings, for each eye.
                // An eye that repeats earlier drawing throws that away, so there it need not start.
                boolean worn=echo && method.endsWith("$renderExtraClientCosmeticGeometry") && desc.endsWith(")V");
                var out=!worn?made:new MethodVisitor(Opcodes.ASM9,made){
                    @Override public void visitCode(){
                        super.visitCode();
                        var draw=new Label();
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"skip","()Z",false);
                        super.visitJumpInsn(Opcodes.IFEQ,draw);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(draw);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                    }
                };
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
                        if(op==Opcodes.RETURN && names){
                            super.visitInsn(Opcodes.ICONST_0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","sectionNames","(Z)V",false);
                        }
                        if(op==Opcodes.IRETURN && lamp && method.equals("method_15516")) super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"lightDone","()V",false);
                        if(op==Opcodes.RETURN && shapes && dust && method.equals("method_3049"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,SHAPES,"particlesDone","()V",false);
                        if(op==Opcodes.RETURN && grows){
                            super.visitInsn(Opcodes.ICONST_0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"shared","(Z)V",false);
                        }
                        if(op==Opcodes.RETURN && late){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LATE,"end","()V",false);
                        }
                        if(op==Opcodes.RETURN && filled){
                            // Minecraft's code no longer has the buffer at hand here. PARTS remembers it.
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"end","()V",false);
                        }
                        if(op==Opcodes.ARETURN && classic && section && method.equals("method_3656") && desc.endsWith(")Lnet/minecraft/class_291;")){
                            super.visitInsn(Opcodes.DUP);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"note","(Lnet/minecraft/class_291;Lnet/minecraft/class_846$class_851;Lnet/minecraft/class_1921;)V",false);
                        }
                        super.visitInsn(op);
                    }
                    @Override public void visitMaxs(int stack,int locals){super.visitMaxs(layers?stack+8:seen || grows || buffer || classic && (section || chunks)?stack+3:body && method.equals("method_20736")?Math.max(stack,5):lists && method.equals(SECTIONS)?Math.max(stack,8):echo || world || game || client || dust?stack+3:stack,locals);}
                    @Override public void visitCode(){
                        super.visitCode();
                        if(names){
                            super.visitInsn(Opcodes.ICONST_1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","sectionNames","(Z)V",false);
                        }
                        if(seen){
                            for(int i=0;i<3;i++) super.visitVarInsn(Opcodes.ALOAD,i);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestCull","combined","(Lnet/minecraft/class_1159;Lnet/minecraft/class_1159;)Ljava/lang/Object;",false);
                            super.visitFieldInsn(Opcodes.PUTFIELD,name,"voxyMatrix","Ljava/lang/Object;");
                        }
                        if(grows){
                            super.visitInsn(Opcodes.ICONST_1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"shared","(Z)V",false);
                        }
                        if(late){
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LATE,"begin","(L"+name+";Lnet/minecraft/class_1921;)V",false);
                        }
                        if(classic && section && method.equals("method_68533")){
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitVarInsn(Opcodes.ALOAD,2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"prepare",desc.substring(0,desc.indexOf(')'))+")V",false);
                        }
                        if(filled && single){
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitInsn(Opcodes.ICONST_1);
                            super.visitFieldInsn(Opcodes.PUTFIELD,name,"voxyUsed","I");
                        }
                        if(filled || buffer && method.equals("close")){
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,filled?"begin":"closed","(L"+name+";)V",false);
                        }
                        if(classic && chunks && method.equals("method_3635") && desc.contains(";Lnet/minecraft/class_291;)")){
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitVarInsn(Opcodes.ALOAD,2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"prepare",desc.substring(0,desc.indexOf(')'))+")V",false);
                        }
                        if(classic && world && method.equals("method_3279") && desc.equals("()V"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"reload","()V",false);
                        if(game && method.equals("method_1574") && desc.equals("()V"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"tick","()V",false);
                        if(client && method.equals("method_18646") && desc.equals("(Lnet/minecraft/class_1297;)V")){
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
                        boolean one=world && method.equals("method_22977") && desc.startsWith("(Lnet/minecraft/class_1297;DDDF");
                        if(shapes && (one || dust && method.equals("method_3049"))){
                            var needed=new Label();
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,SHAPES,one?"skip":"particles","()Z",false);
                            super.visitJumpInsn(Opcodes.IFEQ,needed);
                            super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(needed);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            super.visitInsn(Opcodes.NOP); // The method may begin with a frame of its own.
                        }
                        // Until 1.21.8 one method draws a mob or an item. The part of a tick is its first float.
                        if(world && method.equals("method_22977") && desc.startsWith("(Lnet/minecraft/class_1297;DDDF")){
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitVarInsn(Opcodes.FLOAD,8);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"part","(Lnet/minecraft/class_1297;F)F",false);
                            super.visitVarInsn(Opcodes.FSTORE,8);
                        }
                        if(dust && (method.equals("method_74283") || method.equals("method_3049")) && (flags&Opcodes.ACC_STATIC)==0){
                            int at=1;
                            for(var argument:Type.getArgumentTypes(desc)){
                                if(argument.getSort()==Type.FLOAT){
                                    super.visitVarInsn(Opcodes.FLOAD,at);
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"particlePart","(F)F",false);
                                    super.visitVarInsn(Opcodes.FSTORE,at);
                                    break;
                                }
                                at+=argument.getSize();
                            }
                        }
                        if(section && method.equals("method_72050") && desc.startsWith("(Ljava/util/Map;")){
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestBuild","prepare","(Ljava/util/Map;)V",false);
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
                            for(int i=2;i<8;i+=2) super.visitVarInsn(Opcodes.DLOAD,i);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestTerrain","list",
                                "(Ljava/util/List;Lorg/joml/Matrix4fc;DDD)Lnet/minecraft/class_11532;",false);
                            super.visitInsn(Opcodes.ARETURN);
                            super.visitLabel(new Label());
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                            return;
                        }
                        if(world && desc.startsWith("(Lnet/minecraft/class_4184;Lnet/minecraft/class_4604;Z") && desc.endsWith("Z)V")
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
                        lights=client && method.equals("method_38534") && op==Opcodes.GETFIELD && descriptor.equals("Ljava/util/Deque;");
                        uploads=chunks && method.equals("method_22761") && op==Opcodes.GETFIELD &&
                            owner.equals(name) && field.equals("field_4443");
                        if(toggle && method.equals("onOptionChange") && op==Opcodes.PUTSTATIC &&
                           owner.equals(VR+"VRState") && field.equals("VR_ENABLED") && descriptor.equals("Z")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop",
                                "requestFromSettings","(Z)V",false);
                            return;
                        }
                        if(shared && field.equals("field_45616") && op==Opcodes.GETFIELD && (method.equals(SECTIONS) || method.equals("extractSectionDrawGroups"))){
                            super.visitFieldInsn(op,owner,field,descriptor);
                            super.visitInsn(Opcodes.POP);
                            super.visitTypeInsn(Opcodes.NEW,"it/unimi/dsi/fastutil/objects/ObjectArrayList");
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESPECIAL,"it/unimi/dsi/fastutil/objects/ObjectArrayList","<init>","()V",false);
                            return;
                        }
                        // Until 1.20.1 Vivecraft sets the game's own mark that all chunks need a search. See QuestCull.
                        if(world && method.endsWith("$alwaysUpdateCull") && op==Opcodes.PUTFIELD && owner.equals(name) && descriptor.equals("Z")){
                            super.visitInsn(Opcodes.POP);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,owner,field,descriptor);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestCull","again","(Z)Z",false);
                        }
                        super.visitFieldInsn(op,owner,field,descriptor);
                    }
                    @Override public void visitTypeInsn(int op,String owner){
                        super.visitTypeInsn(op,state && op==Opcodes.NEW && provider(owner)?PROVIDER:owner);
                    }
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        // A layer of a section gets a name without asking OpenGL, and asks for nothing to be
                        // deleted that never held anything. At 16 chunks that is 390,000 calls each time.
                        if(makes && owner.equals("com/mojang/blaze3d/platform/GlStateManager") && args.equals("()I") && (call.equals("_glGenBuffers") || call.equals("_glGenVertexArrays"))){
                            var done=new Label();
                            var locals=new java.util.ArrayList<Object>(java.util.List.of(name));
                            for(var argument:Type.getArgumentTypes(desc)) locals.add(argument.getInternalName());
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","sectionName","()I",false);
                            super.visitInsn(Opcodes.DUP);
                            super.visitJumpInsn(Opcodes.IFNE,done);
                            super.visitInsn(Opcodes.POP);
                            super.visitMethodInsn(op,owner,call,args,iface);
                            super.visitLabel(done);
                            super.visitFrame(Opcodes.F_FULL,locals.size(),locals.toArray(),2,new Object[]{name,Opcodes.INTEGER});
                            super.visitInsn(Opcodes.NOP);
                            return;
                        }
                        if(closes && owner.equals("com/mojang/blaze3d/systems/RenderSystem") && args.equals("(I)V") && (call.equals("glDeleteBuffers") || call.equals("glDeleteVertexArrays"))){
                            Label unused=new Label(),done=new Label();
                            super.visitInsn(Opcodes.DUP);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,name,"voxyUsed","I");
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","unusedName","(II)Z",false);
                            super.visitJumpInsn(Opcodes.IFNE,unused);
                            super.visitMethodInsn(op,owner,call,args,iface);
                            super.visitJumpInsn(Opcodes.GOTO,done);
                            super.visitLabel(unused);
                            super.visitFrame(Opcodes.F_FULL,1,new Object[]{name},1,new Object[]{Opcodes.INTEGER});
                            super.visitInsn(Opcodes.POP);
                            super.visitLabel(done);
                            super.visitFrame(Opcodes.F_FULL,1,new Object[]{name},0,new Object[0]);
                            super.visitInsn(Opcodes.NOP);
                            return;
                        }
                        if(shapes && world && owner.equals("net/minecraft/class_898") && call.equals("method_3950") && args.equals("(Lnet/minecraft/class_1297;Lnet/minecraft/class_4604;DDD)Z")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,SHAPES,"visible","(L"+owner+";"+args.substring(1),false);
                            return;
                        }
                        if(shapes && world && owner.equals("net/minecraft/class_4618") && call.equals("method_23285")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,SHAPES,"done","(L"+owner+";)V",false);
                            return;
                        }
                        if(shapes && world && owner.equals("net/minecraft/class_824") && call.equals("method_3555")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,SHAPES,"chest","(L"+owner+";"+args.substring(1),false);
                            return;
                        }
                        if(layers && call.equals("drawMultipleIndexed")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LATE,"draw","(L"+owner+";"+args.substring(1),false);
                            return;
                        }
                        if(layers && call.equals("listIterator") && args.equals("(I)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;")){
                            int at=2;
                            for(var argument:Type.getArgumentTypes(desc)){
                                if(argument.getSort()==Type.DOUBLE) break;
                                if(argument.getInternalName().equals("net/minecraft/class_4587")) at++;
                            }
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            for(int i=0;i<3;i++) super.visitVarInsn(Opcodes.DLOAD,at+i*2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PARTS,"iterator",
                                "(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;ILnet/minecraft/class_1921;DDD)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;",false);
                            return;
                        }
                        if(lamp && method.equals("method_15516") && owner.equals(LONGS) && call.equals("iterator")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"changed","(L"+LONGS+";"+args.substring(1),false);
                            return;
                        }
                        if(game && method.equals("method_1574") && owner.equals("net/minecraft/class_638") && call.equals("method_2941") && args.equals("(III)V")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"surroundings","(Lnet/minecraft/class_638;III)V",false);
                            return;
                        }
                        if(game && method.equals("method_1574") && owner.equals("net/minecraft/class_702") && call.equals("method_3057")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"particles","(Lnet/minecraft/class_702;)V",false);
                            return;
                        }
                        if(world && method.equals("method_72917") && owner.equals(name) && call.equals("method_72914")){
                            super.visitInsn(Opcodes.DUP2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,TICKS,"part","(Lnet/minecraft/class_1297;F)F",false);
                            super.visitInsn(Opcodes.SWAP);
                            super.visitInsn(Opcodes.POP);
                        }
                        if(client && owner.equals("net/minecraft/class_761") && (method.equals("method_8413") && call.equals("method_8570") || method.equals("method_16109") && call.equals("method_21596"))){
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
                        if(shared && method.equals(SECTIONS) && made(owner,call)){
                            super.visitMethodInsn(op,owner,call,args,iface);
                            super.visitInsn(Opcodes.POP);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,name,"sectionRenderDispatcher","Lnet/minecraft/class_846;");
                            super.visitVarInsn(Opcodes.ALOAD,0);super.visitFieldInsn(Opcodes.GETFIELD,name,"field_45616","Lit/unimi/dsi/fastutil/objects/ObjectArrayList;");
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestTerrain","list",
                                "(Lnet/minecraft/class_846;Ljava/util/List;Lorg/joml/Matrix4fc;)L"+LISTED+";",false);
                            return;
                        }
                        if(name.equals(EXTRACTOR) && owner.equals(name) && method.equals("extractPlayerState") && call.equals("extractEntity") && args.startsWith("(Lnet/minecraft/class_1297;F)L")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestCull","player","(Ljava/lang/Object;Ljava/lang/Object;F)Ljava/lang/Object;",false);
                            super.visitTypeInsn(Opcodes.CHECKCAST,Type.getReturnType(args).getInternalName());
                            return;
                        }
                        if(name.equals(EXTRACTOR) && method.equals("extract") && call.equals("visibleSections") && args.equals("()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;")){
                            super.visitMethodInsn(op,owner,call,args,iface);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestCull","unchecked","(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",false);
                            return;
                        }
                        if(world && method.endsWith("$alwaysUpdateCull") && op==Opcodes.INVOKEVIRTUAL && args.equals("()V")){ // Vivecraft's.
                            super.visitLdcInsn(call);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/QuestCull","search","(Ljava/lang/Object;Ljava/lang/String;)V",false);
                            return;
                        }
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
                        if(world && owner.equals("net/minecraft/class_3568") && call.equals("method_15516") && args.equals("(IZZ)I")){ // Until 1.19.4.
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"light","(Lnet/minecraft/class_3568;IZZ)I",false);
                            return;
                        }
                        if(game && method.equals("method_1523") && owner.equals(name) && call.equals("method_5383") && args.equals("()V")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"tasks","(Lnet/minecraft/class_1255;)V",false);
                            return;
                        }
                        // Frames are timed elsewhere. This only gave the core to a chunk builder.
                        if(game && method.equals("method_1523") && owner.equals("java/lang/Thread") && call.equals("yield") && args.equals("()V")) return;
                        if(game && owner.equals(name) && call.equals("method_1523") && args.equals("(Z)V")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/QuestLoop","step","(Ljava/lang/Object;Z)V",false);
                            return;
                        }
                        if(state && call.equals("<init>") && provider(owner)) owner=PROVIDER;
                        if(game && owner.equals("net/minecraft/class_1060") && (call.equals("method_76322") || call.equals("method_4622")) && args.equals("()V")){
                            super.visitLdcInsn(call);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"textures","(Ljava/lang/Object;Ljava/lang/String;)V",false);
                            return;
                        }
                        // Since 26.2 the game draws its loading screens with this, and not a whole tick.
                        if(game && owner.equals(name) && call.equals("renderFrame") && args.equals("(Z)V") && !method.equals("method_1523") && !method.equals("<init>")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"picture","(Ljava/lang/Object;Z)V",false);
                            return;
                        }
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
    /** Lets the menu's panel stay for a frame when it takes long to make. See QuestPanel. */
    static final class Panel {
        static final String HELPER=VR+"render/helpers/VRPassHelper";
        private static final String QUEST="dev/voxyquest/vivecraft/QuestPanel",RENDERER="net/minecraft/client/renderer/GameRenderer",TOOLS=VR+"render/helpers/";
        /** Two calls in one method, which must both be there exactly once. A mod may have wrapped one. */
        static byte[] patch(ClassLoader loader,byte[] bytes,String where){
            if(loader==null || loader.getResource(QUEST+".class")==null) return null;
            var reader=new ClassReader(bytes);
            var writer=new ClassWriter(reader,0);
            int[] found={0,0};
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    var code=super.visitMethod(flags,method,desc,sig,errors);
                    return !method.equals(where)?code:new MethodVisitor(Opcodes.ASM9,code){
                        @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                            boolean first=owner.equals(RENDERER) && call.equals("extract") && args.equals("(Lnet/minecraft/client/DeltaTracker;Z)V")
                                || owner.equals(TOOLS+"RenderHelper") && call.equals("drawMouseMenuQuad") && args.endsWith(";II)V");
                            boolean second=owner.equals(RENDERER) && call.equals("render") && args.equals("()V")
                                || owner.equals(TOOLS+"GuiRenderHelper") && call.equals("finish") && args.equals("()V");
                            if(!first && !second){super.visitMethodInsn(op,owner,call,args,iface);return;}
                            found[first?0:1]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,first?op==Opcodes.INVOKESTATIC?"pointer":"extract":op==Opcodes.INVOKESTATIC?"finish":"render",
                                op==Opcodes.INVOKESTATIC?args:"(L"+RENDERER+";"+args.substring(1),false);
                        }
                    };
                }
            },0);
            if(found[0]==1 && found[1]==1) return writer.toByteArray();
            System.err.println("VoxyClient makes the menu for every frame ("+where+" "+found[0]+" "+found[1]+")");
            return null;
        }
    }
    /** The mod Colored Light does its largest steps within one frame each. See QuestLights. */
    static final class Lights {
        static final String MOD="dev/coloredlight/client/";
        private static final String TRACKER=MOD+"LightTracker",QUEST="dev/voxyquest/vivecraft/QuestLights";
        /** Leaves another version of the mod alone, when a place is not there exactly once. */
        static byte[] patch(ClassLoader loader,String name,byte[] bytes){
            boolean tracker=name.equals("LightTracker"),frame=name.equals("LightFrame");
            if(!tracker && !frame || Boolean.getBoolean("voxy.lightsAtOnce") || loader==null || loader.getResource(QUEST+".class")==null) return null;
            var reader=new ClassReader(bytes);
            // Where tick() keeps the player's section: it gives them to farStep(level,x,z,..).
            var place=new java.util.ArrayList<Integer>();
            int[] bottom={-1};
            if(tracker) reader.accept(new ClassVisitor(Opcodes.ASM9){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    return !method.equals("tick")?null:new MethodVisitor(Opcodes.ASM9){
                        private final java.util.ArrayList<Integer> loads=new java.util.ArrayList<>();
                        private boolean most;
                        @Override public void visitVarInsn(int op,int at){
                            if(op==Opcodes.ISTORE && most && bottom[0]<0) bottom[0]=at;
                            most=false;
                            if(op==Opcodes.ALOAD) loads.clear();
                            loads.add(at);
                        }
                        @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                            most=owner.equals("java/lang/Math") && call.equals("max") && args.equals("(II)I");
                            if(call.equals("farStep") && args.endsWith(";IIII)V") && loads.size()==5) place.addAll(loads);
                        }
                    };
                }
            },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
            if(tracker && (place.size()!=5 || bottom[0]<0)) return unknown(name,0);
            var writer=new ClassWriter(reader,0);
            int[] found={0};
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    var code=super.visitMethod(flags,method,desc,sig,errors);
                    boolean tick=tracker && method.equals("tick"),scan=tracker && method.equals("scan"),far=tracker && method.equals("farLightsOf");
                    boolean step=tracker && method.equals("farStep"),shows=frame && method.equals("update"),patch=tracker && method.equals("patch");
                    if(!tick && !scan && !far && !step && !shows && !patch) return code;
                    return new MethodVisitor(Opcodes.ASM9,code){
                        @Override public void visitFieldInsn(int op,String owner,String field,String type){
                            boolean busy=tick && op==Opcodes.GETSTATIC && field.equals("inFlight") && type.equals("Z");
                            if(busy){
                                found[0]++;
                                super.visitVarInsn(Opcodes.ILOAD,place.get(1));
                                super.visitVarInsn(Opcodes.ILOAD,place.get(2));
                                super.visitVarInsn(Opcodes.ILOAD,bottom[0]);
                                super.visitVarInsn(Opcodes.ALOAD,place.get(0));
                                super.visitFieldInsn(op,owner,"generation","I");
                            }
                            super.visitFieldInsn(op,owner,field,type);
                            if(busy) super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,"busy","(IIILjava/lang/Object;IZ)Z",false);
                        }
                        @Override public void visitCode(){
                            super.visitCode();
                            if(!tick || !desc.equals("(Lnet/minecraft/client/Minecraft;)V")) return;
                            var now=new Label();
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,"later","(Ljava/lang/Object;)Z",false);
                            super.visitJumpInsn(Opcodes.IFEQ,now);
                            super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(now);
                            super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                        }
                        private boolean noted;
                        @Override public void visitLdcInsn(Object value){
                            // The mod looks for lights far away for up to 2 ms of a tick.
                            if(step && value.equals(2_000_000L)){found[0]++;value=500_000L;}
                            super.visitLdcInsn(value);
                        }
                        @Override public void visitMaxs(int stack,int locals){super.visitMaxs(stack+6,locals);}
                        @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                            if((scan || far) && call.equals("getBlockState") && args.startsWith("(III)L")){
                                found[0]++;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,"state","(L"+owner+";"+args.substring(1),false);
                            }else if(scan && owner.equals(TRACKER) && call.equals("filterOf")){
                                found[0]++;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,"filter",args,false);
                            }else{
                                super.visitMethodInsn(op,owner,call,args,iface);
                                if(patch && !noted && call.equals("normalize") && args.equals("([II)[I")){
                                    noted=true;found[0]++;
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,"patched","([I)[I",false);
                                }
                                if(shows && owner.equals(TRACKER) && call.equals("volume")){
                                    found[0]++;
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC,QUEST,"shown","(Ljava/lang/Object;)Ljava/lang/Object;",false);
                                    super.visitTypeInsn(Opcodes.CHECKCAST,TRACKER+"$Volume");
                                }
                            }
                        }
                    };
                }
            },0);
            return found[0]!=(tracker?6:1)?unknown(name,found[0]):writer.toByteArray();
        }
        private static byte[] unknown(String name,int found){
            System.err.println("VoxyClient does not know this "+name+" of Colored Light ("+found+")");
            return null;
        }
    }
}
