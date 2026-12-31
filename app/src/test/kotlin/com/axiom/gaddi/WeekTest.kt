package com.axiom.gaddi

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
import com.axiom.gaddi.ui.Lang
import com.axiom.gaddi.ui.saved
import com.axiom.gaddi.ui.tr
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The six demo days, played through the same functions the screens call. The words come from the drawn bill's text, not from OCR. */
@RunWith(RobolectricTestRunner::class)
class WeekTest {
    private lateinit var db: GaddiDb; private lateinit var repo: Repo; private lateinit var munim: Repo
    private val monday = LocalDate.of(2026, 12, 28)
    @Before fun open() { db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), GaddiDb::class.java).allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build(); repo = Repo(db, db.dao(), Who(demo = true)); munim = Repo(db, db.dao(), Who("Suresh", true, demo = true)) }
    @After fun close() { Clock.shiftMs = 0; db.close() }
    private suspend fun fails(f: suspend () -> Unit): String { try { f() } catch (e: Exception) { return e.message.orEmpty() }; fail("should have been refused"); return "" }

    /** Reads the bill as the check screen does, links the newest unbilled purchase, and saves it. */
    private suspend fun play(day: DemoDay): BillView {
        Clock.shiftMs = monday.plusDays(day.ordinal.toLong()).atTime(10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis()
        Practice(db, db.dao(), repo).fill(day) { repo.receive(it.text(), "Sample bill for demo", as_ = InboxKind.BILL) }
        val i = db.dao().inbox().first().single(); val r = MandiReader.readBill(i.text, repo.knownSuppliers()); val g = MandiReader.readGoods(i.text, repo.knownItems()).single(); val s = r.supplier.value!!
        val used = db.dao().bills().first().mapNotNull { it.bill.dealId }; val deals = db.dao().purchasesNow(s).map { it.deal }; val deal = deals.firstOrNull { it.id !in used } ?: deals.first { it.amountPaise == r.amountPaise.value }
        val id = munim.saveBill(Bill(newId(), s, r.billNo.value!!, r.amountPaise.value!!, r.date.value!!.toEpochDay(), r.accountNo.value, r.ifsc.value, deal.id, g.qtyMilli, g.unit, g.ratePaise, g.rateUnit, null, i.id, BillStatus.OPEN, nowMs(), newId(), r.dueDate.value?.toEpochDay(), itemId = g.item.value, upiId = r.upi))
        return see(id).also { assertEquals("${day.title}: ${it.verdict.findings}", day.expect, it.verdict.decision); assertTrue(it.verdict.findings.all { f -> f.next.isNotEmpty() }); inOtherLanguages(it) }
    }
    /** Every reason and next step must read in Hindi and Marathi too, with all of its figures. */
    private fun inOtherLanguages(v: BillView) { val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        try { for (l in listOf(Show.HI, Show.MR)) { Lang.use(c, l); for (t in v.verdict.findings.flatMap { f -> listOf(f.reason, f.next) + f.proof.map { it.what } } + v.verdict.passed) { val out = tr(t)
            assertFalse("$l still English: $t -> $out", Regex("[a-z]{4,}").containsMatchIn(out.replace(Regex("GallaPay|bori|“[^”]*”|Toor Dal|Chana Dal|Moong Dal"), ""))); for (n in Regex("₹[\\d,]*\\d").findAll(t)) assertTrue("$l lost ${n.value}: $out", n.value in out) } } } finally { Lang.use(c, Show.EN) } }
    private suspend fun see(id: String) = repo.billView(id).first()!!
    private fun rules(v: BillView) = v.verdict.findings.map { it.rule }.toSet()

    @Test fun monReturnedGoodsPayOnlyWhatIsRight() = runBlocking {
        val v = play(DemoDay.RETURNED); val id = v.bill.id; assertEquals(setOf(Rule.AMOUNT_DIFFERS, Rule.DEAL_MISMATCH), rules(v)); assertEquals(84_600_00L, v.correctPaise)
        val shown = v.verdict.findings.flatMap { it.proof }; assertTrue("$shown", Proof("Quantity", "18 bori (900 kg)", "1,000 kg") in shown && Proof("Rate", "₹94/kg", "₹96/kg") in shown)
        fails { munim.approveCorrected(id) }; assertTrue(repo.approveCorrected(id, " by voice")); assertEquals(84_600_00L, see(id).bill.nowPaise)
        val owed = -db.dao().parties().first().first { it.party.id == v.bill.supplierId }.balancePaise; assertEquals(84_600_00L, owed)
        repo.simulate(id, SimAnswer.SUCCESS); assertEquals(BillStatus.PAID, see(id).bill.status); assertEquals("nothing left over", 0L, db.dao().ledgerNow(v.bill.supplierId!!).sumOf { it.amountPaise }); assertEquals(11_400_00L, saved(listOf(see(id))))
        assertTrue(db.dao().audit().first().any { it.text.startsWith("Simulated payment of ₹84,600") && "SIM-" in it.text })
    }
    @Test fun tueTheSameBillIsBlockedAndCannotBePaid() = runBlocking {
        val v = play(DemoDay.TWICE); val id = v.bill.id; val f = v.verdict.findings.first(); assertTrue(f.toString(), f.rule in setOf(Rule.DUPLICATE_BILL_NO, Rule.SAME_DOCUMENT)); assertTrue(f.reason, "paid on 23 Dec 2026" in f.reason)
        fails { repo.approve(id) }; repo.rejectBill(id, "Already paid"); assertEquals(57_000_00L, saved(listOf(see(id)))); assertEquals(BillStatus.REJECTED, see(id).bill.status)
    }
    @Test fun wedNewAccountWaitsForTheSavedNumber() = runBlocking {
        val v = play(DemoDay.ACCOUNT); val id = v.bill.id; assertEquals(setOf(Rule.ACCOUNT_CHANGED, Rule.ORDERS_IN_BILL), rules(v)); assertEquals(Proof("Bank account", "••2208", "••9083"), v.verdict.findings.first { it.rule == Rule.ACCOUNT_CHANGED }.proof.single())
        fails { repo.approve(id) }; val k = db.dao().openClaims(v.bill.supplierId!!).single(); fails { repo.verifyClaim(k.id) }; fails { munim.called(k.id) }
        repo.called(k.id, "no"); assertTrue(db.dao().audit().first().any { it.text.startsWith("Simulated call") }); repo.rejectClaim(k.id); assertEquals("the bill still asks for the other account", Decision.HOLD, see(id).verdict.decision); assertEquals("50100000002208", db.dao().accountNow(v.bill.supplierId)!!.accountNo)
    }
    @Test fun thuAGoodBillIsApprovedAndPaidOnce() = runBlocking {
        val v = play(DemoDay.GOOD); val id = v.bill.id; assertEquals(today().toEpochDay(), v.bill.dueDay); fails { munim.approve(id) }; fails { repo.simulate(id, SimAnswer.SUCCESS) }; repo.approve(id)
        repo.simulate(id, SimAnswer.PENDING); assertEquals(BillStatus.HANDED_OFF, see(id).bill.status); repo.simulate(id, SimAnswer.FAILED); assertEquals("approval stands after a failure", BillStatus.APPROVED, see(id).bill.status)
        repo.simulate(id, SimAnswer.SUCCESS); fails { repo.simulate(id, SimAnswer.SUCCESS) }; assertEquals(1, db.dao().payments(id).first().count { it.event == PayEvent.PAID }); assertTrue(db.dao().lastPaid(id)!!.ref!!.startsWith("SIM-20261231-"))
    }
    @Test fun friThePartThatFitsTheBudgetGoesNow() = runBlocking {
        val v = play(DemoDay.BUDGET); val id = v.bill.id; assertEquals(setOf(Rule.WEEKLY_BUDGET), rules(v)); val left = repo.week().first()!!.leftPaise!!; assertEquals(150_000_00L - 56_000_00L - 54_000_00L, left); assertTrue(v.verdict.findings[0].next.startsWith("Pay ₹40,000 now and ₹22,000 later"))
        fails { munim.payPart(id, left, today().toEpochDay() + 3) }; fails { repo.payPart(id, v.bill.amountPaise, today().toEpochDay() + 3) }; fails { repo.payPart(id, left, today().toEpochDay()) }
        repo.payPart(id, left, monday.plusDays(7).toEpochDay()); repo.approve(id); assertEquals("approved money is already spoken for", 0L, repo.week().first()!!.leftPaise); repo.simulate(id, SimAnswer.SUCCESS)
        see(id).let { assertEquals(BillStatus.OPEN, it.bill.status); assertEquals(22_000_00L, it.bill.leftPaise); assertEquals("the rest is over this week's budget too", Decision.HOLD, it.verdict.decision) }
        Clock.shiftMs += 3 * 86_400_000L; assertEquals(DayOfWeek.MONDAY, today().dayOfWeek); assertEquals("a new week", Decision.PAY, see(id).verdict.decision); repo.approve(id); repo.simulate(id, SimAnswer.SUCCESS); assertEquals(BillStatus.PAID, see(id).bill.status); assertEquals(0L, db.dao().ledgerNow(v.bill.supplierId!!).sumOf { it.amountPaise })
    }
    @Test fun satWagesStayUntouched() = runBlocking {
        val v = play(DemoDay.WAGES); val id = v.bill.id; assertEquals(setOf(Rule.LOW_CASH), rules(v)); val p = repo.week().first()!!.plan!!; assertEquals(27_000_00L, p.freePaise); assertEquals(21_000_00L, v.verdict.findings[0].impactPaise); assertTrue(v.verdict.findings[0].next, "until collections arrive" in v.verdict.findings[0].next)
        repo.payPart(id, p.freePaise, today().toEpochDay() + 2); repo.approve(id); repo.simulate(id, SimAnswer.SUCCESS); repo.week().first()!!.plan!!.let { assertEquals(0L, it.freePaise); assertEquals(53_000_00L, it.cashPaise) }
    }

    @Test fun answersComeFromTheRecords() = runBlocking {
        val v = play(DemoDay.ACCOUNT); val f = repo.askFacts(); assertTrue(Answers.of("Is supplier ka bank account badla hai kya?", f, Tongue.EN, bill = v.bill.id).text.contains("••9083")); assertTrue(Answers.of("Is bill ko hold kyun kiya?", f, Tongue.EN, bill = v.bill.id).text.contains("bank account is different")); assertEquals("You owe 1 supplier ₹59,000 in all.", Answers.of("Mere supplier ka kitna payment pending hai?", f, Tongue.EN).text)
    }
    @Test fun theOwnerCanAskAndTheMunimAnswers() = runBlocking {
        val id = play(DemoDay.GOOD).bill.id; fails { munim.askMunim(id, "Count the bags") }; fails { munim.keepOnHold(id, "Because I say") }; repo.askMunim(id, "Count the bags"); munim.answerCheck(id, "All 8 are here"); assertNull(see(id).bill.ask); val e = db.dao().audit().first().first { "answered" in it.text }; assertEquals("Suresh", e.by); fails { munim.answerCheck(id, "again") }; repo.keepOnHold(id, "Waiting for the truck"); assertEquals(BillStatus.OPEN, see(id).bill.status)
    }
    @Test fun aRealShopCannotRecordAPretendPayment() = runBlocking {
        val id = play(DemoDay.GOOD).bill.id; repo.approve(id); val real = Repo(db, db.dao(), Who()); assertTrue(fails { real.simulate(id, SimAnswer.SUCCESS) }.contains("demo only")); assertEquals(BillStatus.APPROVED, see(id).bill.status)
    }
    @Test fun aForwardedTextIsTheSameDocument() = runBlocking {
        val v = play(DemoDay.GOOD); val text = db.dao().inboxNow(v.bill.inboxId!!)!!.text; val again = repo.receive("  " + text.uppercase(), "Shared", as_ = InboxKind.BILL); val id = repo.saveBill(v.bill.copy(id = newId(), billNo = "TOTALLY-NEW", actionId = newId(), inboxId = again, docHash = null)); assertEquals(Rule.SAME_DOCUMENT, see(id).verdict.findings.first().rule); assertEquals(Decision.BLOCK, see(id).verdict.decision)
    }
}
