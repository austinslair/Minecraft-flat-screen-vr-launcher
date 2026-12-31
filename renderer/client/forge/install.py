"""What Forge or NeoForge needs: the files, and the steps of its installer that make its game jar.

That jar has Minecraft's code in it, so it is never shipped. The headset makes it from the player's own
download, with the same official tools as on a computer. See ForgeSetup.java.
"""
import hashlib,json,time,zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import Request,urlopen

NEO='https://maven.neoforged.net/releases/net/neoforged/'
FORGE='https://maven.minecraftforge.net/net/minecraftforge/forge/'
# The installers, with the SHA-256 of each.
BUILDS={
    '1.21.1-neoforge':('21.1.269',NEO+'neoforge/21.1.269/neoforge-21.1.269-installer.jar',
        '055acc0e97ab089923f47359a3d1395e11a5e571fe152ace0af1f27745d3696c'),
    '1.20.1-neoforge':('47.1.106',NEO+'forge/1.20.1-47.1.106/forge-1.20.1-47.1.106-installer.jar',
        'c1ea1c3be532c4444004efd7f9cc71e1590d010ff44845b93effba61e3bd1526'),
    '1.21.1-forge':('52.1.24',FORGE+'1.21.1-52.1.24/forge-1.21.1-52.1.24-installer.jar',
        'ba8c148bfec57347e03f797fd1c3ef26402f0dff9ae5f290ec8800ba84e88a5f'),
    '1.20.1-forge':('47.4.32',FORGE+'1.20.1-47.4.32/forge-1.20.1-47.4.32-installer.jar',
        'bb9c8b89d6ec14ada5b9c7bd46c9465f6cda655e6dac5a9dd4ebf0d53d0c88c3'),
}
def fetch(url):
    for wait in (3,10,30,None):
        try:
            with urlopen(Request(url,headers={'User-Agent':'VoxyQuest build'}),timeout=60) as response: return response.read()
        except OSError:
            if wait is None: raise
            time.sleep(wait)
def path(name):
    """group:artifact:version[:classifier][@type] in a Maven folder."""
    name,_,kind=name.partition('@')
    group,artifact,version,*rest=name.split(':')
    return f"{group.replace('.','/')}/{artifact}/{version}/{artifact}-{version}{''.join('-'+r for r in rest)}.{kind or 'jar'}"

class Install:
    def __init__(self,target,root):
        """root is a folder laid out like the one on the headset."""
        self.target,self.root=target,root
        self.build,url,expected=BUILDS[target]
        self.files={} # Path below the root: address and SHA-256.
        kept=root/'installer.jar'
        data=kept.read_bytes() if kept.is_file() else b''
        if hashlib.sha256(data).hexdigest()!=expected: data=fetch(url)
        digest=hashlib.sha256(data).hexdigest()
        if expected and digest!=expected: raise ValueError('Unexpected installer '+digest)
        print('Installer',target,digest,flush=True)
        self.keep('installer.jar',url,data)
        jar=zipfile.ZipFile(root/'installer.jar')
        self.profile,self.version=(json.loads(jar.read(n)) for n in ('install_profile.json','version.json'))
        self.packed=[n for n in jar.namelist() if n.startswith('maven/') and not n.endswith('/')]
        wanted={}
        for lib in self.profile['libraries']+self.version['libraries']:
            art=lib['downloads']['artifact']
            if art.get('url'): wanted[art['path']]=art
            elif 'maven/'+art['path'] not in self.packed and ':client' not in lib['name']: raise ValueError('No address for '+lib['name'])
        def one(art):
            kept=root/'libraries'/art['path']
            data=kept.read_bytes() if kept.is_file() else b''
            if hashlib.sha1(data).hexdigest()!=art['sha1']: data=fetch(art['url'])
            if hashlib.sha1(data).hexdigest()!=art['sha1']: raise ValueError(art['path'])
            self.keep('libraries/'+art['path'],art['url'],data)
        with ThreadPoolExecutor(8) as pool: list(pool.map(one,wanted.values()))
        for name in self.packed: # ForgeSetup unpacks these.
            out=root/'libraries'/name[6:]
            out.parent.mkdir(parents=True,exist_ok=True)
            out.write_bytes(jar.read(name))
    def keep(self,name,url,data):
        out=self.root/name
        out.parent.mkdir(parents=True,exist_ok=True)
        out.write_bytes(data)
        self.files[name]=url,hashlib.sha256(data).hexdigest()
    def steps(self):
        """One line for each tool: its jars, main class and arguments, with tabs between. {root} stands for the folder."""
        lib=lambda name:'{root}/libraries/'+path(name)
        values={'SIDE':'client','MINECRAFT_JAR':'{root}/client.jar','ROOT':'{root}','LIBRARY_DIR':'{root}/libraries','INSTALLER':'{root}/installer.jar'}
        self.inside=[]
        for key,sides in self.profile['data'].items():
            v=sides['client']
            if v[0]=='[': v=lib(v[1:-1])
            elif v[0]=="'": v=v[1:-1]
            else:
                self.inside.append(v[1:])
                v='{root}/installer/'+v[1:]
            values[key]=v
        def fill(text):
            if text[0]=='[': return lib(text[1:-1])
            for key,v in values.items(): text=text.replace('{'+key+'}',v)
            return text
        self.values=values
        out=[]
        for step in self.profile['processors']:
            if 'client' not in step.get('sides',['client']): continue
            if 'DOWNLOAD_MOJMAPS' in step['args']: continue # The app gets that list with the other files. See names.
            jars=[step['jar'],*step['classpath']]
            with zipfile.ZipFile(self.root/'libraries'/path(step['jar'])) as z:
                main=next(l.split(':')[1].strip() for l in z.read('META-INF/MANIFEST.MF').decode().splitlines() if l.startswith('Main-Class:'))
            out.append('\t'.join([main,':'.join(lib(j) for j in jars),*(fill(a) for a in step['args'])]))
        return out
    def names(self,url,sha1):
        """Mojang's list of names, where the installer would put it."""
        data=fetch(url)
        if hashlib.sha1(data).hexdigest()!=sha1: raise ValueError('Unexpected names')
        self.keep(self.values['MOJMAPS'][7:],url,data)
    def arguments(self):
        """Options for Java, and for the loader."""
        name=self.version['id']
        def fill(text):
            return text.replace('${library_directory}','{root}/libraries').replace('${classpath_separator}',':').replace('${version_name}',name)
        jvm=[fill(a) for a in self.version['arguments']['jvm']]
        return jvm,list(self.version['arguments']['game'])
