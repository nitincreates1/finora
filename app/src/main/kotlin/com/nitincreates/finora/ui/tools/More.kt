package com.nitincreates.finora.ui.tools

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.LocaleListCompat
import com.nitincreates.finora.BuildConfig
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.services.BackupManager
import com.nitincreates.finora.ui.*
import com.nitincreates.finora.ui.kit.*
import com.nitincreates.finora.ui.tx.TxLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

@Composable
fun MoreScreen() {
    val go = LocalGo.current; val vm = LocalVm.current; val inbox by vm.db.catalog().inbox().asState(emptyList())
    Screen(stringResource(R.string.more), back = false) {
        item { NavLine(stringResource(R.string.creator), "Brand deals, invoices and earnings", Icons.Rounded.Star, hue(4)) { go("creator") } }
        item { NavLine(stringResource(R.string.reports), "Charts, comparisons and exports", Icons.Rounded.QueryStats, hue(0)) { go("reports") } }
        item { NavLine(stringResource(R.string.assistant), "Add or ask in a sentence", Icons.Rounded.AutoAwesome, hue(6)) { go("assistant") } }
        item { NavLine(stringResource(R.string.accounts), null, Icons.Rounded.AccountBalanceWallet, hue(2)) { go("accounts") } }
        item { NavLine(stringResource(R.string.investments), null, Icons.AutoMirrored.Rounded.ShowChart, hue(8)) { go("invest") } }
        item { Section("Add in bulk") }
        item { NavLine(stringResource(R.string.import_file), "CSV, Excel, OFX, QIF", Icons.Rounded.UploadFile, hue(2)) { go("import") } }
        item { NavLine("Payments to confirm", "Read from notifications you allow", Icons.Rounded.Inbox, hue(3), inbox.size) { go("inbox") } }
        item { NavLine("Templates", "One tap for things you often add", Icons.Rounded.Bookmark, hue(5)) { go("templates") } }
        item { Section("Tools") }
        item { NavLine("Check my records", "Possible duplicates and unusual spending", Icons.Rounded.FactCheck, hue(7)) { go("review") } }
        item { NavLine(stringResource(R.string.converter), null, Icons.Rounded.CurrencyExchange, hue(0)) { go("converter") } }
        item { NavLine(stringResource(R.string.groups), "Who owes whom", Icons.Rounded.Groups, hue(5)) { go("groups") } }
        item { NavLine(stringResource(R.string.shopping), null, Icons.Rounded.ShoppingCart, hue(1)) { go("shopping") } }
        item { NavLine("Warranties and receipts", null, Icons.Rounded.VerifiedUser, hue(6)) { go("warranties") } }
        item { Section("Set up") }
        item { NavLine(stringResource(R.string.categories), null, Icons.Rounded.Category, hue(9)) { go("categories") } }
        item { NavLine(stringResource(R.string.rules), null, Icons.AutoMirrored.Rounded.Rule, hue(9)) { go("rules") } }
        item { NavLine(stringResource(R.string.backup), null, Icons.Rounded.Backup, hue(9)) { go("backup") } }
        item { NavLine(stringResource(R.string.settings), "Look, language, security", Icons.Rounded.Settings, hue(9)) { go("settings") } }
    }
}

// ---------------------------------------------------------------- settings

@Composable
fun SettingsScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val ctx = LocalContext.current; var pick by remember { mutableStateOf("") }; var wipe by remember { mutableStateOf(false) }; var base by remember { mutableStateOf<String?>(null) }
    fun set(f: (Prefs) -> Prefs) { vm.act { vm.settings.update(f) } }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) vm.say("Notifications are blocked in Android settings. Reminders still appear inside Finora.") }
    val listener = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    val langs = listOf("" to "Same as phone", "en" to "English", "hi" to "हिन्दी", "ne" to "नेपाली"); val lang = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')
    val icons = listOf("IconEmerald" to "Emerald", "IconMidnight" to "Midnight", "IconPaper" to "Paper")
    Screen(stringResource(R.string.settings)) {
        item { Section("Look"); Segmented(ThemeMode.entries.map { it to it.label }, p.theme) { t -> set { it.copy(theme = t) } }; Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Accent.entries.forEach { a -> Chip(a.label, p.accent == a, tint = palette(F.c.dark, a).accent) { set { it.copy(accent = a) } } } }; Spacer(Modifier.height(10.dp)); PickField("App icon", icons.firstOrNull { ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx.packageName, "com.nitincreates.finora.${it.first}")) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }?.second ?: "Emerald") { pick = "icon" }; Spacer(Modifier.height(10.dp)); PickField("Language", langs.firstOrNull { it.first == lang }?.second ?: "Same as phone") { pick = "lang" }; Note("Main screens are translated into Hindi and Nepali. Detailed screens are in English.") }
        item { Section("Money and dates"); Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { PickField("Main currency", "${p.base}, ${Currencies.displayName(p.base)}") { pick = "base" }; PickField("Number style", if (p.grouping == Grouping.INDIAN) "12,34,567 (lakh, crore)" else "1,234,567 (thousand, million)") { pick = "group" }; PickField("Date style", p.date(LocalDate.now())) { pick = "date" }; PickField("Week starts on", p.weekStart.name.lowercase().replaceFirstChar(Char::uppercase)) { pick = "week" }; PickField("Financial year starts in", Month.of(p.fyStart).name.lowercase().replaceFirstChar(Char::uppercase)) { pick = "fy" } }
            Toggle("Update exchange rates", "Twice a day when online. Sends no personal data", p.autoRates) { v -> set { it.copy(autoRates = v) } } }
        item { Section("Reminders"); Toggle("Bills, budgets and brand payments", null, p.alerts) { v -> set { it.copy(alerts = v) }; if (v && Build.VERSION.SDK_INT >= 33) allow.launch(Manifest.permission.POST_NOTIFICATIONS) } }
        item { Section("Privacy and security"); NavLine("App lock", if (p.locked) "On" else "Off", Icons.Rounded.Lock) { go("security") }; Toggle("Hide balances", "Amounts show as dots until you turn this off", p.hideBalances) { v -> set { it.copy(hideBalances = v) } }; Toggle("Block screenshots", "Also stops screen recording", p.blockScreenshots) { v -> set { it.copy(blockScreenshots = v) } }
            Line("Read payment notifications", if (!listener) "Off. Turn it on in Android settings, then choose apps" else if (p.notifApps.isEmpty()) "Allowed, but no apps chosen" else "${p.notifApps.size} app${if (p.notifApps.size > 1) "s" else ""} chosen", { BadgeV(Icons.Rounded.NotificationsActive, F.c.info, 40.dp) }, onClick = { if (listener) pick = "apps" else runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }); Note("Only apps you choose are read, on this phone. Security codes are ignored and nothing is saved until you confirm it.") }
        item { Section("Business"); NavLine("Business profile", p.bizName.ifBlank { "Used on your invoices" }, Icons.Rounded.Badge) { go("business") } }
        item { Section("Your data"); NavLine(stringResource(R.string.backup), if (p.lastBackup > 0) "Last backup ${p.date(Instant.ofEpochMilli(p.lastBackup).atZone(ZoneId.systemDefault()).toLocalDate())}" else "No backup yet", Icons.Rounded.Backup) { go("backup") }; Spacer(Modifier.height(8.dp)); Secondary("Erase everything", Modifier.fillMaxWidth(), true) { wipe = true }; Note("Finora ${BuildConfig.VERSION_NAME}. No ads or trackers. Exchange rates by ExchangeRate-API, crypto prices by CoinGecko.") }
    }
    fun <T> done(f: (Prefs, T) -> Prefs): (T) -> Unit = { v -> set { f(it, v) } }
    when (pick) {
        "lang" -> Picker("Language", langs.map { Option(it.first, it.second) }, { pick = "" }, lang) { AppCompatDelegate.setApplicationLocales(if (it.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(it)) }
        "icon" -> Picker("App icon", icons.map { Option(it.first, it.second) }, { pick = "" }) { sel -> icons.forEach { (n, _) -> ctx.packageManager.setComponentEnabledSetting(ComponentName(ctx.packageName, "com.nitincreates.finora.$n"), if (n == sel) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) }; vm.say("Your home screen may take a moment to update.") }
        "group" -> Picker("Number style", listOf(Option(Grouping.INDIAN, "12,34,567"), Option(Grouping.INTERNATIONAL, "1,234,567")), { pick = "" }, p.grouping, onPick = done { a, v -> a.copy(grouping = v) })
        "date" -> Picker("Date style", listOf("d MMM yyyy", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy-MM-dd").map { Option(it, p.copy(datePattern = it).date(LocalDate.now())) }, { pick = "" }, p.datePattern, onPick = done { a, v -> a.copy(datePattern = v) })
        "week" -> Picker("Week starts on", listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.SATURDAY).map { Option(it, it.name.lowercase().replaceFirstChar(Char::uppercase)) }, { pick = "" }, p.weekStart, onPick = done { a, v -> a.copy(weekStart = v) })
        "fy" -> Picker("Financial year starts in", Month.entries.map { Option(it.value, it.name.lowercase().replaceFirstChar(Char::uppercase)) }, { pick = "" }, p.fyStart, false, done { a, v -> a.copy(fyStart = v) })
        "base" -> CurrencyPicker({ pick = "" }, p.base) { if (it != p.base) base = it }
        "apps" -> { val apps by produceState(emptyList<Option<String>>()) { value = withContext(Dispatchers.IO) { ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName to it.loadLabel(ctx.packageManager).toString() }.distinct().filter { it.first != ctx.packageName }.sortedBy { it.second.lowercase() }.map { Option(it.first, it.second) } } }; var q by remember { mutableStateOf("") }
            Sheet("Apps to read", { pick = "" }) { Note("Choose only your bank and wallet apps."); Field("Search", q, caps = false) { q = it }; apps.filter { it.title.contains(q, true) }.sortedByDescending { it.value in p.notifApps }.take(60).forEach { o -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Checkbox(o.value in p.notifApps, { on -> set { it.copy(notifApps = if (on) it.notifApps + o.value else it.notifApps - o.value) } }); Text(o.title, style = F.t.bodyLarge) } } } }
    }
    base?.let { b -> Confirm("Use $b as your main currency?", "Reports are recalculated using the rate on each transaction's date. Original amounts never change.", "Change", { base = null }, false) { vm.act("Main currency is now $b") { vm.repo.changeBase(b) } } }
    if (wipe) { var t by remember { mutableStateOf("") }; Sheet("Erase everything", { wipe = false }) { Note("All accounts, transactions, deals and attachments on this phone are deleted. Backups you saved elsewhere are not touched. This can't be undone."); Field("Type ERASE to continue", t, caps = false) { t = it }; Secondary("Erase everything", Modifier.fillMaxWidth(), true) { if (t.trim() == "ERASE") vm.act { vm.backup.eraseEverything() } else vm.say("Type ERASE in capital letters.") } } }
}

@Composable
fun SecurityScreen() {
    val vm = LocalVm.current; val p = LocalPrefs.current; val ctx = LocalContext.current; var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var editing by remember { mutableStateOf(!p.locked) }; val bio = BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
    Screen("App lock") { item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (editing) { Text(if (p.locked) "Choose a new PIN" else "Protect Finora with a PIN", style = F.t.headlineSmall); Note("4 to 8 digits. If you forget it, the only way back in is to clear the app and restore a backup."); listOf(a to { s: String -> a = s }, b to { s: String -> b = s }).forEachIndexed { i, (v, f) -> OutlinedTextField(v, { f(it.filter(Char::isDigit).take(8)) }, Modifier.fillMaxWidth(), label = { Text(if (i == 0) "PIN" else "Repeat PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), shape = RoundedCornerShape(14.dp), isError = i == 1 && b.isNotEmpty() && !a.startsWith(b)) }
            Primary("Save PIN", Modifier.fillMaxWidth(), a.length >= 4 && a == b) { vm.act("App lock is on", { editing = false; a = ""; b = "" }) { val h = withContext(Dispatchers.Default) { Pin.hash(a) }; vm.settings.update { it.copy(pin = h) } } } }
        else { Toggle("App lock", null, true) { vm.act("App lock is off", { editing = true }) { vm.settings.update { it.copy(pin = "", biometric = false) } } }; Toggle("Fingerprint or face", when (bio) { BiometricManager.BIOMETRIC_SUCCESS -> null; BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Add a fingerprint or face in Android settings first"; else -> "Not available on this phone" }, p.biometric, bio == BiometricManager.BIOMETRIC_SUCCESS) { v -> vm.act { vm.settings.update { it.copy(biometric = v) } } }; Text("Lock after leaving the app", style = F.t.titleSmall); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0 to "Right away", 30 to "30 sec", 300 to "5 min").forEach { (s, l) -> Chip(l, p.lockAfterSec == s) { vm.act { vm.settings.update { it.copy(lockAfterSec = s) } } } } }; Secondary("Change PIN", Modifier.fillMaxWidth()) { editing = true } }
    } } }
}

@Composable
fun BusinessProfile() {
    val vm = LocalVm.current; val back = LocalBack.current; val p = LocalPrefs.current; var x by remember { mutableStateOf(p) }
    Screen("Business profile", bottom = { Primary("Save", Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp, 10.dp)) { vm.act("Saved", back) { vm.settings.update { it.copy(bizName = x.bizName.trim(), bizAddress = x.bizAddress.trim(), bizEmail = x.bizEmail.trim(), bizPayment = x.bizPayment.trim(), invoicePrefix = x.invoicePrefix.trim()) } } } }) { item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Note("Shown on the invoices you create."); Field("Name on invoices", x.bizName) { x = x.copy(bizName = it) }; Field("Address", x.bizAddress, lines = 2) { x = x.copy(bizAddress = it) }; Field("Email", x.bizEmail, caps = false) { x = x.copy(bizEmail = it) }; Field("How brands should pay you", x.bizPayment, lines = 4, hint = "Bank details, PayPal or Payoneer email") { x = x.copy(bizPayment = it) }; Field("Invoice number starts with", x.invoicePrefix, caps = false, hint = "Gives ${x.invoicePrefix.ifBlank { "INV" }}-${LocalDate.now().year}-001") { x = x.copy(invoicePrefix = it) } } } }
}

// ---------------------------------------------------------------- backup

@Composable
fun BackupScreen() {
    val vm = LocalVm.current; val p = LocalPrefs.current; val ctx = LocalContext.current; var pw by remember { mutableStateOf("") }; var pw2 by remember { mutableStateOf("") }; var sheet by remember { mutableStateOf("") }; var data by remember { mutableStateOf<ByteArray?>(null) }; var info by remember { mutableStateOf<BackupManager.Summary?>(null) }; var busy by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> if (u == null) busy = false else vm.act { try { val b = vm.backup.create(pw.toCharArray()); withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(b) }; val back = ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }; vm.backup.verify(back, pw.toCharArray()) }.let { vm.say("Backup saved and checked: ${it.transactions} transactions") }; vm.settings.update { it.copy(lastBackup = System.currentTimeMillis()) }; pw = ""; pw2 = "" } finally { busy = false } } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.act { data = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() } }; pw = ""; info = null; sheet = "restore" } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) vm.act { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); val s = Vault.sealText(pw); vm.settings.update { it.copy(backupFolder = u.toString(), backupSecret = s) }; pw = ""; pw2 = ""; vm.say(if (vm.backup.scheduled()) "Automatic backup is on. The first one is saved." else "The folder couldn't be used. Choose another.") } }
    @Composable fun pass(v: String, l: String, f: (String) -> Unit) = OutlinedTextField(v, f, Modifier.fillMaxWidth(), label = { Text(l) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp))
    Screen(stringResource(R.string.backup)) {
        item { Text("Keep a copy somewhere safe", style = F.t.headlineSmall); Note("Everything goes into one encrypted file: transactions, accounts, deals, goals, budgets, attachments and settings. Without the password nobody can open it, including you."); Spacer(Modifier.height(14.dp)); Primary(if (busy) "Saving" else "Save a backup", Modifier.fillMaxWidth(), !busy) { sheet = "save" }; Note("You choose the place: this phone, an SD card, or Google Drive if its app is installed."); Spacer(Modifier.height(8.dp)); Secondary("Restore a backup", Modifier.fillMaxWidth()) { open.launch(arrayOf("*/*")) }; Note(if (p.lastBackup > 0) "Last backup: ${p.date(Instant.ofEpochMilli(p.lastBackup).atZone(ZoneId.systemDefault()).toLocalDate())}" else "You have no backup yet. If you lose this phone, your data goes with it.", if (p.lastBackup > 0) F.c.muted else F.c.warn) }
        item { Section("Automatic backup"); Toggle("Back up every day", if (p.backupFolder.isNotEmpty()) "On. Keeps the newest seven" else "Saves to a folder you choose", p.backupFolder.isNotEmpty()) { if (it) sheet = "auto" else vm.act("Automatic backup is off") { vm.settings.update { x -> x.copy(backupFolder = "", backupSecret = "") } } } }
        item { Section("Export without a password"); Note("For spreadsheets and PDF reports, open Reports and tap the share button.") }
    }
    when (sheet) {
        "save", "auto" -> Sheet(if (sheet == "save") "Choose a password" else "Password for automatic backups", { sheet = "" }) { Note("At least 8 characters. Write it down: it can't be recovered."); pass(pw, "Password") { pw = it }; pass(pw2, "Repeat password") { pw2 = it }; val auto = sheet == "auto"; Primary(if (auto) "Choose a folder" else "Choose where to save", Modifier.fillMaxWidth(), pw.length >= BackupCrypto.MIN_PASSWORD && pw == pw2) { sheet = ""; if (auto) folder.launch(null) else { busy = true; save.launch("Finora ${LocalDate.now()}.finora") } } }
        "restore" -> Sheet("Restore a backup", { sheet = ""; data = null; info = null }) { val i = info; if (i == null) { pass(pw, "Backup password") { pw = it }; Primary("Check this backup", Modifier.fillMaxWidth(), pw.isNotEmpty()) { vm.act { info = vm.backup.verify(data!!, pw.toCharArray()) } } } else { Panel { KV("Made on", p.date(Instant.ofEpochMilli(i.created).atZone(ZoneId.systemDefault()).toLocalDate())); KV("Transactions", "${i.transactions}"); KV("Accounts", "${i.accounts}"); KV("Attachments", "${i.attachments}") }; Note("This replaces everything in Finora now. If anything fails, your current data stays as it is.", F.c.warn); Primary("Replace my data", Modifier.fillMaxWidth()) { vm.act("Backup restored", { sheet = ""; data = null; info = null; pw = "" }) { vm.backup.restore(data!!, pw.toCharArray()) } } } }
    }
}

// ---------------------------------------------------------------- everyday tools

@Composable
fun NoticesScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val n by vm.db.catalog().notices().asState(emptyList()); LaunchedEffect(n.size) { vm.db.catalog().readAll() }
    Screen(stringResource(R.string.notifications), actions = { if (n.isNotEmpty()) TextButton({ vm.act { vm.db.catalog().clearNotices() } }) { Text("Clear", color = F.c.accent) } }) { if (n.isEmpty()) item { Empty(Icons.Rounded.NotificationsNone, "All quiet", "Bills, budget warnings and late brand payments show up here.") }; items(n, key = { it.id }) { x -> Line(x.title, if (p.hideBalances) null else x.body, { BadgeV(when (x.kind) { "budget" -> Icons.Rounded.DonutLarge; "deal" -> Icons.Rounded.Star; "card", "debt" -> Icons.Rounded.CreditCard; "warranty" -> Icons.Rounded.VerifiedUser; else -> Icons.Rounded.Event }, F.c.info) }, onClick = { if (x.route.isNotBlank()) go(x.route) }) { Text(p.date(Instant.ofEpochMilli(x.at).atZone(ZoneId.systemDefault()).toLocalDate()), style = F.t.bodySmall, color = F.c.muted) } } }
}

@Composable
fun InboxScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val l by vm.db.catalog().inbox().asState(emptyList()); val acc by vm.accounts.asState()
    Screen("Payments to confirm") { if (l.isEmpty()) item { Empty(Icons.Rounded.Inbox, "Nothing to confirm", "Turn on payment notifications in Settings and choose your bank or wallet app. Payments wait here until you approve them.", "Open settings") { go("settings") } }
        items(l, key = { it.id }) { x -> Line(x.merchant.ifBlank { x.app }, "${x.app}, ${p.date(x.date)}", { BadgeV(if (x.type == TxType.INCOME) Icons.Rounded.South else Icons.Rounded.North, if (x.type == TxType.INCOME) F.c.income else F.c.expense) }) { Text("${x.currency ?: ""} ${x.amount.toPlainString()}".trim(), style = F.t.titleSmall) }; Row(Modifier.padding(start = 56.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) { Chip("Review and add", true) { val a = acc.firstOrNull { !it.account.archived && (it.account.name.contains(x.app, true) || x.app.contains(it.account.name, true)) } ?: acc.firstOrNull { !it.account.archived && (x.currency == null || it.account.currency == x.currency) } ?: acc.firstOrNull(); if (a != null) { val c = x.currency ?: a.account.currency; vm.pendingDraft.value = TxDraft(type = x.type, date = x.date, accountId = a.account.id, amount = MoneyMath.toMinor(x.amount, c), currency = c, merchant = x.merchant); vm.act { vm.db.catalog().delete(x) }; go("add") } }; Chip("Ignore", false) { vm.act { vm.db.catalog().delete(x) } } } } }
}

@Composable
fun TemplatesScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val l by vm.db.catalog().templates().asState(emptyList()); val c by vm.categories.asState(); val acc by vm.accounts.asState()
    Screen("Templates") { if (l.isEmpty()) item { Empty(Icons.Rounded.Bookmark, "No templates yet", "While adding a transaction, open More details and tap Save as a template.") }; items(l, key = { it.id }) { t -> val a = acc.firstOrNull { it.account.id == t.accountId }?.account; val k = c.firstOrNull { it.id == t.categoryId }; Line(t.name, listOfNotNull(k?.name, a?.name).joinToString(", "), { Badge(k?.icon ?: "tag", k?.color ?: 9) }, onClick = { if (a == null) vm.say("The account for this template is gone.") else { val d = TxDraft(type = t.type, date = LocalDate.now(), accountId = a.id, toAccountId = t.toAccountId, amount = t.amount ?: 0, currency = a.currency, categoryId = t.categoryId, merchant = t.merchant, description = t.description, tags = unpackList(t.tags)); if (t.amount != null) vm.act("${t.name} added") { vm.repo.save(d); vm.db.catalog().save(t.copy(uses = t.uses + 1)) } else { vm.pendingDraft.value = d.copy(amount = 1); go("add") } } }) { Row(verticalAlignment = Alignment.CenterVertically) { if (t.amount != null && a != null) Amount(t.amount, a.currency); IconButton({ vm.act("Template removed") { vm.db.catalog().delete(t) } }) { Icon(Icons.Rounded.Close, "Remove ${t.name}", tint = F.c.muted) } } } } }
}

@Composable
fun WarrantiesScreen() { val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val w by vm.db.tx().warranties().asState(emptyList()); val rec by remember { vm.db.tx().search(TxFilter(withReceipt = true).query(200)) }.asState(emptyList()); val today = LocalDate.now()
    Screen("Warranties and receipts") { if (w.isEmpty() && rec.isEmpty()) item { Empty(Icons.Rounded.VerifiedUser, "Keep proof of purchase", "Attach a receipt or set a warranty date under More details when adding an expense.") }; if (w.isNotEmpty()) item { Section("Warranties") }; items(w, key = { "w${it.id}" }) { t -> val left = t.warrantyUntil!!.toEpochDay() - today.toEpochDay(); Line(t.title, if (left < 0) "Ended ${p.date(t.warrantyUntil)}" else "Until ${p.date(t.warrantyUntil)}, $left days left", { BadgeV(Icons.Rounded.VerifiedUser, if (left < 0) F.c.muted else if (left < 30) F.c.warn else F.c.accent) }, onClick = { go("tx/${t.id}") }) { Amount(t.amount, t.currency) } }; if (rec.isNotEmpty()) item { Section("Receipts") }; items(rec, key = { it.id }) { TxLine(it) { go("tx/${it.id}") } } } }

@Composable
fun ReviewScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val cats by vm.categories.asState(); val n by vm.db.tx().count().asState(0); val today = LocalDate.now(); val all by produceState<List<Tx>?>(null, n) { value = vm.db.tx().between(today.minusDays(180), today) }; val t = all.orEmpty(); val by = t.associateBy { it.id }
    val dup = remember(t) { Detection.duplicates(t.filter { !it.managed && it.scheduleId == null && it.type in setOf(TxType.EXPENSE, TxType.INCOME) }.map { TxLite(it.id, it.date, it.amount, it.merchant, it.accountId, it.categoryId, it.type) }) }; val odd = remember(t) { t.filter { it.type == TxType.EXPENSE && it.categoryId != null && it.flowBase > 0 }.groupBy { it.categoryId }.values.flatMap { g -> g.filter { x -> x.date.isAfter(today.minusDays(45)) && Detection.unusual(g.filter { it.id != x.id }.map { it.baseAmount }, x.baseAmount) } }.sortedByDescending { it.baseAmount } }
    val month = remember(t) { Reports.summary(t.filter { it.date in DateRange.month(today) && it.flowBase != 0L }.map { LedgerLine(it.id, it.date, it.flow, it.flowBase, it.categoryId) }) }; val none = t.count { it.categoryId == null && it.type.flow != Flow.NEUTRAL && it.date in DateRange.month(today) }
    Screen("Check my records") {
        item { Section("This month in short"); Panel { if (p.hideBalances) Note("Balances are hidden.") else { val top = Reports.byCategory(t.filter { it.date in DateRange.month(today) && it.flowBase != 0L }.map { LedgerLine(it.id, it.date, it.flow, it.flowBase, it.categoryId) }, Flow.EXPENSE).firstOrNull(); Text("You earned ${p.money.format(month.income, p.base, true)} and spent ${p.money.format(month.expense, p.base, true)}" + (top?.takeIf { it.second > 0 }?.let { ", most of it on ${cats.firstOrNull { c -> c.id == it.first }?.name?.lowercase() ?: "uncategorised things"} (${p.money.format(it.second, p.base, true)})" } ?: "") + ".", style = F.t.bodyLarge); if (none > 0) Note("$none transaction${if (none > 1) "s have" else " has"} no category.") } } }
        item { Section("Possible duplicates"); if (all != null && dup.isEmpty()) Note("None in the last six months.") }; items(dup.size) { i -> val (a, b) = dup[i]; Panel(Modifier.padding(vertical = 6.dp)) { listOf(a, b).forEach { x -> by[x.id]?.let { TxLine(it) { go("tx/${it.id}") } } }; Secondary("Delete the second one", Modifier.fillMaxWidth(), true) { vm.delete(listOf(b.id)) } } }
        item { Section("Much higher than usual"); Note(if (odd.isEmpty()) "Nothing stands out in the last 45 days." else "At least three times what you normally spend in that category.") }; items(odd, key = { it.id }) { TxLine(it) { go("tx/${it.id}") } }
    }
}

@Composable
fun ShoppingScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val all by vm.db.catalog().shopping().asState(emptyList()); val lists = all.map { it.list }.distinct().ifEmpty { listOf("Groceries") }; var cur by remember { mutableStateOf<String?>(null) }; val list = cur ?: lists.first(); val l = all.filter { it.list == list }; var name by remember { mutableStateOf("") }; var qty by remember { mutableStateOf("") }; var price by remember { mutableStateOf<Long?>(null) }; var gen by remember { mutableIntStateOf(0) }; var new by remember { mutableStateOf(false) }; val total = l.filter { it.done }.sumOf { it.price ?: 0 }
    Screen(stringResource(R.string.shopping)) {
        item { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { (lists + list).distinct().forEach { n -> Chip(n, n == list) { cur = n } }; Chip("New list", false, Icons.Rounded.Add) { new = true } }; Spacer(Modifier.height(12.dp)); Field("Item", name) { name = it }; Spacer(Modifier.height(8.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field("How much", qty, Modifier.weight(1f)) { qty = it }; key(gen) { MoneyField("Price", price, p.base, Modifier.weight(1f)) { price = it } } }; Spacer(Modifier.height(8.dp)); Primary("Add to $list", Modifier.fillMaxWidth(), name.isNotBlank()) { vm.act { vm.db.catalog().save(ShopItem(0, list, name.trim(), qty.trim(), price)); name = ""; qty = ""; price = null; gen++ } }; Spacer(Modifier.height(12.dp)) }
        items(l, key = { it.id }) { x -> Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(x.done, { v -> vm.act { vm.db.catalog().save(x.copy(done = v)) } }); Column(Modifier.weight(1f)) { Text(x.name, style = F.t.bodyLarge, color = if (x.done) F.c.muted else F.c.ink, textDecoration = if (x.done) TextDecoration.LineThrough else null); if (x.quantity.isNotBlank()) Text(x.quantity, style = F.t.bodySmall, color = F.c.muted) }; x.price?.let { Text(p.money.format(it, p.base, true), style = F.t.bodyMedium) }; IconButton({ vm.act { vm.db.catalog().delete(x) } }) { Icon(Icons.Rounded.Close, "Remove ${x.name}", tint = F.c.muted) } } }
        if (total > 0) item { Spacer(Modifier.height(12.dp)); KV("Ticked items", p.money.format(total, p.base), true); Primary("Record as an expense", Modifier.fillMaxWidth()) { val a = vm.accounts.value.firstOrNull { !it.account.archived && it.account.currency == p.base } ?: vm.accounts.value.firstOrNull(); if (a != null) { vm.pendingDraft.value = TxDraft(date = LocalDate.now(), accountId = a.account.id, amount = total, currency = p.base, description = list, notes = l.filter { it.done }.joinToString { it.name }, categoryId = vm.categories.value.firstOrNull { it.name == "Groceries" }?.id); go("add") } } }
    }
    if (new) { var n by remember { mutableStateOf("") }; Sheet("New list", { new = false }) { Field("Name", n) { n = it }; Primary("Create", Modifier.fillMaxWidth(), n.isNotBlank()) { cur = n.trim(); new = false } } }
}

@Composable
fun GroupsScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val g by vm.db.business().groups().asState(emptyList()); val m by vm.db.business().members().asState(emptyList()); val e by vm.db.business().groupExpenses().asState(emptyList()); var add by remember { mutableStateOf(false) }
    Screen(stringResource(R.string.groups), fab = { if (g.isNotEmpty()) Fab("New group") { add = true } }) { if (g.isEmpty()) item { Empty(Icons.Rounded.Groups, "Share costs fairly", "Add a trip or flat, enter who paid, and see the fewest payments that settle everything.", "Create a group") { add = true } }; items(g, key = { it.id }) { x -> val ms = m.filter { it.groupId == x.id }; Line(x.name, ms.joinToString { it.name }, { BadgeV(Icons.Rounded.Groups, hue(x.id.toInt())) }, onClick = { go("group/${x.id}") }) { Text(p.money.format(e.filter { it.groupId == x.id && !it.settlement }.sumOf { it.amount }, x.currency, true), style = F.t.titleSmall) } } }
    if (add) { var n by remember { mutableStateOf("") }; var who by remember { mutableStateOf("") }; var c by remember { mutableStateOf(p.base) }; var pk by remember { mutableStateOf(false) }; val names = who.split(",").map(String::trim).filter(String::isNotEmpty).distinct(); Sheet("New group", { add = false }) { Field("Name", n) { n = it }; Field("Friends", who, hint = "Separate names with commas. You are added automatically.") { who = it }; PickField("Currency", c) { pk = true }; Primary("Create", Modifier.fillMaxWidth(), n.isNotBlank() && names.isNotEmpty()) { vm.act(done = { add = false }) { val id = vm.db.business().add(GroupRow(0, n.trim(), c)); vm.db.business().addMembers((listOf("You") + names.filter { !it.equals("you", true) }).map { GroupMember(0, id, it) }) } } }; if (pk) CurrencyPicker({ pk = false }, c) { c = it } }
}

@Composable
fun GroupScreen(id: Long) {
    val vm = LocalVm.current; val go = LocalGo.current; val back = LocalBack.current; val p = LocalPrefs.current; val g = vm.db.business().groups().asState(emptyList()).value.firstOrNull { it.id == id } ?: return; val m = vm.db.business().members().asState(emptyList()).value.filter { it.groupId == id }; val e = vm.db.business().groupExpenses().asState(emptyList()).value.filter { it.groupId == id }; if (m.isEmpty()) return; val nm = m.associate { it.id to it.name }; val bal = GroupSplit.balances(m.map { it.id }, e.map { Triple(it.payerId, it.amount, it.shareMap()) }); val settle = GroupSplit.settle(bal); var add by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }; val me = m.firstOrNull { it.name == "You" }?.id
    Screen(g.name, actions = { IconButton({ del = true }) { Icon(Icons.Rounded.Delete, "Delete group") } }, fab = { Fab("Add a cost") { add = true } }) {
        item { Section("To settle up"); if (settle.isEmpty()) Note(if (e.isEmpty()) "Add the first shared cost." else "Everyone is even.") }; items(settle.size) { i -> val s = settle[i]; Line("${nm[s.from]} ${if (s.from == me) "pay" else "pays"} ${nm[s.to]}", null, { BadgeV(Icons.Rounded.SwapHoriz, F.c.info) }) { Text(p.money.format(s.amount, g.currency), style = F.t.titleSmall); TextButton({ vm.act("Settled") { vm.db.business().add(GroupExpense(0, id, s.from, "Settlement", s.amount, LocalDate.now(), packList(listOf("${s.to}:${s.amount}")), true)) } }) { Text("Mark paid", color = F.c.accent) } } }
        item { Section("Costs") }; items(e, key = { it.id }) { x -> Line(x.title, "${nm[x.payerId]} paid, ${p.date(x.date)}", { BadgeV(if (x.settlement) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ReceiptLong, if (x.settlement) F.c.income else hue(1)) }) { Text(p.money.format(x.amount, g.currency), style = F.t.titleSmall); Row { if (me != null && !x.settlement) TextButton({ val sh = x.shareMap()[me] ?: 0; val a = vm.accounts.value.firstOrNull { !it.account.archived }; if (sh > 0 && a != null) { vm.pendingDraft.value = TxDraft(date = x.date, accountId = a.account.id, amount = sh, currency = g.currency, description = "${x.title} (${g.name}, my share)"); go("add") } }) { Text("Add my share", color = F.c.accent) }; IconButton({ vm.act("Removed") { vm.db.business().delete(x) } }) { Icon(Icons.Rounded.Close, "Remove ${x.title}", tint = F.c.muted) } } } }
    }
    if (add) { var t by remember { mutableStateOf("") }; var a by remember { mutableStateOf<Long?>(null) }; var by by remember { mutableStateOf(me ?: m.first().id) }; var w by remember { mutableStateOf(m.associate { it.id to 1L }) }; Sheet("Add a cost", { add = false }) { Field("What for?", t) { t = it }; MoneyField("Total", a, g.currency) { a = it }; Text("Paid by", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { m.forEach { x -> Chip(x.name, by == x.id) { by = x.id } } }; Text("Split by shares", style = F.t.titleSmall); val ok = w.values.sum() > 0; val sh = if ((a ?: 0) > 0 && ok) MoneyMath.allocate(a!!, m.map { w[it.id] ?: 0 }) else m.map { 0L }
        m.forEachIndexed { i, x -> Row(verticalAlignment = Alignment.CenterVertically) { Text(x.name, Modifier.weight(1f), style = F.t.bodyLarge); Text(p.money.format(sh[i], g.currency), style = F.t.bodyMedium, color = F.c.muted); IconButton({ w = w + (x.id to ((w[x.id] ?: 0) - 1).coerceAtLeast(0)) }) { Icon(Icons.Rounded.Remove, "Fewer shares for ${x.name}") }; Text("${w[x.id]}", style = F.t.titleSmall); IconButton({ w = w + (x.id to (w[x.id] ?: 0) + 1) }) { Icon(Icons.Rounded.Add, "More shares for ${x.name}") } } }; Primary("Save", Modifier.fillMaxWidth(), t.isNotBlank() && (a ?: 0) > 0 && ok) { vm.act("Cost added", { add = false }) { vm.db.business().add(GroupExpense(0, id, by, t.trim(), a!!, LocalDate.now(), packList(m.mapIndexed { i, x -> "${x.id}:${sh[i]}" }))) } } } }
    if (del) Confirm("Delete ${g.name}?", "All its shared costs are removed. Expenses you already added to your accounts stay.", "Delete", { del = false }) { vm.act("Group deleted", back) { e.forEach { vm.db.business().delete(it) }; vm.db.business().delete(g) } }
}
