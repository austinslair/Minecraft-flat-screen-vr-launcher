"""Readable names for the numbers in the sources, which are the ones Fabric gives Minecraft's classes and members."""
import re

class Names:
    """Readable names for the numbered ones."""
    def __init__(self,official,tiny,moved,renamed):
        """official is Mojang's own list for 1.21.11, tiny is Fabric's."""
        plain={'void':'V','boolean':'Z','byte':'B','char':'C','short':'S','int':'I','long':'J','float':'F','double':'D'}
        lines=[l for l in official.splitlines() if l[:1]!='#']
        letters={}
        for l in lines:
            if l[:1]!=' ':
                name,short=l[:-1].split(' -> ')
                letters[name]=short.replace('.','/')
        readable={short:name for name,short in letters.items()}
        def type_(t):
            deep=0
            while t.endswith('[]'): t=t[:-2];deep+=1
            return '['*deep+(plain.get(t) or 'L'+letters.get(t,t.replace('.','/'))+';')
        members={}
        for l in lines:
            if l[:1]!=' ':
                owner=letters[l[:-1].split(' -> ')[0]]
                continue
            left,short=l.strip().split(' -> ')
            result,name=left.split(':')[-1].split(' ',1)
            if '(' in name:
                name,args=name[:-1].split('(')
                members[owner,short,'('+''.join(type_(a) for a in args.split(',') if a)+')'+type_(result)]=name
            else: members[owner,short,type_(result)]=name
        self.classes,self.members={},{}
        for raw in tiny.splitlines():
            part=raw.lstrip('\t').split('\t')
            if part[0]=='c' and len(part)>2:
                owner=part[1]
                if owner in readable: self.classes[part[2]]=moved.get(readable[owner],readable[owner])
            elif part[0] in ('m','f') and len(part)>3 and (owner,part[2],part[1]) in members:
                self.members.setdefault(part[3],members[owner,part[2],part[1]])
        self.inner={number.split('$')[-1]:name.split('$')[-1] for number,name in self.classes.items() if number.startswith('com/')}
        self.members.update(renamed)
    def of(self,number):
        return self.classes.get('net/minecraft/'+number,'net.minecraft.'+number)
    def translate(self,text):
        # Fabric also numbers what is inside of classes that already had a name.
        text=re.sub(r'\b(RenderPass|VertexFormat|CommandEncoder|RenderSystem|NativeImage)([.$])(class_\d+)',lambda m:m[1]+m[2]+self.inner[m[3]],text)
        text=re.sub(r'net/minecraft/(class_\d+(?:\$class_\d+)*)',lambda m:self.of(m[1]).replace('.','/'),text)
        text=re.sub(r'net\.minecraft\.(class_\d+(?:\$class_\d+)+)',lambda m:self.of(m[1]),text)
        text=re.sub(r'(?<![\w$/])(?:net\.minecraft\.)?(class_\d+(?:\.class_\d+)*)\b',lambda m:self.of(m[1].replace('.','$')).replace('$','.'),text)
        text=re.sub(r'\b(?:method|field|comp)_\d+\b',lambda m:self.members.get(m[0],m[0]),text)
        # Java does not bring its own ASM any more. Fabric has one.
        return text.replace('jdk.internal.org.objectweb.asm','org.objectweb.asm')
