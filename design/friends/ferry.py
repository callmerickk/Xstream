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
sea=M('sea','#06202c',.09); bump(sea,.9,.55,.5,sc=(1,.45,1)); bpy.ops.mesh.primitive_plane_add(size=400,location=(0,150,-1.1)); bpy.context.object.data.materials.append(sea)
wood=M('wood','#3a2a22',.22); bump(wood,3,.35,.03,sc=(6,1,1))
for i in range(26): box((0,-6+i*.62,0),(5.2,.58,.12),wood,.015).rotation_euler[2]=r.normal(0,.004)
post=M('post','#1c1512',.6)
for y in(1.5,5.2,9): 
    for x in(-2.45,2.45): box((x,y,.45),(.22,.22,1.5),post)
for x in(-2.45,2.45): box((x,3,1.05),(.07,13,.07),post)
# ferry
hull=M('hull','#7f8f99',.45); red=M('red','#8e1c1c',.4); win=M('win','#000000',.3,em='#ffb45e',es=5.5); dark=M('dark','#1a2026',.5)
F=Vector((1.2,44,0))
def fb(p,s,m): return box(F+Vector(p),s,m,.12)
fb((0,0,.6),(30,6,3.2),hull); fb((0,-.05,-.7),(30.2,6.1,.9),red); fb((-.6,0,3.3),(24,5.2,2.3),hull); fb((-1.4,0,5.4),(17,4.4,2),hull); fb((-5.4,0,7.2),(4.2,3.6,1.7),hull); fb((2.2,0,7.7),(1.9,2,3),red); fb((2.2,0,9.2),(2,2.1,.5),dark)
for z,n,w0,w in((3.35,17,-11.6,1.35),(5.45,12,-9.2,1.35),(1.1,20,-13.6,1.4)):
    for i in range(n):
        if z<2 and i%3==1: continue
        fb((w0+i*w,-2.7 if z>2 else -3.02,z),(.78,.12,.85 if z>2 else .4),win)
for i in range(3): fb((-6.6+i*1.2,-1.85,7.3),(.95,.1,.7),win)
light('POINT',F+Vector((-4,-5,4)),620,(1,.66,.36),2); light('POINT',F+Vector((6,-5,4)),620,(1,.66,.36),2)
# umbrella
um=M('um','#c4161c',.45,Transmission_Weight=.0); b=um.node_tree.nodes['Principled BSDF']; b.inputs['Subsurface Weight'].default_value=.6; b.inputs['Subsurface Scale'].default_value=.4; b.inputs['Subsurface Radius'].default_value=(1,.2,.1); b.inputs['Emission Color'].default_value=lin('#ff2a1c'); b.inputs['Emission Strength'].default_value=.10
v=[];f=[];n=8*8;R=16; U=Vector((.12,1.2,2.62))
for i in range(R+1):
    t=i/R; 
    for j in range(n):
        a=j/n*2*math.pi; k=(j%8)/8; sag=math.sin(k*math.pi); rad=1.42*math.sin(t*1.28)/math.sin(1.28)*(1-.055*sag*t); z=.62*(math.cos(t*1.28)-math.cos(1.28))/(1-math.cos(1.28))+.085*sag*t**3; v.append((rad*math.cos(a),rad*math.sin(a),z))
for i in range(R):
    for j in range(n): f.append((i*n+j,i*n+(j+1)%n,(i+1)*n+(j+1)%n,(i+1)*n+j))
m=bpy.data.meshes.new('u'); m.from_pydata(v,[],f); o=bpy.data.objects.new('u',m); C.objects.link(o); m.materials.append(um); [setattr(p,'use_smooth',True) for p in m.polygons]; o.location=U; o.rotation_euler=(.10,-.09,.2); q=o.modifiers.new('s','SOLIDIFY'); q.thickness=.012
met=M('met','#9a9da1',.25,1); bpy.ops.mesh.primitive_cylinder_add(radius=.018,depth=1.6,location=U+Vector((.0,0,-.25))); bpy.context.object.data.materials.append(met); bpy.context.object.rotation_euler=(.10,-.09,0)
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
person(-.22,1.25,1.12,'#1f3b52','#120c0a',0,.03); person(.40,1.2,1.04,'#c99a55','#2a130b',1,-.045)
# lamp on the pier
box((-2.45,6.6,2),(.09,.09,4.2),post); lm=M('lm','#000000',em='#ffd08a',es=40); bpy.ops.mesh.primitive_uv_sphere_add(radius=.17,location=(-2.45,6.6,4.2)); bpy.context.object.data.materials.append(lm); light('POINT',(-2.3,6.4,4.0),420,(1,.75,.45),.2)
light('AREA',(-4.5,-3.5,5),260,(.55,.78,1),3,(0,1.2,1.3)); light('AREA',(3.6,3.8,3.4),190,(1,.66,.36),1.4,(.1,1.2,1.5))
# rain
rm=M('rain','#ffffff',.2,em='#cfe6ff',es=.75); cu=bpy.data.curves.new('r','CURVE'); cu.dimensions='3D'; cu.bevel_depth=.0021
for i in range(1300):
    y=r.uniform(-2.5,16); x=r.uniform(-1,1)*(2.2+.42*(y+7)); z=r.uniform(0,7.5)
    if math.hypot(x-.12,y-1.2)<1.5 and z<3.2: continue
    l=r.uniform(.2,.5); s=cu.splines.new('POLY'); s.points.add(1); s.points[0].co=(x,y,z,1); s.points[1].co=(x-.10*l,y,z-l,1)
o=bpy.data.objects.new('r',cu); C.objects.link(o); cu.materials.append(rm); o.visible_shadow=False
# air
w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; nt=w.node_tree; bg=nt.nodes['Background']; tc=nt.nodes.new('ShaderNodeTexCoord'); sp=nt.nodes.new('ShaderNodeSeparateXYZ'); ra=nt.nodes.new('ShaderNodeValToRGB'); nt.links.new(tc.outputs['Generated'],sp.inputs[0]); nt.links.new(sp.outputs['Z'],ra.inputs[0]); nt.links.new(ra.outputs[0],bg.inputs[0]); e=ra.color_ramp.elements; e[0].position=0; e[0].color=lin('#e98f62'); e[1].position=.75; e[1].color=lin('#0d2238')
for p,c in((.05,'#c98a80'),(.16,'#5f7f95'),(.36,'#24506b')): q=e.new(p); q.color=lin(c)
bg.inputs[1].default_value=.5
cam=bpy.data.cameras.new('c'); cam.lens=40; co=bpy.data.objects.new('c',cam); C.objects.link(co); S.camera=co; co.location=(-.25,-5.6,1.45); tt=Vector((.10,6,2.35)); co.rotation_euler=(tt-co.location).to_track_quat('-Z','Y').to_euler(); cam.dof.use_dof=True; cam.dof.focus_distance=6.85; cam.dof.aperture_fstop=1.6
S.view_layers[0].use_pass_mist=True; S.world.mist_settings.start=6; S.world.mist_settings.depth=95
S.render.engine='CYCLES'; S.cycles.samples=int(A.get('s',24)); S.cycles.use_denoising=True; S.cycles.max_bounces=5; S.render.resolution_x=W; S.render.resolution_y=int(W*1.5); S.view_settings.view_transform='AgX'; S.view_settings.look='AgX - Medium High Contrast'; S.view_settings.exposure=.35
S.render.filepath=os.path.abspath(A.get('o','ferry.png')); bpy.ops.render.render(write_still=True)
