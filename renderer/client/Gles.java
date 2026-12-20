package dev.voxyquest.runtime;

import java.nio.ByteBuffer;
import java.util.List;
import com.mojang.blaze3d.systems.GpuDevice;

/** Native resources live on Minecraft's render thread. The CI process has no display. */
public final class Gles implements AutoCloseable {
    static {System.loadLibrary("voxygpu");}
    private final Thread owner=Thread.currentThread();
    private long handle;
    public final String vendor,renderer,version;
    public final List<String> extensions;
    public final int maxTexture, alignment;

    public Gles() throws Exception {
        handle=open();
        if(handle==0) throw new IllegalStateException("EGL ES3 initialization failed");
        try{
            vendor=string(0x1f00);
            renderer=string(0x1f01);
            version=string(0x1f02);
            extensions=List.of(string(0x1f03).split(" +"));
            maxTexture=integer(0x0d33);
            alignment=integer(0x8a34);
            if(integer(0x821b)<3 || maxTexture<1 || alignment<1) throw new IllegalStateException("Invalid GLES device");
            ClientEntry.stage("GLES ready "+version+" "+renderer);
        }catch(Throwable e){close();throw e;}
    }
    public void check(){
        if(handle==0 || Thread.currentThread()!=owner)
            throw new IllegalStateException("No render-thread GLES device");
    }
    @Override public void close(){
        if(handle==0) return;
        check();
        destroy(handle);
        handle=0;
    }
    public static GpuDevice device(long window,int debug,boolean sync,Object shaders,boolean labels) throws Exception {
        if(window==0) throw new IllegalStateException("No game window");
        // The pinned release uses unnamed-package parameter types. Load the
        // compiled adapter separately to keep signed client packages intact.
        var location=Gles.class.getProtectionDomain().getCodeSource().getLocation();
        var classes=new java.net.URLClassLoader(new java.net.URL[]{
            java.net.URI.create("jar:"+location.toExternalForm()+"!/device/").toURL()
        },Gles.class.getClassLoader());
        return (GpuDevice)Class.forName("VoxyDevice",true,classes).getConstructor(Object.class).newInstance(shaders);
    }
    public static void imageVerified(int width,int height){
        try{ClientEntry.stage("Minecraft texture verified "+width+"x"+height+" (copy and fence passed)");}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    public static native int link(String vertex,String fragment,String[] attributes);
    public static native void releaseProgram(int program);
    static native boolean xrFrame();
    private static native long open();
    private static native void destroy(long handle);
    private static native int integer(int key);
    private static native String string(int key);
    public static native int buffer(long bytes,ByteBuffer data);
    public static native void releaseBuffer(int id);
    public static native int texture(int format,int width,int height,int layers,int levels,boolean cube);
    public static native void releaseTexture(int id);
    public static native int sampler(boolean u,boolean v,boolean min,boolean mag,float maxLod);
    public static native void releaseSampler(int id);
    public static native boolean upload(int id,int layer,int layers,boolean cube,int level,int x,int y,
                                         int width,int height,int channels,int stride,ByteBuffer data);
    public static native boolean write(int id,long offset,ByteBuffer data);
    public static native boolean copy(int src,long from,int dst,long to,long size);
    public static native ByteBuffer map(int id,long offset,long bytes,boolean read,boolean write);
    public static native boolean unmap(int id);
    static native int nextPointer();
    public static native boolean present(int id,int width,int height);
    public static native boolean readback(int id,int level,int buffer,long offset,int x,int y,int w,int h);
    public static native boolean readPixel(int id,ByteBuffer dest);
    public static native int beginPass(int color,int depth,int cm,int dm,int width,int height,boolean clear,int rgba,boolean clearDepth,float z);
    public static native void endPass(int fbo);
    public static native void scissor(int x,int y,int w,int h);
    public static native void pipeline(int program,boolean cull,boolean rgb,boolean alpha,boolean depth,int test,int src,int dst,int srcA,int dstA);
    public static native int location(int program,String name,boolean block);
    public static native void uniform(int block,int buffer,long offset,long size);
    public static native void bind(int location,int slot,int target,int texture,int sampler);
    public static native void vertices(int buffer,int stride);
    public static native void attribute(int index,int count,int type,boolean normalized,int stride,long offset);
    public static native int draw(int mode,int index,int bytes,int first,int count,int instances);
    public static native long fence();
    public static native int waitFence(long sync,long nanos);
    public static native void deleteFence(long sync);
    public static native boolean blit(int src,int dst,int srcLevel,int dstLevel,int sx,int sy,int dx,int dy,int w,int h,boolean depth);
    public static native boolean clear(int color,int rgba,int depth,float value,int x,int y,int width,int height);
}
