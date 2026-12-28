package com.axiom.gaddi

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.*
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** One phone plays the owner's and the munim's in turn, with the real encrypted files. Only for a build with no real khata in it. */
@RunWith(AndroidJUnit4::class)
class CarryDeviceTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>(); private val book get() = Accounts.on(c)
    private class Phone(val db: GaddiDb, val repo: Repo, val carry: Carry, val ops: Ops)
    private fun open(): Phone { System.loadLibrary("sqlcipher"); val name = Mode.dbName(c); val db = Room.databaseBuilder(c, GaddiDb::class.java, name).openHelperFactory(SupportOpenHelperFactory(fastKey(c.getDatabasePath(name), Vault.password(c, name)))).addCallback(GaddiDb.appendOnly).build()
        val repo = Repo(db, db.dao(), Di.who(c)); return Phone(db, repo, Carry(c, db, repo), Ops(db, db.dao(), repo)) }
    private suspend fun refused(words: String, block: suspend () -> Unit) { val e = runCatching { block() }.exceptionOrNull(); assertNotNull("should have been refused: $words", e); assertTrue("${e!!.message}", words in e.message.orEmpty()) }
    private suspend fun opened(f: File, secret: String) = Carry.open(c, f.inputStream(), secret)
    private fun copy(f: File) = File(c.cacheDir, "kept-${f.name}").also { f.copyTo(it, true) }
    private fun sale(p: String, i: String, bori: Long = 3) = DealForm(newId(), DealKind.SALE, p, i, bori * 1000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000)
    /** The other phone has never seen these people. */ private fun otherPhone() { book.signOut(); Accounts::class.java.getDeclaredMethod("store", List::class.java).apply { isAccessible = true }.invoke(book, emptyList<Account>()) }
    private val password = "moong mogar 92"

    @Before fun onlyOnTheTestCopy() { Assume.assumeTrue("never beside a real khata", c.packageName != "com.axiom.gaddi"); Mode.setPractice(c, false) }

    @Test fun aKhataTravelsAndComesBackWhole() = runBlocking {
        val n = "9${(100_000_000..999_999_999).random()}"; val owner = book.create(n, "Owner", "Test Traders", "Trader", "135790"); book.signIn(owner.id); var p = open()
        p.repo.setUp("Test Traders", "Owner", "Trader"); val shah = p.repo.saveParty(null, "शाह किराना", PartyType.BUYER, "9000000001", 1_00_000_00, ""); val moong = p.repo.saveItem(null, "Moong", "", 100_000)
        val first = (p.repo.saveDeal(sale(shah, moong)) as SaveDeal.Saved).id; File(Mode.folder(c, "photos"), "bill.jpg").writeText("a photo"); val order = p.ops.order(shah, moong, 1000, MandiUnit.BORI, 100_000, null, null)
        book.create("8${n.drop(1)}", "Suresh", "", "", "246802", staffOf = owner); val munim = book.linkUp(book.team(owner).single()); assertTrue(munim.tag.startsWith("M"))
        val forHim = copy(p.carry.forMunim(munim, "K7QM-2XPD-9RTA")); refused("8 letters") { p.carry.backup("short") }; val before = copy(p.carry.backup(password))
        assertFalse("nothing readable in the file", String(before.readBytes(), Charsets.ISO_8859_1).let { "Test Traders" in it || "SQLite" in it })
        refused("does not open") { opened(before, "moong mogar 93") }; refused("damaged") { before.copyTo(File(c.cacheDir, "cut"), true).also { f -> f.writeBytes(f.readBytes().dropLast(40).toByteArray()) }.let { opened(it, password) } }
        // Something written after the backup is gone once the backup is back.
        p.repo.saveDeal(sale(shah, moong, 1).copy(acceptedWarnings = emptyList())); assertEquals(2, p.db.dao().deals().first().size); p.db.close()

        // --- the munim's phone ---
        book.signOut(); refused("in the way") { Carry.install(c, opened(forHim, "K7QM-2XPD-9RTA")) }; otherPhone(); val a = opened(forHim, "K7QM-2XPD-9RTA"); assertEquals(1L to 1L, Carry.count(a)); assertEquals("only the munim is in it", listOf("Suresh"), a.people.map { it.name }); Carry.install(c, a); assertEquals(SignIn.Ok, book.check(munim.id, "246802")); book.signIn(munim.id); p = open()
        assertTrue(p.repo.who.staff); assertEquals(munim.tag, p.repo.who.tag); refused("Only the owner") { p.carry.backup(password) }; refused("nothing new") { p.carry.entries() }
        val his = p.repo.saveParty(null, "Ganesh Stores", PartyType.BUYER, null, null, ""); val sold = p.repo.saveDeal(sale(his, moong, 2).copy(more = listOf(Goods(moong, 1000, MandiUnit.BORI, 90_00, MandiUnit.KG, 100_000)), orderId = order)) as SaveDeal.Saved
        assertEquals("DS-${munim.tag}-0001", p.db.dao().dealNow(sold.id)!!.slipNo); p.repo.recordMoney(newId(), shah, 5_000_00, true, "Cash"); p.ops.returnGoods(newId(), first, 1000, "Damp"); p.repo.receive("", "Photo", File(Mode.folder(c, "photos"), "his.jpg").apply { writeText("his photo") }.path, InboxKind.BILL)
        assertTrue(p.carry.waiting() > 4); val sent = copy(p.carry.entries()); refused("not in this copy yet") { p.carry.renew(opened(forHim, "K7QM-2XPD-9RTA")) }
        val due = p.db.dao().party(shah).first()!!.balancePaise; p.db.close(); val name = Mode.dbName(c); val raw = c.getDatabasePath(name).copyTo(File(c.cacheDir, "raw"), true); val wal = File(c.getDatabasePath(name).path + "-wal").takeIf { it.exists() }?.copyTo(File(c.cacheDir, "raw-wal"), true); File(Mode.folder(c, "photos"), "his.jpg").delete()

        // --- the owner's phone ---
        otherPhone(); File(Mode.folder(c, "photos", name), "bill.jpg").delete(); val b = opened(before, password); assertEquals(setOf("Owner", "Suresh"), b.people.map { it.name }.toSet()); Carry.install(c, b); assertEquals(SignIn.Ok, book.check(owner.id, "135790")); book.signIn(owner.id); p = open()
        assertEquals("as it was at the backup", 1, p.db.dao().deals().first().size); assertEquals("शाह किराना", p.db.dao().partyNow(shah)!!.name); assertEquals("a photo", File(Mode.folder(c, "photos"), "bill.jpg").readText()); assertEquals("", p.repo.who.tag)
        val (from, parcel) = p.carry.openEntries { sent.inputStream() }; assertEquals("Suresh", from.name); val got = p.carry.take(from, parcel); assertEquals(1, got.deals); assertEquals(1, got.money); assertEquals(5_000_00L, got.moneyPaise); assertTrue(got.notes.toString(), got.notes.isEmpty())
        assertEquals("both phones now agree", due, p.db.dao().party(shah).first()!!.balancePaise); assertEquals(27_400_00L, p.db.dao().party(his).first()!!.balancePaise); assertEquals(2, p.db.dao().lines(sold.id).first().size); assertEquals("his photo", File(Mode.folder(c, "photos"), "his.jpg").readText()); assertEquals(OrderStatus.DONE, p.db.dao().orderNow(order)!!.status)
        assertTrue("his name is on it", p.db.dao().audit().first().any { it.by == "Suresh" && "₹5,000" in it.text }); val again = p.carry.openEntries { sent.inputStream() }; assertTrue("twice adds nothing", p.carry.take(again.first, again.second).none); assertEquals(due, p.db.dao().party(shah).first()!!.balancePaise)
        assertEquals("the owner's own numbers carry on", "DS-0002", p.db.dao().dealNow((p.repo.saveDeal(sale(shah, moong, 1)) as SaveDeal.Saved).id)!!.slipNo)
        val newer = copy(p.carry.forMunim(book.all.first { it.id == munim.id }, munim.link)); refused("not a file of entries") { p.carry.openEntries { newer.inputStream() } }; book.linkUp(book.all.first { it.id == munim.id }); refused("not from a munim") { p.carry.openEntries { sent.inputStream() } }; p.db.close()

        // --- the munim's phone again, with the owner's newer copy ---
        otherPhone(); val at = c.getDatabasePath(name); for (x in listOf("-wal", "-shm")) File(at.path + x).delete(); raw.copyTo(at, true); wal?.copyTo(File(at.path + "-wal"), true); book.adopt(listOf(munim.copy(away = true))); book.signIn(munim.id); p = open(); assertEquals(3, p.db.dao().deals().first().size)
        p.carry.renew(opened(newer, munim.link)); p = open(); assertEquals("his and the owner's newer one", 4, p.db.dao().deals().first().size); assertEquals(0, p.carry.waiting()); assertEquals("DS-${munim.tag}-0002", p.repo.nextNo("DS") { p.db.dao().dealCount(it) }); p.db.close(); book.signOut()
        assertTrue("no unlocked copies left lying about", c.cacheDir.listFiles().orEmpty().none { it.name.startsWith("parcel-") }); c.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("kept-") || it.name.startsWith("raw") || it.name == "cut" }.forEach { it.delete() }
    }

    @Test fun aTamperedPhoneCannotApproveOrRaiseALimit() = runBlocking {
        val n = "7${(100_000_000..999_999_999).random()}"; val owner = book.create(n, "Owner", "Test Traders", "Trader", "135790"); book.signIn(owner.id); val p = open(); p.repo.setUp("Test Traders", "Owner", "Trader"); val s = p.repo.saveParty(null, "Trader B", PartyType.SUPPLIER, "9000000002", null, ""); p.repo.saveItem(null, "Moong", "", 100_000)
        book.create("6${n.drop(1)}", "Suresh", "", "", "246802", staffOf = owner); val m = book.linkUp(book.team(owner).single()); val bad = newId(); val bill = newId(); val claim = newId(); val now = System.currentTimeMillis()
        val rows = org.json.JSONObject(); for (t in listOf("Party", "Item", "InboxItem", "Deal", "DealEvent", "GoodsReturn", "LedgerEntry", "StockCount", "BuyerOrder", "Quote", "QualityRating", "Bill", "AccountClaim", "ReplyDraft", "ReminderLog", "Invoice", "InvoiceLine", "ReadField", "AuditEntry")) rows.put(t, org.json.JSONArray())
        fun o(vararg x: Pair<String, Any>) = org.json.JSONObject().also { j -> x.forEach { (k, v) -> j.put(k, v) } }
        rows.getJSONArray("Party").put(o("id" to bad, "name" to "Crook", "type" to "BUYER", "aliases" to "", "createdAt" to now, "creditLimitPaise" to 99_99_99_999L, "lang" to "HI", "x; DROP TABLE Deal" to "1")).put(o("id" to s, "name" to "Changed", "type" to "SUPPLIER", "aliases" to "", "createdAt" to now, "lang" to "HI"))
        rows.getJSONArray("Bill").put(o("id" to bill, "supplierId" to s, "billNo" to "X1", "amountPaise" to 5_000_00, "day" to 20_000, "status" to "PAID", "createdAt" to now, "actionId" to newId())); rows.getJSONArray("AccountClaim").put(o("id" to claim, "partyId" to s, "accountNo" to "50100000009083", "source" to "x", "status" to "VERIFIED", "createdAt" to now, "calledAt" to now))
        rows.getJSONArray("LedgerEntry").put(o("id" to newId(), "partyId" to s, "amountPaise" to 5_000_00, "note" to "Paid bill X1", "refId" to bill, "at" to now, "actionId" to "paid:$bill")); rows.getJSONArray("AuditEntry").put(o("seq" to 1, "at" to now, "text" to "Owner approved", "by" to ""))
        val f = File(c.cacheDir, "evil"); fun write(version: Int) = java.util.zip.ZipOutputStream(Locked.writer(f.outputStream(), m.link)).use { z -> fun put(k: String, v: String) { z.putNextEntry(java.util.zip.ZipEntry(k)); z.write(v.toByteArray()); z.closeEntry() }
            put("info.json", o("load" to "ENTRIES", "at" to now, "version" to version, "db" to owner.db, "from" to "someone else", "people" to org.json.JSONArray(), "business" to "x").toString()); put("rows.json", rows.toString()); put("photos/../../../evil.txt", "x") }
        write(GaddiDb.VERSION + 1); refused("different versions") { val (a, b) = p.carry.openEntries { f.inputStream() }; p.carry.take(a, b) }; write(GaddiDb.VERSION); val (a, b) = p.carry.openEntries { f.inputStream() }; p.carry.take(a, b)
        assertNull("no limit travels", p.db.dao().partyNow(bad)!!.creditLimitPaise); assertEquals("nobody here is renamed", "Trader B", p.db.dao().partyNow(s)!!.name); assertEquals(BillStatus.OPEN, p.db.dao().billNow(bill)!!.status); assertEquals(0L, p.db.dao().party(s).first()!!.balancePaise); assertNull("no account is verified", p.db.dao().accountNow(s)); p.db.dao().claimNow(claim)!!.let { assertEquals(ClaimStatus.OPEN, it.status); assertNull(it.calledAt) }
        assertEquals("and it is written under his name", "Suresh", p.db.dao().audit().first().first { it.text == "Owner approved" }.by); assertFalse(File(c.filesDir, "evil.txt").exists() || File(c.filesDir.parentFile, "evil.txt").exists()); p.db.close(); f.delete(); book.signOut()
    }
}
