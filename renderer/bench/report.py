"""What the frames of a benchmark cost, for each part of it. Times are milliseconds."""
import sys
from pathlib import Path
def at(values,part): return values[min(len(values)-1,int(len(values)*part))]
for folder in map(Path,sys.argv[1:]):
    phases=[(int(a),b) for a,b in (l.split(',') for l in (folder/'phases.csv').read_text().split())]
    frames=[tuple(map(int,l.split(','))) for l in (folder/'frames.csv').read_text().split()]
    print(f'{folder.name}\n{"":10}{"frames":>7} {"cpu avg":>8} {"p50":>6} {"p95":>6} {"p99":>6} {"worst":>7}   {"wall p99":>8} {"late":>6} {"draws":>6} {"ktris":>6} {"longest pause":>14}')
    for (start,name),(end,_) in zip(phases,phases[1:]):
        some=[f for f in frames if start<=f[0]<end]
        if name=='-' or not some: continue
        gap=max((b[0]+b[1]-a[0]-a[1])/1e6 for a,b in zip(frames,frames[1:]) if start<=b[0]+b[1] and b[0]<end)
        cpu=sorted(f[2]/1e6 for f in some)
        wall=sorted(f[1]/1e6 for f in some)
        late=sum(w>8.333 for w in wall)/len(wall)
        print(f'{name:10}{len(some):7} {sum(cpu)/len(cpu):8.2f} {at(cpu,.5):6.2f} {at(cpu,.95):6.2f} {at(cpu,.99):6.2f} {cpu[-1]:7.1f}   {at(wall,.99):8.2f} {late:6.1%} {sum(f[3] for f in some)/len(some):6.0f} {sum(f[4] for f in some)/len(some)/1000:6.0f} {gap:11.0f} ms')
