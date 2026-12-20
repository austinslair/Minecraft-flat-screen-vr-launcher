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
if hashlib.sha1(data).hexdigest()!=fetch(url+'.sha1').decode().strip(): raise ValueError('Tiny remapper digest')
print('Remapper sha256',hashlib.sha256(data).hexdigest())
(root/'remap.jar').write_bytes(data)
import subprocess
def remap(src,dst,*cp):
    dst.unlink(missing_ok=True)
    subprocess.run(['java','-jar',root/'remap.jar',src,dst,root/'map.tiny','official','intermediary',*cp],check=True)
remap(root.parent/'client.jar',root/'mc.jar')
remap(root.parent/'classes/device',root/'device.jar',root.parent/'client.jar')
