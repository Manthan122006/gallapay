package com.axiom.gaddi.device

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.axiom.gaddi.MainActivity
import com.axiom.gaddi.data.Accounts
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.data.SignIn
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * The one check before anything only an owner may do. It proves who is approving, never that a bank account is genuine.
 * Callers wait for the answer, so the screen stays in one "working" state from the slide until the record is saved.
 */
object Gate {
    class Ask(val title: String, val sub: String) { val answer = CompletableDeferred<Boolean>() }
    /** Kept outside the screen, so turning the phone does not lose a question that is being answered. */
    var ask by mutableStateOf<Ask?>(null); private set
    /** Anyone holding the demo knows this. Demo records are made up, so it protects nothing and says so. */
    const val DEMO_PIN = "246810"

    fun hasFinger(c: Context) = BiometricManager.from(c).canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    fun hasPhoneLock(c: Context) = BiometricManager.from(c).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    /** On a phone a munim also signs in on, a stored fingerprint could be theirs, so only the PIN counts. */
    fun fingerOk(c: Context) = hasFinger(c) && (Mode.isPractice(c) || Mode.account(c)?.let { it.quick && Accounts.on(c).team(it).isEmpty() } == true)

    /** Returns only after the owner has confirmed; otherwise throws with words for the screen. */
    suspend fun owner(a: MainActivity, title: String, sub: String) {
        check(Mode.account(a)?.staff != true) { "Only the owner can do this." }
        if (fingerOk(a)) when (finger(a, title, sub)) { true -> return; false -> error(NO); null -> Unit }
        val q = Ask(title, sub); ask?.answer?.complete(false); ask = q
        try { check(q.answer.await()) { NO } } finally { if (ask === q) ask = null }
    }
    suspend fun check(c: Context, pin: String): SignIn = Mode.account(c)?.let { Accounts.on(c).check(it.id, pin) } ?: if (pin == DEMO_PIN) SignIn.Ok else SignIn.Wrong(99)

    /** True when matched, false when refused, null when the person would rather use the PIN. */
    suspend fun finger(a: MainActivity, title: String, sub: String): Boolean? = prompt(a) { setNegativeButtonText("Use Gaddi PIN").setTitle(title).setSubtitle(sub).setAllowedAuthenticators(BIOMETRIC_WEAK) }
    /** The phone's own lock, used only to recover a forgotten Gaddi PIN. */
    suspend fun phoneLock(a: MainActivity, title: String, sub: String): Boolean = prompt(a) { setTitle(title).setSubtitle(sub).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) } == true

    private suspend fun prompt(a: MainActivity, build: BiometricPrompt.PromptInfo.Builder.() -> BiometricPrompt.PromptInfo.Builder): Boolean? = suspendCancellableCoroutine { k ->
        fun end(v: Boolean?) { if (k.isActive) k.resume(v) }
        // If the screen is rebuilt while the system asks, its answer can no longer arrive. Fall back instead of waiting for ever.
        val gone = object : DefaultLifecycleObserver { override fun onDestroy(owner: LifecycleOwner) = end(null) }; a.lifecycle.addObserver(gone)
        val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { a.lifecycle.removeObserver(gone); end(true) }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { a.lifecycle.removeObserver(gone); end(if (code == BiometricPrompt.ERROR_USER_CANCELED || code == BiometricPrompt.ERROR_CANCELED) false else null) }
        })
        // Asking while the screen is being put away is silently ignored by Android, which looked like a freeze.
        if (a.supportFragmentManager.isStateSaved) end(null) else p.authenticate(build(BiometricPrompt.PromptInfo.Builder()).build())
        k.invokeOnCancellation { a.runOnUiThread { p.cancelAuthentication(); a.lifecycle.removeObserver(gone) } }
    }
    private const val NO = "Not confirmed, so nothing was changed."
}
