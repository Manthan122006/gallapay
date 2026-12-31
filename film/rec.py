"""Records the real app. python3 rec.py <clip> step step ...   Steps: tap= type= pin= slide= down[=px] up[=px] wait= back shot=
Frames come from the device at ~60 a second and are written as 30 fps video; pauses longer than GAP are shortened (nothing else is changed)."""
import subprocess,sys,re,time,json,gzip,os,glob,shutil,threading,xml.etree.ElementTree as ET
import numpy as np
A=[os.path.expanduser("~/Library/Android/sdk/platform-tools/adb"),"-s","127.0.0.1:5565"]; D="/data/local/tmp/f"; H=os.path.dirname(os.path.abspath(__file__)); FF=os.environ["FFMPEG"]; RAW=os.environ.get("RAW","/tmp/gp_raw"); TOP=0; GAP=float(os.environ.get("GAP","0.9"))
def sh(c): return subprocess.run(A+["shell",c],capture_output=True,text=True).stdout
def nodes():
    for _ in range(5):
        x=subprocess.run(A+["exec-out","uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml"],capture_output=True).stdout.decode("utf8","ignore")
        try: return [(n.get("text") or n.get("content-desc") or "",list(map(int,re.findall(r"\d+",n.get("bounds"))))) for n in ET.fromstring(x).iter("node")]
        except Exception: time.sleep(.3)
    return []
def show(): return " | ".join(t.replace("\n"," / ") for t,b in nodes() if t and b[3]>b[1])
taps=[]
def now(): return int(sh("date +%s%N"))/1e9
def find(t,k=0):
    ns=[x for x in nodes() if x[1][3]>x[1][1]]; m=[x for x in ns if x[0]==t] or [x for x in ns if t.lower() in x[0].lower()]; return m[k][1] if len(m)>k else None
def drag(dy,ms=520): y=1500 if dy>0 else 800; sh(f"input swipe 540 {y} 540 {y-dy} {ms}"); time.sleep(.5)
def press(x,y):
    s=sh(f"date +%s%N; input swipe {x} {y} {x} {y} 70"); taps.append([int(s.split()[0])/1e9+.05,x,y]); 
def tap(t,k=0):
    b=find(t,k)
    for _ in range(5):
        if b: break
        drag(500); b=find(t,k)
    if not b: raise SystemExit(f"NOT FOUND: {t}\n{show()}")
    press((b[0]+b[2])//2,(b[1]+b[3])//2); time.sleep(.5)
def step(c):
    k,_,v=c.partition("=")
    if k=="tap":
        n=0
        if "#" in v: v,n=v.rsplit("#",1)
        tap(v,int(n))
    elif k=="type":
        for w in re.findall(r"\S+\s*",v): sh("input text '"+w.replace(" ","%s")+"'")
    elif k=="pin":
        at={}
        for _ in range(8):
            at={t:b for t,b in nodes() if len(t)==1 and t.isdigit()}
            if len(at)>=10: break
            time.sleep(.4)
        for d in v: b=at[d]; press((b[0]+b[2])//2,(b[1]+b[3])//2)
        time.sleep(1.6)
    elif k=="slide":
        b=find(v); 
        if not b: raise SystemExit("NO SLIDER "+v+"\n"+show())
        y=(b[1]+b[3])//2; taps.append([now(),95,y,1010,.65]); sh(f"input swipe 95 {y} 1020 {y} 650"); time.sleep(1.2)
    elif k=="down": drag(int(v or 600))
    elif k=="up": drag(-int(v or 600))
    elif k=="wait": time.sleep(float(v))
    elif k=="back": sh("input keyevent 4"); time.sleep(.7)
    elif k=="show": print(show()[:1500])
    elif k=="shot": open(os.environ["S"]+f"/shots/{v}.png","wb").write(subprocess.run(A+["exec-out","screencap -p"],capture_output=True).stdout)
    elif k=="sh": sh(v)
def record(name,steps):
    sh(f"rm -rf {D}; mkdir -p {D}; touch {D}/on"); loop=f"cd {D}; for k in 1 2 3 4; do (while [ -e on ]; do t=$(date +%s%N); screencap | gzip -1 > $t.gz; done) & done; wait"
    p=subprocess.Popen(A+["shell",loop]); time.sleep(.5)
    try:
        for s in steps: step(s)
        time.sleep(.6)
    finally: sh(f"rm -f {D}/on"); p.wait(timeout=15)
    raw=f"{RAW}/{name}"; shutil.rmtree(raw,ignore_errors=True); subprocess.run(A+["pull",D,raw],capture_output=True); build(name)
def build(name):
    raw=f"{RAW}/{name}"; json.dump(taps,open(raw+"/taps.json","w")) if taps else None; tp=json.load(open(raw+"/taps.json")) if os.path.exists(raw+"/taps.json") else []
    fs=sorted(glob.glob(raw+"/*.gz")); t=np.array([int(os.path.basename(f)[:-3])/1e9 for f in fs]); good=[]; last=None; changed=[]
    def load(f):
        try: d=gzip.open(f).read()
        except Exception: return None
        return np.frombuffer(d,np.uint8,offset=16).reshape(2340,1080,4) if len(d)==10108816 else None
    from concurrent.futures import ThreadPoolExecutor as T
    with T(8) as e: small=list(e.map(lambda f:(lambda a:None if a is None else a[TOP::8,::8,:3].copy())(load(f)),fs))
    ok=[i for i,s in enumerate(small) if s is not None]; t=t[ok]; small=[small[i] for i in ok]; fs=[fs[i] for i in ok]
    act=[t[0]]+[t[i] for i in range(1,len(t)) if np.abs(small[i].astype(int)-small[i-1]).max()>24]+[x[0] for x in tp]+[t[-1]]; act=sorted(a for a in act if t[0]<=a<=t[-1])
    # Keep real time, but cut the dead middle out of long pauses.
    keep=[]; s=act[0]
    for a,b in zip(act,act[1:]):
        if b-a>GAP: keep.append((s,a+GAP*.6)); s=b-GAP*.4
    keep.append((s,act[-1])); out=[]; o=0; newt=[]
    for a,b in keep:
        for x in tp:
            if a<=x[0]<=b: newt.append([round(o+x[0]-a,3)]+x[1:])
        out+=list(np.arange(a,b,1/30)); o+=len(np.arange(a,b,1/30))/30
    mp4=f"{H}/clips/{name}.mp4"; os.makedirs(H+"/clips",exist_ok=True)
    e=subprocess.Popen([FF,"-y","-loglevel","error","-f","rawvideo","-pix_fmt","rgba","-s",f"1080x{2340-TOP}","-r","30","-i","-","-c:v","libx264","-crf","12","-preset","veryfast","-pix_fmt","yuv420p","-g","15",mp4],stdin=subprocess.PIPE); li=-1; buf=None
    for x in out:
        i=int(np.clip(np.searchsorted(t,x+.004,"right")-1,0,len(t)-1))
        if i!=li: buf=load(fs[i])[TOP:].tobytes(); li=i
        e.stdin.write(buf)
    e.stdin.close(); e.wait(); json.dump(dict(dur=round(len(out)/30,2),taps=newt),open(f"{H}/clips/{name}.json","w"))
    print(name,"device fps",round(len(t)/(t[-1]-t[0])),"real",round(t[-1]-t[0],1),"-> film",round(len(out)/30,1),"s, taps",len(newt))
if __name__=="__main__":
    if sys.argv[1]=="do": [step(s) for s in sys.argv[2:]]
    elif sys.argv[1]=="build": [build(n) for n in sys.argv[2:]]
    else: record(sys.argv[1],sys.argv[2:])
