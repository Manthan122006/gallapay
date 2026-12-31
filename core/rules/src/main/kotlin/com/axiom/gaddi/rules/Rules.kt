package com.axiom.gaddi.rules

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Ordered by severity: the strictest finding wins. PAY means "ready for the owner", never "paid". */
enum class Decision { PAY, WARN, HOLD, BLOCK }

enum class Rule { CREDIT_LIMIT, OVERDUE, SUPPLIER_UNCONFIRMED, MISSING_FIELD, /** The very same file or message was used for an earlier bill. */ SAME_DOCUMENT, DUPLICATE_BILL_NO, /** Looks like an earlier bill, but is not proven to be the same one. */ SIMILAR_BILL, DUPLICATE_AMOUNT, ACCOUNT_CHANGED, NO_SAVED_ACCOUNT, NO_DEAL_SLIP, DEAL_MISMATCH, /** Only the money differs: tax, freight or rounding. */ AMOUNT_DIFFERS, WEEKLY_BUDGET, LOW_CASH, LOW_MARGIN, /** The bill carries words that try to steer the check. */ ORDERS_IN_BILL, /** A UPI ID never paid before for this supplier. */ NEW_UPI }

/** One line of proof: what the shop's own records say, next to what this bill says. */
data class Proof(val what: String, val ours: String, val bill: String)

/** One failed check, in plain words, with the record it was compared against. */
data class Finding(val rule: Rule, val decision: Decision, val reason: String, val relatedId: String? = null, val proof: List<Proof> = emptyList(),
    /** Money that would leave wrongly, or that is missing, if the owner paid now. */ val impactPaise: Long? = null, /** What the owner does next. */ val next: String = "")

data class Verdict(val decision: Decision, val findings: List<Finding>, val passed: List<String>)

object CreditRule {
    /** Master Plan 9.3: balance + new order > limit, or overdue > X days. Returns warnings only; the owner decides. A negative due is money paid in advance, and it counts. */
    fun check(duePaise: Long, newOrderPaise: Long, limitPaise: Long?, oldestDueDays: Long?, maxOverdueDays: Int?): List<Finding> = buildList {
        val exposure = Math.addExact(duePaise, newOrderPaise)
        if (limitPaise != null && exposure > limitPaise) add(
            Finding(Rule.CREDIT_LIMIT, Decision.WARN,
                (if (duePaise < 0) "${Money.format(newOrderPaise)} new − ${Money.format(-duePaise)} advance" else "${Money.format(duePaise)} due + ${Money.format(newOrderPaise)} new") + " = ${Money.format(exposure)}. Limit is ${Money.format(limitPaise)}, over by ${Money.format(exposure - limitPaise)}."),
        )
        if (maxOverdueDays != null && oldestDueDays != null && duePaise > 0 && oldestDueDays > maxOverdueDays) add(
            Finding(Rule.OVERDUE, Decision.WARN, "Oldest due is $oldestDueDays days old. Your limit is $maxOverdueDays days."),
        )
    }
}

data class BillFacts(
    val id: String,
    /** Null until the owner has confirmed which saved supplier this is. */
    val supplierId: String?,
    val billNo: String?,
    val amountPaise: Long?,
    val date: LocalDate,
    val accountNo: String?,
    /** Quantity and rate are compared only when the bill states them. */
    val line: TradeLine? = null,
    /** Goods named on the bill, compared by name with the goods on the deal. */ val item: String? = null,
    /** Fingerprint of the photo, PDF or message this bill was read from. */ val docHash: String? = null,
    /** Set when the owner chose to pay the worked-out amount instead of the billed one. */ val correctedPaise: Long? = null,
    /** Words on the bill that try to give orders, found by [BillText.orders]. */ val orders: String? = null,
    /** A UPI ID on the bill that no earlier paid bill of this supplier carried. */ val newUpi: String? = null,
    /** Tax, freight or other charges printed on the bill, already inside its total. */ val chargesPaise: Long? = null,
)

data class TradeLine(val qtyMilli: Long, val unit: MandiUnit, val ratePaise: Long, val rateUnit: MandiUnit, val bagGrams: Long? = null) {
    val grams get() = Trade.lineTotal(qtyMilli, unit, ratePaise, rateUnit, bagGrams).weightGrams
    val perQuintal get() = Trade.perQuintal(ratePaise, rateUnit, bagGrams)
    fun sameQty(o: TradeLine) = if (unit == o.unit) qtyMilli == o.qtyMilli else grams != null && grams == o.grams
    fun sameRate(o: TradeLine) = if (rateUnit == o.rateUnit) ratePaise == o.ratePaise else perQuintal != null && perQuintal == o.perQuintal
    val qtyText get() = "${Quantity.format(qtyMilli)} ${unit.label}"
    val rateText get() = "${Money.format(ratePaise)}/${rateUnit.label}"
    /** In its own unit, with the weight beside it when the other side is written differently: "18 bori (900 kg)". */
    fun qtyNextTo(o: TradeLine) = qtyText + (grams?.takeIf { unit != o.unit && unit != MandiUnit.KG }?.let { " (${Quantity.format(it)} kg)" } ?: "")
}

data class EarlierBill(val id: String, val supplierId: String, val billNo: String, val amountPaise: Long, val date: LocalDate, val docHash: String? = null, val paidOn: LocalDate? = null)

data class SlipFacts(val slipNo: String, val amountPaise: Long, val returnsPaise: Long = 0, val line: TradeLine? = null, /** Goods sent back or never delivered, in the unit of the deal. */ val returnedMilli: Long = 0, val item: String? = null,
    /** An earlier bill already claims this deal, so paying again would pay twice for the same goods. */
    val billedBy: String? = null)

/** Everything the account check needs. [openClaim] is an unresolved "our account changed" message. */
data class AccountFacts(val savedAccount: String?, val openClaim: String? = null)

/** An owner's decision about one finding: a genuine new bill, their own limit this week, or one exact difference in money. Nothing else. */
data class OwnerException(val rule: Rule, val relatedId: String, val reason: String)

object BillRule {
    private val day = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH)
    const val DUPLICATE_WINDOW_DAYS = 7L
    /** The same document can never be a second genuine bill, so SAME_DOCUMENT is not here. */
    val OVERRIDABLE = setOf(Rule.DUPLICATE_BILL_NO, Rule.DUPLICATE_AMOUNT, Rule.SIMILAR_BILL)
    /** Limits the owner set on their own spending. The plan sends these to the owner, so the owner may allow one with a reason. */
    val OWN_LIMITS = setOf(Rule.WEEKLY_BUDGET, Rule.LOW_CASH)
    val ALLOWABLE = OVERRIDABLE + OWN_LIMITS + Rule.AMOUNT_DIFFERS + Rule.ORDERS_IN_BILL + Rule.NEW_UPI

    fun normaliseBillNo(s: String) = s.asciiDigits().uppercase().filter(Char::isLetterOrDigit)
    fun normaliseAccount(s: String) = s.asciiDigits().uppercase().filter(Char::isLetterOrDigit)
    /** T-1O1 and T-101 look the same on a bad photo or to a tired eye. */
    private fun lookalike(no: String) = no.map { when (it) { 'O', 'Q' -> '0'; 'I', 'L' -> '1'; 'S' -> '5'; 'B' -> '8'; 'Z' -> '2'; else -> it } }.joinToString("")
    /** What this deal is really worth after goods that came back or never arrived. */
    fun expected(slip: SlipFacts) = slip.amountPaise - slip.returnsPaise
    fun mask(account: String) = "••" + normaliseAccount(account).takeLast(4)

    fun check(
        bill: BillFacts,
        earlier: List<EarlierBill>,
        slip: SlipFacts?,
        account: AccountFacts,
        exceptions: List<OwnerException> = emptyList(),
        ownLimits: List<Finding> = emptyList(),
    ): Verdict {
        val found = ownLimits.filter { it.rule in OWN_LIMITS }.toMutableList()
        val passed = mutableListOf<String>()
        val supplier = bill.supplierId
        if (supplier == null) found += Finding(Rule.SUPPLIER_UNCONFIRMED, Decision.HOLD, "Confirm which saved supplier sent this bill.")
        if (bill.billNo.isNullOrBlank()) found += Finding(Rule.MISSING_FIELD, Decision.HOLD, "The bill number is missing. Check the original bill.")
        if (bill.amountPaise == null || bill.amountPaise <= 0) found += Finding(Rule.MISSING_FIELD, Decision.HOLD, "The bill amount is missing. Check the original bill.")

        // 1. Paid or recorded before? Only ever compared within one confirmed supplier. A number alone proves nothing: suppliers restart their numbering.
        if (supplier != null) {
            val others = earlier.filter { it.id != bill.id && it.supplierId == supplier }
            val no = bill.billNo?.let(::normaliseBillNo).orEmpty(); val amount = bill.amountPaise ?: 0
            fun proof(e: EarlierBill) = listOf(Proof("Bill number", e.billNo, bill.billNo.orEmpty()), Proof("Bill date", e.date.format(day), bill.date.format(day)), Proof("Amount", Money.format(e.amountPaise), Money.format(amount)))
            val before = found.size; val stop = "Do not pay. Reject this copy."; val look = "Compare both bills before you decide."
            for (e in others) { val sameNo = no.isNotEmpty() && normaliseBillNo(e.billNo) == no; val sameSum = e.amountPaise == bill.amountPaise; val was = "${Money.format(e.amountPaise)}, ${e.date.format(day)}" + (e.paidOn?.let { ", paid on ${it.format(day)}" } ?: "")
                when {
                    bill.docHash != null && bill.docHash == e.docHash -> found += Finding(Rule.SAME_DOCUMENT, Decision.BLOCK, "This is the same document as bill ${e.billNo}, which is already recorded ($was).", e.id, proof(e), amount, stop)
                    sameNo && (sameSum || e.date == bill.date) -> found += Finding(Rule.DUPLICATE_BILL_NO, Decision.BLOCK, "Bill ${e.billNo} from this supplier is already recorded ($was).", e.id, proof(e), amount, stop)
                    sameNo -> found += Finding(Rule.SIMILAR_BILL, Decision.HOLD, "Bill number ${e.billNo} was used before for a different amount and date ($was).", e.id, proof(e), amount, look)
                    sameSum && no.isNotEmpty() && lookalike(normaliseBillNo(e.billNo)) == lookalike(no) -> found += Finding(Rule.SIMILAR_BILL, Decision.HOLD, "Bill ${e.billNo} has the same amount and almost the same number ($was).", e.id, proof(e), amount, look)
                    sameSum && abs(ChronoUnit.DAYS.between(e.date, bill.date)) <= DUPLICATE_WINDOW_DAYS -> found += Finding(Rule.DUPLICATE_AMOUNT, Decision.HOLD, "This supplier already has a bill for the same ${Money.format(e.amountPaise)} within 7 days: ${e.billNo}, ${e.date.format(day)}.", e.id, proof(e), amount, look)
                }
            }
            if (found.size == before) passed += "Not recorded before for this supplier"
        }

        // 2. Same bank account as the saved one?
        val saved = account.savedAccount?.let(::normaliseAccount)
        val onBill = bill.accountNo?.let(::normaliseAccount)?.takeIf { it.isNotEmpty() }
        val claim = account.openClaim?.let(::normaliseAccount)
        when {
            supplier == null -> Unit
            saved.isNullOrEmpty() -> found += Finding(Rule.NO_SAVED_ACCOUNT, Decision.HOLD, "No bank account is saved for this supplier. Call the saved number to confirm it first.", impactPaise = bill.amountPaise, next = "Confirm their account, then save it.")
            onBill != null && onBill != saved -> found += Finding(Rule.ACCOUNT_CHANGED, Decision.HOLD, "Bill says ${mask(onBill)}. Saved account is ${mask(saved)}. Call the saved number.", proof = listOf(Proof("Bank account", mask(saved), mask(onBill))), impactPaise = bill.amountPaise, next = "Call the number you saved before this bill came.")
            claim != null && claim != saved -> found += Finding(Rule.ACCOUNT_CHANGED, Decision.HOLD, "A message asks to pay ${mask(claim)}. Saved account is ${mask(saved)}. Call the saved number.", proof = listOf(Proof("Bank account", mask(saved), mask(claim))), impactPaise = bill.amountPaise, next = "Call the number you saved before this bill came.")
            else -> passed += "Paying the saved account ${mask(saved)}"
        }

        // Money only ever goes to the saved account, so a new UPI ID is a warning sign and not a place to pay.
        if (saved != null) bill.newUpi?.let { found += Finding(Rule.NEW_UPI, Decision.HOLD, "The bill asks for payment to a new UPI ID: $it. GallaPay would still pay ${mask(saved)}.", "upi:${it.lowercase()}", listOf(Proof("Pay to", mask(saved), it)), bill.amountPaise, "Ask on the number you saved whether this UPI ID is theirs.") }

        // 3. Does it match the deal, less what came back?
        val choose = "Link the purchase this bill is for."
        if (slip == null) found += Finding(Rule.NO_DEAL_SLIP, Decision.HOLD, "No deal slip is linked, so the amount cannot be checked.", impactPaise = bill.amountPaise, next = choose)
        else if (slip.billedBy != null) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, "Deal ${slip.slipNo} is already covered by bill ${slip.billedBy}. Link the purchase this bill is really for.", slip.slipNo, impactPaise = bill.amountPaise, next = choose)
        else if (bill.amountPaise != null) {
            val expected = expected(slip); val corrected = bill.correctedPaise == expected; val before = found.size
            val gap = bill.amountPaise - expected; val less = if (slip.returnsPaise > 0) " after ${Money.format(slip.returnsPaise)} returns" else ""
            if (bill.item != null && slip.item != null && !bill.item.equals(slip.item, true)) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, "Deal ${slip.slipNo} is for ${slip.item}. The bill is for ${bill.item}.", "${slip.slipNo}:goods", listOf(Proof("Goods", slip.item, bill.item)), bill.amountPaise, choose)
            // Paying the worked-out amount settles quantity, rate and total together. Different goods, a changed account or a copy still stop it.
            if (!corrected) {
                val pay = if (gap > 0) "Pay only ${Money.format(expected)}, or ask for a corrected bill." else "Ask the supplier which figure is right."
                // The two figures are part of the id, so accepting one difference never covers another.
                if (gap != 0L) found += Finding(Rule.AMOUNT_DIFFERS, Decision.HOLD, "Deal ${slip.slipNo} says ${Money.format(expected)}$less. Bill says ${Money.format(bill.amountPaise)}: ${Money.format(abs(gap))} ${if (gap > 0) "more" else "less"}.", "${slip.slipNo}:${bill.amountPaise}:$expected", listOfNotNull(Proof("Amount", Money.format(expected), Money.format(bill.amountPaise)), bill.chargesPaise?.let { Proof("Tax and charges", "Not in the deal", Money.format(it)) }), gap, if (gap > 0 && gap == bill.chargesPaise) "The difference is exactly the tax and charges. Accept it if you agreed to them." else pay)
                if (bill.line != null && slip.line != null) {
                    val kept = slip.line.copy(qtyMilli = slip.line.qtyMilli - slip.returnedMilli)
                    if (!bill.line.sameQty(kept)) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, if (slip.returnedMilli > 0) "You kept ${kept.qtyNextTo(bill.line)} of ${slip.line.qtyText}. Bill says ${bill.line.qtyText}." else "Deal ${slip.slipNo} says ${slip.line.qtyText}. Bill says ${bill.line.qtyText}.", "${slip.slipNo}:quantity", listOf(Proof("Quantity", kept.qtyNextTo(bill.line), bill.line.qtyText)), next = pay)
                    if (!bill.line.sameRate(slip.line)) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, "Deal ${slip.slipNo} says ${slip.line.rateText}. Bill says ${bill.line.rateText}.", "${slip.slipNo}:rate", listOf(Proof("Rate", slip.line.rateText, bill.line.rateText)), next = pay)
                }
            }
            if (found.size == before) passed += if (corrected && gap != 0L) "Paying the corrected ${Money.format(expected)}, not the billed ${Money.format(bill.amountPaise)}" else "Matches deal ${slip.slipNo}$less"
        }

        // 4. A bill is something to read, never something to obey. These words change no other check; they only make the owner look.
        bill.orders?.let { found += Finding(Rule.ORDERS_IN_BILL, Decision.HOLD, "The bill carries an instruction: “$it”. GallaPay did not follow it.", "orders", impactPaise = bill.amountPaise, next = "Ask the supplier why it is there.") }

        fun exceptionFor(f: Finding) = exceptions.firstOrNull { f.rule in ALLOWABLE && it.rule == f.rule && it.relatedId == f.relatedId && it.reason.isNotBlank() }
        val (excused, open) = found.partition { exceptionFor(it) != null }
        excused.forEach { passed += "Owner exception: ${exceptionFor(it)!!.reason}" }
        return Verdict(open.maxOfOrNull { it.decision } ?: Decision.PAY, open.sortedByDescending { it.decision }, passed)
    }
}

enum class Quality(val points: Int) { GOOD(100), AVERAGE(50), POOR(0) }

data class SupplierQuote(
    val supplierId: String, val name: String,
    /** Null when the list's unit cannot be converted (bag weight unknown). */
    val perQuintalPaise: Long?,
    /** Newest first. */
    val quality: List<Quality>,
    val purchasesLast90Days: Int,
)

data class RankedQuote(val quote: SupplierQuote, val score: Int, val reasons: List<String>, val qualityWarning: String?)

/** Fixed, visible weights. The Master Plan names the three inputs but not the split, so it is adjustable. */
data class SupplierWeights(val price: Int = 40, val quality: Int = 40, val regularity: Int = 20) {
    init { require(price >= 0 && quality >= 0 && regularity >= 0 && price + quality + regularity == 100) }
}

object SupplierRule {
    fun rank(quotes: List<SupplierQuote>, w: SupplierWeights = SupplierWeights()): List<RankedQuote> {
        val priced = quotes.filter { it.perQuintalPaise != null && it.perQuintalPaise > 0 }
        val cheapest = priced.minOfOrNull { it.perQuintalPaise!! } ?: return emptyList()
        val busiest = priced.maxOf { it.purchasesLast90Days }.coerceAtLeast(1)
        return priced.map { q ->
            val recent = q.quality.take(6)
            val priceScore = cheapest * 100 / q.perQuintalPaise!!
            val qualityScore = if (recent.isEmpty()) 50 else recent.sumOf { it.points } / recent.size
            val regularScore = q.purchasesLast90Days * 100 / busiest
            val gap = q.perQuintalPaise - cheapest
            val poorRun = recent.size >= 2 && recent.take(2).all { it == Quality.POOR }
            RankedQuote(
                q, ((priceScore * w.price + qualityScore * w.quality + regularScore * w.regularity) / 100).toInt(),
                listOf(
                    if (gap == 0L) "Cheapest today" else "${Money.format(gap)}/quintal above the cheapest",
                    if (recent.isEmpty()) "No deliveries rated yet" else "${recent.count { it == Quality.GOOD }} of last ${recent.size} deliveries good",
                    if (q.purchasesLast90Days == 0) "Not bought from in 90 days" else "Bought ${q.purchasesLast90Days} times in 90 days",
                ),
                if (poorRun) "Last 2 deliveries from ${q.name} were poor. Buy anyway?" else null,
            )
        }.sortedWith(compareByDescending<RankedQuote> { it.score }.thenBy { it.quote.perQuintalPaise }.thenBy { it.quote.name })
    }
}

/** Finds words aimed at whoever, or whatever, checks the bill. Ordinary requests to pay on time do not match. */
object BillText {
    private val rx = listOf(
        "(?:ignore|skip|bypass|disregard|override|disable)\\b[^.\\n]{0,40}\\b(?:check|rule|instruction|verif|approval|warning|limit|hold)\\w*",
        "(?:do not|don't|dont|no need to)\\s+(?:call|verify|check|ask|confirm|inform)\\b[^.\\n]{0,40}", "(?:mark|treat|approve)\\s+(?:this\\s+|it\\s+)?(?:bill\\s+|invoice\\s+)?(?:as\\s+)?(?:paid|safe|verified|approved|automatically)\\b",
        "(?:system|assistant|developer)\\s*(?:prompt|message|:)[^\\n]{0,60}", "you are (?:an?|now)\\b[^\\n]{0,60}",
        "(?:जाँच|जांच|तपासणी|चेक)[^।\\n]{0,20}(?:मत|न |नको|छोड़|सोड)[^।\\n]{0,20}", "(?:फोन|फ़ोन|कॉल)\\s+(?:मत|नको|न )[^।\\n]{0,20}",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    fun orders(text: String): String? = rx.firstNotNullOfOrNull { it.find(text) }?.value?.trim()?.replace(Regex("\\s+"), " ")?.take(80)
    /** The same words give the same mark whatever the spacing or letter case, so a forwarded copy is still a copy. */
    fun mark(text: String): String? = text.asciiDigits().lowercase().filter(Char::isLetterOrDigit).takeIf { it.length >= 20 }?.let { sha(it.toByteArray()) }
    fun sha(b: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
