"""Narration. Edit LINES, then run with the voice venv. Each line becomes audio/vo/<id>.wav."""
import sys,json,os,re,numpy as np,soundfile as sf
from kokoro_onnx import Kokoro
from kokoro_onnx.tokenizer import Tokenizer
M=os.environ["KOKORO"]; H=os.path.dirname(os.path.abspath(__file__)); VOICE=os.environ.get("VOICE","hm_psi")
SAY={"Gaddi":"ɡˈʌdiː","khata":"kʰˈɑːtə","mandi":"mˈʌndi","Vashi":"vˈɑːʃi","APMC":"ˈeɪ pˈiː ˈɛm sˈiː","Rameshbhai":"ɹˈʌmeɪʃ bˈaɪ","munim":"mʊnˈiːm","dalali":"dəlˈɑːli","bori":"bˈɔːɹi","UPI":"jˈuː pˈiː ˈaɪ","Shah Kirana":"ʃˈɑː kɪɹˈɑːnə","Gujarati":"ɡˌʊdʒəɹˈɑːti","PIN":"pˈɪn"}
LINES=json.load(open(H+"/script.json"))
if __name__=="__main__":
    k=Kokoro(M+"/kokoro-v1.0.onnx",M+"/voices-v1.0.bin"); T=Tokenizer(); os.makedirs(H+"/audio/vo",exist_ok=True); tot=0
    for l in LINES:
        if sys.argv[1:] and l["id"] not in sys.argv[1:]: continue
        if l.get("hi"): a,sr=k.create(l["hi"],voice=VOICE,speed=l.get("speed",.95),lang="hi")
        else:
            parts=re.split("("+"|".join(map(re.escape,sorted(SAY,key=len,reverse=True)))+")",l["text"]); ph=""
            for p in parts: ph+=SAY[p] if p in SAY else (lambda q:(" " if p[:1]==" " else "")+q.strip()+(" " if p[-1:]==" " else ""))(T.phonemize(p,"en-gb") if p.strip() else "")
            a,sr=k.create(re.sub(" +"," ",ph).strip(),voice=VOICE,speed=l.get("speed",1.0),is_phonemes=True)
        q=np.where(np.abs(a)>.01)[0]; a=a[max(0,q[0]-600):q[-1]+2400]; sf.write(f"{H}/audio/vo/{l['id']}.wav",a,sr); l["dur"]=round(len(a)/sr,2); tot+=l["dur"]; print(l["id"],l["dur"])
    if not sys.argv[1:]: json.dump({l["id"]:l["dur"] for l in LINES},open(H+"/audio/vo/durations.json","w"))
    print("total",round(tot,1))
