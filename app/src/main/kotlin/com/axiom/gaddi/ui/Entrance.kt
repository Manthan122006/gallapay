package com.axiom.gaddi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.axiom.gaddi.MainActivity
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.Gate
import com.axiom.gaddi.rules.Greet
import com.axiom.gaddi.rules.Show
import java.time.LocalTime
import kotlinx.coroutines.launch

enum class Door { WHO, PIN, NUMBER, BRING, CODE, ROLE, DETAILS, NEW_PIN, AGAIN, TASTE }

/** Survives turning the phone. Holds nothing once the person is in. */
class EntranceVm : BaseVm() {
    var at by mutableStateOf<Door?>(null); var who by mutableStateOf<Account?>(null)
    var phone by mutableStateOf(""); var code by mutableStateOf(""); var name by mutableStateOf(""); var business by mutableStateOf(""); var trade by mutableStateOf("")
    var pin by mutableStateOf(""); var first by mutableStateOf(""); var verified = false; var forgot by mutableStateOf(false); var shake by mutableIntStateOf(0); var opened by mutableStateOf(false)
    /** Seconds left before another try is allowed. */
    var wait by mutableLongStateOf(0)
    fun go(d: Door) { at = d; problem = null; pin = ""; if (d != Door.AGAIN) first = "" }
    fun refuse(r: SignIn) { pin = ""; shake++; problem = when (r) { is SignIn.Wrong -> if (r.left in 1..2) "Wrong PIN. ${r.left} ${if (r.left == 1) "try" else "tries"} left." else "Wrong PIN. Try again."; is SignIn.Wait -> { wait = r.seconds; null }; SignIn.Ok -> null } }
}

/** Brand at the top, one question at a time below it. The same door signs in, signs up and unlocks. */
@Composable fun Entrance(a: MainActivity, locked: Account?) {
    val vm: EntranceVm = viewModel(key = locked?.id ?: "door"); val book = remember { Accounts.on(a) }; val claim = remember { Mode.hasUnclaimed(a) }
    val at = vm.at ?: if (locked != null) Door.PIN else if (a.parcel != null) Door.BRING else if (book.all.isEmpty()) Door.NUMBER else Door.WHO; val who = vm.who ?: locked
    LaunchedEffect(Unit) { vm.opened = false; vm.pin = ""; if (locked != null) vm.at = null }
    Top(Ink.Navy); LaunchedEffect(vm.wait) { if (vm.wait > 0) { kotlinx.coroutines.delay(1000); vm.wait-- } }
    fun enter(x: Account) = vm.act { enterAfter(vm, a, book, x.id) }
    val canFinger = who != null && at == Door.PIN && who.quick && book.team(who).isEmpty() && !who.staff && Gate.hasFinger(a)
    fun finger() = vm.act { if (Gate.finger(a, tr("Open Gaddi"), who!!.shown) == true) enterAfter(vm, a, book, who.id) }
    LaunchedEffect(at, who?.id) { if (canFinger && locked != null) finger() }
    fun tryPin(p: String) = vm.act { when (val r = book.check(who!!.id, p)) { SignIn.Ok -> enterAfter(vm, a, book, who.id); else -> vm.refuse(r) } }
    val backTo = when (at) { Door.PIN -> if (locked == null) Door.WHO else null; Door.NUMBER -> if (book.all.isEmpty()) null else Door.WHO; Door.BRING -> if (book.all.isEmpty()) Door.NUMBER else Door.WHO; Door.CODE -> Door.NUMBER; Door.ROLE -> Door.NUMBER; Door.DETAILS -> if (claim) Door.NUMBER else Door.ROLE; Door.NEW_PIN -> if (vm.forgot) Door.PIN else Door.DETAILS; Door.AGAIN -> Door.NEW_PIN; else -> null }
    BackHandler(backTo != null) { vm.go(backTo!!) }
    Column(Modifier.fillMaxSize().background(Ink.Navy).drawBehind { weave() }) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { if (backTo != null) IconButton({ vm.go(backTo) }) { Ico(R.drawable.ic_arrow_back, "Back", Color.White) }
                Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.Bottom) { Text("Gaddi", color = Color.White, style = HeroStyle); androidx.compose.material3.Text("गद्दी", color = Ink.Thread, style = AmountStyle) }; if (backTo != null) Spacer(Modifier.width(48.dp)) }
            Text("Business ka Bharosa, Ek Nazar Mein.", color = Ink.Mist, style = MaterialTheme.typography.bodySmall); Spacer(Modifier.height(30.dp))
            // Each digit is a weight in the pan. The beam comes level only once the PIN has really been accepted.
            Tarazu(if (vm.opened || at == Door.ROLE && vm.trade == "Broker") 1 else 10, if (vm.opened || at == Door.ROLE && vm.trade == "Broker") 1 else if (at == Door.PIN || at == Door.NEW_PIN || at == Door.AGAIN) vm.pin.length.toLong() else 4, Modifier.padding(horizontal = 36.dp), "Gaddi scale")
        }
        Surface(Modifier.fillMaxSize(), shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), color = Ink.Paper) {
            AnimatedContent(at, transitionSpec = { val k = if (targetState.ordinal >= initialState.ordinal) 1 else -1; (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { k * it / 5 } + fadeIn(tween(220))).togetherWith(fadeOut(tween(110))) }, label = "door") { d ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    @Composable fun head(t: String, s: String? = null) { Text(t, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium); if (s != null) Text(s, color = Ink.Soft, style = MaterialTheme.typography.bodyMedium) }
                    when (d) {
                        Door.WHO -> { head("Who is opening Gaddi?"); Ledger(book.all) { x -> Row(Modifier.fillMaxWidth().tap(onClick = { vm.who = x; vm.forgot = false; vm.go(Door.PIN) }).padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Face(x.name); Column(Modifier.weight(1f)) { androidx.compose.material3.Text(x.name, style = MaterialTheme.typography.titleMedium); Soft(if (x.staff) "Munim, ${x.business}" else x.business.ifEmpty { x.shown }) }; Ico(R.drawable.ic_chevron_right, null, Ink.Soft) } }
                            Second("Use another account", icon = R.drawable.ic_add) { vm.who = null; vm.go(Door.NUMBER) }; HaveFile(vm) }
                        Door.PIN -> if (who != null) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { Face(who.name); Column { androidx.compose.material3.Text(who.name, style = MaterialTheme.typography.titleLarge); Soft(who.shown) } }
                            Pin(vm.pin, vm.shake, "Enter your Gaddi PIN", vm.wait, vm.problem, vm.busy, if (canFinger) ({ finger() }) else null) { p -> vm.pin = p; vm.problem = null; if (p.length == Accounts.PIN) tryPin(p) }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { if (!who.staff) TextButton({ vm.act { if (!Gate.hasPhoneLock(a)) error("This phone has no screen lock, so there is no safe way to reset the PIN here."); if (Gate.phoneLock(a, tr("Reset your Gaddi PIN"), who.shown)) { vm.who = who; vm.forgot = true; vm.go(Door.NEW_PIN) } else error("The phone's lock was not confirmed.") } }) { Text("Forgot PIN") } else Soft("Forgot it? Ask the owner to add you again.", Modifier.weight(1f)); if (locked != null) TextButton({ a.leave() }) { Text("Switch account") } } }
                        Door.NUMBER -> { head(if (claim) "Protect your khata" else "Your mobile number", if (claim) "Your records are safe on this phone. Add a login, so only you can open them." else "It names your account on this phone.")
                            Entry("Mobile number", vm.phone, { vm.phone = it.take(14); vm.problem = null }, number = true, hint = if (Otp.service.ready) "We will send a code by SMS" else "No SMS is sent. This version cannot check that the number is yours.", error = vm.phone.filter(Char::isDigit).length >= 10 && Accounts.number(vm.phone) == null)
                            Problem(vm.problem); Main("Continue", enabled = Accounts.number(vm.phone) != null && !vm.busy) { vm.act { val n = Accounts.number(vm.phone)!!; val old = book.all.firstOrNull { it.phone == n }
                                if (old != null) { vm.who = old; vm.forgot = false; vm.go(Door.PIN) } else if (Otp.service.ready) { Otp.service.send(n); vm.go(Door.CODE) } else if (claim && Gate.hasPhoneLock(a) && !Gate.phoneLock(a, tr("Protect your khata"), tr("Confirm it is you"))) error("The phone's lock was not confirmed.") else vm.go(if (claim) Door.DETAILS else Door.ROLE) } }
                            Demo(a); HaveFile(vm) }
                        Door.BRING -> { head("Open a Gaddi file", "A backup of your khata, or the file your owner sent you."); Bring(vm, a, book) }
                        Door.CODE -> { head("Enter the code", "Sent to +91 ${vm.phone}"); Entry("Code from the SMS", vm.code, { vm.code = it.filter(Char::isDigit).take(6) }, number = true); Problem(vm.problem)
                            Main("Check the code", enabled = vm.code.length == 6 && !vm.busy) { vm.act { if (Otp.service.confirm(Accounts.number(vm.phone)!!, vm.code)) { vm.verified = true; vm.go(if (claim) Door.DETAILS else Door.ROLE) } else error("That code is not right. Check the SMS and try again.") } }; TextButton({ vm.act { Otp.service.send(Accounts.number(vm.phone)!!) } }) { Text("Send it again") } }
                        Door.ROLE -> { head("What do you do in the mandi?", "Gaddi fits itself to your work. You can change this later in Settings."); RoleCards(vm.trade) { vm.trade = it }; Main("Continue", enabled = vm.trade.isNotEmpty()) { vm.go(Door.DETAILS) } }
                        Door.DETAILS -> { head("About you"); Entry("Your name", vm.name, { vm.name = it }); if (!claim) { Entry("Business name", vm.business, { vm.business = it }) }; Problem(vm.problem); Main("Continue", enabled = vm.name.isNotBlank() && (claim || vm.business.isNotBlank())) { vm.go(Door.NEW_PIN) } }
                        Door.NEW_PIN -> { head(if (vm.forgot) "Choose a new PIN" else "Choose a Gaddi PIN", "Six digits. You use it to open Gaddi and to approve payments. Do not use your UPI PIN."); Pin(vm.pin, vm.shake, null, 0, vm.problem, vm.busy, null) { p -> vm.pin = p; vm.problem = null; if (p.length == Accounts.PIN) { val w = Accounts.weak(p); if (w != null) { vm.pin = ""; vm.shake++; vm.problem = w } else { vm.first = p; vm.at = Door.AGAIN; vm.pin = "" } } } }
                        Door.AGAIN -> { head("Enter it once more"); Pin(vm.pin, vm.shake, null, 0, vm.problem, vm.busy, null) { p -> vm.pin = p; vm.problem = null; if (p.length == Accounts.PIN) { if (p != vm.first) { vm.shake++; vm.go(Door.NEW_PIN); vm.problem = "The two PINs were different. Choose one again." } else vm.act {
                            if (vm.forgot) { book.setPin(who!!.id, p, true); enterAfter(vm, a, book, who.id) } else { val x = book.create(vm.phone, vm.name, vm.business, vm.trade, p, if (claim) Accounts.OLD else null, verified = vm.verified); vm.who = x; vm.first = ""; book.signIn(x.id); vm.at = Door.TASTE; vm.pin = "" } } } } }
                        Door.TASTE -> { head("How should Gaddi speak to you?", "You can change this any time in Settings."); Taste(a, vm.name); Main("Open my khata") { enter(vm.who!!) } }
                    }
                }
            }
        }
    }
}
private suspend fun enterAfter(vm: EntranceVm, a: MainActivity, book: Accounts, id: String) { vm.opened = true; kotlinx.coroutines.delay(420); book.signIn(id); Mode.setPractice(a, false); a.entered() }

@Composable private fun HaveFile(vm: EntranceVm) = TextButton({ vm.go(Door.BRING) }, Modifier.fillMaxWidth()) { Text("I have a Gaddi file") }

@Composable private fun Demo(a: MainActivity) { Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { HorizontalDivider(Modifier.weight(1f), color = Ink.Line); Soft("or", Modifier.padding(horizontal = 12.dp)); HorizontalDivider(Modifier.weight(1f), color = Ink.Line) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("Trader demo", Modifier.weight(1f), icon = R.drawable.ic_storefront) { a.demo(true) }; Second("Broker demo", Modifier.weight(1f), icon = R.drawable.ic_handshake) { a.demo(true, true) } }; Soft("Made-up names and figures, kept apart from any real khata.", Modifier.fillMaxWidth()) }

/** Crossing threads, barely there, so the navy reads as cloth and not as a flat fill. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.weave() { val g = 26.dp.toPx(); var x = -size.height; while (x < size.width) { drawLine(Ink.Thread.copy(alpha = .05f), Offset(x, 0f), Offset(x + size.height, size.height), 1.dp.toPx()); drawLine(Ink.Thread.copy(alpha = .05f), Offset(x + size.height, 0f), Offset(x, size.height), 1.dp.toPx()); x += g } }

@Composable fun Face(name: String, size: Int = 46) = Box(Modifier.size(size.dp).background(Ink.Navy, RoundedCornerShape((size * .32f).dp)).semantics { hideFromAccessibility() }, Alignment.Center) { androidx.compose.material3.Text(name.trim().take(1).uppercase(), color = Ink.Thread, style = MaterialTheme.typography.titleLarge) }

/** Six marks and a keypad of its own, so no keyboard app ever sees the PIN. */
@Composable fun Pin(value: String, shake: Int, title: String?, wait: Long, problem: String?, busy: Boolean, finger: (() -> Unit)?, dark: Boolean = false, onChange: (String) -> Unit) {
    val buzz = rememberBuzz(); val x = remember { Animatable(0f) }; LaunchedEffect(shake) { if (shake > 0) { buzz(Buzz.STOP); for (d in listOf(14f, -12f, 8f, -5f, 0f)) x.animateTo(d, tween(55)) } }
    val ink = if (dark) Color.White else Ink.Text; val off = busy || wait > 0
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title != null) Text(title, color = ink, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.graphicsLayer { translationX = x.value * density }.semantics(mergeDescendants = true) { contentDescription = tr("${value.length} of ${Accounts.PIN} digits entered"); liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp)) {
            repeat(Accounts.PIN) { i -> val k by animateFloatAsState(if (i < value.length) 1f else 0f, spring(.5f, 700f), label = "dot"); Canvas(Modifier.size(18.dp)) { drawCircle(if (dark) Ink.Mist else Ink.Soft, style = androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx()), alpha = .6f); if (k > 0) drawCircle(if (dark) Ink.Thread else Ink.Navy, radius = size.minDimension / 2 * k) } } }
        Box(Modifier.heightIn(min = 24.dp), Alignment.Center) { if (wait > 0) Text("Too many tries. Wait ${if (wait >= 60) "${(wait + 59) / 60} min" else "$wait sec"}.", color = if (dark) Ink.Thread else Ink.Block, style = MaterialTheme.typography.titleSmall) else if (problem != null) Text(problem, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = if (dark) Ink.Thread else Ink.Block, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) else if (busy) LinearProgressIndicator(Modifier.width(120.dp), color = Ink.Gold, trackColor = Ink.Wash) }
        Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (r in listOf("123", "456", "789", "f0<")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { r.forEach { ch ->
            val on = !off && (ch != 'f' || finger != null); val say = when (ch) { 'f' -> "Use fingerprint"; '<' -> "Delete"; else -> "$ch" }
            Box(Modifier.weight(1f).height(58.dp).let { m -> if (ch == 'f' && finger == null) m else m.tap(say, RoundedCornerShape(18.dp)) { if (on) { buzz(Buzz.TICK); when (ch) { 'f' -> finger!!(); '<' -> onChange(value.dropLast(1)); else -> if (value.length < Accounts.PIN) onChange(value + ch) } } }.background(if (dark) Color.White.copy(alpha = .08f) else if (ch.isDigit()) Ink.Card else Color.Transparent, RoundedCornerShape(18.dp)).semantics { contentDescription = tr(say) } }, Alignment.Center) {
                when (ch) { 'f' -> if (finger != null) Ico(R.drawable.ic_fingerprint, null, if (dark) Ink.Thread else Ink.Navy, 30); '<' -> Ico(R.drawable.ic_backspace, null, if (dark) Ink.Mist else Ink.Soft, 26); else -> androidx.compose.material3.Text("$ch", color = ink.copy(alpha = if (off) .4f else 1f), style = AmountStyle) } } } } }
    }
}

/** Shown over any screen when an owner must confirm. It says exactly what is being confirmed. */
@Composable fun GateDialog(a: MainActivity) { val q = Gate.ask ?: return; val scope = rememberCoroutineScope(); val demo = Mode.isPractice(a)
    var pin by remember(q) { mutableStateOf("") }; var shake by remember(q) { mutableIntStateOf(0) }; var msg by remember(q) { mutableStateOf<String?>(null) }; var wait by remember(q) { mutableLongStateOf(0) }; var busy by remember(q) { mutableStateOf(false) }
    LaunchedEffect(wait) { if (wait > 0) { kotlinx.coroutines.delay(1000); wait-- } }
    Dialog({ q.answer.complete(false) }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.padding(16.dp).widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Ink.Navy).drawBehind { weave() }.verticalScroll(rememberScrollState()).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(q.title, Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center); Text(q.sub, color = Ink.Mist, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if (demo) Text("Demo data. The demo PIN is ${Gate.DEMO_PIN}.", color = Ink.Thread, style = MaterialTheme.typography.titleSmall)
            Pin(pin, shake, if (demo) null else "Enter your Gaddi PIN", wait, msg, busy, null, dark = true) { p -> pin = p; msg = null; if (p.length == Accounts.PIN) { busy = true; scope.launch { when (val r = Gate.check(a, p)) { SignIn.Ok -> q.answer.complete(true); is SignIn.Wrong -> { msg = if (r.left in 1..2) "Wrong PIN. ${r.left} ${if (r.left == 1) "try" else "tries"} left." else "Wrong PIN. Try again."; shake++ }; is SignIn.Wait -> { wait = r.seconds; shake++ } }; pin = ""; busy = false } } }
            TextButton({ q.answer.complete(false) }) { Text("Cancel", color = Ink.Mist) }
        }
    }
}

/** Display language and greeting. The greeting is offered as plain phrases; none is picked for anyone. */
@Composable fun Taste(a: MainActivity, name: String) {
    var greet by remember { mutableStateOf(greetOf(a)) }; var own by remember { mutableStateOf(Mode.choice(a, "own").orEmpty()) }
    Text("Screen language", style = MaterialTheme.typography.titleMedium); Chips(Show.entries, Lang.now, { it.label }) { Mode.choose(a, "lang", it.name); Lang.use(a, it) }
    Text("Greeting", style = MaterialTheme.typography.titleMedium)
    Greet.line(greet, own, name, LocalTime.now().hour, Lang.now).let { l -> Box(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(16.dp)).padding(16.dp)) { AnimatedContent(l, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()).togetherWith(fadeOut(tween(90))) }, label = "hello") { androidx.compose.material3.Text(it ?: "—", color = Color.White, style = MaterialTheme.typography.headlineMedium) } } }
    Chips(Greet.entries, greet, { it.label(Lang.now) }) { greet = it; Mode.choose(a, "greet", it.name); Mode.choose(a, "met", null) }
    if (greet == Greet.OWN) Entry("Your greeting", own, { own = it.take(30); Mode.choose(a, "own", own) })
    Soft("Only what you choose here is used. Gaddi never guesses a greeting from a name or a language.")
}
fun greetOf(a: android.content.Context) = Mode.choice(a, "greet")?.let { v -> Greet.entries.firstOrNull { it.name == v } } ?: Greet.DAY
