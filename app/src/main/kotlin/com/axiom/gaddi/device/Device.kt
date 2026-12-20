package com.axiom.gaddi.device

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.Money
import com.axiom.gaddi.rules.PayMe
import com.axiom.gaddi.rules.Quantity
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

/** One line of text and where it sits on the photo. */
data class Box(val text: String, val l: Int, val t: Int, val r: Int, val b: Int)
class Scan(val text: String, val w: Int, val h: Int, val lines: List<Box>, /** The largest lines in the top half, biggest first. */ val big: List<String> = emptyList()) { /** The scanning sweep plays once per photo. */ var seen = false }

object Papers {
    private const val MAX = 2400
    /** The latest scans, so the check screen can show where each word was found without reading the photo twice. */
    private val scans = android.util.LruCache<String, Scan>(6)
    fun scanOf(path: String?): Scan? = path?.let { scans.get(it) }
    fun newPhoto(c: Context) = File(Mode.folder(c, "photos"), "${newId()}.jpg")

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
        val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(f.path) ?: error("The photo could not be opened") }; val image = InputImage.fromBitmap(bmp, 0)
        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS); val hindi = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        try {
            val a = latin.process(image).await(); val b = hindi.process(image).await()
            val best = if (b.text.count { it in 'ऀ'..'ॿ' } > 10) b else a
            // Each line is placed as if the paper lay straight, or a slight tilt moves "Total" and its figure to different rows.
            val found = best.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }; val guess = found.map { it.angle.toDouble() }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
            class At(val l: com.google.mlkit.vision.text.Text.Line, cos: Double, sin: Double) { val box = l.boundingBox!!; val x = box.exactCenterX() * cos + box.exactCenterY() * sin; val y = box.exactCenterY() * cos - box.exactCenterX() * sin; val h = l.cornerPoints?.takeIf { it.size == 4 }?.let { kotlin.math.hypot((it[3].x - it[0].x).toDouble(), (it[3].y - it[0].y).toDouble()) } ?: box.height().toDouble() }
            fun lay(deg: Double): List<List<At>> { val t = Math.toRadians(deg); val rows = mutableListOf<MutableList<At>>()
                for (l in found.map { At(it, kotlin.math.cos(t), kotlin.math.sin(t)) }.sortedBy { it.y }) { val row = rows.lastOrNull(); if (row != null && kotlin.math.abs(row.map { it.y }.average() - l.y) < l.h * 0.5) row += l else rows += mutableListOf(l) }
                return rows }
            // The reader judges the angle from each short word, which is rough. The right angle is the one where the words fall into the fewest rows; the closest wins a tie.
            val rows = (0..12).flatMap { k -> if (k == 0) listOf(guess) else listOf(guess + k * .25, guess - k * .25) }.map(::lay).minBy { it.size }; val lines = rows.flatten().sortedBy { it.y }
            return Scan(rows.joinToString("\n") { r -> r.sortedBy { it.x }.joinToString("  ") { it.l.text } }, bmp.width, bmp.height, lines.map { a -> a.box.let { Box(a.l.text, it.left, it.top, it.right, it.bottom) } }, lines.take(lines.size / 2 + 1).sortedByDescending { it.h }.take(8).map { it.l.text }).also { scans.put(f.path, it) }
        } finally { latin.close(); hindi.close() }
    }
}

object Slip {
    /** A code holds only so much, so a long slip names its first goods and counts the rest. */
    fun qrText(all: List<DealRow>, business: String): String { val d = all[0]; return "GADDI ${d.deal.slipNo}\n$business\n${d.partyName}\n${d.sellerName?.let { "Seller $it\n" }.orEmpty()}" + all.take(6).joinToString("") { "${it.itemName} ${Quantity.format(it.deal.qtyMilli)} ${it.deal.unit.label}\n${Money.format(it.deal.ratePaise)}/${it.deal.rateUnit.label}\n" } + (if (all.size > 6) "and ${all.size - 6} more\n" else "") + "Total ${Money.format(total(all))}\n${d.deal.createdAt.toDay()}" }
    fun total(all: List<DealRow>) = all.sumOf { it.deal.amountPaise } + (all[0].deal.chargesPaise ?: 0)
    fun qr(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
        return Bitmap.createBitmap(IntArray(size * size) { if (m[it % size, it / size]) 0xFF1B2A4A.toInt() else -1 }, size, size, Bitmap.Config.ARGB_8888)
    }

    private class Pen(c: Context) { val face = ResourcesCompat.getFont(c, R.font.manrope)
        fun p(size: Float, color: Long = 0xFF1A1D23, bold: Boolean = false, right: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color.toInt(); typeface = face; fontVariationSettings = "'wght' ${if (bold) 750 else 500}"; textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT }
        fun fit(s: String, paint: Paint, w: Float): String { var t = s; while (t.length > 1 && paint.measureText(t) > w) t = t.dropLast(2) + "…"; return t } }
    private fun line(c: Long) = Paint().apply { color = c.toInt() }

    /** One A5 page the buyer can open anywhere. It grows taller when the slip has many goods. */
    fun pdf(c: Context, all: List<DealRow>, business: String, practice: Boolean, pay: PayMe? = null): File { val d = all[0]; val tall = ((all.size - 4).coerceAtLeast(0)) * 34f + if (all.size > 1) 30f else 0f
        val doc = PdfDocument(); val page = doc.startPage(PdfDocument.PageInfo.Builder(420, 595 + tall.toInt(), 1).create()); val g = page.canvas; val pen = Pen(c)
        g.drawRect(0f, 0f, 420f, 84f, line(0xFF1B2A4A))
        val white = pen.p(20f, 0xFFFFFFFF, true)
        g.drawText(pen.fit(business, white, 270f), 28f, 42f, white); g.drawText(if (d.deal.kind == DealKind.SAUDA) "Sauda slip, made through a broker" else "Deal slip", 28f, 62f, pen.p(11f, 0xFFE9DDBF))
        g.drawText(d.deal.slipNo, 392f, 42f, pen.p(16f, 0xFFFFFFFF, true, true)); g.drawText(d.deal.createdAt.toDay().format(dayFormat), 392f, 62f, pen.p(11f, 0xFFE9DDBF, right = true))
        var y = 124f; fun rule(gap: Float) { g.drawLine(28f, y, 392f, y, line(0xFFE6DFD0)); y += gap }
        fun row(k: String, v: String) { g.drawText(k, 28f, y, pen.p(11f, 0xFF5A6170)); val paint = pen.p(14f, bold = true, right = true); g.drawText(pen.fit(v, paint, 250f), 392f, y, paint); y += 13f; rule(22f) }
        row(if (d.deal.kind == DealKind.PURCHASE) "Supplier" else "Buyer", d.partyName); d.sellerName?.let { row("Seller", it) }
        val small = pen.p(9.5f, 0xFF5A6170)
        if (all.size == 1) { row("Goods", d.itemName); row("Quantity", "${Quantity.format(d.deal.qtyMilli)} ${d.deal.unit.label}"); row("Rate", "${Money.format(d.deal.ratePaise)} per ${d.deal.rateUnit.label}") }
        else all.forEach { r -> val end = pen.p(12f, bold = true, right = true); val bold = pen.p(12f, bold = true); g.drawText(pen.fit(r.itemName, bold, 240f), 28f, y - 3f, bold); g.drawText(Money.format(r.deal.amountPaise), 392f, y - 3f, end); y += 10f; g.drawText(pen.fit(how(r.deal), small, 364f), 28f, y, small); y += 7f; rule(17f) }
        d.deal.chargesPaise?.let { row(d.deal.chargesNote ?: "Charges", Money.format(it)) }
        d.deal.deliverDay?.let { row("Delivery by", java.time.LocalDate.ofEpochDay(it).format(dayFormat)) }; d.deal.dueDay?.let { row("Payment by", java.time.LocalDate.ofEpochDay(it).format(dayFormat)) }
        y += 6f; g.drawText("Total", 28f, y + 12f, pen.p(13f, bold = true)); g.drawText(Money.format(total(all)), 392f, y + 14f, pen.p(26f, 0xFF1B2A4A, true, true)); y += 36f
        if (all.size == 1) g.drawText(pen.fit(how(d.deal), small, 364f), 28f, y, small)
        val low = maxOf(y + 16f, 432f + tall); val foot = minOf(low, 595f + tall - 136f)
        g.drawBitmap(qr(pay?.link ?: qrText(all, business), 480), null, RectF(28f, foot, 148f, foot + 120f), Paint(Paint.FILTER_BITMAP_FLAG))
        if (pay != null) payWords(g, pen, pay, 164f, foot + 22f, practice) else g.drawText("Scan to read this slip.", 164f, foot + 32f, pen.p(10f, 0xFF5A6170))
        g.drawText("Reply OK to confirm, or tell us today.", 164f, foot + if (pay != null) 98f else 48f, pen.p(10f, 0xFF5A6170))
        if (practice) g.drawText("ILLUSTRATIVE TEST DATA", 164f, foot + if (pay != null) 114f else 80f, pen.p(11f, 0xFFB3261E, true))
        doc.finishPage(page); return save(c, doc, d.deal.slipNo)
    }
    /** Beside the code: how much, with what, and the ID in letters for anyone who cannot scan. */
    private fun payWords(g: Canvas, pen: Pen, pay: PayMe, x: Float, y: Float, practice: Boolean) { val grey = pen.p(10f, 0xFF5A6170)
        g.drawText(if (pay.fixed) "Scan to pay ${Money.format(pay.paise)}" else "Scan to pay", x, y, pen.p(15f, 0xFF1B2A4A, true)); g.drawText(if (pay.fixed) "GPay, PhonePe, Paytm or any UPI app" else "${Money.format(pay.paise)} due. Type what you are paying.", x, y + 17f, grey)
        g.drawText(pen.fit("UPI: ${pay.upi}", pen.p(10f, bold = true), 228f), x, y + 33f, pen.p(10f, bold = true)); g.drawText(if (practice) "Test code. This ID does not exist." else "Check the name before you pay.", x, y + 49f, grey) }
    private fun how(d: Deal) = Trade.lineTotal(d.qtyMilli, d.unit, d.ratePaise, d.rateUnit, d.bagGrams).explanation
    private fun save(c: Context, doc: PdfDocument, name: String) = File(File(c.cacheDir, "slips").apply { mkdirs() }, "${name.replace('/', '-')}.pdf").also { f -> f.outputStream().use(doc::writeTo); doc.close() }

    /** What a tax invoice, a bill of supply and a dalali bill share: who, what, tax by line, the sum in words, and where to pay. */
    class BillLine(val name: String, val sub: String, val qty: String, val rate: String, val taxable: Long, val gstBp: Int, val tax: Long)
    fun bill(c: Context, no: String, title: String, at: Long, biz: Business, to: Party, goods: List<BillLine>, cgst: Long, sgst: Long, igst: Long, note: String, practice: Boolean, pay: PayMe? = null): File {
        val doc = PdfDocument(); val pen = Pen(c); val grey = 0xFF5A6170; var n = 0; var page: PdfDocument.Page? = null; var y = 0f
        val xs = floatArrayOf(36f, 60f, 300f, 372f, 440f, 486f, 559f)
        fun g() = page!!.canvas
        fun heads() { val h = pen.p(9f, grey, true); val r = pen.p(9f, grey, true, true); g().drawText("No.", xs[0], y, h); g().drawText("Goods or service", xs[1], y, h); listOf("Quantity" to 2, "Rate" to 3, "Taxable" to 4, "GST" to 5, "Amount" to 6).forEach { (t, i) -> g().drawText(t, xs[i], y, r) }; y += 6f; g().drawLine(36f, y, 559f, y, line(0xFF1B2A4A)); y += 16f }
        fun next() { page?.let(doc::finishPage); page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++n).create()); g().drawText("Page $n" + if (practice) "   ILLUSTRATIVE TEST DATA" else "", 36f, 818f, pen.p(9f, grey)); y = 48f }
        fun wrap(s: String, paint: Paint, x: Float, w: Float): Float { var v = y; var row = ""; for (t in s.split(" ", "\n")) { if (row.isNotEmpty() && paint.measureText("$row $t") > w) { g().drawText(row, x, v, paint); v += paint.textSize + 3f; row = t } else row = if (row.isEmpty()) t else "$row $t" }; if (row.isNotEmpty()) { g().drawText(pen.fit(row, paint, w), x, v, paint); v += paint.textSize + 3f }; return v }
        next(); g().drawRect(0f, 0f, 595f, 84f, line(0xFF1B2A4A)); val white = pen.p(21f, 0xFFFFFFFF, true); g().drawText(pen.fit(biz.name, white, 340f), 36f, 42f, white); g().drawText(title, 36f, 62f, pen.p(12f, 0xFFE9DDBF)); g().drawText(no, 559f, 42f, pen.p(16f, 0xFFFFFFFF, true, true)); g().drawText(at.toDay().format(dayFormat), 559f, 62f, pen.p(11f, 0xFFE9DDBF, right = true))
        y = 110f; val small = pen.p(10f); val label = pen.p(9f, grey); val top = y; g().drawText("From", 36f, y, label); g().drawText("To", 310f, y, label); y += 15f; val start = y
        val left = run { var v = wrap(biz.name, pen.p(12f, bold = true), 36f, 250f); for (t in listOfNotNull(biz.address, biz.gstin?.let { "GSTIN $it" })) { y = v; v = wrap(t, small, 36f, 250f) }; v }; y = start
        val right = run { var v = wrap(to.name, pen.p(12f, bold = true), 310f, 249f); for (t in listOfNotNull(to.address, to.phone, to.gstin?.let { "GSTIN $it" })) { y = v; v = wrap(t, small, 310f, 249f) }; v }; y = maxOf(left, right, top) + 16f; heads()
        goods.forEachIndexed { i, l -> if (y > 740f) { next(); heads() }; val r = pen.p(10f, right = true); g().drawText("${i + 1}", xs[0], y, small); val name = pen.p(11f, bold = true); g().drawText(pen.fit(l.name, name, 170f), xs[1], y, name); for ((t, k) in listOf(l.qty to 2, l.rate to 3, plain(l.taxable) to 4, com.axiom.gaddi.rules.MarginRule.percent(l.gstBp.toLong()) to 5, plain(l.taxable + l.tax) to 6)) g().drawText(t, xs[k], y, r); if (l.sub.isNotEmpty()) { y += 12f; g().drawText(pen.fit(l.sub, label, 200f), xs[1], y, label) }; y += 8f; g().drawLine(36f, y, 559f, y, line(0xFFE6DFD0)); y += 16f }
        if (y > if (pay != null) 500f else 610f) next(); y += 4f; val taxable = goods.sumOf { it.taxable }; val sum = taxable + cgst + sgst + igst
        fun end(k: String, v: Long, strong: Boolean = false) { g().drawText(k, 400f, y, pen.p(if (strong) 13f else 10f, if (strong) 0xFF1A1D23 else grey, strong)); g().drawText(Money.format(v), 559f, y, pen.p(if (strong) 18f else 11f, 0xFF1B2A4A, true, true)); y += if (strong) 24f else 17f }
        end("Taxable value", taxable); if (cgst + sgst > 0) { end("CGST", cgst); end("SGST", sgst) }; if (igst > 0) end("IGST", igst); y += 5f; end("Total", sum, true)
        y = wrap(com.axiom.gaddi.rules.AmountWords.of(sum), pen.p(11f, bold = true), 36f, 520f) + 14f
        val where = listOfNotNull(biz.bank?.let { "Pay to: $it" }, biz.upiId?.takeIf { pay == null }?.let { "UPI: $it" }); where.forEach { y = wrap(it, small, 36f, 340f) }; y = wrap(note, label, 36f, 340f)
        g().drawText("For ${pen.fit(biz.name, small, 150f)}", 559f, y + 6f, pen.p(10f, right = true)); g().drawText("Authorised signatory", 559f, y + 52f, pen.p(9f, grey, right = true))
        if (pay != null) { y += 4f; g().drawBitmap(qr(pay.link, 480), null, RectF(30f, y, 142f, y + 112f), Paint(Paint.FILTER_BITMAP_FLAG)); payWords(g(), pen, pay, 152f, y + 36f, practice) }
        doc.finishPage(page); return save(c, doc, no)
    }
    private fun plain(p: Long) = Money.format(p).removePrefix("₹")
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
    fun words(c: Context, text: String, to: ChatTo? = null): Boolean { if (to != null) try { c.startActivity(WhatsApp.text(text, to)); return true } catch (_: ActivityNotFoundException) { /* removed since; offer the other apps */ }
        return try { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send message")); true } catch (_: ActivityNotFoundException) { false } }
    fun sound(c: Context, f: File, to: ChatTo? = null) = send(c, f, "audio/wav", "Send voice message", to)
    /** Any file: straight to one person's chat, or to whichever app the owner picks. */
    fun send(c: Context, f: File, type: String, title: String, to: ChatTo? = null, text: String? = null) { val u = FileProvider.getUriForFile(c, "${c.packageName}.files", f)
        if (to != null) try { c.startActivity(WhatsApp.file(u, type, text, to)); return } catch (_: ActivityNotFoundException) { /* removed since; offer the other apps */ }
        c.startActivity(Intent.createChooser(WhatsApp.parcel(u, type, text), title)) }
    /** A photo from Gaddi's private storage. Only a copy of it leaves. */
    fun photo(c: Context, path: String, text: String, to: ChatTo?) = send(c, File(path).copyTo(File(File(c.cacheDir, "slips").apply { mkdirs() }, "Goods.jpg"), overwrite = true), "image/jpeg", "Send photo", to, text)
    /** The phone's own print screen: any printer it can reach, or a PDF. */
    fun print(c: Context, f: File) = try { c.getSystemService(android.print.PrintManager::class.java)!!.print(f.name, object : android.print.PrintDocumentAdapter() {
        override fun onLayout(was: android.print.PrintAttributes?, now: android.print.PrintAttributes?, stop: android.os.CancellationSignal?, done: LayoutResultCallback, x: android.os.Bundle?) = if (stop?.isCanceled == true) done.onLayoutCancelled() else done.onLayoutFinished(android.print.PrintDocumentInfo.Builder(f.name).setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), was != now)
        override fun onWrite(pages: Array<out android.print.PageRange>?, to: ParcelFileDescriptor, stop: android.os.CancellationSignal?, done: WriteResultCallback) = try { f.inputStream().use { i -> ParcelFileDescriptor.AutoCloseOutputStream(to).use { i.copyTo(it) } }; done.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) } catch (e: java.io.IOException) { done.onWriteFailed(e.message) }
    }, null) } catch (_: ActivityNotFoundException) { error("This phone cannot print by itself. Send the PDF to a computer and print it there.") }
    fun share(c: Context, f: File, text: String, to: ChatTo? = null) = send(c, f, "application/pdf", "Send deal slip", to, text)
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
