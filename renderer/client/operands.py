import re,zipfile
with zipfile.ZipFile("build/client/client.jar") as jar:
 for path in jar.namelist():
    if not path.startswith("assets/minecraft/shaders/") or not path.endswith((".vsh",".fsh",".glsl")): continue
    if not any(k in path for k in ["light","sprite","terrain","block","cloud","item_entity"]):continue
    for i,line in enumerate(jar.read(path).decode().splitlines(),1):
        if line.lstrip().startswith("//"):continue
        ops=re.findall(r'[.\w]+(?:\.[xyzw]+)?\s*[+*/-]\s*[.\w]+|(?:ivec[23]|int|isamplerBuffer)\s+\w+|texelFetch\(\w+|[*/]\s*[0-9.]+',line)
        if ops:print(path.split("/")[-1],i,ops)
