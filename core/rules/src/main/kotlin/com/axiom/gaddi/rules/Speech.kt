package com.axiom.gaddi.rules

import java.math.BigDecimal
import java.text.Normalizer

/** Number words in Hindi, Gujarati, Marathi, Indian English and Roman Hindi, as speech services write them: "दो हज़ार सात सौ साठ" is 2760. */
object NumberWords {
    private const val HI = "एक|दो|तीन|चार|पांच पाँच|छह छः छे छ|सात|आठ|नौ|दस|ग्यारह|बारह|तेरह|चौदह|पंद्रह पन्द्रह|सोलह|सत्रह|अठारह अट्ठारह|उन्नीस|बीस|इक्कीस|बाईस बाइस|तेईस तेइस|चौबीस|पच्चीस पचीस|छब्बीस|सत्ताईस सत्ताइस|अट्ठाईस अट्ठाइस अठ्ठाईस अठ्ठाइस अठाईस|उनतीस उन्तीस|तीस|इकतीस इकत्तीस|बत्तीस|तैंतीस तेतीस|चौंतीस चौतीस|पैंतीस पैतीस|छत्तीस|सैंतीस सैतीस|अड़तीस|उनतालीस उन्तालीस|चालीस|इकतालीस|बयालीस|तैंतालीस तैतालीस|चौवालीस चवालीस|पैंतालीस पैतालीस|छियालीस|सैंतालीस सैतालीस|अड़तालीस|उनचास उन्चास|पचास|इक्यावन|बावन|तिरपन तिरेपन|चौवन|पचपन|छप्पन|सत्तावन|अट्ठावन अठावन|उनसठ|साठ|इकसठ|बासठ|तिरसठ तिरेसठ|चौंसठ चौसठ|पैंसठ पैसठ|छियासठ|सड़सठ|अड़सठ|उनहत्तर|सत्तर|इकहत्तर|बहत्तर|तिहत्तर|चौहत्तर|पचहत्तर|छिहत्तर|सतहत्तर|अठहत्तर|उनासी उन्यासी|अस्सी|इक्यासी|बयासी|तिरासी|चौरासी|पचासी|छियासी|सत्तासी|अट्ठासी अठासी|नवासी|नब्बे|इक्यानवे इक्यानबे|बानवे बानबे|तिरानवे तिरानबे|चौरानवे चौरानबे|पचानवे पंचानवे पचानबे|छियानवे छियानबे|सत्तानवे सत्तानबे|अट्ठानवे अट्ठानबे|निन्यानवे निन्यानबे"
    private const val GU = "એક|બે|ત્રણ|ચાર|પાંચ|છ|સાત|આઠ|નવ|દસ|અગિયાર|બાર|તેર|ચૌદ|પંદર|સોળ|સત્તર|અઢાર|ઓગણીસ|વીસ|એકવીસ|બાવીસ|ત્રેવીસ|ચોવીસ|પચ્ચીસ પચીસ|છવ્વીસ|સત્તાવીસ|અઠ્ઠાવીસ અઠ્યાવીસ|ઓગણત્રીસ|ત્રીસ|એકત્રીસ|બત્રીસ|તેત્રીસ|ચોત્રીસ|પાંત્રીસ|છત્રીસ|સાડત્રીસ|આડત્રીસ|ઓગણચાલીસ|ચાલીસ|એકતાલીસ|બેતાલીસ|ત્રેતાલીસ તેતાલીસ|ચુંમાલીસ ચુમ્માલીસ|પિસ્તાલીસ|છેતાલીસ|સુડતાલીસ|અડતાલીસ|ઓગણપચાસ|પચાસ|એકાવન|બાવન|ત્રેપન|ચોપન|પંચાવન|છપ્પન|સત્તાવન|અઠ્ઠાવન|ઓગણસાઠ|સાઠ|એકસઠ|બાસઠ|ત્રેસઠ|ચોસઠ|પાંસઠ|છાસઠ|સડસઠ|અડસઠ|અગણોસિત્તેર ઓગણોસિત્તેર|સિત્તેર|એકોતેર|બોતેર|તોતેર|ચુંમોતેર|પંચોતેર|છોતેર|સિત્યોતેર|ઇઠ્યોતેર|ઓગણાએંસી|એંસી એંશી|એક્યાસી|બ્યાસી|ત્યાસી|ચોર્યાસી|પંચાસી|છ્યાસી|સત્યાસી|અઠ્યાસી|નેવ્યાસી|નેવું|એકાણું|બાણું|ત્રાણું|ચોરાણું|પંચાણું|છન્નું|સત્તાણું|અઠ્ઠાણું|નવ્વાણું"
    private const val EN = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty"
    private val value: Map<String, BigDecimal> = buildMap {
        for (list in listOf(HI, GU, EN)) list.split("|").forEachIndexed { i, w -> w.split(" ").forEach { put(clean(it), BigDecimal(i + 1)) } }
        fun add(n: Int, words: String) = words.split(" ").forEach { put(clean(it), BigDecimal(n)) }
        add(30, "thirty tees"); add(40, "forty chalis"); add(50, "fifty pachas pachaas"); add(60, "sixty"); add(70, "seventy sattar"); add(80, "eighty assi"); add(90, "ninety nabbe")
        add(1, "ek"); add(2, "do दोन be"); add(3, "teen tran"); add(4, "char chaar"); add(5, "paanch panch पाच"); add(6, "chhe chah chhah सहा"); add(7, "saat"); add(8, "aath"); add(9, "nau नऊ"); add(10, "das dus दहा")
        add(11, "gyarah अकरा"); add(12, "barah बारा"); add(13, "terah"); add(14, "chaudah"); add(15, "pandrah पंधरा"); add(16, "solah"); add(18, "atharah"); add(20, "bees वीस"); add(25, "pachees पंचवीस"); add(50, "पन्नास"); add(60, "साठ")
    }
    private val times = mapOf("सौ" to 100, "सो" to 100, "शे" to 100, "સો" to 100, "sau" to 100, "hundred" to 100, "हजार" to 1000, "હજાર" to 1000, "hazar" to 1000, "hazaar" to 1000, "hajar" to 1000, "thousand" to 1000, "लाख" to 100_000, "લાખ" to 100_000, "lakh" to 100_000, "lac" to 100_000, "lakhs" to 100_000, "crore" to 10_000_000, "करोड़" to 10_000_000, "કરોડ" to 10_000_000)
        .mapKeys { clean(it.key) }
    /** "साढ़े तीन" is 3.5 and "पौने दो सौ" is 175, so these shift the number that follows. */
    private val shift = mapOf("साढ़े" to "0.5", "साडे" to "0.5", "સાડા" to "0.5", "sadhe" to "0.5", "saadhe" to "0.5", "सवा" to "0.25", "સવા" to "0.25", "sava" to "0.25", "पौने" to "-0.25", "પોણા" to "-0.25", "paune" to "-0.25").map { clean(it.key) to BigDecimal(it.value) }.toMap()
    private val whole = mapOf("डेढ़" to "1.5", "दीड" to "1.5", "દોઢ" to "1.5", "dedh" to "1.5", "ढाई" to "2.5", "अढ़ाई" to "2.5", "अडीच" to "2.5", "અઢી" to "2.5", "dhai" to "2.5").map { clean(it.key) to BigDecimal(it.value) }.toMap()

    /** One spelling for letters that can be typed two ways, such as ड़, and without the dot under ज़. */
    fun clean(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace("ज़", "ज")

    private val ones = EN.split("|").take(9).toSet(); private val englishTens = setOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val beside = setOf("rupees", "rupee", "rs", "inr", "only", "words", "in", "amount", "total", "paise", "paisa", "रुपये", "रुपए", "मात्र", "રૂપિયા", "પુરા").map(::clean).toSet()
    /** Amounts a bill writes out, as in "One Lakh Thirty Two Thousand Three Hundred Rupees Only". */
    fun spelled(text: String): List<Long> {
        val out = mutableListOf<Long>(); var run = mutableListOf<String>(); var clear = true; var end = 0
        fun close(ok: Boolean) { if (ok && clear && run.size > 1 && run.any { it in times }) parse(run)?.let { out += it.toLong() }; run = mutableListOf() }
        for (m in token.findAll(text)) {
            val w = clean(m.value); val near = '\n' !in text.substring(end, m.range.first); end = m.range.last + 1
            // An unknown word touching the number, such as "Tventy Seven Thousand", may be a misread part of it, so the number is not used.
            if (w in value || w in times) { if (run.isEmpty()) clear = clear || !near; run += w } else if (w != "and") { val plain = w in beside || w[0].isDigit(); close(!near || plain); clear = plain }
        }
        close(true); return out
    }

    private fun parse(words: List<String>): BigDecimal? {
        var total = BigDecimal.ZERO; var now: BigDecimal? = null; var add: BigDecimal? = null; var small = true; var tens = false
        for (w in words) {
            val v = value[w] ?: whole[w] ?: w.replace(",", "").takeIf { it.isNotEmpty() && it[0].isDigit() }?.toBigDecimalOrNull(); val m = times[w]
            when {
                w in shift -> { if (add != null) return null; add = shift.getValue(w) }
                m != null -> { tens = false
                    val n = (now ?: BigDecimal.ONE) + (add ?: BigDecimal.ZERO); add = null
                    if (m == 100) { if (n >= BigDecimal(100)) return null; now = n * BigDecimal(100); small = true } else { total += n * BigDecimal(m); now = null; small = true }
                }
                // English says "thirty two" in two words.
                tens && w in ones -> { now = now!! + v!!; tens = false }
                // Two small numbers in a row, "तीन चार", are not one number.
                v != null -> { if (now != null && (!small || v >= BigDecimal(100))) return null; now = (now ?: BigDecimal.ZERO) + v; small = false; tens = w in englishTens }
                else -> return null
            }
        }
        return total + (now ?: BigDecimal.ZERO) + (add ?: BigDecimal.ZERO)
    }

    private val token = Regex("[\\p{L}\\p{M}]+|\\d[\\d,]*(?:\\.\\d+)?")
    /**
     * Writes number words as digits. A single word is changed only right before something counted or priced ([next]),
     * because "do" and "दो" also mean "give".
     */
    fun toDigits(text: String, next: Regex): String {
        val ts = token.findAll(text).toList(); val out = StringBuilder(); var at = 0; var i = 0
        fun known(w: String) = clean(w).let { it in value || it in times || it in shift || it in whole || it[0].isDigit() }
        while (i < ts.size) {
            if (!known(ts[i].value)) { i++; continue }
            var j = i; while (j + 1 < ts.size && known(ts[j + 1].value) && text.substring(ts[j].range.last + 1, ts[j + 1].range.first).isBlank()) j++
            var end = j; var n: BigDecimal? = null
            while (end >= i) { n = parse(ts.subList(i, end + 1).map { clean(it.value) }); if (n != null) break; end-- }
            if (n == null) { i++; continue }
            val run = ts.subList(i, end + 1).map { clean(it.value) }; val wordy = run.any { !it[0].isDigit() }
            val sure = run.size > 1 && run.any { it in times || it in shift } || run.size == 1 && next.matchesAt(text, ts[end].range.last + 1)
            if (wordy && sure && n.signum() > 0) { out.append(text, at, ts[i].range.first).append(n.stripTrailingZeros().toPlainString()); at = ts[end].range.last + 1 }
            i = end + 1
        }
        return out.append(text, at, text.length).toString()
    }
}

/**
 * Compares names by sound, so "रमेश भाई", "રમેશભાઈ" and "Rameshbhai" are the same buyer. A match made this way is
 * always shown to the owner for a look before it is used.
 */
object NameSound {
    private val consonants = mapOf('क' to "k", 'ख' to "k", 'ग' to "g", 'घ' to "g", 'ङ' to "n", 'च' to "c", 'छ' to "c", 'ज' to "j", 'झ' to "j", 'ञ' to "n", 'ट' to "t", 'ठ' to "t", 'ड' to "d", 'ढ' to "d", 'ण' to "n",
        'त' to "t", 'थ' to "t", 'द' to "d", 'ध' to "d", 'न' to "n", 'प' to "p", 'फ' to "f", 'ब' to "b", 'भ' to "b", 'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l", 'ळ' to "l", 'व' to "v", 'श' to "s", 'ष' to "s", 'स' to "s", 'ह' to "h")
    private val vowels = mapOf('अ' to "a", 'आ' to "a", 'इ' to "i", 'ई' to "i", 'उ' to "u", 'ऊ' to "u", 'ऋ' to "ri", 'ए' to "i", 'ऐ' to "ai", 'ओ' to "u", 'औ' to "au", 'ऑ' to "u", 'ऍ' to "i")
    private val signs = mapOf('ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u", 'ृ' to "ri", 'े' to "i", 'ै' to "ai", 'ो' to "u", 'ौ' to "au", 'ॉ' to "u", 'ॅ' to "i")

    /** A rough Roman spelling of how the word sounds. */
    fun of(word: String): String {
        // Gujarati letters sit exactly 0x180 after their Devanagari twins.
        val w = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFC).map { if (it in '઀'..'૿') it - 0x180 else it }
        val out = StringBuilder(); var i = 0
        if (w.any { it in 'ऀ'..'ॿ' }) while (i < w.size) {
            val c = w[i]; val after = w.getOrNull(i + 1); val next = if (after == '़') w.getOrNull(i + 2) else after
            when { c in consonants -> { out.append(consonants[c]); if (next != null && next !in signs && next != '्' && next != 'ं' || next == 'ं' && i + 2 < w.size) out.append("a") }
                c in signs -> out.append(signs[c]); c in vowels -> out.append(vowels[c])
                // The nasal dot is heard as "n" before another sound, and hardly at all at the end.
                c == 'ं' || c == 'ँ' -> if (i + 1 < w.size) out.append("n"); c.code < 128 -> out.append(c) }
            i++
        } else out.append(w.joinToString("").replace("sh", "s").replace("ph", "f").replace("ee", "i").replace("oo", "u").replace(Regex("(?<=[kgcjtdb])h"), "").replace('e', 'i').replace('o', 'u').replace('w', 'v').replace('z', 'j').replace('q', 'k').replace("x", "ks"))
        return out.toString().replace(Regex("(.)\\1+"), "$1")
    }
    fun bones(sound: String) = sound.take(1) + sound.drop(1).filter { it !in "aiu" }
}

/** The same goods in the languages of the mandi. Only widens how saved goods are recognised; it never adds goods. */
object GoodsNames {
    private val groups = listOf("gehu gehun gehoon wheat गेहूं गेहूँ गेहू गहू ઘઉં", "chana channa chickpea gram चना चणा हरभरा ચણા", "moong mung मूंग मूग મગ મૂંગ", "toor tur tuar arhar तुअर तूर अरहर તુવેર", "urad उड़द उडीद અડદ", "masoor masur lentil मसूर મસૂર",
        "chawal rice चावल तांदूळ ચોખા", "makka maize corn मक्का मका મકાઈ", "bajra bajri बाजरा बाजरी બાજરી", "jowar jwar ज्वार ज्वारी જુવાર", "cheeni chini sugar shakkar चीनी शक्कर साखर ખાંડ", "soyabean soybean soya सोयाबीन સોયાબીન", "sarson mustard सरसों मोहरी સરસવ",
        "jeera jira cumin जीरा जिरे જીરું", "dhaniya coriander धनिया धणे ધાણા", "haldi turmeric हल्दी हळद હળદર", "mirch mirchi chilli मिर्च मिरची મરચું મરચાં", "kapas cotton कपास कापूस કપાસ", "aloo aalu potato आलू बटाटा બટાકા", "pyaz pyaaz onion प्याज कांदा ડુંગળી",
        "lahsun garlic लहसुन लसूण લસણ", "moongfali groundnut peanut मूंगफली शेंगदाणा મગફળી", "til sesame तिल तीळ તલ").map { it.split(" ") }
    fun also(name: String): List<String> = name.trim().lowercase().let { n -> groups.firstOrNull { n in it }.orEmpty().filter { it != n } }
}
