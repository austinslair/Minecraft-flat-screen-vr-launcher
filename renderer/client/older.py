"""What the code for 1.21.11 is called in other versions."""
def number(version):
    return tuple(int(n) for n in version.split('.'))
def ticks(text,version):
    names=[('method_75260','method_8510')]
    if number(version)<(1,21,9): names+=[('method_73183','method_37908'),('method_73189','method_19538')]
    for new,old in names:
        if new not in text: raise ValueError(new+' is gone')
        text=text.replace(new,old)
    return text
