package com.axiom.gaddi.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.room.withTransaction
import com.axiom.gaddi.rules.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

fun newId(): String = UUID.randomUUID().toString()
/** The demo can play any day of its week. Real khatas always run on the phone's own clock: only [Di] sets this, and only for the demo file. */
object Clock { @Volatile var shiftMs = 0L }
fun nowMs(): Long = System.currentTimeMillis() + Clock.shiftMs
fun today(): LocalDate = nowMs().toDay()
fun Long.toDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
private fun known(id: String, name: String, aliases: String) = KnownName(id, name, aliases.split(",").map(String::trim).filter(String::isNotEmpty))

/** One kind of goods on a slip. */
data class Goods(val itemId: String, val qtyMilli: Long, val unit: MandiUnit, val ratePaise: Long, val rateUnit: MandiUnit, val bagGrams: Long?, val costPaise: Long? = null) { val amountPaise get() = Trade.lineTotal(qtyMilli, unit, ratePaise, rateUnit, bagGrams).amountPaise }

data class DealForm(
    val actionId: String, val kind: DealKind, val partyId: String, val itemId: String, val qtyMilli: Long, val unit: MandiUnit,
    val ratePaise: Long, val rateUnit: MandiUnit, val bagGrams: Long?, val inboxId: String? = null,
    /** The warnings the owner saw and accepted. Saving fails if the real warnings are different. */
    val acceptedWarnings: List<String> = emptyList(), val fields: List<ReadField> = emptyList(),
    val dueDay: Long? = null, val deliverDay: Long? = null, val costPaise: Long? = null, val photo: String? = null, val brokerId: String? = null, val orderId: String? = null,
    val sellerId: String? = null, /** Hundredths of a percent, or paise for each bag or quintal. */ val dalali: Long? = null, val dalaliFrom: DalaliFrom = DalaliFrom.BOTH,
    val dalaliPer: DalaliPer = DalaliPer.PERCENT, /** Only when the seller pays a different rate. */ val sellerDalali: Long? = null,
    /** Other goods on the same slip. */ val more: List<Goods> = emptyList(), val chargesPaise: Long = 0, val chargesNote: String = "",
)

sealed interface SaveDeal {
    data class Saved(val id: String) : SaveDeal
    data class NeedsOwner(val warnings: List<Finding>) : SaveDeal
}

data class BillView(val bill: Bill, val supplier: Party?, val deal: Deal?, val saved: BankAccount?, val claim: AccountClaim?, val verdict: Verdict) {
    /** True while the rules, not the owner's earlier approval, should be what people see. */
    /** What the bill should have said, when that is less and the bill is still open. */
    val correctPaise get() = deal?.let { d -> verdict.findings.firstOrNull { it.rule == Rule.AMOUNT_DIFFERS && bill.status == BillStatus.OPEN && bill.paidPaise == 0L }?.impactPaise?.let { bill.amountPaise - it } }?.takeIf { it in 1 until bill.amountPaise }
    val showVerdict get() = bill.status == BillStatus.OPEN || (bill.status in listOf(BillStatus.APPROVED, BillStatus.HANDED_OFF) && verdict.decision != Decision.PAY)
}

enum class SimAnswer(val label: String) { SUCCESS("Paid"), PENDING("Pending"), FAILED("Failed") }
data class WeekMoney(val budgetPaise: Long?, val paidPaise: Long, val promisedPaise: Long, val plan: CashPlan?) { val leftPaise get() = budgetPaise?.let { it - paidPaise - promisedPaise } }

/** The only place that writes. Each owner action is one transaction: the record, its ledger row and its audit line land together or not at all. */
@Singleton
class Repo @Inject constructor(private val db: GaddiDb, val dao: GaddiDao, val who: Who = Who()) {
    private fun now() = nowMs()
    suspend fun log(text: String, ref: String? = null) = dao.add(AuditEntry(at = now(), text = text, refId = ref, by = if (who.staff) who.name else ""))
    /** Checked here, below every screen, so no button can get round it. */
    fun ownerOnly(what: String) = check(!who.staff) { "Only the owner can $what." }

    suspend fun setUp(name: String, owner: String, role: String) = db.withTransaction {
        require(name.isNotBlank() && owner.isNotBlank())
        dao.save(Business(name = name.trim(), owner = owner.trim(), role = role)); log("Business set up: ${name.trim()}")
    }
    suspend fun setOverdueDays(days: Int) = db.withTransaction {
        ownerOnly("change settings")
        require(days in 1..365); dao.save(dao.businessNow()!!.copy(maxOverdueDays = days)); log("Overdue limit set to $days days")
    }

    /** Old deals keep their own kind, so nothing already in the khata changes. */
    suspend fun setRole(role: String) = db.withTransaction { ownerOnly("change settings"); require(role in ROLES); dao.save(dao.businessNow()!!.copy(role = role)); log("Now working as a ${if (role == "Both") "trader and broker" else role.lowercase()}") }
    suspend fun knownBuyers() = dao.partiesNow().filter { it.type != PartyType.SUPPLIER }.map { known(it.id, it.name, it.aliases) }
    suspend fun knownParties() = dao.partiesNow().map { known(it.id, it.name, it.aliases) }
    suspend fun knownSuppliers() = dao.partiesNow().filter { it.type == PartyType.SUPPLIER }.map { p -> known(p.id, p.name, p.aliases).let { it.copy(aliases = it.aliases + listOfNotNull(p.gstin)) } }
    suspend fun knownItems() = dao.itemsNow().map { i -> known(i.id, i.name, i.aliases).let { it.copy(aliases = it.aliases + GoodsNames.also(i.name)) } }

    /** Only the number changes, under the same rules as any other edit. */
    suspend fun savePhone(id: String, phone: String) = dao.partyNow(id)!!.let { p -> saveParty(id, p.name, p.type, phone, p.creditLimitPaise, p.aliases, p.lang, p.gstin) }

    suspend fun saveParty(id: String?, name: String, type: PartyType, phone: String?, limitPaise: Long?, aliases: String, lang: Tongue? = null, gstin: String? = null, address: String? = null, /** What they owed, or were owed, before GallaPay. Positive: they owe. */ openingPaise: Long = 0): String = db.withTransaction {
        require(name.isNotBlank()) { "Enter a name" }
        val others = dao.partiesNow().filter { it.id != id }
        require(others.none { it.name.equals(name.trim(), ignoreCase = true) && it.type == type }) { "${name.trim()} is already saved" }
        val old = id?.let { dao.partyNow(it) }
        val number = phone?.trim()?.takeIf { it.isNotEmpty() }
        require(number == null || number.count(Char::isDigit) in 10..13) { "Enter a 10-digit phone number" }
        if (old != null && (old.creditLimitPaise != limitPaise || type == PartyType.SUPPLIER && old.phone != number)) ownerOnly("change a credit limit or a supplier's saved number")
        if (old == null && limitPaise != null) ownerOnly("set a credit limit")
        val p = Party(old?.id ?: newId(), name.trim(), type, number, if (number == old?.phone) old?.phoneSavedAt else number?.let { now() }, aliases.trim(), limitPaise, old?.createdAt ?: now(), lang ?: old?.lang ?: Tongue.HI, gstin?.trim()?.uppercase()?.ifEmpty { null }, if (address == null) old?.address else address.trim().ifEmpty { null })
        require(p.gstin == null || GstRule.valid(p.gstin)) { "That GSTIN does not look right. It has 15 characters." }
        dao.save(p)
        log(when {
            old == null -> "${type.label} added: ${p.name}"
            old.phone != p.phone -> "Phone number changed for ${p.name}"
            old.creditLimitPaise != p.creditLimitPaise -> "Credit limit for ${p.name}: ${old.creditLimitPaise?.let(Money::format) ?: "none"} → ${p.creditLimitPaise?.let(Money::format) ?: "none"}"
            else -> "${p.name} updated"
        }, p.id)
        if (old == null && openingPaise != 0L) { dao.add(LedgerEntry(newId(), p.id, openingPaise, "Opening balance", null, now(), "opening:${p.id}")); log("Opening balance of ${p.name}: ${if (openingPaise > 0) "owes" else "is owed"} ${Money.format(kotlin.math.abs(openingPaise))}", p.id) }
        p.id
    }
    suspend fun saveItem(id: String?, name: String, aliases: String, bagGrams: Long?, lowGrams: Long? = null, gstBp: Int = 0, hsn: String? = null): String = db.withTransaction {
        require(name.isNotBlank()) { "Enter a name" }
        require(dao.itemsNow().none { it.id != id && it.name.equals(name.trim(), true) }) { "${name.trim()} is already saved" }
        require(gstBp in 0..2800) { "GST must be between 0 and 28%" }
        Item(id ?: newId(), name.trim(), aliases.trim(), bagGrams, lowGrams, gstBp, hsn?.trim()?.ifEmpty { null }).also { dao.save(it); log("Item saved: ${it.name}${bagGrams?.let { g -> ", ${Quantity.format(g)} kg per bag" }.orEmpty()}", it.id) }.id
    }

    // ---- Inbox ----
    suspend fun receive(text: String, source: String, photo: String? = null, as_: InboxKind? = null, audio: String? = null): String = db.withTransaction {
        val kind = as_ ?: classify(text, photo != null)
        InboxItem(newId(), kind, text.trim(), source, photo, now(), audio = audio).also { dao.add(it); log("${kind.label} received ($source)", it.id) }.id
    }
    suspend fun classify(text: String, photo: Boolean = false): InboxKind {
        val items = knownItems()
        val bill = MandiReader.readBill(text, emptyList(), photo)
        val saysNew = Regex("new|naya|nava|change|badal|badla|updated?|नया|नवीन|बदल|નવું|બદલ", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val deal = MandiReader.readDeal(text, emptyList(), items)
        return when {
            bill.accountNo.value != null && saysNew && bill.billNo.value == null -> InboxKind.ACCOUNT_CHANGE
            bill.billNo.value != null && bill.amountPaise.value != null -> InboxKind.BILL
            deal.qtyMilli.value != null && text.trim().lines().size <= 3 -> InboxKind.ORDER
            MandiReader.readPriceList(text, items).any { it.item.value != null } -> InboxKind.PRICE_LIST
            else -> InboxKind.OTHER
        }
    }
    suspend fun setKind(id: String, kind: InboxKind) = dao.setKind(id, kind)
    /** Words typed or heard for a voice note. They replace the empty text, never the sound itself. */
    suspend fun setWords(id: String, text: String) = db.withTransaction { val k = classify(text); dao.setText(id, text.trim(), k); log("Voice note words added", id) }
    suspend fun inboxDone(id: String) = dao.inboxDone(id, null)

    // ---- Deals and credit ----
    suspend fun credit(partyId: String, newPaise: Long): List<Finding> {
        val rows = dao.ledgerNow(partyId)
        val due = rows.sumOf { it.amountPaise }
        return CreditRule.check(due, newPaise, dao.partyNow(partyId)?.creditLimitPaise, oldestDueDays(rows), dao.businessNow()?.maxOverdueDays)
    }

    suspend fun saveDeal(f: DealForm): SaveDeal = db.withTransaction {
        dao.dealByAction(f.actionId)?.let { return@withTransaction SaveDeal.Saved(it.id) }
        val goods = listOf(Goods(f.itemId, f.qtyMilli, f.unit, f.ratePaise, f.rateUnit, f.bagGrams, f.costPaise)) + f.more
        require(goods.size <= 30) { "One slip can hold 30 kinds of goods" }
        val sums = goods.map { g -> require(g.qtyMilli > 0 && g.ratePaise > 0) { "Quantity and rate must be more than zero" }; g.amountPaise.also { require(it != null && it > 0) { "Set the bag weight first" } }!! }
        require(f.chargesPaise >= 0) { "Charges cannot be less than zero" }
        val total = sums.sum() + f.chargesPaise
        val party = requireNotNull(dao.partyNow(f.partyId)) { "Choose a party" }
        val biz = dao.businessNow()
        val sauda = f.kind == DealKind.SAUDA; val buyerPays = LongArray(goods.size); val sellerPays = LongArray(goods.size)
        if (sauda) {
            require(f.sellerId != null) { "Choose the seller" }; require(f.sellerId != f.partyId) { "The buyer and the seller cannot be the same" }
            require(f.chargesPaise == 0L) { "Charges are between the buyer and the seller" }
            val buyerRate = f.dalali ?: 0; val sellerRate = f.sellerDalali ?: buyerRate
            val used = when (f.dalaliFrom) { DalaliFrom.BOTH -> listOf(buyerRate, sellerRate); DalaliFrom.BUYER -> listOf(buyerRate); DalaliFrom.SELLER -> listOf(sellerRate) }
            require(used.all { it > 0 && (f.dalaliPer != DalaliPer.PERCENT || it <= 2000) }) { "Dalali must be more than 0 and up to 20%" }
            goods.forEachIndexed { n, g -> fun each(v: Long) = requireNotNull(Dalali.of(f.dalaliPer, v, sums[n], g.qtyMilli, g.unit, g.bagGrams)) { "Set the bag weight to work out the dalali" }.also { require(it <= sums[n] / 5) { "Dalali must be more than 0 and up to 20%" } }
                if (f.dalaliFrom != DalaliFrom.SELLER) buyerPays[n] = each(buyerRate); if (f.dalaliFrom != DalaliFrom.BUYER) sellerPays[n] = each(sellerRate) }
            require(buyerPays.sum() + sellerPays.sum() > 0) { "The dalali comes to less than one paisa" }
        }
        val fromBuyer = buyerPays.sum(); val fromSeller = sellerPays.sum()
        val seller = if (sauda) requireNotNull(dao.partyNow(f.sellerId!!)) { "Choose the seller" } else null
        // A broker is owed only the dalali, so only that is held against what the buyer already owes the broker.
        val warnings = if (sauda) (if (fromBuyer > 0) credit(f.partyId, fromBuyer) else emptyList()) else if (f.kind == DealKind.SALE) credit(f.partyId, total) + goods.mapIndexedNotNull { n, g -> MarginRule.check(sums[n], g.costPaise, biz?.minMarginBp)?.let { w -> if (goods.size == 1) w else w.copy(reason = "${dao.itemNow(g.itemId)!!.name}: ${w.reason}") } } else emptyList()
        if (warnings.map { it.reason } != f.acceptedWarnings) return@withTransaction SaveDeal.NeedsOwner(warnings)
        if (warnings.isNotEmpty()) ownerOnly("go ahead after a warning")
        val prefix = when (f.kind) { DealKind.SALE -> "DS"; DealKind.PURCHASE -> "PU"; DealKind.SAUDA -> "SD" }
        val no = nextNo(prefix) { dao.dealCount(it) }; val at = now(); val first = newId()
        val rows = goods.mapIndexed { n, g -> Deal(if (n == 0) first else newId(), if (n == 0) no else "$no/${n + 1}", f.kind, f.partyId, g.itemId, g.qtyMilli, g.unit, g.ratePaise, g.rateUnit, g.bagGrams, sums[n],
            warnings.joinToString(" ") { it.reason }.ifEmpty { null }, f.inboxId, at, if (n == 0) f.actionId else "${f.actionId}:$n",
            f.dueDay, f.deliverDay, g.costPaise, f.photo.takeIf { n == 0 }, f.brokerId, if (sauda) buyerPays[n] else if (f.brokerId != null) biz?.let { b -> Dalali.of(b.dalaliPer, b.dalaliValue, sums[n], g.qtyMilli, g.unit, g.bagGrams) } else null, sellerId = seller?.id, sellerDalaliPaise = if (sauda) sellerPays[n] else null,
            slipId = first.takeIf { n > 0 }, chargesPaise = f.chargesPaise.takeIf { n == 0 && it > 0 }, chargesNote = f.chargesNote.trim().takeIf { n == 0 && f.chargesPaise > 0 && it.isNotEmpty() }) }
        rows.forEach { dao.add(it) }; val d = rows[0]
        if (sauda) {
            if (fromBuyer > 0) dao.add(LedgerEntry(newId(), d.partyId, fromBuyer, "Dalali ${d.slipNo}", d.id, d.createdAt, "deal:${d.id}"))
            if (fromSeller > 0) dao.add(LedgerEntry(newId(), seller!!.id, fromSeller, "Dalali ${d.slipNo}", d.id, d.createdAt, "seller:${d.id}"))
            if (biz != null && biz.dalaliValue == null) dao.save(if (f.dalaliPer == DalaliPer.PERCENT) biz.copy(dalaliPer = f.dalaliPer, dalaliBp = (f.dalali ?: f.sellerDalali)?.toInt()) else biz.copy(dalaliPer = f.dalaliPer, dalaliPaise = f.dalali ?: f.sellerDalali))
        } else dao.add(LedgerEntry(newId(), d.partyId, if (f.kind == DealKind.SALE) total else -total, if (f.kind == DealKind.SALE) "Sale ${d.slipNo}" else "Purchase ${d.slipNo}", d.id, d.createdAt, "deal:${d.id}"))
        if (f.fields.isNotEmpty()) dao.addFields(f.fields.map { it.copy(recordId = d.id) })
        f.inboxId?.let { dao.inboxDone(it, d.id) }
        f.orderId?.let { dao.close(it, OrderStatus.DONE) }
        log(if (sauda) "Sauda ${d.slipNo} confirmed: ${seller!!.name} to ${party.name}, ${Money.format(total)}. Dalali ${Money.format(fromBuyer + fromSeller)}" else "${if (f.kind == DealKind.SALE) "Sale" else "Purchase"} ${d.slipNo} confirmed: ${party.name}, ${Money.format(total)}", d.id)
        if (warnings.isNotEmpty()) log("Owner went ahead after WARN on ${d.slipNo}. ${d.creditNote}", d.id)
        SaveDeal.Saved(d.id)
    }
    /** "DS-0005" on the owner's phone and "DS-M1-0001" on a munim's own phone, so numbers made apart never clash. */
    internal suspend fun nextNo(prefix: String, count: suspend (String) -> Int): String { val p = if (who.tag.isEmpty()) prefix else "$prefix-${who.tag}"; return "$p-%04d".format(count("$p-[0-9]*") + 1) }

    /** Takes a wrong deal back out of the khata, stock and reports without erasing it. */
    suspend fun cancelDeal(anyLine: String, reason: String) = db.withTransaction {
        ownerOnly("cancel a deal"); require(reason.trim().length >= 5) { "Write the reason" }
        val dealId = dao.dealNow(anyLine)!!.slip; val d = dao.dealNow(dealId)!!; check(d.cancelledAt == null) { "This deal is already cancelled" }
        dao.billOn(dealId)?.let { b -> error(if (b.status == BillStatus.OPEN) "Bill ${b.billNo} is for this purchase. Reject that bill first." else "Bill ${b.billNo} for this purchase is already approved or paid. Record a return instead.") }
        check(dao.invoiceNow(dealId) == null) { "An invoice was made for this sale. Record a return instead." }
        if (d.kind == DealKind.SAUDA) check(listOfNotNull(d.partyId, d.sellerId).none { p -> dao.dalaliBillsOf(p).any { dealId in it.deals } }) { "A dalali bill already covers this sauda, so it cannot be cancelled." }
        val lines = dao.linesNow(dealId)
        check(dao.cancelDeal(dealId, now()) == lines.size)
        for (p in listOfNotNull(d.partyId, d.sellerId)) { val left = dao.ledgerNow(p).filter { it.refId == dealId }.sumOf { it.amountPaise }
            if (left != 0L) dao.add(LedgerEntry(newId(), p, -left, "Cancelled ${d.slipNo}", dealId, now(), if (p == d.partyId) "cancel:$dealId" else "cancelseller:$dealId")) }
        log("${d.slipNo} cancelled, ${Money.format(lines.sumOf { it.amountPaise } + (d.chargesPaise ?: 0))}. Reason: ${reason.trim()}", dealId)
    }

    /** Money the owner has received from, or paid to, a party outside a supplier bill. */
    suspend fun recordMoney(actionId: String, partyId: String, amountPaise: Long, received: Boolean, note: String) = db.withTransaction {
        require(amountPaise > 0) { "Enter an amount" }
        if (dao.ledgerHas(actionId) > 0) return@withTransaction
        val name = dao.partyNow(partyId)!!.name
        dao.add(LedgerEntry(newId(), partyId, if (received) -amountPaise else amountPaise, (if (received) "Money received" else "Money paid") + note.trim().let { if (it.isEmpty()) "" else ": $it" }, null, now(), actionId))
        log("${Money.format(amountPaise)} ${if (received) "received from" else "paid to"} $name", partyId)
    }

    // ---- Buying ----
    suspend fun saveQuotes(supplierId: String, rows: List<Triple<String, Long, MandiUnit>>, source: String, inboxId: String?) = db.withTransaction {
        val day = today().toEpochDay()
        rows.forEach { (item, rate, unit) -> dao.clearQuote(supplierId, item, day); dao.add(Quote(newId(), supplierId, item, rate, unit, day, source)) }
        inboxId?.let { dao.inboxDone(it, supplierId) }
        log("${rows.size} rates saved from ${dao.partyNow(supplierId)!!.name}", supplierId)
    }
    suspend fun rank(quotes: List<Quote>): List<RankedQuote> {
        val bag = quotes.firstOrNull()?.let { dao.itemNow(it.itemId) }?.bagGrams
        val since = now() - 90L * 86_400_000
        return SupplierRule.rank(quotes.map { q ->
            SupplierQuote(q.supplierId, dao.partyNow(q.supplierId)!!.name, Trade.perQuintal(q.ratePaise, q.unit, bag), dao.qualityNow(q.supplierId).map { it.rating }, dao.purchasesSince(q.supplierId, since))
        })
    }
    suspend fun rate(anyLine: String, quality: Quality) = db.withTransaction {
        val dealId = dao.dealNow(anyLine)!!.slip; val d = dao.dealNow(dealId)!!; check(d.cancelledAt == null) { "This deal is cancelled" }
        dao.save(QualityRating(dao.ratingOf(dealId)?.id ?: newId(), d.sellerId ?: d.partyId, dealId, quality, now()))
        log("Delivery ${d.slipNo} rated ${quality.name.lowercase()}", dealId)
    }

    // ---- Bills ----
    /** A bill from someone new saves them as a supplier too. The phone on the bill is never kept, because it must not be able to prove its own bank account. */
    suspend fun saveBillFromNew(b: Bill, name: String, gstin: String?, fields: List<ReadField>): String = db.withTransaction {
        dao.billByAction(b.actionId)?.let { return@withTransaction it.id }
        saveBill(b.copy(supplierId = saveParty(null, name, PartyType.SUPPLIER, null, null, "", gstin = gstin?.takeIf(GstRule::valid))), fields)
    }
    suspend fun saveBill(b: Bill, fields: List<ReadField> = emptyList()): String = db.withTransaction {
        dao.billByAction(b.actionId)?.let { return@withTransaction it.id }
        require(b.billNo.isNotBlank() && b.amountPaise > 0) { "Bill number and amount are needed" }
        // Marked here and not by the screen, so no way of adding a bill can leave it out.
        val seen = b.inboxId?.let { dao.inboxNow(it) }
        val hash = b.docHash ?: b.photo?.let { p -> java.io.File(p).takeIf { it.exists() }?.let { f -> withContext(Dispatchers.IO) { BillText.sha(f.readBytes()) } } } ?: seen?.takeIf { it.photo == null }?.let { BillText.mark(it.text) }
        dao.add(b.copy(docHash = hash)); if (fields.isNotEmpty()) dao.addFields(fields.map { it.copy(recordId = b.id) })
        val arrived = b.inboxId?.let { dao.inboxNow(it)?.createdAt } ?: b.createdAt
        b.inboxId?.let { dao.inboxDone(it, b.id) }
        val saved = b.supplierId?.let { dao.accountNow(it) }
        if (saved != null && !b.accountNo.isNullOrBlank() && BillRule.normaliseAccount(b.accountNo) != BillRule.normaliseAccount(saved.accountNo)) {
            claim(b.supplierId, b.accountNo, b.ifsc, "Bill ${b.billNo}", since = arrived)
        }
        val v = view(dao.billNow(b.id)!!)
        log("Bill ${b.billNo} from ${v.supplier?.name ?: "unconfirmed supplier"} for ${Money.format(b.amountPaise)}: ${v.verdict.decision}. ${v.verdict.findings.joinToString("\n") { it.reason }}", b.id)
        b.id
    }
    suspend fun linkDeal(billId: String, dealId: String) = db.withTransaction {
        val b = dao.billNow(billId)!!; val d = dao.dealNow(dealId)!!
        check(b.status == BillStatus.OPEN && d.partyId == b.supplierId && d.kind == DealKind.PURCHASE && d.cancelledAt == null)
        dao.update(b.copy(dealId = d.slip)); log("Bill ${b.billNo} linked to ${d.slipNo}", billId)
    }

    private suspend fun view(b: Bill): BillView {
        val goods = b.dealId?.let { dao.linesNow(it) }.orEmpty()
        // The whole slip, because one bill covers all its goods.
        val deal = goods.firstOrNull()?.let { d -> d.copy(amountPaise = goods.sumOf { it.amountPaise } + (d.chargesPaise ?: 0)) }
        val saved = b.supplierId?.let { dao.accountNow(it) }
        val claim = b.supplierId?.let { dao.openClaims(it) }?.firstOrNull { c -> saved == null || BillRule.normaliseAccount(c.accountNo) != BillRule.normaliseAccount(saved.accountNo) }
        val earlier = b.supplierId?.let { dao.earlierBills(it, b.id) }.orEmpty()
        val back = deal?.let { dao.returnsNow(it.id) }.orEmpty(); val returned = back.sumOf { it.amountPaise }
        val source = b.inboxId?.let { dao.inboxNow(it) }?.text
        val biz = dao.businessNow(); val week = CashRule.weekStart(today()); val from = week.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Limits are about money still to leave, so a paid or rejected bill is not judged by them again.
        val limits = if (biz == null || b.status == BillStatus.PAID || b.status == BillStatus.REJECTED) emptyList() else listOfNotNull(
            CashRule.budget(b.nowPaise, dao.paidSince(from) + dao.committed(b.id), biz.weeklyBudgetPaise, week),
            CashRule.cash(b.nowPaise, plan(biz, b.id), week))
        val line = if (b.qtyMilli != null && b.unit != null && b.ratePaise != null && b.rateUnit != null) TradeLine(b.qtyMilli, b.unit, b.ratePaise, b.rateUnit, deal?.bagGrams) else null
        return BillView(b, b.supplierId?.let { dao.partyNow(it) }, deal, saved, claim, BillRule.check(
            BillFacts(b.id, b.supplierId, b.billNo, b.amountPaise, LocalDate.ofEpochDay(b.day), b.accountNo, line, b.itemId?.let { dao.itemNow(it) }?.name, b.docHash, b.correctedPaise, source?.let(BillText::orders), b.upiId?.takeIf { u -> earlier.none { it.paidPaise > 0 && it.upiId.equals(u, true) } }, b.chargesPaise),
            earlier.map { EarlierBill(it.id, it.supplierId!!, it.billNo, it.amountPaise, LocalDate.ofEpochDay(it.day), it.docHash, if (it.paidPaise > 0) dao.lastPaid(it.id)?.at?.toDay() else null) },
            deal?.let { SlipFacts(it.slipNo, it.amountPaise, returned, line = if (goods.size == 1) TradeLine(it.qtyMilli, it.unit, it.ratePaise, it.rateUnit, it.bagGrams) else null, returnedMilli = if (goods.size == 1) back.sumOf { r -> r.qtyMilli } else 0, item = if (goods.size == 1) dao.itemNow(it.itemId)?.name else null, billedBy = earlier.firstOrNull { e -> e.dealId == it.id }?.billNo) },
            AccountFacts(saved?.accountNo, claim?.accountNo),
            dao.exceptions(b.id).map { OwnerException(it.rule, it.relatedId, it.reason) }, limits,
        ))
    }
    /** Null until the owner has entered their cash and what must stay. */
    private suspend fun plan(b: Business, except: String): CashPlan? = if (b.cashPaise == null || b.weeklyFixedPaise == null && b.essentialPaise == null) null
        else CashPlan(b.cashPaise + dao.movedSince(b.cashAt ?: 0) - dao.paidSince(b.cashAt ?: 0), b.weeklyFixedPaise ?: 0, b.essentialPaise ?: 0, dao.committed(except), b.expectedPaise ?: 0, b.expectedDay?.let(LocalDate::ofEpochDay))
    /** This week's money, worked out from the records each time. */
    fun week() = combine(dao.business(), dao.billInputs(), dao.allPayments()) { b, _, _ -> b }.map { b -> if (b == null) null else {
        val from = CashRule.weekStart(today()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(); WeekMoney(b.weeklyBudgetPaise, dao.paidSince(from), dao.committed(""), plan(b, "")) } }
    /** What voice questions may use. Owed figures come from the khata, bills from the rules. */
    suspend fun askFacts(): AskFacts { val views = dao.unpaidNow().map { view(it) }; val people = dao.parties().first().filter { it.party.type == PartyType.SUPPLIER }; val w = week().first()
        return AskFacts(today(), views.map { v -> AskBill(v.bill.id, v.bill.supplierId, v.supplier?.name ?: "Supplier", v.bill.billNo, v.bill.leftPaise, v.bill.dueDay, v.verdict.decision, v.verdict.findings.firstOrNull()?.rule) }, people.associate { it.party.id to -it.balancePaise }, dao.allOpenClaims().first().associate { it.partyId to BillRule.mask(it.accountNo) }, w?.plan?.freePaise, w?.leftPaise, people.associate { it.party.id to it.party.name }) }
    fun billView(id: String) = combine(dao.bill(id), dao.billInputs()) { b, _ -> b }.map { b -> b?.let { view(dao.billNow(id)!!) } }
    fun billViews() = combine(dao.bills(), dao.billInputs()) { rows, _ -> rows }.map { rows -> rows.map { view(it.bill) } }

    suspend fun addException(billId: String, finding: Finding, reason: String) = db.withTransaction {
        ownerOnly("allow this bill")
        require(reason.trim().length >= 5) { "Write the reason" }
        val b = dao.billNow(billId)!!
        check(b.status == BillStatus.OPEN && finding.rule in BillRule.ALLOWABLE && finding in view(b).verdict.findings)
        dao.add(BillException(newId(), billId, finding.rule, finding.relatedId!!, finding.reason, reason.trim(), now()))
        log((if (finding.rule == Rule.AMOUNT_DIFFERS) "Owner accepted the difference on bill ${b.billNo}" else if (finding.rule in BillRule.OWN_LIMITS) "Owner allowed bill ${b.billNo} past their own limit" else if (finding.rule == Rule.ORDERS_IN_BILL) "Owner looked at the instruction on bill ${b.billNo}" else if (finding.rule == Rule.NEW_UPI) "Owner looked at the new UPI ID on bill ${b.billNo}" else "Owner marked bill ${b.billNo} as a genuine new bill") + ". Reason: ${reason.trim()}. Original warning: ${finding.reason}", billId)
    }
    suspend fun rejectBill(billId: String, reason: String = "") = db.withTransaction {
        ownerOnly("reject a bill")
        val b = dao.billNow(billId)!!; check(b.status == BillStatus.OPEN); check(b.paidPaise == 0L) { "Part of this bill is already paid, so it cannot be rejected." }
        dao.update(b.copy(status = BillStatus.REJECTED, ask = null)); log("Bill ${b.billNo} rejected. Nothing was paid." + reason.trim().let { if (it.isEmpty()) "" else " Reason: $it" }, billId)
    }

    // ---- What the owner may choose instead of paying the bill as it stands. None of these moves money. ----
    /** Pay what the deal is worth after returns, not what the bill says. */
    suspend fun correct(billId: String) = db.withTransaction {
        ownerOnly("change what is paid"); val b = dao.billNow(billId)!!; val v = view(b); val fix = checkNotNull(v.correctPaise) { "There is no smaller amount to correct this bill to." }
        dao.update(b.copy(correctedPaise = fix, partPaise = null)); log("Owner chose to pay the corrected ${Money.format(fix)} on bill ${b.billNo}, not the billed ${Money.format(b.amountPaise)}", billId)
    }
    /** One decision by the owner: change the bill to the right amount, and approve it if nothing else stands in the way. True when it was approved. */
    suspend fun approveCorrected(billId: String, how: String = "") = db.withTransaction { correct(billId); (view(dao.billNow(billId)!!).verdict.decision == Decision.PAY).also { if (it) approve(billId, how) } }
    suspend fun payPart(billId: String, nowPaise: Long, laterDay: Long) = db.withTransaction {
        ownerOnly("split a payment"); val b = dao.billNow(billId)!!; check(b.status == BillStatus.OPEN) { "This bill is already decided." }
        require(nowPaise > 0 && nowPaise < b.leftPaise) { "Pay less than the ${Money.format(b.leftPaise)} still to pay" }; require(laterDay > today().toEpochDay()) { "Choose a later day for the rest" }
        dao.update(b.copy(partPaise = nowPaise, dueDay = laterDay)); log("Owner chose to pay ${Money.format(nowPaise)} of bill ${b.billNo} now and ${Money.format(b.leftPaise - nowPaise)} by ${LocalDate.ofEpochDay(laterDay)}", billId)
    }
    suspend fun payWhole(billId: String) = db.withTransaction { ownerOnly("change what is paid"); val b = dao.billNow(billId)!!; check(b.status == BillStatus.OPEN); dao.update(b.copy(partPaise = null, correctedPaise = if (b.paidPaise > 0) b.correctedPaise else null)); log("Owner went back to the whole amount on bill ${b.billNo}", billId) }
    suspend fun payLater(billId: String, day: Long) = db.withTransaction {
        ownerOnly("move a payment"); val b = dao.billNow(billId)!!; check(b.status == BillStatus.OPEN); require(day > today().toEpochDay()) { "Choose a later day" }
        dao.update(b.copy(dueDay = day)); log("Owner moved bill ${b.billNo} to ${LocalDate.ofEpochDay(day)}. Nothing was paid.", billId)
    }
    suspend fun keepOnHold(billId: String, reason: String) = db.withTransaction { ownerOnly("decide on this bill"); require(reason.trim().length >= 5) { "Write the reason" }; val b = dao.billNow(billId)!!; check(b.status == BillStatus.OPEN); log("Owner kept bill ${b.billNo} on hold. Reason: ${reason.trim()}", billId) }
    /** The munim sees the question on the bill and answers it there. Answering changes no check. */
    suspend fun askMunim(billId: String, what: String) = db.withTransaction { ownerOnly("ask for a check"); require(what.trim().length >= 5) { "Write what to check" }; val b = dao.billNow(billId)!!; check(b.status == BillStatus.OPEN); dao.update(b.copy(ask = what.trim())); log("Owner asked for a check on bill ${b.billNo}: ${what.trim()}", billId) }
    suspend fun answerCheck(billId: String, answer: String) = db.withTransaction { require(answer.trim().length >= 2) { "Write the answer" }; val b = dao.billNow(billId)!!; checkNotNull(b.ask) { "Nothing was asked about this bill" }; dao.update(b.copy(ask = null)); log("Check on bill ${b.billNo} answered. Asked: ${b.ask}. Answer: ${answer.trim()}", billId) }

    /** Called only after the phone has confirmed it is the owner. Re-checks every rule at that moment. */
    suspend fun approve(billId: String, how: String = "") = db.withTransaction {
        ownerOnly("approve a payment"); check(who.holdUntil <= now()) { "Your PIN was reset on a shared phone, so payments wait until ${java.time.Instant.ofEpochMilli(who.holdUntil).atZone(ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.ENGLISH))}." }
        val b = dao.billNow(billId)!!; val v = view(b)
        check(b.status == BillStatus.OPEN && v.verdict.decision == Decision.PAY) { "This bill is not ready to pay" }
        dao.update(b.copy(status = BillStatus.APPROVED)); pay(v, PayEvent.APPROVED)
        log("Owner approved bill ${b.billNo}$how: ${Money.format(b.nowPaise)} to ${BillRule.mask(v.saved!!.accountNo)}. " + v.verdict.passed.joinToString(". "), billId)
    }
    suspend fun handedOff(billId: String) = db.withTransaction {
        ownerOnly("pay a bill")
        val b = dao.billNow(billId)!!; check(b.status == BillStatus.APPROVED || b.status == BillStatus.HANDED_OFF)
        // An account warning that arrived after approval must stop the hand-off too.
        val v = view(b); check(v.verdict.decision == Decision.PAY) { "Something changed after approval. Check this bill again." }
        dao.update(b.copy(status = BillStatus.HANDED_OFF)); pay(v, PayEvent.HANDED_OFF); log("Payment of ${Money.format(b.nowPaise)} started for bill ${b.billNo}", billId)
    }
    /** [ref] is the bank's own number, or one that starts with SIM for the demo's pretend bank. */
    suspend fun markResult(billId: String, paid: Boolean, ref: String = "") = db.withTransaction {
        ownerOnly("mark a bill paid"); val r = ref.trim(); val sim = who.demo && r.startsWith(SIM); val end = if (r.isEmpty()) "" else if (sim) ", simulated ref $r" else ", UPI ref $r"
        val b = dao.billNow(billId)!!; check(b.status == BillStatus.HANDED_OFF); val v = view(b); val sum = b.nowPaise; val all = b.paidPaise + sum; val rest = b.payablePaise - all
        pay(v, if (paid) PayEvent.PAID else PayEvent.NOT_PAID, r.ifEmpty { null })
        // After a part payment the bill opens again for the rest, and every check runs afresh on what is left.
        dao.update(if (!paid) b.copy(status = BillStatus.APPROVED) else b.copy(status = if (rest == 0L) BillStatus.PAID else BillStatus.OPEN, paidPaise = all, partPaise = null))
        if (paid) dao.add(LedgerEntry(newId(), b.supplierId!!, sum, "Paid bill ${b.billNo}$end", b.id, now(), "paid:${b.id}:${b.paidPaise}"))
        // Tax or freight the owner accepted was never part of the purchase, so it joins the khata with the last payment.
        val extra = v.deal?.let { d -> b.payablePaise - (d.amountPaise - dao.returnsNow(d.id).sumOf { it.amountPaise }) } ?: 0
        if (paid && rest == 0L && extra != 0L) dao.add(LedgerEntry(newId(), b.supplierId!!, -extra, "Tax or charges on bill ${b.billNo}", b.id, now(), "extra:${b.id}"))
        log("${if (sim) "Simulated payment" else "Payment"} of ${Money.format(sum)} on bill ${b.billNo} ${if (paid) "went through" else "failed. Nothing was paid"}$end" + if (paid && rest > 0) ". ${Money.format(rest)} is left" else "", billId)
    }
    /** The demo's pretend bank. It writes the same records a real result would, but no money and no message ever leaves the phone. */
    suspend fun simulate(billId: String, answer: SimAnswer): String = db.withTransaction {
        check(who.demo) { "Simulated payments are for the demo only." }
        if (dao.billNow(billId)!!.status == BillStatus.APPROVED) handedOff(billId)
        val ref = "$SIM${today().toString().replace("-", "")}-${newId().take(6).uppercase()}"
        if (answer != SimAnswer.PENDING) markResult(billId, answer == SimAnswer.SUCCESS, ref)
        ref
    }
    suspend fun reopen(billId: String) = db.withTransaction {
        ownerOnly("withdraw an approval")
        val b = dao.billNow(billId)!!; check(b.status == BillStatus.APPROVED)
        dao.update(b.copy(status = BillStatus.OPEN)); log("Approval withdrawn for bill ${b.billNo}", billId)
    }
    private suspend fun pay(v: BillView, e: PayEvent, ref: String? = null) = dao.add(PaymentEvent(newId(), v.bill.id, e, v.bill.nowPaise, v.saved?.accountNo.orEmpty(), now(), ref))

    // ---- Bank accounts ----
    /** First account for a supplier, typed by the owner. A supplier that already has one must go through [claim]. */
    suspend fun addFirstAccount(partyId: String, accountNo: String, ifsc: String?) = db.withTransaction {
        ownerOnly("save a bank account")
        check(dao.accountNow(partyId) == null) { "An account is already saved. Verify the change first." }
        saveAccount(partyId, accountNo, ifsc, "Entered by the owner")
    }
    private suspend fun saveAccount(partyId: String, accountNo: String, ifsc: String?, how: String) {
        val n = BillRule.normaliseAccount(accountNo)
        require(n.length in 9..18 && n.all(Char::isDigit)) { "Enter the full account number (9–18 digits)" }
        dao.retireAccounts(partyId); dao.add(BankAccount(newId(), partyId, n, ifsc?.trim()?.uppercase()?.ifEmpty { null }, now(), true, how))
        log("Account ${BillRule.mask(n)} saved for ${dao.partyNow(partyId)!!.name}. $how", partyId)
    }
    suspend fun claim(partyId: String, accountNo: String, ifsc: String?, source: String, inboxId: String? = null, since: Long? = null): String = db.withTransaction {
        val n = BillRule.normaliseAccount(accountNo); require(n.length >= 4) { "Enter the account number" }
        // Dated from when the request arrived, so a number saved after it can never be used to verify it.
        val arrived = since ?: inboxId?.let { dao.inboxNow(it)?.createdAt } ?: now()
        inboxId?.let { dao.inboxDone(it, partyId) }
        dao.openClaims(partyId).firstOrNull { it.accountNo == n }?.let { return@withTransaction it.id }
        val c = AccountClaim(newId(), partyId, n, ifsc, source, ClaimStatus.OPEN, arrived); dao.add(c)
        log("${dao.partyNow(partyId)!!.name}: request to pay a different account ${BillRule.mask(n)} ($source). Payments on HOLD.", partyId)
        c.id
    }
    suspend fun canVerify(c: AccountClaim): Boolean = dao.partyNow(c.partyId)?.let { it.phone != null && (it.phoneSavedAt ?: Long.MAX_VALUE) < c.createdAt } == true
    /** [answer]: what the supplier said, when the demo plays their part. No call is made then, and the record says so. */
    suspend fun called(claimId: String, answer: String? = null) = db.withTransaction {
        ownerOnly("verify an account")
        val c = dao.claimNow(claimId)!!; check(canVerify(c)); dao.update(c.copy(calledAt = now())); log(if (answer == null) "Owner opened a call to the saved number of ${dao.partyNow(c.partyId)!!.name} about ${BillRule.mask(c.accountNo)}" else "Simulated call to the saved number of ${dao.partyNow(c.partyId)!!.name} about ${BillRule.mask(c.accountNo)}. Answer: $answer", c.partyId)
    }
    /** Needs a call to the number saved before the request; the owner's fingerprint alone is not enough. */
    suspend fun verifyClaim(claimId: String) = db.withTransaction {
        ownerOnly("verify an account")
        val c = dao.claimNow(claimId)!!
        check(c.status == ClaimStatus.OPEN && c.calledAt != null && canVerify(c)) { "Call the saved number first" }
        saveAccount(c.partyId, c.accountNo, c.ifsc, "Confirmed by calling the saved number")
        dao.update(c.copy(status = ClaimStatus.VERIFIED, resolvedAt = now()))
    }
    suspend fun rejectClaim(claimId: String) = db.withTransaction {
        ownerOnly("decide on an account")
        val c = dao.claimNow(claimId)!!; check(c.status == ClaimStatus.OPEN)
        dao.update(c.copy(status = ClaimStatus.REJECTED, resolvedAt = now())); log("${dao.partyNow(c.partyId)!!.name} did not confirm ${BillRule.mask(c.accountNo)}. Saved account kept.", c.partyId)
    }

    companion object {
        const val SIM = "SIM-"
        val ROLES = listOf("Trader", "Broker", "Both")
        /** Lines of cancelled deals cancel out, and must not be taken for a payment against another sale. */
        fun live(rows: List<LedgerEntry>): List<LedgerEntry> { val gone = rows.filter { it.actionId.startsWith("cancel:") }.map { it.refId }.toSet(); return if (gone.isEmpty()) rows else rows.filter { it.refId !in gone } }
        /** Payments settle the oldest sale first; what is left tells how old the due is. */
        fun oldestDueDays(all: List<LedgerEntry>, today: LocalDate = today()): Long? { val rows = live(all)
            var paid = -rows.filter { it.amountPaise < 0 }.sumOf { it.amountPaise }
            for (r in rows.filter { it.amountPaise > 0 }.sortedBy { it.at }) {
                if (paid < r.amountPaise) return today.toEpochDay() - r.at.toDay().toEpochDay()
                paid -= r.amountPaise
            }
            return null
        }
    }
}
