package com.axiom.gaddi

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.Papers
import com.axiom.gaddi.device.Slip
import com.axiom.gaddi.rules.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import java.io.File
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
}
