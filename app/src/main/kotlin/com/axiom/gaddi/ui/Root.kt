package com.axiom.gaddi.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import com.axiom.gaddi.device.Owner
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
            try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (com.axiom.gaddi.BuildConfig.DEBUG) android.util.Log.w("Gaddi", e); problem = when (e) { is IllegalArgumentException, is IllegalStateException -> e.message; is java.io.IOException, is SecurityException -> "That file could not be opened. Try sharing it again."; else -> null } ?: "That did not work. Try again." } finally { busy = false }
        }
    }
}
@Composable fun Problem(text: String?) { if (text != null) Row(Modifier.fillMaxWidth().background(Ink.Block.copy(alpha = .08f), MaterialTheme.shapes.medium).padding(12.dp), Arrangement.spacedBy(8.dp)) { Ico(R.drawable.ic_warning, null, Ink.Block, 20); Text(text, color = Ink.Block, style = MaterialTheme.typography.bodySmall) } }

@HiltViewModel class SetupVm @Inject constructor(val repo: Repo, private val practice: Practice) : BaseVm() {
    /** null while loading, false when the owner has not set up yet. */
    val ready = repo.dao.business().map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun save(name: String, owner: String, role: String) = act { repo.setUp(name, owner, role) }
    fun fillPractice() = act { practice.fill() }
}

val LocalActivity = staticCompositionLocalOf<MainActivity> { error("no activity") }

@Composable fun Root(a: MainActivity) = CompositionLocalProvider(LocalActivity provides a) {
    val vm: SetupVm = hiltViewModel(); val ready by vm.ready.collectAsStateWithLifecycle(); val practice = remember { Mode.isPractice(a) }
    Column(Modifier.fillMaxSize().background(Ink.Paper).safeDrawingPadding()) {
        if (practice) Text("Practice · illustrative test data", Modifier.fillMaxWidth().background(Ink.Gold).padding(vertical = 4.dp), color = Ink.Navy, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        when {
            a.locked -> Lock(a)
            ready == null -> Loading()
            ready == false && practice -> { LaunchedEffect(Unit) { vm.fillPractice() }; Loading(); Problem(vm.problem) }
            ready == false -> Setup(vm, a)
            else -> Shell(a)
        }
    }
}

@Composable private fun Lock(a: MainActivity) {
    var msg by remember { mutableStateOf<String?>(null) }
    fun ask() = Owner.ask(a, "Open Gaddi", "Confirm it is you", { msg = it }) { a.locked = false }
    LaunchedEffect(Unit) { ask() }
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Ico(R.drawable.ic_lock, null, Ink.Gold, 40); Text("Gaddi is locked", style = MaterialTheme.typography.headlineMedium)
        msg?.let { Soft(it) }; Main("Unlock", icon = R.drawable.ic_fingerprint, onClick = ::ask)
    }
}

@Composable private fun Setup(vm: SetupVm, a: MainActivity) {
    var name by remember { mutableStateOf("") }; var owner by remember { mutableStateOf("") }; var role by remember { mutableStateOf("Trader") }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("Gaddi", color = Ink.Navy, style = AmountStyle)
        Text("AI reads. Fixed rules decide. You approve.", style = MaterialTheme.typography.titleMedium); Soft("Everything stays on this phone, in an encrypted record.")
        Entry("Business name", name, { name = it }); Entry("Your name", owner, { owner = it })
        Chips(listOf("Trader", "Broker"), role, { it }) { role = it }
        Problem(vm.problem)
        Main("Start my khata", enabled = name.isNotBlank() && owner.isNotBlank() && !vm.busy) { vm.save(name, owner, role) }
        Second("Try with practice data") { a.switchMode(true) }
    }
}

private data class Tab(val route: String, val label: String, val icon: Int)
private val tabs = listOf(Tab("aaj", "Aaj", R.drawable.ic_home), Tab("inbox", "Inbox", R.drawable.ic_inbox), Tab("khata", "Khata", R.drawable.ic_menu_book), Tab("more", "More", R.drawable.ic_more_horiz))

private fun NavHostController.tab(route: String) = navigate(route) { popUpTo("aaj") { saveState = true }; launchSingleTop = true; restoreState = true }
private fun opt(name: String) = navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null }

@Composable private fun Shell(a: MainActivity) {
    val nav = rememberNavController(); val here = nav.currentBackStackEntryAsState().value?.destination?.route
    var capture by remember { mutableStateOf(false) }
    val cap: CaptureVm = hiltViewModel(); val c = LocalContext.current
    LaunchedEffect(a.shared) { a.shared?.let { s -> a.shared = null; cap.shared(c, s) { nav.navigate("item/$it") } } }
    LaunchedEffect(cap.problem) { cap.problem?.let { Toast.makeText(c, it, Toast.LENGTH_LONG).show(); cap.problem = null } }
    val open: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }; val back: () -> Unit = { nav.popBackStack() }
    /** After something is saved, Back should not return to the half-filled form. */
    val replace: (String) -> Unit = { r -> nav.popBackStack(); nav.navigate(r) }
    Column {
        Box(Modifier.weight(1f)) {
            NavHost(nav, "aaj", enterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(200)) { it / 8 } + fadeIn(tween(200)) }, exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(200)) }, popExitTransition = { fadeOut(tween(150)) }) {
                composable("aaj") { Aaj(open) { capture = true } }
                composable("inbox") { Inbox(open) { capture = true } }
                composable("khata") { Khata(open) }
                composable("more") { More(open) }
                composable("item/{id}") { InboxDetail(it.arguments!!.getString("id")!!, open, back) }
                composable("camera") { Camera(cap, { id -> replace("billedit?inbox=$id") }, back) }
                composable("order?kind={kind}&inbox={inbox}&party={party}&item={item}&rate={rate}&unit={unit}", listOf("kind", "inbox", "party", "item", "rate", "unit").map(::opt)) { OrderScreen({ replace("deal/$it") }, back) }
                composable("deal/{id}") { DealScreen(it.arguments!!.getString("id")!!, back) }
                composable("party/{id}") { PartyScreen(it.arguments!!.getString("id")!!, open, back) }
                composable("claim?party={party}&inbox={inbox}", listOf(opt("party"), opt("inbox"))) { ClaimForm(it.arguments?.getString("party"), it.arguments?.getString("inbox"), { id -> replace("verify/$id") }, back) }
                composable("verify/{id}") { Verify(it.arguments!!.getString("id")!!, back) }
                composable("billedit?inbox={inbox}", listOf(opt("inbox"))) { BillEdit({ replace("bill/$it") }, back) }
                composable("bill/{id}") { BillScreen(it.arguments!!.getString("id")!!, open, back) }
                composable("bills") { Bills(open, back) }
                composable("buy") { Buy(open, back) }
                composable("prices?inbox={inbox}", listOf(opt("inbox"))) { Prices(back) }
                composable("audit") { Audit(back) }
                composable("items") { Items(back) }
                composable("settings") { SettingsScreen(back) }
            }
        }
        if (tabs.any { it.route == here }) Surface(color = Ink.Card, shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEachIndexed { i, t ->
                    if (i == 2) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        FloatingActionButton({ capture = true }, containerColor = Ink.Navy, contentColor = Color.White, shape = CircleShape, elevation = FloatingActionButtonDefaults.elevation(0.dp)) { Ico(R.drawable.ic_add, "Capture") }
                    }
                    NavigationBarItemLite(t.label, t.icon, here == t.route, Modifier.weight(1f)) { nav.tab(t.route) }
                }
            }
        }
    }
    if (capture) CaptureSheet(cap, { capture = false }) { r -> capture = false; nav.navigate(r) }
    if (cap.busy) androidx.compose.ui.window.Dialog({}) { Surface(shape = MaterialTheme.shapes.medium, color = Ink.Card) { Row(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(28.dp)); Text("Reading on this phone…") } } }
}

@Composable private fun NavigationBarItemLite(label: String, icon: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Surface(on, onClick, modifier.fillMaxHeight(), color = Color.Transparent) {
    Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, CircleShape).padding(horizontal = 16.dp, vertical = 3.dp)) { Ico(icon, null, if (on) Ink.Navy else Ink.Soft) }
        Text(label, color = if (on) Ink.Navy else Ink.Soft, style = MaterialTheme.typography.labelSmall)
    }
}
