package com.axiom.gaddi.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.axiom.gaddi.R
import com.axiom.gaddi.rules.Decision
import com.axiom.gaddi.rules.Money

/** Ledger Clarity: warm paper, navy ink, one gold accent, and colour only where it carries meaning. */
object Ink {
    val Navy = Color(0xFF1B2A4A); val Gold = Color(0xFFB8892B); val Paper = Color(0xFFFBF8F1); val Card = Color(0xFFFFFFFF)
    val Line = Color(0xFFE6DFD0); val Text = Color(0xFF1A1D23); val Soft = Color(0xFF5A6170)
    val Pay = Color(0xFF1E7A4C); val Hold = Color(0xFF8F5600); val Block = Color(0xFFB3261E); val Warn = Color(0xFFB04E0A)
}

@OptIn(ExperimentalTextApi::class)
private val Manrope = FontFamily(listOf(400, 500, 600, 700, 800).map {
    Font(R.font.manrope, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
private fun style(size: Int, weight: Int, line: Int) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, fontFeatureSettings = "tnum")
val AmountStyle = style(32, 800, 38)

@Composable fun GaddiTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = Ink.Navy, onPrimary = Color.White, primaryContainer = Color(0xFFE4E8F1), onPrimaryContainer = Ink.Navy,
        secondary = Ink.Navy, onSecondary = Color.White, secondaryContainer = Color(0xFFF3E8CF), onSecondaryContainer = Ink.Navy, tertiary = Ink.Gold,
        background = Ink.Paper, onBackground = Ink.Text, surface = Ink.Paper, onSurface = Ink.Text, surfaceVariant = Color(0xFFF3EEE2), onSurfaceVariant = Ink.Soft,
        surfaceContainerLowest = Ink.Card, surfaceContainerLow = Ink.Card, surfaceContainer = Ink.Card, surfaceContainerHigh = Ink.Card, surfaceContainerHighest = Color(0xFFF3EEE2),
        outline = Color(0xFF8C8674), outlineVariant = Ink.Line, error = Ink.Block, onError = Color.White,
    ),
    typography = Typography(
        headlineMedium = style(28, 800, 34), titleLarge = style(22, 700, 28), titleMedium = style(16, 700, 22), titleSmall = style(14, 700, 20),
        bodyLarge = style(16, 500, 24), bodyMedium = style(16, 500, 24), bodySmall = style(14, 500, 20),
        labelLarge = style(16, 700, 22), labelMedium = style(14, 600, 18), labelSmall = style(12, 600, 16),
    ),
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(28.dp)),
    content = content,
)

data class Look(val word: String, val color: Color, @DrawableRes val icon: Int)
val Decision.look get() = when (this) {
    Decision.PAY -> Look("PAY", Ink.Pay, R.drawable.ic_check_circle)
    Decision.WARN -> Look("WARN", Ink.Warn, R.drawable.ic_warning)
    Decision.HOLD -> Look("HOLD", Ink.Hold, R.drawable.ic_pause_circle)
    Decision.BLOCK -> Look("BLOCK", Ink.Block, R.drawable.ic_block)
}

@Composable fun Ico(@DrawableRes id: Int, label: String? = null, tint: Color = LocalContentColor.current, size: Int = 24) =
    Icon(painterResource(id), label, Modifier.size(size.dp), tint)

/** Always icon + word + colour, so it reads in sunlight and for colour-blind owners. */
@Composable fun StatusChip(l: Look) = Row(
    Modifier.clip(RoundedCornerShape(6.dp)).background(l.color.copy(alpha = .10f)).padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) { Ico(l.icon, null, l.color, 16); Text(l.word, color = l.color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold) }

@Composable fun Amount(paise: Long, color: Color = Ink.Text) = Text(Money.format(paise), style = AmountStyle, color = color, maxLines = 1)
@Composable fun Soft(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = Ink.Soft, style = MaterialTheme.typography.bodySmall)
@Composable fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, edge: Color = Ink.Line, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier.fillMaxWidth().let { if (onClick != null) it.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick) else it },
    shape = RoundedCornerShape(12.dp), color = Ink.Card, border = BorderStroke(1.dp, edge),
) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

/** Ledger line: what on the left, how much on the right. */
@Composable fun Line(title: String, sub: String? = null, end: String? = null, endColor: Color = Ink.Text, @DrawableRes icon: Int? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }.padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    if (icon != null) Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), Alignment.Center) { Ico(icon, null, Ink.Navy, 20) }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sub != null) Soft(sub)
    }
    if (end != null) Text(end, color = endColor, style = MaterialTheme.typography.titleMedium)
    trailing?.invoke()
}
@Composable fun Fact(label: String, value: String, strong: Boolean = false) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.weight(1f), color = Ink.Soft, style = MaterialTheme.typography.bodySmall)
    Text(value, style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
}

@Composable fun Main(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Ink.Navy, @DrawableRes icon: Int? = null, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) {
        if (icon != null) { Ico(icon); Spacer(Modifier.width(8.dp)) }; Text(text)
    }
@Composable fun Second(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Ink.Navy, @DrawableRes icon: Int? = null, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, if (enabled) color.copy(alpha = .5f) else Ink.Line), colors = ButtonDefaults.outlinedButtonColors(contentColor = color)) {
        if (icon != null) { Ico(icon); Spacer(Modifier.width(8.dp)) }; Text(text)
    }

@Composable fun Entry(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, number: Boolean = false, hint: String? = null, error: Boolean = false, lines: Int = 1) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, isError = error, singleLine = lines == 1, minLines = lines,
    supportingText = hint?.let { { Text(it, style = MaterialTheme.typography.labelSmall) } }, shape = RoundedCornerShape(12.dp),
    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
)

@Composable fun <T> Chips(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { o -> FilterChip(o == selected, { onPick(o) }, { Text(label(o)) }, Modifier.heightIn(min = 48.dp), leadingIcon = if (o == selected) { { Ico(R.drawable.ic_check_circle, null, size = 18) } } else null) }
}

@Composable fun Empty(@DrawableRes icon: Int, title: String, body: String, action: String? = null, onAction: () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Ico(icon, null, Ink.Gold, 40); Text(title, style = MaterialTheme.typography.titleLarge)
    Text(body, color = Ink.Soft, textAlign = androidx.compose.ui.text.style.TextAlign.Center); if (action != null) Main(action, onClick = onAction)
}
@Composable fun Loading() = Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Page(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, bottom: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Scaffold(
    topBar = { TopAppBar({ Text(title, style = MaterialTheme.typography.titleLarge) }, navigationIcon = { if (back != null) IconButton(back) { Ico(R.drawable.ic_arrow_back, "Back") } }, actions = actions, windowInsets = WindowInsets(0)) },
    bottomBar = { if (bottom != null) Surface(color = Ink.Card, border = BorderStroke(1.dp, Ink.Line)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = bottom) } },
    contentWindowInsets = WindowInsets(0), containerColor = Ink.Paper,
) { pad -> Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ink.Card) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge); content()
    }
}

data class Choice(val id: String, val name: String, val sub: String? = null)
/** A field that opens a searchable list. Adding a new record is always one tap away. */
@Composable fun Pick(label: String, value: String?, choices: List<Choice>, onPick: (String) -> Unit, note: (@Composable () -> Unit)? = null, onAdd: ((String) -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    Surface({ open = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = Ink.Card, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(label, color = Ink.Soft, style = MaterialTheme.typography.labelSmall); Text(value ?: "Choose", color = if (value == null) Ink.Soft else Ink.Text) }
            Ico(R.drawable.ic_chevron_right, null, Ink.Soft)
        }
    }
    note?.invoke()
    if (open) Sheet(label, { open = false }) {
        var q by remember { mutableStateOf("") }
        if (choices.size > 6 || onAdd != null) Entry("Search", q, { q = it })
        choices.filter { it.name.contains(q.trim(), true) }.forEach { c -> Line(c.name, c.sub, onClick = { onPick(c.id); open = false }) }
        if (choices.isEmpty() && onAdd == null) Soft("Nothing saved yet.")
        if (onAdd != null) Second(if (q.isBlank()) "Add new" else "Add “${q.trim()}”", icon = R.drawable.ic_add) { open = false; onAdd(q.trim()) }
    }
}
