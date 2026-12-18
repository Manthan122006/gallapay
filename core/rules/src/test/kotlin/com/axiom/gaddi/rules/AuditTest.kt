package com.axiom.gaddi.rules

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** Each test is a failure found in the audit of 18 Dec 2026. */
class AuditTest {
    private val sup = listOf(KnownName("g", "Shree Ganesh Traders"), KnownName("b", "Trader B"))
    private fun amount(t: String, photo: Boolean = false) = MandiReader.readBill(t, sup, photo).amountPaise.let { it.value to it.sure }

    @Test fun countsAreNotMoney() { assertEquals(27_450_00L to Sure.HIGH, amount("Trader B\nTotal 27,450\nTotal 15 bags")); assertEquals(48_000_00L to Sure.HIGH, amount("Trader B\nTotal Amount 48,000\nTotal Bags: 5")); assertNull(amount("Trader B\nTotal Bags: 5").first) }
    @Test fun lettersInsideAFigureAreRepairedAndShown() = assertEquals(27_450_00L to Sure.CHECK, amount("Trader B\nTotal 27,45O"))
    @Test fun aBiggerFigureOnTheBillRaisesADoubt() = assertEquals(Sure.CHECK, amount("Trader B\nTotal 27,450\nPrevious Balance 10,000\nNet Payable 37,450").second)
    @Test fun brokenCommasRaiseADoubt() = assertEquals(Sure.CHECK, amount("Trader B\nTotal 27,45").second)
    @Test fun aPhotoIsCertainOnlyWhenItsOwnSumsAgree() {
        val good = "Shree Ganesh Traders\nMoong Mogar  300 kg  92.00  27,600.00\nChana Dal  200 kg  78.50  15,700.00\nSub Total  43,300.00\nCGST 2.5%  1,082.50\nSGST 2.5%  1,082.50\nGrand Total  45,465.00\nTotal Bags: 5"
        assertEquals(45_465_00L to Sure.HIGH, amount(good, true)); assertEquals("a lost digit must be noticed", 5_465_00L to Sure.CHECK, amount(good.replace("45,465", "5,465"), true))
        assertEquals("handwriting that lost its first digit", 7_450_00L to Sure.CHECK, amount("TYaderB\nMoong mogar 3 bori\nrate 92/ kg\nTotal 7,450", true))
        assertEquals("one line equal to the total agrees", 27_450_00L to Sure.HIGH, amount("Trader B\nMoong 3 bori 27,450\nTotal 27,450", true))
    }
    @Test fun rateSaidBeforeBhav() {
        fun r(t: String) = MandiReader.readDeal(t, emptyList(), emptyList()).let { listOf(it.qtyMilli.value, it.ratePaise.value) }
        for (t in listOf("3 bori gehu 2760 ka bhav", "3 bori gehu 2760 ke bhav se", "3 बोरी गेहूं 2760 का भाव", "तीन बोरी गेहूं सत्ताइस सौ साठ के भाव से", "3 બોરી ઘઉં 2760 ના ભાવે", "2760 ke bhav 3 bori gehu", "3 bori gehu bhav 2760")) assertEquals(t, listOf<Long?>(3000, 2760_00), r(t))
        assertEquals("the owner is asked to look, and says per what", Sure.CHECK to null, MandiReader.readDeal("3 bori gehu 2760 ka bhav", emptyList(), emptyList()).let { it.ratePaise.sure to it.rateUnit.value }); assertEquals(listOf<Long?>(3000, 92_00), r("3 bori moong 92 rupaye kilo"))
    }
    @Test fun advanceCountsTowardsCredit() {
        assertTrue(CreditRule.check(-60_000_00, 1_00_000_00, 50_000_00, null, 30).isEmpty())
        assertEquals("₹1,20,000 new − ₹60,000 advance = ₹60,000. Limit is ₹50,000, over by ₹10,000.", CreditRule.check(-60_000_00, 1_20_000_00, 50_000_00, null, 30).single().reason)
    }
    @Test fun hugeNumbersAreRefusedNotFatal() {
        val x = Trade.lineTotal(Quantity.parse("987654321")!!, MandiUnit.KG, Money.parse("9876543210")!!, MandiUnit.KG, null); assertNull(x.amountPaise); assertTrue(x.explanation.contains("too large"))
        assertNull(Trade.perQuintal(Money.parse("999999999999")!!, MandiUnit.BORI, 1)); assertNull(Trade.lineTotal(Quantity.parse("999999999")!!, MandiUnit.BORI, 1, MandiUnit.KG, Quantity.parse("999999999")).amountPaise)
        assertEquals(2_76_000_00L, Trade.lineTotal(100_000, MandiUnit.BORI, 2760_00, MandiUnit.BORI, null).amountPaise)
    }
    private val day = LocalDate.of(2026, 12, 14); private val acc = AccountFacts("50100000004471")
    private fun check(amount: Long, ex: List<OwnerException> = emptyList(), account: AccountFacts = acc, earlier: List<EarlierBill> = emptyList(), slip: SlipFacts = SlipFacts("PU-1", 27_600_00)) = BillRule.check(BillFacts("x", "b", "B-1", amount, day, null), earlier, slip, account, ex)
    @Test fun ownerMayAcceptOneExactDifference() {
        val f = check(28_980_00).findings.single(); assertEquals(Rule.AMOUNT_DIFFERS, f.rule); assertEquals(Decision.HOLD, f.decision); val ok = listOf(OwnerException(f.rule, f.relatedId!!, "GST on the bill"))
        assertEquals(Decision.PAY, check(28_980_00, ok).decision); assertEquals("a different amount asks again", Decision.HOLD, check(29_980_00, ok).decision); assertEquals("a return since then asks again", Decision.HOLD, check(28_980_00, ok, slip = SlipFacts("PU-1", 27_600_00, 1_000_00)).decision)
        assertEquals("never clears a changed account", Decision.HOLD, check(28_980_00, ok, AccountFacts("50100000004471", "50100000009083")).decision)
        assertEquals("never clears a repeat bill", Decision.BLOCK, check(28_980_00, ok, earlier = listOf(EarlierBill("e", "b", "B-1", 5, day))).decision)
        assertFalse("a purchase already billed cannot be accepted this way", check(27_600_00, slip = SlipFacts("PU-1", 27_600_00, billedBy = "A-1")).findings.any { it.rule in BillRule.ALLOWABLE })
    }
}
