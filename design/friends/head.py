import numpy as np,os
D='mh/makehuman/data/';T=D+'targets/'
def load():
    V=[];F=[];U=[];g='';
    for l in open(D+'3dobjs/base.obj'):
        a=l.split()
        if not a: continue
        if a[0]=='v': V.append([float(x) for x in a[1:4]])
        elif a[0]=='g': g=a[1]
        elif a[0]=='f': F.append((g,[int(x.split('/')[0])-1 for x in a[1:]]))
    return np.array(V),F
def tg(V,name,w=1.):
    for l in open(T+name+'.target'):
        if l[0]=='#': continue
        a=l.split()
        if len(a)==4: V[int(a[0])]+=w*np.array([float(x) for x in a[1:]])
def both(V,n,w): tg(V,n%'l',w);tg(V,n%'r',w)
