package com.axiom.gaddi.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axiom.gaddi.R
import com.axiom.gaddi.Shared
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.*
import com.axiom.gaddi.rules.*
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@HiltViewModel class HomeVm @Inject constructor(val repo: Repo, ops: Ops) : BaseVm() {
    val business = repo.dao.business(); val parties = repo.dao.parties(); val inbox = repo.dao.inbox(); val bills = repo.billViews(); val claims = repo.dao.allOpenClaims(); val deals = repo.dao.deals().map { it.slips() }; val ledger = repo.dao.allLedger(); val dues = ops.dues(); val stock = ops.stock()
    val toDeliver = combine(repo.dao.deals(), repo.dao.events()) { d, e -> val at = e.groupBy({ it.dealId }, { it.step }); d.slips().filter { it.deal.kind != DealKind.PURCHASE && DealStep.DELIVERED !in at[it.deal.id].orEmpty() }.map { it to (at[it.deal.id].orEmpty().filter { s -> s < DealStep.DELIVERED }.maxOrNull()?.label ?: "Deal made") }.asReversed() }
    val moving = toDeliver.map { it.size }; val unsettled = ops.unsettled(); val matches = ops.matches(); val log = repo.dao.audit()
}
val InboxItem.icon get() = if (audio != null && text.isBlank()) R.drawable.ic_play_arrow else when (kind) { InboxKind.ORDER -> R.drawable.ic_shopping_cart; InboxKind.PRICE_LIST -> R.drawable.ic_trending_down; InboxKind.BILL -> R.drawable.ic_receipt_long; InboxKind.ACCOUNT_CHANGE -> R.drawable.ic_warning; InboxKind.OTHER -> R.drawable.ic_forum }
internal val InboxItem.line get() = text.lines().firstOrNull { it.isNotBlank() }?.take(80)?.replace(Regex("\\d{5,}(?=\\d{4})"), "••") ?: if (audio != null) "Not written down yet" else "Photo"
internal val InboxItem.title get() = if (audio != null && text.isBlank()) "Voice note" else kind.label

internal data class Todo(val title: String, val sub: String, val icon: Int, val tint: Color, val to: String, val look: Look? = null)

/** Things about the khata itself, for the owner only: what a munim wrote, and a backup that is due. */
internal fun nudges(a: com.axiom.gaddi.MainActivity, log: List<AuditEntry>, used: Boolean): List<Todo> = if (a.staff) emptyList() else { val new = unseen(a, log); val less = new.count { lowers(it.text) }
    listOfNotNull(if (new.isEmpty()) null else Todo("Look over the munim's work", if (less > 0) "${new.size} new, $less lower what someone owes" else "${new.size} new", R.drawable.ic_group, if (less > 0) Ink.Warn else Ink.Navy, "munim"), if (used && backupDue(a)) Todo("Back up your khata", backupLine(a), R.drawable.ic_backup, Ink.Warn, "backup") else null) }

@Composable fun Aaj(open: (String) -> Unit) {
    val vm: HomeVm = hiltViewModel()
    val b by vm.business.collectAsStateWithLifecycle(null); val parties by vm.parties.collectAsStateWithLifecycle(null); val inbox by vm.inbox.collectAsStateWithLifecycle(emptyList()); val ledger by vm.ledger.collectAsStateWithLifecycle(emptyList()); val dues by vm.dues.collectAsStateWithLifecycle(emptyList()); val stock by vm.stock.collectAsStateWithLifecycle(emptyList())
    val bills by vm.bills.collectAsStateWithLifecycle(emptyList()); val claims by vm.claims.collectAsStateWithLifecycle(emptyList()); val deals by vm.deals.collectAsStateWithLifecycle(emptyList())
    val people = parties ?: return Loading(); val get = people.sumOf { it.balancePaise.coerceAtLeast(0) }; val pay = -people.sumOf { it.balancePaise.coerceAtMost(0) }
    val a = LocalActivity.current; val name = Mode.account(a)?.name ?: b?.owner.orEmpty(); val hello = remember(Lang.now, name) { hello(a, name) }; val day = remember(deals, ledger) { beads(deals, ledger) }; val t = remember(deals, ledger) { Ops.today(deals, ledger) }
    val moving by vm.moving.collectAsStateWithLifecycle(0); val log by vm.log.collectAsStateWithLifecycle(emptyList()); val both = LocalBoth.current; val wait by vm.unsettled.collectAsStateWithLifecycle(emptyList()); val matches by vm.matches.collectAsStateWithLifecycle(emptyList())
    Page(hello ?: "Aaj", color = Ink.Navy, hero = {
        Soft(listOf(b?.name.orEmpty(), today().format(dates("EEEE d MMMM"))).filter { it.isNotEmpty() }.joinToString(", "), color = Ink.Mist); Spacer(Modifier.height(4.dp)); Tarazu(get, pay)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).tap("Open payments to collect") { open("dues") }, horizontalAlignment = Alignment.CenterHorizontally) { Soft("You will get", color = Ink.Mist); Rolling(get, AmountStyle, Ink.Mint) }
            Column(Modifier.weight(1f).tap("Open bills") { open("bills") }, horizontalAlignment = Alignment.CenterHorizontally) { Soft("You will pay", color = Ink.Mist); Rolling(pay, AmountStyle, Color.White) }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().tap(shape = RoundedCornerShape(18.dp)) { open("order?kind=SALE") }.clip(RoundedCornerShape(18.dp)).background(Ink.Thread).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Ink.Navy, CircleShape), Alignment.Center) { Ico(R.drawable.ic_mic, null, Ink.Thread) }
            Column(Modifier.weight(1f)) { Text("Boli se Deal Slip", color = Ink.Navy, style = MaterialTheme.typography.titleLarge); Text("Speak an order and watch the slip fill in", color = Ink.Navy, style = MaterialTheme.typography.bodySmall) }
        }
        if (both) Row(Modifier.fillMaxWidth().padding(top = 8.dp).tap(shape = RoundedCornerShape(18.dp)) { open("order?kind=SAUDA") }.background(Color.White.copy(alpha = .12f)).padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Ico(R.drawable.ic_handshake, null, Ink.Thread); Column(Modifier.weight(1f)) { Text("Boli se Sauda", color = Color.White, style = MaterialTheme.typography.titleMedium); Soft("Say the seller, buyer, goods and rate", color = Ink.Mist) } }
    }) {
        val live = bills.filter { it.bill.status in listOf(BillStatus.OPEN, BillStatus.APPROVED, BillStatus.HANDED_OFF) }.sortedByDescending { it.verdict.decision }; val fresh = inbox.filter { it.status == InboxStatus.NEW }
        val need = stock.filter { it.need.buyGrams > 0 }; val ask = dues.filter { it.next != null }; val low = stock.filter { it.low && it.need.buyGrams == 0L }
        val (alarm, mail) = fresh.map { i -> i to Todo(i.title, i.line, i.icon, if (i.kind == InboxKind.ACCOUNT_CHANGE) Ink.Hold else Ink.Navy, "item/${i.id}") }.partition { it.first.kind == InboxKind.ACCOUNT_CHANGE }
        val todo = claims.map { k -> Todo(people.firstOrNull { it.party.id == k.partyId }?.party?.name ?: "Supplier", "Asked to be paid on ${BillRule.mask(k.accountNo)}", R.drawable.ic_warning, Ink.Hold, "verify/${k.id}", Decision.HOLD.look) } +
            live.take(5).map { v -> Todo(v.supplier?.name ?: "Unknown supplier", "Bill ${v.bill.billNo}, ${Money.format(v.bill.amountPaise)}", R.drawable.ic_receipt_long, if (v.showVerdict) v.verdict.decision.look.color else Ink.Navy, "bill/${v.bill.id}", if (v.showVerdict) v.verdict.decision.look else Look(v.bill.status.label, Ink.Navy, R.drawable.ic_check)) } + alarm.map { it.second } +
            people.filter { p -> p.party.creditLimitPaise?.let { p.balancePaise > it } == true }.map { p -> Todo(p.party.name, "Owes ${Money.format(p.balancePaise)}, limit ${Money.format(p.party.creditLimitPaise!!)}", R.drawable.ic_person, Ink.Warn, "party/${p.party.id}", Decision.WARN.look) } + mail.take(5).map { it.second } +
            (if (!both) emptyList() else wait.filter { (it.deal.dueDay ?: Long.MAX_VALUE) < today().toEpochDay() }.take(3).map { d -> Todo("${d.partyName} has not paid ${d.sellerName}", "${d.deal.slipNo}, ${Money.format(d.deal.amountPaise)}, ${dayWord(d.deal.dueDay!!)}", R.drawable.ic_event, Ink.Warn, "deal/${d.deal.id}", Look("LATE", Ink.Warn, R.drawable.ic_warning)) } +
                matches.filter { it.sellers.isNotEmpty() }.take(2).map { m -> Todo("${m.buyer} wants ${m.item.name}", "Best seller today: ${m.sellers[0].first.quote.name}", R.drawable.ic_handshake, Ink.Navy, "match") }) + nudges(a, log, deals.isNotEmpty()) +
            listOfNotNull(if (ask.isNotEmpty()) Todo(if (ask.size == 1) "Remind ${ask[0].party.name}" else "Remind ${ask.size} buyers", "${Money.format(ask.sumOf { it.totalPaise })} to collect", R.drawable.ic_notifications, Ink.Navy, "dues") else null,
                if (need.isNotEmpty()) Todo("Aaj kya kharidna hai", need.joinToString(", ") { "${it.item.name} ${Ops.weight(it.need.buyGrams)}" }, R.drawable.ic_shopping_cart, Ink.Navy, "stock") else null,
                if (low.isNotEmpty()) Todo("Stock is low", low.joinToString(", ") { it.item.name }, R.drawable.ic_inventory_2, Ink.Warn, "stock") else null)
        Heading("Needs you")
        if (todo.isEmpty()) Panel { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Column { Text("Nothing waiting", style = MaterialTheme.typography.titleMedium); Soft("New messages, bills and dues will show here.") } } }
        else Ledger(todo) { t -> Line(t.title, t.sub, icon = t.icon, tint = t.tint, trailing = { if (t.look != null) StatusChip(t.look) else Ico(R.drawable.ic_chevron_right, null, Ink.Soft) }, onClick = { open(t.to) }) }
        Heading("Aaj ki dori", end = "Reports") { open("reports") }
        Panel { Row { Column(Modifier.weight(1f)) { Soft("Money in"); Rolling(t.inPaise, MaterialTheme.typography.titleLarge, Ink.Pay) }; Column(Modifier.weight(1f)) { Soft("Money out"); Rolling(t.outPaise, MaterialTheme.typography.titleLarge, Ink.Text) }; Column(Modifier.weight(1f)) { Soft("Sold"); Rolling(t.salesPaise, MaterialTheme.typography.titleLarge, Ink.Text) } }
            DayThread(day, java.time.LocalTime.now(), open); if (day.isEmpty()) Soft("The thread is waiting for your first deal or payment today.") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { @Composable fun tile(n: Int, word: String, icon: Int, to: String) = Column(Modifier.weight(1f).tap(word, RoundedCornerShape(16.dp)) { open(to) }.background(Ink.Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Ico(icon, null, Ink.Gold, 22); AnimatedContent(n, label = "n") { androidx.compose.material3.Text("$it", style = MaterialTheme.typography.headlineMedium) }; Soft(word) }
            tile(live.size, if (live.size == 1) "bill to decide" else "bills to decide", R.drawable.ic_receipt_long, "bills"); tile(moving, if (moving == 1) "deal to deliver" else "deals to deliver", R.drawable.ic_local_shipping, "moving"); tile(dues.size, if (dues.size == 1) "buyer owes" else "buyers owe", R.drawable.ic_account_balance_wallet, "dues") }
        if (deals.isNotEmpty()) { Heading("Recent deals"); Ledger(deals.take(5)) { d -> Line(d.partyName, "${d.deal.slipNo}, ${d.itemName}", Money.format(d.deal.amountPaise), onClick = { open("deal/${d.deal.id}") }) } }
    }
}

/** The greeting shows on arriving, once in a part of the day. Later visits go straight to business. */
internal fun hello(a: com.axiom.gaddi.MainActivity, name: String): String? { val now = System.currentTimeMillis(); val last = Mode.choice(a, "met")?.toLongOrNull() ?: 0L
    if (greeted == null && !Greet.due(last, now)) return null; if (greeted == null) { greeted = now; Mode.choose(a, "met", "$now") }
    return Greet.line(greetOf(a), Mode.choice(a, "own").orEmpty(), name, java.time.LocalTime.now().hour, Lang.now) }
private var greeted: Long? = null
internal fun beads(deals: List<DealRow>, ledger: List<LedgerEntry>): List<Bead> { val t = today()
    return (deals.filter { it.deal.createdAt.toDay() == t }.map { Bead(it.deal.createdAt, it.deal.amountPaise, when (it.deal.kind) { DealKind.SALE -> "Sold to ${it.partyName}"; DealKind.PURCHASE -> "Bought from ${it.partyName}"; DealKind.SAUDA -> "${it.sellerName} to ${it.partyName}" }, 0, if (it.deal.kind == DealKind.SALE) Ink.Navy else Ink.Gold, "deal/${it.deal.id}") } +
        ledger.filter { it.at.toDay() == t && (it.note.startsWith("Money") || it.note.startsWith("Paid bill")) }.map { l -> val inn = l.amountPaise < 0; Bead(l.at, kotlin.math.abs(l.amountPaise), l.note, if (inn) 1 else -1, if (inn) Ink.Pay else Ink.Soft, "party/${l.partyId}") }).sortedBy { it.at } }

/** Sales that are not delivered yet, oldest first. */
@Composable fun Moving(open: (String) -> Unit, back: () -> Unit) { val vm: HomeVm = hiltViewModel(); val rows by vm.toDeliver.collectAsStateWithLifecycle(null); val list = rows ?: return Loading()
    Page("To deliver", back) { if (list.isEmpty()) Empty(R.drawable.ic_local_shipping, "Nothing to deliver", "Every sale you made has been marked delivered.") else Ledger(list) { (d, step) -> Line(d.partyName, "${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label} ${d.itemName}" + (d.deal.deliverDay?.let { "\n${dayWord(it)}" } ?: ""), icon = R.drawable.ic_local_shipping, tint = if ((d.deal.deliverDay ?: Long.MAX_VALUE) < today().toEpochDay()) Ink.Warn else Ink.Navy, trailing = { Soft(step) }, onClick = { open("deal/${d.deal.id}") }) } } }

@Composable fun Inbox(open: (String) -> Unit, capture: () -> Unit) {
    val vm: HomeVm = hiltViewModel(); val all by vm.inbox.collectAsStateWithLifecycle(null); var tab by remember { mutableStateOf(InboxStatus.NEW) }
    val rows = all ?: return Loading(); val shown = rows.filter { it.status == tab }
    LazyPage("Inbox") {
        item { Chips(InboxStatus.entries, tab, { s -> "${s.label} ${rows.count { it.status == s }}" }) { tab = it }; Spacer(Modifier.height(8.dp)) }
        if (shown.isEmpty()) item { Empty(R.drawable.ic_inbox, if (tab == InboxStatus.NEW) "All caught up" else "Nothing done yet", "Share a message, voice note, bill photo or PDF to Gaddi from WhatsApp, or capture one here.", "Capture", capture) }
        items(shown, key = { it.id }) { i -> Column(Modifier.animateItem()) { Line(i.title, i.line, icon = i.icon, tint = if (i.kind == InboxKind.ACCOUNT_CHANGE) Ink.Hold else Ink.Navy, trailing = { Soft(i.createdAt.toDay().format(dates("d MMM"))) }, onClick = { open("item/${i.id}") }); HorizontalDivider(color = Ink.Line) } }
    }
}

/** Decoded off the main thread; null while loading or if the photo is gone. */
@Composable fun rememberPhoto(path: String?): ImageBitmap? = produceState<ImageBitmap?>(null, path) { value = path?.let { p -> withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(p, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() } } }.value
@Composable fun Original(text: String, photo: String?, used: Set<String> = emptySet()) {
    var words by remember { mutableStateOf(false) }; val img = rememberPhoto(photo); val scan = remember(photo) { Papers.scanOf(photo) }
    if (img != null) { ScanView(img, scan, used); if (scan != null && used.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Key(Ink.Gold, "Used below"); Key(Ink.Soft, "Also read") } }
    if (text.isBlank()) Panel(edge = Ink.Warn) { Text("No words could be read from this photo. Enter the details yourself.") }
    else if (img == null) Panel { Text(text) } else if (words) Panel(onClick = { words = false }) { Soft("Everything that was read"); Text(text, style = MaterialTheme.typography.bodySmall) } else TextButton({ words = true }) { Text("Show every word that was read") }
}

@Composable fun InboxDetail(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: HomeVm = hiltViewModel(); val all by vm.inbox.collectAsStateWithLifecycle(null)
    val i = (all ?: return Loading()).firstOrNull { it.id == id } ?: return Page("Message", back) { Empty(R.drawable.ic_inbox, "Not found", "This message is no longer here.") }
    val mute = i.audio != null && i.text.isBlank(); val broker = LocalBroker.current; val kind = outKind()
    Page(i.title, back, bottom = if (mute) null else { {
        Problem(vm.problem)
        if (i.status == InboxStatus.DONE) Soft("This is done. The message stays here for your record.") else when (i.kind) {
            InboxKind.ORDER -> { Main(if (broker) "Make the sauda" else "Make deal slip") { open("order?kind=$kind&inbox=$id") }; if (!broker) Second("Reply with a rate first", icon = R.drawable.ic_forum) { open("reply?inbox=$id") } }
            InboxKind.PRICE_LIST -> Main("Read the rates") { open("prices?inbox=$id") }
            InboxKind.BILL -> if (broker) Main("Mark as done", enabled = !vm.busy) { vm.act { vm.repo.inboxDone(id); back() } } else Main("Check this bill") { open("billedit?inbox=$id") }
            InboxKind.ACCOUNT_CHANGE -> Main("Hold and verify", color = Ink.Hold, icon = R.drawable.ic_pause_circle) { open("claim?inbox=$id") }
            InboxKind.OTHER -> Main("Mark as done", enabled = !vm.busy) { vm.act { vm.repo.inboxDone(id); back() } }
        }
    } }) {
        i.audio?.let { VoiceCard(it, mute) { t -> vm.act { vm.repo.setWords(id, t) } }; if (mute) Problem(vm.problem) }
        if (!mute) Original(i.text, i.photo); Soft("${i.source}, ${i.createdAt.toDay().format(dayFormat)}")
        if (i.kind == InboxKind.ACCOUNT_CHANGE) Panel(edge = Ink.Hold) { StatusChip(Decision.HOLD.look); Text("This message asks you to pay a different account. Do not trust it until you have called the number you already saved.") }
        if (i.status == InboxStatus.NEW && !mute) { Heading("What is this?"); Chips(InboxKind.entries, i.kind, { it.label }) { k -> vm.act { vm.repo.setKind(id, k) } } }
    }
}

/** Plays the note. The phone's speech service writes it down where the phone can; otherwise the owner types what they hear. */
@Composable private fun VoiceCard(path: String, ask: Boolean, words: (String) -> Unit) {
    val c = LocalContext.current; val player = remember { NotePlayer() }; val voice = remember { Voice(c) }; DisposableEffect(Unit) { onDispose { player.stop(); voice.close() } }
    var lang by remember { mutableStateOf(spoken(c)) }; var text by remember { mutableStateOf("") }; var go by remember { mutableStateOf(false) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go = true else voice.problem = "The phone's speech service needs the microphone permission, even for a saved note." }
    LaunchedEffect(go) { if (go) { go = false; runCatching { VoiceNote.pcm(c, File(path)) }.onSuccess { f -> voice.start(lang, f) { text = it } }.onFailure { voice.problem = "That voice note could not be opened." } } }
    Panel { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(56.dp).tap(shape = CircleShape) { player.toggle(path) }.clip(CircleShape).background(Ink.Navy), Alignment.Center) { Ico(if (player.playing) R.drawable.ic_stop else R.drawable.ic_play_arrow, if (player.playing) "Stop" else "Play", Ink.Thread, 30) }
        Column { Text("Voice note", style = MaterialTheme.typography.titleMedium); Soft(if (player.playing) "Playing" else "Tap to listen") }
    } }
    if (ask) {
        if (VoiceNote.canRead && voice.available) { Chips(Tongue.entries, lang, { it.label }) { lang = it; Mode.choose(c, "voice", it.name) }; Second(if (voice.listening) "Writing it down…" else "Write it down for me", enabled = !voice.listening, icon = R.drawable.ic_edit_note) { if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) go = true else mic.launch(Manifest.permission.RECORD_AUDIO) } }
        else Soft("This phone cannot write down voice notes by itself. Listen and type the order.")
        Problem(voice.problem); Entry("What does it say?", voice.partial.takeIf { voice.listening } ?: text, { text = it }, lines = 3); Main("Use these words", enabled = text.isNotBlank()) { words(text) }
    }
}

@HiltViewModel class CaptureVm @Inject constructor(private val repo: Repo) : BaseVm() {
    fun shared(c: Context, s: Shared, go: (String) -> Unit) = act {
        val ids = if (s.files.isEmpty()) listOf(repo.receive(requireNotNull(s.text?.takeIf { it.isNotBlank() }) { "There was nothing to read in that share" }, "Shared"))
            else s.files.map { u -> if (s.audio) repo.receive("", "Shared voice note", as_ = InboxKind.ORDER, audio = VoiceNote.import(c, u).path) else photo(c, Papers.import(c, u), "Shared", null) }
        go(if (ids.size == 1) "item/${ids[0]}" else "inbox")
    }
    fun text(t: String, source: String, done: (String) -> Unit) = act { done(repo.receive(t, source)) }
    fun picked(c: Context, uri: Uri, kind: InboxKind, done: (String) -> Unit) = act { done(photo(c, Papers.import(c, uri), "Photo", kind)) }
    fun shot(c: Context, f: File, kind: InboxKind, done: (String) -> Unit) = act { Papers.tidy(f); done(photo(c, f, "Camera", kind)) }
    private suspend fun photo(c: Context, f: File, source: String, kind: InboxKind?): String {
        val text = Papers.read(f); return repo.receive(text, source, f.path, kind ?: repo.classify(text, true).takeIf { it != InboxKind.OTHER && it != InboxKind.ORDER } ?: InboxKind.BILL)
    }
}

@Composable fun CaptureSheet(vm: CaptureVm, close: () -> Unit, go: (String) -> Unit) {
    val broker = LocalBroker.current; val both = LocalBoth.current; val kind = outKind(); val c = LocalContext.current; var typing by remember { mutableStateOf(false) }; var text by remember { mutableStateOf("") }; var parchi by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.picked(c, uri, if (parchi) InboxKind.ORDER else InboxKind.BILL) { go(if (parchi) "order?kind=$kind&inbox=$it" else "billedit?inbox=$it") } }
    fun choose(p: Boolean) { parchi = p; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Sheet(if (typing) "Speak or type it" else "Capture", close) {
        if (typing) {
            Column(Modifier.fillMaxWidth().background(Ink.Navy, RoundedCornerShape(22.dp)).padding(16.dp)) { CompositionLocalProvider(LocalContentColor provides Color.White) { SpeakPanel("“Trader B ka bill number 101, total 27,450 rupaye”") { t, _ -> text = t } } }
            Entry("Or type or paste it", text, { text = it }, lines = 4, hint = "An order, a price list, a bill or a new-account message")
            Main("Read it", enabled = text.isNotBlank() && !vm.busy) { vm.text(text, "Spoken or typed") { go("item/$it") } }
        } else {
            Row(Modifier.fillMaxWidth().tap { go("order?kind=$kind") }.clip(RoundedCornerShape(18.dp)).background(Ink.Navy).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Ico(R.drawable.ic_mic, null, Ink.Thread, 32); Column { Text(if (broker) "Speak a sauda" else "Speak a deal", color = Color.White, style = MaterialTheme.typography.titleLarge); Soft(if (broker) "Boli se Sauda" else "Boli se Deal Slip", color = Color(0xFFD5DBE8)) } }
            if (both) Row(Modifier.fillMaxWidth().tap { go("order?kind=SAUDA") }.clip(RoundedCornerShape(18.dp)).background(Ink.Navy).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Ico(R.drawable.ic_handshake, null, Ink.Thread, 32); Column { Text("Speak a sauda", color = Color.White, style = MaterialTheme.typography.titleLarge); Soft("Boli se Sauda", color = Color(0xFFD5DBE8)) } }
            if (!broker) Row(Modifier.fillMaxWidth().tap { go("camera") }.clip(RoundedCornerShape(18.dp)).background(Ink.Card).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Ico(R.drawable.ic_document_scanner, null, Ink.Gold, 32); Column { Text("Scan a bill", style = MaterialTheme.typography.titleLarge); Soft("Gaddi checks it before you pay") } }
            Ledger(listOfNotNull<Pair<Triple<String, String, Int>, () -> Unit>>(
                Triple("Scan a parchi", "A written order becomes a deal slip", R.drawable.ic_photo_camera) to { go("camera?parchi=1") }, if (broker) null else (Triple("Choose a bill photo", "From this phone", R.drawable.ic_image) to { choose(false) }),
                Triple("Choose a parchi photo", "From this phone", R.drawable.ic_image) to { choose(true) }, Triple("Speak or type anything", if (broker) "An order or a price list" else "A bill, order, price list or account change", R.drawable.ic_edit_note) to { typing = true })) { (t, f) -> Line(t.first, t.second, icon = t.third, onClick = f) }
        }
    }
}

/** The frame closes in on the words the camera really sees. With no text in view it stays wide and says so. */
@Composable fun Camera(vm: CaptureVm, parchi: Boolean, done: (String) -> Unit, back: () -> Unit) {
    val c = LocalContext.current; val owner = LocalLifecycleOwner.current; val has = remember { c.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }; val title = if (parchi) "Scan parchi" else "Scan bill"
    var ok by remember { mutableStateOf(ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }; var failed by remember { mutableStateOf<String?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it; if (!it) failed = "Camera is off for Gaddi. Turn it on in phone settings, or choose a photo instead." }
    LaunchedEffect(Unit) { if (has && !ok) ask.launch(Manifest.permission.CAMERA) }
    if (!has || !ok) return Page(title, back) { Empty(R.drawable.ic_photo_camera, "Camera not ready", failed ?: if (has) "Allow the camera to scan." else "This phone has no camera. Choose a photo instead.", if (has) "Allow camera" else null) { ask.launch(Manifest.permission.CAMERA) } }
    val cam = remember { LifecycleCameraController(c).apply { setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS); imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY } }
    var seen by remember { mutableStateOf<List<Rect>>(emptyList()) }; val reader = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }; val main = ContextCompat.getMainExecutor(c)
    DisposableEffect(owner) {
        cam.setImageAnalysisAnalyzer(main, MlKitAnalyzer(listOf(reader), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED, main) { r -> seen = r.getValue(reader)?.textBlocks?.flatMap { it.lines }?.mapNotNull { it.boundingBox }?.map { Rect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }.orEmpty() })
        runCatching { cam.bindToLifecycle(owner) }.onFailure { failed = "The camera could not start." }; onDispose { cam.clearImageAnalysisAnalyzer(); cam.unbind(); reader.close() }
    }
    Top(Ink.Deep)
    Column(Modifier.fillMaxSize().background(Ink.Deep)) {
        Row(verticalAlignment = Alignment.CenterVertically) { IconButton(back) { Ico(R.drawable.ic_arrow_back, "Back", Color.White) }; Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView({ PreviewView(it).apply { controller = cam } }, Modifier.fillMaxSize()); val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            val want = if (seen.size < 3) Rect(w * .08f, h * .08f, w * .92f, h * .92f) else Rect((seen.minOf { it.left } - 28f).coerceAtLeast(8f), (seen.minOf { it.top } - 28f).coerceAtLeast(8f), (seen.maxOf { it.right } + 28f).coerceAtMost(w - 8f), (seen.maxOf { it.bottom } + 28f).coerceAtMost(h - 8f))
            val frame = animateRectAsState(want, spring(.8f, 120f), label = "frame"); val lock by animateColorAsStateCompat(seen.size >= 3)
            Canvas(Modifier.fillMaxSize()) { val f = frame.value; val arm = 34.dp.toPx(); val s = 4.dp.toPx(); seen.forEach { drawRoundRect(Ink.Thread.copy(alpha = .22f), it.topLeft, it.size, CornerRadius(6f)) }
                for ((x, y, dx, dy) in listOf(listOf(f.left, f.top, 1f, 1f), listOf(f.right, f.top, -1f, 1f), listOf(f.left, f.bottom, 1f, -1f), listOf(f.right, f.bottom, -1f, -1f))) { drawLine(lock, Offset(x, y), Offset(x + arm * dx, y), s, StrokeCap.Round); drawLine(lock, Offset(x, y), Offset(x, y + arm * dy), s, StrokeCap.Round) } }
        }
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Problem(failed); Text(if (seen.size >= 3) "${seen.size} lines of text in view. Hold steady." else "Fit the whole ${if (parchi) "parchi" else "bill"} in the frame, in good light.", color = Color.White, style = MaterialTheme.typography.titleSmall)
            Box(Modifier.size(76.dp).tap("Take photo", CircleShape) { if (!vm.busy) { val f = Papers.newPhoto(c)
                cam.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), main, object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(r: ImageCapture.OutputFileResults) = vm.shot(c, f, if (parchi) InboxKind.ORDER else InboxKind.BILL, done)
                    override fun onError(e: ImageCaptureException) { f.delete(); failed = "The photo was not taken. Try again." }
                }) } }.clip(CircleShape).background(Color.White).padding(5.dp).background(Ink.Navy, CircleShape), Alignment.Center) { Ico(R.drawable.ic_photo_camera, "Take photo", Ink.Thread, 32) }
        }
    }
}
@Composable private fun animateColorAsStateCompat(on: Boolean) = androidx.compose.animation.animateColorAsState(if (on) Ink.Thread else Color.White, tween(250), label = "lock")
