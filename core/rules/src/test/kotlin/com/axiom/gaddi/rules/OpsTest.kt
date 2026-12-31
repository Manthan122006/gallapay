package com.axiom.gaddi.rules

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class OpsTest {
    private val d = LocalDate.of(2026, 12, 16)
    private fun m(a: Long, ago: Long) = Movement("m$a-$ago", "x", a, d.minusDays(ago))

    @Test fun marginWarnsBelowMinimumAndOnLoss() {
        assertEquals(500L, MarginRule.of(105_00, 100_00)!!.bp); assertNull(MarginRule.check(105_00, 100_00, 500)); assertTrue(MarginRule.check(104_00, 100_00, 500)!!.reason.contains("4%"))
        assertTrue(MarginRule.check(90_00, 100_00, null)!!.reason.startsWith("You lose ₹10")); assertNull(MarginRule.check(90_00, null, 500)); assertEquals("2.5%", MarginRule.percent(250))
    }
    @Test fun moneySettlesOldestSaleFirst() {
        val rows = listOf(m(1000_00, 40), m(500_00, 10), m(-1200_00, 5))
        assertEquals(listOf(300_00L), Settlement.open(rows).map { it.leftPaise }); assertEquals(30L, Settlement.averageDaysToPay(rows))
        assertTrue(Settlement.open(listOf(m(-500_00, 9), m(500_00, 3))).isEmpty()); assertNull(Settlement.averageDaysToPay(listOf(m(1_00, 1))))
    }
    @Test fun scoreSuggestsHigherRateForLatePayersAndLowerForGrowingOnes() {
        assertEquals(200L, ScoreRule.of(listOf(m(1000_00, 50), m(-1000_00, 10)), d).ratePaiseHint)
        val good = ScoreRule.of(listOf(m(1000_00, 50), m(-1000_00, 45), m(5000_00, 10), m(-5000_00, 6)), d)
        assertEquals(Trend.UP, good.trend); assertEquals(-100L, good.ratePaiseHint); assertEquals(5000_00L, good.suggestedLimitPaise)
        ScoreRule.of(emptyList(), d).let { assertEquals(Trend.NEW, it.trend); assertNull(it.suggestedLimitPaise) }
    }
    @Test fun needSubtractsStockAndGoodsOnTheWay() { assertEquals(200_000L, Need("i", 500_000, 200_000, 100_000).buyGrams); assertEquals(0L, Need("i", 1, 5, 0).buyGrams); assertEquals(500L, Need("i", 500, -300, 0).buyGrams) }
    @Test fun remindersStepUpAndNeverRepeat() {
        assertNull(ReminderRule.next(-1, emptySet())); assertEquals(ReminderStep.POLITE, ReminderRule.next(2, emptySet())); assertNull(ReminderRule.next(2, setOf(ReminderStep.POLITE)))
        assertEquals(ReminderStep.FIRM, ReminderRule.next(9, setOf(ReminderStep.POLITE))); assertEquals(ReminderStep.CALL, ReminderRule.next(40, setOf(ReminderStep.FIRM)))
    }
    @Test fun budgetAndCashNeedTheOwnerAndAReason() {
        val week = CashRule.weekStart(d); assertEquals(LocalDate.of(2026, 12, 14), week)
        assertNull(CashRule.budget(100, 900, 1000, week)); assertNull(CashRule.budget(100, 900, null, week)); val over = CashRule.budget(27_600_00, 30_000_00, 50_000_00, week)!!
        val bill = BillFacts("n", "s", "1", 27_600_00, d, null); fun v(e: List<OwnerException>) = BillRule.check(bill, emptyList(), SlipFacts("P", 27_600_00), AccountFacts("501000004471"), e, listOf(over))
        assertEquals(Decision.HOLD, v(emptyList()).decision); assertEquals(Decision.PAY, v(listOf(OwnerException(Rule.WEEKLY_BUDGET, "week:$week", "Festival stock"))).decision)
        assertEquals(Decision.HOLD, v(listOf(OwnerException(Rule.WEEKLY_BUDGET, "week:2026-12-07", "old week"))).decision)
        CashRule.cash(80_00, CashPlan(100_00, 50_00, 0, 0), week)!!.let { assertEquals(Decision.HOLD, it.decision); assertTrue(it.reason.contains("₹50 is free now")); assertEquals(30_00L, it.impactPaise); assertTrue(it.next.startsWith("Pay ₹50 now and ₹30 later")) }; assertNull(CashRule.cash(50_00, CashPlan(100_00, 50_00, 0, 0), week))
    }
    @Test fun ownLimitsCannotSmuggleInOtherRules() {
        val fake = Finding(Rule.ACCOUNT_CHANGED, Decision.PAY, "x"); assertTrue(BillRule.check(BillFacts("n", "s", "1", 1, d, null), emptyList(), SlipFacts("P", 1), AccountFacts("501000004471"), ownLimits = listOf(fake)).findings.isEmpty())
    }
    @Test fun gstSplitsByState() {
        assertEquals(Tax(1000_00, 25_00, 25_00, 0), GstRule.of(1000_00, 500, "27ABCDE1234F1Z5", "27XXXXX1234X1Z5")); assertEquals(50_00L, GstRule.of(1000_00, 500, "27A", "24B").igstPaise)
        assertTrue(GstRule.valid("27ABCDE1234F1Z5")); assertFalse(GstRule.valid("27ABC")); assertEquals(0L, GstRule.of(1000_00, 0, null, null).taxPaise)
    }
    @Test fun dalaliAndTiers() { assertEquals(276_00L, Dalali.of(27_600_00, 100)); assertNull(Dalali.of(1, null)); assertEquals(92_00L, TierRule.rate(92_00, 4, 4, 2_00)); assertEquals(94_00L, TierRule.rate(92_00, 3, 4, 2_00)) }
    @Test fun messagesCarryExactFiguresInEveryLanguage() = Tongue.entries.forEach { t ->
        assertTrue(Words.reply(t, "Shah", "Moong", "3", MandiUnit.BORI, 92_00, MandiUnit.KG, true).contains("₹92/")); ReminderStep.entries.forEach { s -> assertTrue(Words.reminder(t, s, "Shah", 27_600_00).contains("₹27,600")) }
        assertTrue(Words.readBack(t, "Shah", "3", MandiUnit.BORI, "Moong", 27_600_00, 5_200_00).contains("₹5,200")); assertFalse(Words.readBack(t, "S", "3", MandiUnit.BORI, "M", 1_00, null).contains("₹5,200"))
    }
    @Test fun joinedNamesMatchButNeedALook() = MandiReader.match("TraderB Bill No 1", listOf(KnownName("a", "Trader A"), KnownName("b", "Trader B"))).let { assertEquals("b", it.value); assertEquals(Sure.CHECK, it.sure) }
    @Test fun readsDueDateApartFromBillDate() {
        MandiReader.readBill("Bill No: T-9\nDue date: 26/12/2026\nDate: 16/12/2026\nTotal 500", emptyList()).let { assertEquals(LocalDate.of(2026, 12, 26), it.dueDate.value); assertEquals(d, it.date.value); assertEquals(500_00L, it.amountPaise.value) }
        assertNull(MandiReader.readBill("Bill No: T-9 Date: 16/12/2026\nTotal 500", emptyList()).dueDate.value)
    }
    @Test fun readsSameAsLastTimeDeliveryAndPromise() {
        fun r(s: String) = MandiReader.readDeal(s, emptyList(), emptyList())
        r("Shah ko 3 bori moong, kal jaisa rate").let { assertEquals("kal jaisa rate", it.sameAsLast); assertNull(it.deliverIn.value) }
        r("3 bori moong kal bhejna, 92 rs kilo, 10 din mein payment").let { assertNull(it.sameAsLast); assertEquals(1, it.deliverIn.value); assertEquals(Sure.CHECK, it.deliverIn.sure); assertEquals(10, it.payIn.value); assertEquals(3000L, it.qtyMilli.value); assertEquals(92_00L, it.ratePaise.value) }
        assertEquals("wahi purana", r("wahi purana 3 bori").sameAsLast); assertNull(r("3 bori moong 92 rs kilo same").sameAsLast)
    }
}
