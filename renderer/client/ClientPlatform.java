package dev.voxyquest.runtime;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Properties;
import jdk.internal.org.objectweb.asm.*;
import org.lwjgl.glfw.GLFW;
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
    // Minecraft before 1.21.8, which draws with OpenGL itself. See classic/Classic.java.
    private static final String CLASSIC="voxy.classic";
    private final boolean classic=Boolean.getBoolean(CLASSIC);
    private final String windowClass,deviceClass;
    ClientPlatform(String window,String device){
        windowClass=window.replace('.','/');
        deviceClass=device.replace('.','/');
    }
    private ClientPlatform(String name){this(name,"net/minecraft/class_10865");}

    public static void premain(String ignored,Instrumentation vm) throws Exception {
        Properties names=new Properties();
        try(var in=ClientPlatform.class.getResourceAsStream("/client.properties")){
            names.load(in);
        }
        if(Boolean.parseBoolean(names.getProperty("classic"))) System.setProperty(CLASSIC,"true");
        if(Boolean.parseBoolean(names.getProperty("openSky"))) System.setProperty("voxy.openSky","true"); // Not every version has it.
        FORGE=Preload.forge=names.getProperty("loader")!=null;
        Preload.vm=vm;
        Warmup.begin();
        vm.addTransformer(new FilePicker());
        vm.addTransformer(new VivecraftHooks());
        if(!Boolean.getBoolean(CLASSIC)) vm.addTransformer(new ModHooks());
        vm.addTransformer(new ClientPlatform(names.getProperty("window")));
    }

    static boolean FORGE;
    /** Java 25 has no ASM of its own any more. Then it comes with this app, see forge/MoveAsm.java. */
    private static java.util.Map<String,java.util.Set<Module>> tools(Module base,java.util.Set<Module> to){
        var all=new java.util.HashMap<String,java.util.Set<Module>>();
        for(String name:new String[]{"jdk.internal.org.objectweb.asm","jdk.internal.misc"}) if(base.getPackages().contains(name)) all.put(name,to);
        return all;
    }
    /** Forge gives every library a module, which only sees what it asked for. Those changed below also call this app. */
    private static void introduce(Module module,ClassLoader loader){
        try{
            Module ours=loader.loadClass("dev.voxyquest.runtime.ClientPlatform").getModule();
            Module base=Object.class.getModule();
            if(!base.isExported("jdk.internal.misc",ours)){ // What the options in host.cpp do for code without a module.
                var to=java.util.Set.of(ours);
                Preload.vm.redefineModule(base,java.util.Set.of(),tools(base,to),java.util.Map.of(),java.util.Set.of(),java.util.Map.of());
            }
            if(!module.canRead(ours)) Preload.vm.redefineModule(module,java.util.Set.of(ours),java.util.Map.of(),java.util.Map.of(),java.util.Set.of(),java.util.Map.of());
        }catch(ClassNotFoundException | RuntimeException | LinkageError failed){failed.printStackTrace();}
    }
    @Override public byte[] transform(Module module,ClassLoader loader,String name,Class<?> type,ProtectionDomain domain,byte[] bytes){
        byte[] made=transform(loader,name,type,domain,bytes);
        if(made!=null && FORGE && module.isNamed() && loader!=null) introduce(module,loader);
        return made;
    }
    /** With Forge the window comes from a class of its own. */
    private static byte[] handed(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        boolean made=owner.equals("org/lwjgl/glfw/GLFW") && call.equals("glfwCreateWindow") && args.equals(CREATE);
                        super.visitMethodInsn(op,made?PLATFORM:owner,made?"create":call,args,iface);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }
    /** Fabric has a moment before the game starts. With Forge this is the first that the game does with GLFW. */
    private static byte[] first(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.equals("_initGlfw")) return out;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitCode(){
                        super.visitCode();
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/ClientEntry","initializePlatform","()V",false);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }
    /** The Broken Script starts a second Java for its message boxes. Android does not let it. */
    private static byte[] messages(String name,byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        var fields=new java.util.HashSet<String>();
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public FieldVisitor visitField(int flags,String field,String desc,String sig,Object value){fields.add(field+desc);return null;}
        },ClassReader.SKIP_CODE);
        if(!fields.contains("titleLjava/lang/String;") || !fields.contains("messageLjava/lang/String;")) return null;
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.equals("show") || !desc.equals("()V")) return out;
                out.visitCode();
                for(String field:new String[]{"title","message"}){
                    out.visitVarInsn(Opcodes.ALOAD,0);
                    out.visitFieldInsn(Opcodes.GETFIELD,name,field,"Ljava/lang/String;");
                }
                out.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/Messages","show","(Ljava/lang/String;Ljava/lang/String;)V",false);
                out.visitInsn(Opcodes.RETURN);
                out.visitMaxs(2,1);
                out.visitEnd();
                return null;
            }
        },0);
        return writer.toByteArray();
    }
    /** Leaves a method of a mod at once if Extras says that nobody would see what it does. See there. */
    private static byte[] unseen(byte[] bytes,String method,String question){
        boolean filter=question.equals("chain");
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean[] found={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String name,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,name,desc,sig,errors);
                if(!name.endsWith(method) || !desc.endsWith(filter?"PostShaderManager$PostShader;)Z":")V")) return out;
                int slot=(flags&Opcodes.ACC_STATIC)!=0?0:1,glyph=-1;
                for(var part:Type.getArgumentTypes(desc)){
                    if(part.getDescriptor().equals("Lnet/minecraft/class_382;")) glyph=slot;
                    if(filter) glyph=slot; // The last one is the effect.
                    slot+=part.getSize();
                }
                if(question.equals("boxed") && glyph<0) return out;
                found[0]=true;
                int asked=glyph;
                return new MethodVisitor(Opcodes.ASM9,out){
                    @Override public void visitCode(){
                        super.visitCode();
                        var seen=new Label();
                        if(asked>=0) visitVarInsn(Opcodes.ALOAD,asked);
                        visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/vivecraft/Extras",question,asked>=0?"(Ljava/lang/Object;)Z":"()Z",false);
                        visitJumpInsn(Opcodes.IFNE,seen);
                        if(filter) visitInsn(Opcodes.ICONST_0);
                        visitInsn(filter?Opcodes.IRETURN:Opcodes.RETURN);
                        visitLabel(seen);
                        visitFrame(Opcodes.F_SAME,0,null,0,null);
                    }
                };
            }
        },0);
        return found[0]?writer.toByteArray():null;
    }
    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,
                                      ProtectionDomain domain,byte[] bytes) {
        if(FORGE && "net/thebrokenscript/brokencore/api/alert/AlertWindow".equals(name)) return messages(name,bytes);
        if(FORGE && "net/minecraft/class_327$class_5232".equals(name)) return unseen(bytes,"tbs$drawBox","boxed");
        if(FORGE && "net/thebrokenscript/client/renderer/world/WindowRenderer".equals(name)) return unseen(bytes,"render","windows");
        if(FORGE && "net/thebrokenscript/brokencore/api/client/shader/PostShaderManager".equals(name)) return unseen(bytes,"forStage$lambda$0","chain");
        if(FORGE && "com/mojang/blaze3d/platform/GLX".equals(name)) return first(bytes);
        if(FORGE && "org/spongepowered/asm/launch/MixinLaunchPluginLegacy".equals(name)) return Preload.patchForge(bytes);
        if(FORGE && name!=null && name.endsWith("/client/loading/NoVizFallback")) return handed(bytes);
        if(Preload.DELEGATE.equals(name)) return Preload.patch(bytes);
        if("org/lwjgl/glfw/GLFW".equals(name)) return polled(bytes);
        if(name!=null && name.startsWith("org/lwjgl/glfw/GLFWNative")) return windowless(bytes);
        // Since 26.2 the game loads every native library when it starts, also those that it never
        // uses here. Each is still loaded with the first call that needs it.
        if("com/mojang/blaze3d/platform/NativeLibrariesBootstrap".equals(name)) return without(bytes,"loadLibraries","()V");
        // It can also draw with Vulkan, which needs classes that are not in here. See ClientEntry.
        if("net/minecraft/client/PreferredGraphicsApi".equals(name)) return without(bytes,"getBackendsToTry","()[Lcom/mojang/blaze3d/systems/GpuBackend;");
        if("net/minecraft/class_5798".equals(name)) return unguarded(bytes);
        if("net/minecraft/class_156$class_158".equals(name) || name!=null && name.endsWith("/universal/UDesktop")) return links(bytes);
        if(name!=null && type==null && loader!=null && loader.getClass().getName().endsWith("KnotClassLoader")) Preload.loaded(loader,name,domain);
        boolean backend=!classic && RENDER.equals(name);
        boolean screen=classic && "net/minecraft/class_276".equals(name);

        boolean indexed="net/minecraft/class_7669".equals(name);
        boolean files=classic && "net/minecraft/class_1065".equals(name); // The asset pack up to 1.19.2.
        // Older versions swap buffers in RenderSystem. 1.21.5 binds its context in GlDevice.
        boolean flip=classic && (RENDER.equals(name) || "net/minecraft/class_10865".equals(name));
        boolean splash="net/minecraft/class_425".equals(name);
        boolean clipboard="net/minecraft/class_3674".equals(name);
        if(!splash && !clipboard && !backend && !indexed && !screen && !files && !flip && !windowClass.equals(name)) return null;
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        if(splash){
            // With everything loaded, this screen stays two more seconds to fade away.
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                        @Override public void visitLdcInsn(Object value){super.visitLdcInsn(value.equals(1000f)?(Object)20f:value);}
                    };
                }
            },0);
            return writer.toByteArray();
        }
        if(clipboard){
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                        @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                            boolean ours=owner.equals("org/lwjgl/glfw/GLFW") && (
                                call.equals("glfwGetClipboardString") && descriptor.equals("(J)Ljava/lang/String;") ||
                                call.equals("glfwSetClipboardString") && descriptor.equals("(JLjava/nio/ByteBuffer;)V"));
                            super.visitMethodInsn(op,ours?PLATFORM:owner,call,descriptor,iface);
                        }
                    };
                }
            },0);
            return writer.toByteArray();
        }
        var visitor=new ClassVisitor(Opcodes.ASM9,writer){
            int redirects;
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                if(screen && method.equals("method_1237")){ // RenderTarget.blitToScreen
                    redirects++;
                    var out=super.visitMethod(flags,method,desc,sig,errors);
                    out.visitCode();
                    out.visitVarInsn(Opcodes.ALOAD,0);
                    if(desc.equals("()V")){ // 1.21.5 wraps the texture in an object.
                        out.visitMethodInsn(Opcodes.INVOKEVIRTUAL,name,"method_30277","()Lcom/mojang/blaze3d/textures/GpuTexture;",false);
                        out.visitTypeInsn(Opcodes.CHECKCAST,"net/minecraft/class_10868");
                        out.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"net/minecraft/class_10868","method_68427","()I",false);
                        out.visitVarInsn(Opcodes.ALOAD,0);
                        out.visitFieldInsn(Opcodes.GETFIELD,name,"field_1482","I");
                        out.visitVarInsn(Opcodes.ALOAD,0);
                        out.visitFieldInsn(Opcodes.GETFIELD,name,"field_1481","I");
                    }else{
                        out.visitMethodInsn(Opcodes.INVOKEVIRTUAL,name,"method_30277","()I",false);
                        out.visitVarInsn(Opcodes.ILOAD,1);
                        out.visitVarInsn(Opcodes.ILOAD,2);
                    }
                    out.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Classic","show","(III)V",false);
                    out.visitInsn(Opcodes.RETURN);
                    out.visitMaxs(3,desc.equals("()V")?1:desc.equals("(II)V")?3:4);
                    out.visitEnd();
                    return null;
                }
                // GLFW supplies events only. presentTexture already swapped the EGL surface.
                var target=new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                    @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                        if(op==Opcodes.INVOKESTATIC && owner.equals("org/lwjgl/glfw/GLFW")){
                            if((call.equals("glfwSwapBuffers") || classic && call.equals("glfwMakeContextCurrent")) && descriptor.equals("(J)V")){
                                super.visitInsn(Opcodes.POP2);
                                return;
                            }
                            if(flip && call.equals("glfwSetWindowSizeLimits")){
                                // It reports a resize before the game has a render target.
                                for(int i=0;i<3;i++) super.visitInsn(Opcodes.POP2);
                                return;
                            }
                            if(call.equals("glfwWaitEventsTimeout") && descriptor.equals("(D)V")) owner=PLATFORM;
                            if(call.equals("glfwSwapInterval") && descriptor.equals("(I)V")){
                                // EGL owns presentation. Pass on the player's VSync option.
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles",
                                    "swapInterval","(I)V",false);
                                return;
                            }
                        }
                        super.visitMethodInsn(op,owner,call,descriptor,iface);
                    }
                };
                if(indexed && method.equals("newByteChannel")){
                    return new MethodVisitor(Opcodes.ASM9,target){
                        @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                            super.visitMethodInsn(op,owner,call,descriptor,iface);
                            if(owner.equals("net/minecraft/class_7668") && call.equals("method_45231") &&
                                descriptor.equals("()Ljava/nio/file/Path;")){
                                redirects++;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles",
                                    "resolveAsset","(Ljava/nio/file/Path;)Ljava/nio/file/Path;",false);
                            }
                        }
                    };
                }
                if(screen || flip) return target;
                if(files) return new MethodVisitor(Opcodes.ASM9,target){
                    @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                        if(owner.equals("java/io/File") && call.equals("exists")){
                            redirects++;
                            if(method.equals("method_14411")){ // Listed, so it can be fetched. Do not fetch it yet.
                                super.visitInsn(Opcodes.POP);
                                super.visitInsn(Opcodes.ICONST_1);
                                return;
                            }
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","resolveFile","(Ljava/io/File;)Ljava/io/File;",false);
                        }
                        super.visitMethodInsn(op,owner,call,descriptor,iface);
                    }
                };
                if(backend){
                    if(!method.equals("initRenderer") || !(desc.equals("(JIZLnet/minecraft/class_12289;Z)V") || desc.equals("(JIZLjava/util/function/BiFunction;Z)V"))) return target;
                    // Remove only NEW/DUP and replace the matching constructor
                    // with a factory of the same stack effect.
                    return new MethodVisitor(Opcodes.ASM9,target){
                        boolean allocating,dup;
                        @Override public void visitTypeInsn(int op,String type){
                            if(op==Opcodes.NEW && type.equals(deviceClass)){
                                allocating=dup=true;
                            }else super.visitTypeInsn(op,type);
                        }
                        @Override public void visitInsn(int op){
                            if(dup && op==Opcodes.DUP){dup=false;return;}
                            super.visitInsn(op);
                        }
                        @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                            if(allocating && !dup && op==Opcodes.INVOKESPECIAL && owner.equals(deviceClass)
                                && call.equals("<init>") && descriptor.equals(desc)){
                                allocating=false;
                                redirects++;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","device",DEVICE,false);
                            }else super.visitMethodInsn(op,owner,call,descriptor,iface);
                        }
                    };
                }
                // Mods such as Sodium move this call out of the constructor.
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
        if(!flip && !(FORGE && windowClass.equals(name)) && visitor.redirects<1 || (backend || indexed && !classic) && visitor.redirects!=1) throw new IllegalStateException("Unsupported client constructor in "+name);
        return writer.toByteArray();
    }

    // Minecraft and mods also ask whether a key is down right now: Shift for moving whole
    // stacks, F3 for its shortcuts. GLFW cannot know, because Android has the keyboard.
    private static byte[] polled(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                boolean key=method.equals("glfwGetKey");
                if(!key && !method.equals("glfwGetMouseButton") || !desc.equals("(JI)I")) return out;
                out.visitCode();
                out.visitVarInsn(Opcodes.ILOAD,2);
                out.visitMethodInsn(Opcodes.INVOKESTATIC,PLATFORM,key?"keyDown":"buttonDown","(I)I",false);
                out.visitInsn(Opcodes.IRETURN);
                out.visitMaxs(1,3);
                out.visitEnd();
                return null;
            }
        },0);
        return writer.toByteArray();
    }
    /** Mods look for the window of a desktop system, and take zero for an answer. GLFW would end the game. */
    private static byte[] windowless(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.startsWith("glfwGet") || !desc.endsWith(")J")) return out;
                out.visitCode();
                out.visitInsn(Opcodes.LCONST_0);
                out.visitInsn(Opcodes.LRETURN);
                out.visitMaxs(2,Type.getArgumentsAndReturnSizes(desc)>>2);
                out.visitEnd();
                return null;
            }
        },0);
        return writer.toByteArray();
    }
    private static byte[] without(byte[] bytes,String wanted,String args){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                if(!method.equals(wanted) || !desc.equals(args)) return out;
                out.visitCode();
                if(args.endsWith("GpuBackend;")){ // Only the one that this class replaces.
                    out.visitInsn(Opcodes.ICONST_1);
                    out.visitTypeInsn(Opcodes.ANEWARRAY,"com/mojang/blaze3d/systems/GpuBackend");
                    out.visitInsn(Opcodes.DUP);
                    out.visitInsn(Opcodes.ICONST_0);
                    out.visitTypeInsn(Opcodes.NEW,"com/mojang/blaze3d/opengl/GlBackend");
                    out.visitInsn(Opcodes.DUP);
                    out.visitMethodInsn(Opcodes.INVOKESPECIAL,"com/mojang/blaze3d/opengl/GlBackend","<init>","()V",false);
                    out.visitInsn(Opcodes.AASTORE);
                    out.visitInsn(Opcodes.ARETURN);
                }else out.visitInsn(Opcodes.RETURN);
                out.visitMaxs(args.endsWith("V")?0:5,(flags&Opcodes.ACC_STATIC)!=0?0:1);
                out.visitEnd();
                return null;
            }
        },0);
        return writer.toByteArray();
    }
    // Every chunk section has three of these. They only crash the game with a report when two
    // threads change one section at once. At 32 chunks they were a tenth of all memory.
    private static byte[] unguarded(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                var out=super.visitMethod(flags,method,desc,sig,errors);
                boolean make=method.equals("<init>") && desc.equals("(Ljava/lang/String;)V");
                if(!make && !(desc.equals("()V") && (method.equals("method_39935") || method.equals("method_39937")))) return out;
                out.visitCode();
                if(make){
                    out.visitVarInsn(Opcodes.ALOAD,0);
                    out.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/lang/Object","<init>","()V",false);
                }
                out.visitInsn(Opcodes.RETURN);
                out.visitMaxs(make?1:0,make?2:1);
                out.visitEnd();
                return null;
            }
        },0);
        return writer.toByteArray();
    }
    // Minecraft and Essential open a web page by starting xdg-open, which Android does not have.
    private static byte[] links(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                    @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                        if(owner.equals("java/lang/Runtime") && call.equals("exec") && args.equals("([Ljava/lang/String;)Ljava/lang/Process;"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,PLATFORM,"exec","(Ljava/lang/Runtime;[Ljava/lang/String;)Ljava/lang/Process;",false);
                        else super.visitMethodInsn(op,owner,call,args,iface);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }
    public static Process exec(Runtime system,String[] command) throws java.io.IOException {
        boolean link=command.length==2 && command[0].equals("xdg-open");
        if(link && command[1].startsWith("file:")){
            try{if(!FilePicker.into(new java.io.File(java.net.URI.create(command[1])))) return system.exec(command);}
            catch(IllegalArgumentException odd){return system.exec(command);}
        }else if(!link || !command[1].matches("(?i)https?://.+")) return system.exec(command);
        else Gles.browse(command[1]);
        return new Process(){ // One that has already ended well.
            @Override public java.io.OutputStream getOutputStream(){return java.io.OutputStream.nullOutputStream();}
            @Override public java.io.InputStream getInputStream(){return java.io.InputStream.nullInputStream();}
            @Override public java.io.InputStream getErrorStream(){return java.io.InputStream.nullInputStream();}
            @Override public int waitFor(){return 0;}
            @Override public int exitValue(){return 0;}
            @Override public void destroy(){}
        };
    }
    private static final boolean[] keys=new boolean[GLFW_KEY_LAST+1],buttons=new boolean[GLFW_MOUSE_BUTTON_LAST+1];
    public static int keyDown(int key){return key>=0 && key<keys.length && keys[key]?GLFW_PRESS:GLFW_RELEASE;}
    public static int buttonDown(int button){return button>=0 && button<buttons.length && buttons[button]?GLFW_PRESS:GLFW_RELEASE;}
    private static int modifiers(){
        int held=0;
        for(int i=0;i<4;i++) if(keys[GLFW_KEY_LEFT_SHIFT+i] || keys[GLFW_KEY_RIGHT_SHIFT+i]) held|=1<<i;
        return held;
    }

    static long window;
    // Minecraft waits here for its frame limit. The event-only window returns at once, and
    // the wait became a loop that kept a core busy in menus and while loading.
    public static void glfwWaitEventsTimeout(double seconds){
        if(seconds>0){
            long from=System.nanoTime();
            java.util.concurrent.locks.LockSupport.parkNanos((long)(Math.min(seconds,.1)*1e9));
            Gles.rested(System.nanoTime()-from);
        }
        glfwPollEvents();
    }
    // The event-only GLFW window has no clipboard of the system. Vivecraft's
    // Copy, Cut and Paste keys and Ctrl+C, X and V all end up here.
    public static String glfwGetClipboardString(long handle){
        String text=Gles.clipboard(null);
        return text!=null?text:GLFW.glfwGetClipboardString(handle);
    }
    public static void glfwSetClipboardString(long handle,java.nio.ByteBuffer text){
        GLFW.glfwSetClipboardString(handle,text);
        Gles.clipboard(org.lwjgl.system.MemoryUtil.memUTF8(org.lwjgl.system.MemoryUtil.memAddress(text)));
    }
    // Touches carry absolute positions. While Minecraft holds the cursor to
    // look around, follow only the drag so a new touch never snaps the camera.
    private static double cursorX,cursorY;
    private static int lastX=-1,lastY;
    private static boolean captured,pointing;
    private static long edgeTime;
    private static boolean looking(){
        return glfwGetInputMode(window,GLFW_CURSOR)==GLFW_CURSOR_DISABLED;
    }
    private static void cursor(double x,double y){
        cursorX=x;cursorY=y;
        var cursor=glfwSetCursorPosCallback(window,null);
        glfwSetCursorPos(window,x,y); // For mods that ask where it is.
        if(cursor!=null){
            glfwSetCursorPosCallback(window,cursor);
            cursor.invoke(window,x,y);
        }
    }
    private static void moveCursor(int x,int y,boolean touch){
        boolean look=looking(),first=lastX<0;
        int dx=x-lastX,dy=y-lastY;
        lastX=x;lastY=y;
        if(!look) cursor(x,y);
        // A place on the window says nothing about the camera, only the way from one to the next does.
        // The first one turned it by the whole distance, often straight up or down.
        else if(!first && !touch) cursor(cursorX+dx,cursorY+dy);
    }
    // A controller ray cannot be locked in place like a mouse. Keep turning while
    // it rests against the window border, so the player can look all the way round.
    private static void turnAtEdge(){
        long now=System.nanoTime();
        double step=Math.min(.05,(now-edgeTime)/1e9)*900;
        edgeTime=now;
        if(!pointing || captured || lastX<0 || !looking()) return;
        int[] w={0},h={0};
        glfwGetWindowSize(window,w,h);
        double bx=w[0]*.05,by=h[0]*.05;
        double dx=lastX<bx?-step:lastX>w[0]-bx?step:0,dy=lastY<by?-step/2:lastY>h[0]-by?step/2:0;
        if(dx!=0 || dy!=0) cursor(cursorX+dx,cursorY+dy);
    }
    private static boolean lockSent;
    private static void mouseButton(int button,boolean down){
        if(button<buttons.length) buttons[button]=down;
        var mouse=glfwSetMouseButtonCallback(window,null);
        if(mouse!=null){
            glfwSetMouseButtonCallback(window,mouse);
            mouse.invoke(window,button,down?GLFW_PRESS:GLFW_RELEASE,modifiers());
        }
    }
    private static void typed(int codepoint){
        // Minecraft versions differ in which text callback they register.
        var text=glfwSetCharCallback(window,null);
        if(text!=null){
            glfwSetCharCallback(window,text);
            text.invoke(window,codepoint);
            return;
        }
        var modified=glfwSetCharModsCallback(window,null);
        if(modified!=null){
            glfwSetCharModsCallback(window,modified);
            modified.invoke(window,codepoint,0);
        }
    }
    // The event-only GLFW window has no OS input. Deliver it on the game thread.
    // Wire actions match RuntimeSetup.pointer.
    public static void dispatchPointer(){
        // Android locks and hides the real mouse whenever Minecraft wants that.
        boolean lock=looking();
        if(lock!=lockSent){
            lockSent=lock;
            Gles.lockMouse(lock);
            if(!lock){ // Minecraft now has its cursor in the middle, and so does ClientActivity.
                int[] w={0},h={0};
                glfwGetWindowSize(window,w,h);
                cursorX=w[0]/2;cursorY=h[0]/2;
                lastX=-1;
            }
        }
        turnAtEdge();
        for(int event;(event=Gles.nextPointer())>=0;){
            int action=event>>>24;
            int x=(event>>>12)&4095,y=event&4095;
            switch(action){
                case 0 -> {moveCursor(x,y,true);mouseButton(GLFW_MOUSE_BUTTON_LEFT,true);}
                case 1 -> {moveCursor(x,y,false);mouseButton(GLFW_MOUSE_BUTTON_LEFT,false);}
                case 2 -> moveCursor(x,y,false);
                case 3,4,5 -> {
                    if(x<keys.length) keys[x]=action!=4;
                    var listener=glfwSetKeyCallback(window,null);
                    if(listener!=null){
                        glfwSetKeyCallback(window,listener);
                        listener.invoke(window,x,0,action==3?GLFW_PRESS:action==4?GLFW_RELEASE:GLFW_REPEAT,y);
                    }
                }
                case 6 -> typed(event&0xffffff);
                case 7 -> mouseButton(x,true);
                case 8 -> mouseButton(x,false);
                case 9 -> {
                    var scroll=glfwSetScrollCallback(window,null);
                    if(scroll!=null){
                        glfwSetScrollCallback(window,scroll);
                        scroll.invoke(window,(x-2048)/120.0,(y-2048)/120.0);
                    }
                }
                case 10 -> { // The window changed shape. GLFW tells Minecraft.
                    if(x>=320 && y>=240) glfwSetWindowSize(window,x,y);
                }
                case 11 -> { // Locked mouse movement. A late one must not push the cursor of a menu.
                    if(looking()) cursor(cursorX+x-2048,cursorY+y-2048);
                }
                case 12 -> {
                    captured=(x&1)!=0;pointing=(x&2)!=0;
                    lastX=-1; // Coming back elsewhere must not turn the camera.
                }
                default -> {}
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
        // Only present in the classic builds.
        if(Boolean.getBoolean(CLASSIC)) Class.forName("dev.voxyquest.runtime.Classic",true,ClientPlatform.class.getClassLoader()).getMethod("start").invoke(null);
        return handle;
    }
}
