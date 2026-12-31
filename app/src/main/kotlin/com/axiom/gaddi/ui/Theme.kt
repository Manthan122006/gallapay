package com.axiom.gaddi.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.axiom.gaddi.R
import com.axiom.gaddi.rules.Decision
import com.axiom.gaddi.rules.Money

/**
 * Ledger Clarity: warm paper, navy ink, one gold thread, and colour only where it carries meaning.
 * HOLD and WARN are darker than the brand values so white text on them stays readable in sunlight.
 */
object Ink {
    val Navy = Color(0xFF1B2A4A); val Deep = Color(0xFF131F38); val Gold = Color(0xFFB8892B); val Thread = Color(0xFFE3BE6C); /** Quiet words on navy. */ val Mist = Color(0xFFC9D0DF); val Mint = Color(0xFF8FDDB4)
    val Paper = Color(0xFFF7F3E9); val Card = Color(0xFFFFFEFB); val Wash = Color(0xFFEFE8D8)
    val Line = Color(0xFFE2DAC7); val Text = Color(0xFF1A1D23); val Soft = Color(0xFF565D6B)
    val Pay = Color(0xFF1E7A4C); val Hold = Color(0xFFA05E00); val Block = Color(0xFFB3261E); val Warn = Color(0xFFB04E0A)
}

@OptIn(ExperimentalTextApi::class)
private val Manrope = FontFamily(listOf(400, 500, 600, 700, 800).map {
    Font(R.font.manrope, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
private fun style(size: Int, weight: Int, line: Int, track: Double = 0.0) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = track.sp, fontFeatureSettings = "tnum")
val HeroStyle = style(40, 800, 46, -1.0)
val AmountStyle = style(30, 800, 36, -0.5)

@Composable fun GaddiTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = Ink.Navy, onPrimary = Color.White, primaryContainer = Color(0xFFE4E8F1), onPrimaryContainer = Ink.Navy,
        secondary = Ink.Navy, onSecondary = Color.White, secondaryContainer = Color(0xFFF3E8CF), onSecondaryContainer = Ink.Navy, tertiary = Ink.Gold,
        background = Ink.Paper, onBackground = Ink.Text, surface = Ink.Paper, onSurface = Ink.Text, surfaceVariant = Ink.Wash, onSurfaceVariant = Ink.Soft,
        surfaceContainerLowest = Ink.Card, surfaceContainerLow = Ink.Card, surfaceContainer = Ink.Card, surfaceContainerHigh = Ink.Card, surfaceContainerHighest = Ink.Wash,
        outline = Color(0xFF8C8674), outlineVariant = Ink.Line, error = Ink.Block, onError = Color.White,
    ),
    typography = Typography(
        headlineLarge = style(30, 800, 36, -0.5), headlineMedium = style(26, 800, 32, -0.3), titleLarge = style(20, 700, 26), titleMedium = style(16, 700, 22), titleSmall = style(14, 700, 20),
        bodyLarge = style(16, 500, 24), bodyMedium = style(16, 500, 24), bodySmall = style(14, 500, 20),
        labelLarge = style(16, 700, 22), labelMedium = style(14, 600, 18), labelSmall = style(12, 600, 16),
    ),
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(28.dp)),
    content = content,
)

/** One light tap for a step, a firm one when something is confirmed, a double one when GallaPay stops you. */
enum class Buzz { TICK, DONE, STOP }
@Composable fun rememberBuzz(): (Buzz) -> Unit { val v = LocalView.current; return remember(v) { { b -> v.performHapticFeedback(when {
    b == Buzz.TICK -> HapticFeedbackConstants.CLOCK_TICK; Build.VERSION.SDK_INT < 30 -> HapticFeedbackConstants.LONG_PRESS; b == Buzz.DONE -> HapticFeedbackConstants.CONFIRM; else -> HapticFeedbackConstants.REJECT }) } } }

/** Anything pressable gives a little, so a tap is felt before the next screen arrives. */
@Composable fun Modifier.press(source: MutableInteractionSource): Modifier { val down by source.collectIsPressedAsState(); val k = animateFloatAsState(if (down) .97f else 1f, spring(.6f, 900f), label = "press"); return graphicsLayer { scaleX = k.value; scaleY = k.value } }
@Composable fun Modifier.tap(label: String? = null, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp), onClick: () -> Unit): Modifier { val s = remember { MutableInteractionSource() }; return press(s).clip(shape).clickable(s, ripple(), role = Role.Button, onClickLabel = label?.let(::tr), onClick = onClick) }

data class Look(val word: String, val color: Color, @DrawableRes val icon: Int)
val Decision.look get() = when (this) {
    Decision.PAY -> Look("PAY", Ink.Pay, R.drawable.ic_check_circle)
    Decision.WARN -> Look("WARN", Ink.Warn, R.drawable.ic_warning)
    Decision.HOLD -> Look("HOLD", Ink.Hold, R.drawable.ic_pause_circle)
    Decision.BLOCK -> Look("BLOCK", Ink.Block, R.drawable.ic_block)
}

@Composable fun Ico(@DrawableRes id: Int, label: String? = null, tint: Color = LocalContentColor.current, size: Int = 24) =
    Icon(painterResource(id), label?.let(::tr), Modifier.size(size.dp), tint)

/** Always icon + word + colour, so it reads in sunlight and for colour-blind owners. */
@Composable fun StatusChip(l: Look) = Row(
    Modifier.clip(RoundedCornerShape(6.dp)).background(l.color.copy(alpha = .10f)).padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) { Ico(l.icon, null, l.color, 16); Text(l.word, color = l.color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold) }

@Composable fun Amount(paise: Long, color: Color = Ink.Text) = Rolling(paise, AmountStyle, color)
@Composable fun Soft(text: String, modifier: Modifier = Modifier, color: Color = Ink.Soft) = Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall)
@Composable fun Heading(text: String, modifier: Modifier = Modifier, end: String? = null, onEnd: () -> Unit = {}) = Row(modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (end != null) TextButton(onEnd) { Text(end) }
}

/** A sheet of paper. Give it an [edge] only when it needs the owner's attention. */
@Composable fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, edge: Color? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().let { if (onClick != null) it.tap(onClick = onClick) else it }.clip(RoundedCornerShape(16.dp)).background(Ink.Card)
        .drawBehind { if (edge != null) { drawRect(edge.copy(alpha = .07f)); drawRect(edge, size = Size(4.dp.toPx(), size.height)) } }.padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
)
/** Rows on one sheet with a ruled line between them, like a khata page. */
@Composable fun <T> Ledger(rows: List<T>, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) = Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.Card).padding(horizontal = 16.dp, vertical = 4.dp)) {
    rows.forEachIndexed { i, r -> if (i > 0) HorizontalDivider(color = Ink.Line); row(r) }
}

/** Ledger line: what on the left, how much on the right. */
@Composable fun Line(title: String, sub: String? = null, end: String? = null, endColor: Color = Ink.Text, @DrawableRes icon: Int? = null, tint: Color = Ink.Navy, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).let { if (onClick != null) it.tap(onClick = onClick) else it }.padding(vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    if (icon != null) Box(Modifier.size(40.dp).background(tint.copy(alpha = .09f), CircleShape), Alignment.Center) { Ico(icon, null, tint, 20) }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sub != null) Soft(sub)
    }
    if (end != null) Text(end, color = endColor, style = MaterialTheme.typography.titleMedium)
    trailing?.invoke()
}
@Composable fun Fact(label: String, value: String, strong: Boolean = false, color: Color = Ink.Text) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.weight(1f), color = Ink.Soft, style = MaterialTheme.typography.bodySmall)
    Text(value, color = color, textAlign = TextAlign.End, style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
}

@Composable fun Main(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Ink.Navy, @DrawableRes icon: Int? = null, onClick: () -> Unit) { val s = remember { MutableInteractionSource() }
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp).press(s), enabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White, disabledContainerColor = Ink.Wash, disabledContentColor = Ink.Soft), interactionSource = s) {
        if (icon != null) { Ico(icon); Spacer(Modifier.width(8.dp)) }; Text(text, textAlign = TextAlign.Center)
    } }
@Composable fun Second(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Ink.Navy, @DrawableRes icon: Int? = null, onClick: () -> Unit) { val s = remember { MutableInteractionSource() }
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 50.dp).press(s), enabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = color.copy(alpha = .09f), contentColor = color, disabledContainerColor = Ink.Wash, disabledContentColor = Ink.Soft), interactionSource = s, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        if (icon != null) { Ico(icon, size = 20); Spacer(Modifier.width(8.dp)) }; Text(text, textAlign = TextAlign.Center)
    } }

@Composable fun Entry(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, number: Boolean = false, hint: String? = null, error: Boolean = false, lines: Int = 1) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, isError = error, singleLine = lines == 1, minLines = lines,
    supportingText = hint?.let { { Text(it, style = MaterialTheme.typography.labelSmall) } }, shape = RoundedCornerShape(12.dp),
    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Ink.Card, focusedContainerColor = Ink.Card, errorContainerColor = Ink.Card),
    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
)

@Composable fun <T> Chips(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit) { val buzz = rememberBuzz(); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { o -> FilterChip(o == selected, { buzz(Buzz.TICK); onPick(o) }, { Text(label(o)) }, Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp), border = null,
        colors = FilterChipDefaults.filterChipColors(containerColor = Ink.Wash, labelColor = Ink.Text, selectedContainerColor = Ink.Navy, selectedLabelColor = Color.White)) }
} }

@Composable fun Empty(@DrawableRes icon: Int, title: String, body: String, action: String? = null, onAction: () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    // A blank khata page: three ruled lines waiting for the first entry.
    Box(Modifier.size(132.dp, 96.dp).clip(RoundedCornerShape(12.dp)).background(Ink.Card).drawBehind { for (i in 1..3) drawLine(Ink.Line, Offset(16.dp.toPx(), size.height * i / 4), Offset(size.width - 16.dp.toPx(), size.height * i / 4), 1.5.dp.toPx()); drawLine(Ink.Gold.copy(alpha = .5f), Offset(size.width * .74f, 0f), Offset(size.width * .74f, size.height), 1.5.dp.toPx()) }, Alignment.Center) { Box(Modifier.background(Ink.Card, CircleShape).padding(10.dp)) { Ico(icon, null, Ink.Gold, 36) } }
    Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge); Text(body, color = Ink.Soft, textAlign = TextAlign.Center); if (action != null) Main(action, onClick = onAction)
}
/** Ruled lines breathing where the records will appear. */
@Composable fun Loading() { val a = rememberInfiniteTransition(label = "wait").animateFloat(.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Column(Modifier.fillMaxWidth().padding(20.dp).semantics { contentDescription = tr("Loading") }.graphicsLayer { alpha = a.value }, verticalArrangement = Arrangement.spacedBy(16.dp)) { listOf(.5f, 1f, .85f, .95f, .6f).forEachIndexed { i, w -> Box(Modifier.fillMaxWidth(w).height(if (i == 0) 32.dp else 52.dp).background(Ink.Wash, RoundedCornerShape(12.dp))) } } }

/** Paints the strip behind the clock to match the top of the screen. */
@Composable fun Top(color: Color) { val a = LocalActivity.current; SideEffect { a.top = color } }

@Composable private fun Bar(title: String, back: (() -> Unit)?, dark: Boolean, color: Color, actions: @Composable RowScope.() -> Unit) = CompositionLocalProvider(LocalContentColor provides if (dark) Color.White else Ink.Text) {
    Row(Modifier.fillMaxWidth().background(color).heightIn(min = 60.dp).padding(start = if (back != null) 4.dp else 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(back) { Ico(R.drawable.ic_arrow_back, "Back") }
        Text(title, Modifier.weight(1f).semantics { heading() }, maxLines = if (back == null) 2 else 1, overflow = TextOverflow.Ellipsis, style = if (back == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge); actions()
    }
}
@Composable private fun Foot(bottom: @Composable ColumnScope.() -> Unit) = Surface(color = Ink.Card, shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = bottom) }

/** [hero] is the full-width coloured top of a screen. It scrolls with the page. */
@Composable fun Page(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, bottom: (@Composable ColumnScope.() -> Unit)? = null, color: Color = Ink.Paper, hero: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val top by animateColorAsState(color, tween(350), label = "top"); val dark = color != Ink.Paper; Top(color)
    Column(Modifier.fillMaxSize().background(Ink.Paper)) {
        Bar(title, back, dark, top, actions)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (hero != null) CompositionLocalProvider(LocalContentColor provides if (dark) Color.White else Ink.Text) { Column(Modifier.fillMaxWidth().background(top, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = hero) }
            Column(Modifier.padding(horizontal = 16.dp).padding(top = if (hero != null) 16.dp else 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
        if (bottom != null) Foot(bottom)
    }
}
/** For lists that can grow long. Only the rows on screen are built. */
@Composable fun LazyPage(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) { Top(Ink.Paper)
    Column(Modifier.fillMaxSize().background(Ink.Paper)) { Bar(title, back, false, Ink.Paper, actions); LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), content = content) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ink.Paper) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium); content()
    }
}

data class Choice(val id: String, val name: String, val sub: String? = null)
/** A searchable list in a sheet. Adding a new record is always one tap away. */
@Composable fun Chooser(label: String, choices: List<Choice>, close: () -> Unit, onPick: (String) -> Unit, onAdd: ((String) -> Unit)? = null) = Sheet(label, close) {
    var q by remember { mutableStateOf("") }
    if (choices.size > 6 || onAdd != null) Entry("Search", q, { q = it })
    choices.filter { it.name.contains(q.trim(), true) }.let { l -> if (l.isNotEmpty()) Ledger(l) { c -> Line(c.name, c.sub, onClick = { onPick(c.id); close() }) } }
    if (choices.isEmpty() && onAdd == null) Soft("Nothing saved yet.")
    if (onAdd != null) Second(if (q.isBlank()) "Add new" else "Add “${q.trim()}”", icon = R.drawable.ic_add) { close(); onAdd(q.trim()) }
}
@Composable fun Pick(label: String, value: String?, choices: List<Choice>, onPick: (String) -> Unit, note: (@Composable () -> Unit)? = null, onAdd: ((String) -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    Surface({ open = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = Ink.Card, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(label, color = Ink.Soft, style = MaterialTheme.typography.labelSmall); Text(value ?: "Choose", color = if (value == null) Ink.Soft else Ink.Text) }
            Ico(R.drawable.ic_chevron_right, null, Ink.Soft)
        }
    }
    note?.invoke()
    if (open) Chooser(label, choices, { open = false }, onPick, onAdd)
}
