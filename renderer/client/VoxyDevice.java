import dev.voxyquest.runtime.SectionDraws;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.*;
import dev.voxyquest.runtime.Gles;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Supplier;

/** Minecraft 1.21.11 device. fzf and fyy are the signed release's sampler and shader source. */
public final class VoxyDevice implements GpuDevice {
    private final Gles gl;

    private final Transfers transfers;
    public VoxyDevice(Object shaders) throws Exception {
        gl=new Gles();
        programs=new Programs(gl,(fyy)shaders);
        transfers=new Transfers(this,gl,programs);
    }
    public String getImplementationInformation(){return gl.version+" / "+gl.renderer;}
    public String getVendor(){return gl.vendor;}
    public String getVersion(){return gl.version;}
    public String getRenderer(){return gl.renderer;}
    public String getBackendName(){return "VoxyQuest GLES";}
    public int getMaxTextureSize(){return gl.maxTexture;}
    public int getUniformOffsetAlignment(){return gl.alignment;}
    public List<String> getEnabledExtensions(){return gl.extensions;}
    public int getMaxSupportedAnisotropy(){return gl.maxAnisotropy;}
    public boolean isDebuggingEnabled(){return false;}
    public List<String> getLastDebugMessages(){return List.of();}
    public void close(){transfers.close();programs.clear();gl.close();}

    private int streamBytes;
    final class Buffer extends GpuBuffer implements Gles.Resource {
        // A mod is about to use this buffer directly and may change it.
        @Override public int voxyTexture(){transfers.flushUploads();gpuWritten();whole();return id();}
        // Only CPU-produced streaming data. Fall back permanently after
        // a GPU copy into this buffer, so stale bytes can never be uploaded.
        private ByteBuffer shadow;
        private boolean eligible;
        ByteBuffer stream(long offset,long length){
            if(!eligible) return null;
            if(shadow==null){
                if(streamBytes+size()>24*1024*1024){
                    eligible=false;
                    return null;
                }
                shadow=ByteBuffer.allocateDirect((int)size()).order(java.nio.ByteOrder.nativeOrder());
                streamBytes+=shadow.capacity();
            }
            return shadow.slice((int)offset,(int)length);
        }
        void gpuWritten(){
            eligible=false;
            forget();
            if(shadow!=null){
                streamBytes-=shadow.capacity();
                shadow=null;
            }
        }
        /** What the CPU last streamed here, or null. Absolute reads only. */
        ByteBuffer streamed(){return eligible?shadow:null;}
        // The camera's place comes in a small buffer that is always rewritten as a whole.
        private ByteBuffer small;
        void remember(ByteBuffer data){
            if(size()>256) return;
            if(small==null) small=ByteBuffer.allocateDirect((int)size()).order(java.nio.ByteOrder.nativeOrder());
            small.clear();
            small.put(data.duplicate());
            covered=(int)size();
        }
        void forget(){small=null;covered=0;}
        // A mod may add values of its own behind the game's. Then the parts arrive one by one.
        private int covered;
        /** Notes a part. True once all of it is known, and can be written again as a whole. */
        boolean patch(long offset,ByteBuffer data){
            if(eligible || size()>1024 || offset>covered){forget();return false;}
            if(small==null || covered==0) small=ByteBuffer.allocateDirect((int)size()).order(java.nio.ByteOrder.nativeOrder());
            small.duplicate().position((int)offset).put(data.duplicate());
            covered=Math.max(covered,(int)offset+data.remaining());
            return covered==size();
        }
        /** The whole contents if the CPU knows them, or null. Absolute reads only. */
        ByteBuffer known(){return eligible?shadow:small;}
        private int name;
        private boolean pooled,closed;
        private long room; // What it really has. A shape often needs a fraction of its buffer.
        /** Room for everything, before something other than a complete rewrite uses it. */
        void whole(){
            if(!kept && (!pooled || room>=size())) return;
            int fresh=Gles.buffer(size(),null);
            if(fresh==0 || !Gles.copy(name,0,fresh,0,pooled?room:size())) throw new IllegalStateException("Buffer allocation failed: "+size());
            if(!kept) Gles.releaseBuffer(name);
            name=fresh;pooled=kept=false;
        }
        /** For small ones that only the CPU writes to. The pool keeps the old storage until the GPU has read it. */
        @Override public boolean voxyFresh(){
            if(!eligible || shadow==null || mapped || closed || size()>256*1024) return false;
            transfers.flushUploads();
            rewrite(shadow.duplicate().clear());
            return true;
        }
        // The notes for the other eye own this storage. The next rewrite leaves it alone.
        private boolean kept;
        /** For a note that will draw from it again. Zero when an earlier one owns the storage,
         * its size when it came from the pool, and below zero when it did not. */
        long keep(){
            if(kept || section>=0) return 0;
            kept=true;
            return pooled?room:-1;
        }
        void giveBack(int id,long bytes){
            if(kept && name==id) kept=false;
            else if(bytes>0) Gles.recycle(id,bytes);
            else Gles.releaseBuffer(id);
        }
        // A chunk section lives in one of the large shared buffers. It only gets a
        // buffer of its own when something other than the terrain batch asks for it.
        int section=-1;
        private int kind;
        int id(){
            if(name==0 && section>=0){
                name=Gles.copySection(section,size());
                if(name==0) throw new IllegalStateException("Buffer allocation failed: "+size());
            }
            return name;
        }
        private void forgetName(){
            if(name!=0 && !kept) Gles.releaseBuffer(name);
            name=0;kept=false;
        }
        /** What a terrain batch calls these indices: a buffer, or below zero a part of a shared one. */
        int indices(){return kind==INDICES && section>=0 && name==0?-1-section:id();}
        boolean replaceSection(ByteBuffer data){
            int next=addSection(data,kind);
            if(next<0) return false;
            SectionDraws.changes++;Gles.removeSection(section);
            section=next;
            forgetName();
            return true;
        }
        void rewrite(ByteBuffer data){
            // Uniform blocks are bound at their full size.
            long bytes=(usage()&USAGE_UNIFORM)!=0?size():data.remaining();
            int fresh=Gles.refill(kept?0:id(),pooled && !kept?room:0,bytes,data);
            if(fresh==0) throw new IllegalStateException("Buffer rewrite failed");
            name=fresh;room=bytes;kept=false;
            pooled=true;
            if(section>=0){SectionDraws.changes++;Gles.removeSection(section);section=-1;}
        }
        boolean mapped;
        int changes; // How often it was mapped.
        Buffer(int section,int kind,int usage,long size){
            super(usage,size);
            this.section=section;
            this.kind=kind;
        }
        Buffer(int usage,long size,ByteBuffer data){
            super(usage,size);
            gl.check();
            eligible=data==null && size<=4*1024*1024 && (usage&USAGE_MAP_WRITE)!=0
                && (usage&USAGE_MAP_READ)==0;
            name=Gles.buffer(size,data);
            if(name==0) throw new IllegalStateException("Buffer allocation failed: "+size);
        }
        public boolean isClosed(){return closed;}
        public void close(){
            if(mapped) throw new IllegalStateException("Close mapping first");
            if(!closed){
                closed=true;
                gl.check();
                leave(this);
            }
        }
        /** Closed, and the frame that could still draw from it is over. */
        boolean gone(){return closed && name==0 && section<0;}
        private void release(){
            transfers.discard(this);
            gpuWritten();
            forgetName();
            if(section>=0){SectionDraws.changes++;Gles.removeSection(section);section=-1;}
        }
    }
    // The game's shared indices are replaced when they grow, also in the middle of a frame.
    // Draws that were prepared before that still use the old ones, so the storage of a
    // closed buffer stays until the next frame.
    private final java.util.ArrayList<Buffer> leaving=new java.util.ArrayList<>();
    private int leavingFrame;
    private void leave(Buffer b){
        if(leavingFrame!=Gles.frame){
            leavingFrame=Gles.frame;
            for(var old:leaving) old.release();
            leaving.clear();
        }
        leaving.add(b);
    }
    // The plain block format: 32 bytes, with the light coordinates at 24. A shader
    // pack changes the format, so its sections keep separate buffers.
    private static final int SECTION_USAGE=40,INDEX_USAGE=72;
    private static final int INDICES=2,HOLES=3;
    private static Texture atlas; // The block atlas, until the renderer has looked at it.
    private static final boolean SECTIONS=!Boolean.getBoolean("voxy.separateSections") && VoxyDevice.class.getResource("/net/irisshaders/iris/Iris.class")==null;
    /** The renderer's own texture, or a view of the one a mod brought. */
    Texture own(GpuTexture texture){return texture instanceof Texture known?known:new Texture(texture);}
    /** Minecraft names a section's buffer after its place. Neighbours share a buffer, and then draw together. */
    private static int area(String name){
        int from=name.indexOf("cords: ");
        if(from<0) return 0;
        String[] at=name.substring(from+7).split(", ");
        try{return at.length<3?0:Gles.area(Integer.parseInt(at[0].trim()),Integer.parseInt(at[1].trim()),Integer.parseInt(at[2].trim()),Gles.plants(name));}
        catch(NumberFormatException other){return 0;}
    }
    private static int addSection(ByteBuffer data,int kind,String name){
        if(!SECTIONS) return addSection(data,kind);
        int area=area(name);
        if(area==0) return addSection(data,kind); // 26.1 and newer, see QuestHeap.
        Gles.sectionArea(area);
        try{return addSection(data,kind);}
        finally{Gles.sectionArea(0);}
    }
    private static int addSection(ByteBuffer data,int kind){
        SectionDraws.changes++;
        if(kind==HOLES && SECTIONS && atlas!=null){
            if(!atlas.isClosed()) Gles.atlas(atlas.id(),atlas.getWidth(0),atlas.getHeight(0));
            atlas=null;
        }
        return !SECTIONS?-1:kind==INDICES?Gles.addSection(data,1,-1,kind):Gles.addSection(data,32,24,kind);
    }
    public GpuBuffer createBuffer(Supplier<String> label,int usage,long bytes){
        return new Buffer(usage,bytes,null);
    }
    public GpuBuffer createBuffer(Supplier<String> label,int usage,ByteBuffer src){
        var data=src.slice();
        if(!data.isDirect()) data=ByteBuffer.allocateDirect(data.remaining()).put(data).flip();
        String name=SECTIONS && (usage==SECTION_USAGE || usage==INDEX_USAGE) && label!=null?label.get():null;
        if(name!=null && name.startsWith("Section vertex buffer")){
            int kind=name.contains("translucent")?1:name.contains("cutout")?HOLES:0;
            int section=addSection(data,kind,name);
            if(section>=0) return new Buffer(section,kind,usage,data.remaining());
        }
        if(name!=null && name.startsWith("Section index buffer")){
            int section=addSection(data,INDICES,name);
            if(section>=0) return new Buffer(section,INDICES,usage,data.remaining());
        }
        return new Buffer(usage,data.remaining(),data);
    }
    // Shader mods remember texture numbers and use them on their own.
    private static final boolean DEFER=!Boolean.getBoolean("voxy.separateSections") && VoxyDevice.class.getResource("/net/irisshaders/iris/Iris.class")==null;
    final class Texture extends GpuTexture implements Gles.Resource {
        public int voxyTexture(){gl.check();return id();}
        private int name;
        final int role; // 1 is a finished eye picture, 2 is where Vivecraft draws the world.
        /** The texture for anything but a whole new pass, with its contents up to date. */
        int id(){
            if(clearing) settle();
            return name;
        }
        // Minecraft clears targets that it often leaves unused, in the middle of drawing
        // the world. On a tiled GPU each of those costs a full store and load of the
        // picture. So a clear waits for the next pass, or never happens.
        boolean clearing;
        int clearColor;
        float clearDepth;
        boolean depth(){return getFormat()==TextureFormat.DEPTH32;}
        void clearLater(int color,float depth){
            clearing=true;clearColor=color;clearDepth=depth;
            if(!DEFER || mod!=null) settle(); // The mod may use it on its own next.
        }
        private void settle(){
            clearing=false;
            if(name!=0 && !Gles.clear(depth()?0:name,clearColor,depth()?name:0,clearDepth,0,0,-1,-1))
                throw new IllegalStateException("Framebuffer clear failed");
        }
        // What a mod made around an OpenGL texture of its own. The mod keeps it, and deletes it.
        private final GpuTexture mod;
        Texture(GpuTexture mod){
            super(mod.usage(),mod.getLabel(),mod.getFormat(),mod.getWidth(0),mod.getHeight(0),Math.max(1,mod.getDepthOrLayers()),mod.getMipLevels());
            this.mod=mod;
            role=0;
            physicalLevels=Math.max(1,mod.getMipLevels());
            name=((Gles.Resource)mod).voxyTexture(); // See ModHooks.texture.
        }
        /** Right after binding it, when it comes without a sampler. */
        void modes(int target){((Gles.Resource)mod).voxyModes(target);}
        /** For a pass that takes over the waiting clear itself. */
        int target(){clearing=false;return name;}
        final int physicalLevels;
        int mip(int level){return Math.min(physicalLevels-1,level);}
        Texture(int usage,String label,TextureFormat format,int w,int h,int layers,int levels){
            super(usage,label,format,w,h,
                (usage&GpuTexture.USAGE_CUBEMAP_COMPATIBLE)!=0 && layers==1?6:layers,levels);
            gl.check();
            mod=null;
            if(label!=null && label.endsWith("textures/atlas/blocks.png")) atlas=this;
            role=label==null?0:label.startsWith("L Eye") || label.startsWith("R Eye")?1:label.startsWith("3D Render")?2:0;
            boolean cube=(usage&GpuTexture.USAGE_CUBEMAP_COMPATIBLE)!=0;
            if(cube && layers==1) layers=6;
            if(w<=0 || h<=0 || w>gl.maxTexture || h>gl.maxTexture || layers<1 ||
               levels<1 || levels>32 ||
               (cube && (w!=h || layers!=6))) throw new IllegalArgumentException("Invalid texture dimensions "+label+" "+w+"x"+h+" layers="+layers+" levels="+levels+" cube="+cube+" limit="+gl.maxTexture);
            int internal=switch(format){
                case RGBA8 -> 0x8058;
                case RED8 -> 0x8229;
                case RED8I -> 0x8231;
                case DEPTH32 -> 0x8cac;
            };
            // Animation frames inherit the atlas level count, even beyond 1x1.
            physicalLevels=Math.min(levels,32-Integer.numberOfLeadingZeros(Math.max(w,h)));
            name=Gles.texture(internal,w,h,layers,physicalLevels,cube);
            if(name==0) throw new IllegalStateException("Texture allocation failed: "+label);
        }
        /** Trades pictures with a texture of the same kind. False changes nothing. */
        boolean trade(Texture other){
            if(!DEFER || other==this || clearing || other.clearing || name==0 || other.name==0 || getFormat()!=other.getFormat()
                || getWidth(0)!=other.getWidth(0) || getHeight(0)!=other.getHeight(0) || getDepthOrLayers()!=1 || other.getDepthOrLayers()!=1
                || physicalLevels!=1 || other.physicalLevels!=1) return false;
            int mine=name;
            name=other.name;other.name=mine;
            return true;
        }
        public boolean isClosed(){return name==0;}
        public void close(){if(name!=0){gl.check();Gles.releaseTexture(name);name=0;}}
    }
    public GpuTexture createTexture(Supplier<String> label,int usage,TextureFormat format,int w,int h,int layers,int levels){
        return createTexture(label==null?null:label.get(),usage,format,w,h,layers,levels);
    }
    public GpuTexture createTexture(String label,int usage,TextureFormat format,int w,int h,int layers,int levels){
        return new Texture(usage,label==null?"":label,format,w,h,layers,levels);
    }
    private static final class View extends GpuTextureView {
        private boolean closed;
        View(GpuTexture texture,int base,int levels){super(texture,base,levels);}
        public boolean isClosed(){return closed || texture().isClosed();}
        public void close(){closed=true;}
    }
    public GpuTextureView createTextureView(GpuTexture texture){
        return createTextureView(texture,0,texture.getMipLevels());
    }
    public GpuTextureView createTextureView(GpuTexture texture,int base,int levels){
        gl.check();
        if(texture.isClosed() || base<0 || levels<1 || base>texture.getMipLevels()-levels)
            throw new IllegalArgumentException("Invalid texture view");
        return new View(texture,base,levels);
    }
    final class Sampler extends fzf implements Gles.Resource {
        @Override public int voxyTexture(){return id;}
        private final AddressMode u,v;
        private final FilterMode min,mag;
        private final int anisotropy;
        private final OptionalDouble max;
        int id;
        Sampler(AddressMode u,AddressMode v,FilterMode min,FilterMode mag,int requested,OptionalDouble max){
            gl.check();
            this.u=u;this.v=v;this.min=min;this.mag=mag;this.max=max;
            anisotropy=Math.max(1,Math.min(gl.maxAnisotropy,requested));
            id=Gles.sampler(u==AddressMode.REPEAT,v==AddressMode.REPEAT,
                min==FilterMode.LINEAR,mag==FilterMode.LINEAR,(float)max.orElse(1000),anisotropy);
            if(id==0) throw new IllegalStateException("Sampler allocation failed");
        }
        public AddressMode b(){return u;}
        public AddressMode c(){return v;}
        public FilterMode d(){return min;}
        public FilterMode e(){return mag;}
        public int f(){return anisotropy;}
        public OptionalDouble g(){return max;}
        public void close(){if(id!=0){gl.check();Gles.releaseSampler(id);id=0;}}
    }
    public fzf createSampler(AddressMode u,AddressMode v,FilterMode min,FilterMode mag,int anisotropy,OptionalDouble max){
        return new Sampler(u,v,min,mag,anisotropy,max);
    }
    private final Programs programs;
    public CompiledRenderPipeline precompilePipeline(RenderPipeline pipeline,fyy source){
        return programs.compile(pipeline,source);
    }
    public void clearPipelineCache(){programs.clear();}
    public CommandEncoder createCommandEncoder(){
        gl.check();
        return transfers;
    }
}
