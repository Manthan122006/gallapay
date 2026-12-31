package com.axiom.gaddi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel class OpsVm @Inject constructor(val repo: Repo, val ops: Ops) : BaseVm() {
    val business = repo.dao.business(); val parties = repo.dao.parties(); val items = repo.dao.items(); val deals = repo.dao.deals(); val ledger = repo.dao.allLedger(); val stock = ops.stock(); val dues = ops.dues(); val dalali = ops.dalali(); val bills = repo.billViews()
    val orders = combine(repo.dao.orders(), repo.dao.parties(), repo.dao.items()) { o, p, i -> o.filter { it.status == OrderStatus.OPEN }.map { x -> Triple(x, p.first { it.party.id == x.partyId }.party.name, i.first { it.id == x.itemId }.name) } }
    /** The best supplier today for goods that must be bought, from the same fixed ranking as the comparison screen. */
    val best = combine(repo.dao.quotesToday(today().toEpochDay()), repo.dao.ratings()) { q, _ -> q.groupBy { it.itemId }.mapValues { (_, v) -> repo.rank(v).firstOrNull()?.let { r -> r to v.first { it.supplierId == r.quote.supplierId } } } }
    val own = repo.dao.ownRates(today().toEpochDay()); val matches = ops.matches(); val unsettled = ops.unsettled()
}

/** Sends as words or as a spoken message, straight to that person's chat. The owner presses send in WhatsApp. */
@Composable internal fun SendBox(text: String, lang: Tongue, vm: BaseVm, repo: Repo, to: String, sent: suspend (String) -> Unit) {
    val c = LocalContext.current; val chat = rememberChat(vm, repo); val sp = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { sp.close() } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)).background(Color(0xFFE3F1E4)).padding(16.dp)) { Text(text) }
    Problem(sp.problem ?: vm.problem)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Second("Listen", Modifier.weight(1f), icon = R.drawable.ic_volume_up) { sp.problem = null; sp.say(text, lang) }
        Second("Send as voice", Modifier.weight(1f), enabled = !vm.busy, icon = R.drawable.ic_mic) { sp.problem = null; chat.to(to) { p -> sp.file(text, lang)?.let { f -> Slip.sound(c, f, p); sent("voice") } } }
    }
    ToPerson("Send as text", to, chat) { p -> if (Slip.words(c, text, p)) sent("text") }
    Box(Modifier.fillMaxWidth(), Alignment.Center) { OtherWay(vm) { if (Slip.words(c, text)) sent("text") } }
}

// ---- Smart reply ----
@HiltViewModel class ReplyVm @Inject constructor(val repo: Repo, val ops: Ops, saved: SavedStateHandle) : BaseVm() {
    val inboxId = saved.get<String>("inbox"); var from by mutableStateOf<InboxItem?>(null); private set
    var party by mutableStateOf<Party?>(null); private set; var item by mutableStateOf<Item?>(null); private set; var read by mutableStateOf<DealRead?>(null); private set
    var base by mutableStateOf<Pair<Long, MandiUnit>?>(null); private set; var why by mutableStateOf(""); private set; var stock by mutableStateOf<StockRow?>(null); private set; var score by mutableStateOf<Score?>(null); private set
    val parties = repo.dao.parties().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList()); val items = repo.dao.items().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    init { viewModelScope.launch { inboxId?.let { repo.dao.inboxNow(it) }?.let { i -> from = i; val d = MandiReader.readDeal(i.text, repo.knownParties(), repo.knownItems()); read = d; pick(d.party.value, d.item.value) } } }
    fun pick(p: String?, i: String?) { viewModelScope.launch {
        party = p?.let { repo.dao.partyNow(it) } ?: party; item = i?.let { repo.dao.itemNow(it) } ?: item; val a = party; val g = item
        if (a != null) score = ops.score(a.id)
        if (a != null && g != null) {
            stock = ops.stock().first().firstOrNull { it.item.id == g.id }
            val last = ops.lastSaleRate(a.id, g.id); val own = repo.dao.ownRateNow(g.id)?.takeIf { it.day == today().toEpochDay() }
            base = last?.let { it.ratePaise to it.rateUnit } ?: own?.let { ops.tierRate(a.id, it, repo.dao.businessNow()!!) to it.unit }
            why = if (last != null) "Last rate to ${a.name}" else if (own != null) "Your rate today" else ""
        }
    } }
}

@Composable fun Reply(open: (String) -> Unit, back: () -> Unit) {
    val vm: ReplyVm = hiltViewModel(); val parties by vm.parties.collectAsStateWithLifecycle(); val items by vm.items.collectAsStateWithLifecycle(); val p = vm.party; val i = vm.item; val base = vm.base
    var choice by remember { mutableStateOf<RateChoice?>(null) }; var typed by remember { mutableStateOf("") }; var unit by remember { mutableStateOf(MandiUnit.KG) }; var step by remember { mutableStateOf("1") }; var lang by remember(p) { mutableStateOf(p?.lang ?: Tongue.HI) }
    val by = Money.parse(step) ?: 0; val rateUnit = if (choice == RateChoice.TYPED || base == null) unit else base.second
    val rate = when (choice) { RateChoice.KEEP -> base?.first; RateChoice.RAISE -> base?.first?.plus(by); RateChoice.LOWER -> base?.first?.minus(by); RateChoice.TYPED -> Money.parse(typed); null -> null }?.takeIf { it > 0 }
    Page("Reply", back) {
        vm.from?.let { Panel { Text("“${it.text}”"); Soft(it.source) } }
        Pick("Buyer", p?.name, parties.filter { it.party.type != PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { vm.pick(it, null) }); Pick("Goods", i?.name, items.map { Choice(it.id, it.name) }, { vm.pick(null, it) })
        if (p != null && i != null) {
            val s = vm.stock; val want = vm.read?.let { r -> r.qtyMilli.value?.let { q -> r.unit.value?.let { u -> Trade.lineTotal(q, u, 0, u, i.bagGrams).weightGrams } } }; val enough = s?.grams != null && s.grams > 0 && (want == null || s.grams >= want)
            Panel(edge = if (enough) null else Ink.Warn) { Fact("In stock", s?.grams?.let { Ops.weight(it) } ?: "Not known, set the bag weight", true); if (want != null) Fact("They want", Ops.weight(want), true); if (!enough) Text("Not enough in stock, so the reply will say that.", color = Ink.Warn, style = MaterialTheme.typography.titleSmall); vm.score?.let { Soft(it.priceHint) } }
            Heading(base?.let { "${vm.why} was ${Money.format(it.first)}/${it.second.label}".replace("Your rate today was", "Your rate today is") } ?: "What rate will you offer?")
            if (base != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((ch, to) in listOf(RateChoice.LOWER to base.first - by, RateChoice.KEEP to base.first, RateChoice.RAISE to base.first + by)) { val on = choice == ch
                    Column(Modifier.weight(1f).tap { choice = ch }.clip(RoundedCornerShape(16.dp)).background(if (on) Ink.Navy else Ink.Card).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(ch.label, color = if (on) Ink.Thread else Ink.Soft, style = MaterialTheme.typography.labelMedium); Text(Money.format(to.coerceAtLeast(0)), color = if (on) Color.White else Ink.Text, style = MaterialTheme.typography.titleLarge) } } }
                Entry("Raise or lower by (₹)", step, { step = it }, number = true, error = Money.parse(step) == null); TextButton({ choice = RateChoice.TYPED }) { Text("Type another rate") }
            }
            if (base == null || choice == RateChoice.TYPED) { Entry("Rate (₹)", typed, { typed = it; choice = RateChoice.TYPED }, number = true); Chips(MandiUnit.entries, unit, { it.label }) { unit = it } }
            if (rate != null) { Heading("Your message"); Chips(Tongue.entries, lang, { it.label }) { lang = it }
                SendBox(Words.reply(lang, p.name, i.name, vm.read?.qtyMilli?.value?.let(Quantity::format), vm.read?.unit?.value, rate, rateUnit, enough), lang, vm, vm.repo, p.id) { vm.ops.replied(vm.inboxId, p.id, it, rate, choice!!, it) }
                Second("Make the deal slip at this rate") { open("order?kind=SALE&inbox=${vm.inboxId.orEmpty()}&party=${p.id}&item=${i.id}&rate=${plain(rate)}&unit=${rateUnit.name}") } }
            else Soft("Nothing goes out until you choose a rate.")
        }
    }
}

// ---- Stock and orders ----
@Composable fun Stock(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val rows by vm.stock.collectAsStateWithLifecycle(null); val orders by vm.orders.collectAsStateWithLifecycle(emptyList()); val best by vm.best.collectAsStateWithLifecycle(emptyMap()); val parties by vm.parties.collectAsStateWithLifecycle(emptyList())
    var count by remember { mutableStateOf<StockRow?>(null) }; var add by remember { mutableStateOf(false) }; val all = rows ?: return Loading()
    val buy = all.filter { it.need.buyGrams > 0 || it.low }
    @Composable fun want(r: StockRow, g: Long) { val b = best[r.item.id]
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Text(r.item.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); Text(Ops.weight(g), style = MaterialTheme.typography.titleLarge) }
            if (r.orderedGrams > 0) Soft("Buyers want ${Ops.weight(r.orderedGrams)}, stock has ${r.grams?.let { Ops.weight(it) } ?: "unknown"}" + if (r.comingGrams > 0) ", ${Ops.weight(r.comingGrams)} on the way" else "") else Soft("Below your ${Ops.weight(r.item.lowGrams ?: 0)} low-stock mark")
            if (b != null) { val (q, x) = b; Second("Buy from ${q.quote.name} at ${Money.format(x.ratePaise)}/${x.unit.label}", icon = R.drawable.ic_shopping_cart) { open("order?kind=PURCHASE&party=${x.supplierId}&item=${x.itemId}&rate=${plain(x.ratePaise)}&unit=${x.unit.name}") }; Soft(q.reasons.take(3).joinToString(". ")) }
            else Second("Add a price list to compare", icon = R.drawable.ic_add) { open("prices") }
        } }
    Page("Stock and orders", back, actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Note an order") } }) {
        Heading("Aaj kya kharidna hai"); if (buy.isEmpty()) Panel { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Text("Nothing to buy for the orders you have noted.") } }
        else Ledger(buy) { r -> want(r, if (r.need.buyGrams > 0) r.need.buyGrams else (r.item.lowGrams ?: 0) - (r.grams ?: 0) - r.comingGrams) }
        Heading("Orders waiting", end = "Add") { add = true }
        if (orders.isEmpty()) Soft("When a buyer wants goods but no rate is fixed, save it as an order. It is added up above.") else Ledger(orders) { (o, p, i) -> Line(p, "${Quantity.format(o.qtyMilli)} ${o.unit.label} $i" + (o.wantedDay?.let { ", ${dayWord(it)}" } ?: ""), trailing = { IconButton({ vm.act { vm.ops.cancelOrder(o.id) } }) { Ico(R.drawable.ic_close, "Cancel this order", Ink.Soft) } }, onClick = { open("order?kind=SALE&order=${o.id}") }) }
        Heading("Stock in hand"); if (all.isEmpty()) Soft("Add your goods first.") else { val top = all.maxOf { maxOf(it.grams ?: 0, it.item.lowGrams ?: 0) }.coerceAtLeast(1); Ledger(all) { r -> Column(Modifier.tap("Correct the stock of ${r.item.name}") { count = r }) {
            if (r.grams == null) Line(r.item.name, "Set the weight of one bag to see this", "Not known", Ink.Soft) else { BarRow(r.item.name, r.grams, top, if (r.grams < 0) "${Ops.weight(-r.grams)} short" else Ops.weight(r.grams), if (r.low) Ink.Warn else Ink.Navy); if (r.grams < 0) Soft("More was sold than recorded coming in. Tap to correct it.") }
            if (r.comingGrams > 0) Soft("${Ops.weight(r.comingGrams)} on the way", Modifier.padding(bottom = 8.dp)) } } }
        Soft("Stock moves by itself with every purchase received, sale and return.")
        Problem(vm.problem)
    }
    count?.let { r -> Sheet("Correct ${r.item.name}", { count = null }) { var kg by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; val g = Quantity.parse(kg); val now = r.grams ?: 0
        Fact("GallaPay's count", r.grams?.let { Ops.weight(it) } ?: "Not known", true); Entry("What you counted (kg)", kg, { kg = it }, number = true, error = kg.isNotEmpty() && g == null); Entry("Why is it different?", note, { note = it }, hint = "For example: opening stock, damaged, counted again"); Problem(vm.problem)
        if (g != null && g != now) Soft("This ${if (g > now) "adds ${Ops.weight(g - now)}" else "takes off ${Ops.weight(now - g)}"} and stays in the record.")
        Main("Save count", enabled = r.grams != null && g != null && g != now && note.isNotBlank() && !vm.busy) { vm.act { vm.ops.count(r.item.id, g!! - now, note); count = null } } } }
    if (add) NoteOrder(vm, parties, all.map { it.item }) { add = false }
}

/** A buyer wants goods and no rate is fixed yet. */
@Composable fun NoteOrder(vm: OpsVm, parties: List<PartyBalance>, all: List<Item>, close: () -> Unit) {
    Sheet("Note an order", close) { var p by remember { mutableStateOf<String?>(null) }; var i by remember { mutableStateOf<String?>(null) }; var q by remember { mutableStateOf("") }; var u by remember { mutableStateOf(MandiUnit.BORI) }; var d by remember { mutableStateOf<Long?>(null) }; val t = today().toEpochDay()
        Pick("Buyer", parties.firstOrNull { it.party.id == p }?.party?.name, parties.filter { it.party.type != PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name) }, { p = it }); Pick("Goods", all.firstOrNull { it.id == i }?.name, all.map { Choice(it.id, it.name) }, { i = it })
        Entry("Quantity", q, { q = it }, number = true); Chips(MandiUnit.entries, u, { it.label }) { u = it }; Soft("Wanted"); Chips(listOf(null, t, t + 1, t + 2), d, { if (it == null) "Any day" else dayWord(it) }) { d = it }; Problem(vm.problem)
        Main("Save order", enabled = p != null && i != null && (Quantity.parse(q) ?: 0) > 0 && !vm.busy) { vm.act { vm.ops.order(p!!, i!!, Quantity.parse(q)!!, u, all.first { it.id == i }.bagGrams, d, null); close() } } }
}

// ---- Today's rates ----
@Composable fun Rates(back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val c = LocalContext.current; val items by vm.items.collectAsStateWithLifecycle(emptyList()); val own by vm.own.collectAsStateWithLifecycle(null); val parties by vm.parties.collectAsStateWithLifecycle(emptyList()); val biz by vm.business.collectAsStateWithLifecycle(null)
    var text by remember { mutableStateOf("") }; var earlier by remember { mutableStateOf("") }; var to by remember { mutableStateOf<Party?>(null) }; var rows by remember { mutableStateOf<List<PriceRow>>(emptyList()) }
    // Spoken lists have no line breaks, so a new line starts after each "rupees per unit".
    LaunchedEffect(text) { rows = MandiReader.readPriceList(text.replace(Regex("(?i)(kilo|kg|quintal|bori|katta|किलो|क्विंटल|बोरी|કિલો|બોરી)[,।]?\\s+(?=\\p{L})"), "$1\n"), vm.repo.knownItems()) }
    val saved = own ?: return Loading(); val good = rows.filter { it.item.value != null && it.unit.value != null }
    Page("My rates today", back, bottom = if (good.isEmpty()) null else { { Problem(vm.problem); Main("Save ${good.size} ${if (good.size == 1) "rate" else "rates"}", enabled = !vm.busy) { vm.act { vm.ops.saveOwnRates(good.distinctBy { it.item.value }.map { Triple(it.item.value!!, it.ratePaise, it.unit.value!!) }); text = "" } } } }) {
        Column(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(22.dp)).padding(16.dp)) { CompositionLocalProvider(LocalContentColor provides Color.White) { SpeakPanel("“Moong mogar 92 rupaye kilo, chana 5200 quintal”", beforeListening = { earlier = text.trim() }) { t, _ -> text = (earlier + "\n" + t).trim() } } }
        Entry("Or type them", text, { text = it }, lines = 3, hint = "One per line, like: Moong Mogar 92/kg")
        if (rows.isNotEmpty()) Ledger(rows) { r -> Line(items.firstOrNull { it.id == r.item.value }?.name ?: "“${r.rawItem}” is not in your goods", if (r.item.value == null) "Add it in Goods list first" else if (r.unit.value == null) "Say per what, like /kg" else null, "${Money.format(r.ratePaise)}/${r.unit.value?.label ?: "?"}", if (r.item.value == null || r.unit.value == null) Ink.Warn else Ink.Text) }
        if (saved.isEmpty() && rows.isNotEmpty()) Unit else if (saved.isEmpty()) Empty(R.drawable.ic_campaign, "No rates set today", "Set them once. Frequent buyers get your rate; occasional buyers get your rate plus the gap in Settings.")
        else { Heading("Set for today"); Ledger(saved) { r -> Line(items.firstOrNull { it.id == r.itemId }?.name.orEmpty(), null, "${Money.format(r.ratePaise)}/${r.unit.label}") }
            Heading("Send to"); Ledger(parties.filter { it.party.type != PartyType.SUPPLIER }) { p -> Line(p.party.name, p.party.type.label, trailing = { Ico(R.drawable.ic_share, null, Ink.Navy) }, onClick = { to = p.party }) } }
    }
    to?.let { p -> Sheet("Rates for ${p.name}", { to = null }) { var t by remember { mutableStateOf(p.lang) }
        val lines by produceState<List<String>>(emptyList(), p, t, saved, biz) { value = biz?.let { b -> saved.map { r -> "${items.firstOrNull { it.id == r.itemId }?.name}: ${Money.format(vm.ops.tierRate(p.id, r, b))}/${Words.unit(r.unit, t)}" } }.orEmpty() }
        Chips(Tongue.entries, t, { it.label }) { t = it }; if (lines.isNotEmpty()) SendBox(Words.rates(t, biz?.name.orEmpty(), lines), t, vm, vm.repo, p.id) { ch -> vm.repo.log("Today's rates opened to share with ${p.name} ($ch)", p.id) } } }
}

// ---- Dues and reminders ----
@Composable fun Dues(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val c = LocalContext.current; val all by vm.dues.collectAsStateWithLifecycle(null); val biz by vm.business.collectAsStateWithLifecycle(null); var at by remember { mutableStateOf<DueRow?>(null) }; var paid by remember { mutableStateOf<String?>(null) }; val people by vm.parties.collectAsStateWithLifecycle(emptyList()); val rows = all ?: return Loading(); val total = rows.sumOf { it.totalPaise }
    val deals by vm.deals.collectAsStateWithLifecycle(emptyList())
    Page(if (LocalBroker.current) toCollect(deals) else "To collect", back, color = Ink.Navy, hero = { Rolling(total, HeroStyle, Color(0xFF8FDDB4)); val late = rows.sumOf { it.latePaise }; Soft(if (rows.isEmpty()) "Nobody owes you today" else "From ${rows.size} ${if (LocalBroker.current) (if (rows.size == 1) "person" else "people") else if (rows.size == 1) "buyer" else "buyers"}. ${Money.format(late)} is from before today or past its payment day.", color = Color(0xFFD5DBE8)) }) {
        Problem(vm.problem); if (rows.isEmpty()) Empty(R.drawable.ic_account_balance_wallet, "All collected", "When a buyer owes you, the next reminder shows here.")
        rows.forEach { d -> Panel(edge = if (d.next == ReminderStep.CALL) Ink.Warn else null) {
            Row(Modifier.tap { open("party/${d.party.id}") }, verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(d.party.name, style = MaterialTheme.typography.titleLarge); Soft(if (d.open.firstOrNull()?.dueDay == null) (if (d.daysPast == 0L) "Sold today" else "${if (LocalBroker.current) "Oldest sauda" else "Oldest sale"} is ${d.daysPast} ${if (d.daysPast == 1L) "day" else "days"} old") else if (d.daysPast > 0) "${d.daysPast} ${if (d.daysPast == 1L) "day" else "days"} past the payment day" else if (d.daysPast == 0L) "Due today" else "Due ${dayWord(today().toEpochDay() - d.daysPast)}") }; Text(Money.format(d.totalPaise), style = MaterialTheme.typography.titleLarge) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { ReminderStep.entries.forEach { s -> val on = d.daysPast >= s.afterDays; Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.fillMaxWidth().height(6.dp).background(if (!on) Ink.Wash else if (s == ReminderStep.CALL) Ink.Warn else Ink.Navy, RoundedCornerShape(3.dp))); Text(if (s.afterDays == 0L) "Day 0" else "Day ${s.afterDays}", color = if (on) Ink.Text else Ink.Soft, style = MaterialTheme.typography.labelSmall) } } }
            d.last?.let { Soft("Last: ${it.step.label.lowercase()} reminder, ${stamp(it.at)}") }
            Second("They paid me", icon = R.drawable.ic_account_balance_wallet) { paid = d.party.id }
            if (d.next == ReminderStep.CALL) Main("Call ${d.party.name}", icon = R.drawable.ic_call, enabled = d.party.phone != null && !vm.busy) { if (Hops.dial(c, d.party.phone!!)) vm.act { vm.ops.reminded(d, ReminderStep.CALL, "call") } else vm.problem = "This device has no phone app. Number: ${d.party.phone}" }
            Second(if (d.next == null) "Remind again" else if (d.next == ReminderStep.CALL) "Send a message too" else if (d.next == ReminderStep.REMINDER) "Send a reminder" else "Send ${d.next.label.lowercase()} reminder", icon = R.drawable.ic_notifications) { at = d }
        } }
        Soft("Payments settle the oldest sale first. Reminders stop by themselves once it is paid.")
    }
    val payer = remember(paid) { people.firstOrNull { it.party.id == paid } }; payer?.let { MoneySheet(it, true) { paid = null } }
    at?.let { d -> Sheet("Remind ${d.party.name}", { at = null }) { val step = d.next?.takeIf { it != ReminderStep.CALL } ?: if (d.daysPast >= 7) ReminderStep.FIRM else ReminderStep.POLITE; var tone by remember { mutableStateOf(step) }; var t by remember { mutableStateOf(d.party.lang) }
        Chips(listOf(ReminderStep.POLITE, ReminderStep.FIRM), if (tone == ReminderStep.REMINDER) ReminderStep.POLITE else tone, { it.label }) { tone = it }; Chips(Tongue.entries, t, { it.label }) { t = it }
        SendBox(Words.reminder(t, tone, d.party.name, d.totalPaise) + (biz?.upiId?.let { "\nUPI: $it" } ?: ""), t, vm, vm.repo, d.party.id) { ch -> vm.ops.reminded(d, step, ch) }
        if (biz?.upiId == null) Soft("Add your UPI ID in Settings to include it here.") } }
}

// ---- Dalali ----
@Composable fun DalaliScreen(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val all by vm.dalali.collectAsStateWithLifecycle(null); val biz by vm.business.collectAsStateWithLifecycle(null); val rows = (all ?: return Loading()).filter { it.deal.deal.kind != DealKind.SAUDA }; val b = biz ?: return Loading(); val mine = b.role == "Broker"; val due = rows.filter { !it.settled }.sumOf { it.amountPaise }; val paid = rows.filter { it.settled }.sumOf { it.amountPaise }
    Page("Dalali", back, color = Ink.Navy, hero = { Soft(if (mine) "Still to collect" else "Still to pay your brokers", color = Color(0xFFC9D0DF)); Rolling(due, HeroStyle, Ink.Thread); Soft("${Money.format(paid)} already settled", color = Color(0xFFD5DBE8)) }) {
        Problem(vm.problem)
        if (rows.isEmpty()) Empty(R.drawable.ic_handshake, "No dalali yet", if (b.dalaliValue == null) "Set your dalali rate in Settings. Each ${if (mine) "deal" else "deal through a broker"} then adds its own line here." else "It is worked out at ${dalaliText(b.dalaliPer, b.dalaliValue!!)} on each ${if (mine) "deal" else "deal you mark as through a broker"}.", if (b.dalaliValue == null) "Open settings" else null) { open("settings") }
        rows.groupBy { it.deal.deal.createdAt.toDay().format(dates("MMMM yyyy")) }.forEach { (m, l) -> Heading(m); Ledger(l) { r -> Line(r.deal.partyName, "${r.deal.deal.slipNo}, deal of ${Money.format(r.deal.deal.amountPaise)}", trailing = { Column(horizontalAlignment = Alignment.End) { Text(Money.format(r.amountPaise), style = MaterialTheme.typography.titleMedium); if (r.settled) Soft("Settled", color = Ink.Pay) else TextButton({ vm.act { vm.ops.step(r.deal.deal.id, DealStep.DALALI) } }, enabled = !vm.busy) { Text(if (mine) "Got it" else "Paid it") } } }, onClick = { open("deal/${r.deal.deal.id}") }) } }
    }
}

// ---- Reports ----
@Composable fun Reports(open: (String) -> Unit, back: () -> Unit) {
    val vm: OpsVm = hiltViewModel(); val d0 by vm.deals.collectAsStateWithLifecycle(null); val ledger by vm.ledger.collectAsStateWithLifecycle(emptyList()); val dues by vm.dues.collectAsStateWithLifecycle(emptyList()); val bills by vm.bills.collectAsStateWithLifecycle(emptyList()); val biz by vm.business.collectAsStateWithLifecycle(null); var by by remember { mutableStateOf("Goods") }; val deals = d0 ?: return Loading()
    val t = remember(deals, ledger) { Ops.today(deals, ledger) }; val rows = remember(deals, by) { Ops.profit(deals) { when (by) { "Goods" -> it.itemName; "Buyer" -> it.partyName; else -> it.deal.createdAt.toDay().format(dayFormat) } } }; val sales = deals.filter { it.deal.kind == DealKind.SALE }; val blind = sales.count { it.deal.costPaise == null }
    Page("Reports", back) {
        Heading("Today"); Panel { val m = maxOf(t.salesPaise, t.purchasesPaise, t.inPaise, t.outPaise, 1); BarRow("Sold", t.salesPaise, m, Money.format(t.salesPaise)); BarRow("Bought", t.purchasesPaise, m, Money.format(t.purchasesPaise), Ink.Gold); BarRow("Money in", t.inPaise, m, Money.format(t.inPaise), Ink.Pay); BarRow("Money out", t.outPaise, m, Money.format(t.outPaise), Ink.Soft) }
        if (!LocalActivity.current.staff) { Heading("Profit"); Chips(listOf("Goods", "Buyer", "Day"), by, { it }) { by = it }
        if (rows.isEmpty()) Soft("Profit shows once a sale has a cost. GallaPay takes the cost from your last purchase, or you can type it.") else Panel { Soft("Total profit"); Amount(rows.sumOf { it.profitPaise }, if (rows.sumOf { it.profitPaise } < 0) Ink.Block else Ink.Pay); val m = rows.maxOf { kotlin.math.abs(it.profitPaise) }; rows.take(8).forEach { r -> BarRow(r.label, r.profitPaise, m, "${Money.format(r.profitPaise)}, ${MarginRule.percent(MarginRule.of(r.salesPaise, r.salesPaise - r.profitPaise)?.bp ?: 0)}", Ink.Pay) } }
        if (blind > 0) Soft("$blind ${if (blind == 1) "sale has" else "sales have"} no cost saved, so ${if (blind == 1) "it is" else "they are"} left out.") }
        Heading("Cash ahead"); val out = bills.filter { it.bill.status in listOf(BillStatus.OPEN, BillStatus.APPROVED, BillStatus.HANDED_OFF) && it.verdict.decision != Decision.BLOCK }.sumOf { it.bill.amountPaise }; val inn = dues.sumOf { it.totalPaise }; val m = maxOf(out, inn, biz?.weeklyFixedPaise ?: 0, 1)
        Panel { BarRow("Buyers owe you", inn, m, Money.format(inn), Ink.Pay); BarRow("Bills waiting", out, m, Money.format(out), Ink.Gold); biz?.weeklyFixedPaise?.let { BarRow("Wages and rent this week", it, m, Money.format(it), Ink.Soft) }; biz?.cashPaise?.let { Fact("Cash you entered", Money.format(it), true) } ?: Soft("Enter your cash in Settings to be warned before a bill leaves you short.") }
        if (dues.isNotEmpty()) Second("See who owes you") { open("dues") }
    }
}
