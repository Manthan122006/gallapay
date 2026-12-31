package com.axiom.gaddi

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import com.axiom.gaddi.data.Accounts
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.device.Daily
import com.axiom.gaddi.device.HisaabWidget
import com.axiom.gaddi.ui.GaddiTheme
import com.axiom.gaddi.ui.Ink
import com.axiom.gaddi.ui.Lang
import com.axiom.gaddi.ui.Root
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import kotlin.system.exitProcess

data class Shared(val text: String?, val files: List<Uri>, val audio: Boolean = false)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    /** Whether a khata is open at all, and whether it is waiting for its PIN. */
    var open by mutableStateOf(false); private set
    var locked by mutableStateOf(false); private set
    val staff get() = Mode.account(this)?.staff == true || Mode.demoMunim(this)
    var shared by mutableStateOf<Shared?>(null)
    /** A screen asked for by a reminder notification. */
    var goTo by mutableStateOf<String?>(null)
    /** A locked GallaPay file opened from WhatsApp or Files. */
    var parcel by mutableStateOf<Uri?>(null)
    var top by mutableStateOf(Ink.Paper)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge()
        // Turning the phone rebuilds this screen and must not ask again. Only this running app knows the PIN was given: saved
        // screen state outlives it, so trusting that let a khata reopen without a PIN after Android closed GallaPay.
        session(locked = Mode.account(this)?.let { it.lock && !(state != null && unlocked == it.id && !away()) } == true)
        if (state == null) take(intent)
        Daily.schedule(this)
        setContent { GaddiTheme { Root(this) } }
    }
    private fun away() = leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000
    private fun session(locked: Boolean) {
        open = Mode.isOpen(this); this.locked = open && locked; unlocked = if (this.locked) null else Mode.account(this)?.id; Lang.load(this)
        // Real business records cannot be captured on screen. Demo data can, for showing others.
        if (Mode.isPractice(this) || BuildConfig.DEBUG) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    private fun take(i: Intent) {
        val audio = i.type?.startsWith("audio/") == true
        if (i.action == Intent.ACTION_VIEW) { parcel = i.data; return }; if (i.action == Intent.ACTION_SEND && i.type == "application/octet-stream") { parcel = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java); return }
        when (i.action) {
            Intent.ACTION_SEND -> shared = Shared(i.getStringExtra(Intent.EXTRA_TEXT)?.take(8000), listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)), audio)
            Intent.ACTION_SEND_MULTIPLE -> shared = Shared(null, IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().take(10), audio)
        }
        i.getStringExtra("open")?.takeIf { it in setOf("dues", "bills", "backup") }?.let { goTo = it }
    }
    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime(); if (open) Daily.refreshNow(this) }
    override fun onStart() { super.onStart(); if (away() && Mode.account(this)?.lock == true) session(locked = true) }

    /** Called once the PIN or fingerprint has been accepted. */
    fun entered() = session(locked = false)
    /** Signs out. The next person starts from the sign-in screen with nothing of this one left in memory. */
    fun leave() { Accounts.on(this).signOut(); HisaabWidget.blank(this); restart() }
    /** Opens one day of the demo week from a clean start, or leaves the demo. */
    fun demo(day: Int?) { val was = open; if (day != null) Mode.startDemo(this, day) else Mode.setPractice(this, false); if (was) restart() else entered() }
    /** The same demo records, seen with the munim's limits. */ fun demoAs(munim: Boolean) { Mode.setDemoMunim(this, munim); restart() }
    /** Every khata is a separate file opened once for the life of the app, so changing it starts the app cleanly. */
    /** After the khata file itself was replaced. */ fun reload() = restart()
    private fun restart() {
        File(cacheDir, "slips").deleteRecursively()
        startActivity(Intent.makeRestartActivityTask(componentName).setPackage(packageName)); exitProcess(0)
    }
    private companion object { /** The account whose PIN was accepted, kept only while the app runs. */ var unlocked: String? = null; var leftAt = 0L }
}
