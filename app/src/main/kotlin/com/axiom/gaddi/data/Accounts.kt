package com.axiom.gaddi.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Someone who can sign in on this phone. Each owner has their own database file; a munim opens their owner's. */
data class Account(
    val id: String, val phone: String, val name: String, val business: String, val trade: String, val staff: Boolean, val db: String,
    val salt: String, val hash: String, /** Fingerprint may stand in for the PIN. */ val quick: Boolean = false, val lock: Boolean = true,
    val fails: Int = 0, val waitUntil: Long = 0, /** After a forgotten PIN is reset on a shared phone, payments wait until this time. */ val holdUntil: Long = 0,
    /** True only after a real SMS check. */ val verified: Boolean = false, val createdAt: Long = 0,
    /** Shared with a munim's own phone, so each can lock files that only the other opens. */ val link: String = "", /** Goes into numbers made on that phone. */ val tag: String = "", /** True on the munim's own phone. */ val away: Boolean = false,
) { val shown get() = "+91 ${phone.take(5)} ${phone.drop(5)}"
    fun json(): JSONObject = JSONObject().put("id", id).put("phone", phone).put("name", name).put("business", business).put("trade", trade).put("staff", staff).put("db", db).put("salt", salt).put("hash", hash).put("quick", quick).put("lock", lock).put("fails", fails).put("wait", waitUntil).put("hold", holdUntil).put("verified", verified).put("at", createdAt).put("link", link).put("tag", tag).put("away", away)
    companion object { fun of(o: JSONObject) = Account(o.getString("id"), o.getString("phone"), o.getString("name"), o.getString("business"), o.getString("trade"), o.getBoolean("staff"), o.getString("db"), o.getString("salt"), o.getString("hash"), o.getBoolean("quick"), o.getBoolean("lock"), o.getInt("fails"), o.getLong("wait"), o.getLong("hold"), o.getBoolean("verified"), o.getLong("at"), o.optString("link"), o.optString("tag"), o.optBoolean("away")) }
}

sealed interface SignIn { data object Ok : SignIn; data class Wrong(val left: Int) : SignIn; data class Wait(val seconds: Long) : SignIn }

/** Scrambles the account list with a key that never leaves the phone's Keystore. */
interface Sealer { fun seal(b: ByteArray): String; fun open(s: String): ByteArray }

/**
 * Sign-in kept on this phone, with no server. A PIN is stored only as a salted, stretched hash inside a sealed list, and
 * wrong tries are slowed down. It proves someone knows this account's PIN, not that the mobile number is theirs; that
 * needs [Otp].
 */
class Accounts(private val prefs: SharedPreferences, private val box: Sealer, private val clock: () -> Long = System::currentTimeMillis) {
    var all by mutableStateOf(load()); private set
    val active get() = prefs.getString("active", null)?.let { id -> all.firstOrNull { it.id == id } }

    private fun load(): List<Account> = prefs.getString("list", null)?.let { s -> JSONArray(String(box.open(s))).let { a -> (0 until a.length()).map { Account.of(a.getJSONObject(it)) } } }.orEmpty()
    private fun store(l: List<Account>) {
        val a = JSONArray(); l.forEach { a.put(it.json()) }
        prefs.edit(commit = true) { putString("list", box.seal(a.toString().toByteArray())) }; all = l
    }
    fun update(a: Account) = store(all.map { if (it.id == a.id) a else it })

    private suspend fun hash(pin: String, salt: String) = withContext(Dispatchers.Default) { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt.hexBytes(), ROUNDS, 256)).encoded.hex() }
    private fun fresh() = ByteArray(16).also(SecureRandom()::nextBytes).hex()

    suspend fun create(phone: String, name: String, business: String, trade: String, pin: String, db: String? = null, staffOf: Account? = null, verified: Boolean = false): Account {
        val n = requireNotNull(number(phone)) { "Enter a 10-digit mobile number" }
        require(name.isNotBlank()) { "Enter the name" }; weak(pin)?.let { throw IllegalArgumentException(it) }
        require(all.none { it.phone == n }) { "This number already has an account on this phone" }
        val id = newId(); val salt = fresh(); val hash = hash(pin, salt)
        return Account(id, n, name.trim(), staffOf?.business ?: business.trim(), staffOf?.trade ?: trade, staffOf != null, staffOf?.db ?: db ?: "khata_$id.db", salt, hash, verified = verified, createdAt = clock()).also { store(all + it) }
    }
    /** Used both to sign in and to approve, so guessing is slowed in both places. */
    suspend fun check(id: String, pin: String): SignIn {
        val a = all.first { it.id == id }; val now = clock()
        // A clock set back must not extend or skip the wait for ever.
        if (a.waitUntil > now && a.waitUntil - now <= LONGEST) return SignIn.Wait((a.waitUntil - now + 999) / 1000)
        if (MessageDigest.isEqual(hash(pin, a.salt).toByteArray(), a.hash.toByteArray())) { if (a.fails > 0 || a.waitUntil > 0) update(a.copy(fails = 0, waitUntil = 0)); return SignIn.Ok }
        val fails = a.fails + 1; val wait = if (fails < TRIES) 0 else (30_000L shl (fails - TRIES).coerceAtMost(6)).coerceAtMost(LONGEST)
        update(a.copy(fails = fails, waitUntil = if (wait == 0L) 0 else now + wait)); return if (wait > 0) SignIn.Wait(wait / 1000) else SignIn.Wrong(TRIES - fails)
    }
    fun signIn(id: String) = prefs.edit(commit = true) { putString("active", id) }
    fun signOut() = prefs.edit(commit = true) { remove("active") }
    suspend fun setPin(id: String, pin: String, forgotten: Boolean = false) {
        weak(pin)?.let { throw IllegalArgumentException(it) }; val a = all.first { it.id == id }; val salt = fresh(); val hash = hash(pin, salt)
        // Whoever can unlock a shared phone could reset this PIN, so payments wait a day where a munim also uses it.
        update(a.copy(salt = salt, hash = hash, fails = 0, waitUntil = 0, holdUntil = if (forgotten && team(a).isNotEmpty()) clock() + 86_400_000 else a.holdUntil))
    }
    fun team(a: Account) = all.filter { it.staff && it.db == a.db }
    /** People coming back from a backup, or a munim arriving on their own phone. Someone already here is replaced by their older self. */
    fun adopt(people: List<Account>) { require(people.none { p -> all.any { it.phone == p.phone && it.id != p.id } }) { "Another account on this phone uses the same mobile number." }; val ids = people.map { it.id }.toSet(); store(all.filter { it.id !in ids } + people) }
    /** Gives a munim the secret their own phone will use. A new one each time, with a new tag, so numbers never repeat. */
    fun linkUp(staff: Account): Account { require(staff.staff); val n = maxOf(prefs.getInt("tags", 0), all.maxOfOrNull { it.tag.drop(1).toIntOrNull() ?: 0 } ?: 0) + 1; prefs.edit(commit = true) { putInt("tags", n) }; return staff.copy(link = fresh() + fresh(), tag = "M$n").also(::update) }
    fun remove(staff: Account) { require(staff.staff); store(all.filter { it.id != staff.id }) }

    companion object {
        const val PIN = 6; private const val TRIES = 5; private const val LONGEST = 30 * 60_000L; private const val ROUNDS = 120_000
        /** The khata made before accounts existed. The first owner to sign up takes it over. */
        const val OLD = "gaddi.db"
        fun number(s: String) = s.filter(Char::isDigit).let { if (it.length == 12 && it.startsWith("91")) it.drop(2) else if (it.length == 11 && it.startsWith("0")) it.drop(1) else it }.takeIf { it.length == 10 && it[0] in '6'..'9' }
        fun weak(pin: String): String? = when { pin.length != PIN || !pin.all(Char::isDigit) -> "The PIN has $PIN digits"; pin.toSet().size == 1 || pin in "01234567890" || pin in "09876543210" -> "That PIN is too easy to guess"; else -> null }
        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        private fun String.hexBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        @Volatile private var one: Accounts? = null
        fun on(c: Context): Accounts = one ?: synchronized(this) { one ?: Accounts(c.applicationContext.getSharedPreferences("gaddi_accounts", Context.MODE_PRIVATE), Vault).also { one = it } }
    }
}

/**
 * Checks by SMS that a mobile number belongs to the person. The screens and the sign-up steps for it are complete, but no
 * provider is set up, so [ready] is false and GallaPay says plainly that numbers are not verified. To switch it on: make a Firebase
 * project with Phone sign-in (its SMS needs the paid Blaze plan), add google-services.json and the internet permission,
 * and return a Firebase version from [Otp.service].
 */
interface Otp {
    val ready: Boolean
    /** Sends a code; throws with a plain reason when it cannot. */
    suspend fun send(phone: String)
    suspend fun confirm(phone: String, code: String): Boolean
    companion object { var service: Otp = object : Otp { override val ready = false; override suspend fun send(phone: String) = error("SMS codes are not set up in this version"); override suspend fun confirm(phone: String, code: String) = false } }
}

/** Who is at the phone. The database writer asks this before anything only an owner may do. */
class Who(val name: String = "", val staff: Boolean = false, val holdUntil: Long = 0, /** Set only on a munim's own phone. It goes into every number made there. */ val tag: String = "", /** The demo file is open, so pretend payments are allowed. */ val demo: Boolean = false)
