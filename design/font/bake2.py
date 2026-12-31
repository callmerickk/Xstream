import glob,json,math,copy,numpy as np
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer,build as vbuild
from fontTools.designspaceLib import DesignSpaceDocument,AxisDescriptor,SourceDescriptor
from fontTools.ttLib.tables._g_l_y_f import GlyphCoordinates
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.pens.cu2quPen import Cu2QuPen
def sh(ci,nxt=None): pass
def bolder(f,dl):
    g=f['glyf']
    for n in f.getGlyphOrder():
        G=g[n]
        if G.numberOfContours<=0: continue
        P=np.array(G.coordinates,float); out=P.copy(); s=0
        for e in G.endPtsOfContours:
            q=P[s:e+1]; m=len(q)
            if m>=3:
                keep=[i for i in range(m)]
                a=np.roll(q,1,0); b=np.roll(q,-1,0); u=q-a; v=b-q
                def nz(x): l=np.linalg.norm(x,axis=1,keepdims=True); l[l<1e-6]=1; return x/l
                u,v=nz(u),nz(v); z=np.linalg.norm(q-a,axis=1)<1e-6; u[z]=v[z]; z=np.linalg.norm(b-q,axis=1)<1e-6; v[z]=u[z]
                nu=np.stack([-u[:,1],u[:,0]],1); nv=np.stack([-v[:,1],v[:,0]],1); k=nu+nv; c=np.sum(k*nu,axis=1,keepdims=True); c=np.clip(c,.65,None); out[s:e+1]=q+k/c*dl
            s=e+1
        G.coordinates=GlyphCoordinates([(round(x),round(y)) for x,y in out]); G.recalcBounds(g); w,_=f['hmtx'][n]; f['hmtx'][n]=(w+round(dl*1.1) if w else w,G.xMin)
    # keep the letters in the middle of their place
        G.coordinates.translate((round(dl*.55),0)); G.recalcBounds(g); f['hmtx'][n]=(f['hmtx'][n][0],G.xMin)
def cs(f,n):
    p=DecomposingRecordingPen(f.getGlyphSet()); f.getGlyphSet()[n].draw(p); o=[];c=[]
    for op in p.value:
        if op[0]=='moveTo': c=[]
        c.append(op)
        if op[0]=='closePath': o.append(c)
    return o
pts=lambda c:[q for o,a in c for q in a if q]
def box(c): P=np.array(pts(c)); return P.min(0),P.max(0)
def heart(tp,cx,cy,r,t=-10):
    t=math.radians(t); f=lambda x,y:(round(cx+r*(x*math.cos(t)-y*math.sin(t))),round(cy+r*(x*math.sin(t)+y*math.cos(t))))
    # quadratic heart, clockwise
    Q=[(0,-1.0),(-.42,-.62),(-.74,-.28),(-1.06,.08),(-1.04,.46),(-1.02,.98),(-.52,1.0),(-.16,1.0),(0,.58),(.16,1.0),(.52,1.0),(1.02,.98),(1.04,.46),(1.06,.08),(.74,-.28),(.42,-.62),(0,-1.0)]
    tp.moveTo(f(*Q[0])); [tp.qCurveTo(f(*Q[i]),f(*Q[i+1])) for i in range(1,len(Q)-1,2)]; tp.closePath()
def string(tp,x0,y0,x1,y1,w):
    mx,my=(x0+x1)/2+(y1-y0)*.34,(y0+y1)/2; R=lambda *a:tuple(round(v) for v in a)
    tp.moveTo(R(x0-w,y0)); tp.qCurveTo(R(mx-w,my),R(x1-w,y1)); tp.lineTo(R(x1+w,y1)); tp.qCurveTo(R(mx+w,my),R(x0+w,y0)); tp.closePath()
def variants(lo,hi,name,key,wl,wh):
    up=lo['head'].unitsPerEm; info={'up':1}; res={}
    for kind in('V','H'):
        fs=[copy.deepcopy(lo),copy.deepcopy(hi)]
        for f,w in zip(fs,(wl,wh)):
            cm=f.getBestCmap()
            for ch in 'ij':
                n=cm[ord(ch)]; C=sorted(cs(f,n),key=lambda c:box(c)[0][1]); (a,b)=box(C[-1]); r0=max(b-a)/2; cx=(a[0]+b[0])/2; body=C[:-1]; P=np.array([q for c in body for q in pts(c)]); top=P[:,1].max(); T=P[P[:,1]>top-.05*up]; sx=T[:,0].mean()
                r=max(r0*1.45,.078*up); cy=top+.17*up+r*.6; tp=TTGlyphPen(None)
                for c in body:
                    for o,ar in c: getattr(tp,o)(*ar)
                if kind=='H': string(tp,sx,top-.03*up,sx+.012*up,cy-r*.8,.0095*up if w==wl else .0125*up); heart(tp,sx+.012*up,cy,r)
                f['glyf'][n]=tp.glyph(); f['glyf'][n].recalcBounds(f['glyf']); f['hmtx'][n]=(f['hmtx'][n][0],f['glyf'][n].xMin)
                info.setdefault(str(w),{})[ch]=dict(sx=sx/up,top=top/up,cy=cy/up,r=r/up)
            for t in('fpgm','prep','cvt ','gasp','DSIG','GDEF','GPOS','GSUB','STAT','MATH','HVAR','MVAR','avar'): 
                if t in f: del f[t]
            for r_ in f['name'].names:
                if r_.nameID in(1,3,4,6,16): r_.string=name.replace(' ','') if r_.nameID==6 else name
        for i,f in enumerate(fs): f.flavor=None; f.save(f'm{i}.ttf')
        d=DesignSpaceDocument(); x=AxisDescriptor(); x.name='Weight'; x.tag='wght'; x.minimum=x.default=wl; x.maximum=wh; d.addAxis(x)
        for i,w in enumerate((wl,wh)): s=SourceDescriptor(); s.path=f'm{i}.ttf'; s.name=f'm{i}'; s.familyName=name; s.styleName=str(w); s.location={'Weight':w}; s.copyInfo=(i==0); d.addSource(s)
        d.path='x.designspace'; v,_,_=vbuild(d,optimize=True); v.save(f'{key}{kind}.ttf'); v.flavor='woff2'; v.save(f'{key}{kind}.woff2')
    h=lo['hhea']; info.update(asc=h.ascent/up,desc=h.descent/up,min=wl,max=wh); return info
if __name__=='__main__':
    M={}
    a=TTFont('itim/package/files/itim-latin-400-normal.woff2'); a.flavor=None; b=copy.deepcopy(a); u=a['head'].unitsPerEm; a0=copy.deepcopy(a); bolder(a0,.004*u); bolder(b,.024*u); M['brush']=variants(a0,b,'XHub Balloon Brush','brush',400,700)
    s=glob.glob('v-playpen-sans/package/files/playpen-sans-latin-wght-normal.woff2')[0]; lo,hi=[instancer.instantiateVariableFont(TTFont(s),{'wght':w},overlap=0) for w in(400,800)]; M['pen']=variants(lo,hi,'XHub Balloon Pen','pen',400,700)
    json.dump(M,open('m.json','w')); print(json.dumps(M)[:900])
