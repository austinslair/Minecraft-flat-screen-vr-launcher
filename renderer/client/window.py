"""window.py screen.raw out.ppm: what the Minecraft window shows above its hotbar, from Android's raw screencap."""
import re,struct,sys
from xml.etree import ElementTree
data=open(sys.argv[1],'rb').read()
w,h,kind=struct.unpack_from('<3I',data)
assert kind==1,'Pixel format '+str(kind)
pixels=data[len(data)-w*h*4:] # The header became longer in newer versions of Android.
view=ElementTree.parse('screen.xml').find(".//node[@content-desc='Minecraft desktop']")
x,y,r,b=map(int,re.findall(r'\d+',view.get('bounds')))
b=y+(b-y)*4//5
out=bytearray()
for line in range(y,b):
    row=pixels[(line*w+x)*4:(line*w+r)*4]
    rgb=bytearray((r-x)*3)
    for c in range(3): rgb[c::3]=row[c::4]
    out+=rgb
open(sys.argv[2],'wb').write(b'P6 %d %d 255\n'%(r-x,b-y)+out)
# A small sketch for the log, dark to bright, for when the pictures cannot be opened.
wide,high=r-x,b-y
for j in range(16):
    print(''.join(' .:-=+*#%@'[sum(out[(((j*2+1)*high//32)*wide+(i*2+1)*wide//160)*3:][:3])*10//766] for i in range(80)))
