"""Build the profile of a Minecraft version that draws with its own OpenGL.
The game, Vivecraft and mods call desktop OpenGL. glbridge.cpp runs it on GLES 3.
Only generated files in the build directory are changed. No game code is shipped.
"""
import json,subprocess,sys,zipfile
from pathlib import Path

version,abi=sys.argv[1:3]
src=Path(__file__).parent
dst=Path('build')/('gles-'+version)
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
def cut(name,start,end):
    text=(src/name).read_text()
    a=text.index(start)
    return text[a:text.index(end,a)]

run(sys.executable,'renderer/runtime/prepare.py',dst,abi,'client',version)
classes=dst/'classes'
agent='--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED'
# The modern device does not exist yet, so leave out everything that names it.
run('javac',agent,'-proc:none','-cp',f'{dst}/libraries/*','-d',classes,
    *(src/(n+'.java') for n in ('ClientEntry','ClientPlatform','Preload','Warmup','Workers','VivecraftHooks','ModHooks')),src/'classic/Classic.java',
    source('Gles.java',('import com.mojang.blaze3d.systems.GpuDevice;\n',''),(cut('Gles.java','    public static GpuDevice device(','    public static void imageVerified('),'')),
    source('GlBridge.java',(cut('GlBridge.java','    // Sodium reaches into','    public static int id(Object'),'')))
run(sys.executable,src/'vivecraft/resolve.py',dst,version)
vr=dst/'vivecraft'
# Minecraft before 1.19.3 has no JOML. Vivecraft brings its own.
nested=vr/'nested'
nested.mkdir(exist_ok=True)
old=not list((dst/'libraries').glob('joml-*.jar'))
items=src/'vivecraft/QuestItems.java'
renderer=src/'vivecraft/QuestRenderer.java'
if old:
    maths='org.vivecraft.common.utils.MathUtils'
    items=source('vivecraft/QuestItems.java',('pose.method_46416(','pose.method_22904('),('pose.method_22907(turn)',f'pose.method_22907({maths}.toMcQuat(turn))'))
    renderer=source('vivecraft/QuestRenderer.java',('public Matrix4f getCachedProjectionMatrix','public net.minecraft.class_1159 getCachedProjectionMatrix'),
        ('        return getProjectionMatrix(eye,near,far);',f'        return {maths}.toMcMat4(getProjectionMatrix(eye,near,far));'))
    with zipfile.ZipFile(vr/'vivecraft.jar') as jar:
        for name in jar.namelist():
            if name.startswith('META-INF/jars/joml-'): (nested/'joml.jar').write_bytes(jar.read(name))
eyes=source('classic/QuestEyes.java',*([('target.method_30277()','((net.minecraft.class_10868)target.method_30277()).method_68427()')] if version=='1.21.5' else []))
run('javac','--release','21','-proc:none','-cp',f'{classes}:{vr}/mc.jar:{vr}/vivecraft.jar:{vr}/loader/*:{nested}/*:{dst}/libraries/*','-d',vr/'classes',
    *(src/'vivecraft'/(n+'.java') for n in ('QuestStartup','QuestFrame','QuestProvider','TouchInput')+(() if old else ('QuestCull',))),items,renderer,
    eyes,source('QuestLoop.java',('chunk.method_22777(region);','chunk.method_22777(builder,region);'),
        # Before 1.20 this call took arguments, so the hook is never placed.
        *([('return engine.method_15516();','return 0;')] if version in('1.18.2','1.19.2','1.19.4') else [])))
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
print('Classic profile',version,flush=True)
