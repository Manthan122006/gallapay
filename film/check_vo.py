"""Listens to every line with Whisper (Hindi) and prints how much of the script it heard."""
import re,script,sys,difflib,soundfile as sf
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
w=WhisperModel("small",device="cpu",compute_type="int8",cpu_threads=8); n=lambda s:re.sub(r"[^\u0900-\u097fa-z0-9]","",s.lower().replace("ज़","ज").replace("फ़","फ").replace("ँ","ं"))
for i,_,say,cap,v in script.LINES:
    if sys.argv[1:] and i not in sys.argv[1:]: continue
    x,sr=sf.read(f"audio/vo/{i}.wav"); s,_=w.transcribe(resample_poly(x,2,3).astype("float32"),language="mr" if v==script.M else "hi",beam_size=1); t=" ".join(q.text.strip() for q in s); r=difflib.SequenceMatcher(None,n(say),n(t)).ratio()
    print(f"{i} {r:.2f}",("" if r>.8 else "| "+say+" || "+t),flush=True)
