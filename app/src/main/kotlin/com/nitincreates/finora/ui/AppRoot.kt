package com.nitincreates.finora.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.nitincreates.finora.R
import com.nitincreates.finora.core.AccountType
import com.nitincreates.finora.data.*
import com.nitincreates.finora.ui.biz.*
import com.nitincreates.finora.ui.home.*
import com.nitincreates.finora.ui.insight.*
import com.nitincreates.finora.ui.kit.*
import com.nitincreates.finora.ui.plan.*
import com.nitincreates.finora.ui.tools.*
import com.nitincreates.finora.ui.tx.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class Tab(val route: String, val label: Int, val icon: ImageVector)
private val tabs = listOf(Tab("home", R.string.home, Icons.Rounded.Home), Tab("activity", R.string.activity, Icons.AutoMirrored.Rounded.ReceiptLong), Tab("plan", R.string.plan, Icons.Rounded.EventNote), Tab("more", R.string.more, Icons.Rounded.GridView))

@Composable
fun AppRoot(vm: FinoraVm, unlocked: Boolean, onUnlock: () -> Unit, route: String?, onRouted: () -> Unit) {
    val prefs by vm.prefs.asState(); val p = prefs ?: return
    FinoraTheme(p.theme, p.accent) {
        CompositionLocalProvider(LocalVm provides vm, LocalPrefs provides p) {
            Surface(Modifier.fillMaxSize(), color = F.c.bg) {
                when { !p.onboarded -> Onboarding(vm); p.locked && !unlocked -> LockScreen(p, onUnlock); else -> Shell(vm, route, onRouted) }
            }
        }
    }
}

@Composable
private fun Shell(vm: FinoraVm, route: String?, onRouted: () -> Unit) {
    val nav = rememberNavController(); val host = remember { SnackbarHostState() }; val scope = rememberCoroutineScope()
    val go: (String) -> Unit = { r ->
        if (tabs.any { it.route == r }) {
            // Coming from a detail screen (for example through the widget), close it first or restoring state would bring it back.
            if (tabs.none { it.route == nav.currentDestination?.route }) nav.popBackStack("home", false)
            if (nav.currentDestination?.route != r) nav.tab(r)
        } else nav.navigate(r) { launchSingleTop = true }
    }
    LaunchedEffect(Unit) { vm.messages.collect { m -> scope.launch { host.currentSnackbarData?.dismiss(); if (host.showSnackbar(m.text, m.action, duration = if (m.action != null) SnackbarDuration.Long else SnackbarDuration.Short) == SnackbarResult.ActionPerformed) m.onAction?.invoke() } } }
    LaunchedEffect(Unit) { vm.go.collect { go(it) } }
    LaunchedEffect(route) { route?.let { go(it); onRouted() } }
    val here = nav.currentBackStackEntryAsState().value?.destination?.route
    CompositionLocalProvider(LocalGo provides go, LocalBack provides { nav.popBackStack(); Unit }) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { Graph(nav) }
                if (tabs.any { it.route == here }) BottomBar(here, go)
            }
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = if (tabs.any { it.route == here }) 76.dp else 12.dp)) { Snackbar(it, shape = RoundedCornerShape(14.dp), actionColor = MaterialTheme.colorScheme.inversePrimary) }
        }
    }
}

private fun NavHostController.tab(r: String) = navigate(r) { popUpTo(graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }

@Composable
private fun BottomBar(here: String?, go: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(Modifier.background(F.c.bg)) {
        HorizontalDivider(color = F.c.line)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(66.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun item(t: Tab) { val on = here == t.route; Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Tab) { go(t.route) }.semantics { selected = on }, Arrangement.Center, Alignment.CenterHorizontally) { val w by androidx.compose.animation.core.animateDpAsState(if (on) 54.dp else 30.dp, spring(.7f, 500f), label = "tab"); Box(Modifier.size(w, 30.dp).clip(CircleShape).background(if (on) F.c.accent.copy(alpha = .18f) else androidx.compose.ui.graphics.Color.Transparent), Alignment.Center) { Icon(t.icon, null, Modifier.size(23.dp), tint = if (on) F.c.accent else F.c.muted) }; Spacer(Modifier.height(3.dp)); Text(stringResource(t.label), style = F.t.labelSmall, color = if (on) F.c.ink else F.c.muted, maxLines = 1) } }
            item(tabs[0]); item(tabs[1])
            val add = stringResource(R.string.add_transaction)
            Box(Modifier.weight(1f), Alignment.Center) { Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(F.c.accent).clickable(role = Role.Button) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); go("add") }.semantics { contentDescription = add }, Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(28.dp), tint = F.c.onAccent) } }
            item(tabs[2]); item(tabs[3])
        }
    }
}

@Composable
private fun Graph(nav: NavHostController) {
    val still = reducedMotion(); fun long() = listOf(navArgument("id") { type = NavType.LongType })
    NavHost(nav, "home",
        enterTransition = { if (still) EnterTransition.None else slideInHorizontally(spring(.9f, 380f)) { it / 6 } + fadeIn(tween(160)) }, exitTransition = { if (still) ExitTransition.None else fadeOut(tween(120)) },
        popEnterTransition = { if (still) EnterTransition.None else fadeIn(tween(160)) }, popExitTransition = { if (still) ExitTransition.None else slideOutHorizontally(spring(.9f, 380f)) { it / 6 } + fadeOut(tween(120)) }) {
        composable("home") { HomeScreen() }; composable("activity") { ActivityScreen() }; composable("plan") { PlanHub() }; composable("more") { MoreScreen() }
        composable("list?q={q}", listOf(navArgument("q") { defaultValue = "" })) { ActivityScreen(it.arguments?.getString("q").orEmpty(), true) }
        composable("reports") { ReportsScreen() }
        composable("add?id={id}&type={type}&account={account}&copy={copy}", listOf(navArgument("id") { type = NavType.LongType; defaultValue = 0L }, navArgument("type") { defaultValue = "EXPENSE" }, navArgument("account") { type = NavType.LongType; defaultValue = 0L }, navArgument("copy") { type = NavType.LongType; defaultValue = 0L })) { e -> AddScreen(e.arguments!!.getLong("id"), e.arguments!!.getString("type")!!, e.arguments!!.getLong("account"), e.arguments!!.getLong("copy")) }
        composable("tx/{id}", long()) { TxScreen(it.arguments!!.getLong("id")) }
        composable("accounts") { AccountsScreen() }; composable("account/{id}", long()) { AccountScreen(it.arguments!!.getLong("id")) }; composable("accountEdit/{id}", long()) { AccountEdit(it.arguments!!.getLong("id")) }
        composable("budgets") { BudgetsScreen() }; composable("planned") { PlannedScreen() }; composable("goals") { GoalsScreen() }; composable("debts") { DebtsScreen() }; composable("debt/{id}", long()) { DebtScreen(it.arguments!!.getLong("id")) }
        composable("invest") { InvestScreen() }; composable("holding/{id}", long()) { HoldingScreen(it.arguments!!.getLong("id")) }
        composable("creator") { CreatorScreen() }; composable("deal/{id}", long()) { DealScreen(it.arguments!!.getLong("id")) }; composable("dealEdit/{id}", long()) { DealEdit(it.arguments!!.getLong("id")) }
        composable("categories") { CategoriesScreen() }; composable("rules") { RulesScreen() }; composable("import") { ImportScreen() }; composable("assistant") { AssistantScreen() }
        composable("converter") { ConverterScreen() }; composable("calendar") { CalendarScreen() }; composable("shopping") { ShoppingScreen() }; composable("groups") { GroupsScreen() }; composable("group/{id}", long()) { GroupScreen(it.arguments!!.getLong("id")) }
        composable("notifications") { NoticesScreen() }; composable("inbox") { InboxScreen() }; composable("templates") { TemplatesScreen() }; composable("review") { ReviewScreen() }; composable("warranties") { WarrantiesScreen() }
        composable("settings") { SettingsScreen() }; composable("backup") { BackupScreen() }; composable("security") { SecurityScreen() }; composable("business") { BusinessProfile() }; composable("boards") { BoardEditor() }
    }
}

// ---------------------------------------------------------------- lock

@Composable
fun LockScreen(p: Prefs, onUnlock: () -> Unit) {
    var pin by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf(false) }; var fails by rememberSaveable { mutableIntStateOf(0) }; var wait by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current; val ctx = LocalContext.current
    val bio = remember { p.biometric && BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS }
    val title = stringResource(R.string.unlock)
    fun ask() { (ctx as? FragmentActivity)?.let { a -> BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = onUnlock() }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText("Use PIN").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK).build()) } }
    LaunchedEffect(Unit) { if (bio) ask() }
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait-- } }
    fun submit() { val t = pin; scope.launch { if (withContext(Dispatchers.Default) { Pin.check(t, p.pin) }) onUnlock() else { fails++; wrong = true; pin = ""; haptic.performHapticFeedback(HapticFeedbackType.Reject); if (fails >= 5) wait = minOf(30 * (fails - 4), 300) } } }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(104.dp).clip(CircleShape).background(F.c.hero).engraved(11, androidx.compose.ui.graphics.Color.White, .26f, .5f, .5f, .56f), Alignment.Center) { Icon(painterResource(R.drawable.ic_stat), null, Modifier.size(46.dp), tint = F.c.spark) }; Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.enter_pin), style = F.t.titleLarge)
            Spacer(Modifier.height(18.dp)); Row(Modifier.height(16.dp).semantics { contentDescription = "${pin.length} digits entered" }, Arrangement.spacedBy(12.dp)) { repeat(maxOf(4, pin.length)) { Box(Modifier.size(13.dp).clip(CircleShape).background(if (it < pin.length) F.c.accent else F.c.line)) } }
            Spacer(Modifier.height(12.dp)); Text(if (wait > 0) "Too many tries. Wait $wait seconds." else if (wrong) stringResource(R.string.wrong_pin) else " ", color = F.c.expense, style = F.t.bodyMedium)
        }
        Column(Modifier.widthIn(max = 360.dp)) {
            listOf("123", "456", "789").forEach { r -> Row { r.forEach { c -> Key(c.toString(), Modifier.weight(1f)) { if (wait == 0 && pin.length < 8) { pin += c; wrong = false } } } } }
            Row(verticalAlignment = Alignment.CenterVertically) { if (bio) IconKey(Icons.Rounded.Fingerprint, "Use fingerprint or face", Modifier.weight(1f)) { ask() } else Spacer(Modifier.weight(1f)); Key("0", Modifier.weight(1f)) { if (wait == 0 && pin.length < 8) { pin += "0"; wrong = false } }; IconKey(Icons.AutoMirrored.Rounded.Backspace, "Delete digit", Modifier.weight(1f)) { pin = pin.dropLast(1) } }
            Spacer(Modifier.height(12.dp)); Primary(title, Modifier.fillMaxWidth(), pin.length >= 4 && wait == 0) { submit() }
        }
    }
}
@Composable fun Key(t: String, m: Modifier = Modifier, h: Int = 60, onClick: () -> Unit) { val hap = LocalHapticFeedback.current; Box(m.height(h.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { hap.performHapticFeedback(HapticFeedbackType.KeyboardTap); onClick() }, Alignment.Center) { Text(t, style = F.t.headlineMedium, color = F.c.ink) } }
@Composable fun IconKey(v: ImageVector, d: String, m: Modifier = Modifier, h: Int = 60, onClick: () -> Unit) { val hap = LocalHapticFeedback.current; Box(m.height(h.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { hap.performHapticFeedback(HapticFeedbackType.KeyboardTap); onClick() }, Alignment.Center) { Icon(v, d, Modifier.size(25.dp), tint = F.c.ink) } }

// ---------------------------------------------------------------- first run

@Composable
fun Onboarding(vm: FinoraVm) {
    var base by rememberSaveable { mutableStateOf("NPR") }; var name by rememberSaveable { mutableStateOf("Cash") }; var type by rememberSaveable { mutableStateOf(AccountType.CASH) }; var bal by remember { mutableStateOf<Long?>(null) }
    var pickC by remember { mutableStateOf(false) }; var pickT by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Hero(seed = 11) { Icon(painterResource(R.drawable.ic_stat), null, Modifier.size(48.dp), tint = F.c.spark); Spacer(Modifier.height(44.dp)); Text("Know where your money is.", style = F.t.displaySmall, color = androidx.compose.ui.graphics.Color.White); Spacer(Modifier.height(8.dp)); Text("Finora keeps everything on this phone, in an encrypted database. No account or internet needed.", style = F.t.bodyMedium, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .88f)) }
        PickField("Main currency", "$base, ${com.nitincreates.finora.core.Currencies.displayName(base)}") { pickC = true }
        Text("Your first account", Modifier.padding(top = 10.dp), style = F.t.titleMedium)
        PickField("Type", type.label) { pickT = true }; Field("Name", name) { name = it }
        MoneyField(if (type.liability) "Amount you owe now" else "Money in it now", bal, base) { bal = it }
        Spacer(Modifier.height(6.dp))
        Primary(if (busy) "Setting up" else "Start using Finora", Modifier.fillMaxWidth(), name.isNotBlank() && !busy) { busy = true; vm.act { try { vm.repo.seed(); vm.repo.saveAccount(Account(name = name.trim(), type = type, currency = base, opening = (bal ?: 0L) * if (type.liability) -1 else 1, openingDate = LocalDate.now(), icon = accountIcon(type), color = 0)); vm.settings.update { it.copy(onboarded = true, base = base) } } finally { busy = false } } }
        Text("Moving from another phone? Start here, then restore from More, Backup.", Modifier.fillMaxWidth(), style = F.t.bodySmall, color = F.c.muted, textAlign = TextAlign.Center)
    }
    if (pickC) CurrencyPicker({ pickC = false }, base) { base = it; bal = null }
    if (pickT) Picker("Account type", AccountType.entries.map { Option(it, it.label, null, accountIcon(it)) }, { pickT = false }, type) { if (name == type.label || name == "Cash") name = it.label; type = it }
}

fun accountIcon(t: AccountType) = when (t) { AccountType.CASH -> "cash"; AccountType.CREDIT_CARD, AccountType.DEBIT_CARD -> "card"; AccountType.WALLET, AccountType.ESEWA, AccountType.KHALTI, AccountType.PAYPAL -> "phone"; AccountType.INVESTMENT, AccountType.CRYPTO -> "chart"; AccountType.LOAN -> "percent"; AccountType.MORTGAGE -> "home"; AccountType.CUSTOM -> "wallet"; else -> "bank" }
