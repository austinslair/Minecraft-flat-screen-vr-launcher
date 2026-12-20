"""Tap Continue on the fresh 1.21.11 accessibility screen in the CI emulator."""
import re
from xml.etree import ElementTree
view=ElementTree.parse('screen.xml').find(".//node[@class='android.view.SurfaceView']")
x,y,r,b=map(int,re.findall(r'\d+',view.get('bounds')))
print((x+r)//2,y+int((b-y)*.93))
