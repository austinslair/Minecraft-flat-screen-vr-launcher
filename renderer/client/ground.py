# Check that the ground in a VR picture has real textures: no black faces, no flat colours.
import collections
import sys
from PIL import Image

picture = Image.open(sys.argv[1]).convert("RGB")
width, height = picture.size
ground = picture.crop((0, height * 68 // 100, width // 2, height))
counts = collections.Counter(ground.tobytes()[i:i + 3] for i in range(0, ground.width * ground.height * 3, 3))
black = sum(n for colour, n in counts.items() if max(colour) < 6) / (ground.width * ground.height)
print(f"Ground {len(counts)} colours, {black:.1%} black")
if len(counts) < 200 or black > .2:
    sys.exit("Terrain is not textured")
