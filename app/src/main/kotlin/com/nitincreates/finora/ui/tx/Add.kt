package com.nitincreates.finora.ui.tx

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.services.Ocr
import com.nitincreates.finora.ui.*
import com.nitincreates.finora.ui.kit.*
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

@Composable
fun AddScreen(id: Long, startType: String, startAccount: Long, copyOf: Long) {
    val vm = LocalVm.current; val back = LocalBack.current; val p = LocalPrefs.current; val go = LocalGo.current; val ctx = LocalContext.current; val haptic = LocalHapticFeedback.current; val scope = rememberCoroutineScope()
    val accounts = vm.accounts.asState().value.filter { !it.account.archived || it.account.id == startAccount }; val cats by vm.categories.asState(); val fx by vm.fx.asState()
    var loaded by remember { mutableStateOf(id == 0L && copyOf == 0L) }; var original by remember { mutableStateOf<TxDraft?>(null) }

    var type by rememberSaveable { mutableStateOf(runCatching { TxType.valueOf(startType) }.getOrDefault(TxType.EXPENSE)) }
    var expr by rememberSaveable { mutableStateOf("") }; var accountId by rememberSaveable { mutableLongStateOf(startAccount) }; var toId by rememberSaveable { mutableLongStateOf(0L) }
    var currency by rememberSaveable { mutableStateOf("") }; var rateText by rememberSaveable { mutableStateOf("") }; var toText by rememberSaveable { mutableStateOf("") }; var feeText by rememberSaveable { mutableStateOf("") }
    var cat by rememberSaveable { mutableStateOf<Long?>(null) }; var catTouched by rememberSaveable { mutableStateOf(false) }; var why by remember { mutableStateOf<String?>(null) }
    var merchant by rememberSaveable { mutableStateOf("") }; var desc by rememberSaveable { mutableStateOf("") }; var notes by rememberSaveable { mutableStateOf("") }; var tags by rememberSaveable { mutableStateOf("") }; var payee by rememberSaveable { mutableStateOf("") }; var method by rememberSaveable { mutableStateOf("") }; var place by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }; var pending by rememberSaveable { mutableStateOf(false) }; var business by rememberSaveable { mutableStateOf<Boolean?>(null) }; var warranty by rememberSaveable { mutableLongStateOf(-1L) }
    var splits by remember { mutableStateOf(emptyList<SplitDraft>()) }; var files by remember { mutableStateOf(emptyList<Uri>()) }; var more by rememberSaveable { mutableStateOf(false) }; var saving by remember { mutableStateOf(false) }; var scanning by remember { mutableStateOf(false) }
    val use by produceState(emptyMap<Long, Int>()) { value = vm.db.tx().categoryUse().associate { it.id to it.uses } }
    var sheet by remember { mutableStateOf("") }; val prefill by vm.pendingDraft.asState()

    fun load(d: TxDraft, keepId: Boolean) {
        original = if (keepId) d else null; type = d.type; expr = MoneyMath.toDecimal(d.amount, d.currency).stripTrailingZeros().toPlainString(); accountId = d.accountId; toId = d.toAccountId ?: 0; currency = d.currency; rateText = d.rate?.stripTrailingZeros()?.toPlainString().orEmpty(); cat = d.categoryId; catTouched = d.categoryId != null
        merchant = d.merchant; desc = d.description; notes = d.notes; tags = d.tags.joinToString(", "); payee = d.payee; method = d.method; place = d.place; day = if (keepId) d.date.toEpochDay() else LocalDate.now().toEpochDay(); pending = d.status == TxStatus.PENDING; business = d.business; warranty = d.warrantyUntil?.toEpochDay() ?: -1; splits = d.splits
        if (d.type == TxType.TRANSFER && d.toAmount != null) accounts.firstOrNull { it.account.id == d.toAccountId }?.let { if (it.account.currency != d.currency) toText = MoneyMath.toDecimal(d.toAmount, it.account.currency).stripTrailingZeros().toPlainString() }
        more = d.notes.isNotBlank() || d.tags.isNotEmpty() || d.splits.isNotEmpty()
    }
    LaunchedEffect(id, copyOf) { if (!loaded) { vm.repo.draftOf(if (id != 0L) id else copyOf)?.let { load(it, id != 0L) }; loaded = true } }
    LaunchedEffect(prefill) { prefill?.let { load(it.copy(), false); day = it.date.toEpochDay(); vm.pendingDraft.value = null } }
    LaunchedEffect(accounts.isNotEmpty()) { if (accountId == 0L && accounts.isNotEmpty()) accountId = (vm.lastAccount?.takeIf { l -> accounts.any { it.account.id == l } }) ?: accounts.first().account.id }
    val acc = accounts.firstOrNull { it.account.id == accountId }?.account; val to = accounts.firstOrNull { it.account.id == toId }?.account; val cur = currency.ifEmpty { acc?.currency ?: p.base }
    val income = type == TxType.INCOME; val transfer = type == TxType.TRANSFER; val value = Calculator.eval(expr); val minor = value?.let { runCatching { MoneyMath.toMinor(it, cur) }.getOrNull() } ?: 0L
    val date = LocalDate.ofEpochDay(day); val knownRate = remember(fx, cur, acc, day) { acc?.let { fx.rate(cur, it.currency, date) } }

    // Suggest a category as the merchant or note is typed, until the user picks one.
    LaunchedEffect(merchant, desc, type) { if (!catTouched && !transfer && (merchant.length > 2 || desc.length > 2)) { val s = vm.repo.suggest(merchant, desc, minor, income); if (s?.categoryId != null) { cat = s.categoryId; why = s.why; if (s.tags.isNotEmpty()) tags = (tags.split(",") + s.tags).map(String::trim).filter(String::isNotEmpty).distinct().joinToString(", ") } } }

    fun scan(u: Uri) { scanning = true; scope.launch { try { val r = ReceiptParser.parse(Ocr.read(ctx, u), LocalDate.now()); r.amount?.let { expr = it.stripTrailingZeros().toPlainString() }; r.merchant?.let { merchant = it }; r.date?.let { day = it.toEpochDay() }; r.currency?.takeIf { it != acc?.currency }?.let { currency = it }; files = files + u; vm.say(if (r.amount == null) "I couldn't read a total. Please type it." else "Check the details before saving.") } catch (_: Exception) { vm.say("That image couldn't be read. You can still attach it.") } finally { scanning = false } } }
    var shot by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) shot?.let(::scan) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::scan) }
    val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files = files + it }

    fun save() {
        if (saving || acc == null) return; saving = true; val base = original
        vm.act(done = { haptic.performHapticFeedback(HapticFeedbackType.Confirm); back() }) {
            try {
                val rate = if (cur != acc.currency) rateText.toBigDecimalOrNull() ?: knownRate else null
                val d = TxDraft(id, type, if (pending) TxStatus.PENDING else base?.status?.takeIf { it != TxStatus.PENDING } ?: TxStatus.CLEARED, date, base?.minute ?: java.time.LocalTime.now().let { it.hour * 60 + it.minute }, acc.id, toId.takeIf { transfer && it != 0L }, minor, cur, rate,
                    if (transfer && to != null && to.currency != acc.currency) toText.toBigDecimalOrNull()?.let { MoneyMath.toMinor(it, to.currency) } else null, if (transfer) feeText.toBigDecimalOrNull()?.let { MoneyMath.toMinor(it, acc.currency) } ?: 0 else 0, cat, merchant, payee, method, desc, notes,
                    tags.split(",").map(String::trim).filter(String::isNotEmpty), place, if (warranty >= 0) LocalDate.ofEpochDay(warranty) else null, base?.linkedTxId, business ?: acc.business, if (transfer) emptyList() else splits, base?.scheduleId, base?.debtId, base?.dealId, base?.holdingId, base?.importHash, base?.importBatchId)
                val nid = vm.repo.save(d); files.forEach { vm.files.add("TX", nid, it) }; vm.lastAccount = acc.id
                if (id == 0L && type == TxType.EXPENSE && cat != null) { val h = vm.db.tx().history(cat!!, nid); val t = vm.db.tx().get(nid)!!; if (Detection.unusual(h, t.baseAmount)) vm.say("Saved. That is much more than you usually spend in this category.") else vm.say("Saved") } else vm.say("Saved")
            } finally { saving = false }
        }
    }
    if (!loaded) return
    if (original?.managed() == true) { Screen("Linked transaction") { item { Empty(Icons.Rounded.Link, "This entry belongs to another record", "Its amount comes from a debt, brand deal or investment. Delete it there or from its details page, and the balance updates by itself.", "Go back", back) } }; return }

    Column(Modifier.fillMaxSize().background(F.c.bg).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Rounded.Close, "Close") }
            Segmented(listOf(TxType.EXPENSE to stringResource(R.string.expense), TxType.INCOME to stringResource(R.string.income), TxType.TRANSFER to stringResource(R.string.transfer)), if (type.flow == Flow.EXPENSE) TxType.EXPENSE else type, Modifier.weight(1f), if (type.flow == Flow.EXPENSE) F.c.expense else if (transfer) F.c.info else F.c.income) { if (it != type) { type = it; cat = null; catTouched = false; why = null; splits = emptyList() } }
            IconButton({ sheet = "scan" }) { if (scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.DocumentScanner, "Scan a receipt") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val col by animateColorAsState(when { minor == 0L -> F.c.muted; type == TxType.EXPENSE -> F.c.expense; transfer -> F.c.info; else -> F.c.income }, label = "amount")
                val shown = if (expr.isEmpty()) "0" else expr.split(Regex("(?<=[+−×÷])|(?=[+−×÷])")).joinToString("") { s -> if (s.firstOrNull()?.isDigit() == true) p.money.group(s.substringBefore('.')) + (if ('.' in s) "." + s.substringAfter('.') else "") else s }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Currencies.symbol(cur).trim(), Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Change currency") { sheet = "currency" }.background(F.c.raised).padding(horizontal = 10.dp, vertical = 6.dp), style = F.t.titleMedium, color = F.c.muted); Spacer(Modifier.width(10.dp))
                    RollingText(shown, style = F.t.displayLarge.copy(fontSize = when { shown.length > 14 -> 26.sp; shown.length > 10 -> 34.sp; else -> 46.sp }), color = col)
                }
                Text(when { expr.any { it in "+−×÷" } && minor > 0 -> "= " + p.money.format(minor, cur); acc != null && cur != acc.currency && minor > 0 -> (rateText.toBigDecimalOrNull() ?: knownRate)?.let { "≈ " + p.money.format(runCatching { MoneyMath.convert(minor, cur, acc.currency, it) }.getOrDefault(0), acc.currency) + " in ${acc.name}" } ?: "Add a rate below"; else -> " " }, style = F.t.bodyMedium, color = F.c.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PickField(stringResource(if (transfer) R.string.account else R.string.account).let { if (transfer) "From" else it }, acc?.name ?: "", Modifier.weight(1f)) { sheet = "account" }
                if (transfer) PickField("To", to?.name ?: "", Modifier.weight(1f)) { sheet = "to" } else PickField(stringResource(R.string.date), if (date == LocalDate.now()) "Today" else if (date == LocalDate.now().minusDays(1)) "Yesterday" else p.date(date), Modifier.weight(1f)) { sheet = "date" }
            }
            if (transfer) { Spacer(Modifier.height(10.dp)); DateField(stringResource(R.string.date), date) { it?.let { d -> day = d.toEpochDay() } } }
            if (acc != null && cur != acc.currency) { Spacer(Modifier.height(10.dp)); Field("1 $cur in ${acc.currency}", rateText, number = true, hint = knownRate?.let { "Saved rate: ${it.round(java.math.MathContext(6)).toPlainString()}. Leave empty to use it." } ?: "No saved rate. Enter the one you were charged.") { s -> rateText = s.filter { it.isDigit() || it == '.' } } }
            if (transfer && to != null && acc != null && to.currency != acc.currency) { Spacer(Modifier.height(10.dp)); Field("Amount received (${to.currency})", toText, number = true, hint = "What actually arrived. Leave empty to use the saved rate.") { s -> toText = s.filter { it.isDigit() || it == '.' } } }
            if (transfer && id == 0L) { Spacer(Modifier.height(10.dp)); Field("Fee (${acc?.currency ?: ""})", feeText, number = true, hint = "Recorded as a separate expense") { s -> feeText = s.filter { it.isDigit() || it == '.' } } }

            if (!transfer) {
                Spacer(Modifier.height(16.dp)); val list = cats.filter { it.income == income && !it.archived }; val order = remember(use, cat.takeIf { !catTouched }, list) { list.filter { it.parentId == null }.sortedWith(compareByDescending<Category> { t -> !catTouched && cat != null && (t.id == cat || list.any { it.id == cat && it.parentId == t.id }) }.thenByDescending { t -> list.filter { it.id == t.id || it.parentId == t.id }.sumOf { use[it.id] ?: 0 } }.thenBy { it.id }) }; val selected = list.firstOrNull { it.id == cat }; val root = selected?.parentId ?: cat
                if (splits.isEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(selected?.name ?: stringResource(R.string.category), Modifier.weight(1f), style = F.t.titleSmall, color = if (selected != null) F.c.ink else F.c.muted); why?.takeIf { !catTouched }?.let { Text(it, style = F.t.bodySmall, color = F.c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) { order.forEach { c -> val on = c.id == root
                        Column(Modifier.width(74.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.RadioButton) { cat = c.id; catTouched = true; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }.semantics { this.selected = on }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { val s by androidx.compose.animation.core.animateFloatAsState(if (on) 1.12f else 1f, androidx.compose.animation.core.spring(.5f, 500f), label = "pop"); Box(Modifier.graphicsLayer { scaleX = s; scaleY = s }) { if (on) Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(note(c.color)), Alignment.Center) { Icon(icon(c.icon), null, Modifier.size(25.dp), tint = androidx.compose.ui.graphics.Color.White) } else Badge(c.icon, c.color, 48.dp) }; Spacer(Modifier.height(5.dp)); Text(c.name, style = F.t.labelSmall, color = if (on) F.c.ink else F.c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
                    val kids = list.filter { it.parentId == root && root != null }; if (kids.isNotEmpty()) Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { kids.forEach { k -> Chip(k.name, k.id == cat, tint = hue(k.color)) { cat = if (cat == k.id) root else k.id; catTouched = true } } }
                } else { Text("Split between ${splits.size} categories", style = F.t.titleSmall); splits.forEach { s -> KV(cats.firstOrNull { it.id == s.categoryId }?.name ?: "Uncategorised", p.money.format(s.amount, cur)) }; Secondary("Edit split", Modifier.fillMaxWidth()) { sheet = "split" } }
            }
            Spacer(Modifier.height(14.dp))
            MerchantField(merchant, if (income) "From (who paid you)" else if (transfer) "Note" else stringResource(R.string.merchant)) { merchant = it }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).clickable { more = !more }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.more_details), Modifier.weight(1f), style = F.t.labelLarge, color = F.c.accent); if (files.isNotEmpty()) Pill("${files.size} file${if (files.size > 1) "s" else ""}", F.c.info); Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = F.c.accent) }
            AnimatedVisibility(more) { Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                Field(stringResource(R.string.description), desc) { desc = it }; Field(stringResource(R.string.tags), tags, hint = "Separate with commas. Use one as a project name.", caps = false) { tags = it }; Field(stringResource(R.string.notes), notes, lines = 2) { notes = it }
                if (!income && !transfer) { Chip("Mark as refund", type == TxType.REFUND) { type = if (type == TxType.REFUND) TxType.EXPENSE else TxType.REFUND }; Chip("Mark as reimbursement", type == TxType.REIMBURSEMENT) { type = if (type == TxType.REIMBURSEMENT) TxType.EXPENSE else TxType.REIMBURSEMENT } }
                Field("Paid to", payee) { payee = it }; Field("Payment method", method, hint = "Card, UPI, bank transfer") { method = it }; Field("Place", place) { place = it }
                DateField("Warranty ends", if (warranty >= 0) LocalDate.ofEpochDay(warranty) else null, clearable = true) { warranty = it?.toEpochDay() ?: -1 }
                Toggle("Not paid yet", "Pending entries stay out of balances and reports", pending) { pending = it }; Toggle("Business", "Kept apart in creator reports", business ?: acc?.business ?: false) { business = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Secondary("Attach files", Modifier.weight(1f)) { attach.launch(arrayOf("image/*", "application/pdf")) }; if (!transfer) Secondary("Split", Modifier.weight(1f)) { if (minor > 0) sheet = "split" else vm.say("Enter the total first.") } }
                if (id == 0L) TextButton({ if (acc != null) vm.act("Template saved") { vm.db.catalog().save(Template(0, merchant.ifBlank { desc.ifBlank { type.label } }, type, minor.takeIf { it > 0 && cur == acc.currency }, acc.id, toId.takeIf { transfer && it != 0L }, cat, merchant, desc, packList(tags.split(",")))) } }) { Text("Save as a template", color = F.c.accent) }
            } }
        }
        Column(Modifier.background(F.c.bg).padding(horizontal = 14.dp).padding(bottom = 8.dp)) {
            if (!WindowInsets.isImeVisible) Keypad(expr, Currencies.digits(cur)) { expr = it }
            Primary(stringResource(R.string.save), Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), minor > 0 && acc != null && !saving && (!transfer || to != null)) { save() }
        }
    }
    val accOpts = accounts.map { Option(it.account.id, it.account.name, if (p.hideBalances) it.account.currency else p.money.format(it.balance, it.account.currency, true), it.account.icon, it.account.color) }
    when (sheet) {
        "account" -> Picker("Account", accOpts, { sheet = "" }, accountId) { if (cur == acc?.currency) currency = ""; accountId = it; if (toId == it) toId = 0 }
        "to" -> Picker("Transfer to", accOpts.filter { it.value != accountId }, { sheet = "" }, toId) { toId = it }
        "date" -> DateDialog(date, { sheet = "" }) { day = it.toEpochDay(); sheet = "" }
        "currency" -> CurrencyPicker({ sheet = "" }, cur) { currency = it; rateText = "" }
        "scan" -> Sheet("Scan a receipt", { sheet = "" }) { Note("Reading happens on this phone. Nothing is uploaded."); Primary("Take a photo", Modifier.fillMaxWidth()) { sheet = ""; val f = File(ctx.cacheDir, "camera").apply { mkdirs() }.resolve("${System.currentTimeMillis()}.jpg"); shot = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f); runCatching { camera.launch(shot!!) }.onFailure { vm.say("No camera app was found.") } }; Secondary("Choose a picture", Modifier.fillMaxWidth()) { sheet = ""; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
        "split" -> SplitSheet(minor, cur, splits.ifEmpty { listOf(SplitDraft(cat, minor), SplitDraft(null, 0)) }, cats.filter { it.income == income && !it.archived }, { sheet = "" }) { splits = it; sheet = "" }
    }
}

private fun TxDraft.managed() = debtId != null || dealId != null || holdingId != null

@Composable
private fun MerchantField(v: String, label: String, onChange: (String) -> Unit) {
    val vm = LocalVm.current; var hints by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(v) { hints = if (v.length < 2) emptyList() else vm.db.tx().merchants(v.trim()).filter { !it.equals(v.trim(), true) } }
    Column { Field(label, v, onChange = onChange); if (hints.isNotEmpty()) Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { hints.forEach { h -> Chip(h, false) { onChange(h) } } } }
}

/** Digits with the four operations, so a bill can be added up while entering it. */
@Composable
fun Keypad(expr: String, digits: Int, onChange: (String) -> Unit) {
    fun tap(k: Char) {
        val last = expr.takeLastWhile { it.isDigit() || it == '.' }
        onChange(when { k in "+−×÷" -> if (expr.isEmpty()) expr else if (expr.last() in "+−×÷") expr.dropLast(1) + k else expr + k; k == '.' -> if (digits == 0 || '.' in last) expr else if (last.isEmpty()) "${expr}0." else "$expr."; '.' in last && last.substringAfter('.').length >= digits -> expr; last == "0" -> expr.dropLast(1) + k; last.length >= 12 -> expr; else -> expr + k })
    }
    val h = 50
    Column { listOf("789÷", "456×", "123−").forEach { r -> Row { r.forEach { c -> if (c.isDigit()) Key(c.toString(), Modifier.weight(1f), h) { tap(c) } else Op(c, Modifier.weight(1f), h) { tap(c) } } } }
        Row { Key(".", Modifier.weight(1f), h) { tap('.') }; Key("0", Modifier.weight(1f), h) { tap('0') }; IconKey(Icons.AutoMirrored.Rounded.Backspace, "Delete", Modifier.weight(1f), h) { onChange(expr.dropLast(1)) }; Op('+', Modifier.weight(1f), h) { tap('+') } } }
}
@Composable private fun Op(c: Char, m: Modifier, h: Int, f: () -> Unit) = Box(m.height(h.dp).padding(3.dp).clip(RoundedCornerShape(14.dp)).background(F.c.raised).clickable(role = Role.Button, onClick = f).semantics { contentDescription = when (c) { '+' -> "Plus"; '−' -> "Minus"; '×' -> "Times"; else -> "Divided by" } }, Alignment.Center) { Text(c.toString(), style = F.t.titleLarge, color = F.c.accent) }

@Composable
private fun SplitSheet(total: Long, cur: String, start: List<SplitDraft>, cats: List<Category>, onDismiss: () -> Unit, onDone: (List<SplitDraft>) -> Unit) {
    var rows by remember { mutableStateOf(start) }; var pick by remember { mutableIntStateOf(-1) }; val p = LocalPrefs.current; val left = total - rows.sumOf { it.amount }
    Sheet("Split ${p.money.format(total, cur)}", onDismiss) {
        rows.forEachIndexed { i, r -> key(i, rows.size) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { PickField("Category", cats.firstOrNull { it.id == r.categoryId }?.name ?: "", Modifier.weight(1f)) { pick = i }; MoneyField("Amount", r.amount, cur, Modifier.weight(1f)) { v -> rows = rows.toMutableList().also { it[i] = r.copy(amount = v ?: 0) } }; if (rows.size > 2) IconButton({ rows = rows.filterIndexed { j, _ -> j != i } }) { Icon(Icons.Rounded.Close, "Remove") } } } }
        Text(if (left == 0L) "Adds up." else if (left > 0) "${p.money.format(left, cur)} left to assign" else "${p.money.format(-left, cur)} too much", color = if (left == 0L) F.c.income else F.c.warn, style = F.t.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Secondary("Add a part", Modifier.weight(1f)) { rows = rows + SplitDraft(null, left.coerceAtLeast(0)) }; Secondary("No split", Modifier.weight(1f)) { onDone(emptyList()) } }
        Primary("Use this split", Modifier.fillMaxWidth(), left == 0L && rows.all { it.amount > 0 && it.categoryId != null }) { onDone(rows) }
    }
    if (pick >= 0) Picker("Category", cats.map { Option(it.id, it.name, cats.firstOrNull { c -> c.id == it.parentId }?.name, it.icon, it.color) }, { pick = -1 }) { c -> rows = rows.toMutableList().also { it[pick] = it[pick].copy(categoryId = c) } }
}
