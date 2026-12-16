package com.axiom.gaddi.device

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.axiom.gaddi.rules.Tongue
import java.io.File

/** One speech service on this phone. */
class Engine(val key: String, val offlineOnly: Boolean = false, val make: (Context) -> SpeechRecognizer)

/**
 * Speech to text through the services already on the phone. Version 0.2.0 asked only for offline recognition, so a phone
 * without a downloaded Hindi or Gujarati pack refused at once. Now the online-capable service is asked first, and if one
 * refuses the language or cannot connect, the next takes over by itself. Nothing is ever made up: no words, no text.
 */
class Voice(private val c: Context, private val engines: List<Engine> = find(c)) {
    var listening by mutableStateOf(false); private set
    var partial by mutableStateOf(""); private set
    var level by mutableStateOf(0f); private set
    /** The last moments of real loudness, newest last, for the moving line on screen. */
    val levels = mutableStateListOf<Float>()
    var problem by mutableStateOf<String?>(null)
    /** True when every service failed for a reason other than not hearing anything, so the other ways in should be offered. */
    var stuck by mutableStateOf(false); private set
    var notice by mutableStateOf<String?>(null); private set
    val available get() = engines.isNotEmpty()
    private var sr: SpeechRecognizer? = null; private val main = Handler(Looper.getMainLooper())
    /** Grows with every attempt, so a late answer from an engine already given up on is ignored. */
    private var turn = 0

    fun start(lang: Tongue, from: File? = null, onText: (String) -> Unit) {
        stopAll(); problem = null; partial = ""; stuck = false; notice = null; levels.clear()
        if (!available) { stuck = true; problem = "This phone has no speech service. Type it, or use the microphone on your keyboard."; return }
        listening = true
        attempt(engines.sortedByDescending { it.key == good[lang] }, 0, lang, from, false, onText)
    }

    private fun attempt(list: List<Engine>, i: Int, lang: Tongue, from: File?, again: Boolean, onText: (String) -> Unit) {
        val e = list[i]; val mine = ++turn; var spoke = false
        fun end(say: String?, offer: Boolean = false) { turn++; release(); listening = false; level = 0f; problem = say; stuck = offer; notice = null }
        fun next(why: Int) {
            if (good[lang] == e.key) good.remove(lang)
            if (i + 1 < list.size) { if (spoke) notice = "Changing to another voice service. Please say it again."; partial = ""; attempt(list, i + 1, lang, from, false, onText); return }
            end(when (why) {
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, 11 -> "${lang.label} voice needs internet on this phone, and it could not connect. Try again with internet, or type it."
                12, 13 -> "None of this phone's voice services could take ${lang.label} just now. Try the phone's voice window, or type it."
                else -> "The phone's voice service is not answering. Try the phone's voice window, or type it."
            }, true)
        }
        fun heard(t: String) { good[lang] = e.key; end(null); onText(t) }
        // A service that never answers must not leave the screen waiting.
        main.postDelayed({ if (turn == mine && !spoke && level == 0f && !ready) next(0) }, PATIENCE)
        ready = false; release()
        val r = try { e.make(c) } catch (_: Exception) { return next(0) }; sr = r
        r.setRecognitionListener(object : RecognitionListener {
            private fun on(f: () -> Unit) { if (turn == mine) f() }
            override fun onReadyForSpeech(p: Bundle?) = on { ready = true }
            override fun onBeginningOfSpeech() = on { spoke = true }
            override fun onRmsChanged(db: Float) = on { level = ((db + 2f) / 12f).coerceIn(0f, 1f); levels.add(level); if (levels.size > 48) levels.removeAt(0) }
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() = on { level = 0f }
            override fun onEvent(t: Int, p: Bundle?) = Unit
            override fun onPartialResults(b: Bundle?) = on { first(b)?.let { spoke = true; partial = it } }
            override fun onResults(b: Bundle?) = on { (first(b) ?: partial.ifBlank { null })?.let(::heard) ?: end(QUIET) }
            override fun onError(code: Int) = on {
                when (code) {
                    // Words already recognised before the service gave up are still the owner's words.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (partial.isNotBlank()) heard(partial) else end(QUIET)
                    SpeechRecognizer.ERROR_AUDIO -> end("The microphone is being used by another app. Close it and try again.")
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) end("Allow the microphone to speak, or type it.", true) else next(code)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> if (again) next(code) else { release(); main.postDelayed({ if (turn == mine) attempt(list, i, lang, from, true, onText) }, 400) }
                    else -> { if (e.offlineOnly && (code == 12 || code == 13)) fetch(r, lang); next(code) }
                }
            }
            private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
        })
        try { r.startListening(ask(lang, e.offlineOnly).apply {
            if (from != null && Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ParcelFileDescriptor.open(from, ParcelFileDescriptor.MODE_READ_ONLY)).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceNote.RATE).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1) }) } catch (_: Exception) { next(0) }
    }
    private var ready = false

    /** Asks the phone to get the language for offline use, so the owner never has to look for it in settings. */
    private fun fetch(r: SpeechRecognizer, lang: Tongue) { if (Build.VERSION.SDK_INT >= 33 && asked.add(lang)) runCatching { r.triggerModelDownload(ask(lang, true)) } }
    private fun release() { sr?.let { r -> runCatching { r.setRecognitionListener(Silent); r.cancel(); r.destroy() } }; sr = null }
    private fun stopAll() { turn++; main.removeCallbacksAndMessages(null); release(); listening = false; level = 0f }
    /** Finish now and use what was said. */
    fun stop() { if (ready) sr?.stopListening() else stopAll() }
    fun close() = stopAll()

    companion object {
        private const val PATIENCE = 6_000L; private const val QUIET = "I did not catch that. Try again, or type it."
        /** The service that last understood each language, tried first next time. */
        private val good = mutableMapOf<Tongue, String>(); private val asked = mutableSetOf<Tongue>()
        fun forget() { good.clear(); asked.clear() }

        fun ask(lang: Tongue, offline: Boolean = false): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.tag)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.tag).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1).apply { if (offline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) }
        /** The phone's own full-screen voice window. It has its own microphone access and language handling. */
        fun hasWindow(c: Context) = ask(Tongue.HI).resolveActivity(c.packageManager) != null

        /** Google's online service knows Hindi and Gujarati best, then whatever the phone uses, then offline-only recognition. */
        fun find(c: Context): List<Engine> {
            val default = runCatching { Settings.Secure.getString(c.contentResolver, "voice_recognition_service") }.getOrNull()?.let(ComponentName::unflattenFromString)
            val found = c.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).mapNotNull { it.serviceInfo }.filter { it.exported }.map { ComponentName(it.packageName, it.name) }
            val named = (found + listOfNotNull(default)).distinct().sortedBy { when { it.packageName == "com.google.android.googlequicksearchbox" -> 0; it == default -> 1; it.packageName.startsWith("com.google.") -> 2; else -> 3 } }
            return named.map { n -> Engine(n.flattenToShortString()) { SpeechRecognizer.createSpeechRecognizer(it, n) } } +
                (if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(c)) listOf(Engine("on-device", true) { SpeechRecognizer.createOnDeviceSpeechRecognizer(it) }) else emptyList())
        }
    }
    private object Silent : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) = Unit; override fun onBeginningOfSpeech() = Unit; override fun onRmsChanged(v: Float) = Unit; override fun onBufferReceived(b: ByteArray?) = Unit; override fun onEndOfSpeech() = Unit
        override fun onError(e: Int) = Unit; override fun onResults(b: Bundle?) = Unit; override fun onPartialResults(b: Bundle?) = Unit; override fun onEvent(t: Int, p: Bundle?) = Unit
    }
}
