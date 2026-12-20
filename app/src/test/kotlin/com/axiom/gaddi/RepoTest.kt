package com.axiom.gaddi

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
import com.axiom.gaddi.rules.Rule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs the real database and repository. Illustrative test data only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RepoTest {
    private lateinit var db: GaddiDb
    private lateinit var repo: Repo
    private val saved = "50100000004471"; private val changed = "50100000009083"

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), GaddiDb::class.java).allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build()
        repo = Repo(db, db.dao()); repo.setUp("Test Traders", "Owner", "Trader")
    }
    @After fun close() = db.close()

    private fun fails(block: suspend () -> Unit) { assertTrue("should have been refused", runCatching { runBlocking { block() } }.isFailure) }
    private suspend fun buyer(limit: Long?) = repo.saveParty(null, "Shah Kirana", PartyType.BUYER, "9000000001", limit, "")
    private suspend fun supplier(phone: String? = "9000000002") = repo.saveParty(null, "Trader B", PartyType.SUPPLIER, phone, null, "").also { repo.addFirstAccount(it, saved, null); Thread.sleep(3) }
    private suspend fun moong() = repo.saveItem(null, "Moong Mogar A", "moong", 100_000)
    private fun form(party: String, item: String, kind: DealKind = DealKind.SALE, action: String = newId()) = DealForm(action, kind, party, item, 3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000)
    private suspend fun deal(f: DealForm) = (repo.saveDeal(f) as SaveDeal.Saved).id
    private fun bill(s: String?, deal: String?, no: String = "B-1", account: String? = saved, inbox: String? = null) =
        Bill(newId(), s, no, 27_600_00, today().toEpochDay(), account, null, deal, photo = null, inboxId = inbox, status = BillStatus.OPEN, createdAt = System.currentTimeMillis(), actionId = newId())
    private suspend fun verdict(id: String) = repo.billView(id).first()!!.verdict

    /** Adding a number while sending must change nothing else, and must not be able to prove an account change that came first. */
    @Test fun aNumberSavedWhileSendingChangesNothingElse() = runBlocking {
        val id = repo.saveParty(null, "Shah Kirana", PartyType.BUYER, null, 50_000_00, "shah", Tongue.GU, "27AAPFU0939F1ZV", "Vashi"); val was = db.dao().partyNow(id)!!
        repo.savePhone(id, "98765 43210"); val now = db.dao().partyNow(id)!!; assertEquals("98765 43210", now.phone); assertNotNull(now.phoneSavedAt); assertEquals(was, now.copy(phone = null, phoneSavedAt = null)); fails { repo.savePhone(id, "123") }
    }
    @Test fun overLimitSaleIsSavedOnlyAfterTheOwnerAcceptsThatExactWarning() = runBlocking {
        val b = buyer(50_000_00); val i = moong(); deal(form(b, i))
        val second = form(b, i); val asked = repo.saveDeal(second) as SaveDeal.NeedsOwner
        assertTrue(asked.warnings.single().reason.contains("₹55,200"))
        assertEquals(27_600_00L, db.dao().party(b).first()!!.balancePaise)
        assertTrue(repo.saveDeal(second.copy(acceptedWarnings = listOf("something else"))) is SaveDeal.NeedsOwner)
        deal(second.copy(acceptedWarnings = asked.warnings.map { it.reason }))
        assertEquals(55_200_00L, db.dao().party(b).first()!!.balancePaise)
        assertTrue(db.dao().audit().first().any { it.text.contains("after WARN") })
    }
    @Test fun doubleTapSavesOneDealAndOneLedgerRow() = runBlocking {
        val b = buyer(null); val f = form(b, moong()); assertEquals(deal(f), deal(f)); assertEquals(1, db.dao().ledger(b).first().size)
    }
    @Test fun moneyHistoryCannotBeEdited() = runBlocking {
        deal(form(buyer(null), moong()))
        for (sql in listOf("UPDATE LedgerEntry SET amountPaise = 1", "DELETE FROM LedgerEntry", "DELETE FROM AuditEntry", "UPDATE AuditEntry SET text = 'x'")) fails { db.openHelper.writableDatabase.execSQL(sql) }
    }

    @Test fun cleanBillIsApprovedHandedOffAndPaidOnce() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); val id = repo.saveBill(bill(s, d))
        assertEquals(Decision.PAY, verdict(id).decision); assertEquals(-27_600_00L, db.dao().party(s).first()!!.balancePaise)
        fails { repo.markResult(id, true) }
        repo.approve(id); fails { repo.approve(id) }; repo.handedOff(id); repo.markResult(id, true); fails { repo.markResult(id, true) }
        assertEquals(0L, db.dao().party(s).first()!!.balancePaise); assertEquals(BillStatus.PAID, db.dao().billNow(id)!!.status)
    }
    @Test fun changedAccountHoldsUntilSavedNumberIsCalled() = runBlocking {
        val s = supplier(); val id = repo.saveBill(bill(s, deal(form(s, moong(), DealKind.PURCHASE)), account = changed))
        assertEquals(Decision.HOLD, verdict(id).decision); fails { repo.approve(id) }
        val c = db.dao().openClaims(s).single(); fails { repo.verifyClaim(c.id) }
        repo.called(c.id); repo.verifyClaim(c.id)
        assertEquals(changed, db.dao().accountNow(s)!!.accountNo); assertEquals(Decision.PAY, verdict(id).decision)
    }
    @Test fun messageAloneHoldsAndRejectingItKeepsTheSavedAccount() = runBlocking {
        val s = supplier(); val id = repo.saveBill(bill(s, deal(form(s, moong(), DealKind.PURCHASE))))
        val c = repo.claim(s, changed, null, "WhatsApp message"); assertEquals(Decision.HOLD, verdict(id).decision)
        repo.rejectClaim(c); assertEquals(Decision.PAY, verdict(id).decision); assertEquals(saved, db.dao().accountNow(s)!!.accountNo)
    }
    @Test fun numberSavedAfterTheRequestCannotVerifyIt() = runBlocking {
        val s = supplier(); val c = repo.claim(s, changed, null, "message"); Thread.sleep(3)
        repo.saveParty(s, "Trader B", PartyType.SUPPLIER, "9999999999", null, "")
        assertFalse(repo.canVerify(db.dao().claimNow(c)!!)); fails { repo.called(c) }; fails { repo.verifyClaim(c) }
        fails { repo.addFirstAccount(s, changed, null) }
    }
    @Test fun accountWarningAfterApprovalStopsTheHandOff() = runBlocking {
        val s = supplier(); val id = repo.saveBill(bill(s, deal(form(s, moong(), DealKind.PURCHASE))))
        repo.approve(id); repo.claim(s, changed, null, "message"); fails { repo.handedOff(id) }
    }
    @Test fun duplicateBlocksTheCopyNotTheOriginalAndNeedsAReason() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); val first = repo.saveBill(bill(s, d)); val copy = repo.saveBill(bill(s, d, "b 1"))
        assertEquals(Decision.PAY, verdict(first).decision); val v = verdict(copy); assertEquals(Decision.BLOCK, v.decision)
        val f = v.findings.first(); fails { repo.addException(copy, f, " ") }
        repo.addException(copy, f, "Second truck, same amount")
        // The second truck needs its own purchase: one deal is never paid twice.
        assertEquals(Decision.HOLD, verdict(copy).decision)
        repo.linkDeal(copy, deal(form(s, db.dao().itemsNow().single().id, DealKind.PURCHASE))); assertEquals(Decision.PAY, verdict(copy).decision)
        assertTrue(db.dao().audit().first().any { it.text.contains("Second truck") && it.text.contains("already recorded") })
    }
    @Test fun exceptionDoesNotClearAnAccountHold() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); repo.saveBill(bill(s, d)); val copy = repo.saveBill(bill(s, d, account = changed))
        repo.addException(copy, verdict(copy).findings.first { it.decision == Decision.BLOCK }, "Second truck")
        assertEquals(Decision.HOLD, verdict(copy).decision); fails { repo.approve(copy) }
    }
    @Test fun rejectedBillDoesNotBlockACorrectedOne() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); repo.rejectBill(repo.saveBill(bill(s, d))); assertEquals(Decision.PAY, verdict(repo.saveBill(bill(s, d))).decision)
    }

    @Test fun messagesAreSortedByWhatTheySay() = runBlocking {
        moong()
        assertEquals(InboxKind.ORDER, repo.classify("Shah ko 3 bori moong dena 92 rupaye kilo"))
        assertEquals(InboxKind.ACCOUNT_CHANGE, repo.classify("Hamara naya account no 50100000009083 hai"))
        assertEquals(InboxKind.PRICE_LIST, repo.classify("Moong 91.50/kg\nMasoor 84/kg"))
        assertEquals(InboxKind.BILL, repo.classify("Bill no: T-1\nTotal 500")); assertEquals(InboxKind.OTHER, repo.classify("Ram ram"))
    }
    @Test fun oldestDueUsesPaymentsFirst() {
        val day = 86_400_000L; val now = System.currentTimeMillis()
        fun e(a: Long, ago: Long) = LedgerEntry(newId(), "p", a, "", null, now - ago * day, newId())
        assertEquals(40L, Repo.oldestDueDays(listOf(e(100, 40), e(100, 10)))); assertEquals(10L, Repo.oldestDueDays(listOf(e(100, 40), e(100, 10), e(-100, 1)))); assertNull(Repo.oldestDueDays(listOf(e(100, 40), e(-100, 1))))
    }

    // ---- After the deal ----
    private val ops get() = Ops(db, db.dao(), repo)
    private suspend fun stock(i: String) = ops.stock().first().first { it.item.id == i }

    @Test fun stockFollowsReceiptsSalesReturnsAndOrders() = runBlocking {
        val i = moong(); val buy = deal(form(supplier(), i, DealKind.PURCHASE)); stock(i).let { assertEquals(0L, it.grams); assertEquals(300_000L, it.comingGrams) }
        ops.step(buy, DealStep.DELIVERED); fails { ops.step(buy, DealStep.PACKED) }; assertEquals(300_000L, stock(i).grams)
        val b = buyer(null); val sale = deal(form(b, i).copy(qtyMilli = 2000)); assertEquals(100_000L, stock(i).grams)
        ops.returnGoods("r1", sale, 1000, "wet"); ops.returnGoods("r1", sale, 1000, "wet"); assertEquals(200_000L, stock(i).grams); assertEquals(9_200_00L, db.dao().party(b).first()!!.balancePaise)
        fails { ops.returnGoods("r2", sale, 1001, "") }
        val o = ops.order(b, i, 5000, MandiUnit.BORI, 100_000, null, null); assertEquals(300_000L, stock(i).need.buyGrams)
        deal(form(b, i).copy(orderId = o)); assertEquals(0L, stock(i).orderedGrams)
    }
    @Test fun lowMarginNeedsTheOwner() = runBlocking {
        val b = buyer(null); val i = moong(); ops.settings(db.dao().businessNow()!!.copy(minMarginBp = 500), "margin"); val f = form(b, i).copy(costPaise = 27_000_00)
        val asked = repo.saveDeal(f) as SaveDeal.NeedsOwner; assertEquals(Rule.LOW_MARGIN, asked.warnings.single().rule); deal(f.copy(acceptedWarnings = asked.warnings.map { it.reason })); Unit
    }
    @Test fun costComesFromTheLastPurchase() = runBlocking { val i = moong(); assertNull(ops.costFor(i, 1000)); deal(form(supplier(), i, DealKind.PURCHASE)); assertEquals(9_200_00L, ops.costFor(i, 100_000)) }
    @Test fun returnedGoodsMustComeOffTheBill() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); val id = repo.saveBill(bill(s, d)); assertEquals(Decision.PAY, verdict(id).decision)
        ops.returnGoods("r", d, 1000, "poor"); assertEquals(Decision.HOLD, verdict(id).decision); fails { repo.approve(id) }
    }
    @Test fun weeklyBudgetHoldsUntilTheOwnerGivesAReason() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); val id = repo.saveBill(bill(s, d)); ops.settings(db.dao().businessNow()!!.copy(weeklyBudgetPaise = 20_000_00), "budget")
        val f = verdict(id).findings.single(); assertEquals(Rule.WEEKLY_BUDGET, f.rule); fails { repo.approve(id) }; fails { repo.addException(id, f, "ok") }
        repo.addException(id, f, "Festival stock"); repo.approve(id); assertEquals(BillStatus.APPROVED, db.dao().billNow(id)!!.status)
    }
    @Test fun allowingTheBudgetNeverClearsAChangedAccount() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); ops.settings(db.dao().businessNow()!!.copy(weeklyBudgetPaise = 20_000_00), "budget"); val id = repo.saveBill(bill(s, d, account = changed))
        repo.addException(id, verdict(id).findings.first { it.rule == Rule.WEEKLY_BUDGET }, "Festival stock"); assertEquals(Rule.ACCOUNT_CHANGED, verdict(id).findings.first().rule); fails { repo.approve(id) }
        fails { repo.addException(id, verdict(id).findings.first(), "trust me please") }
    }
    @Test fun remindersFollowTheOldestDueAndStopWhenPaid() = runBlocking {
        val b = buyer(null); deal(form(b, moong()).copy(dueDay = today().toEpochDay() - 4)); val due = ops.dues().first().single(); assertEquals(4L, due.daysPast); assertEquals(ReminderStep.REMINDER, due.next)
        deal(form(b, db.dao().itemsNow().single().id)); ops.dues().first().single().let { assertEquals(27_600_00L, it.latePaise); assertEquals(55_200_00L, it.totalPaise) }; repo.recordMoney("x", b, 27_600_00, true, "part"); assertEquals(0L, ops.dues().first().single().latePaise); return@runBlocking
    }
    @Test fun remindersStopWhenPaid() = runBlocking {
        val b = buyer(null); deal(form(b, moong()).copy(dueDay = today().toEpochDay() - 4)); val due = ops.dues().first().single()
        ops.reminded(due, ReminderStep.REMINDER, "text"); assertNull(ops.dues().first().single().next); repo.recordMoney("m", b, 27_600_00, true, "UPI"); assertTrue(ops.dues().first().isEmpty())
    }
    @Test fun invoiceIsMadeOnceAndAddsGstOnce() = runBlocking {
        val b = buyer(null); val i = repo.saveItem(null, "Besan", "", 100_000, gstBp = 500); val d = deal(form(b, i)); fails { ops.invoice(d) }
        ops.settings(db.dao().businessNow()!!.copy(gstin = "27ABCDE1234F1Z5"), "gst"); assertEquals(ops.invoice(d).id, ops.invoice(d).id); assertEquals(28_980_00L, db.dao().party(b).first()!!.balancePaise)
    }
    @Test fun dalaliIsWorkedOutAndSettledOnce() = runBlocking {
        val m = repo.saveParty(null, "Mahesh", PartyType.BROKER, null, null, ""); ops.settings(db.dao().businessNow()!!.copy(dalaliBp = 100), "dalali"); val d = deal(form(buyer(null), moong()).copy(brokerId = m))
        assertEquals(276_00L, ops.dalali().first().single().amountPaise); ops.step(d, DealStep.DALALI); assertTrue(ops.dalali().first().single().settled); fails { ops.step(d, DealStep.DALALI) }
    }
    @Test fun occasionalBuyersPayTheGap() = runBlocking {
        val b = buyer(null); val i = moong(); val biz = db.dao().businessNow()!!.copy(frequentDeals = 2)
        fun r(u: MandiUnit, p: Long) = OwnRate("r", i, p, u, 0)
        assertEquals(94_00L, ops.tierRate(b, r(MandiUnit.KG, 92_00), biz)); assertEquals(9_400_00L, ops.tierRate(b, r(MandiUnit.QUINTAL, 9_200_00), biz))
        repeat(2) { deal(form(b, i)) }; assertEquals(92_00L, ops.tierRate(b, r(MandiUnit.KG, 92_00), biz))
    }
    @Test fun practiceDataTellsOneConsistentStory() = runBlocking {
        val x = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), GaddiDb::class.java).allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build(); val r = Repo(x, x.dao()); Practice(x, x.dao(), r).fill()
        val p = x.dao().parties().first(); assertEquals(27_600_00L, p.first { it.party.name == "Shah Kirana" }.balancePaise); val s = Ops(x, x.dao(), r).stock().first().first { it.item.name.startsWith("Moong") }; assertEquals(500_000L, s.grams); assertEquals(300_000L, s.need.buyGrams); x.close()
    }

    /** Builds a real version 1 file from the saved schema, then opens it with today's app. */
    @Test fun upgradingKeepsEveryOldRecord() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); c.deleteDatabase("old.db"); val schema = org.json.JSONObject(java.io.File("schemas/com.axiom.gaddi.data.GaddiDb/1.json").readText()).getJSONObject("database")
        c.openOrCreateDatabase("old.db", 0, null).use { q -> val all = schema.getJSONArray("entities")
            for (n in 0 until all.length()) { val e = all.getJSONObject(n); val t = e.getString("tableName"); q.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", t)); e.optJSONArray("indices")?.let { ix -> for (k in 0 until ix.length()) q.execSQL(ix.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", t)) } }
            schema.getJSONArray("setupQueries").let { for (k in 0 until it.length()) q.execSQL(it.getString(k)) }
            q.execSQL("INSERT INTO Business VALUES (1,'Old shop','Owner','Trader',30)"); q.execSQL("INSERT INTO Party (id,name,type,phone,phoneSavedAt,aliases,creditLimitPaise,createdAt) VALUES ('p','Shah','BUYER','9000000001',1,'',5000000,1)"); q.execSQL("INSERT INTO LedgerEntry (id,partyId,amountPaise,note,refId,at,actionId) VALUES ('l','p',2760000,'Opening',NULL,1,'a')"); q.version = 1 }
        val now = Room.databaseBuilder(c, GaddiDb::class.java, "old.db").allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build()
        assertEquals("Old shop", now.dao().businessNow()!!.name); now.dao().party("p").first()!!.let { assertEquals(2_760_000L, it.balancePaise); assertEquals(5_000_000L, it.party.creditLimitPaise); assertEquals(Tongue.HI, it.party.lang) }
        fails { now.openHelper.writableDatabase.execSQL("DELETE FROM LedgerEntry") }; now.close()
    }

    // ---- Who may do what ----
    private fun munim() = Repo(db, db.dao(), Who("Suresh", true))
    @Test fun munimWritesRecordsAndIsNamedInThem() = runBlocking {
        val m = munim(); val b = buyer(null); val d = (m.saveDeal(form(b, moong())) as SaveDeal.Saved).id; m.recordMoney(newId(), b, 5_000_00, true, "Cash"); m.receive("hello", "Typed")
        assertEquals(22_600_00L, db.dao().party(b).first()!!.balancePaise); val log = db.dao().audit().first(); assertEquals("Suresh", log.first { it.refId == d }.by); assertEquals("the owner's own lines carry no name", "", log.last().by)
    }
    @Test fun munimCannotTouchMoneyDecisions() = runBlocking {
        val m = munim(); val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); val id = m.saveBill(bill(s, d)); assertEquals(Decision.PAY, verdict(id).decision)
        fails { m.approve(id) }; fails { m.rejectBill(id) }; assertEquals(BillStatus.OPEN, db.dao().billNow(id)!!.status)
        repo.approve(id); fails { m.handedOff(id) }; fails { m.reopen(id) }; repo.handedOff(id); fails { m.markResult(id, true) }; assertEquals(BillStatus.HANDED_OFF, db.dao().billNow(id)!!.status)
        assertTrue("nothing left the khata", db.dao().ledgerNow(s).none { it.note.startsWith("Paid bill") })
    }
    @Test fun munimCannotChangeAccountsLimitsOrSettings() = runBlocking {
        val m = munim(); val s = supplier(); val b = buyer(50_000_00); val c = m.claim(s, changed, null, "Message")
        fails { m.called(c) }; fails { m.rejectClaim(c) }; repo.called(c); fails { m.verifyClaim(c) }; assertEquals(saved, db.dao().accountNow(s)!!.accountNo)
        fails { m.saveParty(b, "Shah Kirana", PartyType.BUYER, "9000000001", 90_000_00, "") }; fails { m.saveParty(s, "Trader B", PartyType.SUPPLIER, "9111111111", null, "") }; fails { m.setOverdueDays(90) }; fails { Ops(db, db.dao(), m).settings(db.dao().businessNow()!!.copy(weeklyBudgetPaise = null), "x") }
        m.saveParty(b, "Shah Kirana", PartyType.BUYER, "9000000001", 50_000_00, "shah"); Unit
    }
    @Test fun munimCannotGoPastAWarning() = runBlocking {
        val b = buyer(50_000_00); val i = moong(); deal(form(b, i)); val f = form(b, i); val ask = munim().saveDeal(f) as SaveDeal.NeedsOwner
        fails { munim().saveDeal(f.copy(acceptedWarnings = ask.warnings.map { it.reason })) }; assertEquals(27_600_00L, db.dao().party(b).first()!!.balancePaise)
    }
    @Test fun paymentsWaitAfterAForgottenPinOnASharedPhone() = runBlocking {
        val s = supplier(); val id = repo.saveBill(bill(s, deal(form(s, moong(), DealKind.PURCHASE)))); fails { Repo(db, db.dao(), Who("Owner", false, System.currentTimeMillis() + 60_000)).approve(id) }; repo.approve(id); assertEquals(BillStatus.APPROVED, db.dao().billNow(id)!!.status)
    }
    @Test fun secondApprovalIsRefusedAndChangesNothing() = runBlocking {
        val s = supplier(); val id = repo.saveBill(bill(s, deal(form(s, moong(), DealKind.PURCHASE)))); repo.approve(id); fails { repo.approve(id) }; assertEquals(1, db.dao().payments(id).first().size)
        repo.handedOff(id); repo.markResult(id, true, "412233"); fails { repo.markResult(id, true) }; assertEquals(1, db.dao().ledgerNow(s).count { it.note == "Paid bill B-1, UPI ref 412233" })
    }
    @Test fun sameReceiptSentTwiceCountsOnce() = runBlocking { val b = buyer(null); deal(form(b, moong())); val a = newId(); repeat(2) { repo.recordMoney(a, b, 1_000_00, true, "UPI") }; assertEquals(26_600_00L, db.dao().party(b).first()!!.balancePaise) }

    // ---- Failures found in the audit of 18 Dec 2026 ----
    @Test fun advanceIsCountedBeforeWarning() = runBlocking {
        val b = buyer(50_000_00); repo.recordMoney(newId(), b, 60_000_00, true, "UPI"); val f = form(b, moong()).copy(qtyMilli = 1_000_000, unit = MandiUnit.KG, ratePaise = 100_00)
        deal(f); assertEquals("owes only what the advance did not cover", 40_000_00L, db.dao().party(b).first()!!.balancePaise); assertTrue(repo.saveDeal(f.copy(actionId = newId())) is SaveDeal.NeedsOwner)
    }
    @Test fun billWithGstIsPaidAfterTheOwnerAcceptsTheDifference() = runBlocking {
        val s = supplier(); val id = repo.saveBill(bill(s, deal(form(s, moong(), DealKind.PURCHASE))).copy(amountPaise = 28_980_00)); val f = verdict(id).findings.single(); assertEquals(Rule.AMOUNT_DIFFERS, f.rule)
        fails { repo.approve(id) }; fails { munim().addException(id, f, "GST on the bill") }; fails { repo.addException(id, f, "x") }; repo.addException(id, f, "GST on the bill"); assertEquals(Decision.PAY, verdict(id).decision)
        repo.approve(id); repo.handedOff(id); repo.markResult(id, true); assertEquals("the supplier is owed nothing more", 0L, db.dao().party(s).first()!!.balancePaise); assertTrue(db.dao().audit().first().any { "accepted the difference" in it.text && "GST on the bill" in it.text })
    }
    @Test fun cancelledDealLeavesEverythingButTheRecord() = runBlocking {
        val ops = Ops(db, db.dao(), repo); val b = buyer(null); val i = moong(); val keep = deal(form(b, i)); val wrong = deal(form(b, i).copy(qtyMilli = 9000)); repo.recordMoney(newId(), b, 10_000_00, true, "")
        fails { munim().cancelDeal(wrong, "Wrong quantity") }; fails { repo.cancelDeal(wrong, "x") }; repo.cancelDeal(wrong, "Wrong quantity"); fails { repo.cancelDeal(wrong, "Wrong quantity") }
        assertEquals(17_600_00L, db.dao().party(b).first()!!.balancePaise); val due = ops.dues().first().single(); assertEquals("the cancelled sale must not settle the good one", listOf(keep to 17_600_00L), due.open.map { it.id to it.leftPaise })
        assertEquals(-300_000L, ops.stock().first().single().grams); assertEquals(listOf(keep), db.dao().deals().first().map { it.deal.id }); assertEquals(2, db.dao().dealsOf(b).first().size); assertEquals("a number is never used twice", "DS-0003", db.dao().dealNow(deal(form(b, i)))!!.slipNo)
        fails { ops.returnGoods(newId(), wrong, 1000, "") }; fails { ops.invoice(wrong) }; fails { ops.step(wrong, DealStep.PACKED) }
    }
    @Test fun dealWithABillOrInvoiceIsNotCancelled() = runBlocking {
        val s = supplier(); val i = moong(); val d = deal(form(s, i, DealKind.PURCHASE)); val id = repo.saveBill(bill(s, d)); fails { repo.cancelDeal(d, "Wrong rate") }; repo.rejectBill(id); repo.cancelDeal(d, "Wrong rate"); assertEquals(0L, db.dao().party(s).first()!!.balancePaise)
        val sale = deal(form(buyer(null), i)); Ops(db, db.dao(), repo).invoice(sale); fails { repo.cancelDeal(sale, "Wrong rate") }
    }
    @Test fun chosenBuyerIsKeptUntilSomeoneElseIsNamed() {
        val iqbal = com.axiom.gaddi.ui.given("iqbal"); fun heard(v: String) = com.axiom.gaddi.ui.Slot(v, v, v, Sure.HIGH)
        assertEquals("iqbal", iqbal.hear(com.axiom.gaddi.ui.Slot()).value); assertFalse(iqbal.hear(heard("iqbal")).needsCheck); val other = iqbal.hear(heard("patil")); assertEquals("patil", other.value); assertTrue("a different name is shown for a look", other.needsCheck); assertEquals("iqbal", other.hear(com.axiom.gaddi.ui.Slot()).value); assertEquals("shah", iqbal.edit("shah").hear(heard("patil")).value)
    }
    @Test fun billFromSomeoneNewSavesThemButTrustsNothing() = runBlocking {
        val s = supplier(); val d = deal(form(s, moong(), DealKind.PURCHASE)); val b = bill(s, d).copy(supplierId = null, dealId = null, accountNo = "123456789012"); val id = repo.saveBillFromNew(b, "Shree Krishan Traders", "24ABCDE1234F1Z5", emptyList()); assertEquals("a second tap adds nothing", id, repo.saveBillFromNew(b, "Shree Krishan Traders", null, emptyList()))
        val p = db.dao().partiesNow().single { it.name == "Shree Krishan Traders" }; assertEquals(PartyType.SUPPLIER to "24ABCDE1234F1Z5", p.type to p.gstin); assertNull("the phone on a bill must not prove its own account", p.phone); assertNull(db.dao().accountNow(p.id))
        assertEquals(p.id, db.dao().billNow(id)!!.supplierId); assertEquals(Decision.HOLD, verdict(id).decision); assertTrue(verdict(id).findings.any { it.rule == Rule.NO_SAVED_ACCOUNT }); fails { repo.approve(id) }
        val n = db.dao().partiesNow().size; fails { repo.saveBillFromNew(b.copy(id = "z", actionId = "z", billNo = ""), "Nobody Traders", null, emptyList()) }; assertEquals("a bill that fails leaves no supplier behind", n, db.dao().partiesNow().size)
    }

    // ---- A broker joins a buyer and a seller ----
    private suspend fun sauda(b: String, s: String, i: String, from: DalaliFrom = DalaliFrom.BOTH, bp: Int? = 100) = form(b, i, DealKind.SAUDA).copy(sellerId = s, dalali = bp?.toLong(), dalaliFrom = from)
    private suspend fun owed(p: String) = db.dao().party(p).first()!!.balancePaise
    @Test fun saudaPutsOnlyTheDalaliInTheKhata() = runBlocking {
        repo.setRole("Broker"); val b = buyer(50_000_00); val s = supplier(); val i = moong(); val ops = Ops(db, db.dao(), repo); val id = deal(sauda(b, s, i))
        assertEquals("1% of 27,600 from the buyer, never 27,600", 276_00L, owed(b)); assertEquals("and from the seller, who is not owed for goods", 276_00L, owed(s))
        val d = db.dao().dealNow(id)!!; assertEquals("SD-0001", d.slipNo); assertEquals(552_00L, d.allDalali); assertEquals(27_600_00L, d.amountPaise); assertEquals("Trader B", db.dao().deal(id).first()!!.sellerName)
        assertEquals("a broker holds no goods", 0L, ops.stock().first().single().grams); assertEquals(0L, ops.stock().first().single().comingGrams); assertTrue(Ops.profit(db.dao().deals().first()) { it.itemName }.isEmpty())
        Ops.today(db.dao().deals().first(), db.dao().allLedger().first()).let { assertEquals(listOf(0L, 0L, 27_600_00L, 552_00L), listOf(it.salesPaise, it.purchasesPaise, it.saudaPaise, it.dalaliPaise)) }
        assertEquals("both sides see it on their page", 1 to 1, db.dao().dealsOf(b).first().size to db.dao().dealsOf(s).first().size); assertEquals(552_00L, ops.dalali().first().single().amountPaise); assertEquals("the rate is remembered", 100, db.dao().businessNow()!!.dalaliBp)
        assertEquals("a double tap adds nothing", 1, db.dao().ledger(b).first().size)
    }
    @Test fun dalaliCanComeFromOneSide() = runBlocking {
        val b = buyer(null); val s = supplier(); val i = moong(); deal(sauda(b, s, i, DalaliFrom.BUYER)); assertEquals(276_00L to 0L, owed(b) to owed(s)); deal(sauda(b, s, i, DalaliFrom.SELLER, 50)); assertEquals(276_00L to 138_00L, owed(b) to owed(s))
    }
    @Test fun saudaNeedsTwoDifferentPeopleAndADalali() = runBlocking {
        val b = buyer(null); val s = supplier(); val i = moong(); fails { deal(sauda(b, s, i).copy(sellerId = null)) }; fails { deal(sauda(b, b, i)) }; for (bp in listOf(null, 0, -5, 2001)) fails { deal(sauda(b, s, i, bp = bp)) }
        assertEquals(0, db.dao().deals().first().size); assertEquals(0L to 0L, owed(b) to owed(s))
    }
    @Test fun cancelledSaudaClearsBothSides() = runBlocking {
        val b = buyer(null); val s = supplier(); val id = deal(sauda(b, s, moong())); repo.cancelDeal(id, "Deal called off"); assertEquals(0L to 0L, owed(b) to owed(s)); assertTrue(Ops(db, db.dao(), repo).dues().first().isEmpty()); assertEquals(1, db.dao().dealsOf(s).first().size)
    }
    @Test fun brokerFollowsTheBuyersPaymentWithoutOwningIt() = runBlocking {
        val ops = Ops(db, db.dao(), repo); val b = buyer(null); val s = supplier(); val i = moong(); val late = deal(sauda(b, s, i).copy(dueDay = today().toEpochDay() - 2)); val soon = deal(sauda(b, s, i)); val sale = deal(form(b, i))
        assertEquals("the late one first", listOf(late, soon), ops.unsettled().first().map { it.deal.id }); val before = owed(b); ops.step(late, DealStep.SETTLED); fails { ops.step(late, DealStep.SETTLED) }; fails { ops.step(sale, DealStep.SETTLED) }
        assertEquals(listOf(soon), ops.unsettled().first().map { it.deal.id }); assertEquals("goods money never touches the khata", before, owed(b)); fails { ops.returnGoods(newId(), soon, 1000, "") }; fails { ops.invoice(soon) }
    }
    @Test fun matchShowsWhoHasTheGoodsBestFirst() = runBlocking {
        val ops = Ops(db, db.dao(), repo); val b = buyer(null); val i = moong(); val good = supplier(); val poor = repo.saveParty(null, "Trader C", PartyType.SUPPLIER, null, null, ""); repeat(3) { db.dao().save(com.axiom.gaddi.data.QualityRating(newId(), good, null, Quality.GOOD, it.toLong())); db.dao().save(com.axiom.gaddi.data.QualityRating(newId(), poor, null, Quality.POOR, it.toLong())) }
        repo.saveQuotes(good, listOf(Triple(i, 91_50L, MandiUnit.KG)), "t", null); repo.saveQuotes(poor, listOf(Triple(i, 90_00L, MandiUnit.KG)), "t", null); assertTrue(ops.matches().first().isEmpty())
        val o = ops.order(b, i, 3000, MandiUnit.BORI, 100_000, null, null); val m = ops.matches().first().single(); assertEquals("Shah Kirana", m.buyer); assertEquals(listOf(good, poor), m.sellers.map { it.second.supplierId })
        deal(sauda(b, good, i).copy(orderId = o)); assertTrue("a made sauda closes the order", ops.matches().first().isEmpty())
    }
    @Test fun roleCanChangeButOldDealsStay() = runBlocking {
        val b = buyer(null); val i = moong(); deal(form(b, i)); repo.setRole("Broker"); assertEquals("Broker", db.dao().businessNow()!!.role); assertEquals(27_600_00L, owed(b)); fails { munim().setRole("Trader") }; assertEquals("money for goods is not called dalali", "To collect", com.axiom.gaddi.ui.toCollect(db.dao().deals().first())); repo.setRole("Trader"); deal(form(b, i)); assertEquals(55_200_00L, owed(b))
    }
    @Test fun brokerDemoAddsUp() = runBlocking {
        val x = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), GaddiDb::class.java).allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build(); val r = Repo(x, x.dao()); Practice(x, x.dao(), r).fill(broker = true); val ops = Ops(x, x.dao(), r)
        assertEquals("Broker", x.dao().businessNow()!!.role); assertEquals(276_00L + 465_00L * 2, x.dao().parties().first().sumOf { it.balancePaise }); assertEquals("Patil Traders", ops.unsettled().first().single().partyName); assertEquals("Trader B", ops.matches().first().single().sellers.first().first.quote.name); x.close()
    }
    @Test fun aSpokenSaudaFindsBothSides() {
        val buyers = listOf(KnownName("s", "Shah Kirana", listOf("शाह किराना")), KnownName("p", "Patil Traders")); val sellers = listOf(KnownName("a", "Trader A"), KnownName("b", "Trader B", listOf("ट्रेडर बी"))); val goods = listOf(KnownName("m", "Moong Mogar A", listOf("moong mogar", "moong", "मूंग")))
        for (t in listOf("Trader B se Shah Kirana ko 3 bori moong mogar, 92 rupaye kilo", "Shah Kirana ko Trader B se 3 bori moong 92 rupaye kilo", "ट्रेडर बी से शाह किराना को 3 बोरी मूंग 92 रुपये किलो")) { val d = MandiReader.readDeal(t, buyers, goods); assertEquals(t, listOf<Any?>("s", "b", "m", 3000L, 92_00L), listOf(d.party.value, MandiReader.match(MandiReader.tidy(t), sellers).value, d.item.value, d.qtyMilli.value, d.ratePaise.value)) }
        assertEquals("only one side heard leaves the other empty", null, MandiReader.match("Shah Kirana ko 3 bori moong", sellers).value)
    }

    // ---- Several goods, charges, other ways to charge dalali, and GST ----
    private fun goods(item: String, bori: Long, rate: Long, cost: Long? = null) = Goods(item, bori * 1000, MandiUnit.BORI, rate, MandiUnit.KG, 100_000, cost)
    private suspend fun masoor(gst: Int = 0) = repo.saveItem(null, "Masoor", "masur", 100_000, gstBp = gst)
    @Test fun oneSlipHoldsSeveralGoods() = runBlocking {
        val ops = Ops(db, db.dao(), repo); val b = buyer(null); val i = moong(); val j = masoor(); val f = form(b, i).copy(more = listOf(goods(j, 2, 84_00)), chargesPaise = 150_00, chargesNote = "Hamali"); val id = deal(f); assertEquals("a double tap adds nothing", id, deal(f))
        assertEquals("27,600 + 16,800 + 150", 44_550_00L, owed(b)); assertEquals("one line in the khata", "Sale DS-0001", db.dao().ledger(b).first().single().note); assertEquals(listOf("DS-0001", "DS-0001/2"), db.dao().lines(id).first().map { it.deal.slipNo })
        val slip = db.dao().deals().first().slips().single(); assertEquals(44_550_00L, slip.deal.amountPaise); assertEquals("Moong Mogar A +1 more", slip.itemName); assertEquals(listOf(-300_000L, -200_000L), listOf(i, j).map { x -> ops.stock().first().first { it.item.id == x }.grams })
        val line2 = db.dao().linesNow(id)[1].id; ops.returnGoods(newId(), line2, 1000, "Damp"); assertEquals(36_150_00L, owed(b)); fails { ops.returnGoods(newId(), line2, 2000, "") }; assertEquals(-100_000L, ops.stock().first().first { it.item.id == j }.grams)
        ops.step(line2, DealStep.DELIVERED); assertEquals(DealStep.DELIVERED, db.dao().eventsNow(id).single().step); repo.cancelDeal(line2, "Wrong buyer"); assertEquals(0L, owed(b)); assertTrue(db.dao().deals().first().isEmpty()); assertEquals(listOf(0L, 0L), ops.stock().first().map { it.grams })
        assertEquals("numbers are never used again", "DS-0002", db.dao().dealNow(deal(form(b, i)))!!.slipNo)
    }
    @Test fun creditAndMarginLookAtTheWholeSlip() = runBlocking {
        val b = buyer(40_000_00); val i = moong(); val j = masoor(); val f = form(b, i).copy(costPaise = 26_000_00, more = listOf(goods(j, 2, 84_00, 17_000_00)))
        val w = (repo.saveDeal(f) as SaveDeal.NeedsOwner).warnings.map { it.reason }; assertEquals(2, w.size); assertTrue(w[0], "₹44,400" in w[0]); assertTrue(w[1], w[1].startsWith("Masoor: You lose ₹200")); fails { deal(f) }; assertEquals(0L, owed(b))
        fails { deal(f.copy(more = listOf(goods(j, 0, 84_00)))) }; fails { deal(f.copy(more = listOf(Goods(j, 2000, MandiUnit.BORI, 84_00, MandiUnit.KG, null)))) }; fails { deal(f.copy(chargesPaise = -1)) }; assertEquals(0, db.dao().deals().first().size)
    }
    @Test fun oneBillCoversAPurchaseOfSeveralGoods() = runBlocking {
        val s = supplier(); val i = moong(); val d = deal(form(s, i, DealKind.PURCHASE).copy(more = listOf(goods(masoor(), 2, 84_00)), chargesPaise = 100_00)); val whole = 44_500_00L
        assertEquals("the first line alone is not the purchase", Decision.HOLD, verdict(repo.saveBill(bill(s, d)).also { repo.rejectBill(it) }).decision)
        val id = repo.saveBill(bill(s, d, "B-2").copy(amountPaise = whole)); assertEquals(Decision.PAY, verdict(id).decision); repo.approve(id); repo.handedOff(id); repo.markResult(id, true); assertEquals("nothing left over", 0L, owed(s)); fails { repo.cancelDeal(d, "Wrong rate") }
    }
    @Test fun invoiceTaxesEachLineAndSharesTheCharges() = runBlocking {
        val ops = Ops(db, db.dao(), repo); ops.settings(db.dao().businessNow()!!.copy(gstin = "27ABCDE1234F1Z5"), "gst"); val b = buyer(null); val i = moong(); val j = repo.saveItem(null, "Besan", "", 100_000, gstBp = 500, hsn = "1106")
        val id = deal(form(b, i).copy(more = listOf(goods(j, 2, 84_00)), chargesPaise = 444_00)); val v = ops.invoice(id); val l = db.dao().invoiceLines(v.id); assertEquals(listOf(27_876_00L, 16_968_00L), l.map { it.taxablePaise }); assertEquals(44_844_00L, v.taxablePaise)
        assertEquals("5% of 16,968 only", 848_40L, v.cgstPaise + v.sgstPaise); assertEquals(44_844_00L + 848_40L, owed(b)); assertEquals("1106", l[1].hsn); repo.saveItem(j, "Besan", "", 100_000, gstBp = 1800); assertEquals("an invoice never changes", 500, db.dao().invoiceLines(ops.invoice(id).id)[1].gstBp)
        fails { db.openHelper.writableDatabase.execSQL("UPDATE InvoiceLine SET gstBp = 0") }; assertEquals(listOf(34L, 33L, 33L), Ops.share(100, listOf(1, 1, 1)).sortedDescending()); assertEquals(listOf(0L, 0L), Ops.share(0, listOf(5, 0)))
    }
    @Test fun dalaliPerBagPerQuintalAndDifferentForEachSide() = runBlocking {
        val b = buyer(null); val s = supplier(); val i = moong(); deal(sauda(b, s, i).copy(dalaliPer = DalaliPer.BAG, dalali = 20_00)); assertEquals("3 bags at ₹20", 60_00L to 60_00L, owed(b) to owed(s)); assertEquals(DalaliPer.BAG to 20_00L, db.dao().businessNow()!!.let { it.dalaliPer to it.dalaliValue })
        deal(sauda(b, s, i).copy(dalaliPer = DalaliPer.QUINTAL, dalali = 10_00, sellerDalali = 25_00)); assertEquals("3 quintal at ₹10 and ₹25", 90_00L to 135_00L, owed(b) to owed(s))
        val loose = sauda(b, s, i).copy(qtyMilli = 500_000, unit = MandiUnit.KG, bagGrams = null); fails { deal(loose.copy(dalaliPer = DalaliPer.BAG, dalali = 20_00)) }; deal(loose.copy(dalaliPer = DalaliPer.QUINTAL, dalali = 10_00, dalaliFrom = DalaliFrom.BUYER)); assertEquals(140_00L, owed(b))
        fails { deal(sauda(b, s, i).copy(dalaliPer = DalaliPer.BAG, dalali = 99_999_00)) }; fails { deal(sauda(b, s, i).copy(chargesPaise = 10_00)) }; deal(sauda(b, s, i).copy(more = listOf(goods(masoor(), 2, 84_00)))); assertEquals("1% of both goods", 140_00L + 276_00 + 168_00, owed(b))
    }
    @Test fun dalaliBillAddsOnlyTheTaxAndNeverBillsTwice() = runBlocking {
        val ops = Ops(db, db.dao(), repo); repo.setRole("Broker"); val b = buyer(null); val s = supplier(); val i = moong(); val one = deal(sauda(b, s, i)); deal(sauda(b, s, i)); fails { ops.settings(db.dao().businessNow()!!.copy(dalaliGstBp = 2801), "") }; ops.settings(db.dao().businessNow()!!.copy(dalaliGstBp = 1800, gstin = "27ABCDE1234F1Z5"), "gst")
        val (bill, rows) = ops.dalaliBill(b); assertEquals(552_00L, bill.taxablePaise); assertEquals(2, rows.size); assertEquals(552_00L + 99_36L, owed(b)); fails { ops.dalaliBill(b) }; assertEquals("the seller is billed apart", 2, ops.unbilled(s).size)
        fails { repo.cancelDeal(one, "Called off") }; deal(sauda(b, s, i)); assertEquals(1, ops.unbilled(b).size); fails { Ops(db, db.dao(), munim()).dalaliBill(b) }
    }
    @Test fun openingBalanceIsWrittenOnce() = runBlocking {
        val id = repo.saveParty(null, "Old Buyer", PartyType.BUYER, null, null, "", openingPaise = 12_500_00); assertEquals(12_500_00L, owed(id)); repo.saveParty(id, "Old Buyer", PartyType.BUYER, null, null, "", address = "Vashi", openingPaise = 5_00); assertEquals(12_500_00L, owed(id)); assertEquals("Vashi", db.dao().partyNow(id)!!.address)
        repo.saveParty(id, "Old Buyer", PartyType.BUYER, null, null, ""); assertEquals("left alone when not given", "Vashi", db.dao().partyNow(id)!!.address); assertEquals(-900_00L, owed(repo.saveParty(null, "Old Seller", PartyType.SUPPLIER, null, null, "", openingPaise = -900_00)))
    }
    @Test fun oneOwnerCanBeBoth() = runBlocking { repo.setRole("Both"); assertTrue(db.dao().businessNow()!!.isBoth); fails { repo.setRole("King") }; val b = buyer(null); val s = supplier(); val i = moong(); deal(form(b, i)); deal(sauda(b, s, i)); assertEquals(27_876_00L, owed(b)); assertEquals(listOf("DS-0001", "SD-0001"), db.dao().deals().first().map { it.deal.slipNo }.sorted()) }

    @Test fun theExcelFileMatchesTheKhata() = runBlocking {
        val books = Books(db, db.dao(), repo); val ops = Ops(db, db.dao(), repo); ops.settings(db.dao().businessNow()!!.copy(gstin = "27ABCDE1234F1Z5"), "gst"); val b = buyer(null); val s = supplier(); val i = moong(); val j = repo.saveItem(null, "बेसन", "", 100_000, gstBp = 500, hsn = "1106")
        ops.invoice(deal(form(b, i).copy(more = listOf(goods(j, 2, 84_00)), chargesPaise = 150_00))); deal(form(s, i, DealKind.PURCHASE)); deal(sauda(b, s, i)); repo.recordMoney(newId(), b, 10_000_00, true, "UPI")
        val t = books.tables(today().minusDays(1), today()).associateBy { it.name }; fun total(n: String, c: Int) = t.getValue(n).rows.mapNotNull { it[c] as? java.math.BigDecimal }.fold(java.math.BigDecimal.ZERO) { x, y -> x + y }
        assertEquals("debit less credit is what the balances say", total("Balances", 4) - total("Balances", 5), total("Khata entries", 3) - total("Khata entries", 4)); assertEquals(4, t.getValue("Deals").rows.size); assertEquals(2, t.getValue("Invoices").rows.size); t.values.forEach { x -> x.rows.forEach { assertEquals(x.name, x.head.size, it.size) } }
        java.io.File("build/khata.xlsx").outputStream().let { Sheets.write(it, t.values.toList()) }; assertTrue(books.tables(today().minusDays(9), today().minusDays(8)).first { it.name == "Deals" }.rows.isEmpty()); fails { Books(db, db.dao(), munim()).tables(today(), today()) }
    }
    @Test fun oldPartiesComeInOnce() = runBlocking {
        buyer(null); val books = Books(db, db.dao(), repo); val list = ContactReader.read(Sheets.read("Name,Type,Phone,Balance\nShah Kirana,Buyer,,500\nGanesh Stores,Buyer,9812345678,12500 Dr\nNew Mills,Supplier,,8000 Cr".toByteArray())).people
        assertEquals(2 to listOf("Shah Kirana"), books.bring(list)); assertEquals(0, books.bring(list).first); val p = db.dao().parties().first().associateBy { it.party.name }; assertEquals(listOf(0L, 12_500_00L, -8_000_00L), listOf("Shah Kirana", "Ganesh Stores", "New Mills").map { p.getValue(it).balancePaise }); fails { Books(db, db.dao(), munim()).bring(list) }
    }
    @Test fun onlyTheMunimsNewWorkIsShownAndMoneyIsMarked() { assertTrue(com.axiom.gaddi.ui.lowers("₹5,000 received from Shah Kirana")); assertTrue(com.axiom.gaddi.ui.lowers("1 bori returned on DS-0001, ₹9,200. Damp")); assertFalse(com.axiom.gaddi.ui.lowers("Sale DS-0001 confirmed: Shah Kirana, ₹27,600")) }

    @Test fun theQrAsksOnlyForWhatIsStillOwedOnThatBill() = runBlocking {
        val ops = Ops(db, db.dao(), repo); val b = buyer(null); val i = moong(); val one = deal(form(b, i)); suspend fun ask(d: String) = ops.payMe(b, setOf(d), "x")?.paise
        assertNull("no UPI ID, no payment code", ask(one)); ops.settings(db.dao().businessNow()!!.copy(upiId = "ramesh@okhdfc", gstin = "27ABCDE1234F1Z5"), "upi"); assertEquals(27_600_00L, ask(one)); fails { ops.settings(db.dao().businessNow()!!.copy(upiId = "ramesh@ok&am=1"), "upi") }
        Thread.sleep(3); val two = deal(form(b, repo.saveItem(null, "Besan", "", 100_000, gstBp = 500))); ops.invoice(two); assertEquals("with its GST", 28_980_00L, ask(two)); repo.recordMoney(newId(), b, 30_000_00, true, ""); assertNull("the older bill is paid, so it never asks again", ask(one)); assertEquals(26_580_00L, ask(two)); ops.returnGoods(newId(), two, 1000, ""); assertEquals(17_380_00L, ask(two))
    }
    @Test fun dalaliBillAsksForItsDalaliAndTax() = runBlocking { val ops = Ops(db, db.dao(), repo); ops.settings(db.dao().businessNow()!!.copy(upiId = "c@ybl1".replace("c@", "cc@"), dalaliGstBp = 1800, gstin = "27ABCDE1234F1Z5"), "x"); val b = buyer(null); val s = supplier(); deal(sauda(b, s, moong())); val (bill, _) = ops.dalaliBill(b); assertEquals(276_00L + 49_68L, ops.payMe(b, bill.deals.toSet() + bill.id, bill.no)!!.paise) }
}
