package com.axiom.gaddi.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE
import android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
import androidx.core.content.edit
import androidx.room.withTransaction
import com.axiom.gaddi.rules.Locked
import com.axiom.gaddi.rules.Money
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

enum class Load { BACKUP, MUNIM, ENTRIES }

/** A locked file that has been opened into a private folder and read to its end, but not used yet. */
class Parcel(val dir: File, val info: JSONObject) {
    val load get() = Load.valueOf(info.getString("load")); val business: String get() = info.getString("business"); val at get() = info.getLong("at"); val db: String get() = info.getString("db"); val from: String get() = info.getString("from")
    val people get() = info.getJSONArray("people").let { a -> (0 until a.length()).map { Account.of(a.getJSONObject(it)) } }
    fun drop() { dir.deleteRecursively() }
}
/** What arrived from a munim's phone, in words the owner can check. */
data class Arrived(val deals: Int, val money: Int, val moneyPaise: Long, val others: Int, val notes: List<String>) { val none get() = deals + money + others == 0 }

/**
 * Moves a khata between phones without a server: a backup the owner keeps, a copy for a munim's own phone, and the munim's new
 * entries coming home. Every file is locked (see [Locked]); the owner carries it by WhatsApp, Drive or cable.
 */
@Singleton
class Carry @Inject constructor(@param:ApplicationContext private val c: Context, private val db: GaddiDb, private val repo: Repo) {
    private val sql get() = db.openHelper.writableDatabase
    private fun out(name: String) = File(File(c.cacheDir, "slips").apply { mkdirs() }, name)

    private fun pack(f: File, secret: String, info: JSONObject, body: (ZipOutputStream) -> Unit) { val tmp = File(f.path + ".part")
        try { ZipOutputStream(Locked.writer(tmp.outputStream().buffered(), secret)).use { z -> z.putNextEntry(ZipEntry("info.json")); z.write(info.toString().toByteArray()); z.closeEntry(); body(z) }
            // Read back in full before anyone relies on it.
            Locked.reader(tmp.inputStream().buffered(), secret).use { r -> val b = ByteArray(64 * 1024); while (r.read(b) >= 0) Unit }
            check(tmp.renameTo(f)) { "The file could not be saved on this phone." } } finally { tmp.delete() } }
    private fun ZipOutputStream.file(name: String, f: File) { if (!f.isFile) return; putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(this) }; closeEntry() }
    private fun info(load: Load, people: List<Account>) = JSONObject().put("load", load.name).put("at", System.currentTimeMillis()).put("version", sql.version).put("db", Mode.dbName(c)).put("from", Mode.account(c)?.id ?: "demo").put("people", JSONArray(people.map { it.json() }))

    /** Holding the write lock means no entry can land while the file is being copied. The log beside it holds the newest pages, so it goes too. */
    private suspend fun whole(f: File, secret: String, load: Load, people: List<Account>, media: Boolean) = withContext(Dispatchers.IO) {
        val name = Mode.dbName(c); check(!Mode.isPractice(c)) { "The demo khata has nothing to back up." }; val biz = repo.dao.businessNow()!!.name
        db.withTransaction { val at = c.getDatabasePath(name); val base = JSONObject(); TABLES.forEach { base.put(it, last(it)) }
            pack(f, secret, info(load, people).put("business", biz).put("key", String(Vault.password(c, name))).put("base", base)) { z -> z.file("khata", at); z.file("khata-wal", File(at.path + "-wal"))
                if (media) for (k in KINDS) Mode.folder(c, k).listFiles()?.forEach { z.file("$k/${it.name}", it) } } }
        f
    }
    suspend fun backup(password: String): File { repo.ownerOnly("back up the khata"); Locked.weak(password)?.let { throw IllegalArgumentException(it) }; val me = Mode.account(c)!!; val book = Accounts.on(c)
        return whole(out("GallaPay-backup-${today()}.gaddi"), password, Load.BACKUP, listOf(me) + book.team(me), true).also { repo.log("Backup file made") } }
    /** The munim's phone gets the records but no owner's PIN, so nothing on it can ever approve a payment. */
    suspend fun forMunim(m: Account, secret: String): File { repo.ownerOnly("set up a munim's phone"); require(m.link.isNotEmpty())
        return whole(out("GallaPay-for-${m.name.filter(Char::isLetterOrDigit).ifEmpty { "munim" }}.gaddi"), secret, Load.MUNIM, listOf(m.copy(away = true, quick = false, fails = 0, waitUntil = 0)), false).also { repo.log("Khata copy made for ${m.name}'s phone") } }

    // ---- A munim's own phone ----
    private fun last(t: String): Long = sql.query("SELECT COALESCE(MAX(rowid), 0) FROM $t").use { it.moveToFirst(); it.getLong(0) }
    private fun base(): JSONObject = JSONObject(c.getSharedPreferences("gaddi", Context.MODE_PRIVATE).getString("base_${Mode.dbName(c)}", "{}")!!)
    private fun Cursor.row() = JSONObject().also { o -> for (i in 0 until columnCount) when (getType(i)) { Cursor.FIELD_TYPE_NULL -> Unit; Cursor.FIELD_TYPE_INTEGER -> o.put(getColumnName(i), getLong(i)); else -> o.put(getColumnName(i), getString(i)) } }
    /** Everything written here since the owner's copy arrived. Sent whole each time: the owner's phone skips what it already has, so nothing is lost if a message is. */
    private fun mine(): JSONObject { val from = base(); val o = JSONObject(); for (t in TABLES) { val a = JSONArray(); sql.query("SELECT * FROM $t WHERE rowid > ${from.optLong(t)} ORDER BY rowid").use { while (it.moveToNext()) a.put(it.row()) }; o.put(t, a) }; return o }
    suspend fun waiting(): Int = withContext(Dispatchers.IO) { val m = mine(); listOf("Deal", "LedgerEntry", "BuyerOrder", "Bill", "StockCount", "DealEvent", "Party", "InboxItem").sumOf { m.getJSONArray(it).length() } }
    suspend fun entries(): File = withContext(Dispatchers.IO) { val me = Mode.account(c)!!; check(me.away) { "Only a munim's own phone sends entries." }; val f = out("GallaPay-entries-${me.tag}-${today()}.gaddi")
        db.withTransaction { val rows = mine(); val shut = JSONArray(); sql.query("SELECT id, status FROM BuyerOrder WHERE status != 'OPEN'").use { while (it.moveToNext()) shut.put(it.row()) }
            check(TABLES.any { rows.getJSONArray(it).length() > 0 }) { "There is nothing new to send." }
            val used = TABLES.flatMap { t -> rows.getJSONArray(t).list().flatMap { r -> listOf("photo", "audio").mapNotNull { r.optString(it).ifEmpty { null } } } }.toSet()
            pack(f, me.link, info(Load.ENTRIES, emptyList()).put("business", me.business)) { z -> z.putNextEntry(ZipEntry("rows.json")); z.write(rows.put("shut", shut).toString().toByteArray()); z.closeEntry(); for (k in KINDS) Mode.folder(c, k).listFiles()?.filter { it.path in used }?.forEach { z.file("$k/${it.name}", it) } } }
        repo.log("Entries opened to share with the owner"); f }

    /** On the owner's phone. Who sent it is proved by which munim's secret opens the file, not by what the file says. */
    suspend fun openEntries(uri: () -> InputStream): Pair<Account, Parcel> { repo.ownerOnly("take a munim's entries"); val team = Accounts.on(c).team(Mode.account(c)!!).filter { it.link.isNotEmpty() }; check(team.isNotEmpty()) { "No munim's phone is linked. Set one up in People first." }
        for (m in team) try { val p = open(c, uri(), m.link); if (p.load != Load.ENTRIES) { p.drop(); error("This is not a file of entries.") }; return m to p } catch (_: Locked.WrongPassword) { }
        error("This file is not from a munim's phone you linked.") }
    /**
     * Adds what is new and changes nothing that is here. Anything only an owner may do is taken out, because the other phone
     * could have been tampered with: limits, approvals, verified accounts and settings never travel this way.
     */
    suspend fun take(m: Account, p: Parcel): Arrived = withContext(Dispatchers.IO) { repo.ownerOnly("take a munim's entries"); try { db.withTransaction {
        check(p.info.getInt("version") == sql.version) { "The two phones have different versions of GallaPay. Update both, then try again." }
        val all = JSONObject(File(p.dir, "rows.json").readText()); var deals = 0; var money = 0; var sum = 0L; var others = 0; val notes = mutableListOf<String>(); val skip = mutableSetOf<String>()
        fun one(q: String, vararg a: Any?) = sql.query(q, a).use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }
        fun has(t: String, id: String) = one("SELECT 1 FROM $t WHERE id = ?", id) != null
        for (t in TABLES) { val cols = sql.query("PRAGMA table_info($t)").use { x -> buildSet { while (x.moveToNext()) add(x.getString(x.getColumnIndexOrThrow("name"))) } }
            for (r in all.getJSONArray(t).list()) { val id = r.optString("id")
                if (t != "AuditEntry" && t != "ReadField" && has(t, id)) continue
                when (t) {
                    "Party" -> { r.remove("creditLimitPaise"); one("SELECT name FROM Party WHERE name = ? COLLATE NOCASE AND type = ?", r.getString("name"), r.getString("type"))?.let { notes += "$it is now in your khata twice. ${m.name} added them too." } }
                    "Deal" -> { r.remove("cancelledAt"); one("SELECT slipNo FROM Deal WHERE slipNo = ?", r.getString("slipNo"))?.let { error("Slip $it is already used here. Set up ${m.name}'s phone again.") }; if (r.isNull("slipId")) deals++ }
                    "Bill" -> { r.put("status", BillStatus.OPEN.name) }
                    "AccountClaim" -> { r.put("status", ClaimStatus.OPEN.name); r.remove("calledAt"); r.remove("resolvedAt") }
                    "GoodsReturn" -> { val d = r.getString("dealId"); val sold = one("SELECT qtyMilli FROM Deal WHERE id = ? AND cancelledAt IS NULL", d)?.toLong() ?: 0; val back = one("SELECT SUM(qtyMilli) FROM GoodsReturn WHERE dealId = ?", d)?.toLong() ?: 0
                        if (back + r.getLong("qtyMilli") > sold || r.getLong("qtyMilli") <= 0) { skip += "return:${r.getString("actionId")}"; notes += "A return was left out, because it is more than was sold. Check it with ${m.name}."; continue } }
                    "LedgerEntry" -> { val a = r.getString("actionId"); if (a in skip || a.substringBefore(':', "") in OWNERS) continue }
                    "InvoiceLine" -> if (!has("Invoice", r.getString("invoiceId"))) continue
                    "AuditEntry" -> { r.remove("seq"); r.put("by", m.name); if (one("SELECT 1 FROM AuditEntry WHERE at = ? AND text = ? AND \"by\" = ?", r.getLong("at"), r.getString("text"), m.name) != null) continue }
                }
                val v = ContentValues(); for (k in r.keys()) if (k in cols) when (val x = r.get(k)) { is Number -> v.put(k, x.toLong()); else -> v.put(k, x.toString()) }
                if (sql.insert(t, if (t == "Quote") CONFLICT_REPLACE else CONFLICT_IGNORE, v) < 0) continue
                if (t == "LedgerEntry" && r.isNull("refId") && r.getString("note").startsWith("Money")) { money++; sum += kotlin.math.abs(r.getLong("amountPaise")) } else if (t in setOf("Party", "Item", "BuyerOrder", "Bill", "StockCount", "DealEvent", "GoodsReturn", "Quote", "AccountClaim")) others++
            } }
        all.optJSONArray("shut")?.list()?.forEach { runCatching { OrderStatus.valueOf(it.getString("status")) }.getOrNull()?.takeIf { s -> s != OrderStatus.OPEN }?.let { s -> repo.dao.close(it.getString("id"), s) } }
        for (k in KINDS) File(p.dir, k).listFiles()?.forEach { f -> val to = File(Mode.folder(c, k), f.name); if (!to.exists()) f.copyTo(to) }
        repo.log("Entries taken from ${m.name}'s phone: $deals deals, $money payments of ${Money.format(sum)}, $others other entries"); Arrived(deals, money, sum, others, notes)
    } } finally { p.drop() } }

    /** On the munim's phone: swaps in the owner's newer copy, but only if it already holds everything written here. */
    suspend fun renew(p: Parcel) = withContext(Dispatchers.IO) { val me = Mode.account(c)!!; check(me.away && p.load == Load.MUNIM && p.db == me.db && p.people.single().id == me.id) { "This file is for another phone." }
        val rows = mine(); val lost = look(p) { q -> listOf("Deal", "LedgerEntry", "BuyerOrder", "Bill", "Party").sumOf { t -> rows.getJSONArray(t).list().count { r -> !(t == "LedgerEntry" && r.getString("actionId").startsWith("return:")) && q("SELECT COUNT(*) FROM $t WHERE id = ?", r.getString("id")) == 0L } } }
        if (lost > 0) { p.drop(); error("$lost of your entries are not in this copy yet. Send your entries to the owner first, then ask for a new copy.") }
        db.close(); install(c, p, p.people.map { it.copy(hash = me.hash, salt = me.salt, lock = me.lock) }) }

    companion object {
        /** In an order where nothing points to a row that has not been added yet. */
        private val TABLES = listOf("Party", "Item", "InboxItem", "Deal", "DealEvent", "GoodsReturn", "LedgerEntry", "StockCount", "BuyerOrder", "Quote", "QualityRating", "Bill", "AccountClaim", "ReplyDraft", "ReminderLog", "Invoice", "InvoiceLine", "ReadField", "AuditEntry")
        private val KINDS = listOf("photos", "voices")
        /** Khata lines only an owner's action makes. */ private val OWNERS = setOf("cancel", "cancelseller", "paid", "extra", "dalaligst")
        private val KHATA = Regex("gaddi\\.db|khata_[0-9a-f-]{36}\\.db")
        private fun JSONArray.list() = (0 until length()).map { getJSONObject(it) }

        /** Opens a file into a private folder. Names inside it are cut down to a plain file name, so nothing can land elsewhere. */
        suspend fun open(c: Context, from: InputStream, secret: String): Parcel = withContext(Dispatchers.IO) {
            val dir = File(c.cacheDir, "parcel-${newId()}").apply { mkdirs() }
            try { val locked = Locked.reader(from.buffered(), secret)
                locked.use { r -> val z = ZipInputStream(r); while (true) { val e = z.nextEntry ?: break; val parts = e.name.split('/'); val name = parts.last(); require(name.isNotEmpty() && name != ".." && name != ".") { "This file is damaged or incomplete. Ask for it again." }
                        val to = if (parts.size == 2 && parts[0] in KINDS) File(dir, parts[0]).apply { mkdirs() }.let { File(it, name) } else File(dir, name); to.outputStream().use { z.copyTo(it) } }
                    val b = ByteArray(8192); while (r.read(b) >= 0) Unit }
                Parcel(dir, JSONObject(File(dir, "info.json").readText())).also { it.load }
            } catch (e: Exception) { dir.deleteRecursively(); throw if (e is Locked.WrongPassword || e is IllegalArgumentException) e else IllegalArgumentException("This file is damaged or incomplete. Ask for it again.") }
        }
        private fun <T> look(p: Parcel, use: ((String, String?) -> Long) -> T): T { System.loadLibrary("sqlcipher")
            val d = SQLiteDatabase.openDatabase(File(p.dir, "khata").path, "x'${p.info.getString("key")}'".toByteArray(), null, SQLiteDatabase.OPEN_READWRITE, { _, _ -> }, null)
            return try { use { q, a -> d.rawQuery(q, if (a == null) null else arrayOf(a)).use { it.moveToFirst(); it.getLong(0) } } } catch (e: android.database.sqlite.SQLiteException) { throw IllegalArgumentException("The khata in this file could not be opened.") } finally { d.close() } }
        /** Deals and people inside, so the owner can tell one backup from another before using it. */
        suspend fun count(p: Parcel): Pair<Long, Long> = withContext(Dispatchers.IO) { look(p) { q -> q("SELECT COUNT(*) FROM Deal WHERE cancelledAt IS NULL", null) to q("SELECT COUNT(*) FROM Party", null) } }

        /**
         * Puts the khata in place. Nothing may have it open. The one that was here, if any, is kept beside it as ".before" until the
         * next time, so a wrong choice is not the end of it.
         */
        suspend fun install(c: Context, p: Parcel, people: List<Account> = p.people) = withContext(Dispatchers.IO) { try {
            require(p.load != Load.ENTRIES && KHATA.matches(p.db) && people.isNotEmpty() && people.all { it.db == p.db }) { "This is not a khata file." }; val book = Accounts.on(c); val ids = people.map { it.id }.toSet()
            require(p.info.getInt("version") <= GaddiDb.VERSION) { "This file was made by a newer GallaPay. Update GallaPay on this phone first." }
            require(book.all.none { it.db == p.db && it.id !in ids && !it.staff }) { "Another khata on this phone is in the way." }
            look(p) { q -> require(q("SELECT COUNT(*) FROM Business", null) > 0) { "The khata in this file could not be opened." } }
            val at = c.getDatabasePath(p.db).apply { parentFile!!.mkdirs() }; val new = File(at.path + ".new"); File(p.dir, "khata").copyTo(new, true)
            // Looking at the file already folded its log back in, so only the main file is left to carry.
            val log = File(p.dir, "khata-wal"); check(!log.exists() || log.length() == 0L) { "The khata in this file could not be opened." }
            if (at.exists()) { val old = File(at.path + ".before"); old.delete(); at.copyTo(old, true); File(at.path + "-wal").let { if (it.exists()) it.copyTo(File(old.path + "-wal"), true) } }
            Vault.password(c, p.db).let { was -> c.getSharedPreferences("gaddi_key", Context.MODE_PRIVATE).edit(commit = true) { putString("before_${p.db}", Vault.seal(was)) } }
            for (x in listOf("-wal", "-shm", "-journal")) File(at.path + x).delete()
            check(new.renameTo(at)) { "The khata could not be saved on this phone." }; Vault.keep(c, p.db, p.info.getString("key").toByteArray())
            for (k in KINDS) File(p.dir, k).listFiles()?.forEach { it.copyTo(File(Mode.folder(c, k, p.db), it.name), true) }
            c.getSharedPreferences("gaddi", Context.MODE_PRIVATE).edit(commit = true) { if (p.load == Load.MUNIM) putString("base_${p.db}", p.info.getJSONObject("base").toString()) }
            book.adopt(people)
        } finally { p.drop() } }
    }
}
