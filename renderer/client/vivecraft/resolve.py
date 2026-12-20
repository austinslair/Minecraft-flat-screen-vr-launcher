#!/usr/bin/env python3
"""Resolve official Fabric Vivecraft for the Voxy GLES client, independently of the legacy launcher profile."""
from pathlib import Path
import urllib.request as http
import hashlib,json,zipfile,sys,time

root=Path(sys.argv[1])/'vivecraft'
root.mkdir(exist_ok=True)
def fetch(url):
    for i in range(4):
        try:
            with http.urlopen(http.Request(url,headers={'User-Agent':'austinslair/VoxyQuest-CI (GitHub)'}),timeout=45) as response:
                return response.read()
        except OSError:
            if i==3: raise
            time.sleep(2**i)

url='https://github.com/Vivecraft/VivecraftMod/releases/download/1.21.11-1.3.19/vivecraft-1.21.11-1.3.19-fabric.jar'
data=fetch(url)
if hashlib.sha256(data).hexdigest()!='b2e941b0f3c43a882e7f21d723242fec2ad0835886b70f3aef47c54a6ab6d1c6':
    raise ValueError('Unexpected Vivecraft release')
mod=root/'vivecraft.jar'
mod.write_bytes(data)
with zipfile.ZipFile(mod) as z:
    meta=json.loads(z.read('fabric.mod.json'))
    print('Official mod',meta['id'],meta['version'],meta['depends'])
    assert meta['id']=='vivecraft' and '1.3.19' in meta['version']
    for cls in ['VRState','provider/MCVR','provider/VRRenderer','VRTextureTarget']:
        z.getinfo('org/vivecraft/client_vr/'+cls+'.class')
url='https://maven.fabricmc.net/net/fabricmc/intermediary/1.21.11/intermediary-1.21.11-v2.jar'
data=fetch(url)
if hashlib.sha256(data).hexdigest()!='f45b9530d0becae596fd48743e3ee1733cc2cdc69128cdb7d8d3571de163ab87':
    raise ValueError('Unexpected intermediary mappings')
(root/'mapping.jar').write_bytes(data)
with zipfile.ZipFile(root/'mapping.jar') as z:
    (root/'map.tiny').write_bytes(z.read('mappings/mappings.tiny'))
url='https://maven.fabricmc.net/net/fabricmc/tiny-remapper/0.11.2/tiny-remapper-0.11.2-fat.jar'
data=fetch(url)
if hashlib.sha256(data).hexdigest()!='0376b17b92f858956e018da672affb5485c18085db681f9547664996e82b6688':
    raise ValueError('Unexpected remapper')
(root/'remap.jar').write_bytes(data)
import subprocess
def remap(src,dst,*cp):
    dst.unlink(missing_ok=True)
    subprocess.run(['java','-jar',root/'remap.jar',src,dst,root/'map.tiny','official','intermediary',*cp],check=True)
remap(root.parent/'client.jar',root/'mc.jar')
remap(root.parent/'classes/device',root/'device.jar',root.parent/'client.jar')

# Build a separate, auditable loader classpath. Only the original mod jar
# and loader libraries are runtime downloads. Never distribute mc.jar.
base='https://maven.fabricmc.net/'
loader=root/'loader'
loader.mkdir(exist_ok=True)
manifest=[]
def library(name,url,expected=None):
    data=fetch(url)
    if expected and hashlib.sha1(data).hexdigest()!=expected: raise ValueError(name)
    digest=hashlib.sha256(data).hexdigest()
    manifest.append(f'{name} {url} {digest}')
    (loader/name).write_bytes(data)
profile=json.loads(fetch('https://meta.fabricmc.net/v2/versions/loader/1.21.11/0.18.1/profile/json'))
for lib in profile['libraries']:
    group,name,version=lib['name'].split(':')
    jar=f'{name}-{version}.jar'
    url=lib['url'].rstrip('/')+'/'+group.replace('.','/')+'/'+name+'/'+version+'/'+jar
    library(jar,url,lib.get('sha1') or fetch(url+'.sha1').decode().strip().split()[0])
print('Fabric dependencies', [item.split()[0] for item in manifest])
(root/'fabric.txt').write_text('\n'.join(manifest)+'\n')

with (root.parent/'client.mf').open('a') as mf:
    for line in manifest:
        mf.write('  fabric/'+line.split()[0]+'\n')
assets=root.parent/'assets'
(assets/'fabric.txt').write_text(''.join('fabric/'+line+'\n' for line in manifest)+
    'vivecraft.jar https://github.com/Vivecraft/VivecraftMod/releases/download/1.21.11-1.3.19/vivecraft-1.21.11-1.3.19-fabric.jar b2e941b0f3c43a882e7f21d723242fec2ad0835886b70f3aef47c54a6ab6d1c6\n')
props=root.parent/'client.properties'
window=next(line.split('=')[1] for line in props.read_text().splitlines() if line.startswith('window='))
mapped={}
owner=None
for raw in (root/'map.tiny').read_text().splitlines():
    parts=raw.lstrip('\t').split('\t')
    if parts[0]=='c':
        owner=parts[1]
        mapped[owner]=parts[2]
    if parts[0]=='m':
        mapped[owner,parts[2],parts[1]]=parts[3]
assert mapped['gfj','d','(Z)V']=='method_1523'
with props.open('a') as out:
    out.write('window='+mapped[window]+'\n')
color=mapped['fxt','c','()Lcom/mojang/blaze3d/textures/GpuTexture;']
print('Intermediary bindings',mapped[window],color)
source=Path('renderer/client/vivecraft/QuestRenderer.java')
(root/'QuestRenderer.java').write_text(source.read_text().replace('VOXY_COLOR',color))
