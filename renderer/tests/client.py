"""Resolve official client fixtures into the CI temp directory only."""
import hashlib
import json
from pathlib import Path
import sys
from urllib.request import urlopen
from zipfile import ZipFile

root = Path(sys.argv[1])
root.mkdir(parents=True, exist_ok=True)


def fetch(entry):
    with urlopen(entry['url'], timeout=60) as response:
        data = response.read()
    if hashlib.sha1(data).hexdigest() != entry['sha1']:
        raise ValueError('Client download did not match version metadata')
    return data


manifest = json.load(urlopen('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json', timeout=30))
version = json.loads(fetch(next(v for v in manifest['versions'] if v['id'] == '1.21.11')))
(root/'client.jar').write_bytes(fetch(version['downloads']['client']))
mapping = fetch(version['downloads']['client_mappings']).decode()
(root/'client.map').write_text(mapping)
with ZipFile(root/'client.jar') as jar:
    for name in jar.namelist():
        if 'shaders/core/position_tex' in name:
            print(name,jar.read(name).decode()[:1200])
for line in mapping.splitlines():
    if line.startswith('com.mojang.blaze3d.vertex.') and ' -> ' in line:
        print(line)
