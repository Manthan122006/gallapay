package com.axiom.gaddi

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.device.Engine
import com.axiom.gaddi.device.Voice
import com.axiom.gaddi.rules.Tongue
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSpeechRecognizer

/** What GallaPay does when a speech service answers, refuses, or says nothing. The services are stand-ins; the decisions are real. */
@RunWith(RobolectricTestRunner::class)
class VoiceTest {
    private val c = ApplicationProvider.getApplicationContext<Context>(); private val made = mutableListOf<String>(); private var text: String? = null
    private fun voice(vararg keys: String) = Voice(c, keys.map { k -> Engine(k, k == "offline") { made += k; SpeechRecognizer.createSpeechRecognizer(it) } })
    private val now get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun idle(s: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s))
    private fun words(s: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(s)) }
    private fun start(v: Voice, t: Tongue = Tongue.HI) { v.start(t) { text = it }; idle() }
    @Before fun clean() { Voice.forget(); shadowOf(c as android.app.Application).grantPermissions(Manifest.permission.RECORD_AUDIO) }

    @Test fun asksForTheChosenLanguageAndAllowsInternet() { for (t in listOf(Tongue.HI to "hi-IN", Tongue.GU to "gu-IN", Tongue.EN to "en-IN")) { start(voice("online"), t.first); val i = now.lastRecognizerIntent; assertEquals(t.second, i.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)); assertFalse("must not insist on offline", i.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)) } }
    @Test fun hindiMissingInOneServiceMovesToTheNext() { val v = voice("offline", "online"); start(v, Tongue.GU); now.triggerOnError(13); idle(); assertEquals(listOf("offline", "online"), made); assertTrue(v.listening); assertNull(v.problem); now.triggerOnResults(words("ત્રણ બોરી")); idle(); assertEquals("ત્રણ બોરી", text); assertFalse(v.listening) }
    @Test fun theServiceThatWorkedIsAskedFirstNextTime() { val v = voice("a", "b"); start(v); now.triggerOnError(12); idle(); now.triggerOnResults(words("x")); idle(); made.clear(); start(v); assertEquals(listOf("b"), made) }
    @Test fun noInternetAnywhereOffersAnotherWay() { val v = voice("a", "b"); start(v); now.triggerOnError(SpeechRecognizer.ERROR_NETWORK); idle(); now.triggerOnError(SpeechRecognizer.ERROR_NETWORK); idle(); assertFalse(v.listening); assertTrue(v.stuck); assertTrue(v.problem!!.contains("internet")); assertNull(text) }
    @Test fun silenceInventsNothing() { val v = voice("a"); start(v); now.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH); idle(); assertNull(text); assertFalse(v.listening); assertTrue(v.problem!!.contains("did not catch")) }
    @Test fun wordsAlreadyHeardAreKept() { val v = voice("a"); start(v); now.triggerOnPartialResults(words("teen bori")); idle(); now.triggerOnError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT); idle(); assertEquals("teen bori", text) }
    @Test fun aDeadServiceDoesNotFreezeTheScreen() { val v = voice("dead", "alive"); start(v); idle(7); assertEquals(listOf("dead", "alive"), made); assertTrue(v.listening); idle(7); assertFalse(v.listening); assertTrue(v.stuck) }
    @Test fun microphoneNotAllowed() { shadowOf(c as android.app.Application).denyPermissions(Manifest.permission.RECORD_AUDIO); val v = voice("a"); start(v); now.triggerOnError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS); idle(); assertTrue(v.problem!!.contains("Allow the microphone")); assertFalse(v.listening) }
    @Test fun noServiceAtAll() { val v = voice(); start(v); assertTrue(v.stuck); assertFalse(v.listening); assertNull(text) }
}
