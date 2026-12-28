package com.axiom.gaddi.data

import androidx.room.withTransaction
import com.axiom.gaddi.rules.*
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

data class StockRow(val item: Item, /** In hand. Null when a bag weight is missing, so it cannot be worked out. */ val grams: Long?, val comingGrams: Long, val orderedGrams: Long, val unknown: Int) {
    val need get() = Need(item.id, orderedGrams, grams ?: 0, comingGrams)
    val low get() = item.lowGrams != null && grams != null && grams + comingGrams < item.lowGrams
}
data class DueRow(val party: Party, val open: List<OpenDue>, val totalPaise: Long, val daysPast: Long, val next: ReminderStep?, val last: ReminderLog?) {
    /** Only the part whose own day has passed, not everything the buyer owes. */
    val latePaise get() = open.filter { (it.dueDay ?: it.day) < today() }.sumOf { it.leftPaise }
}
data class DalaliRow(val deal: DealRow, val amountPaise: Long, val settled: Boolean)
data class ProfitRow(val label: String, val salesPaise: Long, val profitPaise: Long)
data class Today(val salesPaise: Long, val purchasesPaise: Long, val inPaise: Long, val outPaise: Long, val saudaPaise: Long = 0, val dalaliPaise: Long = 0)
/** What buyers are waiting for, next to everyone who can supply it today, best first. */
data class Match(val order: BuyerOrder, val buyer: String, val item: Item, val sellers: List<Pair<RankedQuote, Quote>>)

/** Everything after a deal: goods, money chasing, brokerage and reports. Totals are always worked out from records, never stored. */
@Singleton
class Ops @Inject constructor(private val db: GaddiDb, val dao: GaddiDao, private val repo: Repo) {
    private fun now() = System.currentTimeMillis()

    // ---- Goods ----
    private fun grams(d: Deal, qty: Long = d.qtyMilli, bag: Long? = null) = Trade.lineTotal(qty, d.unit, d.ratePaise, d.rateUnit, d.bagGrams ?: bag).weightGrams
    fun stock(): Flow<List<StockRow>> = combine(listOf(dao.items(), dao.deals(), dao.events(), dao.returns(), dao.counts(), dao.orders(), dao.ratings())) { a ->
        @Suppress("UNCHECKED_CAST") stockOf(a[0] as List<Item>, (a[1] as List<DealRow>).map { it.deal }, a[2] as List<DealEvent>, a[3] as List<GoodsReturn>, a[4] as List<StockCount>, a[5] as List<BuyerOrder>, a[6] as List<QualityRating>)
    }
    private fun stockOf(items: List<Item>, deals: List<Deal>, events: List<DealEvent>, returns: List<GoodsReturn>, counts: List<StockCount>, orders: List<BuyerOrder>, ratings: List<QualityRating>): List<StockRow> {
        /** By slip: all its goods arrive together. */ val arrived = events.filter { it.step == DealStep.DELIVERED }.map { it.dealId }.toSet() + ratings.mapNotNull { it.dealId }
        val back = returns.groupBy { it.dealId }.mapValues { (_, r) -> r.sumOf { it.qtyMilli } }
        return items.map { i ->
            var have = counts.filter { it.itemId == i.id }.sumOf { it.grams }; var coming = 0L; var unknown = 0
            for (d in deals.filter { it.itemId == i.id && it.kind != DealKind.SAUDA }) {
                val g = grams(d, d.qtyMilli - (back[d.id] ?: 0), i.bagGrams)
                if (g == null) unknown++ else if (d.kind == DealKind.SALE) have -= g else if (d.slip in arrived) have += g else coming += g
            }
            val open = orders.filter { it.itemId == i.id && it.status == OrderStatus.OPEN }
            val wanted = open.sumOf { Trade.lineTotal(it.qtyMilli, it.unit, 0, it.unit, it.bagGrams ?: i.bagGrams).weightGrams ?: 0L.also { unknown++ } }
            StockRow(i, have.takeIf { unknown == 0 }, coming, wanted, unknown)
        }
    }
    suspend fun count(itemId: String, grams: Long, note: String) = db.withTransaction {
        require(grams != 0L) { "Enter a weight" }
        dao.add(StockCount(newId(), itemId, grams, note.trim(), now())); repo.log("Stock of ${dao.itemNow(itemId)!!.name} ${if (grams > 0) "increased" else "reduced"} by ${weight(kotlin.math.abs(grams))}. ${note.trim()}", itemId)
    }
    suspend fun order(party: String, item: String, qty: Long, unit: MandiUnit, bag: Long?, wantedDay: Long?, inboxId: String?): String = db.withTransaction {
        require(qty > 0) { "Enter the quantity" }
        BuyerOrder(newId(), party, item, qty, unit, if (unit.isBag) bag else null, wantedDay, inboxId, OrderStatus.OPEN, now()).also { dao.add(it); inboxId?.let { i -> dao.inboxDone(i, party) }; repo.log("Order noted: ${dao.partyNow(party)!!.name} wants ${Quantity.format(qty)} ${unit.label} ${dao.itemNow(item)!!.name}", party) }.id
    }
    suspend fun cancelOrder(id: String) = db.withTransaction { val o = dao.orderNow(id)!!; if (dao.close(id, OrderStatus.CANCELLED) > 0) repo.log("Order cancelled: ${dao.itemNow(o.itemId)!!.name}", o.partyId) }

    suspend fun step(anyLine: String, step: DealStep, note: String = "", photo: String? = null) = db.withTransaction {
        val dealId = dao.dealNow(anyLine)!!.slip; val d = dao.dealNow(dealId)!!; check(d.cancelledAt == null) { "This deal is cancelled" }; val done = dao.eventsNow(dealId).map { it.step }
        if (step in listOf(DealStep.PACKED, DealStep.ON_WAY, DealStep.DELIVERED)) check(done.none { it in DealStep.entries.filter { s -> s.ordinal in step.ordinal..DealStep.DELIVERED.ordinal } }) { "That is already recorded" }
        if (step == DealStep.DALALI) check(DealStep.DALALI !in done) { "Dalali is already settled" }
        if (step == DealStep.SETTLED) { check(d.kind == DealKind.SAUDA) { "Only for a sauda" }; check(DealStep.SETTLED !in done) { "That is already recorded" } }
        dao.add(DealEvent(newId(), dealId, step, note.trim(), photo, now())); repo.log("${d.slipNo}: ${step.label}${note.trim().let { if (it.isEmpty()) "" else ". $it" }}", dealId)
    }
    /** Returned goods come off the khata and off what a supplier may bill for. */
    suspend fun returnGoods(action: String, dealId: String, qty: Long, note: String) = db.withTransaction {
        if (dao.returnHas(action) > 0) return@withTransaction
        val d = dao.dealNow(dealId)!!; check(d.cancelledAt == null) { "This deal is cancelled" }; val left = d.qtyMilli - dao.returnsNow(d.slip).filter { it.dealId == dealId }.sumOf { it.qtyMilli }
        check(d.kind != DealKind.SAUDA) { "The buyer and seller settle returns between them. Add a complaint instead." }
        require(qty in 1..left) { "Only ${Quantity.format(left)} ${d.unit.label} can be returned" }
        val amount = Trade.lineTotal(qty, d.unit, d.ratePaise, d.rateUnit, d.bagGrams).amountPaise!!
        dao.add(GoodsReturn(newId(), dealId, qty, amount, note.trim(), now(), action))
        dao.add(LedgerEntry(newId(), d.partyId, if (d.kind == DealKind.SALE) -amount else amount, "Return on ${d.slipNo}", d.slip, now(), "return:$action"))
        repo.log("${Quantity.format(qty)} ${d.unit.label} returned on ${d.slipNo}, ${Money.format(amount)}. ${note.trim()}", d.slip)
    }
    /** Cost of the newest purchase of these goods, scaled to this weight. Only a suggestion; the owner can change it. */
    suspend fun costFor(itemId: String, grams: Long): Long? {
        val d = dao.deals().first().firstOrNull { it.deal.itemId == itemId && it.deal.kind == DealKind.PURCHASE }?.deal ?: return null
        val w = grams(d, bag = dao.itemNow(itemId)?.bagGrams)?.takeIf { it > 0 } ?: return null
        return java.math.BigDecimal(d.amountPaise).multiply(java.math.BigDecimal(grams)).divide(java.math.BigDecimal(w), 0, java.math.RoundingMode.HALF_UP).takeIf { it <= java.math.BigDecimal(100_000_000_000_000) }?.toLong()
    }

    // ---- Dues and reminders ----
    fun moves(rows: List<LedgerEntry>, deals: Map<String, Deal>) = Repo.live(rows).map { l -> Movement(l.refId ?: l.id, l.note, l.amountPaise, l.at.toDay(), deals[l.refId]?.dueDay?.let(java.time.LocalDate::ofEpochDay)) }
    fun dues(): Flow<List<DueRow>> = combine(dao.parties(), dao.allLedger(), dao.deals(), dao.reminders()) { ps, ledger, deals, sent ->
        val by = deals.associate { it.deal.id to it.deal }; val rows = ledger.groupBy { it.partyId }
        ps.filter { it.balancePaise > 0 }.map { p ->
            val open = Settlement.open(moves(rows[p.party.id].orEmpty(), by)); val first = open.firstOrNull(); val since = first?.let { it.dueDay ?: it.day } ?: today()
            val past = today().toEpochDay() - since.toEpochDay(); val mine = sent.filter { it.partyId == p.party.id && it.forDealId == first?.id }
            DueRow(p.party, open, p.balancePaise, past, ReminderRule.next(past, mine.map { it.step }.toSet()), mine.firstOrNull())
        }.sortedByDescending { it.daysPast }
    }
    /** What is still owed for these slips or bills, after everything already paid. A payment settles the oldest first. */
    suspend fun stillOwed(partyId: String, refs: Set<String>): Long = Settlement.open(moves(dao.ledgerNow(partyId), emptyMap())).filter { it.id in refs }.sumOf { it.leftPaise }
    /** Null when no UPI ID is saved or nothing is owed, so a paid bill never asks for money again. */
    suspend fun payMe(partyId: String, refs: Set<String>, note: String): PayMe? { val b = dao.businessNow() ?: return null; val upi = b.upiId ?: return null; return stillOwed(partyId, refs).takeIf { it > 0 }?.let { PayMe(upi, b.name, it, note) } }
    suspend fun reminded(d: DueRow, step: ReminderStep, channel: String) = db.withTransaction { dao.add(ReminderLog(newId(), d.party.id, step, d.totalPaise, d.open.firstOrNull()?.id.orEmpty(), channel, now())); repo.log("${step.label} reminder opened to share with ${d.party.name} for ${Money.format(d.totalPaise)} ($channel)", d.party.id) }
    suspend fun score(partyId: String): Score { val by = dao.deals().first().associate { it.deal.id to it.deal }; return ScoreRule.of(moves(dao.ledgerNow(partyId), by), today()) }

    // ---- Rates and replies ----
    suspend fun saveOwnRates(rows: List<Triple<String, Long, MandiUnit>>) = db.withTransaction { val day = today().toEpochDay(); rows.forEach { (i, r, u) -> dao.clearOwnRate(i, day); dao.add(OwnRate(newId(), i, r, u, day)) }; repo.log("Today's selling rates set for ${rows.size} goods") }
    suspend fun tierRate(partyId: String, r: OwnRate, b: Business): Long {
        val since = now() - 30L * 86_400_000; val n = dao.dealsOf(partyId).first().slips().count { it.deal.cancelledAt == null && it.deal.createdAt >= since && it.deal.kind == DealKind.SALE }
        // The gap is per kg, so it is scaled to the unit the rate is quoted in.
        val per = when (r.unit) { MandiUnit.KG -> 1L; MandiUnit.QUINTAL -> 100L; else -> (dao.itemNow(r.itemId)?.bagGrams ?: 0) / 1000 }
        return TierRule.rate(r.ratePaise, n, b.frequentDeals, b.tierGapPaise * per)
    }
    suspend fun replied(inboxId: String?, partyId: String, text: String, rate: Long, choice: RateChoice, channel: String) = db.withTransaction { dao.add(ReplyDraft(newId(), inboxId, partyId, text, rate, choice, channel, now())); repo.log("Reply opened to share with ${dao.partyNow(partyId)!!.name} at ${Money.format(rate)} (${choice.label.lowercase()}, $channel)", partyId) }
    suspend fun lastSaleRate(partyId: String, itemId: String) = dao.lastDeal(partyId, itemId, DealKind.SALE)?.deal

    // ---- Dalali, invoice, reports ----
    fun dalali(): Flow<List<DalaliRow>> = combine(dao.deals(), dao.events()) { d, e -> val done = e.filter { it.step == DealStep.DALALI }.map { it.dealId }.toSet(); d.slips().filter { it.deal.allDalali > 0 }.map { DalaliRow(it, it.deal.allDalali, it.deal.id in done) } }
    fun matches(): Flow<List<Match>> = combine(dao.orders(), dao.parties(), dao.items(), dao.quotesToday(today().toEpochDay()), dao.ratings()) { o, p, i, q, _ ->
        val ranked = q.groupBy { it.itemId }.mapValues { (_, v) -> repo.rank(v).mapNotNull { r -> v.firstOrNull { it.supplierId == r.quote.supplierId }?.let { r to it } } }
        o.filter { it.status == OrderStatus.OPEN }.mapNotNull { x -> val who = p.firstOrNull { it.party.id == x.partyId }?.party ?: return@mapNotNull null; val g = i.firstOrNull { it.id == x.itemId } ?: return@mapNotNull null; Match(x, who.name, g, ranked[x.itemId].orEmpty().filter { it.second.supplierId != x.partyId }) }
    }
    /** Saude where the buyer has not yet paid the seller, the most overdue first. */
    fun unsettled(): Flow<List<DealRow>> = combine(dao.deals(), dao.events()) { d, e -> val done = e.filter { it.step == DealStep.SETTLED }.map { it.dealId }.toSet(); d.slips().filter { it.deal.kind == DealKind.SAUDA && it.deal.id !in done }.sortedBy { it.deal.dueDay ?: Long.MAX_VALUE } }
    /** Charges are part of the price of the goods, so each line carries its share and is taxed at its own rate. */
    suspend fun invoice(anyLine: String): Invoice = db.withTransaction {
        val dealId = dao.dealNow(anyLine)!!.slip; dao.invoiceNow(dealId)?.let { return@withTransaction it }
        val lines = dao.linesNow(dealId); val d = lines[0]; check(d.kind == DealKind.SALE && d.cancelledAt == null) { "This deal is cancelled" }; val b = dao.businessNow()!!; val p = dao.partyNow(d.partyId)!!; val back = dao.returnsNow(dealId)
        val kept = lines.map { l -> Triple(l, dao.itemNow(l.itemId)!!, back.filter { it.dealId == l.id }) }.filter { (l, _, r) -> r.sumOf { it.qtyMilli } < l.qtyMilli }
        check(kept.isNotEmpty()) { "All these goods came back, so there is nothing to invoice." }
        check(kept.all { it.second.gstBp == 0 } || b.gstin != null) { "Add your GSTIN in Settings first" }
        val worth = kept.map { (l, _, r) -> l.amountPaise - r.sumOf { it.amountPaise } }; val shares = share(d.chargesPaise ?: 0, worth)
        val inv = Invoice(newId(), repo.nextNo("INV") { dao.invoiceCount(it) }, dealId, 0, 0, 0, 0, kept.maxOf { it.second.gstBp }, now())
        val rows = kept.mapIndexed { n, (l, i, r) -> val t = GstRule.of(worth[n] + shares[n], i.gstBp, b.gstin, p.gstin)
            InvoiceLine(newId(), inv.id, i.name, i.hsn, "${Quantity.format(l.qtyMilli - r.sumOf { it.qtyMilli })} ${l.unit.label}", "${Money.format(l.ratePaise)}/${l.rateUnit.label}", t.taxablePaise, i.gstBp, t.cgstPaise, t.sgstPaise, t.igstPaise) }
        val whole = inv.copy(taxablePaise = rows.sumOf { it.taxablePaise }, cgstPaise = rows.sumOf { it.cgstPaise }, sgstPaise = rows.sumOf { it.sgstPaise }, igstPaise = rows.sumOf { it.igstPaise }); dao.add(whole); rows.forEach { dao.add(it) }
        val tax = whole.cgstPaise + whole.sgstPaise + whole.igstPaise
        if (tax > 0) dao.add(LedgerEntry(newId(), d.partyId, tax, "GST on ${inv.no}", dealId, now(), "gst:$dealId"))
        repo.log("Invoice ${inv.no} made for ${d.slipNo}, ${Money.format(whole.taxablePaise + tax)}", dealId); whole
    }
    /** Saude with this party whose dalali no bill covers yet, with what this party owes on each. */
    suspend fun unbilled(partyId: String): List<Pair<DealRow, Long>> { val done = dao.dalaliBillsOf(partyId).flatMap { it.deals }.toSet()
        return dao.dealsOf(partyId).first().filter { it.deal.cancelledAt == null }.slips().filter { it.deal.kind == DealKind.SAUDA && it.deal.id !in done }.map { it to ((if (it.deal.partyId == partyId) it.deal.dalaliPaise else it.deal.sellerDalaliPaise) ?: 0) }.filter { it.second > 0 }.sortedBy { it.first.deal.createdAt } }
    /** What an earlier bill said, so it can be sent again. */
    suspend fun billed(b: DalaliBill) = dao.dealsOf(b.partyId).first().slips().filter { it.deal.id in b.deals }.map { it to ((if (it.deal.partyId == b.partyId) it.deal.dalaliPaise else it.deal.sellerDalaliPaise) ?: 0) }.sortedBy { it.first.deal.createdAt }
    /** The dalali is already in the khata from each sauda, so the bill adds only its GST. */
    suspend fun dalaliBill(partyId: String): Pair<DalaliBill, List<Pair<DealRow, Long>>> = db.withTransaction {
        repo.ownerOnly("make a dalali bill"); val rows = unbilled(partyId); check(rows.isNotEmpty()) { "There is no dalali left to bill." }; val b = dao.businessNow()!!; val p = dao.partyNow(partyId)!!
        check(b.dalaliGstBp == 0 || b.gstin != null) { "Add your GSTIN in Settings first" }
        val t = GstRule.of(rows.sumOf { it.second }, b.dalaliGstBp, b.gstin, p.gstin); val bill = DalaliBill(newId(), "DB-%04d".format(dao.dalaliBillCount() + 1), partyId, t.taxablePaise, t.cgstPaise, t.sgstPaise, t.igstPaise, b.dalaliGstBp, rows.joinToString(",") { it.first.deal.id }, now()); dao.add(bill)
        if (t.taxPaise > 0) dao.add(LedgerEntry(newId(), partyId, t.taxPaise, "GST on ${bill.no}", bill.id, bill.at, "dalaligst:${bill.id}"))
        repo.log("Dalali bill ${bill.no} made for ${p.name}, ${Money.format(t.totalPaise)}", partyId); bill to rows
    }
    suspend fun settings(b: Business, what: String) = db.withTransaction { repo.ownerOnly("change settings"); require(b.gstin == null || GstRule.valid(b.gstin)) { "That GSTIN does not look right. It has 15 characters." }; require(b.upiId == null || PayMe.valid(b.upiId)) { "That UPI ID does not look right. Example: name@bank" }; require(b.dalaliGstBp in 0..2800) { "GST must be between 0 and 28%" }; require(b.name.isNotBlank()) { "Enter a name" }; dao.save(b); repo.log("Settings changed: $what") }

    companion object {
        /** Splits [whole] by weight of [parts] without losing a paisa. */
        fun share(whole: Long, parts: List<Long>): List<Long> { var left = whole; var rest = parts.sum(); return parts.map { p -> val x = if (rest == 0L) 0 else left.toBigDecimal().multiply(p.toBigDecimal()).divide(rest.toBigDecimal(), 0, java.math.RoundingMode.HALF_UP).toLong(); left -= x; rest -= p; x } }
        fun weight(g: Long): String = if (kotlin.math.abs(g) >= 100_000) "${Quantity.format(g / 100)} quintal" else "${Quantity.format(g)} kg"
        /** Only deals with a known cost can show a profit, so the rest are left out and counted. */
        fun profit(deals: List<DealRow>, key: (DealRow) -> String) = deals.filter { it.deal.kind == DealKind.SALE && it.deal.costPaise != null }.groupBy(key).map { (k, v) -> ProfitRow(k, v.sumOf { it.deal.amountPaise }, v.sumOf { it.deal.amountPaise - it.deal.costPaise!! }) }.sortedByDescending { it.profitPaise }
        fun today(deals: List<DealRow>, ledger: List<LedgerEntry>): Today {
            val t = com.axiom.gaddi.data.today(); val d = deals.filter { it.deal.createdAt.toDay() == t }; val l = ledger.filter { it.at.toDay() == t }
            return Today(d.filter { it.deal.kind == DealKind.SALE }.sumOf { it.deal.amountPaise }, d.filter { it.deal.kind == DealKind.PURCHASE }.sumOf { it.deal.amountPaise },
                l.filter { it.note.startsWith("Money received") }.sumOf { -it.amountPaise }, l.filter { it.note.startsWith("Money paid") || it.note.startsWith("Paid bill") }.sumOf { it.amountPaise },
                d.filter { it.deal.kind == DealKind.SAUDA }.sumOf { it.deal.amountPaise }, d.filter { it.deal.kind == DealKind.SAUDA }.sumOf { it.deal.allDalali })
        }
    }
}
