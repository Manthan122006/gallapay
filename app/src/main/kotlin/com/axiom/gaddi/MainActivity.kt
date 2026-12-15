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
import com.axiom.gaddi.device.Owner
import com.axiom.gaddi.ui.GaddiTheme
import com.axiom.gaddi.ui.Root
import dagger.hilt.android.AndroidEntryPoint
import kotlin.system.exitProcess

data class Shared(val text: String?, val file: Uri?)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    var locked by mutableStateOf(false)
    var shared by mutableStateOf<Shared?>(null)
    private var leftAt = 0L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge()
        locked = Mode.lockOn(this) && Owner.canAsk(this)
        // Real business records cannot be captured on screen. Practice data can, for demos.
        if (!Mode.isPractice(this)) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (state == null) take(intent)
        setContent { GaddiTheme { Root(this) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    private fun take(i: Intent) {
        if (i.action == Intent.ACTION_SEND) shared = Shared(i.getStringExtra(Intent.EXTRA_TEXT)?.take(8000), IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
    }
    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime() }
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
