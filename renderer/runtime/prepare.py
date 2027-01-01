"""Build an isolated Java runtime payload. Never bundle a Minecraft jar."""
import hashlib
import json
import sys
import tarfile
import time
from pathlib import Path
from urllib.request import urlopen
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(sys.argv[1])
root.mkdir(parents=True, exist_ok=True)
assets = root/'assets'
assets.mkdir(exist_ok=True)
revision = '51ad6fb6981445d9af6f782fcb96cae70f48bc89'
source = f'https://raw.githubusercontent.com/ZalithLauncher/ZalithLauncher2/{revision}/ZalithLauncher/src/main/assets/runtimes/jre-21'

def get(url):
    """A busy server says so with 429 or 5xx, and mostly answers a few seconds later."""
    for wait in (3, 10, 30, 60, None):
        try:
            with urlopen(url, timeout=90) as response:
                return response.read()
        except OSError as failure: # HTTPError and URLError are both one.
            code = getattr(failure, 'code', 503)
            if wait is None or code != 429 and code < 500:
                raise
            print(f'Download failed ({failure}), again in {wait} s', flush=True)
            time.sleep(wait)

mc_version = sys.argv[4] if len(sys.argv)>4 and sys.argv[3]=='client' else '1.21.11'
arch = {'arm64-v8a': ('bin-arm64','b6174af74965ebccd496861deef87aa0bf98181a'),
        'x86_64': ('bin-x86_64','9fe02ecc527e3def905a054bd6f774117d283a8a')}[sys.argv[2]]
# Every version runs on the one Java runtime packed with 1.21.11.
for part, expected in [('universal','8fed1cf274f148fd100017980aba11eb01389f9d'),
                       arch] if mc_version=='1.21.11' else []:
    data = get(f'{source}/{part}.tar.xz')
    if hashlib.sha1(f'blob {len(data)}\0'.encode()+data).hexdigest() != expected:
        raise ValueError('Unexpected Java runtime archive')
    archive = root/(part+'.tar.xz')
    archive.write_bytes(data)
    with tarfile.open(archive) as tar:
        tar.extractall(root/'jre', filter='data')

jre = root/'jre'
if mc_version=='1.21.11':
    print((jre/'release').read_text()[:300])
    if not (jre/'lib/server/libjvm.so').is_file() or not (jre/'lib/modules').is_file():
        raise ValueError('Missing Java runtime')
    with ZipFile(assets/'runtime.zip','w',ZIP_DEFLATED) as z:
        for path in sorted(jre.rglob('*')):
            if path.is_file():
                z.write(path, path.relative_to(jre))

# Minecraft 26 needs Java 25, which the others do not start with. A zip without compression
# inside of XZ is half the size of a plain zip, and packing it takes over a minute, so it is kept.
def newer():
    import lzma, os, shutil
    pin = '8b4ce4466a736f1afb8d5d3b0d28434a0df23f1f'
    kept = Path(os.environ.get('VOXY_RUNTIME', root/'java25'))/(sys.argv[2]+'-'+pin[:8]+'.xz')
    if not kept.is_file():
        for part, expected in [('universal','7058e8e832f6e08175fad022a2580fdaf7f700ae'),
                {'arm64-v8a': ('bin-arm64','3f0515c4c9170e3f3534f55c8e85d20da2a1eba8'),
                 'x86_64': ('bin-x86_64','914ceec99a61f13d47e3f4fe076e2fc9b423c856')}[sys.argv[2]]]:
            data = get(source.replace(revision,pin).replace('jre-21','jre-25')+f'/{part}.tar.xz')
            if hashlib.sha1(f'blob {len(data)}\0'.encode()+data).hexdigest() != expected:
                raise ValueError('Unexpected Java 25 runtime archive')
            archive = root/(part+'25.tar.xz')
            archive.write_bytes(data)
            with tarfile.open(archive) as tar:
                tar.extractall(root/'jre25', filter='data')
        if not (root/'jre25/lib/server/libjvm.so').is_file() or not (root/'jre25/lib/modules').is_file():
            raise ValueError('Missing Java 25 runtime')
        kept.parent.mkdir(parents=True, exist_ok=True)
        part = kept.with_suffix(f'.part{os.getpid()}') # Two versions are built side by side.
        filters = [{'id': lzma.FILTER_LZMA2, 'preset': 6, 'dict_size': 1<<25}]
        # In two steps: Java cannot read a stored zip that was written without going back.
        plain = root/'java25.zip'
        with ZipFile(plain, 'w') as z:
            for path in sorted((root/'jre25').rglob('*')):
                # Only a compiler reads that file.
                if path.is_file() and path.name!='ct.sym': z.write(path, path.relative_to(root/'jre25'))
        with plain.open('rb') as data, lzma.open(part, 'wb', filters=filters) as out: shutil.copyfileobj(data, out, 1<<20)
        plain.unlink()
        part.replace(kept)
    shutil.copyfile(kept, assets/'runtime25.xz')

# These draw with Minecraft's own OpenGL. See renderer/client/classic.py.
classic = ('1.18.2','1.19.2','1.19.4','1.20.1','1.20.4','1.20.6','1.21.1','1.21.3','1.21.4','1.21.5')
# These come with readable names, and need Java 25. See renderer/client/named.py.
named = ('26.1.2','26.2','26.3','26.4.1')
if mc_version not in ('1.21.11','1.21.10','1.21.8',*classic,*named):
    raise ValueError('Unsupported GPU profile '+mc_version)
if mc_version in named or sys.argv[5:]==['newer']: newer() # Forge and NeoForge as well.
manifest = json.loads(get('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'))
entry = next(v for v in manifest['versions'] if v['id']==mc_version)
def verified(info):
    data = get(info['url'])
    if hashlib.sha1(data).hexdigest()!=info['sha1']:
        raise ValueError('Unexpected client metadata or jar')
    return data
version = json.loads(verified(entry))
client = version['downloads']['client']
jar = verified(client)
(root/'client.jar').write_bytes(jar)
(assets/'client.txt').write_text(client['url']+'\n'+hashlib.sha256(jar).hexdigest()+'\n')

if mc_version in (*classic,*named):
    # The app has one set of native LWJGL and JNA libraries. Use their Java halves everywhere.
    native = lambda lib: lib['name'].startswith(('org.lwjgl:','net.java.dev.jna:'))
    newest = json.loads(verified(next(v for v in manifest['versions'] if v['id']=='1.21.11')))
    version['libraries'] = [l for l in version['libraries'] if not native(l)]+[l for l in newest['libraries'] if native(l)]

# Only pure Java dependencies. The ARM and x86 runtime checks must never
# attempt to link the Mojang desktop native binaries.
from concurrent.futures import ThreadPoolExecutor
libraries = root/'libraries'
libraries.mkdir(exist_ok=True)
def resolve(lib):
    # Fabric supplies its own matching ASM set. Knot rejects duplicate classes.
    if mc_version!="1.21.11" and lib["name"].startswith("org.ow2.asm:"): return None
    item = lib.get('downloads',{}).get('artifact')
    # Unix-common contains the Java interfaces used even by the local server.
    # Exclude classified transports carrying desktop JNI implementations.
    unix_api = lib['name'].split(':')[:2] == ['io.netty','netty-transport-native-unix-common'] and len(lib['name'].split(':'))==3
    if not item or 'natives-' in lib['name'] or ('transport-native-' in lib['name'] and not unix_api):
        return None
    name = Path(item['path']).name
    data = verified(item)
    (libraries/name).write_bytes(data)
    return f"{name} {item['url']} {hashlib.sha256(data).hexdigest()}"

with ThreadPoolExecutor(6) as pool:
    # Mojang's list for 1.18.2 names some files again for their desktop half. The app takes each name once.
    lines = list(dict.fromkeys(filter(None,pool.map(resolve,version['libraries']))))
if len({line.split()[0] for line in lines})!=len(lines): raise ValueError('Two different libraries with one name')
(assets/'libraries.txt').write_text('\n'.join(lines)+'\n')
print('Java dependencies',len(lines))
if 'client' in sys.argv[3:] and mc_version=='1.21.11':
    with ZipFile(next(libraries.glob('netty-transport-native-unix-common-*.jar'))) as unix:
        assert 'io/netty/channel/unix/UnixChannel.class' in unix.namelist()
        assert not any(n.endswith(('.so','.dll','.dylib')) for n in unix.namelist())

mapping = '' if mc_version in named else verified(version['downloads']['client_mappings']).decode()
(root/'client.map').write_text(mapping)
symbols = {}
classes = {'net.minecraft.SharedConstants':'version',
           'net.minecraft.server.Bootstrap':'bootstrap',
           'net.minecraft.core.registries.BuiltInRegistries':'registries',
           'net.minecraft.client.Minecraft':'game',
           'com.mojang.blaze3d.platform.Window':'window',
           'net.minecraft.client.gui.screens.TitleScreen':'title'}
wanted = {'version':'tryDetectVersion()', 'bootstrap':'bootStrap()', 'registries':'BLOCK'}
current = None
for line in mapping.splitlines():
    if line.endswith(':') and not line.startswith(' ') and ' -> ' in line:
        name, target = line[:-1].split(' -> ')
        current = classes.get(name)
        if current:
            symbols[current] = target
    elif current in wanted and ' -> ' in line:
        left, target = line.split(' -> ')
        if left.split()[-1].split(':')[0] == wanted[current]:
            symbols[current+'Member'] = target
if mc_version in named:
    symbols = {**{v:k for k,v in classes.items()},**{k+'Member':v.split('(')[0] for k,v in wanted.items()}}
# The registries moved to a class of their own in 1.19.3.
assert len(symbols)==len(classes)+len(wanted)-(2 if mc_version in ('1.18.2','1.19.2') else 0), symbols
# Continuation lines in JAR manifests begin with one extra space.
paths = ['libraries/'+line.split()[0] for line in lines]
(root/'client.mf').write_text('Class-Path: '+' \n '.join(paths)+'\n')

# Keep the world generator bindings scoped to the signed 1.21.11 client.
types = {'VanillaRegistries','WorldPresets','WorldDimensions','ChunkGenerator','NoiseGeneratorSettings',
         'HolderGetter$Provider','HolderLookup$Provider','LevelHeightAccessor','RandomState',
         'NoiseColumn','BlockBehaviour$BlockStateBase','ResourceKey'}
for line in mapping.splitlines():
    if line.endswith(':') and not line.startswith(' ') and ' -> ' in line:
        name, target = line[:-1].split(' -> ')
        key = name.split('.')[-1]
        if key in types and name.startswith('net.minecraft.'):
            symbols[key] = target
if mc_version in named:
    symbols['named']='true'
if mc_version=='1.21.11':
    assert types <= symbols.keys()
symbols['minecraftVersion']=mc_version
if mc_version in classic:
    symbols['classic']='true'
if 'client' in sys.argv[3:]:
    index=version['assetIndex']
    data=verified(index)
    symbols['assetIndex']=index['id']
    (assets/'index.txt').write_text(index['id']+'\n'+index['url']+'\n'+hashlib.sha256(data).hexdigest()+'\n')
    # Include the event registry and menu click. The rest of the OGG files
    # load from the verified index on demand, on Minecraft's sound workers.
    hashes={info['hash'] for name,info in json.loads(data)['objects'].items()
            if not name.startswith(('minecraft/sounds/','minecraft/lang/'))
            or name=='minecraft/sounds/random/click.ogg'}
    def object_line(digest):
        key=digest[:2]+'/'+digest
        url='https://resources.download.minecraft.net/'+key
        blob=verified({'url':url,'sha1':digest})
        return key+' '+url+' '+hashlib.sha256(blob).hexdigest()
    with ThreadPoolExecutor(6) as pool:
        (assets/'objects.txt').write_text(''.join(line+'\n' for line in pool.map(object_line,sorted(hashes))))
    print('Startup assets',len(hashes))
(root/'client.properties').write_text(''.join(f'{k}={v}\n' for k,v in symbols.items()))
