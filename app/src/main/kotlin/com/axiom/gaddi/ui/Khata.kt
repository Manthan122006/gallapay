package com.axiom.gaddi.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.*
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Says who owes whom in words, not only in colour. */
fun owes(p: Long) = when { p > 0 -> "Owes you ${Money.format(p)}"; p < 0 -> "You owe ${Money.format(-p)}"; else -> "All settled" }

@HiltViewModel class KhataVm @Inject constructor(val repo: Repo) : BaseVm() { val parties = repo.dao.parties() }

@Composable fun Khata(open: (String) -> Unit) {
    val vm: KhataVm = hiltViewModel(); val all by vm.parties.collectAsStateWithLifecycle(null); var q by remember { mutableStateOf("") }; var type by remember { mutableStateOf<PartyType?>(null) }; var add by remember { mutableStateOf(false) }
    val list = all ?: return Loading()
    Page("Khata", actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Add a person or business") } }) {
        if (list.isEmpty()) Empty(R.drawable.ic_menu_book, "Your khata is empty", "Add a buyer or supplier, or confirm a deal and it will appear here.", "Add a party") { add = true }
        else {
            Entry("Search", q, { q = it }); Chips(PartyType.entries, type, { it.label + "s" }) { type = if (type == it) null else it }
            val shown = list.filter { (type == null || it.party.type == type) && it.party.name.contains(q.trim(), true) }
            if (shown.isEmpty()) Soft("No one matches.", Modifier.padding(16.dp)) else Panel { shown.forEach { p ->
                val over = p.party.creditLimitPaise?.let { p.balancePaise > it } == true
                Line(p.party.name, owes(p.balancePaise) + if (over) " · over limit" else "", icon = if (p.party.type == PartyType.SUPPLIER) R.drawable.ic_storefront else R.drawable.ic_person, trailing = { if (over) StatusChip(Decision.WARN.look) else Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open("party/${p.party.id}") })
            } }
        }
    }
    if (add) PartySheet(null, "", PartyType.BUYER, { add = false }) { add = false; open("party/$it") }
}

@Composable fun PartySheet(old: Party?, name0: String, type0: PartyType, close: () -> Unit, saved: (String) -> Unit) {
    val vm: KhataVm = hiltViewModel(); val a = LocalActivity.current
    var name by remember { mutableStateOf(old?.name ?: name0) }; var type by remember { mutableStateOf(old?.type ?: type0) }; var phone by remember { mutableStateOf(old?.phone.orEmpty()) }; var also by remember { mutableStateOf(old?.aliases.orEmpty()) }
    var limit by remember { mutableStateOf(old?.creditLimitPaise?.let { Money.format(it).removePrefix("₹") }.orEmpty()) }
    Sheet(if (old == null) "Add to khata" else "Edit ${old.name}", close) {
        Entry("Name", name, { name = it }); if (old == null) Chips(PartyType.entries, type, { it.label }) { type = it }
        Entry("Phone", phone, { phone = it }, number = true, hint = if (type == PartyType.SUPPLIER) "Used to verify bank account changes. Enter a number you trust." else null)
        if (type == PartyType.BUYER) Entry("Credit limit (₹)", limit, { limit = it }, number = true, hint = "Leave empty for no limit", error = limit.isNotBlank() && Money.parse(limit) == null)
        Entry("Other names or spellings", also, { also = it }, hint = "Separate with commas. Add the Hindi or Gujarati spelling so voice finds them.")
        Problem(vm.problem)
        val save = { vm.act { saved(vm.repo.saveParty(old?.id, name, type, phone, if (type == PartyType.BUYER && limit.isNotBlank()) Money.parse(limit) else null, also)) } }
        // The saved number is what proves an account change, so changing it needs the owner.
        Main("Save", enabled = name.isNotBlank() && !vm.busy && (limit.isBlank() || Money.parse(limit) != null)) { if (old?.phone != null && old.phone != phone.trim()) Owner.ask(a, "Change saved number", old.name, { vm.problem = it }) { save() } else save() }
    }
}

@Composable fun PartyScreen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: KhataVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val dao = vm.repo.dao
    val pb by remember(id) { dao.party(id) }.collectAsStateWithLifecycle(null); val ledger by remember(id) { dao.ledger(id) }.collectAsStateWithLifecycle(emptyList()); val deals by remember(id) { dao.dealsOf(id) }.collectAsStateWithLifecycle(emptyList())
    val accounts by remember(id) { dao.accounts(id) }.collectAsStateWithLifecycle(emptyList()); val claims by remember(id) { dao.claims(id) }.collectAsStateWithLifecycle(emptyList()); val quality by remember(id) { dao.quality(id) }.collectAsStateWithLifecycle(emptyList()); val quotes by remember(id) { dao.quotesOf(id) }.collectAsStateWithLifecycle(emptyList())
    var edit by remember { mutableStateOf(false) }; var money by remember { mutableStateOf(false) }; var account by remember { mutableStateOf(false) }
    val x = pb ?: return Loading(); val p = x.party; val supplier = p.type == PartyType.SUPPLIER
    Page(p.name, back, actions = { IconButton({ edit = true }) { Ico(R.drawable.ic_edit_note, "Edit") } }) {
        Panel {
            Soft(when { x.balancePaise > 0 -> "${p.name} owes you"; x.balancePaise < 0 -> "You owe ${p.name}"; else -> "All settled" }); Amount(kotlin.math.abs(x.balancePaise))
            p.creditLimitPaise?.let { l -> Fact("Credit limit", Money.format(l)); if (x.balancePaise > l) StatusChip(Decision.WARN.look) }
            Fact("Phone", p.phone ?: "Not saved")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Second("Call", Modifier.weight(1f), p.phone != null, icon = R.drawable.ic_call) { if (!Hops.dial(c, p.phone!!)) vm.problem = "No phone app found. Number: ${p.phone}" }
            Second("Add money", Modifier.weight(1f), icon = R.drawable.ic_add) { money = true }
        }
        Problem(vm.problem)
        Main(if (supplier) "Buy from ${p.name}" else "Sell to ${p.name}") { open("order?kind=${if (supplier) "PURCHASE" else "SALE"}&party=$id") }
        if (supplier) {
            Heading("Bank account"); val active = accounts.firstOrNull { it.active }; val pending = claims.filter { it.status == ClaimStatus.OPEN }
            Panel(edge = if (pending.isEmpty()) Ink.Line else Ink.Hold) {
                if (active == null) { Text("No account saved"); Soft("Bills from ${p.name} stay on HOLD until you save one."); Second("Save account") { account = true } }
                else { Line(BillRule.mask(active.accountNo), "${active.how} · ${active.savedAt.toDay().format(dayFormat)}", icon = R.drawable.ic_verified); pending.forEach { k -> Line("Asked to change to ${BillRule.mask(k.accountNo)}", k.source, trailing = { StatusChip(Decision.HOLD.look) }, onClick = { open("verify/${k.id}") }) }; TextButton({ open("claim?party=$id") }) { Text("They say the account changed") } }
            }
            if (quality.isNotEmpty()) { Heading("Quality"); Panel { Text("${quality.take(6).count { it.rating == Quality.GOOD }} of last ${quality.take(6).size} deliveries good", style = MaterialTheme.typography.titleMedium); Soft(quality.take(6).joinToString(" · ") { it.rating.name.lowercase() } + " (newest first)") } }
            if (quotes.isNotEmpty()) { Heading("Rates given"); Panel { quotes.forEach { q -> Fact(java.time.LocalDate.ofEpochDay(q.day).format(dayFormat), "${Money.format(q.ratePaise)}/${q.unit.label}") } } }
        }
        Heading("Deals"); if (deals.isEmpty()) Soft("No deals yet.") else Panel { deals.take(20).forEach { d -> Line(d.itemName, "${d.deal.slipNo} · ${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label} · ${d.deal.createdAt.toDay().format(dayFormat)}", Money.format(d.deal.amountPaise), onClick = { open("deal/${d.deal.id}") }) } }
        Heading("Khata entries"); if (ledger.isEmpty()) Soft("No entries yet.") else Panel { ledger.take(50).forEach { l -> Line(l.note, l.at.toDay().format(dayFormat), (if (l.amountPaise > 0) "+" else "−") + Money.format(kotlin.math.abs(l.amountPaise)), if (l.amountPaise > 0) Ink.Text else Ink.Pay) } }
    }
    if (edit) PartySheet(p, p.name, p.type, { edit = false }) { edit = false }
    if (money) Sheet("Add money", { money = false }) {
        var amt by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var got by remember { mutableStateOf(!supplier) }; val action = remember { newId() }
        Chips(listOf(true, false), got, { if (it) "${p.name} paid me" else "I paid ${p.name}" }) { got = it }
        Entry("Amount (₹)", amt, { amt = it }, number = true, error = amt.isNotEmpty() && Money.parse(amt) == null); Entry("Note", note, { note = it }, hint = "Cash, UPI, cheque…"); Soft("This only records money that has already moved. Entries cannot be edited later."); Problem(vm.problem)
        Main("Save entry", enabled = (Money.parse(amt) ?: 0) > 0 && !vm.busy) { vm.act { vm.repo.recordMoney(action, id, Money.parse(amt)!!, got, note); money = false } }
    }
    if (account) Sheet("Save account", { account = false }) {
        var no by remember { mutableStateOf("") }; var ifsc by remember { mutableStateOf("") }
        Entry("Account number", no, { no = it }, number = true); Entry("IFSC", ifsc, { ifsc = it }); Soft("Enter it from a cheque or passbook, or after calling ${p.name}. Not from a forwarded message."); Problem(vm.problem)
        Main("Confirm and save", icon = R.drawable.ic_fingerprint, enabled = no.isNotBlank() && !vm.busy) { Owner.ask(a, "Save bank account", p.name, { vm.problem = it }) { vm.act { vm.repo.addFirstAccount(id, no, ifsc); account = false } } }
    }
}

@Composable fun ClaimForm(partyId: String?, inboxId: String?, saved: (String) -> Unit, back: () -> Unit) {
    val vm: KhataVm = hiltViewModel(); val all by vm.parties.collectAsStateWithLifecycle(emptyList()); var who by remember { mutableStateOf(partyId) }; var no by remember { mutableStateOf("") }; var ifsc by remember { mutableStateOf("") }; var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(inboxId) { inboxId?.let { vm.repo.dao.inboxNow(it) }?.let { i -> text = i.text; val b = MandiReader.readBill(i.text, vm.repo.knownSuppliers()); who = b.supplier.value ?: who; no = b.accountNo.value.orEmpty(); ifsc = b.ifsc.value.orEmpty() } }
    Page("Account change", back, bottom = { Problem(vm.problem); Main("Put payments on HOLD", color = Ink.Hold, icon = R.drawable.ic_pause_circle, enabled = who != null && no.isNotBlank() && !vm.busy) { vm.act { saved(vm.repo.claim(who!!, no, ifsc.ifBlank { null }, if (inboxId != null) "Message" else "Told to owner", inboxId)) } } }) {
        text?.let { Original(it, null) }
        Text("Nothing changes yet. Gaddi keeps the old account and holds payments until you verify."); Pick("Supplier", all.firstOrNull { it.party.id == who }?.party?.name, all.filter { it.party.type == PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name) }, { who = it })
        Entry("New account number", no, { no = it }, number = true); Entry("IFSC", ifsc, { ifsc = it })
    }
}

@Composable fun Verify(id: String, back: () -> Unit) {
    val vm: KhataVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; var tick by remember { mutableIntStateOf(0) }
    var claim by remember { mutableStateOf<AccountClaim?>(null) }; var party by remember { mutableStateOf<Party?>(null) }; var old by remember { mutableStateOf<BankAccount?>(null) }; var can by remember { mutableStateOf(false) }
    LaunchedEffect(id, tick) { val k = vm.repo.dao.claimNow(id); party = k?.let { vm.repo.dao.partyNow(it.partyId) }; old = k?.let { vm.repo.dao.accountNow(it.partyId) }; can = k != null && vm.repo.canVerify(k); claim = k }
    val k = claim ?: return Loading(); val p = party ?: return Loading()
    Page("Verify account", back, bottom = {
        Problem(vm.problem)
        if (k.status != ClaimStatus.OPEN) Main("Done", onClick = back) else {
            Main("${if (k.calledAt != null) "Call again" else "Call saved number"}", icon = R.drawable.ic_call, enabled = can && !vm.busy) { if (Hops.dial(c, p.phone!!)) vm.act { vm.repo.called(id); tick++ } else vm.problem = "This device has no phone app. Open Gaddi on the phone you call from." }
            if (k.calledAt != null) { Second("They confirmed it. Save new account", color = Ink.Pay, icon = R.drawable.ic_fingerprint, enabled = !vm.busy) { Owner.ask(a, "Save new account ${BillRule.mask(k.accountNo)}", "${p.name} confirmed it on the saved number", { vm.problem = it }) { vm.act { vm.repo.verifyClaim(id); tick++ } } } }
            Second("They did not ask for this", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.rejectClaim(id); tick++ } }
        }
    }) {
        when (k.status) {
            ClaimStatus.OPEN -> StatusChip(Decision.HOLD.look); ClaimStatus.VERIFIED -> StatusChip(Look("VERIFIED", Ink.Pay, R.drawable.ic_verified)); ClaimStatus.REJECTED -> StatusChip(Look("NOT CHANGED", Ink.Block, R.drawable.ic_block))
        }
        Text(when (k.status) { ClaimStatus.OPEN -> "Is ${p.name}'s account really changing?"; ClaimStatus.VERIFIED -> "New account saved"; ClaimStatus.REJECTED -> "Old account kept" }, style = MaterialTheme.typography.headlineMedium)
        Panel { if (k.status == ClaimStatus.OPEN || k.status == ClaimStatus.REJECTED) Fact("Saved account", old?.let { BillRule.mask(it.accountNo) } ?: "None", true); Fact(if (k.status == ClaimStatus.VERIFIED) "Account now" else "Asked to pay", BillRule.mask(k.accountNo), true); Fact("Came from", k.source) }
        if (k.status == ClaimStatus.OPEN) if (can) Panel { Fact("Number you saved", p.phone!!, true); Text("Call this number. Never use a number given in the new message or bill."); Soft("Your fingerprint proves it is you. Only the call proves the account is theirs.") }
        else Panel(edge = Ink.Hold) { Text("No trusted number to call", style = MaterialTheme.typography.titleMedium); Text("There was no phone number saved for ${p.name} before this request. A number added later cannot prove it. Keep paying the saved account, or meet them in person.") }
    }
}
