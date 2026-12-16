package com.axiom.gaddi.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One field on the form: its value, and what the reader heard, until the owner confirms or changes it. */
data class Slot(val value: String = "", val heard: String = "", val source: String = "", val sure: Sure = Sure.MISSING, val checked: Boolean = false) {
    val needsCheck get() = heard.isNotEmpty() && sure == Sure.CHECK && !checked && value == heard
    fun edit(v: String) = copy(value = v, checked = true)
    fun record(name: String) = if (heard.isEmpty()) null else ReadField("", name, heard, source, sure.name, value, value != heard)
}
fun <T> Read<T>.slot(show: (T) -> String) = value?.let { show(it).let { s -> Slot(s, s, source, sure) } } ?: Slot()

data class OrderState(
    val text: String = "", val read: Boolean = false, val party: Slot = Slot(), val item: Slot = Slot(), val qty: Slot = Slot(), val unit: Slot = Slot(MandiUnit.BORI.name),
    val rate: Slot = Slot(), val rateUnit: Slot = Slot(), val bag: String = "", val unknownName: String? = null,
) {
    val slots get() = listOf(party, item, qty, unit, rate, rateUnit)
    val u get() = MandiUnit.entries.firstOrNull { it.name == unit.value }; val ru get() = MandiUnit.entries.firstOrNull { it.name == rateUnit.value }
    val bagGrams get() = Quantity.parse(bag)
    val total: LineTotal? get() { val q = Quantity.parse(qty.value); val r = Money.parse(rate.value); val a = u; val b = ru; return if (q == null || r == null || a == null || b == null) null else Trade.lineTotal(q, a, r, b, bagGrams) }
}

@HiltViewModel class OrderVm @Inject constructor(val repo: Repo, saved: SavedStateHandle) : BaseVm() {
    val kind = saved.get<String>("kind")?.let(DealKind::valueOf) ?: DealKind.SALE
    private val inboxId = saved.get<String>("inbox"); private val actionId = newId()
    val parties = repo.dao.parties().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList()); val items = repo.dao.items().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var s by mutableStateOf(OrderState()); private set
    var last by mutableStateOf<DealRow?>(null); private set
    var risk by mutableStateOf<List<Finding>>(emptyList()); private set
    /** Non-null while the owner is being asked about a credit warning. */
    var asking by mutableStateOf<List<Finding>?>(null)
    var poor by mutableStateOf<String?>(null)
    private var poorAccepted = false

    init {
        viewModelScope.launch {
            saved.get<String>("party")?.let { set(s.copy(party = Slot(it))) }; saved.get<String>("item")?.let { pickItem(it) }
            saved.get<String>("rate")?.let { r -> set(s.copy(rate = Slot(r), rateUnit = Slot(saved.get<String>("unit").orEmpty()))) }
            inboxId?.let { id -> repo.dao.inboxNow(id)?.let { read(it.text) } }
        }
    }
    fun set(n: OrderState) { s = n; viewModelScope.launch { refresh() } }
    private suspend fun refresh() {
        val now = s
        last = if (now.party.value.isNotEmpty() && now.item.value.isNotEmpty()) repo.dao.lastDeal(now.party.value, now.item.value, kind) else null
        risk = if (kind == DealKind.SALE && now.party.value.isNotEmpty()) repo.credit(now.party.value, now.total?.amountPaise ?: 0) else emptyList()
    }
    fun type(t: String) { s = s.copy(text = t) }
    fun read(t: String) {
        viewModelScope.launch {
            val d = MandiReader.readDeal(t, repo.knownParties(), repo.knownItems())
            val bag = d.item.value?.let { repo.dao.itemNow(it)?.bagGrams }?.let(Quantity::format).orEmpty()
            set(OrderState(t, true, d.party.slot { it }, d.item.slot { it }, d.qtyMilli.slot(Quantity::format), d.unit.slot { it.name }, d.ratePaise.slot { Money.format(it).removePrefix("₹").replace(",", "") }, d.rateUnit.slot { it.name }, bag, d.unknownName))
        }
    }
    fun pickItem(id: String) { viewModelScope.launch { set(s.copy(item = s.item.edit(id), bag = repo.dao.itemNow(id)?.bagGrams?.let(Quantity::format) ?: s.bag)) } }
    fun useLast(d: Deal) = set(s.copy(rate = s.rate.edit(Money.format(d.ratePaise).removePrefix("₹").replace(",", "")), rateUnit = s.rateUnit.edit(d.rateUnit.name)))
    val ready get() = s.total?.amountPaise?.let { it > 0 } == true && s.party.value.isNotEmpty() && s.item.value.isNotEmpty() && s.slots.none { it.needsCheck }

    fun save(accepted: List<Finding>, done: (String) -> Unit) = act {
        if (kind == DealKind.PURCHASE && !poorAccepted) {
            val runs = repo.dao.qualityNow(s.party.value).map { it.rating }
            if (runs.size >= 2 && runs.take(2).all { it == Quality.POOR }) { poor = "The last 2 deliveries from ${parties.value.firstOrNull { it.party.id == s.party.value }?.party?.name} were poor. Buy anyway?"; return@act }
        }
        val fields = listOfNotNull(s.party.record("Party"), s.item.record("Goods"), s.qty.record("Quantity"), s.unit.record("Unit"), s.rate.record("Rate"), s.rateUnit.record("Rate unit"))
        val r = repo.saveDeal(DealForm(actionId, kind, s.party.value, s.item.value, Quantity.parse(s.qty.value)!!, s.u!!, Money.parse(s.rate.value)!!, s.ru!!, if (s.u!!.isBag || s.ru!!.isBag) s.bagGrams else null, inboxId, accepted.map { it.reason }, fields))
        when (r) { is SaveDeal.Saved -> { asking = null; done(r.id) }; is SaveDeal.NeedsOwner -> asking = r.warnings }
    }
    fun acceptPoor(done: (String) -> Unit) { poorAccepted = true; poor = null; save(emptyList(), done) }
}

@Composable private fun CheckNote(slot: Slot, confirm: () -> Unit) {
    if (slot.source.isEmpty() || !slot.heard.equals(slot.value)) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Heard: “${slot.source}”", Modifier.weight(1f), color = if (slot.needsCheck) Ink.Warn else Ink.Soft, style = MaterialTheme.typography.labelSmall)
        if (slot.needsCheck) TextButton(confirm) { Text("Looks right") }
    }
}

@Composable private fun SpeakPad(vm: OrderVm) {
    val c = LocalContext.current; val voice = remember { Voice(c) }; DisposableEffect(Unit) { onDispose { voice.close() } }
    var lang by remember { mutableStateOf(Lang.HI) }
    val listen = { voice.start(lang) { t -> vm.read(t) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) listen() else voice.problem = "Allow the microphone to speak an order, or type it." }
    val still = remember { android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val pulse by rememberInfiniteTransition(label = "mic").animateFloat(1f, 1.12f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                if (voice.listening) Box(Modifier.size(76.dp).scale(if (still) 1f else pulse + voice.level * .15f).background(Ink.Gold.copy(alpha = .25f), CircleShape))
                FilledIconButton({ if (voice.listening) voice.stop() else if (!voice.available || ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen() else ask.launch(Manifest.permission.RECORD_AUDIO) },
                    Modifier.size(64.dp), colors = IconButtonDefaults.filledIconButtonColors(Ink.Navy, Color.White)) { Ico(if (voice.listening) R.drawable.ic_stop else R.drawable.ic_mic, if (voice.listening) "Stop listening" else "Speak the deal", size = 30) }
            }
            Column(Modifier.weight(1f)) {
                Text(if (voice.listening) "Boliye…" else "Boli se Deal Slip", style = MaterialTheme.typography.titleLarge)
                Soft(voice.partial.ifEmpty { if (voice.listening) "Say who, what, how much and the rate" else "“Rameshbhai ko 3 bori gehu dena, ₹2,760 per bori”" })
            }
        }
        Chips(Lang.entries, lang, { it.label }) { lang = it }
        if (voice.available && !voice.onDevice) Soft("This phone's speech service may use the internet to understand you.")
        Problem(voice.problem)
        Entry("Or type or paste it", vm.s.text, vm::type, lines = 2)
        if (vm.s.text.isNotBlank()) Second("Read this") { vm.read(vm.s.text) }
    }
}

@Composable fun OrderScreen(saved: (String) -> Unit, back: () -> Unit) {
    val vm: OrderVm = hiltViewModel(); val s = vm.s; val parties by vm.parties.collectAsStateWithLifecycle(); val items by vm.items.collectAsStateWithLifecycle()
    var newParty by remember { mutableStateOf<String?>(null) }; var newItem by remember { mutableStateOf<String?>(null) }
    val sale = vm.kind == DealKind.SALE; val type = if (sale) PartyType.BUYER else PartyType.SUPPLIER; val total = s.total
    Page(if (sale) "New sale" else "New purchase", back, bottom = {
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Soft(total?.explanation ?: "Fill quantity and rate") }; total?.amountPaise?.let { Amount(it) } }
        Problem(vm.problem)
        if (s.slots.any { it.needsCheck }) Text("Check the marked words first.", color = Ink.Warn, style = MaterialTheme.typography.bodySmall)
        Main(if (sale) "Confirm deal slip" else "Confirm purchase", enabled = vm.ready && !vm.busy) { vm.save(emptyList(), saved) }
    }) {
        SpeakPad(vm)
        if (s.read && s.slots.all { it.heard.isEmpty() || it.value.isEmpty() }) Problem("I could not find a deal in those words. Fill it in below.")
        Heading(if (sale) "The deal" else "The purchase")
        Pick(type.label, parties.firstOrNull { it.party.id == s.party.value }?.party?.name, parties.filter { it.party.type == type || it.party.type == PartyType.BROKER }.map { Choice(it.party.id, it.party.name, owes(it.balancePaise)) },
            { vm.set(s.copy(party = s.party.edit(it))) }, { CheckNote(s.party) { vm.set(s.copy(party = s.party.copy(checked = true))) } }, { newParty = it })
        if (s.party.value.isEmpty()) s.unknownName?.let { n -> Second("Add “$n” as a new ${type.label.lowercase()}", icon = R.drawable.ic_add) { newParty = n } }
        Pick("Goods", items.firstOrNull { it.id == s.item.value }?.name, items.map { Choice(it.id, it.name) }, vm::pickItem, { CheckNote(s.item) { vm.set(s.copy(item = s.item.copy(checked = true))) } }, { newItem = it })
        vm.last?.let { l -> Panel(edge = Ink.Gold) {
            Text("Last time", style = MaterialTheme.typography.titleSmall, color = Ink.Navy); Text("${Quantity.format(l.deal.qtyMilli)} ${l.deal.unit.label} at ${Money.format(l.deal.ratePaise)}/${l.deal.rateUnit.label}"); Soft("${l.deal.slipNo} · ${l.deal.createdAt.toDay().format(dayFormat)}")
            if (Money.parse(s.rate.value) != l.deal.ratePaise || s.ru != l.deal.rateUnit) Second("Use this rate") { vm.useLast(l.deal) }
        } }
        Entry("Quantity", s.qty.value, { vm.set(s.copy(qty = s.qty.edit(it))) }, number = true, error = s.qty.value.isNotEmpty() && Quantity.parse(s.qty.value) == null); CheckNote(s.qty) { vm.set(s.copy(qty = s.qty.copy(checked = true))) }
        Chips(MandiUnit.entries, s.u, { it.label }) { vm.set(s.copy(unit = s.unit.edit(it.name))) }
        Entry("Rate (₹)", s.rate.value, { vm.set(s.copy(rate = s.rate.edit(it))) }, number = true, error = s.rate.value.isNotEmpty() && Money.parse(s.rate.value) == null); CheckNote(s.rate) { vm.set(s.copy(rate = s.rate.copy(checked = true))) }
        Soft(if (s.ru == null && s.rate.value.isNotEmpty()) "Rate is per what? Choose one." else "Rate per")
        Chips(MandiUnit.entries, s.ru, { it.label }) { vm.set(s.copy(rateUnit = s.rateUnit.edit(it.name))) }
        if (s.u != s.ru && (s.u?.isBag == true || s.ru?.isBag == true)) Entry("Weight of one bag (kg)", s.bag, { vm.set(s.copy(bag = it)) }, number = true, hint = "Bag weight differs by goods and market, so check it", error = s.bagGrams == null)
        if (sale && s.party.value.isNotEmpty()) { Heading("Credit"); if (vm.risk.isEmpty()) Panel { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); val p = parties.firstOrNull { it.party.id == s.party.value }; Text(if (p?.party?.creditLimitPaise == null) "No credit limit set for this buyer" else "Within the ${Money.format(p.party.creditLimitPaise)} limit") } } else Panel(edge = Ink.Warn) { StatusChip(Decision.WARN.look); vm.risk.forEach { Text(it.reason) } } }
    }
    vm.asking?.let { w -> Sheet("Over the limit. Your decision.", { vm.asking = null }) {
        StatusChip(Decision.WARN.look); w.forEach { Text(it.reason) }; Soft("If you go ahead, this warning is kept in the record."); Problem(vm.problem)
        Main("Change the order") { vm.asking = null }; Second("Go ahead anyway", color = Ink.Warn, enabled = !vm.busy) { vm.save(w, saved) }
    } }
    vm.poor?.let { Sheet("Check quality first", { vm.poor = null }) { StatusChip(Decision.WARN.look); Text(it); Main("Choose another supplier") { vm.poor = null; back() }; Second("Buy anyway", color = Ink.Warn) { vm.acceptPoor(saved) } } }
    newParty?.let { PartySheet(null, it, type, { newParty = null }) { id -> newParty = null; vm.set(vm.s.copy(party = vm.s.party.edit(id))) } }
    newItem?.let { ItemSheet(null, it, { newItem = null }) { id -> newItem = null; vm.pickItem(id) } }
}

@HiltViewModel class DealVm @Inject constructor(val repo: Repo) : BaseVm() { val business = repo.dao.business() }

@Composable fun DealScreen(id: String, back: () -> Unit) {
    val vm: DealVm = hiltViewModel(); val c = LocalContext.current; val d by remember(id) { vm.repo.dao.deal(id) }.collectAsStateWithLifecycle(null); val b by vm.business.collectAsStateWithLifecycle(null)
    val fields by remember(id) { vm.repo.dao.fields(id) }.collectAsStateWithLifecycle(emptyList()); var rated by remember { mutableStateOf<Quality?>(null) }
    LaunchedEffect(id) { rated = vm.repo.dao.ratingOf(id)?.rating }
    val r = d ?: return Loading(); val name = b?.name ?: return Loading(); val sale = r.deal.kind == DealKind.SALE
    val qr = remember(r, name) { Slip.qr(Slip.qrText(r, name), 480).asImageBitmap() }
    Page(if (sale) "Deal slip" else "Purchase", back, bottom = { Problem(vm.problem); Main("Share slip (PDF)", icon = R.drawable.ic_share) { vm.act { Slip.share(c, Slip.pdf(c, r, name, Mode.isPractice(c)), "Deal slip ${r.deal.slipNo} from $name") } } }) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium); Soft(r.deal.createdAt.toDay().format(dayFormat)) }; Text(r.deal.slipNo, color = Ink.Gold, style = MaterialTheme.typography.titleMedium) }
            HorizontalDivider(color = Ink.Line); Fact(if (sale) "Buyer" else "Supplier", r.partyName); Fact("Goods", r.itemName); Fact("Quantity", "${Quantity.format(r.deal.qtyMilli)} ${r.deal.unit.label}"); Fact("Rate", "${Money.format(r.deal.ratePaise)} per ${r.deal.rateUnit.label}")
            HorizontalDivider(color = Ink.Line); Soft("Total"); Amount(r.deal.amountPaise); Soft(Trade.lineTotal(r.deal.qtyMilli, r.deal.unit, r.deal.ratePaise, r.deal.rateUnit, r.deal.bagGrams).explanation)
            Image(qr, "QR code with the details of this slip", Modifier.size(148.dp).align(Alignment.CenterHorizontally)); Text("Scan to read this slip", Modifier.fillMaxWidth(), color = Ink.Soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Text("Saved in khata. ${if (sale) "${r.partyName} owes" else "You owe ${r.partyName}"} ${Money.format(r.deal.amountPaise)} for this.") }
        r.deal.creditNote?.let { Panel(edge = Ink.Warn) { StatusChip(Decision.WARN.look); Text(it); Soft("You chose to go ahead.") } }
        if (!sale) { Heading("How was this delivery?"); Chips(Quality.entries, rated, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { q -> vm.act { vm.repo.rate(id, q); rated = q } }; Soft("Used when comparing suppliers.") }
        if (fields.isNotEmpty()) { Heading("What was read"); Panel { fields.forEach { f -> Line(f.field, "“${f.source}”", if (f.corrected) "Corrected" else "Kept", if (f.corrected) Ink.Warn else Ink.Soft) } } }
    }
}
