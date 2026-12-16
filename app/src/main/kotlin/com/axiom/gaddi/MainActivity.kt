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
    val staff get() = Mode.account(this)?.staff == true
    var shared by mutableStateOf<Shared?>(null)
    /** A screen asked for by a reminder notification. */
    var goTo by mutableStateOf<String?>(null)
    var top by mutableStateOf(Ink.Paper)
    private var leftAt = 0L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge()
        // Turning the phone rebuilds this screen; it must neither ask again nor let a locked khata open.
        session(locked = if (state != null && !state.getBoolean("locked")) false else Mode.account(this)?.lock == true)
        if (state == null) take(intent)
        Daily.schedule(this)
        setContent { GaddiTheme { Root(this) } }
    }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putBoolean("locked", locked) }
    private fun session(locked: Boolean) {
        open = Mode.isOpen(this); this.locked = open && locked; Lang.load(this)
        // Real business records cannot be captured on screen. Demo data can, for showing others.
        if (Mode.isPractice(this) || BuildConfig.DEBUG) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    private fun take(i: Intent) {
        val audio = i.type?.startsWith("audio/") == true
        when (i.action) {
            Intent.ACTION_SEND -> shared = Shared(i.getStringExtra(Intent.EXTRA_TEXT)?.take(8000), listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)), audio)
            Intent.ACTION_SEND_MULTIPLE -> shared = Shared(null, IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().take(10), audio)
        }
        i.getStringExtra("open")?.takeIf { it in setOf("dues", "bills") }?.let { goTo = it }
    }
    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime(); if (open) Daily.refreshNow(this) }
    override fun onStart() { super.onStart(); if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000 && Mode.account(this)?.lock == true) locked = true }

    /** Called once the PIN or fingerprint has been accepted. */
    fun entered() = session(locked = false)
    /** Signs out. The next person starts from the sign-in screen with nothing of this one left in memory. */
    fun leave() { Accounts.on(this).signOut(); HisaabWidget.blank(this); restart() }
    fun demo(on: Boolean) { val was = open; Mode.setPractice(this, on); if (was) restart() else entered() }
    /** Every khata is a separate file opened once for the life of the app, so changing it starts the app cleanly. */
    private fun restart() {
        File(cacheDir, "slips").deleteRecursively()
        startActivity(Intent.makeRestartActivityTask(componentName).setPackage(packageName)); exitProcess(0)
    }
}
