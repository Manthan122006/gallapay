package com.axiom.gaddi.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.BuildConfig
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.Owner
import com.axiom.gaddi.rules.Quantity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

private val when_ = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)
fun stamp(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(when_)

@HiltViewModel class MoreVm @Inject constructor(val repo: Repo) : BaseVm() { val log = repo.dao.audit(); val items = repo.dao.items(); val business = repo.dao.business() }

@Composable fun More(open: (String) -> Unit) = Page("More") {
    Panel {
        Line("Compare suppliers", "Today's rates, quality and regularity", icon = R.drawable.ic_storefront, onClick = { open("buy") })
        Line("Bills", "Check a bill before you pay", icon = R.drawable.ic_receipt_long, onClick = { open("bills") })
        Line("Goods", "Names, spellings and bag weights", icon = R.drawable.ic_menu_book, onClick = { open("items") })
    }
    Panel {
        Line("Record of everything", "Who did what, and when", icon = R.drawable.ic_history, onClick = { open("audit") })
        Line("Settings", "App lock, limits and practice data", icon = R.drawable.ic_settings, onClick = { open("settings") })
    }
}

@Composable fun Audit(back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val all by vm.log.collectAsStateWithLifecycle(null); val log = all ?: return Loading()
    Page("Record", back) { Soft("Entries are added automatically and cannot be edited or deleted."); if (log.isEmpty()) Soft("Nothing yet.") else log.take(300).groupBy { it.at.toDay() }.forEach { (d, rows) -> Heading(d.format(com.axiom.gaddi.device.dayFormat)); Panel { rows.forEach { Column { Text(it.text, style = MaterialTheme.typography.bodySmall); Soft(stamp(it.at)) } } } } }
}

@Composable fun Items(back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val all by vm.items.collectAsStateWithLifecycle(null); var edit by remember { mutableStateOf<Item?>(null) }; var add by remember { mutableStateOf(false) }; val items = all ?: return Loading()
    Page("Goods", back, actions = { IconButton({ add = true }) { Ico(R.drawable.ic_add, "Add goods") } }) { if (items.isEmpty()) Empty(R.drawable.ic_menu_book, "No goods yet", "Add what you trade, with the names people use for it.", "Add goods") { add = true } else Panel { items.forEach { i -> Line(i.name, i.bagGrams?.let { "One bag: ${Quantity.format(it)} kg" } ?: "Bag weight not set", onClick = { edit = i }) } } }
    if (add) ItemSheet(null, "", { add = false }) { add = false }; edit?.let { i -> ItemSheet(i, i.name, { edit = null }) { edit = null } }
}

@Composable fun ItemSheet(old: Item?, name0: String, close: () -> Unit, saved: (String) -> Unit) {
    val vm: MoreVm = hiltViewModel(); var name by remember { mutableStateOf(old?.name ?: name0) }; var also by remember { mutableStateOf(old?.aliases.orEmpty()) }; var bag by remember { mutableStateOf(old?.bagGrams?.let(Quantity::format).orEmpty()) }; val bad = bag.isNotBlank() && Quantity.parse(bag) == null
    Sheet(if (old == null) "Add goods" else "Edit ${old.name}", close) { Entry("Name", name, { name = it }); Entry("Other names or spellings", also, { also = it }, hint = "Separate with commas: gehun, wheat, गेहूं, ઘઉં"); Entry("Weight of one bag (kg)", bag, { bag = it }, number = true, error = bad, hint = "Leave empty if it varies. Past deals do not change."); Problem(vm.problem); Main("Save", enabled = name.isNotBlank() && !bad && !vm.busy) { vm.act { saved(vm.repo.saveItem(old?.id, name, also, Quantity.parse(bag))) } } }
}

@Composable fun SettingsScreen(back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val a = LocalActivity.current; val b by vm.business.collectAsStateWithLifecycle(null); var lock by remember { mutableStateOf(Mode.lockOn(a)) }; val practice = remember { Mode.isPractice(a) }; val biz = b ?: return Loading(); var days by remember(biz) { mutableStateOf(biz.maxOverdueDays.toString()) }
    Page("Settings", back) {
        Panel { Fact("Business", biz.name); Fact("Owner", biz.owner); Fact("Role", biz.role) }
        Panel { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("App lock", style = MaterialTheme.typography.titleMedium); Soft(if (Owner.canAsk(a)) "Ask for your fingerprint or phone PIN" else "Set a screen lock on this phone to use this. Approving a bill needs it too.") }; Switch(lock && Owner.canAsk(a), { on -> Owner.ask(a, if (on) "Turn on app lock" else "Turn off app lock", "Confirm it is you", { vm.problem = it }) { Mode.setLock(a, on); lock = on } }, enabled = Owner.canAsk(a)) } }
        Panel { Entry("Warn when a due is older than (days)", days, { days = it }, number = true, error = days.toIntOrNull() !in 1..365); Second("Save", enabled = days.toIntOrNull() in 1..365 && days != biz.maxOverdueDays.toString()) { vm.act { vm.repo.setOverdueDays(days.toInt()) } } }
        Panel { Text(if (practice) "You are in practice" else "Practice data", style = MaterialTheme.typography.titleMedium); Soft(if (practice) "These names, rates and accounts are made up. Your real khata is kept separately." else "Try Gaddi with made-up records. Your real khata is kept separately and does not change."); Second(if (practice) "Go to my real khata" else "Open practice data") { a.switchMode(!practice) } }
        Problem(vm.problem)
        Panel { Text("About", style = MaterialTheme.typography.titleMedium); Soft("Gaddi ${BuildConfig.VERSION_NAME}. Gaddi itself has no internet access. Records are encrypted on this phone; bill photos are kept in the app's private storage."); Soft("Gaddi never moves money. UPI is in test mode.") }
    }
}
private operator fun IntRange.contains(v: Int?) = v != null && v in first..last
