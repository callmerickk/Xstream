import base64,json,io,os
from PIL import Image
I={}
R='/home/claude/xstream/app/src/main/res/drawable-nodpi/'; N='/home/claude/work/b3d/R2/'
def u(im,q=86):
    b=io.BytesIO(); im.save(b,'WEBP',quality=q,method=6); return 'data:image/webp;base64,'+base64.b64encode(b.getvalue()).decode()
for w in 'aj':
    base=Image.open(f'{R}friend_{w}_smile.webp').convert('RGBA')
    for k in 'smile ah eh oh fv mbp grin think listen blink'.split():
        o=base.copy()
        if k!='smile':
            f=Image.open(f'{R}friend_{w}_{k}.webp').convert('RGBA'); o.paste(f,(128,108),f)
        I[f'o{w}_{k}']=u(o,80)
        p=f'{N}{w}_{k}.png'
        if os.path.exists(p): I[f'n{w}_{k}']=u(Image.open(p).convert('RGBA'))
s=open('page.html').read().replace('/*IMG*/{}',json.dumps(I)); open('index.html','w').write(s); print(len(s),sum(k[0]=='n' for k in I))
