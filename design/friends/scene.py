import bpy,math,numpy as np,sys,os
from mathutils import Vector
A=dict(a.split('=') for a in sys.argv[1:]); W=int(A.get('x',300)); r=np.random.default_rng(4)
bpy.ops.wm.read_factory_settings(use_empty=True); S=bpy.context.scene; C=bpy.context.collection
lin=lambda h:tuple((int(h[i:i+2],16)/255)**2.2 for i in(1,3,5))+(1,)
def M(n,c='#888888',ro=.5,me=0,em=None,es=1,**k):
    m=bpy.data.materials.new(n); m.use_nodes=True; b=m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value=lin(c); b.inputs['Roughness'].default_value=ro; b.inputs['Metallic'].default_value=me
    if em: b.inputs['Emission Color'].default_value=lin(em); b.inputs['Emission Strength'].default_value=es
    for a,v in k.items(): b.inputs[a.replace('_',' ')].default_value=v
    return m
def bump(m,s,st,d,tex='ShaderNodeTexNoise',sc=(1,1,1)):
    nt=m.node_tree; b=nt.nodes['Principled BSDF']; tc=nt.nodes.new('ShaderNodeTexCoord'); mp=nt.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=sc; t=nt.nodes.new(tex); t.inputs['Scale'].default_value=s; bp=nt.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=st; bp.inputs['Distance'].default_value=d
    nt.links.new(tc.outputs['Object'],mp.inputs[0]); nt.links.new(mp.outputs[0],t.inputs['Vector']); nt.links.new(t.outputs['Fac'],bp.inputs['Height']); nt.links.new(bp.outputs[0],b.inputs['Normal'])
def box(p,s,m,bv=.02):
    bpy.ops.mesh.primitive_cube_add(size=1,location=p); o=bpy.context.object; o.scale=s; bpy.ops.object.transform_apply(location=False,rotation=False,scale=True); o.data.materials.append(m)
    if bv: q=o.modifiers.new('b','BEVEL'); q.width=bv; q.segments=2
    return o
def light(t,loc,e,c,size=.5,to=None):
    l=bpy.data.lights.new('l',t); l.energy=e; l.color=c
    if t=='AREA': l.size=size
    else: l.shadow_soft_size=size
    o=bpy.data.objects.new('l',l); C.objects.link(o); o.location=loc
    if to: o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat('-Z','Y').to_euler()
# two people from behind: coats turned on a lathe, with folds
def person(x,y,h,coat,hair,long,lean):
    cm=M('coat',coat,.8,Sheen_Weight=.3); bump(cm,40,.2,.01); hm=M('hair',hair,.38); bump(hm,18,.8,.05,sc=(3,3,.4)); sk=M('sk','#c98d6a',.5); lg=M('leg','#15181d',.7)
    pr=[(.0,.52),(.27,.50),(.265,.62),(.25,.8),(.225,1.0),(.205,1.12),(.225,1.25),(.25,1.38),(.235,1.45),(.15,1.51),(.075,1.55),(.07,1.62)]
    vv=[];ff=[];n=96
    for i,(a,z) in enumerate(pr):
        for j in range(n):
            t=j/n*2*math.pi; fo=1+.05*max(0,1-(z-.5)/.5)*math.sin(t*9+x*5); w=1.0 if z<1.2 else 1.12; vv.append((a*w*fo*math.cos(t),a*.66*fo*math.sin(t),z))
    for i in range(len(pr)-1):
        for j in range(n): ff.append((i*n+j,i*n+(j+1)%n,(i+1)*n+(j+1)%n,(i+1)*n+j))
    e=bpy.data.objects.new('p',None); C.objects.link(e)
    def add(o): o.parent=e
    m=bpy.data.meshes.new('c'); m.from_pydata(vv,[],ff); o=bpy.data.objects.new('c',m); C.objects.link(o); m.materials.append(cm); [setattr(p,'use_smooth',True) for p in m.polygons]; o.modifiers.new('s','SUBSURF').render_levels=1; add(o)
    def tube(p,ra,mt,t1=1):
        cu=bpy.data.curves.new('t','CURVE'); cu.dimensions='3D'; cu.bevel_depth=ra; cu.bevel_resolution=6; cu.use_fill_caps=True; s=cu.splines.new('NURBS'); s.points.add(len(p)-1); s.use_endpoint_u=True; s.order_u=3
        for i,q in enumerate(p): s.points[i].co=(*q,1); s.points[i].radius=1+(t1-1)*i/(len(p)-1)
        o=bpy.data.objects.new('t',cu); C.objects.link(o); cu.materials.append(mt); add(o)
    for sx in(-1,1): tube([(sx*.09,0,.6),(sx*.095,0,.3),(sx*.09,0,.05)],.062,lg,.75); tube([(sx*.09,-.03,.04),(sx*.095,.12,.03)],.05,lg)
    s1=1 if lean>0 else -1
    tube([(-s1*.25,0,1.42),(-s1*.33,.0,1.15),(-s1*.30,.06,.86)],.072,cm,.8); tube([(s1*.25,0,1.42),(s1*.31,.06,1.18),(s1*.17,.2,1.22)],.072,cm,.8)
    bpy.ops.mesh.primitive_uv_sphere_add(radius=.105,location=(0,.015,1.70),segments=48,ring_count=32); o=bpy.context.object; o.scale=(.92,1.05,1.18); o.data.materials.append(sk); bpy.ops.object.shade_smooth(); add(o)
    bpy.ops.mesh.primitive_uv_sphere_add(radius=.125,location=(0,-.012,1.735),segments=48,ring_count=32); o=bpy.context.object; o.scale=(.98,1.02,1.08); o.data.materials.append(hm); bpy.ops.object.shade_smooth(); add(o)
    if long:
        for k in range(26):
            a=math.pi*(1+k/25); rx=.10*math.cos(a); ry=.075*math.sin(a)-.03; tube([(rx,ry,1.74),(rx*1.25,ry-.03,1.60),(rx*1.35+.01*math.sin(k),ry-.06,1.42),(rx*1.1+.02*math.sin(k*2),ry-.05,1.20+.03*math.sin(k*3))],.026,hm,.35)
    e.location=(x,y,.06); e.scale=(h,h,h); e.rotation_euler=(0,lean,.0)

def world(st,e):
    w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; nt=w.node_tree; bg=nt.nodes['Background']; tc=nt.nodes.new('ShaderNodeTexCoord'); sp=nt.nodes.new('ShaderNodeSeparateXYZ'); ra=nt.nodes.new('ShaderNodeValToRGB'); nt.links.new(tc.outputs['Generated'],sp.inputs[0]); nt.links.new(sp.outputs['Z'],ra.inputs[0]); nt.links.new(ra.outputs[0],bg.inputs[0]); el=ra.color_ramp.elements; el[0].position=st[0][0]; el[0].color=lin(st[0][1]); el[1].position=st[-1][0]; el[1].color=lin(st[-1][1])
    for p,c in st[1:-1]: q=el.new(p); q.color=lin(c)
    bg.inputs[1].default_value=e
def sph(p,rr,m,sc=(1,1,1)):
    bpy.ops.mesh.primitive_uv_sphere_add(radius=rr,location=p,segments=96,ring_count=64); o=bpy.context.object; o.scale=sc; bpy.ops.object.shade_smooth(); o.data.materials.append(m); return o
def noise(X,Y,sd,oc=6):
    from mathutils import noise as N
    return np.array([N.fractal(Vector((x,y,sd)),.9,2.1,oc) for x,y in zip(X.ravel(),Y.ravel())]).reshape(X.shape)
def grid(X,Y,Z,m):
    h,w_=X.shape; v=np.c_[X.ravel(),Y.ravel(),Z.ravel()]; f=[(i*w_+j,i*w_+j+1,(i+1)*w_+j+1,(i+1)*w_+j) for i in range(h-1) for j in range(w_-1)]; q=bpy.data.meshes.new('g'); q.from_pydata([tuple(x) for x in v],[],f); o=bpy.data.objects.new('g',q); C.objects.link(o); q.materials.append(m); [setattr(p,'use_smooth',True) for p in q.polygons]; return o
LENS=40; FD=14; EV=.35; n=A['n']
if n=='road':
    rd=M('rd','#15161a',.16); bump(rd,60,.25,.01); bpy.ops.mesh.primitive_plane_add(size=1,location=(0,100,0)); q=bpy.context.object; q.scale=(9,240,1); q.data.materials.append(rd)
    ds=M('ds','#2a1c16',.9); bpy.ops.mesh.primitive_plane_add(size=600,location=(0,200,-.05)); bpy.context.object.data.materials.append(ds)
    ln=M('ln','#f2c04a',.5,em='#ffb52e',es=.7); [box((0,2+i*5,.012),(.16,2.4,.01),ln,0) for i in range(34)]; wl=M('wl','#e8e8e8',.5,em='#ffffff',es=.18); [box((x,100,.012),(.12,220,.01),wl,0) for x in(-4,4)]
    sph((3,170,17),21,M('sun','#000000',em='#ff3a16',es=1.5)); po=M('po','#0c0d10',.5); 
    for i in range(9):
        for x in(-5.6,5.6): box((x,8+i*13,2.6),(.1,.1,5.2),po); box((x*.9,8+i*13,5.2),(1.1,.09,.08),po); sph((x*.81,8+i*13,5.1),.09,M('l','#000000',em='#ffd9a0',es=30))
    cr=M('car','#8d0f12',.12,.4,Coat_Weight=1.); gl=M('gl','#050608',.05); tl=M('tl','#000000',em='#ff1206',es=26); X=1.85
    box((X,11,.62),(1.86,4.3,.62),cr,.22); box((X,11.2,1.12),(1.5,2.3,.62),gl,.26); box((X,11.2,1.42),(1.3,1.7,.08),cr,.04); [box((X+a,8.83,.72),(.44,.06,.13),tl,.02) for a in(-.62,.62)]; [sph((X+a,b,.34),.34,gl,(.45,1,1)) for a in(-.84,.84) for b in(9.6,12.5)]
    light('POINT',(X,8.2,.7),60,(1,.08,.04),.3); light('AREA',(-5,2,8),700,(.45,.6,1),4,(1,10,0)); world([(0,'#d8552c'),(.06,'#8a2c3a'),(.2,'#2a1a3a'),(.6,'#0a0c1c')],.5); CL=(-.9,-1.2,1.35); CT=(.75,14,2.6); FD=12; LENS=36
if n=='spiti':
    X,Y=np.meshgrid(np.linspace(-90,90,260),np.linspace(6,190,260)); rg=1-np.abs(noise(X*.021,Y*.021,3.)); Z=rg**2.4*46*np.clip((Y-28)/70,0,1)*(1.05-.45*np.exp(-((X-4)/16)**2))+noise(X*.12,Y*.12,9.,4)*1.0-9
    m=M('mt','#5d4a44',.9); nt=m.node_tree; b=nt.nodes['Principled BSDF']; ge=nt.nodes.new('ShaderNodeNewGeometry'); sp=nt.nodes.new('ShaderNodeSeparateXYZ'); s2=nt.nodes.new('ShaderNodeSeparateXYZ'); nt.links.new(ge.outputs['Position'],sp.inputs[0]); nt.links.new(ge.outputs['Normal'],s2.inputs[0]); ma=nt.nodes.new('ShaderNodeMath'); ma.operation='MULTIPLY_ADD'; ma.inputs[1].default_value=.036; nt.links.new(sp.outputs['Z'],ma.inputs[0]); mb=nt.nodes.new('ShaderNodeMath'); mb.operation='MULTIPLY_ADD'; mb.inputs[1].default_value=1.1; mb.inputs[2].default_value=-1.0; nt.links.new(s2.outputs['Z'],mb.inputs[0]); nt.links.new(mb.outputs[0],ma.inputs[2]); ra=nt.nodes.new('ShaderNodeValToRGB'); nt.links.new(ma.outputs[0],ra.inputs[0]); ra.color_ramp.elements[0].position=.02; ra.color_ramp.elements[0].color=lin('#5a463f'); ra.color_ramp.elements[1].position=.2; ra.color_ramp.elements[1].color=lin('#f3f6fb'); nt.links.new(ra.outputs[0],b.inputs['Base Color']); bump(m,1.2,.5,.5); grid(X,Y,Z,m)
    wh=M('wh','#efe6d8',.8); rr=M('rr','#8e2018',.7); wn=M('wn','#000000',em='#ffb050',es=9); 
    for i,(x,z,s) in enumerate(((3.2,-3.2,1.),(4.6,-2.5,1.15),(6.1,-1.6,1.3),(4.2,-1.2,.9),(5.4,-.3,1.),(7.3,-3.,1.),(2.2,-4,.8))):
        box((x,20+i*.3,z),(1.5*s,1.4,1.2*s),wh,.05); box((x,20+i*.3,z+.62*s),(1.6*s,1.5,.13),rr,.03); [box((x+a*s,19.25+i*.3,z),(.17,.06,.26),wn,.0) for a in(-.4,0,.4)]
    X,Y=np.meshgrid(np.linspace(-14,18,150),np.linspace(5,26,120)); grid(X,Y,np.exp(-((X-5.2)/3.6)**2-((Y-21)/5)**2)*5.6-6.3+noise(X*.35,Y*.35,2.,5)*.6,m)
    sun=bpy.data.lights.new('s','SUN'); sun.energy=5.5; sun.color=(1,.66,.42); sun.angle=.02; so=bpy.data.objects.new('s',sun); C.objects.link(so); so.rotation_euler=(1.15,0,-1.05); world([(0,'#f3c9a4'),(.12,'#a9c4d4'),(.4,'#3f7fa3'),(.8,'#123b5e')],.75); CL=(0,-4,1.); CT=(2.2,20,4.6); LENS=38; FD=24; EV=.1
if n=='moon':
    mo=M('mo','#000000'); nt=mo.node_tree; b=nt.nodes['Principled BSDF']; t=nt.nodes.new('ShaderNodeTexNoise'); t.inputs['Scale'].default_value=.075; t.inputs['Detail'].default_value=9; tc=nt.nodes.new('ShaderNodeTexCoord'); nt.links.new(tc.outputs['Object'],t.inputs['Vector']); ra=nt.nodes.new('ShaderNodeValToRGB'); ra.color_ramp.elements[0].position=.38; ra.color_ramp.elements[0].color=lin('#b08d6a'); ra.color_ramp.elements[1].position=.62; ra.color_ramp.elements[1].color=lin('#fff0d2'); nt.links.new(t.outputs['Fac'],ra.inputs[0]); nt.links.new(ra.outputs[0],b.inputs['Emission Color']); b.inputs['Emission Strength'].default_value=1.5; sph((7,120,34),27,mo)
    bl=M('bl','#1d1834',.8); wn=[M('w1','#000000',em='#ffb24e',es=5),M('w2','#000000',em='#8f7bff',es=2.2)]
    for i in range(46):
        x=r.uniform(-26,26); y=r.uniform(20,62); h=r.uniform(4,11)*(1-.35*math.exp(-(x/7)**2)); s=r.uniform(2.4,4.4); box((x,y,h/2-7),(s,s,h),bl,.03)
        for a in range(int(s/.7)):
            for c_ in range(int(h/1.1)):
                if r.random()<.3: box((x-s/2+.45+a*.7,y-s/2-.02,-7+.7+c_*1.1),(.3,.05,.5),wn[int(r.random()<.25)],0)
        if r.random()<.4: bpy.ops.mesh.primitive_cylinder_add(radius=.45,depth=1,location=(x,y,h-6.4)); bpy.context.object.data.materials.append(bl)
    tr=M('tr','#3a2c4e',.7); bump(tr,12,.3,.02); box((0,3.4,-.12),(9,3.6,.24),tr); box((0,5.1,.28),(9,.16,.62),tr,.03); person(-.62,3.9,1.1,'#28344f','#0f0b0c',0,.0); person(.62,3.9,1.02,'#a04a5c','#1d0f0b',1,.0)
    for i in range(17): t_=i/16; sph((-4.4+8.8*t_,4.6,3.6-1.1*math.sin(t_*math.pi)),.05,M('b','#000000',em='#ffd28a',es=22))
    light('AREA',(2,8,4.2),420,(1,.82,.6),2,(0,3.6,1.2)); light('AREA',(-4,-1,3),70,(.55,.5,1),3,(0,3.9,1.2)); world([(0,'#7a4a86'),(.1,'#3f2c6e'),(.4,'#17123c'),(.8,'#070818')],.55); CL=(0,-3.6,1.7); CT=(.4,8,3.5); LENS=38; FD=7.6
if n=='boat':
    sea=M('sea','#0b3a44',.07); bump(sea,.8,.6,.5,sc=(1,.4,1)); bpy.ops.mesh.primitive_plane_add(size=600,location=(0,200,0)); bpy.context.object.data.materials.append(sea); sph((-6,190,13),14,M('sun','#000000',em='#ffd27a',es=6))
    wd=M('wd','#5a2f1a',.4); bump(wd,2,.4,.03,sc=(1,8,8)); vv=[];ff=[];nn=40;mm=15
    for i in range(nn+1):
        t=i/nn*2-1; b_=(1-abs(t)**2.6)*.78; z0=.95+.75*abs(t)**2.4
        for j in range(mm): a=(j/(mm-1)*2-1); vv.append((t*3.3,a*b_,z0-(1-abs(a)**2.4)*(.95+.2*(1-t*t))))
    for i in range(nn):
        for j in range(mm-1): ff.append((i*mm+j,i*mm+j+1,(i+1)*mm+j+1,(i+1)*mm+j))
    e=bpy.data.objects.new('e',None); C.objects.link(e); q=bpy.data.meshes.new('b'); q.from_pydata(vv,[],ff); o=bpy.data.objects.new('b',q); C.objects.link(o); q.materials.append(wd); [setattr(p,'use_smooth',True) for p in q.polygons]; x=o.modifiers.new('s','SOLIDIFY'); x.thickness=.09; o.parent=e
    bpy.ops.mesh.primitive_cylinder_add(radius=.055,depth=5.4,location=(-.3,0,3.)); o=bpy.context.object; o.data.materials.append(wd); o.parent=e
    U_,V_=np.meshgrid(np.linspace(0,1,40),np.linspace(0,1,50)); w_=(1-V_)**.9; sl=M('sl','#d9552c',.85,Subsurface_Weight=.4); bump(sl,1,.4,.05,sc=(1,1,7)); o=grid(-.22+U_*w_*3.0,-.55*np.sin(U_*math.pi)*w_-.05,1.25+V_*4.3+U_*w_*.35,sl); o.parent=e; o=grid(-.42-U_*w_*1.7,-.35*np.sin(U_*math.pi)*w_-.05,1.35+V_*3.4,M('s2','#f0d9b4',.85)); o.parent=e
    e.location=(.5,15,-.25); e.rotation_euler=(.03,-.04,.42); light('AREA',(-4,20,6),900,(1,.7,.4),3,(0,15,3)); light('AREA',(4,4,7),500,(.7,.8,1),4,(0,15,2))
    for i in range(9): 
        x,z=r.uniform(-7,7),r.uniform(7,12); bw=M('bd','#1a1a1e'); [box((x+s*.2,30,z),(.42,.05,.05),bw,0).__setattr__('rotation_euler',(0,s*.45,0)) for s in(-1,1)]
    world([(0,'#ffb061'),(.07,'#f0785a'),(.22,'#8d5a86'),(.5,'#2a4a78'),(.85,'#10284a')],.8); CL=(0,-2,2.); CT=(.2,15,4.); LENS=40; FD=17; EV=.0
cam=bpy.data.cameras.new('c'); cam.lens=LENS; co=bpy.data.objects.new('c',cam); C.objects.link(co); S.camera=co; co.location=CL; tt=Vector(CT); co.rotation_euler=(tt-co.location).to_track_quat('-Z','Y').to_euler(); cam.dof.use_dof=True; cam.dof.focus_distance=FD; cam.dof.aperture_fstop=1.6
S.view_layers[0].use_pass_mist=True; S.world.mist_settings.start=6; S.world.mist_settings.depth=95
S.render.engine='CYCLES'; S.cycles.samples=int(A.get('s',24)); S.cycles.use_denoising=True; S.cycles.max_bounces=5; S.render.resolution_x=W; S.render.resolution_y=int(W*1.5); S.view_settings.view_transform='AgX'; S.view_settings.look='AgX - Medium High Contrast'; S.view_settings.exposure=EV
S.render.filepath=os.path.abspath(A.get('o',A['n']+'.png')); bpy.ops.render.render(write_still=True)
