package com.axiom.gaddi

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.axiom.gaddi.ui.GaddiTheme
import com.axiom.gaddi.ui.SlideTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SlideTest {
    @get:Rule val rule = createComposeRule()

    /** A real finger keeps sending tiny moves right up to the moment it lifts. */
    @Test fun everyFullSlideIsCounted() {
        var done = 0
        rule.setContent { GaddiTheme { SlideTo("Slide to approve") { done++ } } }
        repeat(20) {
            rule.onNodeWithText("Slide to approve").performTouchInput {
                down(centerLeft.copy(x = 60f)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset((right - 60f) / 12, 0f), delayMillis = 4) }; repeat(3) { moveBy(androidx.compose.ui.geometry.Offset(.6f, 0f), delayMillis = 0) }; up()
            }
            rule.waitForIdle()
        }
        assertEquals(20, done)
    }
}
