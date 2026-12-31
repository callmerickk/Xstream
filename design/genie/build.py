import base64,json
R='/home/claude/xstream/app/src/main/res/drawable-nodpi/'
I={f'{w}_{k}':'data:image/webp;base64,'+base64.b64encode(open(f'{R}friend_{w}_{k}.webp','rb').read()).decode() for w in 'aj' for k in 'smile ah eh oh fv mbp grin think blink'.split()}
from PIL import Image
import io
for w in 'aj':
    for k in 'smile ah eh oh fv mbp grin think blink'.split():
        q=io.BytesIO(); Image.open(f'/home/claude/work/b3d/R2/{w}_{k}.png').convert('RGBA').save(q,'WEBP',quality=84,method=6); I[f'n{w}_{k}']='data:image/webp;base64,'+base64.b64encode(q.getvalue()).decode()
s=open('page.html').read().replace('/*IMG*/{}',json.dumps(I)); open('index.html','w').write(s); print(len(s))
