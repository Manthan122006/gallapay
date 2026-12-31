package com.axiom.gaddi.rules

import java.time.LocalDate

private fun rx(s: String) = Regex("(?<![\\p{L}\\p{M}])(?:$s)(?![\\p{L}\\p{M}])", RegexOption.IGNORE_CASE)

/** What the owner said about one bill. It only chooses which button was meant; the PIN and every rule still follow. */
enum class Say { APPROVE, CORRECT, STOP, UNCLEAR;
    companion object {
        private val stop = rx("nahi+n?|na|nako|nakko|mat|ruko|roko|rok do|rok|thamba|thaamba|thamb|stop|wait|hold|don'?t|do not|no|cancel|reject|band karo|नहीं|नही|मत|रुको|रोको|रोक दो|रोक|नको|थांबा|थांब|थांबवा|होल्ड|रद्द|स्टॉप")
        private val correct = rx("kam kar ?ke|kam karke|kaat ?ke|kaat kar|ghata ?ke|kami kar(?:un|oon)|kami karoon|vaja kar(?:un|oon)|sahi (?:rakam|amount|hisaab)|barobar rakkam|correct(?:ed)?(?: amount)?|कम कर ?के|काट ?के|काटकर|घटा ?के|कमी करून|वजा करून|सही (?:रकम|अमाउंट|हिसाब)|बरोबर रक्कम|योग्य रक्कम")
        private val yes = rx("ha+n+|haa+|ho+|hoy|ji|yes|ok|okay|theek hai|thik hai|manzoor|approve(?:d)?|pay|हाँ|हां|हा|हो|होय|जी|ठीक है|ठीक आहे|मंज़ूर|मंजूर")
        private val send = rx("bhej ?(?:do|dijiye|de|o)|bhejo|bhej do|de do|dedo|kar do|kardo|pathva|pathav|pathvun dya|dya|de(?:oo)?n taka|send|pay|approve(?:d)?|manzoor|भेज ?(?:दो|दीजिए|दे)|भेजो|दे दो|कर दो|पाठवा|पाठव|द्या|मंज़ूर|मंजूर|अप्रूव")
        private val asking = rx("kya|kyun?|kyon|kab|kitna|why|what|should i|can i|क्या|क्यों|कब|कितना|का\\?|काय|किती")
        /** "Haan" alone is not enough to move money: a clear yes and a clear verb are both needed. Any "no" wins over a "yes". */
        fun of(text: String): Say { val t = text.trim()
            return when {
                t.isEmpty() || '?' in t || asking.containsMatchIn(t) -> UNCLEAR
                stop.containsMatchIn(t) -> STOP
                correct.containsMatchIn(t) && send.containsMatchIn(t) -> CORRECT
                yes.containsMatchIn(t) && send.containsMatchIn(t) -> APPROVE
                else -> UNCLEAR
            } }
    } }

enum class Question { WHY, BANK_CHANGED, DUE_TODAY, STOPPED, CAN_SPEND, BUDGET, PENDING, UNKNOWN;
    companion object {
        private val order = listOf(
            WHY to rx("kyun?|kyon|kyu|why|reason|wajah|ka\\s+(?:thambavl[ae]|rokl[ae]|hold)|क्यों|क्यूँ|क्यूं|वजह|कारण|का\\s+(?:थांबवल[ाे]|रोखल[ाे]|होल्ड)"),
            BANK_CHANGED to rx("(?:bank|account|khata|khate|a/c|खाता|खाते|बैंक|बँक|अकाउंट|अकाऊंट).*(?:badl[aei]|badal\\w*|chang\\w*|naya|new|nav[ie]n|बदल[ाेीलं]*|बदलल[ाेीं]|नया|नवीन|चेंज)"),
            CAN_SPEND to rx("(?:kitna|kitne|how much|kiti|कितना|कितने|किती).*(?:kharch|de sakt[aei]|spend|free|safe|cash|खर्च|दे सकत[ाेी]|कैश|शिल्लक|देऊ शकतो)|wages?|pagar|salary|tankhwah|पगार|तनख्वाह|तनख़्वाह|सैलरी"),
            BUDGET to rx("budget|limit|बजट|लिमिट|मर्यादा"),
            DUE_TODAY to rx("(?:aaj|aj|today|आज).*(?:bills?|pay|payment|dena|dene|de[yn]e|bhar\\w*|बिल[ेों]*|पेमेंट|देना|देने|देणे|द्यायचे|भर\\S*)"),
            STOPPED to rx("hold|block(?:ed)?|ruk[ae]|rok[ae]|stopped|suspicious|shak|fraud|होल्ड|ब्लॉक|रुका|रुके|रोका|रोके|थांबल\\S*|शक|फ्रॉड"),
            PENDING to rx("pending|baki|baaki|kitna|kitne|kiti|due|owe|outstanding|dena|total|udhaar|बाकी|बाक़ी|कितना|कितने|किती|देना|देणे|उधार|पेंडिंग"),
        )
        fun of(text: String): Question = order.firstOrNull { it.second.containsMatchIn(text) }?.first ?: UNKNOWN
    } }

data class AskBill(val id: String, val supplierId: String?, val supplier: String, val no: String, val leftPaise: Long, val dueDay: Long?, val decision: Decision, val rule: Rule?)
/** Every figure comes from saved records. [changed] holds suppliers with a bank change nobody has settled, and the last digits asked for. */
data class AskFacts(val today: LocalDate, val bills: List<AskBill>, val owedPaise: Map<String, Long>, val changed: Map<String, String>, val freeCashPaise: Long?, val budgetLeftPaise: Long?, val names: Map<String, String>)
data class Answer(val text: String, val billIds: List<String> = emptyList())

/** Fixed sentences filled with saved figures. Nothing is composed freely, so an answer can never say what the records do not. */
object Answers {
    private fun Tongue.pick(hi: String, mr: String, en: String) = when (this) { Tongue.MR -> mr; Tongue.EN -> en; else -> hi }
    private fun m(p: Long) = Money.format(p)

    fun why(r: Rule?, t: Tongue) = when (r) {
        Rule.ACCOUNT_CHANGED -> t.pick("बैंक खाता बदला हुआ है", "बँक खाते बदललेले आहे", "the bank account is different")
        Rule.NO_SAVED_ACCOUNT -> t.pick("इस सप्लायर का कोई खाता सेव नहीं है", "या पुरवठादाराचे खाते सेव्ह नाही", "no bank account is saved for this supplier")
        Rule.SAME_DOCUMENT, Rule.DUPLICATE_BILL_NO -> t.pick("यह बिल पहले ही दर्ज है", "हे बिल आधीच नोंदलेले आहे", "this bill is already recorded")
        Rule.DUPLICATE_AMOUNT, Rule.SIMILAR_BILL -> t.pick("यह किसी पुराने बिल जैसा दिखता है", "हे जुन्या बिलासारखे दिसते", "it looks like an earlier bill")
        Rule.AMOUNT_DIFFERS, Rule.DEAL_MISMATCH -> t.pick("बिल सौदे से मेल नहीं खाता", "बिल सौद्याशी जुळत नाही", "it does not match the deal")
        Rule.NO_DEAL_SLIP -> t.pick("इसका कोई सौदा नहीं जुड़ा है", "याला सौदा जोडलेला नाही", "no deal is linked to it")
        Rule.WEEKLY_BUDGET -> t.pick("इस हफ़्ते का बजट पार हो जाएगा", "या आठवड्याचे बजेट ओलांडले जाईल", "it goes past this week's budget")
        Rule.LOW_CASH -> t.pick("मज़दूरी के लिए रखा पैसा कम पड़ जाएगा", "पगारासाठी ठेवलेले पैसे कमी पडतील", "it would eat into the money kept for wages")
        Rule.ORDERS_IN_BILL -> t.pick("बिल में जाँच रोकने का आदेश लिखा है", "बिलात तपासणी टाळण्याची सूचना आहे", "the bill tells you to skip checks")
        else -> t.pick("कुछ जानकारी बाकी है", "काही माहिती बाकी आहे", "some details are missing")
    }

    /** [bill]: the bill on screen, if any. [supplier]: a saved supplier named in the question. */
    fun of(text: String, f: AskFacts, t: Tongue, supplier: String? = null, bill: String? = null): Answer {
        val one = f.bills.firstOrNull { it.id == bill }; val who = supplier ?: one?.supplierId; val name = who?.let(f.names::get)
        val mine = if (supplier != null) f.bills.filter { it.supplierId == supplier } else f.bills; val held = mine.filter { it.decision != Decision.PAY }
        fun ids(l: List<AskBill>) = l.take(5).map { it.id }
        return when (Question.of(text)) {
            Question.WHY -> (if (supplier == null) one else null).let { x -> if (x != null) listOf(x).filter { it.decision != Decision.PAY } else held }.let { l ->
                if (l.isEmpty()) Answer(t.pick("कोई बिल रुका हुआ नहीं है।", "कोणतेही बिल थांबवलेले नाही.", "No bill is on hold."))
                else Answer(l.take(3).joinToString(" ") { b -> t.pick("${b.supplier} का ${m(b.leftPaise)} का बिल रुका है, क्योंकि ${why(b.rule, t)}।", "${b.supplier} चे ${m(b.leftPaise)} चे बिल थांबवले आहे, कारण ${why(b.rule, t)}.", "${b.supplier}'s bill for ${m(b.leftPaise)} is stopped because ${why(b.rule, t)}.") }, ids(l)) }
            Question.BANK_CHANGED -> { val l = f.changed.filterKeys { who == null || it == who }
                if (l.isEmpty()) Answer(if (name != null) t.pick("नहीं। $name का खाता वही है जो आपने सेव किया था।", "नाही. $name चे खाते तुम्ही सेव्ह केलेलेच आहे.", "No. $name still has the account you saved.") else t.pick("किसी सप्लायर का खाता नहीं बदला है।", "कोणत्याही पुरवठादाराचे खाते बदललेले नाही.", "No supplier's account has changed."))
                else Answer(l.entries.joinToString(" ") { (id, to) -> val n = f.names[id].orEmpty(); t.pick("हाँ। $n के लिए नया खाता $to माँगा गया है। सेव किए नंबर पर फोन करके पूछिए।", "हो. $n साठी नवीन खाते $to मागितले आहे. सेव्ह केलेल्या नंबरवर फोन करून विचारा.", "Yes. Someone asked to pay $n on a new account $to. Call the number you saved.") }, ids(f.bills.filter { it.supplierId in l.keys })) }
            Question.DUE_TODAY -> { val l = mine.filter { (it.dueDay ?: Long.MAX_VALUE) <= f.today.toEpochDay() }
                if (l.isEmpty()) Answer(t.pick("आज कोई बिल नहीं देना है।", "आज कोणतेही बिल द्यायचे नाही.", "No bill is due today."))
                else { val stop = l.count { it.decision != Decision.PAY }; Answer(t.pick("आज ${l.size} बिल देने हैं, कुल ${m(l.sumOf { it.leftPaise })}।", "आज ${l.size} बिले द्यायची आहेत, एकूण ${m(l.sumOf { it.leftPaise })}.", "${l.size} ${if (l.size == 1) "bill is" else "bills are"} due today, ${m(l.sumOf { it.leftPaise })} in all.") + if (stop > 0) t.pick(" इनमें से $stop रुके हैं।", " त्यापैकी $stop थांबवली आहेत.", " $stop of them ${if (stop == 1) "is" else "are"} stopped.") else "", ids(l)) } }
            Question.STOPPED -> if (held.isEmpty()) Answer(t.pick("कोई बिल रुका हुआ नहीं है।", "कोणतेही बिल थांबवलेले नाही.", "No bill is on hold.")) else Answer(t.pick("${held.size} बिल रुके हैं, कुल ${m(held.sumOf { it.leftPaise })}।", "${held.size} बिले थांबवली आहेत, एकूण ${m(held.sumOf { it.leftPaise })}.", "${held.size} ${if (held.size == 1) "bill is" else "bills are"} stopped, ${m(held.sumOf { it.leftPaise })} in all."), ids(held))
            Question.CAN_SPEND -> f.freeCashPaise?.let { c -> if (c > 0) Answer(t.pick("मज़दूरी और ज़रूरी खर्च रखकर ${m(c)} खाली हैं।", "पगार आणि आवश्यक खर्च ठेवून ${m(c)} मोकळे आहेत.", "After wages and essentials, ${m(c)} is free.")) else Answer(t.pick("अभी कुछ खाली नहीं है। मज़दूरी के लिए ${m(-c)} कम हैं।", "सध्या काहीही मोकळे नाही. पगारासाठी ${m(-c)} कमी आहेत.", "Nothing is free. You are ${m(-c)} short of what wages need.")) } ?: Answer(t.pick("पहले सेटिंग में नकद और मज़दूरी भरिए।", "आधी सेटिंगमध्ये रोख आणि पगार भरा.", "First enter your cash and wages in Budget and cash."))
            Question.BUDGET -> f.budgetLeftPaise?.let { b -> Answer(if (b >= 0) t.pick("इस हफ़्ते के बजट में ${m(b)} बचे हैं।", "या आठवड्याच्या बजेटमध्ये ${m(b)} शिल्लक आहेत.", "${m(b)} of this week's budget is left.") else t.pick("इस हफ़्ते का बजट ${m(-b)} पार हो चुका है।", "या आठवड्याचे बजेट ${m(-b)} ने ओलांडले आहे.", "This week's budget is over by ${m(-b)}.")) } ?: Answer(t.pick("हफ़्ते का बजट तय नहीं है।", "आठवड्याचे बजेट ठरवलेले नाही.", "No weekly budget is set."))
            Question.PENDING -> if (who != null) { val owed = f.owedPaise[who] ?: 0; val l = f.bills.filter { it.supplierId == who }
                if (owed <= 0) Answer(t.pick("$name का कुछ बाकी नहीं है।", "$name चे काहीही बाकी नाही.", "Nothing is pending for $name.")) else Answer(t.pick("$name के ${m(owed)} बाकी हैं।", "$name चे ${m(owed)} बाकी आहेत.", "You owe $name ${m(owed)}."), ids(l)) }
                else { val sum = f.owedPaise.values.filter { it > 0 }; Answer(t.pick("${sum.size} सप्लायर के कुल ${m(sum.sum())} बाकी हैं।", "${sum.size} पुरवठादारांचे एकूण ${m(sum.sum())} बाकी आहेत.", "You owe ${sum.size} ${if (sum.size == 1) "supplier" else "suppliers"} ${m(sum.sum())} in all."), ids(f.bills)) }
            Question.UNKNOWN -> Answer(t.pick("यह मैं समझ नहीं पाया। नीचे का कोई सवाल चुनिए।", "हे मला समजले नाही. खालील एक प्रश्न निवडा.", "I did not understand that. Try one of the questions below."))
        }
    }
}
