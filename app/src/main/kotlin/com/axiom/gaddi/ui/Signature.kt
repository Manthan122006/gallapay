package com.axiom.gaddi.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
@Composable fun Tarazu(getPaise: Long, payPaise: Long, modifier: Modifier = Modifier) {
    val all = (getPaise + payPaise).toFloat(); val lean = if (all == 0f) 0f else (getPaise - payPaise) / all
    val tilt = remember { Animatable(0f) }; LaunchedEffect(lean) { tilt.animateTo(lean, spring(.38f, 60f)) }
    Canvas(modifier.fillMaxWidth().height(104.dp).semantics { contentDescription = if (lean > 0) "More to get than to pay" else if (lean < 0) "More to pay than to get" else "Balanced" }) {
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
        Ico(look.icon, null, color, 28); Text(look.word, color = color, style = AmountStyle, maxLines = 1)
    }
}

/** What they owe, what this deal adds, and where the limit stands. The part over the limit is striped, so it reads without colour. */
@Composable fun Exposure(duePaise: Long, addPaise: Long, limitPaise: Long, modifier: Modifier = Modifier) {
    val due = duePaise.coerceAtLeast(0); val total = due + addPaise; val full = max(total, limitPaise).coerceAtLeast(1) * 1.08f
    val a by animateFloatAsState(due / full, spring(.8f, 200f), label = "due"); val b by animateFloatAsState(total / full, spring(.8f, 200f), label = "total"); val over = total > limitPaise
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(34.dp).semantics { contentDescription = "Owes ${Money.format(due)}, this deal ${Money.format(addPaise)}, limit ${Money.format(limitPaise)}" }) {
            val y = 10.dp.toPx(); val h = 18.dp.toPx(); val r = CornerRadius(9.dp.toPx()); val lim = limitPaise / full * size.width
            drawRoundRect(Ink.Wash, Offset(0f, y), Size(size.width, h), r)
            val shape = Path().apply { addRoundRect(RoundRect(Rect(0f, y, b * size.width, y + h), r)) }
            clipPath(shape) { drawRect(Ink.Navy, Offset(0f, y), Size(a * size.width, h)); drawRect(Ink.Gold, Offset(a * size.width, y), Size((b - a).coerceAtLeast(0f) * size.width, h))
                if (over) clipRect(lim, y, size.width, y + h) { drawRect(Ink.Warn, Offset(lim, y), Size(size.width, h)); var x = lim - h; while (x < size.width) { drawLine(Color.White.copy(alpha = .45f), Offset(x, y + h), Offset(x + h, y), 3.dp.toPx()); x += 9.dp.toPx() } } }
            drawLine(Ink.Text, Offset(lim, 2.dp.toPx()), Offset(lim, size.height), 2.5.dp.toPx(), StrokeCap.Round); drawCircle(Ink.Text, 4.dp.toPx(), Offset(lim, 4.dp.toPx()))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Key(Ink.Navy, "Owes ${Money.format(due)}"); if (addPaise > 0) Key(Ink.Gold, "This deal ${Money.format(addPaise)}") }
        Text(if (over) "${Money.format(total - limitPaise)} over the ${Money.format(limitPaise)} limit" else "${Money.format(limitPaise - total)} left of the ${Money.format(limitPaise)} limit", color = if (over) Ink.Warn else Ink.Text, style = MaterialTheme.typography.titleSmall)
    }
}
@Composable fun Key(c: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(10.dp).background(c, RoundedCornerShape(3.dp))); Text(text, style = MaterialTheme.typography.labelSmall, color = Ink.Soft) }

/** A deliberate slide, so a deal or approval cannot be confirmed by a stray touch. Screen readers get a normal button. */
@Composable fun SlideTo(text: String, color: Color = Ink.Navy, enabled: Boolean = true, onDone: () -> Unit) {
    val buzz = rememberBuzz(); val scope = rememberCoroutineScope(); var width by remember { mutableFloatStateOf(1f) }; val x = remember { Animatable(0f) }; val knob = with(LocalDensity()) { 60.dp.toPx() }; val end = (width - knob).coerceAtLeast(1f)
    val done by rememberUpdatedState(onDone)
    Box(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(18.dp)).background(if (enabled) color else Ink.Wash).onSizeChanged { width = it.width.toFloat() }
        .semantics(mergeDescendants = true) { role = Role.Button; if (enabled) onClick(text) { done(); true } else disabled() }
        .draggable(rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d).coerceIn(0f, end)) } }, Orientation.Horizontal, enabled, onDragStopped = { if (x.value > end * .82f) { x.animateTo(end, tween(90)); buzz(Buzz.TICK); done() }; x.animateTo(0f, spring(.7f, 300f)) }), Alignment.CenterStart) {
        Text(text, Modifier.fillMaxWidth().padding(start = 68.dp, end = 16.dp).graphicsLayer { alpha = 1f - x.value / end }, color = if (enabled) Color.White else Ink.Soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
        Box(Modifier.graphicsLayer { translationX = x.value }.padding(6.dp).size(48.dp).background(if (enabled) Color.White else Ink.Line, RoundedCornerShape(13.dp)), Alignment.Center) { Ico(R.drawable.ic_chevron_right, null, if (enabled) color else Ink.Soft, 28) }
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
        scan?.lines?.forEach { b -> val t = oy + (b.t - tall.top) * k; if (t < y) { val on = used.any { u -> b.text.contains(u, true) || u.contains(b.text, true) }; val o = Offset(ox + b.l * k - 4f, t - 3f); val s = Size((b.r - b.l) * k + 8f, (b.b - b.t) * k + 6f)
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
