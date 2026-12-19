"""Package only LWJGL JNI bindings. Window management and rendering stay in VoxyQuest."""
import hashlib
import io
from pathlib import Path
import sys
from urllib.request import urlopen
from zipfile import ZipFile

root, abi = Path(sys.argv[1]),sys.argv[2]
base = 'https://raw.githubusercontent.com/ZalithLauncher/ZalithLauncher2/51ad6fb6981445d9af6f782fcb96cae70f48bc89/ZalithLauncher'
with urlopen(base+'/libs/lwjgl-3.3.3-natives-release.aar',timeout=90) as response:
    data = response.read()
if hashlib.sha1(f'blob {len(data)}\0'.encode()+data).hexdigest()!='58e3999125065d78f53649d88c93cde756408bae':
    raise ValueError('Unexpected LWJGL archive')
with ZipFile(io.BytesIO(data)) as aar:
    for name in aar.namelist():
        if abi in name:
            print('Binding',name)
