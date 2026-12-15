package com.axiom.gaddi.data

import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

data class PartyBalance(@Embedded val party: Party, val balancePaise: Long)
data class DealRow(@Embedded val deal: Deal, val partyName: String, val itemName: String)
data class BillRow(@Embedded val bill: Bill, val supplierName: String?)

private const val DEAL = "SELECT d.*, p.name AS partyName, i.name AS itemName FROM Deal d JOIN Party p ON p.id = d.partyId JOIN Item i ON i.id = d.itemId"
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
    @Query("UPDATE InboxItem SET kind = :kind WHERE id = :id") suspend fun setKind(id: String, kind: InboxKind)
    @Query("UPDATE InboxItem SET status = 'DONE', linkedId = :linked WHERE id = :id") suspend fun inboxDone(id: String, linked: String?)

    @Query("$DEAL WHERE d.partyId = :partyId ORDER BY d.createdAt DESC") fun dealsOf(partyId: String): Flow<List<DealRow>>
    @Query("$DEAL WHERE d.id = :id") fun deal(id: String): Flow<DealRow?>
    @Query("$DEAL WHERE d.kind = 'PURCHASE' AND d.partyId = :supplier ORDER BY d.createdAt DESC") suspend fun purchasesNow(supplier: String): List<DealRow>
    @Query("$DEAL ORDER BY d.createdAt DESC LIMIT 5") fun recentDeals(): Flow<List<DealRow>>
    @Query("$DEAL WHERE d.partyId = :party AND d.itemId = :item AND d.kind = :kind ORDER BY d.createdAt DESC LIMIT 1") suspend fun lastDeal(party: String, item: String, kind: DealKind): DealRow?
    @Query("SELECT * FROM Deal WHERE id = :id") suspend fun dealNow(id: String): Deal?
    @Query("SELECT * FROM Deal WHERE actionId = :a") suspend fun dealByAction(a: String): Deal?
    @Query("SELECT COUNT(*) FROM Deal WHERE kind = :kind") suspend fun dealCount(kind: DealKind): Int
    @Query("SELECT COUNT(*) FROM Deal WHERE kind = 'PURCHASE' AND partyId = :supplier AND createdAt >= :since") suspend fun purchasesSince(supplier: String, since: Long): Int
    @Insert suspend fun add(d: Deal)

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
    @Insert suspend fun add(p: PaymentEvent)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addFields(f: List<ReadField>)
    @Query("SELECT * FROM ReadField WHERE recordId = :id") fun fields(id: String): Flow<List<ReadField>>
    @Query("SELECT * FROM AuditEntry ORDER BY seq DESC") fun audit(): Flow<List<AuditEntry>>
    @Query("SELECT * FROM AuditEntry WHERE refId = :ref ORDER BY seq") fun auditOf(ref: String): Flow<List<AuditEntry>>
    @Insert suspend fun add(a: AuditEntry)

    /** Fires whenever anything a bill decision depends on changes. */
    @Query("SELECT (SELECT COUNT(*) FROM Bill) + (SELECT COUNT(*) FROM BillException) + (SELECT COUNT(*) FROM BankAccount) + (SELECT COUNT(*) FROM AccountClaim) + (SELECT COUNT(*) FROM Deal) + (SELECT COUNT(*) FROM Party)")
    fun billInputs(): Flow<Int>
}

@Database(
    version = 1, exportSchema = true,
    entities = [Business::class, Party::class, BankAccount::class, AccountClaim::class, Item::class, InboxItem::class, Deal::class, LedgerEntry::class, Quote::class,
        QualityRating::class, Bill::class, BillException::class, PaymentEvent::class, ReadField::class, AuditEntry::class],
)
abstract class GaddiDb : RoomDatabase() {
    abstract fun dao(): GaddiDao

    companion object {
        /** The database itself refuses edits to money history, so no screen or bug can rewrite it. */
        val appendOnly = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                for (t in listOf("LedgerEntry", "PaymentEvent", "AuditEntry", "BillException")) for (op in listOf("UPDATE", "DELETE")) {
                    db.execSQL("CREATE TRIGGER ${t}_no_$op BEFORE $op ON $t BEGIN SELECT RAISE(ABORT, '$t is append-only'); END")
                }
            }
        }
    }
}
