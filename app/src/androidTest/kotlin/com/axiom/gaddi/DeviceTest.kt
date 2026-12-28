package com.axiom.gaddi

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import android.media.*
import androidx.work.*
import com.axiom.gaddi.device.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Things only a device can prove: reading a photo, making the PDF, and encrypting the file. Illustrative test data. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    /** Photos and voice notes belong to whoever is signed in; these tests use the demo khata. */
    @org.junit.Before fun demo() = Mode.setPractice(c, true)
    private fun page(vararg lines: String, tilt: Float = 0f) = File(c.cacheDir, "bill.jpg").also { f ->
        val b = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888); val g = Canvas(b); g.drawColor(0xFFF4F1E8.toInt()); g.rotate(tilt, 600f, 800f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f; color = 0xFF222222.toInt() }
        lines.forEachIndexed { i, l -> l.split("|").let { g.drawText(it[0], 100f, 200f + i * 110, p); if (it.size > 1) g.drawText(it[1], 820f, 200f + i * 110, p) } }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }
    private val supplier = listOf(KnownName("b", "Trader B"))

    @Test fun readsAPrintedBillOffline() = runBlocking {
        for (tilt in listOf(0f, 1.5f, 4f, -8f)) {
            val text = Papers.read(page("Trader B", "Bill No: TB-101|Date: 14/12/2026", "Moong Mogar A|3 bori", "Sub total|27,000", "Total|27,450.00", "A/C No: 50100000009083", "IFSC: HDFC0001234", tilt = tilt))
            val r = MandiReader.readBill(text, supplier)
            assertEquals(text, listOf("b", "TB-101", 27_450_00L, LocalDate.of(2026, 12, 14), "50100000009083", "HDFC0001234"), listOf(r.supplier.value, r.billNo.value, r.amountPaise.value, r.date.value, r.accountNo.value, r.ifsc.value))
        }
    }
    /** A designed bill in colour, with a logo, a stamp, month names and ₹ signs that the camera reads as 7. */
    @Test fun readsADesignedBillWithoutHelp() = runBlocking {
        val o = InstrumentationRegistry.getInstrumentation().context.assets.open("krishan.webp").use { BitmapFactory.decodeStream(it) }; val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((turn, size) in listOf(0f to 1f, 5f to 1f, -7f to 1f, 90f to 1f, 180f to 1f, 0f to .6f)) {
            val b = Bitmap.createBitmap(1900, 1900, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(0xFF6B5F50.toInt()); rotate(turn, 950f, 950f); scale(size, size, 950f, 950f); drawBitmap(o, 407f, 226f, p) }
            val f = File(c.cacheDir, "krishan.jpg"); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            val s = Papers.scan(f); val r = MandiReader.readBill(s.text, emptyList(), true, s.big)
            assertEquals("$turn $size\n${s.text}", listOf("Shree Krishan Traders", "SKT-1789", LocalDate.of(2024, 12, 14), 1_32_300_00L, "123456789012", "HDFC0001234"), listOf(r.printedName.value, r.billNo.value, r.date.value, r.amountPaise.value, r.accountNo.value, r.ifsc.value)); assertEquals(Sure.HIGH, r.amountPaise.sure)
        }
    }
    /** On this bill the camera reads "Twenty" as "Tventy", which once turned 27,450 into 7,450. */
    @Test fun aMisreadWordDoesNotChangeTheTotal() = runBlocking {
        val o = InstrumentationRegistry.getInstrumentation().context.assets.open("words.jpg").use { BitmapFactory.decodeStream(it) }; val f = File(c.cacheDir, "words.jpg")
        for (size in listOf(1f, .8f, .6f, .45f)) { f.outputStream().use { Bitmap.createScaledBitmap(o, (o.width * size).toInt(), (o.height * size).toInt(), true).compress(Bitmap.CompressFormat.JPEG, 85, it) }
            val s = Papers.scan(f); val r = MandiReader.readBill(s.text, supplier, true, s.big); android.util.Log.i("BILL", "$size " + s.text.lines().firstOrNull { "Hundred" in it } + " -> ${r.amountPaise.value} ${r.amountPaise.sure}"); assertEquals(s.text, 27_450_00L, r.amountPaise.value) }
    }
    @Test fun readsHindi() = runBlocking { val t = Papers.read(page("रमेश ट्रेडर्स", "मूंग मोगर तीन बोरी", "कुल राशि 27450")); assertTrue(t, t.contains("मूंग") && t.contains("कुल")) }
    @Test fun blankPhotoInventsNothing() = runBlocking { val r = MandiReader.readBill(Papers.read(page("")), supplier); assertNull(r.amountPaise.value); assertNull(r.billNo.value) }

    @Test fun importsPhotosAndPdfsAndRefusesOtherFiles() = runBlocking {
        val photo = page("Trader B", "Bill No: TB-101", "Total|27,450")
        val pdf = File(c.cacheDir, "bill.pdf").also { f -> val d = android.graphics.pdf.PdfDocument(); val p = d.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(420, 595, 1).create())
            p.canvas.drawText("Bill No: PDF-77", 40f, 80f, Paint().apply { textSize = 18f }); p.canvas.drawText("Total 5,400", 40f, 130f, Paint().apply { textSize = 18f }); d.finishPage(p); f.outputStream().use(d::writeTo); d.close() }
        val a = Papers.import(c, android.net.Uri.fromFile(photo)); assertTrue(Papers.read(a).contains("TB-101")); a.delete()
        val b = Papers.import(c, android.net.Uri.fromFile(pdf)); assertEquals(5_400_00L, MandiReader.readBill(Papers.read(b), supplier).amountPaise.value); b.delete()
        val junk = File(c.cacheDir, "junk.jpg").apply { writeText("not a photo") }
        assertTrue(runCatching { Papers.import(c, android.net.Uri.fromFile(junk)) }.exceptionOrNull() is IllegalArgumentException); Unit
    }
    /** A drawn bill with columns, through the real camera reader. Anything read must be exactly right; nothing may be made up. */
    @Test fun goodsAreReadFromABillPicture() = runBlocking {
        val goods = listOf(KnownName("m", "Moong Mogar A", listOf("moong mogar")), KnownName("s", "Masoor")); val want = setOf(listOf("m", 300_000L, 91_50L, 27_450_00L), listOf("s", 200_000L, 84_00L, 16_800_00L), listOf("Toor Dal", 500_000L, 102_00L, 51_000_00L))
        for (tilt in listOf(0f, 1f, 2f, -3f, 4f)) { val f = File(c.cacheDir, "goods.jpg"); val b = Bitmap.createBitmap(1400, 1200, Bitmap.Config.ARGB_8888); val g = Canvas(b); g.drawColor(0xFFF4F1E8.toInt()); g.rotate(tilt, 700f, 600f); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = 0xFF222222.toInt() }
            val xs = listOf(80f, 160f, 620f, 860f, 1100f); listOf("Trader B", "Bill No: TB-101", "No|Item|Qty (kg)|Rate/kg|Amount", "1|Moong Mogar A|300|91.50|27,450", "2|Masoor|200|84|16,800", "3|Toor Dal|500|102|51,000", "|Total|||95,250").forEachIndexed { i, l -> l.split("|").forEachIndexed { k, t -> g.drawText(t, xs[k], 160f + i * 110, p) } }
            f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }; val text = Papers.read(f); val got = MandiReader.readGoods(text, goods).map { listOf(it.item.value ?: it.name, it.qtyMilli, it.ratePaise, it.amountPaise) }.toSet(); android.util.Log.i("GoodsRead", "tilt $tilt: ${got.size} of 3"); assertTrue("$got", want.containsAll(got)); assertEquals("tilted by $tilt", want, got) }
    }
    @Test fun slipPdfOpensAndItsQrScans() {
        val d = DealRow(Deal("1", "DS-0001", DealKind.SALE, "p", "i", 3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000, 27_600_00, null, null, System.currentTimeMillis(), "a"), "Shah Kirana", "Moong Mogar A")
        val f = Slip.pdf(c, listOf(d), "Rameshbhai Trading", true)
        val b = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { p -> Bitmap.createBitmap(1260, 1785, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } }
        File(c.getExternalFilesDir(null), "slip.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val text = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), mapOf(DecodeHintType.TRY_HARDER to true)).text
        assertTrue(text, text.contains("DS-0001") && text.contains("₹27,600"))
    }
    private fun draw(f: File, name: String): Pair<Int, Bitmap> = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.pageCount to r.openPage(0).use { p -> Bitmap.createBitmap(p.width * 3, p.height * 3, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); File(c.getExternalFilesDir(null), "$name.png").outputStream().use { o -> it.compress(Bitmap.CompressFormat.PNG, 100, o) } } } } }
    @Test fun longSlipsAndInvoicesStayReadable() {
        val now = System.currentTimeMillis(); fun row(n: Int) = DealRow(Deal("$n", if (n == 1) "DS-0009" else "DS-0009/$n", DealKind.SALE, "p", "i$n", 3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000, 27_600_00, null, null, now, "a$n", slipId = if (n == 1) null else "1", chargesPaise = if (n == 1) 450_00 else null, chargesNote = if (n == 1) "Hamali" else null, dueDay = 20_500), "Shah Kirana", "Moong Mogar number $n")
        for (n in listOf(2, 9, 30)) { val (_, b) = draw(Slip.pdf(c, (1..n).map(::row), "Rameshbhai Trading", true), "slip$n"); val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            val text = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), mapOf(DecodeHintType.TRY_HARDER to true)).text; assertTrue(text, "DS-0009" in text && com.axiom.gaddi.rules.Money.format(27_600_00L * n + 450_00) in text) }
        val biz = Business(name = "Rameshbhai Trading", owner = "R", role = "Trader", gstin = "27ABCDE1234F1Z5", address = "Shop F-12, APMC Market 2, Sector 19, Vashi, Navi Mumbai 400703", bank = "HDFC Bank Vashi, A/c 50100000001111, IFSC HDFC0000123", upiId = "ramesh@okhdfc"); val to = Party("p", "Shah Kirana and General Stores", PartyType.BUYER, "9812345678", null, createdAt = 0, gstin = "27AAAAA1234A1Z5", address = "12 Station Road, Thane West 400601")
        for ((n, pages) in listOf(2 to 1, 45 to 2)) { val lines = (1..n).map { Slip.BillLine("Moong Mogar number $it", "HSN 0713", "3 bori", "₹92/kg", 27_600_00, 500, 1_380_00) }; val (got, _) = draw(Slip.bill(c, "INV-0007", "Tax invoice", now, biz, to, lines, 690_00L * n, 690_00L * n, 0, "Against deal slip DS-0009. Hamali ₹450 included.", true), "invoice$n"); assertTrue("$n lines on $got pages", got >= pages) }
    }
    /** The code a buyer's phone reads off the paper must be the exact payment link, on the slip and on the invoice. */
    @Test fun paymentQrScansOffTheSlipAndTheInvoice() {
        fun scan(b: Bitmap): String { val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }; return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), mapOf(DecodeHintType.TRY_HARDER to true)).text }
        val now = System.currentTimeMillis(); val d = DealRow(Deal("1", "DS-0001", DealKind.SALE, "p", "i", 3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000, 27_600_00, null, null, now, "a"), "Shah Kirana", "Moong Mogar A")
        val biz = Business(name = "रमेशभाई Trading & Sons", owner = "R", role = "Trader", gstin = "27ABCDE1234F1Z5", address = "Vashi", bank = "HDFC Bank Vashi, A/c 50100000001111", upiId = "ramesh@okhdfc"); val to = Party("p", "Shah Kirana", PartyType.BUYER, null, null, createdAt = 0)
        for ((paise, n) in listOf(27_600_00L to "pay", 3_00_000_00L to "paybig")) { val pay = PayMe(biz.upiId!!, biz.name, paise, "DS-0001"); assertEquals(pay.link, scan(draw(Slip.pdf(c, listOf(d), biz.name, false, pay), "${n}slip").second))
            for (k in listOf(2, 7)) { val (pages, b) = draw(Slip.bill(c, "INV-0001", "Tax invoice", now, biz, to, (1..k).map { Slip.BillLine("Moong $it", "HSN 0713", "3 bori", "₹92/kg", 27_600_00, 500, 1_380_00) }, 690_00L * k, 690_00L * k, 0, "Against deal slip DS-0001.", false, pay), "${n}invoice$k"); assertEquals(1, pages); assertEquals("$k lines", pay.link, scan(b)) } }
    }
    @Test fun databaseFileIsUnreadableWithoutTheKey() = runBlocking {
        System.loadLibrary("sqlcipher"); c.deleteDatabase("enc.db")
        fun open(k: String) = Room.databaseBuilder(c, GaddiDb::class.java, "enc.db").openHelperFactory(SupportOpenHelperFactory(k.toByteArray())).build()
        open("right").apply { dao().save(Item("1", "SECRETGOODS")); close() }
        val raw = c.getDatabasePath("enc.db").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(raw.startsWith("SQLite format 3") || raw.contains("SECRETGOODS"))
        val wrong = open("wrong"); assertTrue(runCatching { wrong.dao().itemsNow() }.isFailure); wrong.close()
        open("right").apply { assertEquals("SECRETGOODS", dao().itemsNow().single().name); close() }; c.deleteDatabase("enc.db"); Unit
    }
    @Test fun olderDatabaseOpensFastAndKeepsItsRecords() = runBlocking {
        System.loadLibrary("sqlcipher"); c.deleteDatabase("old.db"); val hex = "0123456789abcdef".repeat(4).toByteArray(); val file = c.getDatabasePath("old.db")
        fun open(k: ByteArray) = Room.databaseBuilder(c, GaddiDb::class.java, "old.db").openHelperFactory(SupportOpenHelperFactory(k)).build()
        open(hex.copyOf()).apply { dao().save(Item("1", "Moong")); close() }
        repeat(2) { val k = fastKey(file, hex.copyOf()); open(k).apply { assertEquals("Moong", dao().itemsNow().single().name); close() } }
        assertTrue(runCatching { fastKey(file, "f".repeat(64).toByteArray()) }.isFailure); assertTrue("a wrong key must never delete the khata", file.exists())
        open(fastKey(file, hex.copyOf())).apply { assertEquals("Moong", dao().itemsNow().single().name); close() }; c.deleteDatabase("old.db"); Unit
    }
    /** Ogg Opus, the format WhatsApp uses for voice notes: two seconds of a 440 Hz tone. */
    private fun voiceNote() = File(c.cacheDir, "note.ogg").also { f ->
        val rate = 48_000; val total = rate * 2; val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, rate, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, 32_000) }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply { configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }
        val mux = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG); val info = MediaCodec.BufferInfo(); var track = -1; var at = 0; var fed = false
        while (true) {
            if (!fed) { val i = enc.dequeueInputBuffer(10_000); if (i >= 0) { val b = enc.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN); val n = minOf(b.remaining() / 2, total - at)
                repeat(n) { b.putShort((12_000 * sin(2 * PI * 440 * (at + it) / rate)).toInt().toShort()) }; enc.queueInputBuffer(i, 0, n * 2, at * 1_000_000L / rate, if (n == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0); at += n; fed = n == 0 } }
            val j = enc.dequeueOutputBuffer(info, 10_000)
            if (j == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start() }
            else if (j >= 0) { if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(track, enc.getOutputBuffer(j)!!, info); enc.releaseOutputBuffer(j, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
        }
        enc.stop(); enc.release(); mux.stop(); mux.release()
    }
    @Test fun voiceNoteBecomesPlainSound() = runBlocking {
        val kept = VoiceNote.import(c, android.net.Uri.fromFile(voiceNote())); val bytes = VoiceNote.pcm(c, kept).readBytes(); kept.delete()
        val s = ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        assertTrue("two seconds at 16 kHz, got ${s.size}", s.size in 30_000..34_000)
        // The tone must keep its pitch: 440 Hz crosses zero 880 times a second.
        val mid = s.copyOfRange(8_000, 24_000); assertEquals(880.0, (1 until mid.size).count { (mid[it] >= 0) != (mid[it - 1] >= 0) }.toDouble(), 30.0)
        val junk = File(c.cacheDir, "junk.ogg").apply { writeText("not sound") }; assertTrue(runCatching { VoiceNote.import(c, android.net.Uri.fromFile(junk)) }.isFailure)
    }
    @Test fun widgetShowsTheTotals() {
        lateinit var v: android.view.View
        InstrumentationRegistry.getInstrumentation().runOnMainSync { v = HisaabWidget.views(c, Today(27_600_00, 18_300_00, 5_000_00, 2_000_00), 55_200_00).apply(c, android.widget.FrameLayout(c))
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(440, android.view.View.MeasureSpec.EXACTLY)); v.layout(0, 0, 900, 440) }
        assertEquals(listOf("₹27,600", "₹18,300", "₹5,000", "₹2,000", "₹55,200 to collect"), listOf(R.id.sales, R.id.bought, R.id.money_in, R.id.money_out, R.id.pending).map { v.findViewById<android.widget.TextView>(it).text.toString() })
        val b = Bitmap.createBitmap(900, 440, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File(c.getExternalFilesDir(null), "widget.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun morningReminderRuns() = runBlocking {
        val w = WorkManager.getInstance(c); val job = OneTimeWorkRequestBuilder<Daily>().build(); w.enqueue(job)
        val end = withTimeout(30_000) { w.getWorkInfoByIdFlow(job.id).first { it?.state?.isFinished == true } }; assertEquals(WorkInfo.State.SUCCEEDED, end!!.state)
    }
    /** Through Android's real speech binding: the first service refuses the language, the second answers, and the words make a deal. */
    @Test fun speechChangesServiceByItselfAndFillsADeal() = runBlocking {
        val i = InstrumentationRegistry.getInstrumentation(); for (p in listOf(c.packageName, i.context.packageName)) i.uiAutomation.grantRuntimePermission(p, android.Manifest.permission.RECORD_AUDIO)
        val found = Voice.find(c).filter { it.key.startsWith(i.context.packageName) }; assertEquals("both test services are visible", 2, found.size); val order = found.sortedBy { "Working" in it.key }
        for (t in listOf(Tongue.HI, Tongue.GU, Tongue.EN)) {
            Voice.forget(); val done = kotlinx.coroutines.CompletableDeferred<String>(); lateinit var v: Voice
            i.runOnMainSync { v = Voice(c, order); v.start(t) { done.complete(it) } }
            val text = withTimeout(12_000) { done.await() }; i.runOnMainSync { v.close() }
            val d = MandiReader.readDeal(text, listOf(KnownName("s", "Shah Kirana"), KnownName("x", "Patil Traders")), listOf(KnownName("m", "Moong Mogar A", listOf("moong mogar", "मूंग मोगर", "મૂંગ મોગર", "મગ મોગર"))))
            assertEquals(text, listOf("s", "m", 3000L, MandiUnit.BORI, 92_00L, MandiUnit.KG), listOf(d.party.value, d.item.value, d.qtyMilli.value, d.unit.value, d.ratePaise.value, d.rateUnit.value))
        }
    }
    /** Two owners' khatas: different files, different passwords, and neither opens with the other's. */
    @Test fun oneAccountCannotOpenAnothersKhata() = runBlocking {
        System.loadLibrary("sqlcipher"); val names = listOf("khata_test_a.db", "khata_test_b.db"); names.forEach { c.deleteDatabase(it) }
        fun open(file: String, owner: String) = Room.databaseBuilder(c, GaddiDb::class.java, file).openHelperFactory(SupportOpenHelperFactory("x'${Vault.password(c, owner).decodeToString()}'".toByteArray())).build()
        open(names[0], names[0]).apply { dao().save(Item("1", "Moong")); close() }; assertFalse(Vault.password(c, names[0]).contentEquals(Vault.password(c, names[1])))
        val wrong = open(names[0], names[1]); assertTrue(runCatching { wrong.dao().itemsNow() }.isFailure); wrong.close()
        open(names[0], names[0]).apply { assertEquals("Moong", dao().itemsNow().single().name); close() }; names.forEach { c.deleteDatabase(it); c.getSharedPreferences("gaddi_key", 0).edit().remove("k_$it").commit() }
    }
    @Test fun sealedSecretsComeBackWhole() { val b = "Ahmed 9876543210 ₹".toByteArray(); val s = Vault.seal(b); assertFalse(s.contains("9876543210")); assertArrayEquals(b, Vault.open(s)); assertNotEquals("never sealed the same way twice", s, Vault.seal(b)) }
    /** A photo lives in private storage and a voice note in the cache: both must reach one person's chat as files that really open. */
    @Test fun aPhotoAndAVoiceNoteGoToOnePerson() {
        val sent = mutableListOf<android.content.Intent>(); val w = object : android.content.ContextWrapper(c) { override fun startActivity(i: android.content.Intent) { sent += i } }; val to = ChatTo("com.whatsapp", "919876543210")
        val photo = page("Moong Mogar A").copyTo(Papers.newPhoto(c), overwrite = true); val voice = File(File(c.cacheDir, "slips").apply { mkdirs() }, "note.wav").apply { writeBytes(ByteArray(64) { it.toByte() }) }
        Slip.photo(w, photo.path, "Moong Mogar A, DS-0001", to); Slip.sound(w, voice, to)
        for ((i, f) in sent.zip(listOf(photo, voice))) { assertEquals(listOf("com.whatsapp", "919876543210@s.whatsapp.net"), listOf(i.`package`, i.getStringExtra("jid"))); val u = i.clipData!!.getItemAt(0).uri; assertArrayEquals(f.readBytes(), c.contentResolver.openInputStream(u)!!.use { it.readBytes() }) }
        assertEquals(listOf("image/jpeg", "audio/wav"), sent.map { it.type }); photo.delete()
    }
}
