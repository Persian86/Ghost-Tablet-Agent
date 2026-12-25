import sherpa_onnx as so, numpy as np, pickle, collections
from scipy.signal import fftconvolve
A='app/src/main/assets/kws/'; S='epoch-12-avg-2-chunk-16-left-64.int8.onnx'
pos,neg=pickle.load(open('clips.pkl','rb'))
def spot(kwfile,**k):
    return so.KeywordSpotter(tokens=A+'tokens.txt',encoder=A+'encoder-'+S,decoder=A+'decoder-'+S,joiner=A+'joiner-'+S,num_threads=1,keywords_file=kwfile,keywords_score=1.,keywords_threshold=.25,max_active_paths=k.get('paths',4),num_trailing_blanks=k.get('blanks',1))
def room(x,db,rt,snr,seed):
    r=np.random.RandomState(seed)
    if rt:
        n=int(rt*16000); h=r.randn(n)*np.exp(-6.9*np.arange(n)/n); h[:80]=0; h*= .9/np.sqrt((h**2).sum()); h[0]=.7; x=fftconvolve(x,h)[:len(x)+n//2]
    x=np.concatenate([np.zeros(12800),x,np.zeros(14400)]); a=np.sqrt((x[np.abs(x)>1e-3]**2).mean()); x=x/a*10**(db/20)
    nz=np.cumsum(r.randn(len(x)))*0+r.randn(len(x)); nz=np.convolve(nz,[.25]*4,'same'); nz/=nz.std(); x=x+nz*10**((db-snr)/20)
    return (np.clip(np.round(x*32768),-32768,32767)/32768).astype(np.float32)
def hits(k,x,gain=None):
    s=k.create_stream(); out=[]
    for i in range(0,len(x),1600):
        b=x[i:i+1600]
        if gain is not None: b=gain(b)
        s.accept_waveform(16000,b)
        while k.is_ready(s):
            k.decode_stream(s); r=k.get_result(s)
            if r: out.append(r); k.reset_stream(s)
    return out
CONDS={'near':(-22,0,35),'2m':(-38,.35,22),'4m':(-48,.5,14),'far':(-56,.5,10)}
