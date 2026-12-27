# A small stand-in for the Firebase Realtime Database REST API (tree, print=silent, shallow, live links). Counts what it sends.
import json,sys,threading,queue,time
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from urllib.parse import urlparse,parse_qs,unquote
root=None; L=threading.RLock(); subs=[]; sent={}; down=False; reqs=0
def segs(p): return [unquote(x) for x in p.split('/') if x]
def get(t,s):
    for k in s:
        if not isinstance(t,dict) or k not in t: return None
        t=t[k]
    return t
def put(t,s,v):
    if not s: return None if v=={} else v
    o=dict(t) if isinstance(t,dict) else {}
    c=put(o.get(s[0]),s[1:],v)
    if c is None: o.pop(s[0],None)
    else: o[s[0]]=c
    return o or None
def count(who,n):
    sent[who]=sent.get(who,0)+n
def notify(base,ups):
    for q,at in list(subs):
        for s,v in ups:
            f=base+s
            if f[:len(at)]==at: q.put(('put','/'+'/'.join(f[len(at):]),v))
            elif at[:len(f)]==f: q.put(('put','/',get(root,at)))
class H(BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(s,*a): pass
    def do(s,m):
        global root,down,reqs
        u=urlparse(s.path); q=parse_qs(u.query); who=s.headers.get('X-Dev','?')
        n=int(s.headers.get('Content-Length') or 0); body=s.rfile.read(n) if n else b''
        if u.path.startswith('/_'):
            if u.path=='/_down': down=True; [x.put(None) for x,_ in list(subs)]
            if u.path=='/_up': down=False
            if u.path=='/_drop': [x.put(None) for x,_ in list(subs)]
            if u.path=='/_zero': sent.clear()
            r=json.dumps(sent if u.path=='/_sent' else root).encode(); s.send_response(200); s.send_header('Content-Length',str(len(r))); s.end_headers(); s.wfile.write(r); return
        if down: s.close_connection=True; s.connection.close(); return
        reqs+=1
        m=s.headers.get('X-Method') or m; p=segs(u.path[:-5])
        if m=='GET' and 'event-stream' in (s.headers.get('Accept') or ''):
            s.send_response(200); s.send_header('Content-Type','text/event-stream'); s.send_header('Connection','close'); s.end_headers()
            x=queue.Queue()
            with L: subs.append((x,p)); x.put(('put','/',get(root,p)))
            try:
                while True:
                    try: e=x.get(timeout=5)
                    except queue.Empty: s.wfile.write(b'event: keep-alive\ndata: null\n\n'); s.wfile.flush(); continue
                    if e is None: break
                    b=('event: %s\ndata: %s\n\n'%(e[0],json.dumps({'path':e[1],'data':e[2]},separators=(',',':')))).encode(); count(who,len(b)); s.wfile.write(b); s.wfile.flush()
            except OSError: pass
            with L: subs[:]=[y for y in subs if y[0] is not x]
            s.close_connection=True; return
        with L:
            code=200
            if m=='GET':
                v=get(root,p)
                if 'shallow' in q and isinstance(v,dict): v={k:True for k in v}
                if 'startAt' in q and isinstance(v,dict): a=json.loads(q['startAt'][0]); v={k:w for k,w in v.items() if k>=a}
            elif m=='DELETE': root=put(root,p,None); notify(p,[([],None)]); v=None
            else:
                v=json.loads(body)
                if m=='PUT': root=put(root,p,v); notify(p,[([],v)])
                elif m=='PATCH':
                    ups=[(segs(k),w) for k,w in v.items()]
                    ks=[k for k,_ in ups]
                    for a in ks:
                        for b in ks:
                            if a is not b and b[:len(a)]==a: s.send_response(400); s.send_header('Content-Length','0'); s.end_headers(); print('PATCH conflict',a,b); return
                    for a in ks:
                        for z in a:
                            if any(c in z for c in '.$#[]'): print('BAD KEY',a)
                    for k,w in ups: root=put(root,p+k,w)
                    notify(p,ups)
                if q.get('print')==['silent']: code=204
        r=b'' if code==204 else json.dumps(v,separators=(',',':')).encode(); count(who,len(r))
        s.send_response(code); s.send_header('Content-Length',str(len(r))); s.end_headers(); s.wfile.write(r)
    def do_GET(s): s.do('GET')
    def do_POST(s): s.do('POST')
    def do_PUT(s): s.do('PUT')
    def do_DELETE(s): s.do('DELETE')
ThreadingHTTPServer(('127.0.0.1',int(sys.argv[1])),H).serve_forever()
