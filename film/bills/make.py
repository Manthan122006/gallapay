"""Paper bills for the film. Trader B and every figure come from Gaddi's demo data."""
import sys, pathlib
from playwright.sync_api import sync_playwright
H=pathlib.Path(__file__).parent
def bill(no,date,due,bori,kg,amount,acc,ink='#1f3a2e'):
    return f'''<body style="margin:0;background:#7a6650;width:1080px;height:1440px;display:grid;place-items:center;font-family:'Times New Roman',serif;color:#222">
<div style="position:fixed;inset:0;background:repeating-linear-gradient(91deg,#6f5b46 0 9px,#796550 9px 21px,#73604b 21px 34px)"></div>
<div style="position:relative;width:900px;height:1250px;background:linear-gradient(160deg,#fffdf6,#f4eedd);padding:56px 60px;box-sizing:border-box;box-shadow:0 30px 60px #0008;transform:rotate(-.8deg)">
<div style="text-align:center;border-bottom:5px double {ink};padding-bottom:22px"><div style="font-size:78px;font-weight:700;color:{ink}">Trader B</div><div style="font-size:26px;margin-top:6px">Grain and pulses, APMC Market, Vashi</div></div>
<div style="display:flex;justify-content:space-between;font-size:33px;margin:30px 0 8px"><b>Bill No: {no}</b><b>Date: {date}</b></div><div style="font-size:30px">Due Date: {due}</div>
<div style="font-size:30px;margin:14px 0 26px">Buyer: Rameshbhai Trading</div>
<table style="width:100%;border-collapse:collapse;font-size:30px"><tr style="background:{ink};color:#fff"><th style="padding:14px;text-align:left">Item</th><th>Bori</th><th>Kg</th><th>Rate</th><th style="text-align:right;padding-right:14px">Amount</th></tr>
<tr style="border-bottom:2px solid #999"><td style="padding:22px 14px">Moong Mogar A</td><td align=center>{bori}</td><td align=center>{kg}</td><td align=center>91.50</td><td align=right style="padding-right:14px">{amount}</td></tr></table>
<div style="display:flex;justify-content:flex-end;gap:60px;font-size:44px;font-weight:700;margin:44px 14px 10px"><span>Total</span><span>{amount}</span></div>
<div style="margin-top:64px;border:3px solid {ink};padding:22px 28px;font-size:33px;line-height:1.6;width:560px"><b>Pay to</b><br>A/C No: <b>{acc}</b></div>
<div style="position:absolute;right:70px;bottom:150px;width:210px;height:210px;border:5px solid #2a3f8f;border-radius:50%;display:grid;place-items:center;color:#2a3f8f;font-size:30px;font-weight:700;transform:rotate(-14deg);opacity:.75;text-align:center">TRADER B<br>VASHI</div>
<div style="position:absolute;left:60px;bottom:44px;font-size:21px;color:#777">Illustrative test document</div></div></body>'''
B={'good':bill('TB-101','18/12/2026','25/12/2026',3,300,'27,450.00','50100000004471'),'changed':bill('TB-102','18/12/2026','26/12/2026',2,200,'18,300.00','50100000009083')}
import glob,os
exe=[f for f in glob.glob(os.path.expanduser('~/.cache/hyperframes/chrome/**/chrome-headless-shell'),recursive=True) if os.path.isfile(f)][0]
with sync_playwright() as p:
    b=p.chromium.launch(executable_path=exe); g=b.new_page(viewport=dict(width=1080,height=1440),device_scale_factor=1.6)
    for n,h in B.items(): g.set_content(h); g.screenshot(path=str(H/f'{n}.jpg'),type='jpeg',quality=90)
    b.close(); print('bills ok',exe)
