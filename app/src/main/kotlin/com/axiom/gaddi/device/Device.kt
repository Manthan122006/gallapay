package com.axiom.gaddi.device

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.FragmentActivity
import com.axiom.gaddi.BuildConfig
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.Money
import com.axiom.gaddi.rules.Quantity
import com.axiom.gaddi.rules.Tongue
import com.axiom.gaddi.rules.Trade
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** Fingerprint, face or the phone's own PIN. It proves who is approving, never that a bank account is genuine. */
object Owner {
    private const val ALLOWED = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    fun canAsk(c: Context) = BiometricManager.from(c).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS
    fun ask(a: FragmentActivity, title: String, subtitle: String, onFail: (String) -> Unit, onOk: () -> Unit) {
        if (!canAsk(a)) {
            // Emulators without a screen lock only. The compiler removes this from release builds.
            if (BuildConfig.DEBUG && Mode.isPractice(a)) android.app.AlertDialog.Builder(a).setTitle("TEST ONLY: $title").setMessage("This device has no screen lock, so this stands in for your fingerprint. Practice data only.")
                .setPositiveButton("Act as owner") { _, _ -> onOk() }.setNegativeButton("Cancel") { _, _ -> onFail("Not approved.") }.show()
            else onFail("Set a screen lock on this phone first. Gaddi needs it to know it is you.")
            return
        }
        BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(code: Int, msg: CharSequence) = onFail("Not approved. $msg")
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(subtitle).setAllowedAuthenticators(ALLOWED).build())
    }
}


/** The phone's own speech service. On-device recognition is used whenever the phone offers it. */
class Voice(private val c: Context) {
    var listening by mutableStateOf(false); private set
    var partial by mutableStateOf(""); private set
    var level by mutableStateOf(0f); private set
    var problem by mutableStateOf<String?>(null)
    val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(c)
    val available = onDevice || SpeechRecognizer.isRecognitionAvailable(c)
    private var sr: SpeechRecognizer? = null

    fun start(lang: Tongue, from: File? = null, onText: (String) -> Unit) {
        problem = null; partial = ""
        if (!available) { problem = "This phone has no speech service. Type or paste the order instead."; return }
        sr?.destroy()
        sr = (if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(c) else SpeechRecognizer.createSpeechRecognizer(c)).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) { listening = true }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(db: Float) { level = (db / 10f).coerceIn(0f, 1f) }
                override fun onBufferReceived(b: ByteArray?) = Unit
                override fun onEndOfSpeech() { level = 0f }
                override fun onEvent(t: Int, p: Bundle?) = Unit
                override fun onPartialResults(b: Bundle?) { first(b)?.let { partial = it } }
                override fun onResults(b: Bundle?) { listening = false; first(b)?.let(onText) ?: run { problem = "I did not catch that. Try again or type it." } }
                override fun onError(e: Int) {
                    listening = false; level = 0f
                    problem = when (e) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I did not catch that. Try again or type it."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "The phone's speech service needs internet for this language. Type it instead."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone to speak an order."
                        12, 13 -> "${lang.label} is not downloaded in this phone's speech settings. Choose another language or type it."
                        else -> "Voice is not working right now. Type it instead."
                    }
                }
                private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.tag).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).apply {
                    // A voice note is fed to the same speech service as plain sound instead of the microphone.
                    if (from != null && Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ParcelFileDescriptor.open(from, ParcelFileDescriptor.MODE_READ_ONLY)).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceNote.RATE).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                })
        }
        listening = true
    }
    fun stop() { sr?.stopListening() }
    fun close() { sr?.destroy(); sr = null; listening = false }
}

/** One line of text and where it sits on the photo. */
data class Box(val text: String, val l: Int, val t: Int, val r: Int, val b: Int)
class Scan(val text: String, val w: Int, val h: Int, val lines: List<Box>) { /** The scanning sweep plays once per photo. */ var seen = false }

object Papers {
    private const val MAX = 2400
    /** The latest scans, so the check screen can show where each word was found without reading the photo twice. */
    private val scans = android.util.LruCache<String, Scan>(6)
    fun scanOf(path: String?): Scan? = path?.let { scans.get(it) }
    fun newPhoto(c: Context) = File(File(c.filesDir, if (Mode.isPractice(c)) "practice_photos" else "photos").apply { mkdirs() }, "${newId()}.jpg")

    /** Copies a shared or picked photo (or a PDF's first page) into Gaddi's private storage, upright and at a sensible size. */
    suspend fun import(c: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val out = newPhoto(c); val raw = File.createTempFile("incoming", null, c.cacheDir)
        try {
            (c.contentResolver.openInputStream(uri) ?: error("The file could not be opened")).use { i -> raw.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var total = 0L
                while (true) { val n = i.read(buf); if (n < 0) break; total += n; require(total <= 25_000_000) { "That file is larger than 25 MB" }; o.write(buf, 0, n) }
            } }
            val pdf = raw.inputStream().use { s -> ByteArray(5).let { s.read(it); String(it) == "%PDF-" } }
            save(if (pdf) firstPage(raw) else upright(raw), out)
        } finally { raw.delete() }
        out
    }
    /** A goods photo: kept, never read. */
    suspend fun keep(c: Context, uri: Uri): String = import(c, uri).path
    suspend fun tidy(f: File) = withContext(Dispatchers.IO) { save(upright(f), f) }
    private fun save(b: Bitmap, f: File) { f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
    private fun firstPage(f: File): Bitmap = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
        val k = minOf(MAX / p.width.toFloat(), MAX / p.height.toFloat())
        Bitmap.createBitmap((p.width * k).toInt(), (p.height * k).toInt(), Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
    } } }
    private fun upright(f: File): Bitmap {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(f.path, it) }
        require(size.outWidth > 0) { "That file is not a photo or PDF" }
        var s = 1; while (maxOf(size.outWidth, size.outHeight) / (s * 2) >= MAX) s *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: error("The photo could not be opened")
        val deg = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> return b }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
    }

    /** ML Kit, bundled in the app, so bills are read with no internet. Rows are rebuilt by position so "Total" and its figure stay together. */
    suspend fun read(f: File): String = scan(f).text
    suspend fun scan(f: File): Scan {
        scans.get(f.path)?.let { return it }
        val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(f.path) ?: error("The photo could not be opened") }; val image = InputImage.fromBitmap(bmp, 0)
        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS); val hindi = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        try {
            val a = latin.process(image).await(); val b = hindi.process(image).await()
            val best = if (b.text.count { it in 'ऀ'..'ॿ' } > 10) b else a
            val lines = best.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }.sortedBy { it.boundingBox!!.centerY() }
            val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
            for (l in lines) {
                val row = rows.lastOrNull()
                if (row != null && kotlin.math.abs(row.map { it.boundingBox!!.centerY() }.average() - l.boundingBox!!.centerY()) < l.boundingBox!!.height() * 0.5) row += l else rows += mutableListOf(l)
            }
            return Scan(rows.joinToString("\n") { r -> r.sortedBy { it.boundingBox!!.left }.joinToString("  ") { it.text } }, bmp.width, bmp.height, lines.map { l -> l.boundingBox!!.let { Box(l.text, it.left, it.top, it.right, it.bottom) } }).also { scans.put(f.path, it) }
        } finally { latin.close(); hindi.close() }
    }
}

object Slip {
    fun qrText(d: DealRow, business: String) = "GADDI ${d.deal.slipNo}\n$business\n${d.partyName}\n${d.itemName} ${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}\n${Money.format(d.deal.ratePaise)}/${d.deal.rateUnit.label}\nTotal ${Money.format(d.deal.amountPaise)}\n${d.deal.createdAt.toDay()}"
    fun qr(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
        return Bitmap.createBitmap(IntArray(size * size) { if (m[it % size, it / size]) 0xFF1B2A4A.toInt() else -1 }, size, size, Bitmap.Config.ARGB_8888)
    }

    /** One A5 page the buyer can open anywhere. */
    fun pdf(c: Context, d: DealRow, business: String, practice: Boolean): File {
        val doc = PdfDocument(); val page = doc.startPage(PdfDocument.PageInfo.Builder(420, 595, 1).create()); val g = page.canvas
        val face = ResourcesCompat.getFont(c, R.font.manrope)
        fun p(size: Float, color: Long = 0xFF1A1D23, bold: Boolean = false, right: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color.toInt(); typeface = face; fontVariationSettings = "'wght' ${if (bold) 750 else 500}"; textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT }
        fun fit(s: String, paint: Paint, w: Float): String { var t = s; while (t.length > 1 && paint.measureText(t) > w) t = t.dropLast(2) + "…"; return t }
        g.drawRect(0f, 0f, 420f, 84f, Paint().apply { color = 0xFF1B2A4A.toInt() })
        val white = p(20f, 0xFFFFFFFF, true)
        g.drawText(fit(business, white, 270f), 28f, 42f, white); g.drawText("Deal slip", 28f, 62f, p(11f, 0xFFE9DDBF))
        g.drawText(d.deal.slipNo, 392f, 42f, p(16f, 0xFFFFFFFF, true, true)); g.drawText(d.deal.createdAt.toDay().format(dayFormat), 392f, 62f, p(11f, 0xFFE9DDBF, right = true))
        var y = 124f
        fun row(k: String, v: String) { g.drawText(k, 28f, y, p(11f, 0xFF5A6170)); val paint = p(14f, bold = true, right = true); g.drawText(fit(v, paint, 250f), 392f, y, paint); y += 13f; g.drawLine(28f, y, 392f, y, Paint().apply { color = 0xFFE6DFD0.toInt() }); y += 22f }
        row(if (d.deal.kind == DealKind.SALE) "Buyer" else "Supplier", d.partyName); row("Goods", d.itemName)
        row("Quantity", "${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}"); row("Rate", "${Money.format(d.deal.ratePaise)} per ${d.deal.rateUnit.label}")
        d.deal.deliverDay?.let { row("Delivery by", java.time.LocalDate.ofEpochDay(it).format(dayFormat)) }; d.deal.dueDay?.let { row("Payment by", java.time.LocalDate.ofEpochDay(it).format(dayFormat)) }
        val how = Trade.lineTotal(d.deal.qtyMilli, d.deal.unit, d.deal.ratePaise, d.deal.rateUnit, d.deal.bagGrams).explanation
        y += 6f; g.drawText("Total", 28f, y + 12f, p(13f, bold = true)); g.drawText(Money.format(d.deal.amountPaise), 392f, y + 14f, p(26f, 0xFF1B2A4A, true, true)); y += 36f
        val small = p(9.5f, 0xFF5A6170); g.drawText(fit(how, small, 364f), 28f, y, small)
        g.drawBitmap(qr(qrText(d, business), 480), null, RectF(28f, 432f, 148f, 552f), Paint(Paint.FILTER_BITMAP_FLAG))
        g.drawText("Scan to read this slip.", 164f, 464f, p(10f, 0xFF5A6170)); g.drawText("Reply OK to confirm, or tell us today.", 164f, 480f, p(10f, 0xFF5A6170))
        if (practice) g.drawText("ILLUSTRATIVE TEST DATA", 164f, 512f, p(11f, 0xFFB3261E, true))
        doc.finishPage(page)
        val f = File(File(c.cacheDir, "slips").apply { mkdirs() }, "${d.deal.slipNo}.pdf"); f.outputStream().use(doc::writeTo); doc.close(); return f
    }
    /** A plain A4 writer for the invoice and the record: each row is label, middle and amount. */
    fun paper(c: Context, name: String, title: String, sub: String, rows: List<Triple<String, String, String>>, foot: String, practice: Boolean): File {
        val doc = PdfDocument(); val face = ResourcesCompat.getFont(c, R.font.manrope); val grey = 0xFF5A6170.toInt()
        fun p(size: Float, color: Int = 0xFF1A1D23.toInt(), bold: Boolean = false, right: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = face; fontVariationSettings = "'wght' ${if (bold) 750 else 500}"; textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT }
        fun wrap(s: String, paint: Paint, w: Float): List<String> { val out = mutableListOf<String>(); var line = ""; for (x in s.split(" ")) { if (line.isNotEmpty() && paint.measureText("$line $x") > w) { out += line; line = x } else line = if (line.isEmpty()) x else "$line $x" }; return out + line }
        var n = 0; var page: PdfDocument.Page? = null; var y = 0f
        fun next() { page?.let(doc::finishPage); page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++n).create()); val g = page!!.canvas
            if (n == 1) { g.drawRect(0f, 0f, 595f, 92f, Paint().apply { color = 0xFF1B2A4A.toInt() }); g.drawText(title, 36f, 46f, p(22f, -1, true)); g.drawText(sub, 36f, 70f, p(11f, 0xFFE9DDBF.toInt())); y = 124f } else y = 48f
            g.drawText("Page $n" + if (practice) "   ILLUSTRATIVE TEST DATA" else "", 36f, 818f, p(9f, grey)) }
        next(); val mid = p(11f); val lead = p(10f, grey); val end = p(12f, bold = true, right = true)
        for ((a, b, z) in rows) { val lines = wrap(b, mid, if (z.isEmpty()) 400f else 290f); if (y + lines.size * 15 > 780f) next(); val g = page!!.canvas; g.drawText(a, 36f, y, lead); g.drawText(z, 559f, y, end); lines.forEach { g.drawText(it, 150f, y, mid); y += 15f }; g.drawLine(36f, y - 4f, 559f, y - 4f, Paint().apply { color = 0xFFE6DFD0.toInt() }); y += 13f }
        wrap(foot, lead, 520f).forEach { if (y > 790f) next(); page!!.canvas.drawText(it, 36f, y + 8f, lead); y += 14f }
        doc.finishPage(page); return File(File(c.cacheDir, "slips").apply { mkdirs() }, "$name.pdf").also { f -> f.outputStream().use(doc::writeTo); doc.close() }
    }
    fun words(c: Context, text: String): Boolean = try { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send message")); true } catch (_: ActivityNotFoundException) { false }
    fun sound(c: Context, f: File) = c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/wav").putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(c, "${c.packageName}.files", f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Send voice message"))
    fun share(c: Context, f: File, text: String) = c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(c, "${c.packageName}.files", f)).putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Send deal slip"))
}

object Hops {
    fun dial(c: Context, phone: String): Boolean = go(c, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)))
    /**
     * Test mode. The payee is a made-up address that no bank can resolve, so the hand-off is real but
     * money cannot move even if someone enters a UPI PIN.
     */
    fun upiTest(c: Context, b: Bill, name: String): Boolean = go(c, Intent(Intent.ACTION_VIEW, Uri.Builder().scheme("upi").authority("pay")
        .appendQueryParameter("pa", "gaddi.test@invalid").appendQueryParameter("pn", "TEST $name")
        .appendQueryParameter("am", "%d.%02d".format(Locale.ROOT, b.amountPaise / 100, b.amountPaise % 100)).appendQueryParameter("cu", "INR").appendQueryParameter("tn", "Test bill ${b.billNo}").build()))
    private fun go(c: Context, i: Intent) = try { c.startActivity(i); true } catch (_: ActivityNotFoundException) { false }
}
