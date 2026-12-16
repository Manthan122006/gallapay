package com.axiom.gaddi.rules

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
    private const val E = "(?![\\p{L}\\p{M}\\d])"
    private val units = listOf(
        MandiUnit.BORI to "boriyan|boriya|boris|bori|bora|bore|bags|bag|बोरियां|बोरी|बोरा|बोरे|पोती|पोते|બોરીઓ|બોરી",
        MandiUnit.KATTA to "kattas|katta|katte|कट्टा|कट्टे|કટ્ટા",
        MandiUnit.QUINTAL to "quintals|quintal|kwintal|kuintal|kuntal|qtl|क्विंटल|कुंतल|क्विन्टल|ક્વિન્ટલ",
        MandiUnit.KG to "kilogram|kilos|kilo|kgs|kg|किलो|કિલો",
    )
    private val unitAlt = units.joinToString("|") { it.second }
    private const val RUPEE = "₹|rs\\.?|inr|rupaye|rupaya|rupay|rupees|rupee|rupiya|रुपये|रुपए|रुपया|रु\\.?|રૂપિયા|રૂ\\.?"
    private const val PER = "per|/|prati|har|ka|ke|ki|प्रति|हर|का|के|પ્રતિ|દર|ના|નો"
    private const val NUM = "\\d[\\d,]*(?:\\.\\d+)?"
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val rateThenUnit = listOf(
        rx("(?:$RUPEE|@)?\\s*($NUM)\\s*(?:$RUPEE|/-)?\\s*(?:$PER)\\s*($unitAlt)$E"),
        rx("(?:$RUPEE|@)\\s*($NUM)\\s*($unitAlt)$E"),
        rx("($NUM)\\s*(?:$RUPEE|/-)\\s*($unitAlt)$E"),
    )
    private val unitThenRate = rx("$L(?:per|prati|har|प्रति|हर|પ્રતિ|દર)\\s*($unitAlt)$E\\s*(?:$RUPEE)?\\s*($NUM)")
    private val bareRate = listOf(
        rx("(?:$RUPEE|@|$L(?:bhav|bhaav|rate|भाव|दर|ભાવ)$E)\\s*(?:$RUPEE)?\\s*($NUM)"),
        rx("($NUM)\\s*(?:$RUPEE|/-)"),
    )
    private val qtyUnit = rx("(?<![\\d.,])($NUM)\\s*($unitAlt)$E")

    private val numberWords: Map<String, String> = buildMap {
        fun add(n: String, words: String) = words.split(" ").forEach { put(it, n) }
        add("1", "ek एक એક"); add("1.5", "dedh डेढ़ डेढ દોઢ"); add("2", "do दो दोन બે be"); add("2.5", "dhai ढाई अडीच અઢી")
        add("3", "teen तीन ત્રણ tran"); add("4", "char chaar चार ચાર"); add("5", "paanch panch पांच पाँच पाच પાંચ")
        add("6", "chhe chah chhah छह छः सहा છ"); add("7", "saat सात સાત"); add("8", "aath आठ આઠ"); add("9", "nau नौ नऊ નવ")
        add("10", "das dus दस दहा દસ"); add("12", "barah बारह બાર"); add("15", "pandrah पंद्रह પંદર"); add("20", "bees बीस वीस વીસ")
        add("25", "pachees पच्चीस પચીસ"); add("50", "pachas pachaas पचास પચાસ"); add("100", "sau सौ સો")
    }
    private val wordBeforeUnit = rx("$L(${numberWords.keys.sortedByDescending { it.length }.joinToString("|")})\\s+(?=(?:$unitAlt)$E)")

    /** "teen bori" -> "3 bori". Only directly before a unit, because "do" also means "give". */
    private fun prepare(text: String) =
        wordBeforeUnit.replace(text.asciiDigits().replace(' ', ' ')) { numberWords.getValue(it.groupValues[1].lowercase()) + " " }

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

    private val billNoRx = rx("(?:bill|invoice|inv|बिल|બિલ)\\s*(?:no|number|num|#|नं|क्र|નં)?\\s*[.:#-]*\\s*([A-Z]{0,5}[-/]?\\d[A-Z0-9/-]*)")
    private val accountRx = rx("(?:a\\s*/?\\s*c|account|acct|खाता|ખાતા)\\s*(?:no|number|num|नं|નં)?\\s*[.:#-]*\\s*([\\dX*•][\\dX*• -]{2,24}\\d)")
    private val dateRx = Regex("(?<!\\d)(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})(?!\\d)")
    private val dueRx = rx("$L(?:due|pay by|payable by|देय)$E[^\\d\\n]{0,14}\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}")
    private val amountRx = Regex("(?<![\\d/-])($NUM)(?![\\d/-]\\d)")

    fun readBill(text: String, suppliers: List<KnownName>): BillRead {
        val t = text.asciiDigits()
        val lines = t.lines().map(String::trim).filter(String::isNotEmpty)
        val totals = lines.withIndex().filter { rx("$L(grand total|net amount|amount payable|total|कुल|एकूण|કુલ)$E").containsMatchIn(it.value) && !rx("sub\\s*-?total|total\\s*(qty|bags|weight)").containsMatchIn(it.value) }
        fun amounts(s: String) = amountRx.findAll(s).mapNotNull { Money.parse(it.groupValues[1]) }.filter { it > 0 }.toList()
        val named = totals.lastOrNull { amounts(it.value).isNotEmpty() }?.let { amounts(it.value).last() to it.value }
            // OCR often puts the figure on the line after "Total".
            ?: totals.lastOrNull()?.let { v -> lines.getOrNull(v.index + 1)?.let { next -> amounts(next).lastOrNull()?.let { it to "${v.value} $next" } } }
        val guess = if (named == null) rx("(?:$RUPEE)\\s*($NUM)").findAll(t).mapNotNull { m -> Money.parse(m.groupValues[1])?.let { it to m.value } }.maxByOrNull { it.first } else null
        fun date(m: MatchResult?): Read<LocalDate> = m?.let {
            val (d, mo, y) = m.destructured
            runCatching { LocalDate.of(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()?.let { Read<LocalDate>(it, m.value) }
        } ?: Read(null)
        val dueAt = dueRx.find(t); val due = date(dueAt?.let { dateRx.find(it.value) })
        val date = date(dateRx.findAll(t).firstOrNull { dueAt == null || it.range.first !in dueAt.range })
        return BillRead(
            match(t, suppliers),
            billNoRx.find(t)?.let { Read(it.groupValues[1].uppercase(), it.value.trim()) } ?: Read(null),
            named?.let { Read(it.first, it.second) } ?: guess?.let { Read(it.first, it.second, Sure.CHECK) } ?: Read(null),
            date,
            accountRx.find(t)?.let { m -> Read(m.groupValues[1].filter { it.isLetterOrDigit() }.uppercase(), m.value.trim()) } ?: Read(null),
            // The fifth IFSC character is always zero; cameras often read it as the letter O.
            Regex("$L([A-Z]{4})[0O]([A-Z0-9]{6})$E").find(t.uppercase())?.let { Read(it.groupValues[1] + "0" + it.groupValues[2], it.value) } ?: Read(null),
            rx("a\\s*/\\s*c|account|acct|ifsc|bank|खाता|ખાતા").containsMatchIn(t) && accountRx.find(t) == null, due,
        )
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
                else null
            }.maxByOrNull { it.score }
        }
        val best = hits.maxOfOrNull { it.score } ?: return Read(null)
        val top = hits.filter { it.score == best }
        if (top.size > 1) return Read(null, top.joinToString(" / ") { it.source })
        return Read(top[0].id, top[0].source, if (best > 100) Sure.HIGH else Sure.CHECK)
    }

    /** One letter added, dropped or changed. */
    private fun near(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1 || a == b) return a == b
        val start = a.commonPrefixWith(b).length
        val end = a.drop(start).commonSuffixWith(b.drop(start)).length
        return maxOf(a.length, b.length) - start - end <= 1
    }
}
