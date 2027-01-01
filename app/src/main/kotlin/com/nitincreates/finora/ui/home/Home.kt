package com.nitincreates.finora.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.ui.*
import com.nitincreates.finora.ui.kit.*
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Every dashboard block, in one list, so the editor and the home screen can never disagree. */
enum class Widget(val key: String, val title: String) {
    WORTH("worth", "Net worth"), MONTH("month", "This month"), ACCOUNTS("accounts", "Accounts"), BUDGETS("budgets", "Budgets"), DUE("due", "Upcoming bills"), TREND("trend", "Income and expenses"),
    CATEGORIES("categories", "Top categories"), RECENT("recent", "Recent transactions"), CREATOR("creator", "Creator payments"), GOALS("goals", "Goals"), PENDING("pending", "Pending income"), FORECAST("forecast", "Cash flow forecast"),
    HEALTH("health", "Financial health"), INVEST("invest", "Investments"), COMPARE("compare", "Compared with last month"), DAILY("daily", "Daily spending"),
}

@Composable
fun HomeScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val prefs = LocalPrefs.current; val today = LocalDate.now()
    val boards by vm.db.catalog().boards().asState(emptyList()); val board = boards.firstOrNull { it.selected } ?: boards.firstOrNull()
    val months = board?.months ?: 6; val only = remember(board) { unpackIds(board?.accountIds.orEmpty()) }
    val range = remember(today, months) { DateRange(YearMonth.from(today).minusMonths(maxOf(months, 3) - 1L).atDay(1), YearMonth.from(today).atEndOfMonth()) }
    val loaded by remember(range) { vm.repo.lines(range) }.asState(null); val all = loaded.orEmpty(); val lines = remember(all, only) { if (only.isEmpty()) all else all.filter { it.accountId in only } }
    val month = remember(today) { DateRange.month(today) }; val now = remember(lines) { lines.filter { it.date in month } }; val sum = remember(now) { Reports.summary(now) }
    val notices by vm.db.catalog().notices().asState(emptyList()); var pick by remember { mutableStateOf(false) }
    val money = vm.accounts.asState().value

    val listState = rememberLazyListState(); val lead = unpackList(board?.widgets ?: LedgerRepo.DEFAULT_WIDGETS).firstOrNull() == Widget.WORTH.key; val onHero by remember(lead) { derivedStateOf { lead && listState.firstVisibleItemIndex == 0 } }
    SystemIcons(onHero || F.c.dark); val tint = if (onHero) androidx.compose.ui.graphics.Color.White.copy(alpha = .9f) else F.c.muted

    Screen(board?.name ?: "Finora", back = false, state = listState, hero = onHero, actions = {
        IconButton({ vm.act { vm.settings.update { it.copy(hideBalances = !it.hideBalances) } } }) { Icon(if (prefs.hideBalances) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (prefs.hideBalances) "Show balances" else "Hide balances", tint = tint) }
        IconButton({ go("notifications") }) { BadgedBox({ if (notices.any { !it.read }) Badge(containerColor = F.c.expense) }) { Icon(Icons.Rounded.Notifications, "Notifications", tint = tint) } }
        IconButton({ if (boards.size > 1) pick = true else go("boards") }) { Icon(Icons.Rounded.Tune, "Customise dashboard", tint = tint) }
    }) {
        val w = unpackList(board?.widgets ?: LedgerRepo.DEFAULT_WIDGETS).mapNotNull { k -> Widget.entries.firstOrNull { it.key == k } }
        w.forEach { x -> item(x.key) {
            when (x) {
                Widget.WORTH -> WorthBlock(only, months, lead)
                Widget.MONTH -> if (loaded != null) MonthBlock(sum, now, month, today) else Loading(170)
                Widget.ACCOUNTS -> AccountsBlock(money.filter { !it.account.archived && (only.isEmpty() || it.account.id in only) })
                Widget.BUDGETS -> BudgetsBlock(all, today)
                Widget.DUE -> DueBlock(today)
                Widget.TREND -> TrendBlock(lines, today, months, board?.barChart ?: true)
                Widget.CATEGORIES -> CategoryBlock(now, month)
                Widget.RECENT -> RecentBlock(only)
                Widget.CREATOR -> CreatorBlock(today)
                Widget.GOALS -> GoalsBlock()
                Widget.PENDING -> PendingBlock()
                Widget.FORECAST -> ForecastBlock(lines, today)
                Widget.HEALTH -> HealthBlock(lines, today)
                Widget.INVEST -> InvestBlock()
                Widget.COMPARE -> CompareBlock(lines, today)
                Widget.DAILY -> DailyBlock(now, month)
            }
        } }
        if (w.isEmpty()) item { Empty(Icons.Rounded.Dashboard, "This dashboard is empty", "Choose what you want to see here.", "Add blocks") { go("boards") } }
    }
    if (pick) Picker("Dashboards", boards.map { Option(it.id, it.name) } + Option(-1L, "Edit dashboards", "Add, reorder or remove blocks"), { pick = false }, board?.id) { if (it == -1L) go("boards") else vm.act { vm.db.catalog().selectBoard(it) } }
}

@Composable
private fun Loading(height: Int, width: Int? = null) = Box(Modifier.padding(top = if (width == null) 22.dp else 4.dp).then(if (width == null) Modifier.fillMaxWidth() else Modifier.width(width.dp)).height(height.dp).clip(RoundedCornerShape(16.dp)).background(F.c.raised).semantics { contentDescription = "Loading" })

@Composable
private fun WorthBlock(only: Set<Long>, months: Int, lead: Boolean) {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val worth by vm.worth.asState(); val acc by vm.accounts.asState(); val today = LocalDate.now(); val count by vm.db.tx().count().asState(0)
    val hist by produceState(emptyList<Pt>(), only, months, count, acc, p.base) { value = vm.repo.balanceHistory(DateRange(today.minusMonths(months.toLong()), today), only, acc).map { (d, v) -> Pt(p.date(d), v) } }
    var scrub by remember { mutableStateOf<Pt?>(null) }; val w = worth; val white = androidx.compose.ui.graphics.Color.White; val soft = white.copy(alpha = .86f)
    val shape = if (lead) RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp) else RoundedCornerShape(26.dp)
    Column((if (lead) Modifier.bleed(20.dp) else Modifier.padding(top = 22.dp)).clip(shape).background(F.c.hero).engraved(4, white, .11f, .98f, .54f, .50f).padding(horizontal = 20.dp).padding(top = if (lead) 6.dp else 20.dp, bottom = 20.dp)) {
        Text(scrub?.label ?: if (only.isEmpty()) stringResource(R.string.net_worth) else "Selected accounts", style = F.t.bodyMedium, color = soft)
        val shown = scrub?.value ?: if (only.isEmpty()) w?.net ?: 0 else hist.lastOrNull()?.value ?: 0
        // Never show a zero balance while the real one is still loading.
        if (w == null && scrub == null) Box(Modifier.padding(top = 4.dp).size(220.dp, 52.dp).clip(RoundedCornerShape(14.dp)).background(white.copy(alpha = .16f)).semantics { contentDescription = "Loading" }) else Amount(shown, p.base, style = F.t.displayLarge, color = white, roll = scrub == null)
        val moved = hist.size > 1 && hist.any { it.value != hist[0].value }
        if (moved) { val end = scrub ?: hist.last(); val first = hist.first(); Box(Modifier.heightIn(min = 22.dp), Alignment.CenterStart) { Delta(end.value - first.value, Reports.changeBp(end.value, first.value), p.base, "since ${first.label}", F.c.spark, F.c.heroDown, F.c.hero) }
            Spacer(Modifier.height(10.dp)); LineChart(hist, height = 138.dp, color = F.c.spark, ground = F.c.hero, ink = white, format = { if (p.hideBalances) "hidden" else p.money.format(it, p.base, true) }) { scrub = it } }
        if (w != null) { Spacer(Modifier.height(14.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf(stringResource(R.string.available) to w.liquid, "Owed" to w.liabilities).forEach { (l, v) -> Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .20f)).padding(13.dp, 10.dp)) { Text(l, style = F.t.bodySmall, color = soft); Amount(v, p.base, style = F.t.titleMedium, color = white) } } } }
        if (w != null && w.missingRates.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .25f)).clickable { go("converter") }.padding(12.dp)) { Text("Not included: ${w.missingRates.joinToString()}. Tap to add an exchange rate.", style = F.t.bodySmall, color = F.c.spark) }
        if (moved && only.isEmpty()) Text("The line shows account balances. Drag to see any day.", Modifier.padding(top = 10.dp), style = F.t.bodySmall, color = soft)
    }
}

@Composable
private fun MonthBlock(s: Summary, now: List<LedgerLine>, r: DateRange, today: LocalDate) {
    val p = LocalPrefs.current; val go = LocalGo.current
    Panel(Modifier.padding(top = 22.dp), { go("reports") }) {
        Row { Text(stringResource(R.string.this_month), Modifier.weight(1f), style = F.t.titleSmall, color = F.c.muted); if (s.income > 0) Pill("${s.savingsRateBp / 100}% saved", if (s.savings >= 0) F.c.income else F.c.expense) }
        Spacer(Modifier.height(14.dp))
        if (s.income > 0 || s.expense > 0) { InOutBar(s); Spacer(Modifier.height(16.dp)) }
        Row { Stat(stringResource(R.string.income), s.income, F.c.income, Modifier.weight(1f)); Stat(stringResource(R.string.expenses), s.expense, F.c.expense, Modifier.weight(1f)) }
        Spacer(Modifier.height(14.dp)); Row { Stat(stringResource(R.string.saved), s.savings, F.c.ink, Modifier.weight(1f)); Stat("Average a day", Reports.dailyAverage(s.expense, r, today), F.c.ink, Modifier.weight(1f)) }
    }
}
/** The whole bar is the larger of money in and money out, so what was spent and what was kept read at a glance. */
@Composable
private fun InOutBar(s: Summary) {
    val whole = maxOf(s.income, s.expense).coerceAtLeast(1); val spent = (s.expense.coerceAtLeast(0).toFloat() / whole).coerceIn(0f, 1f); val f by androidx.compose.animation.core.animateFloatAsState(spent, androidx.compose.animation.core.spring(.9f, 160f), label = "spent")
    val out = F.c.expense; val kept = F.c.income; val short = s.expense > s.income; val share = if (short) (s.income.toFloat() / whole) else 1f
    Canvas(Modifier.fillMaxWidth().height(14.dp).semantics { contentDescription = if (short) "Spent more than came in" else "Spent ${(spent * 100).toInt()} percent of income" }) {
        val gap = 3.dp.toPx(); val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2); val x = size.width * f
        fun bar(c: androidx.compose.ui.graphics.Color, a: Float, b: Float) { if (b - a > 1f) drawRoundRect(c, androidx.compose.ui.geometry.Offset(a, 0f), androidx.compose.ui.geometry.Size(b - a, size.height), r) }
        if (short) { bar(out, 0f, size.width * share - gap); bar(out.copy(alpha = .45f), size.width * share, size.width) } else { bar(out, 0f, x - gap / 2); bar(kept, x + gap / 2, size.width) }
    }
}
@Composable fun Stat(label: String, v: Long, color: androidx.compose.ui.graphics.Color, m: Modifier = Modifier, currency: String = LocalPrefs.current.base, small: Boolean = false) = Column(m) { Text(label, style = F.t.bodySmall, color = F.c.muted); Amount(v, currency, style = if (small) F.t.titleSmall else F.t.titleLarge, color = color) }

@Composable
private fun AccountsBlock(a: List<AccountBalance>) {
    val go = LocalGo.current
    Section(stringResource(R.string.accounts), stringResource(R.string.see_all)) { go("accounts") }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        a.forEach { x -> NoteCard(x.account.name, x.account.type.label, x.account.icon, x.account.color, x.account.id.toInt(), x.balance, x.account.currency) { go("account/${x.account.id}") } }
        Column(Modifier.width(110.dp).height(124.dp).clip(RoundedCornerShape(18.dp)).background(F.c.raised).clickable { go("accountEdit/0") }, Arrangement.Center, Alignment.CenterHorizontally) { Icon(Icons.Rounded.Add, null, tint = F.c.muted); Text("Add account", style = F.t.labelMedium, color = F.c.muted) }
    }
}

@Composable
private fun BudgetsBlock(trigger: Any, today: LocalDate) {
    val vm = LocalVm.current; val go = LocalGo.current; val b by vm.db.plan().budgets().asState(emptyList())
    Section(stringResource(R.string.budgets), if (b.isEmpty()) "Create" else stringResource(R.string.see_all)) { go("budgets") }
    if (b.isEmpty()) Note("Set a monthly limit to see what is safe to spend each day.")
    val st by produceState(emptyMap<Long, BudgetStatus>(), b, trigger) { value = b.take(4).associate { it.id to vm.repo.budgetStatus(it, today) } }
    b.take(4).forEach { x -> st[x.id]?.let { s -> Column(Modifier.fillMaxWidth().clickable { go("budgets") }.padding(vertical = 9.dp)) {
        Row { Text(x.name, Modifier.weight(1f), style = F.t.titleSmall); Amount(kotlin.math.abs(s.remaining), x.currency, style = F.t.labelMedium, color = if (s.remaining < 0) F.c.expense else F.c.ink); Text(if (s.remaining < 0) " over" else " left", style = F.t.labelMedium, color = F.c.muted) }
        Spacer(Modifier.height(8.dp)); Progress(s.usedBp, budgetColor(s))
    } } }
}
@Composable fun budgetColor(s: BudgetStatus) = if (s.usedBp >= 10_000) F.c.expense else if (s.usedBp >= 7_500 || s.willExceed) F.c.warn else F.c.accent

@Composable
private fun DueBlock(today: LocalDate) {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val f by vm.repo.due.asState { _, _ -> emptyList() }; val due = remember(f, today) { f(today.minusDays(60), today.plusDays(21)) }
    Section(stringResource(R.string.upcoming), if (due.isEmpty()) "Plan one" else stringResource(R.string.see_all)) { go("planned") }
    if (due.isEmpty()) Note("Nothing due in the next three weeks.")
    due.take(4).forEach { d -> Line(d.schedule.name, if (d.date.isBefore(today)) "Overdue since ${p.date(d.date)}" else if (d.date == today) "Due today" else p.date(d.date), { BadgeV(if (d.schedule.subscription) Icons.Rounded.Autorenew else Icons.Rounded.Event, if (d.date.isBefore(today)) F.c.expense else F.c.info) }, onClick = { go("planned") }) { Amount(d.schedule.amount, d.schedule.currency, color = if (d.schedule.type == TxType.INCOME) F.c.income else F.c.ink) } }
}

@Composable
private fun TrendBlock(l: List<LedgerLine>, today: LocalDate, months: Int, bars: Boolean) {
    val p = LocalPrefs.current; val go = LocalGo.current; val m = YearMonth.from(today); val d = remember(l, months) { Reports.monthly(l, m.minusMonths(months - 1L), m) }; var sel by remember { mutableStateOf<Int?>(null) }
    if (l.isEmpty()) return
    Section("Income and expenses", "Reports") { go("reports") }
    val e = sel?.let { d.entries.elementAtOrNull(it) }
    Text(e?.let { "${it.key.month.name.lowercase().replaceFirstChar(Char::uppercase)}: ${if (p.hideBalances) "hidden" else p.money.format(it.value.income, p.base, true) + " in, " + p.money.format(it.value.expense, p.base, true) + " out"}" } ?: "Last $months months", style = F.t.bodySmall, color = F.c.muted); Spacer(Modifier.height(10.dp))
    if (bars) Bars(d.map { (k, v) -> BarGroup(k.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase), listOf(v.income, v.expense)) }, listOf(F.c.income, F.c.expense), selected = sel, desc = "Income and expenses for $months months", scrub = true) { sel = if (sel == it) null else it }
    else LineChart(d.map { (k, v) -> Pt(k.toString(), v.expense) }, color = F.c.expense, format = { p.money.compact(it, p.base) }) { pt -> sel = pt?.let { d.keys.indexOfFirst { k -> k.toString() == pt.label } } }
    if (bars) Legend(listOf("Income" to F.c.income, "Expenses" to F.c.expense))
}

@Composable
private fun CategoryBlock(now: List<LedgerLine>, r: DateRange) {
    val vm = LocalVm.current; val go = LocalGo.current; val cats by vm.categories.asState(); val top = remember(now, cats) { Reports.byCategory(now, Flow.EXPENSE, cats.associate { it.id to it.parentId }).filter { it.second > 0 } }; if (top.isEmpty()) return
    val tot = top.sumOf { it.second }; Section("Where it went", "Reports") { go("reports") }
    top.take(5).forEach { (id, v) -> val c = cats.firstOrNull { it.id == id }; Line(c?.name ?: "Uncategorised", null, { Badge(c?.icon ?: "tag", c?.color ?: 9) }, onClick = { go("list?q=" + filterArg(cat = id, r = r)) }) { Amount(v, LocalPrefs.current.base); Text("${MoneyMath.ratioBp(v, tot) / 100}%", style = F.t.bodySmall, color = F.c.muted) } }
}

@Composable
private fun RecentBlock(only: Set<Long>) {
    val vm = LocalVm.current; val go = LocalGo.current; val t by remember { vm.db.tx().recent(30) }.asState(emptyList()); val show = t.filter { only.isEmpty() || it.accountId in only }.take(6)
    Section(stringResource(R.string.recent), if (show.isEmpty()) null else stringResource(R.string.see_all)) { go("activity") }
    if (show.isEmpty()) Empty(Icons.AutoMirrored.Rounded.ReceiptLong, "No transactions yet", "Add your first one. It takes a few seconds.", "Add transaction") { go("add") }
    show.forEach { com.nitincreates.finora.ui.tx.TxLine(it) { go("tx/${it.id}") } }
}

@Composable
private fun CreatorBlock(today: LocalDate) {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val deals by vm.db.business().deals().asState(emptyList()); val pays by vm.db.business().dealPayments().asState(emptyList()); vm.fx.asState().value
    if (deals.isEmpty()) return; val by = pays.groupBy { it.dealId }
    val open = deals.map { d -> val f = Creator.financials(d.agreed, by[d.id].orEmpty().map { it.core() }); Triple(d, f, Creator.effectiveStatus(d.status, f, d.dueDate, today)) }.filter { Creator.receivable(it.third, it.second) > 0 }
    Section("Brand payments", "Creator") { go("creator") }
    if (open.isEmpty()) { Note("No brand owes you money right now."); return }
    Hero(Modifier.clickable { go("creator") }, note(4), 6) { HeroAmount("Still to receive", open.sumOf { vm.toBase(it.second.outstanding, it.first.currency) ?: 0 }, p.base, style = F.t.headlineLarge); val late = open.count { it.third == DealStatus.OVERDUE }; HeroNote("${open.size} open${if (late > 0) ", $late overdue" else ""}. Not counted as income until it arrives.") }
}

@Composable
private fun GoalsBlock() {
    val vm = LocalVm.current; val go = LocalGo.current; val g by vm.db.plan().goals().asState(emptyList()); val m by vm.db.plan().goalMoves().asState(emptyList()); val live = g.filter { !it.archived }; if (live.isEmpty()) return
    Section(stringResource(R.string.goals), stringResource(R.string.see_all)) { go("goals") }
    live.take(3).forEach { x -> val saved = m.filter { it.goalId == x.id }.sumOf { it.amount }; Row(Modifier.fillMaxWidth().clickable { go("goals") }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Badge(x.icon, x.color); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Row { Text(x.name, Modifier.weight(1f), style = F.t.titleSmall); Text("${MoneyMath.ratioBp(saved, x.target) / 100}%", style = F.t.labelMedium, color = F.c.muted) }; Spacer(Modifier.height(7.dp)); Progress(MoneyMath.ratioBp(saved, x.target), hue(x.color)) } } }
}

@Composable
private fun PendingBlock() {
    val vm = LocalVm.current; val go = LocalGo.current; val t by vm.db.tx().pending().asState(emptyList()); val inc = t.filter { it.type == TxType.INCOME }
    Section("Pending income"); if (inc.isEmpty()) Note("No income is waiting to arrive. Pending entries never count towards balances.")
    inc.take(4).forEach { com.nitincreates.finora.ui.tx.TxLine(it) { go("tx/${it.id}") } }
}

@Composable
private fun ForecastBlock(l: List<LedgerLine>, today: LocalDate) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val worth by vm.worth.asState(); val f by vm.repo.due.asState { _, _ -> emptyList() }; val liquid = worth?.liquid ?: return; vm.fx.asState().value
    val r = DateRange(today, today.plusDays(30)); val avg = remember(l, today) { val w = DateRange(today.minusDays(60), today.minusDays(1)); val x = l.filter { it.date in w }; if (x.isEmpty()) 0L else Reports.summary(x).expense.coerceAtLeast(0) / 60 }
    val pts = remember(f, liquid, avg) { var b = liquid; val due = f(today, r.end).groupBy { it.date }; (0..30).map { i -> val d = today.plusDays(i.toLong()); if (i > 0) b -= avg; due[d]?.forEach { x -> val v = vm.toBase(x.schedule.amount, x.schedule.currency) ?: 0; if (x.schedule.type != TxType.TRANSFER) b += v * x.schedule.type.sign }; Pt(p.date(d), b) } }
    var s by remember { mutableStateOf<Pt?>(null) }; Section("Next 30 days")
    Text(s?.label ?: "Likely available on ${pts.last().label}", style = F.t.bodySmall, color = F.c.muted); Amount((s ?: pts.last()).value, p.base, style = F.t.headlineMedium, color = if ((s ?: pts.last()).value < 0) F.c.expense else F.c.ink)
    LineChart(pts, height = 120.dp, color = F.c.info, format = { p.money.compact(it, p.base) }) { s = it }; Note("Planned payments plus your average daily spending over the last 60 days (${if (p.hideBalances) "hidden" else p.money.format(avg, p.base, true)}). An estimate, not a promise.")
}

@Composable
private fun HealthBlock(l: List<LedgerLine>, today: LocalDate) {
    val vm = LocalVm.current; val w = vm.worth.asState().value ?: return; val m = YearMonth.from(today); val prev = Reports.monthly(l, m.minusMonths(3), m.minusMonths(1)).values.filter { it.income > 0 || it.expense > 0 }
    Section("Financial health"); if (prev.isEmpty()) { Note("This appears after your first full month."); return }
    val h = Reports.health(Summary(prev.sumOf { it.income } / prev.size, prev.sumOf { it.expense } / prev.size), w.liquid, w.assets, w.liabilities)
    Panel { Row(verticalAlignment = Alignment.Bottom) { Text("${h.score}", style = F.t.displayMedium); Text(" of 100", Modifier.padding(bottom = 7.dp), style = F.t.bodyMedium, color = F.c.muted) }; Spacer(Modifier.height(8.dp)); Progress(h.score * 100, if (h.score >= 60) F.c.accent else F.c.warn); Spacer(Modifier.height(10.dp)); h.notes.forEach { Note(it) } }
}

@Composable
private fun InvestBlock() {
    val vm = LocalVm.current; val go = LocalGo.current; val w = vm.worth.asState().value ?: return; if (w.invested == 0L) return
    Section(stringResource(R.string.investments), "Open") { go("invest") }; Panel(onClick = { go("invest") }) { Text("Current value", style = F.t.bodySmall, color = F.c.muted); Amount(w.invested, LocalPrefs.current.base, style = F.t.headlineMedium) }
}

@Composable
private fun CompareBlock(l: List<LedgerLine>, today: LocalDate) {
    val p = LocalPrefs.current; val day = today.dayOfMonth; val pm = YearMonth.from(today).minusMonths(1); val a = Reports.summary(l.filter { it.date in DateRange(today.withDayOfMonth(1), today) }); val b = Reports.summary(l.filter { it.date in DateRange(pm.atDay(1), pm.atDay(minOf(day, pm.lengthOfMonth()))) })
    Section("Compared with last month"); Note("Both months up to day $day.")
    listOf(Triple("Income", a.income, b.income), Triple("Expenses", a.expense, b.expense)).forEach { (n, x, y) -> val c = Reports.changeBp(x, y); Line(n, c?.let { "${if (it > 0) "Up" else if (it < 0) "Down" else "Same,"} ${kotlin.math.abs(it) / 100}%" } ?: "Nothing to compare yet") { Amount(x, p.base); Row { Text("was ", style = F.t.bodySmall, color = F.c.muted); Amount(y, p.base, style = F.t.bodySmall, color = F.c.muted) } } }
}

@Composable
private fun DailyBlock(now: List<LedgerLine>, r: DateRange) {
    val p = LocalPrefs.current; val go = LocalGo.current; val d = remember(now) { Reports.daily(now, r, Flow.EXPENSE) }; Section("Daily spending")
    Bars(d.map { (k, v) -> BarGroup("${k.dayOfMonth}", listOf(v)) }, listOf(F.c.accent), height = 130.dp, desc = "Spending for each day of this month") { i -> val day = d.keys.elementAt(i); go("list?q=" + filterArg(r = DateRange(day, day))) }
}

// ---------------------------------------------------------------- dashboard editor

@Composable
fun BoardEditor() {
    val vm = LocalVm.current; val haptic = LocalHapticFeedback.current; val boards by vm.db.catalog().boards().asState(emptyList()); val b = boards.firstOrNull { it.selected } ?: boards.firstOrNull(); val acc by vm.accounts.asState()
    var order by remember(b?.id) { mutableStateOf(b?.let { unpackList(it.widgets) } ?: emptyList()) }; var add by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(false) }; var pickB by remember { mutableStateOf(false) }
    val state = rememberLazyListState(); var drag by remember { mutableStateOf<String?>(null) }; var dy by remember { mutableFloatStateOf(0f) }
    fun store(n: List<String>) { order = n; b?.let { x -> vm.act { vm.db.catalog().save(x.copy(widgets = packList(n))) } } }
    fun move(k: String, by: Int) { val i = order.indexOf(k); val j = (i + by).coerceIn(0, order.size - 1); if (i != j) { order = order.toMutableList().apply { add(j, removeAt(i)) }; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    if (b == null) return
    Screen("Dashboard", state = state, actions = { TextButton({ pickB = true }) { Text(b.name, color = F.c.accent); Icon(Icons.Rounded.ExpandMore, null, tint = F.c.accent) } }) {
        item("opts") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmented(listOf(3 to "3 months", 6 to "6 months", 12 to "12 months"), b.months) { m -> vm.act { vm.db.catalog().save(b.copy(months = m, widgets = packList(order))) } }
            Segmented(listOf(true to "Bars", false to "Line"), b.barChart) { x -> vm.act { vm.db.catalog().save(b.copy(barChart = x, widgets = packList(order))) } }
            val ids = unpackIds(b.accountIds); Text("Accounts shown", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("All", ids.isEmpty()) { vm.act { vm.db.catalog().save(b.copy(accountIds = "", widgets = packList(order))) } }; acc.filter { !it.account.archived }.forEach { a -> Chip(a.account.name, a.account.id in ids) { vm.act { vm.db.catalog().save(b.copy(accountIds = packList(if (a.account.id in ids) ids - a.account.id else ids + a.account.id), widgets = packList(order))) } } } }
        } }
        item("h") { Section("Blocks", "Add") { add = true }; Note("Press and hold a block, then drag it.") }
        itemsIndexed(order, key = { _, k -> k }) { _, k -> val w = Widget.entries.firstOrNull { it.key == k } ?: return@itemsIndexed; val on = drag == k
            Row(Modifier.fillMaxWidth().zIndex(if (on) 1f else 0f).then(if (on) Modifier.graphicsLayer { translationY = dy; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem()).padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(if (on) F.c.raised else F.c.surface)
                .semantics { customActions = listOf(CustomAccessibilityAction("Move up") { move(k, -1); store(order); true }, CustomAccessibilityAction("Move down") { move(k, 1); store(order); true }) }
                .pointerInput(k) { detectDragGesturesAfterLongPress({ drag = k; dy = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, { drag = null; dy = 0f; store(order) }, { drag = null; dy = 0f }) { c, a -> c.consume(); dy += a.y; val h = size.height.toFloat(); if (dy > h * .6f && order.indexOf(k) < order.size - 1) { move(k, 1); dy -= h } else if (dy < -h * .6f && order.indexOf(k) > 0) { move(k, -1); dy += h } } }
                .heightIn(min = 58.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.DragHandle, null, tint = F.c.muted); Spacer(Modifier.width(14.dp)); Text(w.title, Modifier.weight(1f), style = F.t.bodyLarge); IconButton({ store(order - k) }) { Icon(Icons.Rounded.Close, "Remove ${w.title}", tint = F.c.muted) } } }
    }
    if (add) Picker("Add a block", Widget.entries.filter { it.key !in order }.map { Option(it.key, it.title) }, { add = false }) { store(order + it) }
    if (pickB) Picker("Dashboards", boards.map { Option(it.id, it.name) } + Option(-1L, "New dashboard") + if (boards.size > 1) listOf(Option(-2L, "Delete \"${b.name}\"")) else emptyList(), { pickB = false }, b.id) { id -> when (id) { -1L -> name = true; -2L -> vm.act("Dashboard deleted") { vm.db.catalog().delete(b); vm.db.catalog().selectBoard(boards.first { it.id != b.id }.id) }; else -> vm.act { vm.db.catalog().selectBoard(id) } } }
    if (name) { var n by remember { mutableStateOf("") }; Sheet("New dashboard", { name = false }) { Field("Name", n) { n = it }; Primary("Create", Modifier.fillMaxWidth(), n.isNotBlank()) { vm.act { val id = vm.db.catalog().save(Board(0, n.trim(), "|worth|month|recent|")); vm.db.catalog().selectBoard(id) }; name = false } } }
}

/** Compact filter used when a chart opens the matching transactions: cat, from, to, flow, account, merchant. */
fun filterArg(cat: Long? = null, r: DateRange? = null, flow: Flow? = null, account: Long? = null, merchant: String? = null) = "c${cat ?: ""};f${r?.start?.toEpochDay() ?: ""};t${r?.end?.toEpochDay() ?: ""};w${flow?.name ?: ""};a${account ?: ""};m${merchant?.let { android.net.Uri.encode(it) } ?: ""}"
fun parseFilter(q: String): TxFilter { val m = q.split(';').filter { it.isNotEmpty() }.associate { it[0] to it.drop(1) }; fun l(c: Char) = m[c]?.toLongOrNull()
    return TxFilter(categoryIds = setOfNotNull(l('c')), from = l('f')?.let(LocalDate::ofEpochDay), to = l('t')?.let(LocalDate::ofEpochDay), flow = m['w']?.takeIf { it.isNotEmpty() }?.let(Flow::valueOf), accountIds = setOfNotNull(l('a')), merchant = m['m']?.let { android.net.Uri.decode(it) }.orEmpty()) }
