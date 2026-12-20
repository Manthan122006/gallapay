"""Market sound and effects made here; music is "Vadodora" by Kevin MacLeod (incompetech.com), CC BY 4.0, cut and sped up by 8%."""
import numpy as np,soundfile as sf,json,os,subprocess,sys
from scipy.signal import butter,sosfilt,fftconvolve,resample_poly
import cut
H=os.path.dirname(os.path.abspath(__file__)); SR=48000; N=int(cut.LEN*SR); R=np.random.default_rng(7)
def filt(x,f,kind,o=2): return sosfilt(butter(o,f,kind,fs=SR,output="sos"),x)
def env(*p):
    t,v=zip(*p); return np.interp(np.arange(N)/SR,t,v)
def add(buf,x,t,g=1,pan=0):
    i=int(t*SR); 
    if i>=N: return
    x=x[:N-i]; buf[i:i+len(x),0]+=x*g*np.cos((pan+1)*np.pi/4)*1.2; buf[i:i+len(x),1]+=x*g*np.sin((pan+1)*np.pi/4)*1.2
T=lambda d:np.arange(int(d*SR))/SR
hz=lambda m:440*2**((m-69)/12)
def fx(k):
    if k=="key": t=T(.09); return np.sin(2*np.pi*1250*t)*np.exp(-t*70)*.16
    if k=="tap": t=T(.1); return np.sin(2*np.pi*(700-1500*t)*t)*np.exp(-t*60)*.22
    if k=="whoosh": t=T(1.1); x=R.normal(size=len(t)); w=np.sin(np.pi*t/1.1)**2; return (filt(x,[300,1400],"band")*w+filt(x,[1400,5200],"band")*w**3*.5)*.34
    if k=="soft": t=T(.7); return filt(R.normal(size=len(t)),[400,2200],"band")*np.sin(np.pi*t/.7)**2*.16
    if k=="scan": t=T(1.6); return sum(np.sin(2*np.pi*hz(m)*t)*np.exp(-np.maximum(0,t-i*.13)*5)*(t>i*.13) for i,m in enumerate([74,78,81,86,90]))*.055
    if k in("pay","pay2"): t=T(1.6); return sum(np.sin(2*np.pi*hz(m)*t)*np.exp(-np.maximum(0,t-i*.1)*3.6)*(t>i*.1) for i,m in enumerate([74,78,81] if k=="pay" else [78,81,86]))*.15+stamp(.5,1.6)
    if k=="warn": t=T(1.2); return stamp(.8,1.2)+sum(np.sin(2*np.pi*hz(m)*t)*np.exp(-np.maximum(0,t-i*.2)*6)*(t>i*.2) for i,m in enumerate([69,68]))*.13
    if k=="block": return stamp(1.25,1.4)+.12*np.sin(2*np.pi*hz(50)*T(1.4))*np.exp(-T(1.4)*4)
    if k=="hold": t=T(4.5); return np.pad(stamp(1.5,1.4),(0,int(4.5*SR)-int(1.4*SR)))+np.sin(2*np.pi*np.cumsum(41+26*np.exp(-t*7))/SR)*np.exp(-t*1.1)*.85+sum(np.sin(2*np.pi*hz(m)*t) for m in(50,51,57))*np.exp(-t*1.5)*.05
    if k=="ping": t=T(.5); return (np.sin(2*np.pi*1318*t)*np.exp(-t*12)+np.sin(2*np.pi*1760*t)*np.exp(-np.maximum(0,t-.09)*12)*(t>.09))*.12
    if k=="buzz": t=T(.55); return filt(np.sign(np.sin(2*np.pi*148*t)),700,"low")*(t<.45)*.12
    if k=="bell": t=T(6); return sum(np.sin(2*np.pi*587.3*r*t)*np.exp(-t*q)*a for r,q,a in[(1,.7,1),(2.01,1.1,.5),(2.76,1.7,.35),(4.1,2.6,.2)])*.12
def stamp(g,d): t=T(d); return (np.sin(2*np.pi*np.cumsum(62+95*np.exp(-t*34))/SR)*np.exp(-t*10)*.8+filt(R.normal(size=len(t)),900,"low")*np.exp(-t*48)*.9)*g*.75
ir=np.stack([filt(R.normal(size=int(2.2*SR)),[250,5200],"band")*np.exp(-T(2.2)*2.7) for _ in(0,1)],1); ir/=np.sqrt((ir**2).sum(0))
verb=lambda b,w:b+w*np.stack([fftconvolve(b[:,c],ir[:,c])[:N] for c in(0,1)],1)
def ambience():
    b=np.zeros((N,2)); f=H+"/audio/crowd.wav"
    if not os.path.exists(f):
        from kokoro_onnx import Kokoro
        M=os.environ["KOKORO"]; k=Kokoro(M+"/kokoro-v1.0.onnx",M+"/voices-v1.0.bin"); P=["अरे भाई, आज का भाव क्या है? बानवे रुपये किलो।","दस बोरी मूंग उतारो, जल्दी करो, गाड़ी खड़ी है।","चना अच्छा है, पर भाव थोड़ा कम करो सेठ।","हाँ हाँ, माल शाम तक पहुँच जाएगा, चिंता मत करो।","तौल देखो, पूरा सौ किलो है।","कल का पेमेंट बाकी है, आज दे देना।"]
        vs=[k.create(p,voice=v,speed=s,lang="hi")[0] for i,p in enumerate(P) for v,s in(("hm_omega",.95+i*.02),("hm_psi",1.05),("hf_beta",1.0))]; L=40*SR; c=np.zeros((L,2))
        for i in range(90):
            v=resample_poly(vs[i%len(vs)].astype(float),2*int(100*R.uniform(.92,1.1)),100); v=filt(v,[260,R.uniform(1300,2600)],"band"); s=int(R.uniform(0,L)); p=R.uniform(0,1); g=R.uniform(.2,1)**2
            idx=(s+np.arange(len(v)))%L; np.add.at(c[:,0],idx,v*g*(1-p)); np.add.at(c[:,1],idx,v*g*p)
        c/=np.abs(c).max(); sf.write(f,c*.9,SR)
    c,_=sf.read(f); c=np.tile(c,(5,1))[:N]; lv=env((cut.late(0),.2),(cut.late(4),.2),(cut.late(9.3),.2),(cut.late(10.5),.12),(cut.late(18),.2),(cut.late(19.3),0),(cut.late(140.2),0),(cut.late(142),.07),(cut.late(147),.08),(cut.late(152),.1),(cut.late(156),.2)); b+=c*lv[:,None]
    air=filt(R.normal(size=N),[120,900],"band")*.02; b+=(air*env((cut.late(0),1),(cut.late(18.5),1),(cut.late(19.5),0),(cut.late(140),0),(cut.late(142),1),(cut.late(156),1)))[:,None]
    t=np.arange(N)/SR; e=filt(np.sign(np.sin(2*np.pi*np.cumsum(27+9*np.exp(-((t-3)/2.6)**2))/SR))+.6*R.normal(size=N),170,"low")*env((cut.late(0),0),(cut.late(1),.5),(cut.late(4.5),1),(cut.late(7),.55),(cut.late(9),.1),(cut.late(9.5),0),(cut.late(156),0))*.16; b+=np.stack([e*env((cut.late(0),1.2),(cut.late(6),.8),(cut.late(156),.8)),e*env((cut.late(0),.4),(cut.late(6),.8),(cut.late(156),.8))],1)
    for s in(3.3,3.6): tt=T(.28); add(b,(np.sign(np.sin(2*np.pi*349*tt))+np.sign(np.sin(2*np.pi*440*tt)))*np.minimum(1,tt/.02)*np.minimum(1,(.28-tt)/.05)*.02,s,1,-.5)
    for i in range(16): s=R.uniform(.5,5); tt=T(.07); add(b,np.sin(2*np.pi*(R.uniform(2900,3700)+1800*np.sin(tt*90))*tt)*np.sin(np.pi*tt/.07)*.02,s,1,R.uniform(-.8,.8))
    return b
BPM=97; UP=1.08
def music():
    """Two versions of the same track lie on top of each other: with the lead melody between the spoken lines, without it under them."""
    out=[]
    for n in("Vadodora","Vadodora Chill Mix"):
        r=subprocess.run([cut.FF,"-loglevel","error","-i",f"{H}/audio/music/{n}.mp3","-af",f"atempo={UP}","-ar",str(SR),"-ac","2","-f","f32le","-"],capture_output=True).stdout; x=np.frombuffer(r,np.float32).reshape(-1,2).astype(float)
        bar=240/BPM/UP; t0=2.531/UP; a=int(t0*SR); b=int((t0+50*bar)*SR); c=int((t0+54*bar)*SR); f=int(.03*SR); h=x[a:b+f].copy(); g=x[c:].copy(); w=np.linspace(0,1,f)[:,None]
        h[-f:]=h[-f:]*(1-w)+g[:f]*w; x=np.concatenate([h,g[f:]])[:N]; out.append(x/np.sqrt((x[:60*SR]**2).mean())*.13)
    return out
def main():
    dur=json.loads(open(H+"/assets/data.js").read()[12:-1])["dur"]; v=np.zeros(N); talk=np.zeros(N)
    for k,t in cut.VO.items():
        x,sr=sf.read(f"{H}/audio/vo/{k}.wav"); x=resample_poly(x,2,1); x=filt(x,80,"high"); x=x+.22*filt(x,[2300,6200],"band"); x=x/np.sqrt((x[np.abs(x)>.02]**2).mean())*.14
        if k=="note": x=filt(x,[190,5200],"band")*1.15
        i=int(t*SR); v[i:i+len(x)]+=x; talk[max(0,i-int(.12*SR)):i+len(x)+int(.1*SR)]=1
    k=int(.22*SR); talk=np.convolve(np.pad(talk,(k,k),"edge"),np.ones(k)/k,"same")[k:-k]
    mel,bed=music(); m=mel*(1-talk)[:,None]*.95+bed*(talk)[:,None]; low=np.stack([filt(m[:,c],320,"low",4) for c in(0,1)],1)
    # The music steps back for the fraud moment and for the voice message, then comes back full.
    calm=env((cut.late(0),0),(cut.late(85.6),0),(cut.late(86.3),1),(cut.late(90.6),1),(cut.late(91.2),0),(cut.late(101.9),0),(cut.late(102.7),1),(cut.late(109.2),1),(cut.late(110.0),0),(cut.LEN,0)); lv=env((cut.late(0),.5),(cut.late(1.0),.8),(cut.late(9.3),.9),(cut.late(17.5),1),(cut.late(19.3),1.1),(cut.late(140),1),(cut.late(150),1.05),(cut.late(152.3),.95),(cut.late(155.2),.0),(cut.late(156),0))
    m=(m*(1-calm)[:,None]+low*1.1*calm[:,None]*.6)*lv[:,None]; m*=(1-.66*talk)[:,None]
    a=ambience(); f=np.zeros((N,2)); d=json.loads(open(H+"/assets/data.js").read()[12:-1])
    for t,q in cut.SFX: add(f,fx(q),t,.62)
    for x in d["taps"]:
        if x[0]>24: add(f,fx("soft" if len(x)>3 else "tap"),x[0],.55)
    for i,t in enumerate(CHAOS): add(f,fx("ping" if i%3 else "buzz"),t,.45+.03*i,R.uniform(-.7,.7))
    for t in(24.4,26.0,32.6,39.0,53.4,73.4,97.0,116.4,123.6,140.2,148.2): add(f,fx("whoosh"),cut.late(t)-.35,.42)
    for t in(128.5,141.5): add(f,fx("whoosh"),t-.35,.42)
    f=verb(f,.14); v2=np.stack([v,v],1)+.035*np.stack([fftconvolve(v,ir[:,c])[:N] for c in(0,1)],1)
    def out(x,name): sf.write("/tmp/gaddi_mix.wav",np.tanh(x),SR); subprocess.run([cut.FF,"-y","-loglevel","error","-i","/tmp/gaddi_mix.wav","-af","loudnorm=I=-14:TP=-1.2:LRA=9","-ar","48000",H+"/assets/"+name],check=True)
    out(v2*1.25+m+a*(1-.4*talk)[:,None]+f*(1-.2*talk)[:,None],"mix.wav")
    r=lambda x,w:20*np.log10(np.sqrt((x[w]**2).mean())+1e-9); w=talk>.95; print("voice above music, dB:",round(r(v2*1.25,w)-r(m,w),1),"| music between lines vs under:",round(r(m,talk<.05)-r(m,w),1))
    out((mel*.95*lv[:,None]*(1-calm*.6)[:,None])+a+f,"music_only.wav")
CHAOS=[10.35,10.7,11.0,11.35,11.7,12.3,12.9,13.6,14.6,15.4,16.0]
if __name__=="__main__": main()
