package com.axiom.gaddi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.Gate

/** Who is signed in, and everything that person can do about it. */
@Composable fun AccountScreen(open: (String) -> Unit, back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val a = LocalActivity.current; val book = remember { Accounts.on(a) }; val demo = remember { Mode.isPractice(a) }; val me = book.all.firstOrNull { it.id == Mode.account(a)?.id }
    val broker = LocalBroker.current; var pin by remember { mutableStateOf(false) }; var out by remember { mutableStateOf(false) }
    Page("Account", back, color = Ink.Navy, hero = {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Box(Modifier.background(Color.White.copy(alpha = .1f), RoundedCornerShape(22.dp)).padding(4.dp)) { Face(me?.name ?: "D", 60) }
            Column(Modifier.weight(1f)) { Text(me?.name ?: "Demo account", color = Color.White, style = MaterialTheme.typography.headlineMedium); Soft(me?.shown ?: "Made-up data, no login", color = Ink.Mist); Soft(if (me == null) "Nothing here is real" else if (me.staff) "Munim, ${me.business}" else "Owner", color = Ink.Thread) } }
    }) {
        Problem(vm.problem)
        if (me == null) { Panel { Text("You are looking at demo data", style = MaterialTheme.typography.titleMedium); Soft("These names, rates and accounts are made up. They are in their own file and never touch a real khata."); Main(if (book.all.isEmpty()) "Create my account" else "Leave demo and sign in", icon = R.drawable.ic_logout) { a.demo(null) } }; return@Page }
        if (!me.verified) Panel(edge = Ink.Hold) { Text("Mobile number not verified", style = MaterialTheme.typography.titleMedium); Soft("No SMS check was made, because this version has no SMS service set up. Your PIN still protects the khata on this phone.") }
        Heading("Security"); Ledger(listOfNotNull("pin", "lock", "finger".takeIf { !me.staff })) { when (it) {
            "pin" -> Line("Change PIN", "Used to open GallaPay" + if (me.staff) "" else " and to approve payments", icon = R.drawable.ic_lock, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { pin = true })
            "lock" -> Line("Lock when I leave", "Asks again after a minute away", icon = R.drawable.ic_history, trailing = { Switch(me.lock, { on -> vm.act { if (!on && !me.staff) Gate.owner(a, tr("Turn off the lock"), me.shown); book.update(me.copy(lock = on)) } }) })
            else -> { val team = book.team(me).isNotEmpty(); val can = Gate.hasFinger(a) && !team; Line("Fingerprint", if (team) "Off, because a munim also uses this phone and their finger may be saved on it" else if (!Gate.hasFinger(a)) "Add a fingerprint in the phone's settings first" else "Use it in place of the PIN", icon = R.drawable.ic_fingerprint, trailing = { Switch(me.quick && can, { on -> vm.act { if (on) Gate.owner(a, tr("Use fingerprint"), me.shown); book.update(me.copy(quick = on)) } }, enabled = can) }) } } }
        if (me.away) OwnPhone()
        if (!me.staff) { Heading("Your business"); Ledger(listOf(1, 2)) { if (it == 2) Line("Backup", backupLine(a), icon = R.drawable.ic_backup, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open("backup") }) else Line("People", book.team(me).let { if (it.isEmpty()) "Let a munim make entries, here or on their own phone" else it.joinToString(", ") { x -> x.name } }, icon = R.drawable.ic_group, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open("team") }) } }
        Heading("This phone"); Ledger(listOf("switch", "demo", "out")) { when (it) {
            "switch" -> Line("Switch account", "Sign in as someone else", icon = R.drawable.ic_person, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { a.leave() })
            "demo" -> Line("See demo data", "Your khata stays closed while you look", icon = R.drawable.ic_storefront, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { a.demo(1) })
            else -> Line("Log out", "Your records stay on this phone, locked", icon = R.drawable.ic_logout, tint = Ink.Block, onClick = { out = true }) } }
    }
    if (out) Sheet("Log out?", { out = false }) { Text("Your khata stays on this phone, encrypted. You need your PIN to open it again. Morning reminders stop until you sign in."); Main("Log out", color = Ink.Block, icon = R.drawable.ic_logout) { a.leave() }; Second("Stay signed in") { out = false } }
    if (pin && me != null) Sheet("Change PIN", { pin = false }) { var step by remember { mutableIntStateOf(0) }; var v by remember { mutableStateOf("") }; var first by remember { mutableStateOf("") }; var shake by remember { mutableIntStateOf(0) }; var msg by remember { mutableStateOf<String?>(null) }; var wait by remember { mutableLongStateOf(0) }; LaunchedEffect(wait) { if (wait > 0) { kotlinx.coroutines.delay(1000); wait-- } }
        Pin(v, shake, listOf("Your PIN now", "New PIN", "New PIN once more")[step], wait, msg, vm.busy, null) { p -> v = p; msg = null; if (p.length == Accounts.PIN) vm.act { v = ""
            when (step) { 0 -> when (val r = book.check(me.id, p)) { SignIn.Ok -> step = 1; is SignIn.Wait -> { wait = r.seconds; shake++ }; is SignIn.Wrong -> { msg = "Wrong PIN. Try again."; shake++ } }
                1 -> Accounts.weak(p)?.let { msg = it; shake++ } ?: run { first = p; step = 2 }
                else -> if (p != first) { step = 1; msg = "The two PINs were different. Choose one again."; shake++ } else { book.setPin(me.id, p); vm.repo.log("PIN changed"); pin = false } } } } }
}

/** The owner adds a munim, who signs in with their own number and PIN and can never approve a payment. */
@Composable fun Team(back: () -> Unit) {
    val vm: MoreVm = hiltViewModel(); val a = LocalActivity.current; val book = remember { Accounts.on(a) }; val me = Mode.account(a); var add by remember { mutableStateOf(false) }; var gone by remember { mutableStateOf<Account?>(null) }; var one by remember { mutableStateOf<Account?>(null) }
    Page("People", back, actions = { if (me != null && !me.staff) IconButton({ add = true }) { Ico(R.drawable.ic_add, "Add a munim") } }) {
        if (me == null || me.staff) return@Page Empty(R.drawable.ic_group, "Owner only", "Only a signed-in owner can add people.")
        val team = book.all.filter { it.staff && it.db == me.db }
        if (team.isEmpty()) Empty(R.drawable.ic_group, "Just you", "A munim can write deals, bills and money received. Every approval, bank account and limit stays with you.", "Add a munim") { add = true }
        else { Ledger(team) { t -> Line(t.name, t.shown + if (t.link.isEmpty()) "" else ", own phone linked", icon = R.drawable.ic_person, trailing = { Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { one = t }) }; Second("Add a munim", icon = R.drawable.ic_add) { add = true } }
        Panel { Text("A munim can", style = MaterialTheme.typography.titleSmall); listOf("Write deals, purchases, orders and stock", "Scan bills and run the checks", "Record money received").forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_check, null, Ink.Pay, 18); Soft(it) } }
            Text("Only you can", style = MaterialTheme.typography.titleSmall); listOf("Approve or reject a bill", "Go past a warning or a limit", "Save or change a bank account", "Change settings and people").forEach { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_lock, null, Ink.Navy, 18); Soft(it) } } }
        Soft("They sign in on this phone, or on their own. Tap their name to set up their phone or add what they sent."); Problem(vm.problem)
    }
    if (add && me != null) Sheet("Add a munim", { add = false }) { var n by remember { mutableStateOf("") }; var p by remember { mutableStateOf("") }; var x by remember { mutableStateOf("") }
        Entry("Name", n, { n = it }); Entry("Mobile number", p, { p = it }, number = true); Entry("First PIN", x, { x = it.filter(Char::isDigit).take(6) }, number = true, hint = "Six digits. Tell them, and ask them to change it."); Problem(vm.problem)
        Main("Add", enabled = n.isNotBlank() && Accounts.number(p) != null && x.length == Accounts.PIN && !vm.busy) { vm.act { Accounts.weak(x)?.let { error(it) }; Gate.owner(a, tr("Add a munim"), n); book.create(p, n, "", "", x, staffOf = me); vm.repo.log("Munim added: ${n.trim()}"); add = false } } }
    one?.let { t -> MunimPhone(t, { one = null }) { one = null; gone = t } }
    gone?.let { t -> Sheet("Remove ${t.name}?", { gone = null }) { Text("They can no longer sign in. Everything they wrote stays in the khata."); if (t.link.isNotEmpty()) Panel(edge = Ink.Warn) { Text("Their own phone still has the last copy you sent. Ask them to delete GallaPay from it.") }; Problem(vm.problem); Main("Remove", color = Ink.Block, enabled = !vm.busy) { vm.act { Gate.owner(a, tr("Remove a munim"), t.name); book.remove(t); vm.repo.log("Munim removed: ${t.name}"); gone = null } } } }
}

@Composable fun TasteScreen(back: () -> Unit) { val a = LocalActivity.current; Page("Greeting and language", back) { Taste(a, Mode.account(a)?.name ?: "Rameshbhai"); HorizontalDivider(color = Ink.Line)
    var v by remember { mutableStateOf(spoken(a)) }; Text("Voice language", style = MaterialTheme.typography.titleMedium); Chips(com.axiom.gaddi.rules.Tongue.entries - com.axiom.gaddi.rules.Tongue.GU, v, { it.label }) { v = it; Mode.choose(a, "voice", it.name) }; Soft("The language you speak in. You can also change it beside the microphone each time.") } }
