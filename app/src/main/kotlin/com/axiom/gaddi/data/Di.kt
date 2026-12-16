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

/** Practice records live in a different file from the real business, so they can never mix. */
object Mode {
    private fun prefs(c: Context) = c.getSharedPreferences("gaddi", Context.MODE_PRIVATE)
    fun isPractice(c: Context) = prefs(c).getBoolean("practice", false)
    fun setPractice(c: Context, on: Boolean) = prefs(c).edit(commit = true) { putBoolean("practice", on) }
    fun lockOn(c: Context) = prefs(c).getBoolean("lock", true)
    fun setLock(c: Context, on: Boolean) = prefs(c).edit { putBoolean("lock", on) }
}

/** A random database password, itself encrypted by a key that never leaves the Android Keystore. */
private object DbKey {
    private const val ALIAS = "gaddi_db"
    fun get(c: Context): ByteArray {
        val prefs = c.getSharedPreferences("gaddi_key", Context.MODE_PRIVATE)
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = ks.getKey(ALIAS, null) as SecretKey? ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        prefs.getString("k", null)?.let { saved ->
            val (iv, data) = saved.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            return cipher.doFinal(data)
        }
        // Hex text, because SQLCipher treats a zero byte as the end of a password.
        val fresh = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }.toByteArray()
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val data = cipher.doFinal(fresh)
        prefs.edit(commit = true) { putString("k", Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)) }
        return fresh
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
        val name = if (Mode.isPractice(c)) "practice.db" else "gaddi.db"
        return Room.databaseBuilder(c, GaddiDb::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(fastKey(c.getDatabasePath(name), DbKey.get(c)))).addCallback(GaddiDb.appendOnly).build()
    }
    @Provides fun dao(db: GaddiDb) = db.dao()
}
