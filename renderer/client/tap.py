"""Tap Continue on the fresh 1.21.11 accessibility screen in the CI emulator."""
import re,sys
from xml.etree import ElementTree
view=ElementTree.parse('screen.xml').find(".//node[@content-desc='Minecraft desktop']")
assert view is not None, 'No desktop Minecraft surface'
x,y,r,b=map(int,re.findall(r'\d+',view.get('bounds')))
if "continue" in sys.argv:
    print(x+int((r-x)*.64),y+int((b-y)*.74))
else:
    print((x+r)//2,y+int((b-y)*(.49 if 'world' in sys.argv else .966)))
