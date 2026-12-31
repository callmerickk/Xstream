import json,time
from http.server import *
class H(SimpleHTTPRequestHandler):
    def do_POST(s):
        n=int(s.headers.get('content-length') or 0); b=s.rfile.read(n); mode=open('/tmp/mode').read().strip()
        def j(c,o,h={}):
            d=json.dumps(o).encode(); s.send_response(c); s.send_header('content-length',str(len(d))); [s.send_header(k,v) for k,v in h.items()]; s.end_headers(); s.wfile.write(d)
        if 'transcriptions' in s.path:
            open('/tmp/mock.log','a').write('ear %d bytes multipart=%s model=%s\n'%(n,'multipart' in s.headers.get('content-type',''),b'whisper-large-v3-turbo' in b)); return j(200,{'text':' What should I watch tonight? '})
        q=json.loads(b); open('/tmp/mock.log','a').write('chat %s mode=%s stream=%s last=%s\n'%(q['model'],mode,q.get('stream'),str(q['messages'][-1]['content'])[:90]))
        if mode=='limit' and '120b' in q['model']: return j(429,{'error':{'message':'limit'}},{'retry-after':'900'})
        if mode=='all': return j(429,{'error':{'message':'limit'}},{'retry-after':'900'})
        if mode=='key': return j(401,{'error':{'message':'bad key'}})
        s.send_response(200); s.send_header('content-type','text/event-stream'); s.send_header('connection','close'); s.end_headers()
        import re
        T={'json':'{"say":"Challenge accepted\u2014let\u2019s \\"go\\". This one is fun.","action":"recommend","query":"","titles":["Inception (2010)","Interstellar (2014)","The Dark Knight (2008)","Dune (2021)"],"remember":""}',
         'msg':'Wrote it. Have a look and tap send.\n###{"action":"message","query":"Meera","titles":[],"text":"Running late, start without me","time":"2030-01-01T21:00","remember":""}',
         'long':'Okay so there are two of them and they never quite trust each other. Interstellar is the one that makes you cry, because the clock runs differently for him. Inception is the clever one, and it still looks better than most new films, so start with that tonight.\n###{"action":"recommend","query":"","titles":["Inception (2010)","Interstellar (2014)","The Dark Knight (2008)","Dune (2021)"],"remember":""}'}.get(mode)
        open('/tmp/mock.log','a').write('history: '+str([m['content'][:70] for m in q['messages'][1:]])+'\n')
        for w in (re.findall(r'.{1,9}',T,re.S) if T else ('MODEL20 ' if '20b' in q['model'] else '')and['Second ','model ','here. ','It ','works.'] or ['It ','is ','a ','calm ','film. ','You ','will ','like ','it.']):
            s.wfile.write(('data: '+json.dumps({'choices':[{'delta':{'content':w}}]})+'\n\n').encode()); s.wfile.flush(); time.sleep(.12)
        s.wfile.write(b'data: [DONE]\n\n')
ThreadingHTTPServer(('0.0.0.0',8077),H).serve_forever()
