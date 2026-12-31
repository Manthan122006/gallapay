package com.axiom.gaddi.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.BuildConfig
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.WhatsApp
import com.axiom.gaddi.device.Gate
import com.axiom.gaddi.device.Slip
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

private val when_ get() = dates("d MMM, h:mm a")
fun stamp(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(when_)

@HiltViewModel class MoreVm @Inject constructor(val repo: Repo, val ops: Ops) : BaseVm() { val log = repo.dao.audit(); val items = repo.dao.items(); val business = repo.dao.business() }

@Composable fun More(open: (String) -> Unit) = Page("More") {
    @Composable fun group(title: String, rows: List<List<Any>>) { Heading(title); Ledger(rows) { (t, s, i, r) -> Line(t as String, s as String, icon = i as Int, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open(r as String) }) } }
    if (LocalBroker.current) {
        group("Saude", listOf(listOf("Match buyers and sellers", "Who wants goods, and who has them today", R.drawable.ic_handshake, "match"), listOf("Sellers' rates today", "Rates, quality and regularity", R.drawable.ic_storefront, "buy"), listOf("Payments to follow", "Has the buyer paid the seller?", R.drawable.ic_event, "unsettled"), listOf("To deliver", "Saude not marked delivered yet", R.drawable.ic_local_shipping, "moving")))
        group("Money", listOf(listOf("Dalali to collect", "Who owes, and the next reminder", R.drawable.ic_notifications, "dues"), listOf("Dalali earned", "Month by month, from each side", R.drawable.ic_percent, "dalali"), listOf("Reports", "Your best buyers, sellers and goods", R.drawable.ic_monitoring, "reports")))
    } else {
    if (LocalBoth.current) group("Saude", listOf(listOf("Make a sauda", "One deal, with a buyer and a seller", R.drawable.ic_add, "order?kind=SAUDA"), listOf("Match buyers and sellers", "Who wants goods, and who has them today", R.drawable.ic_handshake, "match"), listOf("Payments to follow", "Has the buyer paid the seller?", R.drawable.ic_event, "unsettled"), listOf("Dalali earned", "Month by month, from each side", R.drawable.ic_percent, "earned"), listOf("Sauda reports", "Your best buyers, sellers and goods", R.drawable.ic_monitoring, "breports")))
    group("Goods", listOf(listOf("Stock and orders", "Aaj kya kharidna hai, and what is left", R.drawable.ic_inventory_2, "stock"), listOf("Compare suppliers", "Today's rates, quality and regularity", R.drawable.ic_storefront, "buy"), listOf("My rates today", "Set them once, send each buyer their own", R.drawable.ic_campaign, "rates")))
    group("Money", listOf(listOf("To collect", "Who owes, and the next reminder", R.drawable.ic_notifications, "dues"), listOf("Supplier bills", "Check a bill before you pay", R.drawable.ic_receipt_long, "bills"), listOf("Dalali", "Brokerage earned, owed and settled", R.drawable.ic_handshake, "dalali"), listOf("Reports", "Profit, today and cash ahead", R.drawable.ic_monitoring, "reports")))
    }
    if (!LocalActivity.current.staff) group("Safe and on the computer", listOf(listOf("Backup", backupLine(LocalContext.current), R.drawable.ic_backup, "backup"), listOf("Computer and Excel", "Excel files, printing, and bringing old parties in", R.drawable.ic_print, "computer"), listOf("What the munim wrote", "Look over their deals and payments", R.drawable.ic_group, "munim")))
    group("GallaPay", listOf(listOf("Goods list", "Names, bag weights, GST and low stock", R.drawable.ic_menu_book, "items"), listOf("Record of everything", "Who did what, and when", R.drawable.ic_history, "audit"), listOf("Settings", "Account, language, limits and log out", R.drawable.ic_settings, "settings")))
}

@Composable fun Audit(back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val c = LocalContext.current; val all by vm.log.collectAsStateWithLifecycle(null); val biz by vm.business.collectAsStateWithLifecycle(null); val log = all ?: return Loading()
    val days = remember(log) { log.groupBy { it.at.toDay() } }
    LazyPage("Record", back, actions = { if (log.isNotEmpty()) IconButton({ vm.act { Slip.share(c, Slip.paper(c, "GallaPay record", "Record", "${biz?.name.orEmpty()}   latest ${log.size.coerceAtMost(500)} entries", log.take(500).map { Triple(stamp(it.at), it.text, "") }, "Entries are added by GallaPay and cannot be edited or deleted.", Mode.isPractice(c)), "GallaPay record") } }) { Ico(R.drawable.ic_share, "Share as PDF") } }) {
        item { Problem(vm.problem); Soft("Entries are added by themselves and cannot be edited or deleted.") }
        if (log.isEmpty()) item { Soft("Nothing yet.") }
        days.forEach { (d, rows) -> item(key = "d$d") { Heading(dayWord(d.toEpochDay())) }; items(rows, key = { it.seq }) { Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Soft(stamp(it.at).substringAfter(", "), Modifier.width(68.dp)); Column(Modifier.weight(1f)) { Text(it.text, style = MaterialTheme.typography.bodySmall); if (it.by.isNotEmpty()) Soft("By ${it.by}, munim", color = Ink.Gold) } }; HorizontalDivider(color = Ink.Line) } }
    }
}

@Composable fun Items(back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val all by vm.items.collectAsStateWithLifecycle(null); var edit by remember { mutableStateOf<Item?>(null) }; var add by remember { mutableStateOf(false) }; val items = all ?: return Loading()
    Page("Goods", back, actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Add goods") } }) { if (items.isEmpty()) Empty(R.drawable.ic_menu_book, "No goods yet", "Add what you trade, with the names people use for it.", "Add goods") { add = true } else Ledger(items) { i -> Line(i.name, (i.bagGrams?.let { "One bag is ${Quantity.format(it)} kg" } ?: "Bag weight not set") + if (i.gstBp > 0) ", GST ${MarginRule.percent(i.gstBp.toLong())}" else "", trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { edit = i }) } }
    if (add) ItemSheet(null, "", { add = false }) { add = false }; edit?.let { i -> ItemSheet(i, i.name, { edit = null }) { edit = null } }
}

@Composable fun ItemSheet(old: Item?, name0: String, close: () -> Unit, saved: (String) -> Unit) {
    val vm: MoreVm = hiltViewModel(); var name by remember { mutableStateOf(old?.name ?: name0) }; var also by remember { mutableStateOf(old?.aliases.orEmpty()) }; var bag by remember { mutableStateOf(old?.bagGrams?.let(Quantity::format).orEmpty()) }; var low by remember { mutableStateOf(old?.lowGrams?.let(Quantity::format).orEmpty()) }; var gst by remember { mutableStateOf(old?.gstBp?.takeIf { it > 0 }?.let { plain(it.toLong()) }.orEmpty()) }; var hsn by remember { mutableStateOf(old?.hsn.orEmpty()) }
    val bad = bag.isNotBlank() && Quantity.parse(bag) == null || low.isNotBlank() && Quantity.parse(low) == null || gst.isNotBlank() && (Money.parse(gst) ?: 9999) > 2800
    Sheet(if (old == null) "Add goods" else "Edit ${old.name}", close) { Entry("Name", name, { name = it }); Entry("Other names or spellings", also, { also = it }, hint = "Separate with commas: gehun, wheat, गेहूं, ઘઉં"); Entry("Weight of one bag (kg)", bag, { bag = it }, number = true, error = bad, hint = "Leave empty if it varies. Past deals do not change."); Entry("Tell me when stock is below (kg)", low, { low = it }, number = true); Entry("GST rate (%)", gst, { gst = it }, number = true, hint = "Leave empty if there is no GST. Ask your accountant."); if (gst.isNotBlank()) Entry("HSN code", hsn, { hsn = it }, number = true); Problem(vm.problem); Main("Save", enabled = name.isNotBlank() && !bad && !vm.busy) { vm.act { saved(vm.repo.saveItem(old?.id, name, also, Quantity.parse(bag), Quantity.parse(low), Money.parse(gst)?.toInt() ?: 0, hsn)) } } }
}

@Composable fun SettingsScreen(open: (String) -> Unit, back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val a = LocalActivity.current; val b by vm.business.collectAsStateWithLifecycle(null); val practice = remember { Mode.isPractice(a) }; val biz = b ?: return Loading(); var days by remember(biz) { mutableStateOf(biz.maxOverdueDays.toString()) }
    Page("Settings", back) {
        val me = Mode.account(a)
        Row(Modifier.fillMaxWidth().tap("Open account", RoundedCornerShape(20.dp)) { open("account") }.background(Ink.Navy).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Box(Modifier.background(Color.White.copy(alpha = .1f), RoundedCornerShape(18.dp)).padding(3.dp)) { Face(me?.name ?: "D") }
            Column(Modifier.weight(1f)) { Text(me?.name ?: "Demo account", color = Color.White, style = MaterialTheme.typography.titleLarge); Soft(biz.name, color = Ink.Mist); Soft(if (me == null) "Made-up data, no login" else me.shown + if (me.staff) ", munim" else "", color = Ink.Thread) }; Ico(R.drawable.ic_chevron_right, null, Ink.Mist) }
        Ledger(listOf(1, 2)) { if (it == 1) Line("Greeting and language", "${Lang.now.label}, ${greetOf(a).label(Lang.now)}", icon = R.drawable.ic_language, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open("taste") }) else Line("Account, PIN and log out", "Security, people and switching account", icon = R.drawable.ic_lock, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open("account") }) }
        if (a.staff) Panel { Text("Business limits are set by the owner.") } else {
        Heading("Your business")
        Panel { Text("You work as a", style = MaterialTheme.typography.titleMedium); Chips(Repo.ROLES, biz.role.takeIf { it in Repo.ROLES } ?: "Trader", { it }) { r -> if (r != biz.role) vm.act { vm.repo.setRole(r) } }; Soft("This changes the menus and new deals. Deals already saved stay as they are.") }
        Limits(vm, biz)
        Panel { Entry("Warn when a due is older than (days)", days, { days = it }, number = true, error = days.toIntOrNull() !in 1..365); Second("Save", enabled = days.toIntOrNull() in 1..365 && days != biz.maxOverdueDays.toString()) { vm.act { vm.repo.setOverdueDays(days.toInt()) } } }
        }
        Problem(vm.problem)
        if (android.os.Build.VERSION.SDK_INT >= 33) { var on by remember { mutableStateOf(a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) }; val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { on = it; if (!it) vm.problem = "Reminders are off for GallaPay. Turn them on in the phone's app settings." }
            Panel { Text("Morning reminder", style = MaterialTheme.typography.titleMedium); Soft(if (on) "On. Around 9 each morning GallaPay tells you what to collect and what to pay. It never messages your buyers by itself." else "GallaPay can tell you each morning what to collect and what to pay."); if (!on) Second("Turn on") { ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) } } }
        Panel { Text("About", style = MaterialTheme.typography.titleMedium); Soft("GallaPay ${BuildConfig.VERSION_NAME}. GallaPay itself has no internet access. Records are encrypted on this phone, and in every backup; bill photos are kept in the app's private storage."); Soft("GallaPay never moves money. Buyers pay you from their own UPI app. Paying a supplier by UPI is still in test mode.") }
    }
}
private operator fun IntRange.contains(v: Int?) = v != null && v in first..last

/** Limits the owner sets on themselves. Empty means no limit. */
@Composable private fun Limits(vm: MoreVm, b: Business) {
    fun rs(p: Long?) = p?.let(::plain).orEmpty()
    fun pc(p: Int?) = p?.let { plain(it.toLong()) }.orEmpty()
    var upi by remember(b) { mutableStateOf(b.upiId.orEmpty()) }; var gst by remember(b) { mutableStateOf(b.gstin.orEmpty()) }; var margin by remember(b) { mutableStateOf(pc(b.minMarginBp)) }; var per by remember(b) { mutableStateOf(b.dalaliPer) }; var dalali by remember(b) { mutableStateOf(rs(b.dalaliValue)) }; var taxed by remember(b) { mutableStateOf(pc(b.dalaliGstBp.takeIf { it > 0 })) }
    var name by remember(b) { mutableStateOf(b.name) }; var place by remember(b) { mutableStateOf(b.address.orEmpty()) }; var bank by remember(b) { mutableStateOf(b.bank.orEmpty()) }
    var week by remember(b) { mutableStateOf(rs(b.weeklyBudgetPaise)) }; var fixed by remember(b) { mutableStateOf(rs(b.weeklyFixedPaise)) }; var cash by remember(b) { mutableStateOf(rs(b.cashPaise)) }; var many by remember(b) { mutableStateOf("${b.frequentDeals}") }; var gap by remember(b) { mutableStateOf(plain(b.tierGapPaise)) }
    fun bad(s: String) = s.isNotBlank() && Money.parse(s) == null
    val wrong = listOf(margin, dalali, week, fixed, cash, gap, taxed).any(::bad) || name.isBlank() || (Money.parse(taxed) ?: 0) > 2_800 || (Money.parse(margin) ?: 0) > 10_000 || per == DalaliPer.PERCENT && (Money.parse(dalali) ?: 0) > 2_000 || many.toIntOrNull() !in 1..100
    val a = LocalActivity.current; val next = b.copy(upiId = upi.trim().ifEmpty { null }, gstin = gst.trim().uppercase().ifEmpty { null }, minMarginBp = Money.parse(margin)?.toInt(), dalaliPer = per, dalaliBp = if (per == DalaliPer.PERCENT) Money.parse(dalali)?.toInt() else b.dalaliBp, dalaliPaise = if (per != DalaliPer.PERCENT) Money.parse(dalali) else b.dalaliPaise, dalaliGstBp = Money.parse(taxed)?.toInt() ?: 0, name = name.trim(), address = place.trim().ifEmpty { null }, bank = bank.trim().ifEmpty { null }, weeklyBudgetPaise = Money.parse(week), weeklyFixedPaise = Money.parse(fixed), cashPaise = Money.parse(cash), cashAt = if (Money.parse(cash) != b.cashPaise) System.currentTimeMillis() else b.cashAt, frequentDeals = many.toIntOrNull() ?: b.frequentDeals, tierGapPaise = Money.parse(gap) ?: b.tierGapPaise)
    val both = LocalBoth.current; @Composable fun rate(hint: String) { Soft("Dalali is charged by"); Chips(DalaliPer.entries, per, { it.label }) { if (it != per) { per = it; dalali = if (it == b.dalaliPer) rs(b.dalaliValue) else "" } }; Entry(when (per) { DalaliPer.PERCENT -> "Dalali rate (%)"; DalaliPer.BAG -> "Dalali rate (₹ per bag)"; DalaliPer.QUINTAL -> "Dalali rate (₹ per quintal)" }, dalali, { dalali = it }, number = true, error = bad(dalali), hint = hint) }
    @Composable fun tax() = Entry("GST on your dalali (%)", taxed, { taxed = it }, number = true, error = bad(taxed) || (Money.parse(taxed) ?: 0) > 2_800, hint = "Added on your dalali bills. Leave empty if none, and ask your accountant.")
    Panel { Text("On slips and reminders", style = MaterialTheme.typography.titleMedium); Entry("Business name", name, { name = it.take(60) }, error = name.isBlank()); Entry("Business address", place, { place = it.take(160) }, hint = "Printed on invoices"); Entry("Bank details for payment", bank, { bank = it.take(120) }, hint = "Printed on invoices, like: HDFC Vashi, A/c 501…, IFSC HDFC0…"); Entry("Your UPI ID", upi, { upi = it }, hint = "Buyers scan your bills and pay to this ID. Check it letter by letter, then scan one bill yourself and see that the name on your bank account comes up."); Entry("Your GSTIN", gst, { gst = it }, hint = "Needed only for tax invoices") }
    val chats = remember { WhatsApp.here(a) }; if (chats.size > 1) Panel { var app by remember { mutableStateOf(WhatsApp.app(a)) }; Text("Send bills and messages with", style = MaterialTheme.typography.titleMedium); Chips(chats, app, { WhatsApp.APPS.getValue(it) }) { app = it; WhatsApp.use(a, it) } }
    if (LocalBroker.current) Panel { Text("Your dalali", style = MaterialTheme.typography.titleMedium); rate("Filled in on each new sauda. You can change it there."); tax() } else {
    Panel { Text("Selling", style = MaterialTheme.typography.titleMedium); Entry("Lowest margin you accept (%)", margin, { margin = it }, number = true, error = bad(margin), hint = "GallaPay warns below this"); rate(if (both) "Filled in on each sauda, and worked out on deals through other brokers" else "Worked out on each brokered deal"); if (both) tax()
        Entry("Deals a month to count as frequent", many, { many = it }, number = true, error = many.toIntOrNull() !in 1..100); Entry("Extra for occasional buyers (₹ per kg)", gap, { gap = it }, number = true, error = bad(gap)) }
    Panel { Text("Paying", style = MaterialTheme.typography.titleMedium); Entry("Weekly payment budget (₹)", week, { week = it }, number = true, error = bad(week), hint = "Bills past this go on HOLD until you allow them"); Entry("Cash in hand and bank (₹)", cash, { cash = it }, number = true, error = bad(cash), hint = b.cashAt?.let { "Last updated ${stamp(it)}" } ?: "Update it when it changes"); Entry("Keep for wages and rent (₹ a week)", fixed, { fixed = it }, number = true, error = bad(fixed), hint = "GallaPay warns before a bill eats into this") } }
    if (next != b) { Main("Save settings", enabled = !wrong && !vm.busy) {
        val save: (Boolean) -> Unit = { ask -> vm.act { if (ask) Gate.owner(a, tr("Change payment settings"), b.name); vm.ops.settings(next, "business details and limits") } }
        // A limit that stops money leaving may only be loosened by the owner.
        fun looser(old: Long?, new: Long?) = old != null && (new == null || new > old)
        save(looser(b.weeklyBudgetPaise, next.weeklyBudgetPaise) || next.cashPaise != b.cashPaise || (b.weeklyFixedPaise != null && (next.weeklyFixedPaise ?: 0) < b.weeklyFixedPaise) || next.upiId != b.upiId || next.bank != b.bank && b.bank != null)
    } }
}
