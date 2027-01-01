package com.nitincreates.finora.ui.insight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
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
import java.time.LocalDate
import java.time.YearMonth

private enum class Span(val label: String) { MONTH("Month"), QUARTER("3 months"), YEAR("Year"), FY("Fin. year"), CUSTOM("Custom") }
private fun YearMonth.short() = month.name.take(3).lowercase().replaceFirstChar(Char::uppercase)

@Composable
fun ReportsScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val ctx = LocalContext.current; val today = LocalDate.now(); val cats by vm.categories.asState(); val acc by vm.accounts.asState()
    var span by rememberSaveable { mutableStateOf(Span.MONTH) }; var shift by rememberSaveable { mutableIntStateOf(0) }; var a by remember { mutableStateOf(today.withDayOfMonth(1)) }; var b by remember { mutableStateOf(today) }; var scope by rememberSaveable { mutableIntStateOf(0) }; var only by remember { mutableStateOf(emptySet<Long>()) }; var tab by rememberSaveable { mutableIntStateOf(0) }; var sheet by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val r = when (span) { Span.MONTH -> DateRange.month(YearMonth.from(today).plusMonths(shift.toLong())); Span.QUARTER -> YearMonth.from(today).plusMonths(shift * 3L).let { DateRange(it.minusMonths(2).atDay(1), it.atEndOfMonth()) }; Span.YEAR -> DateRange.year(today.year + shift); Span.FY -> DateRange.financialYear(today.plusYears(shift.toLong()), p.fyStart); Span.CUSTOM -> DateRange(a, maxOf(a, b)) }
    val prevR = if (span == Span.CUSTOM) r.previous() else when (span) { Span.MONTH -> DateRange.month(YearMonth.from(r.start).minusMonths(1)); Span.QUARTER -> DateRange(r.start.minusMonths(3), r.start.minusDays(1)); else -> DateRange(r.start.minusYears(1), r.start.minusDays(1)) }; val lastYear = DateRange(r.start.minusYears(1), r.end.minusYears(1))
    fun keep(l: LedgerLine) = (only.isEmpty() || l.accountId in only) && (scope == 0 || l.business == (scope == 2))
    val raw by remember(r) { vm.repo.lines(r) }.asState(null); val lines = remember(raw, only, scope) { raw?.filter(::keep) }; val prev by remember(prevR) { vm.repo.lines(prevR) }.asState(emptyList()); val ly by remember(lastYear) { vm.repo.lines(lastYear) }.asState(emptyList())
    val parents = remember(cats) { cats.associate { it.id to it.parentId } }; val s = remember(lines) { Reports.summary(lines.orEmpty()) }; val ps = remember(prev, only, scope) { Reports.summary(prev.filter(::keep)) }; val ys = remember(ly, only, scope) { Reports.summary(ly.filter(::keep)) }
    fun fmt(v: Long) = if (p.hideBalances) "•••" else p.money.format(v, p.base, true)
    fun catName(id: Long?) = cats.firstOrNull { it.id == id }?.name ?: "Uncategorised"
    fun color(id: Long?) = hue(cats.firstOrNull { it.id == id }?.color ?: 9)

    Screen(stringResource(R.string.reports), actions = { IconButton({ sheet = "filter" }) { BadgedBox({ if (only.isNotEmpty() || scope != 0) Badge(containerColor = F.c.accent) }) { Icon(Icons.Rounded.FilterList, "Filter", tint = F.c.muted) } }; IconButton({ sheet = "export" }) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.IosShare, "Export", tint = F.c.muted) } }) {
        item { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Span.entries.forEach { x -> Chip(x.label, x == span) { span = x; shift = 0 } } } }
        item { if (span == Span.CUSTOM) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { DateField("From", a, Modifier.weight(1f)) { a = it!! }; DateField("To", b, Modifier.weight(1f)) { b = it!! } }
            else Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { IconButton({ shift-- }) { Icon(Icons.Rounded.ChevronLeft, "Earlier") }; Text(if (span == Span.MONTH) "${r.start.month.name.lowercase().replaceFirstChar(Char::uppercase)} ${r.start.year}" else "${p.date(r.start)} to ${p.date(r.end)}", Modifier.weight(1f), style = F.t.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center); IconButton({ shift++ }, enabled = shift < 0) { Icon(Icons.Rounded.ChevronRight, "Later") } } }
        item { Row(Modifier.padding(top = 12.dp)) { Stat(stringResource(R.string.income), s.income, F.c.income, Modifier.weight(1f), small = true); Stat(stringResource(R.string.expenses), s.expense, F.c.expense, Modifier.weight(1f), small = true); Stat(stringResource(R.string.saved), s.savings, F.c.ink, Modifier.weight(1f), small = true) }; Spacer(Modifier.height(16.dp)); Segmented(listOf(0 to "Spending", 1 to "Cash flow", 2 to "Trends", 3 to "Details"), tab) { tab = it } }
        val l = lines
        if (l == null) item { Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator() } }
        else if (l.isEmpty() && tab != 2) item { Empty(Icons.Rounded.QueryStats, "Nothing in this period", "Pick another period or add transactions.") }
        else when (tab) {
            0 -> { item { CategoryDonut(l, s, parents, ::catName, ::color, ::fmt, r, go) }; item { Heat(l, r, go, ::fmt) }; item { Weekday(l, ::fmt) } }
            1 -> { item { Section("How money moved"); val lk = remember(l, cats) { Reports.sankey(l, ::catName, parents) }; Sankey(lk, format = ::fmt, colorOf = { n -> cats.firstOrNull { it.name == n }?.let { hue(it.color) } ?: when (n) { "Saved" -> Hues[0]; "From savings" -> Hues[7]; else -> Hues[9] } }) { n -> cats.firstOrNull { it.name == n }?.let { go("list?q=" + filterArg(cat = it.id, r = r)) } }; Note("Tap a stream to see its transactions.") }
                item { Section("Income sources"); Reports.byCategory(l, Flow.INCOME, parents).forEach { (id, v) -> val c = cats.firstOrNull { it.id == id }; Line(catName(id), "${MoneyMath.ratioBp(v, s.income) / 100}%", { Badge(c?.icon ?: "tag", c?.color ?: 9) }, onClick = { go("list?q=" + filterArg(id, r, Flow.INCOME)) }) { Amount(v, p.base, color = F.c.income) } } }
                item { Section("Profit and loss by month"); val m = Reports.monthly(l, YearMonth.from(r.start), YearMonth.from(r.end)); m.entries.reversed().filter { it.value.income != 0L || it.value.expense != 0L }.forEach { (k, v) -> Line("${k.month.name.lowercase().replaceFirstChar(Char::uppercase)} ${k.year}", "${fmt(v.income)} in, ${fmt(v.expense)} out", onClick = { go("list?q=" + filterArg(r = DateRange.month(k))) }) { Amount(v.savings, p.base, color = if (v.savings < 0) F.c.expense else F.c.income, plus = true); Text(if (v.income > 0) "${v.savingsRateBp / 100}% saved" else "", style = F.t.bodySmall, color = F.c.muted) } } } }
            2 -> { item { Trends(today, only, scope, go) }; item { Section("Compared"); Compare("Previous period", s, ps, ::fmt); Spacer(Modifier.height(10.dp)); Compare("Same period last year", s, ys, ::fmt) } }
            else -> { item { Merchants(l, r, go) }; item { Highest(r, only, scope, go) } }
        }
    }
    when (sheet) {
        "filter" -> Sheet("Filter reports", { sheet = "" }) { Segmented(listOf(0 to "All", 1 to "Personal", 2 to "Business"), scope) { scope = it }; Text("Accounts", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("All", only.isEmpty()) { only = emptySet() }; acc.forEach { x -> Chip(x.account.name, x.account.id in only) { only = if (x.account.id in only) only - x.account.id else only + x.account.id } } }; Primary("Done", Modifier.fillMaxWidth()) { sheet = "" } }
        "export" -> Sheet("Export ${p.date(r.start)} to ${p.date(r.end)}", { sheet = "" }) { Note("Exports include every account. The file is not encrypted, so share it carefully."); listOf("PDF report" to "application/pdf", "Excel workbook" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "CSV transactions" to "text/csv").forEach { (n, m) -> Secondary(n, Modifier.fillMaxWidth()) { sheet = ""; busy = true; vm.act { try { ctx.shareFile(when (m) { "application/pdf" -> vm.exporter.reportPdf(r); "text/csv" -> vm.exporter.csv(r); else -> vm.exporter.xlsx(r) }, m) } finally { busy = false } } } } }
    }
}

@Composable
private fun CategoryDonut(l: List<LedgerLine>, s: Summary, parents: Map<Long, Long?>, name: (Long?) -> String, color: (Long?) -> androidx.compose.ui.graphics.Color, fmt: (Long) -> String, r: DateRange, go: (String) -> Unit) {
    val p = LocalPrefs.current; var pie by rememberSaveable { mutableStateOf(false) }; var sel by remember(l) { mutableStateOf<Int?>(null) }; val by = Reports.byCategory(l, Flow.EXPENSE, parents).filter { it.second > 0 }; if (by.isEmpty()) { Note("No spending in this period."); return }
    val top = by.take(7); val rest = by.drop(7).sumOf { it.second }; val slices = top.map { Slice(name(it.first), it.second, color(it.first), it.first) } + if (rest > 0) listOf(Slice("Other", rest, Hues[9])) else emptyList()
    Section("Where it went", if (pie) "Show as ring" else "Show as pie") { pie = !pie }
    Box(Modifier.fillMaxWidth(), Alignment.Center) { Donut(slices, Modifier.width(256.dp), if (pie) 0f else .72f, sel, { sel = it }) { Column(horizontalAlignment = Alignment.CenterHorizontally) { val x = sel?.let { slices.getOrNull(it) }; Text(x?.label ?: "Spent", style = F.t.bodySmall, color = F.c.muted); Amount(x?.value ?: s.expense, p.base, style = F.t.titleLarge); if (x != null) Text("${MoneyMath.ratioBp(x.value, s.expense) / 100}%", style = F.t.labelMedium, color = F.c.muted) } } }
    Spacer(Modifier.height(8.dp)); val cats by LocalVm.current.categories.asState()
    by.forEach { (id, v) -> val c = cats.firstOrNull { it.id == id }; Line(name(id), "${MoneyMath.ratioBp(v, s.expense) / 100}% of spending", { Badge(c?.icon ?: "tag", c?.color ?: 9) }, onClick = { go("list?q=" + filterArg(id, r, Flow.EXPENSE)) }) { Amount(v, p.base) } }
}

@Composable
private fun Heat(l: List<LedgerLine>, r: DateRange, go: (String) -> Unit, fmt: (Long) -> String) {
    val p = LocalPrefs.current; val d = remember(l) { Reports.daily(l, r, Flow.EXPENSE) }; var sel by remember(r) { mutableStateOf<LocalDate?>(null) }; Section("Spending by day"); val max = d.maxByOrNull { it.value }
    Text(sel?.let { "${p.date(it)}: ${fmt(d[it] ?: 0)}" } ?: max?.takeIf { it.value > 0 }?.let { "Highest: ${p.date(it.key)}, ${fmt(it.value)}" } ?: "", style = F.t.bodySmall, color = F.c.muted); Spacer(Modifier.height(10.dp))
    if (r.days <= 62) Box(Modifier.widthIn(max = 300.dp)) { Heatmap(r.start, r.end, d, selected = sel) { sel = it } } else Box(Modifier.horizontalScroll(rememberScrollState())) { Heatmap(r.start, r.end, d, Modifier.width((r.days / 7 * 17 + 30).dp), selected = sel) { sel = it } }
    sel?.let { x -> TextButton({ go("list?q=" + filterArg(r = DateRange(x, x))) }) { Text("See that day", color = F.c.accent) } }
}

@Composable
private fun Weekday(l: List<LedgerLine>, fmt: (Long) -> String) { val w = remember(l) { Reports.byWeekday(l) }; Section("By weekday"); var s by remember { mutableStateOf<Int?>(null) }; Text(s?.let { w.entries.elementAt(it).let { e -> "${e.key.name.lowercase().replaceFirstChar(Char::uppercase)}: ${fmt(e.value)}" } } ?: "Total spent on each weekday", style = F.t.bodySmall, color = F.c.muted); Bars(w.map { (d, v) -> BarGroup(d.name.take(3).lowercase().replaceFirstChar(Char::uppercase), listOf(v)) }, listOf(F.c.accent), height = 140.dp, selected = s, desc = "Spending by weekday") { s = if (s == it) null else it } }

@Composable
private fun Trends(today: LocalDate, only: Set<Long>, scope: Int, go: (String) -> Unit) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val acc by vm.accounts.asState(); val cats by vm.categories.asState(); var months by rememberSaveable { mutableIntStateOf(12) }; val m = YearMonth.from(today); val r = remember(months) { DateRange(m.minusMonths(months - 1L).atDay(1), m.atEndOfMonth()) }
    val raw by remember(r) { vm.repo.lines(r) }.asState(emptyList()); val l = remember(raw, only, scope) { raw.filter { (only.isEmpty() || it.accountId in only) && (scope == 0 || it.business == (scope == 2)) } }; val mm = remember(l) { Reports.monthly(l, m.minusMonths(months - 1L), m) }; val hist by produceState(emptyList<Pt>(), months, only, acc) { value = vm.repo.balanceHistory(DateRange(r.start, today), only, acc).map { (d, v) -> Pt(p.date(d), v) } }
    var pt by remember { mutableStateOf<Pt?>(null) }; var sel by remember { mutableStateOf<Int?>(null) }; Spacer(Modifier.height(16.dp)); Segmented(listOf(6 to "6 months", 12 to "12 months", 24 to "2 years"), months) { months = it; sel = null }
    Section("Balance history"); Text(pt?.label ?: "Today", style = F.t.bodySmall, color = F.c.muted); Amount((pt ?: hist.lastOrNull())?.value ?: 0, p.base, style = F.t.headlineMedium); if (hist.size > 1) LineChart(hist, format = { p.money.compact(it, p.base) }) { pt = it }; Note("Account balances at today's exchange rates. Investments and debts tracked separately are not in this line.")
    Section("Income and expenses"); val e = sel?.let { mm.entries.elementAtOrNull(it) }; Text(e?.let { if (p.hideBalances) it.key.toString() else "${it.key.short()} ${it.key.year}: ${p.money.format(it.value.income, p.base, true)} in, ${p.money.format(it.value.expense, p.base, true)} out" } ?: "Tap a month", style = F.t.bodySmall, color = F.c.muted); Bars(mm.map { (k, v) -> BarGroup(k.short(), listOf(v.income, v.expense)) }, listOf(F.c.income, F.c.expense), selected = sel, desc = "Income and expenses by month", scrub = true) { sel = if (sel == it) null else it }; Legend(listOf("Income" to F.c.income, "Expenses" to F.c.expense)); e?.let { TextButton({ go("list?q=" + filterArg(r = DateRange.month(it.key))) }) { Text("See ${it.key.short()}", color = F.c.accent) } }
    val rate = mm.filter { it.value.income > 0 }.map { (k, v) -> Pt("${k.short()} ${k.year}", v.savingsRateBp.toLong().coerceIn(-10_000, 10_000)) }; if (rate.size > 1) { var q by remember { mutableStateOf<Pt?>(null) }; Section("Savings rate"); Text((q ?: rate.last()).let { "${it.label}: ${it.value / 100}% of income saved" }, style = F.t.bodySmall, color = F.c.muted); LineChart(rate, height = 110.dp, color = F.c.info, area = false, format = { "${it / 100}%" }) { q = it } }
    val par = cats.associate { it.id to it.parentId }; val top = Reports.byCategory(l, Flow.EXPENSE, par).filter { it.second > 0 }.take(5); if (top.isNotEmpty()) { Section("Top categories over time"); val by = l.groupBy { YearMonth.from(it.date) }; Bars(mm.keys.map { k -> val c = Reports.byCategory(by[k].orEmpty(), Flow.EXPENSE, par).toMap(); BarGroup(k.short(), top.map { c[it.first] ?: 0 }) }, top.map { t -> hue(cats.firstOrNull { it.id == t.first }?.color ?: 9) }, stacked = true, desc = "Top categories stacked by month"); Legend(top.map { t -> val c = cats.firstOrNull { it.id == t.first }; (c?.name ?: "Uncategorised") to hue(c?.color ?: 9) }) }
}

@Composable
private fun Compare(title: String, a: Summary, b: Summary, fmt: (Long) -> String) = Panel { Text(title, style = F.t.titleSmall); Spacer(Modifier.height(6.dp)); listOf(Triple("Income", a.income, b.income), Triple("Expenses", a.expense, b.expense), Triple("Saved", a.savings, b.savings)).forEach { (n, x, y) -> val c = Reports.changeBp(x, y); KV(n, "${fmt(y)} to ${fmt(x)}" + (c?.let { "  ${if (it > 0) "+" else if (it < 0) "−" else ""}${kotlin.math.abs(it) / 100}%" } ?: "")) }; if (b.income == 0L && b.expense == 0L) Note("There is no data for that period.") }

@Composable
private fun Merchants(l: List<LedgerLine>, r: DateRange, go: (String) -> Unit) { val m = remember(l) { Reports.byMerchant(l) }; val top = m.firstOrNull()?.second ?: 0; Section("Merchants"); if (m.isEmpty()) Note("Add a merchant to your expenses to see them here."); m.take(12).forEach { (n, v) -> Column(Modifier.clickable { go("list?q=" + filterArg(r = r, merchant = n)) }.padding(vertical = 8.dp)) { Row { Text(n, Modifier.weight(1f), style = F.t.bodyLarge, maxLines = 1); Amount(v, LocalPrefs.current.base, style = F.t.titleSmall) }; Spacer(Modifier.height(6.dp)); Progress(MoneyMath.ratioBp(v, top), height = 5.dp) } } }

@Composable
private fun Highest(r: DateRange, only: Set<Long>, scope: Int, go: (String) -> Unit) { val vm = LocalVm.current; val t by produceState(emptyList<Tx>(), r, only, scope) { value = vm.db.tx().searchOnce(androidx.sqlite.db.SimpleSQLiteQuery("SELECT * FROM tx WHERE deletedAt IS NULL AND type = 'EXPENSE' AND status != 'PENDING' AND date BETWEEN ? AND ? ORDER BY baseAmount DESC LIMIT 60", arrayOf<Any>(r.start.toEpochDay(), r.end.toEpochDay()))).filter { (only.isEmpty() || it.accountId in only) && (scope == 0 || it.business == (scope == 2)) }.take(10) }; Section("Highest expenses"); t.forEach { com.nitincreates.finora.ui.tx.TxLine(it) { go("tx/${it.id}") } } }
