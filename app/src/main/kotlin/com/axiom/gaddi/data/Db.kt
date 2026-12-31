package com.axiom.gaddi.data

import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

data class PartyBalance(@Embedded val party: Party, val balancePaise: Long)
data class DealRow(@Embedded val deal: Deal, val partyName: String, val itemName: String, val sellerName: String? = null)
/** One row for each slip, whatever number of goods it has. The figures are the whole slip's. */
fun List<DealRow>.slips(): List<DealRow> { val more = groupBy { it.deal.slip }; return filter { it.deal.slipId == null }.map { r -> val all = more.getValue(r.deal.id).sortedBy { it.deal.slipId != null }; val fees = r.deal.chargesPaise ?: 0
    if (all.size == 1 && fees == 0L) r else r.copy(itemName = r.itemName + if (all.size > 1) " +${all.size - 1} more" else "", deal = r.deal.copy(amountPaise = all.sumOf { it.deal.amountPaise } + fees,
        dalaliPaise = all.mapNotNull { it.deal.dalaliPaise }.let { if (it.isEmpty()) null else it.sum() }, sellerDalaliPaise = all.mapNotNull { it.deal.sellerDalaliPaise }.let { if (it.isEmpty()) null else it.sum() })) } }
data class BillRow(@Embedded val bill: Bill, val supplierName: String?)

private const val DEAL = "SELECT d.*, p.name AS partyName, i.name AS itemName, s.name AS sellerName FROM Deal d JOIN Party p ON p.id = d.partyId JOIN Item i ON i.id = d.itemId LEFT JOIN Party s ON s.id = d.sellerId"
private const val BALANCE = "SELECT p.*, COALESCE((SELECT SUM(amountPaise) FROM LedgerEntry l WHERE l.partyId = p.id), 0) AS balancePaise FROM Party p"

@Dao
interface GaddiDao {
    @Query("SELECT * FROM Business WHERE id = 1") fun business(): Flow<Business?>
    @Query("SELECT * FROM Business WHERE id = 1") suspend fun businessNow(): Business?
    @Upsert suspend fun save(b: Business)

    @Query("$BALANCE ORDER BY p.name COLLATE NOCASE") fun parties(): Flow<List<PartyBalance>>
    @Query("$BALANCE WHERE p.id = :id") fun party(id: String): Flow<PartyBalance?>
    @Query("SELECT * FROM Party") suspend fun partiesNow(): List<Party>
    @Query("SELECT * FROM Party WHERE id = :id") suspend fun partyNow(id: String): Party?
    @Upsert suspend fun save(p: Party)

    @Query("SELECT * FROM BankAccount WHERE partyId = :id AND active = 1 LIMIT 1") suspend fun accountNow(id: String): BankAccount?
    @Query("SELECT * FROM BankAccount WHERE partyId = :id ORDER BY savedAt DESC") fun accounts(id: String): Flow<List<BankAccount>>
    @Query("UPDATE BankAccount SET active = 0 WHERE partyId = :id") suspend fun retireAccounts(id: String)
    @Insert suspend fun add(a: BankAccount)
    @Query("SELECT * FROM AccountClaim WHERE partyId = :id AND status = 'OPEN' ORDER BY createdAt DESC") suspend fun openClaims(id: String): List<AccountClaim>
    @Query("SELECT * FROM AccountClaim WHERE partyId = :id ORDER BY createdAt DESC") fun claims(id: String): Flow<List<AccountClaim>>
    @Query("SELECT * FROM AccountClaim WHERE status = 'OPEN'") fun allOpenClaims(): Flow<List<AccountClaim>>
    @Query("SELECT * FROM AccountClaim WHERE id = :id") suspend fun claimNow(id: String): AccountClaim?
    @Insert suspend fun add(c: AccountClaim)
    @Update suspend fun update(c: AccountClaim)

    @Query("SELECT * FROM Item ORDER BY name COLLATE NOCASE") fun items(): Flow<List<Item>>
    @Query("SELECT * FROM Item") suspend fun itemsNow(): List<Item>
    @Query("SELECT * FROM Item WHERE id = :id") suspend fun itemNow(id: String): Item?
    @Upsert suspend fun save(i: Item)

    @Query("SELECT * FROM InboxItem ORDER BY createdAt DESC") fun inbox(): Flow<List<InboxItem>>
    @Query("SELECT * FROM InboxItem WHERE id = :id") suspend fun inboxNow(id: String): InboxItem?
    @Insert suspend fun add(i: InboxItem)
    @Query("UPDATE InboxItem SET text = :text, kind = :kind WHERE id = :id") suspend fun setText(id: String, text: String, kind: InboxKind)
    @Query("UPDATE InboxItem SET kind = :kind WHERE id = :id") suspend fun setKind(id: String, kind: InboxKind)
    @Query("UPDATE InboxItem SET status = 'DONE', linkedId = :linked WHERE id = :id") suspend fun inboxDone(id: String, linked: String?)

    @Query("$DEAL WHERE d.partyId = :partyId OR d.sellerId = :partyId ORDER BY d.createdAt DESC") fun dealsOf(partyId: String): Flow<List<DealRow>>
    @Query("$DEAL WHERE d.id = :id") fun deal(id: String): Flow<DealRow?>
    @Query("$DEAL WHERE d.kind = 'PURCHASE' AND d.partyId = :supplier AND d.cancelledAt IS NULL ORDER BY d.createdAt DESC") suspend fun purchasesNow(supplier: String): List<DealRow>
    @Query("$DEAL WHERE d.partyId = :party AND d.itemId = :item AND d.kind = :kind AND d.cancelledAt IS NULL ORDER BY d.createdAt DESC LIMIT 1") suspend fun lastDeal(party: String, item: String, kind: DealKind): DealRow?
    @Query("SELECT * FROM Deal WHERE id = :id") suspend fun dealNow(id: String): Deal?
    @Query("SELECT * FROM Deal WHERE actionId = :a") suspend fun dealByAction(a: String): Deal?
    /** Every goods line of a slip, the slip's own row first. */
    @Query("$DEAL WHERE d.id = :slip OR d.slipId = :slip ORDER BY d.slipId IS NOT NULL, d.rowid") fun lines(slip: String): Flow<List<DealRow>>
    @Query("SELECT * FROM Deal WHERE id = :slip OR slipId = :slip ORDER BY slipId IS NOT NULL, rowid") suspend fun linesNow(slip: String): List<Deal>
    @Query("SELECT COUNT(*) FROM Deal WHERE slipId IS NULL AND slipNo GLOB :like") suspend fun dealCount(like: String): Int
    @Query("SELECT COUNT(DISTINCT COALESCE(slipId, id)) FROM Deal WHERE ((kind = 'PURCHASE' AND partyId = :supplier) OR sellerId = :supplier) AND createdAt >= :since AND cancelledAt IS NULL") suspend fun purchasesSince(supplier: String, since: Long): Int
    @Insert suspend fun add(d: Deal)
    @Query("UPDATE Deal SET cancelledAt = :at WHERE (id = :id OR slipId = :id) AND cancelledAt IS NULL") suspend fun cancelDeal(id: String, at: Long): Int
    @Query("SELECT * FROM Bill WHERE dealId = :deal AND status != 'REJECTED' LIMIT 1") suspend fun billOn(deal: String): Bill?

    @Query("SELECT * FROM LedgerEntry WHERE partyId = :id ORDER BY at DESC, rowid DESC") fun ledger(id: String): Flow<List<LedgerEntry>>
    @Query("SELECT * FROM LedgerEntry WHERE partyId = :id ORDER BY at, rowid") suspend fun ledgerNow(id: String): List<LedgerEntry>
    @Query("SELECT COUNT(*) FROM LedgerEntry WHERE actionId = :a") suspend fun ledgerHas(a: String): Int
    @Insert suspend fun add(e: LedgerEntry)

    @Query("SELECT * FROM Quote WHERE itemId = :item AND day = :day") fun quotes(item: String, day: Long): Flow<List<Quote>>
    @Query("SELECT DISTINCT itemId FROM Quote WHERE day = :day") fun quotedItems(day: Long): Flow<List<String>>
    @Query("SELECT * FROM Quote WHERE supplierId = :s ORDER BY day DESC LIMIT 10") fun quotesOf(s: String): Flow<List<Quote>>
    @Query("DELETE FROM Quote WHERE supplierId = :s AND itemId = :i AND day = :day") suspend fun clearQuote(s: String, i: String, day: Long)
    @Insert suspend fun add(q: Quote)
    @Query("SELECT * FROM QualityRating WHERE supplierId = :s ORDER BY at DESC") suspend fun qualityNow(s: String): List<QualityRating>
    @Query("SELECT * FROM QualityRating WHERE supplierId = :s ORDER BY at DESC") fun quality(s: String): Flow<List<QualityRating>>
    @Upsert suspend fun save(q: QualityRating)
    @Query("SELECT * FROM QualityRating WHERE dealId = :d") suspend fun ratingOf(d: String): QualityRating?

    @Query("SELECT b.*, p.name AS supplierName FROM Bill b LEFT JOIN Party p ON p.id = b.supplierId ORDER BY b.createdAt DESC") fun bills(): Flow<List<BillRow>>
    @Query("SELECT * FROM Bill WHERE id = :id") fun bill(id: String): Flow<Bill?>
    @Query("SELECT * FROM Bill WHERE id = :id") suspend fun billNow(id: String): Bill?
    @Query("SELECT * FROM Bill WHERE actionId = :a") suspend fun billByAction(a: String): Bill?
    /** Only bills recorded before this one, so a blocked copy never blocks the original. */
    @Query("SELECT * FROM Bill WHERE supplierId = :s AND status != 'REJECTED' AND rowid < COALESCE((SELECT rowid FROM Bill WHERE id = :id), 9223372036854775807)") suspend fun earlierBills(s: String, id: String): List<Bill>
    @Insert suspend fun add(b: Bill)
    @Update suspend fun update(b: Bill)
    @Query("SELECT * FROM BillException WHERE billId = :id") suspend fun exceptions(id: String): List<BillException>
    @Insert suspend fun add(e: BillException)
    @Query("SELECT * FROM PaymentEvent WHERE billId = :id ORDER BY at") fun payments(id: String): Flow<List<PaymentEvent>>
    @Query("SELECT * FROM BankAccount WHERE active = 1") fun activeAccounts(): Flow<List<BankAccount>>
    @Insert suspend fun add(p: PaymentEvent)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addFields(f: List<ReadField>)
    @Query("SELECT * FROM ReadField WHERE recordId = :id") fun fields(id: String): Flow<List<ReadField>>
    @Query("SELECT * FROM AuditEntry ORDER BY seq DESC") fun audit(): Flow<List<AuditEntry>>
    @Query("SELECT * FROM AuditEntry WHERE refId = :ref ORDER BY seq") fun auditOf(ref: String): Flow<List<AuditEntry>>
    @Insert suspend fun add(a: AuditEntry)

    /** Deals that count. Cancelled ones are seen only on their own page and the party's. */
    @Query("$DEAL WHERE d.cancelledAt IS NULL ORDER BY d.createdAt DESC") fun deals(): Flow<List<DealRow>>
    @Query("SELECT * FROM DealEvent ORDER BY at") fun events(): Flow<List<DealEvent>>
    @Query("SELECT * FROM DealEvent WHERE dealId = :id ORDER BY at") fun eventsOf(id: String): Flow<List<DealEvent>>
    @Query("SELECT * FROM DealEvent WHERE dealId = :id") suspend fun eventsNow(id: String): List<DealEvent>
    @Insert suspend fun add(e: DealEvent)
    @Query("SELECT * FROM GoodsReturn") fun returns(): Flow<List<GoodsReturn>>
    @Query("SELECT r.* FROM GoodsReturn r JOIN Deal d ON d.id = r.dealId WHERE d.id = :id OR d.slipId = :id ORDER BY r.at") fun returnsOf(id: String): Flow<List<GoodsReturn>>
    @Query("SELECT r.* FROM GoodsReturn r JOIN Deal d ON d.id = r.dealId WHERE d.id = :id OR d.slipId = :id") suspend fun returnsNow(id: String): List<GoodsReturn>
    @Query("SELECT COUNT(*) FROM GoodsReturn WHERE actionId = :a") suspend fun returnHas(a: String): Int
    @Insert suspend fun add(r: GoodsReturn)
    @Query("SELECT * FROM StockCount ORDER BY at DESC") fun counts(): Flow<List<StockCount>>
    @Insert suspend fun add(s: StockCount)
    @Query("SELECT * FROM QualityRating") fun ratings(): Flow<List<QualityRating>>
    @Query("SELECT * FROM BuyerOrder ORDER BY createdAt DESC") fun orders(): Flow<List<BuyerOrder>>
    @Query("UPDATE BuyerOrder SET status = :s WHERE id = :id AND status = 'OPEN'") suspend fun close(id: String, s: OrderStatus): Int
    @Query("SELECT * FROM BuyerOrder WHERE id = :id") suspend fun orderNow(id: String): BuyerOrder?
    @Insert suspend fun add(o: BuyerOrder)
    @Insert suspend fun add(r: ReplyDraft)
    @Query("SELECT * FROM Bill WHERE status IN ('OPEN','APPROVED','HANDED_OFF')") suspend fun unpaidNow(): List<Bill>
    @Query("SELECT * FROM ReminderLog ORDER BY at DESC") fun reminders(): Flow<List<ReminderLog>>
    @Insert suspend fun add(r: ReminderLog)
    @Query("SELECT * FROM OwnRate WHERE day = :day") fun ownRates(day: Long): Flow<List<OwnRate>>
    @Query("SELECT * FROM OwnRate WHERE itemId = :i ORDER BY day DESC LIMIT 1") suspend fun ownRateNow(i: String): OwnRate?
    @Query("DELETE FROM OwnRate WHERE itemId = :i AND day = :day") suspend fun clearOwnRate(i: String, day: Long)
    @Insert suspend fun add(r: OwnRate)
    @Query("SELECT * FROM Invoice WHERE dealId = :d") fun invoice(d: String): Flow<Invoice?>
    @Query("SELECT * FROM Invoice WHERE dealId = :d") suspend fun invoiceNow(d: String): Invoice?
    @Query("SELECT COUNT(*) FROM Invoice WHERE no GLOB :like") suspend fun invoiceCount(like: String): Int
    @Insert suspend fun add(i: Invoice)
    @Insert suspend fun add(l: InvoiceLine)
    @Query("SELECT * FROM InvoiceLine WHERE invoiceId = :id ORDER BY rowid") suspend fun invoiceLines(id: String): List<InvoiceLine>
    @Query("SELECT * FROM InvoiceLine ORDER BY rowid") suspend fun allInvoiceLines(): List<InvoiceLine>
    @Query("SELECT * FROM Invoice ORDER BY at") suspend fun invoicesNow(): List<Invoice>
    @Insert suspend fun add(b: DalaliBill)
    @Query("SELECT * FROM DalaliBill ORDER BY at DESC") fun dalaliBills(): Flow<List<DalaliBill>>
    @Query("SELECT * FROM DalaliBill WHERE partyId = :p ORDER BY at DESC") suspend fun dalaliBillsOf(p: String): List<DalaliBill>
    @Query("SELECT COUNT(*) FROM DalaliBill") suspend fun dalaliBillCount(): Int
    @Query("SELECT * FROM LedgerEntry ORDER BY at, rowid") fun allLedger(): Flow<List<LedgerEntry>>
    @Query("SELECT * FROM Quote WHERE day = :day") fun quotesToday(day: Long): Flow<List<Quote>>
    /** Money that has left for supplier bills since a moment. */
    @Query("SELECT COALESCE(SUM(amountPaise), 0) FROM PaymentEvent WHERE event = 'PAID' AND at >= :since") suspend fun paidSince(since: Long): Long
    /** Approved or handed-off bills that are not marked paid yet also use up the week's budget. */
    @Query("SELECT COALESCE(SUM(COALESCE(partPaise, COALESCE(correctedPaise, amountPaise) - paidPaise)), 0) FROM Bill WHERE status IN ('APPROVED','HANDED_OFF') AND id != :except") suspend fun committed(except: String): Long

    /** Money typed into the khata by hand since a moment: received counts up, paid counts down. */
    @Query("SELECT COALESCE(-SUM(amountPaise), 0) FROM LedgerEntry WHERE at >= :since AND (note LIKE 'Money received%' OR note LIKE 'Money paid%')") suspend fun movedSince(since: Long): Long
    @Query("SELECT * FROM PaymentEvent WHERE event = 'PAID' AND billId = :id ORDER BY at DESC LIMIT 1") suspend fun lastPaid(id: String): PaymentEvent?
    @Query("SELECT * FROM PaymentEvent ORDER BY at DESC, rowid DESC") fun allPayments(): Flow<List<PaymentEvent>>
    /** Fires whenever anything a bill decision depends on changes. */
    @Query("SELECT (SELECT COUNT(*) FROM Bill) + (SELECT COUNT(*) FROM BillException) + (SELECT COUNT(*) FROM BankAccount) + (SELECT COUNT(*) FROM AccountClaim) + (SELECT COUNT(*) FROM Deal) + (SELECT COUNT(*) FROM Party) + (SELECT COUNT(*) FROM GoodsReturn) + (SELECT COUNT(*) FROM PaymentEvent) + (SELECT COUNT(*) FROM AccountClaim WHERE status != 'OPEN') + (SELECT COUNT(*) FROM LedgerEntry) + (SELECT COUNT(*) FROM InboxItem) + COALESCE((SELECT SUM(LENGTH(COALESCE(weeklyBudgetPaise,'')||COALESCE(cashPaise,'')||COALESCE(weeklyFixedPaise,''))) FROM Business), 0)")
    fun billInputs(): Flow<Int>
}

@Database(
    version = GaddiDb.VERSION, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7)],
    entities = [Business::class, Party::class, BankAccount::class, AccountClaim::class, Item::class, InboxItem::class, Deal::class, LedgerEntry::class, Quote::class,
        QualityRating::class, Bill::class, BillException::class, PaymentEvent::class, ReadField::class, AuditEntry::class,
        DealEvent::class, GoodsReturn::class, StockCount::class, BuyerOrder::class, ReplyDraft::class, ReminderLog::class, OwnRate::class, Invoice::class, InvoiceLine::class, DalaliBill::class],
)
abstract class GaddiDb : RoomDatabase() {
    abstract fun dao(): GaddiDao

    companion object {
        const val VERSION = 7
        /** The database itself refuses edits to money history, so no screen or bug can rewrite it. */
        val appendOnly = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                for (t in listOf("LedgerEntry", "PaymentEvent", "AuditEntry", "BillException", "DealEvent", "GoodsReturn", "StockCount", "Invoice", "InvoiceLine", "DalaliBill", "ReminderLog")) for (op in listOf("UPDATE", "DELETE")) {
                    db.execSQL("CREATE TRIGGER IF NOT EXISTS ${t}_no_$op BEFORE $op ON $t BEGIN SELECT RAISE(ABORT, '$t is append-only'); END")
                }
            }
        }
    }
}
