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
        transfers=new Transfers(gl,programs);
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
        @Override public int voxyTexture(){transfers.flushUploads();gpuWritten();return id;}
        // Only CPU-produced streaming data. Fall back permanently after
        // a GPU copy into this buffer, so stale bytes can never be uploaded.
        private ByteBuffer shadow;
        private boolean eligible;
        ByteBuffer stream(long offset,long length){
            if(!eligible) return null;
            if(shadow==null){
                if(streamBytes+size()>8*1024*1024){
                    eligible=false;
                    return null;
                }
                shadow=ByteBuffer.allocateDirect((int)size());
                streamBytes+=shadow.capacity();
            }
            return shadow.slice((int)offset,(int)length);
        }
        void gpuWritten(){
            eligible=false;
            if(shadow!=null){
                streamBytes-=shadow.capacity();
                shadow=null;
            }
        }
        int id;
        boolean mapped;
        Buffer(int usage,long size,ByteBuffer data){
            super(usage,size);
            gl.check();
            eligible=data==null && size<=1024*1024 && (usage&USAGE_MAP_WRITE)!=0
                && (usage&USAGE_MAP_READ)==0;
            id=Gles.buffer(size,data);
            if(id==0) throw new IllegalStateException("Buffer allocation failed: "+size);
        }
        public boolean isClosed(){return id==0;}
        public void close(){
            if(mapped) throw new IllegalStateException("Close mapping first");
            if(id!=0){
                gl.check();
                transfers.discard(this);
                gpuWritten();
                Gles.releaseBuffer(id);
                id=0;
            }
        }
    }
    public GpuBuffer createBuffer(Supplier<String> label,int usage,long bytes){
        return new Buffer(usage,bytes,null);
    }
    public GpuBuffer createBuffer(Supplier<String> label,int usage,ByteBuffer src){
        var data=src.slice();
        if(!data.isDirect()) data=ByteBuffer.allocateDirect(data.remaining()).put(data).flip();
        return new Buffer(usage,data.remaining(),data);
    }
    final class Texture extends GpuTexture implements Gles.Resource {
        public int voxyTexture(){gl.check();return id;}
        int id;
        final int physicalLevels;
        int mip(int level){return Math.min(physicalLevels-1,level);}
        Texture(int usage,String label,TextureFormat format,int w,int h,int layers,int levels){
            super(usage,label,format,w,h,
                (usage&GpuTexture.USAGE_CUBEMAP_COMPATIBLE)!=0 && layers==1?6:layers,levels);
            gl.check();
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
            id=Gles.texture(internal,w,h,layers,physicalLevels,cube);
            if(id==0) throw new IllegalStateException("Texture allocation failed: "+label);
        }
        public boolean isClosed(){return id==0;}
        public void close(){if(id!=0){gl.check();Gles.releaseTexture(id);id=0;}}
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
