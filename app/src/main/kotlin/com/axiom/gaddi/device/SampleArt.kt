package com.axiom.gaddi.device

import android.content.Context
import android.graphics.*
import androidx.core.content.res.ResourcesCompat
import com.axiom.gaddi.R
import com.axiom.gaddi.data.SampleBill
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Draws a demo bill as a photo, which then goes through the same reader as any real one. It always says that it is a sample. */
object SampleArt {
    suspend fun draw(c: Context, b: SampleBill): File = withContext(Dispatchers.IO) {
        val bmp = Bitmap.createBitmap(1240, 1500, Bitmap.Config.ARGB_8888); val g = Canvas(bmp); val face = ResourcesCompat.getFont(c, R.font.manrope); val ink = 0xFF20242C.toInt()
        fun p(size: Float, bold: Boolean = false, right: Boolean = false, color: Int = ink) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = face; fontVariationSettings = "'wght' ${if (bold) 750 else 520}"; textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT }
        val rule = Paint().apply { color = 0xFF8C8674.toInt(); strokeWidth = 3f }
        // The second photo of a bill is a little crooked and yellow, as a forwarded copy is.
        g.drawColor(if (b.again) 0xFFF1E6CC.toInt() else 0xFFFFFDF7.toInt()); if (b.again) g.rotate(-1.2f, 620f, 750f)
        g.drawText(b.supplier, 80f, 150f, p(64f, true)); g.drawText(b.place, 80f, 205f, p(32f)); g.drawLine(80f, 240f, 1160f, 240f, rule)
        g.drawText("Bill No: ${b.no}", 80f, 320f, p(42f, true)); g.drawText("Date: ${b.day(b.date)}", 1160f, 320f, p(42f, right = true)); g.drawText("Due date: ${b.day(b.due)}", 1160f, 385f, p(38f, right = true)); g.drawText("Ramesh Kirana Store", 80f, 385f, p(38f))
        val xs = floatArrayOf(80f, 500f, 740f, 920f, 1160f); g.drawLine(80f, 440f, 1160f, 440f, rule)
        fun row(y: Float, cells: List<String>, bold: Boolean) = cells.forEachIndexed { i, s -> g.drawText(s, xs[i], y, p(38f, bold, i > 0)) }
        row(500f, listOf("Goods", "Bags", "Qty (kg)", "Rate/kg", "Amount"), true); g.drawLine(80f, 530f, 1160f, 530f, rule)
        row(610f, listOf(b.goods, "${b.bags}", b.money(b.kg.toLong()), "${b.rupees}.00", b.money(b.total)), false); g.drawLine(80f, 860f, 1160f, 860f, rule)
        g.drawText("Grand Total", 80f, 940f, p(50f, true)); g.drawText(b.money(b.total), 1160f, 940f, p(54f, true, true)); g.drawLine(80f, 980f, 1160f, 980f, rule)
        g.drawText("A/C No: ${b.account}", 80f, 1070f, p(42f)); g.drawText("IFSC: DEMO0000001", 80f, 1130f, p(38f))
        if (b.note.isNotEmpty()) b.note.split(". ").forEachIndexed { i, s -> g.drawText(s, 80f, 1230f + i * 40f, p(28f, color = 0xFF6B6F78.toInt())) }
        g.drawText("SAMPLE BILL FOR DEMO. NOT A REAL BILL.", 620f, 1440f, p(30f, true, color = 0xFF9A6A10.toInt()).apply { textAlign = Paint.Align.CENTER })
        Papers.newPhoto(c).also { f -> f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, if (b.again) 82 else 92, it) }; bmp.recycle() }
    }
}
