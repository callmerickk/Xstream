import json,math,numpy as np,bpy
from mathutils import Vector
from head import D
nz=lambda v:np.asarray(v,float)/np.linalg.norm(v)
def rot(ax,a):
    ax=nz(ax); K=np.array([[0,-ax[2],ax[1]],[ax[2],0,-ax[0]],[-ax[1],ax[0],0]]); return np.eye(3)+math.sin(a)*K+(1-math.cos(a))*K@K
def a2b(a,b):
    a,b=nz(a),nz(b); c=np.cross(a,b); s=np.linalg.norm(c); return np.eye(3) if s<1e-6 else rot(c,math.atan2(s,a@b))
def frame(h,p): h=nz(h); p=nz(np.array(p,float)-h*(np.array(p,float)@h)); return np.stack([h,p,np.cross(h,p)],1)
def run(g,pose,fr=0.):
    globals().update({k:g[k] for k in('V','F','mesh','mat','c4','P','C','male','skin','srgb','W','base','S')})
    for o in list(C.objects):
        if o.type in('MESH','CURVE','CURVES'): o.is_holdout=True
    sk=json.load(open(D+'rigs/default.mhskel')); wt=json.load(open(D+'rigs/default_weights.mhw'))['weights']; J=lambda b,e='head':V[sk['joints'][sk['bones'][b][e]]].mean(0)
    cloth=bpy.data.materials['cloth']; objs=[]
    HS=.86 if male else .80
    def arm(sd,T,H,PA,pole,curl,thumb=(0,0,0),spread=0,elbow=None,palm=False):
        x='.'+sd; sg=1 if sd=='L' else -1
        Sj,E0,W0=J('upperarm01'+x),J('lowerarm01'+x),J('wrist'+x); l1=np.linalg.norm(E0-Sj); l2=np.linalg.norm(W0-E0); T0=T; T=np.array(T,float)
        d=T-Sj; L=min(np.linalg.norm(d),(l1+l2)*.995); u=nz(d); T=Sj+u*L; a=(l1*l1-l2*l2+L*L)/(2*L); h=math.sqrt(max(l1*l1-a*a,0)); pl=np.array(pole,float); pl=nz(pl-u*(pl@u)); E=Sj+u*a+pl*h
        if elbow is not None: E=np.array(elbow,float); T=E+nz(np.array(T0,float)-E)*l2
        h0=J('finger3-1'+x)-W0; tip=J('finger3-3'+x,'tail')-J('finger3-1'+x); p0=tip-nz(h0)*(tip@nz(h0)); RH=frame(H,PA)@frame(h0,p0).T*HS
        RU=a2b(E0-Sj,E-Sj); RL=a2b(W0-E0,T-E); ax=nz(T-E); q=RH@nz(h0+0*p0); y0=RL@nz(p0); y1=RH@nz(p0); y0=y0-ax*(y0@ax); y1=y1-ax*(y1@ax); tw=math.atan2(np.cross(y0,y1)@ax,y0@y1)
        X={}
        def aff(R,c0,c1): return R,c1-R@c0
        X['upperarm01']=X['upperarm02']=aff(RU,Sj,Sj); X['lowerarm01']=aff(rot(ax,tw*.2)@RL,E0,E); X['lowerarm02']=aff(rot(ax,tw*.65)@RL,E0,E); hnd=aff(RH,W0,T); X['wrist']=hnd
        for k in range(1,5): X[f'metacarpal{k}']=hnd
        HH,PP=nz(RH@nz(h0)),nz(RH@nz(p0)); PP=nz(PP-HH*(PP@HH)); side=np.cross(HH,PP)
        for f in range(1,6):
            R,t=hnd
            for s in range(1,4):
                b=f'finger{f}-{s}'; c0=J(b+x); c=R@c0+t
                if f==1: ang=[side,PP,HH]; r=np.eye(3)
                an=(curl[f-1] if not isinstance(curl[f-1],(tuple,list)) else curl[f-1][s-1])
                r=rot(side,an) if f>1 else rot(nz(PP*.35+side*.9*1+HH*0),an)
                if s==1 and f>1: r=rot(PP,sg*spread*(f-3)*.5)@r
                if s==1 and f==1: r=rot(HH,thumb[0])@rot(PP,thumb[1])@rot(side,thumb[2])@r
                R=r@R; t=c-R@c0; X[b]=(R,t)
        n=len(V); acc=np.zeros((n,3)); ws=np.zeros(n); tot=np.zeros(n)
        for b,l in wt.items():
            i=np.array([int(q[0]) for q in l]); w=np.array([q[1] for q in l]); tot[i]+=w; k=b[:-2]
            if b.endswith(x) and k in X: R,t=X[k]; acc[i]+=w[:,None]*(V[i]@R.T+t); ws[i]+=w
        NV=acc+(np.clip(tot,1e-6,None)-ws)[:,None]*V; NV/=np.clip(tot,1e-6,None)[:,None]
        hand=np.zeros(n)
        for b,l in wt.items():
            if b.endswith(x) and (b.startswith('finger') or b.startswith('metac') or b.startswith('wrist')):
                for q in l: hand[int(q[0])]+=q[1]
        fs=[f for gg,f in F if gg=='body']; fa=[f for f in fs if min(ws[i] for i in f)>.22]
        ids=sorted({i for f in fa for i in f}); mp={j:k for k,j in enumerate(ids)}; vv=NV[ids]; ff=[[mp[i] for i in f] for f in fa]
        N=np.zeros_like(vv)
        for f in ff: N[f]+=np.cross(vv[f[1]]-vv[f[0]],vv[f[2]]-vv[f[0]])
        N/=np.linalg.norm(N,axis=1)[:,None]+1e-9; hh=hand[ids]
        along=((V[ids]-E0)@nz(W0-E0))/l2      # 0 elbow, 1 wrist
        col=np.repeat(base[None],len(vv),0); kn=np.zeros(len(vv))
        for f in range(1,6):
            for s in(2,3):
                R,t=X[f'finger{f}-{s}']; c=R@J(f'finger{f}-{s}'+x)+t; kn=np.maximum(kn,np.exp(-(np.linalg.norm(vv-c,axis=1)/.13)**2))
            R,t=X[f'finger{f}-3']; c=R@J(f'finger{f}-3'+x,'tail')+t; kn=np.maximum(kn,.8*np.exp(-(np.linalg.norm(vv-c,axis=1)/.14)**2))
        red=np.array(srgb('#c26a52' if male else '#e08a78')); col=col*(1-.38*kn[:,None])+red*.38*kn[:,None]
        if palm:
            # the inside of the hand: two soft pads, pinker skin, and the lines
            n1=np.clip(N@PP,0,1)*np.clip(hh,0,1); m1=J('finger1-1'+x); m1=X['finger1-1'][0]@m1+X['finger1-1'][1]; m5=hnd[0]@J('finger5-1'+x)+hnd[1]; m2=hnd[0]@J('finger2-1'+x)+hnd[1]
            pads=[(T*.42+m1*.38+m2*.20,.20,.085),(T*.52+m5*.48,.20,.060),(m2*.5+m5*.5,.26,.03)]
            for c,rd,am in pads: vv=vv+N*(am*HS*np.exp(-(np.linalg.norm(vv-c-PP*.12,axis=1)/(rd*HS*1.25))**2)*n1)[:,None]
            c=(T+m2+m5)/3; hol=np.exp(-(np.linalg.norm(vv-c-PP*.1,axis=1)/(.17*HS))**2)*n1; vv=vv-N*(.035*hol)[:,None]
            pk=np.array(srgb('#d9775c' if male else '#e88f82')); w=(n1**.7)[:,None]*(.20+.16*np.exp(-(np.linalg.norm(vv-c,axis=1)/.5)**4))[:,None]; col=col*(1-w)+pk*w
            tips=np.zeros(len(vv))
            for f in range(1,6): R,t=X[f'finger{f}-3']; q=R@J(f'finger{f}-3'+x,'tail')+t; tips=np.maximum(tips,np.exp(-(np.linalg.norm(vv-q,axis=1)/.15)**2)*n1)
            col=col*(1-.3*tips[:,None])+pk*.3*tips[:,None]
        vis=[f for f in ff if max(along[i] for i in f)>.80]
        def sub(fs_,v,nm,m,c=None,sb=2):
            q=sorted({i for f in fs_ for i in f}); r={j:k for k,j in enumerate(q)}; return mesh(nm,v[q],[[r[i] for i in f] for f in fs_],sb,m,None if c is None else c[q])
        objs.append(sub(vis,vv,'hand'+sd,skin,col,3))
        if palm:
            from mathutils.bvhtree import BVHTree
            bpy.context.view_layer.update(); dg=bpy.context.evaluated_depsgraph_get(); ho=objs[-1]; bv=BVHTree.FromObject(ho,dg); lm,lb,_=mat('ln',Base_Color=c4('#a9563c' if male else '#c2685a'),Roughness=.7)
            sd1=nz(m2-m5); Lh=np.linalg.norm((m2+m5)/2-T)
            def line(pts,wd):
                cu=bpy.data.curves.new('ln','CURVE'); cu.dimensions='3D'; cu.bevel_depth=wd; cu.bevel_resolution=2; q=[]
                for i in range(25):      # through the points, on the skin
                    u=i/24*(len(pts)-1); k=min(int(u),len(pts)-2); fu=u-k; p0,p1,p2,p3=[np.array(pts[min(max(j,0),len(pts)-1)],float) for j in(k-1,k,k+1,k+2)]
                    p=.5*((2*p1)+(p2-p0)*fu+(2*p0-5*p1+4*p2-p3)*fu**2+(3*p1-p0-3*p2+p3)*fu**3); a=p+PP*1.0; h,_,_,_=bv.ray_cast(Vector(P(a)),Vector(P(-PP)))
                    if h is not None: q.append(h)
                if len(q)<3: return
                sp=cu.splines.new('POLY'); sp.points.add(len(q)-1)
                for i,h in enumerate(q): sp.points[i].co=(*h,1); sp.points[i].radius=.25+.75*math.sin(math.pi*(i+.3)/(len(q)-.4))
                o=bpy.data.objects.new('ln',cu); C.objects.link(o); cu.materials.append(lm)
            at=lambda a,b:T+HH*(Lh*a)+sd1*(np.linalg.norm(m2-m5)*b)      # a: wrist to knuckles, b: little finger to thumb side
            W1=.011*HS
            line([at(.80,-.62),at(.74,-.25),at(.80,.12),at(.98,.36)],W1); line([at(.52,-.50),at(.60,-.1),at(.72,.35),at(.74,.62)],W1); line([at(.76,.62),at(.60,.30),at(.36,.10),at(.12,.04)],W1*1.1)
            for f in range(2,6):
                for s_,k_ in((1,.30),(2,0),(3,0)):
                    R,t=X[f'finger{f}-{s_}']; c0=R@J(f'finger{f}-{s_}'+x)+t; c1=R@J(f'finger{f}-{s_}'+x,'tail')+t; c0=c0+(c1-c0)*k_; wv=nz(np.cross(c1-c0,PP))*.062*HS*(1 if f<5 else .82); line([c0-wv,c0,c0+wv],W1*.62)
        sl=[f for f in ff if max(along[i] for i in f)<.97 and (elbow is None or min(along[i] for i in f)>-.02)]; wd=np.interp(along,[-1.2,0,.6,.9,1],[.13,.16,.17,.13,.06] if male else [.09,.09,.08,.06,.04])
        o=sub(sl,vv+N*wd[:,None],'slv'+sd,cloth,None,0); objs.append(o); o.hide_render=bool(g['A'].get('bare'))
        s=o.modifiers.new('sm','SMOOTH'); s.iterations=5; s.factor=.5; s=o.modifiers.new('so','SOLIDIFY'); s.thickness=.07; s.offset=1; s=o.modifiers.new('su','SUBSURF'); s.render_levels=2; s.levels=0
        tx=bpy.data.textures.new('wr','CLOUDS'); tx.noise_scale=.34; s=o.modifiers.new('d','DISPLACE'); s.texture=tx; s.strength=.05; s.mid_level=.5; s.texture_coords='GLOBAL'
        # the cuff
        cw=W0+(E0-W0)*.10; Rl,tl=X['lowerarm02']; c=Rl@cw+tl; e1=nz(np.cross(ax,[.2,.3,.9])); e2=np.cross(ax,e1); cu=bpy.data.curves.new('cf','CURVE'); cu.dimensions='3D'; cu.bevel_depth=.085 if male else .05; cu.bevel_resolution=5; sp=cu.splines.new('NURBS'); sp.points.add(15); sp.use_cyclic_u=True; sp.order_u=4
        near=vv[(along>.8)&(along<1.0)]; rr=.33
        for i in range(16):
            an=i/16*6.283; dr=e1*math.cos(an)+e2*math.sin(an); q=near-c; pr=q@dr; ok=(np.abs(q@ax)<.25); rr=pr[ok].max() if ok.any() else .3; sp.points[i].co=P(c+dr*(rr+.05))+(1,)
        oc=bpy.data.objects.new('cf',cu); C.objects.link(oc); cu.materials.append(cloth); objs.append(oc)
        return dict(hand=hnd,H=HH,P=PP,side=side,T=T,X=X,J=lambda b,e='head':(lambda Rt:Rt[0]@J(b+x,e)+Rt[1])(X.get(b,hnd)))
    def box(c,R,sz,m,bev=.06,seg=6):
        bpy.ops.mesh.primitive_cube_add(size=1); o=bpy.context.object; o.data.transform(__import__('mathutils').Matrix.Diagonal((*sz,1))); 
        from mathutils import Matrix
        Q=np.array([P(R[:,i]) for i in range(3)]).T; o.matrix_world=Matrix.Translation(P(c))@Matrix(Q.tolist()).to_4x4()
        b=o.modifiers.new('b','BEVEL'); b.width=bev; b.segments=seg; o.data.materials.append(m); bpy.ops.object.shade_smooth(); 
        n=o.modifiers.new('w','WEIGHTED_NORMAL'); return o
    def phone(c,up,face,sc=1.):
        """face: where the screen looks"""
        sc*=.90; R=np.stack([np.cross(nz(up),nz(face)),nz(up),nz(face)],1); body,_,_=mat('ph',Base_Color=c4('#15151a'),Roughness=.32,Metallic=.7); scr,b,_=mat('sc',Base_Color=c4('#0a0a0e'),Roughness=.1); b.inputs['Emission Color'].default_value=c4('#bcd4ff'); b.inputs['Emission Strength'].default_value=1.6
        c=np.array(c,float); box(c,R,(.74*sc,1.52*sc,.085),body,.1*sc); box(c+R[:,2]*.05,R,(.68*sc,1.45*sc,.006),scr,.002)
        cam,_,_=mat('cm',Base_Color=c4('#26262e'),Roughness=.25,Metallic=.6); gl,_,_=mat('gl',Base_Color=c4('#05060a'),Roughness=.03,Metallic=.2); cc=c-R[:,2]*.055-R[:,0]*0+R[:,1]*.50*sc; box(cc+R[:,0]*.17*sc,R,(.30*sc,.34*sc,.05),cam,.08*sc)
        for i in(-1,1):
            bpy.ops.mesh.primitive_uv_sphere_add(radius=.066*sc,location=P(cc+R[:,0]*.17*sc+R[:,1]*.082*i*sc-R[:,2]*.02)); bpy.context.object.scale=(1,.5,1); bpy.context.object.data.materials.append(gl); bpy.ops.object.shade_smooth()
        return R
    if pose=='fore':      # only the forearm, straight up, the inside of the hand to you; fr = how the wrist gives way
        E1=np.array([0,4.55,2.4]); q=fr*.34
        arm('R',E1+np.array([.0,1.,.02]),(math.sin(q)+.02,math.cos(q),.02),(0,.02,1),(0,-1,0),[(.05,.06,.05),(.10,.12,.08),(.07,.10,.08),(.10,.13,.09),(.16,.17,.10)],thumb=(0,.30,0),spread=.34,elbow=E1,palm=True)
    if pose=='wave':
        sd=A_=g['A'].get('sd','R'); k=-1 if sd=='R' else 1; an=.34*math.sin(fr*2*math.pi); dirn=np.array([k*(.16+math.sin(an)*.9),math.cos(an),.12])
        E_=np.array([k*1.62,4.30,1.0]); arm(sd,E_+nz(np.array([k*(.03+math.sin(an)*.55),1,.28]))*2.02,dirn,(k*-.10,-.05,1),(k*.55,-1,.1),[(.05,.05,.05),(-.32,-.18,-.10),(-.36,-.18,-.1),(-.34,-.18,-.1),(-.28,-.18,-.1)],thumb=(0,k*-.35,0),spread=.30)
    if pose=='hi':      # waves inside the window: the elbow stays in front of the chest
        an=.42*math.sin(fr*2*math.pi); d=np.array([-.10-math.sin(an)*.9,math.cos(an),.05]); arm('R',np.array([-1.28-math.sin(an)*.42,6.02,1.75]),d,(.10,-.05,1),(-.3,-1,.25),[(.05,.05,.05),(-.32,-.18,-.10),(-.36,-.18,-.1),(-.34,-.18,-.1),(-.28,-.18,-.1)],thumb=(0,.35,0),spread=.30)
    if g['A'].get('bare'):
        pass
    if pose=='kiss0':
        arm('R',(-.72,5.72,2.05) if male else (-.66,5.78,1.98),(.60,.80,-.42),(.25,.30,-1),(-1,-.9,.1),[(.1,.1,.1),(-.05,.05,.05),(-.05,.05,.05),(-.03,.05,.05),(0,.08,.05)],spread=.05)
    if pose=='kiss1':
        arm('R',(-.95,5.55,3.0),(-.22,.42,.9),(.10,.92,-.35),(-1,-1,.1),[(.1,.1,.1),(-.18,-.08,-.05),(-.2,-.08,-.05),(-.18,-.08,-.05),(-.14,-.08,-.05)],spread=.22)
    if pose=='sill':    # both hands on the edge; fr = how far the body has pushed itself up
        y=5.02-1.25*fr
        for sd,k in(('L',1),('R',-1)): arm(sd,(k*.86,y+.10,1.62),(k*-.06,-.10,1),(0,-1,-.12),(k*1,-.15+.7*fr,-.5),[(.15,.15,.1),(.25,.75,.55),(.25,.78,.55),(.28,.78,.55),(.32,.78,.5)],spread=.10)
    if pose=='phone':
        # held in the right hand, low before the chest; the thumb moves over the glass
        c=np.array([-.40,5.62,2.35]); up=nz([.10,1,.30]); face=nz([.12,.22,-1]); R=phone(c,up,face); rgt=np.cross(up,face)
        # palm behind the phone's side
        arm('R',c-up*.82+rgt*.36-face*.34,up*1.0-rgt*.55*1,face*.75-rgt*.6,(-.9,-1,-.1),[(.25-.22*fr,.10,.25),(.15,.75,.75),(.12,.80,.8),(.15,.85,.8),(.2,.9,.8)],thumb=(0,.0,0))
    if pose=='call':
        up=nz([.10,1,-.16]); face=nz([-1,.10,.10]); c=np.array([1.06,6.60,.50]) if male else np.array([1.16,6.48,1.02]); phone(c,up,face,.96)
        arm('L',c-up*.94+np.array([.20,-.06,.04]),up*1.+np.array([.05,0,-.05]),face,(1,-1,.25),[(.1,.1,.1),(.22,.85,.7),(.24,.85,.7),(.28,.85,.7),(.32,.85,.7)],thumb=(0,0,0))
    if pose=='book':
        cv,_,_=mat('cover',Base_Color=c4('#8f1d2b' if male else '#1f4f63'),Roughness=.55); pg,_,_=mat('pages',Base_Color=c4('#efe6d6'),Roughness=.85); gd,_,_=mat('gold',Base_Color=c4('#d8ab54'),Roughness=.3,Metallic=1.)
        c=np.array([0 if male else -.22,5.22,2.25]); up=nz([0,1,.50]); bk=nz(np.cross([1,0,0],up))
        fc=-bk if bk[2]>0 else bk      # pages look at the reader
        for k in(-1,1):
            r=nz(np.array([k,0,0])*.93-fc*-.0+(-fc)*-.36*1); r=nz(r-up*(r@up)); n=np.cross(r,up)*(1); n=n if n@fc>0 else -n; R=np.stack([r,up,np.cross(r,up)],1); m=c+r*.62
            box(m-n*.05,R,(1.22,1.66,.035),cv,.015); box(m+n*.035+up*.0-r*.02,R,(1.12,1.54,.13),pg,.03)
            if k<0 or 1:
                box(m-n*.071,R,(.72,.03,.006),gd,.001); box(m-n*.071+up*.62,R,(.95,.018,.006),gd,.001); box(m-n*.071-up*.62,R,(.95,.018,.006),gd,.001)
            w=c+r*1.02-up*1.18-n*.30; arm('R' if k<0 else 'L',w,up*1.-r*.10,n*.9-r*.35,(k*1.,-.9,-.1),[(.2,.25,.2),(.05,.3,.3),(.05,.32,.3),(.05,.35,.3),(.1,.4,.3)],thumb=(0,0,0))
        box(c-fc*.07,np.stack([np.array([1.,0,0]),up,np.cross([1.,0,0],up)],1),(.14,1.66,.05),cv,.02)
