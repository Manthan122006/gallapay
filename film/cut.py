"""The edit. Times are seconds in the film. Writes assets/screen.mp4 (the app, cut to the voice), assets/data.js, captions and timing for audio.py."""
import json,subprocess,os,re,glob
H=os.path.dirname(os.path.abspath(__file__)); FF=H+"/node_modules/ffmpeg-static/ffmpeg"; A,B,D=5.2,30.5,13  # added later: the trader or broker choice, then Scan to pay (D) with the broker's day after it
late=lambda t:round(t+(A if t>=26 else 0)+(B if t>=123.1 else 0),3)  # moves everything planned before they existed
LEN=late(156); S0=19.9
VO=dict(a1=1.2,a2=5.3,b1=10.3,b2=15.2,c1=20.5,d1=26.8,e1=33.4,e2=40.0,w1=48.0,f1=54.4,f2=61.6,f3=68.0,g1=75.0,g2=79.3,g3=85.0,g4=91.4,r1=97.9,note=102.9,r2=110.2,r3=117.3,h1=124.4,h2=134.6,i1=141.9,j1=149.3)
T=lambda c,n=0:json.load(open(f"{H}/clips/{c}.json"))["taps"][n][0]

VO={k:late(t) for k,t in VO.items()}; VO.update(ro=24.6,q1=129.1,k1=129.3+D,k2=136.0+D,k3=141.4+D)
# (film time, clip, from, to): plays at natural speed, then holds its last frame until the next cut.
CUT=[(19.9,"login",0,.1),(26.3,"deal",0,.2),(29.9,"deal",.9,4.1),(33.2,"deal",4.1,5.0),(35.4,"deal",5.9,8.0),(39.7,"deal",8.2,9.8),(43.4,"deal",12.2,14.45),(46.9,"deal",14.45,16.2),(49.4,"sendslip",T("sendslip")-.4,T("sendslip")+.3),
(54.0,"good",1.5,4.4),(56.9,"good",5.7,8.1),(59.5,"good",8.1,9.7),(64.0,"good",9.7,11.2),(66.9,"good",13.7,15.2),(68.4,"good",18.7,20.5),(70.4,"upi",.9,2.3),
(74.0,"dup",3.2,4.2),(75.0,"dup",5.5,6.4),(75.9,"dup",9.1,10.5),(78.6,"changed",3.2,4.5),(79.9,"changed",5.5,7.2),(81.8,"changed",7.2,8.6),(87.4,"changed",9.3,10.8),(90.8,"verify",.5,2.2),
(97.4,"remind",T("remind")-.15,T("remind")+1.0),(99.8,"remind",T("remind",1)-.15,T("remind",1)+1.1),(102.2,"remind",T("remind",2)-.3,T("remind",2)+.8),(110.4,"remind",T("remind",3)-.3,T("remind",3)+.3),
(112.75,"tongues",T("tongues")-.3,T("tongues")+.55),(113.65,"tongues",T("tongues",1)-.3,T("tongues",1)+.55),(114.7,"tongues",T("tongues",2)-.3,T("tongues",2)+.7),
(117.0,"sendslip",T("sendslip")-.5,T("sendslip")+.3),(118.0,"invoice",T("invoice")-.3,T("invoice")+.4),(118.95,"rates",T("rates")-.25,T("rates")+1.2),
(124.0,"many",6.2,8.1),(126.0,"reports",.8,4.0),(127.1,"party",.8,4.4),(128.7,"backup",.75,3.0),(130.95,"excel",.6,2.25),(132.7,"audit",.8,3.9),(133.5,"langset",0,3.5),(134.3,"munim",0,.5)]
S1=late(140.4)
CUT=sorted([(late(c[0]),*c[1:]) for c in CUT]+[(24.1,"role",.2,6.2),(128.5,"scanpay",0,.1),(130.5,"scanpay",.4,2.45),(135.9,"gotpaid",1.2,5.2)]+[(t+D,*c) for t,*c in [(128.5,"bsauda",0,.1),(129.6,"bsauda",.5,2.0),(130.6,"bsauda",2.6,4.6),(132.5,"bsauda",5.2,6.4),(135.2,"bmatch",.5,2.15),(140.9,"bremind",.3,1.9),(143.4,"bremind",2.0,3.55)]])
SFX=[(late(t),k) for t,k in [(19.5,"whoosh"),(45.2,"warn"),(50.9,"ping"),(57.1,"scan"),(65.0,"pay"),(69.9,"pay2"),(76.4,"block"),(80.0,"scan"),(88.2,"hold"),(111.6,"ping"),(117.9,"ping"),(118.7,"ping"),(119.8,"ping"),(149.2,"bell")]]+[(131.2,"ping"),(137.75,"pay2"),(132.8+D,"pay2"),(137.0+D,"ping")]
def main():
    d=json.load(open(H+"/audio/vo/durations.json")); script={l["id"]:l["en"] for l in json.load(open(H+"/script.json"))}; script["note"]="“Patil Traders, ₹62,000 has been pending for many days. Please pay today.”"; os.makedirs("/tmp/gaddiseg",exist_ok=True); taps=[]; parts=[]
    n=0
    def seg(i,at,nxt,clip,a,b):
        L=round((nxt-at)*30); f=f"/tmp/gaddiseg/{i:02d}.mp4"
        subprocess.run([FF,"-y","-loglevel","error","-ss",str(a),"-t",str(b-a),"-i",f"{H}/clips/{clip}.mp4","-vf",f"tpad=stop_mode=clone:stop_duration=30,fps=30","-frames:v",str(L),"-c:v","libx264","-crf","12","-preset","veryfast","-pix_fmt","yuv420p","-g","15",f],check=True); return f
    from concurrent.futures import ThreadPoolExecutor as T
    jobs=[(i,c[0],(CUT[i+1][0] if i+1<len(CUT) else S1),*c[1:]) for i,c in enumerate(CUT)]
    with T(5) as e: parts=list(e.map(lambda j:seg(*j),jobs))
    for at,clip,a,b in CUT:
        for x in json.load(open(f"{H}/clips/{clip}.json"))["taps"]:
            if a<=x[0]<b: taps.append([round(at+x[0]-a,3),x[1],x[2]-48]+x[3:])
    open("/tmp/gaddiseg/l.txt","w").write("".join(f"file '{p}'\n" for p in parts)); subprocess.run([FF,"-y","-loglevel","error","-f","concat","-safe","0","-i","/tmp/gaddiseg/l.txt","-c","copy",H+"/assets/screen.mp4"],check=True)
    cap=[]
    for k,at in VO.items():
        txt=script[k]; m=[]
        for x in re.findall(r"[^.?!]+[.?!]+",txt):
            x=x.strip()
            if len(x)>88 and "," in x:  # break a long sentence at the comma or colon nearest its middle
                c=min((q.end() for q in re.finditer(r"[,:] ",x)),key=lambda q:abs(q-len(x)/2)); m+=[x[:c].strip(),x[c:].strip()]
            elif m and len(m[-1])+len(x)<46 and m[-1][-1] in ".?!": m[-1]+=" "+x
            else: m.append(x)
        tot=sum(len(b)+5 for b in m); t=at
        for b in m: q=d[k]*(len(b)+5)/tot; cap.append([round(t,2),round(t+q,2),b]); t+=q
    cap.sort()  # lines added later sit at the end of the script
    for a,b in zip(cap,cap[1:]): a[1]=min(a[1]+.25,b[0])
    f=lambda x:"%02d:%02d:%02d,%03d"%(x//3600,x//60%60,x%60,round(x%1*1000)%1000)
    open(H+"/captions.srt","w").write("".join(f"{i+1}\n{f(a)} --> {f(b)}\n{t}\n\n" for i,(a,b,t) in enumerate(cap)))
    import wave,array
    w=wave.open(H+"/audio/vo/note.wav"); a=array.array("h",w.readframes(w.getnframes())); n=len(a)//44; env=[max(abs(v) for v in a[i*n:(i+1)*n]) for i in range(44)]; m=max(env); env=[round(v/m,2) for v in env]
    open(H+"/assets/data.js","w").write("window.FILM="+json.dumps(dict(taps=taps,caps=cap,vo=VO,dur=d,env=env),ensure_ascii=False)+";")
    for k,t in VO.items():
        nx=min([x for x in VO.values() if x>t]+[LEN]); print(k,t,"ends",round(t+d[k],1),"gap",round(nx-t-d[k],1),"" if nx-t-d[k]>.25 else "  <<< TIGHT")
if __name__=="__main__": main()
