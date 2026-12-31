"""Mixes the voice, music, market sound and effects into assets/mix.wav. Music: "Vadodora" by Kevin MacLeod (incompetech.com), CC BY 4.0, cut and sped up by 8%."""
import numpy as np,soundfile as sf,json,os,subprocess
from scipy.signal import butter,sosfilt,fftconvolve,resample_poly
import cut
from cut import V,E,W,LEN
H=cut.H; SR=48000; N=int(LEN*SR); R=np.random.default_rng(7); T=lambda d:np.arange(int(d*SR))/SR; hz=lambda m:440*2**((m-69)/12)
def filt(x,f,kind,o=2): return sosfilt(butter(o,f,kind,fs=SR,output="sos"),x)
def env(*p): t,v=zip(*p); return np.interp(np.arange(N)/SR,t,v)
def add(b,x,t,g=1,pan=0):
    i=int(t*SR); x=x[:max(0,N-i)]
    if i>=0 and len(x): b[i:i+len(x),0]+=x*g*np.cos((pan+1)*np.pi/4)*1.2; b[i:i+len(x),1]+=x*g*np.sin((pan+1)*np.pi/4)*1.2
def thud(g,d=1.4): t=T(d); return (np.sin(2*np.pi*np.cumsum(58+100*np.exp(-t*34))/SR)*np.exp(-t*9)*.8+filt(R.normal(size=len(t)),900,"low")*np.exp(-t*46)*.9)*g*.75
def fx(k):
    if k=="tap": t=T(.1); return filt(R.normal(size=len(t)),[900,3800],"band")*np.exp(-t*85)*.32
    if k=="slide": t=T(.7); return filt(R.normal(size=len(t)),[400,2200],"band")*np.sin(np.pi*t/.7)**2*.16
    if k=="paper": t=T(.62); x=R.normal(size=len(t)); g=np.repeat(R.uniform(.25,1,size=63),int(.01*SR))[:len(t)]; return filt(x,[1500,8500],"band")*np.convolve(g,np.ones(240)/240,"same")*np.sin(np.pi*t/.62)**1.3*.34
    if k=="whoosh": t=T(.9); return filt(R.normal(size=len(t)),[260,2600],"band")*np.sin(np.pi*t/.9)**2*.3
    if k=="pen": t=T(.5); return filt(R.normal(size=len(t)),[2200,6500],"band")*(.6+.4*np.sin(2*np.pi*13*t))*np.sin(np.pi*t/.5)**.6*.12
    if k=="scan": t=T(1.3); return filt(R.normal(size=len(t)),[2500,7000],"band")*np.sin(np.pi*t/1.3)*.035+np.sin(2*np.pi*(320+260*t)*t)*np.sin(np.pi*t/1.3)*.022
    if k=="hold": t=T(3); return np.pad(thud(1.35),(0,3*SR-int(1.4*SR)))+np.sin(2*np.pi*np.cumsum(43+24*np.exp(-t*7))/SR)*np.exp(-t*1.5)*.5
    if k=="block": return np.concatenate([thud(1.5),np.zeros(1)])
    if k=="pay": t=T(1.8); return np.pad(thud(.7),(0,len(t)-int(1.4*SR)))+sum(np.sin(2*np.pi*hz(m)*t)*np.exp(-np.maximum(0,t-i*.09)*3.4)*(t>i*.09) for i,m in enumerate([62,66,69,74]))*.075
    if k=="brick": return filt(R.normal(size=len(T(.16))),[180,1500],"band")*np.exp(-T(.16)*38)*.45
    if k=="ring": t=T(1.5); return filt((np.sin(2*np.pi*400*t)+np.sin(2*np.pi*450*t))*((t%1.5<.4)|((t%1.5>.6)&(t%1.5<1.0))),[300,3000],"band")*.06
ir=np.stack([filt(R.normal(size=int(2.0*SR)),[250,5200],"band")*np.exp(-T(2.0)*2.9) for _ in(0,1)],1); ir/=np.sqrt((ir**2).sum(0))
verb=lambda b,w:b+w*np.stack([fftconvolve(b[:,c],ir[:,c])[:N] for c in(0,1)],1)
DAYS=[V("d1",-.95)]+[V(k,-.6) for k in("m1","t1","w1","h1","f1","s2","q1","n1")]
SFX=[(.05,"whoosh"),(.45,"paper"),(V("a2",-.45),"slide"),(W("a3",1),"pen"),(W("a3",14),"pen"),(V("b1",-.85),"paper"),(V("c1",-.6),"whoosh"),(V("c1",-.1),"hold")]+[(t-.5,"paper") for t in DAYS]+[(V("d3",.9),"scan"),(V("m1",.4),"scan"),(V("t1",.35),"scan"),(V("w1",.35),"scan"),(V("h1",.35),"scan"),
(V("m4",.1),"hold"),(V("t2",.08),"block"),(V("w2",1.33),"hold"),(W("h1",4,.21),"pay"),(W("f1",5,.21),"hold"),(V("s3",.23),"hold"),(W("w5",5,.4),"ring"),(V("w6",.35),"block"),(V("h2",4.6),"pay"),(V("x1",-.55),"whoosh"),(V("r1",-.45),"paper"),(V("e1",-.55),"whoosh"),(V("z1",-.6),"whoosh"),(V("z2",-.55),"whoosh"),(V("z2",0),"pay"),(V("x2",.7),"brick"),(V("x2",1.6),"brick")]+[(V("x1",-.55)+.75+r*.07,"brick") for r in range(13)]
def music():
    out=[]; UP=1.08; bar=240/97/UP
    for n in("Vadodora","Vadodora Chill Mix"):
        r=subprocess.run([cut.FF,"-loglevel","error","-i",f"{H}/audio/music/{n}.mp3","-af",f"atempo={UP}","-ar",str(SR),"-ac","2","-f","f32le","-"],capture_output=True).stdout; x=np.frombuffer(r,np.float32).reshape(-1,2).astype(float); t0=2.531/UP; f=int(.03*SR); w=np.linspace(0,1,f)[:,None]
        # Bars 0 to 50, back to bar 8 for as long as needed, then the track's own ending.
        at=lambda b:int((t0+b*bar)*SR); tail=x[at(54):]; need=N-len(tail)-int(0*SR); y=x[at(0):at(50)+f].copy()
        def join(a,b): a=a.copy(); a[-f:]=a[-f:]*(1-w)+b[:f]*w; return np.concatenate([a,b[f:]])
        extra=max(0,int(np.ceil((need-(at(50)-at(0)))/((bar)*SR)))); 
        while extra>0: k=min(extra,40); y=join(y,x[at(10):at(10+k)+f]); extra-=k
        y=join(y,tail); y=y[max(0,len(y)-N):] if len(y)>N else np.pad(y,((0,N-len(y)),(0,0))); out.append(y/np.sqrt((y[:60*SR]**2).mean())*.13)
    return out
def ambience():
    c,_=sf.read(H+"/audio/crowd.wav"); c=np.tile(c,(8,1))[:N]; o=V("c1",-.6); z=V("z1",-.6); lv=env((0,.10),(V("b1",-.5),.10),(V("b1"),.24),(V("b2"),.22),(o,.12),(o+.5,0),(z,0),(z+1,.09),(LEN-4,.07),(LEN,0)); air=filt(R.normal(size=N),[120,900],"band")*.02
    return c*lv[:,None]+(air*env((0,1),(o,1),(o+.6,0),(z,0),(z+1,1),(LEN,0)))[:,None]
if __name__=="__main__":
    v=np.zeros(N); talk=np.zeros(N)
    for k,t in cut.AT.items():
        x,sr=sf.read(f"{H}/audio/vo/{k}.wav"); x=resample_poly(x,SR//np.gcd(SR,sr),sr//np.gcd(SR,sr)); x=filt(x,80,"high"); x=x+.2*filt(x,[2300,6200],"band"); x=x/np.sqrt((x[np.abs(x)>.02]**2).mean())*.14
        if k=="s1": x=filt(x,[320,3200],"band")*1.25
        i=int(t*SR); x=x[:N-i]; v[i:i+len(x)]+=x; talk[max(0,i-int(.12*SR)):i+len(x)+int(.1*SR)]=1
    k=int(.22*SR); talk=np.convolve(np.pad(talk,(k,k),"edge"),np.ones(k)/k,"same")[k:-k]; mel,bed=music(); m=mel*(1-talk)[:,None]*.9+bed*talk[:,None]; low=np.stack([filt(m[:,c],320,"low",4) for c in(0,1)],1)
    # The music holds its breath when the viewer is asked to decide, and for the changed bank account. It opens when the name appears.
    calm=env((0,1),(V("c1",-.6),1),(V("c1",-.1),0),(W("w1",8,-.3),0),(W("w1",8,.1),1),(V("w5",-.5),1),(V("w5",.3),0),(LEN,0)); lv=env((0,.55),(V("a4"),.8),(V("b1"),.8),(V("c1",-.2),1.1),(V("d1"),.85),(V("x1"),.85),(V("e1"),1.05),(V("z1"),.95),(V("z2"),1.15),(LEN-2.2,.9),(LEN,0))
    m=(m*(1-calm)[:,None]+low*.75*calm[:,None])*lv[:,None]*(1-.7*talk)[:,None]; a=ambience(); f=np.zeros((N,2)); d=json.loads(open(H+"/assets/data.js").read()[12:-1])
    for t,q in SFX: add(f,fx(q),t,.6)
    for x in d["taps"]+d["tapsG"]: add(f,fx("slide" if len(x)>3 else "tap"),x[0],.6)
    f=verb(f,.12); v2=np.stack([v,v],1)+.03*np.stack([fftconvolve(v,ir[:,c])[:N] for c in(0,1)],1); x=v2*1.25+m+a*(1-.4*talk)[:,None]+f*(1-.25*talk)[:,None]
    sf.write("/tmp/gp_mix.wav",np.tanh(x),SR); subprocess.run([cut.FF,"-y","-loglevel","error","-i","/tmp/gp_mix.wav","-af","loudnorm=I=-15:TP=-1.5:LRA=9","-ar","48000",H+"/assets/mix.wav"],check=True)
    r=lambda x,w:20*np.log10(np.sqrt((x[w]**2).mean())+1e-9); w=talk>.95; print("voice above music, dB:",round(r(v2*1.25,w)-r(m,w),1),"| voice above everything else:",round(r(v2*1.25,w)-r(m+a*.6+f*.75,w),1),"| peak",round(float(np.abs(x).max()),2))
