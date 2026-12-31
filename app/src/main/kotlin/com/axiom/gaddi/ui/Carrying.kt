package com.axiom.gaddi.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.MainActivity
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.Gate
import com.axiom.gaddi.device.Slip
import com.axiom.gaddi.rules.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ANY = "application/octet-stream"
private const val EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

@HiltViewModel class CarryVm @Inject constructor(val repo: Repo, val carry: Carry, val books: Books) : BaseVm() { val log = repo.dao.audit() }

/** Days since the owner last made a backup, or null if never. */
fun backupAge(c: android.content.Context): Long? = Mode.choice(c, "backup")?.toLongOrNull()?.let { (System.currentTimeMillis() - it) / 86_400_000 }
fun backupLine(c: android.content.Context) = when (val d = backupAge(c)) { null -> "Never backed up"; 0L -> "Last backup today"; 1L -> "Last backup yesterday"; else -> "Last backup $d days ago" }
/** Worth asking about: a real owner's khata with no backup this week. */
fun backupDue(a: android.content.Context) = Mode.account(a)?.staff == false && (backupAge(a) ?: 99) >= 7

@Composable private fun Nope(title: String, back: () -> Unit) = Page(title, back) { Empty(R.drawable.ic_lock, "Only the owner can do this", "Ask the owner to sign in.") }

/** Two ways to take a file out: another app, or a folder. A phone may have no app that accepts it, so the folder is always there. */
@Composable private fun TakeOut(f: File, type: String, send: String, title: String, vm: BaseVm, done: () -> Unit = {}) { val c = LocalActivity.current
    val keep = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { u -> if (u != null) vm.act { withContext(Dispatchers.IO) { (c.contentResolver.openOutputStream(u, "wt") ?: error("The file could not be saved on this phone.")).use { o -> f.inputStream().use { it.copyTo(o) } } }; android.widget.Toast.makeText(c, tr("Saved in the folder"), android.widget.Toast.LENGTH_LONG).show(); done() } }
    Main(send, icon = R.drawable.ic_share, enabled = !vm.busy) { Slip.send(c, f, type, tr(title)); done() }; Second("Save it in a folder", icon = R.drawable.ic_backup, enabled = !vm.busy) { keep.launch(f.name) } }

/** One locked file holds the whole khata with its photos. The owner keeps it wherever they like; GallaPay has no internet to do it alone. */
@Composable fun BackupScreen(back: () -> Unit) {
    val vm: CarryVm = hiltViewModel(); val a = LocalActivity.current; val me = Mode.account(a); if (me?.staff == true) return Nope("Backup", back)
    var saved by remember { mutableStateOf(Mode.choice(a, "backup_key") != null) }; var one by remember { mutableStateOf("") }; var two by remember { mutableStateOf("") }; var change by remember { mutableStateOf(false) }; var made by remember { mutableStateOf<File?>(null) }; var line by remember { mutableStateOf(backupLine(a)) }
    fun done() { Mode.choose(a, "backup", "${System.currentTimeMillis()}"); line = backupLine(a) }
    Page("Backup", back, color = Ink.Navy, hero = { Text(line, color = androidx.compose.ui.graphics.Color.White, style = AmountStyle); Soft("If this phone is lost or broken, a backup brings your whole khata to a new one.", color = Ink.Mist) }) {
        if (me == null) { Panel { Text("The demo khata has nothing to back up.", style = MaterialTheme.typography.titleMedium); Soft("In your own khata, one tap makes a locked file. You keep it in Drive, WhatsApp or on a computer.") }; return@Page }
        if (!saved || change) { Heading(if (change) "New backup password" else "Choose a backup password"); Panel(edge = Ink.Hold) { Text("Write it down somewhere safe. Nobody can open a backup without it, not even us.", style = MaterialTheme.typography.titleSmall) }
            Entry("Backup password", one, { one = it.take(60) }, hint = "At least 8 letters or numbers. Not your GallaPay PIN or UPI PIN.", error = one.length >= 8 && Locked.weak(one) != null); Entry("The same password again", two, { two = it.take(60) }, error = two.isNotEmpty() && two.length >= one.length && two != one); Problem(vm.problem)
            Main("Save password", icon = R.drawable.ic_lock, enabled = one.isNotEmpty() && one == two && !vm.busy) { vm.act { Locked.weak(one)?.let { error(it) }; Gate.owner(a, tr("Set the backup password"), me.shown); Mode.choose(a, "backup_key", Vault.seal(one.trim().toByteArray())); saved = true; change = false; one = ""; two = "" } }
            if (change) Second("Keep the old one") { change = false } }
        else { Problem(vm.problem)
            Main(if (vm.busy) "Making the backup…" else "Back up now", icon = R.drawable.ic_backup, enabled = !vm.busy) { vm.act { made = vm.carry.backup(String(Vault.open(Mode.choice(a, "backup_key")!!))) } }
            Soft("The file has every deal, khata line, bill and photo, locked with your password.")
            Panel { Text("To bring it back", style = MaterialTheme.typography.titleSmall); Soft("Install GallaPay on the new phone. On the first screen tap “I have a GallaPay file”, choose the backup and type this password. Your number and PIN stay the same.") }
            TextButton({ vm.problem = null; change = true }) { Text("Change the backup password") }; Soft("Older backups keep opening with the older password.") }
    }
    made?.let { f -> Sheet("Backup is ready", { made = null }) { Fact("File", f.name); Fact("Size", "${(f.length() + 1_048_575) / 1_048_576} MB", true); Soft("Keep it somewhere other than this phone."); Problem(vm.problem)
        TakeOut(f, ANY, "Send to Drive, WhatsApp or email", "Save the backup", vm) { done(); made = null } } }
}

/** For the accountant or the shop's computer: the khata as an Excel file, and old parties brought in from one. */
@Composable fun ComputerScreen(back: () -> Unit) {
    val vm: CarryVm = hiltViewModel(); val a = LocalActivity.current; if (a.staff) return Nope("Computer and Excel", back)
    val t = today(); val year = t.withDayOfMonth(1).withMonth(4).let { if (it > t) it.minusYears(1) else it }
    val spans = listOf("This month" to (t.withDayOfMonth(1) to t), "Last month" to (t.minusMonths(1).withDayOfMonth(1) to t.withDayOfMonth(1).minusDays(1)), "This financial year" to (year to t), "Everything" to (java.time.LocalDate.of(2000, 1, 1) to t))
    var span by remember { mutableStateOf(spans[0]) }; var list by remember { mutableStateOf<ContactList?>(null) }; var told by remember { mutableStateOf<String?>(null) }; var ready by remember { mutableStateOf<File?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.act { told = null; list = withContext(Dispatchers.IO) { ContactReader.read(Sheets.read((a.contentResolver.openInputStream(u) ?: error("That file could not be opened. Try sharing it again.")).use { i -> i.readBytes().also { require(it.size < 20_000_000) { "That file is too large" } } })) } } }
    suspend fun excel(name: String, tables: List<Table>) = withContext(Dispatchers.IO) { File(File(a.cacheDir, "slips").apply { mkdirs() }, "$name.xlsx").also { f -> Sheets.write(f.outputStream(), tables) } }
    Page("Computer and Excel", back) { Problem(vm.problem)
        Heading("Khata in Excel"); Chips(spans, span, { it.first }) { span = it }
        Soft("Balances, deals, khata entries and invoices, each on its own sheet. The file is not locked, so send it only to someone you trust.")
        Main("Make the Excel file", icon = R.drawable.ic_description, enabled = !vm.busy) { vm.act { val f = excel("GallaPay ${span.first} $t", vm.books.tables(span.second.first, span.second.second)); vm.repo.log("Khata taken out to Excel: ${span.first.lowercase()}"); ready = f } }
        Heading("Bring your old parties in"); Soft("Take the list of parties and balances from your computer, in Excel or CSV. GallaPay adds each one with their opening balance. Nobody already in your khata is changed.")
        told?.let { Panel(edge = Ink.Pay) { Text(it, style = MaterialTheme.typography.titleMedium) } }
        Second("Choose the file", icon = R.drawable.ic_group, enabled = !vm.busy) { pick.launch(arrayOf(EXCEL, "text/csv", "text/comma-separated-values", "application/vnd.ms-excel", "text/plain", ANY)) }
        TextButton({ vm.act { ready = excel("GallaPay parties", listOf(Table("Parties", listOf("Name", "Type", "Phone", "Balance", "GSTIN", "Address"), listOf(listOf("Example Kirana", "Buyer", "9800000000", "12500 Dr", "", "Vashi"), listOf("Example Supplier", "Supplier", "", "8000 Cr", "", ""))))) } }, enabled = !vm.busy) { Text("Give me an empty list to fill in") }
        Heading("Printing"); Soft("Open any deal slip, invoice or statement and tap the printer. It goes to any printer your phone can reach, by Wi-Fi or cable.")
    }
    ready?.let { f -> Sheet("The Excel file is ready", { ready = null }) { Fact("File", f.name); Problem(vm.problem); TakeOut(f, EXCEL, "Send the Excel file", "Send the Excel file", vm) } }
    list?.let { l -> Sheet("Bring in ${l.people.size} ${if (l.people.size == 1) "party" else "parties"}?", { list = null }) { val owe = l.people.filter { it.balancePaise > 0 }.sumOf { it.balancePaise }; val give = -l.people.filter { it.balancePaise < 0 }.sumOf { it.balancePaise }
        Panel { Fact("They owe you", Money.format(owe), true, Ink.Pay); Fact("You owe them", Money.format(give), true); Soft("Check these two totals with your computer before you go on.") }
        Ledger(l.people.take(6)) { p -> Line(p.name, "${PartyType.valueOf(p.type).label}${p.phone?.let { ", $it" } ?: ""}", owes(p.balancePaise)) }; if (l.people.size > 6) Soft("and ${l.people.size - 6} more")
        if (l.skipped.isNotEmpty()) Panel(edge = Ink.Warn) { Text("${l.skipped.size} left out", style = MaterialTheme.typography.titleSmall); l.skipped.take(5).forEach { Soft(it) } }; Problem(vm.problem)
        Main("Add them to my khata", enabled = l.people.isNotEmpty() && !vm.busy) { vm.act { Gate.owner(a, tr("Bring in a list"), "${l.people.size}"); val (n, old) = vm.books.bring(l.people); told = "$n added to your khata." + if (old.isEmpty()) "" else " ${old.size} already here, left as they were."; list = null } } } }
}

/** What each munim wrote since the owner last looked, with money that lowers a due marked. */
@Composable fun MunimWork(open: (String) -> Unit, back: () -> Unit) {
    val vm: CarryVm = hiltViewModel(); val a = LocalActivity.current; val all by vm.log.collectAsStateWithLifecycle(null); if (a.staff) return Nope("What the munim wrote", back); val rows = (all ?: return Loading()).filter { it.by.isNotEmpty() }; var seen by remember { mutableLongStateOf(Mode.choice(a, "munim_seen")?.toLongOrNull() ?: 0L) }; val fresh = rows.filter { it.seq > seen }
    LazyPage("What the munim wrote", back) {
        if (rows.isEmpty()) item { Empty(R.drawable.ic_group, "Nothing yet", "When a munim writes a deal or a payment, it shows here for you to look over.") }
        if (fresh.isNotEmpty()) { item { Heading("New"); Main("I have checked these", icon = R.drawable.ic_check) { seen = fresh.maxOf { it.seq }; Mode.choose(a, "munim_seen", "$seen") }; Spacer(Modifier.height(8.dp)) } }
        items(fresh + rows.filter { it.seq <= seen }.take(100), key = { it.seq }) { e -> val less = lowers(e.text); Row(Modifier.fillMaxWidth().background(if (e.seq > seen) Ink.Card else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(12.dp)).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(if (less) R.drawable.ic_account_balance_wallet else R.drawable.ic_edit_note, null, if (less) Ink.Warn else Ink.Soft)
            Column(Modifier.weight(1f)) { Text(e.text, style = MaterialTheme.typography.bodyMedium); Soft("${e.by}, ${stamp(e.at)}"); if (less) Text("This lowers what someone owes you. Did the money or goods reach you?", color = Ink.Warn, style = MaterialTheme.typography.labelSmall) } } }
    }
}
fun lowers(text: String) = " received from " in text || " returned on " in text
fun unseen(a: android.content.Context, log: List<AuditEntry>): List<AuditEntry> { val seen = Mode.choice(a, "munim_seen")?.toLongOrNull() ?: 0L; return log.filter { it.by.isNotEmpty() && it.seq > seen } }

/** The owner's side of a munim's own phone: set it up, take what they wrote, send a newer copy. */
@Composable fun MunimPhone(m: Account, close: () -> Unit, remove: () -> Unit) {
    val vm: CarryVm = hiltViewModel(); val a = LocalActivity.current; var code by remember { mutableStateOf<String?>(null) }; var file by remember { mutableStateOf<File?>(null) }; var got by remember { mutableStateOf<Arrived?>(null) }; var now by remember { mutableStateOf(m) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.act { got = takeFrom(vm, a, u) } }
    fun setUp() = vm.act { Gate.owner(a, tr("Set up a munim's phone"), m.name); val x = Accounts.on(a).linkUp(Accounts.on(a).all.first { it.id == m.id }); now = x; val k = Locked.code(); file = vm.carry.forMunim(x, k); code = k }
    Sheet(m.name, close) { Problem(vm.problem)
        val k = code; val f = file; val g = got
        if (g != null) { Came(g, m.name); Main("Done", onClick = close) }
        else if (k != null && f != null) { Text("1. Send this file to ${m.name}", style = MaterialTheme.typography.titleMedium); TakeOut(f, ANY, "Send the file", "Send the file", vm)
            Text("2. Call them and read out this code", style = MaterialTheme.typography.titleMedium); Box(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(16.dp)).padding(18.dp), Alignment.Center) { androidx.compose.material3.Text(k, color = Ink.Thread, style = AmountStyle) }; Soft("Do not write the code in the same chat as the file. GallaPay will not show it again.")
            Text("3. On their phone", style = MaterialTheme.typography.titleMedium); Soft("Install GallaPay, tap “I have a GallaPay file”, choose this file and type the code. They sign in with the PIN you gave them.") }
        else if (now.link.isEmpty()) { Text("They can write on this phone with their own PIN. They can also have GallaPay on their own phone.", style = MaterialTheme.typography.bodyMedium); Soft("Both phones work without internet. They send you what they wrote as a locked file on WhatsApp, and you add it here. They can never approve a payment."); Main(if (vm.busy) "Making the file…" else "Set up their own phone", icon = R.drawable.ic_call, enabled = !vm.busy) { setUp() } }
        else { Soft("Their phone is linked. Numbers made there carry ${now.tag}."); Main("Add entries they sent", icon = R.drawable.ic_inbox, enabled = !vm.busy) { pick.launch(arrayOf("*/*")) }
            Second(if (vm.busy) "Working…" else "Send them a fresh copy", icon = R.drawable.ic_share, enabled = !vm.busy) { vm.act { Slip.send(a, vm.carry.forMunim(Accounts.on(a).all.first { it.id == m.id }, now.link), ANY, tr("Send the file")) } }; Soft("A fresh copy shows them your newest balances. Add their entries first.")
            TextButton({ setUp() }, enabled = !vm.busy) { Text("New phone? Set it up again") } }
        if (k == null && g == null) TextButton(remove) { Text("Remove ${m.name}", color = Ink.Block) } }
}
private suspend fun takeFrom(vm: CarryVm, a: MainActivity, u: Uri): Arrived { val (m, p) = vm.carry.openEntries { a.contentResolver.openInputStream(u) ?: error("That file could not be opened. Try sharing it again.") }; return vm.carry.take(m, p) }
@Composable private fun Came(g: Arrived, name: String) { if (g.none) Text("Everything in this file was already in your khata.", style = MaterialTheme.typography.titleMedium) else Panel(edge = Ink.Pay) { Text("Added from ${name}'s phone", style = MaterialTheme.typography.titleMedium); if (g.deals > 0) Fact("Deals", "${g.deals}", true); if (g.money > 0) Fact("Payments", "${g.money}, ${Money.format(g.moneyPaise)}", true); if (g.others > 0) Fact("Other entries", "${g.others}", true) }; g.notes.forEach { Panel(edge = Ink.Warn) { Text(it, style = MaterialTheme.typography.bodyMedium) } } }

/** On the munim's own phone. */
@Composable fun OwnPhone() { val vm: CarryVm = hiltViewModel(); val a = LocalActivity.current; val log by vm.log.collectAsStateWithLifecycle(emptyList()); val n by produceState(0, log) { value = runCatching { vm.carry.waiting() }.getOrDefault(0) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.act { renew(vm, a, u) } }
    Heading("Your own phone"); Panel { Text(if (n == 0) "The owner has everything you wrote" else "$n new lines since the owner's last copy", style = MaterialTheme.typography.titleMedium); Soft("Send them to the owner at the end of the day. Sending twice does no harm."); Problem(vm.problem)
        Main("Send my entries to the owner", icon = R.drawable.ic_share, enabled = n > 0 && !vm.busy) { vm.act { Slip.send(a, vm.carry.entries(), ANY, tr("Send to the owner")) } }; Second("Open the owner's fresh copy", icon = R.drawable.ic_inbox, enabled = !vm.busy) { pick.launch(arrayOf("*/*")) } } }
private suspend fun renew(vm: CarryVm, a: MainActivity, u: Uri) { val p = try { Carry.open(a, a.contentResolver.openInputStream(u) ?: error("That file could not be opened. Try sharing it again."), Mode.account(a)!!.link) } catch (_: Locked.WrongPassword) { error("This file is for another phone.") }; vm.carry.renew(p); a.reload() }

/** A GallaPay file opened from WhatsApp or Files while a khata is open. */
@Composable fun ParcelScreen(back: () -> Unit) { val vm: CarryVm = hiltViewModel(); val a = LocalActivity.current; var got by remember { mutableStateOf<Arrived?>(null) }
    LaunchedEffect(Unit) { val u = a.parcel; a.parcel = null; if (u != null) vm.act { if (Mode.account(a) == null) error("Leave the demo first, then open the file again."); if (Mode.account(a)!!.away) renew(vm, a, u) else got = takeFrom(vm, a, u) } }
    Page("GallaPay file", back) { if (vm.busy) Loading(); Problem(vm.problem); got?.let { Came(it, "the munim"); Main("Done", onClick = back) }
        if (vm.problem != null) Soft("To bring back a backup, log out first. Then tap “I have a GallaPay file” on the first screen.") } }

/** From the sign-in screen: a backup coming back, or a munim's first day on their own phone. No khata is open here, so it can be put in place safely. */
@Composable fun ColumnScope.Bring(vm: EntranceVm, a: MainActivity, book: Accounts) {
    var uri by remember { mutableStateOf(a.parcel) }; var word by remember { mutableStateOf("") }; var p by remember { mutableStateOf<Parcel?>(null) }; var size by remember { mutableStateOf(0L to 0L) }; var pin by remember { mutableStateOf("") }; var shake by remember { mutableIntStateOf(0) }; var wait by remember { mutableLongStateOf(0) }; var known by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { a.parcel = null }; LaunchedEffect(wait) { if (wait > 0) { kotlinx.coroutines.delay(1000); wait-- } }; DisposableEffect(Unit) { onDispose { p?.drop() } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { uri = u; vm.problem = null } }; val x = p; val here = x?.people?.firstNotNullOfOrNull { q -> book.all.firstOrNull { it.id == q.id } }
    if (x == null) { Second(if (uri == null) "Choose the file" else "File chosen. Choose another", icon = R.drawable.ic_backup) { pick.launch(arrayOf("*/*")) }
        Entry("Backup password, or the code from the owner", word, { word = it.take(60); vm.problem = null }); Problem(vm.problem)
        Main(if (vm.busy) "Opening…" else "Open it", enabled = uri != null && word.isNotBlank() && !vm.busy) { vm.act { var last: Exception? = null
            for (s in listOfNotNull(Locked.tidyCode(word), word.trim()).distinct()) try { p = Carry.open(a, a.contentResolver.openInputStream(uri!!) ?: error("That file could not be opened. Try sharing it again."), s); last = null; break } catch (e: Locked.WrongPassword) { last = e }
            last?.let { throw it }; p?.let { if (it.load == Load.ENTRIES) { it.drop(); p = null; error("This file has a munim's entries. The owner opens it after signing in.") }; size = Carry.count(it) } } }
        return }
    Panel { Text(x.business, style = MaterialTheme.typography.titleLarge); Soft("${if (x.load == Load.BACKUP) "Backup made" else "Copy made"} ${stamp(x.at)}, for ${x.people.first().name}. Deals: ${size.first}, people: ${size.second}.") }
    if (here != null && !known) { Panel(edge = Ink.Warn) { Text("This khata is already on this phone. Anything written after ${stamp(x.at)} will be missing.", style = MaterialTheme.typography.titleSmall) }
        Pin(pin, shake, "Enter the PIN for ${here.name} to replace it", wait, vm.problem, vm.busy, null) { v -> pin = v; vm.problem = null; if (v.length == Accounts.PIN) vm.act { pin = ""; when (val r = book.check(here.id, v)) { SignIn.Ok -> known = true; is SignIn.Wait -> { wait = r.seconds; shake++ }; is SignIn.Wrong -> { shake++; error("Wrong PIN. Try again.") } } } }; return }
    Problem(vm.problem); Main(if (vm.busy) "Putting it in place…" else if (here != null) "Replace with this file" else "Use this khata", color = if (here != null) Ink.Warn else Ink.Navy, enabled = !vm.busy) { vm.act { val first = x.people.first(); Carry.install(a, x); p = null; vm.who = book.all.first { it.id == first.id }; vm.forgot = false; vm.go(Door.PIN) } }
    Soft("You sign in with the same PIN as before.")
}
