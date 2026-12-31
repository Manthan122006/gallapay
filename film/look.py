"""Fast preview: python3 look.py out.jpg cols t t t ...  (same page the renderer uses)"""
import sys,glob,os,io,http.server,threading,functools
from PIL import Image,ImageDraw
from playwright.sync_api import sync_playwright
from concurrent.futures import ThreadPoolExecutor
H=os.path.dirname(os.path.abspath(__file__)); exe=[f for f in glob.glob(os.path.expanduser('~/.cache/hyperframes/chrome/**/chrome-headless-shell'),recursive=True) if os.path.isfile(f)][0]
def work(ts):
    out=[]
    with sync_playwright() as p:
        b=p.chromium.launch(executable_path=exe,args=['--allow-file-access-from-files']); g=b.new_page(viewport=dict(width=1920,height=1080)); g.on('pageerror',lambda e:print('ERR',e)); g.goto('file://'+H+'/index.html'); g.wait_for_function("window.__timelines&&window.__timelines.main&&document.fonts.status=='loaded'",timeout=60000)
        for t in ts:
            g.evaluate("""async t=>{const F=window.FILM;for(const [id,a,b] of [['#screen',F.s0,F.s1],['#gaddi',F.g0,F.g1]]){const v=document.querySelector(id),on=t>=a&&t<b;v.style.visibility=on?'':'hidden';if(on)await new Promise(r=>{v.onseeked=r;v.currentTime=t-a+.01;setTimeout(r,3000)})}window.__timelines.main.seek(t);await new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(r)))}""",t); out.append((t,g.screenshot(type='jpeg',quality=88)))
        b.close()
    return out
if __name__=="__main__":
    o,c=sys.argv[1],int(sys.argv[2]); ts=[float(x) for x in sys.argv[3:]]; n=min(3,len(ts)); 
    with ThreadPoolExecutor(n) as e: R=sorted(sum(e.map(work,[ts[i::n] for i in range(n)]),[]))
    w=1920//c; h=w*9//16; S=Image.new('RGB',(w*c,h*-(-len(R)//c)))
    for i,(t,j) in enumerate(R): im=Image.open(io.BytesIO(j)).resize((w,h)); ImageDraw.Draw(im).text((6,4),f"{t:g}",fill='red'); S.paste(im,((i%c)*w,(i//c)*h))
    S.save(o,quality=88)
