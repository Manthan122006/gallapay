"""Makes audio/vo/<id>.wav for each line in script.py with Microsoft's neural voices through edge-tts, which sends the text to Microsoft.
python3 vo.py          every missing or changed line
python3 vo.py --lengths  after putting a person's own recordings in audio/vo/"""
import asyncio,os,sys,json,subprocess,hashlib,wave
import script
H=os.path.dirname(os.path.abspath(__file__)); FF=os.environ.get("FFMPEG","ffmpeg"); D=H+"/audio/vo"; os.makedirs(D,exist_ok=True)
VOICE={script.N:"hi-IN-MadhurNeural",script.O:"mr-IN-ManoharNeural",script.M:"mr-IN-ManoharNeural",script.S:"hi-IN-SwaraNeural"}
# How each line is delivered: speed and pitch. Questions lift, verdicts land, the closing slows down.
HOW={"a2":("-4%","+10Hz"),"a3":("+10%","+4Hz"),"a4":("+0%","-4Hz"),"b2":("+0%","-3Hz"),"c1":("+3%","+4Hz"),"m4":("+2%","+4Hz"),"t2":("+6%","+6Hz"),"w1":("+8%","+4Hz"),"w2":("-4%","-6Hz"),"w3":("+8%","+0Hz"),"w4":("+0%","-3Hz"),"w6":("-2%","-3Hz"),"h1":("+8%","+8Hz"),"r1":("+6%","+4Hz"),"e1":("+4%","+6Hz"),"e5":("+0%","+6Hz"),"z1":("-5%","-2Hz"),"z2":("-6%","+4Hz"),"o1":("+2%","-6Hz"),"o2":("-6%","-8Hz"),"q2":("+4%","-4Hz"),"s1":("+4%","+0Hz")}
async def make(l,sem,words):
    import edge_tts
    i,_,say,_,v=l; r,p=HOW.get(i,("+8%","+0Hz")); key=hashlib.sha1(f"{say}{v}{VOICE[v]}{r}{p}".encode()).hexdigest()
    if words.get(i,{}).get("key")==key and os.path.exists(f"{D}/{i}.wav"): return
    async with sem:
        for k in range(6):
            try:
                a=b""; w=[]
                async def run():
                    nonlocal a
                    async for c in edge_tts.Communicate(say,VOICE[v],rate=r,pitch=p,boundary="WordBoundary").stream():
                        if c["type"]=="audio": a+=c["data"]
                        else: w.append([c["text"],round(c["offset"]/1e7,2)])
                await asyncio.wait_for(run(),12)
                if len(a)>3000: break
            except Exception as e: await asyncio.sleep(.8*(k+1))
        else: print(f"[{i} failed]",end=" ",flush=True); return
    # Trim the silence the service adds, and remember how much was cut from the front so word times stay true.
    raw=subprocess.run([FF,"-loglevel","error","-i","-","-ac","1","-ar","24000","-f","s16le","-"],input=a,capture_output=True).stdout; import array; x=array.array("h",raw); on=[n for n in range(0,len(x),24) if abs(x[n])>330]; s=max(0,on[0]-2000); e=min(len(x),on[-1]+2400)
    with wave.open(f"{D}/{i}.wav","wb") as o: o.setnchannels(1); o.setsampwidth(2); o.setframerate(24000); o.writeframes(x[s:e].tobytes())
    words[i]=dict(key=key,words=[[t,round(max(0,q-s/24000),2)] for t,q in w]); json.dump(words,open(D+"/words.json","w"),ensure_ascii=False); print(i,end=" ",flush=True)
def tighten(i,words):
    """The voice waits over a second between sentences. Cut each wait to KEEP seconds."""
    import array; KEEP=.36
    with wave.open(f"{D}/{i}.wav") as w: x=array.array("h",w.readframes(w.getnframes()))
    b=240; quiet=[max(map(abs,x[n:n+b]),default=0)<260 for n in range(0,len(x),b)]; cuts=[]; n=0
    while n<len(quiet):
        if quiet[n]:
            m=n
            while m<len(quiet) and quiet[m]: m+=1
            if (m-n)*b/24000>KEEP+.05 and m<len(quiet): h=int(KEEP*12000); cuts.append((n*b+h,m*b-h))
            n=m
        else: n+=1
    if not cuts: return
    y=array.array("h"); p=0
    for a,z in cuts: y+=x[p:a]; p=z
    y+=x[p:]
    with wave.open(f"{D}/{i}.wav","wb") as o: o.setnchannels(1); o.setsampwidth(2); o.setframerate(24000); o.writeframes(y.tobytes())
    for w in words.get(i,{}).get("words",[]): w[1]=round(w[1]-sum((min(z,w[1]*24000)-a)/24000 for a,z in cuts if w[1]*24000>a),2)
async def main():
    f=D+"/words.json"; words=json.load(open(f)) if os.path.exists(f) else {}; words={k:v for k,v in words.items() if isinstance(v,dict)}; sem=asyncio.Semaphore(2)
    try: await asyncio.gather(*[make(l,sem,words) for l in script.LINES])
    finally: json.dump(words,open(f,"w"),ensure_ascii=False)
if __name__=="__main__":
    if "--lengths" not in sys.argv: asyncio.run(main()); print()
    gone=[l[0] for l in script.LINES if not os.path.exists(f"{D}/{l[0]}.wav")]
    if gone: raise SystemExit("still to record: "+" ".join(gone))
    words=json.load(open(D+"/words.json"))
    for l in script.LINES: tighten(l[0],words)
    json.dump(words,open(D+"/words.json","w"),ensure_ascii=False); d={}
    for l in script.LINES:
        with wave.open(f"{D}/{l[0]}.wav") as w: d[l[0]]=round(w.getnframes()/w.getframerate(),2)
    json.dump(d,open(D+"/durations.json","w")); print("speech",round(sum(d.values())),"film",round(sum(d.values())+sum(l[1] for l in script.LINES)+script.TAIL)); print(d)
