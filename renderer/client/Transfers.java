import dev.voxyquest.runtime.ClientEntry;
import dev.voxyquest.runtime.ClientPlatform;
import dev.voxyquest.runtime.GlBridge;
import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.*;
import dev.voxyquest.runtime.Echo;
import dev.voxyquest.runtime.Gles;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.Supplier;
import org.lwjgl.system.MemoryUtil;

/** GLES 3 transfers for Minecraft 1.21.11. All native work runs on the owning thread. */
final class Transfers implements CommandEncoder, GlBridge.Encoder, Echo.Keeper {
    private final Gles gl;
    final IdentityHashMap<com.mojang.blaze3d.vertex.VertexFormat,int[]> layouts=new IdentityHashMap<>();
    // The x86 emulator exercises the GPU round trip. Never stall the headset
    // for a diagnostic texture allocation, GPU fence and pixel readback.
    private boolean verified=Boolean.getBoolean("voxy.quest");

    private final Programs programs;
    private final VoxyDevice device;
    Transfers(VoxyDevice device,Gles gl,Programs programs){this.device=device;this.gl=gl;this.programs=programs;}

    VoxyDevice.Buffer buffer(GpuBufferSlice slice){
        gl.check();
        var b=(VoxyDevice.Buffer)slice.buffer();
        if(b.gone() || b.mapped || slice.offset()<0 || slice.length()<=0 ||
           slice.offset()>b.size()-slice.length()) throw new IllegalStateException("Invalid buffer slice");
        return b;
    }
    VoxyDevice.Texture own(GpuTexture t){return device.own(t);}
    private static ByteBuffer direct(ByteBuffer src){
        return src.isDirect()?src.slice():ByteBuffer.allocateDirect(src.remaining()).put(src.duplicate()).flip();
    }
    /** One draw that the second eye repeats. */
    static final class Note {
        com.mojang.blaze3d.pipeline.RenderPipeline pipeline;
        Map<String,GpuBufferSlice> uniforms;
        Map<String,Pass.Binding> textures;
        VoxyDevice.Buffer vertices,indices;
        int vertex,index,bytes,base,first,count,instances;
        long ownVertex,ownIndex;
    }
    @SuppressWarnings("unchecked") final List<Note>[] notes=new List[Echo.PARTS];
    {for(int i=0;i<notes.length;i++) notes[i]=new ArrayList<>();}
    private final int[] notesOf=new int[Echo.PARTS];
    List<Note> notes(int part){
        if(notesOf[part]!=Echo.turn[part]){
            notesOf[part]=Echo.turn[part];
            for(var n:notes[part]){
                if(n.ownVertex!=0) n.vertices.giveBack(n.vertex,n.ownVertex);
                if(n.ownIndex!=0) n.indices.giveBack(n.index,n.ownIndex);
            }
            notes[part].clear();
        }
        return notes[part];
    }
    @Override public boolean ready(int part){
        for(var n:notes(part)){
            for(var slice:n.uniforms.values()) if(((VoxyDevice.Buffer)slice.buffer()).gone()) return false;
            for(var b:n.textures.values()) if(b.view().isClosed()) return false;
        }
        return true;
    }
    private GpuBuffer moved;
    /** The current projection, after everything was moved by a matrix. */
    GpuBufferSlice projection(ByteBuffer own,int at,float[] move){
        var out=ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder());
        for(int c=0;c<4;c++) for(int r=0;r<4;r++){
            float sum=0;
            for(int k=0;k<4;k++) sum+=own.getFloat(at+(k*4+r)*4)*move[c*4+k];
            out.putFloat((c*4+r)*4,sum);
        }
        if(moved==null) moved=device.createBuffer(null,GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,64);
        writeToBuffer(moved.slice(),out);
        return moved.slice();
    }
    // Merge neighboring writes including alignment padding. Upload before a
    // draw, copy or fence, without waiting for a GPU mapping on every slice.
    private VoxyDevice.Buffer pendingUpload;
    private int start,end;
    void discard(VoxyDevice.Buffer b){
        if(b==pendingUpload) pendingUpload=null;
    }
    private void dirty(VoxyDevice.Buffer b,int lo,int hi){
        if(pendingUpload==b && lo<=end+256 && hi+256>=start){
            start=Math.min(start,lo);
            end=Math.max(end,hi);
        }else{
            flushUploads();
            pendingUpload=b;
            start=lo;
            end=hi;
        }
    }
    void flushUploads(){
        var b=pendingUpload;
        if(b==null) return;
        pendingUpload=null;
        if(!Gles.write(b.id(),start,b.stream(start,end-start)))
            throw new IllegalStateException("Stream upload failed");
    }
    public void writeToBuffer(GpuBufferSlice dst,ByteBuffer src){
        var b=buffer(dst);
        if(src.remaining()>dst.length()) throw new IllegalArgumentException("Buffer write exceeds slice");
        if(!src.hasRemaining()) return;
        var stream=b.stream(dst.offset(),src.remaining());
        if(stream!=null){
            stream.put(src.duplicate());
            dirty(b,(int)dst.offset(),(int)dst.offset()+src.remaining());
            return;
        }
        // Minecraft and Vivecraft draw many shapes from one buffer that they rewrite
        // before each draw. The Quest driver can keep reading the old contents, which
        // put the VR menu on the floor's shape. A rewrite always gets new storage.
        if(dst.offset()==0 && dst.length()==b.size()){
            if(b.section>=0 && b.replaceSection(direct(src))) return;
            b.rewrite(direct(src));
            b.remember(src);
            return;
        }
        if(b.section<0 && b.patch(dst.offset(),src)){b.rewrite(b.known().duplicate().order(java.nio.ByteOrder.nativeOrder()).clear());return;}
        b.whole();
        if(!Gles.write(b.id(),dst.offset(),direct(src)))
            throw new IllegalStateException("Buffer write failed");
    }
    public void copyToBuffer(GpuBufferSlice src,GpuBufferSlice dst){
        var a=buffer(src);
        var b=buffer(dst);
        if(src.length()>dst.length()) throw new IllegalArgumentException("Buffer copy exceeds slice");
        flushUploads();
        b.gpuWritten();a.whole();b.whole();
        if(!Gles.copy(a.id(),src.offset(),b.id(),dst.offset(),src.length()))
            throw new IllegalStateException("Buffer copy failed");
    }
    public GpuBuffer.MappedView mapBuffer(GpuBuffer b,boolean read,boolean write){
        return mapBuffer(b.slice(),read,write);
    }
    public GpuBuffer.MappedView mapBuffer(GpuBufferSlice slice,boolean read,boolean write){
        var b=buffer(slice);
        if((!read && !write) || slice.length()>Integer.MAX_VALUE ||
           (read && (b.usage()&GpuBuffer.USAGE_MAP_READ)==0) ||
           (write && (b.usage()&GpuBuffer.USAGE_MAP_WRITE)==0))
            throw new IllegalArgumentException("Unsupported buffer map");
        b.whole();
        b.changes++;
        var stream=read?null:b.stream(slice.offset(),slice.length());
        var bytes=stream!=null?stream:Gles.map(b.id(),slice.offset(),slice.length(),read,write);
        if(bytes==null) throw new IllegalStateException("Buffer map failed");
        bytes.order(ByteOrder.nativeOrder());
        b.mapped=true;
        return new GpuBuffer.MappedView(){
            private boolean closed;
            public ByteBuffer data(){
                gl.check();
                if(closed) throw new IllegalStateException("Closed mapping");
                return bytes;
            }
            public void close(){
                if(closed) return;
                gl.check();
                closed=true;
                b.mapped=false;
                if(stream!=null){
                    dirty(b,(int)slice.offset(),(int)(slice.offset()+slice.length()));
                    return;
                }
                if(!Gles.unmap(b.id())) throw new IllegalStateException("Buffer mapping invalidated");
            }
        };
    }

    private VoxyDevice.Texture texture(GpuTexture t){
        gl.check();
        if(t.isClosed()) throw new IllegalStateException("Closed texture");
        return device.own(t);
    }
    private void upload(GpuTexture t,ByteBuffer data,int channels,int stride,
                        int level,int layer,int x,int y,int width,int height){
        int id=texture(t).id();
        if(level<0 || level>=t.getMipLevels() || layer<0 || layer>=t.getDepthOrLayers() ||
           width<=0 || height<=0 || x<0 || y<0 || x>t.getWidth(level)-width || y>t.getHeight(level)-height)
            throw new IllegalArgumentException("Texture upload outside destination");
        if(!((channels==4 && t.getFormat()==TextureFormat.RGBA8) ||
             (channels==1 && t.getFormat()==TextureFormat.RED8)))
            throw new UnsupportedOperationException("Image conversion to "+t.getFormat());
        boolean cube=(t.usage()&GpuTexture.USAGE_CUBEMAP_COMPATIBLE)!=0;
        if(level>=texture(t).physicalLevels) return; // GLES clamps sampling to the terminal 1x1.
        if(!Gles.upload(id,layer,t.getDepthOrLayers(),cube,level,x,y,width,height,channels,stride,data))
            throw new IllegalStateException("Texture upload failed: "+t.getLabel());
    }
    public void writeToTexture(GpuTexture t,fyh image){
        writeToTexture(t,image,0,0,0,0,image.a(),image.b(),0,0);
    }
    public void writeToTexture(GpuTexture t,fyh image,int level,int layer,int x,int y,int w,int h,int sx,int sy){
        int stride=image.a(),channels=image.c().a();
        if(w<=0 || h<=0 || sx<0 || sy<0 || sx>stride-w || sy>image.b()-h || image.h()==0)
            throw new IllegalArgumentException("Invalid source image");
        int size=Math.toIntExact(((long)(h-1)*stride+w)*channels);
        long start=image.h()+((long)sy*stride+sx)*channels;
        var data=MemoryUtil.memByteBuffer(start,size);
        try{
            upload(t,data,channels,stride,level,layer,x,y,w,h);
            // One readback in the isolated Android startup test, never in a headset frame.
            if(!verified && level==0 && x==0 && y==0 && channels==4 && t.getDepthOrLayers()==1){
                var pixel=ByteBuffer.allocateDirect(4);
                int scratch=Gles.texture(0x8058,1,1,1,1,false);
                if(scratch==0) throw new IllegalStateException("No copy target");
                try{
                    if(!Gles.blit(texture(t).id(),scratch,0,0,0,0,0,0,1,1,false))
                        throw new IllegalStateException("Texture copy failed");
                    try(var fence=createFence()){
                        if(!fence.awaitCompletion(1_000_000_000L)) throw new IllegalStateException("Copy timed out");
                    }
                    if(!Gles.readPixel(scratch,pixel)) throw new IllegalStateException("Texture readback failed");
                }finally{Gles.releaseTexture(scratch);}
                for(int i=0;i<4;i++) if(pixel.get(i)!=data.get(i))
                    throw new IllegalStateException("Native image pixel mismatch");
                verified=true;
                Gles.imageVerified(w,h);
            }
        } finally {java.lang.ref.Reference.reachabilityFence(image);}
    }
    public void writeToTexture(GpuTexture t,ByteBuffer data,fyh.a format,int level,int layer,int x,int y,int w,int h){
        upload(t,direct(data),format.a(),w,level,layer,x,y,w,h);
    }

    int attachment(GpuTexture t){
        if(t==null) return 0;
        if(t.getDepthOrLayers()!=1) throw new UnsupportedOperationException("Layered framebuffer");
        return texture(t).id();
    }
    public void clearColorTexture(GpuTexture t,int color){
        clearColorAndDepthTextures(t,color,null,1);
    }
    public void clearDepthTexture(GpuTexture t,double depth){
        clearColorAndDepthTextures(null,0,t,depth);
    }
    public void clearColorAndDepthTextures(GpuTexture t,int color,GpuTexture depth,double z){
        if(t==null) Objects.requireNonNull(depth);
        if((t==null || t.getDepthOrLayers()==1 && t.getMipLevels()==1) && (depth==null || depth.getDepthOrLayers()==1 && depth.getMipLevels()==1)){
            if(t!=null) texture(t).clearLater(color,0);
            if(depth!=null) texture(depth).clearLater(0,(float)z);
            return;
        }
        clearColorAndDepthTextures(t,color,depth,z,0,0,-1,-1); // Whole target, no scissor.
    }
    public void clearColorAndDepthTextures(GpuTexture t,int color,GpuTexture depth,double z,int x,int y,int w,int h){
        if(!Gles.clear(attachment(t),color,attachment(depth),(float)z,x,y,w,h))
            throw new IllegalStateException("Framebuffer clear failed");
    }
    // A mod is about to draw into this target with its own OpenGL calls.
    public void foreignTarget(Object color,Object depth){
        var c=texture((GpuTexture)color);
        flushUploads();
        if(Gles.beginPass(attachment(c),attachment((GpuTexture)depth),0,0,c.getWidth(0),c.getHeight(0),false,0,false,1)==0)
            throw new IllegalStateException("Incomplete framebuffer");
    }
    public void foreignPipeline(Object pipeline){
        flushUploads();
        Pass.configure(0,(com.mojang.blaze3d.pipeline.RenderPipeline)pipeline);
    }
    // Fail at the first missing feature instead of placing blank frames in the swapchain.
    public RenderPass createRenderPass(Supplier<String> name,GpuTextureView color,OptionalInt clear){
        return createRenderPass(name,color,clear,null,OptionalDouble.empty());
    }
    public RenderPass createRenderPass(Supplier<String> name,GpuTextureView color,OptionalInt clear,GpuTextureView depth,OptionalDouble z){
        gl.check();
        return new Pass(this,gl,programs,name,color,clear,depth,z);
    }
    public void copyTextureToBuffer(GpuTexture t,GpuBuffer dst,long offset,Runnable done,int level){
        copyTextureToBuffer(t,dst,offset,done,level,0,0,t.getWidth(level),t.getHeight(level));
    }
    public void copyTextureToBuffer(GpuTexture t,GpuBuffer dst,long offset,Runnable done,int level,int x,int y,int w,int h){
        gl.check();
        Objects.requireNonNull(done);
        if(t.getFormat()!=TextureFormat.RGBA8 && t.getFormat()!=TextureFormat.DEPTH32 || level<0 || level>=t.getMipLevels() ||
            w<1 || h<1 || x<0 || y<0 || x>t.getWidth(level)-w || y>t.getHeight(level)-h ||
            offset<0 || offset>dst.size()-4L*w*h)
            throw new IllegalArgumentException("Invalid RGBA readback");
        var target=buffer(dst.slice(offset,4L*w*h));
        flushUploads();
        target.gpuWritten();target.whole();
        if(!Gles.readback(attachment(t),texture(t).mip(level),target.id(),offset,x,y,w,h))
            throw new IllegalStateException("Readback failed: "+t.getLabel());
        pending.addLast(new Readback(createFence(),done));
    }
    private record Readback(GpuFence fence,Runnable done){}
    private final ArrayDeque<Readback> pending=new ArrayDeque<>();
    private void completeReads(){
        // Commands finish in order. Never stall a frame to wait for a screenshot.
        while(!pending.isEmpty() && pending.getFirst().fence.awaitCompletion(0)){
            var read=pending.removeFirst();
            read.fence.close();
            read.done.run();
        }
    }
    void close(){
        for(var read:pending) read.fence.close();
        pending.clear();
    }
    public void copyTextureToTexture(GpuTexture src,GpuTexture dst,int level,int dx,int dy,int sx,int sy,int w,int h){
        gl.check();
        if(src==dst || src.getFormat()!=dst.getFormat() || level<0 ||
           level>=src.getMipLevels() || level>=dst.getMipLevels() ||
           sx<0 || sy<0 || dx<0 || dy<0 || w<=0 || h<=0 ||
           sx>src.getWidth(level)-w || sy>src.getHeight(level)-h ||
           dx>dst.getWidth(level)-w || dy>dst.getHeight(level)-h)
            throw new IllegalArgumentException("Invalid texture copy");
        if(!Gles.blit(attachment(src),attachment(dst),texture(src).mip(level),texture(dst).mip(level),sx,sy,dx,dy,w,h,src.getFormat()==TextureFormat.DEPTH32))
            throw new IllegalStateException("Texture blit failed");
    }
    private int presented;
    public void presentTexture(GpuTextureView view){
        gl.check();
        if(view.isClosed() || view.baseMipLevel()!=0 || view.texture().getFormat()!=TextureFormat.RGBA8)
            throw new IllegalArgumentException("Unsupported display view");
        if(!Gles.present(attachment(view.texture()),view.getWidth(0),view.getHeight(0)))
            throw new IllegalStateException("Could not present startup frame");
        completeReads();
        ClientPlatform.dispatchPointer();
        if(++presented==1 || presented==60 || presented==300){
            try{
                if(presented==300) ClientEntry.stage("GLES cache "+gl.cacheStats());
                ClientEntry.stage("GLES presented "+presented);
            }
            catch(Exception e){throw new IllegalStateException(e);}
        }
    }
    public GpuFence createFence(){
        gl.check();
        flushUploads();
        long handle=Gles.fence();
        if(handle==0) throw new IllegalStateException("Fence creation failed");
        return new GpuFence(){
            long sync=handle;
            public boolean awaitCompletion(long nanos){
                gl.check();
                if(sync==0) throw new IllegalStateException("Fence closed");
                return switch(Gles.waitFence(sync,nanos)){
                    case 0x911a,0x911c -> true;
                    case 0x911b -> false;
                    default -> throw new IllegalStateException("Fence wait failed");
                };
            }
            public void close(){
                if(sync!=0){gl.check();Gles.deleteFence(sync);sync=0;}
            }
        };
    }
    public GpuQuery timerQueryBegin(){throw new UnsupportedOperationException("Timer query");}
    public void timerQueryEnd(GpuQuery query){throw new UnsupportedOperationException("Timer query");}
}
