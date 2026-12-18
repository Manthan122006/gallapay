package com.axiom.gaddi.rules

import java.text.Normalizer
import java.time.LocalDate

/** How sure the reader is. CHECK and MISSING fields must be looked at by the owner before saving. */
enum class Sure { HIGH, CHECK, MISSING }

/** A value plus the exact words it came from, so the owner can see the source and correct it. */
data class Read<T>(val value: T?, val source: String = "", val sure: Sure = if (value == null) Sure.MISSING else Sure.HIGH)

data class KnownName(val id: String, val name: String, val aliases: List<String> = emptyList())

data class DealRead(
    val party: Read<String>, val item: Read<String>, val qtyMilli: Read<Long>, val unit: Read<MandiUnit>,
    val ratePaise: Read<Long>, val rateUnit: Read<MandiUnit>,
    /** A name heard that matches no saved party; offered as a new one, never created silently. */
    val unknownName: String? = null,
    /** "kal jaisa", "same as last time": fill the rate from this buyer's history. */
    val sameAsLast: String? = null,
    /** Days from today, when the words mention a delivery day or a payment promise. */
    val deliverIn: Read<Int> = Read(null), val payIn: Read<Int> = Read(null),
)

data class PriceRow(val item: Read<String>, val rawItem: String, val ratePaise: Long, val unit: Read<MandiUnit>, val source: String)

data class BillRead(
    val supplier: Read<String>, val billNo: Read<String>, val amountPaise: Read<Long>,
    val date: Read<LocalDate>, val accountNo: Read<String>, val ifsc: Read<String>,
    /** The bill talks about a bank account that could not be read. The owner must look, because it may be a different one. */
    val accountUnread: Boolean = false,
    val dueDate: Read<LocalDate> = Read(null),
)

/**
 * Offline reader for mandi text in Hinglish, Hindi, Marathi and Gujarati. It is pattern based, so it
 * never invents a value: what it cannot find stays MISSING. A language model can replace it later
 * behind the same result types; the rules never see which one was used.
 */
object MandiReader {
    private const val L = "(?<![\\p{L}\\p{M}\\d])"
    private const val E = "(?:ના|ની|નો|નું)?(?![\\p{L}\\p{M}\\d])"
    private val units = listOf(
        MandiUnit.BORI to "boriyan|boriya|boris|bori|bora|bore|bags|bag|बोरियां|बोरियाँ|बोरी|बोरा|बोरे|पोती|पोते|બોરીઓ|બોરી|ગૂણી|ગુણી",
        MandiUnit.KATTA to "kattas|katta|katte|कट्टा|कट्टे|કટ્ટા",
        MandiUnit.QUINTAL to "quintals|quintal|kwintal|kuintal|kuntal|qtl|क्विंटल|कुंतल|क्विन्टल|क्विंटल|ક્વિન્ટલ|ક્વિંટલ|કવિન્ટલ",
        MandiUnit.KG to "kilogram|kilos|kilo|kgs|kg|किलोग्राम|किलो|કિલોગ્રામ|કિલો",
    )
    private val unitAlt = units.joinToString("|") { it.second }
    private const val RUPEE = "₹|rs\\.?|inr|rupaye|rupaya|rupay|rupees|rupee|rupiya|रुपये|रुपए|रुपया|रूपये|रूपए|रु\\.?|રૂપિયા|રૂપિયે|રૂ\\.?"
    private const val PER = "per|/|prati|har|ka|ke|ki|प्रति|हर|का|के|પ્રતિ|દર|ના|નો"
    private const val NUM = "\\d[\\d,]*(?:\\.\\d+)?"
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val rateThenUnit = listOf(
        rx("(?:$RUPEE|@)?\\s*($NUM)\\s*(?:$RUPEE|/-)?\\s*(?:$PER)\\s*($unitAlt)$E"),
        rx("(?:$RUPEE|@)\\s*($NUM)\\s*($unitAlt)$E"),
        rx("($NUM)\\s*(?:$RUPEE|/-)\\s*($unitAlt)$E"),
    )
    private val unitThenRate = rx("$L(?:per|prati|har|प्रति|हर|પ્રતિ|દર)\\s*($unitAlt)$E\\s*(?:$RUPEE)?\\s*($NUM)")
    private const val BHAV = "bhav|bhaav|rate|भाव|दर|ભાવે|ભાવ"
    private val bareRate = listOf(
        // "2760 ka bhav", "92 ke bhav se": the figure comes before the word.
        rx("($NUM)\\s*(?:$RUPEE)?\\s*(?:ka|ke|ki|का|के|की|ના|નો)?\\s*(?:$BHAV)$E"),
        rx("(?:$RUPEE|@|$L(?:bhav|bhaav|rate|भाव|दर|ભાવ)$E)\\s*(?:$RUPEE)?\\s*($NUM)"),
        rx("($NUM)\\s*(?:$RUPEE|/-)"),
    )
    private val qtyUnit = rx("(?<![\\d.,])($NUM)\\s*($unitAlt)$E")

    /** What may follow a number word for it to be a number: goods, money or "per". */
    private val counted = rx("\\s*(?:(?:$unitAlt)$E|(?:$RUPEE)|/-|(?:(?:ka|ke|का|के|ના)\\s+)?(?:$BHAV)$E)")
    private val afterRate = rx("$L(bhav|bhaav|rate|भाव|दर|ભાવ)\\s+(?:है\\s+|hai\\s+)?([\\p{L}\\p{M}]+)$E")

    /** Makes typed and spoken text look alike: digits for number words, and Gujarati endings set apart from names. */
    private fun prepare(text: String): String {
        val t = Normalizer.normalize(text.asciiDigits().replace('\u00A0', ' '), Normalizer.Form.NFC).replace(gujaratiKo, "$1 ને")
        return NumberWords.toDigits(t, counted).let { x -> afterRate.replace(x) { m -> NumberWords.toDigits(m.groupValues[2] + " kg", counted).removeSuffix(" kg").let { n -> if (n == m.groupValues[2]) m.value else "${m.groupValues[1]} $n" } } }
    }
    /** The sentence as the reader saw it, with number words written as digits. */
    fun tidy(text: String) = prepare(text)
    private val gujaratiKo = Regex("([\\u0A80-\\u0AFF]{3,})ને(?![\\p{L}\\p{M}])")

    private fun unitOf(word: String) = units.first { (_, p) -> rx(p).matches(word) }.first

    fun readDeal(text: String, parties: List<KnownName>, items: List<KnownName>): DealRead {
        val t = prepare(text)
        var rate = Read<Long>(null); var rateUnit = Read<MandiUnit>(null); var span: IntRange? = null
        val paired = rateThenUnit.firstNotNullOfOrNull { it.find(t) }
        val flipped = if (paired == null) unitThenRate.find(t) else null
        if (paired != null || flipped != null) {
            val m = paired ?: flipped!!
            val (n, u) = if (paired != null) m.groupValues[1] to m.groupValues[2] else m.groupValues[2] to m.groupValues[1]
            rate = Read(Money.parse(n), m.value.trim()); rateUnit = Read<MandiUnit>(unitOf(u), m.value.trim()); span = m.range
        } else bareRate.firstNotNullOfOrNull { it.find(t) }?.let { m ->
            rate = Read(Money.parse(m.groupValues[1]), m.value.trim(), Sure.CHECK); span = m.range
        }
        val rest = span?.let { t.replaceRange(it, " | ") } ?: t
        val quantities = qtyUnit.findAll(rest).toList()
        val q = quantities.firstOrNull()
        val sure = if (quantities.size > 1) Sure.CHECK else Sure.HIGH
        val party = match(t, parties)
        val heard = rx("([\\p{L}\\p{M}]{3,}(?:\\s+[\\p{L}\\p{M}]{3,})?)\\s+(?:ko|को|ला|ને|ne)$E").find(t)?.groupValues?.get(1)
        val unitRead: Read<MandiUnit> = q?.let { Read<MandiUnit>(unitOf(it.groupValues[2]), it.value.trim(), sure) } ?: Read(null)
        // "92 rupaye, 3 bori" does not say per what, so it is left for the owner rather than guessed.
        return DealRead(party, match(t, items), q?.let { m -> Quantity.parse(m.groupValues[1])?.let { Read(it, m.value.trim(), sure) } } ?: Read(null),
            unitRead, rate, rateUnit, heard.takeIf { party.value == null },
            sameRx.find(t)?.value?.trim()?.takeIf { rate.value == null },
            deliverRx.find(sameRx.replace(payRx.replace(t, " "), " "))?.let { m -> Read<Int>(when (m.groupValues[1].lowercase()) { "aaj", "today", "आज", "આજે", "આજ" -> 0; "parso", "parson", "परसों", "परवा", "પરમ દિવસે" -> 2; else -> 1 }, m.value.trim(), Sure.CHECK) } ?: Read(null),
            payRx.find(t)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it in 1..365 }?.let { Read<Int>(it, m.value.trim()) } } ?: Read(null))
    }
    private val sameRx = rx("$L(?:(?:kal|pichli baar|pehle|last time|pichhle)\\s+(?:jaisa|jaise|wala|vala|ka|ki|as)(?:\\s+(?:rate|bhav))?|same(?:\\s+(?:as last time|rate))?|wahi(?:\\s+(?:purana|rate|bhav|wala))*|कल जैसा|वही(?:\\s+पुराना)?|पहले जैसा|कालचाच|तोच|ગઈકાલ જેવો|એ જ)$E")
    private val deliverRx = rx("$L(aaj|today|kal|tomorrow|parso|parson|आज|कल|परसों|उद्या|परवा|આજે|આજ|કાલે|પરમ દિવસે)$E")
    private val payRx = rx("(?:payment|paisa|paise|paise|पैसा|पैसे|भुगतान|પૈસા)\\s*(?:in|after)?\\s*(\\d{1,3})\\s*(?:din|days?|दिन|दिवस|દિવસ)|(\\d{1,3})\\s*(?:din|days?|दिन|दिवस|દિવસ)\\s*(?:mein|me|baad|ke baad|में|बाद|मध्ये|માં|પછી)?\\s*(?:payment|paisa|paise|udhaar|udhar|credit|पैसा|पैसे|भुगतान|उधार|પૈસા|ઉધાર)")

    fun readPriceList(text: String, items: List<KnownName>): List<PriceRow> = text.lines().mapNotNull { raw ->
        val line = prepare(raw).trim()
        val m = rateThenUnit.firstNotNullOfOrNull { it.find(line) } ?: bareRate.firstNotNullOfOrNull { it.find(line) }
            ?: rx("(?:[-:=–]|\\s)\\s*($NUM)\\s*$").find(line) ?: return@mapNotNull null
        val name = line.take(m.range.first).trim(' ', '-', ':', '=', '–', '.', '*', '•')
        if (name.none(Char::isLetter)) return@mapNotNull null
        val rate = Money.parse(m.groupValues[1])?.takeIf { it > 0 } ?: return@mapNotNull null
        val unit: Read<MandiUnit> = m.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { Read<MandiUnit>(unitOf(it), m.value.trim()) } ?: Read(null)
        PriceRow(match(name, items), name, rate, unit, raw.trim())
    }

    private val billNoRx = rx("(?:bill|invoice|inv|बिल|બિલ)\\s*(?:no|number|num|#|नंबर|नम्बर|नं|क्र|નંબર|નં)?\\s*[.:#-]*\\s*([A-Z]{0,5}[-/]?\\d[A-Z0-9/-]*)")
    /** "bill number TB 101": people do not say the dash. */
    private val spokenNoRx = rx("(?:bill|invoice|बिल|બિલ)\\s*(?:no|number|नंबर|नम्बर|નંબર)\\s+([A-Z]{1,4})\\s+(\\d{1,6})(?!\\d|,\\d)")
    private val accountRx = rx("(?:a\\s*/?\\s*c|account|acct|खाता|ખાતા)\\s*(?:no|number|num|नं|નં)?\\s*[.:#-]*\\s*([\\dX*•][\\dX*• -]{2,24}\\d)")
    private val dateRx = Regex("(?<!\\d)(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})(?!\\d)")
    private val dueRx = rx("$L(?:due|pay by|payable by|देय)$E[^\\d\\n]{0,14}\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}")
    private val amountRx = Regex("(?<![\\d/-])($NUM)(?![\\d/-]\\d)")

    /** [photo]: the words came through a camera, which can drop or change a digit without any sign of it. */
    fun readBill(text: String, suppliers: List<KnownName>, photo: Boolean = false): BillRead {
        val t = prepare(text)
        val lines = t.lines().map(String::trim).filter(String::isNotEmpty)
        val totals = lines.withIndex().filter { rx("$L(grand total|net amount|amount payable|total|कुल|एकूण|કુલ)$E").containsMatchIn(it.value) && !rx("sub\\s*-?total").containsMatchIn(it.value) && !countRx.containsMatchIn(it.value) }
        fun amounts(s: String) = amountRx.findAll(misread(s)).mapNotNull { Money.parse(it.groupValues[1]) }.filter { it > 0 }.toList()
        val named = totals.lastOrNull { amounts(it.value).isNotEmpty() }?.let { amounts(it.value).last() to it.value }
            // OCR often puts the figure on the line after "Total".
            ?: totals.lastOrNull()?.let { v -> lines.getOrNull(v.index + 1)?.let { next -> amounts(next).lastOrNull()?.let { it to "${v.value} $next" } } }
        val guess = if (named == null) rx("(?:$RUPEE)\\s*($NUM)").findAll(t).mapNotNull { m -> Money.parse(m.groupValues[1])?.let { it to m.value } }.maxByOrNull { it.first } else null
        val total: Read<Long> = named?.let { (v, from) -> Read<Long>(v, from, if (doubtful(v, from, lines, ::amounts, photo)) Sure.CHECK else Sure.HIGH) } ?: guess?.let { Read<Long>(it.first, it.second, Sure.CHECK) }
            // "Amount 18300" alone may be one line of several, so it is only a suggestion.
            ?: lines.lastOrNull { rx("$L(?:bill )?(?:amount|amt|राशि|रकम|રકમ)$E").containsMatchIn(it) && amounts(it).isNotEmpty() }?.let { Read<Long>(amounts(it).last(), it, Sure.CHECK) } ?: Read(null)
        fun date(m: MatchResult?): Read<LocalDate> = m?.let {
            val (d, mo, y) = m.destructured
            runCatching { LocalDate.of(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()?.let { Read<LocalDate>(it, m.value) }
        } ?: Read(null)
        val dueAt = dueRx.find(t); val due = date(dueAt?.let { dateRx.find(it.value) })
        val date = date(dateRx.findAll(t).firstOrNull { dueAt == null || it.range.first !in dueAt.range })
        return BillRead(
            match(t, suppliers),
            spokenNoRx.find(t)?.let { Read((it.groupValues[1] + "-" + it.groupValues[2]).uppercase(), it.value.trim(), Sure.CHECK) } ?: billNoRx.find(t)?.let { Read(it.groupValues[1].uppercase(), it.value.trim()) } ?: Read(null),
            total,
            date,
            accountRx.find(t)?.let { m -> Read(m.groupValues[1].filter { it.isLetterOrDigit() }.uppercase(), m.value.trim()) } ?: Read(null),
            // The fifth IFSC character is always zero; cameras often read it as the letter O.
            Regex("$L([A-Z]{4})[0O]([A-Z0-9]{6})$E").find(t.uppercase())?.let { Read(it.groupValues[1] + "0" + it.groupValues[2], it.value) } ?: Read(null),
            rx("a\\s*/\\s*c|account|acct|ifsc|bank|खाता|ખાતા").containsMatchIn(t) && accountRx.find(t) == null, due,
        )
    }

    /** "Total Bags 15", "Total 15 bags": a count, not money. */
    private val countRx = rx("$L(?:total|कुल|एकूण|કુલ)\\s*(?:no\\.?\\s*(?:of)?\\s*)?(?:qty|quantity|weight|wt|items?|pcs|pieces|nos|$unitAlt)$E|$L(?:total|कुल|एकूण|કુલ)\\s*[:=-]?\\s*$NUM\\s*(?:qty|items?|pcs|pieces|nos|$unitAlt)$E")
    private val mixedRx = Regex("(?<![\\p{L}\\d])(?=[\\d,.OoIl]*\\d[\\d,.OoIl]*\\d)\\d[\\d,.]*[OoIl][\\dOoIl,.]*(?![\\p{L}])")
    /** Cameras read 0 as O and 1 as l inside figures. The repaired figure is always shown to the owner. */
    private fun misread(s: String) = mixedRx.replace(s) { it.value.replace(Regex("[Oo]"), "0").replace(Regex("[Il]"), "1") }
    private val groupedRx = Regex("\\d{1,3}(?:,\\d{2})*,\\d{3}(?:\\.\\d+)?|\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?")

    /** A total is taken as certain only when nothing on the bill argues against it and, for a photo, its own sums agree. */
    private fun doubtful(total: Long, from: String, lines: List<String>, amounts: (String) -> List<Long>, photo: Boolean): Boolean {
        if (mixedRx.containsMatchIn(from)) return true
        if (amountRx.findAll(from).any { m -> ',' in m.groupValues[1] && !groupedRx.matches(m.groupValues[1].trimEnd(',')) }) return true
        // Something printed as money that is bigger than the "total".
        if (lines.any { l -> amountRx.findAll(l).any { m -> (groupedRx.matches(m.groupValues[1]) || Regex("\\d+\\.\\d{2}").matches(m.groupValues[1])) && (Money.parse(m.groupValues[1]) ?: 0) > total } }) return true
        if (!photo) return false
        val figures = lines.filter { it !in from }.mapNotNull { amounts(it).lastOrNull() }
        return figures.indices.none { i -> var sum = 0L; figures.drop(i).take(40).any { sum += it; sum == total } }
    }

    private fun words(s: String) = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(s.lowercase()).map { it.value }.toList()

    /** Finds one saved name in the text. Two equally good matches are never chosen between: the owner picks. */
    fun match(text: String, names: List<KnownName>): Read<String> {
        val heard = words(text)
        data class Hit(val id: String, val score: Int, val source: String)
        val hits = names.mapNotNull { n ->
            (listOf(n.name) + n.aliases).mapNotNull { label ->
                val want = words(label)
                if (want.isEmpty()) null
                else if (heard.windowed(want.size).any { it == want }) Hit(n.id, 100 + want.size, label)
                // Cameras often lose the space: "TraderB". The owner is asked to confirm it.
                else if (want.size > 1 && want.joinToString("").let { it.length >= 5 && it in heard }) Hit(n.id, 90, label)
                else if (heard.any { it == want[0] && it.length >= 4 } && want.size > 1) Hit(n.id, 60, want[0])
                else if (want.size == 1 && want[0].length >= 5 && heard.any { near(it, want[0]) }) Hit(n.id, 50, label)
                else sounds(want.joinToString(""), want.size, heard)?.let { Hit(n.id, it.first, it.second) }
            }.maxByOrNull { it.score }
        }
        val best = hits.maxOfOrNull { it.score } ?: return Read(null)
        val top = hits.filter { it.score == best }
        if (top.size > 1) return Read(null, top.joinToString(" / ") { it.source })
        return Read(top[0].id, top[0].source, if (best > 100) Sure.HIGH else Sure.CHECK)
    }

    /** "रमेश भाई" for "Rameshbhai". Longer agreement wins, so "Trader B" beats "Trader A" when the B was heard. */
    private fun sounds(want: String, size: Int, heard: List<String>): Pair<Int, String>? {
        val a = NameSound.of(want); val b = NameSound.bones(a); if (a.length < 3) return null
        return (1..size + 1).flatMap { heard.windowed(it) }.mapNotNull { w ->
            val x = NameSound.of(w.joinToString("")); val score = if (w.joinToString("") == want && size == 1) null else if (x == a) 40 + b.length else if (b.length >= 3 && NameSound.bones(x) == b) 20 + b.length else null
            score?.let { it.coerceAtMost(49) to w.joinToString(" ") } }.maxByOrNull { it.first }
    }

    /** One letter added, dropped or changed. */
    private fun near(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1 || a == b) return a == b
        val start = a.commonPrefixWith(b).length
        val end = a.drop(start).commonSuffixWith(b.drop(start)).length
        return maxOf(a.length, b.length) - start - end <= 1
    }
}
