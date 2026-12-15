package com.axiom.gaddi.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.axiom.gaddi.rules.MandiUnit
import com.axiom.gaddi.rules.Quality
import com.axiom.gaddi.rules.Rule

enum class PartyType(val label: String) { BUYER("Buyer"), SUPPLIER("Supplier"), BROKER("Broker") }
enum class InboxKind(val label: String) { ORDER("Order"), PRICE_LIST("Price list"), BILL("Bill"), ACCOUNT_CHANGE("New account message"), OTHER("Message") }
enum class InboxStatus(val label: String) { NEW("New"), DONE("Done") }
enum class DealKind { SALE, PURCHASE }
enum class ClaimStatus { OPEN, VERIFIED, REJECTED }
enum class BillStatus(val label: String) { OPEN("To check"), APPROVED("Approved"), HANDED_OFF("Sent to UPI app"), PAID("Paid"), REJECTED("Rejected") }
enum class PayEvent { APPROVED, HANDED_OFF, PAID, NOT_PAID }

@Entity data class Business(@PrimaryKey val id: Int = 1, val name: String, val owner: String, val role: String, val maxOverdueDays: Int = 30)

@Entity(indices = [Index("name")])
data class Party(
    @PrimaryKey val id: String, val name: String, val type: PartyType, val phone: String?,
    /** When the phone number was saved. A number added after an account-change request cannot verify it. */
    val phoneSavedAt: Long?, val aliases: String = "", val creditLimitPaise: Long? = null, val createdAt: Long,
)

@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId")])
data class BankAccount(@PrimaryKey val id: String, val partyId: String, val accountNo: String, val ifsc: String?, val savedAt: Long, val active: Boolean, val how: String)

@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId")])
data class AccountClaim(
    @PrimaryKey val id: String, val partyId: String, val accountNo: String, val ifsc: String?, val source: String,
    val status: ClaimStatus, val createdAt: Long, val calledAt: Long? = null, val resolvedAt: Long? = null,
)

@Entity data class Item(@PrimaryKey val id: String, val name: String, val aliases: String = "", val bagGrams: Long? = null)

@Entity(indices = [Index("status", "createdAt")])
data class InboxItem(
    @PrimaryKey val id: String, val kind: InboxKind, val text: String, val source: String, val photo: String? = null,
    val createdAt: Long, val status: InboxStatus = InboxStatus.NEW, val linkedId: String? = null,
)

@Entity(
    foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"]), ForeignKey(Item::class, ["id"], ["itemId"])],
    indices = [Index("partyId", "createdAt"), Index("itemId"), Index("slipNo", unique = true), Index("actionId", unique = true)],
)
data class Deal(
    @PrimaryKey val id: String, val slipNo: String, val kind: DealKind, val partyId: String, val itemId: String,
    val qtyMilli: Long, val unit: MandiUnit, val ratePaise: Long, val rateUnit: MandiUnit, val bagGrams: Long?, val amountPaise: Long,
    val creditNote: String?, val inboxId: String?, val createdAt: Long,
    /** Made once per form, so a double tap cannot save the deal twice. */
    val actionId: String,
)

/** Positive: they owe us more. Negative: they owe us less, or we owe them. Rows are never changed. */
@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId", "at"), Index("actionId", unique = true)])
data class LedgerEntry(@PrimaryKey val id: String, val partyId: String, val amountPaise: Long, val note: String, val refId: String?, val at: Long, val actionId: String)

@Entity(
    foreignKeys = [ForeignKey(Party::class, ["id"], ["supplierId"]), ForeignKey(Item::class, ["id"], ["itemId"])],
    indices = [Index("supplierId"), Index("itemId", "day"), Index("supplierId", "itemId", "day", unique = true)],
)
data class Quote(@PrimaryKey val id: String, val supplierId: String, val itemId: String, val ratePaise: Long, val unit: MandiUnit, val day: Long, val source: String)

@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["supplierId"]), ForeignKey(Deal::class, ["id"], ["dealId"])], indices = [Index("supplierId", "at"), Index("dealId", unique = true)])
data class QualityRating(@PrimaryKey val id: String, val supplierId: String, val dealId: String?, val rating: Quality, val at: Long)

@Entity(
    foreignKeys = [ForeignKey(Party::class, ["id"], ["supplierId"]), ForeignKey(Deal::class, ["id"], ["dealId"])],
    indices = [Index("supplierId", "billNo"), Index("dealId"), Index("actionId", unique = true)],
)
data class Bill(
    @PrimaryKey val id: String, val supplierId: String?, val billNo: String, val amountPaise: Long, val day: Long,
    val accountNo: String?, val ifsc: String?, val dealId: String?,
    val qtyMilli: Long? = null, val unit: MandiUnit? = null, val ratePaise: Long? = null, val rateUnit: MandiUnit? = null,
    val photo: String?, val inboxId: String?, val status: BillStatus, val createdAt: Long, val actionId: String,
)

@Entity(foreignKeys = [ForeignKey(Bill::class, ["id"], ["billId"])], indices = [Index("billId", "rule", "relatedId", unique = true)])
data class BillException(@PrimaryKey val id: String, val billId: String, val rule: Rule, val relatedId: String, val warning: String, val reason: String, val at: Long)

@Entity(foreignKeys = [ForeignKey(Bill::class, ["id"], ["billId"])], indices = [Index("billId")])
data class PaymentEvent(@PrimaryKey val id: String, val billId: String, val event: PayEvent, val amountPaise: Long, val accountNo: String, val at: Long)

/** What was read automatically, how sure the reader was, and whether a person changed it. */
@Entity(primaryKeys = ["recordId", "field"])
data class ReadField(val recordId: String, val field: String, val readValue: String, val source: String, val sure: String, val finalValue: String, val corrected: Boolean)

@Entity(indices = [Index("at")])
data class AuditEntry(@PrimaryKey(autoGenerate = true) val seq: Long = 0, val at: Long, val text: String, val refId: String?)
