package com.axiom.gaddi.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One field on the form: its value, and what the reader heard, until the owner confirms or changes it. */
data class Slot(val value: String = "", val heard: String = "", val source: String = "", val sure: Sure = Sure.MISSING, val checked: Boolean = false, /** Chosen before the form opened, as in "Sell to Shah Kirana". */ val given: String = "") {
    val needsCheck get() = heard.isNotEmpty() && sure == Sure.CHECK && !checked && value == heard
    fun edit(v: String) = copy(value = v, checked = true)
    fun ok() = copy(checked = true)
    /** Later words may refill a slot the reader filled, but never one the owner typed or confirmed. */
    fun hear(n: Slot) = when {
        checked && value.isNotEmpty() && (value != heard || n.heard.isEmpty() || n.heard == heard) -> this
        // Words that name nobody keep the one already chosen. Words that name someone else are shown for a look, never quietly ignored.
        given.isNotEmpty() && (n.heard.isEmpty() || n.value == given) -> Slot(given, given = given)
        given.isNotEmpty() -> n.copy(sure = Sure.CHECK, given = given)
        else -> n
    }
    fun record(name: String) = if (heard.isEmpty()) null else ReadField("", name, heard, source, sure.name, value, value != heard)
}
fun given(v: String) = Slot(v, given = v)
fun <T> Read<T>.slot(show: (T) -> String) = value?.let { show(it).let { s -> Slot(s, s, source, sure) } } ?: Slot()
fun plain(p: Long) = Money.format(p).removePrefix("₹").replace(",", "")
private val soon get() = dates("EEE d MMM")
fun dayWord(day: Long): String = when (val n = day - today().toEpochDay()) { 0L -> "Today"; 1L -> "Tomorrow"; else -> LocalDate.ofEpochDay(day).format(soon) + if (n < 0) ", ${-n} days ago" else "" }

data class OrderState(
    val text: String = "", val read: Boolean = false, val party: Slot = Slot(), val item: Slot = Slot(), val qty: Slot = Slot(), val unit: Slot = Slot(MandiUnit.BORI.name),
    val rate: Slot = Slot(), val rateUnit: Slot = Slot(), val bag: String = "", val unknownName: String? = null, val deliver: Slot = Slot(), val due: Slot = Slot(),
    /** Empty means the suggested cost from the last purchase is used. */
    val cost: String? = null, val photo: String? = null, val broker: String? = null, val same: String? = null,
    /** Only for a sauda. No dalali typed means the rate from Settings. */ val seller: Slot = Slot(), val dalali: String? = null, val from: DalaliFrom = DalaliFrom.BOTH,
) {
    val slots get() = listOf(party, seller, item, qty, unit, rate, rateUnit, deliver, due)
    val u get() = MandiUnit.entries.firstOrNull { it.name == unit.value }; val ru get() = MandiUnit.entries.firstOrNull { it.name == rateUnit.value }
    val bagGrams get() = Quantity.parse(bag)
    val total: LineTotal? get() { val q = Quantity.parse(qty.value); val r = Money.parse(rate.value); val a = u; val b = ru; return if (q == null || r == null || a == null || b == null) null else Trade.lineTotal(q, a, r, b, bagGrams) }
}

@HiltViewModel class OrderVm @Inject constructor(val repo: Repo, private val ops: Ops, saved: SavedStateHandle) : BaseVm() {
    val kind = saved.get<String>("kind")?.let(DealKind::valueOf) ?: DealKind.SALE
    private val inboxId = saved.get<String>("inbox"); private val orderId = saved.get<String>("order"); private val actionId = newId()
    val business = repo.dao.business().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val parties = repo.dao.parties().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList()); val items = repo.dao.items().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var s by mutableStateOf(OrderState()); private set
    var from by mutableStateOf<InboxItem?>(null); private set
    var last by mutableStateOf<DealRow?>(null); private set
    var suggested by mutableStateOf<Long?>(null); private set
    /** Non-null while the owner is being asked about a warning. */
    var asking by mutableStateOf<List<Finding>?>(null)
    var poor by mutableStateOf<String?>(null)
    private var poorAccepted = false; private var reading: Job? = null

    init {
        viewModelScope.launch {
            saved.get<String>("party")?.let { set(s.copy(party = given(it))) }; saved.get<String>("seller")?.let { set(s.copy(seller = given(it))) }; saved.get<String>("item")?.let { pickItem(it) }
            saved.get<String>("rate")?.let { r -> set(s.copy(rate = given(r), rateUnit = given(saved.get<String>("unit").orEmpty()))) }
            orderId?.let { repo.dao.orderNow(it) }?.let { o -> set(s.copy(party = given(o.partyId), item = given(o.itemId), qty = given(Quantity.format(o.qtyMilli)), unit = given(o.unit.name), bag = (o.bagGrams ?: repo.dao.itemNow(o.itemId)?.bagGrams)?.let(Quantity::format).orEmpty(), deliver = o.wantedDay?.let { Slot("$it") } ?: Slot())) }
            inboxId?.let { id -> repo.dao.inboxNow(id)?.let { from = it; read(it.text) } }
        }
    }
    fun set(n: OrderState) { s = n; viewModelScope.launch { refresh() } }
    private suspend fun refresh() {
        val now = s
        last = if (now.party.value.isNotEmpty() && now.item.value.isNotEmpty()) repo.dao.lastDeal(now.party.value, now.item.value, kind) else null
        suggested = if (kind == DealKind.SALE && now.item.value.isNotEmpty()) now.total?.weightGrams?.let { ops.costFor(now.item.value, it) } else null
        // "kal jaisa rate": take it from this buyer's last deal, and ask the owner to look.
        val l = last; if (now.same != null && l != null && s.rate.value.isEmpty()) { s = s.copy(rate = plain(l.deal.ratePaise).let { Slot(it, it, now.same, Sure.CHECK) }, rateUnit = l.deal.rateUnit.name.let { Slot(it, it, now.same, Sure.HIGH) }); refresh() }
    }
    /** Reads while the owner is still speaking or typing, so the slip fills in as the words arrive. */
    /** A new sentence replaces what the last one filled, but keeps anything the owner typed or picked. */
    fun startOver() { fun Slot.fresh() = if (heard.isNotEmpty() && value == heard && !checked) Slot() else this
        s = s.copy(text = "", read = false, party = s.party.fresh(), seller = s.seller.fresh(), item = s.item.fresh(), qty = s.qty.fresh(), rate = s.rate.fresh(), rateUnit = s.rateUnit.fresh(), deliver = s.deliver.fresh(), due = s.due.fresh(), unknownName = null, same = null) }
    fun type(t: String) { s = s.copy(text = t); reading?.cancel(); reading = viewModelScope.launch { delay(180); read(t) } }
    suspend fun read(t: String) {
        if (t.isBlank()) return
        val sauda = kind == DealKind.SAUDA; val d = MandiReader.readDeal(t, if (sauda) repo.knownBuyers() else repo.knownParties(), repo.knownItems()); val o = s; val seller = if (sauda) o.seller.hear(MandiReader.match(MandiReader.tidy(t), repo.knownSuppliers()).slot { it }) else o.seller; val base = today().toEpochDay(); val item = o.item.hear(d.item.slot { it })
        val bag = item.value.takeIf { it.isNotEmpty() && it != o.item.value }?.let { repo.dao.itemNow(it)?.bagGrams }?.let(Quantity::format) ?: o.bag
        set(s.copy(read = true, seller = seller, party = o.party.hear(d.party.slot { it }).let { p -> d.unknownName?.takeIf { p.given.isNotEmpty() && p.value == p.given && !p.checked }?.let { p.copy(heard = p.value, source = it, sure = Sure.CHECK) } ?: p }, item = item, qty = o.qty.hear(d.qtyMilli.slot(Quantity::format)), unit = if (d.unit.value == null) o.unit else o.unit.hear(d.unit.slot { it.name }), rate = o.rate.hear(d.ratePaise.slot(::plain)), rateUnit = o.rateUnit.hear(d.rateUnit.slot { it.name }),
            bag = bag, unknownName = d.unknownName, deliver = o.deliver.hear(d.deliverIn.slot { "${base + it}" }), due = o.due.hear(d.payIn.slot { "${base + it}" }), same = d.sameAsLast))
    }
    fun pickItem(id: String) { viewModelScope.launch { set(s.copy(item = s.item.edit(id), bag = repo.dao.itemNow(id)?.bagGrams?.let(Quantity::format) ?: s.bag)) } }
    fun useLast(d: Deal) = set(s.copy(rate = s.rate.edit(plain(d.ratePaise)), rateUnit = s.rateUnit.edit(d.rateUnit.name)))
    fun photo(c: android.content.Context, u: android.net.Uri) = act { s = s.copy(photo = Papers.keep(c, u)) }
    val costPaise get() = s.cost?.let { if (it.isBlank()) null else Money.parse(it) } ?: if (s.cost == null) suggested else null
    /** In hundredths of a percent, as typed or from Settings. */
    val dalaliBp get() = (if (s.dalali == null) business.value?.dalaliBp?.toLong() else Money.parse(s.dalali!!))?.takeIf { it in 1..2000 }?.toInt()
    val ready get() = (kind != DealKind.SAUDA || s.seller.value.isNotEmpty() && s.seller.value != s.party.value && dalaliBp != null) && s.total?.amountPaise?.let { it > 0 } == true && s.party.value.isNotEmpty() && s.item.value.isNotEmpty() && s.slots.none { it.needsCheck }

    fun save(accepted: List<Finding>, done: (String) -> Unit) = act {
        val from = if (kind == DealKind.SAUDA) s.seller.value else s.party.value
        if (kind != DealKind.SALE && !poorAccepted) {
            val runs = repo.dao.qualityNow(from).map { it.rating }
            if (runs.size >= 2 && runs.take(2).all { it == Quality.POOR }) { poor = "The last 2 deliveries from ${parties.value.firstOrNull { it.party.id == from }?.party?.name} were poor. Buy anyway?"; return@act }
        }
        val fields = listOfNotNull(s.party.record("Party"), s.seller.record("Seller"), s.item.record("Goods"), s.qty.record("Quantity"), s.unit.record("Unit"), s.rate.record("Rate"), s.rateUnit.record("Rate unit"), s.deliver.record("Delivery"), s.due.record("Payment by"))
        val r = repo.saveDeal(DealForm(actionId, kind, s.party.value, s.item.value, Quantity.parse(s.qty.value)!!, s.u!!, Money.parse(s.rate.value)!!, s.ru!!, if (s.u!!.isBag || s.ru!!.isBag) s.bagGrams else null, inboxId, accepted.map { it.reason }, fields,
            s.due.value.toLongOrNull(), s.deliver.value.toLongOrNull(), if (kind == DealKind.SALE) costPaise else null, s.photo, s.broker, orderId, s.seller.value.takeIf { kind == DealKind.SAUDA }, dalaliBp.takeIf { kind == DealKind.SAUDA }, s.from))
        when (r) { is SaveDeal.Saved -> { asking = null; done(r.id) }; is SaveDeal.NeedsOwner -> asking = r.warnings }
    }
    fun acceptPoor(done: (String) -> Unit) { poorAccepted = true; poor = null; save(emptyList(), done) }
    fun later(done: () -> Unit) = act { ops.order(s.party.value, s.item.value, requireNotNull(Quantity.parse(s.qty.value)) { "Enter the quantity" }, requireNotNull(s.u) { "Choose the unit" }, s.bagGrams, s.deliver.value.toLongOrNull(), inboxId); done() }
}

@Composable private fun SpeakHero(vm: OrderVm, speaker: Speaker, setLang: (Tongue) -> Unit) {
    val sale = vm.kind == DealKind.SALE; var typing by remember { mutableStateOf(vm.s.text.isNotBlank()) }
    SpeakPanel(if (vm.kind == DealKind.SAUDA) "“Trader B se Shah Kirana ko teen bori moong, 92 rupaye kilo”" else if (sale) "“Shah Kirana ko teen bori moong, 92 rupaye kilo”" else "“Trader B se 3 bori moong, 91 rupaye kilo”", vm.s.text.isBlank(), setLang, { speaker.hush(); typing = false; vm.startOver() }) { t, _ -> vm.type(t) }
    val used = vm.s.slots.filter { it.value == it.heard }.map { it.source }
    if (vm.s.text.isNotBlank() && !typing) HeardWords(MandiReader.tidy(vm.s.text), used) { typing = true }
    else CompositionLocalProvider(LocalContentColor provides Ink.Text) { TextField(vm.s.text, { typing = true; vm.type(it) }, Modifier.fillMaxWidth(), placeholder = { Text("Or type or paste the order", color = Ink.Soft) }, maxLines = 4, shape = RoundedCornerShape(14.dp), colors = TextFieldDefaults.colors(focusedContainerColor = Ink.Card, unfocusedContainerColor = Ink.Card, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)) }
}

/** A line on the slip. It glows once when words fill it, and stays marked until the owner has looked at anything unsure. */
@Composable fun SlipRow(label: String, value: String?, slots: List<Slot>, ok: () -> Unit, empty: String = "Tap to fill", /** Lines light up one after another, top to bottom. */ wait: Int = 0, edit: () -> Unit) {
    val check = slots.any { it.needsCheck }; val glow = remember { Animatable(0f) }; val buzz = rememberBuzz(); val heard = slots.firstOrNull { it.source.isNotEmpty() && it.value == it.heard }?.source
    LaunchedEffect(value) { if (value != null && heard != null) { kotlinx.coroutines.delay(wait.toLong()); buzz(Buzz.TICK); glow.snapTo(1f); glow.animateTo(0f, tween(900)) } }
    Column(Modifier.fillMaxWidth().drawBehind { if (glow.value > 0f) drawRoundRect(Ink.Thread.copy(alpha = .45f * glow.value), cornerRadius = CornerRadius(10.dp.toPx())) }.tap("Change $label", onClick = edit).heightIn(min = 48.dp).padding(vertical = 2.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.widthIn(min = 88.dp).padding(end = 8.dp), color = Ink.Soft, style = MaterialTheme.typography.bodySmall)
            AnimatedContent(value, Modifier.weight(1f), transitionSpec = { (slideInVertically { it / 2 } + fadeIn()).togetherWith(fadeOut(tween(90))) }, label = label) { v ->
                if (v == null) Text(empty, Modifier.fillMaxWidth(), color = Ink.Soft, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End) else Text(v, Modifier.fillMaxWidth(), color = if (check) Ink.Warn else Ink.Text, textAlign = TextAlign.End, style = MaterialTheme.typography.titleLarge)
            }
        }
        if (check) Row(verticalAlignment = Alignment.CenterVertically) { Text("From “${heard ?: ""}”", Modifier.weight(1f), color = Ink.Warn, style = MaterialTheme.typography.labelSmall); TextButton(ok) { Text("Looks right") } }
    }
}

@Composable fun OrderScreen(saved: (String) -> Unit, back: () -> Unit) {
    val vm: OrderVm = hiltViewModel(); val s = vm.s; val c = LocalContext.current; val a = LocalActivity.current; val parties by vm.parties.collectAsStateWithLifecycle(); val items by vm.items.collectAsStateWithLifecycle(); val biz by vm.business.collectAsStateWithLifecycle()
    val speaker = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { speaker.close() } }; var lang by remember { mutableStateOf(spoken(c)) }
    var newSeller by remember { mutableStateOf<String?>(null) }; var newParty by remember { mutableStateOf<String?>(null) }; var newItem by remember { mutableStateOf<String?>(null) }; var edit by remember { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }
    val sale = vm.kind == DealKind.SALE; val sauda = vm.kind == DealKind.SAUDA; val type = if (vm.kind == DealKind.PURCHASE) PartyType.SUPPLIER else PartyType.BUYER; val total = s.total; val amount = total?.amountPaise
    val from = parties.firstOrNull { it.party.id == s.seller.value }; val who = parties.firstOrNull { it.party.id == s.party.value }; val what = items.firstOrNull { it.id == s.item.value }
    val over = if (sale && who != null && amount != null) who.party.creditLimitPaise?.let { (who.balancePaise + amount - it).takeIf { o -> o > 0 } } else null
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.photo(c, u) }
    Page(if (sauda) "New sauda" else if (sale) "New deal slip" else "New purchase", back, color = Ink.Navy, hero = { vm.from?.takeIf { it.photo != null }?.let { ScanView(rememberPhoto(it.photo) ?: return@let, Papers.scanOf(it.photo), s.slots.map { x -> x.source }.filter { x -> x.length > 1 }.toSet()) } ?: SpeakHero(vm, speaker) { lang = it } }, bottom = {
        Problem(vm.problem ?: speaker.problem)
        if (s.slots.any { it.needsCheck }) Text("Check the marked lines first.", color = Ink.Warn, style = MaterialTheme.typography.titleSmall)
        if (!vm.ready && s.slots.none { it.needsCheck }) Soft(when { sauda && from == null -> "Choose the seller."; sauda && s.seller.value == s.party.value -> "The buyer and the seller cannot be the same."; who == null -> "Choose the ${type.label.lowercase()}."; what == null -> "Choose the goods."; Quantity.parse(s.qty.value) == null -> "Add the quantity."; Money.parse(s.rate.value) == null -> "Add the rate."; s.ru == null -> "Say what the rate is per."; sauda && vm.dalaliBp == null && amount != null -> if (a.staff) "Ask the owner to set the dalali rate in Settings." else "Add your dalali."; else -> "Add the weight of one bag." })
        SlideTo(if (sauda) "Slide to confirm sauda" else if (sale) "Slide to confirm deal slip" else "Slide to confirm purchase", enabled = vm.ready, working = vm.busy) { vm.save(emptyList(), saved) }
        if ((sale || sauda) && who != null && what != null && Quantity.parse(s.qty.value) != null && s.total == null) TextButton({ vm.later(back) }, Modifier.align(Alignment.CenterHorizontally)) { Text("No rate yet. Save as an order") }
    }) {
        if (s.read && s.text.length > 12 && s.slots.all { it.heard.isEmpty() }) Problem("I could not find a deal in those words. Tap a line below to fill it in.")
        Parchi {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(biz?.name.orEmpty(), Modifier.weight(1f), color = Ink.Navy, style = MaterialTheme.typography.titleMedium); Soft("Draft") }
            Perforation()
            if (sauda) { SlipRow("Seller", from?.party?.name, listOf(s.seller), { vm.set(s.copy(seller = s.seller.ok())) }) { edit = "seller" } }
            SlipRow(type.label, who?.party?.name, listOf(s.party), { vm.set(s.copy(party = s.party.ok())) }) { edit = "party" }
            if (who == null) s.unknownName?.let { n -> Second("Add “$n” as a new ${type.label.lowercase()}", icon = R.drawable.ic_add) { newParty = n } }
            SlipRow("Goods", what?.name, listOf(s.item), { vm.set(s.copy(item = s.item.ok())) }) { edit = "item" }
            SlipRow("Quantity", Quantity.parse(s.qty.value)?.let { q -> "${Quantity.format(q)} ${s.u?.label.orEmpty()}" }, listOf(s.qty, s.unit), { vm.set(s.copy(qty = s.qty.ok(), unit = s.unit.ok())) }) { edit = "qty" }
            SlipRow("Rate", Money.parse(s.rate.value)?.let { r -> "${Money.format(r)} / ${s.ru?.label ?: "?"}" }, listOf(s.rate, s.rateUnit), { vm.set(s.copy(rate = s.rate.ok(), rateUnit = s.rateUnit.ok())) }) { edit = "rate" }
            if (s.deliver.value.isNotEmpty()) SlipRow("Delivery", s.deliver.value.toLongOrNull()?.let(::dayWord), listOf(s.deliver), { vm.set(s.copy(deliver = s.deliver.ok())) }) { more = true }
            if (s.due.value.isNotEmpty()) SlipRow("Payment by", s.due.value.toLongOrNull()?.let(::dayWord), listOf(s.due), { vm.set(s.copy(due = s.due.ok())) }) { more = true }
            Perforation()
            Row(verticalAlignment = Alignment.Bottom) { Column(Modifier.weight(1f)) { Text("Total", style = MaterialTheme.typography.titleMedium); Soft(total?.explanation ?: "Needs a quantity and a rate") }; Rolling(amount ?: 0, AmountStyle, if (amount == null) Ink.Soft else Ink.Navy) }
        }
        if (s.rate.value.isNotEmpty() && s.ru == null) Panel(edge = Ink.Warn) { Text("The rate is per what?"); Chips(MandiUnit.entries, s.ru, { it.label }) { vm.set(s.copy(rateUnit = s.rateUnit.edit(it.name))) } }
        if (s.u != s.ru && (s.u?.isBag == true || s.ru?.isBag == true) && s.ru != null) Entry("Weight of one bag (kg)", s.bag, { vm.set(s.copy(bag = it)) }, number = true, hint = "Bag weight differs by goods and market, so check it", error = s.bagGrams == null)
        if (vm.ready && who != null && what != null && amount != null) Second("Read it back to me", icon = R.drawable.ic_volume_up) { speaker.problem = null; speaker.say(Words.readBack(lang, who.party.name, s.qty.value, s.u!!, what.name, amount, over), lang) }
        vm.last?.let { l -> if (Money.parse(s.rate.value) != l.deal.ratePaise || s.ru != l.deal.rateUnit) Panel { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Last time ${Money.format(l.deal.ratePaise)}/${l.deal.rateUnit.label}", style = MaterialTheme.typography.titleMedium); Soft("${Quantity.format(l.deal.qtyMilli)} ${l.deal.unit.label}, ${l.deal.createdAt.toDay().format(dayFormat)}") }; TextButton({ vm.useLast(l.deal) }) { Text("Use this rate") } } } }
        if (sauda && amount != null && !a.staff) { val bp = vm.dalaliBp; val each = Dalali.of(amount, bp) ?: 0; val sides = if (s.from == DalaliFrom.BOTH) 2 else 1
            Heading("Your dalali"); Panel {
                Row(verticalAlignment = Alignment.Bottom) { Column(Modifier.weight(1f)) { Soft("You earn"); Rolling(each * sides, AmountStyle, if (each > 0) Ink.Pay else Ink.Soft) }; if (bp != null) Text(MarginRule.percent(bp.toLong()) + if (sides == 2) " × 2" else "", style = MaterialTheme.typography.titleLarge) }
                Soft("Paid by"); Chips(DalaliFrom.entries, s.from, { it.label }) { vm.set(s.copy(from = it)) }
                Entry("Dalali rate (%)", s.dalali ?: biz?.dalaliBp?.let { plain(it.toLong()) }.orEmpty(), { vm.set(s.copy(dalali = it)) }, number = true, error = s.dalali?.isNotEmpty() == true && bp == null, hint = "From each side that pays. Not shown on the slip.")
            } }
        if (sale && who != null) { Heading("Their credit"); Panel(edge = if (over != null) Ink.Warn else null) { who.party.creditLimitPaise?.let { Exposure(who.balancePaise, amount ?: 0, it) } ?: Text("No credit limit set. ${owes(who.balancePaise)}.") } }
        if (sale && amount != null && !a.staff) { val m = vm.costPaise?.let { MarginRule.of(amount, it) }; val low = MarginRule.check(amount, vm.costPaise, biz?.minMarginBp)
            Heading("Your margin"); Panel(edge = if (low != null) Ink.Warn else null) {
                if (m != null) Row(verticalAlignment = Alignment.Bottom) { Column(Modifier.weight(1f)) { Soft(if (m.profitPaise < 0) "Loss" else "Profit"); Rolling(kotlin.math.abs(m.profitPaise), AmountStyle, if (m.profitPaise < 0) Ink.Block else Ink.Pay) }; Text(MarginRule.percent(m.bp), style = MaterialTheme.typography.titleLarge) }
                low?.let { Text(it.reason, color = Ink.Warn, style = MaterialTheme.typography.titleSmall) }
                Entry("What these goods cost you (₹)", s.cost ?: vm.suggested?.let(::plain).orEmpty(), { vm.set(s.copy(cost = it)) }, number = true, hint = if (s.cost == null && vm.suggested != null) "From your last purchase. Change it if this lot cost something else." else "Leave empty if you do not know. Only you see this.")
            } }
        if (!more) TextButton({ more = true }) { Text(if (sauda) "Add delivery day, payment day or photo" else "Add delivery day, payment day, photo or broker") } else {
            Heading("More details")
            Soft("Delivery"); Days(listOf(null to "Not set", 0 to "Today", 1 to "Tomorrow", 2 to "In 2 days"), s.deliver.value) { vm.set(s.copy(deliver = s.deliver.edit(it))) }
            Soft(if (sauda) "Buyer pays the seller by" else if (sale) "Payment due" else "You pay by"); Days(listOf(null to "Not set", 0 to "Today", 7 to "7 days", 15 to "15 days", 30 to "30 days"), s.due.value) { vm.set(s.copy(due = s.due.edit(it))) }
            Second(if (s.photo == null) "Add a photo of the sample" else "Change the sample photo", icon = R.drawable.ic_photo_camera) { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            s.photo?.let { p -> rememberPhoto(p)?.let { Image(it, "Sample photo", Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop) } }
            val brokers = if (sauda) emptyList() else parties.filter { it.party.type == PartyType.BROKER && it.party.id != s.party.value }; if (brokers.isNotEmpty()) Pick("Through broker", brokers.firstOrNull { it.party.id == s.broker }?.party?.name ?: "No broker", listOf(Choice("", "No broker")) + brokers.map { Choice(it.party.id, it.party.name) }, { vm.set(s.copy(broker = it.ifEmpty { null })) })
        }
    }
    when (edit) {
        "party" -> Chooser(type.label, parties.filter { it.party.type == type || it.party.type == PartyType.BROKER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { edit = null }, { vm.set(s.copy(party = s.party.edit(it))) }, { newParty = it })
        "seller" -> Chooser("Seller", parties.filter { it.party.type == PartyType.SUPPLIER && it.party.id != s.party.value }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { edit = null }, { vm.set(s.copy(seller = s.seller.edit(it))) }, { newSeller = it })
        "item" -> Chooser("Goods", items.map { Choice(it.id, it.name) }, { edit = null }, vm::pickItem, { newItem = it })
        "qty" -> Sheet("Quantity", { edit = null }) { Entry("How much", s.qty.value, { vm.set(s.copy(qty = s.qty.edit(it))) }, number = true, error = s.qty.value.isNotEmpty() && Quantity.parse(s.qty.value) == null); Chips(MandiUnit.entries, s.u, { it.label }) { vm.set(s.copy(unit = s.unit.edit(it.name))) }; Main("Done") { edit = null } }
        "rate" -> Sheet("Rate", { edit = null }) { Entry("Rate (₹)", s.rate.value, { vm.set(s.copy(rate = s.rate.edit(it))) }, number = true, error = s.rate.value.isNotEmpty() && Money.parse(s.rate.value) == null); Soft("Per"); Chips(MandiUnit.entries, s.ru, { it.label }) { vm.set(s.copy(rateUnit = s.rateUnit.edit(it.name))) }; Main("Done") { edit = null } }
    }
    vm.asking?.let { w -> Sheet("Your decision", { vm.asking = null }) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { Stamp(Decision.WARN.look) }
        w.forEach { Text(it.reason, style = MaterialTheme.typography.titleMedium) }; who?.party?.creditLimitPaise?.let { if (sale) Exposure(who.balancePaise, amount ?: 0, it) }
        if (!a.staff) Soft("If you go ahead, this warning is kept in the record."); Problem(vm.problem)
        Main("Change the order") { vm.asking = null }; if (a.staff) { Second("Save it as an order", enabled = !vm.busy) { vm.later { vm.asking = null; back() } }; Soft("Only the owner can go past a warning. Save it as an order and they will see it.") } else Second("Go ahead anyway", color = Ink.Warn, enabled = !vm.busy) { vm.save(w, saved) }
    } }
    vm.poor?.let { Sheet("Check quality first", { vm.poor = null }) { Box(Modifier.fillMaxWidth(), Alignment.Center) { Stamp(Decision.WARN.look) }; Text(it, style = MaterialTheme.typography.titleMedium); Main("Choose another supplier") { vm.poor = null; back() }; Second("Buy anyway", color = Ink.Warn) { vm.acceptPoor(saved) } } }
    newParty?.let { PartySheet(null, it, type, { newParty = null }) { id -> newParty = null; vm.set(vm.s.copy(party = vm.s.party.edit(id))) } }
    newSeller?.let { PartySheet(null, it, PartyType.SUPPLIER, { newSeller = null }) { id -> newSeller = null; vm.set(vm.s.copy(seller = vm.s.seller.edit(id))) } }
    newItem?.let { ItemSheet(null, it, { newItem = null }) { id -> newItem = null; vm.pickItem(id) } }
}
@Composable private fun Days(options: List<Pair<Int?, String>>, value: String, pick: (String) -> Unit) { val base = today().toEpochDay(); val now = value.toLongOrNull()?.let { (it - base).toInt() }
    val all = if (now == null || options.any { it.first == now }) options else options + (now to dayWord(base + now))
    Chips(all, all.first { it.first == now }, { it.second }) { pick(it.first?.let { n -> "${base + n}" }.orEmpty()) } }

@HiltViewModel class DealVm @Inject constructor(val repo: Repo, val ops: Ops) : BaseVm() { val business = repo.dao.business() }

@Composable fun DealScreen(id: String, fresh: Boolean, open: (String) -> Unit, back: () -> Unit) {
    val vm: DealVm = hiltViewModel(); val c = LocalContext.current; val a = LocalActivity.current; val dao = vm.repo.dao; val d by remember(id) { dao.deal(id) }.collectAsStateWithLifecycle(null); val b by vm.business.collectAsStateWithLifecycle(null)
    val fields by remember(id) { dao.fields(id) }.collectAsStateWithLifecycle(emptyList()); val events by remember(id) { dao.eventsOf(id) }.collectAsStateWithLifecycle(emptyList()); val returns by remember(id) { dao.returnsOf(id) }.collectAsStateWithLifecycle(emptyList()); val inv by remember(id) { dao.invoice(id) }.collectAsStateWithLifecycle(null)
    val log by remember(id) { dao.auditOf(id) }.collectAsStateWithLifecycle(emptyList()); var rated by remember { mutableStateOf<Quality?>(null) }; var sheet by remember { mutableStateOf<String?>(null) }; var first by remember { mutableStateOf(fresh) }; var bag by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { rated = dao.ratingOf(id)?.rating }
    val r = d ?: return Loading(); val biz = b ?: return Loading(); val deal = r.deal; val sale = deal.kind == DealKind.SALE; val sauda = deal.kind == DealKind.SAUDA; val done = events.map { it.step }.toSet()
    val qr = remember(r, biz.name) { Slip.qr(Slip.qrText(r, biz.name), 480).asImageBitmap() }
    val reply = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.act { vm.ops.step(id, DealStep.REPLY, "", Papers.keep(c, u)) } }
    Page(if (sauda) "Sauda" else if (sale) "Deal slip" else "Purchase", back, color = Ink.Navy, hero = {
        Printed(first) { Parchi {
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(biz.name, color = Ink.Navy, style = MaterialTheme.typography.titleMedium); Soft(deal.createdAt.toDay().format(dayFormat)) }; Text(deal.slipNo, color = Ink.Navy, style = MaterialTheme.typography.titleLarge) }
            Perforation(); r.sellerName?.let { Fact("Seller", it, true) }; Fact(if (sale || sauda) "Buyer" else "Supplier", r.partyName, true); Fact("Goods", r.itemName, true); Fact("Quantity", "${Quantity.format(deal.qtyMilli)} ${deal.unit.label}", true); Fact("Rate", "${Money.format(deal.ratePaise)} per ${deal.rateUnit.label}", true)
            deal.deliverDay?.let { Fact("Delivery by", LocalDate.ofEpochDay(it).format(dayFormat), true) }; deal.dueDay?.let { Fact("Payment by", LocalDate.ofEpochDay(it).format(dayFormat), true) }
            Perforation()
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Soft("Total"); Text(Money.format(deal.amountPaise), color = Ink.Navy, style = AmountStyle); Soft(Trade.lineTotal(deal.qtyMilli, deal.unit, deal.ratePaise, deal.rateUnit, deal.bagGrams).explanation) }; Image(qr, "QR code with the details of this slip", Modifier.size(92.dp)) }
        } }
    }, bottom = {
        Problem(vm.problem)
        if (deal.cancelledAt != null) Main("Write it again, corrected", icon = R.drawable.ic_edit_note) { open("order?kind=${deal.kind.name}&party=${deal.partyId}&item=${deal.itemId}&rate=${plain(deal.ratePaise)}&unit=${deal.rateUnit.name}" + (deal.sellerId?.let { "&seller=$it" } ?: "")) }
        else Main(if (sauda) "Send slip to both" else if (sale) "Send slip to ${r.partyName}" else "Share slip", icon = R.drawable.ic_share) { first = false; vm.act { Slip.share(c, Slip.pdf(c, r, biz.name, Mode.isPractice(c)), "Deal slip ${deal.slipNo} from ${biz.name}. Please reply OK to confirm.") } }
    }) {
        if (deal.cancelledAt != null) { Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { Stamp(Look("CANCELLED", Ink.Block, R.drawable.ic_block)) }
            Panel(edge = Ink.Block) { Text("This deal no longer counts in the khata, stock or reports. It stays here for the record.", style = MaterialTheme.typography.titleMedium); Soft(stamp(deal.cancelledAt)); log.lastOrNull { "cancelled" in it.text }?.let { Text(it.text, style = MaterialTheme.typography.bodySmall) } }; return@Page }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Text(if (sauda) "Saved. Only your dalali is in the khata, not the price of the goods." else "Saved in khata. ${if (sale) "${r.partyName} owes" else "You owe ${r.partyName}"} ${Money.format(deal.amountPaise - returns.sumOf { it.amountPaise })} for this.") }
        if (sauda) SaudaMoney(r, events, vm)
        deal.creditNote?.let { Panel(edge = Ink.Warn) { StatusChip(Decision.WARN.look); Text(it); Soft("You chose to go ahead.") } }
        if (sale && !a.staff) deal.costPaise?.let { MarginRule.of(deal.amountPaise, it) }?.let { m -> Panel { Fact("Your margin, not shown on the slip", "${Money.format(m.profitPaise)}, ${MarginRule.percent(m.bp)}", true, if (m.profitPaise < 0) Ink.Block else Ink.Pay) } }
        deal.photo?.let { p -> rememberPhoto(p)?.let { Image(it, "Sample photo", Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop) } }

        Heading("Delivery"); fun at(s: DealStep) = events.firstOrNull { it.step == s }?.let { stamp(it.at) }
        Panel {
            Timeline(listOf(Step("Deal made", stamp(deal.createdAt), true)) + listOf(DealStep.PACKED, DealStep.ON_WAY, DealStep.DELIVERED).map { s -> Step(if (s == DealStep.DELIVERED && !sale && !sauda) "Received" else s.label, at(s), s in done || (s != DealStep.DELIVERED && DealStep.DELIVERED in done) || (s == DealStep.PACKED && DealStep.ON_WAY in done)) })
            val next = listOf(DealStep.PACKED, DealStep.ON_WAY, DealStep.DELIVERED).filter { it.ordinal > (done.filter { x -> x <= DealStep.DELIVERED }.maxOfOrNull { x -> x.ordinal } ?: -1) }
            if (next.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (if (sale || sauda) next.take(2) else next.takeLast(1)).forEach { s -> Second(if (s == DealStep.DELIVERED && !sale && !sauda) "Goods received" else "Mark ${s.label.lowercase()}", Modifier.weight(1f), !vm.busy, icon = R.drawable.ic_local_shipping.takeIf { s == DealStep.ON_WAY }) { vm.act { vm.ops.step(id, s) } } } }
        }
        if (!sale) { Heading("How was the quality?"); Chips(Quality.entries, rated, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { q -> vm.act { vm.repo.rate(id, q); rated = q } }; Soft("Used when comparing suppliers.") }
        if (sale || sauda) { Heading("Buyer's confirmation"); val replies = events.filter { it.step == DealStep.REPLY }
            if (replies.isEmpty()) Soft("Send the slip and ask for an OK. Then attach their reply here as proof.") else replies.forEach { e -> Panel { if (e.note.isNotEmpty()) Text("“${e.note}”", style = MaterialTheme.typography.titleMedium); Soft("Buyer reply attached by owner, ${stamp(e.at)}"); e.photo?.let { p -> rememberPhoto(p)?.let { Image(it, "Buyer's reply", Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) } } } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("Attach screenshot", Modifier.weight(1f), icon = R.drawable.ic_image) { reply.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; Second("Write their reply", Modifier.weight(1f), icon = R.drawable.ic_edit_note) { sheet = "reply" } } }
        Heading(if (sauda) "Complaints" else "Returns and complaints"); if (returns.isNotEmpty() || events.any { it.step == DealStep.COMPLAINT }) { Panel(edge = Ink.Warn) { returns.forEach { Fact("${Quantity.format(it.qtyMilli)} ${deal.unit.label} returned${if (it.note.isEmpty()) "" else ", ${it.note}"}", "−${Money.format(it.amountPaise)}") }; events.filter { it.step == DealStep.COMPLAINT }.forEach { Fact(it.note, stamp(it.at)) } } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (!sauda) Second("Goods returned", Modifier.weight(1f), icon = R.drawable.ic_undo) { sheet = "return" }; Second("Add complaint", Modifier.weight(1f), icon = R.drawable.ic_warning) { sheet = "complaint" } }
        if (sale) { Heading("Invoice"); val item by produceState<Item?>(null, deal.itemId) { value = dao.itemNow(deal.itemId) }
            inv?.let { v -> Panel { Fact("Goods", Money.format(v.taxablePaise)); if (v.cgstPaise + v.sgstPaise > 0) { Fact("CGST", Money.format(v.cgstPaise)); Fact("SGST", Money.format(v.sgstPaise)) }; if (v.igstPaise > 0) Fact("IGST", Money.format(v.igstPaise)); Fact("Total", Money.format(v.taxablePaise + v.cgstPaise + v.sgstPaise + v.igstPaise), true) } }
            if (inv == null) Soft(item?.let { if (it.gstBp == 0) "No GST rate is set for ${it.name}, so this will be a bill with no tax. If tax applies, set the rate in More, Goods list." else "${MarginRule.percent(it.gstBp.toLong())} GST will be added to the khata." }.orEmpty())
            Second(if (inv == null) "Make invoice" else "Share ${inv!!.no}", icon = R.drawable.ic_description, enabled = !vm.busy) { vm.act { val v = vm.ops.invoice(id); val p = dao.partyNow(deal.partyId)!!; val i = dao.itemNow(deal.itemId)!!
                Slip.share(c, Slip.paper(c, v.no, if (v.gstBp == 0) "Bill of supply" else "Tax invoice", "${v.no}   ${v.at.toDay().format(dayFormat)}", listOfNotNull(Triple("From", biz.name + (biz.gstin?.let { " (GSTIN $it)" } ?: ""), ""), Triple("To", p.name + (p.gstin?.let { " (GSTIN $it)" } ?: ""), ""), Triple("Goods", "${i.name}${i.hsn?.let { " (HSN $it)" } ?: ""}, ${Quantity.format(deal.qtyMilli)} ${deal.unit.label} at ${Money.format(deal.ratePaise)}/${deal.rateUnit.label}", Money.format(deal.amountPaise)),
                    (deal.amountPaise - v.taxablePaise).takeIf { it > 0 }?.let { Triple("Returns", "Goods returned", "-" + Money.format(it)) }, v.cgstPaise.takeIf { v.cgstPaise + v.sgstPaise > 0 }?.let { Triple("CGST", "Central tax", Money.format(it)) }, v.sgstPaise.takeIf { v.cgstPaise + v.sgstPaise > 0 }?.let { Triple("SGST", "State tax", Money.format(it)) }, v.igstPaise.takeIf { it > 0 }?.let { Triple("IGST", "Integrated tax", Money.format(it)) },
                    Triple("Total", "Amount to pay", Money.format(v.taxablePaise + v.cgstPaise + v.sgstPaise + v.igstPaise))), "Against deal slip ${deal.slipNo}.", Mode.isPractice(c)), "Invoice ${v.no} from ${biz.name}") } } }
        if (fields.isNotEmpty()) { Heading("What was read"); Ledger(fields) { f -> Line(f.field, "“${f.source}”", if (f.corrected) "Corrected" else "Kept", if (f.corrected) Ink.Warn else Ink.Soft) } }
        if (!a.staff) TextButton({ vm.problem = null; sheet = "cancel" }, Modifier.align(Alignment.CenterHorizontally)) { Text("Wrong deal? Cancel it", color = Ink.Block) }
    }
    when (sheet) {
        "cancel" -> Sheet("Cancel this deal?", { sheet = null }) { var t by remember { mutableStateOf("") }
            Text("${r.partyName}, ${Money.format(deal.amountPaise)}", style = MaterialTheme.typography.titleMedium); Soft("It comes out of the khata, stock and reports. The deal and your reason stay in the record. Money already received stays as an advance.")
            Chips(listOf(if (sale) "Wrong buyer" else "Wrong supplier", "Wrong quantity", "Wrong rate", "Deal called off"), t, { it }) { t = it }; Entry("Reason", t, { t = it }); Problem(vm.problem)
            Main("Cancel the deal", color = Ink.Block, enabled = t.trim().length >= 5 && !vm.busy) { vm.act { Gate.owner(a, tr("Cancel this deal?"), "${deal.slipNo}, ${r.partyName}, ${Money.format(deal.amountPaise)}"); vm.repo.cancelDeal(id, t); sheet = null } }; Second("Keep it") { sheet = null } }
        "reply", "complaint" -> Sheet(if (sheet == "reply") "What did they reply?" else "What went wrong?", { sheet = null }) { var t by remember { mutableStateOf("") }; val step = if (sheet == "reply") DealStep.REPLY else DealStep.COMPLAINT
            Entry(if (step == DealStep.REPLY) "Their words" else "Complaint", t, { t = it }, lines = 2, hint = if (step == DealStep.REPLY) "Copy it from WhatsApp. Gaddi records that you added it." else null); Problem(vm.problem); Main("Save", enabled = t.isNotBlank() && !vm.busy) { vm.act { vm.ops.step(id, step, t); sheet = null } } }
        "return" -> Sheet("Goods returned", { sheet = null }) { var q by remember { mutableStateOf("") }; var t by remember { mutableStateOf("") }; val action = remember { newId() }; val n = Quantity.parse(q); val back1 = n?.let { Trade.lineTotal(it, deal.unit, deal.ratePaise, deal.rateUnit, deal.bagGrams).amountPaise }
            Entry("How many ${deal.unit.label}", q, { q = it }, number = true, error = q.isNotEmpty() && n == null); Entry("Reason", t, { t = it }); Fact(if (sale) "Comes off what they owe" else "Comes off what you owe", Money.format(back1 ?: 0), true); Problem(vm.problem)
            Main("Record return", enabled = (n ?: 0) > 0 && !vm.busy) { vm.act { vm.ops.returnGoods(action, id, n!!, t); sheet = null } } }
    }
}
