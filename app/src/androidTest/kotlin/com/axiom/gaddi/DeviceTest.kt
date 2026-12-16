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
    private fun page(vararg lines: String, tilt: Float = 0f) = File(c.cacheDir, "bill.jpg").also { f ->
        val b = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888); val g = Canvas(b); g.drawColor(0xFFF4F1E8.toInt()); g.rotate(tilt, 600f, 800f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f; color = 0xFF222222.toInt() }
        lines.forEachIndexed { i, l -> l.split("|").let { g.drawText(it[0], 100f, 200f + i * 110, p); if (it.size > 1) g.drawText(it[1], 820f, 200f + i * 110, p) } }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }
    private val supplier = listOf(KnownName("b", "Trader B"))

    @Test fun readsAPrintedBillOffline() = runBlocking {
        for (tilt in listOf(0f, 1.5f)) {
            val text = Papers.read(page("Trader B", "Bill No: TB-101|Date: 14/12/2026", "Moong Mogar A|3 bori", "Sub total|27,000", "Total|27,450.00", "A/C No: 50100000009083", "IFSC: HDFC0001234", tilt = tilt))
            val r = MandiReader.readBill(text, supplier)
            assertEquals(text, listOf("b", "TB-101", 27_450_00L, LocalDate.of(2026, 12, 14), "50100000009083", "HDFC0001234"), listOf(r.supplier.value, r.billNo.value, r.amountPaise.value, r.date.value, r.accountNo.value, r.ifsc.value))
        }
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
    @Test fun slipPdfOpensAndItsQrScans() {
        val d = DealRow(Deal("1", "DS-0001", DealKind.SALE, "p", "i", 3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000, 27_600_00, null, null, System.currentTimeMillis(), "a"), "Shah Kirana", "Moong Mogar A")
        val f = Slip.pdf(c, d, "Rameshbhai Trading", true)
        val b = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { p -> Bitmap.createBitmap(1260, 1785, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } }
        File(c.getExternalFilesDir(null), "slip.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val text = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), mapOf(DecodeHintType.TRY_HARDER to true)).text
        assertTrue(text, text.contains("DS-0001") && text.contains("₹27,600"))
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
        assertEquals(listOf("₹27,600", "₹18,300", "₹5,000", "₹2,000", "To collect ₹55,200"), listOf(R.id.sales, R.id.bought, R.id.money_in, R.id.money_out, R.id.pending).map { v.findViewById<android.widget.TextView>(it).text.toString() })
        val b = Bitmap.createBitmap(900, 440, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File(c.getExternalFilesDir(null), "widget.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun morningReminderRuns() = runBlocking {
        val w = WorkManager.getInstance(c); val job = OneTimeWorkRequestBuilder<Daily>().build(); w.enqueue(job)
        val end = withTimeout(30_000) { w.getWorkInfoByIdFlow(job.id).first { it?.state?.isFinished == true } }; assertEquals(WorkInfo.State.SUCCEEDED, end!!.state)
    }
}
