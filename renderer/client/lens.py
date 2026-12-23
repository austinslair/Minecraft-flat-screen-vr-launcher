"""Check that an eye follows lenses that change during play: lens.py before.ppm after.ppm"""
import sys
def read(path):
    head,pixels=open(path,'rb').read().split(b'\n',1)
    kind,w,h,_=head.split()
    w,h=int(w),int(h)
    assert kind==b'P6' and len(pixels)==w*h*3, path+' is incomplete'
    return w,h,pixels[1::3]
w,h,old=read(sys.argv[1])
new=read(sys.argv[2])[2]
edge=w//4
def off(shift):
    total=0
    for y in range(h//5,h*4//5,6):
        row=y*w
        for x in range(edge,w-edge,3): total+=abs(new[row+x]-old[row+x+shift])
    return total
best=min(range(-edge,edge+1,2),key=off)
print(f'The picture moved {best} of {w} pixels')
# The lens moves by .15, which is 15% of the picture. Vivecraft 26.2 kept the first lenses it saw, so nothing moved.
if not w*.11<best<w*.19: sys.exit('The eye does not follow its lens')
