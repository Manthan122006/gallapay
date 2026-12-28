package com.axiom.gaddi.rules

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** A table for a computer. Cells are text or a number; money goes in as rupees so Excel can add it up. */
class Table(val name: String, val head: List<String>, val rows: List<List<Any?>>)

/** Reads and writes the small part of the Excel format that a khata needs, so no library is added for it. */
object Sheets {
    private fun esc(s: String) = buildString { for (c in s) when { c == '&' -> append("&amp;"); c == '<' -> append("&lt;"); c == '>' -> append("&gt;"); c == '"' -> append("&quot;"); c < ' ' && c !in "\t\n\r" -> Unit; else -> append(c) } }
    private fun col(n: Int): String { var k = n; var s = ""; while (k >= 0) { s = ('A' + k % 26) + s; k = k / 26 - 1 }; return s }

    fun write(out: OutputStream, tables: List<Table>) = ZipOutputStream(out).use { z ->
        fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$body").toByteArray()); z.closeEntry() }
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"; val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"; val pack = "http://schemas.openxmlformats.org/package/2006"; val type = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        put("[Content_Types].xml", "<Types xmlns=\"$pack/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"$type.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$type.styles+xml\"/>" + tables.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"$type.worksheet+xml\"/>" } + "</Types>")
        put("_rels/.rels", "<Relationships xmlns=\"$pack/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
        put("xl/workbook.xml", "<workbook xmlns=\"$main\" xmlns:r=\"$rel\"><sheets>" + tables.mapIndexed { i, t -> "<sheet name=\"${esc(t.name.take(31))}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets></workbook>")
        put("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"$pack/relationships\">" + tables.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } + "<Relationship Id=\"rId${tables.size + 1}\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>")
        put("xl/styles.xml", "<styleSheet xmlns=\"$main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border/></borders><cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"3\"><xf/><xf fontId=\"1\" applyFont=\"1\"/><xf numFmtId=\"4\" applyNumberFormat=\"1\"/></cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>")
        tables.forEachIndexed { i, t -> val wide = t.head.indices.joinToString("") { c -> val w = (listOf(t.head[c]) + t.rows.take(200).map { it.getOrNull(c)?.toString().orEmpty() }).maxOf { it.length }.coerceIn(9, 48) + 2; "<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"$w\" customWidth=\"1\"/>" }
            put("xl/worksheets/sheet${i + 1}.xml", "<worksheet xmlns=\"$main\"><sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><cols>$wide</cols><sheetData>" + (listOf(t.head) + t.rows).mapIndexed { r, row -> "<row r=\"${r + 1}\">" + row.mapIndexedNotNull { c, v -> val at = col(c) + (r + 1)
                when (v) { null, "" -> null; is BigDecimal -> "<c r=\"$at\" s=\"2\"><v>${v.toPlainString()}</v></c>"; is Number -> "<c r=\"$at\"><v>$v</v></c>"; else -> "<c r=\"$at\" t=\"inlineStr\"${if (r == 0) " s=\"1\"" else ""}><is><t xml:space=\"preserve\">${esc(v.toString())}</t></is></c>" } }.joinToString("") + "</row>" }.joinToString("") + "</sheetData></worksheet>") }
    }

    /** The first sheet of an .xlsx, or a .csv, as plain text cells. */
    fun read(bytes: ByteArray): List<List<String>> = when {
        bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() -> xlsx(bytes)
        bytes.size > 2 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() -> throw IllegalArgumentException("This is an old Excel file. Open it on the computer and save it as .xlsx or CSV.")
        else -> csv(bytes.decodeToString().removePrefix("\uFEFF"))
    }.map { r -> r.map(String::trim) }.filter { r -> r.any(String::isNotEmpty) }

    private fun csv(s: String): List<List<String>> {
        val first = s.lineSequence().firstOrNull().orEmpty(); val by = listOf(',', ';', '\t').maxBy { d -> first.count { it == d } }
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
        while (i < s.length) { val c = s[i]
            if (quoted) { if (c == '"') { if (s.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false } else cell.append(c) }
            else when (c) { '"' -> quoted = true; by -> { row += cell.toString(); cell.clear() }; '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }; '\r' -> Unit; else -> cell.append(c) }
            i++ }
        row += cell.toString(); rows += row; return rows
    }
    private fun xlsx(bytes: ByteArray): List<List<String>> {
        val parts = mutableMapOf<String, ByteArray>(); var room = 60_000_000
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")) { val b = z.readNBytesCompat(room); room -= b.size; parts[e.name] = b } } }
        val shared = mutableListOf<String>(); val rows = mutableListOf<List<String>>()
        parts["xl/sharedStrings.xml"]?.let { parse(it, object : DefaultHandler() { val t = StringBuilder(); var on = false
            override fun startElement(u: String?, l: String?, q: String, a: Attributes?) { if (q == "si") t.clear(); on = q == "t" }
            override fun characters(c: CharArray, s: Int, n: Int) { if (on) t.append(c, s, n) }
            override fun endElement(u: String?, l: String?, q: String) { on = false; if (q == "si") shared += t.toString() } }) }
        val sheet = parts.keys.filter { it.startsWith("xl/worksheets/") }.minByOrNull { it.filter(Char::isDigit).toIntOrNull() ?: 999 } ?: throw IllegalArgumentException("This Excel file has no sheet Gaddi can read.")
        parse(parts.getValue(sheet), object : DefaultHandler() { val t = StringBuilder(); var on = false; var type: String? = null; var at = 0; var row = sortedMapOf<Int, String>()
            override fun startElement(u: String?, l: String?, q: String, a: Attributes?) { when (q) { "row" -> row = sortedMapOf(); "c" -> { t.clear(); type = a?.getValue("t"); at = a?.getValue("r")?.takeWhile(Char::isLetter)?.fold(0) { n, c -> n * 26 + (c - 'A' + 1) }?.minus(1) ?: ((row.keys.maxOrNull() ?: -1) + 1) }; "v", "t" -> on = true } }
            override fun characters(c: CharArray, s: Int, n: Int) { if (on) t.append(c, s, n) }
            override fun endElement(u: String?, l: String?, q: String) { when (q) { "v", "t" -> on = false; "c" -> if (at in 0..199) row[at] = if (type == "s") shared.getOrNull(t.toString().trim().toIntOrNull() ?: -1).orEmpty() else plain(t.toString(), type); "row" -> rows += (0..(row.keys.maxOrNull() ?: -1)).map { row[it].orEmpty() } } } })
        return rows
    }
    /** Excel keeps a phone number as 9.812345678E9. */
    private fun plain(s: String, type: String?) = if (type == null || type == "n") s.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: s else s
    private fun InputStream.readNBytesCompat(most: Int): ByteArray { val o = java.io.ByteArrayOutputStream(); val b = ByteArray(64 * 1024); while (true) { val n = read(b); if (n < 0) break; o.write(b, 0, n); require(o.size() <= most) { "That file is too large" } }; return o.toByteArray() }
    private fun parse(b: ByteArray, h: DefaultHandler) { val safe = object : DefaultHandler() { // Files from outside never get to pull in other files.
            override fun resolveEntity(p: String?, s: String?) = InputSource(ByteArrayInputStream(ByteArray(0)))
            override fun startElement(u: String?, l: String?, q: String?, a: Attributes?) = h.startElement(u, l, (q ?: l).orEmpty().substringAfter(':'), a); override fun endElement(u: String?, l: String?, q: String?) = h.endElement(u, l, (q ?: l).orEmpty().substringAfter(':')); override fun characters(c: CharArray, s: Int, n: Int) = h.characters(c, s, n) }
        SAXParserFactory.newInstance().newSAXParser().parse(ByteArrayInputStream(b), safe) }
}

/** One person read from a list. Positive balance: they owe the owner. */
data class Contact(val name: String, val type: String, val phone: String?, val balancePaise: Long, val gstin: String?, val address: String?)
data class ContactList(val people: List<Contact>, /** Rows left out, with the reason. */ val skipped: List<String>)

/** Turns a list kept on a computer, in Excel or exported from billing software, into people with opening balances. */
object ContactReader {
    private val names = mapOf("name" to "name|party|party name|customer|customer name|ledger|ledger name|account|account name|particulars|नाम|पार्टी|નામ", "type" to "type|group|under|parent|category|प्रकार", "phone" to "phone|mobile|contact|mobile no|phone no|mobile number|phone number|contact no|whatsapp|मोबाइल|फोन|મોબાઇલ",
        "balance" to "balance|opening|opening balance|closing|closing balance|amount|due|outstanding|pending|बाकी|બાકી", "debit" to "dr|debit|receivable|to receive|you will get", "credit" to "cr|credit|payable|to pay|you will give", "gstin" to "gstin|gst|gst no|gst number|gstin/uin", "address" to "address|city|place|पता").mapValues { it.value.split("|").toSet() }
    /** "12,500.00 Dr", "-900", "(900)". Null when it is not an amount. */
    internal fun money(s: String): Long? { val t = s.asciiDigits().trim(); if (t.isEmpty() || t == "-") return 0; val cr = Regex("(?i)\\bcr\\.?$").containsMatchIn(t); val minus = t.startsWith("-") || t.startsWith("−") || t.startsWith("(")
        val n = t.replace(Regex("(?i)\\b(?:dr|cr)\\.?$"), "").trim(' ', '-', '−', '(', ')').let { x -> Money.parse(x.toBigDecimalOrNull()?.setScale(2, java.math.RoundingMode.HALF_UP)?.toPlainString() ?: x) } ?: return null
        return if (cr != minus) -n else n }
    fun read(rows: List<List<String>>): ContactList {
        fun clean(s: String) = s.lowercase().replace(Regex("\\(.*?\\)|[₹:*]"), " ").replace(Regex("[\\s._]+"), " ").trim()
        val top = rows.take(12).indexOfFirst { r -> r.any { clean(it) in names.getValue("name") } }; require(top >= 0) { "I could not find a column called Name. The first row should say Name, Phone, Type and Balance." }
        val head = rows[top].map(::clean); val cols = names.mapValues { (_, words) -> head.indexOfFirst { it in words } }
        val seen = mutableSetOf<String>(); val people = mutableListOf<Contact>(); val skipped = mutableListOf<String>()
        rows.drop(top + 1).forEach { r -> fun cell(k: String) = cols.getValue(k).takeIf { it >= 0 }?.let { r.getOrNull(it) }.orEmpty().trim()
            val name = cell("name"); if (name.isEmpty() || Regex("(?i)(grand )?total").matches(name)) return@forEach
            val one = money(cell("balance")); val dr = money(cell("debit")); val cr = money(cell("credit")); if (one == null || dr == null || cr == null) { skipped += "$name: the balance is not a number"; return@forEach }
            val balance = one + kotlin.math.abs(dr) - kotlin.math.abs(cr); val group = cell("type").lowercase()
            val type = when { Regex("broker|dalal|दलाल").containsMatchIn(group) -> "BROKER"; Regex("supplier|creditor|seller|vendor|सप्लायर").containsMatchIn(group) -> "SUPPLIER"; group.isEmpty() && balance < 0 -> "SUPPLIER"; else -> "BUYER" }
            if (!seen.add("$type ${name.lowercase()}")) { skipped += "$name: it is in the list twice"; return@forEach }
            val phone = cell("phone").asciiDigits().filter(Char::isDigit).let { if (it.length == 12 && it.startsWith("91")) it.drop(2) else if (it.length == 11 && it.startsWith("0")) it.drop(1) else it }.takeIf { it.length == 10 }
            people += Contact(name.take(80), type, phone, balance, cell("gstin").uppercase().takeIf(GstRule::valid), cell("address").ifEmpty { null }) }
        return ContactList(people, skipped)
    }
}

/** "Twenty Seven Thousand Four Hundred Fifty Rupees Only", the way an Indian invoice says it. */
object AmountWords {
    private val ones = "Zero One Two Three Four Five Six Seven Eight Nine Ten Eleven Twelve Thirteen Fourteen Fifteen Sixteen Seventeen Eighteen Nineteen".split(" ")
    private val tens = "- - Twenty Thirty Forty Fifty Sixty Seventy Eighty Ninety".split(" ")
    private fun say(n: Long): String = when {
        n < 20 -> ones[n.toInt()]; n < 100 -> tens[(n / 10).toInt()] + if (n % 10 > 0) " " + ones[(n % 10).toInt()] else ""
        else -> { val (size, word) = when { n >= 10_000_000 -> 10_000_000L to "Crore"; n >= 100_000 -> 100_000L to "Lakh"; n >= 1000 -> 1000L to "Thousand"; else -> 100L to "Hundred" }; say(n / size) + " " + word + if (n % size > 0) " " + say(n % size) else "" }
    }
    fun of(paise: Long): String = say(paise / 100) + " Rupees" + (if (paise % 100 > 0) " and " + say(paise % 100) + " Paise" else "") + " Only"
}
