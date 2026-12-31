/* The film's timeline. V("m4") is the moment line m4 is spoken, so a new voice moves every picture with it. */
const F = window.FILM, $ = s => document.querySelector(s), $$ = s => [...document.querySelectorAll(s)], tl = gsap.timeline({ paused: true }), V = (k, o = 0) => F.at[k] + o, E = (k, o = 0) => F.at[k] + F.dur[k] + o, W = (k, n, o = 0) => F.at[k] + F.w[k][n] + o, H1 = o => W("h1", 4, o - 2.22), F1 = o => W("f1", 5, o - 1.72), END = F.len;
const cl = (x, a = 0, b = 1) => Math.max(a, Math.min(b, x)), ez = k => { k = cl(k); return k * k * (3 - 2 * k); };
const ctx = $("#art").getContext("2d"), capEl = $("#cap span");
/* ---- drawn layers and captions: pure functions of time ---- */
const T1 = V("b1", -.4), T2 = V("b2", -.5), T3 = V("c1", -.6), Z0 = V("z1", -.6);
function taps(c, list, t, w, h) { const g = $(c).getContext("2d"), k = w / 1080; g.clearRect(0, 0, w, h);
  for (const [a, x, y, x2, d] of list) { const q = t - a; if (q < -.3 || q > (d || 0) + .4) continue; const m = d ? ez(q / d) : 0, px = (x + ((x2 || x) - x) * m) * k, py = (y - (h < 1400 ? 48 : 0)) * k; g.globalAlpha = cl(q < 0 ? (q + .3) / .3 : q > (d || 0) ? 1 - (q - (d || 0)) / .4 : 1) * .8; g.fillStyle = "rgba(227,190,107,.55)"; g.strokeStyle = "#fff"; g.lineWidth = 5; g.beginPath(); g.arc(px, py, q < 0 ? 38 - 12 * (q + .3) / .3 : 26, 0, 7); g.fill(); g.stroke(); } g.globalAlpha = 1; }
function draw(t) {
  if (t < T3 + 1) { if (t < T1) Art.trader(ctx, t, 0); else if (t < T2) Art.aisle(ctx, t - T1); else Art.trader(ctx, t, 0); } else if (t > Z0 - .5) Art.trader(ctx, t, 1);
  taps("#taps", F.taps, t, 760, 1647); taps("#tapsG", F.tapsG, t, 760, 1317);
  const c = t > V("z2") - .05 ? null : F.caps.find(c => t >= c[0] - .05 && t < c[1]); capEl.textContent = c ? c[2] : ""; capEl.style.visibility = c ? "visible" : "hidden"; }
const clock = { _t: 0, get t() { return this._t; }, set t(v) { this._t = v; draw(v); } };
tl.to(clock, { t: END, duration: END, ease: "none" }, 0);
/* ---- moves ---- */
const off = [], hide = s => gsap.set(s, { autoAlpha: 0 });
const show = (s, a, b) => { hide(s); tl.set(s, { autoAlpha: 1 }, a).to(s, { autoAlpha: 0, duration: .2, ease: "power1.in" }, b - .2); };
const wipe = (s, a, d = .55) => tl.fromTo(s, { clipPath: "inset(-10% 100% -20% -5%)" }, { clipPath: "inset(-10% -8% -20% -5%)", duration: d, ease: "power3.out" }, a);
const land = (s, a, st = .09) => tl.fromTo(s, { opacity: 0, x: -46 }, { opacity: 1, x: 0, duration: .42, ease: "expo.out", stagger: st }, a);
const count = (s, at) => $$(s).forEach((e, i) => land(e, at[i]));
const slam = (s, a, rot = -5) => tl.fromTo(s, { opacity: 0, scale: 2.3, rotation: rot + 9 }, { opacity: 1, scale: 1, rotation: rot, duration: .22, ease: "power4.in" }, a - .22).fromTo(s, { x: 0 }, { x: 8, duration: .05, yoyo: true, repeat: 3 }, a);
const bubble = (s, a) => tl.fromTo(s, { opacity: 0, scale: .6 }, { opacity: 1, scale: 1, duration: .38, ease: "back.out(1.4)" }, a);
const flood = (s, a, b, x) => { gsap.set(s, { autoAlpha: 0 }); tl.set(s, { autoAlpha: 1 }, a).fromTo(s, { clipPath: `circle(0px at ${x}px 520px)` }, { clipPath: `circle(2100px at ${x}px 520px)`, duration: .6, ease: "power2.inOut" }, a).set(s, { autoAlpha: 0 }, b); };
const cams = { "#phone": [], "#phone2": [] }, cam = (a, d, cx, cy, s, fy = .5, ease = "power3.inOut", el = "#phone") => cams[el].push([a, d, { x: cx - 380 * s, y: cy - fy * (el === "#phone" ? 1647 : 1317) * s, scale: s, ease }]);
const R = 1400, L = 520, K = .585;
/* a torn-edge sheet of paper sweeps up and becomes the next day's stage */
gsap.set("#sheet", { y: 1200 }); const turn = a => tl.fromTo("#sheet", { y: 1200 }, { y: 0, duration: .5, ease: "power3.inOut", immediateRender: false }, a - .5).set("#sheet", { y: 1200 }, a + .02);
const newDay = (a, side) => { turn(a); cam(a + .01, .001, side, 1700, K, .5, "none"); cam(a + .05, .7, side, 500, K, .5, "expo.out"); };
const calendar = (s, a, b) => { tl.fromTo(s, { opacity: 0, y: -260, rotation: 5 }, { opacity: 1, y: 0, rotation: -2, duration: .45, ease: "back.out(1.3)" }, a).to(s, { y: 900, rotation: 24, duration: .5, ease: "power2.in" }, b).set(s, { opacity: 0 }, b + .5); };

/* ---- 1. would you pay it? ---- */
gsap.set("#shade", { opacity: .5 }); tl.fromTo("#art", { scale: 1.12 }, { scale: 1.02, duration: T1, ease: "sine.out" }, 0);
tl.fromTo("#bill", { x: 530, y: 1150, rotation: 14 }, { x: 530, y: 40, rotation: -2.5, duration: .75, ease: "expo.out" }, .05).to("#bill", { x: 130, rotation: -3.5, duration: .7, ease: "power3.inOut" }, V("a2", -.45));
gsap.set("#bill", { x: 530, y: 700, rotation: 5 });
show("#q", V("a2", -.05), V("a3", -.15)); wipe("#q", V("a2", -.05), .7);
$$(".ring").forEach(p => { const n = p.getTotalLength(); gsap.set(p, { strokeDasharray: n, strokeDashoffset: n, opacity: 0 }); }); gsap.set(".bill svg", { x: -24, y: -66 }); gsap.set(".ring:first-child", { x: -44 });
const ring = (i, a) => tl.set($$(".ring")[i], { opacity: 1 }, a).to($$(".ring")[i], { strokeDashoffset: 0, duration: .5, ease: "power1.inOut" }, a); hide("#n1"); hide("#n2");
tl.to("#bill", { x: 560, y: -120, scale: 1.32, rotation: -1.5, duration: .8, ease: "power3.inOut" }, V("a3", -.1)); ring(0, W("a3", 1)); tl.set("#n1", { autoAlpha: 1 }, W("a3", 3)); wipe("#n1", W("a3", 3), .5); ring(1, W("a3", 14)); tl.set("#n2", { autoAlpha: 1 }, W("a3", 15, .1)); wipe("#n2", W("a3", 15, .1), .5);
tl.to("#bill", { x: 130, y: 40, scale: 1, rotation: -3.5, duration: .7, ease: "power3.inOut" }, V("a4", -.5)); show("#loss", V("a4", .15), T1); wipe("#loss", V("a4", .15), 1.1);
tl.to("#bill", { x: -1100, rotation: -16, duration: .45, ease: "power3.in" }, T1 - .45).to("#shade", { opacity: .5, duration: .4 }, T1 - .2);
tl.fromTo("#art", { scale: 1.12, x: 0 }, { scale: 1, x: 0, duration: T2 - T1, ease: "none", immediateRender: false }, T1);
[["#tr1", 2], ["#tr2", 7], ["#tr3", 13]].forEach(([s, n]) => { show(s, W("b1", n), T2); wipe(s, W("b1", n)); });
tl.set("#shade", { opacity: .3 }, T2).fromTo("#art", { scale: 1.36, x: 335 }, { scale: 1.46, x: 335, duration: T3 - T2 + .5, ease: "none", immediateRender: false }, T2); show("#busy", W("b2", 5), T3 + .1); wipe("#busy", W("b2", 5));

/* ---- 2. the name ---- */
gsap.set("#brand", { autoAlpha: 0 }); tl.set("#brand", { autoAlpha: 1 }, T3).fromTo("#brand", { clipPath: "circle(0px at 960px 560px)" }, { clipPath: "circle(1250px at 960px 560px)", duration: .6, ease: "power3.in" }, T3);
show("#word", T3 + .45, V("c2", -.1)); tl.fromTo("#word", { opacity: 0, scale: 1.5 }, { opacity: 1, scale: 1, duration: .5, ease: "expo.out" }, T3 + .5);
show("#sub", W("c1", 3), V("c2", -.1)); wipe("#sub", W("c1", 3), .8);
[["#l1", 0], ["#l2", 5], ["#l3", 11]].forEach(([s, n]) => { show(s, W("c2", n), V("d1", -.95)); wipe(s, W("c2", n)); });

/* ---- 3. the app ---- */
hide("#stage"); hide("#phone"); const A0 = V("d1", -.95); turn(A0); tl.set("#stage", { autoAlpha: 1 }, A0).set("#phone", { autoAlpha: 1 }, A0).set("#brand", { autoAlpha: 0 }, A0);
cam(A0 + .01, .001, R, 1700, K, .5, "none"); cam(A0 + .05, .7, R, 500, K, .5, "expo.out"); cam(W("d1", 4, -.4), .7, R, 470, .9, .2); cam(W("d1", 10, -.1), .6, R, 480, .9, .42); cam(V("d2", -.4), .6, R, 500, K);
show("#pHome", V("d1"), V("d2", -.2)); wipe("#pHome h2", V("d1")); count("#pHome .row", [W("d1", 7), W("d1", 12), W("d1", 17)]);
show("#pAdd", V("d2", -.1), V("d3", -.45)); wipe("#pAdd h2", V("d2", -.1)); count("#pAdd .list", [W("d2", 4), W("d2", 6), W("d2", 10), W("d2", 12, .3)]); cam(W("d2", 4, -.5), .7, R, 500, .84, .68);
cam(V("d3", -.5), .6, R, 500, K); cam(V("d3", 1.2), .7, R, 480, .8, .32); cam(V("d3", 3.9), .6, R, 490, .8, .5); show("#pHin", V("d3", -.35), V("m1", -1.05)); wipe("#pHin h2", V("d3", -.3)); count("#pHin .row", [1.4, 2.1, 2.8].map(o => V("d3", o))); land("#pHin .sm", V("d3", 2.9));

newDay(V("m1", -.6), L); show("#pMon", V("m1", -.4), V("m3", -.15)); calendar("#dMon", V("m1", -.25), V("m1", 1.75)); wipe("#hMon", V("m2", .1)); gsap.set("#hMon", { clipPath: "inset(-10% 100% -20% -5%)" }); gsap.set("#rMon .row", { opacity: 0 }); count("#rMon .row", [.9, 1.3, 1.7, 2.1].map(o => V("m2", o)));
cam(V("m1", 1.0), .7, L, 480, .92, .3); cam(V("m3", -.2), .6, L, 490, .86, .5); show("#pMon2", V("m3", -.1), V("m4", -.15)); wipe("#pMon2 h2", V("m3", -.1)); count("#pMon2 .list", [W("m3", 2), W("m3", 6), E("m3", -.2)]);
flood("#fMon", V("m4", -.12), V("t1", -.6), L); cam(V("m4", -.5), .5, L, 470, .9, .28); cam(V("m4", 2.3), .8, L, 480, .92, .52); show("#pMon3", V("m4", -.05), V("m5", -.3)); slam("#pMon3 .stamp", V("m4", .12)); count("#pMon3 .row", [W("m4", 3), W("m4", 9), E("m4", .3)]);
show("#pMon4", V("m5", -.2), V("m6", -.2)); land("#pMon4 .big", V("m5", .3), .35); bubble("#sMon", V("o1", -.05)); land("#tMon", V("o1", .5)); cam(V("m5", -.2), .7, L, 480, .8, .3); cam(E("m5", -.7), .6, L, 480, .84, .68);
show("#pMon5", V("m6", -.05), V("t1", -.95)); wipe("#pMon5 h2", V("m6", .1)); land("#pMon5 .sm", W("m6", 4)); cam(V("m6"), .6, L, 490, .7, .48);

newDay(V("t1", -.6), R); show("#pTue", V("t1", -.4), V("t2", -.2)); calendar("#dTue", V("t1", -.25), V("t2", -.75)); cam(V("t1", .9), .7, R, 480, .84, .3); flood("#fTue", V("t2", -.08), V("w1", -.6), R); show("#pTue2", V("t2", -.02), V("w1", -.95)); slam("#pTue2 .stamp", V("t2", .1)); count("#pTue2 .row", [W("t2", 2), W("t2", 4), E("t2", .1)]); cam(V("t2", -.4), .5, R, 480, .9, .3); cam(E("t2", .1), .6, R, 490, .72, .55);

newDay(V("w1", -.6), L); show("#pWed", V("w1", -.4), V("w2", -.1)); calendar("#dWed", V("w1", -.25), W("w1", 8, -.3)); gsap.set("#wq", { clipPath: "inset(-10% 100% -20% -5%)" }); wipe("#wq", W("w1", 9), .8); cam(V("w1", 1.0), .7, L, 480, .92, .28); cam(W("w1", 10), .7, L, 500, .74, .36);
flood("#fWed", V("w2", .06), V("h1", -.6), L); show("#pWed2", V("w2", .1), V("w3", -.1)); land("#pWed2 .acct", V("w2", .25), .4); slam("#sWed", V("w2", 1.35)); cam(V("w2", -.3), .5, L, 480, .94, .32); cam(E("w2", .1), .8, L, 480, .94, .44);
show("#pWed3", V("w3", -.05), V("o2", -.2)); bubble("#ord", W("w3", 4)); wipe("#can1", W("w4", 5)); wipe("#can2", W("w4", 10), .7); gsap.set("#can1,#can2", { clipPath: "inset(-10% 100% -20% -5%)" }); cam(W("w3", 8), .8, L - 30, 480, 1.05, .535); cam(W("w4", 10, -.3), .6, L, 480, .84, .68);
show("#pWed4", V("o2", -.1), V("w5", -.15)); bubble("#sWed2", V("o2", -.05)); land("#pWed4 .sm", V("o2", .4));
show("#pWed5", V("w5", -.05), V("w6", -.15)); wipe("#pWed5 h2", V("w5", .1)); land("#pWed5 .sm", W("w5", 13)); gsap.set("#sWed5", { opacity: 0 }); bubble("#sWed5", V("s1", -.05)); cam(V("w5", -.3), .6, L, 480, .84, .3); cam(W("w5", 5, .2), .6, L, 490, .84, .7);
show("#pWed6", V("w6", .1), V("h1", -.95)); land("#pWed6 .sm", V("w6", .2)); wipe("#pWed6 .big", W("w6", 5), .7); gsap.set("#pWed6 .big", { clipPath: "inset(-10% 100% -20% -5%)" }); cam(V("w6", -.1), .6, L, 480, .86, .25);

newDay(V("h1", -.6), R); show("#pThu", V("h1", -.4), H1(2.05)); calendar("#dThu", V("h1", -.25), H1(1.5)); cam(H1(1.3), .6, R, 480, .9, .3); flood("#fThu", H1(2.12), V("f1", -.6), R); show("#pThu2", H1(2.2), V("h2", .1)); slam("#pThu2 .stamp", H1(2.45)); count("#pThu2 .list", [2.75, 3.0, 3.25].map(H1));
show("#pThu3", V("h2", .2), V("f1", -.95)); wipe("#pThu3 h2", V("h2", .25), .8); count("#pThu3 .row", [V("h2", 4.6), V("h2", 4.9)]); land("#pThu3 .sm", V("h2", 5.1)); cam(V("h2", -.3), .6, R, 490, .8, .68); cam(V("h2", .95), .5, R, 490, .74, .46); cam(V("h2", 2.2), .5, R, 490, .8, .68); cam(V("h2", 4.3), .6, R, 480, .84, .32);

newDay(V("f1", -.6), L); show("#pFri", V("f1", -.4), F1(1.65)); calendar("#dFri", V("f1", -.25), F1(1.05)); cam(F1(1.1), .6, L, 480, .9, .3); flood("#fFri", F1(1.72), V("s2", -.6), L); show("#pFri2", F1(1.8), V("s2", -.95)); slam("#pFri2 .stamp", F1(1.95)); land("#pFri2 .big:not(#split)", F1(2.2));
tl.fromTo("#b1", { scaleX: 0 }, { scaleX: 1, duration: .5, ease: "power2.out" }, F1(2.4)).fromTo("#b2", { scaleX: 0 }, { scaleX: 1, duration: .35, ease: "power1.out" }, F1(2.95)).fromTo("#b3", { scaleX: 0 }, { scaleX: 1, duration: .35, ease: "power3.out" }, F1(3.3)); land("#pFri2 .bar span", F1(2.7), .7); gsap.set("#split", { clipPath: "inset(-10% 100% -20% -5%)" }); wipe("#split", W("f2", 6), 1.1); cam(F1(2.8), .8, L, 480, .92, .5); cam(W("f2", 6, -.4), .7, L, 490, .86, .7);

newDay(V("s2", -.6), R); show("#pSat", V("s2", -.4), V("s3", -.05)); calendar("#dSat", V("s2", -.25), V("s2", 1.0)); gsap.set("#hSat,#aSat", { clipPath: "inset(-10% 100% -20% -5%)" }); gsap.set("#cSat", { opacity: 0 }); wipe("#hSat", W("s2", 4)); wipe("#aSat", W("s2", 6)); land("#cSat", W("s2", 9)); cam(V("s2", 1.3), .7, R, 480, .92, .55);
flood("#fSat", V("s3", .02), V("q1", -.6), R); show("#pSat2", V("s3", .08), V("q1", -.95)); slam("#pSat2 .stamp", V("s3", .25)); land("#pSat2 .big:not(#safe)", V("s3", .7)); tl.fromTo("#c1", { scaleX: 0 }, { scaleX: 1, duration: .5, ease: "power2.out" }, W("s3", 2)).fromTo("#c2", { scaleX: 0 }, { scaleX: 1, duration: .3, ease: "power1.out" }, W("s3", 2, .55)).fromTo("#c3", { scaleX: 0 }, { scaleX: 1, duration: .5, ease: "power2.out" }, W("s3", 9)); count("#pSat2 .bar span", [W("s3", 2, .2), W("s3", 2, .7), W("s3", 9, .2)]); gsap.set("#safe", { clipPath: "inset(-10% 100% -20% -5%)" }); wipe("#safe", W("s3", 12), .8); cam(V("s3", -.5), .5, R, 480, .9, .28); cam(W("s3", 6), .8, R, 480, .92, .5); cam(V("s4", -.2), .6, R, 480, .84, .4);

newDay(V("q1", -.6), L); show("#pAsk", V("q1", -.1), W("q3", 5, -.5)); wipe("#pAsk h2", V("q1")); bubble("#sAsk", V("q2", -.05)); bubble("#sAns", E("q2", .25)); cam(V("q1", .8), .7, L, 480, .84, .36); show("#pLang", W("q3", 5, -.35), V("n1", -.95)); count("#pLang .big", [W("q3", 8), W("q3", 5), W("q3", 6)]); cam(W("q3", 5, -.45), .5, L, 490, .8, .32);
newDay(V("n1", -.6), R); show("#pMun", V("n1", -.3), V("n2", -.15)); wipe("#pMun h2", V("n1", -.1)); count("#pMun .row", [W("n1", 1), W("n1", 10), E("n1", -.1)]); cam(V("n1", .4), .7, R, 480, .84, .3); cam(W("n1", 9), .7, R, 640, .92, .8);
cam(V("n2", -.3), .6, R, 490, .74, .4); show("#pLog", V("n2", -.05), V("x1", -.75)); wipe("#pLog h2", V("n2")); count("#pLog .list", [W("n2", 3), W("n2", 12), E("n2", -.2)]); cam(V("n2", 1.0), .6, R, 480, .86, .42); cam(W("n2", 12, .1), .6, R, 560, .84, .76);

/* ---- 4. the wall ---- */
const X0 = V("x1", -.55), X1 = V("r1", -.45); [["#wallw"], ["#wsL"], ["#wsR"], ["#bricks"]].forEach(([s]) => { hide(s); tl.set(s, { autoAlpha: 1 }, X0).set(s, { autoAlpha: 0 }, X1); }); tl.fromTo("#wallw", { clipPath: "inset(0% 0% 0% 100%)" }, { clipPath: "inset(0% 0% 0% 0%)", duration: .5, ease: "power3.inOut" }, X0).set("#phone", { autoAlpha: 0 }, X0 + .52);
const bw = $("#bricks"); for (let r = 0; r < 13; r++) for (let c = 0; c < 2; c++) { const d = document.createElement("div"); d.className = "brick"; d.style.cssText = `left:${r % 2 ? (c ? 1030 : 900) : (c ? 990 : 900)}px;top:${996 - r * 84}px;width:${r % 2 ? (c ? 50 : 122) : (c ? 90 : 82)}px;height:76px`; bw.append(d); tl.fromTo(d, { y: -1200, opacity: 0 }, { y: 0, opacity: 1, duration: .34, ease: "power2.in" }, X0 + .45 + r * .07 + c * .03); }
wipe("#wsL .ask", W("x1", 5)); wipe("#wsR .ask", W("x1", 9)); gsap.set("#wsL .ask,#wsR .ask", { clipPath: "inset(-10% 100% -20% -5%)" }); count("#wsR .rule", [0, .3, .6, .9, 1.5].map(o => W("x1", 10, o)));
tl.fromTo("#wb", { x: -640, rotation: -12 }, { x: 0, rotation: -2, duration: .6, ease: "expo.out" }, W("x1", 5, -.4));
/* facts pass through to the rules; orders hit the wall */
$$(".fact").forEach((e, i) => { gsap.set(e, { opacity: 0 }); const a = W("x1", 6, i * .26); tl.set(e, { opacity: 1 }, a).fromTo(e, { x: 330 }, { x: 860, duration: .95, ease: "power2.inOut" }, a).to(e, { opacity: 0, duration: .2 }, a + .8); });
$$(".order").forEach((e, i) => { gsap.set(e, { opacity: 0 }); const a = V("x2", .15 + i * .9), d = 890 - 160 - e.offsetWidth; tl.set(e, { opacity: 1 }, a).fromTo(e, { x: 300, y: 0, rotation: 0 }, { x: d, duration: .55, ease: "power2.in" }, a).to(e, { x: d - 60, y: 130 + i * 50, rotation: -16 + i * 26, duration: .6, ease: "power2.in" }, a + .55).to(e, { opacity: 0, duration: .3 }, a + 1.5); });

/* ---- 5. twenty bills ---- */
const Y1 = V("e1", -.55); ["#res", "#resT", "#minis"].forEach(s => { hide(s); tl.set(s, { autoAlpha: 1 }, X1).set(s, { autoAlpha: 0 }, Y1 + .5); }); tl.fromTo("#res", { clipPath: "inset(100% 0% 0% 0%)" }, { clipPath: "inset(0% 0% 0% 0%)", duration: .5, ease: "power3.inOut" }, X1);
const kinds = "PPPPPPPPHHHHBBHHHHHH".split(""), mw = $("#minis"); let nb = 0, ng = 0; kinds.map((k, i) => [k, (i * 7) % 20]).sort((a, b) => a[1] - b[1]).forEach(([k], i) => { const bad = k !== "P", n = bad ? nb++ : ng++, e = document.createElement("div"); e.className = "mini"; e.innerHTML = `<i style="width:70%"></i><i></i><i style="width:85%"></i><b style="opacity:0;color:var(--${k === "P" ? "green" : k === "B" ? "red" : "amber"})">${{ P: "PAY", H: "HOLD", B: "BLOCK" }[k]}</b>`; mw.append(e);
  const x0 = 110 + (i % 10) * 172, y0 = 420 + Math.floor(i / 10) * 180, x1 = bad ? 150 + (n % 6) * 146 : 1200 + (n % 4) * 146, y1 = 400 + Math.floor(n / (bad ? 6 : 4)) * 180; tl.fromTo(e, { x: x0, y: y0 + 700, opacity: 0 }, { x: x0, y: y0, opacity: 1, duration: .45, ease: "expo.out" }, V("r1", -.35 + i * .05)).to(e, { x: x1, y: y1, duration: .7, ease: "power3.inOut" }, W("r1", 6, -.2 + i * .035)).to(e.querySelector("b"), { opacity: 1, duration: .15 }, W("r1", 6, .6 + i * .03)); });
gsap.set("#resT > *", { opacity: 0 }); land("#resT > :nth-child(1),#resT > :nth-child(2)", W("r1", 8)); land("#ok1,#ok2", W("r1", 13)); land("#fine", V("r1", 2.0));

/* ---- 6. the rest of the day ---- */
const G9 = V("z1", -.6); hide("#gold"); hide("#phone2"); tl.set("#gold", { autoAlpha: 1 }, Y1).fromTo("#gold", { clipPath: "inset(0% 100% 0% 0%)" }, { clipPath: "inset(0% 0% 0% 0%)", duration: .5, ease: "power3.inOut" }, Y1).set("#gold", { autoAlpha: 0 }, G9 + .6).set("#phone2", { autoAlpha: 1 }, Y1 + .3).set("#phone2", { autoAlpha: 0 }, V("e5", .3));
const c2 = (...a) => { const [t, d, y, s, f, e = "power3.inOut"] = a; cam(t, d, R, y, s, f, e, "#phone2"); }; c2(Y1 + .3, .001, 1700, .66, .5, "none"); c2(Y1 + .35, .7, 480, .66, .5, "expo.out"); c2(W("e2", 4), .7, 480, .92, .5); c2(V("e3", -.3), .6, 480, .92, .55); c2(W("e3", 8), .5, 480, .9, .6); c2(V("e4", -.4), .6, 480, .9, .42); c2(W("e4", 4), .6, 480, .92, .6); c2(W("e4", 14, -.6), .6, 480, .92, .45); c2(V("e5", -.3), .5, 1750, .66, .5, "power3.in");
show("#pG0", V("e1", -.1), W("e2", 4, -.05)); wipe("#pG0 h2", V("e1")); land("#pG0 .sm", V("e1", 1.2)); show("#pG1", W("e2", 4, .05), V("e3", -.15)); wipe("#pG1 h2", W("e2", 7)); count("#pG1 .row", [0, .2, .4].map(o => W("e2", 12, .5 + o))); show("#pG2", V("e3", -.05), V("e4", -.15)); wipe("#pG2 h2", V("e3")); count("#pG2 .list", [W("e3", 5), W("e3", 9)]); show("#pG3", V("e4", -.05), V("e5", -.15)); wipe("#pG3 h2", W("e4", 2)); count("#pG3 .row", [W("e4", 7), W("e4", 8), W("e4", 9, .3)]); land("#g3m", W("e4", 14));
show("#nx", V("e5", -.05), G9 + .5); wipe("#nx .join:first-child", V("e5"), .6); land("#nx .join:last-child", V("e5", .6));

/* ---- 7. close ---- */
tl.set("#shade", { opacity: .3 }, Z0 - .4).set("#stage", { autoAlpha: 0 }, X0 + .6).fromTo("#gold", { y: 0 }, { y: -1100, duration: .6, ease: "power3.in", immediateRender: false }, G9).to("#nx", { y: -1100, duration: .6, ease: "power3.in" }, G9);
tl.fromTo("#art", { scale: 1.46, x: 335 }, { scale: 1.34, x: 335, duration: V("z2") - Z0, ease: "sine.out", immediateRender: false }, Z0 - .05); [["#z1", 0], ["#z2", 4], ["#z3", 8]].forEach(([s, n]) => { show(s, W("z1", n), V("z2", -.3)); wipe(s, W("z1", n), .7); });
hide("#end"); tl.set("#end", { autoAlpha: 1 }, V("z2", -.55)).fromTo("#end", { clipPath: "circle(0px at 960px 640px)" }, { clipPath: "circle(1300px at 960px 640px)", duration: .55, ease: "power3.in" }, V("z2", -.55)); gsap.set("#word2,#tag,#team", { opacity: 0 }); tl.fromTo("#word2", { opacity: 0, scale: 1.4 }, { opacity: 1, scale: 1, duration: .5, ease: "expo.out" }, V("z2")); tl.fromTo("#tag", { opacity: 0, clipPath: "inset(-10% 80% -20% 20%)" }, { opacity: 1, clipPath: "inset(-10% 0% -20% 0%)", duration: .7, ease: "power3.out" }, V("z2", .7)).fromTo("#team", { opacity: 0 }, { opacity: 1, duration: .5 }, V("z2", 1.3));

for (const el in cams) { const c = cams[el].sort((a, b) => a[0] - b[0]); gsap.set(el, { x: 0, y: 2000, scale: K }); c.forEach((m, i) => { const n = c[i + 1]; tl.to(el, { ...m[2], duration: n ? Math.max(.001, Math.min(m[1], n[0] - m[0])) : m[1] }, m[0]); }); }
window.__timelines = window.__timelines || {}; window.__timelines["main"] = tl; tl.seek(0); document.fonts.ready.then(() => draw(clock._t));
