import bpy,math,sys
from mathutils import Vector
from shapely.geometry import Polygon,Point,LineString,box
from shapely.ops import unary_union
from shapely import affinity as af
def hx(h,a=1):
    h=h.lstrip('#');c=[int(h[i:i+2],16)/255 for i in(0,2,4)]
    return tuple((x/12.92 if x<=.04045 else((x+.055)/1.055)**2.4) for x in c)+(a,)
def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s=bpy.context.scene;s.render.engine='CYCLES';s.cycles.device='CPU'
    s.view_settings.view_transform='Khronos PBR Neutral'
    w=bpy.data.worlds.new('w');s.world=w;w.use_nodes=True
    n=w.node_tree.nodes;bg=n.get('Background') or n.new('ShaderNodeBackground')
    out=n.get('World Output') or n.new('ShaderNodeOutputWorld');w.node_tree.links.new(bg.outputs[0],out.inputs[0])
    bg.inputs[0].default_value=(.5,.55,.65,1);bg.inputs[1].default_value=.35
    return s
def mat(c,rough=.22,metal=0,coat=.6,trans=0,ior=1.45,emit=0,ec=None,sss=0):
    m=bpy.data.materials.new('m');m.use_nodes=True;b=[x for x in m.node_tree.nodes if x.type=='BSDF_PRINCIPLED'][0]
    def s(k,v):
        if k in b.inputs:b.inputs[k].default_value=v
    s('Base Color',hx(c));s('Roughness',rough);s('Metallic',metal);s('Coat Weight',coat);s('Coat Roughness',.04)
    s('Transmission Weight',trans);s('IOR',ior)
    if emit:s('Emission Color',hx(ec or c));s('Emission Strength',emit)
    if sss:s('Subsurface Weight',sss);s('Subsurface Radius',(.4,.2,.1));s('Subsurface Scale',.3)
    return m
def link(o,m,loc=(0,0,0),rot=(0,0,0)):
    if o.name not in bpy.context.scene.collection.objects and not o.users_collection:bpy.context.scene.collection.objects.link(o)
    if m:o.data.materials.clear();o.data.materials.append(m)
    o.location=loc;o.rotation_euler=[math.radians(x) for x in rot];return o
def slab(g,depth,bev,m,loc=(0,0,0),rot=(0,0,0),rd=.05):
    """a shape with thickness and soft round edges"""
    g=g.buffer(-bev-rd,quad_segs=24).buffer(rd,quad_segs=24)
    cu=bpy.data.curves.new('c','CURVE');cu.dimensions='2D';cu.fill_mode='BOTH';cu.extrude=max(depth/2-bev,.001);cu.bevel_depth=bev;cu.bevel_resolution=10
    for p in(g.geoms if hasattr(g,'geoms') else[g]):
        for ring in[p.exterior,*p.interiors]:
            pts=list(ring.segmentize(.05).coords)[:-1]
            sp=cu.splines.new('POLY');sp.points.add(len(pts)-1)
            for q,(x,y) in zip(sp.points,pts):q.co=(x,y,0,1)
            sp.use_cyclic_u=True
    o=link(bpy.data.objects.new('s',cu),m,loc,rot)
    return o
def rnd(g,r):return g.buffer(-r,quad_segs=24).buffer(2*r,quad_segs=24).buffer(-r,quad_segs=24)
def tube(pts,r,m,loc=(0,0,0),rot=(0,0,0),cyc=False):
    cu=bpy.data.curves.new('t','CURVE');cu.dimensions='3D';cu.bevel_depth=r;cu.bevel_resolution=12;cu.use_fill_caps=True
    sp=cu.splines.new('POLY');sp.points.add(len(pts)-1)
    for q,p in zip(sp.points,pts):q.co=(*p,1)
    sp.use_cyclic_u=cyc;sp.use_smooth=True
    return link(bpy.data.objects.new('t',cu),m,loc,rot)
def prim(kind,m,loc=(0,0,0),rot=(0,0,0),scale=None,bevel=0,**k):
    getattr(bpy.ops.mesh,f'primitive_{kind}_add')(**k);o=bpy.context.object
    if scale:o.scale=scale;bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    if bevel:
        b=o.modifiers.new('b','BEVEL');b.width=bevel;b.segments=8;b.limit_method='ANGLE'
    for p in o.data.polygons:p.use_smooth=True
    return link(o,m,loc,rot)
def group(objs,loc=(0,0,0),rot=(0,0,0),s=1):
    e=bpy.data.objects.new('g',None);bpy.context.scene.collection.objects.link(e)
    for o in objs:o.parent=e
    e.location=loc;e.rotation_euler=[math.radians(x) for x in rot];e.scale=(s,s,s);return e
def light(loc,size,power,col='#ffffff',to=(0,0,0),sy=None):
    l=bpy.data.lights.new('l','AREA');l.energy=power;l.color=hx(col)[:3];l.size=size
    if sy:l.shape='RECTANGLE';l.size_y=sy
    o=bpy.data.objects.new('l',l);bpy.context.scene.collection.objects.link(o);o.location=loc
    o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat('-Z','Y').to_euler();return o
def backdrop(a,b,z=-1.1):
    m=bpy.data.materials.new('bg');m.use_nodes=True;t=m.node_tree;p=[x for x in t.nodes if x.type=='BSDF_PRINCIPLED'][0]
    p.inputs['Roughness'].default_value=.45
    g=t.nodes.new('ShaderNodeTexCoord');s=t.nodes.new('ShaderNodeSeparateXYZ');r=t.nodes.new('ShaderNodeValToRGB');ma=t.nodes.new('ShaderNodeMapRange')
    ma.inputs[1].default_value=-2.6;ma.inputs[2].default_value=2.6
    t.links.new(g.outputs['Object'],s.inputs[0]);t.links.new(s.outputs[1],ma.inputs[0]);t.links.new(ma.outputs[0],r.inputs[0]);t.links.new(r.outputs[0],p.inputs['Base Color'])
    r.color_ramp.elements[0].color=hx(b);r.color_ramp.elements[1].color=hx(a)
    prim('plane',m,(0,0,z),size=30)
def rig(k=1,rim='#ffffff'):
    light((-4,5,7),4,620*k);light((6,1,4),2.2,300*k,rim,sy=6);light((-6,-3,3),2,130*k,rim,sy=5);light((0,-6,5),5,110*k)
def xshape(r,w):
    a=LineString([(-r,-r),(r,r)]).buffer(w,quad_segs=24);b=LineString([(-r,r),(r,-r)]).buffer(w,quad_segs=24);return a.union(b)
def star(R,p=.42,n=4):
    pts=[]
    for i in range(400):
        t=2*math.pi*i/400;c,s=abs(math.cos(t)),abs(math.sin(t));q=(c**p+s**p)**(-1/p);pts.append((R*q*math.cos(t),R*q*math.sin(t)))
    return Polygon(pts)
def tri(R):return Polygon([(R*math.cos(math.radians(a)),R*math.sin(math.radians(a))) for a in(0,120,240)])


def dark(tint,edge='#050506',z=-1.1):
    """black wall with a soft pool of colour behind the object"""
    m=bpy.data.materials.new('bg');m.use_nodes=True;t=m.node_tree;p=[x for x in t.nodes if x.type=='BSDF_PRINCIPLED'][0]
    p.inputs['Roughness'].default_value=.5
    g=t.nodes.new('ShaderNodeTexCoord');v=t.nodes.new('ShaderNodeVectorMath');v.operation='DISTANCE';v.inputs[1].default_value=(0,.35,0)
    r=t.nodes.new('ShaderNodeValToRGB');ma=t.nodes.new('ShaderNodeMapRange');ma.inputs[1].default_value=0;ma.inputs[2].default_value=2.55
    t.links.new(g.outputs['Object'],v.inputs[0]);t.links.new(v.outputs['Value'],ma.inputs[0]);t.links.new(ma.outputs[0],r.inputs[0]);t.links.new(r.outputs[0],p.inputs['Base Color'])
    r.color_ramp.interpolation='EASE';r.color_ramp.elements[0].color=hx(tint);r.color_ramp.elements[1].color=hx(edge)
    prim('plane',m,(0,0,z),size=30)
def neon(r,rad,m,z):
    return[tube([(-r,-r,z),(r,r,z)],rad,m),tube([(-r,r,z),(r,-r,z)],rad,m)]
RED='#f2061f'
def streamx():
    dark('#4a4d57');rig(1.05)
    x=xshape(1.0,.47)
    # black glossy X, chrome edge, red light running inside it
    group([slab(x.buffer(.13),.55,.17,mat('#f1f2f5',.1,1,0),(0,0,-.2)),slab(x,.7,.2,mat('#0b0b0e',.13,0,1),(0,0,.12))]+neon(1.0,.12,mat('#ff0a20',.25,0,.3,emit=1.1,ec='#ff0014'),.45),(0,.02,.3),(-16,24,0),.98)
def xstream():
    dark('#5e0713');rig(1.0,'#ff5a68')
    g=rnd(tri(1.9),.42)
    group([slab(g,.85,.36,mat('#ff0a26',.05,0,1,trans=.92,ior=1.42),(-.12,0,0)),slab(xshape(.36,.17),.3,.09,mat('#ffffff',.14,0,1,emit=.25),(-.14,0,.5)),
      tube([(1.98*math.cos(t*math.pi/90),1.98*math.sin(t*math.pi/90),0) for t in range(180)],.09,mat('#ffd3d6',.1,1,0),(0,0,-.1),(0,0,0),True)],(.06,0,.35),(-14,26,0),.94)
def live():
    dark('#6b2408');rig(.9,'#ffb27a')
    w=mat('#ffffff',.16,0,1);k=mat('#ff1e2d',.12)
    body=box(-1.55,-1.2,1.55,1.05).buffer(-.45).buffer(.45,quad_segs=24);scr=box(-1.2,-.87,1.2,.72).buffer(-.3).buffer(.3,quad_segs=24)
    o=[slab(body,1.0,.28,w),slab(scr,.2,.08,mat('#0c0508',.06,0,1),(0,0,.46)),tube([(-.12,.95,0),(-.78,1.72,0)],.075,w),tube([(.12,.95,0),(.78,1.72,0)],.075,w),
       prim('uv_sphere',k,(-.8,1.74,0),radius=.17,segments=48,ring_count=24),prim('uv_sphere',k,(.8,1.74,0),radius=.17,segments=48,ring_count=24),
       slab(xshape(.36,.18),.26,.1,mat('#ff0a20',.12,0,1,emit=.55,ec='#ff0018'),(0,-.07,.6))]
    group(o,(0,-.2,.15),(-16,24,0),.93)
def xmusic():
    dark('#4d0c1a');rig(1.05,'#ff8a94')
    dk=mat('#1a1a20',.18,0,1);ch=mat('#eef0f4',.13,1,0);rd=mat(RED,.13,0,1)
    arc=lambda R,a,b,n=70:[(R*math.cos(math.radians(a+(b-a)*i/n)),R*math.sin(math.radians(a+(b-a)*i/n)),0) for i in range(n+1)]
    o=[tube(arc(1.5,2,178),.13,ch),tube(arc(1.5,32,148),.24,dk)]
    for q in(-1,1):
        o+=[prim('cylinder',dk,(q*1.38,-.5,0),(0,90,0),bevel=.16,radius=.66,depth=.42,vertices=96),prim('cylinder',ch,(q*1.62,-.5,0),(0,90,0),bevel=.08,radius=.52,depth=.22,vertices=96),
            prim('cylinder',rd,(q*1.73,-.5,0),(0,90,0),bevel=.05,radius=.36,depth=.14,vertices=96)]
    o.append(slab(xshape(.5,.27),.55,.2,rd,(0,-.42,.1)))
    group(o,(0,-.25,.45),(-12,22,0),.96)
def smusic():
    dark('#4f3514');rig(1.0,'#ffd79a')
    bl=mat('#08080a',.16,0,1);go=mat('#ffb43a',.22,1,0)
    d=[prim('cylinder',bl,bevel=.05,radius=1.78,depth=.18,vertices=160)]
    for R in(1.02,1.16,1.3,1.44,1.58):d.append(prim('torus',mat('#33302c',.2,0,1),(0,0,.09),major_radius=R,minor_radius=.014,major_segments=160,minor_segments=10))
    d+=[prim('torus',go,(0,0,0),major_radius=1.8,minor_radius=.05,major_segments=160,minor_segments=16),prim('cylinder',mat('#7c0515',.25,0,1),(0,0,.08),bevel=.03,radius=.86,depth=.12,vertices=96),
        slab(xshape(.4,.2),.4,.12,go,(0,0,.36))]
    # the arm
    d+=[tube([(1.75,1.55,.5),(1.62,.2,.5),(1.12,-.62,.36)],.07,mat('#eef0f4',.13,1,0)),prim('cylinder',mat('#eef0f4',.16,1,0),(1.75,1.55,.35),bevel=.06,radius=.25,depth=.5,vertices=64),
        slab(box(-.13,-.24,.13,.24).buffer(.03),.2,.05,mat(RED,.15,0,1),(1.05,-.75,.34),(0,0,-32))]
    group(d,(-.1,-.05,.1),(-16,20,0),.92)
def xcoder():
    dark('#12256e','#02030a');rig(.8,'#6f9bff')
    dk=mat('#141a2c',.28,.75,.5);go=mat('#ffd27a',.2,1,0);gl=mat('#5b8cff',.2,0,0,emit=7,ec='#3f74ff')
    sq=lambda a,r:box(-a,-a,a,a).buffer(-r).buffer(r,quad_segs=24)
    o=[slab(sq(1.28,.3),.42,.1,dk),slab(sq(.92,.22),.2,.06,mat('#0a0e1b',.1,.3,1),(0,0,.2)),slab(xshape(.4,.19),.28,.09,mat('#dfe9ff',.15,0,1,emit=.9,ec='#7ea6ff'),(0,0,.38))]
    for i in range(5):
        p=-.88+.44*i
        for a in range(4):
            c,q=round(math.cos(a*math.pi/2)),round(math.sin(a*math.pi/2));o.append(tube([(c*1.2-q*p,q*1.2+c*p,0),(c*1.62-q*p,q*1.62+c*p,0)],.105,go))
    o.append(tube([(x,y,.21) for x,y in sq(1.08,.26).exterior.segmentize(.05).coords[:-1]],.028,gl,cyc=True))
    group(o,(0,0,.3),(-24,24,0),1.02)
def xconnect():
    dark('#33405a');rig(1.0,'#cfe0ff')
    def bub(w,h,r,tx):
        b=box(-w,-h,w,h).buffer(-r).buffer(r,quad_segs=24);return rnd(b.union(Polygon([(tx-.55,-h+.3),(tx+.5,-h+.3),(tx*1.5,-h-.85)])),.1)
    group([slab(bub(1.2,.9,.55,.6),.6,.2,mat('#7d0716',.12,0,1)),],(.55,.72,-.1),(-14,24,0),.94)
    group([slab(bub(1.4,1.02,.6,-.65),.7,.22,mat('#15161c',.13,0,1)),slab(bub(1.4,1.02,.6,-.65).buffer(.07),.5,.16,CH(),(0,0,-.12)),slab(xshape(.42,.21),.4,.14,mat(RED,.12,0,1),(0,0,.42))],(-.2,-.06,.75),(-14,24,0),.92)
def xpress():
    dark('#7a2c04');rig(1.0,'#ffc08a')
    x=af.skew(xshape(.92,.43),xs=14)
    o=[slab(x.buffer(.11),.5,.16,mat('#f1f2f5',.1,1,0),(.42,0,-.18)),slab(x,.7,.2,mat('#ff4a0a',.13,0,1),(.42,0,.12))]
    for y,a,b in((.72,-1.75,-.95),(0,-2.05,-.6),(-.72,-1.85,-1.2)):o.append(tube([(a,y,0),(b,y,0)],.13,mat('#ff7a1e',.15,0,1,emit=.9,ec='#ff5a00')))
    group(o,(.05,0,.35),(-14,20,0),.93)

def lathe(prof,m,n=96,loc=(0,0,0),rot=(0,0,0)):
    """prof = (radius, height) from bottom to top, turned around Y"""
    v=[];f=[];k=len(prof)
    for a in range(n):
        t=2*math.pi*a/n
        for r,h in prof:v.append((r*math.cos(t),h,r*math.sin(t)))
    for a in range(n):
        b=(a+1)%n
        for q in range(k-1):f.append((a*k+q,a*k+q+1,b*k+q+1,b*k+q))
    me=bpy.data.meshes.new('l');me.from_pydata(v,[],f);me.update()
    for p in me.polygons:p.use_smooth=True
    return link(bpy.data.objects.new('l',me),m,loc,rot)
CH=lambda r=.12:mat('#eceef3',r,1,0)
BK=lambda c='#101015',r=.16:mat(c,r,0,1)
def disc(R,holes=(),q=96):
    g=Point(0,0).buffer(R,quad_segs=q)
    for x,y,r in holes:g=g.difference(Point(x,y).buffer(r,quad_segs=32))
    return g
def five(R,r,o=90,n=5):return[(R*math.cos(math.radians(o+360*i/n)),R*math.sin(math.radians(o+360*i/n)),r) for i in range(n)]
def streamx1():
    dark('#4a4d57');rig(1.05)
    plate=lambda z,m:slab(disc(1.62,five(1.05,.3)),.18,.05,m,(0,0,z))
    strip=box(-.2,-1.6,2.45,-.86)
    for i in range(10):
        for y in(-1.5,-1.06):strip=strip.difference(box(-.12+i*.26,y,.0+i*.26,y+.1).buffer(.012))
    o=[plate(.32,CH(.16)),plate(-.32,CH(.2)),prim('cylinder',BK('#17100c',.3),radius=1.42,depth=.5,vertices=128),
       slab(strip,.07,.02,mat('#1b1b21',.5,0,.1),(0,0,0)),prim('cylinder',BK('#0c0c10'),(0,0,.42),bevel=.05,radius=.66,depth=.22,vertices=96),slab(xshape(.27,.14),.24,.08,mat(RED,.12,0,1),(0,0,.6))]
    group(o,(-.18,.05,.3),(-14,24,0),.98)
def streamx2():
    dark('#4a4d57');rig(1.1)
    bd=box(-1.6,-1.35,1.6,.62).buffer(-.2).buffer(.2,quad_segs=16);bar=box(-1.6,-.24,1.6,.24).buffer(-.08).buffer(.08,quad_segs=16)
    def stick(z=.0):
        r=[slab(bar,.5,.06,BK())]
        for i in range(4):
            x=-1.38+i*.82;p=Polygon([(x,-.24),(x+.4,-.24),(x+.62,.24),(x+.22,.24)]).intersection(bar);r.append(slab(p.buffer(-.01),.56,.03,CH(.18) if i%2 else mat(RED,.14,0,1),rd=.005))
        return r
    a=group(stick(),(0,.9,0));h=bpy.data.objects.new('h',None);bpy.context.scene.collection.objects.link(h);h.location=(-1.5,1.12,0);h.rotation_euler=(0,0,math.radians(17))
    b=group(stick(),(1.5,.28,0));b.parent=h
    o=[slab(bd,.46,.1,BK('#121217')),slab(bd.buffer(.05),.3,.08,CH(),(0,0,-.1)),slab(xshape(.44,.21),.4,.14,mat(RED,.12,0,1),(0,-.38,.34)),prim('cylinder',CH(),(-1.45,1.05,.1),bevel=.03,radius=.13,depth=.62,vertices=48),a,h]
    group(o,(.0,-.2,.3),(-14,24,0),.9)
def xstream1():
    dark('#5e0713');rig(1.0,'#ff7a84')
    body=box(-1.15,-1.2,.95,.18).buffer(-.25).buffer(.25,quad_segs=16)
    reel=lambda R,x,y,m:[slab(disc(R,five(R*.6,R*.13)),.2,.04,m,(x,y,.05)),slab(disc(R*.93),.1,.03,BK('#1a0d0c',.3),(x,y,-.05)),prim('cylinder',mat(RED,.14,0,1),(x,y,.16),bevel=.03,radius=R*.2,depth=.14,vertices=48)]
    bm=bpy.data.materials.new('beam');bm.use_nodes=True;p=[x for x in bm.node_tree.nodes if x.type=='BSDF_PRINCIPLED'][0]
    p.inputs['Base Color'].default_value=hx('#ff2a38');p.inputs['Emission Color'].default_value=hx('#ff3040');p.inputs['Emission Strength'].default_value=1.0
    nt=bm.node_tree;tc=nt.nodes.new('ShaderNodeTexCoord');sx=nt.nodes.new('ShaderNodeSeparateXYZ');mr=nt.nodes.new('ShaderNodeMapRange')
    for k,v in((1,1.4),(2,2.75),(3,.55),(4,.0)):mr.inputs[k].default_value=v
    nt.links.new(tc.outputs['Object'],sx.inputs[0]);nt.links.new(sx.outputs[0],mr.inputs[0]);nt.links.new(mr.outputs[0],p.inputs['Alpha'])
    o=[slab(body,1.0,.16,BK('#131318')),slab(xshape(.34,.17),.34,.12,mat(RED,.12,0,1),(-.12,-.51,.58)),
       prim('cylinder',CH(),(1.05,-.45,0),(0,90,0),bevel=.05,radius=.42,depth=.4,vertices=64),prim('cylinder',BK(),(1.32,-.45,0),(0,90,0),bevel=.05,radius=.5,depth=.24,vertices=64),
       slab(Polygon([(1.45,-.12),(1.45,-.78),(2.75,-1.45),(2.75,.55)]),.03,.01,bm,rd=.003),
       tube([(-.8,-1.15,0),(-1.1,-1.62,0)],.08,CH()),tube([(.6,-1.15,0),(.9,-1.62,0)],.08,CH())]+reel(.82,-.86,.86,CH(.16))+reel(.62,.66,.74,CH(.16))
    group(o,(-.22,.05,.3),(-12,20,0),.98)
def xstream2():
    import random;random.seed(4)
    dark('#5e0713');rig(1.0,'#ff7a84')
    T=lambda a,b:Polygon([(-1.0+(2.0)*a,-1.55),(-1.0+2.0*b,-1.55),(-1.35+2.7*b,.45),(-1.35+2.7*a,.45)])
    o=[slab(T(0,1),1.3,.14,BK('#111115'))]
    for i in(1,3,5):o.append(slab(T(i/7+.004,(i+1)/7-.004),1.38,.05,mat(RED,.16,0,1),rd=.01))
    o+=[slab(disc(.66),.16,.05,BK('#0c0c10'),(0,-.55,.72)),slab(disc(.72),.12,.04,CH(),(0,-.55,.68)),slab(xshape(.27,.14),.24,.08,mat(RED,.12,0,1),(0,-.55,.84))]
    pc=[mat(c,.5,0,.15,sss=.3) for c in('#ffc05a','#ffd489','#f0a23a')]
    P=[(-1.1,.55,.2),(-.6,.62,.45),(-.05,.6,.5),(.5,.62,.45),(1.05,.55,.2),(-.85,.95,.1),(-.3,1.02,.25),(.28,1.04,.25),(.82,.95,.1),(-.5,1.35,0),(.05,1.42,.1),(.55,1.32,0),(-1.0,.6,-.4),(1.0,.6,-.4),(0,1.0,-.4),(.0,1.72,0)]
    for x,y,z in P:
        m=pc[random.randrange(3)]
        for k in range(5):
            a=random.random()*6.28;b=random.random()*3.14;o.append(prim('uv_sphere',m,(x+.15*math.cos(a)*math.sin(b),y+.15*math.sin(a)*math.sin(b),z+.15*math.cos(b)),radius=.15+.08*random.random(),segments=24,ring_count=14))
    group(o,(0,-.08,.2),(-12,22,0),.98)
def xpress1():
    dark('#6e2204');rig(1.0,'#ffb27a')
    prof=[(0,-1.05),(.42,-1.05),(.5,-.95)]+[(.5+.2*math.sin(math.pi*i/20),-.95+1.35*i/20) for i in range(1,21)]
    nose=[(.5*math.cos(math.pi/2*i/24)**.75 if i<24 else 0,.4+1.2*(i/24)) for i in range(25)]
    rd=mat(RED,.13,0,1);fin=Polygon([(.42,-.1),(1.08,-.75),(1.08,-1.45),(.42,-.95)])
    fl=lambda k,c,e:mat(c,.4,0,0,emit=e,ec=c)
    drop=lambda R,H:[(0,-1.12)]+[(R*math.sin(math.pi*(i/24)**.62)**1.0,-1.12-H*i/24) for i in range(1,24)]+[(0,-1.12-H)]
    o=[lathe(prof,BK('#15151b')),lathe(nose,rd),lathe([(.0,.36),(.535,.36),(.555,.4),(.535,.46),(0,.46)],CH()),lathe([(0,-1.0),(.42,-1.0),(.46,-1.16),(.36,-1.2),(0,-1.2)],CH()),
       slab(fin,.16,.06,rd),slab(af.scale(fin,-1,1,origin=(0,0)),.16,.06,rd),slab(box(-.05,-1.3,.05,-.45).buffer(.03),.5,.05,rd,(0,0,.6)),
       slab(disc(.4),.14,.04,CH(),(0,-.02,.66)),slab(disc(.33),.1,.03,BK('#08080b'),(0,-.02,.74)),slab(xshape(.15,.085),.16,.04,rd,(0,-.02,.82),(0,0,38),rd=.01),
       lathe(drop(.42,1.0),fl(0,'#ff5a0a',1.1)),lathe([(r*.55,(y+1.12)*.62-1.12) for r,y in drop(.42,1.0)],fl(0,'#ffb52a',1.4),loc=(0,0,.42))]
    group(o,(-.02,.08,.45),(-14,14,-38),1.05)
def xpress2():
    dark('#6e2204');rig(1.05,'#ffb27a')
    o=[prim('cylinder',BK('#0e0e12'),bevel=.06,radius=1.7,depth=.3,vertices=160),prim('torus',CH(),(0,0,.1),major_radius=1.72,minor_radius=.12,major_segments=160,minor_segments=24)]
    for i in range(13):
        t=math.radians(220-260*i/12);big=i%3==0;c=RED if i>=9 else '#f0f1f5';R=1.44;r=1.12 if big else 1.24
        o.append(tube([(r*math.cos(t),r*math.sin(t),.2),(R*math.cos(t),R*math.sin(t),.2)],.05 if big else .032,mat(c,.2,0,1,emit=.5 if i>=9 else .1)))
    t=math.radians(30);n=Polygon([(-.12,-.1),(1.36,-.02),(1.36,.02),(-.12,.1)])
    o+=[slab(n.buffer(.02),.08,.03,mat('#ff3a0a',.12,0,1,emit=.7,ec='#ff2a00'),(0,0,.36),(0,0,30),rd=.003),
        prim('cylinder',CH(),(0,0,.4),bevel=.05,radius=.7,depth=.2,vertices=96),prim('cylinder',BK('#0c0c10'),(0,0,.48),bevel=.04,radius=.61,depth=.18,vertices=96),slab(xshape(.3,.17),.26,.07,mat(RED,.12,0,1),(0,0,.66),rd=.01)]
    group(o,(0,0,.25),(-16,22,0),.98)

def arcslab(cx,R,a,w,m,z=0,d=.5):
    g=LineString([(cx+R*math.cos(math.radians(t)),R*math.sin(math.radians(t))) for t in range(-a,a+1)]).buffer(w,quad_segs=24)
    return slab(g,d,min(.12,w*.8),m,(0,0,z),rd=.004)
def streamx3():
    """today's StreamX logo, only made 3D: white X, three red waves getting darker"""
    dark('#2f3138');rig(1.0)
    c=-.93;x=af.translate(xshape(.58,.285),c,0)
    o=[slab(x,.62,.18,mat('#f3f4f7',.14,0,1),(0,0,.1)),arcslab(c,1.34,33,.125,mat('#ff0a22',.13,0,1),0,.42),arcslab(c,1.84,35,.135,mat('#b00418',.13,0,1),0,.42),arcslab(c,2.36,36,.145,mat('#6d0411',.13,0,1),0,.42)]
    group(o,(.12,0,.35),(-10,13,0),1.03)
def rr(w,h,r):return box(-w,-h,w,h).buffer(-r).buffer(r,quad_segs=24)
def video1():
    dark('#5a0a12');rig(1.05,'#ff8a94')
    o=[slab(rr(1.8,1.2,.34),.5,.14,BK('#111116'),(0,0,0)),slab(rr(1.86,1.26,.38),.3,.1,CH(),(0,0,-.1)),slab(xshape(.44,.21),.4,.14,mat(RED,.12,0,1),(-.12,.2,.34)),
       slab(LineString([(-1.4,-.82),(1.4,-.82)]).buffer(.07),.12,.04,mat('#3a3b43',.2,0,1),(0,0,.28),rd=.004),slab(LineString([(-1.4,-.82),(.35,-.82)]).buffer(.085),.18,.05,mat(RED,.12,0,1),(0,0,.3),rd=.004),
       prim('uv_sphere',CH(.1),(.35,-.82,.36),radius=.19,segments=48,ring_count=24)]
    group(o,(0,0,.3),(-14,24,0),.98)
def video2():
    dark('#5a0a12');rig(1.05,'#ff8a94')
    def card(m,e,z,x,y,r):return group([slab(rr(1.35,.92,.26),.26,.09,m),slab(rr(1.39,.96,.28),.14,.05,e,(0,0,-.06))],(x,y,z),(0,0,r))
    p=rnd(tri(.62),.13)
    f=[card(mat('#5d0511',.13,0,1),CH(),-.55,.42,.72,-9),card(mat('#b3061a',.13,0,1),CH(),0,.16,.3,-3),card(BK('#101015'),CH(),.55,-.16,-.3,4)]
    x=slab(xshape(.4,.2),.36,.12,mat(RED,.12,0,1),(-.16,-.3,.86),(0,0,4))
    group(f+[x],(-.02,-.1,.1),(-14,24,0),1.02)
def video3():
    dark('#5a0a12');rig(1.05,'#ff8a94')
    pl=rnd(tri(1.75),.4)
    o=[slab(pl.buffer(.1),.5,.18,CH(),(-.1,0,-.14)),slab(pl,.8,.24,BK('#101015'),(-.1,0,.06)),slab(xshape(.42,.21),.4,.14,mat(RED,.12,0,1),(-.16,0,.5))]
    group(o,(.1,0,.3),(-14,24,0),1.0)
def video4():
    dark('#5a0a12');rig(1.05,'#ff8a94')
    # a phone held upright playing a video, two more videos behind it
    o=[slab(rr(1.55,.95,.24),.22,.08,mat('#8f0517',.13,0,1),(0,.0,-.45)),slab(rr(1.6,1.0,.27),.12,.04,CH(),(0,0,-.52)),
       slab(rr(.98,1.78,.3),.42,.13,CH(.14),(0,0,-.02)),slab(rr(.88,1.68,.24),.3,.08,BK('#0b0b0f',.1),(0,0,.12)),slab(xshape(.4,.2),.36,.12,mat(RED,.12,0,1),(0,.2,.42)),
       slab(LineString([(-.6,-1.2),(.6,-1.2)]).buffer(.055),.1,.03,mat('#44454e',.2,0,1),(0,0,.28),rd=.004),slab(LineString([(-.6,-1.2),(.1,-1.2)]).buffer(.07),.14,.04,mat(RED,.12,0,1),(0,0,.3),rd=.004)]
    group(o,(0,0,.3),(-12,24,-7),.98)
def chat(front,rim,x,back,brim,tint,rimlight='#cfe0ff'):
    dark(tint);rig(1.0,rimlight)
    def bub(w,h,r,tx):return rnd(rr(w,h,r).union(Polygon([(tx-.55,-h+.3),(tx+.5,-h+.3),(tx*1.5,-h-.85)])),.1)
    B=bub(1.2,.9,.55,.6);A=bub(1.4,1.02,.6,-.65)
    group([slab(B,.55,.18,back)]+([slab(B.buffer(.06),.4,.13,brim,(0,0,-.1))] if brim else []),(.55,.72,-.1),(-14,24,0),.94)
    group([slab(A,.7,.22,front)]+([slab(A.buffer(.07),.5,.16,rim,(0,0,-.12))] if rim else [])+[slab(xshape(.42,.21),.4,.14,x,(0,0,.42))],(-.2,-.06,.75),(-14,24,0),.92)
def chat1():chat(mat('#c0061c',.12,0,1),None,CH(.12),BK('#15151b'),CH(),'#3a070e','#ff9aa2')
def chat2():chat(mat('#0d2f8f',.12,0,1),CH(),CH(.12),mat('#7f8796',.18,1,0),None,'#0c1c4d','#9fbcff')
def chat3():chat(mat('#6d727d',.26,1,.4),None,mat(RED,.12,0,1),BK('#121217'),CH(),'#33353d')
def chat4():chat(BK('#101015'),mat('#ffb43a',.2,1,0),mat('#ffb43a',.22,1,0),mat('#8a5a14',.24,1,0),None,'#4f3514','#ffd79a')

WX=lambda:mat('#f4f5f8',.13,0,1)
def mesh(fn,nu,nv,m,thick=.0):
    v=[fn(a/nu,b/nv) for b in range(nv+1) for a in range(nu+1)];f=[(b*(nu+1)+a,b*(nu+1)+a+1,(b+1)*(nu+1)+a+1,(b+1)*(nu+1)+a) for b in range(nv) for a in range(nu)]
    me=bpy.data.meshes.new('m');me.from_pydata(v,[],f);me.update()
    for p in me.polygons:p.use_smooth=True
    o=link(bpy.data.objects.new('m',me),m)
    if thick:
        k=o.modifiers.new('s','SOLIDIFY');k.thickness=thick;k.offset=0
    return o
def poster(w,h,face,rim,loc,rot=(0,0,0),t=.2):
    return group([slab(rr(w,h,.2),t,.07,face),slab(rr(w+.05,h+.05,.23),t*.6,.05,rim,(0,0,-.05))],loc,rot)
def s1():
    """portrait cards sliding out of a stack"""
    dark('#3b3e48');rig(1.1)
    c=[BK('#101015'),mat('#d0081f',.14,0,1),mat('#7d0616',.14,0,1),mat('#4a4d58',.16,.4,1)]
    o=[poster(1.0,1.4,m,CH(),(-.78+.52*k,-.24+.16*k,.9-.6*k)) for k,m in enumerate(c)]
    o.append(slab(xshape(.42,.21),.38,.13,WX(),(-.78,-.24,1.14)))
    group(o,(.0,0,.0),(-6,-14,0),.86)
def s2():
    """the poster carousel: one in front, two turning away on each side"""
    dark('#5e0713');rig(1.0)
    o=[]
    for q in(-1,1):
        o+=[poster(.72,1.12,mat('#b3061a',.14,0,1),CH(),(q*1.12,0,-.25),(0,-q*38,0)),poster(.6,.92,mat('#4a4d58',.16,.4,1),CH(),(q*1.72,0,-.95),(0,-q*48,0))]
    o+=[poster(.92,1.42,BK('#101015'),CH(),(0,0,.45)),slab(xshape(.38,.195),.38,.13,mat('#f7fbff',.13,0,1,emit=.12,ec='#ffffff'),(0,.08,.72)),
        slab(LineString([(-.42,-.92),(.42,-.92)]).buffer(.06),.12,.04,mat(RED,.12,0,1),(0,0,.6),rd=.004)]
    group(o,(0,0,.1),(-12,10,0),.9)
def s3():
    """two cinema tickets"""
    dark('#3b3e48');rig(1.05)
    def tk(g=0):
        b=rr(1.75+g,.98+g,.18)
        for q in(-1,1):b=b.difference(Point(q*(1.75+g),0).buffer(.3-g,quad_segs=24))
        for k in range(7):b=b.difference(Point(.98,-.78+.26*k).buffer(.05-g*.3,quad_segs=12))
        return b
    def t(face,rim,loc,r):return group([slab(tk(),.22,.06,face,rd=.01),slab(tk(.06),.13,.04,rim,(0,0,-.07),rd=.004)],loc,(0,0,r))
    go=mat('#ffb43a',.2,1,0)
    a=t(mat('#b3061a',.14,0,1),CH(),(.12,.52,-.2),14);b=t(BK('#101015'),go,(-.06,-.28,.4),-8)
    x=group([slab(xshape(.42,.21),.38,.13,WX(),(-.42,0,.2)),slab(star(.2,.8,4),.14,.03,go,(1.2,.0,.14),rd=.004)],(-.06,-.28,.4),(0,0,-8))
    group([a,b,x],(0,-.05,.2),(-14,20,0),1.0)
def s4():
    """the curtain opens"""
    dark('#4a0710');rig(.95,'#ff9aa2')
    v=mat('#b00418',.42,0,.25);v2=mat('#8c0313',.42,0,.25)
    W=lambda t:1.45-.78*math.exp(-((t-.62)/.2)**2)-.25*t
    def cur(q):
        return mesh(lambda u,t:(q*(2.0-u*W(t)*1.0),1.45-2.95*t,.12*math.sin(u*math.pi*13)*(1-.35*math.exp(-((t-.62)/.1)**2))+.25*(1-u)*0),160,60,v,.05)
    o=[cur(-1),cur(1)]
    o.append(mesh(lambda u,t:(-2.0+4*u,1.62-t*(.42+.2*abs(math.sin(u*math.pi*4))),.3+.09*math.sin(u*math.pi*40)),300,16,v2,.05))
    for q in(-1,1):o.append(prim('torus',mat('#ffb43a',.2,1,0),(q*1.72,-.4,0),(90,0,0),major_radius=.3,minor_radius=.06,major_segments=64,minor_segments=16))
    o+=[tube([(-2.1,1.66,.2),(2.1,1.66,.2)],.09,mat('#ffb43a',.2,1,0)),slab(rr(2.1,.2,.1),1.2,.08,BK('#0c0c10',.12),(0,-1.55,.25)),slab(xshape(.52,.26),.5,.17,WX(),(0,-.35,.35))]
    group(o,(0,-.02,.0),(-8,10,0),.93);light((0,2.6,5),.8,160,'#fff0e0',(0,-.4,.3))
def s5():
    """the big screen, seats in front"""
    dark('#3a0a12');rig(.8,'#ff9aa2')
    sc=mat('#ff2a3a',.3,0,.4,emit=.35,ec='#ff1024')
    cv=lambda w,h,z,y:(lambda u,t:((u-.5)*2*w,y+h-2*h*t,z+.16*((u-.5)*2*w)**2))
    o=[mesh(cv(1.72,1.02,-.42,.42),60,20,CH(),.12),mesh(cv(1.62,.92,-.32,.42),60,20,BK('#0d0d12',.1),.08),slab(xshape(.5,.25),.4,.14,WX(),(0,.45,.0))]
    red=mat('#c0061c',.25,0,.7);dk=BK('#15151b')
    for r,(n,y,z,k) in enumerate([(4,-.78,.45,.86),(3,-1.28,1.0,1.05)]):
        for a in range(n):
            x=(a-(n-1)/2)*.86*k
            o+=[slab(rr(.34*k,.4*k,.16),.26,.1,red,(x,y,z)),slab(rr(.4*k,.14*k,.07),.34,.06,dk,(x,y-.36*k,z+.05))]
    group(o,(0,.08,-.05),(-10,16,0),.98)
def s6():
    """a hand of posters, fanned"""
    dark('#3b3e48');rig(1.1)
    o=[]
    for z,(r,m) in enumerate([(34,mat('#4a4d58',.16,.4,1)),(-34,mat('#4a4d58',.16,.4,1)),(17,mat('#b3061a',.14,0,1)),(-17,mat('#b3061a',.14,0,1)),(0,BK('#101015'))]):
        q=math.radians(r);R=2.3
        o.append(poster(.86,1.3,m,mat('#ffb43a',.2,1,0) if r==0 else CH(),(-R*math.sin(q),R*math.cos(q)-R,-1.0+.33*z),(0,0,r)))
    o.append(slab(xshape(.4,.2),.38,.13,WX(),(0,.02,.56)))
    group(o,(0,.12,.1),(-12,12,0),.8)

F=dict(StreamX=streamx,Xstream=xstream,Live=live,XMusic=xmusic,Xcoder=xcoder,SMusic=smusic,Xconnect=xconnect,Xpress=xpress,SX1=streamx1,SX2=streamx2,XS1=xstream1,XS2=xstream2,XP1=xpress1,XP2=xpress2,SX3=streamx3,V1=video1,V2=video2,V3=video3,V4=video4,C1=chat1,C2=chat2,C3=chat3,C4=chat4,S1=s1,S2=s2,S3=s3,S4=s4,S5=s5,S6=s6)
WIDE='wide' in sys.argv
if WIDE:sys.argv.remove('wide')
CUT='cut' in sys.argv   # no background: for use inside the app (opening screen, headers)
if CUT:sys.argv.remove('cut')
res,spp=int(sys.argv[1]),int(sys.argv[2])
for n in(sys.argv[3:] or F):
    s=reset();F[n]()
    c=bpy.data.cameras.new('c');c.lens=100*(72/108 if WIDE else 1);c.sensor_width=36;o=bpy.data.objects.new('c',c);s.collection.objects.link(o);o.location=(0,0,12.2);s.camera=o
    s.cycles.samples=spp;s.cycles.use_denoising=True;s.cycles.max_bounces=10;s.cycles.transmission_bounces=8;s.cycles.sample_clamp_indirect=6
    s.render.resolution_x=s.render.resolution_y=res;s.render.filepath=f'/home/claude/icons3d/{"w_" if WIDE else ""}{n}.png';s.render.image_settings.file_format='PNG'
    if CUT:
        s.render.film_transparent=True;s.render.image_settings.color_mode='RGBA';s.render.filepath=f'/home/claude/icons3d/cut_{n}.png'
        for q in s.objects:
            if q.type=='MESH' and max(q.dimensions)>20:q.visible_camera=False
    bpy.ops.render.render(write_still=True)
