"""Check that the ground in a simulated eye image has real textures: no black faces, no flat colours."""
import collections,sys
head,pixels=open(sys.argv[1],'rb').read().split(b'\n',1)
kind,w,h,_=head.split()
w,h=int(w),int(h)
assert kind==b'P6' and len(pixels)==w*h*3, sys.argv[1]+' is incomplete'
counts=collections.Counter(pixels[i:i+3] for i in range(h*68//100*w*3,w*h*3,3))
black=sum(n for colour,n in counts.items() if max(colour)<6)/sum(counts.values())
print(f'Ground {len(counts)} colours, {black:.1%} black')
# Broken textures gave 60-70% black. Shaded grass gives about 190 colours and no black.
if len(counts)<100 or black>.2: sys.exit('Terrain is not textured')
