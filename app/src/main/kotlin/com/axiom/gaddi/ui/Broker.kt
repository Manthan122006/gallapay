package com.axiom.gaddi.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*

/** The first question after the number: it decides what GallaPay shows. */
@Composable fun RoleCards(chosen: String, pick: (String) -> Unit) {
    @Composable fun card(role: String, hindi: String, icon: Int, line: String, earn: String, points: List<String>) { val on = chosen == role; val buzz = rememberBuzz()
        val back by animateColorAsState(if (on) Ink.Navy else Ink.Card, label = "card"); val ink = if (on) Color.White else Ink.Text; val soft = if (on) Ink.Mist else Ink.Soft
        Column(Modifier.fillMaxWidth().semantics { selected = on; this.role = Role.RadioButton }.tap(role, RoundedCornerShape(24.dp)) { buzz(Buzz.TICK); pick(role) }.background(back, RoundedCornerShape(24.dp)).border(2.dp, if (on) Ink.Thread else Ink.Line, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(54.dp).background(if (on) Ink.Thread else Ink.Wash, RoundedCornerShape(17.dp)), Alignment.Center) { Ico(icon, null, Ink.Navy, 30) }
                Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(role, color = ink, style = MaterialTheme.typography.headlineMedium); androidx.compose.material3.Text(hindi, color = if (on) Ink.Thread else Ink.Gold, style = MaterialTheme.typography.titleLarge) }; Soft(line, color = soft) }
                if (on) Ico(R.drawable.ic_check_circle, null, Ink.Thread, 28)
            }
            Text(earn, color = if (on) Ink.Thread else Ink.Gold, style = MaterialTheme.typography.titleSmall)
            points.forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check, null, if (on) Ink.Mint else Ink.Pay, 20); Text(it, color = ink, style = MaterialTheme.typography.bodyMedium) } }
        } }
    card("Trader", "व्यापारी", R.drawable.ic_storefront, "I buy and sell goods", "You earn the margin", listOf("Stock, and what to buy today", "Credit limits and profit", "Supplier bills checked before you pay"))
    card("Broker", "दलाल", R.drawable.ic_handshake, "I bring buyers and sellers together", "You earn the dalali", listOf("One sauda, with both buyer and seller", "Match who wants with who has", "Dalali and payments followed up"))
    val on = chosen == "Both"; Row(Modifier.fillMaxWidth().semantics { selected = on; role = Role.RadioButton }.tap("Both", RoundedCornerShape(18.dp)) { pick("Both") }.background(if (on) Ink.Navy else Ink.Card, RoundedCornerShape(18.dp)).border(2.dp, if (on) Ink.Thread else Ink.Line, RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text("I do both", Modifier.weight(1f), color = if (on) Color.White else Ink.Text, style = MaterialTheme.typography.titleMedium); if (on) Ico(R.drawable.ic_check_circle, null, Ink.Thread, 24) }
}

/** Someone who traded before becoming a broker is still owed for goods, and that must not be called dalali. */
fun toCollect(deals: List<DealRow>) = if (deals.all { it.deal.kind == DealKind.SAUDA }) "Dalali to collect" else "To collect"

/** The broker's day: no stock and no bills, only who to bring together and whose money to chase. */
@Composable fun BrokerAaj(open: (String) -> Unit) {
    val vm: HomeVm = hiltViewModel(); val b by vm.business.collectAsStateWithLifecycle(null); val parties by vm.parties.collectAsStateWithLifecycle(null); val inbox by vm.inbox.collectAsStateWithLifecycle(emptyList()); val ledger by vm.ledger.collectAsStateWithLifecycle(emptyList()); val dues by vm.dues.collectAsStateWithLifecycle(emptyList())
    val deals by vm.deals.collectAsStateWithLifecycle(emptyList()); val wait by vm.unsettled.collectAsStateWithLifecycle(emptyList()); val matches by vm.matches.collectAsStateWithLifecycle(emptyList()); val moving by vm.moving.collectAsStateWithLifecycle(0); val log by vm.log.collectAsStateWithLifecycle(emptyList())
    val people = parties ?: return Loading(); val a = LocalActivity.current; val name = Mode.account(a)?.name ?: b?.owner.orEmpty(); val hello = remember(Lang.now, name) { hello(a, name) }; val day = remember(deals, ledger) { beads(deals, ledger) }; val t = remember(deals, ledger) { Ops.today(deals, ledger) }
    val get = people.sumOf { it.balancePaise.coerceAtLeast(0) }; val month = today().withDayOfMonth(1); val earned = deals.filter { it.deal.kind == DealKind.SAUDA && !it.deal.createdAt.toDay().isBefore(month) }.sumOf { it.deal.allDalali }; val now = today().toEpochDay()
    Page(hello ?: "Aaj", color = Ink.Navy, hero = {
        Soft(listOf(b?.name.orEmpty(), today().format(dates("EEEE d MMMM"))).filter { it.isNotEmpty() }.joinToString(", "), color = Ink.Mist); Spacer(Modifier.height(4.dp)); Tarazu(1, 1, say = "Buyer and seller, balanced")
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).tap("Open dalali to collect") { open("dues") }, horizontalAlignment = Alignment.CenterHorizontally) { Soft(toCollect(deals), color = Ink.Mist); Rolling(get, AmountStyle, Ink.Mint) }
            // What the broker earns is the owner's to see, like a trader's profit.
            if (a.staff) Column(Modifier.weight(1f).tap("Open payments to follow") { open("unsettled") }, horizontalAlignment = Alignment.CenterHorizontally) { Soft("Buyers to pay sellers", color = Ink.Mist); Rolling(wait.sumOf { it.deal.amountPaise }, AmountStyle, Color.White) }
            else Column(Modifier.weight(1f).tap("Open dalali earned") { open("dalali") }, horizontalAlignment = Alignment.CenterHorizontally) { Soft("Earned this month", color = Ink.Mist); Rolling(earned, AmountStyle, Color.White) }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().tap(shape = RoundedCornerShape(18.dp)) { open("order?kind=SAUDA") }.clip(RoundedCornerShape(18.dp)).background(Ink.Thread).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Ink.Navy, CircleShape), Alignment.Center) { Ico(R.drawable.ic_mic, null, Ink.Thread) }
            Column(Modifier.weight(1f)) { Text("Boli se Sauda", color = Ink.Navy, style = MaterialTheme.typography.titleLarge); Text("Say the seller, buyer, goods and rate", color = Ink.Navy, style = MaterialTheme.typography.bodySmall) }
        }
    }) {
        val ready = matches.filter { it.sellers.isNotEmpty() }
        if (ready.isNotEmpty()) { Heading("Ready to match", end = "See all") { open("match") }; ready.take(2).forEach { MatchCard(it, open, 1) } }
        val late = wait.filter { (it.deal.dueDay ?: Long.MAX_VALUE) < now }; val fresh = inbox.filter { it.status == InboxStatus.NEW }; val ask = dues.filter { it.next != null }
        Heading("Needs you")
        val rows = late.take(5).map { d -> Todo("${d.partyName} has not paid ${d.sellerName}", "${d.deal.slipNo}, ${Money.format(d.deal.amountPaise)}, ${dayWord(d.deal.dueDay!!)}", R.drawable.ic_event, Ink.Warn, "deal/${d.deal.id}", Look("LATE", Ink.Warn, R.drawable.ic_warning)) } +
            fresh.take(5).map { i -> Todo(i.title, i.line, i.icon, Ink.Navy, "item/${i.id}") } + nudges(a, log, deals.isNotEmpty()) +
            listOfNotNull(if (ask.isEmpty()) null else Todo(if (ask.size == 1) "Remind ${ask[0].party.name}" else "Remind ${ask.size} people", "${Money.format(ask.sumOf { it.totalPaise })} to collect", R.drawable.ic_notifications, Ink.Navy, "dues"))
        if (rows.isEmpty()) Panel { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Column { Text("Nothing waiting", style = MaterialTheme.typography.titleMedium); Soft("New orders, rates and late payments will show here.") } } } else Ledger(rows) { t -> Line(t.title, t.sub, icon = t.icon, tint = t.tint, trailing = { if (t.look != null) StatusChip(t.look) else Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open(t.to) }) }
        Heading("Aaj ki dori", end = "Reports") { open("reports") }
        Panel { Row { Column(Modifier.weight(1f)) { Soft("Saude"); Rolling(t.saudaPaise, MaterialTheme.typography.titleLarge, Ink.Text) }; if (!a.staff) Column(Modifier.weight(1f)) { Soft("Dalali"); Rolling(t.dalaliPaise, MaterialTheme.typography.titleLarge, Ink.Pay) }; Column(Modifier.weight(1f)) { Soft("Money in"); Rolling(t.inPaise, MaterialTheme.typography.titleLarge, Ink.Text) } }
            DayThread(day, java.time.LocalTime.now(), open); if (day.isEmpty()) Soft("The thread is waiting for your first sauda today.") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { @Composable fun tile(n: Int, word: String, icon: Int, to: String) = Column(Modifier.weight(1f).tap(word, RoundedCornerShape(16.dp)) { open(to) }.background(Ink.Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Ico(icon, null, Ink.Gold, 22); androidx.compose.material3.Text("$n", style = MaterialTheme.typography.headlineMedium); Soft(word) }
            tile(matches.size, if (matches.size == 1) "buyer waiting" else "buyers waiting", R.drawable.ic_handshake, "match"); tile(wait.size, if (wait.size == 1) "payment to follow" else "payments to follow", R.drawable.ic_event, "unsettled"); tile(moving, if (moving == 1) "sauda to deliver" else "saude to deliver", R.drawable.ic_local_shipping, "moving") }
        if (deals.isNotEmpty()) { Heading("Recent saude"); Ledger(deals.take(5)) { SaudaLine(it, open) } }
    }
}
@Composable private fun SaudaLine(d: DealRow, open: (String) -> Unit, end: String = Money.format(d.deal.amountPaise)) = Line(if (d.sellerName != null) "${d.sellerName} to ${d.partyName}" else d.partyName, "${d.deal.slipNo}, ${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label} ${d.itemName}", end, onClick = { open("deal/${d.deal.id}") })

/** One buyer who wants goods, and who can supply them today in the order of the same fixed score. */
@Composable private fun MatchCard(m: Match, open: (String) -> Unit, most: Int) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Ico(R.drawable.ic_person, null, Ink.Navy); Column(Modifier.weight(1f)) { Text("${m.buyer} wants", style = MaterialTheme.typography.titleMedium); Soft("${Quantity.format(m.order.qtyMilli)} ${m.order.unit.label} ${m.item.name}" + (m.order.wantedDay?.let { ", ${dayWord(it)}" } ?: "")) } }
    if (m.sellers.isEmpty()) { Soft("No seller has given a rate for this today."); Second("Add a price list", icon = R.drawable.ic_add) { open("prices") } }
    m.sellers.take(most).forEachIndexed { n, (r, q) ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (n == 0) Ink.Navy else Ink.Wash).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { val ink = if (n == 0) Color.White else Ink.Text
            Column(Modifier.weight(1f)) { Text(r.quote.name, color = ink, style = MaterialTheme.typography.titleMedium); Soft("${Money.format(q.ratePaise)}/${q.unit.label}, score ${r.score} of 100", color = if (n == 0) Ink.Mist else Ink.Soft); if (r.qualityWarning != null) Soft("Last 2 deliveries were poor", color = if (n == 0) Ink.Thread else Ink.Warn) }
            Text("Make sauda", Modifier.tap("Make a sauda with ${r.quote.name}", RoundedCornerShape(12.dp)) { open("order?kind=SAUDA&order=${m.order.id}&seller=${q.supplierId}&rate=${plain(q.ratePaise)}&unit=${q.unit.name}") }.background(if (n == 0) Ink.Thread else Ink.Card).padding(horizontal = 14.dp, vertical = 12.dp), color = Ink.Navy, style = MaterialTheme.typography.labelLarge) } }
}
@Composable fun MatchScreen(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val all by vm.matches.collectAsStateWithLifecycle(null); val parties by vm.parties.collectAsStateWithLifecycle(emptyList()); val items by vm.items.collectAsStateWithLifecycle(emptyList()); var add by remember { mutableStateOf(false) }; val rows = all ?: return Loading()
    Page("Match", back, actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Note an order") } }) {
        Problem(vm.problem)
        if (rows.isEmpty()) Empty(R.drawable.ic_handshake, "No buyer is waiting", "Note what a buyer wants. GallaPay shows which sellers have it today, best first.", "Note an order") { add = true }
        rows.forEach { m -> MatchCard(m, open, 3); TextButton({ vm.act { vm.ops.cancelOrder(m.order.id) } }, enabled = !vm.busy) { Text("They no longer want this", color = Ink.Soft) } }
        if (rows.isNotEmpty()) Soft("Sellers are scored by fixed rules: price 40, quality 40, regularity 20. You choose.")
    }
    if (add) NoteOrder(vm, parties, items) { add = false }
}

/** The goods money goes straight from buyer to seller. The broker only asks whether it did. */
@Composable fun Unsettled(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val all by vm.unsettled.collectAsStateWithLifecycle(null); val rows = all ?: return Loading(); val now = today().toEpochDay()
    Page("Payments to follow", back) { if (rows.isEmpty()) Empty(R.drawable.ic_event, "Every seller has been paid", "Saude stay here until you mark that the buyer has paid the seller.")
        else { Soft("This money goes from the buyer to the seller. It is not yours, so it is not in your khata."); Ledger(rows) { d -> val late = (d.deal.dueDay ?: Long.MAX_VALUE) < now; Line("${d.partyName} to pay ${d.sellerName}", "${d.deal.slipNo}, " + (d.deal.dueDay?.let(::dayWord) ?: "No day set"), Money.format(d.deal.amountPaise), if (late) Ink.Warn else Ink.Text, onClick = { open("deal/${d.deal.id}") }) } } }
}

/** On a sauda's own page: what the broker earns, and whether the seller has been paid. */
@Composable fun SaudaMoney(r: DealRow, events: List<DealEvent>, vm: DealVm) { val d = r.deal; var ask by remember { mutableStateOf(false) }; val paid = events.firstOrNull { it.step == DealStep.SETTLED }; val a = LocalActivity.current
    if (!a.staff) Panel { Fact("Your dalali, not shown on the slip", Money.format(d.allDalali), true, Ink.Pay); if ((d.dalaliPaise ?: 0) > 0) Fact("From ${r.partyName}", Money.format(d.dalaliPaise!!)); if ((d.sellerDalaliPaise ?: 0) > 0) Fact("From ${r.sellerName}", Money.format(d.sellerDalaliPaise!!)) }
    Heading("Buyer to seller"); Panel(edge = if (paid == null && (d.dueDay ?: Long.MAX_VALUE) < today().toEpochDay()) Ink.Warn else null) {
        if (paid != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Column { Text("${r.sellerName} got paid", style = MaterialTheme.typography.titleMedium); Soft("Marked by you, ${stamp(paid.at)}") } }
        else { Text("${r.partyName} pays ${r.sellerName} ${Money.format(d.amountPaise)}", style = MaterialTheme.typography.titleMedium); Soft(d.dueDay?.let { "By ${dayWord(it)}" } ?: "No payment day was set")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("Remind the buyer", Modifier.weight(1f), icon = R.drawable.ic_notifications) { ask = true }; Second("Seller got paid", Modifier.weight(1f), !vm.busy, icon = R.drawable.ic_check) { vm.act { vm.ops.step(d.id, DealStep.SETTLED) } } } }
    }
    if (ask) Sheet("Remind ${r.partyName}", { ask = false }) { var t by remember { mutableStateOf(Tongue.HI) }; LaunchedEffect(Unit) { vm.repo.dao.partyNow(d.partyId)?.let { t = it.lang } }; Chips(Tongue.entries, t, { it.label }) { t = it }
        SendBox(Words.payTheSeller(t, r.partyName, r.sellerName.orEmpty(), d.amountPaise, d.slipNo), t, vm, vm.repo, d.partyId) { how -> vm.repo.log("Reminder opened to share with ${r.partyName} to pay ${r.sellerName} for ${d.slipNo} ($how)", d.id) } }
}

@Composable private fun OwnerOnly(title: String, back: () -> Unit) = Page(title, back) { Empty(R.drawable.ic_lock, "Only the owner sees this", "You can still write saude, note orders and follow up payments.") }

@Composable fun BrokerDalali(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val all by vm.dalali.collectAsStateWithLifecycle(null); val dues by vm.dues.collectAsStateWithLifecycle(emptyList()); val rows = (all ?: return Loading()).filter { it.deal.deal.kind == DealKind.SAUDA }; val now = today().format(dates("MMMM yyyy"))
    if (LocalActivity.current.staff) return OwnerOnly("Dalali earned", back)
    Page("Dalali earned", back, color = Ink.Navy, hero = { Soft(now, color = Color(0xFFC9D0DF)); Rolling(rows.filter { it.deal.deal.createdAt.toDay().format(dates("MMMM yyyy")) == now }.sumOf { it.amountPaise }, HeroStyle, Ink.Thread); Soft("${Money.format(dues.sumOf { it.totalPaise })} still to collect in all", color = Color(0xFFD5DBE8)) }) {
        if (rows.isEmpty()) Empty(R.drawable.ic_handshake, "No dalali yet", "Every sauda you confirm adds its dalali here, from each side that pays.", "Make a sauda") { open("order?kind=SAUDA") } else if (dues.isNotEmpty()) Second("See who owes dalali", icon = R.drawable.ic_notifications) { open("dues") }
        rows.groupBy { it.deal.deal.createdAt.toDay().format(dates("MMMM yyyy")) }.forEach { (m, l) -> Heading(m, end = Money.format(l.sumOf { it.amountPaise })); Ledger(l) { SaudaLine(it.deal, open, Money.format(it.amountPaise)) } }
    }
}

@Composable fun BrokerReports(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val all by vm.deals.collectAsStateWithLifecycle(null); val dues by vm.dues.collectAsStateWithLifecycle(emptyList()); val wait by vm.unsettled.collectAsStateWithLifecycle(emptyList()); var by by remember { mutableStateOf("Buyer") }; val deals = (all ?: return Loading()).filter { it.deal.kind == DealKind.SAUDA }; val count = deals.slips().size
    val rows = remember(deals, by) { deals.groupBy { when (by) { "Buyer" -> it.partyName; "Seller" -> it.sellerName.orEmpty(); else -> it.itemName } }.map { (k, v) -> Triple(k, v.sumOf { it.deal.allDalali }, v.distinctBy { it.deal.slip }.size) }.sortedByDescending { it.second } }
    if (LocalActivity.current.staff) return OwnerOnly("Reports", back)
    Page("Reports", back) {
        Panel { Soft("Dalali from $count saude"); Amount(deals.sumOf { it.deal.allDalali }, Ink.Pay); Soft("${Money.format(deals.sumOf { it.deal.amountPaise })} of goods moved through you") }
        Heading("Where your dalali comes from"); Chips(listOf("Buyer", "Seller", "Goods"), by, { it }) { by = it }
        if (rows.isEmpty()) Soft("This fills in after your first sauda.") else Panel { val m = rows.maxOf { it.second }.coerceAtLeast(1); rows.take(8).forEach { (k, v, n) -> BarRow(k, v, m, "${Money.format(v)}, $n ${if (n == 1) "sauda" else "saude"}", Ink.Pay) } }
        Heading("Still open"); Panel { val c = dues.sumOf { it.totalPaise }; val w = wait.sumOf { it.deal.amountPaise }; Fact(toCollect(all.orEmpty()), Money.format(c), true); Fact("Buyers still to pay sellers", Money.format(w), true); Soft("The second figure is not your money. It shows how much you are following up.") }
        if (dues.isNotEmpty()) Second("See who owes dalali") { open("dues") }
    }
}
