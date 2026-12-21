"""Compile the shared 1.21.8/1.21.10 device against the actual game ABI.
Only generated files in the build directory are changed. No game code is shipped.
"""
import sys, subprocess
from pathlib import Path

version=sys.argv[1]
image,key={'1.21.8':('fnf','ame'),'1.21.10':('fsy','amj')}[version]
src=Path(__file__).parent
dst=Path('build')/('gles-'+version)
gen=dst/'device'
gen.mkdir(parents=True,exist_ok=True)
subprocess.run([sys.executable,'renderer/runtime/prepare.py',dst,sys.argv[2],'client',version],check=True)
bindings='java.util.function.BiFunction<'+key+',com.mojang.blaze3d.shaders.ShaderType,String>'
def save(name,s):
    (gen/(name+'.java')).write_text(s)
def source(name):
    return (src/(name+'.java')).read_text()
dev=source('VoxyDevice').replace('fyy',bindings).replace('extends fzf','').replace('public fzf createSampler','public Sampler createSampler')
dev=dev.replace('int usage,long size','int usage,int size').replace('int usage,long bytes','int usage,int bytes')
dev=dev.replace('                case RED8I -> 0x8231;', '                default -> throw new UnsupportedOperationException(format.toString());')
dev=dev.replace('    final class Texture extends', '''    private final Sampler[] filters=new Sampler[64];
        private boolean anisotropic;
        public void enableAnisotropy(){anisotropic=gl.maxAnisotropy>1;}
    final class Texture extends''').replace('        public int voxyTexture()', '''        Sampler filter(){
            int key=(anisotropic?32:0)|(addressModeU==AddressMode.REPEAT?1:0)|(addressModeV==AddressMode.REPEAT?2:0)
                    |(minFilter==FilterMode.LINEAR?4:0)|(magFilter==FilterMode.LINEAR?8:0)|(useMipmaps?16:0);
            if(filters[key]==null) filters[key]=createSampler(addressModeU,addressModeV,minFilter,magFilter,anisotropic?gl.maxAnisotropy:1,
                useMipmaps?OptionalDouble.empty():OptionalDouble.of(0));
            return filters[key];
        }
        public int voxyTexture()''').replace('transfers.close();','for(var f:filters) if(f!=null) f.close();transfers.close();')
save('VoxyDevice',dev)
save('Programs',source('Programs').replace('fyy',bindings).replace('amo key',key+' key').replace('source.get(key,type)','source.apply(key,type)'))
save('Pass',source('Pass').replace('void bindTexture(String name,GpuTextureView v,fzf sampler){','''void bindSampler(String name,GpuTextureView v){
        var sampler=v==null?null:target(v).filter();'''))
transfer=source('Transfers').replace('fyh',image).replace('long offset,Runnable','int offset,Runnable').replace('dst.slice(offset,4L*w*h)','dst.slice(offset,Math.toIntExact(4L*w*h))')
transfer=transfer.split('    public GpuQuery timerQueryBegin')[0]+'}\n'
if version=='1.21.8':
    transfer=transfer.replace('    public void writeToTexture(GpuTexture t,ByteBuffer data,','''    public void writeToTexture(GpuTexture t,java.nio.IntBuffer src,fnf.a format,int level,int layer,int x,int y,int w,int h){
        if(src.isDirect() && src.order()==ByteOrder.nativeOrder()){
            var view=MemoryUtil.memByteBuffer(MemoryUtil.memAddress(src),Math.multiplyExact(src.remaining(),4));
            try{writeToTexture(t,view,format,level,layer,x,y,w,h);}
            finally{java.lang.ref.Reference.reachabilityFence(src);}
        }else{
            var data=ByteBuffer.allocateDirect(Math.multiplyExact(src.remaining(),4)).order(ByteOrder.nativeOrder());
            data.asIntBuffer().put(src.duplicate());
            writeToTexture(t,data,format,level,layer,x,y,w,h);
        }
    }
    public void writeToTexture(GpuTexture t,ByteBuffer data,''')
save('Transfers',transfer)
def run(*args):
    subprocess.run(args,check=True)
cp=f'{dst}/client.jar:{dst}/libraries/*'
classes=dst/'classes'
run('javac','--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED','-proc:none','-cp',cp,'-d',classes,
    *(src/(name+'.java') for name in ('ClientEntry','ClientPlatform','VivecraftHooks','Gles')))
run('javac','--release','21','-proc:none','-cp',f'{classes}:{cp}','-d',classes/'device',*gen.glob('*.java'))
print('Compiled Voxy GLES for',version,flush=True)
run(sys.executable,src/'vivecraft/resolve.py',dst,version)
vr=dst/'vivecraft'
run('javac','--release','21','-proc:none','-cp',f'{classes}:{vr}/mc.jar:{vr}/vivecraft.jar:{vr}/loader/*:{dst}/libraries/*','-d',vr/'classes',
    *(src/'vivecraft'/(name+'.java') for name in ('QuestStartup','QuestGraphics','QuestFrame','QuestProvider','TouchInput','QuestRenderer')),src/'QuestLoop.java')
print('Compiled Vivecraft bindings',version,flush=True)
import shutil
(vr/'classes/fabric.mod.json').write_text('{"schemaVersion":1,"id":"voxyxr","version":"1.0.0","environment":"client","entrypoints":{"preLaunch":["dev.voxyquest.vivecraft.QuestStartup"]},"depends":{"vivecraft":"*"}}')
shutil.copyfile(vr/'device.jar',dst/'assets/voxyxr.jar')
run('jar','uf',dst/'assets/voxyxr.jar','-C',vr/'classes','.','-C',classes,'dev')
manifest=dst/'client.mf'
manifest.write_text("Premain-Class: dev.voxyquest.runtime.ClientPlatform\n"+manifest.read_text())
run('jar','cfm',dst/'assets/bootstrap.jar',manifest,'-C',classes,'dev','-C',dst,'client.properties')
run('javac','--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED','-proc:none','-cp',f'{vr}/loader/*','-d',vr/'check',src/'FabricCheck.java',src/'VivecraftHooks.java')
(vr/'check.mf').write_text('Premain-Class: dev.voxyquest.runtime.VivecraftHooks\n')
run('jar','cfm',vr/'check.jar',vr/'check.mf','-C',vr/'check','.')
subprocess.run(['java','-Dvoxy.checkOnly=true','--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED','-javaagent:check.jar',
    '-cp','check.jar:loader/*:../client.jar:../libraries/*','dev.voxyquest.runtime.FabricCheck',str((vr/'vivecraft.jar').resolve()),
    str((dst/'assets/voxyxr.jar').resolve()),version],cwd=vr,check=True)
print('Fabric link check',version,flush=True)
# NeoForge's patched 1.21.8 client uses Mojang class names, not Fabric intermediary.
# Verify the named backend against a locally remapped copy. Never ship that client.
if version=='1.21.8':
    neo=dst/'neoforge'
    neo.mkdir(exist_ok=True)
    def named(source,target,*deps):
        target.unlink(missing_ok=True)
        run('java','-jar',vr/'remap.jar',source,target,dst/'client.map','target','source',*deps)
    named(dst/'client.jar',neo/'client.jar')
    named(classes/'device',neo/'device.jar',dst/'client.jar')
    import zipfile
    with zipfile.ZipFile(neo/'client.jar') as jar:
        jar.getinfo('net/minecraft/client/Minecraft.class')
    with zipfile.ZipFile(neo/'device.jar') as jar:
        assert b'com/mojang/blaze3d/platform/NativeImage' in jar.read('Transfers.class')
    print('Mapped NeoForge GPU device',version,flush=True)

    # Resolve the Mojang names for the named loader from this game's mappings.
    # Exercise the same constructor rewrites as Fabric without launching a JVM
    # agent into a signed-in profile or distributing patched Minecraft classes.
    owners={}
    for row in (dst/'client.map').read_text().splitlines():
        if row.endswith(':') and ' -> ' in row and not row.startswith(' '):
            name,obf=row[:-1].split(' -> ')
            owners[obf.replace('.','/')]=name.replace('.','/')
    table={parts[2]:parts[1] for parts in
           (row.split('\t') for row in (vr/'map.tiny').read_text().splitlines()) if parts[0]=='c'}
    window='com/mojang/blaze3d/platform/Window'
    device=owners[table['net/minecraft/class_10865']]
    exports='--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED'
    classpath=f'{neo}/device.jar:{neo}/client.jar:{classes}:{dst}/libraries/*'
    run('javac',exports,'-proc:none','-cp',classpath,'-d',neo/'hooks',src/'NamedCheck.java')
    run('java',exports,'-cp',f'{neo}/hooks:{classpath}','dev.voxyquest.runtime.NamedCheck',window,device)
