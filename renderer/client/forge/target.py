"""Turns the classic profile of a Minecraft version into one for Forge or NeoForge. See classic.py.

Fabric calls Minecraft's classes and members by numbers. NeoForge and Forge 1.21.1 use Mojang's
names. In 1.20.1 only the classes have those, and the members have the numbers of Forge.
"""
import hashlib,json,re,shutil,sys,zipfile
from pathlib import Path
sys.path[:0]=[str(Path(__file__).parent),str(Path(__file__).parent.parent)]
from install import Install,fetch
from names import Names
from hooks import real
from settings import settings
from versions import INTERMEDIARY,TARGETS

ASM={'asm':'6f3828a215c920059a5efa2fb55c233d6c54ec5cadca99ce1b1bdd10077c7ddd',
    'asm-commons':'c2319e014ce7199f2b7f7d56d6bb991863168c3f4b6cd6c9f542a4937ef7ef88',
    'asm-tree':'0f3555096b720b820bbacab0b515589bee0200bee099bda14c561738ae837ba1'}
class Forge:
    def __init__(self,target,dst,run):
        self.target,self.dst=target,dst
        self.version,self.loader=target.split('-')
        self.number=tuple(map(int,self.version.split('.')))
        # Until 1.20.4 Forge numbers the members. NeoForge was the same until 1.20.1.
        self.numbered=self.number<(1,20,5) if self.loader=='forge' else self.number<(1,20,2)
        self.plain,self.state={},{}
        root=self.root=dst/'forge'
        root.mkdir(exist_ok=True)
        shutil.copyfile(dst/'client.jar',root/'client.jar')
        install=self.install=Install(target,root)
        self.steps=install.steps()
        for v in json.loads(fetch('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'))['versions']:
            if v['id']==self.version: names=json.loads(fetch(v['url']))['downloads']['client_mappings']
        install.names(names['url'],names['sha1'])
        with zipfile.ZipFile(root/'installer.jar') as jar:
            for name in install.inside:
                out=root/'installer'/name
                out.parent.mkdir(parents=True,exist_ok=True)
                out.write_bytes(jar.read(name))
        # The same steps the headset takes.
        done=root/'done'
        for step in [] if done.is_file() and done.read_text()=='\n'.join(self.steps) else self.steps:
            main,cp,*args=step.replace('{root}',str(root.resolve())).split('\t')
            run('java','-Xmx1500m','-cp',cp,main,*args,stdout=(dst/'install.log').open('a'))
        done.write_text('\n'.join(self.steps))
        place=lambda key:root/install.values[key][7:]
        self.jars=[place('PATCHED')]+[place(k) for k in ('MC_SRG','MC_EXTRA') if k in install.values]
        for key,name in install.values.items():
            if key+'_SHA' in install.values and place(key).is_file() and hashlib.sha1(place(key).read_bytes()).hexdigest()!=install.values[key+'_SHA'] and key!='MOJMAPS':
                raise ValueError('The installer made another '+key)
        # The universal jar has the classes of the loader's own API.
        self.jars+=[p for p in (root/'libraries').rglob('*-universal.jar')]
        self.names=self.read(place('MOJMAPS').read_text(),place('MERGED_MAPPINGS').read_text() if self.numbered else None)
        file,digest=TARGETS[target][3:]
        self.vivecraft='https://cdn.modrinth.com/data/wGoQDPN5/versions/'+file
        data=fetch(self.vivecraft)
        if hashlib.sha256(data).hexdigest()!=digest: raise ValueError('Unexpected Vivecraft release')
        (dst/'vivecraft').mkdir(exist_ok=True)
        (dst/'vivecraft/vivecraft.jar').write_bytes(data)
    def read(self,official,merged):
        data=fetch(f'https://maven.fabricmc.net/net/fabricmc/intermediary/{self.version}/intermediary-{self.version}-v2.jar')
        if hashlib.sha256(data).hexdigest()!=INTERMEDIARY[self.version]: raise ValueError('Unexpected intermediary mappings')
        kept=self.dst/'mapping.jar'
        kept.write_bytes(data)
        with zipfile.ZipFile(kept) as jar: tiny=jar.read('mappings/mappings.tiny').decode()
        names=Names(official,tiny,{},{})
        self.shared=self.twice(names,tiny)
        if merged:
            numbers={}
            for line in merged.splitlines()[1:]:
                part=line.split()
                if line[0]!='\t': owner=part[0]
                elif line[1]!='\t': numbers[owner,part[0],part[1] if len(part)==3 else '']=part[-1]
            names.members={}
            for raw in tiny.splitlines():
                part=raw.lstrip('\t').split('\t')
                if part[0]=='c': owner=part[1]
                elif part[0] in ('m','f') and len(part)>3:
                    found=numbers.get((owner,part[2],part[1] if part[0]=='m' else ''))
                    # A record's field and its getter share a number with Fabric, but not with Forge. The hooks only call.
                    if found and (part[0]=='m' and part[3].startswith('comp_') or part[3] not in names.members): names.members[part[3]]=found
            # Mojang did not hide the names of these. Until 1.19.4 Forge numbered them all the same.
            for (owner,name,_),found in numbers.items():
                if owner in ('com/mojang/blaze3d/systems/RenderSystem','com/mojang/blaze3d/platform/GlStateManager','com/mojang/blaze3d/platform/GLX') and name in self.PLAIN and found!=name: self.plain[name]=found
            self.state={name+args:found+args for (owner,name,args),found in numbers.items() if owner=='com/mojang/blaze3d/platform/GlStateManager' and args}
        return names
    def twice(self,names,tiny):
        """Methods whose readable name another one of the same class has too, with their arguments. Numbers never repeat."""
        letters={}
        groups={}
        for raw in tiny.splitlines():
            part=raw.lstrip('\t').split('\t')
            if part[0]=='c':
                owner=part[2]
                letters[part[1]]=part[2]
            elif part[0]=='m' and len(part)>3 and part[3] in names.members: groups.setdefault((owner,names.members[part[3]]),{})[part[3]]=part[1]
        readable=lambda desc:re.sub(r'L([^;]+);',lambda m:'L'+letters.get(m[1],m[1])+';',desc)
        return {number:readable(desc) for all in groups.values() if len(all)>1 for number,desc in all.items()}
    def exact(self,text,name):
        """A hook that asks for one of those by name asks for its arguments as well."""
        def check(m):
            # Forge adds a second way to draw particles. The old one only calls it.
            if m[2]=='method_3049': return f'({m[0]} && desc.contains("/Frustum;"))'
            if m[2] not in self.shared: return m[0]
            before=text[:m.start()]
            kind=r'visitMethodInsn\(int \w+,String \w+,String call,String (\w+)' if m[1]=='call' else r'MethodVisitor visitMethod\(int \w+,String method,String (\w+)'
            found=re.findall(kind,before)
            if not found: raise ValueError(f'{name}: {m[0]} is the name of several methods')
            print('One of several:',name,m[2],self.names.members[m[2]],self.shared[m[2]])
            return f'({m[0]} && {found[-1]}.equals("{self.shared[m[2]]}"))'
        return re.sub(r'\b(\w+)\.equals\("(method_\d+)"\)',check,text)
    PLAIN=('_glGenBuffers','_glGenVertexArrays','glDeleteBuffers','glDeleteVertexArrays','limitDisplayFPS','initRenderer','_initGlfw')
    plain,state={},{}
    def numbers(self,text):
        """Also the names that only Forge replaced, where the hooks or their list ask for them."""
        for name,number in self.plain.items(): text=text.replace(f'"{name}"',f'"{number}"').replace(f'.{name} ',f'.{number} ')
        return text
    MOVES=(('dev.voxyquest.runtime.QuestLoop','dev.voxyquest.vivecraft.QuestLoop'),('dev/voxyquest/runtime/QuestLoop','dev/voxyquest/vivecraft/QuestLoop'),
        ('endsWith("KnotClassLoader")','endsWith("TransformingClassLoader")'))
    def translate(self,text,name=''):
        """The runtime package belongs to a library here, which cannot see the game. QuestLoop can."""
        for old,new in self.MOVES: text=text.replace(old,new)
        if name=='QuestLoop.java': text=text.replace('package dev.voxyquest.runtime;','package dev.voxyquest.vivecraft;\nimport dev.voxyquest.runtime.*;').replace('import dev.voxyquest.vivecraft.*;\n','')
        # QuestLoop is no longer their neighbour.
        if name in ('Gles.java','ClientEntry.java','ClientPlatform.java','Preload.java','Warmup.java','Workers.java','FilePicker.java','Classic.java','ModHooks.java'):
            text=re.sub(r'^    (?=(?:volatile |final )*static (?!\{))','    public ',text,flags=re.M)
        if not self.numbered and name in ('VivecraftHooks.java','ClientPlatform.java','FilePicker.java','Preload.java'): text=self.exact(text,name)
        # The only name there that Mojang did not hide, so the lists do not have it. Forge changed it as well.
        if self.numbered and name=='OpenSky.java': text=text.replace('.computeFluid(','.m_183538_(')
        # A class only finds files of its own module, but its loader knows all mods.
        text=re.sub(r'(\w+)\.class\.getResource\("/net/',r'\1.class.getClassLoader().getResource("net/',text)
        # Its own ASM stays, only the game's names change.
        keep='jdk.internal.org.objectweb.asm'
        if name in ('','VivecraftHooks.java','ClientPlatform.java'): text=self.numbers(text)
        if name=='ModHooks.java': text=re.sub(r'Map\.entry\("(\w+\([A-Z]*\)V)"',lambda m:f'Map.entry("{self.state.get(m[1],m[1])}"',text)
        return self.names.translate(text.replace(keep,'jdk\0asm')).replace('jdk\0asm',keep)
    def check(self,run,runtime,game):
        """Every hook has to land where it does with Fabric. hooks-*.txt is what HookCheck says there."""
        agent='--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED'
        out=self.dst/'check'
        out.mkdir(exist_ok=True)
        cp=f'{runtime}:{self.dst}/libraries/*'
        run('javac',agent,'-proc:none','-cp',cp,'-d',out,Path(__file__).parent/'HookCheck.java')
        with (self.dst/'hooks.txt').open('w') as said:
            run('java',agent,f'-Dvoxy.openSky={str(self.number>=(1,19,3)).lower()}','-cp',f'{out}:{cp}','dev.voxyquest.runtime.HookCheck',self.names.classes['net/minecraft/class_1041'],'forge',
                *self.jars,self.dst/'vivecraft/vivecraft.jar',stdout=said)
        # How often one is in a method may differ, and what a lambda is called, as javac and Mojang's tools write a return in different ways.
        read=lambda text:{l.rsplit(' ',1)[0] for l in re.sub(r'\.lambda\$\S+ ','.lambda ',text).splitlines() if not l.rsplit(' ',1)[0].endswith(('changed','refused'))}
        listed=self.translate((Path(__file__).parent/f'hooks-{self.version}.txt').read_text())
        if self.version=='1.18.2': listed=listed.replace('.m_205205_ ','.doLoadLevel ') # Forge's own name for it.
        fabric=read(listed)
        ours=read((self.dst/'hooks.txt').read_text())
        real((self.dst/'hooks.txt').read_text(),runtime,game)
        window='com/mojang/blaze3d/platform/Window.<init> ClientPlatform.create'
        handed=[h for h in ours if h.endswith('/client/loading/NoVizFallback.lambda ClientPlatform.create')]
        first=self.numbers('com/mojang/blaze3d/platform/GLX._initGlfw ClientEntry.initializePlatform')
        missing,more=fabric-ours-{window},ours-fabric-{*handed,first}
        # NeoForge 1.21.5 lets the game make its window itself.
        if missing or more or len(handed)!=1 and window not in ours or first not in ours: raise ValueError(f'Hooks differ from Fabric. Missing {missing}, more {more}, window {handed}')
        print('Same',len(fabric),'hooks as Fabric')
    def asm(self,run):
        """See MoveAsm.java."""
        kept,out=self.dst/'asm',self.dst/'asm/moved'
        shutil.rmtree(out,ignore_errors=True)
        out.mkdir(parents=True)
        for name,digest in ASM.items():
            jar=kept/(name+'.jar')
            if not jar.is_file(): jar.write_bytes(fetch(f'https://repo1.maven.org/maven2/org/ow2/asm/{name}/9.9.1/{name}-9.9.1.jar'))
            if hashlib.sha256(jar.read_bytes()).hexdigest()!=digest:
                jar.unlink()
                raise ValueError('Unexpected '+name)
        cp=':'.join(str(kept/(name+'.jar')) for name in ASM)
        run('javac','-proc:none','-cp',cp,'-d',kept,Path(__file__).parent/'MoveAsm.java')
        run('java','-cp',f'{kept}:{cp}','MoveAsm',kept/'asm.jar',out)
        return out
    def finish(self,run,runtime,game):
        """Writes the lists for the headset, and packs what is ours."""
        dst,assets,install=self.dst,self.dst/'assets',self.install
        self.check(run,runtime,game)
        artifact=lambda name:re.sub(r'-\d.*$','',name)
        from install import path
        brought={artifact(Path(path(lib['name'])).name) for lib in install.version['libraries']}
        # A library in two versions is two modules with one name. The loader's own goes first.
        plain=[l for l in (assets/'libraries.txt').read_text().splitlines() if artifact(l.split()[0]) not in brought]
        (assets/'libraries.txt').write_text('\n'.join(plain)+'\n')
        jvm,arguments=install.arguments()
        flags=[]
        for i,flag in enumerate(jvm):
            if flag=='-p': flags.append('--module-path='+jvm[i+1])
            elif flag.startswith('--add-'): flags.append(flag+'='+jvm[i+1])
            elif flag.startswith('-DmergeModules'): flags.append('-DmergeModules='+','.join(l.split()[0] for l in plain if l.startswith('jna-')))
            elif flag.startswith('-D'): flags.append(flag)
        # The java program may start a class that its module keeps to itself. This app starts it as any other caller.
        if self.version=='1.18.2': flags.append('--add-exports=cpw.mods.bootstraplauncher/cpw.mods.bootstraplauncher=ALL-UNNAMED')
        (assets/'jvm.txt').write_text('\n'.join(flags)+'\n')
        (assets/'fabric.txt').write_text(''.join(f'{name} {url} {digest}\n' for name,(url,digest) in install.files.items())
            +f'vivecraft.jar {self.vivecraft} {TARGETS[self.target][4]}\n')
        wanted=['libraries/'+l.split()[0] for l in plain]
        for lib in install.version['libraries']:
            name='libraries/'+path(lib['name'])
            if name not in wanted: wanted.append(name)
        extra=dst/'extra'
        shutil.rmtree(extra,ignore_errors=True)
        extra.mkdir()
        (extra/'install.txt').write_text('\n'.join(self.steps)+'\n')
        (extra/'classpath.txt').write_text('\n'.join([*wanted,'voxyquest-runtime.jar'])+'\n')
        (extra/'fml.txt').write_text(settings(sorted((self.root/'libraries').rglob('*loader*.jar'))))
        ahead=Path(__file__).parent/f'classes-{self.target}.txt' # What a start without mods loads. See Preload.
        shutil.copyfile(ahead,extra/'classes.txt') if ahead.is_file() else (extra/'classes.txt').write_text('')
        finder=self.loader=='forge' and self.number>=(1,20,4) # It no longer looks in a Maven folder.
        if finder:
            service=extra/'META-INF/services/net.minecraftforge.forgespi.locating.IModLocator'
            service.parent.mkdir(parents=True)
            service.write_text('dev.voxyquest.runtime.ModFinder\n')
            run('javac','--release','21','-proc:none','-cp',':'.join(map(str,(self.root/'libraries').rglob('*.jar')))+f':{dst}/libraries/*','-d',runtime,Path(__file__).parent/'ModFinder.java')
        else: arguments+=['--fml.mavenRoots','{root}/managed','--fml.mods','voxyquest:vivecraft:1,voxyquest:voxyxr:1']
        lines=[l for l in (dst/'client.properties').read_text().splitlines() if not l.startswith('window=')]
        lines+=['window='+self.names.classes['net/minecraft/class_1041'],'loader='+{'forge':'Forge','neoforge':'NeoForge'}[self.loader]+' '+install.build,
            'mainClass='+install.version['mainClass'],'patched='+install.values['PATCHED'][7:],'arguments='+'\\t'.join(arguments)]
        (dst/'client.properties').write_text('\n'.join(lines)+'\n')
        toml='modLoader="lowcodefml"\nloaderVersion="[1,)"\nlicense="All rights reserved"\n[[mods]]\nmodId="voxyxr"\nversion="1.0.0"\ndisplayName="VoxyQuest"\n'
        (game/'META-INF').mkdir(exist_ok=True)
        for name in ('mods.toml','neoforge.mods.toml'): (game/'META-INF'/name).write_text(toml)
        (game/'pack.mcmeta').write_text('{"pack":{"pack_format":15,"description":"VoxyQuest"}}')
        run('jar','cf',assets/'voxyxr.jar','-C',game,'.')
        manifest=dst/'client.mf'
        lines=['Premain-Class: dev.voxyquest.runtime.ClientPlatform','Can-Redefine-Classes: true','Can-Retransform-Classes: true','Automatic-Module-Name: voxyquest.runtime']
        manifest.write_text('\n'.join(lines)+'\nClass-Path: '+' \n '.join(wanted)+'\n')
        run('jar','cfm',assets/'bootstrap.jar',manifest,'-C',runtime,'dev','-C',self.asm(run),'jdk','-C',dst,'client.properties','-C',extra,'install.txt','-C',extra,'classpath.txt','-C',extra,'classes.txt','-C',extra,'fml.txt',*(('-C',extra,'META-INF/services') if finder else ()))
