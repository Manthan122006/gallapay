package com.axiom.gaddi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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

@HiltViewModel class KhataVm @Inject constructor(val repo: Repo, val ops: Ops, val books: Books) : BaseVm() { val parties = repo.dao.parties() }

@Composable fun Khata(open: (String) -> Unit) {
    val vm: KhataVm = hiltViewModel(); val all by vm.parties.collectAsStateWithLifecycle(null); var q by remember { mutableStateOf("") }; var type by remember { mutableStateOf<PartyType?>(null) }; var add by remember { mutableStateOf(false) }
    val list = all ?: return Loading(); val shown = list.filter { (type == null || it.party.type == type) && it.party.name.contains(q.trim(), true) }.sortedByDescending { kotlin.math.abs(it.balancePaise) }; val most = shown.maxOfOrNull { kotlin.math.abs(it.balancePaise) }?.coerceAtLeast(1) ?: 1
    LazyPage("Khata", actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Add a person or business") } }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_menu_book, "Your khata is empty", "Add a buyer or supplier, or confirm a deal and it will appear here.", "Add a party") { add = true } }
        else {
            val holders = list.filter { it.balancePaise > 0 }.sortedByDescending { it.balancePaise }
            if (holders.isNotEmpty()) item { Column(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Soft("Your money with others", color = Ink.Mist); Rolling(holders.sumOf { it.balancePaise }, AmountStyle, Ink.Mint); ShareStrip(holders.map { Triple(it.party.name, it.balancePaise, it.party.id) }, open) }; Spacer(Modifier.height(10.dp)) }
            item { Entry("Search", q, { q = it }); Spacer(Modifier.height(8.dp)); Chips(PartyType.entries, type, { it.label + "s" }) { type = if (type == it) null else it }; Spacer(Modifier.height(8.dp)) }
            if (shown.isEmpty()) item { Soft("No one matches.", Modifier.padding(16.dp)) }
            items(shown, key = { it.party.id }) { p -> val over = p.party.creditLimitPaise?.let { p.balancePaise > it } == true; val c = if (over) Ink.Warn else if (p.balancePaise >= 0) Ink.Navy else Ink.Gold
                // The line under each name is its share of the largest balance, so the big accounts stand out while scrolling.
                Column(Modifier.animateItem()) { Line(p.party.name, p.party.type.label + if (over) ", over limit" else "", tint = if (over) Ink.Warn else Ink.Navy, icon = when (p.party.type) { PartyType.SUPPLIER -> R.drawable.ic_storefront; PartyType.BROKER -> R.drawable.ic_handshake; else -> R.drawable.ic_person },
                    trailing = { Column(horizontalAlignment = androidx.compose.ui.Alignment.End) { Text(Money.format(kotlin.math.abs(p.balancePaise)), style = MaterialTheme.typography.titleMedium); Text(if (p.balancePaise > 0) "You get" else if (p.balancePaise < 0) "You pay" else "Settled", color = c, style = MaterialTheme.typography.labelSmall) } }, onClick = { open("party/${p.party.id}") })
                    Box(Modifier.fillMaxWidth().height(3.dp).background(Ink.Line)) { Box(Modifier.fillMaxWidth(kotlin.math.abs(p.balancePaise).toFloat() / most).fillMaxHeight().background(c)) } } }
        }
    }
    if (add) PartySheet(null, "", PartyType.BUYER, { add = false }) { add = false; open("party/$it") }
}

@Composable fun PartySheet(old: Party?, name0: String, type0: PartyType, close: () -> Unit, saved: (String) -> Unit) {
    val vm: KhataVm = hiltViewModel(); val a = LocalActivity.current
    var name by remember { mutableStateOf(old?.name ?: name0) }; var type by remember { mutableStateOf(old?.type ?: type0) }; var phone by remember { mutableStateOf(old?.phone.orEmpty()) }; var also by remember { mutableStateOf(old?.aliases.orEmpty()) }
    var limit by remember { mutableStateOf(old?.creditLimitPaise?.let { Money.format(it).removePrefix("₹") }.orEmpty()) }
    var lang by remember { mutableStateOf(old?.lang ?: Tongue.HI) }; var gst by remember { mutableStateOf(old?.gstin.orEmpty()) }; var place by remember { mutableStateOf(old?.address.orEmpty()) }; var opening by remember { mutableStateOf("") }; var theyOwe by remember { mutableStateOf(type0 != PartyType.SUPPLIER) }
    Sheet(if (old == null) "Add to khata" else "Edit ${old.name}", close) {
        Entry("Name", name, { name = it }); if (old == null) Chips(PartyType.entries, type, { it.label }) { type = it }
        Entry("Phone", phone, { phone = it }, number = true, hint = if (type == PartyType.SUPPLIER) "Used to verify bank account changes. Enter a number you trust." else null)
        if (type == PartyType.BUYER) Entry("Credit limit (₹)", limit, { limit = it }, number = true, hint = "Leave empty for no limit", error = limit.isNotBlank() && Money.parse(limit) == null)
        Entry("Other names or spellings", also, { also = it }, hint = "Separate with commas. Add the Hindi or Gujarati spelling so voice finds them.")
        Soft("Language for replies and reminders"); Chips(Tongue.entries, lang, { it.label }) { lang = it }
        Entry("GSTIN", gst, { gst = it }, hint = "Optional. Used on invoices.", error = gst.isNotBlank() && !GstRule.valid(gst)); Entry("Address", place, { place = it.take(160) }, hint = "Optional. Used on invoices.")
        if (old == null) { Entry("Balance from your old khata (₹)", opening, { opening = it }, number = true, hint = "Leave empty if there is none", error = opening.isNotBlank() && Money.parse(opening) == null); if ((Money.parse(opening) ?: 0) > 0) Chips(listOf(true, false), theyOwe, { if (it) "They owe you" else "You owe them" }) { theyOwe = it } }
        Problem(vm.problem)
        val save: (Boolean) -> Unit = { ask -> vm.act { if (ask) Gate.owner(a, tr("Change saved number"), old!!.name); saved(vm.repo.saveParty(old?.id, name, type, phone, if (type == PartyType.BUYER && limit.isNotBlank()) Money.parse(limit) else null, also, lang, gst, place, (Money.parse(opening) ?: 0).let { if (theyOwe) it else -it })) } }
        // The saved number is what proves an account change, so changing it needs the owner.
        Main("Save", enabled = name.isNotBlank() && !vm.busy && (limit.isBlank() || Money.parse(limit) != null) && (opening.isBlank() || Money.parse(opening) != null)) { save(old?.phone != null && old.phone != phone.trim()) }
    }
}

@Composable fun PartyScreen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: KhataVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val dao = vm.repo.dao
    val pb by remember(id) { dao.party(id) }.collectAsStateWithLifecycle(null); val ledger by remember(id) { dao.ledger(id) }.collectAsStateWithLifecycle(emptyList()); val rows by remember(id) { dao.dealsOf(id) }.collectAsStateWithLifecycle(emptyList()); val deals = remember(rows) { rows.slips() }
    val accounts by remember(id) { dao.accounts(id) }.collectAsStateWithLifecycle(emptyList()); val claims by remember(id) { dao.claims(id) }.collectAsStateWithLifecycle(emptyList()); val quality by remember(id) { dao.quality(id) }.collectAsStateWithLifecycle(emptyList()); val quotes by remember(id) { dao.quotesOf(id) }.collectAsStateWithLifecycle(emptyList())
    val score by produceState<Score?>(null, ledger) { value = vm.ops.score(id) }; var edit by remember { mutableStateOf(false) }; var money by remember { mutableStateOf(false) }; var qr by remember { mutableStateOf(false) }; var account by remember { mutableStateOf(false) }
    val x = pb ?: return Loading(); val p = x.party; val supplier = p.type == PartyType.SUPPLIER; val broker = LocalBroker.current
    Page(p.name, back, color = Ink.Navy, actions = { IconButton({ edit = true }) { Ico(R.drawable.ic_edit_note, "Edit") } }, hero = {
        Soft(when { x.balancePaise > 0 -> "Owes you"; x.balancePaise < 0 -> "You owe"; else -> "All settled" }, color = Color(0xFFC9D0DF)); Rolling(kotlin.math.abs(x.balancePaise), HeroStyle, if (x.balancePaise > 0) Color(0xFF8FDDB4) else Color.White)
        Soft(listOfNotNull(p.type.label, p.phone ?: "no phone saved").joinToString(", "), color = Ink.Mist)
        val line = remember(ledger) { var sum = 0L; ledger.sortedBy { it.at }.map { sum += it.amountPaise; it.at to (if (supplier && !broker) -sum else sum) }.let { l -> if (l.isEmpty()) l else listOf(l.first().first - 86_400_000L to 0L) + l + (System.currentTimeMillis() to l.last().second) } }
        if (line.size > 2) { BalanceLine(line, p.creditLimitPaise); Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Soft(line.first().first.toDay().format(dayFormat), color = Ink.Mist); if (p.creditLimitPaise != null) Soft("Limit ${Money.format(p.creditLimitPaise)}", color = Color(0xFFFFB38A)); Soft("Today", color = Ink.Mist) } }
    }) {
        p.creditLimitPaise?.let { l -> Panel(edge = if (x.balancePaise > l) Ink.Warn else null) { Exposure(x.balancePaise, 0, l) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Second("Call", Modifier.weight(1f), p.phone != null, icon = R.drawable.ic_call) { if (!Hops.dial(c, p.phone!!)) vm.problem = "No phone app found. Number: ${p.phone}" }
            Second("Money in or out", Modifier.weight(1f), icon = R.drawable.ic_account_balance_wallet) { money = true }
        }
        Problem(vm.problem)
        val biz by vm.repo.dao.business().collectAsStateWithLifecycle(null); val unbilled by produceState<List<Pair<DealRow, Long>>>(emptyList(), rows, ledger) { value = vm.ops.unbilled(id) }
        suspend fun statement(): java.io.File = Slip.paper(c, "Statement ${p.name}".replace('/', '-'), p.name, "Khata with ${biz?.name.orEmpty()}, ${today().format(com.axiom.gaddi.device.dayFormat)}", vm.books.statement(id).map { (l, sum) -> Triple(l.at.toDay().format(com.axiom.gaddi.device.dayFormat), l.note + ", balance ${Money.format(kotlin.math.abs(sum))}${if (sum < 0) " Cr" else if (sum > 0) " Dr" else ""}", (if (l.amountPaise > 0) "+" else "−") + Money.format(kotlin.math.abs(l.amountPaise))) } + Triple("Now", if (x.balancePaise > 0) "${p.name} owes ${biz?.name.orEmpty()}" else if (x.balancePaise < 0) "${biz?.name.orEmpty()} owes ${p.name}" else "All settled", Money.format(kotlin.math.abs(x.balancePaise))), "Please tell us within 7 days if any line is wrong.", Mode.isPractice(c))
        val chat = rememberChat(vm, vm.repo); val says = "Khata statement from ${biz?.name.orEmpty()}"
        if (ledger.isNotEmpty()) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ToPerson("Send statement", id, chat, Modifier.weight(1f), first = false) { Slip.share(c, statement(), says, it) }; Second("Print", Modifier.weight(.6f), enabled = !vm.busy, icon = R.drawable.ic_print) { vm.act { Slip.print(a, statement()) } } }; OtherWay(vm) { Slip.share(c, statement(), says) } }
        val bills by remember(id) { vm.repo.dao.dalaliBills() }.collectAsStateWithLifecycle(emptyList())
        suspend fun paper(bill: DalaliBill, saude: List<Pair<DealRow, Long>>, to: ChatTo?) { val b = vm.repo.dao.businessNow()!!; val share = Ops.share(bill.cgstPaise + bill.sgstPaise + bill.igstPaise, saude.map { it.second })
            Slip.share(c, Slip.bill(c, bill.no, "Dalali bill", bill.at, b, p, saude.mapIndexed { n, (d, v) -> Slip.BillLine("Dalali, ${d.deal.slipNo}", "${d.sellerName} to ${d.partyName}, ${d.itemName}, ${d.deal.createdAt.toDay().format(com.axiom.gaddi.device.dayFormat)}", "${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}".takeIf { '+' !in d.itemName } ?: "", "", v, bill.gstBp, share[n]) }, bill.cgstPaise, bill.sgstPaise, bill.igstPaise, "Brokerage for saude made through us.", Mode.isPractice(c), vm.ops.payMe(id, bill.deals.toSet() + bill.id, bill.no)), "Dalali bill ${bill.no} from ${b.name}", to) }
        if (!a.staff && unbilled.isNotEmpty()) Second("Make dalali bill, ${Money.format(unbilled.sumOf { it.second })}", icon = R.drawable.ic_percent, enabled = !vm.busy) { chat.to(id) { to -> val (bill, saude) = vm.ops.dalaliBill(id); paper(bill, saude, to) } }
        bills.filter { it.partyId == id }.takeIf { it.isNotEmpty() && !a.staff }?.let { l -> Heading("Dalali bills"); Ledger(l) { v -> Line(v.no, v.at.toDay().format(dayFormat), Money.format(v.taxablePaise + v.cgstPaise + v.sgstPaise + v.igstPaise), trailing = { IconButton({ vm.act { paper(v, vm.ops.billed(v), null) } }) { Ico(R.drawable.ic_share, "Send another way", Ink.Navy) } }, onClick = { chat.to(id) { paper(v, vm.ops.billed(v), it) } }) } }
        val mine = biz?.upiId?.takeIf { x.balancePaise > 0 }?.let { PayMe(it, biz!!.name, x.balancePaise, "Khata ${today()}") }; mine?.let { Second("Show payment QR, ${Money.format(x.balancePaise)}", icon = R.drawable.ic_qr) { qr = true } }; if (qr && mine != null) PaySheet(mine, { qr = false }) { qr = false; money = true }
        if (x.balancePaise > 0) Second("Send a payment reminder", icon = R.drawable.ic_notifications) { open("dues") }
        if (broker) Main("New sauda with ${p.name}") { open("order?kind=SAUDA&${if (supplier) "seller" else "party"}=$id") } else { Main(if (supplier) "Buy from ${p.name}" else "Sell to ${p.name}") { open("order?kind=${if (supplier) "PURCHASE" else "SALE"}&party=$id") }; if (LocalBoth.current) Second("New sauda with ${p.name}", icon = R.drawable.ic_handshake) { open("order?kind=SAUDA&${if (supplier) "seller" else "party"}=$id") } }
        score?.takeIf { !broker && !supplier && deals.isNotEmpty() || !supplier && it.daysToPay != null }?.let { s -> Heading("Scorecard"); Panel {
            Fact("Takes to pay", s.daysToPay?.let { "$it days on average" } ?: "No payments yet"); Fact("Buying", when (s.trend) { Trend.UP -> "Going up"; Trend.DOWN -> "Going down"; Trend.STEADY -> "Steady"; Trend.NEW -> "Too early to say" }); val m = maxOf(s.last30Paise, s.before30Paise, 1)
            BarRow("Last 30 days", s.last30Paise, m, Money.format(s.last30Paise)); BarRow("30 days before", s.before30Paise, m, Money.format(s.before30Paise), Ink.Soft); Text(s.priceHint, style = MaterialTheme.typography.titleSmall)
            s.suggestedLimitPaise?.takeIf { it != p.creditLimitPaise && p.type == PartyType.BUYER }?.let { Soft("They have owed and cleared up to ${Money.format(it)}. That is a limit their own record supports.") }
        } }
        if (supplier) {
            if (!broker) { Heading("Bank account"); val active = accounts.firstOrNull { it.active }; val pending = claims.filter { it.status == ClaimStatus.OPEN }
            Panel(edge = if (pending.isEmpty()) null else Ink.Hold) {
                if (active == null) { Text("No account saved"); Soft("Bills from ${p.name} stay on HOLD until you save one."); if (!a.staff) Second("Save account") { account = true } }
                else { Line(BillRule.mask(active.accountNo), "${active.how}, ${active.savedAt.toDay().format(dayFormat)}", icon = R.drawable.ic_verified); pending.forEach { k -> Line("Asked to change to ${BillRule.mask(k.accountNo)}", k.source, trailing = { StatusChip(Decision.HOLD.look) }, onClick = { open("verify/${k.id}") }) }; TextButton({ open("claim?party=$id") }) { Text("They say the account changed") } }
            } }
            if (quality.isNotEmpty()) { Heading("Quality"); Panel { Text("${quality.take(6).count { it.rating == Quality.GOOD }} of last ${quality.take(6).size} deliveries good", style = MaterialTheme.typography.titleMedium); Grades(quality.take(6).map { it.rating }) } }
            if (quotes.isNotEmpty()) { Heading("Rates given"); Panel { quotes.forEach { q -> Fact(java.time.LocalDate.ofEpochDay(q.day).format(dayFormat), "${Money.format(q.ratePaise)}/${q.unit.label}") } } }
        }
        Heading("Deals"); if (deals.isEmpty()) Soft("No deals yet.") else Ledger(deals.take(20)) { d -> Line(d.itemName, "${d.deal.slipNo}, ${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}, ${d.deal.createdAt.toDay().format(dayFormat)}", if (d.deal.cancelledAt != null) "Cancelled" else Money.format(d.deal.amountPaise), if (d.deal.cancelledAt != null) Ink.Block else Ink.Text, onClick = { open("deal/${d.deal.id}") }) }
        Heading("Khata entries"); if (ledger.isEmpty()) Soft("No entries yet.") else Ledger(ledger.take(50)) { l -> Line(l.note, l.at.toDay().format(dayFormat), (if (l.amountPaise > 0) "+" else "−") + Money.format(kotlin.math.abs(l.amountPaise)), if (l.amountPaise > 0) Ink.Text else Ink.Pay) }
    }
    if (edit) PartySheet(p, p.name, p.type, { edit = false }) { edit = false }
    if (money) MoneySheet(x, !supplier || broker) { money = false }
    if (account) Sheet("Save account", { account = false }) {
        var no by remember { mutableStateOf("") }; var ifsc by remember { mutableStateOf("") }
        Entry("Account number", no, { no = it }, number = true); Entry("IFSC", ifsc, { ifsc = it }); Soft("Enter it from a cheque or passbook, or after calling ${p.name}. Not from a forwarded message."); Problem(vm.problem)
        Main("Confirm and save", icon = R.drawable.ic_fingerprint, enabled = no.isNotBlank() && !vm.busy) { vm.act { Gate.owner(a, tr("Save bank account"), p.name); vm.repo.addFirstAccount(id, no, ifsc); account = false } }
    }
}

/**
 * Money that has already changed hands. The owner or munim says it arrived; GallaPay has no way to see the bank, and says so.
 * The new balance appears only after the entry is saved.
 */
@Composable fun MoneySheet(x: PartyBalance, received: Boolean, close: () -> Unit) { val vm: KhataVm = hiltViewModel(); val p = x.party
    var amt by remember { mutableStateOf("") }; var how by remember { mutableStateOf("UPI") }; var note by remember { mutableStateOf("") }; var got by remember { mutableStateOf(received) }; val action = remember { newId() }; var done by remember { mutableStateOf<Long?>(null) }; val n = Money.parse(amt)
    val before = remember { x.balancePaise }
    Sheet(if (done != null) "Saved in khata" else if (got) "Money received" else "Money paid", close) {
        done?.let { paid -> val after = before + if (got) -paid else paid
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), androidx.compose.ui.Alignment.Center) { Stamp(Look(if (got) "RECEIVED" else "PAID OUT", Ink.Pay, R.drawable.ic_check_circle)) }
            Parchi { Fact(if (got) "From" else "To", p.name, true); Fact("Amount", Money.format(paid), true); Fact("How", how); Perforation(); var shown by remember { mutableLongStateOf(before) }; LaunchedEffect(Unit) { kotlinx.coroutines.delay(350); shown = after }; Soft(when { after > 0 -> "Still owes you"; after < 0 -> "You owe"; else -> "All settled" }); Rolling(kotlin.math.abs(shown), AmountStyle, Ink.Navy) }
            Main("Done", onClick = close); return@Sheet }
        Chips(listOf(true, false), got, { if (it) "${p.name} paid me" else "I paid ${p.name}" }) { got = it }
        Entry("Amount (₹)", amt, { amt = it }, number = true, error = amt.isNotEmpty() && n == null)
        if (got && x.balancePaise > 0) Chips(listOf(x.balancePaise), n, { "All of it, ${Money.format(it)}" }) { amt = plain(it) }
        Chips(listOf("UPI", "Cash", "Cheque", "Bank"), how, { it }) { how = it }; Entry("Note", note, { note = it }, hint = "Optional, such as a UPI or cheque number")
        if (n != null && n > 0) Panel { val after = x.balancePaise + if (got) -n else n; Fact("Balance now", owes(x.balancePaise)); Fact("After this", owes(after), true) }
        Soft(if (got) "Slide only after the money has reached you. GallaPay cannot see your bank, so this is your word, not a bank check." else "This records money you have already paid. It does not send any."); Problem(vm.problem)
        SlideTo(if (got) "Slide to confirm ${Money.format(n ?: 0)} received" else "Slide to record ${Money.format(n ?: 0)} paid", Ink.Pay, (n ?: 0) > 0, vm.busy) { vm.act { vm.repo.recordMoney(action, p.id, n!!, got, listOf(how, note.trim()).filter { it.isNotEmpty() }.joinToString(", ")); done = n } }
    }
}

@Composable fun ClaimForm(partyId: String?, inboxId: String?, saved: (String) -> Unit, back: () -> Unit) {
    val vm: KhataVm = hiltViewModel(); val all by vm.parties.collectAsStateWithLifecycle(emptyList()); var who by remember { mutableStateOf(partyId) }; var no by remember { mutableStateOf("") }; var ifsc by remember { mutableStateOf("") }; var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(inboxId) { inboxId?.let { vm.repo.dao.inboxNow(it) }?.let { i -> text = i.text; val b = MandiReader.readBill(i.text, vm.repo.knownSuppliers()); who = b.supplier.value ?: who; no = b.accountNo.value.orEmpty(); ifsc = b.ifsc.value.orEmpty() } }
    Page("Account change", back, bottom = { Problem(vm.problem); Main("Put payments on HOLD", color = Ink.Hold, icon = R.drawable.ic_pause_circle, enabled = who != null && no.isNotBlank() && !vm.busy) { vm.act { saved(vm.repo.claim(who!!, no, ifsc.ifBlank { null }, if (inboxId != null) "Message" else "Told to owner", inboxId)) } } }) {
        text?.let { Original(it, null) }
        Text("Nothing changes yet. GallaPay keeps the old account and holds payments until you verify."); Pick("Supplier", all.firstOrNull { it.party.id == who }?.party?.name, all.filter { it.party.type == PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name) }, { who = it })
        Entry("New account number", no, { no = it }, number = true); Entry("IFSC", ifsc, { ifsc = it })
    }
}

/** Old and new side by side. Only the digits that differ are marked, so the change cannot hide in a long number. */
@Composable fun Accounts(saved: String?, asked: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    val a = saved?.takeLast(4).orEmpty(); val b = asked.takeLast(4)
    @Composable fun side(title: String, digits: String, other: String, color: Color, icon: Int) = Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Ink.Card).drawBehind { drawRect(color, size = androidx.compose.ui.geometry.Size(size.width, 4.dp.toPx())) }.padding(14.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Ico(icon, null, color, 18); Text(title, color = color, style = MaterialTheme.typography.titleSmall) }
        if (digits.isEmpty()) Text("None saved", style = MaterialTheme.typography.titleLarge) else Text(buildAnnotatedString { append("••"); digits.forEachIndexed { i, d -> if (other.getOrNull(i) != d) withStyle(SpanStyle(background = color.copy(alpha = .20f))) { append(d) } else append(d) } }, style = AmountStyle)
    }
    side("You saved", a, b, Ink.Pay, R.drawable.ic_verified); side("Now asked", b, a, Ink.Block, R.drawable.ic_warning)
}

@Composable fun Verify(id: String, back: () -> Unit) {
    val vm: KhataVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; var tick by remember { mutableIntStateOf(0) }
    var claim by remember { mutableStateOf<AccountClaim?>(null) }; var party by remember { mutableStateOf<Party?>(null) }; var old by remember { mutableStateOf<BankAccount?>(null) }; var can by remember { mutableStateOf(false) }
    val speaker = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { speaker.close() } }; val demo = remember { Mode.isPractice(a) }; var ring by remember { mutableStateOf(false) }; var said by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(id, tick) { val k = vm.repo.dao.claimNow(id); party = k?.let { vm.repo.dao.partyNow(it.partyId) }; if (old == null) old = k?.let { vm.repo.dao.accountNow(it.partyId) }; can = k != null && vm.repo.canVerify(k); claim = k }
    val k = claim ?: return Loading(); val p = party ?: return Loading(); val open = k.status == ClaimStatus.OPEN
    LaunchedEffect(Unit) { if (open) spoken(c).let { t -> speaker.say(Words.accountAlert(t, p.name), t, true) } }
    val look = when (k.status) { ClaimStatus.OPEN -> Decision.HOLD.look; ClaimStatus.VERIFIED -> Look("VERIFIED", Ink.Pay, R.drawable.ic_verified); ClaimStatus.REJECTED -> Look("KEPT OLD", Ink.Navy, R.drawable.ic_lock) }
    Page("Account check", back, color = look.color, hero = {
        Text(when (k.status) { ClaimStatus.OPEN -> "Ruko. This is not the account you saved."; ClaimStatus.VERIFIED -> "New account saved"; ClaimStatus.REJECTED -> "Old account kept. Nothing changed." }, style = MaterialTheme.typography.headlineLarge)
        Text(if (open) "Someone is asking you to pay ${p.name} on a different account. It may be real, or it may be a fraud." else "${p.name}'s bills are checked against the account below.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp)); CompositionLocalProvider(LocalContentColor provides Ink.Text) { if (k.status == ClaimStatus.VERIFIED) Panel { Fact("Account now", BillRule.mask(k.accountNo), true); Fact("How", "Confirmed by calling the saved number") } else Accounts(old?.accountNo, k.accountNo) }
    }, bottom = {
        Problem(vm.problem)
        if (!open) Main("Done", onClick = back) else if (a.staff) Text("Only the owner can decide on an account. Payments stay on HOLD until then.", style = MaterialTheme.typography.titleSmall) else {
            if (said == false) Main("Keep the old account", icon = R.drawable.ic_lock, enabled = !vm.busy) { vm.act { vm.repo.rejectClaim(id); tick++ } }
            else Main(if (k.calledAt != null) "Call again" else "Call the number you saved", icon = R.drawable.ic_call, enabled = can && !vm.busy) { speaker.hush(); if (demo) ring = true else if (Hops.dial(c, p.phone!!)) vm.act { vm.repo.called(id); tick++ } else vm.problem = "This device has no phone app. Open GallaPay on the phone you call from." }
            if (k.calledAt != null && said != false) Second("They confirmed it. Save new account", color = Ink.Pay, icon = R.drawable.ic_fingerprint, enabled = !vm.busy) { vm.act { Gate.owner(a, tr("Save new account ${BillRule.mask(k.accountNo)}"), tr("${p.name} confirmed it on the saved number")); vm.repo.verifyClaim(id); tick++ } }
            if (said != false) Second("They did not ask for this", color = Ink.Block, enabled = !vm.busy) { vm.act { vm.repo.rejectClaim(id); tick++ } }
        }
    }) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), androidx.compose.ui.Alignment.Center) { Stamp(look) }
        if (open) said?.let { yes -> Panel(edge = if (yes) Ink.Pay else Ink.Block) { StatusChip(Look("SUPPLIER RESPONSE SIMULATED IN DEMO", Ink.Gold, R.drawable.ic_warning)); Text(if (yes) "“Yes, we opened a new account.”" else "“No. We never changed our account.”", style = MaterialTheme.typography.titleMedium); Soft(if (yes) "Save it only if you know the voice." else "Someone else sent that account. Keep the old one.") } }
        if (open && can) { Panel { Fact("Number you saved", p.phone!!, true); Fact("New account came from", k.source); Soft("Never call a number given in the new message or bill. Your PIN proves it is you; only the call proves the account is theirs.") }
            Panel { Timeline(listOf(Step("Payments stopped", stamp(k.createdAt), true, Ink.Hold), Step("You call the saved number", k.calledAt?.let(::stamp), k.calledAt != null, Ink.Hold), Step("You decide", "Save the new account or keep the old one", false, Ink.Hold))) } }
        else if (open) Panel(edge = Ink.Hold) { Text("No trusted number to call", style = MaterialTheme.typography.titleMedium); Text("There was no phone number saved for ${p.name} before this request. A number added later cannot prove it. Keep paying the saved account, or meet them in person.") }
    }
    if (ring) Sheet("Simulated call", { ring = false }) { StatusChip(Look("NO CALL IS MADE", Ink.Gold, R.drawable.ic_warning)); Fact("Number you saved", p.phone!!, true); Text("In a real shop your phone rings this number, not the one on the bill. Here, choose what ${p.name} says when you ask about ${BillRule.mask(k.accountNo)}."); Problem(vm.problem)
        for (yes in listOf(false, true)) Second(if (yes) "“Yes, we opened a new account.”" else "“No. We never changed our account.”", enabled = !vm.busy, icon = R.drawable.ic_forum) { vm.act { vm.repo.called(id, if (yes) "yes, a new account" else "no, they never changed it"); said = yes; ring = false; tick++ } } }
}
