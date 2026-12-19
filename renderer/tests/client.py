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
# Compile against the original signed client, without repackaging game code.
import concurrent.futures
classes = {}
members = {}
current = ''
for line in mapping.splitlines():
    if not line.startswith(' ') and line.endswith(':') and ' -> ' in line:
        current, name = line[:-1].split(' -> ')
        classes[current] = name
    elif current.startswith('com.mojang.blaze3d.vertex.') and ' -> ' in line:
        left,right = line.split(' -> ')
        members[current,left.split()[-1].split(')')[0]] = right

def vertex(c):
    return 'com.mojang.blaze3d.vertex.' + c

def method(c, name):
    return members[vertex(c), name]

def cls(c):
    return classes[vertex(c)].replace('$','.')

# Mapped names come only from the pinned official client metadata.
src = f"""
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import dev.voxyquest.bridge.MeshBridge;
import dev.voxyquest.bridge.BlockSection;
public class Vanilla {{
    public static void main(String[] args) throws Exception {{
        BlockSection island=new BlockSection();
        ByteBuffer packed=island.vertices();
        try (var storage = new {cls('ByteBufferBuilder')}(packed.remaining()+4096)) {{
            var chunk = new {cls('BufferBuilder')}(storage,
                {cls('VertexFormat$Mode')}.{method('VertexFormat$Mode','QUADS')},
                {cls('DefaultVertexFormat')}.{method('DefaultVertexFormat','BLOCK')});
            island.emit((x,y,z,u,v,light,nx,ny,nz)->{{
                chunk.{method('BufferBuilder','addVertex(float,float,float')}(x,y,z);
                chunk.{method('BufferBuilder','setColor(int,int,int,int')}(255,255,255,255);
                chunk.{method('BufferBuilder','setUv(float,float')}(u,v);
                chunk.{method('BufferBuilder','setUv2(int,int')}(light,224);
                chunk.{method('BufferBuilder','setNormal(float,float,float')}(nx,ny,nz);
            }});
            try(var mesh=chunk.{method('BufferBuilder','buildOrThrow(')}()) {{
                ByteBuffer data=mesh.{method('MeshData','vertexBuffer(')}().slice();
                if(data.remaining()!=packed.remaining() || data.remaining()<128*100)
                    throw new AssertionError("BLOCK stride or face count");
                for(int j=0;j<data.remaining();j++)
                    if(j%32!=31 && packed.get(j)!=data.get(j))
                        throw new AssertionError("BLOCK byte mismatch at "+j);
                MeshBridge.verifySection(data,BlockSection.atlas());
                System.out.println("Matched vanilla BLOCK layout for "+data.remaining()/128+" quads");
            }}
        }}
        try (var storage = new {cls('ByteBufferBuilder')}(2048)) {{
            var b = new {cls('BufferBuilder')}(storage,
                {cls('VertexFormat$Mode')}.{method('VertexFormat$Mode','QUADS')},
                {cls('DefaultVertexFormat')}.{method('DefaultVertexFormat','POSITION_TEX_COLOR')});
            for(int i : new int[]{{0,1,3,2}}) {{
                float x=i&1, y=i>>1;
                b.{method('BufferBuilder','addVertex(float,float,float')}(x*2-1,y*2-1,0);
                b.{method('BufferBuilder','setUv(float,float')}(x,y);
                b.{method('BufferBuilder','setColor(int,int,int,int')}(255,128,255,255);
            }}
            try(var mesh=b.{method('BufferBuilder','buildOrThrow(')}()) {{
                ByteBuffer v=mesh.{method('MeshData','vertexBuffer(')}();
                if(v.remaining()!=96 || !v.isDirect()) throw new AssertionError("unexpected vertex layout");
                ByteBuffer rgba=ByteBuffer.allocateDirect(16).order(ByteOrder.BIG_ENDIAN);
                rgba.putInt(0xff0000ff).putInt(0x00ff00ff).putInt(0x0000ffff).putInt(0xffffff00).flip();
                MeshBridge.verify(v,rgba, args[1],args[2]);
                System.out.println("Java Edition 1.21.11 BufferBuilder to GLES pixel test passed");
            }}
        }}
    }}
}}
"""
(root/'Vanilla.java').write_text(src)
with ZipFile(root/'client.jar') as jar:
    for stage in ['vsh','fsh']:
        name='position_tex_color.'+stage
        (root/name).write_bytes(jar.read('assets/minecraft/shaders/core/'+name))

def library(lib):
    artifact = lib.get('downloads',{}).get('artifact')
    if not artifact:
        return
    if 'natives-' in lib['name'] and not lib['name'].endswith(':natives-linux'):
        return
    (root / Path(artifact['path']).name).write_bytes(fetch(artifact))

with concurrent.futures.ThreadPoolExecutor(6) as pool:
    list(pool.map(library, version['libraries']))

# The title smoke test runs in an isolated game directory with no user files.
index = version['assetIndex']
indices = root/'assets'/'indexes'
indices.mkdir(parents=True, exist_ok=True)
# Only advertise resources available in this temporary, silent English profile.
assets = json.loads(fetch(index))
assets['objects'] = {name: obj for name, obj in assets['objects'].items()
                     if not name.startswith(('minecraft/sounds/', 'minecraft/lang/'))
                     and name != 'minecraft/sounds.json'}

def resolve_object(digest):
    key = digest[:2] + '/' + digest
    target = root/'assets'/'objects'/key
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(fetch({'url': 'https://resources.download.minecraft.net/'+key,
                              'sha1': digest}))

with concurrent.futures.ThreadPoolExecutor(6) as pool:
    list(pool.map(resolve_object, {obj['hash'] for obj in assets['objects'].values()}))
(indices/(index['id']+'.json')).write_text(json.dumps(assets))
(root/'asset-id').write_text(index['id'])

client = 'net.minecraft.client.Minecraft'
title = 'net.minecraft.client.gui.screens.TitleScreen'
symbols = {'client': classes[client], 'title': classes[title], 'demo': classes['net.minecraft.client.gui.screens.DemoIntroScreen']}
for line in mapping.splitlines():
    if not line.startswith(' ') and line.endswith(':') and ' -> ' in line:
        current = line.split(' -> ')[0]
    elif current == 'net.minecraft.world.entity.Entity' and ' -> ' in line:
        left,right = line.split(' -> ')
        token = left.split()[-1].split(':')[0]
        if token in ('getX()', 'getY()', 'getZ()'):
            symbols[token[:-2]]=right
    elif current in (client, 'com.mojang.blaze3d.pipeline.RenderTarget',
                     'com.mojang.blaze3d.opengl.GlTexture') and ' -> ' in line:
        left, right = line.split(' -> ')
        token = left.split()[-1].split(':')[0]
        if token in ('getInstance()', 'screen', 'level', 'player', 'getOverlay()', 'stop()', 'getMainRenderTarget()',
                     'getColorTexture()', 'glId()'):
            symbols[token.rstrip('()')] = right
for key in ('getX','getY','getZ','level','player','getInstance', 'screen', 'getOverlay', 'stop', 'getMainRenderTarget', 'getColorTexture', 'glId'):
    if key not in symbols:
        raise ValueError('Missing client symbol '+key)

chunk = 'net.minecraft.client.renderer.chunk.'
symbols.update(compiler=classes[chunk+'SectionCompiler'], result=classes[chunk+'SectionCompiler$Results'],
               layer=classes[chunk+'ChunkSectionLayer'], atlas=classes['net.minecraft.client.renderer.texture.TextureAtlas'])
wanted = {
    'net.minecraft.core.SectionPos': ['x()', 'y()', 'z()'],
    chunk+'SectionCompiler': ['compile('],
    chunk+'SectionCompiler$Results': ['renderedLayers'],
    chunk+'ChunkSectionLayer': ['SOLID','CUTOUT'],
    vertex('MeshData'): ['vertexBuffer()'],
    client: ['getTextureManager()'],
    'net.minecraft.client.renderer.texture.TextureManager': ['getTexture('],
    'net.minecraft.client.renderer.texture.TextureAtlas': ['LOCATION_BLOCKS'],
    'net.minecraft.client.renderer.texture.AbstractTexture': ['getTexture()'],
}
for line in mapping.splitlines():
    if not line.startswith(' ') and line.endswith(':') and ' -> ' in line:
        current = line.split(' -> ')[0]
    elif current in wanted and ' -> ' in line:
        left,right = line.split(' -> ')
        token = left.split()[-1].split(':')[0]
        for prefix in wanted[current]:
            if token.startswith(prefix):
                symbols['lookup' if prefix=='getTexture(' else prefix.split('(')[0]] = right
for keys in wanted.values():
    for key in keys:
        assert key.split('(')[0] in symbols, key
(root/'client.properties').write_text(''.join(f'{k}={v}\n' for k,v in symbols.items()))
