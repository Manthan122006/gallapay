package com.axiom.gaddi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.axiom.gaddi.data.*
import com.axiom.gaddi.device.Gate
import com.axiom.gaddi.device.Papers
import com.axiom.gaddi.device.SampleArt
import com.axiom.gaddi.ui.tr
import java.io.File
import kotlin.coroutines.Continuation
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** The encrypted file and the camera text reader need a phone. Everything else in this test is the app as it ships. */
@Implements(Di::class, isInAndroidSdk = false) class PlainDb { @Implementation fun db(c: Context): GaddiDb { Mode.openDemo(c); return Room.inMemoryDatabaseBuilder(c, GaddiDb::class.java).allowMainThreadQueries().addCallback(GaddiDb.appendOnly).build() } }
@Implements(SampleArt::class, isInAndroidSdk = false) class DrawnBill { @Implementation fun draw(c: Context, b: SampleBill, k: Continuation<Any?>): Any? { text = b.text(); return Shadow.directlyOn(SampleArt, SampleArt::class.java, "draw", ClassParameter.from(Context::class.java, c), ClassParameter.from(SampleBill::class.java, b), ClassParameter.from(Continuation::class.java, k)) }
    companion object { var text = "" } }
@Implements(Papers::class, isInAndroidSdk = false) class NoCamera { @Implementation fun read(f: File, k: Continuation<Any?>): Any? = DrawnBill.text }

/** Each demo day, tapped through on the real screens. Screenshots go to build/walk. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(shadows = [PlainDb::class, DrawnBill::class, NoCamera::class], instrumentedPackages = ["com.axiom.gaddi.data", "com.axiom.gaddi.device"], qualifiers = "w411dp-h891dp-420dpi")
class WalkTest {
    @get:Rule val ui = createEmptyComposeRule()
    private var app: ActivityScenario<MainActivity>? = null
    private fun open(day: Int, munim: Boolean = false, seen: String? = "Needs you") { val c = ApplicationProvider.getApplicationContext<Context>(); if (!WorkManager.isInitialized()) WorkManager.initialize(c, Configuration.Builder().build()); Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(c.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false); Mode.startDemo(c, day); Mode.setDemoMunim(c, munim); app = ActivityScenario.launch(MainActivity::class.java); if (seen != null) see(seen) }
    @After fun close() { app?.close(); Clock.shiftMs = 0 }

    private fun has(x: String) = tr(x).let { t -> ui.onAllNodes(hasText(t, substring = true) or hasContentDescription(t, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun see(t: String) { try { ui.waitUntil(6_000) { has(t) } } catch (e: Throwable) { shot("failed"); throw AssertionError("“$t” is not on the screen. Shown: " + ui.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { words(it) }, e) } }
    private fun words(n: androidx.compose.ui.semantics.SemanticsNode): List<String> = n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } + n.children.flatMap { words(it) }
    private fun tap(t: String) { see(t); val m = (hasText(t, substring = true) or hasContentDescription(t, substring = true)) and hasClickAction(); ui.waitUntil(4_000) { ui.onAllNodes(m and isEnabled()).fetchSemanticsNodes().isNotEmpty() }; val n = ui.onAllNodes(m and isEnabled())[0]; runCatching { n.performScrollTo() }; n.performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun pin() { see("The demo PIN is"); shot("pin"); Gate.DEMO_PIN.forEach { d -> ui.onAllNodes(hasText("$d") and hasClickAction() and hasAnyAncestor(isDialog()))[0].performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() } }
    private fun shot(name: String) = app!!.onActivity { a -> val v = a.window.decorView; if (v.width > 0) { val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File("build/walk").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    /** From Home: opens the new bill, reads it, and saves it as the checks will see it. */
    private fun check(day: String) { shot("$day-1-home"); tap("New bill to check"); shot("$day-2-new"); tap("Check this bill"); see("Bill number"); repeat(8) { if (has("Looks right")) tap("Looks right") }; shot("$day-3-edit"); tap("Run the checks"); see("Bill "); ui.waitForIdle() }

    @Test fun mon() { open(1); check("mon"); see("Our record"); shot("mon-4-hold"); tap("Pay the correct ₹84,600"); pin(); tap("Go to payment"); see("SIMULATED PAYMENT"); shot("mon-5-pay"); tap("Slide to pay ₹84,600"); see("Share the receipt"); see("SIM-"); shot("mon-6-receipt") }
    @Test fun tue() { open(2); check("tue"); see("Stopped. Do not pay."); shot("tue-4-block"); tap("Reject this bill"); tap("Already paid"); assertTrue(has("The bill and your reason stay")) }
    @Test fun wed() { open(3); check("wed"); see("Verify with supplier"); shot("wed-4-hold"); tap("Verify with supplier"); shot("wed-5-verify"); tap("Call"); see("NO CALL IS MADE"); tap("We never changed our account"); see("SUPPLIER RESPONSE SIMULATED"); shot("wed-6-said"); tap("Keep the old account"); see("Old account kept") }
    @Test fun thu() { open(4); check("thu"); see("Checks passed"); shot("thu-4-pay"); tap("Slide to approve"); pin(); tap("Go to payment"); tap("Slide to pay"); see("Share the receipt"); see("SIM-"); shot("thu-5-receipt") }
    @Test fun fri() { open(5); check("fri"); see("Do not pay yet"); shot("fri-4-hold"); tap("Pay ₹40,000 now, the rest later"); see("When is the rest due?") }
    @Test fun sat() { open(6); check("sat"); see("Do not pay yet"); shot("sat-4-hold"); tap("Pay ₹27,000 now, the rest later"); see("money expected") }
    @Test fun munimCannotDecide() { open(4, munim = true); check("munim"); see("Only the owner can decide"); assertTrue(!has("Slide to approve")); shot("munim-4") }
    @Test fun otherScreens() { open(6); for ((tab, seen, name) in listOf(Triple("Bills", "New, not checked yet", "bills"), Triple("Suppliers", "You owe", "suppliers"), Triple("More", "Coming next", "more"))) { tap(tab); see(seen); shot("tab-$name") }
        tap("Budget and cash"); see("Who to pay first"); shot("money"); tap("Back"); tap("Record of everything"); see("Search the record"); shot("log"); tap("Back"); tap("Demo week"); see("One shop, six days"); shot("demo"); tap("Back"); tap("Coming next"); shot("next"); tap("Back"); tap("Settings"); see("Voice language"); shot("settings"); tap("Back"); tap("Ask about your payments"); see("Try one of these"); shot("ask") }
    /** Opens the main screens in each language and fails if one of our own sentences is still in English. */
    private fun inLanguage(l: com.axiom.gaddi.rules.Show) { val c = ApplicationProvider.getApplicationContext<Context>(); Mode.setPractice(c, true); Mode.choose(c, "lang", l.name); open(3, seen = null); see("New bill to check")
        val left = sortedSetOf<String>(); fun look(name: String) { ui.waitForIdle(); shot("${l.name}-$name"); left += ui.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { words(it) }.filter { t -> Regex("[a-z]{3,}").containsMatchIn(t.replace(Regex("English|Patel Dal Mill|Shah Grain Traders|Kutch Pulses Co|Ramesh Kirana Store|\\(demo\\)|Ramesh|Suresh|(Toor|Chana|Moong) Dal|GallaPay|WhatsApp|“ignore[^”]*”|bori|डिसें|दिस॰|/kg"), "")) } }
        fun go(t: String) { tap(tr(t)); look(t) }
        fun back() { app!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
        look("home"); go("New bill to check"); go("Check this bill"); see("Run the checks"); look("edit"); go("Run the checks"); see("What happened"); look("bill"); go("More choices"); go("Keep it on hold"); back()
        var n = 0; while (!has("Suppliers") && n++ < 5) back(); for (t in listOf("Bills", "Suppliers", "More")) go(t)
        for (t in listOf("Budget and cash", "Payments", "Record of everything", "Demo week", "Coming next", "Settings", "Ask about your payments")) { go(t); back() }
        assertTrue("${left.size} still in English:\n" + left.joinToString("\n"), left.isEmpty()) }
    @Test fun hindi() = inLanguage(com.axiom.gaddi.rules.Show.HI)
    @Test fun marathi() = inLanguage(com.axiom.gaddi.rules.Show.MR)
}
