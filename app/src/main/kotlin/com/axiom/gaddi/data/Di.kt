package com.axiom.gaddi.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Singleton
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Which khata is open. Demo records, and each owner's records, live in their own files, so they can never mix. */
object Mode {
    private fun prefs(c: Context) = c.getSharedPreferences("gaddi", Context.MODE_PRIVATE)
    fun isPractice(c: Context) = prefs(c).getBoolean("practice", false)
    fun setPractice(c: Context, on: Boolean) = prefs(c).edit(commit = true) { putBoolean("practice", on) }
    fun account(c: Context): Account? = if (isPractice(c)) null else Accounts.on(c).active
    /** False on the sign-in screen. No khata may be opened then, not even for the widget. */
    fun isOpen(c: Context) = isPractice(c) || account(c) != null
    /** Which of the two demo khatas is open. */
    fun demoBroker(c: Context) = prefs(c).getBoolean("demo_broker", false)
    fun setDemoBroker(c: Context, on: Boolean) = prefs(c).edit(commit = true) { putBoolean("demo_broker", on) }
    fun dbName(c: Context) = if (isPractice(c)) (if (demoBroker(c)) "practice_broker.db" else "practice.db") else checkNotNull(account(c)) { "Sign in first" }.db
    fun folder(c: Context, kind: String, db: String = dbName(c)): File = File(c.filesDir, db.let { if (it == "practice.db") "practice_$kind" else if (it == "practice_broker.db") "practice_broker_$kind" else if (it == Accounts.OLD) kind else "${kind}_${it.removeSuffix(".db")}" }).apply { mkdirs() }
    /** A khata from before accounts that nobody has claimed yet. */
    fun hasUnclaimed(c: Context) = c.getDatabasePath(Accounts.OLD).exists() && Accounts.on(c).all.none { it.db == Accounts.OLD }

    // Each person's own choices. The last display language is also kept for the sign-in screen.
    private fun who(c: Context) = if (isPractice(c)) "demo" else Accounts.on(c).active?.id ?: "none"
    fun choice(c: Context, key: String): String? = prefs(c).getString("${key}_${who(c)}", null)
    fun choose(c: Context, key: String, value: String?) = prefs(c).edit { putString("${key}_${who(c)}", value); if (key == "lang") putString("lang_none", value) }
}

/** Small secrets, encrypted by a key that never leaves the Android Keystore. */
object Vault : Sealer {
    private const val ALIAS = "gaddi_db"
    private fun key(): SecretKey { val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(ALIAS, null) as SecretKey? ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        } }
    override fun seal(b: ByteArray): String { val x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.ENCRYPT_MODE, key()); val data = x.doFinal(b); return Base64.encodeToString(x.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP) }
    override fun open(s: String): ByteArray { val (iv, data) = s.split(":").map { Base64.decode(it, Base64.NO_WRAP) }; return Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)); doFinal(data) } }

    /** For a khata that arrived from another phone with its password inside the locked file. */
    internal fun keep(c: Context, db: String, hex: ByteArray) = c.getSharedPreferences("gaddi_key", Context.MODE_PRIVATE).edit(commit = true) { putString("k_$db", seal(hex)) }

    /** Each khata has its own random password, so one account's file cannot be read with another's. */
    internal fun password(c: Context, db: String): ByteArray {
        val prefs = c.getSharedPreferences("gaddi_key", Context.MODE_PRIVATE); val name = if (db == Accounts.OLD || db.startsWith("practice")) "k" else "k_$db"
        (prefs.getString("k_$db", null) ?: prefs.getString(name, null))?.let { return open(it) }
        // Hex text, because SQLCipher treats a zero byte as the end of a password.
        return ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }.toByteArray().also { f -> prefs.edit(commit = true) { putString(name, seal(f)) } }
    }
}

/**
 * The password is already 32 random bytes, so it is used as the key itself. Version 0.1.0 stretched it like a typed
 * password, which cost over a second for every connection; a file it made is changed over here once, keeping its records.
 */
internal fun fastKey(file: File, hex: ByteArray): ByteArray {
    val raw = "x'${hex.decodeToString()}'".toByteArray()
    if (!file.exists()) return raw
    // The default handler deletes a file it cannot read. This one never does.
    fun open(key: ByteArray) = SQLiteDatabase.openDatabase(file.path, key, null, SQLiteDatabase.OPEN_READWRITE, { _, _ -> }, null)
        .also { db -> runCatching { db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst() } }.onFailure { db.close(); throw it } }
    if (runCatching { open(raw).close() }.isSuccess) return raw
    open(hex).use { it.changePassword(raw) }
    return raw
}

@Module @InstallIn(SingletonComponent::class)
object Di {
    @Provides @Singleton
    fun db(@ApplicationContext c: Context): GaddiDb {
        System.loadLibrary("sqlcipher")
        val name = Mode.dbName(c)
        return Room.databaseBuilder(c, GaddiDb::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(fastKey(c.getDatabasePath(name), Vault.password(c, name)))).addCallback(GaddiDb.appendOnly).build()
    }
    @Provides fun dao(db: GaddiDb) = db.dao()
    @Provides @Singleton fun who(@ApplicationContext c: Context): Who = Mode.account(c)?.let { Who(it.name, it.staff, it.holdUntil, if (it.away) it.tag else "") } ?: Who()
}
