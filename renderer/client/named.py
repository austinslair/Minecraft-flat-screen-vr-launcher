"""Build the profile of Minecraft 26 and later, whose jar comes with readable names.
The sources call Minecraft by the numbers Fabric gives 1.21.11, or by the letters it came with.
Both are translated here, with the public lists for that version. Only generated files in the
build directory are changed. No game code is shipped.
"""
import hashlib,json,os,re,shutil,subprocess,sys
from pathlib import Path
from urllib.request import urlopen

version,abi=sys.argv[1:3]
src=Path(__file__).parent
dst=Path('build')/('gles-'+version)
gen=dst/'source'
gen.mkdir(parents=True,exist_ok=True)
tools=Path(os.environ.get('VOXY_JDK25','/usr/lib/jvm/java-25-openjdk-amd64'))/'bin'
patched=set()
# Minecraft 26.2 has another graphics interface. What it needs is in patches of the generated
# sources, one for each file. Each newer one is made from the result: many classes moved, and it
# has patches of its own.
steps=['26.2','26.3','26.4.1']
steps=steps[:steps.index(version)+1] if version in steps else []
def patch(file):
    if file in patched: return
    patched.add(file)
    for step in steps:
        if (src/'named'/step/'moved.txt').is_file():
            text=file.read_text()
            for line in (src/'named'/step/'moved.txt').read_text().split():
                old,new=line.split('=')
                for a,b in ((old,new),(old.replace('/','.'),new.replace('/','.'))): text=re.sub(re.escape(a)+r'(?![A-Za-z0-9_])',b,text)
            file.write_text(text)
        fix=src/'named'/step/(file.stem+'.patch')
        if fix.is_file(): subprocess.run(['patch','-s','--no-backup-if-mismatch',str(file),str(fix)],check=True)
def run(*args,**more):
    for a in args:
        if str(a).endswith('.java') and Path(str(a)).parent==gen: patch(Path(str(a)))
    subprocess.run([str(a) for a in args],check=True,**more)

class Names:
    """Readable names for the numbered ones."""
    def __init__(self,official,tiny,moved,renamed):
        """official is Mojang's own list for 1.21.11, tiny is Fabric's."""
        plain={'void':'V','boolean':'Z','byte':'B','char':'C','short':'S','int':'I','long':'J','float':'F','double':'D'}
        lines=[l for l in official.splitlines() if l[:1]!='#']
        letters={}
        for l in lines:
            if l[:1]!=' ':
                name,short=l[:-1].split(' -> ')
                letters[name]=short.replace('.','/')
        readable={short:name for name,short in letters.items()}
        def type_(t):
            deep=0
            while t.endswith('[]'): t=t[:-2];deep+=1
            return '['*deep+(plain.get(t) or 'L'+letters.get(t,t.replace('.','/'))+';')
        members={}
        for l in lines:
            if l[:1]!=' ':
                owner=letters[l[:-1].split(' -> ')[0]]
                continue
            left,short=l.strip().split(' -> ')
            result,name=left.split(':')[-1].split(' ',1)
            if '(' in name:
                name,args=name[:-1].split('(')
                members[owner,short,'('+''.join(type_(a) for a in args.split(',') if a)+')'+type_(result)]=name
            else: members[owner,short,type_(result)]=name
        self.classes,self.members={},{}
        for raw in tiny.splitlines():
            part=raw.lstrip('\t').split('\t')
            if part[0]=='c' and len(part)>2:
                owner=part[1]
                if owner in readable: self.classes[part[2]]=moved.get(readable[owner],readable[owner])
            elif part[0] in ('m','f') and len(part)>3 and (owner,part[2],part[1]) in members:
                self.members.setdefault(part[3],members[owner,part[2],part[1]])
        self.inner={number.split('$')[-1]:name.split('$')[-1] for number,name in self.classes.items() if number.startswith('com/')}
        self.members.update(renamed)
    def of(self,number):
        return self.classes.get('net/minecraft/'+number,'net.minecraft.'+number)
    def translate(self,text):
        # Fabric also numbers what is inside of classes that already had a name.
        text=re.sub(r'\b(RenderPass|VertexFormat|CommandEncoder|RenderSystem|NativeImage)([.$])(class_\d+)',lambda m:m[1]+m[2]+self.inner[m[3]],text)
        text=re.sub(r'net/minecraft/(class_\d+(?:\$class_\d+)*)',lambda m:self.of(m[1]).replace('.','/'),text)
        text=re.sub(r'net\.minecraft\.(class_\d+(?:\$class_\d+)+)',lambda m:self.of(m[1]),text)
        text=re.sub(r'(?<![\w$/])(?:net\.minecraft\.)?(class_\d+(?:\.class_\d+)*)\b',lambda m:self.of(m[1].replace('.','$')).replace('$','.'),text)
        text=re.sub(r'\b(?:method|field|comp)_\d+\b',lambda m:self.members.get(m[0],m[0]),text)
        # Java does not bring its own ASM any more. Fabric has one.
        return text.replace('jdk.internal.org.objectweb.asm','org.objectweb.asm')

def listed(url,sha1):
    with urlopen(url,timeout=90) as response: data=response.read()
    if hashlib.sha1(data).hexdigest()!=sha1: raise ValueError('Unexpected names for 1.21.11')
    return data
MOVED={
    'net.minecraft.client.renderer.block.model.BlockStateModel':'net.minecraft.client.renderer.block.dispatch.BlockStateModel',
    'net.minecraft.client.resources.model.BlockModelRotation':'net.minecraft.client.renderer.block.dispatch.BlockModelRotation',
    'net.minecraft.client.renderer.state.LevelRenderState':'net.minecraft.client.renderer.state.level.LevelRenderState',
    'net.minecraft.client.renderer.state.ParticlesRenderState':'net.minecraft.client.renderer.state.level.ParticlesRenderState',
}
RENAMED={'method_22761':'uploadGlobalGeomBuffersToGPU'}
run(sys.executable,'renderer/runtime/prepare.py',dst,abi,'client',version)
run(sys.executable,src/'vivecraft/resolve.py',dst,version)
vr=dst/'vivecraft'
# Without a release of its own yet, a version only compiles with the one before and has no VR.
flying='\nvivecraft.jar ' in (dst/'assets/fabric.txt').read_text()
names=Names((vr/'names.map').read_text(),(vr/'map.tiny').read_text(),MOVED,RENAMED)
def source(name,*changes,where=gen):
    text=(src/name).read_text()
    for old,new in changes:
        if text.count(old)!=1: raise ValueError(f'{name} has changed near {old!r}')
        text=text.replace(old,new)
    where.mkdir(exist_ok=True)
    out=where/Path(name).name
    out.write_text(names.translate(text))
    return out

classes=dst/'classes'
cp=f'{dst}/client.jar:{dst}/libraries/*:{vr}/loader/*'
run(tools/'javac','-proc:none','-cp',cp,'-d',classes,
    *(source(n+'.java') for n in ('ClientEntry','Preload','FilePicker','FileDialog','Warmup','Workers','GlBridge','SectionDraws')),
    source('Echo.java',('PARTS=2','PARTS=3')), # Solid and see-through particles are drawn at different times.
    source('Gles.java',('return (GpuDevice)Class.forName(','return new GpuDevice((com.mojang.blaze3d.systems.GpuDeviceBackend)Class.forName('),
        ('.newInstance(shaders);\n','.newInstance(shaders));\n')),
    source('ModHooks.java',*((f'"class_{n}".getBytes',f'"net/minecraft/class_{n}".getBytes') for n in (10868,10865,12134,10859,11391))),
    src/'named/NewerLwjgl.java',
    *(sorted(f for f in (src/'named/26.3').rglob('*.java') if not f.name.startswith('Quest')) if '26.3' in steps else ()),
    # The device is made by the backend that belongs to the window.
    source('ClientPlatform.java',('        if("org/lwjgl/glfw/GLFW".equals(name)) return polled(bytes);','''        if("org/lwjgl/glfw/GLFW".equals(name)) return polled(NewerLwjgl.add(name,bytes));
        if(NewerLwjgl.changes(name)) return NewerLwjgl.add(name,bytes);
        if("com/mojang/blaze3d/platform/GLX".equals(name)){ // It asks for X11. ClientEntry has chosen already.
            var reader=new ClassReader(bytes);
            var writer=new ClassWriter(reader,0);
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                    return new MethodVisitor(Opcodes.ASM9,super.visitMethod(flags,method,desc,sig,errors)){
                        @Override public void visitMethodInsn(int op,String owner,String call,String args,boolean iface){
                            if(owner.equals("org/lwjgl/glfw/GLFW") && call.equals("glfwInitHint")) super.visitInsn(Opcodes.POP2);
                            else super.visitMethodInsn(op,owner,call,args,iface);
                        }
                    };
                }
            },0);
            return writer.toByteArray();
        }'''),
        ('RENDER="com/mojang/blaze3d/systems/RenderSystem"','RENDER="com/mojang/blaze3d/opengl/GlBackend"'),
        # The newer GLFW also has a call for text that is still being typed.
        ('''                    if(!method.equals("initRenderer") ||''','''                    if(method.equals("createDevice")){
                        redirects++;
                        target.visitCode();
                        target.visitVarInsn(Opcodes.LLOAD,1);
                        target.visitInsn(Opcodes.ICONST_0);
                        target.visitInsn(Opcodes.ICONST_0);
                        target.visitVarInsn(Opcodes.ALOAD,3);
                        target.visitInsn(Opcodes.ICONST_0);
                        target.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/runtime/Gles","device",DEVICE,false);
                        target.visitInsn(Opcodes.ARETURN);
                        target.visitMaxs(6,5);
                        target.visitEnd();
                        return null;
                    }
                    if(!method.equals("initRenderer") ||''')),
    source('VivecraftHooks.java',('SECTIONS="method_72157",SECTIONS_ARGS="(Lorg/joml/Matrix4fc;DDD)L','SECTIONS="prepareChunkRenders",SECTIONS_ARGS="(Lorg/joml/Matrix4fc;)L'),
        ('        boolean toggle=name','''        if(name.equals("com/mojang/blaze3d/vertex/UberGpuBuffer")) // See named/QuestHeap.java.
            try(var own=VivecraftHooks.class.getResourceAsStream("/UberGpuBuffer.bin")){return own.readAllBytes();}
            catch(java.io.IOException e){throw new IllegalStateException(e);}
        boolean toggle=name'''),
        ('''                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,name,"field_45616"''','''                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,name,"sectionRenderDispatcher","Lnet/minecraft/class_846;");
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,name,"field_45616"'''),
        ('                            for(int i=2;i<8;i+=2) super.visitVarInsn(Opcodes.DLOAD,i);\n',''),
        ('"(Ljava/util/List;Lorg/joml/Matrix4fc;DDD)L','"(Lnet/minecraft/class_846;Ljava/util/List;Lorg/joml/Matrix4fc;)L'),
        # See named/echo.txt for what these call.
        ('''                        if(call.equals("method_73002") && owner.equals("net/minecraft/class_11684"))
                            found[method.equals("method_62214")?1:method.equals("method_62213")?2:0]++;
                        if(method.equals("method_22710") && call.equals("method_74283") && owner.equals("net/minecraft/class_702")) found[3]++;
                        if(method.equals("method_22710") && call.equals("method_32133")) found[4]++;
''','''                        if(method.startsWith("lambda$addMainPass$")){
                            if(call.equals("submitBlockEntities")) found[1]++;
                            if(call.equals("submit") && owner.equals(SPARKS)) found[2]++;
                            if(call.equals("renderTranslucentParticles")) found[3]++;
                        }
                        if((method.equals("update") || method.equals("extractLevel")) && call.equals("getCullFrustum")) found[4]++;
'''),
        ('found[3]==1 && found[4]==1','found[3]==1 && found[4]==2'),
        ('    private static boolean has(','    private static final String SPARKS="net/minecraft/client/renderer/state/level/ParticlesRenderState",FEATURES="Lnet/minecraft/class_11684;";\n    private static boolean has('),
        ('''                        if(echo && method.equals("method_22710") && owner.equals("net/minecraft/class_702") && call.equals("method_74283")){''',
        '''                        if(echo && method.startsWith("lambda$addMainPass$")){
                            if(call.equals("submitBlockEntities")){
                                super.visitMethodInsn(op,owner,call,args,iface);
                                super.visitVarInsn(Opcodes.ALOAD,0);
                                super.visitFieldInsn(Opcodes.GETFIELD,name,"featureRenderDispatcher",FEATURES);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"mobs","("+FEATURES+")V",false);
                                return;
                            }
                            if(call.equals("submit") && owner.equals(SPARKS)){
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"sparks","(L"+SPARKS+";"+args.substring(1),false);
                                return;
                            }
                            if(call.equals("renderTranslucentParticles")){
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,"glass","("+FEATURES+")V",false);
                                return;
                            }
                        }
                        if(echo && call.equals("getCullFrustum") && (method.equals("update") || method.equals("extractLevel"))){
                            super.visitMethodInsn(op,owner,call,args,iface);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,ECHO,method.equals("update")?"begin":"same","(Lnet/minecraft/class_4604;)Lnet/minecraft/class_4604;",false);
                            return;
                        }
                        if(client && owner.equals("net/minecraft/class_3568") && call.equals("method_15516") && args.equals("()I")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,LOOP,"light","(Lnet/minecraft/class_3568;)I",false);
                            return;
                        }
                        if(echo && method.equals("extractLevel") && owner.equals("net/minecraft/class_702") && call.equals("method_74283")){'''),
        ('''                        if(section && method.equals("method_72050") && desc.startsWith("(Ljava/util/Map;")){
                            super.visitVarInsn(Opcodes.ALOAD,1);''','''                        if(section && method.equals("addSectionBuffersToUberBuffer")){
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitVarInsn(Opcodes.ALOAD,3);'''),
        ('"prepare","(Ljava/util/Map;)V"','"prepare","(Lnet/minecraft/class_846$class_851;Lnet/minecraft/class_11515;Ljava/nio/ByteBuffer;)V"')))
# The letters, in the few places that have them, and what the newer interface asks for.
def device(name,*changes):
    text=(src/(name+'.java')).read_text()
    for old,new in [('fyy','com.mojang.blaze3d.shaders.ShaderSource'),('VertexFormat.a ','VertexFormat.IndexType '),('VertexFormat.a)','VertexFormat.IndexType)'),
            ('RenderPass.a<T>','RenderPass.Draw<T>'),('Type.c','Type.bytes'),('it.c','it.bytes')]: text=text.replace(old,new)
    for old,new in changes:
        if old not in text: raise ValueError(f'{name} has changed near {old!r}')
        text=text.replace(old,new)
    out=gen/(name+'.java')
    out.write_text(text)
    return out
DEPTH="""        var target=pipeline.getColorTargetState();
        var tested=pipeline.getDepthStencilState();
        var blend=target.blendFunction().orElse(null);
        int depth=tested==null?0:switch(tested.depthTest()){
            case NEVER_PASS -> 512;
            case LESS_THAN -> 513;
            case EQUAL -> 514;
            case LESS_THAN_OR_EQUAL -> 515;
            case GREATER_THAN -> 516;
            case NOT_EQUAL -> 517;
            case GREATER_THAN_OR_EQUAL -> 518;
            case ALWAYS_PASS -> 519;
        };
        Gles.pipeline(id,pipeline.isCull(),target.writeRed(),target.writeAlpha(),tested!=null && tested.writeDepth(),"""
text=(src/'Pass.java').read_text()
configure=text[text.index('        var blend=pipeline.getBlendFunction()'):text.index('\n            depth,blend==null')]
image=[('image.a()','image.getWidth()'),('image.b()','image.getHeight()'),('image.c().a()','image.format().components()'),('image.h()','image.getPointer()'),('format.a()','format.components()')]
text=(src/'Transfers.java').read_text()
query=text[text.index('    public GpuQuery timerQueryBegin()'):]
run(tools/'javac','-proc:none','-cp',f'{classes}:{cp}','-d',classes/'device',
    # Blocks lost their normal: 28 bytes, with the light still at 24.
    device('VoxyDevice',('addSection(data,32,24,kind)','addSection(data,28,24,kind)'),('extends fzf','extends GpuSampler'),('public fzf','public GpuSampler'),
        ('implements GpuDevice','implements com.mojang.blaze3d.systems.GpuDeviceBackend'),
        ('transfers=new Transfers(this,gl,programs);','dev.voxyquest.runtime.Echo.keeper=transfers=new Transfers(this,gl,programs);'),
        ('    public CommandEncoder createCommandEncoder()','    public void setVsync(boolean on){Gles.swapInterval(on?1:0);}\n    public void presentFrame(){}\n    public boolean isZZeroToOne(){return false;}\n'
            '    public com.mojang.blaze3d.systems.CommandEncoderBackend createCommandEncoder()'),
        ('AddressMode b()','AddressMode getAddressModeU()'),('AddressMode c()','AddressMode getAddressModeV()'),('FilterMode d()','FilterMode getMinFilter()'),
        ('FilterMode e()','FilterMode getMagFilter()'),('int f()','int getMaxAnisotropy()'),('OptionalDouble g()','OptionalDouble getMaxLod()')),
    device('Programs',('amo key','net.minecraft.resources.Identifier key'),('getShaderDefines().b()','getShaderDefines().asSourceDirectives()')),
    device('Pass',('getVertexSize()!=32','getVertexSize()!=28'),('vertexStream(0,32,0,','vertexStream(0,28,0,'),('id,mode,32,program','id,mode,28,program'),('    public void close(){','    public boolean isClosed(){return fbo==0 && !waiting;}\n    public void close(){'),('final class Pass implements RenderPass,','final class Pass implements com.mojang.blaze3d.systems.RenderPassBackend,'),('fzf sampler','com.mojang.blaze3d.textures.GpuSampler sampler'),
        ('element.usage().name().equals("COLOR") || element.usage().name().equals("NORMAL")','element.normalized()'),(configure,DEPTH),
        ('bindDefaultUniforms(this)','bindDefaultUniforms(new RenderPass(this,encoder.device))'),
        ('if(d.a()!=0 || d.g()==null','if(d.slot()!=0 || d.uniformUploaderConsumer()==null'),('d.a()','d.slot()'),('d.b()','d.vertexBuffer()'),('d.c()','d.indexBuffer()'),
        ('d.d()','d.indexType()'),('drawIndexed(0,d.e()','drawIndexed(d.baseVertex(),d.e()'),('d.e()','d.firstIndex()'),('d.f()','d.indexCount()'),('d.g()','d.uniformUploaderConsumer()')),
    device('Transfers',('implements CommandEncoder,','implements CommandEncoderBackend,'),('private final VoxyDevice device','final VoxyDevice device'),
        ('fyh.a','com.mojang.blaze3d.platform.NativeImage.Format'),('fyh','com.mojang.blaze3d.platform.NativeImage'),*image,('    public GpuFence createFence()','    public boolean isInRenderPass(){return false;}\n    public GpuFence createFence()'),('public RenderPass create','public RenderPassBackend create')))
print('Compiled Voxy GLES for',version,flush=True)
def own(name): return shutil.copy(src/'named'/(name+'.java'),gen)
fast=source('vivecraft/QuestTicks.java')
run(tools/'javac','-proc:none','-cp',f'{classes}:{classes}/device:{vr}/vivecraft.jar:{cp}','-d',vr/'classes',fast,
    *(source('vivecraft/'+n+'.java') for n in ('QuestStartup','QuestEyes','QuestGraphics','QuestFrame','QuestProvider','QuestItems','QuestCull','TouchInput','ModKeys','QuestRenderer')),
    own('QuestBuild'),
    # Minecraft wraps the device, the encoder and the passes now.
    source('vivecraft/QuestEcho.java',('RenderSystem.getDevice().createCommandEncoder() instanceof Echo.Keeper notes && notes.ready(0)','Echo.keeper.ready(0)'),
        ('try(RenderPass pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(','try(var pass=((com.mojang.blaze3d.systems.CommandEncoderBackend)Echo.keeper).createRenderPass('),
        ('view={new Matrix4f(),new Matrix4f()}','view={new Matrix4f(),new Matrix4f(),new Matrix4f()}'),('eye={new double[3],new double[3]}','eye={new double[3],new double[3],new double[3]}'),
        ('eye[1]=here.clone();','eye[1]=eye[2]=here.clone();'),('Echo.turn[1]++;','Echo.turn[1]++;Echo.turn[2]++;'),
        ('            features.method_73002();\n            if(part==0){','            shapes(features,part);\n            if(part==0){'),
        ('if(stage!=LEFT || Echo.broken){features.method_73002();return;}','if(stage!=LEFT || Echo.broken){shapes(features,part);return;}'),
        ('    public static class_4604 begin(class_4604 own){\n',(src/'named/echo.txt').read_text())),
    source('vivecraft/SectionValues.java',('List<RenderPass.class_10884<GpuBufferSlice[]>>>','it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<List<RenderPass.class_10884<GpuBufferSlice[]>>>>')),
    source('vivecraft/QuestTerrain.java',
        ('RenderPass.class_10884<GpuBufferSlice[]>>>(class_11515.class)','RenderPass.class_10884<GpuBufferSlice[]>>>>(class_11515.class)'),
        ('new EnumMap<class_11515,List<','new EnumMap<class_11515,it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<List<'),
        ('layers.put(LAYERS[l],set[l]);','{\n            var one=new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<List<RenderPass.class_10884<GpuBufferSlice[]>>>(2);\n            one.put(0,set[l]);\n            layers.put(LAYERS[l],one);\n        }'),
        ('types[i],0,counts[i],','types[i],0,counts[i],0,'),
        ('''        void add(class_10896 mesh,int x,int y,int z,int visibility){
            boolean shared=mesh.method_68544()==null;
            add(mesh.method_68540(),shared?null:mesh.method_68544(),shared?null:mesh.method_68547(),mesh.method_68546(),x,y,z,visibility);
        }
''','''        void put(Object vertices,Object indices,Object type,int count,int x,int y,int z,int visibility){
            add(vertices,indices,type,count,x,y,z,visibility);
        }
'''),
        ('''                var mesh=meshes.method_72034(LAYERS[l]);
                if(mesh==null) continue;
                set[l].add(mesh,x,y,z,visibility);
                if(mesh.method_68544()==null) most=Math.max(most,mesh.method_68546());
''','''                var draw=meshes.getSectionDraw(LAYERS[l]);
                if(draw==null) continue;
                boolean own=draw.hasCustomIndexBuffer();
                var vertices=heaps[l].get(meshes);
                var indices=own?heaps[l+LAYERS.length].get(meshes):null;
                if(vertices==null || own && indices==null) continue;
                set[l].put(vertices,indices,own?draw.indexType():null,draw.indexCount(),x,y,z,visibility);
                if(!own) most=Math.max(most,draw.indexCount());
'''),
        # What stays the same for a chunk is noted, instead of four look-ups for each in every list.
        ('''            if(!meshes.method_72027()) continue;
''','''            if(!meshes.method_72027() || known(section.index,meshes,set)) continue;
'''),
        ('''            int visibility=Float.floatToRawIntBits(shown);
''','''            int visibility=Float.floatToRawIntBits(shown);
            if(shown==1) note(section.index,meshes,x,y,z);
'''),
        ('    public static class_11532 list(','''    private static final class Known {
        class_11517 mesh;
        int x,y,z;
        final com.mojang.blaze3d.buffers.GpuBuffer[] vertices=new com.mojang.blaze3d.buffers.GpuBuffer[LAYERS.length];
        final int[] counts=new int[LAYERS.length];
    }
    private static Known[] known=new Known[0];
    /** Adds what is noted for a chunk. False when there is nothing, or not any more. */
    private static boolean known(int index,class_11517 mesh,Layer[] set){
        var k=index<known.length?known[index]:null;
        if(k==null || k.mesh!=mesh) return false;
        for(var buffer:k.vertices) if(buffer!=null && buffer.isClosed()){k.mesh=null;return false;}
        for(int l=0;l<LAYERS.length;l++) if(k.vertices[l]!=null){
            set[l].put(k.vertices[l],null,null,k.counts[l],k.x,k.y,k.z,SHOWN);
            most=Math.max(most,k.counts[l]);
        }
        return true;
    }
    private static final int SHOWN=Float.floatToRawIntBits(1);
    // Only once all of it is there. Water gets a new order while its shape stays, so it is never noted.
    private static void note(int index,class_11517 mesh,int x,int y,int z){
        if(index>=known.length) known=Arrays.copyOf(known,Math.max(index+1,known.length*3/2));
        var k=known[index];
        if(k==null) k=known[index]=new Known();
        k.mesh=null;
        for(int l=0;l<LAYERS.length;l++){
            k.vertices[l]=null;
            var draw=mesh.getSectionDraw(LAYERS[l]);
            if(draw==null) continue;
            if(draw.hasCustomIndexBuffer() || LAYERS[l].name().equals("TRANSLUCENT") || (k.vertices[l]=heaps[l].get(mesh))==null) return;
            k.counts[l]=draw.indexCount();
        }
        k.x=x;k.y=y;k.z=z;
        k.mesh=mesh;
    }
    @SuppressWarnings("unchecked") private static final QuestHeap<class_11517>[] heaps=new QuestHeap[LAYERS.length*2];
    private static class_846 opened;
    private static void open(class_846 chunks){
        if(opened==chunks) return;
        try{
            var field=class_846.class.getDeclaredField("chunkUberBuffers");
            field.setAccessible(true);
            var all=(Map<?,?>)field.get(chunks);
            for(int l=0;l<heaps.length;l++){
                Object pair=all.get(LAYERS[l%LAYERS.length]);
                var part=pair.getClass().getDeclaredMethod(l<LAYERS.length?"vertexBuffer":"indexBuffer");
                part.setAccessible(true);
                var buffer=(com.mojang.blaze3d.vertex.UberGpuBuffer<?>)part.invoke(pair);
                heaps[l]=buffer==null?null:heap(buffer);
            }
        }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        opened=chunks;
        listed=-1;
        known=new Known[0];
    }
    // VivecraftHooks puts another class in place of this one when the game runs.
    @SuppressWarnings("unchecked") private static QuestHeap<class_11517> heap(Object buffer) throws ReflectiveOperationException {
        return (QuestHeap<class_11517>)buffer.getClass().getField("heap").get(buffer);
    }
    public static class_11532 list(class_846 chunks,List<class_846.class_851> sections,Matrix4fc view){
        if(chunks==null) return list(List.of(),view,0,0,0);
        chunks.lock();
        try{
            // What the first eye left waiting is for the next frame. It would only give the second one another list.
            if(listedFrame!=dev.voxyquest.runtime.QuestLoop.frame() || !dev.voxyquest.runtime.QuestLoop.smooth()) dev.voxyquest.runtime.QuestLoop.upload(chunks);
            open(chunks);
            return list(sections,view,0,0,0);
        }finally{chunks.unlock();}
    }
    private static class_11532 list(''')),
    source('QuestLoop.java',('while(!packetsDone(queue) && game.method_16075());','while(!packetsDone(queue) && one(game));'),('while(game.method_16075());','while(one(game));'),
        ('    private static boolean pumping=','''    private static java.lang.invoke.MethodHandle one;
    private static boolean one(net.minecraft.class_1255<?> game){
        try{
            if(one==null){
                var poll=net.minecraft.class_1255.class.getDeclaredMethod("pollTask");
                poll.setAccessible(true);
                one=java.lang.invoke.MethodHandles.lookup().unreflect(poll).asType(java.lang.invoke.MethodType.methodType(boolean.class,net.minecraft.class_1255.class));
            }
            return (boolean)one.invokeExact((net.minecraft.class_1255)game);
        }catch(RuntimeException | Error e){throw e;}
        catch(Throwable e){throw new IllegalStateException(e);}
    }
    private static boolean pumping=''')),
    own('QuestHeap'),own('GLFWPreeditCallbackI'),own('GLFWIMEStatusCallbackI'),
    *sorted((src/'named'/version).glob('Quest*.java')))
swap=vr/'swap'
run(tools/'javac','-proc:none','-cp',f'{vr}/classes:{classes}:{cp}','-d',swap,own('UberGpuBuffer'))
print('Compiled Vivecraft bindings',version,flush=True)


(vr/'classes/fabric.mod.json').write_text('{"schemaVersion":1,"id":"voxyxr","version":"1.0.0","environment":"client","entrypoints":{"preLaunch":["dev.voxyquest.vivecraft.QuestStartup"]},"depends":{'+('"vivecraft":"*"' if flying else '')+'}}')
run(tools/'jar','cf',dst/'assets/voxyxr.jar','-C',classes/'device','.','-C',vr/'classes','.','-C',classes,'dev',*(('-C',classes,'org') if '26.3' in steps else ()))
shutil.copyfile(swap/'com/mojang/blaze3d/vertex/UberGpuBuffer.class',dst/'UberGpuBuffer.bin')
manifest=dst/'client.mf'
manifest.write_text("Premain-Class: dev.voxyquest.runtime.ClientPlatform\n"+manifest.read_text())
run(tools/'jar','cfm',dst/'assets/bootstrap.jar',manifest,'-C',classes,'dev','-C',dst,'client.properties','-C',dst,'UberGpuBuffer.bin')
run(tools/'javac','-proc:none','-cp',f'{vr}/loader/*','-d',vr/'check',source('FabricCheck.java'),gen/'VivecraftHooks.java')
shutil.copyfile(dst/'UberGpuBuffer.bin',vr/'check/UberGpuBuffer.bin')
(vr/'check.mf').write_text('Premain-Class: dev.voxyquest.runtime.VivecraftHooks\n')
run(tools/'jar','cfm',vr/'check.jar',vr/'check.mf','-C',vr/'check','.')
subprocess.run([str(tools/'java'),'-Dvoxy.checkOnly=true','-javaagent:check.jar',
    '-cp','check.jar:loader/*:../client.jar:../libraries/*','dev.voxyquest.runtime.FabricCheck',str((vr/'vivecraft.jar').resolve()) if flying else '',
    str((dst/'assets/voxyxr.jar').resolve()),version],cwd=vr,check=True)
print('Fabric link check',version,flush=True)
