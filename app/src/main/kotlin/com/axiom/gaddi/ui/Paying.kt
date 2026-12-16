package com.axiom.gaddi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val typed: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M/yyyy")
private fun day(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().replace('-', '/').replace('.', '/'), typed) }.getOrNull()
private fun plain(p: Long) = Money.format(p).removePrefix("₹").replace(",", "")

data class BillForm(val supplier: Slot = Slot(), val no: Slot = Slot(), val amount: Slot = Slot(), val date: Slot = Slot(), val account: Slot = Slot(), val ifsc: String = "", val deal: String? = null,
    val qty: String = "", val unit: MandiUnit? = null, val rate: String = "", val rateUnit: MandiUnit? = null, val accountUnread: Boolean = false) { val slots get() = listOf(supplier, no, amount, date, account) }

@HiltViewModel class BillEditVm @Inject constructor(val repo: Repo, saved: SavedStateHandle) : BaseVm() {
    private val inboxId = saved.get<String>("inbox"); private val action = newId()
    val parties = repo.dao.parties().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var original by mutableStateOf<InboxItem?>(null); private set
    var f by mutableStateOf(BillForm(date = Slot(today().format(typed)))); private set
    var deals by mutableStateOf<List<DealRow>>(emptyList()); private set
    init { viewModelScope.launch { inboxId?.let { repo.dao.inboxNow(it) }?.let { i ->
        original = i; val r = MandiReader.readBill(i.text, repo.knownSuppliers())
        f = BillForm(r.supplier.slot { it }, r.billNo.slot { it }, r.amountPaise.slot(::plain), r.date.slot { it.format(typed) }.let { if (it.value.isEmpty()) Slot() else it }, r.accountNo.slot { it }, r.ifsc.value.orEmpty(), accountUnread = r.accountUnread); match()
    } } }
    fun set(n: BillForm) { val again = n.supplier.value != f.supplier.value || n.amount.value != f.amount.value; f = n; if (again) viewModelScope.launch { match() } }
    /** Suggests the purchase whose total equals the bill, else the newest one. The owner can change it. */
    private suspend fun match() {
        deals = if (f.supplier.value.isEmpty()) emptyList() else repo.dao.purchasesNow(f.supplier.value)
        f = f.copy(deal = (deals.firstOrNull { it.deal.amountPaise == Money.parse(f.amount.value) } ?: deals.firstOrNull())?.deal?.id)
    }
    val ready get() = f.supplier.value.isNotEmpty() && f.no.value.isNotBlank() && (Money.parse(f.amount.value) ?: 0) > 0 && day(f.date.value) != null && f.slots.none { it.needsCheck } && lineOk && (!f.accountUnread || f.account.value.isNotBlank())
    private val lineOk get() = (f.qty.isBlank() && f.rate.isBlank()) || (Quantity.parse(f.qty) != null && f.unit != null && Money.parse(f.rate) != null && f.rateUnit != null)
    fun save(done: (String) -> Unit) = act {
        val line = f.qty.isNotBlank()
        done(repo.saveBill(Bill(newId(), f.supplier.value, f.no.value.trim(), Money.parse(f.amount.value)!!, day(f.date.value)!!.toEpochDay(), f.account.value.ifBlank { null }, f.ifsc.ifBlank { null }, f.deal,
            if (line) Quantity.parse(f.qty) else null, if (line) f.unit else null, if (line) Money.parse(f.rate) else null, if (line) f.rateUnit else null, original?.photo, inboxId, BillStatus.OPEN, System.currentTimeMillis(), action),
            listOfNotNull(f.supplier.record("Supplier"), f.no.record("Bill number"), f.amount.record("Amount"), f.date.record("Date"), f.account.record("Account"))))
    }
}

@Composable private fun Heard(s: Slot, confirm: () -> Unit) { if (s.source.isNotEmpty() && s.value == s.heard) Row(verticalAlignment = Alignment.CenterVertically) { Text("Read from: “${s.source.take(60)}”", Modifier.weight(1f), color = if (s.needsCheck) Ink.Warn else Ink.Soft, style = MaterialTheme.typography.labelSmall); if (s.needsCheck) TextButton(confirm) { Text("Looks right") } } }

@Composable fun BillEdit(saved: (String) -> Unit, back: () -> Unit) {
    val vm: BillEditVm = hiltViewModel(); val f = vm.f; val parties by vm.parties.collectAsStateWithLifecycle(); var add by remember { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }
    Page("Check the bill", back, bottom = { Problem(vm.problem); if (f.slots.any { it.needsCheck }) Text("Check the marked words first.", color = Ink.Warn, style = MaterialTheme.typography.bodySmall); Main("Run the checks", enabled = vm.ready && !vm.busy) { vm.save(saved) } }) {
        vm.original?.let { Original(it.text, it.photo) }
        Pick("Supplier", parties.firstOrNull { it.party.id == f.supplier.value }?.party?.name, parties.filter { it.party.type == PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { vm.set(f.copy(supplier = f.supplier.edit(it))) }, { Heard(f.supplier) { vm.set(f.copy(supplier = f.supplier.copy(checked = true))) } }, { add = it })
        Entry("Bill number", f.no.value, { vm.set(f.copy(no = f.no.edit(it))) }); Heard(f.no) {}
        Entry("Bill amount (₹)", f.amount.value, { vm.set(f.copy(amount = f.amount.edit(it))) }, number = true, error = f.amount.value.isNotEmpty() && Money.parse(f.amount.value) == null); Heard(f.amount) { vm.set(f.copy(amount = f.amount.copy(checked = true))) }
        Entry("Bill date", f.date.value, { vm.set(f.copy(date = f.date.edit(it))) }, hint = "Day/month/year, like 16/12/2026", error = f.date.value.isNotEmpty() && day(f.date.value) == null); Heard(f.date) {}
        Entry("Account number on the bill", f.account.value, { vm.set(f.copy(account = f.account.edit(it))) }, number = true, hint = "Leave empty if the bill does not show one"); Heard(f.account) {}
        if (f.accountUnread && f.account.value.isBlank()) { Problem("This bill mentions a bank account, but I could not read it. Type it from the bill, because it may not be the one you saved."); TextButton({ vm.set(f.copy(accountUnread = false)) }) { Text("There is no account number on it") } }
        if (more) { Entry("Quantity on the bill", f.qty, { vm.set(f.copy(qty = it)) }, number = true); Chips(MandiUnit.entries, f.unit, { it.label }) { vm.set(f.copy(unit = it)) }; Entry("Rate on the bill (₹)", f.rate, { vm.set(f.copy(rate = it)) }, number = true); Soft("Rate per"); Chips(MandiUnit.entries, f.rateUnit, { it.label }) { vm.set(f.copy(rateUnit = it)) } }
        else TextButton({ more = true }) { Text("Also compare quantity and rate") }
        Heading("Which purchase is this for?")
        if (f.supplier.value.isEmpty()) Soft("Choose the supplier first.") else if (vm.deals.isEmpty()) Soft("No purchase is saved for this supplier, so the bill will stay on HOLD.")
        else Panel { vm.deals.take(8).forEach { d -> Line("${d.deal.slipNo} · ${d.itemName}", d.deal.createdAt.toDay().format(dayFormat), Money.format(d.deal.amountPaise), trailing = { RadioButton(f.deal == d.deal.id, null) }, onClick = { vm.set(f.copy(deal = d.deal.id)) }) } }
    }
    add?.let { PartySheet(null, it, PartyType.SUPPLIER, { add = null }) { id -> add = null; vm.set(vm.f.copy(supplier = vm.f.supplier.edit(id))) } }
}

@HiltViewModel class BillVm @Inject constructor(val repo: Repo) : BaseVm() { val bills = repo.billViews() }

@Composable fun Bills(open: (String) -> Unit, back: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val all by vm.bills.collectAsStateWithLifecycle(null); val list = all ?: return Loading()
    Page("Bills", back) { if (list.isEmpty()) Empty(R.drawable.ic_receipt_long, "No bills yet", "Scan a supplier's bill and Gaddi checks it before you pay.", "Add a bill") { open("billedit") }
        else { Second("Add a bill by hand", icon = R.drawable.ic_add) { open("billedit") }; Panel { list.forEach { v -> Line(v.supplier?.name ?: "Unknown supplier", "${v.bill.billNo} · ${Money.format(v.bill.amountPaise)} · ${LocalDate.ofEpochDay(v.bill.day).format(dayFormat)}", trailing = { if (v.showVerdict) StatusChip(v.verdict.decision.look) else Soft(v.bill.status.label) }, onClick = { open("bill/${v.bill.id}") }) } } } }
}

@Composable fun BillScreen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val v0 by remember(id) { vm.repo.billView(id) }.collectAsStateWithLifecycle(null); val log by remember(id) { vm.repo.dao.auditOf(id) }.collectAsStateWithLifecycle(emptyList())
    var excuse by remember { mutableStateOf<Finding?>(null) }; var link by remember { mutableStateOf<List<DealRow>?>(null) }
    val v = v0 ?: return Loading(); val b = v.bill; val first = v.verdict.findings.firstOrNull(); val decision = v.verdict.decision
    // After approval the banner shows what happened. A new warning still takes over until the money is marked paid.
    val stopped = b.status in listOf(BillStatus.APPROVED, BillStatus.HANDED_OFF) && decision != Decision.PAY
    val look = when { b.status == BillStatus.PAID -> Look("PAID", Ink.Pay, R.drawable.ic_check_circle); b.status == BillStatus.REJECTED -> Look("REJECTED", Ink.Soft, R.drawable.ic_close); b.status == BillStatus.OPEN || stopped -> decision.look; b.status == BillStatus.APPROVED -> Look("APPROVED", Ink.Pay, R.drawable.ic_fingerprint); else -> Look("SENT TO UPI APP", Ink.Navy, R.drawable.ic_share) }
    val line = when { b.status == BillStatus.PAID -> "You marked this as paid"; b.status == BillStatus.REJECTED -> "Nothing was paid"; b.status == BillStatus.OPEN || stopped -> when (decision) { Decision.PAY -> "Checks passed. Ready for you."; Decision.WARN -> "Take a look first"; Decision.HOLD -> "Do not pay yet"; Decision.BLOCK -> "Stopped. Do not pay." }; b.status == BillStatus.APPROVED -> "You approved this. Not paid yet."; else -> "Did the payment go through?" }
    Page("Bill ${b.billNo}", back, bottom = if (b.status == BillStatus.PAID || b.status == BillStatus.REJECTED) null else { {
        Problem(vm.problem)
        when {
            b.status == BillStatus.HANDED_OFF -> { Main("Yes, it was paid", color = Ink.Pay, enabled = !vm.busy) { vm.act { vm.repo.markResult(id, true) } }; Second("No, not paid", enabled = !vm.busy) { vm.act { vm.repo.markResult(id, false) } } }
            b.status == BillStatus.APPROVED && !stopped -> {
                Main("Open UPI app (test mode)", enabled = !vm.busy) { vm.act { vm.repo.handedOff(id); if (!Hops.upiTest(c, b, v.supplier!!.name)) { vm.repo.markResult(id, false); error("No UPI app was found on this phone. Nothing was paid.") } } }
                Soft("Test mode uses a payee that does not exist, so no money can move."); Second("Withdraw approval", enabled = !vm.busy) { vm.act { vm.repo.reopen(id) } }
            }
            stopped -> { v.claim?.let { k -> Main("Verify with supplier", color = Ink.Hold, icon = R.drawable.ic_call) { open("verify/${k.id}") } }; Second("Withdraw approval", enabled = !vm.busy) { vm.act { vm.repo.reopen(id) } } }
            decision == Decision.PAY -> Main("Approve ${Money.format(b.amountPaise)}", color = Ink.Pay, icon = R.drawable.ic_fingerprint, enabled = !vm.busy) { Owner.ask(a, "Approve ${Money.format(b.amountPaise)}", "${v.supplier!!.name} · ${BillRule.mask(v.saved!!.accountNo)}", { vm.problem = it }) { vm.act { vm.repo.approve(id) } } }
            else -> {
                when (first!!.rule) {
                    Rule.ACCOUNT_CHANGED -> v.claim?.let { k -> Main("Verify with supplier", color = Ink.Hold, icon = R.drawable.ic_call) { open("verify/${k.id}") } } ?: Text("${v.supplier?.name} did not confirm this account. Ask for a corrected bill.")
                    Rule.NO_SAVED_ACCOUNT -> Main("Save their account", color = Ink.Hold) { open("party/${b.supplierId}") }
                    Rule.NO_DEAL_SLIP, Rule.DEAL_MISMATCH -> Main("Choose the right purchase", color = Ink.Hold, enabled = !vm.busy) { vm.act { link = vm.repo.dao.purchasesNow(b.supplierId!!) } }
                    else -> Unit
                }
                if (first.rule in BillRule.OVERRIDABLE) { Main("Reject this bill", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.rejectBill(id) } }; Second("This is a genuine new bill") { excuse = first } }
                else Second("Reject this bill", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.rejectBill(id) } }
            }
        }
    } }) {
        Row(Modifier.fillMaxWidth().background(look.color, RoundedCornerShape(12.dp)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(look.icon, null, Color.White, 36); Column { Text(look.word, color = Color.White, style = MaterialTheme.typography.headlineMedium); Text(line, color = Color.White, style = MaterialTheme.typography.bodySmall) } }
        Column { Soft(v.supplier?.name ?: "Unknown supplier"); Amount(b.amountPaise); Soft("Bill ${b.billNo} · ${LocalDate.ofEpochDay(b.day).format(dayFormat)}") }
        if (b.status == BillStatus.OPEN || stopped) {
            v.verdict.findings.forEachIndexed { i, f -> Panel(edge = f.decision.look.color) { StatusChip(f.decision.look); Text(f.reason, style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium) } }
        }
        if (v.verdict.passed.isNotEmpty()) Panel { v.verdict.passed.forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay, 20); Text(it, style = MaterialTheme.typography.bodySmall) } } }
        if (b.photo != null) Original("Bill photo", b.photo)
        if (log.isNotEmpty()) { Heading("What happened"); Panel { log.forEach { l -> Column { Text(l.text, style = MaterialTheme.typography.bodySmall); Soft(stamp(l.at)) } } } }
    }
    excuse?.let { f -> Sheet("Genuine new bill?", { excuse = null }) {
        var why by remember { mutableStateOf("") }; Text(f.reason); Entry("Why is this a new bill?", why, { why = it }, lines = 2, hint = "For example: second truck on the same day"); Soft("The warning and your reason stay in the record. Every other check still applies."); Problem(vm.problem)
        Main("Continue the checks", enabled = why.trim().length >= 5 && !vm.busy) { Owner.ask(a, "Genuine new bill", "Confirm it is you", { vm.problem = it }) { vm.act { vm.repo.addException(id, f, why); excuse = null } } }
    } }
    link?.let { ds -> Sheet("Choose the purchase", { link = null }) { if (ds.isEmpty()) { Text("No purchase is saved for ${v.supplier?.name}."); Main("Record the purchase") { link = null; open("order?kind=PURCHASE&party=${b.supplierId}") } } else ds.forEach { d -> Line("${d.deal.slipNo} · ${d.itemName}", d.deal.createdAt.toDay().format(dayFormat), Money.format(d.deal.amountPaise), onClick = { vm.act { vm.repo.linkDeal(id, d.deal.id); link = null } }) } } }
}
