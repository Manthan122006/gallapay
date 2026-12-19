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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val typed: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M/yyyy")
private fun day(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().replace('-', '/').replace('.', '/'), typed) }.getOrNull()

data class BillForm(val supplier: Slot = Slot(), val no: Slot = Slot(), val amount: Slot = Slot(), val date: Slot = Slot(), val account: Slot = Slot(), val ifsc: String = "", val deal: String? = null,
    val qty: String = "", val unit: MandiUnit? = null, val rate: String = "", val rateUnit: MandiUnit? = null, val accountUnread: Boolean = false, val due: String = "", /** Printed on the bill, not in the khata yet. */ val newName: Slot = Slot(), val gstin: String? = null) {
    val isNew get() = supplier.value.isEmpty() && newName.value.isNotBlank(); val slots get() = listOfNotNull(supplier, no, amount, date, account, newName.takeIf { isNew }) }

@HiltViewModel class BillEditVm @Inject constructor(val repo: Repo, saved: SavedStateHandle) : BaseVm() {
    private val inboxId = saved.get<String>("inbox"); private val action = newId()
    val parties = repo.dao.parties().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var original by mutableStateOf<InboxItem?>(null); private set
    var f by mutableStateOf(BillForm(date = Slot(today().format(typed)))); private set
    var deals by mutableStateOf<List<DealRow>>(emptyList()); private set
    init { viewModelScope.launch { inboxId?.let { repo.dao.inboxNow(it) }?.let { i ->
        original = i; val r = MandiReader.readBill(i.text, repo.knownSuppliers(), i.photo != null, i.photo?.let { p -> Papers.scanOf(p) ?: runCatching { Papers.scan(java.io.File(p)) }.getOrNull() }?.big.orEmpty(), repo.dao.businessNow()?.name.orEmpty())
        f = BillForm(r.supplier.slot { it }, r.billNo.slot { it }, r.amountPaise.slot(::plain), r.date.slot { it.format(typed) }.let { if (it.value.isEmpty()) Slot() else it }, r.accountNo.slot { it }, r.ifsc.value.orEmpty(), accountUnread = r.accountUnread, due = r.dueDate.value?.format(typed).orEmpty(), newName = r.printedName.slot { it }, gstin = r.gstin); match()
    } } }
    /** Spoken words fill only what was said; every filled line still goes past the owner. */
    fun hear(t: String) = act { val r = MandiReader.readBill(t, repo.knownSuppliers()); fun Slot.take(n: Slot) = if (n.heard.isEmpty()) this else hear(n.copy(sure = Sure.CHECK))
        check(listOf(r.supplier.value, r.billNo.value, r.amountPaise.value).any { it != null }) { "I could not find a bill in those words. Say the supplier, bill number and total." }
        f = f.copy(supplier = f.supplier.take(r.supplier.slot { it }), no = f.no.take(r.billNo.slot { it }), amount = f.amount.take(r.amountPaise.slot(::plain)), date = f.date.take(r.date.slot { it.format(typed) }), account = f.account.take(r.accountNo.slot { it })); match() }
    fun set(n: BillForm) { val again = n.supplier.value != f.supplier.value || n.amount.value != f.amount.value; f = n; if (again) viewModelScope.launch { match() } }
    /** Back from recording the purchase this bill is for. */ fun again() { viewModelScope.launch { match() } }
    /** Suggests the purchase whose total equals the bill, else the newest one. The owner can change it. */
    private suspend fun match() {
        deals = if (f.supplier.value.isEmpty()) emptyList() else repo.dao.purchasesNow(f.supplier.value).slips()
        f = f.copy(deal = (deals.firstOrNull { it.deal.amountPaise == Money.parse(f.amount.value) } ?: deals.firstOrNull())?.deal?.id)
    }
    val ready get() = (f.supplier.value.isNotEmpty() || f.isNew) && f.no.value.isNotBlank() && (Money.parse(f.amount.value) ?: 0) > 0 && day(f.date.value) != null && f.slots.none { it.needsCheck } && lineOk && (f.due.isBlank() || day(f.due) != null) && (!f.accountUnread || f.account.value.isNotBlank())
    /** What still stops the checks, in the order it appears on the slip. */
    val missing get() = when { f.supplier.value.isEmpty() && !f.isNew -> "Choose the supplier."; f.no.value.isBlank() -> "Add the bill number."; day(f.date.value) == null -> "Add the bill date."; (Money.parse(f.amount.value) ?: 0) <= 0 -> "Add the amount."; !lineOk -> "Finish the quantity and rate, or clear both."; else -> null }
    private val lineOk get() = (f.qty.isBlank() && f.rate.isBlank()) || (Quantity.parse(f.qty) != null && f.unit != null && Money.parse(f.rate) != null && f.rateUnit != null)
    fun save(done: (String) -> Unit) = act {
        val line = f.qty.isNotBlank()
        val bill = Bill(newId(), f.supplier.value.ifEmpty { null }, f.no.value.trim(), Money.parse(f.amount.value)!!, day(f.date.value)!!.toEpochDay(), f.account.value.ifBlank { null }, f.ifsc.ifBlank { null }, f.deal,
            if (line) Quantity.parse(f.qty) else null, if (line) f.unit else null, if (line) Money.parse(f.rate) else null, if (line) f.rateUnit else null, original?.photo, inboxId, BillStatus.OPEN, System.currentTimeMillis(), action, day(f.due)?.toEpochDay())
        val read = listOfNotNull(if (f.isNew) f.newName.record("Supplier") else f.supplier.record("Supplier"), f.no.record("Bill number"), f.amount.record("Amount"), f.date.record("Date"), f.account.record("Account"))
        done(if (f.isNew) repo.saveBillFromNew(bill, f.newName.value, f.gstin, read) else repo.saveBill(bill, read))
    }
}

@Composable fun BillEdit(saved: (String) -> Unit, open: (String) -> Unit, back: () -> Unit) {
    val vm: BillEditVm = hiltViewModel(); val f = vm.f; val parties by vm.parties.collectAsStateWithLifecycle(); var add by remember { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }; var edit by remember { mutableStateOf<String?>(null) }
    var say by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { vm.again() }
    Page("Check the bill", back, bottom = { Problem(vm.problem); if (f.slots.any { it.needsCheck }) Text("Check the marked lines first.", color = Ink.Warn, style = MaterialTheme.typography.bodySmall); vm.missing?.let { Soft(it) }; Main("Run the checks", enabled = vm.ready && !vm.busy) { vm.save(saved) } }) {
        if (vm.original == null) { if (say) Column(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(22.dp)).padding(16.dp)) { CompositionLocalProvider(LocalContentColor provides androidx.compose.ui.graphics.Color.White) { SpeakPanel("“Trader B ka bill number 101, total 27,450 rupaye”") { t, last -> if (last) vm.hear(t) } } } else Second("Speak the bill", icon = R.drawable.ic_mic) { say = true } }
        vm.original?.let { Original(it.text, it.photo, f.slots.filter { x -> x.value == x.heard }.map { x -> x.source }.filter { x -> x.length > 2 }.toSet()) }
        Parchi {
            SlipRow("Supplier", if (f.isNew) f.newName.value else parties.firstOrNull { it.party.id == f.supplier.value }?.party?.name, listOf(if (f.isNew) f.newName else f.supplier), { vm.set(f.copy(supplier = f.supplier.ok(), newName = f.newName.ok())) }) { edit = "who" }
            if (f.isNew) Soft("New supplier. Gaddi adds them when you run the checks.")
            SlipRow("Bill number", f.no.value.ifBlank { null }, listOf(f.no), { vm.set(f.copy(no = f.no.ok())) }) { edit = "no" }
            SlipRow("Bill date", day(f.date.value)?.format(dayFormat), listOf(f.date), { vm.set(f.copy(date = f.date.ok())) }) { edit = "date" }
            SlipRow("Pay by", day(f.due)?.let { dayWord(it.toEpochDay()) }, emptyList(), {}, "Not on the bill") { edit = "due" }
            SlipRow("Account", f.account.value.ifBlank { null }, listOf(f.account), { vm.set(f.copy(account = f.account.ok())) }, "Not on the bill") { edit = "account" }
            Perforation()
            Row(Modifier.tap("Change the amount") { edit = "amount" }, verticalAlignment = Alignment.CenterVertically) { Text("Amount", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(Money.parse(f.amount.value)?.let(Money::format) ?: "Tap to fill", color = if (f.amount.needsCheck) Ink.Warn else if (f.amount.value.isEmpty()) Ink.Soft else Ink.Navy, style = if (f.amount.value.isEmpty()) MaterialTheme.typography.bodyMedium else AmountStyle) }
            if (f.amount.needsCheck) Row(verticalAlignment = Alignment.CenterVertically) { Text("Read from “${f.amount.source}”", Modifier.weight(1f), color = Ink.Warn, style = MaterialTheme.typography.labelSmall); TextButton({ vm.set(f.copy(amount = f.amount.ok())) }) { Text("Looks right") } }
        }
        if (f.accountUnread && f.account.value.isBlank()) { Problem("This bill mentions a bank account, but I could not read it. Type it from the bill, because it may not be the one you saved."); TextButton({ vm.set(f.copy(accountUnread = false)) }) { Text("There is no account number on it") } }
        if (more) { Entry("Quantity on the bill", f.qty, { vm.set(f.copy(qty = it)) }, number = true); Chips(MandiUnit.entries, f.unit, { it.label }) { vm.set(f.copy(unit = it)) }; Entry("Rate on the bill (₹)", f.rate, { vm.set(f.copy(rate = it)) }, number = true); Soft("Rate per"); Chips(MandiUnit.entries, f.rateUnit, { it.label }) { vm.set(f.copy(rateUnit = it)) } }
        else TextButton({ more = true }) { Text("Also compare quantity and rate") }
        Heading("Which purchase is this for?")
        vm.original?.let { i -> if (vm.deals.none { it.deal.amountPaise == Money.parse(f.amount.value) }) { Second("Record the purchase from this bill", icon = R.drawable.ic_shopping_cart) { open("order?kind=PURCHASE&inbox=${i.id}") }; Soft("Only if you agreed to buy these goods at these rates. Gaddi then checks the bill against what you record.") } }
        if (f.supplier.value.isEmpty() && !f.isNew) Soft("Choose the supplier first.") else if (vm.deals.isEmpty()) Soft("No purchase is saved for this supplier, so the bill will stay on HOLD.")
        else Ledger(vm.deals.take(8)) { d -> Line("${d.deal.slipNo}, ${d.itemName}", d.deal.createdAt.toDay().format(dayFormat), Money.format(d.deal.amountPaise), trailing = { RadioButton(f.deal == d.deal.id, null) }, onClick = { vm.set(f.copy(deal = d.deal.id)) }) }
    }
    when (edit) {
        "who" -> Chooser("Supplier", parties.filter { it.party.type == PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { edit = null }, { vm.set(f.copy(supplier = f.supplier.edit(it))) }, { add = it })
        null -> Unit
        else -> Sheet(mapOf("no" to "Bill number", "date" to "Bill date", "due" to "Pay by", "account" to "Account on the bill", "amount" to "Bill amount")[edit]!!, { edit = null }) {
            fun from(s: Slot) = s.source.takeIf { it.isNotEmpty() }?.let { "Read from “${it.take(60)}”" }
            val dates = "Day/month/year, like 16/12/2026"
            when (edit) {
                "no" -> Entry("Bill number", f.no.value, { vm.set(f.copy(no = f.no.edit(it))) }, hint = from(f.no))
                "amount" -> Entry("Bill amount (₹)", f.amount.value, { vm.set(f.copy(amount = f.amount.edit(it))) }, number = true, hint = from(f.amount), error = f.amount.value.isNotEmpty() && Money.parse(f.amount.value) == null)
                "date" -> Entry("Bill date", f.date.value, { vm.set(f.copy(date = f.date.edit(it))) }, hint = from(f.date) ?: dates, error = f.date.value.isNotEmpty() && day(f.date.value) == null)
                "due" -> Entry("Pay by", f.due, { vm.set(f.copy(due = it)) }, hint = "$dates. Gaddi reminds you 2 days before.", error = f.due.isNotEmpty() && day(f.due) == null)
                "account" -> Entry("Account number", f.account.value, { vm.set(f.copy(account = f.account.edit(it))) }, number = true, hint = from(f.account) ?: "Leave empty if the bill does not show one")
            }
            Main("Done") { edit = null }
        }
    }
    add?.let { PartySheet(null, it, PartyType.SUPPLIER, { add = null }) { id -> add = null; vm.set(vm.f.copy(supplier = vm.f.supplier.edit(id))) } }
}

@HiltViewModel class BillVm @Inject constructor(val repo: Repo) : BaseVm() { val bills = repo.billViews() }

@Composable fun Bills(open: (String) -> Unit, back: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val all by vm.bills.collectAsStateWithLifecycle(null); val list = all ?: return Loading()
    Page("Bills", back) { if (list.isEmpty()) Empty(R.drawable.ic_receipt_long, "No bills yet", "Scan a supplier's bill and Gaddi checks it before you pay.", "Add a bill") { open("billedit") }
        else { Second("Add a bill by hand", icon = R.drawable.ic_add) { open("billedit") }; Ledger(list) { v -> Line(v.supplier?.name ?: "Unknown supplier", "Bill ${v.bill.billNo}, ${Money.format(v.bill.amountPaise)}" + (v.bill.dueDay?.takeIf { v.bill.status != BillStatus.PAID && v.bill.status != BillStatus.REJECTED }?.let { "\nPay by ${dayWord(it)}" } ?: ""), trailing = { if (v.showVerdict) StatusChip(v.verdict.decision.look) else Soft(v.bill.status.label) }, onClick = { open("bill/${v.bill.id}") }) } } }
}

@Composable fun BillScreen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val v0 by remember(id) { vm.repo.billView(id) }.collectAsStateWithLifecycle(null); val log by remember(id) { vm.repo.dao.auditOf(id) }.collectAsStateWithLifecycle(emptyList())
    var ref by remember { mutableStateOf("") }; var excuse by remember { mutableStateOf<Finding?>(null) }; var link by remember { mutableStateOf<List<DealRow>?>(null) }
    val v = v0 ?: return Loading(); val b = v.bill; val first = v.verdict.findings.firstOrNull(); val decision = v.verdict.decision
    // After approval the banner shows what happened. A new warning still takes over until the money is marked paid.
    val stopped = b.status in listOf(BillStatus.APPROVED, BillStatus.HANDED_OFF) && decision != Decision.PAY
    val look = when { b.status == BillStatus.PAID -> Look("PAID", Ink.Pay, R.drawable.ic_check_circle); b.status == BillStatus.REJECTED -> Look("REJECTED", Ink.Soft, R.drawable.ic_close); b.status == BillStatus.OPEN || stopped -> decision.look; b.status == BillStatus.APPROVED -> Look("APPROVED", Ink.Pay, R.drawable.ic_fingerprint); else -> Look("SENT TO UPI APP", Ink.Navy, R.drawable.ic_share) }
    val line = when { b.status == BillStatus.PAID -> "You marked this as paid"; b.status == BillStatus.REJECTED -> "Nothing was paid"; b.status == BillStatus.OPEN || stopped -> when (decision) { Decision.PAY -> "Checks passed. Ready for you."; Decision.WARN -> "Take a look first"; Decision.HOLD -> "Do not pay yet"; Decision.BLOCK -> "Stopped. Do not pay." }; b.status == BillStatus.APPROVED -> "You approved this. Not paid yet."; else -> "Did the payment go through?" }
    val speaker = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { speaker.close() } }; val live = b.status == BillStatus.OPEN || stopped
    // The stamp says APPROVED or PAID only after the owner has really done that. Until then it shows the rule's answer.
    val changed = live && first?.rule == Rule.ACCOUNT_CHANGED
    LaunchedEffect(changed) { if (changed && v.supplier != null && v.claim != null) speaker.say(Words.accountAlert(v.supplier.lang, v.supplier.name), v.supplier.lang, true) }
    Page("Bill ${b.billNo}", back, color = if (look.color == Ink.Soft) Ink.Navy else look.color, hero = { Parchi {
        Row { Column(Modifier.weight(1f)) { Text(v.supplier?.name ?: "Unknown supplier", color = Ink.Text, style = MaterialTheme.typography.titleLarge); Soft("${LocalDate.ofEpochDay(b.day).format(dayFormat)}" + (b.dueDay?.let { ", pay by ${dayWord(it)}" } ?: "")) } }
        Text(Money.format(b.amountPaise), color = Ink.Text, style = HeroStyle); Perforation()
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Stamp(look); Text(line, Modifier.weight(1f), color = Ink.Text, style = MaterialTheme.typography.titleMedium) }
    } }, bottom = if (b.status == BillStatus.PAID || b.status == BillStatus.REJECTED) null else { {
        Problem(vm.problem)
        when {
            a.staff -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ico(R.drawable.ic_lock, null, Ink.Navy, 20); Text("Only the owner can decide on this bill. It is on their list.", style = MaterialTheme.typography.titleSmall) }
            b.status == BillStatus.HANDED_OFF -> { Entry("UPI reference (optional)", ref, { ref = it.take(30) }, hint = "From your UPI app or bank message"); SlideTo("Slide if it was paid", Ink.Pay, working = vm.busy) { vm.act { vm.repo.markResult(id, true, ref) } }; Soft("Check your UPI app first. Gaddi cannot see your bank."); Second("No, not paid", enabled = !vm.busy) { vm.act { vm.repo.markResult(id, false) } } }
            b.status == BillStatus.APPROVED && !stopped -> {
                Main("Open UPI app (test mode)", enabled = !vm.busy) { vm.act { vm.repo.handedOff(id); if (!Hops.upiTest(c, b, v.supplier!!.name)) { vm.repo.markResult(id, false); error("No UPI app was found on this phone. Nothing was paid.") } } }
                Soft("Test mode uses a payee that does not exist, so no money can move."); Second("Withdraw approval", enabled = !vm.busy) { vm.act { vm.repo.reopen(id) } }
            }
            stopped -> { v.claim?.let { k -> Main("Verify with supplier", color = Ink.Hold, icon = R.drawable.ic_call) { open("verify/${k.id}") } }; Second("Withdraw approval", enabled = !vm.busy) { vm.act { vm.repo.reopen(id) } } }
            decision == Decision.PAY -> SlideTo("Slide to approve ${Money.format(b.amountPaise)}", Ink.Pay, working = vm.busy) { vm.act { Gate.owner(a, tr("Approve ${Money.format(b.amountPaise)}"), "${v.supplier!!.name}, ${BillRule.mask(v.saved!!.accountNo)}"); vm.repo.approve(id) } }
            else -> {
                when (first!!.rule) {
                    Rule.ACCOUNT_CHANGED -> v.claim?.let { k -> Main("Verify with supplier", color = Ink.Hold, icon = R.drawable.ic_call) { open("verify/${k.id}") } } ?: Text("${v.supplier?.name} did not confirm this account. Ask for a corrected bill.")
                    Rule.NO_SAVED_ACCOUNT -> Main("Save their account", color = Ink.Hold) { open("party/${b.supplierId}") }
                    Rule.NO_DEAL_SLIP, Rule.DEAL_MISMATCH, Rule.AMOUNT_DIFFERS -> Main("Choose the right purchase", color = Ink.Hold, enabled = !vm.busy) { vm.act { link = vm.repo.dao.purchasesNow(b.supplierId!!).slips() } }
                    else -> Unit
                }
                if (first.rule == Rule.AMOUNT_DIFFERS) Second("The difference is right", color = Ink.Hold) { excuse = first }
                if (first.rule in BillRule.OWN_LIMITS) { Main("Wait, do not pay now", onClick = back); Second("Allow it this week", color = Ink.Warn) { excuse = first } }
                else if (first.rule in BillRule.OVERRIDABLE) { Main("Reject this bill", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.rejectBill(id) } }; Second("This is a genuine new bill") { excuse = first } }
                else Second("Reject this bill", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.rejectBill(id) } }
            }
        }
    } }) {
        if (live) {
            if (changed) Accounts(v.saved?.accountNo, v.claim?.accountNo ?: b.accountNo.orEmpty())
            v.verdict.findings.forEachIndexed { i, f -> Panel(edge = f.decision.look.color) { StatusChip(f.decision.look); Text(f.reason, style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium) } }
        }
        if (v.verdict.passed.isNotEmpty()) Panel { Text("Checks that passed", style = MaterialTheme.typography.titleSmall); v.verdict.passed.forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay, 20); Text(it, style = MaterialTheme.typography.bodySmall) } } }
        if (b.photo != null) Original("Bill photo", b.photo)
        if (log.isNotEmpty()) { Heading("What happened"); Panel { Timeline(log.map { Step(it.text, stamp(it.at), true, Ink.Navy) }) } }
    }
    excuse?.let { f -> val own = f.rule in BillRule.OWN_LIMITS; val gap = f.rule == Rule.AMOUNT_DIFFERS; Sheet(if (gap) "Accept the difference?" else if (own) "Go past your own limit?" else "Genuine new bill?", { excuse = null }) {
        var why by remember { mutableStateOf("") }; Text(f.reason); if (gap) Chips(listOf("GST on the bill", "Freight or hamali", "Rounding off", "Weight difference"), why, { it }) { why = it }; Entry(if (gap) "Why is it different?" else if (own) "Why pay it now?" else "Why is this a new bill?", why, { why = it }, lines = 2, hint = if (gap) "Check the bill in your hand first" else if (own) "For example: festival stock" else "For example: second truck on the same day"); Soft("The warning and your reason stay in the record. Every other check still applies."); Problem(vm.problem)
        Main("Continue the checks", enabled = why.trim().length >= 5 && !vm.busy) { vm.act { Gate.owner(a, tr(if (gap) "Accept the difference" else if (own) "Go past your own limit" else "Genuine new bill"), if (gap) "${v.supplier?.name.orEmpty()}, ${Money.format(b.amountPaise)}" else tr("Confirm it is you")); vm.repo.addException(id, f, why); excuse = null } }
    } }
    link?.let { ds -> Sheet("Choose the purchase", { link = null }) { if (ds.isEmpty()) { Text("No purchase is saved for ${v.supplier?.name}."); Main("Record the purchase") { link = null; open("order?kind=PURCHASE&party=${b.supplierId}") } } else Ledger(ds) { d -> Line("${d.deal.slipNo}, ${d.itemName}", d.deal.createdAt.toDay().format(dayFormat), Money.format(d.deal.amountPaise), onClick = { vm.act { vm.repo.linkDeal(id, d.deal.id); link = null } }) } } }
}
