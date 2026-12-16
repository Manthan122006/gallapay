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
data class Slot(val value: String = "", val heard: String = "", val source: String = "", val sure: Sure = Sure.MISSING, val checked: Boolean = false) {
    val needsCheck get() = heard.isNotEmpty() && sure == Sure.CHECK && !checked && value == heard
    fun edit(v: String) = copy(value = v, checked = true)
    fun ok() = copy(checked = true)
    /** Later words may refill a slot the reader filled, but never one the owner typed or confirmed. */
    fun hear(n: Slot) = if (checked && value.isNotEmpty() && (value != heard || n.heard.isEmpty() || n.heard == heard)) this else n
    fun record(name: String) = if (heard.isEmpty()) null else ReadField("", name, heard, source, sure.name, value, value != heard)
}
fun <T> Read<T>.slot(show: (T) -> String) = value?.let { show(it).let { s -> Slot(s, s, source, sure) } } ?: Slot()
fun plain(p: Long) = Money.format(p).removePrefix("₹").replace(",", "")
private val soon = DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)
fun dayWord(day: Long): String = when (val n = day - today().toEpochDay()) { 0L -> "Today"; 1L -> "Tomorrow"; else -> LocalDate.ofEpochDay(day).format(soon) + if (n < 0) ", ${-n} days ago" else "" }

data class OrderState(
    val text: String = "", val read: Boolean = false, val party: Slot = Slot(), val item: Slot = Slot(), val qty: Slot = Slot(), val unit: Slot = Slot(MandiUnit.BORI.name),
    val rate: Slot = Slot(), val rateUnit: Slot = Slot(), val bag: String = "", val unknownName: String? = null, val deliver: Slot = Slot(), val due: Slot = Slot(),
    /** Empty means the suggested cost from the last purchase is used. */
    val cost: String? = null, val photo: String? = null, val broker: String? = null, val same: String? = null,
) {
    val slots get() = listOf(party, item, qty, unit, rate, rateUnit, deliver, due)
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
            saved.get<String>("party")?.let { set(s.copy(party = Slot(it))) }; saved.get<String>("item")?.let { pickItem(it) }
            saved.get<String>("rate")?.let { r -> set(s.copy(rate = Slot(r), rateUnit = Slot(saved.get<String>("unit").orEmpty()))) }
            orderId?.let { repo.dao.orderNow(it) }?.let { o -> set(s.copy(party = Slot(o.partyId), item = Slot(o.itemId), qty = Slot(Quantity.format(o.qtyMilli)), unit = Slot(o.unit.name), bag = (o.bagGrams ?: repo.dao.itemNow(o.itemId)?.bagGrams)?.let(Quantity::format).orEmpty(), deliver = o.wantedDay?.let { Slot("$it") } ?: Slot())) }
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
    fun type(t: String) { s = s.copy(text = t); reading?.cancel(); reading = viewModelScope.launch { delay(180); read(t) } }
    suspend fun read(t: String) {
        if (t.isBlank()) return
        val d = MandiReader.readDeal(t, repo.knownParties(), repo.knownItems()); val o = s; val base = today().toEpochDay(); val item = o.item.hear(d.item.slot { it })
        val bag = item.value.takeIf { it.isNotEmpty() && it != o.item.value }?.let { repo.dao.itemNow(it)?.bagGrams }?.let(Quantity::format) ?: o.bag
        set(s.copy(read = true, party = o.party.hear(d.party.slot { it }), item = item, qty = o.qty.hear(d.qtyMilli.slot(Quantity::format)), unit = if (d.unit.value == null) o.unit else o.unit.hear(d.unit.slot { it.name }), rate = o.rate.hear(d.ratePaise.slot(::plain)), rateUnit = o.rateUnit.hear(d.rateUnit.slot { it.name }),
            bag = bag, unknownName = d.unknownName, deliver = o.deliver.hear(d.deliverIn.slot { "${base + it}" }), due = o.due.hear(d.payIn.slot { "${base + it}" }), same = d.sameAsLast))
    }
    fun pickItem(id: String) { viewModelScope.launch { set(s.copy(item = s.item.edit(id), bag = repo.dao.itemNow(id)?.bagGrams?.let(Quantity::format) ?: s.bag)) } }
    fun useLast(d: Deal) = set(s.copy(rate = s.rate.edit(plain(d.ratePaise)), rateUnit = s.rateUnit.edit(d.rateUnit.name)))
    fun photo(c: android.content.Context, u: android.net.Uri) = act { s = s.copy(photo = Papers.keep(c, u)) }
    val costPaise get() = s.cost?.let { if (it.isBlank()) null else Money.parse(it) } ?: if (s.cost == null) suggested else null
    val ready get() = s.total?.amountPaise?.let { it > 0 } == true && s.party.value.isNotEmpty() && s.item.value.isNotEmpty() && s.slots.none { it.needsCheck }

    fun save(accepted: List<Finding>, done: (String) -> Unit) = act {
        if (kind == DealKind.PURCHASE && !poorAccepted) {
            val runs = repo.dao.qualityNow(s.party.value).map { it.rating }
            if (runs.size >= 2 && runs.take(2).all { it == Quality.POOR }) { poor = "The last 2 deliveries from ${parties.value.firstOrNull { it.party.id == s.party.value }?.party?.name} were poor. Buy anyway?"; return@act }
        }
        val fields = listOfNotNull(s.party.record("Party"), s.item.record("Goods"), s.qty.record("Quantity"), s.unit.record("Unit"), s.rate.record("Rate"), s.rateUnit.record("Rate unit"), s.deliver.record("Delivery"), s.due.record("Payment by"))
        val r = repo.saveDeal(DealForm(actionId, kind, s.party.value, s.item.value, Quantity.parse(s.qty.value)!!, s.u!!, Money.parse(s.rate.value)!!, s.ru!!, if (s.u!!.isBag || s.ru!!.isBag) s.bagGrams else null, inboxId, accepted.map { it.reason }, fields,
            s.due.value.toLongOrNull(), s.deliver.value.toLongOrNull(), if (kind == DealKind.SALE) costPaise else null, s.photo, s.broker, orderId))
        when (r) { is SaveDeal.Saved -> { asking = null; done(r.id) }; is SaveDeal.NeedsOwner -> asking = r.warnings }
    }
    fun acceptPoor(done: (String) -> Unit) { poorAccepted = true; poor = null; save(emptyList(), done) }
    fun later(done: () -> Unit) = act { ops.order(s.party.value, s.item.value, requireNotNull(Quantity.parse(s.qty.value)) { "Enter the quantity" }, requireNotNull(s.u) { "Choose the unit" }, s.bagGrams, s.deliver.value.toLongOrNull(), inboxId); done() }
}

@Composable private fun SpeakHero(vm: OrderVm, speaker: Speaker, lang: Tongue, setLang: (Tongue) -> Unit) {
    val c = LocalContext.current; val voice = remember { Voice(c) }; DisposableEffect(Unit) { onDispose { voice.close() } }; val sale = vm.kind == DealKind.SALE
    LaunchedEffect(voice.partial) { if (voice.partial.isNotBlank()) vm.type(voice.partial) }
    val listen = { speaker.say("", lang, true); voice.start(lang) { t -> vm.type(t) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) listen() else voice.problem = "Allow the microphone to speak an order, or type it." }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        MicOrb(voice.listening, voice.level) { if (voice.listening) voice.stop() else if (!voice.available || ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen() else ask.launch(Manifest.permission.RECORD_AUDIO) }
        Text(if (voice.listening) "Boliye…" else if (vm.s.text.isBlank()) "Tap and speak" else "Tap to speak again", style = MaterialTheme.typography.titleLarge)
        if (vm.s.text.isBlank()) Soft(if (sale) "“Shah Kirana ko teen bori moong, 92 rupaye kilo”" else "“Trader B se 3 bori moong, 91 rupaye kilo”", color = Color(0xFFC9D0DF))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { Tongue.entries.forEach { t -> Box(Modifier.tap { setLang(t) }.clip(RoundedCornerShape(12.dp)).background(if (t == lang) Color.White.copy(alpha = .16f) else Color.Transparent).heightIn(min = 48.dp).padding(horizontal = 12.dp), Alignment.Center) { Text(t.label, color = if (t == lang) Ink.Thread else Color.White, style = MaterialTheme.typography.labelMedium) } } }
    }
    CompositionLocalProvider(LocalContentColor provides Ink.Text) { TextField(vm.s.text, vm::type, Modifier.fillMaxWidth(), placeholder = { Text("Or type or paste the order", color = Ink.Soft) }, maxLines = 4, shape = RoundedCornerShape(14.dp), colors = TextFieldDefaults.colors(focusedContainerColor = Ink.Card, unfocusedContainerColor = Ink.Card, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)) }
    if (voice.available && !voice.onDevice) Soft("This phone's speech service may use the internet to understand you.", color = Color(0xFFC9D0DF))
    voice.problem?.let { Row(Modifier.fillMaxWidth().background(Color.White.copy(alpha = .12f), RoundedCornerShape(12.dp)).padding(12.dp), Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_warning, null, Ink.Thread, 20); Soft(it, color = Color.White) } }
}

/** A line on the slip. It glows once when words fill it, and stays marked until the owner has looked at anything unsure. */
@Composable fun SlipRow(label: String, value: String?, slots: List<Slot>, ok: () -> Unit, empty: String = "Tap to fill", edit: () -> Unit) {
    val check = slots.any { it.needsCheck }; val glow = remember { Animatable(0f) }; val buzz = rememberBuzz(); val heard = slots.firstOrNull { it.source.isNotEmpty() && it.value == it.heard }?.source
    LaunchedEffect(value) { if (value != null && heard != null) { buzz(Buzz.TICK); glow.snapTo(1f); glow.animateTo(0f, tween(900)) } }
    Column(Modifier.fillMaxWidth().drawBehind { if (glow.value > 0f) drawRoundRect(Ink.Thread.copy(alpha = .45f * glow.value), cornerRadius = CornerRadius(10.dp.toPx())) }.tap("Change $label", onClick = edit).heightIn(min = 48.dp).padding(vertical = 2.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.widthIn(min = 88.dp).padding(end = 8.dp), color = Ink.Soft, style = MaterialTheme.typography.bodySmall)
            AnimatedContent(value, Modifier.weight(1f), transitionSpec = { (slideInVertically { it / 2 } + fadeIn()).togetherWith(fadeOut(tween(90))) }, label = label) { v ->
                if (v == null) Text(empty, Modifier.fillMaxWidth(), color = Ink.Soft, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End) else Text(v, Modifier.fillMaxWidth(), color = if (check) Ink.Warn else Ink.Text, textAlign = TextAlign.End, style = MaterialTheme.typography.titleLarge)
            }
        }
        if (check) Row(verticalAlignment = Alignment.CenterVertically) { Text("Heard “${heard ?: ""}”", Modifier.weight(1f), color = Ink.Warn, style = MaterialTheme.typography.labelSmall); TextButton(ok) { Text("Looks right") } }
    }
}

@Composable fun OrderScreen(saved: (String) -> Unit, back: () -> Unit) {
    val vm: OrderVm = hiltViewModel(); val s = vm.s; val c = LocalContext.current; val parties by vm.parties.collectAsStateWithLifecycle(); val items by vm.items.collectAsStateWithLifecycle(); val biz by vm.business.collectAsStateWithLifecycle()
    val speaker = remember { Speaker(c) }; DisposableEffect(Unit) { onDispose { speaker.close() } }; var lang by remember { mutableStateOf(Tongue.HI) }
    var newParty by remember { mutableStateOf<String?>(null) }; var newItem by remember { mutableStateOf<String?>(null) }; var edit by remember { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }
    val sale = vm.kind == DealKind.SALE; val type = if (sale) PartyType.BUYER else PartyType.SUPPLIER; val total = s.total; val amount = total?.amountPaise
    val who = parties.firstOrNull { it.party.id == s.party.value }; val what = items.firstOrNull { it.id == s.item.value }
    val over = if (sale && who != null && amount != null) who.party.creditLimitPaise?.let { (who.balancePaise.coerceAtLeast(0) + amount - it).takeIf { o -> o > 0 } } else null
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.photo(c, u) }
    Page(if (sale) "New deal slip" else "New purchase", back, color = Ink.Navy, hero = { vm.from?.takeIf { it.photo != null }?.let { ScanView(rememberPhoto(it.photo) ?: return@let, Papers.scanOf(it.photo), s.slots.map { x -> x.source }.filter { x -> x.length > 1 }.toSet()) } ?: SpeakHero(vm, speaker, lang) { lang = it } }, bottom = {
        Problem(vm.problem ?: speaker.problem)
        if (s.slots.any { it.needsCheck }) Text("Check the marked lines first.", color = Ink.Warn, style = MaterialTheme.typography.titleSmall)
        if (!vm.ready && s.slots.none { it.needsCheck }) Soft(when { who == null -> "Choose the ${type.label.lowercase()}."; what == null -> "Choose the goods."; Quantity.parse(s.qty.value) == null -> "Add the quantity."; Money.parse(s.rate.value) == null -> "Add the rate."; s.ru == null -> "Say what the rate is per."; else -> "Add the weight of one bag." })
        SlideTo(if (sale) "Slide to confirm deal slip" else "Slide to confirm purchase", enabled = vm.ready && !vm.busy) { vm.save(emptyList(), saved) }
        if (sale && who != null && what != null && Quantity.parse(s.qty.value) != null && s.total == null) TextButton({ vm.later(back) }, Modifier.align(Alignment.CenterHorizontally)) { Text("No rate yet. Save as an order") }
    }) {
        if (s.read && s.text.length > 12 && s.slots.all { it.heard.isEmpty() }) Problem("I could not find a deal in those words. Tap a line below to fill it in.")
        Parchi {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(biz?.name.orEmpty(), Modifier.weight(1f), color = Ink.Navy, style = MaterialTheme.typography.titleMedium); Soft("Draft") }
            Perforation()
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
        if (sale && who != null) { Heading("Their credit"); Panel(edge = if (over != null) Ink.Warn else null) { who.party.creditLimitPaise?.let { Exposure(who.balancePaise, amount ?: 0, it) } ?: Text("No credit limit set. ${owes(who.balancePaise)}.") } }
        if (sale && amount != null) { val m = vm.costPaise?.let { MarginRule.of(amount, it) }; val low = MarginRule.check(amount, vm.costPaise, biz?.minMarginBp)
            Heading("Your margin"); Panel(edge = if (low != null) Ink.Warn else null) {
                if (m != null) Row(verticalAlignment = Alignment.Bottom) { Column(Modifier.weight(1f)) { Soft(if (m.profitPaise < 0) "Loss" else "Profit"); Rolling(kotlin.math.abs(m.profitPaise), AmountStyle, if (m.profitPaise < 0) Ink.Block else Ink.Pay) }; Text(MarginRule.percent(m.bp), style = MaterialTheme.typography.titleLarge) }
                low?.let { Text(it.reason, color = Ink.Warn, style = MaterialTheme.typography.titleSmall) }
                Entry("What these goods cost you (₹)", s.cost ?: vm.suggested?.let(::plain).orEmpty(), { vm.set(s.copy(cost = it)) }, number = true, hint = if (s.cost == null && vm.suggested != null) "From your last purchase. Change it if this lot cost something else." else "Leave empty if you do not know. Only you see this.")
            } }
        if (!more) TextButton({ more = true }) { Text("Add delivery day, payment day, photo or broker") } else {
            Heading("More details")
            Soft("Delivery"); Days(listOf(null to "Not set", 0 to "Today", 1 to "Tomorrow", 2 to "In 2 days"), s.deliver.value) { vm.set(s.copy(deliver = s.deliver.edit(it))) }
            Soft(if (sale) "Payment due" else "You pay by"); Days(listOf(null to "Not set", 0 to "Today", 7 to "7 days", 15 to "15 days", 30 to "30 days"), s.due.value) { vm.set(s.copy(due = s.due.edit(it))) }
            Second(if (s.photo == null) "Add a photo of the sample" else "Change the sample photo", icon = R.drawable.ic_photo_camera) { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            s.photo?.let { p -> rememberPhoto(p)?.let { Image(it, "Sample photo", Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop) } }
            val brokers = parties.filter { it.party.type == PartyType.BROKER && it.party.id != s.party.value }; if (brokers.isNotEmpty()) Pick("Through broker", brokers.firstOrNull { it.party.id == s.broker }?.party?.name ?: "No broker", listOf(Choice("", "No broker")) + brokers.map { Choice(it.party.id, it.party.name) }, { vm.set(s.copy(broker = it.ifEmpty { null })) })
        }
    }
    when (edit) {
        "party" -> Chooser(type.label, parties.filter { it.party.type == type || it.party.type == PartyType.BROKER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) }, { edit = null }, { vm.set(s.copy(party = s.party.edit(it))) }, { newParty = it })
        "item" -> Chooser("Goods", items.map { Choice(it.id, it.name) }, { edit = null }, vm::pickItem, { newItem = it })
        "qty" -> Sheet("Quantity", { edit = null }) { Entry("How much", s.qty.value, { vm.set(s.copy(qty = s.qty.edit(it))) }, number = true, error = s.qty.value.isNotEmpty() && Quantity.parse(s.qty.value) == null); Chips(MandiUnit.entries, s.u, { it.label }) { vm.set(s.copy(unit = s.unit.edit(it.name))) }; Main("Done") { edit = null } }
        "rate" -> Sheet("Rate", { edit = null }) { Entry("Rate (₹)", s.rate.value, { vm.set(s.copy(rate = s.rate.edit(it))) }, number = true, error = s.rate.value.isNotEmpty() && Money.parse(s.rate.value) == null); Soft("Per"); Chips(MandiUnit.entries, s.ru, { it.label }) { vm.set(s.copy(rateUnit = s.rateUnit.edit(it.name))) }; Main("Done") { edit = null } }
    }
    vm.asking?.let { w -> Sheet("Your decision", { vm.asking = null }) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { Stamp(Decision.WARN.look) }
        w.forEach { Text(it.reason, style = MaterialTheme.typography.titleMedium) }; who?.party?.creditLimitPaise?.let { if (sale) Exposure(who.balancePaise, amount ?: 0, it) }
        Soft("If you go ahead, this warning is kept in the record."); Problem(vm.problem)
        Main("Change the order") { vm.asking = null }; Second("Go ahead anyway", color = Ink.Warn, enabled = !vm.busy) { vm.save(w, saved) }
    } }
    vm.poor?.let { Sheet("Check quality first", { vm.poor = null }) { Box(Modifier.fillMaxWidth(), Alignment.Center) { Stamp(Decision.WARN.look) }; Text(it, style = MaterialTheme.typography.titleMedium); Main("Choose another supplier") { vm.poor = null; back() }; Second("Buy anyway", color = Ink.Warn) { vm.acceptPoor(saved) } } }
    newParty?.let { PartySheet(null, it, type, { newParty = null }) { id -> newParty = null; vm.set(vm.s.copy(party = vm.s.party.edit(id))) } }
    newItem?.let { ItemSheet(null, it, { newItem = null }) { id -> newItem = null; vm.pickItem(id) } }
}
@Composable private fun Days(options: List<Pair<Int?, String>>, value: String, pick: (String) -> Unit) { val base = today().toEpochDay(); val now = value.toLongOrNull()?.let { (it - base).toInt() }
    val all = if (now == null || options.any { it.first == now }) options else options + (now to dayWord(base + now))
    Chips(all, all.first { it.first == now }, { it.second }) { pick(it.first?.let { n -> "${base + n}" }.orEmpty()) } }

@HiltViewModel class DealVm @Inject constructor(val repo: Repo, val ops: Ops) : BaseVm() { val business = repo.dao.business() }

@Composable fun DealScreen(id: String, fresh: Boolean, back: () -> Unit) {
    val vm: DealVm = hiltViewModel(); val c = LocalContext.current; val dao = vm.repo.dao; val d by remember(id) { dao.deal(id) }.collectAsStateWithLifecycle(null); val b by vm.business.collectAsStateWithLifecycle(null)
    val fields by remember(id) { dao.fields(id) }.collectAsStateWithLifecycle(emptyList()); val events by remember(id) { dao.eventsOf(id) }.collectAsStateWithLifecycle(emptyList()); val returns by remember(id) { dao.returnsOf(id) }.collectAsStateWithLifecycle(emptyList()); val inv by remember(id) { dao.invoice(id) }.collectAsStateWithLifecycle(null)
    var rated by remember { mutableStateOf<Quality?>(null) }; var sheet by remember { mutableStateOf<String?>(null) }; var first by remember { mutableStateOf(fresh) }; var bag by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { rated = dao.ratingOf(id)?.rating }
    val r = d ?: return Loading(); val biz = b ?: return Loading(); val deal = r.deal; val sale = deal.kind == DealKind.SALE; val done = events.map { it.step }.toSet()
    val qr = remember(r, biz.name) { Slip.qr(Slip.qrText(r, biz.name), 480).asImageBitmap() }
    val reply = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.act { vm.ops.step(id, DealStep.REPLY, "", Papers.keep(c, u)) } }
    Page(if (sale) "Deal slip" else "Purchase", back, color = Ink.Navy, hero = {
        Printed(first) { Parchi {
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(biz.name, color = Ink.Navy, style = MaterialTheme.typography.titleMedium); Soft(deal.createdAt.toDay().format(dayFormat)) }; Text(deal.slipNo, color = Ink.Navy, style = MaterialTheme.typography.titleLarge) }
            Perforation(); Fact(if (sale) "Buyer" else "Supplier", r.partyName, true); Fact("Goods", r.itemName, true); Fact("Quantity", "${Quantity.format(deal.qtyMilli)} ${deal.unit.label}", true); Fact("Rate", "${Money.format(deal.ratePaise)} per ${deal.rateUnit.label}", true)
            deal.deliverDay?.let { Fact("Delivery by", LocalDate.ofEpochDay(it).format(dayFormat), true) }; deal.dueDay?.let { Fact("Payment by", LocalDate.ofEpochDay(it).format(dayFormat), true) }
            Perforation()
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Soft("Total"); Text(Money.format(deal.amountPaise), color = Ink.Navy, style = AmountStyle); Soft(Trade.lineTotal(deal.qtyMilli, deal.unit, deal.ratePaise, deal.rateUnit, deal.bagGrams).explanation) }; Image(qr, "QR code with the details of this slip", Modifier.size(92.dp)) }
        } }
    }, bottom = {
        Problem(vm.problem)
        Main(if (sale) "Send slip to ${r.partyName}" else "Share slip", icon = R.drawable.ic_share) { first = false; vm.act { Slip.share(c, Slip.pdf(c, r, biz.name, Mode.isPractice(c)), "Deal slip ${deal.slipNo} from ${biz.name}. Please reply OK to confirm.") } }
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Text("Saved in khata. ${if (sale) "${r.partyName} owes" else "You owe ${r.partyName}"} ${Money.format(deal.amountPaise - returns.sumOf { it.amountPaise })} for this.") }
        deal.creditNote?.let { Panel(edge = Ink.Warn) { StatusChip(Decision.WARN.look); Text(it); Soft("You chose to go ahead.") } }
        if (sale) deal.costPaise?.let { MarginRule.of(deal.amountPaise, it) }?.let { m -> Panel { Fact("Your margin, not shown on the slip", "${Money.format(m.profitPaise)}, ${MarginRule.percent(m.bp)}", true, if (m.profitPaise < 0) Ink.Block else Ink.Pay) } }
        deal.photo?.let { p -> rememberPhoto(p)?.let { Image(it, "Sample photo", Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop) } }

        Heading("Delivery"); fun at(s: DealStep) = events.firstOrNull { it.step == s }?.let { stamp(it.at) }
        Panel {
            Timeline(listOf(Step("Deal made", stamp(deal.createdAt), true)) + listOf(DealStep.PACKED, DealStep.ON_WAY, DealStep.DELIVERED).map { s -> Step(if (s == DealStep.DELIVERED && !sale) "Received" else s.label, at(s), s in done || (s != DealStep.DELIVERED && DealStep.DELIVERED in done) || (s == DealStep.PACKED && DealStep.ON_WAY in done)) })
            val next = listOf(DealStep.PACKED, DealStep.ON_WAY, DealStep.DELIVERED).filter { it.ordinal > (done.filter { x -> x <= DealStep.DELIVERED }.maxOfOrNull { x -> x.ordinal } ?: -1) }
            if (next.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (if (sale) next.take(2) else next.takeLast(1)).forEach { s -> Second(if (s == DealStep.DELIVERED && !sale) "Goods received" else "Mark ${s.label.lowercase()}", Modifier.weight(1f), !vm.busy, icon = R.drawable.ic_local_shipping.takeIf { s == DealStep.ON_WAY }) { vm.act { vm.ops.step(id, s) } } } }
        }
        if (!sale) { Heading("How was the quality?"); Chips(Quality.entries, rated, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { q -> vm.act { vm.repo.rate(id, q); rated = q } }; Soft("Used when comparing suppliers.") }
        if (sale) { Heading("Buyer's confirmation"); val replies = events.filter { it.step == DealStep.REPLY }
            if (replies.isEmpty()) Soft("Send the slip and ask for an OK. Then attach their reply here as proof.") else replies.forEach { e -> Panel { Text(if (e.note.isEmpty()) "Reply attached" else "“${e.note}”", style = MaterialTheme.typography.titleMedium); Soft("You added this ${stamp(e.at)}"); e.photo?.let { p -> rememberPhoto(p)?.let { Image(it, "Buyer's reply", Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) } } } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("Attach screenshot", Modifier.weight(1f), icon = R.drawable.ic_image) { reply.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }; Second("Write their reply", Modifier.weight(1f), icon = R.drawable.ic_edit_note) { sheet = "reply" } } }
        Heading("Returns and complaints"); if (returns.isNotEmpty() || events.any { it.step == DealStep.COMPLAINT }) { Panel(edge = Ink.Warn) { returns.forEach { Fact("${Quantity.format(it.qtyMilli)} ${deal.unit.label} returned${if (it.note.isEmpty()) "" else ", ${it.note}"}", "−${Money.format(it.amountPaise)}") }; events.filter { it.step == DealStep.COMPLAINT }.forEach { Fact(it.note, stamp(it.at)) } } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("Goods returned", Modifier.weight(1f), icon = R.drawable.ic_undo) { sheet = "return" }; Second("Add complaint", Modifier.weight(1f), icon = R.drawable.ic_warning) { sheet = "complaint" } }
        if (sale) { Heading("Invoice"); val item by produceState<Item?>(null, deal.itemId) { value = dao.itemNow(deal.itemId) }
            inv?.let { v -> Panel { Fact("Goods", Money.format(v.taxablePaise)); if (v.cgstPaise + v.sgstPaise > 0) { Fact("CGST", Money.format(v.cgstPaise)); Fact("SGST", Money.format(v.sgstPaise)) }; if (v.igstPaise > 0) Fact("IGST", Money.format(v.igstPaise)); Fact("Total", Money.format(v.taxablePaise + v.cgstPaise + v.sgstPaise + v.igstPaise), true) } }
            if (inv == null) Soft(item?.let { if (it.gstBp == 0) "No GST rate is set for ${it.name}, so this will be a bill with no tax. If tax applies, set the rate in More, Goods list." else "${MarginRule.percent(it.gstBp.toLong())} GST will be added to the khata." }.orEmpty())
            Second(if (inv == null) "Make invoice" else "Share ${inv!!.no}", icon = R.drawable.ic_description, enabled = !vm.busy) { vm.act { val v = vm.ops.invoice(id); val p = dao.partyNow(deal.partyId)!!; val i = dao.itemNow(deal.itemId)!!
                Slip.share(c, Slip.paper(c, v.no, if (v.gstBp == 0) "Bill of supply" else "Tax invoice", "${v.no}   ${v.at.toDay().format(dayFormat)}", listOfNotNull(Triple("From", biz.name + (biz.gstin?.let { " (GSTIN $it)" } ?: ""), ""), Triple("To", p.name + (p.gstin?.let { " (GSTIN $it)" } ?: ""), ""), Triple("Goods", "${i.name}${i.hsn?.let { " (HSN $it)" } ?: ""}, ${Quantity.format(deal.qtyMilli)} ${deal.unit.label} at ${Money.format(deal.ratePaise)}/${deal.rateUnit.label}", Money.format(deal.amountPaise)),
                    (deal.amountPaise - v.taxablePaise).takeIf { it > 0 }?.let { Triple("Returns", "Goods returned", "-" + Money.format(it)) }, v.cgstPaise.takeIf { v.cgstPaise + v.sgstPaise > 0 }?.let { Triple("CGST", "Central tax", Money.format(it)) }, v.sgstPaise.takeIf { v.cgstPaise + v.sgstPaise > 0 }?.let { Triple("SGST", "State tax", Money.format(it)) }, v.igstPaise.takeIf { it > 0 }?.let { Triple("IGST", "Integrated tax", Money.format(it)) },
                    Triple("Total", "Amount to pay", Money.format(v.taxablePaise + v.cgstPaise + v.sgstPaise + v.igstPaise))), "Against deal slip ${deal.slipNo}.", Mode.isPractice(c)), "Invoice ${v.no} from ${biz.name}") } } }
        if (fields.isNotEmpty()) { Heading("What was read"); Ledger(fields) { f -> Line(f.field, "“${f.source}”", if (f.corrected) "Corrected" else "Kept", if (f.corrected) Ink.Warn else Ink.Soft) } }
    }
    when (sheet) {
        "reply", "complaint" -> Sheet(if (sheet == "reply") "What did they reply?" else "What went wrong?", { sheet = null }) { var t by remember { mutableStateOf("") }; val step = if (sheet == "reply") DealStep.REPLY else DealStep.COMPLAINT
            Entry(if (step == DealStep.REPLY) "Their words" else "Complaint", t, { t = it }, lines = 2, hint = if (step == DealStep.REPLY) "Copy it from WhatsApp. Gaddi records that you added it." else null); Problem(vm.problem); Main("Save", enabled = t.isNotBlank() && !vm.busy) { vm.act { vm.ops.step(id, step, t); sheet = null } } }
        "return" -> Sheet("Goods returned", { sheet = null }) { var q by remember { mutableStateOf("") }; var t by remember { mutableStateOf("") }; val action = remember { newId() }; val n = Quantity.parse(q); val back1 = n?.let { Trade.lineTotal(it, deal.unit, deal.ratePaise, deal.rateUnit, deal.bagGrams).amountPaise }
            Entry("How many ${deal.unit.label}", q, { q = it }, number = true, error = q.isNotEmpty() && n == null); Entry("Reason", t, { t = it }); Fact(if (sale) "Comes off what they owe" else "Comes off what you owe", Money.format(back1 ?: 0), true); Problem(vm.problem)
            Main("Record return", enabled = (n ?: 0) > 0 && !vm.busy) { vm.act { vm.ops.returnGoods(action, id, n!!, t); sheet = null } } }
    }
}
