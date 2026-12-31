package com.axiom.gaddi.data

import androidx.room.withTransaction
import com.axiom.gaddi.rules.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** The khata as tables for a computer, and people brought over from one. */
@Singleton
class Books @Inject constructor(private val db: GaddiDb, private val dao: GaddiDao, private val repo: Repo) {
    private val day = DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ENGLISH)
    private fun rs(p: Long?) = p?.let { BigDecimal(it).movePointLeft(2) }
    private fun on(at: Long) = at.toDay().format(day)
    private fun on(epoch: Long?, none: String = "") = epoch?.let { LocalDate.ofEpochDay(it).format(day) } ?: none

    /** [from] and [to] count for deals, entries and invoices. Balances are always today's. */
    suspend fun tables(from: LocalDate, to: LocalDate): List<Table> {
        repo.ownerOnly("take the khata out to a computer"); fun within(at: Long) = at.toDay() in from..to
        val rows = dao.deals().first().filter { within(it.deal.createdAt) }.sortedBy { it.deal.createdAt }; val people = dao.parties().first(); val name = people.associate { it.party.id to it.party }; val deals = dao.deals().first().associateBy { it.deal.id }
        val goods = rows.map { r -> val d = r.deal; listOf(on(d.createdAt), d.slipNo, when (d.kind) { DealKind.SALE -> "Sale"; DealKind.PURCHASE -> "Purchase"; DealKind.SAUDA -> "Sauda" }, r.partyName, r.sellerName.orEmpty(), r.itemName, d.qtyMilli.toBigDecimal().movePointLeft(3).stripTrailingZeros(), d.unit.label, rs(d.ratePaise), d.rateUnit.label, rs(d.amountPaise), rs(d.chargesPaise), rs(d.costPaise), rs(d.allDalali.takeIf { it > 0 }), on(d.dueDay)) }
        val entries = dao.allLedger().first().filter { within(it.at) }.map { l -> listOf(on(l.at), name[l.partyId]?.name.orEmpty(), l.note, rs(l.amountPaise.takeIf { it > 0 }), rs((-l.amountPaise).takeIf { it > 0 })) }
        val balances = people.map { p -> listOf(p.party.name, p.party.type.label, p.party.phone.orEmpty(), p.party.gstin.orEmpty(), rs(p.balancePaise.takeIf { it > 0 }), rs((-p.balancePaise).takeIf { it > 0 })) }
        val lines = dao.allInvoiceLines().groupBy { it.invoiceId }; val bills = dao.invoicesNow().filter { within(it.at) }.flatMap { v -> val buyer = name[deals[v.dealId]?.deal?.partyId]; lines[v.id].orEmpty().map { l -> listOf(v.no, on(v.at), buyer?.name.orEmpty(), buyer?.gstin.orEmpty(), l.name, l.hsn.orEmpty(), l.qty, rs(l.taxablePaise), BigDecimal(l.gstBp).movePointLeft(2), rs(l.cgstPaise), rs(l.sgstPaise), rs(l.igstPaise), rs(l.taxablePaise + l.cgstPaise + l.sgstPaise + l.igstPaise)) }
            .ifEmpty { listOf(listOf(v.no, on(v.at), buyer?.name.orEmpty(), buyer?.gstin.orEmpty(), deals[v.dealId]?.itemName.orEmpty(), "", "", rs(v.taxablePaise), BigDecimal(v.gstBp).movePointLeft(2), rs(v.cgstPaise), rs(v.sgstPaise), rs(v.igstPaise), rs(v.taxablePaise + v.cgstPaise + v.sgstPaise + v.igstPaise))) } }
        return listOf(Table("Balances", listOf("Name", "Type", "Phone", "GSTIN", "They owe you", "You owe them"), balances), Table("Deals", listOf("Date", "Slip", "Kind", "Party", "Seller", "Goods", "Quantity", "Unit", "Rate", "Rate per", "Amount", "Charges", "Cost", "Dalali", "Payment by"), goods),
            Table("Khata entries", listOf("Date", "Party", "Entry", "Debit", "Credit"), entries), Table("Invoices", listOf("Invoice", "Date", "Buyer", "Buyer GSTIN", "Goods", "HSN", "Quantity", "Taxable", "GST %", "CGST", "SGST", "IGST", "Total"), bills))
    }

    /** Adds only people who are not in the khata yet, so bringing the same list twice changes nothing. Returns how many, and who was already here. */
    suspend fun bring(people: List<Contact>): Pair<Int, List<String>> = db.withTransaction {
        repo.ownerOnly("bring in a list"); val here = dao.partiesNow().map { it.type.name to it.name.lowercase() }.toSet(); val (old, new) = people.partition { (it.type to it.name.lowercase()) in here }
        new.forEach { p -> repo.saveParty(null, p.name, PartyType.valueOf(p.type), p.phone, null, "", gstin = p.gstin, address = p.address, openingPaise = p.balancePaise) }
        repo.log("${new.size} people brought in from a list"); new.size to old.map { it.name }
    }
    /** Every khata line with the running balance after it, oldest first. */
    suspend fun statement(partyId: String): List<Pair<LedgerEntry, Long>> { var sum = 0L; return dao.ledgerNow(partyId).map { sum += it.amountPaise; it to sum } }
}
