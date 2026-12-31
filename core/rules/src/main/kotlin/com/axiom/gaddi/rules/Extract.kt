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
    /** The seller's name as printed, when it is not a saved supplier. Offered as a new one, never mixed with a similar saved name. */
    val printedName: Read<String> = Read(null), val gstin: String? = null, val upi: String? = null, /** Tax, freight and charges printed as lines of their own. */ val chargesPaise: Long? = null,
)

/** One goods line of a printed bill. It is given only when quantity times rate really makes the amount printed beside them. */
data class GoodsRead(val item: Read<String>, val name: String, val qtyMilli: Long, val unit: MandiUnit?, val ratePaise: Long, val rateUnit: MandiUnit?, val amountPaise: Long, val source: String)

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

    private val lineNumber = Regex("(?<![\\p{L}\\d/-])(\\d[\\d,]*(?:\\.\\d+)?)(?![\\d/-]\\d|%)")
    private val betweenRx = rx("$unitAlt|$RUPEE|per|@|x|rate|bhav|दर|भाव|ભાવ")
    private val chargeRx = rx("$L(?:[cis]gst|gst|tax|freight|transport|hamali|bhada|cartage|charges|कर|भाड़ा|भाडे|हमाली)$E")
    private val headUnit = rx("(qty|quantity|weight|wt|rate|price)[^\\p{L}\\n]{0,4}(?:per\\s*)?($unitAlt)$E")
    fun readGoods(text: String, items: List<KnownName>): List<GoodsRead> {
        val lines = text.asciiDigits().replace('\u00A0', ' ').lines(); val heads = lines.filter { l -> rx("qty|quantity|weight|rate|price").containsMatchIn(l) && totalRx.find(l) == null }.joinToString("\n")
        // Only "Qty (kg)" or "Rate/Qtl" in the heading says the unit; with nothing printed the owner is asked.
        val named = headUnit.findAll(heads).associate { (if (rx("rate|price").matches(it.groupValues[1])) "rate" else "qty") to unitOf(it.groupValues[2]) }
        // "300 kg, rate 85" with no amount beside it counts only when it comes to exactly the printed total.
        val totals = lines.filter { totalRx.containsMatchIn(it) && !countRx.containsMatchIn(it) }.flatMap { l -> lineNumber.findAll(misread(l)).mapNotNull { it.groupValues[1].replace(",", "").toBigDecimalOrNull() } }
        return lines.mapNotNull { raw -> val l = misread(raw); if (totalRx.containsMatchIn(l)) return@mapNotNull null
            val n = lineNumber.findAll(l).mapNotNull { m -> m.groupValues[1].replace(",", "").toBigDecimalOrNull()?.let { it to m.range } }.filter { it.first.signum() > 0 }.toList(); if (n.size < 2) return@mapNotNull null
            val name = l.take(n.firstOrNull { (_, r) -> l.take(r.first).count(Char::isLetter) >= 3 }?.second?.first ?: return@mapNotNull null).replace(Regex("^[\\s\\d.)|-]+"), "").trim(' ', '-', ':', '|', '.', '*'); if (name.count(Char::isLetter) < 3) return@mapNotNull null
            for (a in n.indices.reversed()) for (r in a - 1 downTo 1) for (q in r - 1 downTo 0) { val (qty, at) = n[q]; val (rate, by) = n[r]; val seen = n[a].first
                // A camera can read 48,000 as 48.000. Only the sum itself may prove that.
                val want = if (seen.scale() == 3 && qty.multiply(rate).compareTo(seen.movePointRight(3)) == 0) seen.movePointRight(3) else seen; if (want < 10.toBigDecimal() || at.first < name.length) continue
                // An address can multiply by chance: "Shop 12, Plot 5, Sector 60". Between real figures there are only units.
                if (betweenRx.replace(l.substring(at.last + 1, n[a].second.first), " ").any(Char::isLetter)) continue
                val gap = qty.multiply(rate).subtract(want).abs(); if (gap > java.math.BigDecimal.ONE) continue
                val milli = runCatching { qty.movePointRight(3).longValueExact() }.getOrNull() ?: continue; val paise = runCatching { rate.movePointRight(2).longValueExact() }.getOrNull() ?: continue
                fun after(x: IntRange) = rx("^\\s*(?:/|per)?\\s*($unitAlt)$E").find(l.drop(x.last + 1))?.let { unitOf(it.groupValues[1]) }
                val u = after(at) ?: named["qty"]; val per = after(by) ?: named["rate"] ?: u
                return@mapNotNull GoodsRead(match(name, items), name, milli, u ?: per, paise, per, want.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong(), raw.trim()) }
            for (r in n.indices.reversed()) for (q in r - 1 downTo 0) { val (qty, at) = n[q]; val (rate, by) = n[r]; val want = qty.multiply(rate); if (at.first < name.length || totals.none { it.compareTo(want) == 0 } || betweenRx.replace(l.substring(at.last + 1, by.first), " ").any(Char::isLetter)) continue
                fun after(x: IntRange) = rx("^\\s*(?:$RUPEE)?\\s*(?:/|per)?\\s*($unitAlt)$E").find(l.drop(x.last + 1))?.let { unitOf(it.groupValues[1]) }
                val u = after(at) ?: named["qty"] ?: continue; val milli = runCatching { qty.movePointRight(3).longValueExact() }.getOrNull() ?: continue; val paise = runCatching { rate.movePointRight(2).longValueExact() }.getOrNull() ?: continue
                return@mapNotNull GoodsRead(match(name, items), name, milli, u, paise, after(by) ?: named["rate"] ?: u, want.movePointRight(2).toLong(), raw.trim()) }
            null }
    }

    /** Between a label and its value: "No.", "No. :", "No -", but never the next line. */
    private const val GAP = "[ \\t.:#-]*"
    private val billNoRx = rx("$L(?:b[il1|]{2,3}|invoice|inv(?!\\d)|voucher|memo|challan|बिल|पावती|બિલ)[ \\t.]*(?:no|number|num|#|नंबर|नम्बर|नं|क्रमांक|क्र|નંબર|નં)?$GAP((?=[A-Z0-9/-]*\\d)[A-Z0-9][A-Z0-9/-]*)")
    /** The label stands above its value, or a bill book prints only "No. 1789". */
    private val looseNoRx = listOf(rx("$L(?:b[il1|]{2,3}|invoice|inv|voucher|memo|challan|बिल|બિલ)[ \\t]*(?:no|number|num|नंबर|नं|નંબર|નં)$GAP(?:[ \\t]{2}[^\\n]*)?\\n[ \\t]*((?=[A-Z0-9/-]*\\d)[A-Z0-9][A-Z0-9/-]*)(?![ \\t]?[/.]?\\d)"), Regex("(?im)(?:^|[ \\t]{2,})no$GAP([A-Z]{0,4}[/-]?\\d{1,7}(?:[/-]\\d{2}-\\d{2})?)(?=[ \\t]{2}|[ \\t]*$)"))
    /** "bill number TB 101": people do not say the dash. */
    private val spokenNoRx = rx("(?:bill|invoice|बिल|બિલ)\\s*(?:no|number|नंबर|नम्बर|નંબર)\\s+([A-Z]{1,4})\\s+(\\d{1,6})(?!\\d|,\\d)")
    private val accountRx = rx("$L(?:a[ \\t]*[/il1|]?[ \\t]*c|acc|account|acct|khata|खाता|खाते|ખાતા)[ \\t]*(?:no|number|num|नंबर|नम्बर|क्रमांक|क्र|नं|નંબર|નં)?$GAP([\\dX*•][\\dXOIl*• -]{2,24}\\d)")
    private const val MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"
    private const val YEAR = "(20\\d{2}|\\d{2})(?!\\d)"
    private val dateRx = rx("(?<![\\d/.-])(\\d{1,2}) ?[-/.] ?(\\d{1,2}) ?[-/.] ?$YEAR")
    private val namedDateRx = rx("(?<!\\d)(\\d{1,2})(?:st|nd|rd|th)?[ \\t.,/-]*($MONTHS)[a-z]*[ \\t.,'/-]*$YEAR")
    private val monthFirstRx = rx("$L($MONTHS)[a-z]*[ \\t.]*(\\d{1,2})(?:st|nd|rd|th)?[ \\t,.'-]+$YEAR")
    private val isoDateRx = Regex("(?<!\\d)(20\\d{2})[-/.](\\d{1,2})[-/.](\\d{1,2})(?!\\d)")
    private val dueLabel = rx("$L(?:due(?: date| on| by)?|pay(?:ment)? by|payable by|देय)$E[^\\d\\n]{0,14}$")
    private val headRx = rx("date.*\\b(?:due|pay by)\\b")
    private val dateLabel = rx("(?:date|dated|dt|दिनांक|तारीख|તારીખ)[^\\d\\n]{0,12}$")
    private val termsRx = rx("$L(?:payment|credit|due|terms)$E[^\\d\\n]{0,25}(\\d{1,3})[ \\t]*(?:days?|din|दिन|દિવસ)$E")
    private val amountRx = Regex("(?<![\\d/-])($NUM)(?![\\d/-]\\d)")

    private data class Dated(val at: IntRange, val day: LocalDate, val text: String)
    /** Cameras read a slash as I, l or |. One real slash and a four-digit year must still be there. */
    private val slashSlip = Regex("(?<![\\d/])(\\d{1,2})(?:/(?=\\d{1,2}[Il|])|[Il|](?=\\d{1,2}/))(\\d{1,2})[/Il|](20\\d{2})(?!\\d)")
    private val monthNames = listOf("जनवरी|जानेवारी", "फ़रवरी|फरवरी|फेब्रुवारी", "मार्च", "अप्रैल|एप्रिल", "मई|मे", "जून", "जुलाई|जुलै", "अगस्त|ऑगस्ट", "सितंबर|सितम्बर|सप्टेंबर", "अक्टूबर|अक्तूबर|ऑक्टोबर", "नवंबर|नवम्बर|नोव्हेंबर", "दिसंबर|दिसम्बर|डिसेंबर").map { Regex("(?<=\\d )(?:$it)(?=,? \\d{4})") }
    private fun dates(t: String): List<Dated> {
        fun of(rx: Regex, d: Int, m: Int, y: Int) = rx.findAll(t).mapNotNull { x -> val g = x.groupValues
            val month = g[m].toIntOrNull() ?: (MONTHS.split("|").indexOf(g[m].lowercase()) + 1)
            runCatching { LocalDate.of(g[y].toInt().let { if (it < 100) 2000 + it else it }, month, g[d].toInt()) }.getOrNull()?.let { Dated(x.range, it, x.value.trim()) } }
        return (of(dateRx, 1, 2, 3) + of(namedDateRx, 1, 2, 3) + of(monthFirstRx, 2, 1, 3) + of(isoDateRx, 3, 2, 1)).sortedBy { it.at.first }.toList()
    }

    private val totalRx = rx("$L(?:grand total|net (?:amount|total|payable)|amount payable|invoice (?:value|total)|bill total|total|कुल|एकूण|કુલ)$E")
    private val finalRx = rx("$L(?:grand total|net (?:amount|total|payable)|amount payable|invoice (?:value|total)|bill total)$E")
    /** Old dues added into the total are not part of this bill, so the owner looks. */
    private val oldDues = rx("(?:previous|prev|old|opening|last|पिछला|जूना|જૂનું)[ \\t.]*(?:balance|bal|due|baki|बाकी|બાકી)")
    /** A total of something else, or the label over the amount in words. */
    private val notFinal = rx("(?:total |bill |invoice )?(?:amount|rupees|value|total)?[ \\t]*\\(?in words\\)?|sub[ \\t-]*total|total[ \\t]+(?:c|s|i)?(?:gst|tax|discount)|total before tax|taxable (?:total|value|amount)")

    /**
     * [photo]: the words came through a camera, which can drop or change a digit without any sign of it.
     * [big]: the largest printed lines, biggest first, where a bill usually carries the seller's name. [own]: this business, never its own supplier.
     */
    fun readBill(text: String, suppliers: List<KnownName>, photo: Boolean = false, big: List<String> = emptyList(), own: String = ""): BillRead {
        // On paper, "Thirty Two Thousand" is the total written out, not a figure in a sum.
        val t = monthNames.foldIndexed(if (photo) Normalizer.normalize(text.asciiDigits().replace('\u00A0', ' '), Normalizer.Form.NFC) else prepare(text)) { i, x, rx -> rx.replace(x, MONTHS.split("|")[i]) }.replace(slashSlip, "$1/$2/$3")
        val lines = t.lines().map { notFinal.replace(it, " ").trim() }.filter(String::isNotEmpty)
        val totals = lines.withIndex().filter { totalRx.containsMatchIn(it.value) && !countRx.containsMatchIn(it.value) }.let { all -> all.filter { finalRx.containsMatchIn(it.value) }.ifEmpty { all } }
        fun amounts(s: String) = amountRx.findAll(misread(s)).mapNotNull { Money.parse(it.groupValues[1]) }.filter { it > 0 }.toList()
        val named = totals.lastOrNull { amounts(it.value).isNotEmpty() }?.let { amounts(it.value).last() to it.value }
            // OCR often puts the figure on the line after "Total".
            ?: totals.lastOrNull()?.let { v -> lines.getOrNull(v.index + 1)?.let { next -> amounts(next).lastOrNull()?.let { it to "${v.value} $next" } } }
        val guess = if (named == null) rx("(?:$RUPEE)\\s*($NUM)").findAll(t).mapNotNull { m -> Money.parse(m.groupValues[1])?.let { it to m.value } }.maxByOrNull { it.first } else null
        val spelled = NumberWords.spelled(text).maxOrNull()
        val total: Read<Long> = named?.let { (v, from) -> settle(v, from, lines, spelled, ::amounts, photo).let { if (oldDues.containsMatchIn(t)) it.copy(sure = Sure.CHECK) else it } } ?: guess?.let { Read<Long>(it.first, it.second, if (photo && spelled == it.first / 100) Sure.HIGH else Sure.CHECK) }
            // "Amount 18300" alone may be one line of several, so it is only a suggestion.
            ?: lines.lastOrNull { rx("$L(?:bill )?(?:amount|amt|राशि|रकम|રકમ)$E").containsMatchIn(it) && amounts(it).isNotEmpty() }?.let { Read<Long>(amounts(it).last(), it, Sure.CHECK) }
            ?: spelled?.takeIf { photo }?.let { n -> Read<Long>(n * 100, "Amount in words", if (lines.any { l -> amounts(l).lastOrNull() == n * 100 }) Sure.HIGH else Sure.CHECK) } ?: Read(null)
        val days = dates(t); fun after(label: Regex, d: Dated) = label.containsMatchIn(t.substring(t.lastIndexOf('\n', d.at.first) + 1, d.at.first))
        
        // "Invoice Date  Due Date" as headings, with both dates on the line below.
        val below = days.zipWithNext().firstOrNull { (x, y) -> '\n' !in t.substring(x.at.first, y.at.first) && headRx.containsMatchIn(t.substring(0, x.at.first).substringBeforeLast('\n', "").substringAfterLast('\n')) }?.second
        val due = days.firstOrNull { after(dueLabel, it) } ?: below; val on = (days - setOfNotNull(due)).let { r -> r.firstOrNull { after(dateLabel, it) } ?: r.firstOrNull() }
        val terms = if (due == null && on != null) termsRx.find(t)?.let { m -> m.groupValues[1].toLong().takeIf { it in 1..365 }?.let { Read<LocalDate>(on.day.plusDays(it), m.value.trim()) } } else null
        val seller = withoutBuyer(t); val printed = sellerName(seller, big, own); val saved = match(seller, suppliers)
        // "Shree" alone must not turn Shree Krishan Traders into Shree Ganesh Traders.
        val same = saved.sure == Sure.HIGH || printed.value == null || suppliers.firstOrNull { it.id == saved.value }?.let { s -> (listOf(s.name) + s.aliases).any { slips(words(it).joinToString(""), words(printed.value).joinToString("")) <= 2 } } == true
        return BillRead(
            if (same) saved else Read(null),
            spokenNoRx.find(t)?.let { Read((it.groupValues[1] + "-" + it.groupValues[2]).uppercase(), it.value.trim(), Sure.CHECK) } ?: billNoRx.find(t)?.let { Read(it.groupValues[1].trimEnd('-', '/').uppercase(), it.value.trim()) }
                ?: looseNoRx.firstNotNullOfOrNull { it.find(t) }?.let { Read(it.groupValues[1].uppercase(), it.value.trim(), Sure.CHECK) } ?: Read(null),
            total,
            on?.let { Read<LocalDate>(it.day, it.text) } ?: Read(null),
            accountRx.find(t)?.let { m -> val raw = m.groupValues[1].uppercase(); val fixed = raw.replace('O', '0').replace('I', '1').replace('L', '1'); Read(fixed.filter { it.isLetterOrDigit() }, m.value.trim(), if (fixed == raw) Sure.HIGH else Sure.CHECK) } ?: Read(null),
            // The fifth IFSC character is always zero; cameras often read it as the letter O.
            Regex("$L([A-Z]{4})[0O]([A-Z0-9]{6})$E").find(t.uppercase())?.let { m -> val end = m.groupValues[2].replace('O', '0').takeIf { it.all(Char::isDigit) } ?: m.groupValues[2]; Read(m.groupValues[1] + "0" + end, m.value) } ?: Read(null),
            rx("a\\s*/\\s*c|account|acct|ifsc|bank|khata n|खाता|खाते|बैंक|बँक|ખાતા").containsMatchIn(t) && accountRx.find(t) == null, due?.let { Read<LocalDate>(it.day, it.text) } ?: terms ?: Read(null),
            if (same && saved.value != null) Read(null) else printed, Regex("\\d{2}[A-Z]{5}\\d{4}[A-Z][A-Z\\d]Z[A-Z\\d]").find(seller.uppercase())?.value,
            // A UPI ID has no dot after the @; an email address does.
            Regex("(?<![\\w.-])[A-Za-z0-9][A-Za-z0-9._-]+@[A-Za-z]{2,}(?![\\w.])").find(t)?.value?.lowercase(),
            lines.filter { chargeRx.containsMatchIn(it) && !totalRx.containsMatchIn(it) && !rx("gstin|gst no|before|excl").containsMatchIn(it) }.mapNotNull { amounts(it).lastOrNull() }.filter { it < (total.value ?: 0) }.sum().takeIf { it > 0 },
        )
    }

    /** Cameras read ₹ as 7 or another digit stuck to the figure: "₹1,32,300" comes back as "71,32,300". It is removed only when the bill itself proves the shorter figure. */
    private fun settle(v: Long, from: String, lines: List<String>, spelled: Long?, amounts: (String) -> List<Long>, photo: Boolean): Read<Long> {
        if (!photo) return Read(v, from, if (doubtful(v, from, lines, amounts, false)) Sure.CHECK else Sure.HIGH)
        if (spelled == v / 100) return Read(v, from)
        val digits = (v / 100).toString(); val short = if (digits.length > 3 && digits[0] in "1237") digits.drop(1).takeIf { it[0] != '0' }?.let { it.toLong() * 100 + v % 100 } else null
        val rows = lines.filter { it !in from }.mapNotNull { amounts(it).lastOrNull() }
        // A printed line or sum that agrees with the total settles it: the words may be the part that was misread.
        if (short != null && !adds(rows, v, 1)) {
            if (adds(rows, short, 2)) return Read(short, from)
            // Item lines may carry the same stray digit. Words or repaired lines alone are a good guess, so the owner looks.
            if (spelled == short / 100 || adds(rows.map { x -> (x / 100).toString().drop(1).toLongOrNull()?.let { it * 100 + x % 100 } ?: x }, short, 2)) return Read(short, from, Sure.CHECK)
        }
        return Read(v, from, if (spelled != null || doubtful(v, from, lines, amounts, true)) Sure.CHECK else Sure.HIGH)
    }
    /** Some run of at least [least] figures, top to bottom, adds up to [want]. */
    private fun adds(figures: List<Long>, want: Long, least: Int) = figures.indices.any { i -> var sum = 0L; figures.drop(i).take(40).withIndex().any { (n, x) -> sum += x; sum == want && n + 1 >= least } }

    private val buyerRx = rx("$L(?:buyer|bill(?:ed)?[ \\t]*to|sold[ \\t]*to|ship(?:ped)?[ \\t]*to|customer|consignee|party|m/s\\.?)(?:'s)?(?:[ \\t]*(?:name|details))?$E$GAP")
    /** The bill without the part that names the customer, who must never be taken for the supplier. */
    private fun withoutBuyer(t: String): String {
        var skip = false
        return t.lines().mapIndexed { n, l ->
            val m = buyerRx.find(l)?.takeIf { n > 1 || !it.value.startsWith("m/s", true) }
            when { m != null -> { skip = m.range.last >= l.trimEnd().length - 1; l.take(m.range.first) }; skip && l.isNotBlank() -> { skip = false; "" }; else -> l }
        }.joinToString("\n")
    }
    private val firmRx = rx("$L(?:traders?|trading|enterprises?|stores?|bhandar|company|co\\.?|sons|bros\\.?|brothers|mills?|agro|industries|foods?|grains?|corporation|corp|pvt|ltd|llp|agency|agencies|kirana|exports?|ट्रेडर्स|ट्रेडिंग|भंडार|एंटरप्राइजेज|कंपनी|ટ્રેડર્સ|ટ્રેડિંગ|ભંડાર|કંપની)$E")
    private val notNameRx = rx("@|www|https?|$L(?:invoice|bill|memo|estimate|quotation|challan|original|duplicate|copy|date|gstin?|pan|fssai|phone|ph|mob|mobile|tel|email|shop|plot|road|rd|street|nagar|near|opp|dist|state|jurisdiction|address|total|amount|qty|quantity|rate|item|commodity|description|particulars|hsn|bank|ifsc|upi|account|payment|scan|thank|thanks|trusted|since|wholesale|retail|dealers?|suppliers?|specialists?|commission|for a|better|बिल|दिनांक|બિલ|તારીખ)$E|shree ganeshay?")
    private fun sellerName(seller: String, big: List<String>, own: String): Read<String> {
        val parts = seller.lines().flatMap { it.split(Regex("[ \\t]{2,}")) }.map { it.trim(' ', ':', '-', ',', '.', '|', '*') }
        fun fits(s: String) = s.count(Char::isLetter) >= 4 && s.count(Char::isDigit) <= 2 && s.length <= 50 && !notNameRx.containsMatchIn(s) && !totalRx.containsMatchIn(s) && words(s) != words(own)
        val tall = big.map { b -> b.trim(' ', ':', '-', ',', '.', '|', '*') }.filter { it in parts }
        val signed = parts.mapNotNull { rx("^for[ \\t]+(.+)").find(it)?.groupValues?.get(1) }
        val firm = (tall + parts.take(14) + signed).firstOrNull { fits(it) && firmRx.containsMatchIn(it) && words(it).size > 1 }
        return firm?.let { Read(it.removePrefixIgnoringCase("m/s").trim(' ', '.'), it) } ?: (tall + parts.take(if (seller.lines().size > 3) 3 else 0)).firstOrNull { fits(it) }?.let { Read(it, it, Sure.CHECK) } ?: Read(null)
    }
    private fun String.removePrefixIgnoringCase(p: String) = if (startsWith(p, true)) drop(p.length) else this
    /** How many letters must change to turn one into the other. */
    private fun slips(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) { val next = IntArray(b.length + 1); next[0] = i + 1; for (j in b.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1); row = next }
        return row[b.length]
    }

    /** "Total Bags 15", "Total 15 bags": a count, not money. */
    private val countRx = rx("$L(?:total|कुल|एकूण|કુલ)\\s*(?:no\\.?\\s*(?:of)?\\s*)?(?:qty|quantity|weight|wt|items?|pcs|pieces|nos|$unitAlt)$E|$L(?:total|कुल|एकूण|કુલ)\\s*[:=-]?\\s*$NUM\\s*(?:qty|items?|pcs|pieces|nos|$unitAlt)$E")
    private val mixedRx = Regex("(?<![\\p{L}\\d])(?=[\\d,.OoIl]*\\d[\\d,.OoIl]*\\d)\\d[\\d,.]*[OoIl][\\dOoIl,.]*(?![\\p{L}])")
    /** Cameras read 0 as O and 1 as l inside figures. The repaired figure is always shown to the owner. */
    private val splitRx = Regex("(?<![\\d,.])(\\d{1,3}(?:,\\d{2,3})*), (\\d{3})(?![\\d,])")
    /** For one line from the camera, where columns are already apart: "62, 000" is 62,000. Never for typed words. */
    fun cameraLine(s: String) = splitRx.replace(s, "$1,$2")
    private fun misread(s: String) = mixedRx.replace(s) { it.value.replace(Regex("[Oo]"), "0").replace(Regex("[Il]"), "1") }
    private val groupedRx = Regex("\\d{1,3}(?:,\\d{2})*,\\d{3}(?:\\.\\d+)?|\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?")

    /** A total is taken as certain only when nothing on the bill argues against it and, for a photo, its own sums agree. */
    private fun doubtful(total: Long, from: String, lines: List<String>, amounts: (String) -> List<Long>, photo: Boolean): Boolean {
        if (mixedRx.containsMatchIn(from)) return true
        if (amountRx.findAll(from).any { m -> ',' in m.groupValues[1] && !groupedRx.matches(m.groupValues[1].trimEnd(',')) }) return true
        // Something printed as money that is bigger than the "total".
        if (lines.any { l -> amountRx.findAll(l).any { m -> (groupedRx.matches(m.groupValues[1]) || Regex("\\d+\\.\\d{2}").matches(m.groupValues[1])) && (Money.parse(m.groupValues[1]) ?: 0) > total } }) return true
        if (!photo) return false
        return !adds(lines.filter { it !in from }.mapNotNull { amounts(it).lastOrNull() }, total, 1)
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
