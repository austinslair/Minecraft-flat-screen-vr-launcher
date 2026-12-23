#!/usr/bin/env python3
"""Resolve official Fabric Vivecraft for the Voxy GLES client, independently of the legacy launcher profile."""
from pathlib import Path
import urllib.request as http
import hashlib,json,os,shutil,zipfile,sys,time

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

mc=sys.argv[2] if len(sys.argv)>2 else '1.21.11'
# Vivecraft follows Minecraft some weeks later. Until then take the one before, only to compile.
borrowed={'26.4.1':'26.3'}.get(mc)
tag=(borrowed or mc)+'-1.3.19'
filename='vivecraft-'+tag+'-fabric.jar'
mod_url=f'https://github.com/Vivecraft/VivecraftMod/releases/download/{tag}/{filename}'
mod_hash,mapping_hash={
    '26.3':('99c05165e7c819912a55c6c133eb75a29558a253837e9b7986d447d709172c9e',None),
    '26.2':('cb12c9a00dbe1650f5e9c185310f22b6577e3ec2e9cca22508e5f799ebf5ea9e',None),
    '26.1.2':('6b080e56f96577514ad0c5fd019a7ce05e9c971b3f3336b5f2e1b737fe63b4d3',None),
    '1.18.2':('e2341d34b2330fa882b28c45a4f2239ae74ad6a69816d70c56b8c5a3ca914daa','fc9863bf2f3e93478b24f1c71c2ce316ebd9f768f408ab3a25cd575bf31340df'),
    '1.19.2':('87d9c808b1120fa16d2993fd9d64b68fcc7b83892836252d59a7d108b983e805','0f5dc71d6d24ec0f573953d005a66b0b2e02a85cc0302231e95c5e1a681f2767'),
    '1.19.4':('afda84e28addfd53143880ac6c9f958be84b8a9b7a569e9dbbb58b6efae386fe','b50ac85a813e42b49deb127214643494dc9b434e637df737149a0a82c392e364'),
    '1.20.1':('77a2c7960f416e3a7942cbc87aee5483a9fa7793a80a29a19441074468deab62','26b60a7dac40e19609cdf095f7124a79ea426d8a84344bc8883c7210f0294799'),
    '1.20.4':('9bdbc59147c33e435b3c39cba3ba3cb90b526d8cb655ef061469e54ddc6aa46a','c2df2c16cfdbf291a748aa937c80e79dc74cf7a3ef6266891d370a0e1f03cc4f'),
    '1.20.6':('4be711dc2290157866a0232970f1858d9e2310874442f3eccce46f8325c61a5e','74cbb071d42fcc3e4cf6b3488806ccc8955a06b799926f1fe92a696cd98eccf3'),
    '1.21.1':('c082f1fe4878d9584ce44d71d3ac16736c4073497ab8d0a05a204e4f863368b7','e8bd6a4c39e235ee2dc73063558610775c72a2572fa0c6b32915b149074012a6'),
    '1.21.3':('73d7d2f3c5c5ebedd13211ffa6576b9656512834312a90f08cce4366fb0137b7','8b38ede7155762250cb41b4a10ddb75fb0d450cb299abbde70987c8c4f503890'),
    '1.21.4':('b8693a75735faa10b1a99df85fd02f2d7f287f09374a1867ca154b84e287cba0','2ca8d753e5338f78a44379567b391978ec694c08f681880f81ce76999da8ef51'),
    '1.21.5':('dbfd1fd5069aa7209e1d2a1d5804c0d923f8ca940ed16efd20ae55b56ed3f34d','20827c1b85fe6ccee6ee25ac0b3c42d28813697d60eb51faa850190ff4450764'),
    '1.21.8':('90e71dc53282a82ee7eeea53485e133497300941d18150b0c3aab147e29955e4','28c5e58cc82093327498edc7c62561b22421c8e80f51f3f90edb156b9b60262d'),
    '1.21.10':('14fc267aa525569f206a9dddec5101fe79a486160deaafc259ccfc1b24bddf17','3e62afb37aded204166ffdc23ec2eea86f5e9119f11c89d670fa7dd44e00369e'),
    '1.21.11':('b2e941b0f3c43a882e7f21d723242fec2ad0835886b70f3aef47c54a6ab6d1c6','f45b9530d0becae596fd48743e3ee1733cc2cdc69128cdb7d8d3571de163ab87')
}[borrowed or mc]
data=fetch(mod_url)
if hashlib.sha256(data).hexdigest()!=mod_hash:
    raise ValueError('Unexpected Vivecraft release')
print('Vivecraft artifact',mc,mod_hash,flush=True)
mod=root/'vivecraft.jar'
mod.write_bytes(data)
with zipfile.ZipFile(mod) as z:
    meta=json.loads(z.read('fabric.mod.json'))
    print('Official mod',meta['id'],meta['version'],meta['depends'])
    assert meta['id']=='vivecraft' and '1.3.19' in meta['version']
    for cls in ['VRState','provider/MCVR','provider/VRRenderer','VRTextureTarget']:
        z.getinfo('org/vivecraft/client_vr/'+cls+'.class')
# Minecraft 26 has readable names. The sources are translated with the lists for 1.21.11.
named=mapping_hash is None
if named: mapping_hash='f45b9530d0becae596fd48743e3ee1733cc2cdc69128cdb7d8d3571de163ab87'
listed='1.21.11' if named else mc
url=f'https://maven.fabricmc.net/net/fabricmc/intermediary/{listed}/intermediary-{listed}-v2.jar'
data=fetch(url)
if hashlib.sha256(data).hexdigest()!=mapping_hash:
    raise ValueError('Unexpected intermediary mappings')
print('Fabric mappings',listed,hashlib.sha256(data).hexdigest(),flush=True)
(root/'mapping.jar').write_bytes(data)
with zipfile.ZipFile(root/'mapping.jar') as z:
    (root/'map.tiny').write_bytes(z.read('mappings/mappings.tiny'))
if named:
    manifest=json.loads(fetch('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'))
    for step in ('version','names'):
        info=next(v for v in manifest['versions'] if v['id']==listed) if step=='version' else json.loads(data)['downloads']['client_mappings']
        data=fetch(info['url'])
        if hashlib.sha1(data).hexdigest()!=info['sha1']: raise ValueError('Unexpected names')
    (root/'names.map').write_bytes(data)
url='https://maven.fabricmc.net/net/fabricmc/tiny-remapper/0.11.2/tiny-remapper-0.11.2-fat.jar'
data=fetch(url)
if hashlib.sha256(data).hexdigest()!='0376b17b92f858956e018da672affb5485c18085db681f9547664996e82b6688':
    raise ValueError('Unexpected remapper')
(root/'remap.jar').write_bytes(data)
import subprocess
def remap(src,dst,*cp):
    dst.unlink(missing_ok=True)
    subprocess.run(['java','-jar',root/'remap.jar',src,dst,root/'map.tiny','official','intermediary',*cp],check=True)
# The same three files always give the same result. This is the slowest step of a build.
kept=os.environ.get('VOXY_REMAP')
if kept:
    digest=hashlib.sha256()
    for part in (root.parent/'client.jar',root/'map.tiny',root/'remap.jar'): digest.update(hashlib.sha256(part.read_bytes()).digest())
    kept=Path(kept if mc=='1.21.11' else kept+'-older')/(digest.hexdigest()+'.jar')
if named: shutil.copyfile(root.parent/'client.jar',root/'mc.jar')
elif kept and kept.is_file(): shutil.copyfile(kept,root/'mc.jar')
else:
    remap(root.parent/'client.jar',root/'mc.jar')
    if kept:
        kept.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(root/'mc.jar',kept)
if (root.parent/'classes/device').is_dir(): remap(root.parent/'classes/device',root/'device.jar',root.parent/'client.jar')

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
profile=json.loads(fetch(f'https://meta.fabricmc.net/v2/versions/loader/{mc}/0.20.1/profile/json'))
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
    ('' if borrowed else f'vivecraft.jar {mod_url} {mod_hash}\n'))
if named: sys.exit()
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
game=next(line.split('=')[1] for line in props.read_text().splitlines() if line.startswith('game='))
assert mapped[game]=='net/minecraft/class_310'
assert any(isinstance(k,tuple) and k[0]==game and k[2]=='(Z)V' and v=='method_1523' for k,v in mapped.items())
with props.open('a') as out:
    out.write('window='+mapped[window]+'\n')
color=next((v for k,v in mapped.items() if isinstance(k,tuple) and k[2] in ('()Lcom/mojang/blaze3d/textures/GpuTexture;','()I') and v=='method_30277'),None)
print('Intermediary bindings',mapped[window],color)
if color!='method_30277':
    raise ValueError('Changed RenderTarget.getColorTexture mapping')
