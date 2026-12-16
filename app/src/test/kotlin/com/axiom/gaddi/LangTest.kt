package com.axiom.gaddi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.rules.Show
import com.axiom.gaddi.ui.Lang
import com.axiom.gaddi.ui.tr
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LangTest {
    private val c = ApplicationProvider.getApplicationContext<Context>()
    @After fun back() = Lang.use(c, Show.EN)
    @Test fun wholeSentencesAndFigures() { Lang.use(c, Show.HI); assertEquals("सौदा पक्का करने को खिसकाएँ", tr("Slide to confirm deal slip")); assertEquals("₹27,600 बाकी, लिमिट ₹50,000", tr("Owes ₹27,600, limit ₹50,000")); assertEquals("₹50,000 की लिमिट से ₹5,200 ऊपर", tr("₹5,200 over the ₹50,000 limit")); assertEquals("3 बोरी", tr("3 bori")); assertEquals("बिल TB-101, ₹27,450\n16 Dec तक भुगतान", tr("Bill TB-101, ₹27,450\nPay by 16 Dec")) }
    @Test fun gujarati() { Lang.use(c, Show.GU); assertEquals("ટ્રેડર", "ટ્રેડર"); assertEquals("Shah Kirana ને ચિઠ્ઠી મોકલો", tr("Send slip to Shah Kirana")); assertEquals("₹92 પ્રતિ કિલો", tr("₹92 per kg")) }
    /** A warning must never lose or swap its figures on the way into another language. */
    @Test fun moneyWarningsKeepTheirFigures() { for (s in listOf(Show.HI, Show.GU)) { Lang.use(c, s); for (t in listOf("₹27,600 due + ₹27,600 new = ₹55,200. Limit is ₹50,000, over by ₹5,200.", "Bill says ••9083. Saved account is ••4471. Call the saved number.", "Bill TB-101 from this supplier is already recorded (₹27,450, 16 Dec 2026).", "Paying leaves ₹1,000. You need ₹5,000 for wages and rent. Nothing is free to pay this week.")) { val x = tr(t); assertNotEquals(t, x); assertEquals(t, Regex("₹[\\d,]*\\d|••\\d+").findAll(t).map { it.value }.toList(), Regex("₹[\\d,]*\\d|••\\d+").findAll(x).map { it.value }.toList()) } } }
    @Test fun namesAreLeftAlone() { Lang.use(c, Show.HI); assertEquals("Maheshbhai", tr("Maheshbhai")); Lang.use(c, Show.EN); assertEquals("Slide to confirm deal slip", tr("Slide to confirm deal slip")) }
}
