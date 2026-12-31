package com.axiom.gaddi.rules

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** Illustrative test data only: no real supplier, account or bill. */
class RulesTest {
    private val day = LocalDate.of(2026, 12, 16)
    private val bill = BillFacts("new", "s1", "T-300", 27_600_00, day, "50100000004471")
    private val slip = SlipFacts("DS-1", 27_600_00)
    private val saved = AccountFacts("50100000004471")
    private fun old(no: String, amount: Long, daysAgo: Long, supplier: String = "s1", id: String = no) = EarlierBill(id, supplier, no, amount, day.minusDays(daysAgo))
    private fun rules(v: Verdict) = v.findings.map { it.rule }

    @Test fun cleanBillIsPayReady() = BillRule.check(bill, emptyList(), slip, saved).let { assertEquals(Decision.PAY, it.decision); assertEquals(3, it.passed.size) }

    @Test fun changedAccountOnBillHolds() = assertEquals(listOf(Rule.ACCOUNT_CHANGED), rules(BillRule.check(bill.copy(accountNo = "50100000009083"), emptyList(), slip, saved)))
    @Test fun changedAccountInMessageHoldsEvenIfBillIsFine() = BillRule.check(bill, emptyList(), slip, saved.copy(openClaim = "50100000009083")).let {
        assertEquals(Decision.HOLD, it.decision); assertTrue(it.findings[0].reason.contains("••9083")); assertFalse(it.findings[0].reason.contains("5010"))
    }
    @Test fun accountSpacingAndGujaratiDigitsAreTheSameAccount() = assertEquals(Decision.PAY, BillRule.check(bill.copy(accountNo = "૫૦૧૦ 0000 0044 71"), emptyList(), slip, saved).decision)
    @Test fun noSavedAccountHolds() = assertEquals(Decision.HOLD, BillRule.check(bill, emptyList(), slip, AccountFacts(null)).decision)

    /** Changed on purpose from Gaddi 0.7: a number alone is not proof, because suppliers restart their numbering every year. */
    @Test fun sameNumberAloneIsHeldButWithTheSameAmountOrDateIsBlocked() {
        assertEquals(Decision.HOLD, BillRule.check(bill, listOf(old("t 300", 1_00, 400)), slip, saved).decision)
        assertEquals(Decision.BLOCK, BillRule.check(bill, listOf(old("t 300", 27_600_00, 400)), slip, saved).decision); assertEquals(Decision.BLOCK, BillRule.check(bill, listOf(old("t 300", 1_00, 0)), slip, saved).decision)
    }
    @Test fun theSameDocumentIsBlockedUnderAnyNumberAndCannotBeExcused() {
        val e = old("OTHER", 5_00, 90).copy(docHash = "h"); val v = BillRule.check(bill.copy(docHash = "h"), listOf(e), slip, saved, listOf(OwnerException(Rule.SAME_DOCUMENT, "OTHER", "really new")))
        assertEquals(Decision.BLOCK, v.decision); assertEquals(listOf(Rule.SAME_DOCUMENT), rules(v)); assertEquals(27_600_00L, v.findings[0].impactPaise)
        assertEquals(Decision.PAY, BillRule.check(bill.copy(docHash = "h"), listOf(e.copy(docHash = null)), slip, saved).decision)
    }
    @Test fun lookalikeNumberIsHeldAndARealRepeatOrderIsNot() {
        assertEquals(listOf(Rule.SIMILAR_BILL), rules(BillRule.check(bill, listOf(old("T-3O0", 27_600_00, 60)), slip, saved)))
        assertEquals("next month's order for the same goods", Decision.PAY, BillRule.check(bill, listOf(old("T-299", 27_600_00, 30)), slip, saved).decision)
    }
    @Test fun sameAmountIsHeldAtSevenDaysNotEight() {
        assertEquals(Decision.HOLD, BillRule.check(bill, listOf(old("X1", 27_600_00, 7)), slip, saved).decision)
        assertEquals(Decision.PAY, BillRule.check(bill, listOf(old("X1", 27_600_00, 8)), slip, saved).decision)
    }
    @Test fun anotherSuppliersBillIsNotADuplicate() = assertEquals(Decision.PAY, BillRule.check(bill, listOf(old("T-300", 27_600_00, 1, "s2")), slip, saved).decision)
    @Test fun unconfirmedSupplierHoldsAndIsNotCalledDuplicate() = assertEquals(listOf(Rule.SUPPLIER_UNCONFIRMED), rules(BillRule.check(bill.copy(supplierId = null), listOf(old("T-300", 27_600_00, 1)), slip, saved)))

    @Test fun exceptionClearsOnlyThatDuplicate() {
        val earlier = listOf(old("X1", 27_600_00, 2), old("X2", 27_600_00, 3))
        val one = OwnerException(Rule.DUPLICATE_AMOUNT, "X1", "Second truck")
        BillRule.check(bill, earlier, slip, saved, listOf(one)).let { assertEquals(Decision.HOLD, it.decision); assertEquals("X2", it.findings.single().relatedId) }
        assertEquals(Decision.PAY, BillRule.check(bill, earlier.take(1), slip, saved, listOf(one)).decision)
        assertEquals(Decision.HOLD, BillRule.check(bill, earlier.take(1), slip, saved, listOf(one.copy(reason = " "))).decision)
    }
    @Test fun exceptionNeverClearsAccountOrDealHold() {
        val v = BillRule.check(bill.copy(accountNo = "9083", amountPaise = 28_000_00), emptyList(), slip, saved,
            listOf(OwnerException(Rule.ACCOUNT_CHANGED, "", "ok"), OwnerException(Rule.AMOUNT_DIFFERS, "DS-1", "ok")))
        assertEquals(setOf(Rule.ACCOUNT_CHANGED, Rule.AMOUNT_DIFFERS), rules(v).toSet())
    }
    @Test fun returnsReduceWhatTheBillShouldBe() {
        assertEquals(Decision.PAY, BillRule.check(bill.copy(amountPaise = 25_000_00), emptyList(), slip.copy(returnsPaise = 2_600_00), saved).decision)
        assertTrue(BillRule.check(bill, emptyList(), slip.copy(returnsPaise = 2_600_00), saved).findings.single().reason.contains("₹2,600 more"))
    }
    @Test fun sameTotalWithWrongQuantityOrRateStillHolds() {
        val deal = slip.copy(line = TradeLine(3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000))
        fun check(l: TradeLine) = BillRule.check(bill.copy(line = l), emptyList(), deal, saved)
        assertEquals(2, check(TradeLine(2000, MandiUnit.BORI, 138_00, MandiUnit.KG, 100_000)).findings.size)
        assertEquals(Decision.PAY, check(TradeLine(3000, MandiUnit.QUINTAL, 9_200_00, MandiUnit.QUINTAL)).decision)
    }
    @Test fun oneDealCannotBePaidTwiceUnderAnotherBillNumber() {
        val v = BillRule.check(bill, listOf(old("OTHER", 27_600_00, 30)), slip.copy(billedBy = "OTHER"), saved)
        assertEquals(Decision.HOLD, v.decision); assertTrue(v.findings.single().reason.contains("already covered by bill OTHER"))
    }
    @Test fun missingFieldsAndMissingSlipHold() {
        assertEquals(Decision.HOLD, BillRule.check(bill.copy(billNo = " "), emptyList(), slip, saved).decision)
        assertEquals(Decision.HOLD, BillRule.check(bill.copy(amountPaise = null), emptyList(), slip, saved).decision)
        assertEquals(Decision.HOLD, BillRule.check(bill, emptyList(), null, saved).decision)
    }

    @Test fun creditWarnsOnlyAboveLimit() {
        assertEquals("₹27,600 due + ₹27,600 new = ₹55,200. Limit is ₹50,000, over by ₹5,200.", CreditRule.check(27_600_00, 27_600_00, 50_000_00, null, null).single().reason)
        assertTrue(CreditRule.check(22_400_00, 27_600_00, 50_000_00, null, null).isEmpty())
        assertEquals(Rule.OVERDUE, CreditRule.check(1_00, 0, null, 31, 30).single().rule)
        assertTrue(CreditRule.check(0, 1_00, null, 99, 30).isEmpty())
    }

    @Test fun moneyUsesIndianGrouping() {
        assertEquals("₹1,63,800", Money.format(1_63_800_00)); assertEquals("₹91.50", Money.format(91_50)); assertEquals("₹999", Money.format(999_00))
        assertEquals("₹12,34,56,789", Money.format(12_34_56_789_00)); assertEquals("−₹1,000", Money.format(-1000_00))
        assertEquals(2760_00L, Money.parse("₹2,760")); assertEquals(120_00L, Money.parse("१२०")); assertNull(Money.parse("1.234")); assertNull(Money.parse("-5"))
    }
    @Test fun totalsForEveryUnitAndNoGuessedBagWeight() {
        assertEquals(8_280_00L, Trade.lineTotal(3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI, null).amountPaise)
        assertEquals(27_600_00L, Trade.lineTotal(3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000).amountPaise)
        assertEquals(13_800_00L, Trade.lineTotal(3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 50_000).amountPaise)
        assertEquals(5_000_00L, Trade.lineTotal(50_000, MandiUnit.KG, 10_000_00, MandiUnit.QUINTAL, null).amountPaise)
        assertNull(Trade.lineTotal(3000, MandiUnit.BORI, 92_00, MandiUnit.KG, null).amountPaise)
        assertEquals(9_200_00L, Trade.perQuintal(92_00, MandiUnit.KG, null)); assertNull(Trade.perQuintal(1, MandiUnit.BORI, null))
    }

    @Test fun supplierRankingExplainsAndWarns() {
        val g = List(6) { Quality.GOOD }; val p = List(6) { Quality.POOR }
        val r = SupplierRule.rank(listOf(SupplierQuote("c", "Cheap", 9000_00, p, 1), SupplierQuote("g", "Good", 9150_00, g, 5), SupplierQuote("u", "Unknown unit", null, g, 9)))
        assertEquals(listOf("g", "c"), r.map { it.quote.supplierId })
        assertEquals("Last 2 deliveries from Cheap were poor. Buy anyway?", r[1].qualityWarning); assertNull(r[0].qualityWarning)
        assertTrue(r[0].reasons[0].contains("₹150")); assertTrue(SupplierRule.rank(emptyList()).isEmpty())
    }
}
