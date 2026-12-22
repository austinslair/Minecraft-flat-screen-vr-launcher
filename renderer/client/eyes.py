"""Join the two eye images from the simulated headset into one PNG."""
import struct,sys,zlib
def read(path):
    data=open(path,'rb').read()
    head,pixels=data.split(b'\n',1)
    kind,w,h,_=head.split()
    w,h=int(w),int(h)
    assert kind==b'P6' and len(pixels)==w*h*3, path+' is incomplete'
    return w,h,pixels
w,h,left=read(sys.argv[1])
right=read(sys.argv[2])[2]
rows=b''.join(b'\0'+left[y*w*3:(y+1)*w*3]+right[y*w*3:(y+1)*w*3] for y in range(h))
def chunk(kind,data):
    return struct.pack('>I',len(data))+kind+data+struct.pack('>I',zlib.crc32(kind+data))
open(sys.argv[3],'wb').write(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',w*2,h,8,2,0,0,0))+
    chunk(b'IDAT',zlib.compress(rows,6))+chunk(b'IEND',b''))
print('VR image',sys.argv[3],len(set(left[i:i+3] for i in range(0,len(left),51))),'colours')
