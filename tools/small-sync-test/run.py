import subprocess,time,json,urllib.request,sys,os
PORT=int(sys.argv[1]) if len(sys.argv)>1 else 8901; LOG=len(sys.argv)>2
srv=subprocess.Popen(['python3','db.py',str(PORT)]); time.sleep(.6)
CP=open('cp').read().strip()
env={k:v for k,v in os.environ.items() if k!='JAVA_TOOL_OPTIONS'}
class Dev:
    def __init__(s,n,small=1,tv=0):
        s.n=n; s.p=subprocess.Popen(['java','-Xmx300m',f'-Dport={PORT}',f'-Ddev={n}',f'-Dsmall={small}',f'-Dtv={tv}']+(['-Dlog=1'] if LOG else [])+['-cp','out:'+CP,'com.example.streamnest.MainKt'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=sys.stderr,text=True,env=env)
    def __call__(s,c):
        s.p.stdin.write(c+'\n'); s.p.stdin.flush()
        while True:
            l=s.p.stdout.readline()
            if not l: return 'DEAD'
            if l.startswith('> '): return l[2:].strip()
            print(l.rstrip())
def ctl(x): return json.load(urllib.request.urlopen(f'http://127.0.0.1:{PORT}/_{x}'))
bad=0
def ok(name,c,info=''):
    global bad; bad+=not c; print(('PASS ' if c else 'FAIL ')+name,info)
def until(f,t=12):
    t0=time.time()
    while time.time()-t0<t:
        if f(): return round(time.time()-t0,1)
        time.sleep(.1)
    return None
try:
    A=Dev('A',tv=1); A('seed 300'); A('attach')
    ok('first device uploads its history',until(lambda:len(json.dumps(ctl('tree')))>50000) is not None)
    time.sleep(2); t=ctl('tree')['users']['U']; ok('stamps written',set(t['x']['s'])>={'p|p1|prog','p|p1|eprog'},t['x']['s'])
    B=Dev('B'); B('attach'); ok('new device gets the history',until(lambda:B('size')=='40 300') is not None,B('size'))
    time.sleep(1.5); ctl('zero')
    A('open'); A('save tt5:1:1 60000'); 
    d=until(lambda:B('pos tt5:1:1').startswith('60000 60000')); ok('place arrives live',d is not None,f'{d}s '+B('pos tt5:1:1'))
    time.sleep(1); z=ctl('sent'); ok('one place is small',z.get('B',0)<3000,z)
    ctl('zero')
    for i in range(1,21): A(f'tick tt5:1:1 {60000+i*5000}'); time.sleep(.8)
    d=until(lambda:B('pos tt5:1:1').startswith('160000 160000')); z=ctl('sent'); ok('20 ticks followed',d is not None,z); print('   bytes per tick, each device:',z['B']//20,z['A']//20)
    ctl('zero'); A('save tt5:1:1 170000'); A('close'); 
    ok('lists written when the title closes',until(lambda:'tt5:1:1' in json.dumps(ctl('tree')['users']['U']['p']['p1']['eprog'])) is not None); time.sleep(1.5)
    ok('its lines are cleared',not ctl('tree')['users']['U']['x'].get('pos'),ctl('tree')['users']['U']['x'].get('pos')); print('   bytes at close',ctl('sent')); ok('B still right',B('pos tt5:1:1').startswith('170000 170000'),B('pos tt5:1:1'))
    # link drops
    ctl('zero'); 
    for i in range(3): ctl('drop'); time.sleep(3.5)
    print('   bytes for 3 dropped links',ctl('sent')); ok('drops are cheap',max(ctl('sent').values())<20000)
    A('save tt5:1:2 90000'); ok('live again after drops',until(lambda:B('pos tt5:1:2').startswith('90000 90000'),20) is not None)
    # removal
    A('rm tt5:1:2'); ok('removed title leaves the other device',until(lambda:B('pos tt5:1:2').startswith('null null')) is not None,B('pos tt5:1:2'))
    ctl('drop'); time.sleep(4); ok('and stays away after a reconnect',B('pos tt5:1:2').startswith('null null') and A('pos tt5:1:2').startswith('null null'))
    # field
    A('list MYLIST'); ok('My List arrives',until(lambda:B('getlist')=='MYLIST') is not None)
    # offline on B, meanwhile A watches something else
    B('away 1'); time.sleep(.2); ctl('down'); B('save tt7 111000'); B('close'); A('save tt8 222000'); time.sleep(2); ctl('up'); B('away 0'); 
    ok('both offline places survive',until(lambda:A('pos tt7').startswith('111000') and B('pos tt8').startswith('222000') and A('pos tt8').startswith('222000') and B('pos tt7').startswith('111000'),90) is not None,[A('pos tt7'),B('pos tt8')])
    time.sleep(3)
    ok('nothing lost',A('size')==B('size'),[A('size'),B('size')])
    # movie finished
    A('save tt91 5900000 6000000'); ok('finished movie leaves',until(lambda:B('pos tt91').startswith('null')) is not None)
    # an older version joins
    O=Dev('O',small=0); O('attach'); ok('old version gets everything',until(lambda:O('size')==A('size')) is not None,O('size'))
    O('save tt6 333000'); time.sleep(8); A('open'); ok("old -> new when a title opens",until(lambda:A('pos tt6').startswith('333000')) is not None,A('pos tt6'))
    A('save tt6 444000'); A('close'); ok('new -> old when a title closes',until(lambda:O('pos tt6').startswith('444000')) is not None,O('pos tt6'))
    # the same title on two devices, the later one wins; then a removal while the other is offline
    A('save tt5:9:1 100000'); time.sleep(1); B('save tt5:9:1 130000'); ok('later place wins',until(lambda:A('pos tt5:9:1').startswith('130000 130000')) is not None)
    A('save tt5:9:1 90000'); ok('going back counts too',until(lambda:B('pos tt5:9:1').startswith('90000 90000')) is not None)
    # app away: link closes
    B('away 1'); time.sleep(22); ctl('zero'); A('save tt6 455000'); time.sleep(2); ok('no traffic in the background',ctl('sent').get('B',0)<200,ctl('sent')); B('away 0'); d=until(lambda:B('pos tt6').startswith('455000')); ok('caught up on return',d is not None,f'{d}s')
    C=Dev('C'); C('attach'); ok('new device sees an open title',until(lambda:C('pos tt6').startswith('455000')) is not None)
    print(B('meter')); print('A log:',A('log 6'))
finally:
    for d in ('A','B','C','O'):
        if d in globals(): globals()[d].p.kill()
    srv.kill(); print('FAILED',bad)
