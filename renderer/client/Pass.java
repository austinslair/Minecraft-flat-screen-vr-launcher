import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.voxyquest.runtime.ClientEntry;
import dev.voxyquest.runtime.Echo;
import dev.voxyquest.runtime.Gles;
import dev.voxyquest.runtime.SectionDraws;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Supplier;

/** Single-target passes for the vanilla GUI. Names a/b are pinned to 1.21.11. */
final class Pass implements RenderPass, Echo.Player {
    private static final boolean MODS=Boolean.getBoolean("voxy.mods");
    private final Transfers encoder;
    private final Gles gl;
    private final Programs programs;
    private final Map<String,GpuBufferSlice> uniforms=new HashMap<>();
    record Binding(GpuTextureView view,VoxyDevice.Sampler sampler){}
    private final Map<String,Binding> textures=new HashMap<>();
    private int fbo;
    // Only shared inside one drawMultipleIndexed call. Other passes and
    // transfers may change native state, so never reuse across batch boundaries.
    private Programs.Program batch;
    private GpuBuffer batchVertex;
    // Terrain repeats one uniform name for every section in a batch.
    private String batchName;
    private int batchBlock;
    // One render thread. Keep ordered uniform changes and indexed draws in
    // one reusable packet, including buffer switches within the same layout.
    private static final int[] commands=new int[384*6];
    private int used;
    private void emit(int op,int id,int a,int b,int c,int d){
        if(used==commands.length) flushCommands();
        commands[used++]=op;commands[used++]=id;commands[used++]=a;
        commands[used++]=b;commands[used++]=c;commands[used++]=d;
    }
    private void flushCommands(){
        if(used==0) return;
        int size=used;
        used=0;
        int error=Gles.indexedBatch(commands,size);
        if(error!=0) report("GLES batch error "+error+" in "+pipeline.getLocation());
    }
    private RenderPipeline pipeline,applied;
    private VertexFormat boundFormat;
    private GpuBuffer boundVertex;
    private int boundBase,mode;
    private boolean rebind=true,uniformsDirty=true;
    private GpuBuffer vertex,index;
    private VertexFormat.a indexType;
    private static boolean reported,terrain;
    private boolean terrainPass;
    private static int terrainFrames;

    Pass(Transfers encoder,Gles gl,Programs programs,Supplier<String> name,GpuTextureView color,OptionalInt clear,
         GpuTextureView depth,OptionalDouble z){
        this.encoder=encoder;this.gl=gl;this.programs=programs;
        var c=target(color);
        var d=depth==null?null:target(depth);
        int cm=c.mip(color.baseMipLevel()),dm=d==null?0:d.mip(depth.baseMipLevel());
        if(c.getDepthOrLayers()!=1 || d!=null && d.getDepthOrLayers()!=1) throw new UnsupportedOperationException("Layered framebuffer");
        boolean wipe=clear.isPresent(),wipeDepth=d!=null && z.isPresent();
        int with=clear.orElse(0);
        float far=(float)z.orElse(1);
        if(!wipe && c.clearing){wipe=true;with=c.clearColor;}
        if(d!=null && !wipeDepth && d.clearing){wipeDepth=true;far=d.clearDepth;}
        this.color=c;this.depth=d;
        boolean eye=isEye(c);
        if(eye && scene!=null){
            // The world is finished. Its depth must not travel to main memory, and
            // every pixel of the eye picture is about to be replaced.
            if(!scene.isClosed() && !sceneDepth.isClosed()) Gles.discard(scene.target(),sceneDepth.target(),false,true);
            scene=null;
        }
        if(d!=null && cm==0 && dm==0 && isScene(c)){scene=c;sceneDepth=d;}
        // Minecraft lays the outlines of glowing entities over the world even when there are
        // none. Find out before it interrupts the world's own pass.
        waiting=!wipe && d==null && name!=null && isScene(c) && "Blit render target".equals(name.get());
        // Vivecraft copies the finished eye with its screen effects. Usually there are none.
        waiting|=eye && !wipe && d==null && cm==0;
        colorMip=cm;depthMip=dm;
        if(!waiting) begin(wipe,with,wipeDepth,far);
    }
    private final VoxyDevice.Texture color,depth;
    private final int colorMip,depthMip;
    private boolean waiting;
    private static VoxyDevice.Texture scene,sceneDepth;
    private static boolean isEye(VoxyDevice.Texture t){return t.role==1;}
    private static boolean isScene(VoxyDevice.Texture t){return t.role==2;}
    private void begin(boolean wipe,int with,boolean wipeDepth,float far){
        waiting=false;
        if(isEye(color) && colorMip==0) Gles.discard(color.target(),0,true,false);
        fbo=Gles.beginPass(color.target(),depth==null?0:depth.target(),colorMip,depthMip,color.getWidth(colorMip),color.getHeight(colorMip),wipe,with,wipeDepth,far);
        if(fbo==0) throw new IllegalStateException("Incomplete framebuffer");
    }
    private void begin(){if(waiting) begin(false,0,false,1);}
    // Laying a fully transparent picture over another changes nothing.
    private boolean pointless(){
        if(!waiting) return false;
        if(isEye(color)) return finished();
        if(!pipeline.getLocation().toString().equals("minecraft:pipeline/entity_outline_blit")) return false;
        var source=textures.get("InSampler");
        if(source==null) return false;
        var t=target(source.view);
        return t.clearing && t.clearColor>>>24==0;
    }
    // A copy without any effect. The game wipes the picture it drew into before it uses it
    // again, so that one can become the eye's and save the GPU a whole screen of work.
    private static final boolean COPY=Boolean.getBoolean("voxy.copyEyes");
    private boolean finished(){
        if(COPY || !pipeline.getLocation().toString().equals("vivecraft:pipeline/vivecraft_post_processing")) return false;
        var source=textures.get("Sampler0");
        var slice=uniforms.get("PostProcessUbo");
        var effects=slice==null?null:((VoxyDevice.Buffer)slice.buffer()).known();
        if(source==null || effects==null || source.view.baseMipLevel()!=0 || !isScene(target(source.view))) return false;
        // The vignette's radius, then water, portal, and the red, blue and black tint.
        int at=(int)slice.offset();
        if(!(effects.getFloat(at)>=.8f)) return false;
        for(int i:new int[]{12,20,28,32,36}) if(!(effects.getFloat(at+i)<=0)) return false;
        if(!color.trade(target(source.view))) return false;
        if(!traded){traded=true;stage("Eye pictures are handed over without a copy");}
        return true;
    }
    private static boolean traded;
    // Asked for with every change of pipeline, and a name is put together anew each time.
    private static final Map<RenderPipeline,Boolean> TERRAIN=new IdentityHashMap<>();
    private static boolean isTerrain(RenderPipeline p){return TERRAIN.computeIfAbsent(p,q->q.getLocation().toString().endsWith("/solid_terrain"));}
    private VoxyDevice.Texture target(GpuTextureView v){
        if(v.isClosed()) throw new IllegalArgumentException("Invalid pass target");
        return encoder.own(v.texture());
    }
    private void check(){
        gl.check();
        if(fbo==0 && !waiting) throw new IllegalStateException("Closed pass");
    }
    public void close(){
        waiting=false;
        if(fbo==0) return;
        check();
        int error=Gles.endPass(fbo);
        fbo=0;
        if(error!=0) report("GLES pass error "+error+" in "+(pipeline==null?"clear":pipeline.getLocation()));
        if(terrainPass && ++terrainFrames==60) stage("GLES terrain passes 60");
    }
    // A mod's own OpenGL calls can fail inside a pass. That must not end the game.
    // The headset only samples errors, so an old one can surface here.
    private static final boolean TOLERANT=MODS || Boolean.getBoolean("voxy.quest");
    private static int reports;
    private static void report(String error){
        if(!TOLERANT) throw new IllegalStateException(error);
        if(reports++<20) stage(error);
    }
    private static void stage(String value){
        try{ClientEntry.stage(value);}catch(Exception e){throw new IllegalStateException(e);}
    }
    public void pushDebugGroup(Supplier<String> name){check();}
    public void popDebugGroup(){check();}
    private boolean cut;
    public void enableScissor(int x,int y,int w,int h){check();begin();cut=true;Gles.scissor(x,y,w,h);}
    public void disableScissor(){check();begin();cut=false;Gles.scissor(0,0,-1,0);}
    public void setPipeline(RenderPipeline p){
        check();
        pipeline=p;
        if(!terrainPass && terrainFrames<60) terrainPass=isTerrain(p);
    }
    public void bindTexture(String name,GpuTextureView v,fzf sampler){
        check();
        Binding previous=textures.get(name);
        if(previous!=null && previous.view==v && previous.sampler==sampler) return;
        rebind=true;
        if(v==null) textures.remove(name);
        else textures.put(name,new Binding(v,(VoxyDevice.Sampler)sampler));
    }
    public void setUniform(String name,GpuBuffer data){setUniform(name,data.slice());}
    public void setUniform(String name,GpuBufferSlice data){
        check();
        var previous=uniforms.put(name,data);
        if(previous!=null && previous.buffer()==data.buffer() && previous.offset()==data.offset()
                && previous.length()==data.length()) return;
        if(batch==null) uniformsDirty=true;
        else{
            if(!name.equals(batchName)){
                batchBlock=batch.location(name,true);
                batchName=name;
            }
            int block=batchBlock;
            if(block>=0){
                if(data.offset()>Integer.MAX_VALUE || data.length()>Integer.MAX_VALUE){
                    flushCommands();
                    Gles.uniform(block,encoder.buffer(data).id(),data.offset(),data.length());
                }else emit(-1,encoder.buffer(data).id(),block,(int)data.offset(),(int)data.length(),0);
            }
        }
    }
    public void setVertexBuffer(int slot,GpuBuffer b){
        check();
        if(slot!=0) throw new UnsupportedOperationException("Multiple vertex streams");
        vertex=b;
    }
    public void setIndexBuffer(GpuBuffer b,VertexFormat.a type){check();index=b;indexType=type;}
    private static int factor(Enum<?> e){
        return switch(e.name()){
            case "ZERO" -> 0;
            case "ONE" -> 1;
            case "SRC_COLOR" -> 768;
            case "ONE_MINUS_SRC_COLOR" -> 769;
            case "SRC_ALPHA" -> 770;
            case "ONE_MINUS_SRC_ALPHA" -> 771;
            case "DST_ALPHA" -> 772;
            case "ONE_MINUS_DST_ALPHA" -> 773;
            case "DST_COLOR" -> 774;
            case "ONE_MINUS_DST_COLOR" -> 775;
            case "SRC_ALPHA_SATURATE" -> 776;
            default -> throw new UnsupportedOperationException(e.name());
        };
    }
    /** Returns false when this device cannot run the pipeline's shader. */
    private boolean prepare(int base){
        check();
        begin();
        // Upload first. Binding a buffer and then changing it can leave the
        // driver drawing from the old contents.
        encoder.flushUploads();
        return prepare(base,programs.compile(pipeline,null));
    }
    private boolean prepare(int base,Programs.Program program){
        int id=program.id;
        if(id==0) return false;
        if(pipeline!=applied){
            configure(id);
            applied=pipeline;
            uniformsDirty=rebind=true;
        }
        bindResources(program);
        vertices(base);
        return true;
    }
    private void configure(int id){
        mode=primitive(pipeline);
        configure(id,pipeline);
    }
    static void configure(int id,RenderPipeline pipeline){
        var blend=pipeline.getBlendFunction().orElse(null);
        int depth=switch(pipeline.getDepthTestFunction()){
            case NO_DEPTH_TEST -> 0;
            case LESS_DEPTH_TEST -> 513;
            case EQUAL_DEPTH_TEST -> 514;
            case LEQUAL_DEPTH_TEST -> 515;
            case GREATER_DEPTH_TEST -> 516;
        };
        Gles.pipeline(id,pipeline.isCull(),pipeline.isWriteColor(),pipeline.isWriteAlpha(),pipeline.isWriteDepth(),
            depth,blend==null?-1:factor(blend.sourceColor()),blend==null?0:factor(blend.destColor()),
            blend==null?0:factor(blend.sourceAlpha()),blend==null?0:factor(blend.destAlpha()));
    }
    // The clouds' faces, three bytes each. See Gles.faces.
    private static VoxyDevice.Buffer cloudList;
    private static int cloudChanges,cloudBytes,facesUsed;
    private void bindResources(Programs.Program program){
        if(uniformsDirty) for(var u:uniforms.entrySet()){
            var s=u.getValue();
            int block=program.location(u.getKey(),true);
            if(block>=0) Gles.uniform(block,encoder.buffer(s).id(),s.offset(),s.length());
            else if(u.getKey().equals("CloudFaces") || program.listed(u.getKey())) rebind=true;
        }
        uniformsDirty=false;
        if(!rebind) return;
        rebind=false;
        int packed=0;
        if(program.packedVr){
            packed=programs.packLayers(target(textures.get("VrOccludedSampler").view),
                target(textures.get("VrUnoccludedSampler").view),target(textures.get("VrHandsSampler").view));
        }
        int slot=0;
        for(String name:pipeline.getSamplers()){
            int location=program.location(name,false);
            if(location<0) continue;
            var binding=textures.get(name);
            if(binding==null) throw new IllegalStateException("Missing sampler "+name);
            if(packed!=0 && name.equals("VrOccludedSampler")){
                Gles.bind(program.assign(location,slot),slot++,0x8c1a,packed,binding.sampler.id);
                continue;
            }
            var texture=target(binding.view);
            int kind=(texture.usage()&GpuTexture.USAGE_CUBEMAP_COMPATIBLE)!=0
                ?0x8513:texture.getDepthOrLayers()>1?0x8c1a:0x0de1;
            Gles.bind(program.assign(location,slot),slot++,kind,texture.id(),binding.sampler==null?-1:binding.sampler.id);
            if(binding.sampler==null) texture.modes(kind);
        }
        var faces=uniforms.get("CloudFaces");
        int location=faces==null?-1:program.location("CloudFaces",false);
        if(location>=0){
            var list=encoder.buffer(faces);
            // Only what the draw reads. A new list comes in another buffer.
            boolean same=cloudList==list && cloudChanges==list.changes && cloudBytes>=facesUsed;
            if(!same){cloudList=list;cloudChanges=list.changes;cloudBytes=facesUsed;encoder.flushUploads();}
            Gles.bind(program.assign(location,slot),slot++,0x0de1,Gles.faces(same?0:list.id(),same?0:(int)Math.min(facesUsed,list.size())),0);
        }
        for(int i=0;i<program.lists.length;i++){
            int at=program.location(program.lists[i],false);
            if(at<0) continue;
            // One that is missing reads as zeros.
            var data=uniforms.get(program.lists[i]);
            Gles.bind(program.assign(at,slot),slot++,0x8c2a,Gles.list(data==null?0:encoder.buffer(data).id(),program.listFormats[i]),0);
        }
    }
    // All callers have checked the owning thread. Whole vertex/index
    // buffers need no temporary GpuBufferSlice for each chunk.
    private static int whole(GpuBuffer buffer){
        var b=(VoxyDevice.Buffer)buffer;
        if(b.isClosed() || b.mapped || b.size()<=0)
            throw new IllegalStateException("Invalid draw buffer");
        return b.id();
    }
    private static int indices(GpuBuffer buffer){
        var b=(VoxyDevice.Buffer)buffer;
        if(b.isClosed() || b.mapped || b.size()<=0) throw new IllegalStateException("Invalid draw buffer");
        return b.indices();
    }
    private void vertices(int base){
        var format=pipeline.getVertexFormat();
        if(format==boundFormat && vertex==boundVertex && base==boundBase) return;
        boundFormat=format;
        boundVertex=vertex;
        boundBase=base;
        int stride=format.getVertexSize();
        int buffer=stride==0?0:whole(vertex);
        Gles.vertexStream(buffer,stride,(long)base*stride,
            encoder.layouts.computeIfAbsent(format,Pass::layout));
    }
    private static int[] layout(VertexFormat format){
        int[] packed=new int[format.getElements().size()*4];
        int i=0;
        for(var element:format.getElements()){
            int type=switch(element.type().name()){
                case "FLOAT" -> 5126;
                case "UBYTE" -> 5121;
                case "BYTE" -> 5120;
                case "SHORT" -> 5122;
                case "USHORT" -> 5123;
                case "INT" -> 5124;
                case "UINT" -> 5125;
                default -> throw new UnsupportedOperationException(element.toString());
            };
            boolean norm=element.usage().name().equals("COLOR") || element.usage().name().equals("NORMAL");
            packed[i++]=element.count();
            packed[i++]=type;
            packed[i++]=norm?1:0;
            packed[i++]=format.getOffset(element);
        }
        return packed;
    }
    private static int primitive(RenderPipeline pipeline){
        return switch(pipeline.getVertexFormatMode().name()){
            case "TRIANGLES","QUADS","LINES" -> 4;
            case "TRIANGLE_STRIP","LINE_STRIP" -> 5;
            case "TRIANGLE_FAN" -> 6;
            case "DEBUG_LINES" -> 1;
            case "DEBUG_LINE_STRIP" -> 3;
            default -> throw new UnsupportedOperationException(pipeline.getVertexFormatMode().name());
        };
    }
    private void submit(int buffer,int bytes,int first,int count,int instances){
        encoder.flushUploads();
        if(batch!=null && buffer!=0){
            emit(mode,buffer,bytes,first,count,instances);
            return;
        }
        flushCommands();
        Gles.draw(mode,buffer,bytes,first,count,instances);
        if(!terrain && terrainPass && count>0 && instances>0){
            stage("GLES terrain attributes "+pipeline.getVertexFormat().getElementAttributeNames());
            for(var entry:uniforms.entrySet()){
                var slice=entry.getValue();
                stage("GLES uniform "+entry.getKey()+" length "+slice.length()+" offset "+slice.offset());
            }
            for(var entry:textures.entrySet()){
                var tex=entry.getValue().view.texture();
                stage("GLES sampler "+entry.getKey()+" "+tex.getWidth(0)+"x"+tex.getHeight(0));
            }
            try{ClientEntry.stage("GLES terrain draw "+count);}
            catch(Exception e){throw new IllegalStateException(e);}
            terrain=true;
        }
        if(!reported && count>0 && instances>0){
            try{ClientEntry.stage("GLES draw "+pipeline.getLocation()+" count "+count);}
            catch(Exception e){throw new IllegalStateException(e);}
            reported=true;
        }
    }
    public void draw(int first,int count){
        if(pointless() || !prepare(0)) return;
        note(0,first,count,1,false);
        submit(0,0,first,count,1);
    }
    /** Remember a draw for the second eye. See Echo. */
    private void note(int base,int first,int count,int instances,boolean indexed){
        int part=Echo.part;
        if(part<0 || Echo.broken) return;
        if(color!=scene || depth!=sceneDepth || cut || batch!=null || projection()==null
                || vertex instanceof VoxyDevice.Buffer v && v.section>=0 || indexed && ((VoxyDevice.Buffer)index).section>=0){
            Echo.broken=true;
            return;
        }
        var list=encoder.notes(part);
        var n=new Transfers.Note();
        n.pipeline=pipeline;n.uniforms=new HashMap<>(uniforms);n.textures=new HashMap<>(textures);
        if(pipeline.getVertexFormat().getVertexSize()!=0){
            n.vertices=(VoxyDevice.Buffer)vertex;n.vertex=whole(vertex);n.ownVertex=n.vertices.keep();
        }
        if(indexed){
            n.indices=(VoxyDevice.Buffer)index;n.index=whole(index);n.ownIndex=n.indices.keep();n.bytes=indexType.c;
        }
        n.base=base;n.first=first;n.count=count;n.instances=instances;
        list.add(n);
    }
    private ByteBuffer projection(){
        var slice=uniforms.get("Projection");
        return slice==null?null:((VoxyDevice.Buffer)slice.buffer()).known();
    }
    @Override public void replay(int part,float[] move){
        check();
        var list=encoder.notes(part);
        if(list.isEmpty()) return;
        begin();
        com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(this);
        var own=projection();
        if(own==null) return;
        var projection=encoder.projection(own,(int)uniforms.get("Projection").offset(),move);
        encoder.flushUploads();
        next:for(var n:list){
            // Closed or written again since then, the notes still own what these had.
            for(var slice:n.uniforms.values()) if(slice.buffer().isClosed()) continue next;
            for(var b:n.textures.values()) if(b.view.isClosed()) continue next;
            pipeline=n.pipeline;
            var program=programs.compile(pipeline,null);
            if(program.id==0) continue;
            uniforms.clear();uniforms.putAll(n.uniforms);
            if(uniforms.containsKey("Projection")) uniforms.put("Projection",projection);
            textures.clear();textures.putAll(n.textures);
            uniformsDirty=rebind=true;
            if(pipeline!=applied){configure(program.id);applied=pipeline;}
            bindResources(program);
            var format=pipeline.getVertexFormat();
            int stride=format.getVertexSize();
            Gles.vertexStream(n.vertex,stride,(long)n.base*stride,encoder.layouts.computeIfAbsent(format,Pass::layout));
            Gles.draw(mode,n.index,n.bytes,n.first,n.count,n.instances);
        }
        boundFormat=null;boundVertex=null;applied=null;
    }
    public void drawIndexed(int base,int first,int count,int instances){
        if(first<0 || count<0 || ((long)first+count)*indexType.c>index.size())
            throw new IllegalArgumentException("Index buffer range");
        if(waiting && batch==null && isEye(color) && finished()) return;
        facesUsed=(first+count)/2; // Six indices for each.
        if(MODS && (index.isClosed() || vertex!=null && vertex.isClosed())){
            // One that let the shared indices grow in the middle of a frame. The next frame has the new ones.
            report("A draw of "+pipeline.getLocation()+" had lost its buffer");
            return;
        }
        if(batch==null){if(!prepare(base)) return;}
        else if(vertex!=batchVertex){
            // drawMultipleIndexed always uses base zero and one pipeline.
            // Reuse its layout and preserve draw order across VBO changes.
            if(boundFormat.getVertexSize()!=0)
                emit(-2,whole(vertex),0,0,0,0);
            boundVertex=batchVertex=vertex;
        }
        note(base,first,count,instances,true);
        submit(whole(index),indexType.c,first,count,instances);
    }
    private static int[] draws=new int[9*1024];
    private GpuBufferSlice captured;
    private String capturedName;
    /** Draw a whole terrain layer at once. False draws nothing and uses the general path. */
    private <T> boolean sections(Collection<RenderPass.a<T>> list,GpuBuffer shared,VertexFormat.a type,T context){
        var program=programs.compile(pipeline,null).sections;
        if(program==null || program.id==0 || list.isEmpty() || pipeline.getVertexFormat().getVertexSize()!=32) return false;
        if(list instanceof SectionDraws<?> s) return layer(s,program,shared,type,context);
        if(draws.length<list.size()*9) draws=new int[Math.max(list.size()*9,draws.length*2)];
        int[] out=draws;
        int n=0;
        boolean ordered=false;
        GpuBufferSlice first=null;
        String name=null;
        GpuBuffer lastIndex=null;
        int lastId=0;
        // The transforms sit together in one streamed buffer. Read them from its CPU copy.
        for(var d:list){
            if(d.a()!=0 || d.g()==null || !(d.b() instanceof VoxyDevice.Buffer b) || b.section<0) return false;
            captured=null;
            d.g().accept(context,(key,slice)->{captured=slice;capturedName=key;});
            if(captured==null) return false;
            var values=((VoxyDevice.Buffer)captured.buffer()).streamed();
            if(values==null) return false;
            if(first==null){first=captured;name=capturedName;}
            var ib=d.c()==null?shared:d.c();
            var it=d.d()==null?type:d.d();
            if(((long)d.e()+d.f())*it.c>ib.size() || d.e()<0 || d.f()<0) throw new IllegalArgumentException("Index buffer range");
            if(ib!=lastIndex){
                if(lastIndex!=null) ordered=true;
                lastIndex=ib;
                lastId=indices(ib);
            }
            if(d.c()!=null) ordered=true;
            int at=(int)captured.offset();
            out[n]=b.section;out[n+1]=lastId;out[n+2]=it.c;out[n+3]=d.e();out[n+4]=d.f();
            out[n+5]=values.getInt(at+80);out[n+6]=values.getInt(at+84);out[n+7]=values.getInt(at+88);
            out[n+8]=program.sectionOffset?0:values.getInt(at+64);
            n+=9;
        }
        inWorld=!program.sectionOffset;
        uniforms.put(name,first); // What all sections share: the camera and the atlas size.
        return submit(program,out,n,ordered,0);
    }
    // The same from plain arrays, which hold the whole layer already.
    private boolean layer(SectionDraws<?> s,Programs.Program program,GpuBuffer shared,VertexFormat.a type,Object context){
        int count=s.length;
        if(!(context instanceof GpuBufferSlice[] common) || common.length==0) return false;
        String name=program.sectionOffset?"DynamicTransforms":"ChunkSection";
        inWorld=true;
        int sharedId=shared==null?0:whole(shared); // None when all sections in view bring their own.
        if(s.packedSize>0 && s.packedSize==count*9 && s.packedChanges==SectionDraws.changes && s.packedIndex==sharedId && s.packedReversed==s.reversed){
            uniforms.put(name,common[0]);
            return submit(program,s.packed,s.packedSize,s.ordered,s.packedId);
        }
        if(s.packed==null || s.packed.length<count*9) s.packed=new int[Math.max(count*9,2304)*5/4];
        int[] out=s.packed;
        s.packedSize=0;
        int n=0;
        boolean ordered=false;
        for(int i=0;i<count;i++){
            int from=s.reversed?count-1-i:i;
            if(!(s.vertices[from] instanceof VoxyDevice.Buffer b) || b.section<0) return false;
            var own=(GpuBuffer)s.indices[from];
            var it=own==null?type:(VertexFormat.a)s.types[from];
            if((long)s.counts[from]*it.c>(own==null?shared:own).size()) throw new IllegalArgumentException("Index buffer range");
            int id;
            if(own!=null){ordered=true;id=indices(own);}
            else id=sharedId;
            out[n]=b.section;out[n+1]=id;out[n+2]=it.c;out[n+3]=0;out[n+4]=s.counts[from];
            System.arraycopy(s.values,from*4,out,n+5,4);
            n+=9;
        }
        s.packed(n);s.packedChanges=SectionDraws.changes;s.packedIndex=sharedId;s.packedReversed=s.reversed;s.ordered=ordered;
        uniforms.put(name,common[0]);
        return submit(program,out,n,ordered,s.packedId);
    }
    // The shader puts the eye at zero, moved by the model view matrix. View bobbing and the
    // headset's own offsets are smaller than the block of margin.
    private static final boolean ALL_SIDES=Boolean.getBoolean("voxy.allSides");
    private double eyeX,eyeY,eyeZ;
    private float eyeMargin;
    private static final boolean ALL_VIEW=Boolean.getBoolean("voxy.allView");
    private static final float[] VIEW=new float[16];
    private float[] seen;
    private void findEye(boolean relative){
        eyeMargin=-1;
        seen=null;
        if(ALL_SIDES) return;
        var section=uniforms.get(uniforms.containsKey("ChunkSection")?"ChunkSection":"DynamicTransforms");
        var matrix=section==null?null:((VoxyDevice.Buffer)section.buffer()).known();
        if(matrix==null) return;
        int at=(int)section.offset();
        if(!relative){
            if(!uniforms.containsKey("ChunkSection")){
                int c=at+96; // The camera in the texture matrix, see older/SectionValues.java.
                eyeX=matrix.getFloat(c)*4096.+matrix.getFloat(c+16)+matrix.getFloat(c+32);
                eyeY=matrix.getFloat(c+4)*4096.+matrix.getFloat(c+20)+matrix.getFloat(c+36);
                eyeZ=matrix.getFloat(c+8)*4096.+matrix.getFloat(c+24)+matrix.getFloat(c+40);
            }else{
            var globals=uniforms.get("Globals");
            var camera=globals==null?null:((VoxyDevice.Buffer)globals.buffer()).known();
            if(camera==null) return;
            int c=(int)globals.offset();
            eyeX=camera.getInt(c)-(double)camera.getFloat(c+16);
            eyeY=camera.getInt(c+4)-(double)camera.getFloat(c+20);
            eyeZ=camera.getInt(c+8)-(double)camera.getFloat(c+24);
            }
        }
        float moved=Math.abs(matrix.getFloat(at+48))+Math.abs(matrix.getFloat(at+52))+Math.abs(matrix.getFloat(at+56));
        // Something other than looking around, such as a map drawn from above.
        if(moved>=16) return;
        eyeMargin=1+moved;
        var slice=uniforms.get("Projection");
        var projection=slice==null?null:((VoxyDevice.Buffer)slice.buffer()).known();
        if(projection==null || ALL_VIEW) return;
        seen=VIEW;
        int p=(int)slice.offset();
        for(int c=0;c<4;c++) for(int r=0;r<4;r++){
            float sum=0;
            for(int k=0;k<4;k++) sum+=projection.getFloat(p+(k*4+r)*4)*matrix.getFloat(at+(c*4+k)*4);
            VIEW[c*4+r]=sum;
        }
    }
    private boolean inWorld; // The list holds places in the world, not distances.
    private boolean draw(Programs.Program program,boolean relative,int[] out,int n,boolean ordered,int id,int part){
        uniformsDirty=rebind=true;
        configure(program.id);
        bindResources(program);
        Gles.vertexStream(0,32,0,encoder.layouts.computeIfAbsent(pipeline.getVertexFormat(),Pass::layout));
        return Gles.drawSections(out,n,id,mode,32,program.location("VoxySections",true),ordered,eyeX,eyeY,eyeZ,eyeMargin,relative,part,leafDistance(),seen);
    }
    private static final boolean PARTS=!Boolean.getBoolean("voxy.oneShader");
    // Leaves lose their holes where one dot of their texture is smaller than a pixel. A
    // sharper screen or a spyglass moves that further away by itself.
    private static final float LEAF_PIXELS=Float.parseFloat(System.getProperty("voxy.leafPixels","11"));
    private static final int DETAIL=Boolean.getBoolean("voxy.allDetail")?-1:1; // Below zero draws far chunks in full.
    private float leafDistance(){
        var slice=uniforms.get("Projection");
        var matrix=slice==null?null:((VoxyDevice.Buffer)slice.buffer()).known();
        if(matrix==null || LEAF_PIXELS<=0) return 0;
        float zoom=Math.abs(matrix.getFloat((int)slice.offset()+20));
        return zoom>.1f && zoom<100?zoom*color.getHeight(colorMip)/2/LEAF_PIXELS*DETAIL:0;
    }
    private boolean submit(Programs.Program program,int[] out,int n,boolean ordered,int id){
        if(program.location("VoxySections",true)<0) return false;
        encoder.flushUploads();
        boolean relative=!inWorld;
        findEye(relative);
        boolean drawn;
        // What has no holes goes first and hides what is behind it.
        if(program.solid!=null && !ordered && PARTS)
            drawn=draw(program.solid,relative,out,n,false,id,0) && draw(program,relative,out,n,false,id,1);
        else drawn=draw(program,relative,out,n,ordered,id,-1);
        applied=null;boundFormat=null;boundVertex=null;
        uniformsDirty=rebind=true;
        if(!drawn) throw new IllegalStateException("Terrain batch failed");
        if(!terrain) stage("GLES terrain draw "+n/9+" sections");
        terrain=true;
        return true;
    }
    public <T> void drawMultipleIndexed(Collection<RenderPass.a<T>> list,GpuBuffer shared,VertexFormat.a type,
                                       Collection<String> dynamic,T context){
        check();
        begin();
        if(Echo.part>=0) Echo.broken=true;
        // External setup before a multi-draw may have changed GL state.
        applied=null;
        boundFormat=null;
        if(programs.compile(pipeline,null).id==0) return;
        if(sections(list,shared,type,context)) return;
        boolean raw=MODS && !pipeline.getLocation().toString().endsWith("_terrain");
        try{
            for(var d:list){
                if(d.a()!=0) throw new UnsupportedOperationException("Multiple vertex streams");
                vertex=d.b();
                index=d.c()==null?shared:d.c();
                indexType=d.d()==null?type:d.d();
                if(d.g()!=null){
                    if(raw){
                        // The callback may bind a texture itself. Draw what came before
                        // and bind this pass's own textures first, as desktop does.
                        flushCommands();
                        if(batch==null && prepare(0)){
                            batch=programs.compile(pipeline,null);
                            batchVertex=vertex;
                        }
                    }
                    d.g().accept(context,this::setUniform);
                }
                drawIndexed(0,d.e(),d.f(),1);
                if(batch==null){
                    batch=programs.compile(pipeline,null);
                    batchVertex=vertex;
                }
            }
            flushCommands();
        }finally{used=0;batch=null;batchVertex=null;batchName=null;}
    }
}
