import bpy,sys,math,numpy as np
from mathutils import Vector,Matrix
from mathutils.bvhtree import BVHTree
from head import *
A=dict(a.split('=') for a in sys.argv[1:]); who=A.get('w','a'); expr=A.get('e','smile'); W=int(A.get('x',360)); SPP=int(A.get('s',24)); out=A.get('o','o.png'); HAIR=A.get('h','1')=='1'; YAW=float(A.get('yaw',0)); GX=float(A.get('gx',0)); GY=float(A.get('gy',0)); BG=A.get('bg','0')=='1'; Q=float(A.get('q',.5))
rng=np.random.default_rng(3); male=who=='a'
V,F=load(); g_='male' if male else 'female'
race=dict(caucasian=.62,asian=.18,african=.2) if male else dict(caucasian=.55,asian=.4,african=.05)
for r,w in race.items(): tg(V,f'macrodetails/{r}-{g_}-young',w)
tg(V,f'macrodetails/universal-{g_}-young-averagemuscle-averageweight')
def feat(d):
    for k,w in d.items(): both(V,k,w) if '%' in k else tg(V,k,w)
feat({'eyes/%s-eye-scale-incr':.55,'head/head-square':.18,'chin/chin-width-incr':.25,'chin/chin-prominent-incr':.25,'cheek/%s-cheek-bones-incr':.35,'nose/nose-scale-horiz-decr':.25,'nose/nose-point-up':.2,'mouth/mouth-lowerlip-volume-decr':.25,'mouth/mouth-scale-horiz-decr':.15,'eyes/%s-eye-height2-incr':.5,'head/head-scale-vert-decr':.25,'nose/nose-width2-decr':.4,'nose/nose-nostrils-width-decr':.4} if male else
 {'eyes/%s-eye-scale-incr':1.05,'head/head-oval':.45,'chin/chin-triangle':.3,'chin/chin-width-decr':.7,'chin/chin-height-decr':.3,'nose/nose-scale-horiz-decr':.2,'nose/nose-scale-depth-decr':.75,'nose/nose-scale-vert-decr':.35,'nose/nose-point-up':.3,'nose/nose-volume-decr':.2,'mouth/mouth-lowerlip-height-decr':.35,'mouth/mouth-lowerlip-volume-incr':.05,'mouth/mouth-upperlip-volume-incr':.15,'cheek/%s-cheek-volume-incr':.25,'head/head-age-decr':.5,'eyes/%s-eye-height2-incr':.45,'chin/chin-prominent-decr':.2,'head/head-scale-horiz-decr':.2})
EX={'neutral':{'mouth-corner-puller':.6},'smile':{'mouth-corner-puller':.85,'mouth-parling':.0},'blink':{'mouth-corner-puller':.7,'eye-left-closure':1.,'eye-right-closure':1.},
 'grin':{'mouth-corner-puller':.9,'mouth-parling':1.0,'mouth-open':.06,'eye-left-slit':.25,'eye-right-slit':.25},'ah':{'mouth-corner-puller':.35,'mouth-open':.42},'eh':{'mouth-corner-puller':.6,'mouth-parling':.55,'mouth-open':.12},'oh':{'mouth-open':.28,'mouth-pursing':.45},
 'listen':{'mouth-corner-puller':.45,'eyebrows-left-up':.45,'eyebrows-right-up':.45,'eye-left-opened-up':.2,'eye-right-opened-up':.2},'think':{'mouth-corner-puller':.2,'mouth-pursing':.18,'eyebrows-left-up':.5,'eyebrows-right-inner-up':.2}}[expr]
B0=V.copy()
OP=.36 if male else .0
if expr not in('blink',): EX={**EX,'eye-left-opened-up':EX.get('eye-left-opened-up',0)+OP,'eye-right-opened-up':EX.get('eye-right-opened-up',0)+OP}
for k,w in EX.items():
    tg(V,'expression/units/caucasian/'+k,w)
def ctr(n):
    i,_=sub_([n]); q=V[i]; return (q.max(0)+q.min(0))/2
def sub_(names):
    fs=[f for g,f in F if g in names]; ids=sorted({i for f in fs for i in f}); mp={j:k for k,j in enumerate(ids)}
    return np.array(ids),[[mp[i] for i in f] for f in fs]
V[:,1]+=7.2-ctr('helper-l-eye')[1]; V[:,2]+=1.2-ctr('helper-l-eye')[2]
SC=.34 if male else .52; CS=[ctr('helper-l-eye'),ctr('helper-r-eye')]
W0=V.copy()
for c in CS:
    dv=W0-c; r=np.sqrt(dv[:,0]**2+(dv[:,1]*1.1)**2+(dv[:,2]*.45)**2); w=(SC*np.exp(-(r/.36)**4))[:,None]; V+=dv*np.array([1,1.12,.55])*w
# rounder, softer skull and a smaller jaw line below
top=np.clip((V[:,1]-7.55)/.95,0,1); V[:,1]-=top**1.4*(.10 if male else .06)
if male:
    nk=np.exp(-((V[:,1]-5.75)/.38)**2)*(np.abs(V[:,0])<1.1); V[:,0]*=1-.10*nk
else:
    ck=np.exp(-((V[:,1]-6.75)/.3)**2)*np.clip((V[:,2]-.3)/.6,0,1); V[:,0]*=1+.05*ck
# masks from the lip targets
def mag(ns):
    Z=np.zeros_like(V)
    for n in ns: tg(Z,n)
    return np.linalg.norm(Z,axis=1)
lip=np.maximum(mag(['mouth/mouth-lowerlip-volume-incr']),mag(['mouth/mouth-upperlip-volume-incr'])); lip/=lip.max()
P=lambda v:(v[0],-v[2],v[1])
bpy.ops.wm.read_factory_settings(use_empty=True); S=bpy.context.scene; C=bpy.context.collection
def mesh(n,v,f,sub=0,mat=None,col=None):
    m=bpy.data.meshes.new(n); m.from_pydata([P(x) for x in v],[],f); m.update()
    o=bpy.data.objects.new(n,m); C.objects.link(o)
    for p in m.polygons: p.use_smooth=True
    if col is not None:
        a=m.color_attributes.new('Col','FLOAT_COLOR','POINT'); a.data.foreach_set('color',np.c_[col,np.ones(len(col))].astype('f').ravel())
    if sub: s=o.modifiers.new('s','SUBSURF'); s.levels=0; s.render_levels=sub
    if mat: m.materials.append(mat)
    return o
def sub_(names):
    fs=[f for g,f in F if g in names]; ids=sorted({i for f in fs for i in f}); mp={j:k for k,j in enumerate(ids)}
    return np.array(ids),[[mp[i] for i in f] for f in fs]
def mat(n,**k):
    m=bpy.data.materials.new(n); m.use_nodes=True; b=m.node_tree.nodes['Principled BSDF']
    for a,v in k.items(): b.inputs[a.replace('_',' ')].default_value=v
    return m,b,m.node_tree
srgb=lambda h:tuple(((int(h[i:i+2],16)/255+.055)/1.055)**2.4 if int(h[i:i+2],16)>10 else int(h[i:i+2],16)/255/12.92 for i in(1,3,5))
c4=lambda h:srgb(h)+(1,)
# ---- skin
skin,b,nt=mat('skin',Roughness=.52); b.inputs['Subsurface Weight'].default_value=.22 if male else .25; b.inputs['Subsurface Radius'].default_value=(1,.32,.16); b.inputs['Subsurface Scale'].default_value=.12; b.inputs['Coat Weight'].default_value=.03; b.inputs['Coat Roughness'].default_value=.3
at=nt.nodes.new('ShaderNodeAttribute'); at.attribute_name='Col'; nt.links.new(at.outputs['Color'],b.inputs['Base Color'])
ns=nt.nodes.new('ShaderNodeTexNoise'); ns.inputs['Scale'].default_value=60; ns.inputs['Detail'].default_value=3; bp=nt.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=.05; bp.inputs['Distance'].default_value=.01; nt.links.new(ns.outputs['Fac'],bp.inputs['Height']); nt.links.new(bp.outputs['Normal'],b.inputs['Normal'])
ids,bf=sub_(['body']); keep=V[ids][:,1]>3.6
bv=V[ids]; bf=[f for f in bf if all(keep[i] for i in f)]
base=np.array(srgb('#c98e68' if male else '#e6a884')); lipc=np.array(srgb('#a95f52' if male else '#cc4a52')); red=np.array(srgb('#b9604a' if male else '#f0806f'))
eyeid,eyef=sub_(['helper-l-eye']); ec=V[eyeid].mean(0); er=np.linalg.norm(V[eyeid]-ec,axis=1).max(); ec0=B0[eyeid].mean(0)
def eyeinfo(n):
    i,_=sub_([n]); q=V[i]; c=(q.max(0)+q.min(0))/2; return c,(q[:,0].max()-q[:,0].min())/2
EL,rl=eyeinfo('helper-l-eye'); ER,rr=eyeinfo('helper-r-eye'); print('eye',EL,rl,'head',bv[:,1].max(),bv[keep][:,2].min(),bv[:,2].max())
col=np.repeat(base[None],len(bv),0)
def ga(c,s): return np.exp(-(((bv-np.array(c))/np.array(s))**2).sum(1))
def mixc(m,c): 
    global col; col=col*(1-m[:,None])+m[:,None]*c
ex,ey,ez=EL
for sx in(-1,1): mixc(ga((sx*(ex+.12),ey-.42,ez-.05),(.26,.2,.4))*(.22 if male else .55),red)
mixc(ga((0,ey-.45,ez+.35),(.2,.14,.3))*(.18 if male else .25),red)
for sx in(-1,1): mixc(ga((sx*1.0,ey-.2,.2),(.2,.4,.4))*.3,red)
L=np.clip((lip[ids]-(.05 if male else .16))/(.25 if male else .16),0,1); mixc(L*(.5 if male else .88),lipc)
if male: 
    bd=np.clip((ey-.62-bv[:,1])/.25,0,1)*np.clip((bv[:,1]-(ey-1.5))/.3,0,1)*np.clip((bv[:,2]-.45)/.4,0,1)*(1-L); mixc(bd*.16,np.array(srgb('#4a3a34')))
body=mesh('body',bv,bf,2 if W>300 else 1,skin,col)
# ---- eyes
def eye(c,r,sx):
    iris='#4a2c16' if male else '#6a4424'
    m,b,nt=mat('eye',Roughness=.12); b.inputs['Coat Weight'].default_value=1; b.inputs['Coat Roughness'].default_value=.02; b.inputs['Subsurface Weight'].default_value=.1; b.inputs['Subsurface Scale'].default_value=.05
    tc=nt.nodes.new('ShaderNodeTexCoord'); sp=nt.nodes.new('ShaderNodeSeparateXYZ'); nt.links.new(tc.outputs['Object'],sp.inputs[0])
    mm=nt.nodes.new('ShaderNodeMath'); mm.operation='ARCCOSINE'; ng=nt.nodes.new('ShaderNodeMath'); ng.operation='MULTIPLY'; ng.inputs[1].default_value=-1; nt.links.new(sp.outputs['Y'],ng.inputs[0]); nt.links.new(ng.outputs[0],mm.inputs[0])
    ra=nt.nodes.new('ShaderNodeValToRGB'); nt.links.new(mm.outputs[0],ra.inputs[0]); e=ra.color_ramp.elements
    e[0].position=.0; e[0].color=(.004,.003,.003,1); e[1].position=1; e[1].color=c4('#f3ece6')
    k=1.2 if male else 1.36
    for p,cc in((.235*k,(.004,.003,.003,1)),(.265*k,c4(iris)),(.36*k,tuple(min(1,x*1.9) for x in srgb(iris))+(1,)),(.47*k,c4(iris)),(.52*k,c4('#1b120e')),(.565*k,c4('#efe7e0'))):
        q=e.new(p); q.color=cc
    nt.links.new(ra.outputs[0],b.inputs['Base Color'])
    bpy.ops.mesh.primitive_uv_sphere_add(segments=64,ring_count=48,radius=1); o=bpy.context.object; bpy.ops.object.shade_smooth(); o.data.materials.append(m); o.location=P(c); o.scale=(r,)*3; o.rotation_euler=(math.radians(-GY),0,math.radians(GX-sx*1.5)); return o
eye(EL,rl*.985,1); eye(ER,rr*.985,-1)
# ---- teeth, mouth
tm,_,_=mat('teeth',Base_Color=c4('#f4efe8'),Roughness=.2)
for n in('helper-upper-teeth','helper-lower-teeth'):
    i,f=sub_([n]); up=n=='helper-upper-teeth'; mesh(n,V[i]+np.array([0,-.055 if up else -.02,.04]),f,2,tm)
i,f=sub_(['helper-tongue']); mesh('tongue',V[i],f,2,mat('tg',Base_Color=c4('#b9565a'),Roughness=.35)[0])
# ---- surface to grow on
dg=bpy.context.evaluated_depsgraph_get()
sm=bpy.data.meshes.new('t'); sm.from_pydata([tuple(x) for x in bv],[],bf); sm.update(); bvh=BVHTree.FromPolygons([tuple(x) for x in bv],bf)
def push(p,h):
    c,n,_,d=bvh.find_nearest(Vector(p))
    if c is None: return p,None,9
    v=Vector(p)-c; s=v.dot(n)
    if s<h: p=np.array(c+n*h)
    return np.array(p),np.array(n),s
def curves(name,cs,rad,m,tip=.15):
    n=[len(c) for c in cs]; h=bpy.data.hair_curves.new(name); h.add_curves(n)
    al=np.concatenate(cs); h.points.foreach_set('position',np.c_[al[:,0],-al[:,2],al[:,1]].astype('f').ravel())
    r=np.concatenate([rad*(1-(1-tip)*np.linspace(0,1,k)**2.2) for k in n]); 
    a=h.attributes.get('radius') or h.attributes.new('radius','FLOAT','POINT'); a.data.foreach_set('value',r.astype('f'))
    o=bpy.data.objects.new(name,h); C.objects.link(o); h.materials.append(m); return o
def hairmat(c,ro=.28,ra=.35,co=.0):
    m=bpy.data.materials.new('hair'); m.use_nodes=True; t=m.node_tree; t.nodes.clear(); o=t.nodes.new('ShaderNodeOutputMaterial'); b=t.nodes.new('ShaderNodeBsdfHairPrincipled'); b.parametrization='COLOR'
    b.inputs['Color'].default_value=c4(c); b.inputs['Roughness'].default_value=ro; b.inputs['Radial Roughness'].default_value=ra
    if 'Random Roughness' in b.inputs: b.inputs['Random Roughness'].default_value=.2
    t.links.new(b.outputs[0],o.inputs[0]); return m
import style; style.run(globals())
# ---- light + camera
def area(loc,to,size,e,c,gl=True):
    l=bpy.data.lights.new('l','AREA'); l.size=size; l.energy=e; l.color=c; o=bpy.data.objects.new('l',l); C.objects.link(o); o.visible_glossy=gl; o.location=loc; o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat('-Z','Y').to_euler()
t=(0,-.6,6.9)
area((-4.5,-6.5,9.8),t,4.2 if male else 6,470 if male else 400,(1,.93,.85)); area((5.5,-5,7),t,5,170,(.8,.88,1)); area((3.8,4.2,9.5),t,2.2,900,(1,.86,.72) if male else (1,.76,.78)); area((-4.2,4,9),t,2.2,620,(.62,.82,1)); area((0,-6.5,5.2),t,6,120 if male else 210,(1,.90,.86),False)
w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; w.node_tree.nodes['Background'].inputs[0].default_value=(.35,.42,.5,1); w.node_tree.nodes['Background'].inputs[1].default_value=.25
cam=bpy.data.cameras.new('c'); cam.lens=85; co=bpy.data.objects.new('c',cam); C.objects.link(co); S.camera=co
d=float(A.get('d',15.2)); yw=math.radians(YAW); tt=Vector((0,-.5,float(A.get('cy',6.95)))); co.location=tt+Vector((math.sin(yw)*d,-math.cos(yw)*d,.35)); co.rotation_euler=(tt-co.location).to_track_quat('-Z','Y').to_euler()
S.render.engine='CYCLES'; S.cycles.samples=SPP; S.cycles.use_denoising=True; S.cycles.max_bounces=6; S.cycles.use_adaptive_sampling=True
bx=A.get('box')
if bx: S.render.use_border=True; S.render.border_min_x,S.render.border_max_x,S.render.border_min_y,S.render.border_max_y=[float(q) for q in bx.split(',')]
S.render.film_transparent=not BG; S.render.resolution_x=W; S.render.resolution_y=int(W*1.2); S.view_settings.view_transform='AgX'; S.view_settings.look='AgX - Medium High Contrast'; S.view_settings.exposure=float(A.get('ev',.35))
S.render.image_settings.color_mode='RGBA'; S.render.filepath='//'+out if False else __import__('os').path.abspath(out)
bpy.ops.render.render(write_still=True)
