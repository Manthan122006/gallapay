"""Original soundtrack, made from nothing but maths and the narrator's voice model: market ambience, music, effects, then the mix."""
import numpy as np,soundfile as sf,json,os,subprocess,sys
from scipy.signal import butter,sosfilt,fftconvolve,resample_poly
import cut
H=os.path.dirname(os.path.abspath(__file__)); SR=48000; N=cut.LEN*SR; R=np.random.default_rng(7)
def filt(x,f,kind,o=2): return sosfilt(butter(o,f,kind,fs=SR,output="sos"),x)
def env(*p):
    t,v=zip(*p); return np.interp(np.arange(N)/SR,t,v)
def add(buf,x,t,g=1,pan=0):
    i=int(t*SR); 
    if i>=N: return
    x=x[:N-i]; buf[i:i+len(x),0]+=x*g*np.cos((pan+1)*np.pi/4)*1.2; buf[i:i+len(x),1]+=x*g*np.sin((pan+1)*np.pi/4)*1.2
T=lambda d:np.arange(int(d*SR))/SR
hz=lambda m:440*2**((m-69)/12)
def pluck(m,d=2.6,b=.5):
    f=hz(m); t=T(d); x=sum(np.sin(2*np.pi*f*k*(1+.0004*k*k)*t+k)*np.exp(-t*(1.5+k*1.1))/k**(1.35-b*.3) for k in range(1,9)); return x*np.minimum(1,t/.003)*.32+filt(R.normal(size=len(t)),3000,"high")*np.exp(-t*90)*.03
def pad(ms,d):
    t=T(d); x=sum(np.sin(2*np.pi*hz(m)*(1+dt)*t+p)*a for m in ms for dt,p,a in [(0,0,1),(.0022,1,.7),(-.0021,2,.7)]); x+=.35*sum(np.sin(4*np.pi*hz(m)*t+1) for m in ms); a=min(1.6,d/3); return x/len(ms)*np.minimum(1,t/a)*np.minimum(1,(d-t)/a)*.16
def tabla(k):
    if k=="ge": t=T(.5); return np.sin(2*np.pi*np.cumsum(78+52*np.exp(-t*16))/SR)*np.exp(-t*8)*.8
    if k=="na": t=T(.3); return (np.sin(2*np.pi*392*t)+.5*np.sin(2*np.pi*790*t))*np.exp(-t*20)*.22+filt(R.normal(size=len(t)),2500,"high")*np.exp(-t*75)*.12
    t=T(.12); return filt(R.normal(size=len(t)),[1200,5000],"band")*np.exp(-t*60)*.24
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
    c,_=sf.read(f); c=np.tile(c,(5,1))[:N]; lv=env((0,.2),(1.5,.3),(8,.36),(13,.2),(19.5,.22),(26,.32),(32.2,.36),(33.6,.0),(160.5,0),(163.5,.11),(170,.13),(174,.17),(178,.2)); b+=c*lv[:,None]
    air=filt(R.normal(size=N),[120,900],"band")*.02; b+=(air*env((0,1),(32.5,1),(33.6,0),(161,0),(164,1),(178,1)))[:,None]
    t=np.arange(N)/SR; e=filt(np.sign(np.sin(2*np.pi*np.cumsum(27+9*np.exp(-((t-3)/2.6)**2))/SR))+.6*R.normal(size=N),170,"low")*env((0,0),(1,.5),(4.5,1),(7,.55),(9,.1),(11,0),(178,0))*.22; b+=np.stack([e*env((0,1.2),(6,.8),(178,.8)),e*env((0,.4),(6,.8),(178,.8))],1)
    for s in(4.6,4.95): tt=T(.28); add(b,(np.sign(np.sin(2*np.pi*349*tt))+np.sign(np.sin(2*np.pi*440*tt)))*np.minimum(1,tt/.02)*np.minimum(1,(.28-tt)/.05)*.02,s,1,-.5)
    for i in range(26): s=R.uniform(1,12); tt=T(.07); add(b,np.sin(2*np.pi*(R.uniform(2900,3700)+1800*np.sin(tt*90))*tt)*np.sin(np.pi*tt/.07)*.02,s,1,R.uniform(-.8,.8))
    return b
def music():
    b=np.zeros((N,2)); bt=60/92; bar=4*bt; C=[[50,57,62,66],[47,54,59,62],[43,55,59,62],[45,57,61,64]]; pent=[62,64,66,69,71,74,76,78,81,83]; t0=34.35
    for s in np.arange(0,34,8.5): add(b,pad([38,50,57,62],10),s,.8)
    for s,m in[(1.2,69),(1.9,74),(2.6,71),(5.2,66),(6.6,69),(7.3,71),(8.9,74),(9.6,76),(11.6,71),(12.5,69),(14.4,66),(15.8,69),(17.4,64),(18.6,62)]: add(b,pluck(m),s,.5,R.uniform(-.4,.4))
    add(b,pad([38,45,50,53],7),19.5,.9); add(b,pad([38,45,51,56],7),25.8,1.1)
    for i,s in enumerate(np.arange(20,32.4,bt/(1))): add(b,tabla("ge"),s,.26+.022*i); add(b,tabla("ti"),s+bt/2,.2+.02*i,.3)
    t=T(2.0); add(b,filt(R.normal(size=len(t)),[500,6000],"band")*(t/2)**3*.22+np.sin(2*np.pi*np.cumsum(120+500*(t/2)**2)/SR)*(t/2)**2*.05,32.1)
    add(b,stamp(1.0,1.4),34.3,.8); g=lambda s:105<=s<111 or 111<=s<130 or s>=160.5
    for k in range(int((176-t0)/bar)+1):
        s=t0+k*bar; c=C[k%4]
        if s>173: break
        hold=116.8<s<125; quiet=110<s<130
        if not(119.2<s<122): add(b,pad(c,bar*1.35),s,.55 if hold else .95)
        if s<41 or hold: continue
        full=(50<s<104) or (130<s<159.5)
        for i in range(8):
            if R.random()<(.8 if full else .45) and not(quiet and i%2): add(b,pluck(pent[(c[0]+k*3+i*(2 if i%3 else 5))%10]-(0 if full else 0),1.8),s+i*bt/2+R.normal(0,.004),.2 if full else .24,R.uniform(-.5,.5))
        if not quiet: add(b,np.sin(2*np.pi*hz(c[0]-12)*T(bar*.9))*np.exp(-T(bar*.9)*.9)*.5,s,.55)
        if full:
            for i,h in enumerate(["ge","ti","na","ti","ge","ge","na","ti"]): add(b,tabla(h),s+i*bt/2,.34 if h!="ti" else .26,{"ge":-.1,"na":.2,"ti":.35}[h])
    for s,m in[(161.6,69),(162.3,71),(163.6,74),(165.2,78),(166.5,76),(167.6,74),(168.9,71),(170.2,69),(171.2,74),(171.2,62),(171.5,78),(171.8,81),(174.9,74),(176.1,69)]: add(b,pluck(m,3.2),s,.5,R.uniform(-.3,.3))
    add(b,pad([38,50,57,62],9.5),169,.9); return b
def main():
    m=verb(music(),.34); a=ambience(); f=np.zeros((N,2))
    for t,k in cut.SFX: add(f,fx(k),t,.62)
    d=json.loads(open(H+"/assets/data.js").read()[12:-1])
    for x in d["taps"]:
        if x[0]>42: add(f,fx("soft" if len(x)>3 else "tap"),x[0],.6)
    for i,t in enumerate([20.9,21.9,22.8,23.6,24.4,25.1,25.8,26.4,27.0,27.5,28.0,28.5,29.0,29.4,29.8,30.2]): add(f,fx("ping" if i%3 else "buzz"),t,.42+.02*i,R.uniform(-.7,.7))
    for t in(41.9,50.3,75.6,104.9,130.0,161.2,170.3): add(f,fx("whoosh"),t-.35,.5)
    f=verb(f,.16); v=np.zeros(N); dur=d["dur"]
    for k,t in cut.VO.items():
        x,sr=sf.read(f"{H}/audio/vo/{k}.wav"); x=resample_poly(x,2,1); x=filt(x,75,"high"); x=x/np.sqrt((x[np.abs(x)>.02]**2).mean())*.13; i=int(t*SR); v[i:i+len(x)]+=x
    e=np.abs(v); w=int(.02*SR); e=np.convolve(e,np.ones(w)/w,"same"); g=np.zeros(N); c=0.
    tgt=(e>.008).astype(float); from_=np.maximum.accumulate; k=int(.35*SR); tgt=np.convolve(np.pad(tgt,(k,k)),np.ones(k)/k,"same")[k:-k]; tgt=np.clip(tgt*2.2,0,1)
    duck=1-.56*tgt; v2=np.stack([v,v],1); v2=v2+.05*np.stack([fftconvolve(v,ir[:,c])[:N] for c in(0,1)],1)
    mix=v2*1.15+m*.62*duck[:,None]+a*(1-.35*tgt)[:,None]+f*(1-.25*tgt)[:,None]; mix=np.tanh(mix*1.05)
    # Loop: the last moments lead back into the first.
    n=int(.8*SR); mix[-n:]*=np.linspace(1,.75,n)[:,None]
    def out(x,name):
        sf.write("/tmp/gaddi_mix.wav",x,SR); subprocess.run([cut.FF,"-y","-loglevel","error","-i","/tmp/gaddi_mix.wav","-af","loudnorm=I=-15:TP=-1.2:LRA=11","-ar","48000",H+"/assets/"+name],check=True)
    out(mix,"mix.wav"); bed=m*.62+a+f; out(np.tanh(bed),"music_only.wav"); print("sound ready; peak",round(np.abs(mix).max(),2))
if __name__=="__main__": main()
