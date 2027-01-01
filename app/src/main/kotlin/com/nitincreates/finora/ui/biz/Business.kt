package com.nitincreates.finora.ui.biz

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.ui.*
import com.nitincreates.finora.ui.home.Stat
import com.nitincreates.finora.ui.home.filterArg
import com.nitincreates.finora.ui.kit.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

private data class DealView(val d: Deal, val f: DealFinancials, val st: DealStatus)
@Composable private fun statusColor(s: DealStatus) = when (s) { DealStatus.PAID -> F.c.income; DealStatus.OVERDUE -> F.c.expense; DealStatus.PARTIALLY_PAID, DealStatus.INVOICED -> F.c.warn; DealStatus.CANCELLED, DealStatus.NEGOTIATING -> F.c.muted; else -> F.c.info }
val Platforms = listOf("Instagram", "TikTok", "YouTube", "Facebook", "LinkedIn", "Snapchat", "X", "Website", "Other")

@Composable
fun CreatorScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val today = LocalDate.now(); vm.fx.asState().value; val deals by vm.db.business().deals().asState(emptyList()); val pays by vm.db.business().dealPayments().asState(emptyList()); var tab by rememberSaveable { mutableIntStateOf(0) }; var year by rememberSaveable { mutableIntStateOf(today.year) }
    val all = remember(deals, pays) { val g = pays.groupBy { it.dealId }; deals.map { d -> val f = Creator.financials(d.agreed, g[d.id].orEmpty().map { it.core() }); DealView(d, f, Creator.effectiveStatus(d.status, f, d.dueDate, today)) } }; val open = all.filter { Creator.receivable(it.st, it.f) > 0 }
    val lines by remember(year) { vm.repo.lines(DateRange.year(year)) }.asState(emptyList()); val biz = lines.filter { it.business }; val s = Reports.summary(biz)
    Screen(stringResource(R.string.creator), actions = { IconButton({ go("business") }) { Icon(Icons.Rounded.Badge, "Business profile", tint = F.c.muted) } }, fab = { if (deals.isNotEmpty()) Fab("New deal") { go("dealEdit/0") } }) {
        item { Hero(seed = 6) { HeroAmount("Still to receive", open.sumOf { vm.toBase(it.f.outstanding, it.d.currency) ?: 0 }, p.base, true); val late = open.filter { it.st == DealStatus.OVERDUE }; if (late.isNotEmpty()) Text("${late.size} overdue", Modifier.padding(top = 6.dp), style = F.t.labelMedium, color = F.c.heroDown) else HeroNote(if (open.isEmpty()) "Nothing outstanding." else "From ${open.size} deal${if (open.size > 1) "s" else ""}. Not counted as income yet.") }; Spacer(Modifier.height(16.dp)); Segmented(listOf(0 to "Open", 1 to "All deals", 2 to "Earnings"), tab) { tab = it } }
        when (tab) {
            2 -> {
                item { Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { IconButton({ year-- }) { Icon(Icons.Rounded.ChevronLeft, "Previous year") }; Text("$year", Modifier.weight(1f), style = F.t.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center); IconButton({ year++ }, enabled = year < today.year) { Icon(Icons.Rounded.ChevronRight, "Next year") } }
                    Row { Stat("Received", s.income, F.c.income, Modifier.weight(1f), small = true); Stat("Business costs", s.expense, F.c.expense, Modifier.weight(1f), small = true); Stat("Profit", s.savings, if (s.savings < 0) F.c.expense else F.c.ink, Modifier.weight(1f), small = true) }; Note("Costs include payment fees and tax withheld. Only money that arrived is counted.") }
                if (biz.isNotEmpty()) item { val m = Reports.monthly(biz, YearMonth.of(year, 1), YearMonth.of(year, 12)); var sel by remember { mutableStateOf<Int?>(null) }; Section("By month"); Text(sel?.let { m.entries.elementAt(it).let { e -> if (p.hideBalances) "" else "${e.key.month.name.lowercase().replaceFirstChar(Char::uppercase)}: ${p.money.format(e.value.income, p.base, true)} in, ${p.money.format(e.value.expense, p.base, true)} out" } } ?: "Tap a month", style = F.t.bodySmall, color = F.c.muted); Bars(m.map { (k, v) -> BarGroup(k.month.name.take(1), listOf(v.income, v.expense)) }, listOf(F.c.income, F.c.expense), selected = sel, desc = "Business income and costs by month", scrub = true) { sel = if (sel == it) null else it } }
                val inYear = pays.filter { it.date.year == year }; val byId = deals.associateBy { it.id }
                fun rank(k: (Deal) -> String) = inYear.mapNotNull { x -> byId[x.dealId]?.let { d -> k(d) to (vm.toBase(x.gross - x.fee - x.tax, d.currency, x.date) ?: 0) } }.groupBy({ it.first }, { it.second }).map { it.key to it.value.sum() }.sortedByDescending { it.second }
                listOf("By brand, after fees and tax" to rank { it.brand }, "By platform" to rank { it.platform }, "By type" to rank { it.kind.label }).forEach { (t, r) -> if (r.isNotEmpty()) item(t) { Section(t); r.take(10).forEach { (n, v) -> Column(Modifier.padding(vertical = 8.dp)) { Row { Text(n, Modifier.weight(1f), style = F.t.bodyLarge); Amount(v, p.base, style = F.t.titleSmall) }; Spacer(Modifier.height(6.dp)); Progress(MoneyMath.ratioBp(v, r.first().second), height = 5.dp) } } } }
                if (biz.isEmpty()) item { Empty(Icons.Rounded.QueryStats, "No business income in $year", "Record a brand payment, or mark a transaction as business.") }
            }
            else -> {
                val show = (if (tab == 0) all.filter { it.st != DealStatus.PAID && it.st != DealStatus.CANCELLED } else all).sortedWith(compareBy({ it.st != DealStatus.OVERDUE }, { it.d.dueDate ?: LocalDate.MAX }))
                if (deals.isEmpty()) item { Empty(Icons.Rounded.Star, "Track your first brand deal", "Keep the agreement, deliverables, invoice and payment in one place.", "Add a deal") { go("dealEdit/0") } } else if (show.isEmpty()) item { Empty(Icons.Rounded.TaskAlt, "All settled", "Every deal is paid or closed.") }
                items(show, key = { it.d.id }) { x -> Line(x.d.brand, listOfNotNull(x.d.campaign.ifBlank { x.d.kind.label }, x.d.platform, x.d.dueDate?.takeIf { Creator.receivable(x.st, x.f) > 0 }?.let { "due ${p.date(it)}" }).joinToString(", "), { BadgeV(Icons.Rounded.Star, statusColor(x.st)) }, Modifier.padding(vertical = 3.dp), { go("deal/${x.d.id}") }) { Amount(if (x.st == DealStatus.PAID) x.f.agreed else x.f.outstanding, x.d.currency); Text(x.st.label, style = F.t.labelSmall, color = statusColor(x.st)) } }
            }
        }
    }
}

@Composable
fun DealScreen(id: Long) {
    val vm = LocalVm.current; val go = LocalGo.current; val back = LocalBack.current; val p = LocalPrefs.current; val ctx = LocalContext.current; val today = LocalDate.now(); val deals by vm.db.business().deals().asState(emptyList()); val d = deals.firstOrNull { it.id == id } ?: return; val pays by vm.db.business().dealPayments().asState(emptyList()); val mine = pays.filter { it.dealId == id }; val f = Creator.financials(d.agreed, mine.map { it.core() }); val st = Creator.effectiveStatus(d.status, f, d.dueDate, today)
    val files by vm.db.catalog().attachments("DEAL", id).asState(emptyList()); val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.act("File attached") { vm.files.add("DEAL", id, it) } } }; var pay by remember { mutableStateOf(false) }; var pick by remember { mutableStateOf("") }
    Screen(d.brand, actions = { IconButton({ go("dealEdit/$id") }) { Icon(Icons.Rounded.Edit, "Edit") }; IconButton({ pick = "del" }) { Icon(Icons.Rounded.Delete, "Delete") } }) {
        item { Hero(color = note(4), seed = d.id.toInt() + 5) { HeroAmount(if (f.outstanding > 0) "Still to receive" else "Agreed payment", if (f.outstanding > 0) f.outstanding else f.agreed, d.currency); if (d.campaign.isNotBlank()) HeroNote(d.campaign) }; Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Pill(st.label, statusColor(st)); TextButton({ pick = "status" }) { Text("Change stage", color = F.c.accent) } }
            if (f.agreed > 0) { Spacer(Modifier.height(8.dp)); Progress(MoneyMath.ratioBp(f.gross, f.agreed)) }; Spacer(Modifier.height(16.dp))
            if (f.outstanding > 0 || d.agreed == 0L) Primary("Record a payment", Modifier.fillMaxWidth()) { pay = true }; Spacer(Modifier.height(10.dp))
            Secondary(if (d.invoiceNo.isBlank()) "Create an invoice" else "Share invoice ${d.invoiceNo}", Modifier.fillMaxWidth()) { if (p.bizName.isBlank()) { vm.say("Add your business name first. It goes on the invoice."); go("business") } else vm.act { val x = vm.repo.assignInvoice(d, today); ctx.shareFile(vm.exporter.invoice(x), "application/pdf") } } }
        item { Spacer(Modifier.height(16.dp)); Panel { listOf("Campaign" to d.campaign, "Type" to d.kind.label, "Platform" to d.platform, "Contact" to d.contact, "Email" to d.contactEmail, "Deliverables" to d.deliverables, "Posting date" to d.postDate?.let(p::date).orEmpty(), "Payment due" to d.dueDate?.let(p::date).orEmpty(), "Invoice" to d.invoiceNo, "Paid by" to d.method, "Notes" to d.notes).forEach { (k, v) -> if (v.isNotBlank()) KV(k, v) } } }
        if (mine.isNotEmpty()) { item { Section("Money received"); Panel { KV("Agreed", p.money.format(f.agreed, d.currency)); KV("Received before deductions", p.money.format(f.gross, d.currency)); KV("Processing fees", p.money.format(f.fees, d.currency)); KV("Tax withheld", p.money.format(f.tax, d.currency)); KV("In your account", p.money.format(f.net, d.currency), true, F.c.income) } }; items(mine, key = { it.id }) { x -> Line(p.date(x.date), "Fees ${p.money.format(x.fee, d.currency)}, tax ${p.money.format(x.tax, d.currency)}", { BadgeV(Icons.Rounded.South, F.c.income) }, onClick = { go("tx/${x.txId}") }) { Amount(x.gross - x.fee - x.tax, d.currency, color = F.c.income) } } }
        item { Section("Contract and files", "Attach") { attach.launch(arrayOf("application/pdf", "image/*")) }; if (files.isEmpty()) Note("Attach the contract or brief as a PDF or picture."); files.forEach { a -> Line(a.name, null, { BadgeV(Icons.Rounded.Description, F.c.info) }, onClick = { vm.act { vm.files.share(a)?.let { ctx.shareFile(it, a.mime, true) } ?: throw UserError("That file is missing.") } }) { IconButton({ vm.act("Removed") { vm.files.remove(a) } }) { Icon(Icons.Rounded.Close, "Remove ${a.name}", tint = F.c.muted) } } } }
    }
    if (pay) PaySheet(d, f) { pay = false }
    when (pick) { "status" -> Picker("Stage", listOf(DealStatus.NEGOTIATING, DealStatus.CONFIRMED, DealStatus.IN_PROGRESS, DealStatus.DELIVERED, DealStatus.INVOICED, DealStatus.CANCELLED).map { Option(it, it.label) }, { pick = "" }, d.status) { s -> vm.act { vm.repo.saveDeal(d.copy(status = s)) } }; "del" -> Confirm("Delete ${d.brand}?", "The deal and its details are removed. Deals with received payments can't be deleted.", "Delete", { pick = "" }) { vm.act("Deal deleted", back) { vm.repo.deleteDeal(d) } } }
}

@Composable
private fun PaySheet(d: Deal, f: DealFinancials, onDismiss: () -> Unit) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val acc = vm.accounts.asState().value.filter { !it.account.archived && !it.account.type.liability }; val fx by vm.fx.asState(); var g by remember { mutableStateOf<Long?>(f.outstanding) }; var fee by remember { mutableStateOf<Long?>(d.expectedFee.takeIf { f.gross == 0L }) }; var tax by remember { mutableStateOf<Long?>(d.expectedTax.takeIf { f.gross == 0L }) }; var on by remember { mutableStateOf(LocalDate.now()) }; var a by remember { mutableStateOf((acc.firstOrNull { it.account.currency == d.currency } ?: acc.firstOrNull())?.account?.id) }; var rate by remember { mutableStateOf("") }; var pick by remember { mutableStateOf(false) }; var link by remember { mutableStateOf<Long?>(null) }
    val net = (g ?: 0) - (fee ?: 0) - (tax ?: 0); val ac = acc.firstOrNull { it.account.id == a }?.account; val match by produceState(emptyList<Tx>(), g, fee, tax, on) { value = if ((g ?: 0) > 0) vm.repo.findDealMatches(d, net, g!!, on) else emptyList() }; val saved = ac?.let { fx.rate(d.currency, it.currency, on) }
    Sheet("Payment from ${d.brand}", onDismiss) {
        MoneyField("Paid by the brand", g, d.currency) { g = it }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MoneyField("Fees", fee, d.currency, Modifier.weight(1f)) { fee = it }; MoneyField("Tax withheld", tax, d.currency, Modifier.weight(1f)) { tax = it } }; KV("Arrives in your account", p.money.format(net, d.currency), true, if (net < 0) F.c.expense else F.c.income)
        if (match.isNotEmpty()) { Text("Already recorded?", style = F.t.titleSmall); Note("These income entries look like this payment. Link one so it isn't counted twice."); match.take(3).forEach { t -> Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(link == t.id, { link = if (link == t.id) null else t.id }); Text("${t.title}, ${p.money.format(t.amount, t.currency)}, ${p.date(t.date)}", style = F.t.bodyMedium) } } }
        if (link == null) { PickField("Into", ac?.name ?: "") { pick = true }; DateField("Date received", on) { on = it!! } }
        if (ac != null && ac.currency != d.currency) Field("1 ${d.currency} in ${ac.currency}", rate, number = true, hint = saved?.let { "Saved rate ${it.round(java.math.MathContext(6)).toPlainString()}. Leave empty to use it." } ?: "Enter the rate you were given.") { s -> rate = s.filter { it.isDigit() || it == '.' } }
        Primary("Save payment", Modifier.fillMaxWidth(), (g ?: 0) > 0 && net >= 0 && (a != null || link != null)) { vm.act("Payment recorded", onDismiss) { vm.repo.payDeal(d.id, g!!, fee ?: 0, tax ?: 0, a ?: 0, on, rate.toBigDecimalOrNull() ?: saved, link) } }
    }
    if (pick) Picker("Account", acc.map { Option(it.account.id, it.account.name, it.account.currency, it.account.icon, it.account.color) }, { pick = false }, a) { a = it }
}

@Composable
fun DealEdit(id: Long) {
    val vm = LocalVm.current; val back = LocalBack.current; var d by remember { mutableStateOf(if (id == 0L) Deal(brand = "", agreed = 0, currency = "USD") else null) }; var pick by remember { mutableStateOf("") }; LaunchedEffect(id) { if (id != 0L) d = vm.db.business().deal(id) }; val x = d ?: return
    Screen(if (id == 0L) "New deal" else "Edit deal", bottom = { Primary("Save deal", Modifier.fillMaxWidth().background(F.c.bg).navigationBarsPadding().padding(20.dp, 10.dp), x.brand.isNotBlank()) { vm.act("Deal saved", back) { vm.repo.saveDeal(x) } } }) {
        item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Brand", x.brand) { d = x.copy(brand = it) }; Field("Campaign", x.campaign) { d = x.copy(campaign = it) }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { PickField("Type", x.kind.label, Modifier.weight(1f)) { pick = "kind" }; PickField("Platform", x.platform, Modifier.weight(1f)) { pick = "plat" } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { key(x.currency) { MoneyField("Agreed payment", x.agreed, x.currency, Modifier.weight(1.4f)) { d = x.copy(agreed = it ?: 0) } }; PickField("Currency", x.currency, Modifier.weight(1f)) { pick = "cur" } }; PickField("Stage", x.status.label) { pick = "stage" }
            Field("Deliverables", x.deliverables, lines = 2, hint = "For example: 1 reel, 2 stories, link in bio for 7 days") { d = x.copy(deliverables = it) }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { DateField("Posting date", x.postDate, Modifier.weight(1f), true) { d = x.copy(postDate = it) }; DateField("Payment due", x.dueDate, Modifier.weight(1f), true) { d = x.copy(dueDate = it) } }
            Text("Contact", Modifier.padding(top = 8.dp), style = F.t.titleSmall); Field("Person", x.contact) { d = x.copy(contact = it) }; Field("Email", x.contactEmail, caps = false) { d = x.copy(contactEmail = it) }
            Text("Payment", Modifier.padding(top = 8.dp), style = F.t.titleSmall); Field("Method", x.method, hint = "Payoneer, Wise, PayPal, bank transfer") { d = x.copy(method = it) }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { key("f" + x.currency) { MoneyField("Expected fees", x.expectedFee, x.currency, Modifier.weight(1f)) { d = x.copy(expectedFee = it ?: 0) }; MoneyField("Expected tax", x.expectedTax, x.currency, Modifier.weight(1f)) { d = x.copy(expectedTax = it ?: 0) } } }; Field("Invoice number", x.invoiceNo, caps = false, hint = "Leave empty to number it automatically") { d = x.copy(invoiceNo = it) }; Field("Notes", x.notes, lines = 3) { d = x.copy(notes = it) }
        } }
    }
    when (pick) { "kind" -> Picker("Type", DealKind.entries.map { Option(it, it.label) }, { pick = "" }, x.kind) { d = x.copy(kind = it) }; "plat" -> Picker("Platform", Platforms.map { Option(it, it) }, { pick = "" }, x.platform) { d = x.copy(platform = it) }; "cur" -> CurrencyPicker({ pick = "" }, x.currency) { if (it != x.currency) d = x.copy(currency = it, agreed = 0, expectedFee = 0, expectedTax = 0) }; "stage" -> Picker("Stage", listOf(DealStatus.NEGOTIATING, DealStatus.CONFIRMED, DealStatus.IN_PROGRESS, DealStatus.DELIVERED, DealStatus.INVOICED, DealStatus.CANCELLED).map { Option(it, it.label) }, { pick = "" }, x.status) { d = x.copy(status = it) } }
}

// ---------------------------------------------------------------- investments

@Composable
fun InvestScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; vm.fx.asState().value; val h by vm.db.business().holdings().asState(emptyList()); val t by vm.db.business().trades().asState(emptyList()); val pr by vm.db.business().prices().asState(emptyList()); var add by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    val pos = remember(h, t) { h.map { x -> x to Portfolio.position(t.filter { it.holdingId == x.id }.map { it.core() }, x.price, x.currency) } }; fun b(m: Long, c: String) = vm.toBase(m, c) ?: 0
    val value = pos.sumOf { b(it.second.value, it.first.currency) }; val cost = pos.sumOf { b(it.second.cost, it.first.currency) }
    Screen(stringResource(R.string.investments), actions = { if (h.any { it.coinId.isNotBlank() }) IconButton({ busy = true; vm.act { try { vm.say("${vm.online.refreshCrypto()} prices updated from CoinGecko") } finally { busy = false } } }) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Refresh, "Update prices", tint = F.c.muted) } }, fab = { if (h.isNotEmpty()) Fab("Add holding") { add = true } }) {
        if (h.isEmpty()) item { Empty(Icons.AutoMirrored.Rounded.TrendingUp, "Track what you own", "Stocks, funds, crypto, gold, deposits or property. You set the price, and crypto can update itself.", "Add a holding") { add = true } }
        else item { val g = value - cost; Hero(color = note(6), seed = 8) { HeroAmount("Current value", value, p.base, true); Spacer(Modifier.height(4.dp)); Delta(g, if (cost > 0) MoneyMath.ratioBp(g, cost) else null, p.base, "unrealised", F.c.spark, F.c.heroDown, note(6)) }
            val hist = remember(pr, t, h) { val dates = (pr.map { it.date } + t.map { it.date }).distinct().sorted(); dates.map { d -> Pt(p.date(d), h.sumOf { x -> val tr = t.filter { it.holdingId == x.id && !it.date.isAfter(d) }.map { it.core() }; if (tr.isEmpty()) 0 else b(Portfolio.position(tr, pr.lastOrNull { it.holdingId == x.id && !it.date.isAfter(d) }?.price, x.currency).value, x.currency) }) } }; if (hist.size > 1) { Spacer(Modifier.height(10.dp)); LineChart(hist, height = 120.dp, format = { p.money.compact(it, p.base) }) }
            val al = pos.groupBy { it.first.asset }.map { (a, l) -> Slice(a.label, l.sumOf { b(it.second.value, it.first.currency) }, hue(a.ordinal)) }.filter { it.value > 0 }.sortedByDescending { it.value }; if (al.size > 1) { Section("Allocation"); Row(verticalAlignment = Alignment.CenterVertically) { Donut(al, Modifier.width(130.dp)); Spacer(Modifier.width(20.dp)); Column { al.forEach { Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(it.color, androidx.compose.foundation.shape.CircleShape)); Text("  ${it.label}  ${MoneyMath.ratioBp(it.value, value) / 100}%", style = F.t.bodySmall) } } } } }; Section("Holdings") }
        items(pos, key = { it.first.id }) { (x, q) -> Line(x.name, "${q.quantity.stripTrailingZeros().toPlainString()} ${x.symbol}".trim() + ", ${x.asset.label}", { BadgeV(Icons.Rounded.PieChart, hue(x.asset.ordinal)) }, onClick = { go("holding/${x.id}") }) { Amount(q.value, x.currency); Amount(q.unrealized, x.currency, style = F.t.bodySmall, color = if (q.unrealized < 0) F.c.expense else F.c.income, plus = true) } }
    }
    if (add) { var n by remember { mutableStateOf("") }; var sy by remember { mutableStateOf("") }; var asset by remember { mutableStateOf(AssetClass.STOCK) }; var c by remember { mutableStateOf(p.base) }; var coin by remember { mutableStateOf("") }; var pk by remember { mutableStateOf("") }
        Sheet("Add a holding", { add = false }) { PickField("Kind", asset.label) { pk = "a" }; Field("Name", n) { n = it }; Field("Symbol", sy, caps = false) { sy = it }; PickField("Currency", c) { pk = "c" }; if (asset == AssetClass.CRYPTO) Field("CoinGecko id", coin, caps = false, hint = "For live prices. For example: bitcoin or ethereum") { coin = it.lowercase().trim() }; Primary("Continue", Modifier.fillMaxWidth(), n.isNotBlank()) { vm.act { val id = vm.db.business().save(Holding(name = n.trim(), symbol = sy.trim().uppercase(), asset = asset, currency = c, coinId = coin)); add = false; go("holding/$id") } } }
        when (pk) { "a" -> Picker("Kind", AssetClass.entries.map { Option(it, it.label) }, { pk = "" }, asset) { asset = it }; "c" -> CurrencyPicker({ pk = "" }, c) { c = it } } }
}

@Composable
fun HoldingScreen(id: Long) {
    val vm = LocalVm.current; val back = LocalBack.current; val p = LocalPrefs.current; val all by vm.db.business().holdings().asState(emptyList()); val h = all.firstOrNull { it.id == id } ?: return; val trades by vm.db.business().trades().asState(emptyList()); val t = trades.filter { it.holdingId == id }; val pr by vm.db.business().prices().asState(emptyList()); val mine = pr.filter { it.holdingId == id }; val q = Portfolio.position(t.map { it.core() }, h.price, h.currency); var sheet by remember { mutableStateOf("") }
    Screen(h.name, actions = { IconButton({ sheet = "del" }) { Icon(Icons.Rounded.Delete, "Delete") } }) {
        item { val gr = note(h.asset.ordinal); Hero(color = gr, seed = h.id.toInt()) { HeroAmount("Current value", q.value, h.currency); Spacer(Modifier.height(4.dp)); Delta(q.unrealized, if (q.cost > 0) MoneyMath.ratioBp(q.unrealized, q.cost) else null, h.currency, "unrealised", F.c.spark, F.c.heroDown, gr) }; Spacer(Modifier.height(8.dp)); Note(h.priceAt?.let { "Price ${h.price!!.stripTrailingZeros().toPlainString()} ${h.currency}. Source: ${h.priceSource}, ${java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).let { z -> p.date(z.toLocalDate()) + " %02d:%02d".format(z.hour, z.minute) }}" } ?: "No price yet. Record a purchase or set one."); if (mine.size > 1) LineChart(mine.map { Pt(p.date(it.date), it.price.movePointRight(4).toLong()) }, height = 120.dp, format = { BigDecimal.valueOf(it, 4).stripTrailingZeros().toPlainString() })
            Spacer(Modifier.height(14.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Primary("Record a trade", Modifier.weight(1f)) { sheet = "trade" }; Secondary("Set price", Modifier.weight(1f)) { sheet = "price" } } }
        item { Spacer(Modifier.height(16.dp)); Panel { KV("Quantity", q.quantity.stripTrailingZeros().toPlainString()); KV("Average cost", q.averageCost.round(java.math.MathContext(8)).stripTrailingZeros().toPlainString() + " ${h.currency}"); KV("Cost", p.money.format(q.cost, h.currency)); KV("Realised gain", p.money.format(q.realized, h.currency, plus = true)); KV("Dividends", p.money.format(q.dividends, h.currency)); KV("Fees paid", p.money.format(q.fees, h.currency)); KV("Total return", p.money.format(q.totalReturn, h.currency, plus = true), true) } }
        if (t.isNotEmpty()) { item { Section("History") }; items(t.reversed(), key = { it.id }) { x -> Line(x.type.name.lowercase().replaceFirstChar(Char::uppercase), "${p.date(x.date)}, ${x.quantity.stripTrailingZeros().toPlainString()} at ${x.price.stripTrailingZeros().toPlainString()}") { Text(p.money.format(MoneyMath.toMinor(x.quantity.multiply(x.price), h.currency), h.currency), style = F.t.titleSmall) } } }
    }
    when (sheet) {
        "price" -> { var v by remember { mutableStateOf("") }; Sheet("Current price", { sheet = "" }) { Field("Price of one unit (${h.currency})", v, number = true) { v = it }; Primary("Save", Modifier.fillMaxWidth(), v.toBigDecimalOrNull()?.signum() == 1) { vm.act("Price updated", { sheet = "" }) { vm.repo.setPrice(h, v.toBigDecimal(), "You", LocalDate.now()) } } } }
        "trade" -> TradeSheet(h) { sheet = "" }
        "del" -> Confirm("Delete ${h.name}?", if (t.any { it.txId != null }) "Its linked transactions stay in your accounts. Delete those separately if you need to." else "Its trades and prices are removed.", "Delete", { sheet = "" }) { vm.act("Deleted", back) { vm.db.business().deleteTrades(id); vm.db.business().delete(h) } }
    }
}

@Composable
private fun TradeSheet(h: Holding, onDismiss: () -> Unit) {
    val vm = LocalVm.current; val acc = vm.accounts.asState().value.filter { !it.account.archived }; var ty by remember { mutableStateOf(TradeType.BUY) }; var qty by remember { mutableStateOf("") }; var pr by remember { mutableStateOf("") }; var fee by remember { mutableStateOf<Long?>(null) }; var on by remember { mutableStateOf(LocalDate.now()) }; var a by remember { mutableStateOf<Long?>(null) }; var pk by remember { mutableStateOf(false) }; val qv = qty.toBigDecimalOrNull(); val pv = pr.toBigDecimalOrNull()
    Sheet("Record a trade", onDismiss) { Segmented(listOf(TradeType.BUY to "Buy", TradeType.SELL to "Sell", TradeType.DIVIDEND to "Dividend"), ty) { ty = it }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field(if (ty == TradeType.DIVIDEND) "Units" else "Quantity", qty, Modifier.weight(1f), number = true) { qty = it }; Field(if (ty == TradeType.DIVIDEND) "Per unit" else "Price each", pr, Modifier.weight(1f), number = true) { pr = it } }; MoneyField("Fees", fee, h.currency) { fee = it }; DateField("Date", on) { on = it!! }; PickField(if (ty == TradeType.BUY) "Paid from" else "Received in", acc.firstOrNull { it.account.id == a }?.account?.name ?: "Don't change an account", onClear = if (a != null) ({ a = null }) else null) { pk = true }
        Note(if (ty == TradeType.DIVIDEND) "Dividends count as income." else "Buying and selling moves money. It is not counted as spending or income."); Primary("Save", Modifier.fillMaxWidth(), qv?.signum() == 1 && pv != null && pv.signum() >= 0) { vm.act("Trade saved", onDismiss) { vm.repo.trade(h, TradeRow(0, h.id, ty, on, qv!!, pv!!, fee ?: 0), a) } } }
    if (pk) Picker("Account", acc.map { Option(it.account.id, it.account.name, it.account.currency, it.account.icon, it.account.color) }, { pk = false }) { a = it }
}
