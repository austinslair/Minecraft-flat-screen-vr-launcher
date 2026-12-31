package dev.voxyquest.runtime;

import org.lwjgl.opengl.GL;

/** Lets mods call desktop OpenGL through LWJGL. glbridge.cpp supplies the functions. */
public final class GlBridge {
    /** What a mod may ask of the renderer. Transfers implements it on every version. */
    public interface Encoder {
        void foreignTarget(Object color,Object depth);
        void foreignPipeline(Object pipeline);
    }
    static {System.setProperty("org.lwjgl.opengl.explicitInit","true");}
    static void open(){
        GL.create(new org.lwjgl.system.FunctionProvider(){
            @Override public long getFunctionAddress(java.nio.ByteBuffer name){
                return Gles.glProc(org.lwjgl.system.MemoryUtil.memASCII(org.lwjgl.system.MemoryUtil.memAddress(name)));
            }
        });
        GL.createCapabilities();
    }

    // Sodium reaches into Minecraft's desktop classes in these places. SodiumHooks
    // points each call here, with the same arguments on the stack.
    private static Encoder encoder(Object value){return (Encoder)value;}
    public static int framebuffer(Object color,Object access,Object depth){
        encoder(((com.mojang.blaze3d.systems.GpuDevice)access).createCommandEncoder()).foreignTarget(color,depth);
        return 0;
    }
    public static boolean desktop(Object value){
        return value instanceof Gles.Resource || value instanceof com.mojang.blaze3d.systems.GpuDevice;
    }
    public static Object self(Object value){return value;}
    public static void bindFramebuffer(int target,int id){} // foreignTarget has already bound it.
    public static void viewport(int x,int y,int width,int height){}
    public static void pipeline(Object encoder,Object pipeline){encoder(encoder).foreignPipeline(pipeline);}
    public static void lastProgram(Object encoder,Object program){}
    public static void modes(Object texture,int target){
        ((Gles.Resource)texture).voxyModes(target);
        int unit=org.lwjgl.opengl.GL11.glGetInteger(0x84e0)-0x84c0; // GL_ACTIVE_TEXTURE.
        org.lwjgl.opengl.GL33.glBindSampler(unit,((Gles.Resource)texture).voxySampler());
    }
    public static int id(Object resource){return resource==null?0:((Gles.Resource)resource).voxyTexture();}
}
