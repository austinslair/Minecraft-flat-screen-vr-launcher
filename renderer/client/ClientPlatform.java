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
        vm.addTransformer(new VivecraftHooks());
        vm.addTransformer(new ModHooks());
        vm.addTransformer(new ClientPlatform(names.getProperty("window")));
    }

    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,
                                      ProtectionDomain domain,byte[] bytes) {
        boolean backend=RENDER.equals(name);

        boolean indexed="net/minecraft/class_7669".equals(name);
        if(!backend && !indexed && !windowClass.equals(name)) return null;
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
        if(visitor.redirects<1 || (backend || indexed) && visitor.redirects!=1) throw new IllegalStateException("Unsupported client constructor in "+name);
        return writer.toByteArray();
    }

    static long window;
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
        if(cursor!=null){
            glfwSetCursorPosCallback(window,cursor);
            cursor.invoke(window,x,y);
        }
    }
    private static void moveCursor(int x,int y,boolean touch){
        boolean look=lastX>=0 && looking();
        int dx=x-lastX,dy=y-lastY;
        lastX=x;lastY=y;
        if(look && touch) return;
        if(look) cursor(cursorX+dx,cursorY+dy);
        else cursor(x,y);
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
        var mouse=glfwSetMouseButtonCallback(window,null);
        if(mouse!=null){
            glfwSetMouseButtonCallback(window,mouse);
            mouse.invoke(window,button,down?GLFW_PRESS:GLFW_RELEASE,0);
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
        if(lock!=lockSent){lockSent=lock;Gles.lockMouse(lock);}
        turnAtEdge();
        for(int event;(event=Gles.nextPointer())>=0;){
            int action=event>>>24;
            int x=(event>>>12)&4095,y=event&4095;
            switch(action){
                case 0 -> {moveCursor(x,y,true);mouseButton(GLFW_MOUSE_BUTTON_LEFT,true);}
                case 1 -> {moveCursor(x,y,false);mouseButton(GLFW_MOUSE_BUTTON_LEFT,false);}
                case 2 -> moveCursor(x,y,false);
                case 3,4,5 -> {
                    var keys=glfwSetKeyCallback(window,null);
                    if(keys!=null){
                        glfwSetKeyCallback(window,keys);
                        keys.invoke(window,x,0,action==3?GLFW_PRESS:action==4?GLFW_RELEASE:GLFW_REPEAT,y);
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
                case 11 -> cursor(cursorX+x-2048,cursorY+y-2048); // Locked mouse movement.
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
        return handle;
    }
}
