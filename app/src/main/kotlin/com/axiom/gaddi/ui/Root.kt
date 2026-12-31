package com.axiom.gaddi.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.axiom.gaddi.MainActivity
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Shared by every screen's ViewModel: one action at a time, and failures shown in plain words instead of crashing. */
abstract class BaseVm : ViewModel() {
    var busy by mutableStateOf(false); protected set
    var problem by mutableStateOf<String?>(null)
    fun act(block: suspend () -> Unit) {
        if (busy) return
        busy = true; problem = null
        viewModelScope.launch {
            try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (com.axiom.gaddi.BuildConfig.DEBUG) android.util.Log.w("GallaPay", e); problem = when (e) { is IllegalArgumentException, is IllegalStateException -> e.message; is java.io.IOException, is SecurityException -> "That file could not be opened. Try sharing it again."; else -> null } ?: "That did not work. Try again." } finally { busy = false }
        }
    }
}
@Composable fun Problem(text: String?) { if (text != null) Row(Modifier.fillMaxWidth().background(Ink.Block.copy(alpha = .08f), MaterialTheme.shapes.medium).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_warning, null, Ink.Block, 20); Text(text, color = Ink.Block, style = MaterialTheme.typography.bodySmall) } }

@HiltViewModel class SetupVm @Inject constructor(val repo: Repo, private val practice: Practice) : BaseVm() {
    /** null while loading, false when this khata has just been made. */
    val ready = repo.dao.business().map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val role = repo.dao.business().map { it?.role }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun first(a: Account?, c: android.content.Context) = act {
        if (a == null) { practice.fill(DemoDay.entries[Mode.demoDay(c) - 1]) { s -> val f = com.axiom.gaddi.device.SampleArt.draw(c, s); repo.receive(com.axiom.gaddi.device.Papers.read(f), "Sample bill for demo", f.path, InboxKind.BILL) }; Mode.demoReady(c) } else repo.setUp(a.business.ifBlank { a.name }, a.name, "Trader") }
}

val LocalActivity = staticCompositionLocalOf<MainActivity> { error("no activity") }
/** True when the owner works as a broker, who joins buyers and sellers instead of holding goods. */
val LocalBroker = compositionLocalOf { false }
/** True when the owner trades and also brokers. They get the trader's screens with the broker's tools added. */
val LocalBoth = compositionLocalOf { false }
@Composable fun outKind() = if (LocalBroker.current) DealKind.SAUDA.name else DealKind.SALE.name

@Composable fun Root(a: MainActivity) = CompositionLocalProvider(LocalActivity provides a) {
    val practice = a.open && Mode.isPractice(a); val top by animateColorAsState(a.top, tween(350), label = "top"); val view = LocalView.current; val light = a.top.luminance() > .4f
    LaunchedEffect(light) { WindowCompat.getInsetsController(a.window, view).isAppearanceLightStatusBars = light }
    Column(Modifier.fillMaxSize().background(Ink.Paper)) {
        Column(Modifier.fillMaxWidth().background(top).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            if (practice) Row(Modifier.fillMaxWidth().background(Ink.Thread).padding(start = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Demo, made-up data. Clock on ${today().format(dates("EEEE"))}" + if (a.staff) ". Munim view" else "", Modifier.weight(1f), color = Ink.Navy, style = MaterialTheme.typography.labelSmall); Text("Change day", Modifier.tap("Change day") { a.goTo = "demo" }.padding(horizontal = 14.dp, vertical = 9.dp), color = Ink.Navy, style = MaterialTheme.typography.labelMedium) }
        }
        Column(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
            if (!a.open) Entrance(a, null) else if (a.locked) Entrance(a, Mode.account(a)) else Inside(a)
        }
    }
    GateDialog(a)
}
@Composable private fun Inside(a: MainActivity) { val vm: SetupVm = hiltViewModel(); val ready by vm.ready.collectAsStateWithLifecycle()
    when (ready) { null -> Loading(); false -> { LaunchedEffect(Unit) { vm.first(Mode.account(a), a.applicationContext) }; Loading(); Problem(vm.problem) }; else -> { val role by vm.role.collectAsStateWithLifecycle(); CompositionLocalProvider(LocalBroker provides (role == "Broker"), LocalBoth provides (role == "Both")) { Shell(a) } } } }

private data class Tab(val route: String, val label: String, val icon: Int)
private val tabs = listOf(Tab("home", "Home", R.drawable.ic_home), Tab("bills", "Bills", R.drawable.ic_receipt_long), Tab("suppliers", "Suppliers", R.drawable.ic_storefront), Tab("more", "More", R.drawable.ic_more_horiz))

private fun NavHostController.tab(route: String) = navigate(route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
private fun opt(name: String) = navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null }

@Composable private fun Shell(a: MainActivity) {
    val kind = outKind(); val nav = rememberNavController(); val here = nav.currentBackStackEntryAsState().value?.destination?.route
    var capture by remember { mutableStateOf(false) }
    val cap: CaptureVm = hiltViewModel(); val c = LocalContext.current
    LaunchedEffect(a.shared) { a.shared?.let { s -> a.shared = null; cap.shared(c, s) { if (it == "inbox") nav.tab("bills") else nav.navigate(it) } } }
    LaunchedEffect(a.goTo) { a.goTo?.let { r -> a.goTo = null; nav.navigate(r) { launchSingleTop = true } } }
    LaunchedEffect(a.parcel) { if (a.parcel != null) nav.navigate("parcel") { launchSingleTop = true } }
    LaunchedEffect(cap.problem) { cap.problem?.let { Toast.makeText(c, tr(it), Toast.LENGTH_LONG).show(); cap.problem = null } }
    val open: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }; val back: () -> Unit = { nav.popBackStack() }
    /** After something is saved, Back should not return to the half-filled form. */
    val replace: (String) -> Unit = { r -> nav.popBackStack(); nav.navigate(r) }
    Column {
        Box(Modifier.weight(1f)) {
            // Going deeper slides in from the right, coming back slides out, and tabs only fade, so direction always means depth.
            NavHost(nav, "home",
                enterTransition = { if (tabbed(targetState.destination.route)) fadeIn(tween(160)) else slideIntoContainer(SlideDirection.Start, tween(280, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(140)) }, popEnterTransition = { fadeIn(tween(200)) },
                popExitTransition = { if (tabbed(initialState.destination.route)) fadeOut(tween(140)) else slideOutOfContainer(SlideDirection.End, tween(240, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(180)) }) {
                composable("home") { Home(open) }
                composable("suppliers") { Suppliers(open) }
                composable("money") { MoneyScreen(open, back) }
                composable("payments") { Payments(open, back) }
                composable("pay/{id}") { PayScreen(it.arguments!!.getString("id")!!, { r -> if (r == "home") nav.popBackStack("home", false) else open(r) }, back) }
                composable("ask?bill={bill}", listOf(opt("bill"))) { AskScreen(it.arguments?.getString("bill"), open, back) }
                composable("demo") { DemoWeek(back) }
                composable("next") { ComingNext(back) }
                // From here down, "aaj" and others marked wider belong to the shop platform that comes after GallaPay. Nothing links to them.
                composable("aaj") { if (LocalBroker.current) BrokerAaj(open) else Aaj(open) }
                composable("inbox") { Inbox(open) { capture = true } }
                composable("khata") { Khata(open) }
                composable("more") { ShopMore(open) }
                composable("item/{id}") { InboxDetail(it.arguments!!.getString("id")!!, open, back) }
                composable("camera?parchi={parchi}", listOf(opt("parchi"))) { e -> val order = e.arguments?.getString("parchi") != null; Camera(cap, order, { id -> replace(if (order) "order?kind=$kind&inbox=$id" else "billedit?inbox=$id") }, back) }
                composable("order?kind={kind}&inbox={inbox}&party={party}&item={item}&rate={rate}&unit={unit}&order={order}&seller={seller}", listOf("kind", "inbox", "party", "item", "rate", "unit", "order", "seller").map(::opt)) { OrderScreen({ replace("deal/$it?fresh=1") }, back) }
                composable("deal/{id}?fresh={fresh}", listOf(opt("fresh"))) { DealScreen(it.arguments!!.getString("id")!!, it.arguments?.getString("fresh") != null, open, back) }
                composable("party/{id}") { PartyScreen(it.arguments!!.getString("id")!!, open, back) }
                composable("claim?party={party}&inbox={inbox}", listOf(opt("party"), opt("inbox"))) { ClaimForm(it.arguments?.getString("party"), it.arguments?.getString("inbox"), { id -> replace("verify/$id") }, back) }
                composable("verify/{id}") { Verify(it.arguments!!.getString("id")!!, back) }
                composable("billedit?inbox={inbox}", listOf(opt("inbox"))) { BillEdit({ replace("bill/$it") }, open, back) }
                composable("bill/{id}") { BillScreen(it.arguments!!.getString("id")!!, open, back) }
                composable("bills") { Bills(open) { capture = true } }
                composable("buy") { Buy(open, back) }
                composable("prices?inbox={inbox}", listOf(opt("inbox"))) { Prices(back) }
                composable("reply?inbox={inbox}", listOf(opt("inbox"))) { Reply(open, back) }
                composable("moving") { Moving(open, back) }
                composable("stock") { Stock(open, back) }
                composable("rates") { Rates(back) }
                composable("dues") { Dues(open, back) }
                composable("dalali") { if (LocalBroker.current) BrokerDalali(open, back) else DalaliScreen(open, back) }
                composable("earned") { BrokerDalali(open, back) }
                composable("breports") { BrokerReports(open, back) }
                composable("backup") { BackupScreen(back) }
                composable("computer") { ComputerScreen(back) }
                composable("munim") { MunimWork(open, back) }
                composable("parcel") { ParcelScreen(back) }
                composable("match") { MatchScreen(open, back) }
                composable("unsettled") { Unsettled(open, back) }
                composable("reports") { if (LocalBroker.current) BrokerReports(open, back) else Reports(open, back) }
                composable("audit") { ShopLog(open, back) }
                composable("items") { Items(back) }
                composable("settings") { ShopSettings(open, back) }
                composable("account") { AccountScreen(open, back) }
                composable("team") { Team(back) }
                composable("taste") { TasteScreen(back) }
            }
        }
        if (tabbed(here)) Surface(color = Ink.Card, shadowElevation = 12.dp) {
            Row(Modifier.fillMaxWidth().height(74.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEachIndexed { i, t ->
                    if (i == 2) Box(Modifier.weight(1f), Alignment.Center) { Box(Modifier.size(58.dp).tap("Capture", CircleShape) { capture = true }.clip(CircleShape).background(Ink.Navy), Alignment.Center) { Ico(R.drawable.ic_add, "Capture", Ink.Thread, 30) } }
                    TabItem(t.label, t.icon, here == t.route, Modifier.weight(1f)) { nav.tab(t.route) }
                }
            }
        }
    }
    if (capture) CaptureSheet(cap, { capture = false }) { r -> capture = false; nav.navigate(r) }
    if (cap.busy) androidx.compose.ui.window.Dialog({}) { Surface(shape = MaterialTheme.shapes.large, color = Ink.Card) { Row(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(28.dp), color = Ink.Gold); Text("Reading on this phone…", style = MaterialTheme.typography.titleMedium) } } }
}
private fun tabbed(x: String?) = tabs.any { it.route == x }

@Composable private fun TabItem(label: String, icon: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) { val w = animateFloatAsState(if (on) 1f else 0f, spring(.65f, 500f), label = "tab")
    Surface(on, onClick, modifier.fillMaxHeight(), color = Color.Transparent) { Column(verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.drawBehind { val k = w.value; if (k > .01f) drawRoundRect(Ink.Navy.copy(alpha = .11f * k.coerceAtMost(1f)), Offset(size.width * (1 - k) / 2, 0f), Size(size.width * k, size.height), CornerRadius(size.height / 2)) }.padding(horizontal = 18.dp, vertical = 4.dp)) { Ico(icon, null, if (on) Ink.Navy else Ink.Soft) }
        Text(label, color = if (on) Ink.Navy else Ink.Soft, style = MaterialTheme.typography.labelSmall)
    } } }
