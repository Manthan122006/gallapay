package com.axiom.gaddi.rules

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ExtractTest {
    private val parties = listOf(KnownName("r", "Rameshbhai", listOf("रमेशभाई", "રમેશભાઈ")), KnownName("s", "Shah Kirana", listOf("शाह किराना")), KnownName("p", "Patil Traders"))
    private val items = listOf(KnownName("w", "Gehu", listOf("gehun", "wheat", "गेहूं", "ઘઉં")), KnownName("m", "Moong Mogar A", listOf("moong mogar", "मूंग मोगर")), KnownName("d", "Masoor", listOf("मसूर")))
    private fun deal(s: String) = MandiReader.readDeal(s, parties, items)
    private fun check(s: String, party: String?, item: String?, qty: Long?, unit: MandiUnit?, rate: Long?, per: MandiUnit?) {
        val d = deal(s); assertEquals(s, listOf(party, item, qty, unit, rate, per), listOf(d.party.value, d.item.value, d.qtyMilli.value, d.unit.value, d.ratePaise.value, d.rateUnit.value))
    }

    @Test fun signatureSentence() = check("Rameshbhai ko 3 bori gehu dena, ₹2,760 per bori.", "r", "w", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun spokenNumberBeforeUnit() = check("Shah Kirana ko teen bori moong mogar, 92 rupaye kilo", "s", "m", 3000, MandiUnit.BORI, 92_00, MandiUnit.KG)
    @Test fun doMeansGiveUnlessBeforeAUnit() = check("Patil Traders ko do quintal masoor do, 8,400 rs per quintal", "p", "d", 2000, MandiUnit.QUINTAL, 8400_00, MandiUnit.QUINTAL)
    @Test fun hindi() = check("रमेशभाई को ३ बोरी गेहूं देना, ₹२,७६० प्रति बोरी", "r", "w", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun gujarati() = check("રમેશભાઈ ને ૩ બોરી ઘઉં, ₹૨,૭૬૦ પ્રતિ બોરી", "r", "w", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun unitBeforeRate() = check("Shah Kirana 500 kg wheat per quintal 2760", "s", "w", 500_000, MandiUnit.KG, 2760_00, MandiUnit.QUINTAL)
    @Test fun missingThingsStayMissing() {
        check("Kal milte hain", null, null, null, null, null, null)
        deal("Shah Kirana 3 bori wheat bhav 2760").let { assertEquals(2760_00L, it.ratePaise.value); assertEquals(Sure.CHECK, it.ratePaise.sure); assertNull(it.rateUnit.value) }
        assertEquals("Suresh", deal("Suresh ko 2 bori gehu").unknownName)
    }
    @Test fun misspeltNameNeedsChecking() = deal("Rameshbai ko 3 bori gehu").party.let { assertEquals("r", it.value); assertEquals(Sure.CHECK, it.sure) }
    @Test fun twoMatchingNamesAreLeftToTheOwner() = assertNull(MandiReader.match("Patil ko do bori", listOf(KnownName("1", "Patil Traders"), KnownName("2", "Patil Stores"))).value)

    @Test fun priceList() {
        val r = MandiReader.readPriceList("Aaj ka bhav\nMoong Mogar A - 91.50/kg\nGehu: ₹2,760 per quintal\nMasoor 8400\nCall 10 to 6", items)
        assertEquals(listOf("m", "w", "d"), r.take(3).map { it.item.value }); assertEquals(91_50L, r[0].ratePaise); assertNull(r[2].unit.value)
    }
    @Test fun bill() {
        val b = MandiReader.readBill("PATIL TRADERS\nBill No: PT-101   Date: 14/12/2026\nMasoor 2 quintal 8400\nSub total 16,800\nGrand Total ₹16,800.00\nA/C No: 5010 0000 9083\nIFSC HDFC0001234", parties)
        assertEquals("p", b.supplier.value); assertEquals("PT-101", b.billNo.value); assertEquals(16_800_00L, b.amountPaise.value)
        assertEquals(LocalDate.of(2026, 12, 14), b.date.value); assertEquals("501000009083", b.accountNo.value); assertEquals("HDFC0001234", b.ifsc.value)
    }
    @Test fun unreadableAccountIsReportedNotIgnored() {
        assertTrue(MandiReader.readBill("Bill No 7\nTotal 500\nA/C No: ~~~~", parties).accountUnread)
        assertFalse(MandiReader.readBill("Bill No 7\nTotal 500", parties).accountUnread)
        MandiReader.readBill("A/C 50100000009083 IFSC: HDFCO001234", parties).let { assertFalse(it.accountUnread); assertEquals("HDFC0001234", it.ifsc.value) }
    }
    @Test fun totalOnNextLineAndUnreadableBill() {
        assertEquals(9_500_00L, MandiReader.readBill("Total\n9,500", parties).amountPaise.value)
        MandiReader.readBill("~~ smudge ~~", parties).let { assertNull(it.amountPaise.value); assertNull(it.billNo.value); assertNull(it.accountNo.value) }
    }
}
