"""Forge's own settings (config/fml.toml), complete for the version at hand.

Forge watches this file on another thread from the moment it opens it. When something in it is
missing or not known there, Forge corrects that and saves it. Then the other thread reads the
file again while the first one still goes through it, and now and then the start ends right there
with a ConcurrentModificationException. A file with nothing to correct is not saved.
"""
import re
import struct
import zipfile

# With their defaults, but without a loading window. That one belongs to a desktop.
KNOWN={'splashscreen':'true','versionCheck':'true','maxThreads':'-1','defaultConfigPath':'"defaultconfigs"','disableConfigWatcher':'false',
    'disableOptimizedDFU':'true','debugOpenGl':'false','earlyWindowControl':'false','earlyWindowProvider':'"fmlearlywindow"',
    'earlyWindowWidth':'854','earlyWindowHeight':'480','earlyWindowFBScale':'1','earlyWindowMaximized':'false',
    'earlyWindowSkipGLVersions':'[]','earlyWindowSquir':'false','earlyWindowLogHelpMessage':'true','earlyWindowShowCPU':'false','detectNonForgeModsToml':'true'}

def words(data):
    """The names and texts in a class file."""
    at,out=10,set()
    count=struct.unpack('>H',data[8:10])[0]-1
    while count>0:
        kind=data[at]
        if kind==1:
            n=struct.unpack('>H',data[at+1:at+3])[0]
            out.add(data[at+3:at+3+n].decode('utf-8','replace'))
            at+=3+n
        else: at+={7:3,8:3,16:3,19:3,20:3,15:4,5:9,6:9}.get(kind,5)
        count-=2 if kind in(5,6) else 1
    return out

def settings(jars):
    for jar in jars:
        with zipfile.ZipFile(jar) as z:
            found=[n for n in z.namelist() if re.search(r'/fml/loading/FMLConfig(\$ConfigValue)?\.class$',n)]
            if not found: continue
            said=set().union(*(words(z.read(n)) for n in found))
            # Each one is there as itself and as the name of a constant.
            flat=lambda s:s.replace('_','').lower()
            constants={flat(s) for s in said if re.fullmatch('[A-Z]+(_[A-Z]+)+',s)}
            new=[s for s in said if re.fullmatch('[a-z]+([A-Z]+[a-z]*)+',s) and flat(s) in constants and s not in KNOWN]
            if new: raise ValueError('Forge has new settings: '+', '.join(sorted(new)))
            return ''.join(f'{k} = {v}\n' for k,v in KNOWN.items() if k in said)
    raise ValueError('Forge without its settings')
