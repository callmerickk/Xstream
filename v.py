import time,os,glob,inspect,soundfile as sf,numpy as np
from supertonic import TTS
print(inspect.signature(TTS.__init__)); print(inspect.signature(TTS.synthesize))
t=TTS(auto_download=True)
d=[p for p in glob.glob(os.path.expanduser('~/.cache/**/*'),recursive=True) if os.path.isfile(p)]
print('files',sorted([(os.path.basename(p),os.path.getsize(p)//1000) for p in d],key=lambda x:-x[1])[:20])
L={'hi':("Hey! You're here. I was just reading. What are we watching tonight?",'en'),'film':("The Last Ferry is about two people who miss the same boat, again and again. No spoilers from me.",'en'),'hn':("अरे, तुम आ गए! आज क्या देखें, कुछ हल्का सा?",'hi'),'pick':("Then The Last Ferry. Short, warm, and it rains the whole time.",'en')}
for v in ['F1','F2','F3','F4','F5','M1','M2','M3','M4','M5']:
    s=t.get_voice_style(voice_name=v)
    for k,(x,l) in L.items():
        if k in('film','pick') and v not in('F1','F2','F3','F4','F5','M1','M3'): continue
        a=time.time()
        try:
            try: w,dur=t.synthesize(x,voice_style=s,lang=l)
            except TypeError: w,dur=t.synthesize(x,voice_style=s)
            w=np.asarray(w).squeeze(); sf.write(f'{v}_{k}.wav',w,getattr(t,'sample_rate',44100)); y=w; sr=getattr(t,'sample_rate',44100)
            f=np.fft.rfft(y[:sr*3]*1.0); 
            fr=sr//20; p=[]
            for i in range(0,len(y)-2*fr,fr):
                q=y[i:i+2*fr]; 
                if np.abs(q).mean()<.02: continue
                c=np.correlate(q,q,'full')[len(q)-1:]; lo,hi=sr//400,sr//70; j=lo+np.argmax(c[lo:hi]); p.append(sr/j)
            print(v,k,'sec',round(len(y)/sr,2),'took',round(time.time()-a,2),'pitch',round(float(np.median(p))) if p else None,flush=True)
        except Exception as e: print(v,k,type(e).__name__,str(e)[:200])
