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
import com.axiom.gaddi.data.Mode
import com.axiom.gaddi.device.Daily
import com.axiom.gaddi.device.Owner
import com.axiom.gaddi.ui.GaddiTheme
import com.axiom.gaddi.ui.Ink
import com.axiom.gaddi.ui.Root
import dagger.hilt.android.AndroidEntryPoint
import kotlin.system.exitProcess

data class Shared(val text: String?, val files: List<Uri>, val audio: Boolean = false)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    var locked by mutableStateOf(false)
    var shared by mutableStateOf<Shared?>(null)
    /** A screen asked for by a reminder notification. */
    var goTo by mutableStateOf<String?>(null)
    var top by mutableStateOf(Ink.Paper)
    private var leftAt = 0L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge()
        locked = Mode.lockOn(this) && Owner.canAsk(this)
        // Real business records cannot be captured on screen. Practice data can, for demos.
        if (!Mode.isPractice(this)) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (state == null) take(intent)
        Daily.schedule(this)
        setContent { GaddiTheme { Root(this) } }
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
    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime(); Daily.refreshNow(this) }
    override fun onStart() {
        super.onStart()
        if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000 && Mode.lockOn(this) && Owner.canAsk(this)) locked = true
    }
    /** The practice and real databases are separate files, so switching restarts the app cleanly. */
    fun switchMode(practice: Boolean) {
        Mode.setPractice(this, practice)
        startActivity(Intent.makeRestartActivityTask(componentName).setPackage(packageName)); exitProcess(0)
    }
}
