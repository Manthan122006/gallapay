package com.axiom.gaddi.rules

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A file that only its password opens: a backup, or khata entries on their way between two phones. It is written in pieces, each
 * sealed with AES-GCM and numbered, so a changed, cut short or reordered file is refused instead of half read. The key is
 * new for every file (fresh salt), which is what makes the plain counter safe as a nonce.
 */
object Locked {
    private val MAGIC = "GADDI1\n".toByteArray()
    private const val PIECE = 1 shl 20
    private const val LAST = 1 shl 30
    private const val ROUNDS = 310_000
    class WrongPassword : IllegalArgumentException("That password or code does not open this file.")
    private fun damaged() = IllegalArgumentException("This file is damaged or incomplete. Ask for it again.")

    fun isOurs(start: ByteArray) = start.size >= MAGIC.size && MAGIC.indices.all { start[it] == MAGIC[it] }
    private fun key(secret: String, salt: ByteArray) = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(secret.toCharArray(), salt, ROUNDS, 256)).encoded, "AES")
    private fun cipher(mode: Int, key: SecretKeySpec, n: Int, last: Boolean) = Cipher.getInstance("AES/GCM/NoPadding").apply { val iv = ByteArray(12); for (i in 0..3) iv[i] = (n ushr (24 - 8 * i)).toByte(); if (last) iv[4] = 1; init(mode, key, GCMParameterSpec(128, iv)); updateAAD(MAGIC) }

    /** Write to the result and close it. Nothing is readable until it has been closed. */
    fun writer(out: OutputStream, secret: String): OutputStream {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes); val key = key(secret, salt); val to = DataOutputStream(out); to.write(MAGIC); to.write(salt)
        return object : OutputStream() {
            private val piece = ByteArrayOutputStream(PIECE); private var n = 0; private var done = false
            private fun seal(last: Boolean) { val x = cipher(Cipher.ENCRYPT_MODE, key, n++, last).doFinal(piece.toByteArray()); to.writeInt(if (last) x.size or LAST else x.size); to.write(x); piece.reset() }
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) { var at = off; var left = len; while (left > 0) { if (piece.size() == PIECE) seal(false); val k = minOf(left, PIECE - piece.size()); piece.write(b, at, k); at += k; left -= k } }
            override fun close() { if (done) return; done = true; seal(true); to.close() }
        }
    }

    /** Reading to the end proves the whole file arrived, so callers must do that before trusting what they read. */
    fun reader(input: InputStream, secret: String): InputStream {
        val from = DataInputStream(input); val salt = ByteArray(16)
        try { val m = ByteArray(MAGIC.size); from.readFully(m); if (!isOurs(m)) throw IllegalArgumentException("This is not a Gaddi file."); from.readFully(salt) } catch (_: EOFException) { throw IllegalArgumentException("This is not a Gaddi file.") }
        val key = key(secret, salt)
        return object : InputStream() {
            private var piece = ByteArray(0); private var at = 0; private var n = 0; private var ended = false
            private fun next(): Boolean {
                if (ended) return false
                try { val head = from.readInt(); val last = head and LAST != 0; val size = head and LAST.inv(); if (size !in 16..PIECE + 16) throw damaged()
                    val x = ByteArray(size); from.readFully(x); piece = cipher(Cipher.DECRYPT_MODE, key, n, last).doFinal(x); at = 0; n++; ended = last
                    if (last && from.read() >= 0) throw damaged()
                } catch (_: EOFException) { throw damaged() } catch (_: AEADBadTagException) { throw if (n == 0) WrongPassword() else damaged() }
                return piece.isNotEmpty() || next()
            }
            override fun read(): Int = if (at < piece.size || next()) piece[at++].toInt() and 255 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; if (at >= piece.size && !next()) return -1; val k = minOf(len, piece.size - at); piece.copyInto(b, off, at, at + k); at += k; return k }
            @Throws(IOException::class) override fun close() = from.close()
        }
    }

    private const val LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    /** A code to read out over the phone. Twelve characters, none that look alike, about 60 bits. */
    fun code(): String { val r = SecureRandom(); return (1..12).map { LETTERS[r.nextInt(LETTERS.length)] }.chunked(4).joinToString("-") { it.joinToString("") } }
    /** Typed codes may lose their dashes or capitals. */
    fun tidyCode(s: String): String? = s.uppercase().filter { it.isLetterOrDigit() }.takeIf { it.length == 12 && it.all { c -> c in LETTERS } }?.chunked(4)?.joinToString("-")
    /** Backup files can be copied and guessed at for ever, so a short password is refused. */
    fun weak(p: String): String? = when { p.trim().length < 8 -> "Use at least 8 letters or numbers"; p.toSet().size < 4 || p.trim().lowercase() in setOf("password", "12345678", "123456789", "1234567890", "87654321", "qwertyui") -> "That password is too easy to guess"; else -> null }
}
