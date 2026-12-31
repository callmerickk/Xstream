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
feat({'eyes/%s-eye-scale-incr':.45,'chin/chin-width-incr':.12,'chin/chin-prominent-incr':.2,'cheek/%s-cheek-bones-incr':.3,'nose/nose-scale-horiz-decr':.3,'nose/nose-width2-decr':.3,'nose/nose-nostrils-width-decr':.3,'nose/nose-point-up':.15,'mouth/mouth-lowerlip-volume-decr':.2,'mouth/mouth-scale-horiz-incr':.15,'head/head-scale-vert-decr':.2,'head/head-oval':.25} if male else
 {'eyes/%s-eye-scale-incr':.55,'eyes/%s-eye-corner2-up':.35,'eyes/%s-eye-height2-incr':.25,'head/head-oval':.6,'head/head-scale-horiz-decr':.25,'chin/chin-width-decr':.6,'chin/chin-triangle':.3,'cheek/%s-cheek-bones-incr':.35,'nose/nose-scale-horiz-decr':.45,'nose/nose-width1-decr':.2,'nose/nose-scale-vert-decr':.15,'nose/nose-point-up':.25,'nose/nose-nostrils-width-decr':.45,'nose/nose-volume-decr':.25,'mouth/mouth-lowerlip-volume-decr':.10,'mouth/mouth-lowerlip-height-decr':.25,'mouth/mouth-upperlip-volume-incr':.35,'mouth/mouth-cupidsbow-incr':.35,'mouth/mouth-scale-horiz-incr':.12,'head/head-age-decr':.15})
EX={'neutral':{'mouth-corner-puller':.6},'smile':({'mouth-corner-puller':1.25,'mouth-parling':1.15,'mouth-open':.05,'eye-left-slit':.0} if male else {'mouth-corner-puller':1.0}),'blink':{'mouth-corner-puller':.7,'eye-left-closure':1.,'eye-right-closure':1.},
 'rest':{'mouth-corner-puller':.7},'grin':{'mouth-corner-puller':1.1,'mouth-parling':1.1,'mouth-open':.05,'eye-left-slit':.25,'eye-right-slit':.25},'ah':{'mouth-corner-puller':.35,'mouth-open':.42},'eh':{'mouth-corner-puller':.6,'mouth-parling':.55,'mouth-open':.12},'oh':{'mouth-open':.28,'mouth-pursing':.45},
 'mbp':{'mouth-corner-puller':.45,'mouth-compression':.55},'fv':{'mouth-corner-puller':.45,'mouth-parling':.45,'mouth-open':.03},'listen':{'mouth-corner-puller':.45,'eyebrows-left-up':.45,'eyebrows-right-up':.45,'eye-left-opened-up':.2,'eye-right-opened-up':.2},'think':{'mouth-corner-puller':.2,'mouth-pursing':.18,'eyebrows-left-up':.5,'eyebrows-right-inner-up':.2}}
EX['down']={'mouth-corner-puller':.75,'eye-left-closure':(.13 if male else .40),'eye-right-closure':(.13 if male else .40)}
EX['kiss']={'mouth-pursing':.95,'mouth-open':.04,'eye-left-closure':.95,'eye-right-closure':.95}
EX['push']={'mouth-parling':.9,'mouth-corner-puller':.55,'mouth-open':.03,'eye-left-closure':.42,'eye-right-closure':.42,'eyebrows-left-down':.6,'eyebrows-right-down':.6}
EX['ouch']={'mouth-parling':.75,'mouth-open':.12,'eye-left-closure':1.,'eye-right-closure':1.,'eyebrows-left-down':.8,'eyebrows-right-down':.8,'eyebrows-left-inner-up':.5,'eyebrows-right-inner-up':.5}
EX['tired']={'mouth-open':.22,'mouth-pursing':.35,'eye-left-closure':.45,'eye-right-closure':.45,'eyebrows-left-inner-up':.7,'eyebrows-right-inner-up':.7}
EX['wow']={'mouth-open':.34,'mouth-corner-puller':.7,'eyebrows-left-up':.5,'eyebrows-right-up':.5}
if expr=='down': OP_=0
EX['blink']={**EX['smile'],'eye-left-closure':1.,'eye-right-closure':1.}
EX=EX[expr]
B0=V.copy()
OP=.85 if male else .22
if expr not in('blink','down','kiss','push','ouch','tired'): EX={**EX,'eye-left-opened-up':EX.get('eye-left-opened-up',0)+OP,'eye-right-opened-up':EX.get('eye-right-opened-up',0)+OP}
for k,w in EX.items():
    tg(V,'expression/units/caucasian/'+k,w)
def ctr(n):
    i,_=sub_([n]); q=V[i]; return (q.max(0)+q.min(0))/2
def sub_(names):
    fs=[f for g,f in F if g in names]; ids=sorted({i for f in fs for i in f}); mp={j:k for k,j in enumerate(ids)}
    return np.array(ids),[[mp[i] for i in f] for f in fs]
V[:,1]+=7.2-ctr('helper-l-eye')[1]; V[:,2]+=1.2-ctr('helper-l-eye')[2]
SC=.26 if male else .30; CS=[ctr('helper-l-eye'),ctr('helper-r-eye')]
W0=V.copy()
for c in CS:
    dv=W0-c; r=np.sqrt(dv[:,0]**2+(dv[:,1]*1.1)**2+(dv[:,2]*.45)**2); w=(SC*np.exp(-(r/.36)**4))[:,None]; V+=dv*np.array([1,1.12,.55])*w
# rounder, softer skull and a smaller jaw line below
top=np.clip((V[:,1]-7.55)/.95,0,1); V[:,1]-=top**1.4*(.08 if male else .03)
if male:
    nk=np.exp(-((V[:,1]-5.75)/.38)**2)*(np.abs(V[:,0])<1.1); V[:,0]*=1-.10*nk
else:
    ck=np.exp(-((V[:,1]-6.75)/.3)**2)*np.clip((V[:,2]-.3)/.6,0,1); pass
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
def skincol(nt,at,b):
    L_=nt.links; N_=nt.nodes.new
    n1=N_('ShaderNodeTexNoise'); n1.inputs['Scale'].default_value=5; n1.inputs['Detail'].default_value=6
    m1=N_('ShaderNodeMix'); m1.data_type='RGBA'; m1.blend_type='SOFT_LIGHT'; m1.inputs[0].default_value=.28; L_.new(at.outputs['Color'],m1.inputs[6]); L_.new(n1.outputs['Color'],m1.inputs[7]); out=m1.outputs[2]
    if male:
        v=N_('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value=15; r=N_('ShaderNodeValToRGB'); r.color_ramp.elements[0].position=.10; r.color_ramp.elements[0].color=(1,1,1,1); r.color_ramp.elements[1].position=.19; r.color_ramp.elements[1].color=(0,0,0,1); L_.new(v.outputs['Distance'],r.inputs[0])
        a2=N_('ShaderNodeAttribute'); a2.attribute_name='Frk'; q=N_('ShaderNodeMath'); q.operation='MULTIPLY'; L_.new(r.outputs[0],q.inputs[0]); L_.new(a2.outputs['Fac'],q.inputs[1])
        m2=N_('ShaderNodeMix'); m2.data_type='RGBA'; L_.new(q.outputs[0],m2.inputs[0]); L_.new(out,m2.inputs[6]); m2.inputs[7].default_value=c4('#a8623e'); out=m2.outputs[2]
    L_.new(out,b.inputs['Base Color'])
    n2=N_('ShaderNodeTexNoise'); n2.inputs['Scale'].default_value=9; mr=N_('ShaderNodeMapRange'); mr.inputs[3].default_value=.40; mr.inputs[4].default_value=.60; L_.new(n2.outputs['Fac'],mr.inputs[0]); L_.new(mr.outputs[0],b.inputs['Roughness'])
skin,b,nt=mat('skin',Roughness=.52); b.inputs['Subsurface Weight'].default_value=.22 if male else .25; b.inputs['Subsurface Radius'].default_value=(1,.32,.16); b.inputs['Subsurface Scale'].default_value=.12; b.inputs['Coat Weight'].default_value=.03; b.inputs['Coat Roughness'].default_value=.3
at=nt.nodes.new('ShaderNodeAttribute'); at.attribute_name='Col'; skincol(nt,at,b)
ns=nt.nodes.new('ShaderNodeTexNoise'); ns.inputs['Scale'].default_value=34; ns.inputs['Detail'].default_value=8; bp=nt.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=.22; bp.inputs['Distance'].default_value=.006; nt.links.new(ns.outputs['Fac'],bp.inputs['Height']); nt.links.new(bp.outputs['Normal'],b.inputs['Normal'])
ids,bf=sub_(['body']); keep=V[ids][:,1]>3.6
bv=V[ids]; bf=[f for f in bf if all(keep[i] for i in f)]
base=np.array(srgb('#dba07c' if male else '#dca084')); lipc=np.array(srgb('#b9645a' if male else '#c04a55')); red=np.array(srgb('#b9604a' if male else '#f0806f'))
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
L_skin=L
if male: 
    bd=np.clip((ey-.62-bv[:,1])/.25,0,1)*np.clip((bv[:,1]-(ey-1.5))/.3,0,1)*np.clip((bv[:,2]-.45)/.4,0,1)*(1-L); mixc(bd*.16,np.array(srgb('#4a3a34')))
PART=A.get('part','')
_bf=[f for f in bf if (PART=='head' and min(bv[i][1] for i in f)>5.62 and max(abs(bv[i][0]) for i in f)<.80) or (PART=='body' and max(bv[i][1] for i in f)<6.12) or not PART]
body=mesh('body',bv,_bf,2 if W>300 else 1,skin,col)
fk=body.data.attributes.new('Frk','FLOAT','POINT'); fk.data.foreach_set('value',np.clip(sum(ga((sx*.26,ey-.27,ez+.12),(.33,.17,.6)) for sx in(-1,1))*.55,0,.6).astype('f'))
# ---- eyes
def eye(c,r,sx):
    iris='#4a2a16' if male else '#3c6a70'
    m,b,nt=mat('eye',Roughness=.12); b.inputs['Coat Weight'].default_value=1; b.inputs['Coat Roughness'].default_value=.02; b.inputs['Subsurface Weight'].default_value=.1; b.inputs['Subsurface Scale'].default_value=.05
    tc=nt.nodes.new('ShaderNodeTexCoord'); sp=nt.nodes.new('ShaderNodeSeparateXYZ'); nt.links.new(tc.outputs['Object'],sp.inputs[0])
    mm=nt.nodes.new('ShaderNodeMath'); mm.operation='ARCCOSINE'; ng=nt.nodes.new('ShaderNodeMath'); ng.operation='MULTIPLY'; ng.inputs[1].default_value=-1; nt.links.new(sp.outputs['Y'],ng.inputs[0]); nt.links.new(ng.outputs[0],mm.inputs[0])
    ra=nt.nodes.new('ShaderNodeValToRGB'); nt.links.new(mm.outputs[0],ra.inputs[0]); e=ra.color_ramp.elements
    e[0].position=.0; e[0].color=(.004,.003,.003,1); e[1].position=1; e[1].color=c4('#f3ece6')
    k=1.18 if male else 1.10
    for p,cc in((.235*k,(.004,.003,.003,1)),(.265*k,c4(iris)),(.36*k,tuple(min(1,x*1.9) for x in srgb(iris))+(1,)),(.47*k,c4(iris)),(.52*k,c4('#1b120e')),(.565*k,c4('#efe7e0'))):
        q=e.new(p); q.color=cc
    at2=nt.nodes.new('ShaderNodeMath'); at2.operation='ARCTAN2'; nt.links.new(sp.outputs['X'],at2.inputs[0]); nt.links.new(sp.outputs['Z'],at2.inputs[1]); cb=nt.nodes.new('ShaderNodeCombineXYZ'); nt.links.new(at2.outputs[0],cb.inputs[0]); nt.links.new(mm.outputs[0],cb.inputs[1]); mp=nt.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(9,1.6,1); nt.links.new(cb.outputs[0],mp.inputs[0]); nz=nt.nodes.new('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value=2.2; nz.inputs['Detail'].default_value=6; nt.links.new(mp.outputs[0],nz.inputs['Vector'])
    mr=nt.nodes.new('ShaderNodeMapRange'); mr.inputs[1].default_value=.3; mr.inputs[2].default_value=.7; mr.inputs[3].default_value=.35; mr.inputs[4].default_value=1.7; nt.links.new(nz.outputs['Fac'],mr.inputs[0]); lt=nt.nodes.new('ShaderNodeMath'); lt.operation='LESS_THAN'; lt.inputs[1].default_value=.52*k; nt.links.new(mm.outputs[0],lt.inputs[0])
    mx=nt.nodes.new('ShaderNodeMix'); mx.data_type='RGBA'; mx.blend_type='MULTIPLY'; nt.links.new(lt.outputs[0],mx.inputs[0]); nt.links.new(ra.outputs[0],mx.inputs[6]); nt.links.new(mr.outputs[0],mx.inputs[7]); nt.links.new(mx.outputs[2],b.inputs['Base Color'])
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
    
    if isinstance(c,tuple):
        i=t.nodes.new('ShaderNodeHairInfo'); rp=t.nodes.new('ShaderNodeValToRGB'); e_=rp.color_ramp.elements; e_[0].position=.04; e_[0].color=c4(c[0]); e_[1].position=.92; e_[1].color=c4(c[1]); h=t.nodes.new('ShaderNodeHueSaturation'); mr=t.nodes.new('ShaderNodeMapRange'); mr.inputs['To Min'].default_value=.68; mr.inputs['To Max'].default_value=1.35
        t.links.new(i.outputs['Intercept'],rp.inputs[0]); t.links.new(i.outputs['Random'],mr.inputs[0]); t.links.new(mr.outputs[0],h.inputs['Value']); t.links.new(rp.outputs[0],h.inputs['Color']); t.links.new(h.outputs[0],b.inputs['Color'])
    else: b.inputs['Color'].default_value=c4(c)
    b.inputs['Roughness'].default_value=ro; b.inputs['Radial Roughness'].default_value=ra
    if 'Random Roughness' in b.inputs: b.inputs['Random Roughness'].default_value=.2
    t.links.new(b.outputs[0],o.inputs[0]); return m
import s2; s2.run(globals())
if PART:
    for o in list(C.objects):
        if o.type in('MESH','CURVE','CURVES') and o.name!='body' and (('cl' in o)==(PART=='head')): o.hide_render=True
if A.get('pose'):
    import arms; arms.run(globals(),A['pose'],float(A.get('fr',0)))
# ---- light + camera
def area(loc,to,size,e,c,gl=True):
    l=bpy.data.lights.new('l','AREA'); l.size=size; l.energy=e; l.color=c; o=bpy.data.objects.new('l',l); C.objects.link(o); o.visible_glossy=gl; o.location=loc; o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat('-Z','Y').to_euler()
t=(0,-.6,6.9)
if male:
    area((-4.5,-6.5,9.4),t,4.5,470,(1,.93,.86)); area((4.5,-6,7.2),t,5,190,(1,.86,.78)); area((4,3.8,9),t,2.2,900,(1,.72,.42)); area((-4.4,3.6,9),t,2.4,900,(.66,.5,1)); area((0,-6.5,4.8),t,5,90,(1,.9,.85),False)
else:
    area((-5.2,-5.2,9.2),t,4,150,(.62,.88,1)); area((4.6,-5.8,7.4),t,3.2,520,(1,.50,.62)); area((0,-8,8.6),t,4,150,(1,.86,.82)); area((4,3.8,9),t,2,800,(1,.30,.55)); area((-4.2,3.6,9),t,2.5,300,(.2,.85,1))
w=bpy.data.worlds.new('w'); S.world=w; w.use_nodes=True; w.node_tree.nodes['Background'].inputs[0].default_value=(.35,.42,.5,1); w.node_tree.nodes['Background'].inputs[1].default_value=.25
cam=bpy.data.cameras.new('c'); cam.lens=85; cam.dof.use_dof=False; co=bpy.data.objects.new('c',cam); C.objects.link(co); S.camera=co
d=float(A.get('d',15.2)); yw=math.radians(YAW); tt=Vector((0,-.5,float(A.get('cy',6.95)))); tt.z+=0; co.location=tt+Vector((math.sin(yw)*d,-math.cos(yw)*d,.35)); co.rotation_euler=(tt-co.location).to_track_quat('-Z','Y').to_euler()
S.render.engine='CYCLES'; S.cycles.samples=SPP; S.cycles.use_denoising=True; S.cycles.max_bounces=6; S.cycles.use_adaptive_sampling=True
bx=A.get('box')
if bx: S.render.use_border=True; S.render.border_min_x,S.render.border_max_x,S.render.border_min_y,S.render.border_max_y=[float(q) for q in bx.split(',')]
S.cycles.max_bounces=8
S.render.film_transparent=not BG; S.render.resolution_x=W; S.render.resolution_y=int(W*1.2); S.view_settings.view_transform='AgX'; S.view_settings.look='AgX - Medium High Contrast'; S.view_settings.exposure=float(A.get('ev',.35))
S.render.image_settings.color_mode='RGBA'; S.render.filepath='//'+out if False else __import__('os').path.abspath(out)
bpy.ops.render.render(write_still=True)
