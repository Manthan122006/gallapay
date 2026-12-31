package com.axiom.gaddi.ui

import android.content.Context
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as PlainText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.axiom.gaddi.R
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.rules.Show

/**
 * The display language. Screens are written in English and looked up here on the way to the screen, from res/raw/words.tsv:
 * English, Hindi, Gujarati, with Marathi in marathi.tsv. "{}" stands for a name or figure. Anything not in the list, such as a buyer's name, is shown as it is.
 */
object Lang {
    var now by mutableStateOf(Show.EN); private set
    private var whole: Map<String, List<String?>> = emptyMap(); private var parts: Map<Char, List<Pair<Regex, List<String?>>>> = emptyMap(); private val seen = android.util.LruCache<String, String>(600)

    fun use(c: Context, s: Show) {
        if (whole.isEmpty()) {
            fun file(id: Int) = c.resources.openRawResource(id).bufferedReader().useLines { l -> l.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.replace('⏎', '\n').split("\t") }.toList() }
            val mr = file(R.raw.marathi).filter { it.size == 2 }.associate { it[0] to it[1] }
            val rows = file(R.raw.words).filter { it.size == 3 }.map { listOf(it[0], it[1], mr[it[0]], it[2]) }
            whole = rows.filter { "{}" !in it[0]!! }.associate { it[0]!! to it.drop(1) }
            parts = rows.filter { "{}" in it[0]!! }.sortedByDescending { it[0]!!.length }.map { Regex(it[0]!!.split("{}").joinToString("(.+?)") { p -> Regex.escape(p) }, RegexOption.DOT_MATCHES_ALL) to it }.groupBy { it.second[0]!!.first().let { ch -> if (ch == '{') '*' else ch } }.mapValues { (_, v) -> v.map { it.first to it.second.drop(1) } }
        }
        if (s != now) { seen.evictAll(); now = s }
    }
    fun load(c: Context) = use(c, Mode.choice(c, "lang")?.let { v -> Show.entries.firstOrNull { it.name == v } } ?: Show.EN)

    fun tr(s: String): String {
        if (now == Show.EN || s.isEmpty() || s.none { it in 'a'..'z' || it in 'A'..'Z' }) return s
        seen.get(s)?.let { return it }; val n = now.ordinal - 1
        val t = whole[s]?.get(n) ?: (parts[s[0]].orEmpty() + parts['*'].orEmpty()).filter { "\n" !in s || "\n" in it.first.pattern }.firstNotNullOfOrNull { (rx, to) -> val t = to[n] ?: return@firstNotNullOfOrNull null; rx.matchEntire(s)?.let { m -> var k = 0; Regex("\\{(\\d?)\\}").replace(t) { x -> k++; tr(m.groupValues[x.groupValues[1].toIntOrNull() ?: k]) } } } ?: if ("\n" in s) s.split("\n").joinToString("\n") { tr(it) } else s
        seen.put(s, t); return t
    }
}
fun tr(s: String) = Lang.tr(s)

private val places = mapOf(Show.EN to java.util.Locale.ENGLISH, Show.HI to java.util.Locale.forLanguageTag("hi-IN"), Show.MR to java.util.Locale.forLanguageTag("mr-IN"), Show.GU to java.util.Locale.forLanguageTag("gu-IN"))
/** Dates on screen follow the display language. Slips and invoices stay in English, because buyers of any language open them. */
fun dates(pattern: String): java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern(pattern, places.getValue(Lang.now))
val dayFormat get() = dates("d MMM yyyy")

/** Used by every screen in place of Material's Text, so nothing has to remember to translate. */
@Composable fun Text(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontWeight: FontWeight? = null, textAlign: TextAlign? = null, overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, style: TextStyle = LocalTextStyle.current) =
    PlainText(tr(text), modifier, color, fontWeight = fontWeight, textAlign = textAlign, overflow = overflow, softWrap = softWrap, maxLines = maxLines, style = style)
@Composable fun Text(text: AnnotatedString, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current, textAlign: TextAlign? = null) = PlainText(text, modifier, color, style = style, textAlign = textAlign)
