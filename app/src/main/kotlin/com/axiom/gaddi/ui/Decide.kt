package com.axiom.gaddi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.*
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.delay

@HiltViewModel class BillVm @Inject constructor(val repo: Repo) : BaseVm() { val bills = repo.billViews(); val inbox = repo.dao.inbox(); val week = repo.week(); val payments = repo.dao.allPayments() }

val BillView.look get() = when (bill.status) { BillStatus.PAID -> Look("PAID", Ink.Pay, R.drawable.ic_check_circle); BillStatus.REJECTED -> Look("REJECTED", Ink.Soft, R.drawable.ic_close); BillStatus.OPEN -> verdict.decision.look
    BillStatus.APPROVED -> if (verdict.decision != Decision.PAY) verdict.decision.look else Look("APPROVED", Ink.Pay, R.drawable.ic_fingerprint); BillStatus.HANDED_OFF -> Look("PENDING", Ink.Navy, R.drawable.ic_history) }
internal val BillView.live get() = bill.status in listOf(BillStatus.OPEN, BillStatus.APPROVED, BillStatus.HANDED_OFF)
/** The amount in one line, with what was billed when the owner pays less. */
internal fun BillView.money() = when { bill.status == BillStatus.PAID || bill.status == BillStatus.REJECTED -> Money.format(bill.payablePaise); bill.paidPaise > 0 -> "${Money.format(bill.leftPaise)} left"; else -> Money.format(bill.payablePaise) }

private enum class Pile(val label: String, val has: (BillView) -> Boolean) { DECIDE("To decide", { it.live }), STOPPED("Stopped", { it.live && it.verdict.decision != Decision.PAY }), READY("Ready", { it.live && it.verdict.decision == Decision.PAY }), DONE("Paid", { it.bill.status == BillStatus.PAID }), NO("Rejected", { it.bill.status == BillStatus.REJECTED }) }

@Composable fun Bills(open: (String) -> Unit, add: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val all by vm.bills.collectAsStateWithLifecycle(null); val inbox by vm.inbox.collectAsStateWithLifecycle(emptyList()); var pile by remember { mutableStateOf(Pile.DECIDE) }; var q by remember { mutableStateOf("") }
    val list = all ?: return Loading(); val fresh = inbox.filter { it.status == InboxStatus.NEW }; val shown = list.filter { pile.has(it) && (q.isBlank() || "${it.supplier?.name} ${it.bill.billNo}".contains(q.trim(), true)) }.let { l -> if (pile == Pile.DECIDE) l.sortedByDescending { it.verdict.decision } else l }
    LazyPage("Bills", actions = { IconButton(add) { Ico(R.drawable.ic_add, "Add a bill") } }) {
        if (fresh.isNotEmpty() && pile == Pile.DECIDE) { item { Heading("New, not checked yet") }; items(fresh, key = { "i${it.id}" }) { i -> Line(i.title, i.line, icon = i.icon, tint = if (i.kind == InboxKind.ACCOUNT_CHANGE) Ink.Hold else Ink.Navy, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open("item/${i.id}") }); HorizontalDivider(color = Ink.Line) }; item { Spacer(Modifier.height(12.dp)) } }
        if (list.isNotEmpty()) item { Chips(Pile.entries, pile, { p -> "${p.label} ${list.count(p.has)}" }) { pile = it }; if (list.size > 6) Entry("Search supplier or bill number", q, { q = it }); Spacer(Modifier.height(6.dp)) }
        if (list.isEmpty() && fresh.isEmpty()) item { Empty(R.drawable.ic_receipt_long, "No bills yet", "Scan a supplier's bill and GallaPay checks it before you pay.", "Add a bill", add) } else if (shown.isEmpty() && list.isNotEmpty()) item { Soft("Nothing here.", Modifier.padding(vertical = 20.dp)) }
        items(shown, key = { it.bill.id }) { v -> Column(Modifier.animateItem()) { Line(v.supplier?.name ?: "Unknown supplier", "Bill ${v.bill.billNo}, ${v.money()}" + (v.bill.dueDay?.takeIf { v.live }?.let { "\nPay by ${dayIn(it)}" } ?: ""), trailing = { StatusChip(v.look) }, onClick = { open("bill/${v.bill.id}") }); HorizontalDivider(color = Ink.Line) } }
    }
}

/** Two columns of proof: what the shop's own records say, and what the bill says. */
@Composable private fun Proofs(rows: List<Proof>) { if (rows.isEmpty()) return
    Column(Modifier.fillMaxWidth().background(Ink.Wash.copy(alpha = .6f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row { Spacer(Modifier.weight(.8f)); Soft("Our record", Modifier.weight(1f)); Soft("This bill", Modifier.weight(1f)) }
        rows.forEach { p -> val same = p.ours == p.bill; Row(verticalAlignment = Alignment.CenterVertically) { Soft(p.what, Modifier.weight(.8f)); Text(p.ours, Modifier.weight(1f).padding(end = 6.dp), style = MaterialTheme.typography.titleSmall); Text(p.bill, Modifier.weight(1f), color = if (same) Ink.Text else Ink.Block, style = MaterialTheme.typography.titleSmall) } } } }

@Composable fun BillScreen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val v0 by remember(id) { vm.repo.billView(id) }.collectAsStateWithLifecycle(null); val log by remember(id) { vm.repo.dao.auditOf(id) }.collectAsStateWithLifecycle(emptyList()); val week by vm.week.collectAsStateWithLifecycle(null)
    var excuse by remember { mutableStateOf<Finding?>(null) }; var link by remember { mutableStateOf<List<DealRow>?>(null) }; var sheet by remember { mutableStateOf<String?>(null) }
    val v = v0 ?: return Loading(); val b = v.bill; val first = v.verdict.findings.firstOrNull(); val decision = v.verdict.decision
    // After approval the banner shows what happened. A new warning still takes over until the money is marked paid.
    val stopped = b.status in listOf(BillStatus.APPROVED, BillStatus.HANDED_OFF) && decision != Decision.PAY; val look = v.look; val fix = v.correctPaise
    val line = when { b.status == BillStatus.PAID -> "Paid in full"; b.status == BillStatus.REJECTED -> "Nothing was paid"; b.status == BillStatus.HANDED_OFF -> "Waiting for the bank's answer"; b.status == BillStatus.OPEN || stopped -> when (decision) { Decision.PAY -> "Checks passed. Ready for you."; Decision.WARN -> "Take a look first"; Decision.HOLD -> "Do not pay yet"; Decision.BLOCK -> "Stopped. Do not pay." }; else -> "You approved this. Not paid yet." }
    val speaker = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { speaker.close() } }; val live = b.status == BillStatus.OPEN || stopped
    val changed = live && v.verdict.findings.any { it.rule == Rule.ACCOUNT_CHANGED }
    LaunchedEffect(changed) { if (changed && v.supplier != null && v.claim != null) { val t = spoken(c); speaker.say(Words.accountAlert(t, v.supplier.name), t, true) } }
    val free = week?.let { w -> listOfNotNull(w.leftPaise, w.plan?.freePaise).minOrNull() }?.coerceAtLeast(0) ?: 0; val limitOnly = first != null && v.verdict.findings.all { it.rule in BillRule.OWN_LIMITS }
    suspend fun ownerApproves(paise: Long) = Gate.owner(a, tr("Approve ${Money.format(paise)}"), "${v.supplier!!.name}, ${v.saved?.let { BillRule.mask(it.accountNo) }.orEmpty()}")
    suspend fun payCorrect(how: String = "") { ownerApproves(fix!!); vm.repo.approveCorrected(id, how) }
    Page("Bill ${b.billNo}", back, color = if (look.color == Ink.Soft) Ink.Navy else look.color, actions = { IconButton({ open("ask?bill=$id") }) { Ico(R.drawable.ic_mic, "Ask about this bill", Color.White) } }, hero = { Parchi {
        Text(v.supplier?.name ?: "Unknown supplier", color = Ink.Text, style = MaterialTheme.typography.titleLarge); Soft("${LocalDate.ofEpochDay(b.day).format(dayFormat)}" + (b.dueDay?.takeIf { v.live }?.let { ", pay by ${dayIn(it)}" } ?: ""))
        val sum = if (b.status == BillStatus.PAID || b.status == BillStatus.REJECTED) b.payablePaise else b.nowPaise; Text(Money.format(sum), color = Ink.Text, style = HeroStyle)
        if (b.correctedPaise != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Soft("Billed"); androidx.compose.material3.Text(Money.format(b.amountPaise), color = Ink.Soft, textDecoration = TextDecoration.LineThrough, style = MaterialTheme.typography.bodySmall); Soft("Corrected by you", color = Ink.Pay) }
        if (b.partPaise != null) Soft("Now. ${Money.format(b.leftPaise - b.partPaise)} later.", color = Ink.Hold); if (b.paidPaise > 0 && b.leftPaise > 0) Soft("${Money.format(b.paidPaise)} of ${Money.format(b.payablePaise)} is already paid.")
        Perforation(); Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Stamp(look); Text(line, Modifier.weight(1f), color = Ink.Text, style = MaterialTheme.typography.titleMedium) }
    } }, bottom = if (b.status == BillStatus.REJECTED) null else { {
        Problem(vm.problem)
        when {
            b.status == BillStatus.PAID -> Second("See the receipt", icon = R.drawable.ic_receipt_long) { open("pay/$id") }
            a.staff -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ico(R.drawable.ic_lock, null, Ink.Navy, 20); Text("Only the owner can decide on this bill. It is on their list.", style = MaterialTheme.typography.titleSmall) }
            b.status == BillStatus.HANDED_OFF -> Main("See the payment") { open("pay/$id") }
            b.status == BillStatus.APPROVED && !stopped -> { Main("Go to payment, ${Money.format(b.nowPaise)}", color = Ink.Pay) { open("pay/$id") }; Second("Withdraw approval", enabled = !vm.busy) { vm.act { vm.repo.reopen(id) } } }
            stopped -> { v.claim?.let { k -> Main("Verify with supplier", color = Ink.Hold, icon = R.drawable.ic_call) { open("verify/${k.id}") } }; Second("Withdraw approval", enabled = !vm.busy) { vm.act { vm.repo.reopen(id) } } }
            else -> {
                if (decision == Decision.PAY) SlideTo("Slide to approve ${Money.format(b.nowPaise)}", Ink.Pay, working = vm.busy) { vm.act { ownerApproves(b.nowPaise); vm.repo.approve(id) } }
                else when {
                    first!!.rule == Rule.ACCOUNT_CHANGED -> v.claim?.let { k -> Main("Verify with supplier", color = Ink.Hold, icon = R.drawable.ic_call) { open("verify/${k.id}") } } ?: Main("Reject this bill", color = Ink.Block, enabled = !vm.busy) { sheet = "reject" }
                    first.rule == Rule.NO_SAVED_ACCOUNT -> Main("Save their account", color = Ink.Hold) { open("party/${b.supplierId}") }
                    first.decision == Decision.BLOCK -> Main("Reject this bill", color = Ink.Block, enabled = !vm.busy) { sheet = "reject" }
                    first.rule in BillRule.OVERRIDABLE -> Main("This is a genuine new bill", color = Ink.Hold) { excuse = first }
                    fix != null && v.verdict.findings.none { it.rule == Rule.DEAL_MISMATCH && it.relatedId?.endsWith(":goods") == true } -> Main("Pay the correct ${Money.format(fix)}", color = Ink.Pay, icon = R.drawable.ic_check, enabled = !vm.busy) { vm.act { payCorrect() } }
                    first.rule in setOf(Rule.NO_DEAL_SLIP, Rule.DEAL_MISMATCH, Rule.AMOUNT_DIFFERS) -> Main("Choose the right purchase", color = Ink.Hold, enabled = !vm.busy) { vm.act { link = vm.repo.dao.purchasesNow(b.supplierId!!).slips() } }
                    limitOnly && free > 0 -> Main("Pay ${Money.format(free)} now, the rest later", color = Ink.Hold) { sheet = "split" }
                    limitOnly -> Main("Pay it later", color = Ink.Hold, icon = R.drawable.ic_event) { sheet = "later" }
                    first.rule in BillRule.ALLOWABLE -> Main("I have checked it", color = Ink.Hold) { excuse = first }
                    else -> Unit
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("Decide by voice", Modifier.weight(1f), icon = R.drawable.ic_mic) { sheet = "voice" }; Second("More choices", Modifier.weight(1f)) { sheet = "more" } }
            }
        }
    } }) {
        b.ask?.let { what -> var said by remember(what) { mutableStateOf("") }; Panel(edge = Ink.Hold) { Text("The owner asked for a check", style = MaterialTheme.typography.titleMedium); Text(what); Entry("What did you find?", said, { said = it }, lines = 2); Second("Send the answer", enabled = said.trim().length >= 2 && !vm.busy, icon = R.drawable.ic_check) { vm.act { vm.repo.answerCheck(id, said) } }; Soft("An answer does not change any check. The owner still decides.") } }
        if (live) {
            if (changed) Accounts(v.saved?.accountNo, v.claim?.accountNo ?: b.accountNo.orEmpty())
            v.verdict.findings.forEachIndexed { i, f -> Panel(edge = f.decision.look.color) {
                Row(verticalAlignment = Alignment.CenterVertically) { StatusChip(f.decision.look); Spacer(Modifier.weight(1f)); f.impactPaise?.takeIf { it > 0 && f.rule != Rule.NO_DEAL_SLIP }?.let { Soft((when (f.rule) { Rule.AMOUNT_DIFFERS -> "Billed too much: "; Rule.WEEKLY_BUDGET -> "Over by "; Rule.LOW_CASH -> "Short by "; else -> "At risk: " }) + Money.format(it), color = f.decision.look.color) } }
                Text(f.reason, style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium); Proofs(f.proof)
                if (f.next.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_chevron_right, null, Ink.Gold, 20); Text(f.next, style = MaterialTheme.typography.titleSmall) } } }
        }
        if (v.verdict.passed.isNotEmpty()) Panel { Text("Checks that passed", style = MaterialTheme.typography.titleSmall); v.verdict.passed.forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay, 20); Text(it, style = MaterialTheme.typography.bodySmall) } } }
        val past by produceState<List<DealRow>>(emptyList(), b.supplierId, b.itemId) { value = if (b.supplierId == null || b.itemId == null) emptyList() else vm.repo.dao.purchasesNow(b.supplierId).filter { it.deal.itemId == b.itemId } }
        if (past.size > 1) { Heading("Rates you agreed before"); Ledger(past.take(4)) { d -> Line("${Money.format(d.deal.ratePaise)}/${d.deal.rateUnit.label}", d.deal.createdAt.toDay().format(dayFormat), "${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}") } }
        if (b.photo != null) Original("Bill photo", b.photo)
        if (log.isNotEmpty()) { Heading("What happened"); Panel { Timeline(log.map { Step(it.text + if (it.by.isEmpty()) "" else " (${it.by}, munim)", stamp(it.at), true, Ink.Navy) }) } }
    }
    val close = { sheet = null }
    when (sheet) {
        "voice" -> VoiceDecision(v, fix, close) { say, heard -> val how = " by voice (“${heard.take(60)}”)"; vm.act { when (say) { Say.APPROVE -> { ownerApproves(b.nowPaise); vm.repo.approve(id, how) }; Say.CORRECT -> payCorrect(how); Say.STOP -> vm.repo.keepOnHold(id, "Said “${heard.take(80)}”"); Say.UNCLEAR -> Unit } }; sheet = null }
        "split" -> SplitSheet(b.leftPaise, free, vm, close) { now, day -> vm.act { vm.repo.payPart(id, now, day); sheet = null } }
        "later" -> Sheet("Pay it later", close) { val t = today().toEpochDay(); Text("Nothing is paid now. The bill stays on your list and is checked again on the day."); DayPick(t, week?.plan?.expectedDay?.toEpochDay()) { d -> vm.act { vm.repo.payLater(id, d); sheet = null } }; Problem(vm.problem) }
        "reject", "hold", "ask" -> { val s = sheet!!; var why by remember { mutableStateOf("") }; Sheet(when (s) { "reject" -> "Reject this bill?"; "hold" -> "Keep it on hold"; else -> "Ask for a check" }, close) {
            Text(when (s) { "reject" -> "It will not be paid. The bill and your reason stay in the record."; "hold" -> "Nothing is paid. Your reason stays in the record."; else -> "The munim sees this on the bill and writes back what they found." })
            Chips(when (s) { "reject" -> listOf("Already paid", "Wrong amount", "Not our goods", "Bank account not confirmed"); "hold" -> listOf("Waiting for a corrected bill", "Waiting for the supplier's call", "Waiting for money to come in"); else -> listOf("Count the bags again", "Check the rate we agreed", "Ask for the original bill") }, why, { it }) { why = it }
            Entry(if (s == "ask") "What should they check?" else "Reason", why, { why = it }, lines = 2); Problem(vm.problem)
            Main(when (s) { "reject" -> "Reject this bill"; "hold" -> "Keep on hold"; else -> "Ask" }, color = if (s == "reject") Ink.Block else Ink.Navy, enabled = why.trim().length >= 5 && !vm.busy) { vm.act { when (s) { "reject" -> vm.repo.rejectBill(id, why); "hold" -> vm.repo.keepOnHold(id, why); else -> vm.repo.askMunim(id, why) }; sheet = null } } } }
        "more" -> Sheet("More choices", close) { val rows = listOfNotNull<Triple<Triple<String, String, Int>, Color, () -> Unit>>(
            if (b.partPaise != null || b.correctedPaise != null && b.paidPaise == 0L) Triple(Triple("Go back to the whole amount", Money.format(if (b.paidPaise > 0) b.leftPaise else b.amountPaise), R.drawable.ic_undo), Ink.Navy) { vm.act { vm.repo.payWhole(id); sheet = null } } else null,
            if (b.leftPaise > 100) Triple(Triple("Pay a part now", "You choose how much, and when the rest is due", R.drawable.ic_account_balance_wallet), Ink.Navy) { sheet = "split" } else null,
            Triple(Triple("Pay it later", "Move the date. Nothing is paid now.", R.drawable.ic_event), Ink.Navy) { sheet = "later" },
            Triple(Triple("Keep it on hold", "With your reason", R.drawable.ic_pause_circle), Ink.Navy) { sheet = "hold" },
            Triple(Triple("Ask the munim to check", "They write back on this bill", R.drawable.ic_group), Ink.Navy) { sheet = "ask" },
            v.verdict.findings.firstOrNull { it.rule in BillRule.ALLOWABLE }?.let { f -> Triple(Triple(when (f.rule) { in BillRule.OWN_LIMITS -> "Allow it this week"; in BillRule.OVERRIDABLE -> "This is a genuine new bill"; Rule.AMOUNT_DIFFERS -> "The difference is right"; else -> "I have checked it" }, "Needs your reason and your PIN", R.drawable.ic_warning), Ink.Warn) { sheet = null; excuse = f } },
            if (v.supplier != null) Triple(Triple("Choose another purchase", v.deal?.slipNo ?: "None linked", R.drawable.ic_shopping_cart), Ink.Navy) { vm.act { link = vm.repo.dao.purchasesNow(b.supplierId!!).slips(); sheet = null } } else null,
            if (b.paidPaise == 0L) Triple(Triple("Reject this bill", "It will not be paid", R.drawable.ic_block), Ink.Block) { sheet = "reject" } else null)
            Problem(vm.problem); Ledger(rows) { (t, color, f) -> Line(t.first, t.second, icon = t.third, tint = color, onClick = f) } }
    }
    excuse?.let { f -> val own = f.rule in BillRule.OWN_LIMITS; val gap = f.rule == Rule.AMOUNT_DIFFERS; val odd = f.rule == Rule.ORDERS_IN_BILL || f.rule == Rule.NEW_UPI; val title = if (gap) "Accept the difference" else if (own) "Go past your own limit" else if (odd) "I have checked it" else "Genuine new bill"
        Sheet("$title?", { excuse = null }) { var why by remember { mutableStateOf("") }; Text(f.reason); if (gap) Chips(listOf("GST on the bill", "Freight or hamali", "Rounding off", "Weight difference"), why, { it }) { why = it }
            Entry(if (gap) "Why is it different?" else if (own) "Why pay it now?" else if (odd) "What did the supplier say?" else "Why is this a new bill?", why, { why = it }, lines = 2, hint = if (gap) "Check the bill in your hand first" else if (own) "For example: festival stock" else if (odd) "For example: called the saved number, it is theirs" else "For example: second truck on the same day"); Soft("The warning and your reason stay in the record. Every other check still applies."); Problem(vm.problem)
            Main("Continue the checks", enabled = why.trim().length >= 5 && !vm.busy) { vm.act { Gate.owner(a, tr(title), "${v.supplier?.name.orEmpty()}, ${Money.format(b.nowPaise)}"); vm.repo.addException(id, f, why); excuse = null } } } }
    link?.let { ds -> Sheet("Choose the purchase", { link = null }) { if (ds.isEmpty()) { Text("No purchase is saved for ${v.supplier?.name}."); Main("Record the purchase") { link = null; open("order?kind=PURCHASE&party=${b.supplierId}") } } else Ledger(ds) { d -> Line("${d.deal.slipNo}, ${d.itemName}", d.deal.createdAt.toDay().format(dayFormat), Money.format(d.deal.amountPaise), onClick = { vm.act { vm.repo.linkDeal(id, d.deal.id); link = null } }) } } }
}

/** A few sensible days. [money]: when collections are expected, offered first because that is what the wait is for. */
@Composable private fun DayPick(today: Long, money: Long?, chosen: Long? = null, onPick: (Long) -> Unit) { val monday = CashRule.weekStart(LocalDate.ofEpochDay(today)).plusWeeks(1).toEpochDay()
    Chips((listOfNotNull(money?.takeIf { it > today }) + listOf(today + 1, monday, today + 7, today + 15)).distinct(), chosen, { d -> if (d == money) "${dayWord(d)}, money expected" else dayWord(d) }, onPick) }

@Composable private fun SplitSheet(left: Long, free: Long, vm: BillVm, close: () -> Unit, done: (Long, Long) -> Unit) = Sheet("Pay a part now", close) { val t = today().toEpochDay(); val week by vm.week.collectAsStateWithLifecycle(null); val s = CashRule.split(left, free)
    var amt by remember { mutableStateOf(if (s.nowPaise in 1 until left) plain(s.nowPaise) else "") }; var day by remember { mutableStateOf<Long?>(null) }; val n = Money.parse(amt); val money = week?.plan?.expectedDay?.toEpochDay()
    if (free in 1 until left) Soft("${Money.format(free)} fits your budget and wages right now.") else if (free <= 0) Soft("Nothing is free right now. A part payment will still be on HOLD.", color = Ink.Hold)
    Entry("Pay now (₹)", amt, { amt = it }, number = true, error = amt.isNotEmpty() && (n == null || n !in 1 until left)); if (n != null && n in 1 until left) Panel { Fact("Now", Money.format(n), true); Fact("Later", Money.format(left - n), true) }
    Text("When is the rest due?", style = MaterialTheme.typography.titleSmall); DayPick(t, money, day) { day = it }; Problem(vm.problem)
    Soft("This only changes the plan. You still approve each payment with your PIN. Agree it with the supplier first.")
    Main("Use this plan", enabled = n != null && n in 1 until left && day != null && !vm.busy) { done(n!!, day!!) } }

/** Speech picks one of three buttons and nothing more. If it is not clear, nothing is chosen. The PIN still follows. */
@Composable private fun VoiceDecision(v: BillView, fix: Long?, close: () -> Unit, act: (Say, String) -> Unit) = Sheet("Decide by voice", close) { var heard by remember { mutableStateOf("") }; var final by remember { mutableStateOf(false) }; val say = remember(heard, final) { if (final) Say.of(heard) else null }
    Column(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(22.dp)).padding(16.dp)) { CompositionLocalProvider(LocalContentColor provides Color.White) { SpeakPanel(if (fix != null) "“Haan, do bori kam karke bhejo”" else if (v.verdict.decision == Decision.PAY) "“Haan, bhej do”" else "“Nahi, roko”") { t, last -> heard = t; final = last } } }
    Entry("Or type it", heard, { heard = it; final = true }, hint = "Haan, bhej do. Nako, thamba.")
    when (say) { null -> Unit
        Say.UNCLEAR -> if (heard.isNotBlank()) Panel(edge = Ink.Warn) { Text("I am not sure what you want, so nothing was done.", style = MaterialTheme.typography.titleSmall); Soft("Say yes with “send it”, say “stop”, or use the buttons.") }
        Say.STOP -> Main("Stop. Keep it on hold", color = Ink.Hold, icon = R.drawable.ic_pause_circle) { act(say, heard) }
        Say.CORRECT -> if (fix != null) Main("Approve the correct ${Money.format(fix)}", color = Ink.Pay, icon = R.drawable.ic_fingerprint) { act(say, heard) } else Panel(edge = Ink.Hold) { Text("There is no corrected amount for this bill.") }
        Say.APPROVE -> if (v.verdict.decision == Decision.PAY) Main("Approve ${Money.format(v.bill.nowPaise)}", color = Ink.Pay, icon = R.drawable.ic_fingerprint) { act(say, heard) } else Panel(edge = v.verdict.decision.look.color) { StatusChip(v.verdict.decision.look); Text("You said yes, but this bill is stopped. A voice cannot pass a check."); v.verdict.findings.firstOrNull()?.let { Soft(it.next) } } }
}

// ---- Payment ----

/** The demo's pretend bank, clearly named so. In a real shop the owner pays in their own bank app and records the result here. */
@Composable fun PayScreen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: BillVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val demo = Mode.isPractice(a); val v0 by remember(id) { vm.repo.billView(id) }.collectAsStateWithLifecycle(null); val events by remember(id) { vm.repo.dao.payments(id) }.collectAsStateWithLifecycle(emptyList())
    var answer by remember { mutableStateOf(SimAnswer.SUCCESS) }; var ref by remember { mutableStateOf("") }; val buzz = rememberBuzz(); val v = v0 ?: return Loading(); val b = v.bill; val last = events.lastOrNull { it.event == PayEvent.PAID || it.event == PayEvent.NOT_PAID }
    val ready = b.status == BillStatus.APPROVED && v.verdict.decision == Decision.PAY; val pending = b.status == BillStatus.HANDED_OFF; val failed = ready && last?.event == PayEvent.NOT_PAID; val paid = !ready && !pending && last?.event == PayEvent.PAID
    LaunchedEffect(paid) { if (paid) buzz(Buzz.DONE) }
    val to = v.saved?.accountNo ?: last?.accountNo.orEmpty()
    Page(if (paid) "Receipt" else "Payment", back, color = if (paid) Ink.Pay else Ink.Navy, hero = { Parchi {
        if (demo) StatusChip(Look("SIMULATED PAYMENT", Ink.Gold, R.drawable.ic_warning)); Soft("To"); Text(v.supplier?.name.orEmpty(), color = Ink.Text, style = MaterialTheme.typography.titleLarge)
        Text(Money.format(if (paid) last!!.amountPaise else b.nowPaise), color = Ink.Text, style = HeroStyle); Perforation(); Fact("Saved account", BillRule.mask(if (paid) last!!.accountNo else to)); v.saved?.ifsc?.let { Fact("IFSC", it) }; Fact("Bill", b.billNo)
        if (paid) { Fact("Reference", last!!.ref ?: "Not given"); Fact("When", stamp(last.at)); Box(Modifier.fillMaxWidth().padding(top = 10.dp), Alignment.Center) { Stamp(Look("PAID", Ink.Pay, R.drawable.ic_check_circle)) } }
    } }, bottom = { Problem(vm.problem); when {
        paid -> { Main("Share the receipt", icon = R.drawable.ic_share, enabled = !vm.busy) { vm.act { Slip.send(c, Slip.paper(c, "Receipt ${b.billNo}".replace('/', '-'), "Payment receipt", if (demo) "Simulated payment. No money moved." else "Recorded by the owner", listOfNotNull(Triple("Paid to", v.supplier?.name.orEmpty(), ""), Triple("Account", BillRule.mask(last!!.accountNo), ""), Triple("Bill", b.billNo, ""), Triple("Amount", "", Money.format(last.amountPaise)), if (b.leftPaise > 0) Triple("Still to pay", "", Money.format(b.leftPaise)) else null, Triple("Reference", last.ref ?: "Not given", ""), Triple("When", stamp(last.at), "")), if (demo) "Made by the GallaPay demo with made-up data." else "GallaPay does not see your bank. This is the owner's own record.", demo), "application/pdf", "Share the receipt") } }; Second("Done") { open("home") } }
        a.staff -> Text("Only the owner can pay.", style = MaterialTheme.typography.titleSmall)
        !ready && !pending -> { Text("This bill needs your approval before it can be paid."); Main("Back to the bill", onClick = back) }
        demo && pending -> { Main("Check again: it went through", color = Ink.Pay, enabled = !vm.busy) { vm.act { vm.repo.simulate(id, SimAnswer.SUCCESS) } }; Second("Check again: it failed", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.simulate(id, SimAnswer.FAILED) } } }
        demo -> SlideTo("Slide to pay ${Money.format(b.nowPaise)} (simulated)", Ink.Pay, working = vm.busy) { vm.act { delay(1300); vm.repo.simulate(id, answer) } }
        else -> { Entry("Bank or UPI reference", ref, { ref = it.take(30) }, hint = "From your bank app or message"); SlideTo("Slide if it was paid", Ink.Pay, ref.trim().length >= 4, vm.busy) { vm.act { if (!pending) vm.repo.handedOff(id); vm.repo.markResult(id, true, ref) } }; if (pending) Second("No, not paid", enabled = !vm.busy) { vm.act { vm.repo.markResult(id, false) } } }
    } }) {
        if (failed) Panel(edge = Ink.Block) { Text("The last try failed. Nothing was paid.", style = MaterialTheme.typography.titleMedium); last?.ref?.let { Soft(it) }; Soft("Your approval still stands. You can try again.") }
        if (pending) Panel(edge = Ink.Hold) { Text("The bank has not answered yet", style = MaterialTheme.typography.titleMedium); Text("Do not pay again. The money may already have left.") }
        if (paid && b.leftPaise > 0) Panel(edge = Ink.Hold) { Text("${Money.format(b.leftPaise)} is still to pay", style = MaterialTheme.typography.titleMedium); b.dueDay?.let { Soft("Due ${dayIn(it)}. It is checked again before you approve it.") }; Second("Open the bill") { open("bill/$id") } }
        if (demo) Panel { Text("No money moves", style = MaterialTheme.typography.titleMedium); Soft("GallaPay plays the bank's part here. A real payment needs a licensed bank or payment partner."); if (ready) { Text("What should the pretend bank answer?", style = MaterialTheme.typography.titleSmall); Chips(SimAnswer.entries, answer, { it.label }) { answer = it } } }
        else if (ready || pending) Panel { Text("Pay from your own bank or UPI app", style = MaterialTheme.typography.titleMedium); Soft("Use only the saved account above. Then come back and write the reference here. GallaPay cannot see your bank and never sends money.") }
        val rows = events.filter { it.event != PayEvent.HANDED_OFF || pending }; if (rows.isNotEmpty()) { Heading("Steps"); Panel { Timeline(rows.map { e -> Step(when (e.event) { PayEvent.APPROVED -> "Owner approved ${Money.format(e.amountPaise)}"; PayEvent.PAID -> "Paid ${Money.format(e.amountPaise)}"; PayEvent.NOT_PAID -> "Failed. Nothing was paid."; else -> "Sent to the bank" }, listOfNotNull(stamp(e.at), e.ref).joinToString(", "), true, if (e.event == PayEvent.NOT_PAID) Ink.Block else Ink.Pay) }) } }
    }
}

@Composable fun Payments(open: (String) -> Unit, back: () -> Unit) { val vm: BillVm = hiltViewModel(); val all by vm.payments.collectAsStateWithLifecycle(null); val bills by vm.bills.collectAsStateWithLifecycle(emptyList()); val by = remember(bills) { bills.associateBy { it.bill.id } }; val rows = (all ?: return Loading()).filter { it.event == PayEvent.PAID || it.event == PayEvent.NOT_PAID }
    LazyPage("Payments", back) { if (rows.isEmpty()) item { Empty(R.drawable.ic_account_balance_wallet, "No payments yet", "Every payment you approve and make will be listed here with its reference.") }
        items(rows, key = { it.id }) { e -> val v = by[e.billId]; Line(v?.supplier?.name ?: "Supplier", "Bill ${v?.bill?.billNo.orEmpty()}, ${stamp(e.at)}" + (e.ref?.let { "\n$it" } ?: ""), Money.format(e.amountPaise), if (e.event == PayEvent.PAID) Ink.Text else Ink.Block, trailing = { if (e.event == PayEvent.NOT_PAID) StatusChip(Look("FAILED", Ink.Block, R.drawable.ic_close)) }, onClick = { open("bill/${e.billId}") }); HorizontalDivider(color = Ink.Line) } } }
