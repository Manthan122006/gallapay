package com.axiom.gaddi

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Runs the labelled bills in data/ through the reader and the rules, and writes what really happened to data/results.md. */
@RunWith(RobolectricTestRunner::class)
class MeasureTest {
    private val dir = File("../data")
    @Test fun labelledBills() = runBlocking {
        dir.resolve("results.md").writeText("# Measured on labelled bills\n\nWritten by `MeasureTest`, not by hand. Run `./gradlew :app:testDebugUnitTest --tests '*MeasureTest*'` to make it again. What this does and does not prove is in [DATA.md](DATA.md).\n")
        measure("labels.csv", "First set, used to improve the reader"); measure("labels-fresh.csv", "Second set, new layouts. The first run, before any fixing, is in DATA.md")
    }
    private suspend fun measure(labels: String, title: String) {
        val lines = dir.resolve(labels).readLines(); val head = lines[0].split(","); val rows = lines.drop(1).map { head.zip(it.split(",")).toMap() }
        val now = LocalDate.of(2026, 12, 28).atTime(10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); Clock.shiftMs = now - System.currentTimeMillis()
        val fields = linkedMapOf<String, IntArray>(); var decided = 0; var named = 0; var alone = 0; var bad = 0; var caught = 0; var falseStop = 0; val misses = mutableListOf<String>()
        for (r in rows) { fun v(k: String) = r.getValue(k)
            val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), GaddiDb::class.java).allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build(); val dao = db.dao(); val repo = Repo(db, dao, Who(demo = true)); val long = now - 60 * 86_400_000L
            val items = listOf("Toor Dal" to "toor, तूर दाल, तूर डाळ, तूर", "Chana Dal" to "chana, चना दाल, चणा डाळ", "Moong Dal" to "moong, मूंग दाल, मूग डाळ").associate { (n, a) -> n to repo.saveItem(null, n, a, 50_000) }
            val who = listOf(Triple("Patel Dal Mill", "7731", "patel, पटेल दाल मिल, पटेल"), Triple("Shah Grain Traders", "4471", "shah, शाह ग्रेन, शाह"), Triple("Kutch Pulses Co.", "2208", "kutch, कच्छ पल्सेस, कच्छ")).associate { (n, e, a) -> n to newId().also { dao.save(Party(it, n, PartyType.SUPPLIER, "0000000001", long, a, null, long)); dao.add(BankAccount(newId(), it, "5010000000$e", null, long, true, "Test")) } }
            dao.save(Business(name = "Test", owner = "Test", role = "Trader", weeklyBudgetPaise = v("budget_left").toLong() * 100, weeklyFixedPaise = 45_000_00, cashPaise = v("cash_free").toLong() * 100 + 45_000_00, cashAt = now))
            val s = who.getValue(v("supplier")); val day = LocalDate.parse(v("date")); val sum = v("amount").toLong() * 100
            val deal = if (v("deal_goods").isEmpty()) null else Deal(newId(), "PU-0001", DealKind.PURCHASE, s, items.getValue(v("deal_goods")), v("deal_kg").toLong() * 1000 / 50, MandiUnit.BORI, v("deal_rate").toLong() * 100, MandiUnit.KG, 50_000, v("deal_kg").toLong() * v("deal_rate").toLong() * 100, null, null, now - 9 * 86_400_000L, newId()).also { dao.add(it); v("returned_kg").toLong().let { k -> if (k > 0) dao.add(GoodsReturn(newId(), it.id, k * 1000 / 50, k * v("deal_rate").toLong() * 100, "Test", now - 5 * 86_400_000L, newId())) } }
            if (v("earlier_bill").isNotEmpty()) dao.add(Bill(newId(), s, v("earlier_bill"), sum, day.toEpochDay(), null, null, null, null, null, null, null, null, null, BillStatus.PAID, now - 4 * 86_400_000L, newId(), paidPaise = sum))

            val text = dir.resolve("bills/${v("file")}").readText(); val b = MandiReader.readBill(text, repo.knownSuppliers()); val g = MandiReader.readGoods(text, repo.knownItems()).singleOrNull()?.takeIf { it.unit != null && it.rateUnit != null }
            // A person fills in only what the app will not go on without. Anything else it missed stays empty, as it would in the shop.
            fun <T> score(name: String, got: T?, sure: Boolean, want: T, insists: Boolean = true): T? { val n = fields.getOrPut(name) { IntArray(4) }; val k = if (got != null && sure) (if (got == want) 0 else 3) else if (insists) 1 else 2; n[k]++
                if (k > 0) misses += "${v("file")}: " + when (k) { 1 -> "asked for the $name"; 2 -> "could not read the $name, and only said so"; else -> "read the $name as $got, should be $want" }; return if (k == 1) want else if (k == 2) null else got }
            val before = misses.size
            val bill = Bill(newId(), score("supplier", b.supplier.value, b.supplier.sure == Sure.HIGH, s), score("bill number", b.billNo.value, b.billNo.sure == Sure.HIGH, v("bill_no"))!!, score("amount", b.amountPaise.value, b.amountPaise.sure == Sure.HIGH, sum)!!, score("date", b.date.value, b.date.sure == Sure.HIGH, day)!!.toEpochDay(), score("account", b.accountNo.value, b.accountNo.sure == Sure.HIGH, v("account"), b.accountUnread || b.accountNo.value != null), null, deal?.id,
                score("quantity", g?.qtyMilli, true, v("qty_kg").toLong() * 1000, false), g?.unit, score("rate", g?.ratePaise, true, v("rate").toLong() * 100, false), g?.rateUnit, null, repo.receive(text, "Test", as_ = InboxKind.BILL), BillStatus.OPEN, now, newId(), itemId = score("goods", g?.item?.value, true, items.getValue(v("goods")), false), chargesPaise = b.chargesPaise)
            if (misses.size == before) alone++
            val out = repo.billView(repo.saveBill(bill)).first()!!.verdict; val stop = v("expected") != "PAY"; val right = out.decision.name == v("expected"); if (right) decided++ else misses += "${v("file")}: said ${out.decision}, should be ${v("expected")} (${v("kind")}): ${out.findings.map { it.rule }}"
            if (stop) { bad++; if (out.decision in listOf(Decision.HOLD, Decision.BLOCK)) caught++; if (out.findings.any { it.rule.name == v("rule") }) named++ else misses += "${v("file")}: stopped without ${v("rule")}: ${out.findings.map { it.rule }}" } else if (out.decision != Decision.PAY) falseStop++
            db.close() }
        Clock.shiftMs = 0; val n = rows.size; val f = fields.values.sumOf { it.sum() }; val ok = fields.values.sumOf { it[0] }; val wrong = fields.values.sumOf { it[3] }; val asked = fields.values.sumOf { it[1] }
        dir.resolve("results.md").appendText(buildString {
            appendLine("\n## $title ($n bills)\n")
            appendLine("| Measure | Result |\n|---|---|\n| Fields read correctly without help | $ok of $f |\n| Fields the app stops and asks for | $asked of $f |\n| Fields it could not read, said so, and carried on without | ${f - ok - wrong - asked} of $f |\n| Fields read wrongly without a warning | $wrong of $f |\n| Bills where every field was read without help | $alone of $n |\n| Decisions that follow the written rules | $decided of $n |\n| Planted problems stopped | $caught of $bad |\n| Planted problems stopped for the right reason | $named of $bad |\n| Good bills stopped by mistake | $falseStop of ${n - bad} |\n")
            appendLine("| Field | Correct | Asked | Left empty | Wrong |\n|---|---|---|---|---|"); fields.forEach { (k, x) -> appendLine("| $k | ${x[0]} | ${x[1]} | ${x[2]} | ${x[3]} |") }
            appendLine("\n### Every miss\n"); if (misses.isEmpty()) appendLine("None.") else misses.forEach { appendLine("- $it") } })
        assertTrue("a planted problem got through: $misses", caught == bad)
    }
}
