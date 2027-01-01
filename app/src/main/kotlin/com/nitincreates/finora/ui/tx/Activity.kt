package com.nitincreates.finora.ui.tx

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.ui.*
import com.nitincreates.finora.ui.home.parseFilter
import com.nitincreates.finora.ui.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun TxLine(t: Tx, selected: Boolean = false, onLong: (() -> Unit)? = null, forAccount: Long? = null, onClick: () -> Unit) {
    val vm = LocalVm.current; val cats by vm.categories.asState(); val acc by vm.accounts.asState(); val c = cats.firstOrNull { it.id == t.categoryId }; val incoming = forAccount != null && t.toAccountId == forAccount
    val from = acc.firstOrNull { it.account.id == t.accountId }?.account?.name.orEmpty(); val to = acc.firstOrNull { it.account.id == t.toAccountId }?.account?.name
    val sub = listOfNotNull(if (to != null) "$from to $to" else c?.name ?: if (t.type.flow == Flow.NEUTRAL) t.type.label else "Uncategorised", if (to == null && forAccount == null) from else null, "Pending".takeIf { t.status == TxStatus.PENDING }, t.type.label.takeIf { t.type == TxType.REFUND || t.type == TxType.REIMBURSEMENT }).joinToString(", ")
    Line(if (t.type == TxType.TRANSFER && t.merchant.isBlank() && t.description.isBlank()) "Transfer" else t.title, sub, {
        if (selected) BadgeV(Icons.Rounded.Check, F.c.accent) else when { t.type == TxType.TRANSFER -> BadgeV(Icons.Rounded.SwapHoriz, F.c.info); t.type.flow == Flow.NEUTRAL -> BadgeV(if (t.type.name.startsWith("ADJUST")) Icons.Rounded.Tune else if (t.type.name.startsWith("INVEST")) Icons.Rounded.PieChart else Icons.Rounded.Handshake, F.c.muted); else -> Badge(c?.icon ?: "tag", c?.color ?: 9) }
    }, Modifier.then(if (selected) Modifier.background(F.c.raised, RoundedCornerShape(14.dp)) else Modifier), onClick, onLong) {
        val plus = t.type.sign > 0 || incoming
        if (incoming) Amount(t.toAmount ?: t.amount, acc.firstOrNull { it.account.id == forAccount }?.account?.currency ?: t.currency, color = F.c.income, plus = true)
        else Amount(if (t.type == TxType.TRANSFER && forAccount == null) t.amount else if (plus) t.amount else -t.amount, t.currency, color = when { t.status == TxStatus.PENDING -> F.c.muted; t.type == TxType.TRANSFER && forAccount == null -> F.c.ink; plus -> F.c.income; else -> F.c.ink }, plus = plus)
        if (t.origAmount != null) Amount(t.origAmount, t.origCurrency!!, style = F.t.bodySmall, color = F.c.muted)
    }
}

@Composable
fun ActivityScreen(arg: String = "", back: Boolean = false) {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val cats by vm.categories.asState(); val acc by vm.accounts.asState()
    var f by remember { mutableStateOf(parseFilter(arg)) }; var limit by rememberSaveable { mutableIntStateOf(60) }; var picked by remember { mutableStateOf(emptySet<Long>()) }; var sheet by remember { mutableStateOf("") }; var searching by rememberSaveable { mutableStateOf(false) }
    val live = remember { kotlinx.coroutines.flow.MutableStateFlow(f to limit) }; LaunchedEffect(f, limit) { live.value = f to limit }
    val rows by remember { live.debounce { if (it.first.text.isBlank()) 0L else 180L }.flatMapLatest { (a, n) -> vm.db.tx().search(a.query(n)) } }.asState(null)
    val list = rows; val state = rememberLazyListState(); val end by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 12 } }
    LaunchedEffect(end, list?.size) { if (end && list != null && list.size >= limit) limit += 100 }
    BackHandler(picked.isNotEmpty()) { picked = emptySet() }
    val title = when { picked.isNotEmpty() -> "${picked.size} selected"; back && f.categoryIds.size == 1 -> cats.firstOrNull { it.id == f.categoryIds.first() }?.name ?: "Transactions"; back && f.merchant.isNotBlank() -> f.merchant; else -> stringResource(R.string.activity) }
    Screen(title, back = back, state = state, actions = {
        if (picked.isNotEmpty()) { IconButton({ sheet = "cat" }) { Icon(Icons.Rounded.Category, "Change category") }; IconButton({ sheet = "tag" }) { Icon(Icons.AutoMirrored.Rounded.Label, "Add tag") }; IconButton({ val ids = picked.toList(); picked = emptySet(); vm.delete(ids) }) { Icon(Icons.Rounded.Delete, "Delete selected") }; IconButton({ picked = emptySet() }) { Icon(Icons.Rounded.Close, "Cancel selection") } }
        else { IconButton({ searching = !searching; if (!searching) f = f.copy(text = "") }) { Icon(Icons.Rounded.Search, "Search", tint = F.c.muted) }; IconButton({ go("calendar") }) { Icon(Icons.Rounded.CalendarMonth, "Calendar", tint = F.c.muted) }; IconButton({ sheet = "filter" }) { BadgedBox({ if (f.activeCount > 0) Badge(containerColor = F.c.accent, contentColor = F.c.onAccent) { Text("${f.activeCount}") } }) { Icon(Icons.Rounded.FilterList, "Filter", tint = F.c.muted) } } }
    }) {
        if (searching) item("search") { Field("Search everything", f.text, caps = false, trailing = if (f.text.isNotEmpty()) ({ IconButton({ f = f.copy(text = "") }) { Icon(Icons.Rounded.Close, "Clear search") } }) else null) { f = f.copy(text = it); limit = 60 } }
        when {
            list == null -> items(6) { Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(44.dp).clip(RoundedCornerShape(12.dp)).background(F.c.surface)) }
            list.isEmpty() -> item { if (f == TxFilter()) Empty(Icons.AutoMirrored.Rounded.ReceiptLong, "No transactions yet", "Everything you add or import appears here.", "Add transaction") { go("add") } else Empty(Icons.Rounded.SearchOff, "Nothing matches", "Try fewer words or clear the filters.", "Clear filters") { f = TxFilter(); searching = false } }
            else -> list.groupBy { it.date }.forEach { (d, day) ->
                item("d$d") { Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp)) { Text(when (d) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; else -> p.date(d) }, Modifier.weight(1f), style = F.t.labelMedium, color = F.c.muted); val net = day.sumOf { if (it.flow == Flow.INCOME) it.flowBase else if (it.flow == Flow.EXPENSE) -it.flowBase else 0 }; if (net != 0L) Amount(net, p.base, style = F.t.labelMedium, color = F.c.muted) } }
                items(day, key = { it.id }) { t -> TxLine(t, t.id in picked, { picked = picked + t.id }, f.accountIds.singleOrNull()) { if (picked.isEmpty()) go("tx/${t.id}") else picked = if (t.id in picked) picked - t.id else picked + t.id } }
            }
        }
    }
    when (sheet) {
        "filter" -> FilterSheet(f, { sheet = "" }) { f = it; limit = 60; sheet = "" }
        "cat" -> Picker("New category", cats.filter { !it.archived }.map { Option(it.id, it.name, if (it.income) "Income" else "Expense", it.icon, it.color) }, { sheet = "" }) { c -> val ids = picked.toList(); picked = emptySet(); vm.act("${ids.size} updated") { vm.repo.bulk(ids, categoryId = c) } }
        "tag" -> { var t by remember { mutableStateOf("") }; Sheet("Add a tag", { sheet = "" }) { Field("Tag", t, caps = false) { t = it }; Primary("Add to ${picked.size}", Modifier.fillMaxWidth(), t.isNotBlank()) { val ids = picked.toList(); picked = emptySet(); sheet = ""; vm.act("${ids.size} updated") { vm.repo.bulk(ids, addTag = t) } } } }
    }
}

@Composable
private fun FilterSheet(start: TxFilter, onDismiss: () -> Unit, onDone: (TxFilter) -> Unit) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val acc by vm.accounts.asState(); val cats by vm.categories.asState(); var f by remember { mutableStateOf(start) }; val tags by produceState(emptyList<String>()) { value = vm.db.tx().tagSets().flatMap(::unpackList).distinct().sorted() }; val today = LocalDate.now()
    Sheet("Filter", onDismiss) {
        fun <T> Set<T>.flip(x: T) = if (x in this) this - x else this + x
        Text("When", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf("This month" to DateRange.month(today), "Last month" to DateRange.month(java.time.YearMonth.from(today).minusMonths(1)), "This year" to DateRange.year(today.year), "Financial year" to DateRange.financialYear(today, p.fyStart)).forEach { (n, r) -> Chip(n, f.from == r.start && f.to == r.end) { f = if (f.from == r.start && f.to == r.end) f.copy(from = null, to = null) else f.copy(from = r.start, to = r.end) } } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { DateField("From", f.from, Modifier.weight(1f), true) { f = f.copy(from = it) }; DateField("To", f.to, Modifier.weight(1f), true) { f = f.copy(to = it) } }
        Text("Type", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf(TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER, TxType.REFUND, TxType.REIMBURSEMENT).forEach { t -> Chip(t.label, t in f.types) { f = f.copy(types = f.types.flip(t)) } }; Chip("Pending", f.status == TxStatus.PENDING) { f = f.copy(status = if (f.status == null) TxStatus.PENDING else null) }; Chip("Has a receipt", f.withReceipt) { f = f.copy(withReceipt = !f.withReceipt) }; Chip("Business", f.business == true) { f = f.copy(business = if (f.business == true) null else true) }; Chip("Personal", f.business == false) { f = f.copy(business = if (f.business == false) null else false) } }
        Text("Accounts", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { acc.forEach { a -> Chip(a.account.name, a.account.id in f.accountIds) { f = f.copy(accountIds = f.accountIds.flip(a.account.id)) } } }
        Text("Categories", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { cats.filter { it.parentId == null }.forEach { c -> Chip(c.name, c.id in f.categoryIds, icon(c.icon), hue(c.color)) { f = f.copy(categoryIds = f.categoryIds.flip(c.id)) } } }
        if (tags.isNotEmpty()) { Text("Tag", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { tags.take(20).forEach { t -> Chip(t, f.tag == t) { f = f.copy(tag = if (f.tag == t) "" else t) } } } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MoneyField("At least", f.min, p.base, Modifier.weight(1f)) { f = f.copy(min = it) }; MoneyField("At most", f.max, p.base, Modifier.weight(1f)) { f = f.copy(max = it) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Secondary("Clear", Modifier.weight(1f)) { onDone(TxFilter(text = f.text)) }; Primary("Show results", Modifier.weight(1f)) { onDone(f) } }
    }
}

@Composable
fun TxScreen(id: Long) {
    val vm = LocalVm.current; val go = LocalGo.current; val back = LocalBack.current; val p = LocalPrefs.current; val ctx = LocalContext.current; val acc by vm.accounts.asState(); val cats by vm.categories.asState()
    val rows by remember(id) { vm.db.tx().search(androidx.sqlite.db.SimpleSQLiteQuery("SELECT * FROM tx WHERE id = ? AND deletedAt IS NULL", arrayOf<Any>(id))) }.asState(null); val t = rows?.firstOrNull(); val splits by produceState(emptyList<Split>(), t) { value = vm.db.tx().splits(id) }
    val files by remember(id) { vm.db.catalog().attachments("TX", id) }.asState(emptyList()); var ask by remember { mutableStateOf(false) }
    if (t == null) { Screen("Transaction") { if (rows != null) item { Empty(Icons.Rounded.SearchOff, "This transaction was deleted", "Go back to your list.", "Go back", back) } }; return }
    Screen(t.type.label, actions = { if (!t.managed) IconButton({ go("add?id=$id") }) { Icon(Icons.Rounded.Edit, "Edit") }; IconButton({ ask = true }) { Icon(Icons.Rounded.Delete, "Delete") } }) {
        item { Column(Modifier.fillMaxWidth().padding(vertical = 18.dp)) { Text(t.title, style = F.t.titleLarge); Amount(if (t.type.sign < 0 && t.type != TxType.TRANSFER) -t.amount else t.amount, t.currency, style = F.t.displayMedium, color = if (t.type.sign > 0) F.c.income else F.c.ink, trim = false); if (t.status == TxStatus.PENDING) { Spacer(Modifier.height(10.dp)); Pill("Not paid yet. Left out of balances.", F.c.warn); Spacer(Modifier.height(12.dp)); Primary(if (t.type == TxType.INCOME) "Mark as received" else "Mark as paid") { vm.act("Confirmed") { vm.repo.setStatus(id, TxStatus.CLEARED) } } } } }
        item { Panel {
            KV("Date", p.date(t.date) + ", %02d:%02d".format(t.minute / 60, t.minute % 60)); KV("Account", acc.firstOrNull { it.account.id == t.accountId }?.account?.name.orEmpty())
            if (t.toAccountId != null) { val a = acc.firstOrNull { it.account.id == t.toAccountId }?.account; KV("To", a?.name.orEmpty()); if (a != null && t.toAmount != t.amount) KV("Received", p.money.format(t.toAmount!!, a.currency)) }
            if (splits.isNotEmpty()) splits.forEach { s -> KV(cats.firstOrNull { it.id == s.categoryId }?.name ?: "Uncategorised", p.money.format(s.amount, t.origCurrency ?: t.currency)) } else if (t.type.flow != Flow.NEUTRAL) KV("Category", cats.firstOrNull { it.id == t.categoryId }?.name ?: "Uncategorised")
            if (t.origAmount != null) { KV("Charged", p.money.format(t.origAmount, t.origCurrency!!)); KV("Rate used", "1 ${t.origCurrency} = ${t.origRate?.round(java.math.MathContext(7))?.stripTrailingZeros()?.toPlainString()} ${t.currency}") }
            if (t.currency != t.baseCurrency) KV("In ${t.baseCurrency}", p.money.format(t.baseAmount, t.baseCurrency) + " at ${t.baseRate.round(java.math.MathContext(6)).stripTrailingZeros().toPlainString()}")
            listOf("Description" to t.description, "Paid to" to t.payee, "Method" to t.method, "Place" to t.place, "Tags" to unpackList(t.tags).joinToString(), "Notes" to t.notes).forEach { (k, v) -> if (v.isNotBlank()) KV(k, v) }
            if (t.warrantyUntil != null) KV("Warranty until", p.date(t.warrantyUntil)); if (t.business) KV("Workspace", "Business"); if (t.status == TxStatus.RECONCILED) KV("Checked", "Matches your statement"); if (t.flow == Flow.NEUTRAL) Note("This moves money without counting as income or spending.")
        } }
        if (files.isNotEmpty()) { item { Section("Attachments") }; items(files, key = { it.id }) { a -> val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a.id) { if (a.mime.startsWith("image/")) value = withContext(Dispatchers.IO) { runCatching { vm.files.read(a)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 2 }) }?.asImageBitmap() }.getOrNull() } }
            Column(Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(F.c.surface).clickable { vm.act { vm.files.share(a)?.let { ctx.shareFile(it, a.mime, true) } ?: throw UserError("That file is missing.") } }) { bmp?.let { Image(it, "Receipt ${a.name}", Modifier.fillMaxWidth().heightIn(max = 260.dp), contentScale = ContentScale.Crop) }; Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(a.name, Modifier.weight(1f), style = F.t.bodyMedium, maxLines = 1); IconButton({ vm.act("Attachment removed") { vm.files.remove(a) } }) { Icon(Icons.Rounded.Delete, "Remove ${a.name}", tint = F.c.muted) } } } } }
        item { Spacer(Modifier.height(16.dp)); if (!t.managed) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Secondary("Copy to today", Modifier.weight(1f)) { vm.act("Copied to today", back) { vm.repo.duplicate(id, LocalDate.now()) } }; Secondary("Use as a base", Modifier.weight(1f)) { go("add?copy=$id") } }
            if (t.type == TxType.EXPENSE && !t.managed) { Spacer(Modifier.height(10.dp)); Secondary("Record a refund", Modifier.fillMaxWidth()) { vm.act { vm.pendingDraft.value = vm.repo.draftOf(id)!!.copy(id = 0, type = TxType.REFUND, date = LocalDate.now(), linkedTxId = null, importHash = null, scheduleId = null); go("add") } } } }
    }
    if (ask) Confirm("Delete this transaction?", if (t.managed) "The linked debt, deal or investment record updates too. You can undo this right after." else "Balances and reports update straight away. You can undo this right after.", "Delete", { ask = false }) { vm.delete(listOf(id), back) }
}
