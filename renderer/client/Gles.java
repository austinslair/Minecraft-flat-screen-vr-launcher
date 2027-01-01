package dev.voxyquest.runtime;

import java.nio.ByteBuffer;
import java.util.List;
import java.nio.file.*;
import java.io.*;
import com.mojang.blaze3d.systems.GpuDevice;

/** Native resources live on Minecraft's render thread. The CI process has no display. */
public final class Gles implements AutoCloseable {
    static {System.loadLibrary("voxygpu");}
    private static native boolean fetchSound(String digest);
    public static Path resolveAsset(Path path){
        if(path!=null && !Files.isRegularFile(path)){
            String digest=path.getFileName().toString();
            if(digest.length()==40) fetchSound(digest);
        }
        return path;
    }
    /** Before 1.19.3 the game asks for files instead of paths. */
    public static File resolveFile(File file){
        resolveAsset(file.toPath());
        return file;
    }
    public interface Resource {
        int voxyTexture();
        default int voxySampler(){return 0;} // Before 1.21.11 a texture has its own filter.
        default void enableAnisotropy(){}
        default void voxyModes(int target){} // A mod's own texture sets its filter while it is bound.
        default boolean voxyFresh(){return false;} // Other storage with the same contents, so that nobody has to wait.
    }
    private final Thread owner=Thread.currentThread();
    private long handle;
    public final String vendor,renderer,version;
    public static boolean newest; // ES 3.2
    public final List<String> extensions;
    public final int maxTexture, alignment, maxAnisotropy, fragmentUnits;

    public Gles() throws Exception {
        handle=open();
        if(handle==0) throw new IllegalStateException("EGL ES3 initialization failed");
        try{
            vendor=string(0x1f00);
            renderer=string(0x1f01);
            version=string(0x1f02);
            newest=version.contains("OpenGL ES 3.2");
            extensions=List.of(string(0x1f03).split(" +"));
            maxTexture=integer(0x0d33);
            alignment=integer(0x8a34);
            fragmentUnits=integer(0x8872);
            maxAnisotropy=extensions.contains("GL_EXT_texture_filter_anisotropic")?Math.max(1,integer(0x84ff)):1;
            if(integer(0x821b)<3 || maxTexture<1 || alignment<1) throw new IllegalStateException("Invalid GLES device");
            if(integer(0x87fe)>0) try{
                binaries=Files.createDirectories(Path.of(System.getProperty("user.dir"),"gles-programs-v1"));
            }catch(IOException ignored){}
            ClientEntry.stage("GLES ready "+version+" "+renderer);
            if(Boolean.getBoolean(ModHooks.ACTIVE)) try{
                setConverter(loadConverter()?converter():0);
                GlBridge.open();
                bridged=true;
                ClientEntry.stage("OpenGL for mods ready");
            }catch(Throwable e){ // Mods without their own OpenGL still work.
                ClientEntry.stage("OpenGL for mods failed: "+e);
            }
        }catch(Throwable e){close();throw e;}
    }
    boolean bridged;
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
        return (GpuDevice)Class.forName("VoxyDevice",true,Gles.class.getClassLoader()).getConstructor(Object.class).newInstance(shaders);
    }
    /**
     * Minecraft writes to three buffers in turn and waits until the GPU has read the oldest. In VR it
     * takes the next one for each eye, so all three belong to a frame that has only just been drawn,
     * and it stood still for a fifth of its time. See VivecraftHooks.turns.
     */
    public static boolean ready(com.mojang.blaze3d.buffers.GpuFence fence,long nanos,com.mojang.blaze3d.buffers.GpuBuffer[] all,int at){
        return fence.awaitCompletion(0) || WAIT_LESS && all[at] instanceof Resource own && own.voxyFresh() || fence.awaitCompletion(nanos);
    }
    private static final boolean WAIT_LESS=!Boolean.getBoolean("voxy.waitForBuffers");
    public static void imageVerified(int width,int height){
        try{ClientEntry.stage("Minecraft texture verified "+width+"x"+height+" (copy and fence passed)");}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    private static native int restoreProgram(byte[] data);
    private static native byte[] storeProgram(int id);
    private Path binaries;
    private int hits,compiled;
    public String cacheStats(){return hits+" shader hits, "+compiled+" compiled";}
    // A fixed table limits space. Both the driver and all inputs must match,
    // including attribute order. Probe four slots within the same disk bound.
    private static void update(java.security.MessageDigest hash,String value){
        byte[] s=value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        hash.update((byte)(s.length>>>24));hash.update((byte)(s.length>>>16));
        hash.update((byte)(s.length>>>8));hash.update((byte)s.length);hash.update(s);
    }
    public int cachedLink(String vertex,String fragment,String[] attributes){
        return cachedLink(vertex,fragment,attributes,"",null);
    }
    public int cachedLink(String vertex,String fragment,String[] attributes,String defines,
                          java.util.function.BiFunction<String,String,String> translate){
        Path entry=null;
        byte[] key=null;
        if(binaries!=null) try{
            var hash=java.security.MessageDigest.getInstance("SHA-256");
            update(hash,vendor);update(hash,renderer);update(hash,version);
            // Key the original inputs so hits skip desktop shader conversion.
            // Bump this revision whenever Programs.es or define insertion changes.
            update(hash,translate==null?"raw":"es-v3");
            update(hash,defines);
            update(hash,vertex);update(hash,fragment);
            for(String name:attributes) update(hash,name);
            key=hash.digest();
            for(int i=0;i<4;i++){
                entry=binaries.resolve(Integer.toString((key[0]+i)&255));
                if(!Files.isRegularFile(entry) || Files.size(entry)>524352) break;
                try(var in=Files.newInputStream(entry)){
                    byte[] header=in.readNBytes(64);
                    if(header.length!=64) break;
                    if(!java.util.Arrays.equals(header,0,32,key,0,32)) continue;
                    byte[] data=in.readAllBytes();
                    if(data.length>4 && java.util.Arrays.equals(header,32,64,hash.digest(data),0,32)){
                        int id=restoreProgram(data);
                        if(id!=0){hits++;return id;}
                    }
                    break;
                }
            }
        }catch(IOException | java.security.NoSuchAlgorithmException ignored){}
        int id;
        if(translate==null) id=link(vertex,fragment,attributes);
        else try{
            id=link(translate.apply(vertex,defines),translate.apply(fragment,defines),attributes);
        }catch(IllegalStateException first){
            if(!loadConverter()) throw first;
            try{id=link(convert(vertex,defines,false),convert(fragment,defines,true),attributes);}
            catch(IllegalStateException second){first.addSuppressed(second);throw first;}
        }
        compiled++;
        if(id!=0 && entry!=null) try{
            byte[] data=storeProgram(id);
            if(data!=null){
                var tmp=binaries.resolve("pending");
                try(var out=Files.newOutputStream(tmp)){
                    out.write(key);
                    out.write(java.security.MessageDigest.getInstance("SHA-256").digest(data));
                    out.write(data);
                }
                Files.move(tmp,entry,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            }
        }catch(IOException | java.security.NoSuchAlgorithmException ignored){}
        return id;
    }
    // Handles any desktop shader that the quick text translation cannot, for example
    // from a mod or resource pack. Loaded only when one appears. See glsl.cpp.
    private static Boolean converterReady;
    private static boolean loadConverter(){
        if(converterReady==null) try{
            System.loadLibrary("voxyglsl");
            converterReady=true;
        }catch(UnsatisfiedLinkError e){converterReady=false;}
        return converterReady;
    }
    private static String convert(String source,String defines,boolean fragment){
        int line=source.indexOf("#version");
        int at=line<0?0:source.indexOf('\n',line)+1;
        String out=convert(source.substring(0,at)+defines+"\n"+source.substring(at),fragment);
        if(out.startsWith("!")) throw new IllegalStateException(out.substring(1));
        return out;
    }
    private static native String convert(String source,boolean fragment);
    private static native long converter();
    private static native void setConverter(long function);
    static native void keepState(boolean save);
    static native long glProc(String name);
    public static native int link(String vertex,String fragment,String[] attributes);
    public static native void releaseProgram(int program);
    public static native void swapInterval(int frames);
    static native void requestVr(boolean enabled);
    static native void lockMouse(boolean locked);
    /** Android's clipboard. Copies the text first unless it is null. */
    static native String clipboard(String copy);
    /** Opens a web page in the headset's browser. */
    static native void browse(String address);
    static native void rested(long nanos);
    static native void scene(String name);
    static native void exitVr();
    static native void worldBoost(boolean begin);
    static native boolean loadingFrame();
    static native boolean xrFrame();
    private static native long open();
    private static native void destroy(long handle);
    private static native int integer(int key);
    private static native String string(int key);
    public static native int buffer(long bytes,ByteBuffer data);
    /** QuestLoop, which calls this library and is called by it. See questLoop in gpu.cpp. */
    public static Class<?> loop;
    /** Counts frames, those of loading screens too. Closed buffers go when the next one starts. */
    public static int frame;
    public static native void releaseBuffer(int id);
    public static native int texture(int format,int width,int height,int layers,int levels,boolean cube);
    public static native void releaseTexture(int id);
    /** Copies a list of small numbers to a picture 1024 wide, or with no bytes gives the last one. */
    public static native int faces(int buffer,int bytes);
    /** A picture that reads straight from a buffer. Zero for an empty one. */
    public static native int list(int buffer,int format);
    public static native boolean packLayers(int array,int width,int height,int a,int b,int c);
    public static native int sampler(boolean u,boolean v,boolean min,boolean mag,float maxLod,int anisotropy);
    public static native void releaseSampler(int id);
    public static native boolean upload(int id,int layer,int layers,boolean cube,int level,int x,int y,
                                         int width,int height,int channels,int stride,ByteBuffer data);
    public static native boolean write(int id,long offset,ByteBuffer data);
    public static native void recycle(int id,long bytes);
    public static native int refill(int old,long pooled,long size,ByteBuffer data);
    public static native void prepareSection(ByteBuffer data,int stride,int kind);
    public static native int addSection(ByteBuffer data,int stride,int light,int kind);
    public static native void removeSection(int id);
    /** Where the sections added next are, as one number, or zero. */
    public static native void sectionArea(int area);
    /** Sections with the same number go to the same buffer and then draw together, see packs.h. Never zero.
     *  Plants are a layer besides the leaves, drawn by itself, but in the same kind of buffer. */
    public static int area(int x,int y,int z,boolean plants){return 1|(x>>8&0x7ff)<<1|(z>>8&0x7ff)<<12|(y>>7&0xff)<<23|(plants?1<<31:0);}
    public static boolean plants(String layer){return layer.contains("cutout") && !layer.contains("mipped");}
    public static native int copySection(int id,long size);
    public static native boolean drawSections(int[] draws,int size,int id,int mode,int stride,int block,boolean ordered,
        double x,double y,double z,float margin,boolean relative,int part,float far,float[] view);
    /** Zero ends an upload. -1 leaves out what comes until -2. */
    public static native long sectionUpload(int kind);
    /** While chunk sections are made: their buffers only become real once they are needed. */
    public static void sectionNames(boolean making){
        makesSection=making;
        makeNames(making);
    }
    private static native void makeNames(boolean making);
    private static boolean makesSection;
    private static int names=0x60000000; // See ghosts.h, which gives out the ones below.
    /** A name for a buffer or vertex array of a chunk section, or 0 if this is something else and OpenGL has to make it. */
    public static int sectionName(){
        if(!makesSection) return 0;
        if(names==Integer.MAX_VALUE) names=0x60000000;
        return names++;
    }
    /** Nothing ever went to it, so OpenGL does not know it and has nothing to delete. */
    public static boolean unusedName(int id,int used){return used==0 && id>=0x40000000;}
    public static native void sectionsOff();
    // Notes what is drawn between these two, to draw it again for the other eye. See shapes.h.
    public static native boolean shapesBegin(int part);
    public static native boolean shapesEnd();
    public static native boolean shapesReady(int part);
    public static native boolean shapesReplay(int part);
    public static native boolean classicSections(int[] sections,int size,int id,boolean ordered,double x,double y,double z,float pixels);
    public static native void blockAtlas(int texture);
    /** A texture for the frames of moving pictures, and the draw that puts them on an atlas. See Flipbook. */
    public static native int flipbookPage(int side,int levels);
    public static native boolean flipbook(int atlas,int page,int levels,int[] data,int count);
    public static native void atlas(int texture,int width,int height);
    public static native boolean copy(int src,long from,int dst,long to,long size);
    public static native ByteBuffer map(int id,long offset,long bytes,boolean read,boolean write);
    public static native boolean unmap(int id);
    static native int nextPointer();
    public static native boolean present(int id,int width,int height);
    public static native boolean readback(int id,int level,int buffer,long offset,int x,int y,int w,int h);
    public static native boolean readPixel(int id,ByteBuffer dest);
    public static native int beginPass(int color,int depth,int cm,int dm,int width,int height,boolean clear,int rgba,boolean clearDepth,float z);
    public static native int endPass(int fbo);
    /** For the log: which of the possible ways this GPU draws the world. */
    public static native String drawPath();
    public static native void discard(int color,int depth,boolean dropColor,boolean dropDepth);
    public static native void scissor(int x,int y,int w,int h);
    public static native void pipeline(int program,boolean cull,boolean rgb,boolean alpha,boolean depth,int test,int src,int dst,int srcA,int dstA);
    public static native int location(int program,String name,boolean block);
    public static native void uniform(int block,int buffer,long offset,long size);
    public static native void bind(int location,int slot,int target,int texture,int sampler);
    public static native void vertexStream(int buffer,int stride,long offset,int[] layout);
    public static native int indexedBatch(int[] commands,int size);
    public static native void draw(int mode,int index,int bytes,int first,int count,int instances);
    public static native long fence();
    public static native int waitFence(long sync,long nanos);
    public static native void deleteFence(long sync);
    public static native boolean blit(int src,int dst,int srcLevel,int dstLevel,int sx,int sy,int dx,int dy,int w,int h,boolean depth);
    public static native boolean clear(int color,int rgba,int depth,float value,int x,int y,int width,int height);
}
