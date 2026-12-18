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
}
