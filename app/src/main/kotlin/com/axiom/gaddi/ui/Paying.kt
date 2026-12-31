package com.axiom.gaddi.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.*
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val typed: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M/yyyy")
private fun day(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().replace('-', '/').replace('.', '/'), typed) }.getOrNull()

data class BillForm(val supplier: Slot = Slot(), val no: Slot = Slot(), val amount: Slot = Slot(), val date: Slot = Slot(), val account: Slot = Slot(), val ifsc: String = "", val deal: String? = null,
    val qty: String = "", val unit: MandiUnit? = null, val rate: String = "", val rateUnit: MandiUnit? = null, val accountUnread: Boolean = false, val due: String = "", /** Printed on the bill, not in the khata yet. */ val newName: Slot = Slot(), val gstin: String? = null,
    val item: Slot = Slot(), val goodsSource: String = "", val charges: String = "", val upi: String = "") {
    val isNew get() = supplier.value.isEmpty() && newName.value.isNotBlank(); val slots get() = listOfNotNull(supplier, no, amount, date, account, newName.takeIf { isNew }, item) }

@HiltViewModel class BillEditVm @Inject constructor(val repo: Repo, saved: SavedStateHandle) : BaseVm() {
    private val inboxId = saved.get<String>("inbox"); private val action = newId()
    val parties = repo.dao.parties().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val items = repo.dao.items().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var original by mutableStateOf<InboxItem?>(null); private set
    var f by mutableStateOf(BillForm(date = Slot(today().format(typed)))); private set
    var deals by mutableStateOf<List<DealRow>>(emptyList()); private set
    /** Purchases another bill already covers. */ var billed by mutableStateOf<Set<String>>(emptySet()); private set
    init { viewModelScope.launch { inboxId?.let { repo.dao.inboxNow(it) }?.let { i ->
        original = i; val r = MandiReader.readBill(i.text, repo.knownSuppliers(), i.photo != null, i.photo?.let { p -> Papers.scanOf(p) ?: runCatching { Papers.scan(java.io.File(p)) }.getOrNull() }?.big.orEmpty(), repo.dao.businessNow()?.name.orEmpty())
        f = BillForm(r.supplier.slot { it }, r.billNo.slot { it }, r.amountPaise.slot(::plain), r.date.slot { it.format(typed) }.let { if (it.value.isEmpty()) Slot() else it }, r.accountNo.slot { it }, r.ifsc.value.orEmpty(), accountUnread = r.accountUnread, due = r.dueDate.value?.format(typed).orEmpty(), newName = r.printedName.slot { it }, gstin = r.gstin, charges = r.chargesPaise?.let(::plain).orEmpty(), upi = r.upi.orEmpty())
        // One goods line is compared with the deal. With several, only the total is, and the screen says so.
        MandiReader.readGoods(i.text, repo.knownItems()).singleOrNull()?.takeIf { it.unit != null && it.rateUnit != null }?.let { g -> f = f.copy(item = g.item.slot { it }, qty = Quantity.format(g.qtyMilli).replace(",", ""), unit = g.unit, rate = plain(g.ratePaise), rateUnit = g.rateUnit, goodsSource = g.source) }; match()
    } } }
    /** Spoken words fill only what was said; every filled line still goes past the owner. */
    fun hear(t: String) = act { val r = MandiReader.readBill(t, repo.knownSuppliers()); fun Slot.take(n: Slot) = if (n.heard.isEmpty()) this else hear(n.copy(sure = Sure.CHECK))
        check(listOf(r.supplier.value, r.billNo.value, r.amountPaise.value).any { it != null }) { "I could not find a bill in those words. Say the supplier, bill number and total." }
        f = f.copy(supplier = f.supplier.take(r.supplier.slot { it }), no = f.no.take(r.billNo.slot { it }), amount = f.amount.take(r.amountPaise.slot(::plain)), date = f.date.take(r.date.slot { it.format(typed) }), account = f.account.take(r.accountNo.slot { it })); match() }
    fun set(n: BillForm) { val again = n.supplier.value != f.supplier.value || n.amount.value != f.amount.value; f = n; if (again) viewModelScope.launch { match() } }
    /** Back from recording the purchase this bill is for. */ fun again() { viewModelScope.launch { match() } }
    /** Suggests the purchase whose total equals the bill, else the newest one. The owner can change it. */
    private suspend fun match() {
        deals = if (f.supplier.value.isEmpty()) emptyList() else repo.dao.purchasesNow(f.supplier.value).slips(); billed = repo.dao.bills().first().filter { it.bill.status != BillStatus.REJECTED }.mapNotNull { it.bill.dealId }.toSet()
        val free = deals.filter { it.deal.id !in billed }; val sum = Money.parse(f.amount.value)
        f = f.copy(deal = (free.firstOrNull { it.deal.amountPaise == sum } ?: free.firstOrNull() ?: deals.firstOrNull { it.deal.amountPaise == sum })?.deal?.id)
    }
    val ready get() = (f.supplier.value.isNotEmpty() || f.isNew) && f.no.value.isNotBlank() && (Money.parse(f.amount.value) ?: 0) > 0 && day(f.date.value) != null && f.slots.none { it.needsCheck } && lineOk && (f.due.isBlank() || day(f.due) != null) && (!f.accountUnread || f.account.value.isNotBlank())
    /** What still stops the checks, in the order it appears on the slip. */
    val missing get() = when { f.supplier.value.isEmpty() && !f.isNew -> "Choose the supplier."; f.no.value.isBlank() -> "Add the bill number."; day(f.date.value) == null -> "Add the bill date."; (Money.parse(f.amount.value) ?: 0) <= 0 -> "Add the amount."; !lineOk -> "Finish the quantity and rate, or clear both."; else -> null }
    private val lineOk get() = (f.qty.isBlank() && f.rate.isBlank()) || (Quantity.parse(f.qty) != null && f.unit != null && Money.parse(f.rate) != null && f.rateUnit != null)
    fun save(done: (String) -> Unit) = act {
        val line = f.qty.isNotBlank()
        val bill = Bill(newId(), f.supplier.value.ifEmpty { null }, f.no.value.trim(), Money.parse(f.amount.value)!!, day(f.date.value)!!.toEpochDay(), f.account.value.ifBlank { null }, f.ifsc.ifBlank { null }, f.deal,
            if (line) Quantity.parse(f.qty) else null, if (line) f.unit else null, if (line) Money.parse(f.rate) else null, if (line) f.rateUnit else null, original?.photo, inboxId, BillStatus.OPEN, nowMs(), action, day(f.due)?.toEpochDay(), itemId = f.item.value.ifEmpty { null }, upiId = f.upi.trim().ifEmpty { null }, chargesPaise = Money.parse(f.charges)?.takeIf { it > 0 })
        val read = listOfNotNull(if (f.isNew) f.newName.record("Supplier") else f.supplier.record("Supplier"), f.no.record("Bill number"), f.amount.record("Amount"), f.date.record("Date"), f.account.record("Account"), f.item.record("Goods"))
        done(if (f.isNew) repo.saveBillFromNew(bill, f.newName.value, f.gstin, read) else repo.saveBill(bill, read))
    }
}

@Composable fun BillEdit(saved: (String) -> Unit, open: (String) -> Unit, back: () -> Unit) {
    val vm: BillEditVm = hiltViewModel(); val f = vm.f; val parties by vm.parties.collectAsStateWithLifecycle(); var add by remember { mutableStateOf<String?>(null) }; val items by vm.items.collectAsStateWithLifecycle(); var edit by remember { mutableStateOf<String?>(null) }
    var say by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { vm.again() }
    Page("Check the bill", back, bottom = { Problem(vm.problem); if (f.slots.any { it.needsCheck }) Text("Check the marked lines first.", color = Ink.Warn, style = MaterialTheme.typography.bodySmall); vm.missing?.let { Soft(it) }; Main("Run the checks", enabled = vm.ready && !vm.busy) { vm.save(saved) } }) {
        if (vm.original == null) { if (say) Column(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(22.dp)).padding(16.dp)) { CompositionLocalProvider(LocalContentColor provides androidx.compose.ui.graphics.Color.White) { SpeakPanel("“Trader B ka bill number 101, total 27,450 rupaye”") { t, last -> if (last) vm.hear(t) } } } else Second("Speak the bill", icon = R.drawable.ic_mic) { say = true } }
        vm.original?.let { Original(it.text, it.photo, f.slots.filter { x -> x.value == x.heard }.map { x -> x.source }.filter { x -> x.length > 2 }.toSet()) }
        Parchi {
            SlipRow("Supplier", if (f.isNew) f.newName.value else parties.firstOrNull { it.party.id == f.supplier.value }?.party?.name, listOf(if (f.isNew) f.newName else f.supplier), { vm.set(f.copy(supplier = f.supplier.ok(), newName = f.newName.ok())) }) { edit = "who" }
            if (f.isNew) Soft("New supplier. GallaPay adds them when you run the checks.")
            SlipRow("Bill number", f.no.value.ifBlank { null }, listOf(f.no), { vm.set(f.copy(no = f.no.ok())) }) { edit = "no" }
            SlipRow("Bill date", day(f.date.value)?.format(dayFormat), listOf(f.date), { vm.set(f.copy(date = f.date.ok())) }) { edit = "date" }
            SlipRow("Pay by", day(f.due)?.let { dayWord(it.toEpochDay()) }, emptyList(), {}, "Not on the bill") { edit = "due" }
            SlipRow("Account", f.account.value.ifBlank { null }, listOf(f.account), { vm.set(f.copy(account = f.account.ok())) }, "Not on the bill") { edit = "account" }
            SlipRow("Goods", items.firstOrNull { it.id == f.item.value }?.name, listOf(f.item), { vm.set(f.copy(item = f.item.ok())) }, "Not on the bill") { edit = "item" }
            SlipRow("Quantity", f.unit?.let { u -> Quantity.parse(f.qty)?.let { "${Quantity.format(it)} ${u.label}" } }, emptyList(), {}, "Not on the bill") { edit = "qty" }
            SlipRow("Rate", f.rateUnit?.let { u -> Money.parse(f.rate)?.let { "${Money.format(it)}/${u.label}" } }, emptyList(), {}, "Not on the bill") { edit = "rate" }
            SlipRow("Tax and charges", Money.parse(f.charges)?.let(Money::format), emptyList(), {}, "None") { edit = "charges" }
            if (f.upi.isNotBlank()) SlipRow("UPI ID", f.upi, emptyList(), {}) { edit = "upi" }
            Perforation()
            Row(Modifier.tap("Change the amount") { edit = "amount" }, verticalAlignment = Alignment.CenterVertically) { Text("Amount", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(Money.parse(f.amount.value)?.let(Money::format) ?: "Tap to fill", color = if (f.amount.needsCheck) Ink.Warn else if (f.amount.value.isEmpty()) Ink.Soft else Ink.Navy, style = if (f.amount.value.isEmpty()) MaterialTheme.typography.bodyMedium else AmountStyle) }
            if (f.amount.needsCheck) Row(verticalAlignment = Alignment.CenterVertically) { Text("Read from “${f.amount.source}”", Modifier.weight(1f), color = Ink.Warn, style = MaterialTheme.typography.labelSmall); TextButton({ vm.set(f.copy(amount = f.amount.ok())) }) { Text("Looks right") } }
            if (vm.original != null) f.slots.filter { it.heard.isNotEmpty() }.let { r -> val look = r.count { it.needsCheck }; Soft("Read clearly: ${r.count { it.sure == Sure.HIGH }}. " + if (look > 0) "Please check: $look." else "Nothing left to check.", color = if (look > 0) Ink.Warn else Ink.Pay) }
        }
        if (vm.original != null && f.item.value.isEmpty() && Quantity.parse(f.qty) == null) Soft("The goods, quantity and rate could not be read. Fill them in if the bill shows them. Without them only the total is checked against your purchase.", color = Ink.Warn)
        if (f.accountUnread && f.account.value.isBlank()) { Problem("This bill mentions a bank account, but I could not read it. Type it from the bill, because it may not be the one you saved."); TextButton({ vm.set(f.copy(accountUnread = false)) }) { Text("There is no account number on it") } }
        Heading("Which purchase is this for?")
        vm.original?.let { i -> if (vm.deals.none { it.deal.amountPaise == Money.parse(f.amount.value) }) { Second("Record the purchase from this bill", icon = R.drawable.ic_shopping_cart) { open("order?kind=PURCHASE&inbox=${i.id}") }; Soft("Only if you agreed to buy these goods at these rates. GallaPay then checks the bill against what you record.") } }
        if (f.supplier.value.isEmpty() && !f.isNew) Soft("Choose the supplier first.") else if (vm.deals.isEmpty()) Soft("No purchase is saved for this supplier, so the bill will stay on HOLD.")
        else Ledger(vm.deals.take(8)) { d -> Line("${d.deal.slipNo}, ${d.itemName}", "${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}, ${Money.format(d.deal.ratePaise)}/${d.deal.rateUnit.label}\n${d.deal.createdAt.toDay().format(dayFormat)}" + if (d.deal.id in vm.billed) ", already billed" else "", Money.format(d.deal.amountPaise), trailing = { RadioButton(f.deal == d.deal.id, null) }, onClick = { vm.set(f.copy(deal = d.deal.id)) }) }
    }
    when (edit) {
        "who" -> Chooser("Supplier", parties.filter { it.party.type == PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { edit = null }, { vm.set(f.copy(supplier = f.supplier.edit(it))) }, { add = it })
        "item" -> Chooser("Goods", items.map { Choice(it.id, it.name) }, { edit = null }, { vm.set(f.copy(item = f.item.edit(it))) })
        null -> Unit
        else -> Sheet(mapOf("qty" to "Quantity on the bill", "rate" to "Rate on the bill", "charges" to "Tax and charges", "upi" to "UPI ID on the bill", "no" to "Bill number", "date" to "Bill date", "due" to "Pay by", "account" to "Account on the bill", "amount" to "Bill amount")[edit]!!, { edit = null }) {
            fun from(s: Slot) = s.source.takeIf { it.isNotEmpty() }?.let { "Read from “${it.take(60)}”" }
            val dates = "Day/month/year, like 16/12/2026"
            when (edit) {
                "qty" -> { Entry("Quantity on the bill", f.qty, { vm.set(f.copy(qty = it)) }, number = true, hint = f.goodsSource.takeIf { it.isNotEmpty() }?.let { "Read from “${it.take(60)}”" }); Chips(MandiUnit.entries, f.unit, { it.label }) { vm.set(f.copy(unit = it)) } }
                "rate" -> { Entry("Rate on the bill (₹)", f.rate, { vm.set(f.copy(rate = it)) }, number = true, hint = f.goodsSource.takeIf { it.isNotEmpty() }?.let { "Read from “${it.take(60)}”" }); Soft("Rate per"); Chips(MandiUnit.entries, f.rateUnit, { it.label }) { vm.set(f.copy(rateUnit = it)) } }
                "charges" -> Entry("Tax and charges (₹)", f.charges, { vm.set(f.copy(charges = it)) }, number = true, hint = "GST, freight or hamali inside the total", error = f.charges.isNotBlank() && Money.parse(f.charges) == null)
                "upi" -> Entry("UPI ID", f.upi, { vm.set(f.copy(upi = it)) }, hint = "Never used to pay. Checked against what this supplier used before.")
                "no" -> Entry("Bill number", f.no.value, { vm.set(f.copy(no = f.no.edit(it))) }, hint = from(f.no))
                "amount" -> Entry("Bill amount (₹)", f.amount.value, { vm.set(f.copy(amount = f.amount.edit(it))) }, number = true, hint = from(f.amount), error = f.amount.value.isNotEmpty() && Money.parse(f.amount.value) == null)
                "date" -> Entry("Bill date", f.date.value, { vm.set(f.copy(date = f.date.edit(it))) }, hint = from(f.date) ?: dates, error = f.date.value.isNotEmpty() && day(f.date.value) == null)
                "due" -> Entry("Pay by", f.due, { vm.set(f.copy(due = it)) }, hint = "$dates. GallaPay reminds you 2 days before.", error = f.due.isNotEmpty() && day(f.due) == null)
                "account" -> Entry("Account number", f.account.value, { vm.set(f.copy(account = f.account.edit(it))) }, number = true, hint = from(f.account) ?: "Leave empty if the bill does not show one")
            }
            Main("Done") { edit = null }
        }
    }
    add?.let { PartySheet(null, it, PartyType.SUPPLIER, { add = null }) { id -> add = null; vm.set(vm.f.copy(supplier = vm.f.supplier.edit(id))) } }
}
