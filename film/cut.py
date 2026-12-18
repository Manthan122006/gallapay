"""The edit. Times are seconds in the film. Writes assets/screen.mp4 (the app, cut to the voice), assets/data.js, captions and timing for audio.py."""
import json,subprocess,os,re,glob
H=os.path.dirname(os.path.abspath(__file__)); FF=H+"/node_modules/ffmpeg-static/ffmpeg"; LEN=178; S0=34.0
VO=dict(a1=2.4,a2=7.2,a3=12.8,b1=20.4,b2=27.6,c1=34.6,d1=43.0,e1=50.7,e2=61.4,f1=76.0,f2=86.6,f3=96.4,g1=106.4,g2=111.4,g3=117.9,g4=124.6,h1=130.6,h2=140.4,h25=149.8,h3=155.4,i1=162.2,j1=171.6)
# (film time, clip, from, to): plays at natural speed, then holds its last frame until the next cut.
CUT=[(34.0,"login",0,.1),(39.9,"login",.35,2.3),(42.0,"deal",0,.2),(45.6,"deal",.9,4.1),(51.0,"deal",4.1,5.0),(53.0,"deal",5.9,8.0),(61.0,"deal",8.2,9.8),(66.8,"deal",12.2,14.45),(72.6,"deal",14.45,16.4),
(76.0,"good",1.5,4.4),(79.0,"good",5.7,8.1),(82.0,"good",8.1,9.7),(92.2,"good",9.7,11.2),(95.8,"good",13.7,15.2),(97.4,"good",18.7,20.5),(99.9,"upi",.9,2.3),
(105.2,"dup",3.2,4.5),(106.5,"dup",5.5,6.9),(107.9,"dup",9.1,10.5),(111.0,"changed",3.2,4.5),(112.3,"changed",5.5,7.2),(114.2,"changed",7.2,8.6),(119.9,"changed",9.3,10.8),(124.2,"verify",.5,2.2),
(130.3,"compare",0.81,2.15),(134.6,"stock",0.81,2.12),(136.9,"dues",0.81,2.12),(139.0,"reply",0.81,2.12),(140.6,"dalali",0.81,2.15),(142.0,"reports",0.81,4.08),(143.9,"party",0.81,4.52),(146.2,"audit",0.81,3.92),(149.7,"login",2.75,3.4),(155.2,"langset",0,3.5)]
S1=161.5
SFX=[(39.95,"key"),(40.1,"key"),(40.25,"key"),(40.4,"key"),(40.55,"key"),(40.7,"key"),(33.6,"whoosh"),(69.0,"warn"),(79.3,"scan"),(93.0,"pay"),(98.9,"pay2"),(108.5,"block"),(112.6,"scan"),(120.6,"hold"),(171.2,"bell")]
def main():
    d=json.load(open(H+"/audio/vo/durations.json")); script={l["id"]:l["text"] for l in json.load(open(H+"/script.json"))}; os.makedirs("/tmp/gaddiseg",exist_ok=True); taps=[]; parts=[]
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
        txt="Gaddi. Business ka Bharosa, Ek Nazar Mein." if k=="j1" else script[k]; m=[]
        for x in re.findall(r"[^.?!]+[.?!]+",txt):
            x=x.strip()
            if len(x)>84:  # break a long sentence at the comma or colon nearest its middle
                c=min((q.end() for q in re.finditer(r"[,:] ",x)),key=lambda q:abs(q-len(x)/2)); m+=[x[:c].strip(),x[c:].strip()]
            elif m and len(m[-1])+len(x)<46 and m[-1][-1] in ".?!": m[-1]+=" "+x
            else: m.append(x)
        tot=sum(len(b)+5 for b in m); t=at
        for b in m: q=d[k]*(len(b)+5)/tot; cap.append([round(t,2),round(t+q,2),b]); t+=q
    for a,b in zip(cap,cap[1:]): a[1]=min(a[1]+.25,b[0])
    f=lambda x:"%02d:%02d:%02d,%03d"%(x//3600,x//60%60,x%60,round(x%1*1000)%1000)
    open(H+"/captions.srt","w").write("".join(f"{i+1}\n{f(a)} --> {f(b)}\n{t}\n\n" for i,(a,b,t) in enumerate(cap)))
    open(H+"/assets/data.js","w").write("window.FILM="+json.dumps(dict(taps=taps,caps=cap,vo=VO,dur=d),ensure_ascii=False)+";")
    for k,t in VO.items():
        nx=min([x for x in VO.values() if x>t]+[LEN]); print(k,t,"ends",round(t+d[k],1),"gap",round(nx-t-d[k],1),"" if nx-t-d[k]>.25 else "  <<< TIGHT")
if __name__=="__main__": main()
