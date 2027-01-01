"""Checks what the hooks add to the game: each call has to lead to a class and a method that the app brings."""
import re
from pathlib import Path

def lines(text):
    return {l.rsplit(' ',1)[0] for l in text.splitlines()}
def real(text,*folders):
    """Java only finds out when the game gets there, perhaps long after the menu."""
    made={f.stem:f for folder in folders for f in Path(folder).rglob('*.class')}
    for line in lines(text):
        if line.endswith((' changed',' refused')): continue
        owner,_,method=line.split(' ')[-1].rpartition('.')
        if owner not in made or method.encode() not in made[owner].read_bytes(): raise ValueError(f'A hook calls {owner}.{method}, which is not there: {line}')
def same(text,listed):
    """The lists in forge/ are what Forge is compared with, so they have to be true for Fabric."""
    ours,theirs=lines(text),lines(listed.read_text())
    if ours!=theirs: raise ValueError(f'{listed} is not up to date. Missing there: {sorted(ours-theirs)}, no longer true: {sorted(theirs-ours)}')
