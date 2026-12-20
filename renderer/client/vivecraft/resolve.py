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

release=json.loads(fetch('https://api.github.com/repos/Vivecraft/VivecraftMod/releases/tags/1.21.11-1.3.19'))
print('Vivecraft releases',[(a['name'],a.get('digest')) for a in release['assets']])
asset,=[a for a in release['assets'] if 'fabric' in a['name'].lower() and a['name'].endswith('.jar') and 'sources' not in a['name']]
data=fetch(asset['browser_download_url'])
digest=hashlib.sha256(data).hexdigest()
print('Fabric Vivecraft',asset['browser_download_url'],digest)
if asset.get('digest')!='sha256:'+digest: raise ValueError('release digest mismatch')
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
print('Mappings sha256',hashlib.sha256(data).hexdigest())
(root/'mapping.jar').write_bytes(data)
with zipfile.ZipFile(root/'mapping.jar') as z:
    m=z.read('mappings/mappings.tiny').decode().splitlines()
    for l in m:
        if l.startswith(('c\tgfj\t','c\tfxe\t','c\tfyy\t','c\tcom/mojang/blaze3d/systems/','c\tcom/mojang/blaze3d/textures/GpuTexture\t')):print('Mapping',l)
