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
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.axiom.gaddi.rules.BillRule
import com.axiom.gaddi.rules.Decision
import com.axiom.gaddi.rules.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltViewModel class HomeVm @Inject constructor(val repo: Repo) : BaseVm() {
    val business = repo.dao.business(); val parties = repo.dao.parties(); val inbox = repo.dao.inbox(); val bills = repo.billViews(); val claims = repo.dao.allOpenClaims(); val deals = repo.dao.recentDeals()
}
val InboxKind.icon get() = when (this) { InboxKind.ORDER -> R.drawable.ic_mic; InboxKind.PRICE_LIST -> R.drawable.ic_trending_down; InboxKind.BILL -> R.drawable.ic_receipt_long; InboxKind.ACCOUNT_CHANGE -> R.drawable.ic_warning; InboxKind.OTHER -> R.drawable.ic_inbox }
private val InboxItem.line get() = text.lines().firstOrNull { it.isNotBlank() }?.take(80)?.replace(Regex("\\d{5,}(?=\\d{4})"), "••") ?: "Photo"

@Composable fun Aaj(open: (String) -> Unit, capture: () -> Unit) {
    val vm: HomeVm = hiltViewModel()
    val b by vm.business.collectAsStateWithLifecycle(null); val parties by vm.parties.collectAsStateWithLifecycle(null); val inbox by vm.inbox.collectAsStateWithLifecycle(emptyList())
    val bills by vm.bills.collectAsStateWithLifecycle(emptyList()); val claims by vm.claims.collectAsStateWithLifecycle(emptyList()); val deals by vm.deals.collectAsStateWithLifecycle(emptyList())
    val people = parties ?: return Loading()
    Page("Aaj") {
        Column { Text("Ram ram, ${b?.owner.orEmpty()}", style = MaterialTheme.typography.headlineMedium); Soft("${b?.name.orEmpty()} · ${today().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale.ENGLISH))}") }
        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) { Soft("You will get"); Text(Money.format(people.sumOf { it.balancePaise.coerceAtLeast(0) }), color = Ink.Pay, style = MaterialTheme.typography.titleLarge) }
                Column(Modifier.weight(1f)) { Soft("You will pay"); Text(Money.format(-people.sumOf { it.balancePaise.coerceAtMost(0) }), style = MaterialTheme.typography.titleLarge) }
            }
        }
        Main("Boli se Deal Slip", icon = R.drawable.ic_mic) { open("order?kind=SALE") }
        val open2 = bills.filter { it.bill.status in listOf(BillStatus.OPEN, BillStatus.APPROVED, BillStatus.HANDED_OFF) }.sortedByDescending { it.verdict.decision }
        val fresh = inbox.filter { it.status == InboxStatus.NEW }
        val over = people.filter { p -> p.party.creditLimitPaise?.let { p.balancePaise > it } == true }
        Heading("Needs you")
        if (open2.isEmpty() && fresh.isEmpty() && over.isEmpty() && claims.isEmpty()) Panel { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Ico(R.drawable.ic_check_circle, null, Ink.Pay); Column { Text("Nothing waiting", style = MaterialTheme.typography.titleMedium); Soft("New messages, bills and dues will show here.") } } }
        else Panel {
            claims.forEach { c -> Line(people.firstOrNull { it.party.id == c.partyId }?.party?.name ?: "Supplier", "Wants payment to ${BillRule.mask(c.accountNo)}. Verify first.", trailing = { StatusChip(Decision.HOLD.look) }, onClick = { open("verify/${c.id}") }) }
            open2.take(5).forEach { v -> Line(v.supplier?.name ?: "Unknown supplier", "Bill ${v.bill.billNo} · ${Money.format(v.bill.amountPaise)}", trailing = { if (v.bill.status == BillStatus.OPEN) StatusChip(v.verdict.decision.look) else Soft(v.bill.status.label) }, onClick = { open("bill/${v.bill.id}") }) }
            over.forEach { p -> Line(p.party.name, "Owes ${Money.format(p.balancePaise)}. Limit ${Money.format(p.party.creditLimitPaise!!)}.", trailing = { StatusChip(Decision.WARN.look) }, onClick = { open("party/${p.party.id}") }) }
            fresh.take(5).forEach { i -> Line(i.kind.label, i.line, icon = i.kind.icon, onClick = { open("item/${i.id}") }) }
        }
        if (deals.isNotEmpty()) { Heading("Recent deals"); Panel { deals.forEach { d -> Line(d.partyName, "${d.deal.slipNo} · ${d.itemName}", Money.format(d.deal.amountPaise), onClick = { open("deal/${d.deal.id}") }) } } }
        else Second("Capture a message or bill", icon = R.drawable.ic_add, onClick = capture)
    }
}

@Composable fun Inbox(open: (String) -> Unit, capture: () -> Unit) {
    val vm: HomeVm = hiltViewModel(); val all by vm.inbox.collectAsStateWithLifecycle(null); var tab by remember { mutableStateOf(InboxStatus.NEW) }
    val items = all ?: return Loading()
    Page("Inbox") {
        Chips(InboxStatus.entries, tab, { s -> "${s.label} (${items.count { it.status == s }})" }) { tab = it }
        val shown = items.filter { it.status == tab }
        if (shown.isEmpty()) Empty(R.drawable.ic_inbox, if (tab == InboxStatus.NEW) "All caught up" else "Nothing done yet", "Share a message, bill photo or PDF to Gaddi from WhatsApp, or capture one here.", "Capture", capture)
        else Panel { shown.forEach { i -> Line(i.kind.label, "${i.line}\n${i.source} · ${i.createdAt.toDay().format(dayFormat)}", icon = i.kind.icon, onClick = { open("item/${i.id}") }) } }
    }
}

/** Decoded off the main thread; null while loading or if the photo is gone. */
@Composable fun rememberPhoto(path: String?): ImageBitmap? = produceState<ImageBitmap?>(null, path) { value = path?.let { p -> withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(p, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() } } }.value
@Composable fun Original(text: String, photo: String?) {
    var big by remember { mutableStateOf(false) }; val img = rememberPhoto(photo)
    Panel {
        Soft("Original")
        if (img != null) { Image(img, "Photo of the bill", Modifier.fillMaxWidth().let { if (big) it else it.height(180.dp) }.clip(MaterialTheme.shapes.small), contentScale = if (big) ContentScale.FillWidth else ContentScale.Crop); TextButton({ big = !big }) { Text(if (big) "Show less" else "Show full photo") } }
        if (text.isNotBlank() && (img == null || big)) Text(text, style = MaterialTheme.typography.bodySmall)
        if (text.isBlank()) Soft("No words could be read from this photo. Enter the details yourself.")
    }
}

@Composable fun InboxDetail(id: String, open: (String) -> Unit, back: () -> Unit) {
    val vm: HomeVm = hiltViewModel(); val all by vm.inbox.collectAsStateWithLifecycle(null)
    val i = (all ?: return Loading()).firstOrNull { it.id == id } ?: return Page("Message", back) { Empty(R.drawable.ic_inbox, "Not found", "This message is no longer here.") }
    Page(i.kind.label, back, bottom = {
        Problem(vm.problem)
        if (i.status == InboxStatus.DONE) Soft("Done") else when (i.kind) {
            InboxKind.ORDER -> Main("Make deal slip") { open("order?kind=SALE&inbox=$id") }
            InboxKind.PRICE_LIST -> Main("Read the rates") { open("prices?inbox=$id") }
            InboxKind.BILL -> Main("Check this bill") { open("billedit?inbox=$id") }
            InboxKind.ACCOUNT_CHANGE -> Main("Hold and verify", color = Ink.Hold) { open("claim?inbox=$id") }
            InboxKind.OTHER -> Main("Mark as done", enabled = !vm.busy) { vm.act { vm.repo.inboxDone(id); back() } }
        }
    }) {
        Original(i.text, i.photo); Soft("${i.source} · ${i.createdAt.toDay().format(dayFormat)}")
        if (i.kind == InboxKind.ACCOUNT_CHANGE) Panel(edge = Ink.Hold) { StatusChip(Decision.HOLD.look); Text("This message asks you to pay a different account. Do not trust it until you have called the number you already saved.") }
        if (i.status == InboxStatus.NEW) { Heading("What is this?"); Chips(InboxKind.entries, i.kind, { it.label }) { k -> vm.act { vm.repo.setKind(id, k) } } }
    }
}

@HiltViewModel class CaptureVm @Inject constructor(private val repo: Repo) : BaseVm() {
    fun shared(c: Context, s: Shared, done: (String) -> Unit) = act {
        val f = s.file
        if (f != null) done(photo(c, Papers.import(c, f), "Shared", null)) else done(repo.receive(requireNotNull(s.text?.takeIf { it.isNotBlank() }) { "There was nothing to read in that share" }, "Shared"))
    }
    fun text(t: String, source: String, done: (String) -> Unit) = act { done(repo.receive(t, source)) }
    fun bill(c: Context, uri: Uri, done: (String) -> Unit) = act { done(photo(c, Papers.import(c, uri), "Photo", InboxKind.BILL)) }
    fun shot(c: Context, f: File, done: (String) -> Unit) = act { Papers.tidy(f); done(photo(c, f, "Camera", InboxKind.BILL)) }
    private suspend fun photo(c: Context, f: File, source: String, kind: InboxKind?): String {
        val text = Papers.read(f); return repo.receive(text, source, f.path, kind ?: repo.classify(text).takeIf { it != InboxKind.OTHER && it != InboxKind.ORDER } ?: InboxKind.BILL)
    }
}

@Composable fun CaptureSheet(vm: CaptureVm, close: () -> Unit, go: (String) -> Unit) {
    val c = LocalContext.current; var typing by remember { mutableStateOf(false) }; var text by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.bill(c, uri) { go("billedit?inbox=$it") } }
    Sheet("Capture", close) {
        if (typing) {
            Entry("Paste or type the message", text, { text = it }, lines = 4, hint = "An order, a price list, a bill or a new-account message")
            Main("Read it", enabled = text.isNotBlank() && !vm.busy) { vm.text(text, "Typed") { go("item/$it") } }
        } else {
            Line("Speak a deal", "Boli se Deal Slip", icon = R.drawable.ic_mic, onClick = { go("order?kind=SALE") })
            Line("Scan a bill", "Use the camera", icon = R.drawable.ic_photo_camera, onClick = { go("camera") })
            Line("Choose a bill photo", "From this phone", icon = R.drawable.ic_receipt_long, onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
            Line("Paste or type a message", "Order, price list or account change", icon = R.drawable.ic_edit_note, onClick = { typing = true })
        }
    }
}

@Composable fun Camera(vm: CaptureVm, done: (String) -> Unit, back: () -> Unit) {
    val c = LocalContext.current; val owner = LocalLifecycleOwner.current; val has = remember { c.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var ok by remember { mutableStateOf(ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }; var failed by remember { mutableStateOf<String?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it; if (!it) failed = "Camera is off for Gaddi. Turn it on in phone settings, or choose a photo instead." }
    LaunchedEffect(Unit) { if (has && !ok) ask.launch(Manifest.permission.CAMERA) }
    if (!has || !ok) return Page("Scan bill", back) { Empty(R.drawable.ic_photo_camera, "Camera not ready", failed ?: if (has) "Allow the camera to scan a bill." else "This phone has no camera. Choose a photo instead.", if (has) "Allow camera" else null) { ask.launch(Manifest.permission.CAMERA) } }
    val cam = remember { LifecycleCameraController(c).apply { setEnabledUseCases(CameraController.IMAGE_CAPTURE); imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY } }
    DisposableEffect(owner) { runCatching { cam.bindToLifecycle(owner) }.onFailure { failed = "The camera could not start." }; onDispose { cam.unbind() } }
    Column(Modifier.fillMaxSize()) {
        AndroidView({ PreviewView(it).apply { controller = cam } }, Modifier.weight(1f).fillMaxWidth().background(androidx.compose.ui.graphics.Color.Black))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Problem(failed); Soft("Fit the whole bill in view, in good light.")
            Main("Take photo", icon = R.drawable.ic_photo_camera, enabled = !vm.busy) {
                val f = Papers.newPhoto(c)
                cam.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(c), object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(r: ImageCapture.OutputFileResults) = vm.shot(c, f, done)
                    override fun onError(e: ImageCaptureException) { f.delete(); failed = "The photo was not taken. Try again." }
                })
            }
            Second("Cancel", onClick = back)
        }
    }
}
