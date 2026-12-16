package com.axiom.gaddi

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.axiom.gaddi.ui.GaddiTheme
import com.axiom.gaddi.ui.SlideTo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Real touch events on a real clock, at the pace of a fast screen. The Compose test rule would freeze animation time. */
class SlideDeviceTest {
    private val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    private fun send(down: Long, action: Int, x: Float, y: Float) { val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0); e.source = InputDevice.SOURCE_TOUCHSCREEN; ui.injectInputEvent(e, false); e.recycle() }

    @Test fun fastSlidesAllCount() {
        var done = 0; var b = Rect.Zero
        ActivityScenario.launch(ComponentActivity::class.java).use { s ->
            s.onActivity { it.setContent { GaddiTheme { Box(Modifier.fillMaxSize(), Alignment.Center) { Box(Modifier.padding(16.dp).onGloballyPositioned { c -> b = c.boundsInWindow() }) { SlideTo("Slide to approve") { done++ } } } } } }
            for (i in 1..60) { if (b != Rect.Zero) break; SystemClock.sleep(250) }; SystemClock.sleep(3000); val y = b.center.y; val from = b.left + 70f; val to = b.right - 4f; val missed = mutableListOf<Int>()
            for (rest in listOf(300L, 60L, 16L, 0L)) { missed.clear(); done = 0; for (k in 0 until 15) { val n = if (k % 3 == 0) 0 else k
                val before = done; val down = SystemClock.uptimeMillis(); send(down, MotionEvent.ACTION_DOWN, from, y)
                val steps = 8 + n % 30; for (i in 1..steps) { SystemClock.sleep((n % 4).toLong()); send(down, MotionEvent.ACTION_MOVE, from + (to - from) * i / steps, y + i % 3) }
                repeat(4) { send(down, MotionEvent.ACTION_MOVE, to + it * .4f, y) }; SystemClock.sleep(rest); send(down, MotionEvent.ACTION_UP, to + 2f, y)
                SystemClock.sleep(900); if (done != before + 1) missed += n
            }
            Log.i("SlideTest", "rest=$rest done=$done of 15 missed=$missed"); assertEquals("finger resting $rest ms before lifting, missed $missed", 15, done) }
        }
    }
}
