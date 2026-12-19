"""Narration in Hinglish with Kokoro's native Hindi voices. Edit script.json, then run. Each line becomes audio/vo/<id>.wav, and note.wav is the reminder Gaddi speaks."""
import sys,json,os,numpy as np,soundfile as sf
from kokoro_onnx import Kokoro
M=os.environ["KOKORO"]; H=os.path.dirname(os.path.abspath(__file__)); VOICE=os.environ.get("VOICE","hm_omega"); SPEED=float(os.environ.get("SPEED","1.12"))
NOTE="पाटिल ट्रेडर्स जी, बासठ हज़ार रुपये काफी दिनों से बाकी है। कृपया आज भुगतान करें।"
def trim(a): q=np.where(np.abs(a)>.012)[0]; return a[max(0,q[0]-500):q[-1]+1800]
if __name__=="__main__":
    k=Kokoro(M+"/kokoro-v1.0.onnx",M+"/voices-v1.0.bin"); os.makedirs(H+"/audio/vo",exist_ok=True); D={}; L=json.load(open(H+"/script.json"))
    for l in L+[dict(id="note",hi=NOTE,voice="hf_alpha",speed=1.0)]:
        # " / " splits a long line, which the voice otherwise rushes at its end.
        bits=[]
        for t in l["hi"].split(" / "): b,sr=k.create(t,voice=l.get("voice",VOICE),speed=l.get("speed",SPEED),lang="hi"); bits+=[trim(b),np.zeros(int(sr*.2),b.dtype)]
        a=np.concatenate(bits[:-1]); at=np.cumsum([0]+[len(x)/sr for x in bits])[::2]; print(l["id"],[round(float(x),2) for x in at[:-1]]) if len(bits)>2 else None; sf.write(f"{H}/audio/vo/{l['id']}.wav",a,sr); D[l["id"]]=round(len(a)/sr,2)
    json.dump(D,open(H+"/audio/vo/durations.json","w")); print(D,"total",round(sum(D.values()),1))
