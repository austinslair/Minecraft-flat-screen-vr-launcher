"""Build an isolated Java 21 runtime payload. Never bundle a Minecraft jar."""
import hashlib
import json
import sys
import tarfile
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
    with urlopen(url, timeout=90) as response:
        return response.read()

arch = {'arm64-v8a': ('bin-arm64','b6174af74965ebccd496861deef87aa0bf98181a'),
        'x86_64': ('bin-x86_64','9fe02ecc527e3def905a054bd6f774117d283a8a')}[sys.argv[2]]
for part, expected in [('universal','8fed1cf274f148fd100017980aba11eb01389f9d'),
                       arch]:
    data = get(f'{source}/{part}.tar.xz')
    if hashlib.sha1(f'blob {len(data)}\0'.encode()+data).hexdigest() != expected:
        raise ValueError('Unexpected Java runtime archive')
    archive = root/(part+'.tar.xz')
    archive.write_bytes(data)
    with tarfile.open(archive) as tar:
        tar.extractall(root/'jre', filter='data')

jre = root/'jre'
print((jre/'release').read_text()[:300])
if not (jre/'lib/server/libjvm.so').is_file() or not (jre/'lib/modules').is_file():
    raise ValueError('Missing Java runtime')
with ZipFile(assets/'runtime.zip','w',ZIP_DEFLATED) as z:
    for path in sorted(jre.rglob('*')):
        if path.is_file():
            z.write(path, path.relative_to(jre))

manifest = json.loads(get('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'))
entry = next(v for v in manifest['versions'] if v['id']=='1.21.11')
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
