package com.axiom.gaddi.rules

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Ordered by severity: the strictest finding wins. PAY means "ready for the owner", never "paid". */
enum class Decision { PAY, WARN, HOLD, BLOCK }

enum class Rule { CREDIT_LIMIT, OVERDUE, SUPPLIER_UNCONFIRMED, MISSING_FIELD, DUPLICATE_BILL_NO, DUPLICATE_AMOUNT, ACCOUNT_CHANGED, NO_SAVED_ACCOUNT, NO_DEAL_SLIP, DEAL_MISMATCH, /** Only the money differs: tax, freight or rounding. */ AMOUNT_DIFFERS, WEEKLY_BUDGET, LOW_CASH, LOW_MARGIN }

/** One failed check, in plain words, with the record it was compared against. */
data class Finding(val rule: Rule, val decision: Decision, val reason: String, val relatedId: String? = null)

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
)

data class TradeLine(val qtyMilli: Long, val unit: MandiUnit, val ratePaise: Long, val rateUnit: MandiUnit, val bagGrams: Long? = null) {
    val grams get() = Trade.lineTotal(qtyMilli, unit, ratePaise, rateUnit, bagGrams).weightGrams
    val perQuintal get() = Trade.perQuintal(ratePaise, rateUnit, bagGrams)
    fun sameQty(o: TradeLine) = if (unit == o.unit) qtyMilli == o.qtyMilli else grams != null && grams == o.grams
    fun sameRate(o: TradeLine) = if (rateUnit == o.rateUnit) ratePaise == o.ratePaise else perQuintal != null && perQuintal == o.perQuintal
    val qtyText get() = "${Quantity.format(qtyMilli)} ${unit.label}"
    val rateText get() = "${Money.format(ratePaise)}/${rateUnit.label}"
}

data class EarlierBill(val id: String, val supplierId: String, val billNo: String, val amountPaise: Long, val date: LocalDate)

data class SlipFacts(val slipNo: String, val amountPaise: Long, val returnsPaise: Long = 0, val line: TradeLine? = null,
    /** An earlier bill already claims this deal, so paying again would pay twice for the same goods. */
    val billedBy: String? = null)

/** Everything the account check needs. [openClaim] is an unresolved "our account changed" message. */
data class AccountFacts(val savedAccount: String?, val openClaim: String? = null)

/** An owner's decision about one finding: a genuine new bill, their own limit this week, or one exact difference in money. Nothing else. */
data class OwnerException(val rule: Rule, val relatedId: String, val reason: String)

object BillRule {
    private val day = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH)
    const val DUPLICATE_WINDOW_DAYS = 7L
    val OVERRIDABLE = setOf(Rule.DUPLICATE_BILL_NO, Rule.DUPLICATE_AMOUNT)
    /** Limits the owner set on their own spending. The plan sends these to the owner, so the owner may allow one with a reason. */
    val OWN_LIMITS = setOf(Rule.WEEKLY_BUDGET, Rule.LOW_CASH)
    val ALLOWABLE = OVERRIDABLE + OWN_LIMITS + Rule.AMOUNT_DIFFERS

    fun normaliseBillNo(s: String) = s.asciiDigits().uppercase().filter(Char::isLetterOrDigit)
    fun normaliseAccount(s: String) = s.asciiDigits().uppercase().filter(Char::isLetterOrDigit)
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

        // 1. Paid or recorded before? Only ever compared within one confirmed supplier.
        if (supplier != null) {
            val others = earlier.filter { it.id != bill.id && it.supplierId == supplier }
            val no = bill.billNo?.let(::normaliseBillNo).orEmpty()
            val sameNo = others.filter { no.isNotEmpty() && normaliseBillNo(it.billNo) == no }
            val sameAmount = (others - sameNo.toSet()).filter { it.amountPaise == bill.amountPaise && abs(ChronoUnit.DAYS.between(it.date, bill.date)) <= DUPLICATE_WINDOW_DAYS }
            sameNo.forEach { found += Finding(Rule.DUPLICATE_BILL_NO, Decision.BLOCK, "Bill ${it.billNo} from this supplier is already recorded (${Money.format(it.amountPaise)}, ${it.date.format(day)}).", it.id) }
            sameAmount.forEach { found += Finding(Rule.DUPLICATE_AMOUNT, Decision.BLOCK, "This supplier already has a bill for the same ${Money.format(it.amountPaise)} within 7 days: ${it.billNo}, ${it.date.format(day)}.", it.id) }
            if (sameNo.isEmpty() && sameAmount.isEmpty()) passed += "Not recorded before for this supplier"
        }

        // 2. Same bank account as the saved one?
        val saved = account.savedAccount?.let(::normaliseAccount)
        val onBill = bill.accountNo?.let(::normaliseAccount)?.takeIf { it.isNotEmpty() }
        val claim = account.openClaim?.let(::normaliseAccount)
        when {
            supplier == null -> Unit
            saved.isNullOrEmpty() -> found += Finding(Rule.NO_SAVED_ACCOUNT, Decision.HOLD, "No bank account is saved for this supplier. Call the saved number to confirm it first.")
            onBill != null && onBill != saved -> found += Finding(Rule.ACCOUNT_CHANGED, Decision.HOLD, "Bill says ${mask(onBill)}. Saved account is ${mask(saved)}. Call the saved number.")
            claim != null && claim != saved -> found += Finding(Rule.ACCOUNT_CHANGED, Decision.HOLD, "A message asks to pay ${mask(claim)}. Saved account is ${mask(saved)}. Call the saved number.")
            else -> passed += "Paying the saved account ${mask(saved)}"
        }

        // 3. Does it match the deal, less returns?
        if (slip == null) found += Finding(Rule.NO_DEAL_SLIP, Decision.HOLD, "No deal slip is linked, so the amount cannot be checked.")
        else if (slip.billedBy != null) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, "Deal ${slip.slipNo} is already covered by bill ${slip.billedBy}. Link the purchase this bill is really for.", slip.slipNo)
        else if (bill.amountPaise != null) {
            val expected = slip.amountPaise - slip.returnsPaise
            val gap = bill.amountPaise - expected
            val less = if (slip.returnsPaise > 0) " after ${Money.format(slip.returnsPaise)} returns" else ""
            // The two figures are part of the id, so accepting one difference never covers another.
            if (gap != 0L) found += Finding(Rule.AMOUNT_DIFFERS, Decision.HOLD, "Deal ${slip.slipNo} says ${Money.format(expected)}$less. Bill says ${Money.format(bill.amountPaise)}: ${Money.format(abs(gap))} ${if (gap > 0) "more" else "less"}.", "${slip.slipNo}:${bill.amountPaise}:$expected")
            // Returns change the quantity, so then only the money can be compared.
            if (bill.line != null && slip.line != null && slip.returnsPaise == 0L) {
                if (!bill.line.sameQty(slip.line)) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, "Deal ${slip.slipNo} says ${slip.line.qtyText}. Bill says ${bill.line.qtyText}.", slip.slipNo)
                if (!bill.line.sameRate(slip.line)) found += Finding(Rule.DEAL_MISMATCH, Decision.HOLD, "Deal ${slip.slipNo} says ${slip.line.rateText}. Bill says ${bill.line.rateText}.", slip.slipNo)
            }
            if (found.none { it.rule == Rule.DEAL_MISMATCH || it.rule == Rule.AMOUNT_DIFFERS }) passed += "Matches deal ${slip.slipNo}$less"
        }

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
