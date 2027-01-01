"""Build the profile of a Minecraft version that draws with its own OpenGL.
The game, Vivecraft and mods call desktop OpenGL. glbridge.cpp runs it on GLES 3.
Only generated files in the build directory are changed. No game code is shipped.
"""
import json,subprocess,sys,zipfile
import hooks
from older import ticks
from pathlib import Path

target,abi=sys.argv[1:3]
# 1.21.1-neoforge is the same with other names, see forge/target.py.
version,_,loader=target.partition('-')
src=Path(__file__).parent
dst=Path('build')/('gles-'+target)
gen=dst/'source'
gen.mkdir(parents=True,exist_ok=True)
def run(*args,**more):
    subprocess.run([str(a) for a in args],check=True,**more)
def source(name,*changes):
    text=(src/name).read_text()
    for old,new in changes:
        if text.count(old)!=1: raise ValueError(f'{name} has changed near {old!r}')
        text=text.replace(old,new)
    out=gen/Path(name).name
    out.write_text(text)
    return out
def take(files):
    """The sources as they are, or with the names that this loader has."""
    for file in files:
        if not forge:
            yield file
            continue
        out=dst/'named'/file.name
        out.parent.mkdir(exist_ok=True)
        out.write_text(forge.translate(file.read_text(),file.name))
        yield out
def cut(name,start,end):
    text=(src/name).read_text()
    a=text.index(start)
    return text[a:text.index(end,a)]

run(sys.executable,'renderer/runtime/prepare.py',dst,abi,'client',version,*(['newer'] if loader and target!='1.20.1-neoforge' and not version.startswith(('1.18','1.19')) else []))
# It counts on something that the game does since 1.19.3.
sky=version not in('1.18.2','1.19.2')
if sky: (dst/'client.properties').write_text((dst/'client.properties').read_text()+'openSky=true\n')
forge=None
if loader:
    sys.path.insert(0,str(src/'forge'))
    from target import Forge
    forge=Forge(target,dst,run)
classes=dst/'classes'
agent='--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED'
# The modern device does not exist yet, so leave out everything that names it.
run('javac',agent,'-proc:none','-cp',f'{dst}/libraries/*','-d',classes,
    *take([*(src/(n+'.java') for n in ('ClientEntry','ClientPlatform','Preload','FilePicker','FileDialog','Warmup','Workers','VivecraftHooks','ModHooks')),src/'classic/Classic.java',
    source('Gles.java',('import com.mojang.blaze3d.systems.GpuDevice;\n',''),(cut('Gles.java','    public static GpuDevice device(','    public static void imageVerified('),'')),
    source('GlBridge.java',(cut('GlBridge.java','    // Sodium reaches into','    public static int id(Object'),'')),
    *([src/'forge/ForgeSetup.java'] if forge else [])]))
if not forge: run(sys.executable,src/'vivecraft/resolve.py',dst,version)
vr=dst/'vivecraft'
# Minecraft before 1.19.3 has no JOML. Vivecraft brings its own.
nested=vr/'nested'
nested.mkdir(exist_ok=True)
old=not list((dst/'libraries').glob('joml-*.jar'))
items=src/'vivecraft/QuestItems.java'
renderer=src/'vivecraft/QuestRenderer.java'
cull=src/'vivecraft/QuestCull.java'
if old:
    maths='org.vivecraft.common.utils.MathUtils'
    items=source('vivecraft/QuestItems.java',('pose.method_46416(','pose.method_22904('),('pose.method_22907(turn)',f'pose.method_22907({maths}.toMcQuat(turn))'))
    renderer=source('vivecraft/QuestRenderer.java',('public Matrix4f getCachedProjectionMatrix','public net.minecraft.class_1159 getCachedProjectionMatrix'),
        ('        return getProjectionMatrix(eye,near,far);',f'        return {maths}.toMcMat4(getProjectionMatrix(eye,near,far));'))
    # Its frustum only keeps the planes. VivecraftHooks adds a field for the matrix.
    cull=source('vivecraft/QuestCull.java',('MATRIX=Matrix4f.class','MATRIX=Object.class'),
        ('return (Matrix4f)matrix.get(from);','if(matrix.get(from) instanceof Matrix4f known) return known;throw new NoSuchFieldException("Copy");'),
        ('return new class_4604(from,identity);',f'return new class_4604({maths}.toMcMat4(from),{maths}.toMcMat4(identity));'),
        ('    /** The camera\'s place in the world. */','    private static Matrix4f known(net.minecraft.class_1159 from){\n        var numbers=java.nio.ByteBuffer.allocateDirect(64).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();\n        from.method_4932(numbers);\n        return new Matrix4f(numbers.position(0));\n    }\n'
            '    public static Object combined(net.minecraft.class_1159 view,net.minecraft.class_1159 projection){return known(projection).mul(known(view));}\n    /** The camera\'s place in the world. */'))
    with zipfile.ZipFile(vr/'vivecraft.jar') as jar:
        for name in jar.namelist():
            if name.startswith('META-INF/jars/joml-'): (nested/'joml.jar').write_bytes(jar.read(name))
fast=gen/'QuestTicks.java'
fast.write_text(ticks((src/'vivecraft/QuestTicks.java').read_text(),version))
eyes=source('classic/QuestEyes.java',*([('target.method_30277()','((net.minecraft.class_10868)target.method_30277()).method_68427()')] if version=='1.21.5' else []))
# 1.21.5 has the newer buffers, and its own drawing of them.
sections=[gen/'QuestSections.java']+([src/'classic/LateSections.java'] if version=='1.21.5' else [])
if sections:
    text=(src/'classic/QuestSections.java').read_text()
    built,bytes_={'1.18.2':('class_287','(java.nio.ByteBuffer)null')}.get(version,('class_9801','data.method_60818()') if version.startswith('1.21') else ('class_287.class_7433','data.method_43581()'))
    for word,value in (('BUILT ',built+' '),('=VERTICES;','='+bytes_+';'),('IS_LATE',str(version=='1.21.5').lower()),('COUNTED',str(tuple(map(int,version.split('.')))<(1,21,2)).lower()),('VERSION','Visible.version' if tuple(map(int,version.split('.')))<(1,21,2) else 'sections.size()'),('LATE_CALL','LateSections.wait(layer,x,y,z)' if version=='1.21.5' else ''),
            *([('class_291','class_846.class_10896'),('field_1590.method_1362()','field_1590.getVertexSize()'),
                ('method_4619(class_1059.field_5275).method_4624()','method_4619(class_1059.field_5275).method_68004() instanceof class_10868 t?t.method_68427():0')] if version=='1.21.5' else [])):
        if word not in text: raise ValueError('QuestSections has changed near '+word)
        text=text.replace(word,value)
    sections[0].write_text(text)
minecraft=':'.join(map(str,forge.jars)) if forge else f'{vr}/mc.jar'
run('javac','--release','21','-proc:none','-cp',f'{classes}:{minecraft}:{vr}/vivecraft.jar:{vr}/loader/*:{nested}/*:{dst}/libraries/*','-d',vr/'classes',
    *take([*(src/'vivecraft'/(n+'.java') for n in (*(['QuestStartup'] if not forge else []),'QuestFrame','QuestProvider','TouchInput','ModKeys')),*([src/'vivecraft/Messages.java',src/'vivecraft/Extras.java'] if forge and version!='1.18.2' else []),src/'older/QuestShapes.java',src/'classic/Shapes.java',cull,items,renderer,
    *([src/'classic/Strongholds.java',src/'classic/OpenSky.java'] if sky else []),
    src/'classic/Steady.java',
    *([src/'classic/Visible.java'] if tuple(map(int,version.split('.')))<(1,21,2) else []),
    # 1.18.2 and 1.19.2 keep these pictures in another way, and 1.21.5 has textures of its own.
    *([source('classic/Flipbook.java',*([('i].method_4312(','i].method_22619('),('own.length>1,false);','false);')] if version=='1.21.4' else []))] if version not in('1.18.2','1.19.2','1.21.5') else []),
    eyes,fast,*sections,source('QuestLoop.java',('chunk.method_22777(region);','chunk.method_22777(builder,region);'),
        # Before 1.20 this call took arguments.
        *([('return engine.method_15516();','return 0;'),('(engine,most,sky,edges)->0;','net.minecraft.class_3568::method_15516;')] if version in('1.18.2','1.19.2','1.19.4') else []))]))
if forge:
    forge.finish(run,classes,vr/'classes')
    print('Classic profile',target,flush=True)
    sys.exit()
(vr/'classes/fabric.mod.json').write_text(json.dumps({'schemaVersion':1,'id':'voxyxr','version':'1.0.0','environment':'client',
    'entrypoints':{'preLaunch':['dev.voxyquest.vivecraft.QuestStartup']},'depends':{'vivecraft':'*'}}))
run('jar','cf',dst/'assets/voxyxr.jar','-C',vr/'classes','.','-C',classes,'dev')
manifest=dst/'client.mf'
manifest.write_text('Premain-Class: dev.voxyquest.runtime.ClientPlatform\n'+manifest.read_text())
run('jar','cfm',dst/'assets/bootstrap.jar',manifest,'-C',classes,'dev','-C',dst,'client.properties')
run('javac',agent,'-proc:none','-cp',f'{vr}/loader/*','-d',vr/'check',src/'FabricCheck.java',src/'VivecraftHooks.java')
(vr/'check.mf').write_text('Premain-Class: dev.voxyquest.runtime.VivecraftHooks\n')
run('jar','cfm',vr/'check.jar',vr/'check.mf','-C',vr/'check','.')
run('java','-Dvoxy.checkOnly=true','-Dvoxy.classic=true',agent,'-javaagent:check.jar','-cp','check.jar:loader/*:../client.jar:../libraries/*',
    'dev.voxyquest.runtime.FabricCheck',(vr/'vivecraft.jar').resolve(),(dst/'assets/voxyxr.jar').resolve(),version,cwd=vr)
run('javac',agent,'-proc:none','-cp',f'{classes}:{dst}/libraries/*','-d',vr/'check',src/'forge/HookCheck.java')
with (dst/'hooks.txt').open('w') as said:
    run('java',agent,f'-Dvoxy.openSky={str(sky).lower()}','-cp',f'{vr}/check:{classes}:{dst}/libraries/*','dev.voxyquest.runtime.HookCheck','net/minecraft/class_1041','fabric',vr/'mc.jar',vr/'vivecraft.jar',stdout=said)
hooks.real((dst/'hooks.txt').read_text(),classes,vr/'classes')
hooks.same((dst/'hooks.txt').read_text(),src/f'forge/hooks-{version}.txt')
print('Classic profile',version,flush=True)
