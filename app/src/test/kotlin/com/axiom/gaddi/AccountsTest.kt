package com.axiom.gaddi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.axiom.gaddi.data.*
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Sign-in on this phone. The Keystore is replaced by a plain box, because it exists only on a device (see DeviceTest). */
@RunWith(RobolectricTestRunner::class)
class AccountsTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("t", 0); private var now = 1_000_000L
    private object Plain : Sealer { override fun seal(b: ByteArray) = Base64.getEncoder().encodeToString(b); override fun open(s: String): ByteArray = Base64.getDecoder().decode(s) }
    private fun book() = Accounts(prefs, Plain) { now }
    private fun refused(f: suspend () -> Unit) = assertTrue(runBlocking { runCatching { f() } }.isFailure)
    @Before fun clean() { prefs.edit().clear().commit() }

    @Test fun signsInOnlyWithTheRightPin() = runBlocking { val b = book(); val a = b.create("98765 43210", "Rameshbhai", "Ramesh Trading", "Trader", "736251"); assertEquals(SignIn.Wrong(4), b.check(a.id, "111222")); assertEquals(SignIn.Ok, b.check(a.id, "736251")); assertNull("a right PIN alone does not sign in", b.active); b.signIn(a.id); assertEquals(a.id, book().active!!.id) }
    @Test fun pinIsNeverStored() = runBlocking { book().create("9876543210", "R", "B", "Trader", "736251"); val raw = prefs.all.values.joinToString(); assertFalse(raw.contains("736251")); assertFalse(String(Plain.open(prefs.getString("list", "")!!)).contains("736251")) }
    @Test fun guessingIsSlowedAndSurvivesRestart() = runBlocking { var b = book(); val a = b.create("9876543210", "R", "B", "Trader", "736251"); repeat(4) { b.check(a.id, "000001") }; assertEquals(SignIn.Wait(30), b.check(a.id, "000001"))
        b = book(); assertTrue("even the right PIN waits", b.check(a.id, "736251") is SignIn.Wait); now += 30_001; assertEquals(SignIn.Wait(60), b.check(a.id, "000001")); now += 60_001; assertEquals(SignIn.Ok, b.check(a.id, "736251")); assertEquals(SignIn.Wrong(4), b.check(a.id, "000001")) }
    @Test fun refusesBadNumbersAndEasyPins() { val b = book(); for (n in listOf("12345", "5876543210", "abcdefghij", "")) refused { b.create(n, "R", "B", "Trader", "736251") }; for (p in listOf("123456", "654321", "777777", "12345", "12a456")) refused { b.create("9876543210", "R", "B", "Trader", p) }; assertEquals("9876543210", Accounts.number("+91 98765-43210")); assertTrue(b.all.isEmpty()) }
    @Test fun oneNumberOneAccount() = runBlocking { val b = book(); b.create("9876543210", "R", "B", "Trader", "736251"); refused { b.create("+919876543210", "S", "C", "Trader", "736252") } }
    @Test fun everyOwnerHasTheirOwnKhata() = runBlocking { val b = book(); val x = b.create("9876543210", "R", "B", "Trader", "736251"); val y = b.create("9876543211", "A", "C", "Broker", "736252"); assertNotEquals(x.db, y.db); assertEquals(SignIn.Wrong(4), b.check(y.id, "736251")) }
    @Test fun firstOwnerTakesOverTheOldKhata() = runBlocking { assertEquals(Accounts.OLD, book().create("9876543210", "R", "", "Trader", "736251", Accounts.OLD).db) }
    @Test fun munimSharesTheKhataAndCanBeRemoved() = runBlocking { val b = book(); val o = b.create("9876543210", "R", "B", "Trader", "736251"); val m = b.create("9876543212", "Suresh", "", "", "482913", staffOf = o); assertTrue(m.staff); assertEquals(o.db, m.db); assertEquals(listOf(m), b.team(o)); b.signIn(m.id); b.remove(m); assertNull("a removed munim is signed out", b.active) }
    @Test fun signOutForgetsWhoWasHere() = runBlocking { val b = book(); val a = b.create("9876543210", "R", "B", "Trader", "736251"); b.signIn(a.id); b.signOut(); assertNull(book().active); assertEquals(1, book().all.size) }
    @Test fun forgottenPinHoldsPaymentsOnlyOnASharedPhone() = runBlocking { val b = book(); val o = b.create("9876543210", "R", "B", "Trader", "736251"); b.setPin(o.id, "918273", true); assertEquals(0, b.all[0].holdUntil); b.create("9876543212", "Suresh", "", "", "482913", staffOf = o); b.setPin(o.id, "736251", true); assertEquals(now + 86_400_000, b.all[0].holdUntil); b.setPin(o.id, "918273"); assertEquals("an ordinary change does not lift it", now + 86_400_000, b.all[0].holdUntil); assertEquals(SignIn.Ok, b.check(o.id, "918273")) }
    @Test fun otpIsHonestAboutNotBeingSetUp() { assertFalse(Otp.service.ready); refused { Otp.service.send("9876543210") }; assertFalse(runBlocking { Otp.service.confirm("9876543210", "123456") }) }
}
