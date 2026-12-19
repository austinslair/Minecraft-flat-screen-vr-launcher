import re,subprocess,zipfile
with zipfile.ZipFile("build/client/client.jar") as jar:
 for name in jar.namelist():
    if not name.startswith("assets/minecraft/shaders/core/") or not name.endswith(".fsh"): continue
    if not any(k in name for k in ["terrain","animate_sprite","lightmap","block"]): continue
    loaded=set()
    def resolve(path):
        if path in loaded:return ''
        loaded.add(path)
        data=jar.read(path).decode()
        data=re.sub(r'#version.*','',data)
        return re.sub(r'#moj_import\s*<(?:minecraft:)?([^>]+)>',lambda m:resolve('assets/minecraft/shaders/include/'+m[1]),data)
    src=resolve(name)
    src=re.sub(r'(texCoord[.][xy]\s*[*]\s*)16(?![.0-9])',r'\g<1>16.0',src)
    src=re.sub(r'/\s*15(?![.0-9])','/ 15.0',src)
    src=re.sub(r'(?<=\d)f\b','',src)
    src='#version 300 es\nprecision highp float;precision highp int;precision highp sampler2D;\n'+src
    print(name,flush=True)
    for line in src.splitlines():
        if 'textureLod' in line or re.search(r'\b(?:float|int)\s+\w+\s*=|[*/]\s*\d+\b(?![.])',line):
            print(re.findall(r'[.\w]+\s*[+*/-]\s*[.\w]+|(?:float|int)\s+\w+|textureLod\([^)]*\)|[*/]\s*[0-9.]+',line),flush=True)
    subprocess.run(['glslangValidator','--stdin','-S','frag','-C'],input=src,text=True)
