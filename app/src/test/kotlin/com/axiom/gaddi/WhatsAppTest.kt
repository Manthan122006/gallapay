package com.axiom.gaddi

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.device.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class WhatsAppTest {
    private val c = ApplicationProvider.getApplicationContext<Context>(); private val one = "com.whatsapp"; private val two = "com.whatsapp.w4b"
    private fun install(vararg apps: String) = apps.forEach { shadowOf(c.packageManager).installPackage(PackageInfo().apply { packageName = it }) }
    private val screen = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).get()
    private fun opened(): Intent = shadowOf(screen).nextStartedActivity
    private val shah = ChatTo(one, "919876543210")

    @Test fun oneAppNeedsNoChoiceAndTwoAskOnce() {
        assertNull(WhatsApp.to(c, "9876543210")); install(one); assertEquals(shah, WhatsApp.to(c, "98765 43210"))
        install(two); assertNull(WhatsApp.to(c, "9876543210")); WhatsApp.use(c, two); assertEquals(ChatTo(two, "919876543210"), WhatsApp.to(c, "9876543210"))
        shadowOf(c.packageManager).removePackage(two); assertEquals(shah, WhatsApp.to(c, "9876543210"))
    }
    @Test fun aNumberThatIsNotAMobileOpensNothing() { install(one); for (n in listOf(null, "", "0000000001", "02227838318")) assertNull(WhatsApp.to(c, n)) }
    @Test fun textGoesToThatPersonWithEveryCharacter() {
        val t = "₹27,600 बाकी है & 100% सही?\nUPI: a+b@ok #1"; assertTrue(Slip.words(screen, t, shah)); val i = opened()
        assertEquals(one, i.`package`); assertEquals("wa.me", i.data!!.host); assertEquals("/919876543210", i.data!!.path); assertEquals(t, i.data!!.getQueryParameter("text"))
    }
    @Test fun aFileGoesToThatPersonAndCanBeRead() {
        val u = Uri.parse("content://com.axiom.gaddi.files/slips/a.pdf"); val i = WhatsApp.file(u, "application/pdf", "Slip", shah)
        assertEquals(listOf(Intent.ACTION_SEND, one, "919876543210@s.whatsapp.net", "application/pdf", "Slip"), listOf(i.action, i.`package`, i.getStringExtra("jid"), i.type, i.getStringExtra(Intent.EXTRA_TEXT)))
        assertEquals(u, IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)); assertEquals(u, i.clipData!!.getItemAt(0).uri); assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }
    @Test fun withoutAPersonEveryAppIsOffered() { Slip.words(screen, "hello"); val i = opened(); assertEquals(Intent.ACTION_CHOOSER, i.action); assertNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)!!.`package`) }
    /** WhatsApp removed between looking and sending: the message is not lost. */
    @Test fun aMissingAppFallsBackToEveryApp() {
        val tried = mutableListOf<Intent>(); val bare = object : android.content.ContextWrapper(c) { override fun startActivity(i: Intent) { tried += i; if (i.`package` != null) throw android.content.ActivityNotFoundException() } }
        assertTrue(Slip.words(bare, "hello", shah)); assertEquals(listOf(Intent.ACTION_VIEW, Intent.ACTION_CHOOSER), tried.map { it.action })
        assertEquals("hello", IntentCompat.getParcelableExtra(tried[1], Intent.EXTRA_INTENT, Intent::class.java)!!.getStringExtra(Intent.EXTRA_TEXT))
    }
}
