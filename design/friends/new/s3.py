import numpy as np,math,bpy
from mathutils import Vector
def run(g):
    globals().update({k:g[k] for k in('bv','bf','V','F','sub_','mesh','mat','c4','srgb','curves','hairmat','push','bvh','rng','male','EL','ER','rl','HAIR','Q','expr','C','P','W','L')})
    from mathutils import Vector
    ex,ey,ez=EL
    N=np.zeros_like(bv)
    for f in bf:
        a,b,c=bv[f[0]],bv[f[1]],bv[f[2]]; n=np.cross(b-a,c-a); N[f]+=n
    N/=np.linalg.norm(N,axis=1)[:,None]+1e-9
    top=bv[:,1].max(); cz=.18
    def surf(x,y,z,dx=0,dy=0,dz=1):
        h=bvh.ray_cast(Vector((x,y,4)),Vector((0,0,-1))); return (np.array(h[0]),np.array(h[1])) if h[0] else (None,None)
    # ---- brows: short strands along an arch, growing up and out
    bw=[]; bc='#2a190f' if male else '#4d3424'
    lift=(ey-7.2)+( .0)
    brow_y=max(V[[i for i in range(len(V)) if 0]] [:,1].max() if False else 0,0)
    up={'listen':.07,'think':.06,'grin':.02}.get(expr,0)
    for sx in(-1,1):
        n=430 if male else 380
        u=np.sort(rng.random(n)); 
        for t in u:
            x=ex-.19+t*(.38 if male else .39); arch=(.040 if male else .055)*math.sin(min(1,t*1.12)*math.pi*.78); y=ey+(.215 if male else .235)+arch-(.02*t if male else .03*t)+up
            th=(.034 if male else .019)*(1-.72*max(0,(t-.45)/.55))*(.75+.25*min(1,t*5)); y+=(rng.random()-.5)*2*th
            p,nn=surf(sx*x,y,0)
            if p is None: continue
            d=np.array([sx*(.55+.5*t),.75-.95*t,0]); d/=np.linalg.norm(d); ln=(.10 if male else .085)*(.7+.5*rng.random()); q=[p+nn*.002]
            for k in range(5):
                r=q[-1]+d*ln/5; pp,n2,_=push(r,.006+.004*k); q.append(pp)
            bw.append(np.array(q))
    curves('brows',bw,.0024 if male else .0019,hairmat(bc,.35))
    # ---- lashes along the lid edges (from the lash helpers)
    ls=[]
    def lid(ce,x,dr):
        # where the lid ends and the eyeball begins, looking from the front
        pz=None
        for y in np.arange(rl*1.5,-.03,-.003):
            yy=ce[1]+dr*y; h=bvh.ray_cast(Vector((x,yy,4)),Vector((0,0,-1)))[0]; q=rl**2-(x-ce[0])**2-(yy-ce[1])**2
            if q>0 and h and pz is not None and ce[2]+math.sqrt(q)>h[2]+.012: return np.array([x,yy+dr*.010,max(pz,ce[2]+math.sqrt(q))+.006])
            if h: pz=h[2]
        return None
    for ce in(np.array(EL),np.array(ER)):
        sgn=1 if ce[0]>0 else -1
        for k,m in((1,60 if male else 120),(0,24 if male else 30)):
            for t in np.linspace(-.93,1.04,m):
                p=lid(ce,ce[0]+sgn*t*rl*(1.0),1 if k else -1)
                if p is None: continue
                s=t; ou=max(0,s); ln=(.024+.018*(s+.93)+.040*ou if k else .016)*(1 if not male else .6)*(.85+.3*rng.random()); ver=1 if k else -1; blink=expr=='blink'; c=[p]
                for j in range(1,7):
                    v=j/6; up_=(-.55*v if blink else (v**1.8)*.75-.22*v)*ver if k else -v*.35
                    c.append(p+np.array([sgn*s*.5*ln*v,up_*ln,ln*(.75*v-.25*v*v)]))
                ls.append(np.array(c))
    lm=mat('liner',Base_Color=c4('#120a08' if not male else '#3a2219'),Roughness=.6)[0]
    for ce in(np.array(EL),np.array(ER)):
        pt=[lid(ce,ce[0]+t*rl,1) for t in np.linspace(-.98,.98,34)]; pt=[x for x in pt if x is not None]
        if len(pt)>5:
            pt=np.array(pt); pt=np.array([pt[max(0,i-1):i+2].mean(0) for i in range(len(pt))]); cu=bpy.data.curves.new('ln','CURVE'); cu.dimensions='3D'; cu.bevel_depth=.013 if not male else .0045; sp=cu.splines.new('NURBS'); sp.points.add(len(pt)-1); sp.use_endpoint_u=True; sp.order_u=4
            for i,x in enumerate(pt): sp.points[i].co=P(x)+(1,); sp.points[i].radius=.5+.8*(i/(len(pt)-1) if ce[0]>0 else 1-i/(len(pt)-1))
            C.objects.link(bpy.data.objects.new('ln',cu)); cu.materials.append(lm)
    if ls: curves('lash',ls,.0030 if not male else .0036,hairmat('#0d0806',.3),.1)
    _b={o.name for o in C.objects}; clothes(ex,ey,N)
    for o in C.objects:
        if o.name not in _b: o['cl']=1
    global L_all; L_all=np.asarray(g['L_skin'])
    if HAIR: (aiden if male else june)(ex,ey,top)
    
def ang(p,cz=.18): return abs(math.degrees(math.atan2(p[0],p[2]-cz)))
def roots(n,line,seed=1):
    r=np.random.default_rng(seed); tri=[]
    for f in bf:
        q=bv[f]; c=q.mean(0)
        if c[1]<5.7: continue
        a=ang(c); 
        if c[1]>line(a)-.03: tri.append((q[0],q[1],q[2])); (len(f)>3 and tri.append((q[0],q[2],q[3])))
    T=np.array(tri); A=np.linalg.norm(np.cross(T[:,1]-T[:,0],T[:,2]-T[:,0]),axis=1); k=r.choice(len(T),n,p=A/A.sum()); u=r.random((n,2)); m=u.sum(1)>1; u[m]=1-u[m]; t=T[k]
    p=t[:,0]+(t[:,1]-t[:,0])*u[:,:1]+(t[:,2]-t[:,0])*u[:,1:]; nn=np.cross(t[:,1]-t[:,0],t[:,2]-t[:,0]); nn/=np.linalg.norm(nn,axis=1)[:,None]; keep=np.array([x[1]>line(ang(x))+(.10 if male else .04)*r.random()**2 and abs(x[0])<((.80 if male else .68) if x[1]<7.42 else .9) for x in p]); return p[keep],nn[keep],r
def interp(xs,ys): return lambda a:float(np.interp(a,xs,ys))
def clump(cs,r,ncl,s=.55,pw=1.3):
    """strands lean toward a few guides near them, so the hair falls in locks"""
    from scipy.spatial import cKDTree
    R=np.array([c[0] for c in cs]); g=r.choice(len(cs),min(ncl,len(cs)),replace=False); _,k=cKDTree(R[g]).query(R); out=[]
    for c,j in zip(cs,k):
        G=cs[g[j]]; n=min(len(c),len(G)); w=(np.linspace(0,1,len(c))**pw*s)[:,None]; H=np.array([G[min(i,len(G)-1)] for i in range(len(c))]); off=(c[0]-G[0])*.0; out.append(c*(1-w)+(H+(c-H)*.18)*w)
    return out
def cached(fn):
    def f(ex,ey,top):
        import os; p=f'hair4_{"a" if male else "j"}_{Q}.npz'
        c=(.0036/math.sqrt(max(Q,.3)),hairmat(('#24150d','#4a2d1a'),.25,.40),.3) if male else (.0023/math.sqrt(max(Q,.3)),hairmat(('#3a271c','#93694a'),.26,.42),.35)
        if os.path.exists(p): z=np.load(p); cs=np.split(z['a'],z['i'])
        else: cs=fn(ex,ey,top); np.savez(p,a=np.concatenate(cs),i=np.cumsum([len(x) for x in cs])[:-1])
        curves('hair',cs,*c)
    return f
@cached
def aiden(ex,ey,top):
    from scipy.spatial import cKDTree
    line=interp([0,18,34,48,58,66,74,84,92,100,125,180],[7.80,7.84,7.84,7.70,7.48,7.16,7.06,7.10,7.42,7.46,6.95,6.62])
    p,nn,r=roots(int(60000*Q),line,2); g=r.choice(len(p),760,replace=False); _,k=cKDTree(p[g]).query(p); G=[]; m=34
    for a,n in zip(p[g],nn[g]):
        A=ang(a); up=np.clip((a[1]-7.35)/.7,0,1); fr=np.clip(1-A/60,0,1)*np.clip((a[1]-7.75)/.2,0,1); L=(.09+.74*up**1.2+.12*r.random()*up+.03); st=L/m; q=[a.copy()]; d=n*(1.0-.35*(1-up))+np.array([.25*up,.75*up-.6*(1-up),.25*fr]); d/=np.linalg.norm(d); w=r.normal(0,.35,3); L*=1+.25*fr
        for j in range(m):
            v=j/m; t=n*(.9-1.1*v)+np.array([.34*up*(.5+v),-.42*v-.10+.50*up*(1-v)**1.5,-.95*up*(.5+v)])+w*.22; t/=np.linalg.norm(t); d=d*.8+t*.2; d/=np.linalg.norm(d); x,_,_=push(q[-1]+d*st,.014+.17*min(1,v*2.2)*up*(1-.35*v)); q.append(x)
        q=np.array(q); ph=r.random()*6.3; tw=r.uniform(.5,1.0)*(1 if r.random()<.5 else -1); R_=r.uniform(.016,.034)*(.2+.8*up); T=np.gradient(q,axis=0); T/=np.linalg.norm(T,axis=1)[:,None]; U=np.cross(T,[.3,.9,.2]); U/=np.linalg.norm(U,axis=1)[:,None]+1e-9; B_=np.cross(T,U); s_=np.linspace(0,1,m+1); amp=(R_*np.clip(s_*3.2,0,1)*(1-.15*s_))[:,None]; an=(ph+s_*tw*6.283)[:,None]; G.append((q+U*np.cos(an)*amp+B_*np.sin(an)*amp,U,B_,s_))
    cs=[]
    for a,j in zip(p,k):
        q,U,B_,s_=G[j]; o=a-q[0]; w=np.clip(1-s_*2.8,0,1)[:,None]; e=r.normal(0,.5,2)*np.array([.034,.034]); fl=1+.9*(r.random()<.08); f=np.clip(s_*3,0,1)[:,None]*(1-.55*s_[:,None]); c=q+o*w+(U*e[0]+B_*e[1])*f*fl*1.3; n_=int(len(c)*r.uniform(.8,1)); c=c[:n_]
        cs.append(c)
    return cs
def stubble(ex,ey):
    r=np.random.default_rng(8); st=[]; T=[]
    for f in bf:
        c=bv[f].mean(0); lm=L_all[f].mean()
        d=np.interp(c[1],[ey-1.42,ey-1.24,ey-1.0,ey-.78,ey-.6],[0,.7,1,.8,0])*np.clip((c[2]-.15)/.35,0,1)*(1-min(1,lm*2.5)) ; ck=abs(c[0]); 
        if c[1]>ey-.86: d*=(np.clip((ck-.42)/.2,0,1) if not (ck<.36 and ey-.80<c[1]<ey-.60 and c[2]>1.2) else .9)
        if c[1]<ey-1.32 and c[2]<.9: d*=.12
        if d>.03:
            q=bv[f]; T.append((q[0],q[1],q[2],d)); (len(f)>3 and T.append((q[0],q[2],q[3],d)))
    A=np.array([np.linalg.norm(np.cross(b-a,c-a))*d for a,b,c,d in T]); k=r.choice(len(T),int(44000*Q),p=A/A.sum())
    for i in k:
        a,b,c,_=T[i]; u,v=r.random(2); 
        if u+v>1: u,v=1-u,1-v
        p=a+(b-a)*u+(c-a)*v; n=np.cross(b-a,c-a); n/=np.linalg.norm(n); d=n*.7+np.array([p[0]*.3,-.8,0])+r.normal(0,.25,3); d/=np.linalg.norm(d); ln=r.uniform(.012,.028); st.append(np.array([p-n*.004,p+d*ln*.5,p+d*ln]))
    curves('stub',st,.0014,hairmat('#5a2a14',.4,.4),.4)
def glasses(ex,ey,ez):
    m,b,nt=mat('gls',Base_Color=c4('#24262a'),Roughness=.28,Metallic=.9); R_=.298; z=ez+.33
    def cu(pts,rad,cyc=False):
        c=bpy.data.curves.new('g','CURVE'); c.dimensions='3D'; c.bevel_depth=rad; c.bevel_resolution=4; s=c.splines.new('NURBS'); s.points.add(len(pts)-1); s.use_cyclic_u=cyc; s.order_u=4; s.use_endpoint_u=not cyc; s.resolution_u=8
        for i,x in enumerate(pts): s.points[i].co=P(x)+(1,)
        o=bpy.data.objects.new('g',c); C.objects.link(o); c.materials.append(m)
    for sx in(-1,1):
        cx=sx*(ex+.040); cu([(cx+R_*math.cos(a),ey-.035+R_*.97*math.sin(a),z-.10*max(0,(sx*(cx+R_*math.cos(a))-.35))**1.3) for a in np.linspace(0,6.283,24,endpoint=False)],.0135,True)
        x0=sx*(ex+.040+R_); cu([(x0,ey+.05,z-.09),(x0+sx*.05,ey+.055,z-.16),(sx*.80,ey+.05,.55),(sx*.80,ey+.03,.1),(sx*.76,ey-.10,-.12)],.013)
    cu([(-(ex+.040-R_)-.005,ey+.055,z),(-.05,ey+.105,z+.035),(.05,ey+.105,z+.035),((ex+.040-R_)+.005,ey+.055,z)],.012)
@cached
def june(ex,ey,top):
    """soft long waves: a side part, volume at the roots, big locks that wave together, ends that turn in"""
    from scipy.spatial import cKDTree
    PX=-.20
    line=interp([0,22,45,62,74,86,100,130,180],[7.84,7.82,7.70,7.46,7.22,7.10,7.10,6.8,6.5])
    p,nn,r=roots(int(92000*Q),line,5); m=60; kp=np.array([(x[1]-line(ang(x)))/.05+.45>r.random() for x in p]); p=p[kp]; nn=nn[kp]
    sd=lambda a: 1 if a[0]-PX+.02*math.sin(a[2]*5)+r.normal(0,.010)>0 else -1
    S_=np.array([sd(a) for a in p]); g=np.concatenate([r.choice(np.where(S_==1)[0],150,replace=False),r.choice(np.where(S_==-1)[0],120,replace=False)])
    Gq=[];Gn=[]
    for gi in g:
        a=p[gi]; n=nn[gi]; side=S_[gi]; A=ang(a); fr=np.clip(1.15-A/88,0,1); up=np.clip((a[1]-7.4)/.6,0,1); back=np.clip((A-85)/60,0,1)
        lay=r.random(); Ln=(3.75+.2*back)*(.80+.24*lay); st=Ln/m; q=[a.copy()]; d=n*.95+np.array([side*.55,.35*fr,.20*fr]); d/=np.linalg.norm(d); vol=.10+.19*up+.09*lay
        for k in range(m):
            v=k/m; c=q[-1]
            if c[1]>7.35: tgt=np.array([side*1.0,-.42-1.1*v*2,-.16+.20*fr])
            elif c[1]>6.35: tgt=np.array([side*.02,-1.5,.42*fr-.05])
            else: tgt=np.array([-side*(.10+.22*np.clip((6.2-c[1])/.8,0,1)),-1.5,(.50*(1-back)-.10*back)])
            d=d*.80+tgt/np.linalg.norm(tgt)*.20; d/=np.linalg.norm(d); x=c+d*st
            if x[2]>.25 and x[1]<7.75:            # frames the face, never over it
                lim=np.interp(x[1],[5.6,6.1,6.6,7.1,7.5,7.75],[.40,.48,.56,.62,.58,.36])+lay*.14
                if side*x[0]<lim: x[0]+=(side*lim-x[0])*.30
            h=vol*min(1,.10+v*7)*(1 if x[1]>6.9 else .8)+.02
            if x[1]>5.75:                          # lies on a smooth skull (no ears), never wider than it should
                e_=np.array([.79,.98,1.02]); c0=np.array([0,7.12,.06])
                if x[1]>7.12:
                    u_=(x-c0)/e_; l_=np.linalg.norm(u_); ra=np.linalg.norm(x-c0); R0=ra/l_; lo,hi=R0+h*.75,R0+h
                    if k>3: x=c0+(x-c0)/ra*np.clip(ra,lo,hi)
                    x,_,_=push(x,.02+h*.4*min(1,v*8))
                else:
                    wd=np.interp(x[1],[5.75,6.2,6.6,7.12],[.86,.80,.79,.79])+h; dp=1.02+h; rr=math.hypot(x[0]/wd,(x[2]-.06)/dp); f_=min(1,1/max(rr,1e-6))
                    if f_<1: x[0]*=f_; x[2]=.06+(x[2]-.06)*f_
                    if rr<.86 and x[1]>6.35: x[0]*=.86/max(rr,.3)
            else: x,_,_=push(x,.16+lay*.10)
            q.append(x)
        q=np.array(q)
        t0=int(np.argmax(q[:,1])); q[t0:,1]=np.minimum.accumulate(q[t0:,1]-np.arange(len(q)-t0)*.004)
        for _ in range(26): q[1:-1]=q[1:-1]*.4+(q[:-2]+q[2:])*.3
        t0=int(np.argmax(q[:,1])); L_=np.r_[0,np.cumsum(np.linalg.norm(np.diff(q,axis=0),axis=1))]; q=np.stack([np.interp(np.linspace(0,L_[-1],m+1),L_,q[:,i]) for i in range(3)],1)
        for k in range(1,m+1):
            v=k/m
            if q[k][1]>7.0: q[k],_,_=push(q[k],min(.20,.012+vol*1.05*min(1,v*8)))
        for _ in range(6): q[1:-1]=q[1:-1]*.4+(q[:-2]+q[2:])*.3
        T=np.gradient(q,axis=0); T/=np.linalg.norm(T,axis=1)[:,None]; U=np.cross(T,[0,0,1.]); U/=np.linalg.norm(U,axis=1)[:,None]+1e-9; B_=np.cross(T,U); s_=np.linspace(0,1,m+1)
        ph=side*(a[2]*1.5)+a[1]*1.2+r.normal(0,.55); tw=r.uniform(2.1,2.6); am=(r.uniform(.085,.135)*np.clip((s_-.16)/.38,0,1)**1.2*(1-.1*s_))[:,None]; an=(ph-tw*6.283*s_**1.08)[:,None]
        Gq.append(q+U*np.cos(an)*am*side+B_*np.sin(an)*am*.62); Gn.append(s_)
    Gq=np.array(Gq); s_=Gn[0]; out=[]
    for side in(1,-1):
        gi=np.where(S_[g]==side)[0]; idx=np.where(S_==side)[0]; D,K=cKDTree(p[g[gi]]).query(p[idx],k=4)
        # small locks inside a big one
        sub=r.choice(len(idx),900,replace=False); _,sk=cKDTree(p[idx[sub]]).query(p[idx]); so=r.normal(0,1,(900,3)); sph=r.random(900)*6.28
        for i,dd,kk,sj in zip(idx,D,K,sk):
            w=1/(dd+.02)**2; w/=w.sum(); W0=Gq[gi[kk]]; O=p[i]-p[g[gi[kk]]]
            near=np.clip((s_-.12)/.45,0,1)[:,None]**.8; allw=sum(w[t]*(W0[t]+O[t]) for t in range(4)); one=W0[0]+O[0]*np.clip(1-s_*.72,0,1)[:,None]*.9
            c=allw*(1-near)+one*near
            f=np.clip(s_*2.2,0,1)[:,None]; c=c+so[sj]*np.array([.030,.02,.034])*f+np.stack([np.sin(s_*9+sph[sj]),0*s_,np.cos(s_*8+sph[sj])],1)*.012*f
            e=r.normal(0,1,3)*np.array([.016,.012,.016]); c=c+e*f*(1.1-.55*s_[:,None])
            if r.random()<.022: c=c+(np.cumsum(r.normal(0,1,3))[None]*.035)*(s_[:,None]**1.3)+np.stack([np.sin(s_*12+i),0*s_,np.cos(s_*11+i)],1)*.022*f
            c[0]=p[i]; n_=int(len(c)*(1-.26*r.random()**2.2)); c=c[:n_]
            x=c[(c[:,1]<7.45)&(c[:,2]>.45)]
            if len(x) and (np.abs(x[:,0])<np.interp(x[:,1],[5.5,6.1,6.6,7.1,7.45],[.10,.32,.44,.50,.34])).any(): continue
            out.append(c.astype('f'))
    return out
def clothes(ex,ey,N):
    # the garment is the body itself, pushed out: it fits by itself
    cyl=lambda p:p[1]<np.interp(p[2],[-.6,0,.45,.9],[5.95,5.80,5.42,5.22] if male else [6.10,6.02,5.74,5.50])+.0*abs(p[0])
    kp=np.array([cyl(p) for p in bv]); fs=[f for f in bf if all(kp[i] for i in f)]; ids=sorted({i for f in fs for i in f}); mp={j:k for k,j in enumerate(ids)}
    v=bv[ids]+N[ids]*(.10 if male else .085); 
    m,b,nt=mat('cloth',Base_Color=c4('#2b2f36' if male else '#e6ddd2'),Roughness=.92); b.inputs['Sheen Weight'].default_value=.35; b.inputs['Sheen Roughness'].default_value=.5
    tx=nt.nodes.new('ShaderNodeTexWave' if not male else 'ShaderNodeTexNoise'); 
    tx.inputs['Scale'].default_value=30 if not male else 90
    bp=nt.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=.18 if not male else .25; bp.inputs['Distance'].default_value=.03; nt.links.new(tx.outputs['Fac'],bp.inputs['Height']); nt.links.new(bp.outputs['Normal'],b.inputs['Normal'])
    o=mesh('cloth',v,[[mp[i] for i in f] for f in fs],0,m)
    s=o.modifiers.new('sm','SMOOTH'); s.iterations=6; s.factor=.5
    s=o.modifiers.new('so','SOLIDIFY'); s.thickness=.06; s.offset=1
    s=o.modifiers.new('su','SUBSURF'); s.render_levels=2; s.levels=0
    # collar: a soft rib around the neck opening
    from collections import Counter
    ed=Counter(tuple(sorted((f[i],f[(i+1)%len(f)]))) for f in fs for i in range(len(f))); br=[e for e,c in ed.items() if c==1]; pts=np.array([bv[i]+N[i]*.12 for e in br for i in e if bv[i][1]>4.6])
    if len(pts):
        a=np.arctan2(pts[:,0],pts[:,2]-.0); o_=np.argsort(a); bins=np.linspace(-np.pi,np.pi,29); ring=[]
        for i in range(28):
            q=pts[(a>=bins[i])&(a<bins[i+1])]
            if len(q): ring.append(q.mean(0))
        cu=bpy.data.curves.new('col','CURVE'); cu.dimensions='3D'; cu.bevel_depth=.07 if male else .06; cu.bevel_resolution=5; sp=cu.splines.new('NURBS'); sp.points.add(len(ring)-1); sp.use_cyclic_u=True; sp.order_u=4; sp.resolution_u=6
        for i,x in enumerate(ring): sp.points[i].co=P(x)+(1,)
        oc=bpy.data.objects.new('col',cu); C.objects.link(oc); cu.materials.append(m)

    if male:
        tee,_,_=mat('tee',Base_Color=c4('#efeae4'),Roughness=.95)
        for o_ in list(C.objects):
            if o_.name.startswith('col'): o_.data.materials.clear(); o_.data.materials.append(tee)
        # the hood lies around the neck in two soft rolls, open in a V at the front
        def roll(R0,z0,y0,yb,th,wd,seed):
            n=72; k=20; v=[]; f=[]
            for i in range(n+1):
                a=(i/n*2-1)*math.pi*.965; b_=abs(a)/math.pi; x=R0*math.sin(a)*(1+.10*math.sin(b_*math.pi)); z=z0-R0*.86*math.cos(a)*1.; y=np.interp(b_,[0,.35,.7,.9,1],[yb,yb-.05,y0+.18,y0-.28,y0-.55]); tt=th*(1.05-.35*b_**3)
                for j in range(k):
                    q=j/k*2*math.pi; ou=wd*math.cos(q)*(1+.10*math.sin(a*5+seed)); v.append((x+math.sin(a)*ou*tt,y+tt*1.05*math.sin(q)+.03*math.sin(a*7+seed*2),z-math.cos(a)*ou*tt))
            for i in range(n):
                for j in range(k): f.append((i*k+j,i*k+(j+1)%k,(i+1)*k+(j+1)%k,(i+1)*k+j))
            o=mesh('hood',v,f,2,m); return v
        roll(.98,-.30,5.72,6.05,.26,1.05,0); roll(.80,-.28,5.60,5.98,.16,1.,2)
        mt,_,_=mat('ey',Base_Color=c4('#8b8780'),Roughness=.3,Metallic=1.)
        for sx in(-1,1):
            h=bvh.ray_cast(Vector((sx*.40,5.05,4)),Vector((0,0,-1)))[0]; z=(h[2] if h else 1)+.23
            z+=0; bpy.ops.mesh.primitive_torus_add(major_radius=.052,minor_radius=.017,location=P((sx*.40,5.06,z)),rotation=(math.pi/2,0,0)); bpy.context.object.data.materials.append(mt)
            c=bpy.data.curves.new('st','CURVE'); c.dimensions='3D'; c.bevel_depth=.032; s=c.splines.new('NURBS'); pt=[(sx*.40,5.07,z-.02),(sx*.41,5.0,z+.06),(sx*.43,4.6,z+.20),(sx*.42,4.0,z+.34),(sx*.44,3.4,z+.45)]; s.points.add(4); s.use_endpoint_u=True; s.order_u=4
            for i,x in enumerate(pt): s.points[i].co=P(x)+(1,)
            o=bpy.data.objects.new('st',c); C.objects.link(o); c.materials.append(m)
