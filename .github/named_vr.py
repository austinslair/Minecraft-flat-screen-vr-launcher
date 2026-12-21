"""Build and check the Quest bindings against the Mojang-named NeoForge 1.21.8 API.
Run after profiles.py. Never package a remapped game or a CI test mod.
"""
from pathlib import Path
import subprocess, urllib.request, zipfile, hashlib, json, time
src=Path("renderer/client")
dst=Path("build/gles-1.21.8")
neo=dst/"neoforge"
work=neo/"quest"
work.mkdir(exist_ok=True)
def get(url):
    for attempt in range(4):
        try:
            req=urllib.request.Request(url,headers={"User-Agent":"austinslair/VoxyQuest-CI"})
            with urllib.request.urlopen(req,timeout=45) as f: return f.read()
        except OSError:
            if attempt==3: raise
            time.sleep(2**attempt)
version="1.21.8-1.3.19-neoforge"
name="vivecraft-"+version+".jar"
data=get("https://github.com/Vivecraft/VivecraftMod/releases/download/1.21.8-1.3.19/"+name)
digest=hashlib.sha256(data).hexdigest()
print("NeoForge Vivecraft",name,digest,flush=True)
mod=neo/"vivecraft.jar"
mod.write_bytes(data)
with zipfile.ZipFile(mod) as z:
    assert b'1.21.8-1.3.19' in z.read('META-INF/neoforge.mods.toml')
    z.getinfo('org/vivecraft/client_vr/provider/MCVR.class')
# Descriptors in the transformer are string constants, not Java symbols.
# Compile them alongside the provider so Minecraft calls and redirects agree.
intermediary={parts[2].removeprefix("net/minecraft/"):parts[1] for parts in
              (line.split("\t") for line in (dst/"vivecraft/map.tiny").read_text().splitlines()) if parts[0]=="c"}
official={}
for row in (dst/"client.map").read_text().splitlines():
    if row.endswith(':') and ' -> ' in row and not row.startswith(' '):
        name,obf=row[:-1].split(' -> ')
        official[obf.replace('.','/')]=name.replace('.','/')
names={k:official[intermediary[k]] for k in (
    'class_846$class_851','class_846','class_761','class_6850','class_310','class_304',
    'class_10865','class_7668','class_7669')}
members={'field_1724':'player','field_1755':'screen','method_30277':'getColorTexture',
         'method_1523':'runTick','field_4443':'toUpload','method_22761':'uploadAllPendingUploads',
         'method_3627':'rebuildSectionSync','method_22777':'rebuildSectionAsync','method_45231':'getTargetPath'}
# Validate every class literal used by ASM against the named jar.
with zipfile.ZipFile(neo/'client.jar') as z:
    for value in names.values():
        path=value
        z.getinfo(path+".class")
files=[]
for unit in ('QuestLoop','VivecraftHooks','ClientPlatform','vivecraft/QuestProvider','vivecraft/QuestRenderer',
             'vivecraft/QuestGraphics','vivecraft/QuestFrame','vivecraft/TouchInput'):
    origin=src/(unit+'.java')
    code=origin.read_text()
    for key,value in names.items():
        mapped=value
        code=code.replace('net/minecraft/'+key,mapped)
        code=code.replace('net.minecraft.'+key.replace('$','.'),mapped.replace('/','.').replace('$','.'))
    code=code.replace('class_310','Minecraft').replace('class_304','KeyMapping')
    for key,value in members.items(): code=code.replace(key,value)
    code=code.replace('names.getProperty("window")','"com/mojang/blaze3d/platform/Window"')
    path=work/origin.name
    path.write_text(code)
    files.append(path)
exports='--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED'
cp=f'{mod}:{neo}/client.jar:{dst}/classes:{dst}/libraries/*'
subprocess.run(['javac',exports,'-proc:none','-cp',cp,'-d',neo/'bindings',*files],check=True)
subprocess.run(['jar','cf',neo/'quest-bindings.jar','-C',neo/'bindings','.'],check=True)
print("Compiled named Quest provider, stereo, controls and render hooks for NeoForge 1.21.8",flush=True)
