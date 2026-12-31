"""The edit. Everything hangs on the spoken lines in script.py: V("m4") is when line m4 starts, E("m4") when it ends.
Writes assets/screen.mp4 and assets/gaddi.mp4 (the app recordings, cut to the voice), assets/data.js and captions.srt."""
import json,subprocess,os,re
from concurrent.futures import ThreadPoolExecutor as T
import script
H=os.path.dirname(os.path.abspath(__file__)); FF=os.environ.get("FFMPEG","ffmpeg"); D=json.load(open(H+"/audio/vo/durations.json")); AT={}; t=0
for i,gap,*_ in script.LINES: t=round(t+gap,3); AT[i]=t; t=round(t+D[i],3)
LEN=round(t+script.TAIL,1); WORDS=json.load(open(H+"/audio/vo/words.json")) if os.path.exists(H+"/audio/vo/words.json") else {}; W=lambda k,n,o=0:AT[k]+o+(WORDS[k]["words"][n][1] if k in WORDS and n<len(WORDS[k]["words"]) else D[k]*n/len(next(l[2] for l in script.LINES if l[0]==k).split()))  # when word n of a line is spoken
V=lambda k,o=0:AT[k]+o; E=lambda k,o=0:AT[k]+D[k]+o
# (film time, clip, from, to): plays at natural speed, then holds its last frame until the next cut.
PAY=[(V("d1",-1.0),"home",0,.1),(W("d1",15),"home",.2,2.4),(V("d2",-.2),"plus",.5,2.57),(V("d3",-1.4),"hindi",2.3,2.6),(V("d3",-.9),"hindi",3.4,7.87),(V("d3",3.7),"hindi_b",.7,3.13),
(V("m1",-.7),"mon_a",.2,4.9),(V("m3",-.1),"mon_a",4.9,8.0),(V("m4",-.95),"mon_a",8.5,10.4),(V("m4",2.0),"mon_b",.6,3.6),(E("m5",-1.0),"mon_b",5.9,8.1),(V("o1",-.1),"mon_b",8.3,10.6),(V("m6",-.1),"mon_c",.6,4.47),
(V("t1",-.7),"tue",.4,4.5),(V("t2",-.9),"tue",6.9,9.7),(E("t2",.2),"tue_b",.8,3.83),
(V("w1",-.7),"wed",.4,5.0),(V("w2",-.6),"wed",7.0,8.6),(E("w2",.1),"wed",8.6,10.3),(W("w4",10,-.2),"mr_b",.7,3.2),(V("o2",-.1),"mr_b",4.5,6.9),(V("w5",-.3),"wed_c",.6,2.35),(W("w5",5,.1),"wed_c",2.35,3.9),(V("s1",-.2),"wed_c",3.9,5.0),(V("w6",-.1),"wed_c",5.0,6.67),
(V("h1",-.7),"thu",.4,2.8),(W("h1",4,-.62),"thu",7.0,9.5),(V("h2",-.2),"thu",11.0,12.3),(V("h2",1.1),"thu",15.0,16.4),(V("h2",2.4),"thu_b",4.5,9.0),
(V("f1",-.7),"fri",.4,2.3),(W("f1",5,-.52),"fri",4.9,6.4),(V("f2",0),"fri",6.4,8.6),
(V("s2",-.7),"sat",.4,2.2),(V("s2",1.2),"sat",4.9,6.9),(E("s2",.1),"sat",6.9,8.0),(V("s3",-.6),"sat",8.0,9.6),(W("s3",6,-.2),"sat",9.6,11.3),(V("s4",-.2),"money",2.3,5.73),
(V("q1",-.7),"ask",.2,2.3),(E("q2",-.1),"ask",2.3,3.67),(W("q3",5,-.4),"lang",.7,3.5),(E("q3",-.4),"mr",2.2,3.6),
(V("n1",-.4),"munim",4.4,6.23),(W("n1",9,-.1),"munim_b",.3,2.83),(V("n2",-.3),"log",2.2,7.2),(W("n2",12,.2),"pdf",.7,3.43)]
PEND=V("x1",-.5)
GAD=[(V("e1",-.6),"t_home",0,2.4),(W("e2",4),"deal",2.3,4.1),(W("e2",10,-.9),"deal",5.2,8.1),(V("e3",-.3),"deal",8.2,9.8),(W("e3",8),"remind",.3,3.6),(V("e4",-.4),"bsauda",.2,2.0),(W("e4",4,-.1),"bsauda",2.6,4.6),(W("e4",9,-.3),"bsauda",5.0,6.4),(W("e4",14,-.6),"bmatch",.2,2.15)]
GEND=V("z1",-.6)
def build(cuts,end,folder,out):
    tmp=f"/tmp/gp_{out}"; os.makedirs(tmp,exist_ok=True); taps=[]
    def seg(j):
        i,at,nxt,c,a,b=j; f=f"{tmp}/{i:02d}.mp4"; n=round(nxt*30)-round(at*30)
        if b-a>nxt-at+.4: print(f"  note: {c} {a}-{b} is cut short by {b-a-(nxt-at):.1f}s")
        subprocess.run([FF,"-y","-loglevel","error","-ss",str(a),"-t",str(b-a),"-i",f"{H}/{folder}/{c}.mp4","-vf","tpad=stop_mode=clone:stop_duration=30,fps=30","-frames:v",str(n),"-c:v","libx264","-crf","14","-preset","veryfast","-pix_fmt","yuv420p","-g","15",f],check=True); return f
    jobs=[(i,c[0],cuts[i+1][0] if i+1<len(cuts) else end,*c[1:]) for i,c in enumerate(cuts)]
    for x,y in zip(cuts,cuts[1:]): assert x[0]<y[0],(x,y)
    with T(4) as e: parts=list(e.map(seg,jobs))
    for i,at,nxt,c,a,b in jobs:
        for q in json.load(open(f"{H}/{folder}/{c}.json"))["taps"]:
            if a<=q[0]<b and at+q[0]-a<nxt: taps.append([round(at+q[0]-a,3)]+q[1:])
    open(tmp+"/l.txt","w").write("".join(f"file '{p}'\n" for p in parts)); subprocess.run([FF,"-y","-loglevel","error","-f","concat","-safe","0","-i",tmp+"/l.txt","-c","copy",f"{H}/assets/{out}.mp4"],check=True); return taps
def captions():
    cap=[]
    for i,_,_,txt,_ in script.LINES:
        m=[]
        for x in re.findall(r"[^.?!]+[.?!”:]+(?:\s|$)|[^.?!]+$",txt):
            x=x.strip()
            if len(x)>70 and "," in x: c=min((q.end() for q in re.finditer(r"[,:] ",x)),key=lambda q:abs(q-len(x)/2)); m+=[x[:c].strip(),x[c:].strip()]
            elif m and len(m[-1])+len(x)<54: m[-1]+=" "+x
            else: m.append(x)
        tot=sum(len(b)+5 for b in m); s=AT[i]
        for b in m: q=D[i]*(len(b)+5)/tot; cap.append([round(s,2),round(s+q,2),b]); s+=q
    for a,b in zip(cap,cap[1:]): a[1]=round(min(a[1]+.45,b[0]),2)
    cap[-1][1]+=.5; return cap
if __name__=="__main__":
    tp=build(PAY,PEND,"clips","screen"); tg=build(GAD,GEND,"clips_gaddi","gaddi"); cap=captions(); f=lambda x:"%02d:%02d:%02d,%03d"%(x//3600,x//60%60,x%60,round(x%1*1000)%1000)
    open(H+"/captions.srt","w").write("".join(f"{i+1}\n{f(a)} --> {f(b)}\n{t}\n\n" for i,(a,b,t) in enumerate(cap)))
    open(H+"/assets/data.js","w").write("window.FILM="+json.dumps(dict(len=LEN,at=AT,dur=D,w={l[0]:[round(W(l[0],n)-AT[l[0]],2) for n in range(len(l[2].split()))] for l in script.LINES},taps=tp,tapsG=tg,caps=cap,s0=round(PAY[0][0]*30)/30,s1=PEND,g0=round(GAD[0][0]*30)/30,g1=GEND),ensure_ascii=False)+";")
    p=H+"/index.html"; h=open(p).read()  # the page's own lengths follow the voice
    for a,b in [(r'(id="root"[^>]*data-duration=")[\d.]+',LEN),(r'(id="sound"[^>]*data-duration=")[\d.]+',LEN)]+[x for i,q,e in (("screen",PAY[0][0],PEND),("gaddi",GAD[0][0],GEND)) for x in ((rf'(id="{i}"[^>]*data-start=")[\d.]+',round(round(q*30)/30,3)),(rf'(id="{i}"[^>]*data-duration=")[\d.]+',round(round(e*30)/30-round(q*30)/30,3)))]: h,n=re.subn(a,lambda m:m[1]+str(b),h); assert n==1,a
    open(p,"w").write(h)
    print("film",LEN,"s =",f"{int(LEN//60)}:{LEN%60:04.1f}"," app from",round(PAY[0][0],2),"to",round(PEND,2)," gaddi from",round(GAD[0][0],2),"to",round(GEND,2))
