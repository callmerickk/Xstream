# June's hair for the round window: below the cheeks it runs in towards the neck, so it leaves with the head and goes back in with it
from PIL import Image
import numpy as np, glob
from scipy.ndimage import map_coordinates, gaussian_filter
R='/home/claude/xstream/app/src/main/res/drawable-nodpi/'
import subprocess
def smooth(t): t=np.clip(t,0,1); return t*t*(3-2*t)
def go(n):
    raw=subprocess.run(['git','-C','/home/claude/xstream','show','54a7275:app/src/main/res/drawable-nodpi/'+n],capture_output=True).stdout
    open('/home/claude/work/f82/src_'+n,'wb').write(raw)
    a=np.asarray(Image.open('/home/claude/work/f82/src_'+n).convert('RGBA')).astype(float)/255
    a[...,:3]*=a[...,3:]
    H,W=a.shape[:2]; y,x=np.mgrid[0:H,0:W].astype(float); cx=197.
    w=1-0.50*smooth((y-165)/125)           # width that is left
    # rows below the chin run a little faster: the hair is shorter
    sy=np.where(y>215,215+(y-215)*1.35,y)
    # the face itself keeps its shape: only what lies outside of it moves
    d=(x-cx); inner=np.interp(y,[0,165,200,230,480],[78,74,50,34,20])
    sgn=np.sign(d); ad=np.abs(d)
    out=np.where(ad<=inner, ad, inner+(ad-inner)*np.interp(w,[0.5,1],[2.6,1]))
    sx=cx+sgn*out
    o=np.stack([map_coordinates(a[...,c],[sy,sx],order=1,mode='constant') for c in range(4)],-1)
    o*= (1-smooth((y-285)/50))[...,None]
    al=np.maximum(o[...,3:],1e-4); o[...,:3]=np.where(o[...,3:]>1e-4,o[...,:3]/al,0)
    im=Image.fromarray((np.clip(o,0,1)*255).round().astype('uint8')); im.save('/home/claude/work/f82/'+n.replace('.webp','.png')); return im
for f in ['grin','blink','kiss','push','wow','ouch','tired','lkl','lkr']: go(f'fw_j_{f}.webp')
