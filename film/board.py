"""Writes STORYBOARD.md and SCRIPT.md, with times taken from the finished edit."""
import cut,script
S=[("1 Would you pay it?","a1","a4","A paper bill slides onto the trader's desk. The question appears. A red pen circles 20 bags and ₹96, and writes what was agreed.","Drawn market. Bill moves in, camera pushes to the figures.","None: drawn illustration","Paper, pen. Music held low"),
("2 Why it happens","b1","b2","Sacks and scales. The deal, the return and the bill live in three different places.","Slow drift along the market","None: drawn illustration","Market voices"),
("3 GallaPay","c1","c2","The name. Then: the AI reads, fixed rules decide, the owner approves.","Navy circle opens the scene","None","Music opens"),
("4 The morning","d1","d3","Home, every way to add a bill, and a Hindi bill read from the gallery.","Phone rises, camera moves to each figure","home, plus, hindi, hindi_b","Paper sweep, taps, scan"),
("5 Monday","m1","m6","Scan, marked words, comparison, HOLD, the correct amount, owner's decision, PIN.","Stage floods amber, stamp lands","mon_a, mon_b, mon_c","Thud on the verdict"),
("6 Tuesday","t1","t2","The same bill again. BLOCK. Reject.","Stage floods red","tue, tue_b","Hard thud"),
("7 Wednesday","w1","w6","“Would you pay this one?” New account, an order hidden in the bill, a no in Marathi, a simulated call, the old account kept.","Amber flood after a pause","wed, mr_b, wed_c","Music drops, phone rings"),
("8 Thursday","h1","h2","Everything matches. Approve, PIN, simulated payment, receipt.","Stage floods green","thu, thu_b","Bright chime"),
("9 Friday","f1","f2","The budget bar passes its limit. A split is suggested.","Bar grows with the words","fri","Thud"),
("10 Saturday","s2","s4","An unclear figure is questioned. Wages are kept, then what is safe to pay.","Bar divides the cash","sat, money","Thud"),
("11 Ask, languages, munim, record","q1","n2","A question in Hindi, three languages, the munim's limits, the record and its PDF.","Paper sweeps between them","ask, lang, mr, munim, munim_b, log, pdf","Paper"),
("12 The wall","x1","x2","A brick wall. Facts from the bill pass through, its orders bounce off.","Bricks fall into place","None: explains the design","Bricks"),
("13 Twenty bills","r1","r1","20 sample bills sort themselves: 12 stopped, 8 paid.","Cards sort","None: figures from data/DATA.md, first run","Paper"),
("14 The wider platform","e1","e5","Gaddi, our earlier app: order to slip, credit limit, reminders, the broker's deal, matching. Then what is planned.","Gold stage","Gaddi: t_home, deal, remind, bsauda, bmatch","Music fuller"),
("15 Close","z1","z2","The trader at ease. Three lines, the name, the simulation notice.","Slow pull back","None","Resolves")]
f=lambda x:f"{int(x//60)}:{x%60:04.1f}"
with open("STORYBOARD.md","w") as o:
    o.write(f"# Storyboard\n\nLength {f(cut.LEN)}. Clips are in `clips/` and `clips_gaddi/`. Written by `board.py`.\n\n| Scene | Time | What we see | Camera and motion | App footage | Sound |\n|---|---|---|---|---|---|\n")
    for i,(n,a,b,see,cam,clip,snd) in enumerate(S): s=0 if i==0 else cut.V(a,-.6); e=cut.LEN if i==len(S)-1 else cut.V(S[i+1][1],-.6); o.write(f"| {n} | {f(s)} to {f(e)} | {see} | {cam} | {clip} | {snd} |\n")
who={script.N:"Narrator",script.O:"Owner (acted)",script.M:"Owner (acted)",script.S:"Supplier (acted)"}
with open("SCRIPT.md","w") as o:
    o.write("# Narration\n\nTo use a person's voice, record each line as `audio/vo/<id>.wav`, then run `vo.py --lengths`, `cut.py` and `audio.py`. Every picture moves to fit.\n\n| Id | Starts | Who | Heard | Caption |\n|---|---|---|---|---|\n")
    for i,_,say,cap,v in script.LINES: o.write(f"| {i} | {f(cut.AT[i])} | {who[v]} | {say.replace('गल्ला पे','GallaPay')} | {cap} |\n")
