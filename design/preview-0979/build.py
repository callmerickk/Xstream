import base64,io,re,os,glob
from PIL import Image,ImageOps,ImageEnhance
B='../b3d/'
def uri(im,q=78): f=io.BytesIO(); im.save(f,'WEBP',quality=q,method=6); return 'data:image/webp;base64,'+base64.b64encode(f.getvalue()).decode()
b64=lambda f:base64.b64encode(open(f,'rb').read()).decode()
def hue(im,d,s=1.): h,S,v=im.convert('HSV').split(); return ImageEnhance.Color(Image.merge('HSV',(h.point(lambda x:(x+d)%256),S,v)).convert('RGB')).enhance(s)
def fr(im,a,b,c,d): w,h=im.size; return im.crop((int(a*w),int(b*h),int(c*w),int(d*h)))
P={n:Image.open(B+n+'.png').convert('RGB') for n in('ferry','road','spiti','moon','boat')}
rs=lambda im,w:im.resize((w,int(w*im.height/im.width)),3); mi=ImageOps.mirror
pics=[(P['ferry'],700,80),(P['road'],480,78),(P['spiti'],480,76),(P['moon'],480,76),(P['boat'],480,78),(mi(hue(P['boat'],118,.9)),300,72),(mi(hue(P['road'],14)),300,72),(mi(hue(P['spiti'],236,1.1)),300,72),(fr(P['ferry'],.12,.12,.9,.66),320,72),(fr(P['moon'],0,.48,.6,1),300,72),(mi(hue(P['moon'],200)),300,72),(hue(P['ferry'],120,.9),300,72)]
css=open('css.css').read().replace('BFONT',b64('../xs5/b.woff2'))
css+='\n'+'\n'.join(f'.p{k}{{background-image:url({uri(rs(i,w),q)})}}' for k,(i,w,q) in enumerate(pics))
for w in 'aj':
    s=Image.open(B+f'f_{w}_smile.png'); css+=f'\n.v{w} .bs{{background-image:url({uri(s,82)})}}'
    F=lambda n,p:Image.open(B+f'{p}_{w}_{n}.png').crop((128,int(768*.14),512,int(768*.70)))
    for e in('blink','mbp','fv','ah','eh','oh','grin','listen','think'): css+=f'\n.v{w} .e_{e}{{background-image:url({uri(F(e,"f"),78)})}}'
    css+=f'\n.v{w} .e_down{{background-image:url({uri(F("down","g"),78)})}}'
    for e in('phone0','phone1','book','call'): css+=f'\n.v{w} .o_{e}{{background-image:url({uri(Image.open(B+f"g_{w}_{e}.png"),80)})}}'
    for e in('grin','blink','kiss','push','wow','ouch','tired','lkl','lkr','body'): css+=f'\n.v{w} .q_{e}{{background-image:url({uri(rs(Image.open(B+f"p_{w}_{e}.png"),352),80)})}}'
    hd=Image.open(B+f'p_{w}_hands.png').convert('RGBA')
    for nm,x0,x1 in(('hl',0,200),('hr',200,400)):
        q=hd.crop((x0,0,x1,480)); q=q.crop(q.getbbox()); n=max(q.size); m=Image.new('RGBA',(n,n)); m.paste(q,((n-q.width)//2,(n-q.height)//2)); css+=f'\n.v{w} .{nm}{{background-image:url({uri(m.resize((120,120),3),82)})}}'
    for e in('h0','h1','h2','h3','k0'): css+=f'\n.v{w} .h_{e}{{background-image:url({uri(rs(Image.open(B+f"h_{w}_{e}.png"),352),78)})}}'
lg='const LG={'+','.join(f'{k}:"data:image/webp;base64,{b64("../xs5/l_"+k+".webp")}"' for k in['carousel','phones','videos','chatgold'])+'};'
au='const AU={'+','.join(f'{os.path.basename(f)[:-4]}:"data:audio/mpeg;base64,{b64(f)}"' for f in sorted(glob.glob('../vo/o/*.mp3')))+'};'
o='''<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Xstream 0.9.80 preview</title><meta name="claude:search" content="A touchable phone design for a family of film, music, video and chat apps. Thirteen screens: a moving update page, a 3D AI friend who climbs out of a round window, a music player with an endless ring of covers, a video page that checks links, a chat with files that expire, and a full screen call. Dark cinema look. Also known as an app prototype."><link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700;800&display=swap"><style>
'''+css+'</style></head><body><nav aria-label="Screens"></nav><div id="try" aria-label="Try it"></div><div id="wrap"><div id="ph"></div></div>\n<script>{\n'+lg+'\n'+au+'\n'+open('../xs1/eng.js').read()+'\n'+open('../xs5/icons.js').read()+'\n'+open('a1.js').read()+'\n'+open('a2.js').read()+'\n'+open('a3.js').read()+'\n'+open('a4.js').read()+'\n'+open('a5.js').read()+'\n}</script></body></html>'
o=re.sub(r'(?<=[\s,h-v-])\.5\.500','.5 .5',o)
open('index.html','w').write(o); print(len(o)//1024,'KB')
