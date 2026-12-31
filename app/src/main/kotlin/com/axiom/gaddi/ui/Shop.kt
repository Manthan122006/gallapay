package com.axiom.gaddi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.BuildConfig
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.*
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel class ShopVm @Inject constructor(val repo: Repo, val ops: Ops) : BaseVm() {
    val business = repo.dao.business(); val parties = repo.dao.parties(); val inbox = repo.dao.inbox(); val bills = repo.billViews(); val claims = repo.dao.allOpenClaims(); val week = repo.week(); val payments = repo.dao.allPayments(); val accounts = repo.dao.activeAccounts(); val log = repo.dao.audit()
}
/** Money that did not leave because the owner corrected or refused a bill the checks had stopped. Counted from the records, never estimated. */
fun saved(bills: List<BillView>) = bills.sumOf { v -> val b = v.bill; when { b.status == BillStatus.REJECTED && v.verdict.decision != Decision.PAY -> b.amountPaise; b.correctedPaise != null && b.status == BillStatus.PAID -> b.amountPaise - b.correctedPaise; else -> 0 } }
private fun BillView.due() = bill.dueDay ?: Long.MAX_VALUE
@Composable private fun Go() = Ico(R.drawable.ic_chevron_right, null, Ink.Soft)

/** Used, promised and left on one bar. The words beside it say the same, so the colours are never the only sign. */
@Composable private fun BudgetBar(w: WeekMoney) { val limit = w.budgetPaise ?: return; val all = maxOf(limit, w.paidPaise + w.promisedPaise, 1L).toFloat(); val left = w.leftPaise ?: 0
    Row(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(9.dp)).background(Ink.Wash).semantics { contentDescription = tr("${Money.format(w.paidPaise + w.promisedPaise)} of ${Money.format(limit)} used") }) {
        if (w.paidPaise > 0) Box(Modifier.weight(w.paidPaise / all).fillMaxHeight().background(Ink.Navy)); if (w.promisedPaise > 0) Box(Modifier.weight(w.promisedPaise / all).fillMaxHeight().background(Ink.Gold)); if (left > 0) Box(Modifier.weight(left / all).fillMaxHeight()) }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Key(Ink.Navy, "Paid ${Money.format(w.paidPaise)}"); if (w.promisedPaise > 0) Key(Ink.Gold, "Approved ${Money.format(w.promisedPaise)}") } }

@Composable fun Home(open: (String) -> Unit) {
    val vm: ShopVm = hiltViewModel(); val a = LocalActivity.current; val b by vm.business.collectAsStateWithLifecycle(null); val people by vm.parties.collectAsStateWithLifecycle(emptyList()); val inbox by vm.inbox.collectAsStateWithLifecycle(emptyList()); val all by vm.bills.collectAsStateWithLifecycle(null); val claims by vm.claims.collectAsStateWithLifecycle(emptyList()); val week by vm.week.collectAsStateWithLifecycle(null); val payments by vm.payments.collectAsStateWithLifecycle(emptyList()); val accounts by vm.accounts.collectAsStateWithLifecycle(emptyList()); val log by vm.log.collectAsStateWithLifecycle(emptyList())
    val bills = all ?: return Loading(); val name = if (a.staff) Mode.account(a)?.name ?: "Suresh" else Mode.account(a)?.name ?: b?.owner.orEmpty(); val hello = remember(Lang.now, name) { hello(a, name) }
    val live = bills.filter { it.live }.sortedWith(compareByDescending<BillView> { it.verdict.decision }.thenBy { it.due() }); val fresh = inbox.filter { it.status == InboxStatus.NEW }; val t = today().toEpochDay()
    val suppliers = people.filter { it.party.type == PartyType.SUPPLIER }; val owed = suppliers.sumOf { (-it.balancePaise).coerceAtLeast(0) }; val soon = live.filter { it.due() <= t + 6 }.sumOf { it.bill.leftPaise }; val free = week?.plan?.freePaise
    Page(hello ?: "GallaPay", color = Ink.Navy, actions = { IconButton({ open("settings") }) { Ico(R.drawable.ic_settings, "Settings", Color.White) } }, hero = {
        Soft(listOf(b?.name.orEmpty(), today().format(dates("EEEE d MMMM"))).filter { it.isNotEmpty() }.joinToString(", "), color = Ink.Mist); Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth().tap("Open budget and cash") { open("money") }) { Soft(if (free == null) "Cash left after wages" else if (free >= 0) "Free after wages and essentials" else "Short of what wages need", color = Ink.Mist); if (free == null) Text("Add your cash and wages", color = Ink.Thread, style = MaterialTheme.typography.headlineMedium) else Rolling(kotlin.math.abs(free), HeroStyle, if (free >= 0) Ink.Mint else Color(0xFFFFB38A)) }
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).tap("Open bills") { open("bills") }) { Soft("Bills to check", color = Ink.Mist); androidx.compose.material3.Text("${live.count { it.bill.status == BillStatus.OPEN } + fresh.size}", color = Color.White, style = AmountStyle) }
            Column(Modifier.weight(1.4f).tap("Open bills") { open("bills") }) { Soft("Due in 7 days", color = Ink.Mist); Rolling(soon, AmountStyle, Color.White) } }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().tap(shape = RoundedCornerShape(18.dp)) { open("ask") }.clip(RoundedCornerShape(18.dp)).background(Ink.Thread).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Ink.Navy, CircleShape), Alignment.Center) { Ico(R.drawable.ic_mic, null, Ink.Thread) }; Column(Modifier.weight(1f)) { Text("Ask about your payments", color = Ink.Navy, style = MaterialTheme.typography.titleLarge); Text("“Aaj kitne bill dene hain?”", color = Ink.Navy, style = MaterialTheme.typography.bodySmall) } }
    }) {
        val todo = fresh.sortedByDescending { it.kind == InboxKind.ACCOUNT_CHANGE }.take(5).map { i -> Todo(if (i.kind == InboxKind.BILL) "New bill to check" else i.title, i.line, i.icon, if (i.kind == InboxKind.ACCOUNT_CHANGE) Ink.Hold else Ink.Navy, "item/${i.id}") } +
            claims.map { k -> Todo(suppliers.firstOrNull { it.party.id == k.partyId }?.party?.name ?: "Supplier", "Asked to be paid on ${BillRule.mask(k.accountNo)}", R.drawable.ic_call, Ink.Hold, "verify/${k.id}", Look("VERIFY", Ink.Hold, R.drawable.ic_call)) } +
            live.take(6).map { v -> Todo(v.supplier?.name ?: "Unknown supplier", if (v.bill.ask != null) "Check asked: ${v.bill.ask}" else "Bill ${v.bill.billNo}, ${v.money()}", R.drawable.ic_receipt_long, v.look.color, "bill/${v.bill.id}", v.look) } + nudges(a, log, bills.isNotEmpty() && !Mode.isPractice(a))
        Heading("Needs you")
        if (todo.isEmpty()) Panel { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Column { Text("Nothing waiting", style = MaterialTheme.typography.titleMedium); Soft("New bills and account changes will show here.") } } }
        else Ledger(todo) { x -> Line(x.title, x.sub, icon = x.icon, tint = x.tint, trailing = { if (x.look != null) StatusChip(x.look) else Go() }, onClick = { open(x.to) }) }
        Heading("What you owe", end = "Suppliers") { open("suppliers") }
        Panel { Rolling(owed, AmountStyle, Ink.Text); Soft(suppliers.count { it.balancePaise < 0 }.let { if (it == 1) "To 1 supplier, from your khata" else "To $it suppliers, from your khata" }); HorizontalDivider(color = Ink.Line)
            val today = live.filter { it.due() <= t }; val later = live.filter { it.due() in t + 1..t + 6 }
            Fact("Due today or late", "${Money.format(today.sumOf { it.bill.leftPaise })} (${today.size})"); Fact("Coming in 6 days", "${Money.format(later.sumOf { it.bill.leftPaise })} (${later.size})")
            Fact("Waiting for your approval", "${live.count { it.bill.status == BillStatus.OPEN && it.verdict.decision == Decision.PAY }}"); Fact("Waiting for a bank check", "${claims.size}", color = if (claims.isEmpty()) Ink.Text else Ink.Hold); val stop = live.filter { it.verdict.decision != Decision.PAY }; Fact("On hold or blocked", "${Money.format(stop.sumOf { it.bill.leftPaise })} (${stop.size})", color = if (stop.isEmpty()) Ink.Text else Ink.Block) }
        week?.let { w -> Heading("This week's budget", end = "Open") { open("money") }
            Panel(onClick = { open("money") }) { if (w.budgetPaise == null) Text("No weekly budget is set.") else { val left = w.leftPaise!!; Row(verticalAlignment = Alignment.Bottom) { Column(Modifier.weight(1f)) { Soft(if (left >= 0) "Left this week" else "Over the budget"); Rolling(kotlin.math.abs(left), AmountStyle, if (left >= 0) Ink.Text else Ink.Block) }; Soft("of ${Money.format(w.budgetPaise)}") }; BudgetBar(w) }
                w.plan?.let { Fact("Kept for wages", Money.format(it.wagesPaise)) } } }
        val kept = remember(bills) { saved(bills) }; if (kept > 0) Panel(edge = Ink.Pay) { Soft("Stopped before it left"); Rolling(kept, AmountStyle, Ink.Pay); Soft("From bills you corrected or rejected after a warning.") }
        if (suppliers.isNotEmpty()) { val held = claims.map { it.partyId }.toSet(); val ok = accounts.map { it.partyId }.toSet(); Heading("Suppliers"); Ledger(suppliers.sortedByDescending { it.party.id in held }.take(4)) { s -> SupplierLine(s, s.party.id in held, s.party.id in ok, open) } }
        val by = remember(bills) { bills.associateBy { it.bill.id } }; val done = payments.filter { it.event == PayEvent.PAID }.take(4)
        if (done.isNotEmpty()) { Heading("Recent payments", end = "All") { open("payments") }; Ledger(done) { e -> val v = by[e.billId]; Line(v?.supplier?.name ?: "Supplier", "Bill ${v?.bill?.billNo.orEmpty()}, ${e.at.toDay().format(dayFormat)}", Money.format(e.amountPaise), onClick = { open("bill/${e.billId}") }) } }
    }
}

@Composable private fun SupplierLine(s: PartyBalance, held: Boolean, ok: Boolean, open: (String) -> Unit) = Line(s.party.name, if (s.balancePaise < 0) "You owe ${Money.format(-s.balancePaise)}" else if (s.balancePaise > 0) "Advance with them ${Money.format(s.balancePaise)}" else "All settled", icon = R.drawable.ic_storefront, tint = if (held) Ink.Hold else Ink.Navy,
    trailing = { StatusChip(if (held) Look("HOLD", Ink.Hold, R.drawable.ic_pause_circle) else if (ok) Look("ACCOUNT SAVED", Ink.Navy, R.drawable.ic_verified) else Look("NO ACCOUNT", Ink.Warn, R.drawable.ic_warning)) }, onClick = { open("party/${s.party.id}") })

@Composable fun Suppliers(open: (String) -> Unit) { val vm: ShopVm = hiltViewModel(); val all by vm.parties.collectAsStateWithLifecycle(null); val claims by vm.claims.collectAsStateWithLifecycle(emptyList()); val accounts by vm.accounts.collectAsStateWithLifecycle(emptyList()); var add by remember { mutableStateOf(false) }; var q by remember { mutableStateOf("") }
    val list = (all ?: return Loading()).filter { it.party.type == PartyType.SUPPLIER }; val held = claims.map { it.partyId }.toSet(); val ok = accounts.map { it.partyId }.toSet()
    LazyPage("Suppliers", actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Add a supplier") } }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_storefront, "No suppliers yet", "Add who you buy from, with the phone number and bank account you trust.", "Add a supplier") { add = true } }
        else { item { if (list.size > 6) Entry("Search", q, { q = it }); Soft("You owe ${Money.format(list.sumOf { (-it.balancePaise).coerceAtLeast(0) })} in all") }
            items(list.filter { it.party.name.contains(q.trim(), true) }.sortedWith(compareByDescending<PartyBalance> { it.party.id in held }.thenBy { it.balancePaise }), key = { it.party.id }) { s -> SupplierLine(s, s.party.id in held, s.party.id in ok, open); HorizontalDivider(color = Ink.Line) }
            item { Spacer(Modifier.height(14.dp)); Second("Record a purchase", icon = R.drawable.ic_shopping_cart) { open("order?kind=PURCHASE") }; Soft("What you agreed to buy, so the bill can be checked against it.", Modifier.padding(top = 6.dp)) } }
    }
    if (add) PartySheet(null, "", PartyType.SUPPLIER, { add = false }) { add = false; open("party/$it") }
}

// ---- Budget and cash ----

@Composable fun MoneyScreen(open: (String) -> Unit, back: () -> Unit) { val vm: ShopVm = hiltViewModel(); val a = LocalActivity.current; val w0 by vm.week.collectAsStateWithLifecycle(null); val bills by vm.bills.collectAsStateWithLifecycle(emptyList()); val b by vm.business.collectAsStateWithLifecycle(null); var edit by remember { mutableStateOf(false) }; val w = w0 ?: return Loading(); val biz = b ?: return Loading(); val p = w.plan
    val safe = listOfNotNull(w.leftPaise, p?.freePaise).minOrNull()
    Page("Budget and cash", back, color = Ink.Navy, hero = { Soft("Safe to pay now", color = Ink.Mist); if (safe == null) Text("Not set yet", color = Ink.Thread, style = HeroStyle) else Rolling(safe.coerceAtLeast(0), HeroStyle, if (safe > 0) Ink.Mint else Color(0xFFFFB38A)); Soft(if (safe == null) "Add your cash, wages and weekly budget." else if (safe <= 0) "Nothing is free. New payments go on HOLD." else if (p != null && p.freePaise == safe) "Your cash after wages decides this." else "Your weekly budget decides this.", color = Ink.Mist) }) {
        Heading("Weekly budget"); Panel { if (w.budgetPaise == null) Text("No weekly budget is set.") else { Fact("Budget", Money.format(w.budgetPaise), true); BudgetBar(w); val left = w.leftPaise!!; Fact(if (left >= 0) "Left" else "Over", Money.format(kotlin.math.abs(left)), true, if (left >= 0) Ink.Text else Ink.Block); Soft("The week runs from Monday to Sunday.") } }
        Heading("Cash and wages"); if (p == null) Panel { Text("Add your cash and what must stay for wages, and GallaPay will hold any payment that eats into it.") } else Panel { Fact("Cash in hand and bank", Money.format(p.cashPaise), true); if (p.promisedPaise > 0) Fact("Approved, not paid yet", "−${Money.format(p.promisedPaise)}"); Fact("Wages", "−${Money.format(p.wagesPaise)}"); Fact("Rent and essentials", "−${Money.format(p.essentialsPaise)}"); Perforation(); Fact(if (p.freePaise >= 0) "Free to pay" else "Short", Money.format(kotlin.math.abs(p.freePaise)), true, if (p.freePaise >= 0) Ink.Pay else Ink.Block)
            if (p.expectedPaise > 0) { HorizontalDivider(color = Ink.Line); Fact("Expected collections", Money.format(p.expectedPaise)); Soft((p.expectedDay?.let { "Expected ${dayIn(it.toEpochDay())}. " } ?: "") + "Not counted until you record that it arrived.") }; biz.cashAt?.let { Soft("Cash last updated ${stamp(it)}") } }
        Problem(vm.problem)
        if (a.staff) Soft("Only the owner can change these.") else Second("Change these figures", icon = R.drawable.ic_edit_note) { edit = true }
        val wait = bills.filter { it.bill.status == BillStatus.OPEN && it.bill.leftPaise > 0 && it.verdict.findings.all { f -> f.rule in BillRule.OWN_LIMITS } }; val plan = remember(wait, safe) { PayPlan.of(wait.map { Triple(it.bill.id, it.bill.leftPaise, it.bill.dueDay) }, safe ?: Long.MAX_VALUE) }; val by = bills.associateBy { it.bill.id }
        Heading("Who to pay first"); if (plan.isEmpty()) Soft("No checked bill is waiting.") else { Ledger(plan) { l -> val v = by.getValue(l.id); Line(v.supplier?.name.orEmpty(), "Bill ${v.bill.billNo}" + (l.dueDay?.let { ", pay by ${dayIn(it)}" } ?: ""), Money.format(l.leftPaise), trailing = { StatusChip(if (l.nowPaise > 0) Look("NOW", Ink.Pay, R.drawable.ic_check) else Look("WAIT", Ink.Hold, R.drawable.ic_history)) }, onClick = { open("bill/${l.id}") }) }; Soft("A suggestion by due date. You decide each bill yourself.") }
        val stuck = bills.count { it.bill.status == BillStatus.OPEN && it.verdict.findings.any { f -> f.rule !in BillRule.OWN_LIMITS } }; if (stuck > 0) Soft("$stuck more ${if (stuck == 1) "bill is" else "bills are"} stopped for other reasons.")
    }
    if (edit) MoneyEdit(vm, biz) { edit = false }
}
@Composable private fun MoneyEdit(vm: ShopVm, b: Business, close: () -> Unit) = Sheet("Budget and cash", close) { val a = LocalActivity.current
    fun rs(p: Long?) = p?.let(::plain).orEmpty()
    fun bad(s: String) = s.isNotBlank() && Money.parse(s) == null
    var week by remember { mutableStateOf(rs(b.weeklyBudgetPaise)) }; var cash by remember { mutableStateOf(rs(b.cashPaise)) }; var wages by remember { mutableStateOf(rs(b.weeklyFixedPaise)) }; var must by remember { mutableStateOf(rs(b.essentialPaise)) }; var come by remember { mutableStateOf(rs(b.expectedPaise)) }; var on by remember { mutableStateOf(b.expectedDay) }; val t = today().toEpochDay()
    Entry("Weekly payment budget (₹)", week, { week = it }, number = true, error = bad(week)); Entry("Cash in hand and bank (₹)", cash, { cash = it }, number = true, error = bad(cash), hint = "Count it today. Payments made here are taken off by themselves."); Entry("Keep for wages (₹)", wages, { wages = it }, number = true, error = bad(wages)); Entry("Rent and other essentials (₹)", must, { must = it }, number = true, error = bad(must))
    Entry("Collections you expect (₹)", come, { come = it }, number = true, error = bad(come), hint = "Shown to you, but never counted as cash"); if ((Money.parse(come) ?: 0) > 0) Chips(listOf(t + 1, t + 2, t + 3, t + 7), on, ::dayWord) { on = it }
    val next = b.copy(weeklyBudgetPaise = Money.parse(week), cashPaise = Money.parse(cash), cashAt = if (Money.parse(cash) != b.cashPaise) nowMs() else b.cashAt, weeklyFixedPaise = Money.parse(wages), essentialPaise = Money.parse(must), expectedPaise = Money.parse(come), expectedDay = if ((Money.parse(come) ?: 0) > 0) on else null)
    Soft("Changing these can let more money out, so it needs your PIN."); Problem(vm.problem)
    Main("Save", enabled = next != b && listOf(week, cash, wages, must, come).none(::bad) && !vm.busy) { vm.act { Gate.owner(a, tr("Change budget and cash"), b.name); vm.ops.settings(next, "budget ${next.weeklyBudgetPaise?.let(Money::format) ?: "none"}, cash ${next.cashPaise?.let(Money::format) ?: "none"}, wages ${next.weeklyFixedPaise?.let(Money::format) ?: "none"}, essentials ${next.essentialPaise?.let(Money::format) ?: "none"}"); close() } }
}

// ---- Ask ----

private val questions = mapOf(Tongue.HI to listOf("मेरे सप्लायर का कितना पेमेंट बाकी है?", "आज कितने बिल देने हैं?", "बिल को होल्ड क्यों किया?", "किसी सप्लायर का बैंक खाता बदला है क्या?", "कितना खर्च कर सकते हैं?"), Tongue.MR to listOf("पुरवठादारांचे किती पैसे बाकी आहेत?", "आज किती बिले द्यायची आहेत?", "बिल का थांबवले?", "कोणाचे बँक खाते बदलले आहे का?", "बजेट किती शिल्लक आहे?"), Tongue.EN to listOf("How much is pending to my suppliers?", "How many bills to pay today?", "Why is this bill on hold?", "Has any bank account changed?", "How much can I spend?"))
@Composable fun AskScreen(bill: String?, open: (String) -> Unit, back: () -> Unit) { val vm: ShopVm = hiltViewModel(); val c = LocalContext.current; var lang by remember { mutableStateOf(spoken(c)) }; var q by remember { mutableStateOf("") }; var a by remember { mutableStateOf<Answer?>(null) }; val bills by vm.bills.collectAsStateWithLifecycle(emptyList())
    val speaker = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { speaker.close() } }
    fun ask(t: String) { q = t; vm.act { val who = MandiReader.match(MandiReader.tidy(t), vm.repo.knownSuppliers()).takeIf { it.sure == Sure.HIGH }?.value; a = Answers.of(t, vm.repo.askFacts(), lang, who, bill).also { speaker.say(it.text, lang, true) } } }
    Page("Ask", back, color = Ink.Navy, hero = { SpeakPanel(questions[lang]?.get(1).orEmpty(), onLang = { lang = it }, beforeListening = { speaker.hush() }) { t, last -> q = t; if (last) ask(t) } }) {
        a?.let { x -> Panel(edge = Ink.Gold) { if (q.isNotBlank()) Soft("“$q”"); androidx.compose.material3.Text(x.text, style = MaterialTheme.typography.titleLarge); TextButton({ speaker.say(x.text, lang) }) { Ico(R.drawable.ic_volume_up, null, Ink.Navy, 20); Spacer(Modifier.width(6.dp)); Text("Say it again") } }
            bills.filter { it.bill.id in x.billIds }.takeIf { it.isNotEmpty() }?.let { l -> Ledger(l) { v -> Line(v.supplier?.name ?: "Unknown supplier", "Bill ${v.bill.billNo}, ${v.money()}", trailing = { StatusChip(v.look) }, onClick = { open("bill/${v.bill.id}") }) } } }
        Problem(vm.problem ?: speaker.problem); Heading("Try one of these"); Ledger(questions[lang] ?: questions.getValue(Tongue.HI)) { t -> Line(t, icon = R.drawable.ic_forum, onClick = { ask(t) }) }
        Entry("Or type your question", q, { q = it }); Second("Ask", enabled = q.isNotBlank() && !vm.busy) { ask(q) }; Soft("Answers use only your saved records. GallaPay cannot pay, approve or change anything from here.")
    } }

// ---- Demo week ----

@Composable fun DemoWeek(back: () -> Unit) { val a = LocalActivity.current; val on = if (Mode.isPractice(a)) Mode.demoDay(a) else 0; val monday = CashRule.weekStart(java.time.LocalDate.now())
    Page("Demo week", back) { Text("One shop, six days. Each day brings one bill. Tap a day to start it fresh, as often as you like."); Soft("Everything here is made up and kept in its own file. Your own shop is never touched.")
        DemoDay.entries.forEachIndexed { i, d -> val here = on == i + 1; Panel(onClick = { a.demo(i + 1) }, edge = if (here) Ink.Gold else null) { Row(verticalAlignment = Alignment.CenterVertically) { Soft(monday.plusDays(i.toLong()).format(dates("EEEE")), Modifier.weight(1f)); StatusChip(d.expect.look) }; Text(d.title, style = MaterialTheme.typography.titleLarge); Text(d.what, style = MaterialTheme.typography.bodySmall); if (here) Soft("Open now. Tap to start it again.", color = Ink.Gold) } }
        if (on > 0) { Heading("See it as the munim"); Panel { Text("The munim can add bills and answer checks, but cannot approve, pay, or change limits and accounts. The limits are in the records themselves, not only in the buttons."); Second(if (a.staff) "Back to the owner" else "Open as Suresh, the munim", icon = R.drawable.ic_group) { a.demoAs(!a.staff) } }
            Second("Leave the demo", icon = R.drawable.ic_logout) { a.demo(null) } }
    } }

@Composable fun ComingNext(back: () -> Unit) = Page("Coming next", back) { Text("GallaPay does one job today: it checks a supplier's bill before you pay. These come after it.")
    @Composable fun group(title: String, note: String, rows: List<Triple<String, String, Int>>) { Heading(title); Soft(note); Ledger(rows) { (t, s, i) -> Line(t, s, icon = i) } }
    group("Built and tested, not shown yet", "These work in our earlier app and share the same records.", listOf(Triple("Customer khata and reminders", "Who owes you, and a polite reminder", R.drawable.ic_menu_book), Triple("Stock and sales", "What came in, what went out, and the margin", R.drawable.ic_inventory_2), Triple("Supplier rate comparison", "Rates, quality and regularity side by side", R.drawable.ic_storefront), Triple("Broker deals and dalali", "Match buyers and sellers", R.drawable.ic_handshake), Triple("GST invoices", "Bills for your own customers", R.drawable.ic_receipt_long)))
    group("Planned", "These need partners or approvals first. None of them works today.", listOf(Triple("Real bank payments", "Through a licensed payment partner, after your approval", R.drawable.ic_account_balance_wallet), Triple("Bank account name check", "Confirm the account holder's name with the bank", R.drawable.ic_verified), Triple("Bills from WhatsApp by themselves", "Today you share them to GallaPay", R.drawable.ic_forum), Triple("Smarter reading of handwritten bills", "Today unclear lines are marked for you to check", R.drawable.ic_document_scanner))) }

// ---- More ----

@Composable fun ShopMore(open: (String) -> Unit) = Page("More") { val a = LocalActivity.current; val demo = Mode.isPractice(a)
    @Composable fun group(title: String, rows: List<Pair<Triple<String, String, Int>, String>>) { Heading(title); Ledger(rows) { (t, r) -> Line(t.first, t.second, icon = t.third, trailing = { Go() }, onClick = { open(r) }) } }
    group("Money", listOf(Triple("Budget and cash", "Weekly budget, wages and what is free", R.drawable.ic_account_balance_wallet) to "money", Triple("Payments", "Every payment with its reference", R.drawable.ic_receipt_long) to "payments", Triple("Ask about your payments", "Speak or type a question", R.drawable.ic_mic) to "ask"))
    group("Records", listOfNotNull(Triple("Record of everything", "Who did what, when and why", R.drawable.ic_history) to "audit", Triple("Goods list", "Names and bag weights", R.drawable.ic_inventory_2) to "items", if (a.staff) null else Triple("What the munim wrote", "Look over their entries", R.drawable.ic_group) to "munim"))
    group("GallaPay", listOfNotNull(Triple("Demo week", if (demo) "Change the day or start it again" else "Six days with made-up bills", R.drawable.ic_event) to "demo", Triple("Settings", "Language, business, people and login", R.drawable.ic_settings) to "settings", if (a.staff || demo) null else Triple("Backup", backupLine(LocalContext.current), R.drawable.ic_backup) to "backup", Triple("Coming next", "What we plan after this", R.drawable.ic_trending_up) to "next"))
}

@Composable fun ShopSettings(open: (String) -> Unit, back: () -> Unit) { val vm: ShopVm = hiltViewModel(); val a = LocalActivity.current; val b by vm.business.collectAsStateWithLifecycle(null); val biz = b ?: return Loading(); val me = Mode.account(a); var name by remember(biz) { mutableStateOf(biz.name) }
    Page("Settings", back) { Heading("Language"); Panel { Text("Screen language", style = MaterialTheme.typography.titleSmall); Chips(Show.entries - Show.GU, Lang.now, { it.label }) { Mode.choose(a, "lang", it.name); Lang.use(a, it) }; var v by remember { mutableStateOf(spoken(a)) }; Text("Voice language", style = MaterialTheme.typography.titleSmall); Chips(Tongue.entries - Tongue.GU, v, { it.label }) { v = it; Mode.choose(a, "voice", it.name) } }
        Heading("People and login"); Ledger(listOf(1, 2, 3).filter { it != 3 || me != null && !me.staff }) { when (it) { 1 -> Line(me?.name ?: "Demo account", if (me == null) "Made-up data, no login" else "PIN, fingerprint and log out", icon = R.drawable.ic_lock, trailing = { Go() }, onClick = { open("account") }); 2 -> Line("Greeting", greetOf(a).label(Lang.now), icon = R.drawable.ic_language, trailing = { Go() }, onClick = { open("taste") }); else -> Line("Munim", "Let someone add bills. Only you approve.", icon = R.drawable.ic_group, trailing = { Go() }, onClick = { open("team") }) } }
        Heading("Money limits"); Ledger(listOf(1)) { Line("Budget and cash", "Weekly budget, cash, wages and essentials", icon = R.drawable.ic_account_balance_wallet, trailing = { Go() }, onClick = { open("money") }) }
        if (!a.staff) { Heading("Your business"); Panel { Entry("Business name", name, { name = it.take(60) }, error = name.isBlank()); Problem(vm.problem); if (name.trim() != biz.name) Main("Save", enabled = name.isNotBlank() && !vm.busy) { vm.act { vm.ops.settings(biz.copy(name = name.trim()), "business name") } } } }
        Panel { Text("About", style = MaterialTheme.typography.titleMedium); Soft("GallaPay ${BuildConfig.VERSION_NAME}, by Team AXIOM. It works without the internet. Records are encrypted on this phone, and bill photos stay in the app's private storage."); Soft("AI reads. Fixed rules decide. You approve. GallaPay never moves money.") }
    } }

private enum class Kind(val label: String, val rx: Regex) { ALL("All", Regex("")), DECISIONS("Decisions", Regex("approved|rejected|on hold|chose|moved|allowed|genuine|difference|looked at|went back|asked for a check|answered|Withdr", RegexOption.IGNORE_CASE)), CHECKS("Bill checks", Regex(": (?:PAY|HOLD|BLOCK|WARN)\\.")), PAYMENTS("Payments", Regex("^(?:Simulated payment|Payment)|paid bill", RegexOption.IGNORE_CASE)), ACCOUNTS("Bank accounts", Regex("account|call to the saved", RegexOption.IGNORE_CASE)) }
@Composable fun ShopLog(open: (String) -> Unit, back: () -> Unit) { val vm: ShopVm = hiltViewModel(); val c = LocalContext.current; val all by vm.log.collectAsStateWithLifecycle(null); val biz by vm.business.collectAsStateWithLifecycle(null); val bills by vm.bills.collectAsStateWithLifecycle(emptyList()); var kind by remember { mutableStateOf(Kind.ALL) }; var q by remember { mutableStateOf("") }; val log = all ?: return Loading()
    val shown = remember(log, kind, q) { log.filter { kind.rx.containsMatchIn(it.text) && (q.isBlank() || it.text.contains(q.trim(), true) || it.by.contains(q.trim(), true)) } }; val ids = remember(bills) { bills.map { it.bill.id }.toSet() }
    LazyPage("Record", back, actions = { if (shown.isNotEmpty()) IconButton({ vm.act { Slip.send(c, Slip.paper(c, "GallaPay record", "Record", "${biz?.name.orEmpty()}   ${kind.label}, latest ${shown.size.coerceAtMost(500)} entries", shown.take(500).map { Triple(stamp(it.at), it.text.replace("\n", " ") + if (it.by.isEmpty()) "" else " (${it.by}, munim)", "") }, "Entries are added by GallaPay and cannot be edited or deleted.", Mode.isPractice(c)), "application/pdf", "Share the record") } }) { Ico(R.drawable.ic_share, "Share as PDF") } }) {
        item { Problem(vm.problem); Entry("Search the record", q, { q = it }); Spacer(Modifier.height(6.dp)); Chips(Kind.entries, kind, { it.label }) { kind = it }; Soft("Entries are added by themselves and cannot be edited or deleted.", Modifier.padding(vertical = 6.dp)); if (shown.isEmpty()) Soft("Nothing here.") }
        shown.groupBy { it.at.toDay() }.forEach { (d, rows) -> item(key = "d$d") { Heading(dayWord(d.toEpochDay())) }; items(rows, key = { it.seq }) { e -> val to = e.refId?.takeIf { it in ids }; Row((if (to != null) Modifier.tap("Open the bill") { open("bill/$to") } else Modifier).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Soft(stamp(e.at).substringAfter(", "), Modifier.width(68.dp)); Column(Modifier.weight(1f)) { Text(e.text, style = MaterialTheme.typography.bodySmall); if (e.by.isNotEmpty()) Soft("By ${e.by}, munim", color = Ink.Gold) }; if (to != null) Go() }; HorizontalDivider(color = Ink.Line) } }
    } }
