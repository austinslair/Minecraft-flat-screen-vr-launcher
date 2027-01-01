"""Copies a Geyser extension made for the Fabric version of Geyser, for the one inside ViaProxy.
   remap.py <in folder> <out.jar>. Only the names of Geyser's own copies of libraries differ."""
import struct,sys,zipfile,pathlib
OLD,NEW=b'org/geysermc/geyser/shaded/',b'org/geysermc/geyser/platform/viaproxy/shaded/'
def remap(data):
    count,out,at,i=struct.unpack('>H',data[8:10])[0],[data[:10]],10,1
    while i<count:
        tag=data[at]
        if tag==1:
            size=struct.unpack('>H',data[at+1:at+3])[0]; text=data[at+3:at+3+size].replace(OLD,NEW).replace(OLD.replace(b'/',b'.'),NEW.replace(b'/',b'.'))
            out.append(b'\1'+struct.pack('>H',len(text))+text); at+=3+size
        else:
            size={3:5,4:5,5:9,6:9,7:3,8:3,9:5,10:5,11:5,12:5,15:4,16:3,17:5,18:5,19:3,20:3}[tag]; out.append(data[at:at+size]); at+=size
            if tag in(5,6): i+=1
        i+=1
    return b''.join(out)+data[at:]
source=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(sys.argv[2],'w',zipfile.ZIP_DEFLATED) as jar:
    for file in sorted(f for f in source.rglob('*') if f.is_file()):
        data=file.read_bytes(); jar.writestr(zipfile.ZipInfo(file.relative_to(source).as_posix()),remap(data) if file.suffix=='.class' else data)
