from PIL import Image, ImageDraw
import math,sys
R='/home/claude/xstream/app/src/main/res/drawable-nodpi/'
Z=4; PX=175.4/400; HOLE=57; NL=61; ARM_W=48
def place(cv,im,wide,px,py,mats,clip=None):
    # mats: list of ('t',x,y)('r',deg)('s',k) applied in order; picture point px,py at the origin
    h=wide*im.height/im.width; a,b,c,d,e,f=Z,0,cv.width/2,0,Z,cv.height/2
    def mul(m,n): return (m[0]*n[0]+m[1]*n[3],m[0]*n[1]+m[1]*n[4],m[0]*n[2]+m[1]*n[5]+m[2],m[3]*n[0]+m[4]*n[3],m[3]*n[1]+m[4]*n[4],m[3]*n[2]+m[4]*n[5]+m[5])
    M=(a,b,c,d,e,f)
    for m in mats+[('t',-px*wide,-py*h)]:
        if m[0]=='t': n=(1,0,m[1],0,1,m[2])
        elif m[0]=='r': r=math.radians(m[1]); n=(math.cos(r),-math.sin(r),0,math.sin(r),math.cos(r),0)
        else: n=(m[1],0,0,0,m[1],0)
        M=mul(M,n)
    k=wide/im.width; M=mul(M,(k,0,0,0,k,0))
    det=M[0]*M[4]-M[1]*M[3]; i=(M[4]/det,-M[1]/det,(M[1]*M[5]-M[4]*M[2])/det,-M[3]/det,M[0]/det,(M[3]*M[2]-M[0]*M[5])/det)
    l=im.transform(cv.size,Image.AFFINE,i,Image.BICUBIC)
    if clip is not None: z=Image.new('RGBA',cv.size,(0,0,0,0)); z.paste(l,(0,0),clip); l=z
    cv.alpha_composite(l)
def hole(cv,r=HOLE+1):
    m=Image.new('L',cv.size,0); ImageDraw.Draw(m).ellipse([cv.width/2-r*Z,cv.height/2-r*Z,cv.width/2+r*Z,cv.height/2+r*Z],fill=255); return m
def armclip(cv,m,bx,by,an,D):
    r=math.radians(an); u=(math.sin(r),-math.cos(r)); n=(math.cos(r),math.sin(r)); c=lambda t,s:(cv.width/2+Z*(bx+u[0]*t+n[0]*s),cv.height/2+Z*(by+u[1]*t+n[1]*s))
    k=m.copy(); ImageDraw.Draw(k).polygon([c(D,-90),c(D+300,-90),c(D+300,90),c(D,90)],fill=255); return k
def scene(who,face,x,y,z,a,arm=0,an=-42,b=(2,58),grip=1,D=62,new=True):
    cv=Image.new('RGBA',(210*Z,230*Z),(38,32,44,255)); m=hole(cv)
    s=0.98+(0.12 if z<=0 else 0.24)*z; r=math.radians(a); nx=x-math.sin(r)*NL*s; ny=y+math.cos(r)*NL*s
    g=Image.new('RGBA',cv.size,(150,60,110,255) if who=='j' else (150,115,150,255)); cv.paste(g,(0,0),m)
    L=lambda n: Image.open(('/home/claude/work/f82/fw_j_%s.png'%face if new and who=='j' and n==face else R+f'fw_{who}_{n}.webp')).convert('RGBA')
    q=min(s,.93); place(cv,L('body'),400*PX,.5,119/210.5,[('t',nx,ny),('r',a*.4),('s',q)],m)
    H=[('t',x,y),('r',a),('s',s)]
    if z<=0: place(cv,L(face),400*PX,.5,58/210.5,H,m)
    d=ImageDraw.Draw(cv); R1=(HOLE+1)*Z; d.ellipse([cv.width/2-R1,cv.height/2-R1,cv.width/2+R1,cv.height/2+R1],outline=(255,255,255,220),width=int(2.4*Z))
    if z>0:
        im=L(face); cut=int(im.height*(0.44 if who=='j' else 1))
        if who=='j':
            up=im.copy(); lo=im.copy(); up.paste((0,0,0,0),(0,cut,400,480)); lo.paste((0,0,0,0),(0,0,400,cut))
            place(cv,lo,400*PX,.5,58/210.5,H,m); place(cv,up,400*PX,.5,58/210.5,H)
        else: place(cv,im,400*PX,.5,58/210.5,H)
    if arm>0:
        A=L('arm1'); h=ARM_W*A.height/A.width
        place(cv,A,ARM_W,.5,1,[('t',*b),('r',an),('t',0,h*(1-arm))],armclip(cv,m,b[0],b[1],an,D))
    for left in (1,0):
        f=grip*(1-arm if left else 1)
        if f<.02: continue
        e=-1 if left else 1; place(cv,L('hl' if left else 'hr'),46,.5,.5,[('t',e*(43-20*(1-f)),40+8*(1-f)),('r',-e*8),('s',.8+.2*f)])
    return cv
if __name__=='__main__':
    o=[]
    for w in 'aj':
        o+= [scene(w,'grin',0,3,-1,0,0,grip=0),scene(w,'wow',2,-34,1,3),scene(w,'grin',20,-32,.8,11,1),scene(w,'grin',20,-32,.8,11,1,an=-27),scene(w,'kiss',12,-33,.85,6,.72,an=9,b=(0,58),D=62),scene(w,'lkl',-34,-26,.9,-20),scene(w,'lkr',34,-26,.9,20)]
    s=Image.new('RGB',(7*300,2*328))
    for i,c in enumerate(o): c=c.convert('RGB').resize((300,328)); s.paste(c,((i%7)*300,(i//7)*328))
    s.save('comp.png')
