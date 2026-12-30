import numpy as np,math,bpy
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
    bw=[]; bc='#1c120e' if male else '#5a3526'
    lift=(ey-7.2)+( .0)
    brow_y=max(V[[i for i in range(len(V)) if 0]] [:,1].max() if False else 0,0)
    up={'listen':.07,'think':.06,'grin':.02}.get(expr,0)
    for sx in(-1,1):
        n=520 if male else 380
        u=np.sort(rng.random(n)); 
        for t in u:
            x=ex-.20+t*(.44 if male else .48); arch=(.045 if male else .075)*math.sin(min(1,t*1.12)*math.pi*.78); y=ey+(.285 if male else .345)+arch-(.02*t if male else .03*t)+up
            th=(.036 if male else .020)*(1-.72*max(0,(t-.45)/.55))*(.75+.25*min(1,t*5)); y+=(rng.random()-.5)*2*th
            p,nn=surf(sx*x,y,0)
            if p is None: continue
            d=np.array([sx*(.55+.5*t),.75-.95*t,0]); d/=np.linalg.norm(d); ln=(.10 if male else .085)*(.7+.5*rng.random()); q=[p+nn*.002]
            for k in range(5):
                r=q[-1]+d*ln/5; pp,n2,_=push(r,.006+.004*k); q.append(pp)
            bw.append(np.array(q))
    curves('brows',bw,.0052 if male else .0045,hairmat(bc,.35))
    # ---- lashes along the lid edges (from the lash helpers)
    ls=[]
    def lid(ce,x,dr):
        # where the lid ends and the eyeball begins, looking from the front
        pz=None
        for y in np.arange(rl*1.02,-.03,-.003):
            yy=ce[1]+dr*y; h=bvh.ray_cast(Vector((x,yy,4)),Vector((0,0,-1)))[0]; q=rl**2-(x-ce[0])**2-(yy-ce[1])**2
            if q>0 and h and pz is not None and ce[2]+math.sqrt(q)>h[2]+.012: return np.array([x,yy+dr*.010,max(pz,ce[2]+math.sqrt(q))+.006])
            if h: pz=h[2]
        return None
    for ce in(np.array(EL),np.array(ER)):
        sgn=1 if ce[0]>0 else -1
        for k,m in((1,60 if male else 74),(0,24 if male else 30)):
            for t in np.linspace(-.93,1.04,m):
                p=lid(ce,ce[0]+sgn*t*rl*(1.0),1 if k else -1)
                if p is None: continue
                s=t; ou=max(0,s); ln=(.026+.030*(s+.93)+.046*ou if k else .018)*(1 if not male else .6)*(.85+.3*rng.random()); ver=1 if k else -1; blink=expr=='blink'; c=[p]
                for j in range(1,7):
                    v=j/6; up_=(-.55*v if blink else (v**1.5)*.95-.18*v)*ver if k else -v*.35
                    c.append(p+np.array([sgn*s*.5*ln*v,up_*ln,ln*(.75*v-.25*v*v)]))
                ls.append(np.array(c))
    if ls: curves('lash',ls,.0034 if not male else .0036,hairmat('#0d0806',.3),.1)
    clothes(ex,ey,N)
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
    p=t[:,0]+(t[:,1]-t[:,0])*u[:,:1]+(t[:,2]-t[:,0])*u[:,1:]; nn=np.cross(t[:,1]-t[:,0],t[:,2]-t[:,0]); nn/=np.linalg.norm(nn,axis=1)[:,None]; keep=np.array([x[1]>line(ang(x))+.02*r.random() and abs(x[0])<(.68 if x[1]<7.42 else .9) for x in p]); return p[keep],nn[keep],r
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
        import os; p=f'hair_{"a" if male else "j"}_{Q}.npz'
        c=(.0062/math.sqrt(max(Q,.3)),hairmat('#24150e',.24,.4),.35) if male else (.0068/math.sqrt(max(Q,.3)),hairmat('#5b3019',.22,.38),.4)
        if os.path.exists(p): z=np.load(p); cs=np.split(z['a'],z['i'])
        else: cs=fn(ex,ey,top); np.savez(p,a=np.concatenate(cs),i=np.cumsum([len(x) for x in cs])[:-1])
        curves('hair',cs,*c)
    return f
@cached
def aiden(ex,ey,top):
    line=interp([0,28,50,66,76,86,100,125,180],[7.86,7.87,7.80,7.55,7.02,7.02,7.42,6.95,6.62])
    p,nn,r=roots(int(26000*Q),line,2); cs=[]
    for a,n in zip(p,nn):
        A=ang(a); up=np.clip((a[1]-7.82)/.42,0,1)*np.clip((1.02-abs(a[0]))/.35,0,1); fr=np.clip(1-A/62,0,1)*np.clip((a[1]-7.72)/.3,0,1); up=max(up,fr*.9); part=a[0]+.42      # parted on his right
        L=.17+.40*up+.34*fr*up; L*=.88+.24*r.random()
        if part<=0: L=min(L,.24)
        side=1 if part>0 else -1; m=11; q=[a+n*.0]; st=L/m
        for k in range(m):
            v=k/m
            sweep=np.array([.62*side if part>0 else -.75,.0,-.35+.25*fr])
            if up>.05 and part<=0: d=n*(.75-.6*v)+np.array([-.55,.10-.75*v,-.55])
            elif up>.05: d=n*(1.05-1.15*v)*(.55+.75*fr)+sweep*(.35+.95*v)+np.array([0,.42*fr*(1-v)-.35*v,.50*fr*(1-v)-.55*fr*v])
            else: d=n*.42+np.array([0,-1.0,-.45 if A>60 else 0])
            d/=np.linalg.norm(d)+1e-9; x,_,_=push(q[-1]+d*st,.012+.035*up*v); q.append(x)
        cs.append(np.array(q))
    sh=[c for c in cs if np.linalg.norm(c[-1]-c[0])<.17]; lo=[c for c in cs if np.linalg.norm(c[-1]-c[0])>=.17]; cs=clump(lo,r,520,.6,1.1)+sh
    for i,c in enumerate(cs): c+=np.cumsum(r.normal(0,.0028,c.shape),0)
    return cs
@cached
def june(ex,ey,top):
    line=interp([0,22,45,62,74,86,100,130,180],[7.86,7.85,7.76,7.56,7.34,7.28,7.30,6.9,6.6])
    p,nn,r=roots(int(30000*Q),line,5); cs=[]
    for a,n in zip(p,nn):
        A=ang(a); side=1 if a[0]>-.16 else -1; fr=np.clip(1-A/62,0,1)*np.clip((a[1]-7.7)/.25,0,1); back=np.clip((A-80)/60,0,1)
        Ln=(3.0+.55*back)*(.9+.2*r.random()); m=44; st=Ln/m; q=[a.copy()]; ph=r.random()*.9+ (a[0]*2.2+a[2]*1.4); lay=.03+.17*r.random()
        d=n*.9+np.array([side*.75,.25,.18*fr]); d/=np.linalg.norm(d)
        for k in range(m):
            v=k/m; c=q[-1]
            out=np.array([side*(.95 if c[1]>7.55 else .10),0,(-.42 if c[1]>7.0 else .05)+( .05)])
            tgt=out*(1.0 if c[1]>7.45 else .25)+np.array([0,-.35-1.35*min(1,v*2.2),0])
            w=max(0,(v-.28))*1.5; wav=np.array([math.sin(k*.36+ph)*side,0,math.cos(k*.36+ph)])*.62*w
            d=d*.62+(tgt/np.linalg.norm(tgt)+wav)*.38; d/=np.linalg.norm(d); x=c+d*st
            # keep the face free: strands stay outside the cheeks
            if x[2]>.25 and x[1]<7.75:
                lim=.80+.06*np.clip((7.2-x[1])/1.0,0,1)+lay*.5
                if abs(x[0])<lim: x[0]+=(side*lim-x[0])*.5
            h=lay*(min(1,v*5) if x[1]>6.0 else 1)+.012; x,_,_=push(x,h if x[1]>5.55 else .16+lay*.6); q.append(x)
        q=np.array(q); bad=(np.abs(q[:,0])<.55)&(q[:,2]>.2)&(q[:,1]<6.6)
        if not bad.any(): cs.append(q)
    cs=clump(cs,r,420,.72,.9)
    tn=np.array([np.arccos(np.clip((np.diff(c,axis=0)[1:]*np.diff(c,axis=0)[:-1]).sum(1)/(np.linalg.norm(np.diff(c,axis=0)[1:],axis=1)*np.linalg.norm(np.diff(c,axis=0)[:-1],axis=1)+1e-9),-1,1)).sum() for c in cs]); lim=np.quantile(tn,.80); cs=[c for c,t in zip(cs,tn) if t<lim]
    cs=[c for c in cs if not ((np.abs(c[:,0])<.6)&(c[:,2]>.15)&(c[:,1]<6.7)).any()]
    for c in cs: c+=np.cumsum(r.normal(0,.0012,c.shape),0)
    return cs
def clothes(ex,ey,N):
    # the garment is the body itself, pushed out: it fits by itself
    cyl=lambda p:p[1]<np.interp(p[2],[-.6,0,.45,.9],[5.95,5.80,5.42,5.22] if male else [6.10,6.02,5.74,5.50])+.0*abs(p[0])
    kp=np.array([cyl(p) for p in bv]); fs=[f for f in bf if all(kp[i] for i in f)]; ids=sorted({i for f in fs for i in f}); mp={j:k for k,j in enumerate(ids)}
    v=bv[ids]+N[ids]*(.10 if male else .085); 
    m,b,nt=mat('cloth',Base_Color=c4('#23384a' if male else '#f3e3d3'),Roughness=.92); b.inputs['Sheen Weight'].default_value=.35; b.inputs['Sheen Roughness'].default_value=.5
    tx=nt.nodes.new('ShaderNodeTexWave' if not male else 'ShaderNodeTexNoise'); 
    tx.inputs['Scale'].default_value=9 if not male else 90
    bp=nt.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=.35 if not male else .25; bp.inputs['Distance'].default_value=.03; nt.links.new(tx.outputs['Fac'],bp.inputs['Height']); nt.links.new(bp.outputs['Normal'],b.inputs['Normal'])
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
