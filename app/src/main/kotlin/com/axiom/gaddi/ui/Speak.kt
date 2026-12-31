package com.axiom.gaddi.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.axiom.gaddi.R
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.device.Voice
import com.axiom.gaddi.rules.Show
import com.axiom.gaddi.rules.Tongue

/** The language last spoken in, else the display language. */
fun spoken(c: android.content.Context) = Mode.choice(c, "voice")?.let { v -> Tongue.entries.firstOrNull { it.name == v } } ?: when (Lang.now) { Show.GU -> Tongue.GU; Show.MR -> Tongue.MR; else -> Tongue.HI }

/**
 * Every place that takes speech uses this: tap, speak, see the words arrive, correct them. [onWords] gets the words as they
 * come and once more when finished. If the phone cannot listen in this language, the other ways in are offered here.
 */
@Composable fun SpeakPanel(example: String, showExample: Boolean = true, onLang: (Tongue) -> Unit = {}, beforeListening: () -> Unit = {}, onWords: (String, Boolean) -> Unit) {
    val c = LocalContext.current; val voice = remember { Voice(c) }; DisposableEffect(Unit) { onDispose { voice.close() } }
    var lang by remember { mutableStateOf(spoken(c)) }; LaunchedEffect(lang) { onLang(lang) }; val buzz = rememberBuzz(); val words by rememberUpdatedState(onWords)
    LaunchedEffect(voice.partial) { if (voice.partial.isNotBlank()) words(voice.partial, false) }
    fun listen() { beforeListening(); buzz(Buzz.TICK); voice.start(lang) { buzz(Buzz.DONE); words(it, true) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) listen() else voice.problem = "Allow the microphone to speak, or type it." }
    val window = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { voice.problem = null; words(it, true) } }
    fun openWindow() { runCatching { window.launch(Voice.ask(lang).putExtra(RecognizerIntent.EXTRA_PROMPT, tr(example))) }.onFailure { voice.problem = "The phone's voice window did not open. Type it instead." } }
    val canWindow = remember { Voice.hasWindow(c) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(112.dp), Alignment.Center) {
            if (voice.listening) Wave(voice.levels, Modifier.matchParentSize())
            MicOrb(voice.listening, voice.level) { if (voice.listening) voice.stop() else if (!voice.available && canWindow) openWindow() else if (!voice.available || ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen() else ask.launch(Manifest.permission.RECORD_AUDIO) }
        }
        AnimatedContent(when { voice.listening && voice.partial.isNotBlank() -> "Tap the square when you finish"; voice.listening -> "Listening…"; else -> "Tap and speak" }, transitionSpec = { fadeIn(tween(160)).togetherWith(fadeOut(tween(90))) }, label = "state") { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge) }
        if (!voice.listening && showExample) Soft(example, Modifier.padding(horizontal = 12.dp), color = Ink.Mist)
        voice.notice?.let { Soft(it, color = Ink.Thread) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) { Tongue.entries.filter { it != Tongue.GU }.forEach { t -> val on = t == lang; Box(Modifier.tap { if (!voice.listening) { lang = t; Mode.choose(c, "voice", t.name) } }.clip(RoundedCornerShape(12.dp)).background(if (on) Color.White.copy(alpha = .16f) else Color.Transparent).heightIn(min = 48.dp).padding(horizontal = 12.dp).semantics { selected = on }, Alignment.Center) { Text(t.label, color = if (on) Ink.Thread else Color.White, style = MaterialTheme.typography.labelMedium) } } }
        voice.problem?.let { Column(Modifier.fillMaxWidth().background(Color.White.copy(alpha = .10f), RoundedCornerShape(16.dp)).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_warning, null, Ink.Thread, 20); Soft(it, color = Color.White) }
            if (voice.stuck && canWindow && voice.available) Second("Use the phone's voice window", color = Ink.Thread, icon = R.drawable.ic_mic) { openWindow() }
        } }
    }
}

/** The real loudness of the last few seconds, drawn out from the middle like grain poured either side. */
@Composable private fun Wave(levels: List<Float>, modifier: Modifier) = Canvas(modifier) {
    val gap = 7.dp.toPx(); val mid = center.x; val clear = 58.dp.toPx()
    levels.asReversed().forEachIndexed { i, v -> val x = clear + i * gap; if (x < mid) { val h = (3.dp.toPx() + v * 34.dp.toPx()); val a = (1f - x / mid).coerceIn(.08f, 1f)
        for (s in listOf(-1, 1)) drawLine(Ink.Thread.copy(alpha = a), Offset(mid + s * x, center.y - h / 2), Offset(mid + s * x, center.y + h / 2), 3.dp.toPx(), StrokeCap.Round) } }
}

/**
 * The sentence with the words GallaPay used lit up in gold, one after another in the order they were spoken. It shows what was
 * understood and what was passed over, so a wrong reading is easy to spot.
 */
@Composable fun HeardWords(text: String, used: List<String>, onEdit: () -> Unit) {
    val spans = remember(text, used) { used.distinct().filter { it.isNotBlank() }.mapNotNull { u -> text.indexOf(u, ignoreCase = true).takeIf { it >= 0 }?.let { it until it + u.length } }.sortedBy { it.first }.fold(emptyList<IntRange>()) { a, r -> if (a.isNotEmpty() && r.first <= a.last().last) a else a + listOf(r) } }
    val t = remember { Animatable(0f) }; LaunchedEffect(spans) { t.animateTo(spans.size.toFloat(), tween(260 * spans.size.coerceAtLeast(1), easing = LinearEasing)) }
    Row(Modifier.fillMaxWidth().tap("Change the words", onClick = onEdit).background(Color.White.copy(alpha = .08f), RoundedCornerShape(16.dp)).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(buildAnnotatedString { var at = 0; spans.forEachIndexed { i, r -> withStyle(SpanStyle(Color.White.copy(alpha = .62f))) { append(text.substring(at, r.first)) }; val k = (t.value - i).coerceIn(0f, 1f)
            withStyle(SpanStyle(lerpColor(Color.White.copy(alpha = .62f), Ink.Thread, k), fontWeight = FontWeight(500 + (300 * k).toInt()))) { append(text.substring(r)) }; at = r.last + 1 }; withStyle(SpanStyle(Color.White.copy(alpha = .62f))) { append(text.substring(at)) } }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Ico(R.drawable.ic_edit_note, "Change the words", Ink.Mist)
    }
}
private fun lerpColor(a: Color, b: Color, k: Float) = androidx.compose.ui.graphics.lerp(a, b, k)
