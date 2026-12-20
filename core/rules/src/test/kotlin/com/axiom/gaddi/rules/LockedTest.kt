package com.axiom.gaddi.rules

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class LockedTest {
    private fun seal(b: ByteArray, p: String = "mandi 2026") = ByteArrayOutputStream().also { o -> Locked.writer(o, p).use { it.write(b) } }.toByteArray()
    private fun open(b: ByteArray, p: String = "mandi 2026") = Locked.reader(b.inputStream(), p).readBytes()
    private val big = ByteArray(2_500_000) { (it * 31 % 251).toByte() }

    @Test fun whatGoesInComesOut() { for (b in listOf(ByteArray(0), byteArrayOf(7), big, ByteArray(1 shl 20) { 3 })) assertArrayEquals(b, open(seal(b))) }
    @Test fun sameWordsNeverLookTheSame() { assertFalse(seal(byteArrayOf(1, 2, 3)).contentEquals(seal(byteArrayOf(1, 2, 3)))); assertFalse(String(seal("Shah Kirana".toByteArray()), Charsets.ISO_8859_1).contains("Shah")) }
    @Test fun wrongPasswordIsRefused() { assertThrows(Locked.WrongPassword::class.java) { open(seal(big), "mandi 2025") } }
    @Test fun damageIsNeverReadAsIfItWereWhole() {
        val x = seal(big); val piece = (1 shl 20) + 20
        for (cut in listOf(x.size - 1, 23 + piece, 23 + 2 * piece, 30, 10)) assertThrows("cut at $cut", IllegalArgumentException::class.java) { open(x.copyOf(cut)) }
        assertThrows("a changed byte", IllegalArgumentException::class.java) { open(x.copyOf().also { it[1_700_000] = (it[1_700_000] + 1).toByte() }) }
        val swapped = x.copyOfRange(0, 23) + x.copyOfRange(23 + piece, 23 + 2 * piece) + x.copyOfRange(23, 23 + piece) + x.copyOfRange(23 + 2 * piece, x.size); assertThrows("pieces swapped", IllegalArgumentException::class.java) { open(swapped) }
        assertThrows("something added", IllegalArgumentException::class.java) { open(x + 1) }; assertThrows(IllegalArgumentException::class.java) { open("hello there, not ours at all".toByteArray()) }
    }
    @Test fun codesSurviveBeingReadOut() { val c = Locked.code(); assertEquals(14, c.length); assertEquals(c, Locked.tidyCode(c.lowercase().replace("-", " "))); assertNull(Locked.tidyCode("ABCD")); assertNotNull(Locked.weak("1234")); assertNotNull(Locked.weak("aaaaaaaa")); assertNotNull(Locked.weak("Password")); assertNull(Locked.weak("moong mogar 92")) }

    @Test fun excelFileReadsBackWithHindiAndNumbers() {
        val o = ByteArrayOutputStream(); Sheets.write(o, listOf(Table("Balances", listOf("Name", "Phone", "Balance"), listOf(listOf("शाह किराना & Sons <1>", "9812345678", BigDecimal("27600.50")), listOf("=1+1", null, BigDecimal("-900"))))))
        assertEquals(listOf(listOf("Name", "Phone", "Balance"), listOf("शाह किराना & Sons <1>", "9812345678", "27600.5"), listOf("=1+1", "", "-900")), Sheets.read(o.toByteArray()))
    }
    @Test fun csvWithQuotesAndOtherSeparators() { assertEquals(listOf(listOf("Name", "Balance"), listOf("Shah, \"Big\" Kirana", "1,200")), Sheets.read("\uFEFFName,Balance\r\n\"Shah, \"\"Big\"\" Kirana\",\"1,200\"\r\n\r\n".toByteArray())); assertEquals(listOf("a", "b"), Sheets.read("a;b\n1;2".toByteArray())[0]); assertThrows(IllegalArgumentException::class.java) { Sheets.read(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 1, 2)) } }
    @Test fun peopleComeWithTheirBalances() {
        val l = ContactReader.read(listOf(listOf("Rameshbhai Trading"), listOf("Party Name", "Group", "Mobile No.", "Closing Balance", "GSTIN"), listOf("Shah Kirana", "Sundry Debtors", "+91 98123 45678", "27,600.00 Dr", "27ABCDE1234F1Z5"), listOf("Trader B", "Sundry Creditors", "123", "18,300 Cr", "bad"), listOf("Maheshbhai", "Broker", "", "", ""), listOf("Odd One", "", "", "abc", ""), listOf("shah kirana", "Sundry Debtors", "", "5", ""), listOf("Unknown Seller", "", "", "-900", ""), listOf("Grand Total", "", "", "99", "")))
        assertEquals(listOf(Contact("Shah Kirana", "BUYER", "9812345678", 27_600_00, "27ABCDE1234F1Z5", null), Contact("Trader B", "SUPPLIER", null, -18_300_00, null, null), Contact("Maheshbhai", "BROKER", null, 0, null, null), Contact("Unknown Seller", "SUPPLIER", null, -900_00, null, null)), l.people); assertEquals(2, l.skipped.size)
        val two = ContactReader.read(listOf(listOf("Name", "Debit", "Credit"), listOf("A", "500", ""), listOf("B", "", "700"))); assertEquals(listOf(500_00L, -700_00L), two.people.map { it.balancePaise }); assertThrows(IllegalArgumentException::class.java) { ContactReader.read(listOf(listOf("1", "2"))) }
    }
    @Test fun amountsInWords() { assertEquals("Twenty Seven Thousand Four Hundred Fifty Rupees Only", AmountWords.of(27_450_00)); assertEquals("One Crore Two Lakh Three Rupees and Five Paise Only", AmountWords.of(1_02_00_003_05)); assertEquals("Zero Rupees Only", AmountWords.of(0)) }
    @Test fun dalaliEachWay() {
        fun d(p: DalaliPer, v: Long?, u: MandiUnit, q: Long, bag: Long?) = Dalali.of(p, v, 27_600_00, q, u, bag)
        assertEquals(276_00L, d(DalaliPer.PERCENT, 100, MandiUnit.BORI, 3000, 100_000)); assertEquals(60_00L, d(DalaliPer.BAG, 20_00, MandiUnit.BORI, 3000, null)); assertEquals(15_00L, d(DalaliPer.QUINTAL, 10_00, MandiUnit.BORI, 3000, 50_000)); assertEquals(120_00L, d(DalaliPer.BAG, 20_00, MandiUnit.QUINTAL, 3000, 50_000)); assertNull(d(DalaliPer.BAG, 20_00, MandiUnit.KG, 3000, null)); assertNull(d(DalaliPer.PERCENT, null, MandiUnit.KG, 3000, null)) }
    @Test fun payLinkIsWhatUpiAppsExpect() {
        assertEquals("upi://pay?pa=ramesh@okhdfc&pn=Ramesh%20%26%20Sons&am=27600.50&cu=INR&tn=DS-0001", PayMe("ramesh@okhdfc", "Ramesh & Sons", 27_600_50, "DS-0001").link); assertTrue("am=100000.00&" in PayMe("a.b@ybl", "x", 1_00_000_00, "n").link)
        assertFalse("too much for UPI, so the buyer types it", "am=" in PayMe("a.b@ybl", "x", 1_00_000_01, "n").link); assertTrue("pn=%E0%A4%B0" in PayMe("a.b@ybl", "रमेश", 100, "n").link)
        for (bad in listOf("ramesh", "a@b", "x y@ybl", "a@ybl&am=1", "name@ok.hdfc", "@ybl")) assertFalse(bad, PayMe.valid(bad)); for (ok in listOf("98200.12345@ybl", "gaddi-1@okicici")) assertTrue(ok, PayMe.valid(ok))
    }
}
