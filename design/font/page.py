import json,base64
b=lambda f:base64.b64encode(open(f,'rb').read()).decode(); css=''.join(f"@font-face{{font-family:{k}{t};src:url(data:font/woff2;base64,{b(k+t+'.woff2')});font-weight:400 700}}" for k in('brush','pen') for t in 'VH')
H=open('page.html').read().replace('/*FONTS*/',css).replace('/*M*/',open('m.json').read()); open('index.html','w').write(H); print(len(H)//1024,'KB')
