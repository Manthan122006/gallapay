package com.axiom.gaddi.rules

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Profit on one deal, worked out from what the goods cost. */
data class Margin(val profitPaise: Long, /** Profit on cost, in hundredths of a percent. */ val bp: Long)

object MarginRule {
    fun of(sellPaise: Long, costPaise: Long): Margin? = if (costPaise <= 0) null else Margin(sellPaise - costPaise, (sellPaise - costPaise) * 10_000 / costPaise)
    fun percent(bp: Long) = (if (bp < 0) "−" else "") + java.math.BigDecimal(kotlin.math.abs(bp)).movePointLeft(2).stripTrailingZeros().toPlainString() + "%"
    fun check(sellPaise: Long, costPaise: Long?, minimumBp: Int?): Finding? {
        val m = costPaise?.let { of(sellPaise, it) } ?: return null
        return when {
            m.profitPaise < 0 -> Finding(Rule.LOW_MARGIN, Decision.WARN, "You lose ${Money.format(-m.profitPaise)} on this deal. Goods cost ${Money.format(costPaise)}.")
            minimumBp != null && m.bp < minimumBp -> Finding(Rule.LOW_MARGIN, Decision.WARN, "Margin is ${percent(m.bp)}. Your minimum is ${percent(minimumBp.toLong())}.")
            else -> null
        }
    }
}

/** One money movement in date order. Positive: goods given on credit. Negative: money or goods back. */
data class Movement(val id: String, val label: String, val amountPaise: Long, val day: LocalDate, val dueDay: LocalDate? = null)
data class OpenDue(val id: String, val label: String, val amountPaise: Long, val leftPaise: Long, val day: LocalDate, val dueDay: LocalDate?)

/** Matches money received to the oldest sale first, the way a khata is settled by hand. */
object Settlement {
    private data class Part(val m: Movement, var left: Long, var paidDayPaise: Long = 0)
    private fun run(rows: List<Movement>): List<Part> {
        val parts = mutableListOf<Part>(); var credit = 0L
        for (r in rows.sortedBy { it.day }) {
            if (r.amountPaise > 0) { val p = Part(r, r.amountPaise); val use = minOf(credit, p.left); p.left -= use; credit -= use; parts += p }
            else {
                var pay = -r.amountPaise
                for (p in parts) { if (pay == 0L) break; val use = minOf(pay, p.left); p.left -= use; pay -= use; p.paidDayPaise += use / 100 * (r.day.toEpochDay() - p.m.day.toEpochDay()) }
                credit += pay
            }
        }
        return parts
    }
    fun open(rows: List<Movement>): List<OpenDue> = run(rows).filter { it.left > 0 }.map { OpenDue(it.m.id, it.m.label, it.m.amountPaise, it.left, it.m.day, it.m.dueDay) }
    /** Average days taken to pay, weighted by money. Null until something has been paid. */
    fun averageDaysToPay(rows: List<Movement>): Long? { val p = run(rows); val paid = p.sumOf { (it.m.amountPaise - it.left) / 100 }; return if (paid == 0L) null else p.sumOf { it.paidDayPaise } / paid }
}

enum class Trend { UP, STEADY, DOWN, NEW }
data class Score(val daysToPay: Long?, val pendingPaise: Long, val last30Paise: Long, val before30Paise: Long, val trend: Trend, val priceHint: String, val ratePaiseHint: Long, val suggestedLimitPaise: Long?)

object ScoreRule {
    const val LATE_DAYS = 15L
    fun of(rows: List<Movement>, today: LocalDate): Score {
        fun sold(from: Long, to: Long) = rows.filter { it.amountPaise > 0 && today.toEpochDay() - it.day.toEpochDay() in from until to }.sumOf { it.amountPaise }
        val now = sold(0, 30); val before = sold(30, 60); val days = Settlement.averageDaysToPay(rows)
        val trend = when { now == 0L && before == 0L || before == 0L && rows.none { today.toEpochDay() - it.day.toEpochDay() >= 30 } -> Trend.NEW; now * 100 > before * 110 -> Trend.UP; now * 100 < before * 90 -> Trend.DOWN; else -> Trend.STEADY }
        val (hint, delta) = when {
            days == null -> "No payments recorded yet, so keep your normal rate." to 0L
            days > LATE_DAYS -> "Pays in $days days on average. Consider ₹2 more per kg." to 200L
            trend == Trend.UP -> "Pays in $days days and is buying more. You could offer ₹1 less per kg." to -100L
            else -> "Pays in $days days. Your normal rate is fine." to 0L
        }
        // The most they have owed and then cleared is the only limit their own history proves.
        var due = 0L; var peak = 0L; var proven = 0L
        for (r in rows.sortedBy { it.day }) { due += r.amountPaise; if (r.amountPaise > 0) peak = maxOf(peak, due) else if (due <= peak / 10) { proven = maxOf(proven, peak); peak = due.coerceAtLeast(0) } }
        return Score(days, rows.sumOf { it.amountPaise }.coerceAtLeast(0), now, before, trend, hint, delta, proven.takeIf { it > 0 }?.let { (it + 99_999) / 100_000 * 100_000 })
    }
}

data class Need(val itemId: String, val orderedGrams: Long, val stockGrams: Long, val comingGrams: Long) { val buyGrams get() = (orderedGrams - stockGrams.coerceAtLeast(0) - comingGrams).coerceAtLeast(0) }

/** Day 0 polite, day 3 reminder, day 7 firmer, day 15 the owner is asked to call. */
enum class ReminderStep(val afterDays: Long, val label: String) { POLITE(0, "Polite"), REMINDER(3, "Reminder"), FIRM(7, "Firm"), CALL(15, "Call them") }
object ReminderRule {
    /** The step to take now, or null when the last one sent still covers today. */
    fun next(daysPastDue: Long, sent: Set<ReminderStep>): ReminderStep? = ReminderStep.entries.lastOrNull { daysPastDue >= it.afterDays }?.takeIf { it !in sent }
}

/** Frequent buyers get the base rate, occasional buyers pay the gap the owner sets. */
object TierRule { fun rate(basePaise: Long, dealsIn30Days: Int, frequentFrom: Int, gapPaise: Long) = if (dealsIn30Days >= frequentFrom) basePaise else basePaise + gapPaise }

/** The shop's money this week. Collections that have not arrived are shown but never spent: a promise is not cash. */
data class CashPlan(val cashPaise: Long, val wagesPaise: Long, val essentialsPaise: Long, /** Approved bills that have not left the bank yet. */ val promisedPaise: Long, val expectedPaise: Long = 0, val expectedDay: LocalDate? = null) {
    val keepPaise get() = wagesPaise + essentialsPaise
    val freePaise get() = cashPaise - promisedPaise - keepPaise
}
/** How a bill could be paid without breaking a limit. Only ever offered; nothing is split or delayed by itself. */
data class Split(val nowPaise: Long, val laterPaise: Long)

/** Which waiting bills fit in the money that is free, soonest due first. A suggestion only: nothing is approved, moved or paid by it. */
data class PlanLine(val id: String, val leftPaise: Long, val dueDay: Long?, val nowPaise: Long)
object PayPlan { fun of(bills: List<Triple<String, Long, Long?>>, freePaise: Long): List<PlanLine> { var free = freePaise.coerceAtLeast(0)
    // A bill that does not fit whole waits, so a smaller one due later may still go. Splitting is the owner's own choice.
    return bills.sortedWith(compareBy({ it.third ?: Long.MAX_VALUE }, { it.second })).map { (id, left, due) -> PlanLine(id, left, due, if (left <= free) left.also { free -= it } else 0) } } }

object CashRule {
    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun split(billPaise: Long, freePaise: Long): Split = freePaise.coerceIn(0, billPaise).let { Split(it, billPaise - it) }
    private fun advice(s: Split, wait: String) = if (s.nowPaise > 0) "Pay ${Money.format(s.nowPaise)} now and ${Money.format(s.laterPaise)} later, or wait $wait." else "Wait $wait."
    fun budget(billPaise: Long, paidThisWeekPaise: Long, limitPaise: Long?, week: LocalDate): Finding? {
        val total = paidThisWeekPaise + billPaise; if (limitPaise == null || total <= limitPaise) return null
        return Finding(Rule.WEEKLY_BUDGET, Decision.HOLD, "This takes the week to ${Money.format(total)}. Your weekly budget is ${Money.format(limitPaise)}.", "week:$week",
            listOf(Proof("Used this week", Money.format(paidThisWeekPaise), Money.format(total)), Proof("Weekly budget", Money.format(limitPaise), "${Money.format(total - limitPaise)} over")), total - limitPaise, advice(split(billPaise, limitPaise - paidThisWeekPaise), "for next week's budget"))
    }
    fun cash(billPaise: Long, plan: CashPlan?, week: LocalDate): Finding? {
        if (plan == null || plan.freePaise >= billPaise) return null
        val left = plan.cashPaise - plan.promisedPaise - billPaise; val short = billPaise - plan.freePaise.coerceAtLeast(0)
        val proof = listOfNotNull(Proof("Cash in hand", Money.format(plan.cashPaise - plan.promisedPaise), "${Money.format(left)} after this bill"), Proof("Wages", Money.format(plan.wagesPaise), "Must stay"),
            plan.essentialsPaise.takeIf { it > 0 }?.let { Proof("Rent and essentials", Money.format(it), "Must stay") }, plan.expectedPaise.takeIf { it > 0 }?.let { Proof("Expected collections", Money.format(it), "Not counted until it arrives") })
        return Finding(Rule.LOW_CASH, Decision.HOLD, "Paying leaves ${Money.format(left)}. You need ${Money.format(plan.keepPaise)} for wages and rent. " + if (plan.freePaise > 0) "Only ${Money.format(plan.freePaise)} is free now." else "Nothing is free to pay this week.", "cash:$week",
            proof, short, advice(split(billPaise, plan.freePaise), if (plan.expectedPaise > 0) "until collections arrive" else "until wages are paid"))
    }
}

/** How a broker charges. [PERCENT] values are hundredths of a percent; the others are paise for each bag or quintal. */
enum class DalaliPer(val label: String) { PERCENT("Percent"), BAG("Per bag"), QUINTAL("Per quintal") }
object Dalali {
    fun of(amountPaise: Long, bp: Int?): Long? = bp?.takeIf { it > 0 }?.let { (amountPaise * it + 5_000) / 10_000 }
    /** Null when it cannot be worked out, such as a rate per bag on goods sold loose with no bag weight. */
    fun of(per: DalaliPer, value: Long?, amountPaise: Long, qtyMilli: Long, unit: MandiUnit, bagGrams: Long?): Long? {
        if (value == null || value <= 0) return null
        if (per == DalaliPer.PERCENT) return of(amountPaise, value.toInt())
        val grams = Trade.lineTotal(qtyMilli, unit, 0, unit, bagGrams).weightGrams?.toBigDecimal()
        val count = if (per == DalaliPer.QUINTAL) grams?.movePointLeft(5) else if (unit.isBag) qtyMilli.toBigDecimal().movePointLeft(3) else if (grams != null && bagGrams != null && bagGrams > 0) grams.divide(bagGrams.toBigDecimal(), 9, java.math.RoundingMode.HALF_UP) else null
        return count?.multiply(value.toBigDecimal())?.setScale(0, java.math.RoundingMode.HALF_UP)?.toLong()
    }
}

data class Tax(val taxablePaise: Long, val cgstPaise: Long, val sgstPaise: Long, val igstPaise: Long) { val taxPaise get() = cgstPaise + sgstPaise + igstPaise; val totalPaise get() = taxablePaise + taxPaise }
object GstRule {
    private val shape = Regex("\\d{2}[A-Z]{5}\\d{4}[A-Z][A-Z\\d]Z[A-Z\\d]")
    fun valid(gstin: String) = shape.matches(gstin.trim().uppercase())
    /** Same state: half central, half state. Different state: all integrated. The first two digits are the state. */
    fun of(taxablePaise: Long, bp: Int, seller: String?, buyer: String?): Tax {
        val tax = (taxablePaise * bp + 5_000) / 10_000
        return if (buyer.isNullOrBlank() || seller.isNullOrBlank() || seller.take(2) == buyer.take(2)) Tax(taxablePaise, tax / 2, tax - tax / 2, 0) else Tax(taxablePaise, 0, 0, tax)
    }
}

/** A request to be paid that GPay, PhonePe, Paytm and every other UPI app can open. It moves nothing: the buyer checks it and enters their own UPI PIN. */
data class PayMe(val upi: String, val name: String, val paise: Long, val note: String) {
    /** Ordinary UPI stops near one lakh rupees a day. A bigger sum filled in would only fail, so the buyer types what they can send. */
    val fixed get() = paise in 1..MOST
    val link get() = "upi://pay?pa=$upi&pn=${enc(name.take(50))}" + (if (fixed) "&am=${java.math.BigDecimal(paise).movePointLeft(2).setScale(2).toPlainString()}" else "") + "&cu=INR&tn=${enc(note.take(40))}"
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    companion object { const val MOST = 1_00_000_00L; private val shape = Regex("[\\w.-]{2,}@[A-Za-z][A-Za-z0-9]+"); fun valid(id: String) = shape.matches(id) }
}

enum class Tongue(val label: String, val tag: String) { HI("हिन्दी", "hi-IN"), GU("ગુજરાતી", "gu-IN"), MR("मराठी", "mr-IN"), EN("English", "en-IN") }

/** Messages the owner sends. Fixed sentences filled with checked numbers, so a reply can never promise something the owner did not choose. */
object Words {
    fun unit(u: MandiUnit, t: Tongue) = when (t) {
        Tongue.HI -> when (u) { MandiUnit.KG -> "किलो"; MandiUnit.QUINTAL -> "क्विंटल"; MandiUnit.BORI -> "बोरी"; MandiUnit.KATTA -> "कट्टा" }
        Tongue.MR -> when (u) { MandiUnit.KG -> "किलो"; MandiUnit.QUINTAL -> "क्विंटल"; MandiUnit.BORI -> "पोती"; MandiUnit.KATTA -> "कट्टा" }
        Tongue.GU -> when (u) { MandiUnit.KG -> "કિલો"; MandiUnit.QUINTAL -> "ક્વિન્ટલ"; MandiUnit.BORI -> "બોરી"; MandiUnit.KATTA -> "કટ્ટા" }
        Tongue.EN -> u.label
    }
    /** Buyers are addressed by name only. Gaddi does not know, or guess, how each one likes to be greeted. */
    fun reply(t: Tongue, buyer: String, item: String, qty: String?, unit: MandiUnit?, ratePaise: Long, rateUnit: MandiUnit, available: Boolean): String {
        val q = if (qty != null && unit != null) "$qty ${unit(unit, t)} " else ""; val r = "${Money.format(ratePaise)}/${unit(rateUnit, t)}"
        return when (t) {
            Tongue.HI -> if (available) "$buyer जी, $q$item मिल जाएगा। भाव $r। पक्का करें?" else "$buyer जी, $q$item अभी पूरा नहीं है। भाव $r। आने पर बताऊँगा।"
            Tongue.MR -> if (available) "$buyer, $q$item मिळेल. भाव $r. नक्की करू का?" else "$buyer, $q$item सध्या पूर्ण नाही. भाव $r. आल्यावर सांगतो."
            Tongue.GU -> if (available) "$buyer, $q$item મળી જશે. ભાવ $r. નક્કી કરીએ?" else "$buyer, $q$item અત્યારે પૂરું નથી. ભાવ $r. આવશે એટલે જણાવીશ."
            Tongue.EN -> if (available) "Hello $buyer. $q$item is available at $r. Shall I confirm?" else "Hello $buyer. $q$item is not fully in stock. The rate is $r. I will tell you when it arrives."
        }
    }
    fun reminder(t: Tongue, step: ReminderStep, buyer: String, duePaise: Long): String {
        val a = Money.format(duePaise); val firm = step >= ReminderStep.FIRM
        return when (t) {
            Tongue.HI -> if (firm) "$buyer जी, $a काफी दिनों से बाकी है। कृपया आज भुगतान करें।" else "$buyer जी, $a बाकी है। सुविधा से भुगतान कर दीजिए। धन्यवाद।"
            Tongue.MR -> if (firm) "$buyer, $a बरेच दिवस बाकी आहे. कृपया आज पैसे द्या." else "$buyer, $a बाकी आहे. कृपया सवडीने पैसे द्या. धन्यवाद."
            Tongue.GU -> if (firm) "$buyer, $a ઘણા દિવસથી બાકી છે. કૃપા કરીને આજે ચૂકવી દો." else "$buyer, $a બાકી છે. અનુકૂળતાએ ચૂકવી દેશો. આભાર."
            Tongue.EN -> if (firm) "Hello $buyer. $a has been pending for many days. Please pay today." else "Hello $buyer. $a is pending. Please pay when convenient. Thank you."
        }
    }
    /** From a broker to the buyer: the seller, not the broker, is waiting for this money. */
    fun payTheSeller(t: Tongue, buyer: String, seller: String, amountPaise: Long, slip: String): String { val a = Money.format(amountPaise)
        return when (t) {
            Tongue.HI -> "$buyer जी, सौदा $slip का $a $seller को देना बाकी है। कृपया भुगतान कर दीजिए। धन्यवाद।"
            Tongue.MR -> "$buyer, सौदा $slip चे $a $seller यांना देणे बाकी आहे. कृपया पैसे द्या. धन्यवाद."
            Tongue.GU -> "$buyer, સોદા $slip ના $a $seller ને ચૂકવવાના બાકી છે. કૃપા કરીને ચૂકવી દેશો. આભાર."
            Tongue.EN -> "Hello $buyer. $a for deal $slip is still to be paid to $seller. Please pay it. Thank you."
        }
    }
    /** Spoken back to the owner after a deal is read. It only repeats what is on the slip. */
    fun readBack(t: Tongue, party: String, qty: String, unit: MandiUnit, item: String, totalPaise: Long, overPaise: Long?): String {
        val a = Money.format(totalPaise); val o = overPaise?.let(Money::format); val q = "$qty ${unit(unit, t)} $item"
        return when (t) {
            Tongue.HI -> "$party, $q, कुल $a।" + (o?.let { " लिमिट से $it ज़्यादा है।" } ?: "")
            Tongue.MR -> "$party, $q, एकूण $a." + (o?.let { " मर्यादेपेक्षा $it जास्त आहे." } ?: "")
            Tongue.GU -> "$party, $q, કુલ $a." + (o?.let { " લિમિટ કરતાં $it વધારે છે." } ?: "")
            Tongue.EN -> "$party, $q, total $a." + (o?.let { " This is $it over the limit." } ?: "")
        }
    }
    fun accountAlert(t: Tongue, supplier: String): String = when (t) {
        Tongue.HI -> "रुकिए। $supplier का खाता नंबर बदला हुआ है। सेव किए हुए नंबर पर फोन करके पूछिए।"
        Tongue.MR -> "थांबा. $supplier चा खाते क्रमांक बदललेला आहे. सेव्ह केलेल्या नंबरवर फोन करून विचारा."
        Tongue.GU -> "ઊભા રહો. $supplier નો ખાતા નંબર બદલાયેલો છે. સેવ કરેલા નંબર પર ફોન કરીને પૂછો."
        Tongue.EN -> "Stop. The account number for $supplier is different. Call the number you saved and ask."
    }
    fun rates(t: Tongue, business: String, lines: List<String>): String = when (t) {
        Tongue.HI -> "आज का भाव, $business"; Tongue.MR -> "आजचा भाव, $business"; Tongue.GU -> "આજનો ભાવ, $business"; Tongue.EN -> "Today's rates, $business"
    } + "\n" + lines.joinToString("\n")
}
