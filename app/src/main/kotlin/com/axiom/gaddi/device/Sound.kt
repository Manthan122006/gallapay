package com.axiom.gaddi.device

import android.content.Context
import android.media.*
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.data.newId
import com.axiom.gaddi.rules.Tongue
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** The phone's own text-to-speech. It only reads out words that are already on the screen. */
class Speaker(private val c: Context) {
    var problem by mutableStateOf<String?>(null)
    private var ready: Boolean? = null; private val waiting = mutableListOf<(Boolean) -> Unit>()
    private val tts: TextToSpeech = TextToSpeech(c) { s -> ready = s == TextToSpeech.SUCCESS; waiting.forEach { it(ready!!) }; waiting.clear() }
    private fun whenReady(f: (Boolean) -> Unit) { ready?.let(f) ?: waiting.add(f) }
    private fun use(t: Tongue): Boolean = (tts.setLanguage(Locale.forLanguageTag(t.tag)) >= TextToSpeech.LANG_AVAILABLE).also { if (!it) problem = "This phone has no ${t.label} voice. Add one in the phone's text-to-speech settings." }
    fun say(text: String, t: Tongue, quiet: Boolean = false) = whenReady { ok -> if (!ok) { if (!quiet) problem = "This phone has no text-to-speech voice." } else if (use(t)) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, newId()) else if (quiet) problem = null }
    /** Makes a sound file the owner can send. Null when the phone has no voice for that language. */
    suspend fun file(text: String, t: Tongue): File? = suspendCancellableCoroutine { k -> whenReady { ok ->
        if (!ok) { problem = "This phone has no text-to-speech voice. Send it as text."; k.resume(null); return@whenReady }
        if (!use(t)) { k.resume(null); return@whenReady }
        val f = File(File(c.cacheDir, "slips").apply { mkdirs() }, "Gaddi voice message.wav"); val id = newId()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(u: String?) = Unit
            override fun onDone(u: String?) { if (u == id && k.isActive) k.resume(f) }
            @Deprecated("Deprecated in Java") override fun onError(u: String?) { if (u == id && k.isActive) { problem = "The voice message could not be made. Send it as text."; k.resume(null) } }
        })
        if (tts.synthesizeToFile(text, null, f, id) != TextToSpeech.SUCCESS && k.isActive) { problem = "The voice message could not be made. Send it as text."; k.resume(null) }
    } }
    fun close() { tts.stop(); tts.shutdown() }
}

/** A shared WhatsApp voice note: kept privately, playable, and turned into plain sound for the phone's speech service. */
object VoiceNote {
    const val RATE = 16_000
    val canRead get() = android.os.Build.VERSION.SDK_INT >= 33
    suspend fun import(c: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val out = File(File(c.filesDir, if (Mode.isPractice(c)) "practice_voices" else "voices").apply { mkdirs() }, newId())
        try { (c.contentResolver.openInputStream(uri) ?: error("The voice note could not be opened")).use { i -> out.outputStream().use { o -> val b = ByteArray(64 * 1024); var n = 0L; while (true) { val k = i.read(b); if (k < 0) break; n += k; require(n <= 25_000_000) { "That voice note is larger than 25 MB" }; o.write(b, 0, k) } } }
            require(track(out.path) != null) { "That file is not a voice note Gaddi can open" } } catch (e: Exception) { out.delete(); throw e }
        out
    }
    private fun track(path: String): Pair<Int, MediaFormat>? { val x = MediaExtractor(); return try { x.setDataSource(path); (0 until x.trackCount).map { it to x.getTrackFormat(it) }.firstOrNull { it.second.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } } catch (_: java.io.IOException) { null } finally { x.release() } }

    /** Decodes any format the phone can play into 16 kHz single-channel sound. */
    suspend fun pcm(c: Context, f: File): File = withContext(Dispatchers.IO) {
        val (n, format) = track(f.path) ?: error("That voice note could not be opened"); val x = MediaExtractor().apply { setDataSource(f.path); selectTrack(n) }
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!); val out = File(c.cacheDir, "note.pcm"); var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var at = 0.0
        try { codec.configure(format, null, null, 0); codec.start(); val info = MediaCodec.BufferInfo(); var fed = false
            out.outputStream().buffered().use { o -> while (true) {
                if (!fed) { val i = codec.dequeueInputBuffer(10_000); if (i >= 0) { val k = x.readSampleData(codec.getInputBuffer(i)!!, 0); if (k < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, k, x.sampleTime, 0); x.advance() } } }
                val j = codec.dequeueOutputBuffer(info, 10_000)
                if (j == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                else if (j >= 0) { at = resample(codec.getOutputBuffer(j)!!.apply { position(info.offset); limit(info.offset + info.size) }.slice().order(ByteOrder.LITTLE_ENDIAN), rate, ch, at, o); codec.releaseOutputBuffer(j, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
            } }
        } finally { runCatching { codec.stop() }; codec.release(); x.release() }
        out
    }
    private fun resample(b: ByteBuffer, rate: Int, ch: Int, start: Double, o: java.io.OutputStream): Double {
        val s = b.asShortBuffer(); val frames = s.remaining() / ch; val step = rate / RATE.toDouble(); var p = start
        while (p < frames) { val i = p.toInt(); var v = 0; for (k in 0 until ch) v += s.get(i * ch + k); v /= ch; o.write(v and 255); o.write(v shr 8 and 255); p += step }
        return p - frames
    }
}
class NotePlayer { private var p: MediaPlayer? = null; var playing by mutableStateOf(false); private set
    fun toggle(path: String) { if (playing) { stop(); return }; p = MediaPlayer().apply { setDataSource(path); setOnCompletionListener { this@NotePlayer.stop() }; prepare(); start() }; playing = true }
    fun stop() { p?.release(); p = null; playing = false } }
