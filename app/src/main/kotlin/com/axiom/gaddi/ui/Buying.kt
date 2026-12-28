package com.axiom.gaddi.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Each past delivery, newest first. The letter carries the meaning; the colour only helps. */
@Composable fun Grades(list: List<Quality>) = Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "Quality, newest first: " + list.joinToString(", ") { it.name.lowercase() } }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    list.forEach { q -> val c = when (q) { Quality.GOOD -> Ink.Pay; Quality.AVERAGE -> Ink.Hold; Quality.POOR -> Ink.Block }; Box(Modifier.size(26.dp).background(c, RoundedCornerShape(7.dp)), Alignment.Center) { Text(q.name.take(1), color = Color.White, style = MaterialTheme.typography.labelSmall) } } }
@Composable private fun ScoreBar(score: Int, best: Boolean) { val w by animateFloatAsState(score / 100f, spring(.8f, 160f), label = "score"); Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.weight(1f).height(8.dp).background(if (best) Color.White.copy(alpha = .18f) else Ink.Wash, RoundedCornerShape(4.dp))) { Box(Modifier.fillMaxWidth(w).fillMaxHeight().background(if (best) Ink.Thread else Ink.Navy, RoundedCornerShape(4.dp))) }; Text("$score of 100", color = if (best) Color.White else Ink.Text, style = MaterialTheme.typography.labelMedium) } }

data class Board(val quotes: List<Quote>, val ranked: List<RankedQuote>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel class BuyVm @Inject constructor(val repo: Repo) : BaseVm() {
    private val picked = MutableStateFlow<String?>(null)
    val items = combine(repo.dao.items(), repo.dao.quotedItems(today().toEpochDay())) { all, ids -> all.filter { it.id in ids } }
    val item = combine(picked, items) { p, all -> all.firstOrNull { it.id == p } ?: all.firstOrNull() }
    val board = item.flatMapLatest { i -> if (i == null) flowOf(Board(emptyList(), emptyList())) else repo.dao.quotes(i.id, today().toEpochDay()).map { q -> Board(q, repo.rank(q)) } }
    fun pick(id: String) { picked.value = id }
}

@Composable fun Buy(open: (String) -> Unit, back: () -> Unit) {
    val vm: BuyVm = hiltViewModel(); val items by vm.items.collectAsStateWithLifecycle(null); val item by vm.item.collectAsStateWithLifecycle(null); val board by vm.board.collectAsStateWithLifecycle(null); var show by remember { mutableStateOf<RankedQuote?>(null) }
    val list = items ?: return Loading(); val b = board ?: return Loading(); val broker = LocalBroker.current
    Page(if (broker) "Sellers' rates today" else "Compare suppliers", back, actions = { IconButton({ open("prices") }) { Ico(R.drawable.ic_add, "Add a price list") } }) {
        val i = item
        if (list.isEmpty() || i == null) return@Page Empty(R.drawable.ic_storefront, "No rates today", "Add today's price lists and compare suppliers on price, quality and regularity.", "Add a price list") { open("prices") }
        Chips(list, list.firstOrNull { it.id == i.id }, { it.name }) { vm.pick(it.id) }
        b.ranked.forEachIndexed { n, r ->
            val q = b.quotes.first { it.supplierId == r.quote.supplierId }; val best = n == 0; val ink = if (best) Color.White else Ink.Text; val soft = if (best) Color(0xFFD5DBE8) else Ink.Soft
            Column(Modifier.fillMaxWidth().tap("See details") { show = r }.clip(RoundedCornerShape(18.dp)).background(if (best) Ink.Navy else Ink.Card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (best) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Ico(R.drawable.ic_verified, null, Ink.Thread, 20); Text("Best overall today", color = Ink.Thread, style = MaterialTheme.typography.titleSmall) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text(r.quote.name, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.titleLarge); Text("${Money.format(q.ratePaise)}/${q.unit.label}", color = ink, style = if (best) AmountStyle else MaterialTheme.typography.titleLarge) }
                ScoreBar(r.score, best)
                if (r.quote.quality.isNotEmpty()) Grades(r.quote.quality.take(6))
                r.reasons.forEach { Soft(if (broker) it.replace("Not bought from in 90 days", "No deals in 90 days").replace(Regex("Bought (\\d+) times"), "$1 deals") else it, color = soft) }
                r.qualityWarning?.let { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_warning, null, if (best) Ink.Thread else Ink.Warn, 20); Text("Last 2 deliveries were poor", color = if (best) Ink.Thread else Ink.Warn, style = MaterialTheme.typography.titleSmall) } }
            }
        }
        val left = b.quotes.filter { q -> b.ranked.none { it.quote.supplierId == q.supplierId } }
        if (left.isNotEmpty()) Problem("${left.size} rate(s) are per bag and cannot be compared until ${i.name}'s bag weight is set in More, Goods.")
        Soft("Scored by fixed rules: price 40, quality 40, regularity 20. You choose.")
    }
    show?.let { r -> val q = b.quotes.first { it.supplierId == r.quote.supplierId }; Sheet(r.quote.name, { show = null }) {
        Fact("Today's rate", "${Money.format(q.ratePaise)}/${q.unit.label}", true); r.quote.perQuintalPaise?.let { Fact("Per quintal", Money.format(it)) }; Fact("Score", "${r.score} of 100")
        if (r.quote.quality.isEmpty()) Fact("Quality", "Not rated yet") else { Soft("Quality, newest first"); Grades(r.quote.quality.take(6)) }; Fact(if (broker) "Deals in 90 days" else "Bought in 90 days", "${r.quote.purchasesLast90Days}" + if (broker) "" else " times"); Fact("Came from", q.source)
        r.qualityWarning?.let { Text(it, color = Ink.Warn) }
        Main(if (broker) "Make a sauda with ${r.quote.name}" else "Buy from ${r.quote.name}") { show = null; open("order?kind=${if (broker) "SAUDA&seller" else "PURCHASE&party"}=${q.supplierId}&item=${q.itemId}&rate=${Money.format(q.ratePaise).removePrefix("₹").replace(",", "")}&unit=${q.unit.name}") }
        Second("See full history") { show = null; open("party/${q.supplierId}") }
    } }
}

data class RateRow(val raw: String, val item: String?, val rate: String, val unit: MandiUnit?, val use: Boolean = true) { val ok get() = item != null && (Money.parse(rate) ?: 0) > 0 && unit != null }

@HiltViewModel class PricesVm @Inject constructor(val repo: Repo, saved: SavedStateHandle) : BaseVm() {
    private val inbox = saved.get<String>("inbox"); val parties = repo.dao.parties(); val items = repo.dao.items()
    var text by mutableStateOf(""); var supplier by mutableStateOf<String?>(null); var rows by mutableStateOf<List<RateRow>?>(null)
    init { viewModelScope.launch { inbox?.let { repo.dao.inboxNow(it) }?.let { text = it.text; read() } } }
    fun read() { viewModelScope.launch { supplier = supplier ?: MandiReader.match(text, repo.knownSuppliers()).value
        rows = MandiReader.readPriceList(text, repo.knownItems()).map { RateRow(it.source, it.item.value, Money.format(it.ratePaise).removePrefix("₹").replace(",", ""), it.unit.value, it.item.value != null) } } }
    fun change(i: Int, r: RateRow) { rows = rows!!.toMutableList().also { it[i] = r } }
    fun save(done: () -> Unit) = act { repo.saveQuotes(supplier!!, rows!!.filter { it.use }.distinctBy { it.item }.map { Triple(it.item!!, Money.parse(it.rate)!!, it.unit!!) }, if (inbox == null) "Typed" else "Message", inbox); done() }
}

@Composable fun Prices(back: () -> Unit) {
    val vm: PricesVm = hiltViewModel(); val parties by vm.parties.collectAsStateWithLifecycle(emptyList()); val items by vm.items.collectAsStateWithLifecycle(emptyList()); var addS by remember { mutableStateOf<String?>(null) }; var addI by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val used = vm.rows.orEmpty().filter { it.use }
    Page("Add price list", back, bottom = { Problem(vm.problem); Main("Save ${used.size} rates for today", enabled = vm.supplier != null && used.isNotEmpty() && used.all { it.ok } && !vm.busy) { vm.save(back) } }) {
        Entry("Paste the price list", vm.text, { vm.text = it }, lines = 4, hint = "One item per line, like: Moong Mogar 91.50/kg"); Second("Read the rates", enabled = vm.text.isNotBlank()) { vm.read() }
        Pick("Supplier", parties.firstOrNull { it.party.id == vm.supplier }?.party?.name, parties.filter { it.party.type == PartyType.SUPPLIER }.map { Choice(it.party.id, it.party.name) }, { vm.supplier = it }, onAdd = { addS = it })
        vm.rows?.let { rows -> if (rows.isEmpty()) Problem("No rates were found. Put one item and its rate on each line.") else { Heading("Check each rate"); rows.forEachIndexed { i, r -> Panel(edge = if (r.use && !r.ok) Ink.Warn else null) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("“${r.raw}”", Modifier.weight(1f), color = Ink.Soft, style = MaterialTheme.typography.bodySmall); Switch(r.use, { vm.change(i, r.copy(use = it)) }) }
            if (r.use) { Pick("Goods", items.firstOrNull { it.id == r.item }?.name, items.map { Choice(it.id, it.name) }, { vm.change(i, r.copy(item = it)) }, onAdd = { addI = i to it }); Entry("Rate (₹)", r.rate, { vm.change(i, r.copy(rate = it)) }, number = true); if (r.unit == null) Text("Rate is per what?", color = Ink.Warn, style = MaterialTheme.typography.bodySmall); Chips(MandiUnit.entries, r.unit, { it.label }) { vm.change(i, r.copy(unit = it)) } }
        } } } }
    }
    addS?.let { PartySheet(null, it, PartyType.SUPPLIER, { addS = null }) { id -> vm.supplier = id; addS = null } }
    addI?.let { (i, n) -> ItemSheet(null, n, { addI = null }) { id -> vm.change(i, vm.rows!![i].copy(item = id)); addI = null } }
}
