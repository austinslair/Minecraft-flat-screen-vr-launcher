"""Check that the ground in a simulated eye image has real textures: no black faces, no flat colours."""
import sys
head,pixels=open(sys.argv[1],'rb').read().split(b'\n',1)
kind,w,h,_=head.split()
w,h=int(w),int(h)
assert kind==b'P6' and len(pixels)==w*h*3, sys.argv[1]+' is incomplete'
total=black=edges=0
# The hands and the hotbar have edges too. With no ground at all they were enough, so look at 12 parts side by side.
parts=[0]*12
for y in range(h*68//100,h):
    row=pixels[y*w*3:(y+1)*w*3]
    before=row[:3]
    for x in range(3,w*3,3):
        now=row[x:x+3]
        total+=1
        black+=max(now)<6
        edge=max(abs(a-b) for a,b in zip(now,before))>=8
        edges+=edge
        parts[x//3*12//w]+=edge
        before=now
black/=total;edges/=total
bare=sum(n*12/total<.01 for n in parts)
print(f'Ground {edges:.1%} texture edges, {black:.1%} black, {bare} of 12 parts bare')
# Broken textures gave 60-70% black. Grass alone has 6 to 7% edges, and none without its texture.
if edges<.02 or black>.2 or bare>3: sys.exit('Terrain is not textured')
