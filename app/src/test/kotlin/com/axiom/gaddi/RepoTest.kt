package com.axiom.gaddi

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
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
}
