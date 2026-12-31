package com.axiom.gaddi.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.axiom.gaddi.rules.DalaliPer
import com.axiom.gaddi.rules.MandiUnit
import com.axiom.gaddi.rules.Quality
import com.axiom.gaddi.rules.ReminderStep
import com.axiom.gaddi.rules.Rule
import com.axiom.gaddi.rules.Tongue

enum class PartyType(val label: String) { BUYER("Buyer"), SUPPLIER("Supplier"), BROKER("Broker") }
enum class InboxKind(val label: String) { ORDER("Order"), PRICE_LIST("Price list"), BILL("Bill"), ACCOUNT_CHANGE("New account message"), OTHER("Message") }
enum class InboxStatus(val label: String) { NEW("New"), DONE("Done") }
/** SAUDA: a broker joins a buyer and a seller. The goods and their money never pass through the broker, only the dalali does. */
enum class DealKind { SALE, PURCHASE, SAUDA }
/** Who pays the broker. */ enum class DalaliFrom(val label: String) { BOTH("Both"), BUYER("Buyer"), SELLER("Seller") }
enum class ClaimStatus { OPEN, VERIFIED, REJECTED }
enum class BillStatus(val label: String) { OPEN("To check"), APPROVED("Approved"), HANDED_OFF("Payment pending"), PAID("Paid"), REJECTED("Rejected") }
enum class PayEvent { APPROVED, HANDED_OFF, PAID, NOT_PAID }

@Entity data class Business(@PrimaryKey val id: Int = 1, val name: String, val owner: String, val role: String, val maxOverdueDays: Int = 30,
    val upiId: String? = null, val gstin: String? = null, val minMarginBp: Int? = null, val dalaliBp: Int? = null,
    val weeklyBudgetPaise: Long? = null, val weeklyFixedPaise: Long? = null, val cashPaise: Long? = null, val cashAt: Long? = null,
    /** Rent, power and other costs that cannot wait. weeklyFixedPaise is the wage reserve. */ val essentialPaise: Long? = null, /** Collections the owner expects. Shown, never counted as cash. */ val expectedPaise: Long? = null, val expectedDay: Long? = null,
    @ColumnInfo(defaultValue = "4") val frequentDeals: Int = 4, @ColumnInfo(defaultValue = "200") val tierGapPaise: Long = 200,
    val address: String? = null, /** Where buyers pay, printed on invoices. */ val bank: String? = null,
    @ColumnInfo(defaultValue = "PERCENT") val dalaliPer: DalaliPer = DalaliPer.PERCENT, /** For each bag or quintal. A percentage stays in dalaliBp. */ val dalaliPaise: Long? = null, @ColumnInfo(defaultValue = "0") val dalaliGstBp: Int = 0) {
    val isBroker get() = role == "Broker"; val isBoth get() = role == "Both"
    val dalaliValue get() = if (dalaliPer == DalaliPer.PERCENT) dalaliBp?.toLong() else dalaliPaise
}

@Entity(indices = [Index("name")])
data class Party(
    @PrimaryKey val id: String, val name: String, val type: PartyType, val phone: String?,
    /** When the phone number was saved. A number added after an account-change request cannot verify it. */
    val phoneSavedAt: Long?, val aliases: String = "", val creditLimitPaise: Long? = null, val createdAt: Long,
    @ColumnInfo(defaultValue = "HI") val lang: Tongue = Tongue.HI, val gstin: String? = null, val address: String? = null,
)

@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId")])
data class BankAccount(@PrimaryKey val id: String, val partyId: String, val accountNo: String, val ifsc: String?, val savedAt: Long, val active: Boolean, val how: String)

@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId")])
data class AccountClaim(
    @PrimaryKey val id: String, val partyId: String, val accountNo: String, val ifsc: String?, val source: String,
    val status: ClaimStatus, val createdAt: Long, val calledAt: Long? = null, val resolvedAt: Long? = null,
)

@Entity data class Item(@PrimaryKey val id: String, val name: String, val aliases: String = "", val bagGrams: Long? = null,
    val lowGrams: Long? = null, @ColumnInfo(defaultValue = "0") val gstBp: Int = 0, val hsn: String? = null)

@Entity(indices = [Index("status", "createdAt")])
data class InboxItem(
    @PrimaryKey val id: String, val kind: InboxKind, val text: String, val source: String, val photo: String? = null,
    val createdAt: Long, val status: InboxStatus = InboxStatus.NEW, val linkedId: String? = null, val audio: String? = null,
)

@Entity(
    foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"]), ForeignKey(Item::class, ["id"], ["itemId"])],
    indices = [Index("partyId", "createdAt"), Index("itemId"), Index("slipNo", unique = true), Index("actionId", unique = true), Index("slipId")],
)
data class Deal(
    @PrimaryKey val id: String, val slipNo: String, val kind: DealKind, val partyId: String, val itemId: String,
    val qtyMilli: Long, val unit: MandiUnit, val ratePaise: Long, val rateUnit: MandiUnit, val bagGrams: Long?, val amountPaise: Long,
    val creditNote: String?, val inboxId: String?, val createdAt: Long,
    /** Made once per form, so a double tap cannot save the deal twice. */
    val actionId: String,
    val dueDay: Long? = null, val deliverDay: Long? = null, /** What these goods cost, for the margin. */ val costPaise: Long? = null,
    val photo: String? = null, val brokerId: String? = null, val dalaliPaise: Long? = null,
    /** Set once when the owner cancels a wrong deal. The deal and its khata lines stay; an opposite line clears them. */ val cancelledAt: Long? = null,
    /** Only for a sauda, where partyId is the buyer and dalaliPaise is the buyer's dalali. */ val sellerId: String? = null, val sellerDalaliPaise: Long? = null,
    /** A slip with several goods is one row for each. The first is the slip itself; the others point to it here. */ val slipId: String? = null,
    /** Freight, hamali or packing for the whole slip, kept on its first row. */ val chargesPaise: Long? = null, val chargesNote: String? = null,
) { val allDalali get() = (dalaliPaise ?: 0) + (sellerDalaliPaise ?: 0); val slip get() = slipId ?: id }

enum class DealStep(val label: String) { PACKED("Packed"), ON_WAY("On the way"), DELIVERED("Delivered"), REPLY("Buyer reply attached by owner"), COMPLAINT("Complaint"), DALALI("Dalali settled"), SETTLED("Seller got paid") }
/** What happened to a deal after it was made. Rows are only ever added. */
@Entity(foreignKeys = [ForeignKey(Deal::class, ["id"], ["dealId"])], indices = [Index("dealId", "at")])
data class DealEvent(@PrimaryKey val id: String, val dealId: String, val step: DealStep, val note: String, val photo: String?, val at: Long)

@Entity(foreignKeys = [ForeignKey(Deal::class, ["id"], ["dealId"])], indices = [Index("dealId"), Index("actionId", unique = true)])
data class GoodsReturn(@PrimaryKey val id: String, val dealId: String, val qtyMilli: Long, val amountPaise: Long, val note: String, val at: Long, val actionId: String)

@Entity(foreignKeys = [ForeignKey(Item::class, ["id"], ["itemId"])], indices = [Index("itemId")])
data class StockCount(@PrimaryKey val id: String, val itemId: String, /** Added to or taken from stock by hand. */ val grams: Long, val note: String, val at: Long)

enum class OrderStatus { OPEN, DONE, CANCELLED }
/** Something a buyer wants that is not a deal yet. "Aaj kya kharidna hai" adds these up. */
@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"]), ForeignKey(Item::class, ["id"], ["itemId"])], indices = [Index("partyId"), Index("itemId"), Index("status")])
data class BuyerOrder(@PrimaryKey val id: String, val partyId: String, val itemId: String, val qtyMilli: Long, val unit: MandiUnit, val bagGrams: Long?, val wantedDay: Long?, val inboxId: String?, val status: OrderStatus, val createdAt: Long)

enum class RateChoice(val label: String) { KEEP("Keep"), RAISE("Raise"), LOWER("Lower"), TYPED("Typed") }
@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId"), Index("inboxId")])
data class ReplyDraft(@PrimaryKey val id: String, val inboxId: String?, val partyId: String, val text: String, val ratePaise: Long, val choice: RateChoice, /** Text or voice. GallaPay opens the share screen; it cannot see whether it was sent. */ val channel: String, val at: Long)

@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId", "at")])
data class ReminderLog(@PrimaryKey val id: String, val partyId: String, val step: ReminderStep, val duePaise: Long, /** The oldest unpaid sale when it was shared. A new one starts the steps again. */ val forDealId: String, val channel: String, val at: Long)

/** The owner's own selling rate for the day. */
@Entity(foreignKeys = [ForeignKey(Item::class, ["id"], ["itemId"])], indices = [Index("itemId", "day", unique = true)])
data class OwnRate(@PrimaryKey val id: String, val itemId: String, val ratePaise: Long, val unit: MandiUnit, val day: Long)

@Entity(foreignKeys = [ForeignKey(Deal::class, ["id"], ["dealId"])], indices = [Index("dealId", unique = true), Index("no", unique = true)])
data class Invoice(@PrimaryKey val id: String, val no: String, val dealId: String, val taxablePaise: Long, val cgstPaise: Long, val sgstPaise: Long, val igstPaise: Long, val gstBp: Int, val at: Long)

/** One line of an invoice as it was printed, so a later change to the goods list cannot change it. */
@Entity(foreignKeys = [ForeignKey(Invoice::class, ["id"], ["invoiceId"])], indices = [Index("invoiceId")])
data class InvoiceLine(@PrimaryKey val id: String, val invoiceId: String, val name: String, val hsn: String?, val qty: String, val rate: String, val taxablePaise: Long, val gstBp: Int, val cgstPaise: Long, val sgstPaise: Long, val igstPaise: Long)

/** A broker's bill for dalali. */
@Entity(foreignKeys = [ForeignKey(Party::class, ["id"], ["partyId"])], indices = [Index("partyId"), Index("no", unique = true)])
data class DalaliBill(@PrimaryKey val id: String, val no: String, val partyId: String, val taxablePaise: Long, val cgstPaise: Long, val sgstPaise: Long, val igstPaise: Long, val gstBp: Int, /** The saude on it, by id. One sauda is never billed twice to the same party. */ val covers: String, val at: Long) { val deals get() = covers.split(",") }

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
    val dueDay: Long? = null,
    val itemId: String? = null, val upiId: String? = null, /** Tax and charges inside the total. */ val chargesPaise: Long? = null, /** Fingerprint of the photo or message, to catch the same paper twice. */ val docHash: String? = null,
    /** The owner chose to pay the worked-out amount. */ val correctedPaise: Long? = null, /** The owner chose to pay only this much now. */ val partPaise: Long? = null,
    @ColumnInfo(defaultValue = "0") val paidPaise: Long = 0, /** What the owner asked the munim to find out. */ val ask: String? = null,
) { val payablePaise get() = correctedPaise ?: amountPaise; val leftPaise get() = payablePaise - paidPaise; /** What an approval given now would cover. */ val nowPaise get() = partPaise ?: leftPaise }

@Entity(foreignKeys = [ForeignKey(Bill::class, ["id"], ["billId"])], indices = [Index("billId", "rule", "relatedId", unique = true)])
data class BillException(@PrimaryKey val id: String, val billId: String, val rule: Rule, val relatedId: String, val warning: String, val reason: String, val at: Long)

@Entity(foreignKeys = [ForeignKey(Bill::class, ["id"], ["billId"])], indices = [Index("billId")])
data class PaymentEvent(@PrimaryKey val id: String, val billId: String, val event: PayEvent, val amountPaise: Long, val accountNo: String, val at: Long, val ref: String? = null)

/** What was read automatically, how sure the reader was, and whether a person changed it. */
@Entity(primaryKeys = ["recordId", "field"])
data class ReadField(val recordId: String, val field: String, val readValue: String, val source: String, val sure: String, val finalValue: String, val corrected: Boolean)

@Entity(indices = [Index("at")])
data class AuditEntry(@PrimaryKey(autoGenerate = true) val seq: Long = 0, val at: Long, val text: String, val refId: String?, /** The munim who did it. Empty for the owner. */ @ColumnInfo(defaultValue = "") val by: String = "")
