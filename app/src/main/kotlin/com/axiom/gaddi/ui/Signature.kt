package com.axiom.gaddi.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.axiom.gaddi.R
import com.axiom.gaddi.device.Scan
import com.axiom.gaddi.rules.Money
import kotlin.math.*
import kotlinx.coroutines.launch

/** Rolls from the old figure to the new one. Screen readers always get the final figure. */
@Composable fun Rolling(paise: Long, style: TextStyle, color: Color = LocalContentColor.current, modifier: Modifier = Modifier) {
    var from by remember { mutableLongStateOf(paise) }; var to by remember { mutableLongStateOf(paise) }; val t = remember { Animatable(1f) }
    LaunchedEffect(paise) { if (paise != to) { from = from + ((to - from) * t.value).toLong(); to = paise; t.snapTo(0f); t.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) } }
    val shown = if (t.value == 1f && to == paise) paise else (from + ((to - from) * t.value).toLong()) / 100 * 100
    Text(Money.format(shown), modifier.semantics { contentDescription = Money.format(paise) }, style = style, color = color, maxLines = 1, softWrap = false)
}

/**
 * The trader's own scale. The beam tilts by the real split between money coming in and money going out,
 * so the owner sees which way the business leans before reading a figure.
 */
@Composable fun Tarazu(getPaise: Long, payPaise: Long, modifier: Modifier = Modifier, say: String? = null) {
    val all = (getPaise + payPaise).toFloat(); val lean = if (all == 0f) 0f else (getPaise - payPaise) / all
    val tilt = remember { Animatable(0f) }; LaunchedEffect(lean) { tilt.animateTo(lean, spring(.38f, 60f)) }
    Canvas(modifier.fillMaxWidth().height(104.dp).semantics { contentDescription = tr(say ?: if (lean > 0) "More to get than to pay" else if (lean < 0) "More to pay than to get" else "Balanced") }) {
        val c = Offset(size.width / 2, 20.dp.toPx()); val arm = size.width * .29f; val a = -tilt.value * .26f; val gold = Ink.Thread; val w = 3.dp.toPx()
        val l = Offset(c.x - arm * cos(a), c.y - arm * sin(a)); val r = Offset(c.x + arm * cos(a), c.y + arm * sin(a))
        drawLine(gold, c, Offset(c.x, size.height), w, StrokeCap.Round); drawLine(gold, Offset(c.x - 26.dp.toPx(), size.height - w / 2), Offset(c.x + 26.dp.toPx(), size.height - w / 2), w, StrokeCap.Round)
        drawLine(gold, l, r, w, StrokeCap.Round); drawCircle(gold, 6.dp.toPx(), c); drawCircle(Ink.Navy, 2.5.dp.toPx(), c)
        fun pan(p: Offset, share: Float, fill: Color) {
            val h = 34.dp.toPx(); val half = 30.dp.toPx(); val y = p.y + h
            drawLine(gold, p, Offset(p.x - half, y), 1.2.dp.toPx()); drawLine(gold, p, Offset(p.x + half, y), 1.2.dp.toPx())
            // The load grows with its share of the total.
            val load = half * .8f * share.coerceIn(0f, 1f).pow(.5f); if (load > 0) drawArc(fill, 180f, 180f, true, Offset(p.x - load, y - load), Size(load * 2, load * 2))
            drawArc(gold, 0f, 180f, true, Offset(p.x - half, y - 9.dp.toPx()), Size(half * 2, 18.dp.toPx()))
        }
        pan(l, if (all == 0f) 0f else getPaise / all, Color(0xFF7FD1A6)); pan(r, if (all == 0f) 0f else payPaise / all, Color(0xFFD9DEEA))
    }
}

/** A slip torn from a pad: the lower edge is perforated. */
private val Torn = object : Shape { override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
    val r = with(density) { 14.dp.toPx() }; val n = (size.width / with(density) { 14.dp.toPx() }).roundToInt().coerceAtLeast(1); val step = size.width / n; val d = step * .42f
    return Outline.Generic(Path().apply { moveTo(0f, r); quadraticTo(0f, 0f, r, 0f); lineTo(size.width - r, 0f); quadraticTo(size.width, 0f, size.width, r); lineTo(size.width, size.height - d)
        for (i in n downTo 1) quadraticTo(step * (i - .5f), size.height + d * .9f, step * (i - 1), size.height - d); close() })
} }
@Composable fun Parchi(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().shadow(6.dp, Torn, ambientColor = Ink.Navy.copy(alpha = .3f), spotColor = Ink.Navy.copy(alpha = .3f)).background(Ink.Card, Torn).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
@Composable fun Perforation() = Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawLine(Ink.Gold.copy(alpha = .55f), Offset.Zero, Offset(size.width, 0f), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))) }

/** The slip feeds out from the top the first time it is seen, like paper from a counter printer. */
@Composable fun Printed(fresh: Boolean, content: @Composable () -> Unit) { val buzz = rememberBuzz(); val t = remember { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(Unit) { if (fresh) { t.animateTo(1f, tween(750, easing = LinearOutSlowInEasing)); buzz(Buzz.DONE) } }
    Box(Modifier.drawWithContent { clipRect(-40f, -40f, size.width + 40f, size.height * t.value + if (t.value == 1f) 60f else 0f) { this@drawWithContent.drawContent() } }) { content() } }

/** A rubber stamp. It lands once, and lands again only if the word changes. */
@Composable fun Stamp(look: Look, modifier: Modifier = Modifier, color: Color = look.color) {
    val buzz = rememberBuzz(); val t = remember(look.word) { Animatable(0f) }
    LaunchedEffect(look.word) { t.animateTo(1f, tween(230, 120, FastOutLinearInEasing)); buzz(if (look.word == "BLOCK" || look.word == "HOLD") Buzz.STOP else Buzz.DONE) }
    Row(modifier.graphicsLayer { val k = 2.1f - 1.1f * t.value; scaleX = k; scaleY = k; alpha = t.value; rotationZ = -5f }
        .drawBehind { val o = 3.dp.toPx(); drawRoundRect(color, style = Stroke(o), cornerRadius = CornerRadius(10.dp.toPx())); val i = 5.dp.toPx(); drawRoundRect(color, Offset(i, i), Size(size.width - i * 2, size.height - i * 2), CornerRadius(6.dp.toPx()), Stroke(1.dp.toPx())) }
        .padding(horizontal = 18.dp, vertical = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Ico(look.icon, null, color, 28); Text(look.word, color = color, style = AmountStyle, softWrap = false, maxLines = 1)
    }
}

/** What they owe, what this deal adds, and where the limit stands. The part over the limit is striped, so it reads without colour. */
@Composable fun Exposure(duePaise: Long, addPaise: Long, limitPaise: Long, modifier: Modifier = Modifier) {
    // Money paid in advance covers part of the deal first, so only the rest counts against the limit.
    val advance = (-duePaise).coerceAtLeast(0); val due = duePaise.coerceAtLeast(0); val total = (duePaise + addPaise).coerceAtLeast(0); val full = max(total, limitPaise).coerceAtLeast(1) * 1.08f
    val a by animateFloatAsState(due / full, spring(.8f, 200f), label = "due"); val b by animateFloatAsState(total / full, spring(.8f, 200f), label = "total"); val over = total > limitPaise
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(34.dp).semantics { contentDescription = tr(if (advance > 0) "Advance ${Money.format(advance)}, limit ${Money.format(limitPaise)}" else "Owes ${Money.format(due)}, limit ${Money.format(limitPaise)}") }) {
            val y = 10.dp.toPx(); val h = 18.dp.toPx(); val r = CornerRadius(9.dp.toPx()); val lim = limitPaise / full * size.width
            drawRoundRect(Ink.Wash, Offset(0f, y), Size(size.width, h), r)
            val shape = Path().apply { addRoundRect(RoundRect(Rect(0f, y, b * size.width, y + h), r)) }
            clipPath(shape) { drawRect(Ink.Navy, Offset(0f, y), Size(a * size.width, h)); drawRect(Ink.Gold, Offset(a * size.width, y), Size((b - a).coerceAtLeast(0f) * size.width, h))
                if (over) clipRect(lim, y, size.width, y + h) { drawRect(Ink.Warn, Offset(lim, y), Size(size.width, h)); var x = lim - h; while (x < size.width) { drawLine(Color.White.copy(alpha = .45f), Offset(x, y + h), Offset(x + h, y), 3.dp.toPx()); x += 9.dp.toPx() } } }
            drawLine(Ink.Text, Offset(lim, 2.dp.toPx()), Offset(lim, size.height), 2.5.dp.toPx(), StrokeCap.Round); drawCircle(Ink.Text, 4.dp.toPx(), Offset(lim, 4.dp.toPx()))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { if (advance > 0) Key(Ink.Pay, "Advance ${Money.format(advance)}") else Key(Ink.Navy, "Owes ${Money.format(due)}"); if (addPaise > 0) Key(Ink.Gold, "This deal ${Money.format(addPaise)}") }
        Text(if (over) "${Money.format(total - limitPaise)} over the ${Money.format(limitPaise)} limit" else if (advance > 0 && advance >= addPaise) "${Money.format(advance - addPaise)} of their advance is left" else "${Money.format(limitPaise - total)} left of the ${Money.format(limitPaise)} limit", color = if (over) Ink.Warn else Ink.Text, style = MaterialTheme.typography.titleSmall)
    }
}
@Composable fun Key(c: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(10.dp).background(c, RoundedCornerShape(3.dp))); Text(text, style = MaterialTheme.typography.labelSmall, color = Ink.Soft) }

/**
 * A deliberate slide, so nothing is confirmed by a stray touch. The knob follows the finger directly; starting an
 * animation for each movement let the last one cancel the confirmation. It fires once, then waits with the knob held until
 * [working] ends. Nothing is reset when a drag starts, because that callback can arrive after the first movements. It never shows success: only the saved record changes what the screen says. Screen readers get a button.
 */
@Composable fun SlideTo(text: String, color: Color = Ink.Navy, enabled: Boolean = true, working: Boolean = false, onDone: () -> Unit) {
    val buzz = rememberBuzz(); var width by remember { mutableFloatStateOf(1f) }; var x by remember { mutableFloatStateOf(0f) }; var held by remember { mutableStateOf(false) }; var fired by remember { mutableStateOf(false) }
    val knob = with(LocalDensity()) { 64.dp.toPx() }; val end = (width - knob).coerceAtLeast(1f); val done by rememberUpdatedState(onDone); val on = enabled && !working && !fired
    fun fire() { if (!fired) { fired = true; buzz(Buzz.TICK); done() } }
    // Freed when the work ends, or at once if nothing was started.
    LaunchedEffect(fired, working) { if (fired && !working) { kotlinx.coroutines.delay(500); fired = false; x = 0f } }
    val at by animateFloatAsState(if (fired || working) end else if (held) x else 0f, if (held) snap() else spring(.75f, 420f), label = "knob"); val share = { (at / end).coerceIn(0f, 1f) }; val live = enabled || working || fired
    val hint = remember { Animatable(0f) }; LaunchedEffect(on) { if (on) repeat(3) { kotlinx.coroutines.delay(900); hint.snapTo(0f); hint.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) } }
    Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(20.dp)).background(if (live) color else Ink.Wash).onSizeChanged { width = it.width.toFloat() }
        // The knob starts at the screen edge, where phones listen for "go back".
        .systemGestureExclusion()
        .drawBehind { if (live) { drawRoundRect(Color.White.copy(alpha = .14f), size = Size(at + knob, size.height), cornerRadius = CornerRadius(20.dp.toPx()))
            if (on && !held) for (i in 0..2) { val p = (hint.value * 1.6f - i * .2f).coerceIn(0f, 1f); val cx = knob + 8.dp.toPx() + i * 12.dp.toPx(); val h = 6.dp.toPx(); val a = sin(p * PI.toFloat()) * .7f
                drawLine(Color.White.copy(alpha = a), Offset(cx, center.y - h), Offset(cx + h, center.y), 2.5.dp.toPx(), StrokeCap.Round); drawLine(Color.White.copy(alpha = a), Offset(cx + h, center.y), Offset(cx, center.y + h), 2.5.dp.toPx(), StrokeCap.Round) } } }
        .semantics(mergeDescendants = true) { role = Role.Button; if (working || fired) stateDescription = tr("Working"); if (on) onClick(tr(text)) { fire(); true } else disabled() }
        .draggable(rememberDraggableState { d -> held = true; x = (x + d).coerceIn(0f, end) }, Orientation.Horizontal, on, onDragStopped = { held = false; if (x > end * .72f) fire() else x = 0f }), Alignment.CenterStart) {
        Text(if (working || fired) "One moment…" else text, Modifier.fillMaxWidth().padding(start = if (working || fired) 16.dp else 108.dp, end = if (working || fired) 72.dp else 16.dp).graphicsLayer { alpha = if (working || fired) 1f else 1f - share() }, color = if (live) Color.White else Ink.Soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
        Box(Modifier.graphicsLayer { translationX = at }.padding(6.dp).size(52.dp).background(if (live) Color.White else Ink.Line, RoundedCornerShape(15.dp)), Alignment.Center) {
            if (working || fired) CircularProgressIndicator(Modifier.size(24.dp), color = color, strokeWidth = 3.dp) else Ico(R.drawable.ic_chevron_right, null, if (live) color else Ink.Soft, 28) }
    }
}
@Composable private fun LocalDensity() = androidx.compose.ui.platform.LocalDensity.current

/** The mic. Its ring is the real loudness of the voice, not a loop. */
@Composable fun MicOrb(listening: Boolean, level: Float, onClick: () -> Unit) {
    val l by animateFloatAsState(if (listening) .25f + level * .75f else 0f, spring(.5f, 260f), label = "level")
    Box(Modifier.size(108.dp).drawBehind { val r = 35.dp.toPx(); for (i in 3 downTo 1) drawCircle(Ink.Thread.copy(alpha = .10f * i * min(1f, l * 3)), r + l * i * 7.dp.toPx()) }, Alignment.Center) {
        Box(Modifier.size(70.dp).tap(if (listening) "Stop listening" else "Speak the deal", CircleShape, onClick).clip(CircleShape).background(Ink.Thread).semantics { contentDescription = if (listening) "Stop listening" else "Speak the deal" }, Alignment.Center) { Ico(if (listening) R.drawable.ic_stop else R.drawable.ic_mic, null, Ink.Navy, 34) }
    }
}

/**
 * The bill photo with the words the reader really found. Every box is a line ML Kit returned; a gold box is one
 * that filled a field below. Nothing is drawn where nothing was read.
 */
@Composable fun ScanView(img: ImageBitmap, scan: Scan?, used: Set<String>, modifier: Modifier = Modifier) {
    val sweep = remember { Animatable(if (scan?.seen == false) 0f else 1f) }; LaunchedEffect(scan) { if (scan != null && !scan.seen) { scan.seen = true; sweep.snapTo(0f); sweep.animateTo(1f, tween(1400, easing = LinearEasing)) } }
    val tall = scan?.lines?.takeIf { it.isNotEmpty() }?.let { l -> val top = l.minOf { it.t }; val bot = l.maxOf { it.b }; val pad = (bot - top) * .08f + scan.h * .02f; Rect(0f, (top - pad).coerceAtLeast(0f), scan.w.toFloat(), (bot + pad).coerceAtMost(scan.h.toFloat())) } ?: Rect(0f, 0f, scan?.w?.toFloat() ?: img.width.toFloat(), scan?.h?.toFloat() ?: img.height.toFloat())
    Canvas(modifier.fillMaxWidth().aspectRatio((tall.width / tall.height).coerceIn(.85f, 2.4f)).clip(RoundedCornerShape(16.dp)).background(Ink.Deep).semantics { contentDescription = "Photo." + (scan?.let { " ${it.lines.size} lines of text found" + if (used.isEmpty()) "." else ", ${used.size} used." } ?: "") }) {
        val k = min(size.width / tall.width, size.height / tall.height); val ox = (size.width - tall.width * k) / 2; val oy = (size.height - tall.height * k) / 2; val px = img.width / (scan?.w?.toFloat() ?: img.width.toFloat())
        drawImage(img, IntOffset(0, (tall.top * px).toInt()), IntSize(img.width, (tall.height * px).toInt()), IntOffset(ox.toInt(), oy.toInt()), IntSize((tall.width * k).toInt(), (tall.height * k).toInt()))
        val y = size.height * sweep.value
        scan?.lines?.forEach { b -> val t = oy + (b.t - tall.top) * k; if (t < y) { val on = used.any { u -> b.text.contains(u, true) || b.text.length > 2 && u.contains(b.text) }; val o = Offset(ox + b.l * k - 4f, t - 3f); val s = Size((b.r - b.l) * k + 8f, (b.b - b.t) * k + 6f)
            drawRoundRect(if (on) Ink.Thread.copy(alpha = .30f) else Color.White.copy(alpha = .10f), o, s, CornerRadius(8f)); drawRoundRect(if (on) Ink.Gold else Ink.Soft.copy(alpha = .5f), o, s, CornerRadius(8f), Stroke(if (on) 2.dp.toPx() else 1.dp.toPx())) } }
        if (sweep.value < 1f) { drawRect(Brush.verticalGradient(listOf(Color.Transparent, Ink.Thread.copy(alpha = .45f)), y - 60.dp.toPx(), y), Offset(0f, (y - 60.dp.toPx()).coerceAtLeast(0f)), Size(size.width, min(y, 60.dp.toPx()))); drawLine(Ink.Thread, Offset(0f, y), Offset(size.width, y), 2.5.dp.toPx()) }
    }
}

data class Step(val title: String, val sub: String?, val done: Boolean, val color: Color = Ink.Pay)
@Composable fun Timeline(steps: List<Step>) = Column { steps.forEachIndexed { i, s -> Row(Modifier.height(IntrinsicSize.Min).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Canvas(Modifier.width(18.dp).fillMaxHeight()) { val x = size.width / 2; val cy = 12.dp.toPx(); if (i < steps.lastIndex) drawLine(if (steps[i + 1].done) s.color else Ink.Line, Offset(x, cy), Offset(x, size.height + cy), 2.5.dp.toPx()); drawCircle(if (s.done) s.color else Ink.Card, 7.dp.toPx(), Offset(x, cy)); drawCircle(if (s.done) s.color else Ink.Soft, 7.dp.toPx(), Offset(x, cy), style = Stroke(2.dp.toPx())) }
    Column(Modifier.weight(1f).padding(bottom = 14.dp)) { Text(s.title, style = MaterialTheme.typography.titleSmall, color = if (s.done) Ink.Text else Ink.Soft); if (s.sub != null) Soft(s.sub) }
} } }

/** A plain horizontal bar with its own label and figure. Losses are drawn in red and say so. */
@Composable fun BarRow(label: String, value: Long, max: Long, text: String, color: Color = Ink.Navy) { val w by animateFloatAsState(if (max <= 0) 0f else (abs(value).toFloat() / max).coerceIn(0f, 1f), spring(.8f, 160f), label = "bar")
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Row { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(text, style = MaterialTheme.typography.titleSmall, color = if (value < 0) Ink.Block else Ink.Text) }
        Canvas(Modifier.fillMaxWidth().height(10.dp)) { val r = CornerRadius(5.dp.toPx()); drawRoundRect(Ink.Wash, cornerRadius = r); if (w > 0) drawRoundRect(if (value < 0) Ink.Block else color, size = Size(max(size.width * w, size.height), size.height), cornerRadius = r) } } }

/** One thing that happened today. Money in sits above the thread, money out below, deals on it. */
data class Bead(val at: Long, val paise: Long, val title: String, val side: Int, val color: Color, val to: String?)

/**
 * Aaj ki dori: the day as a thread from morning to night. Each bead is a saved record at its real time, sized by its
 * amount. The thread is solid up to now and dashed ahead, because the rest of the day has not happened.
 */
@Composable fun DayThread(beads: List<Bead>, now: java.time.LocalTime, open: (String) -> Unit) {
    var picked by remember(beads) { mutableStateOf(beads.maxByOrNull { it.at }) }; val grow = remember { Animatable(0f) }; LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }; val buzz = rememberBuzz(); var w by remember { mutableFloatStateOf(1f) }
    val zone = java.time.ZoneId.systemDefault(); fun hour(t: java.time.LocalTime) = t.hour + t.minute / 60f
    val times = beads.map { hour(java.time.Instant.ofEpochMilli(it.at).atZone(zone).toLocalTime()) }; val from = min(6f, times.minOrNull() ?: 6f).let { floor(it) }; val to = max(22f, max(hour(now), times.maxOrNull() ?: 0f)).let { ceil(it) }; val top = beads.maxOfOrNull { it.paise }?.coerceAtLeast(1) ?: 1
    val pad = with(LocalDensity()) { 14.dp.toPx() }; fun x(h: Float) = pad + (h - from) / (to - from) * (w - pad * 2)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.fillMaxWidth().height(96.dp).onSizeChanged { w = it.width.toFloat() }.semantics { contentDescription = beads.joinToString(". ") { "${stamp(it.at).substringAfter(", ")}, ${it.title}, ${Money.format(it.paise)}" } }
            .pointerInput(beads, w) { detectTapGestures { p -> beads.indices.minByOrNull { abs(x(times[it]) - p.x) }?.let { i -> buzz(Buzz.TICK); picked = beads[i] } } }) {
            val y = size.height / 2; val n = x(hour(now)) * grow.value
            drawLine(Ink.Line, Offset(n, y), Offset(size.width - pad, y), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx()))); drawLine(Ink.Gold, Offset(pad, y), Offset(n, y), 2.5.dp.toPx(), StrokeCap.Round)
            drawLine(Ink.Navy, Offset(n, y - 9.dp.toPx()), Offset(n, y + 9.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
            beads.forEachIndexed { i, b -> val px = x(times[i]); if (px <= n + 2) { val r = (4 + 6 * sqrt(b.paise.toFloat() / top)).dp.toPx(); val py = y - b.side * 30.dp.toPx()
                if (b.side != 0) drawLine(b.color.copy(alpha = .55f), Offset(px, y), Offset(px, py), 1.5.dp.toPx()); if (b == picked) drawCircle(b.color.copy(alpha = .18f), r + 6.dp.toPx(), Offset(px, py)); drawCircle(Ink.Card, r + 1.5.dp.toPx(), Offset(px, py)); drawCircle(b.color, r, Offset(px, py)) } }
        }
        Row(Modifier.fillMaxWidth()) { for (h in listOf(from.toInt(), ((from + to) / 2).toInt(), to.toInt())) { Text(java.time.LocalTime.of(h % 24, 0).format(dates("h a")), Modifier.weight(1f), color = Ink.Soft, style = MaterialTheme.typography.labelSmall, textAlign = if (h == from.toInt()) TextAlign.Start else if (h == to.toInt()) TextAlign.End else TextAlign.Center) } }
        picked?.let { b -> androidx.compose.animation.AnimatedContent(b, label = "bead") { x -> Row(Modifier.fillMaxWidth().let { m -> if (x.to != null) m.tap("Open") { open(x.to) } else m }.background(x.color.copy(alpha = .08f), RoundedCornerShape(12.dp)).padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(x.color, CircleShape)); Column(Modifier.weight(1f)) { Text(x.title, style = MaterialTheme.typography.titleSmall); Soft(stamp(x.at).substringAfter(", ")) }; Text(Money.format(x.paise), style = MaterialTheme.typography.titleMedium) } } }
    }
}

/** A balance as it rose and fell, worked out from every khata entry, with the credit limit drawn across it. */
@Composable fun BalanceLine(points: List<Pair<Long, Long>>, limit: Long?, modifier: Modifier = Modifier) {
    if (points.size < 2) return; val t = remember { Animatable(0f) }; LaunchedEffect(Unit) { t.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val hi = max(points.maxOf { it.second }, limit ?: 0).coerceAtLeast(1) * 1.12f; val lo = min(points.minOf { it.second }, 0L) * 1.12f; val a = points.first().first; val b = max(points.last().first, a + 1)
    Canvas(modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = tr("Balance from ${stamp(a)} to ${stamp(b)}. Highest ${Money.format(points.maxOf { it.second })}.") }) {
        fun at(p: Pair<Long, Long>) = Offset((p.first - a).toFloat() / (b - a) * size.width, size.height * (1 - (p.second - lo) / (hi - lo)))
        val zero = at(0L to 0L).y; val path = Path(); points.forEachIndexed { i, p -> val o = at(p); if (i == 0) path.moveTo(o.x, o.y) else { path.lineTo(o.x, at(points[i - 1]).y); path.lineTo(o.x, o.y) } }
        val fill = Path().apply { addPath(path); lineTo(size.width, zero); lineTo(0f, zero); close() }
        clipRect(right = size.width * t.value, top = -8f, bottom = size.height + 8f) { drawPath(fill, Brush.verticalGradient(listOf(Ink.Thread.copy(alpha = .38f), Ink.Thread.copy(alpha = .03f)))); drawPath(path, Ink.Thread, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        drawLine(Color.White.copy(alpha = .25f), Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx())
        if (limit != null) { val y = at(0L to limit).y; drawLine(Color(0xFFFFB38A), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))) }
        if (t.value == 1f) { val e = at(points.last()); drawCircle(Ink.Navy, 6.dp.toPx(), Offset(e.x - 5.dp.toPx(), e.y)); drawCircle(Ink.Thread, 4.dp.toPx(), Offset(e.x - 5.dp.toPx(), e.y)) }
    }
}

/** Who holds your money: one strip, each buyer's part as wide as what they owe. Parts are separated and labelled, not only coloured. */
@Composable fun ShareStrip(parts: List<Triple<String, Long, String>>, open: (String) -> Unit) { val all = parts.sumOf { it.second }.coerceAtLeast(1); val t = remember { Animatable(0f) }; LaunchedEffect(Unit) { t.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val shades = listOf(Ink.Thread, Color(0xFFB9C4DC), Color(0xFF8FDDB4), Color(0xFFE9A77C), Color(0xFF8797BC)); val shown = parts.take(4); val rest = parts.drop(4).sumOf { it.second }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp).graphicsLayer { scaleX = t.value; transformOrigin = TransformOrigin(0f, .5f) }.clip(RoundedCornerShape(12.dp)), Arrangement.spacedBy(3.dp)) { shown.forEachIndexed { i, (n, p, id) -> Box(Modifier.weight((p.toFloat() / all).coerceAtLeast(.04f)).fillMaxHeight().tap(n, RoundedCornerShape(4.dp)) { open("party/$id") }.background(shades[i]).semantics { contentDescription = "$n, ${Money.format(p)}" }, Alignment.Center) { if (p * 5 >= all) androidx.compose.material3.Text("${(p * 100 + all / 2) / all}%", color = Ink.Navy, style = MaterialTheme.typography.titleSmall) } }; if (rest > 0) Box(Modifier.weight((rest.toFloat() / all).coerceAtLeast(.04f)).fillMaxHeight().background(shades[4])) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { shown.forEachIndexed { i, (n, p, _) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(10.dp).background(shades[i], RoundedCornerShape(3.dp))); androidx.compose.material3.Text("$n ${Money.format(p)}", style = MaterialTheme.typography.labelSmall, color = Ink.Mist) } }; if (rest > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(10.dp).background(shades[4], RoundedCornerShape(3.dp))); Text("Others ${Money.format(rest)}", style = MaterialTheme.typography.labelSmall, color = Ink.Mist) } }
    }
}
