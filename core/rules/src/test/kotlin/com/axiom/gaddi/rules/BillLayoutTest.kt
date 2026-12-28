package com.axiom.gaddi.rules

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** The first text is exactly what the phone's reader returned for a real printed bill, with ₹ read as 7. */
class BillLayoutTest {
    private val krishan = "O Shop No. 12, Grain Market,\nShree Krishan Traders  Ahmedabad - 380001\n+91 98765 43210\nGrain for a Better Tomorrow\nsktraders@gmail.com\nTAX INVOICE\nBill No.  : SKT-1789  Buyer Name  :  Rameshbhai Patel\nDate  14 Dec 2024  Address  :  102, Vashi Market,\nNavi Mumbai - 400703\nGSTIN  :24ABCDE1234F1Z5\nGSTIN  : 27ABCDE5678G1Z4\nSr. No.  Commodity  Quantity  Rate ()  Amount (3)\n1  Moong Mogar A  10 Quintal  9,200.00  92,000.00\n2  Gehu Premium  5 Quintal  2,800.00  14,000.00\n3  Chana Desi  8 Quintal  2,500.00  20,000.00\nSub Total  1,26,000.00\nTotal Amount in Words:  GST (5%)  6,300.00\nOne Lakh Thirty Two Thousand\nThree Hundred Rupees Only.  Grand Total  71,32,300.00\nPayment Details\nKRISHAN\nUPI ID : sktraders@okaxis\nSHRS\nBank  : HDFC Bank\nA/C No. : 123456789012\nIFSC  : HDFCOO01234  AHME DABAD  Authorised Signatory\nScan to Verify Bill\nTrusted by Traders. Driven by Trust."
    private fun read(t: String, known: List<KnownName> = emptyList(), own: String = "") = MandiReader.readBill(t, known, true, own = own)

    @Test fun readsEverythingOnARealBill() {
        val r = read(krishan)
        assertEquals(listOf("Shree Krishan Traders", "SKT-1789", LocalDate.of(2024, 12, 14), 1_32_300_00L, "123456789012", "HDFC0001234", "24ABCDE1234F1Z5"), listOf(r.printedName.value, r.billNo.value, r.date.value, r.amountPaise.value, r.accountNo.value, r.ifsc.value, r.gstin))
        assertEquals("nothing is left for the owner to confirm", setOf(Sure.HIGH), setOf(r.printedName.sure, r.billNo.sure, r.date.sure, r.amountPaise.sure, r.accountNo.sure)); assertNull("this bill has no due date", r.dueDate.value); assertFalse(r.accountUnread)
    }
    @Test fun strayRupeeDigitNeedsProof() {
        val noWords = krishan.replace("One Lakh Thirty Two Thousand\nThree Hundred Rupees Only.  ", ""); read(noWords).amountPaise.let { assertEquals("the sums prove it", 1_32_300_00L to Sure.HIGH, it.value to it.sure) }
        read("Trader B\nBill No 5\nTotal 727,450").amountPaise.let { assertEquals("no proof, so it is shown", 7_27_450_00L to Sure.CHECK, it.value to it.sure) }
        read("Trader B\nMoong 70,000\nChana 1,000\nTotal 71,000").amountPaise.let { assertEquals("a real 7 stays", 71_000_00L to Sure.HIGH, it.value to it.sure) }
        read(krishan.replace("71,32,300", "1,82,300")).amountPaise.let { assertEquals("words disagree", Sure.CHECK, it.sure) }
    }
    @Test fun supplierIsNeverTheBuyerOrASimilarName() {
        assertEquals("k", read(krishan, listOf(KnownName("g", "Shree Ganesh Traders"), KnownName("k", "Shree Krishan Traders"))).supplier.value)
        read(krishan, listOf(KnownName("g", "Shree Ganesh Traders"), KnownName("r", "Rameshbhai Patel"))).let { assertNull(it.supplier.value); assertEquals("Shree Krishan Traders", it.printedName.value) }
        read(krishan.replace("Krishan Traders", "Krlshan Traders"), listOf(KnownName("k", "Shree Krishan Traders"))).let { assertEquals("one wrong letter is the same firm, shown for a look", "k" to Sure.CHECK, it.supplier.value to it.supplier.sure) }
        read("Bill To:\nRamesh Trading Co\nTAX INVOICE\nInvoice No: 5\nTotal 500").let { assertNull(it.printedName.value) }; assertNull(read("Ramesh Trading Co\nInvoice No: 5\nTotal 500", own = "Ramesh Trading Co").printedName.value)
        assertEquals("k", read(krishan.replace("Shree Krishan Traders", "~~~"), listOf(KnownName("k", "Krishna", listOf("24ABCDE1234F1Z5")))).supplier.value)
    }
    @Test fun datesInEveryCommonForm() { for (d in listOf("14 Dec 2024", "14-Dec-24", "14th December 2024", "Dec 14, 2024", "14/12/2024", "14.12.24", "14 / 12 / 2024", "2024-12-14", "14Dec2024")) assertEquals(d, LocalDate.of(2024, 12, 14), read("Bill No: 5\nDate : $d\nTotal 500").date.value) }
    @Test fun payBy() {
        read("Bill No: 5\nDue Date : 28 Dec 2024\nInvoice Date : 14 Dec 2024\nTotal 500").let { assertEquals(LocalDate.of(2024, 12, 28) to LocalDate.of(2024, 12, 14), it.dueDate.value to it.date.value) }
        read("Invoice No.  Invoice Date  Due Date\nOSA/26-27/0451  05-Dec-2026  20-Dec-2026\nTotal 500").let { assertEquals(LocalDate.of(2026, 12, 20) to LocalDate.of(2026, 12, 5), it.dueDate.value to it.date.value) }
        read("Cash Memo No. 318\nJeera  1,22,500.00\nGrand TotB5. 1,22,500.00\nRupees One Lakh Twenty Two Thousand Five Hundred Only").amountPaise.let { assertEquals(1_22_500_00L to Sure.HIGH, it.value to it.sure) }
        assertEquals(LocalDate.of(2024, 12, 29), read("Bill No: 5  Date: 14/12/2024\nPayment Terms: 15 days\nTotal 500").dueDate.value)
    }
    @Test fun billNumbersInOtherPlaces() {
        for ((t, n) in listOf("Invoice No. : SKT/24-25/1789" to "SKT/24-25/1789", "Bill No - A-102" to "A-102", "Inv No.: GST1024" to "GST1024", "Cash Memo No. 77" to "77", "Bill No.  Date\nSKT-9  14/12/2024" to "SKT-9", "Krishna Traders\nNo. 1789" to "1789", "Bill No  :  0042" to "0042")) assertEquals(t, n, read("$t\nTotal 500").billNo.value)
        for (t in listOf("TAX INVOICE\n12 Grain Market", "Bill Date: 14/12/2024", "Invoice\nSr. No.  Item", "Bill Amount 500")) assertNull(t, read("$t\nTotal 500").billNo.value)
    }
    /** Found on 18 Dec 2026: the camera read "Twenty" as "Tventy", so the words said 7,450 and beat the printed 27,450. */
    @Test fun aMisreadWordNeverChangesThePrintedTotal() {
        val t = "TraderB\nBill No: TB-101  Date: 18/12/2026\nItem  Bori Kg Rate  Amount\nMoong Mogar A  3  300 91.50  27,450.00\nTotal  27,450.00\nTventy Seven Thousand Four Hundred Fifty Rupees Only\nPay to\nA/C No: 50100000004471"
        read(t).amountPaise.let { assertEquals(27_450_00L to Sure.HIGH, it.value to it.sure) }
        read(t.replace("91.50  27,450.00", "")).amountPaise.let { assertEquals("nothing else proves it, so it is shown", 27_450_00L to Sure.CHECK, it.value to it.sure) }
    }
    @Test fun noGarbledWordEverMakesAWrongTotalCertain() {
        val amounts = listOf(27_450L to "Twenty Seven Thousand Four Hundred Fifty", 17_200L to "Seventeen Thousand Two Hundred", 1_32_300L to "One Lakh Thirty Two Thousand Three Hundred", 35_500L to "Thirty Five Thousand Five Hundred", 2_15_640L to "Two Lakh Fifteen Thousand Six Hundred Forty", 72_000L to "Seventy Two Thousand", 12_00_000L to "Twelve Lakh")
        var tried = 0
        for ((n, words) in amounts) { val w = words.split(" "); val f = Money.format(n * 100).removePrefix("₹")
            for (i in w.indices) for (bad in listOf("", "Tv" + w[i].drop(2), w[i].dropLast(1) + "x", w[i] + ".", "l" + w[i].drop(1), w[i].take(2) + " " + w[i].drop(2)))
                for (item in listOf("", "Moong  $f.00\n")) for (shown in listOf(f, "7$f", "2$f")) for (gap in listOf(" ", "\n")) {
                    val text = "Patel Traders\nBill No 5\n${item}Total  $shown.00\n" + w.toMutableList().also { it[i] = bad }.joinToString(" ").replaceFirst(" ", gap) + " Rupees Only"
                    read(text).amountPaise.let { tried++; assertFalse("$text -> $it", it.sure == Sure.HIGH && it.value != n * 100) }
                } }
        assertTrue(tried > 1500)
    }

    private val goods = listOf(KnownName("m", "Moong Mogar A", listOf("moong mogar", "moong")), KnownName("s", "Masoor"))
    private fun table(t: String) = MandiReader.readGoods(t, goods).map { listOf(it.item.value ?: it.name, it.qtyMilli, it.unit, it.ratePaise, it.rateUnit, it.amountPaise) }
    @Test fun goodsLinesAreReadWhenTheSumProvesThem() {
        val bill = "Trader B\nBill No: TB-101  Date: 18/12/2026\nSr  Item  HSN  Bags  Qty (kg)  Rate/kg  Amount\n1  Moong Mogar A  0713  3  300  91.50  27,450.00\n2. Masoor  0713  2  200  84  16,800\n3 Toor Dal  5  500 kg  102.25/kg  51,125\nTotal Bags 10\nTotal  95,375\nA/C No: 50100000004471"
        assertEquals(listOf(listOf("m", 300_000L, MandiUnit.KG, 91_50L, MandiUnit.KG, 27_450_00L), listOf("s", 200_000L, MandiUnit.KG, 84_00L, MandiUnit.KG, 16_800_00L), listOf("Toor Dal", 500_000L, MandiUnit.KG, 102_25L, MandiUnit.KG, 51_125_00L)), table(bill))
    }
    @Test fun aGoodsLineIsNeverInvented() {
        assertEquals("a misread digit breaks the sum, so nothing is given", emptyList<Any>(), table("1 Moong Mogar A 300 91.50 27,950")); assertEquals(emptyList<Any>(), table("Shop 12, Plot 5, Sector 60, Vashi\nPh 98200 12345 10 5\nMoong Mogar A 3 bori\nTotal 10 20 200"))
        assertEquals("with no unit printed, none is guessed", listOf(listOf("m", 300_000L, null, 91_50L, null, 27_450_00L)), table("Moong Mogar A 300 91.50 27450")); assertEquals(listOf(listOf("m", 3_000L, MandiUnit.QUINTAL, 9150_00L, MandiUnit.QUINTAL, 27_450_00L)), table("Moong Mogar A  3 qtl  9150/qtl  27,450"))
    }
}
