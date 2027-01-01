package com.nitincreates.finora.ui.plan

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.ui.*
import com.nitincreates.finora.ui.home.budgetColor
import com.nitincreates.finora.ui.home.filterArg
import com.nitincreates.finora.ui.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun PlanHub() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val today = LocalDate.now(); vm.fx.asState().value
    val sch by vm.db.plan().schedules().asState(emptyList()); val f by vm.repo.due.asState { _, _ -> emptyList() }; val debts by vm.db.plan().debts().asState(emptyList()); val pays by vm.db.plan().debtPayments().asState(emptyList()); val goals by vm.db.plan().goals().asState(emptyList()); val budgets by vm.db.plan().budgets().asState(emptyList())
    val end = YearMonth.from(today).atEndOfMonth(); val due = f(today.minusDays(60), end).filter { it.schedule.type == TxType.EXPENSE }; val total = due.sumOf { vm.toBase(it.schedule.amount, it.schedule.currency) ?: 0 }
    Screen(stringResource(R.string.plan), back = false) {
        item { Hero(seed = 2) { HeroAmount("Still to pay this month", total, p.base, true); HeroNote(if (due.isEmpty()) "No planned payments left this month." else "${due.size} planned payment${if (due.size > 1) "s" else ""} until ${p.date(end)}.") }; Spacer(Modifier.height(10.dp)) }
        item { NavLine(stringResource(R.string.budgets), if (budgets.isEmpty()) "Set limits and a safe daily amount" else "${budgets.size} active", Icons.Rounded.DonutLarge, hue(0)) { go("budgets") } }
        item { NavLine(stringResource(R.string.planned), "${sch.count { it.active }} active, ${sch.count { it.subscription && it.active }.let { "$it subscription${if (it == 1) "" else "s"}" }}", Icons.Rounded.EventRepeat, hue(2)) { go("planned") } }
        item { NavLine(stringResource(R.string.goals), if (goals.isEmpty()) "Set money aside for something" else "${goals.count { !it.archived }} in progress", Icons.Rounded.Flag, hue(4)) { go("goals") } }
        item { val b = debts.filter { !it.lent }.sumOf { vm.toBase(vm.repo.outstanding(it, pays), it.currency) ?: 0 }; NavLine(stringResource(R.string.debts), if (debts.isEmpty()) "Track money borrowed or lent" else if (p.hideBalances) "${debts.size} records" else "You owe ${p.money.format(b, p.base, true)}", Icons.Rounded.Handshake, hue(3)) { go("debts") } }
        item { NavLine(stringResource(R.string.calendar), "Bills, income and spending by day", Icons.Rounded.CalendarMonth, hue(6)) { go("calendar") } }
        item { NavLine(stringResource(R.string.investments), "Holdings, gains and allocation", Icons.Rounded.PieChart, hue(8)) { go("invest") } }
    }
}

// ---------------------------------------------------------------- budgets

@Composable
fun BudgetsScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; val today = LocalDate.now(); val b by vm.db.plan().budgets().asState(emptyList()); val n by vm.db.tx().count().asState(0); val cats by vm.categories.asState()
    val st by produceState(emptyMap<Long, BudgetStatus>(), b, n) { value = b.associate { it.id to vm.repo.budgetStatus(it, today) } }; var edit by remember { mutableStateOf<Budget?>(null) }
    fun new() = Budget(name = "", period = BudgetPeriod.MONTHLY, amount = 0, currency = p.base, start = today.withDayOfMonth(1))
    Screen(stringResource(R.string.budgets), fab = { if (b.isNotEmpty()) Fab("New budget") { edit = new() } }) {
        if (b.isEmpty()) item { Empty(Icons.Rounded.DonutLarge, "Decide what is enough", "A budget shows what you can still spend each day and warns you before you go over.", "Create a budget") { edit = new() } }
        items(b, key = { it.id }) { x -> val s = st[x.id]
            Panel(Modifier.padding(vertical = 7.dp), { edit = x }) {
                Row { Column(Modifier.weight(1f)) { Text(x.name, style = F.t.titleMedium); Text(listOfNotNull(x.period.label, "rolls over".takeIf { x.rollover }, x.tag.takeIf { it.isNotBlank() }?.let { "project $it" }).joinToString(", "), style = F.t.bodySmall, color = F.c.muted) }; if (s != null) Text("${s.usedBp / 100}%", style = F.t.titleMedium, color = budgetColor(s)) }
                if (s != null) {
                    Spacer(Modifier.height(12.dp)); Progress(s.usedBp, budgetColor(s), height = 10.dp); Spacer(Modifier.height(12.dp))
                    Row { Column(Modifier.weight(1f)) { Text(if (s.remaining >= 0) "Left" else "Over by", style = F.t.bodySmall, color = F.c.muted); Amount(kotlin.math.abs(s.remaining), x.currency, style = F.t.titleLarge, color = if (s.remaining < 0) F.c.expense else F.c.ink) }; Column(horizontalAlignment = Alignment.End) { Text("Safe each day", style = F.t.bodySmall, color = F.c.muted); Amount(s.dailyAllowance, x.currency, style = F.t.titleLarge) } }
                    Spacer(Modifier.height(8.dp)); if (!p.hideBalances) Note("Spent ${p.money.format(s.spent, x.currency, true)} of ${p.money.format(s.available, x.currency, true)}" + (if (s.carried != 0L) ", including ${p.money.format(s.carried, x.currency, true, true)} carried over" else "") + ".")
                    if (x.period != BudgetPeriod.DAILY && s.spent > 0) Note(if (p.hideBalances) "" else "Likely to finish at ${p.money.format(s.predicted, x.currency, true)}: your daily average so far, plus planned payments.", if (s.willExceed) F.c.warn else F.c.muted)
                    Text("See transactions", Modifier.clip(RoundedCornerShape(8.dp)).clickable { go("list?q=" + filterArg(cat = unpackIds(x.categoryIds).singleOrNull(), r = s.window, flow = Flow.EXPENSE)) }.padding(vertical = 8.dp), style = F.t.labelMedium, color = F.c.accent)
                }
            }
        }
        if (b.isNotEmpty()) item { BudgetHistory(b, today) }
    }
    edit?.let { BudgetSheet(it, cats) { edit = null } }
}

@Composable
private fun BudgetHistory(b: List<Budget>, today: LocalDate) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val m = b.firstOrNull { it.period == BudgetPeriod.MONTHLY } ?: return; val months = (5L downTo 0).map { YearMonth.from(today).minusMonths(it) }
    val v by produceState(emptyList<Long>(), m) { val parents = vm.categories.value.associate { it.id to it.parentId }; val l = vm.repo.linesOnce(DateRange(months.first().atDay(1), months.last().atEndOfMonth())); value = months.map { Budgets.spent(m.spec(p.weekStart), l, DateRange.month(it), parents) } }
    if (v.any { it > 0 }) { Section("${m.name}, last six months"); Bars(months.mapIndexed { i, x -> BarGroup(x.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase), listOf(v[i], m.amount)) }, listOf(F.c.accent, F.c.line), desc = "Spending against budget for six months"); Legend(listOf("Spent" to F.c.accent, "Budget" to F.c.line)) }
}

@Composable
private fun BudgetSheet(start: Budget, cats: List<Category>, onDismiss: () -> Unit) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val acc by vm.accounts.asState(); var b by remember { mutableStateOf(start) }; val ids = unpackIds(b.categoryIds); var amt by remember { mutableStateOf(start.amount) }; var gen by remember { mutableIntStateOf(0) }; var period by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    val rec by produceState<Long?>(null, b.categoryIds) { value = vm.repo.recommendBudget(ids, LocalDate.now()) }
    Sheet(if (start.id == 0L) "New budget" else "Edit budget", onDismiss) {
        Field("Name", b.name) { b = b.copy(name = it) }; key(gen) { MoneyField("Limit", amt, b.currency) { amt = it ?: 0 } }
        rec?.takeIf { b.period == BudgetPeriod.MONTHLY && it != amt }?.let { r -> Chip("Use ${p.money.format(r, b.currency, true)}, your usual monthly spend", false, Icons.Rounded.AutoAwesome) { amt = r; gen++ } }
        PickField("Repeats", b.period.label) { period = true }
        if (b.period == BudgetPeriod.CUSTOM) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { DateField("From", b.start, Modifier.weight(1f)) { b = b.copy(start = it!!) }; DateField("To", b.end, Modifier.weight(1f)) { b = b.copy(end = it) } }
        Text("Categories", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Everything", ids.isEmpty()) { b = b.copy(categoryIds = "") }; cats.filter { !it.income && it.parentId == null && !it.archived }.forEach { c -> Chip(c.name, c.id in ids, icon(c.icon), hue(c.color)) { b = b.copy(categoryIds = packList(if (c.id in ids) ids - c.id else ids + c.id)) } } }
        val aids = unpackIds(b.accountIds); Text("Accounts", style = F.t.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("All", aids.isEmpty()) { b = b.copy(accountIds = "") }; acc.forEach { a -> Chip(a.account.name, a.account.id in aids) { b = b.copy(accountIds = packList(if (a.account.id in aids) aids - a.account.id else aids + a.account.id)) } } }
        Field("Project tag", b.tag, hint = "Only count transactions with this tag", caps = false) { b = b.copy(tag = it) }
        if (b.period != BudgetPeriod.CUSTOM) Toggle("Roll over", "Unused money moves to the next period, and overspending reduces it", b.rollover) { b = b.copy(rollover = it) }
        Text("Warn me at", style = F.t.titleSmall); val al = unpackList(b.alerts).toSet(); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("50", "75", "90", "100").forEach { t -> Chip("$t%", t in al) { b = b.copy(alerts = packList(if (t in al) al - t else al + t)) } } }
        Primary(stringResource(R.string.save), Modifier.fillMaxWidth(), amt > 0 && (b.period != BudgetPeriod.CUSTOM || b.end != null && !b.end!!.isBefore(b.start))) { vm.act("Budget saved", onDismiss) { vm.db.plan().save(b.copy(amount = amt, name = b.name.ifBlank { cats.firstOrNull { it.id == ids.singleOrNull() }?.name ?: "Everything" })) } }
        if (start.id != 0L) Secondary(stringResource(R.string.delete), Modifier.fillMaxWidth(), true) { del = true }
    }
    if (period) Picker("Repeats", BudgetPeriod.entries.map { Option(it, it.label) }, { period = false }, b.period) { b = b.copy(period = it) }
    if (del) Confirm("Delete this budget?", "Your transactions stay as they are.", "Delete", { del = false }) { vm.act("Budget deleted", onDismiss) { vm.db.plan().delete(start) } }
}

// ---------------------------------------------------------------- planned payments and subscriptions

@Composable
fun PlannedScreen() {
    val vm = LocalVm.current; val p = LocalPrefs.current; val today = LocalDate.now(); vm.fx.asState().value; val all by vm.db.plan().schedules().asState(emptyList()); val f by vm.repo.due.asState { _, _ -> emptyList() }; var tab by remember { mutableIntStateOf(0) }; var edit by remember { mutableStateOf<Schedule?>(null) }; val acc by vm.accounts.asState(); var guess by remember { mutableStateOf(emptyList<RecurringGuess>()) }
    LaunchedEffect(all) { val names = all.map { Categorizer.merchantKey(it.name) }; guess = Detection.recurring(vm.db.tx().between(today.minusMonths(14), today).filter { it.scheduleId == null }.map { TxLite(it.id, it.date, it.amount, it.merchant, it.accountId, it.categoryId, it.type) }, today).filter { g -> names.none { it.isNotEmpty() && it in Categorizer.merchantKey(g.merchant) } } }
    fun new(sub: Boolean) = acc.firstOrNull()?.account?.let { Schedule(name = "", type = TxType.EXPENSE, amount = 0, currency = it.currency, accountId = it.id, start = today, freq = Freq.MONTHLY, subscription = sub) }
    Screen(stringResource(R.string.planned), fab = { Fab("Plan a payment") { edit = new(tab == 1) } }) {
        item { Segmented(listOf(0 to "Upcoming", 1 to "Subscriptions", 2 to "All"), tab) { tab = it } }
        when (tab) {
            0 -> {
                val due = f(null, today.plusDays(60)); if (due.isEmpty()) item { Empty(Icons.Rounded.EventAvailable, "Nothing coming up", "Add rent, bills or income you expect, and Finora will remind you.") }
                due.groupBy { if (it.date.isBefore(today)) "Overdue" else if (it.date == today) "Today" else if (it.date.isBefore(today.plusDays(8))) "Next 7 days" else "Later" }.forEach { (h, l) -> item(h) { Section(h) }
                    items(l, key = { "${it.schedule.id}-${it.date}" }) { d -> var open by remember { mutableStateOf(false) }
                        Column { Line(d.schedule.name, p.date(d.date) + if (d.schedule.autoPost) ", posts by itself" else "", { BadgeV(if (d.schedule.subscription) Icons.Rounded.Autorenew else Icons.Rounded.Event, if (d.date.isBefore(today)) F.c.expense else F.c.info) }, onClick = { open = !open }) { Amount(d.schedule.amount, d.schedule.currency, color = if (d.schedule.type == TxType.INCOME) F.c.income else F.c.ink) }
                            if (open || !d.date.isAfter(today)) Row(Modifier.padding(start = 56.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) { Chip(if (d.schedule.type == TxType.INCOME) "Received" else "Paid", true, Icons.Rounded.Check) { vm.act { if (vm.repo.post(d.schedule, d.date, minOf(d.date, today)) == null) vm.say("This one was already recorded.") else vm.say("${d.schedule.name} recorded") } }; Chip("Skip", false) { vm.act("Skipped") { vm.repo.skip(d.schedule, d.date) } }; Chip("Edit", false) { edit = d.schedule } } } } }
            }
            1 -> {
                val s = all.filter { it.subscription && it.active }; val mo = s.sumOf { vm.toBase(it.recurrence().monthlyCost(it.amount), it.currency) ?: 0 }; val yr = s.sumOf { vm.toBase(it.recurrence().annualCost(it.amount), it.currency) ?: 0 }
                if (s.isNotEmpty()) item { Row(Modifier.padding(top = 20.dp, bottom = 8.dp)) { com.nitincreates.finora.ui.home.Stat("Each month", mo, F.c.ink, Modifier.weight(1f)); com.nitincreates.finora.ui.home.Stat("Each year", yr, F.c.ink, Modifier.weight(1f)) } }
                items(s, key = { it.id }) { x -> val idle = x.lastUsed != null && x.lastUsed.isBefore(today.minusDays(45))
                    Column { Line(x.name, x.recurrence().describe() + (x.recurrence().nextOnOrAfter(today)?.let { ", renews ${p.date(it)}" } ?: ""), { BadgeV(Icons.Rounded.Autorenew, if (idle) F.c.warn else F.c.accent) }, onClick = { edit = x }) { Amount(x.amount, x.currency) }
                        Row(Modifier.padding(start = 56.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (idle) "Not used since ${p.date(x.lastUsed!!)}. Worth keeping?" else x.lastUsed?.let { "Last used ${p.date(it)}" } ?: "Tap when you use it to spot ones you don't need", Modifier.weight(1f), style = F.t.bodySmall, color = if (idle) F.c.warn else F.c.muted); Spacer(Modifier.width(8.dp)); Chip("Used today", x.lastUsed == today) { vm.act { vm.db.plan().save(x.copy(lastUsed = today)) } } } } }
                if (s.isEmpty() && guess.isEmpty()) item { Empty(Icons.Rounded.Autorenew, "No subscriptions yet", "Add one, or import a statement and Finora will find the repeating ones.") }
                if (guess.isNotEmpty()) { item { Section("Found in your history"); Note("Paid at least three times at a regular interval.") }; items(guess, key = { it.merchant }) { g -> Line(g.merchant, Recurrence(g.last, g.freq, g.interval).describe() + ", next around ${p.date(g.next)}", { BadgeV(Icons.Rounded.AutoAwesome, F.c.info) }) { TextButton({ vm.act { val t = vm.db.tx().between(g.last, g.last).first { it.merchant == g.merchant }; edit = Schedule(name = g.merchant, type = TxType.EXPENSE, amount = g.amount, currency = t.currency, accountId = t.accountId, categoryId = t.categoryId, start = g.next, freq = g.freq, interval = g.interval, subscription = true, business = t.business) } }) { Text("Track", color = F.c.accent) } } } }
            }
            else -> { items(all, key = { it.id }) { x -> Line(x.name, if (!x.active) "Paused" else if (x.freq == null) "Once on ${p.date(x.start)}" else x.recurrence().describe(), { BadgeV(if (x.type == TxType.TRANSFER) Icons.Rounded.SwapHoriz else if (x.type == TxType.INCOME) Icons.Rounded.South else Icons.Rounded.Event, if (x.active) F.c.accent else F.c.muted) }, onClick = { edit = x }) { Amount(x.amount, x.currency) } }; if (all.isEmpty()) item { Empty(Icons.Rounded.EventRepeat, "Nothing planned", "Plan a payment to get started.") } }
        }
    }
    edit?.let { ScheduleSheet(it) { edit = null } }
}

@Composable
private fun ScheduleSheet(start: Schedule, onDismiss: () -> Unit) {
    val vm = LocalVm.current; val acc by vm.accounts.asState(); val cats by vm.categories.asState(); var s by remember { mutableStateOf(start) }; var pick by remember { mutableStateOf("") }; val a = acc.firstOrNull { it.account.id == s.accountId }?.account
    Sheet(if (start.id == 0L) "Plan a payment" else "Edit ${start.name}", onDismiss) {
        Segmented(listOf(TxType.EXPENSE to "Expense", TxType.INCOME to "Income", TxType.TRANSFER to "Transfer"), s.type) { s = s.copy(type = it, categoryId = null) }
        Field("Name", s.name, hint = "Rent, Netflix, salary") { s = s.copy(name = it) }; MoneyField("Amount", s.amount, s.currency) { s = s.copy(amount = it ?: 0) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { PickField("Currency", s.currency, Modifier.weight(1f)) { pick = "cur" }; PickField(if (s.type == TxType.TRANSFER) "From" else "Account", a?.name ?: "", Modifier.weight(1f)) { pick = "acc" } }
        if (s.type == TxType.TRANSFER) PickField("To", acc.firstOrNull { it.account.id == s.toAccountId }?.account?.name ?: "") { pick = "to" } else PickField("Category", cats.firstOrNull { it.id == s.categoryId }?.name ?: "") { pick = "cat" }
        DateField(if (s.freq == null) "Date" else "First date", s.start) { s = s.copy(start = it!!) }
        PickField("Repeats", if (s.freq == null) "Only once" else s.recurrence().describe()) { pick = "freq" }
        if (s.freq != null) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Every ${s.interval} ${s.freq!!.label}${if (s.interval > 1) "s" else ""}", Modifier.weight(1f), style = F.t.bodyLarge); IconButton({ if (s.interval > 1) s = s.copy(interval = s.interval - 1) }) { Icon(Icons.Rounded.Remove, "Less often") }; IconButton({ s = s.copy(interval = s.interval + 1) }) { Icon(Icons.Rounded.Add, "More apart") } }
            if (s.freq == Freq.WEEKLY) { val d = unpackList(s.weekdays).toSet(); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { DayOfWeek.entries.forEach { w -> Chip(w.name.take(3).lowercase().replaceFirstChar(Char::uppercase), w.name in d) { s = s.copy(weekdays = packList(if (w.name in d) d - w.name else d + w.name)) } } } }
            if (s.freq == Freq.MONTHLY) { val nth = (s.start.dayOfMonth - 1) / 7 + 1; FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Day ${s.start.dayOfMonth}", !s.lastDay && s.nthWeekday == null) { s = s.copy(lastDay = false, nthWeekday = null) }; Chip("Last day of the month", s.lastDay) { s = s.copy(lastDay = true, nthWeekday = null) }; val dn = s.start.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase); if (nth <= 4) Chip("${listOf("First", "Second", "Third", "Fourth")[nth - 1]} $dn", s.nthWeekday == nth) { s = s.copy(nthWeekday = nth, lastDay = false) }; Chip("Last $dn", s.nthWeekday == -1) { s = s.copy(nthWeekday = -1, lastDay = false) } } }
            DateField("Ends", s.until, clearable = true) { s = s.copy(until = it) }
        }
        Toggle("Subscription", "Shown with your monthly and yearly totals", s.subscription) { s = s.copy(subscription = it) }; Toggle("Record it automatically", "Added on the due date. Off means you confirm each one", s.autoPost) { s = s.copy(autoPost = it) }; Toggle("Business", null, s.business) { s = s.copy(business = it) }
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Remind me", Modifier.weight(1f), style = F.t.bodyLarge); listOf(0 to "Same day", 1 to "1 day", 3 to "3 days").forEach { (n, l) -> Spacer(Modifier.width(6.dp)); Chip(l, s.remindDays == n) { s = s.copy(remindDays = n) } } }
        if (start.id != 0L) Toggle("Active", null, s.active) { s = s.copy(active = it) }
        Primary("Save", Modifier.fillMaxWidth(), s.name.isNotBlank() && s.amount > 0 && (s.type != TxType.TRANSFER || s.toAccountId != null && s.toAccountId != s.accountId)) { vm.act("Saved", onDismiss) { vm.db.plan().save(s) } }
        if (start.id != 0L) Secondary("Delete", Modifier.fillMaxWidth(), true) { pick = "del" }
    }
    when (pick) {
        "cur" -> CurrencyPicker({ pick = "" }, s.currency) { s = s.copy(currency = it, amount = 0) }
        "acc", "to" -> Picker("Account", acc.filter { !it.account.archived }.map { Option(it.account.id, it.account.name, it.account.currency, it.account.icon, it.account.color) }, { pick = "" }) { if (pick == "acc") s = s.copy(accountId = it) else s = s.copy(toAccountId = it) }
        "cat" -> Picker("Category", cats.filter { it.income == (s.type == TxType.INCOME) && !it.archived }.map { Option(it.id, it.name, null, it.icon, it.color) }, { pick = "" }, s.categoryId) { s = s.copy(categoryId = it) }
        "freq" -> Picker("Repeats", listOf(Option(-1, "Only once")) + Freq.entries.mapIndexed { i, f -> Option(i, "Every ${f.label}") }, { pick = "" }, s.freq?.ordinal ?: -1) { s = s.copy(freq = Freq.entries.getOrNull(it), interval = 1, weekdays = "", lastDay = false, nthWeekday = null) }
        "del" -> Confirm("Delete ${start.name}?", "Payments already recorded stay in your history.", "Delete", { pick = "" }) { vm.act("Deleted", onDismiss) { vm.db.plan().delete(start) } }
    }
}

// ---------------------------------------------------------------- goals

@Composable
fun GoalsScreen() {
    val vm = LocalVm.current; val p = LocalPrefs.current; val today = LocalDate.now(); val g by vm.db.plan().goals().asState(emptyList()); val m by vm.db.plan().goalMoves().asState(emptyList()); val w = vm.worth.asState().value; var edit by remember { mutableStateOf<Goal?>(null) }; var fund by remember { mutableStateOf<Goal?>(null) }; var open by remember { mutableStateOf<Long?>(null) }; var party by remember { mutableStateOf<Goal?>(null) }
    fun new() = Goal(name = "", target = 0, currency = p.base)
    LaunchedEffect(g, m) { g.firstOrNull { x -> !x.celebrated && !x.archived && m.filter { it.goalId == x.id }.sumOf { it.amount } >= x.target }?.let { party = it } }
    val held = g.filter { !it.archived }.sumOf { x -> vm.toBase(m.filter { it.goalId == x.id }.sumOf { it.amount }, x.currency) ?: 0 }
    Screen(stringResource(R.string.goals), fab = { if (g.isNotEmpty()) Fab("New goal") { edit = new() } }) {
        if (g.isEmpty()) item { Empty(Icons.Rounded.Flag, "Save towards something", "Set aside part of the money you already have. It stays in your accounts, so your net worth never changes.", "Create a goal") { edit = new() } }
        else item { Panel { KV("Set aside for goals", if (p.hideBalances) "•••••" else p.money.format(held, p.base, true), true); w?.let { val left = Goals.unallocated(it.liquid, held); KV("Available after goals", if (p.hideBalances) "•••••" else p.money.format(left, p.base, true), true, if (left < 0) F.c.expense else F.c.ink); if (left < 0) Note("Your goals hold more than your available money. Move some back.", F.c.expense) } } }
        items(g, key = { it.id }) { x -> val mv = m.filter { it.goalId == x.id }; val pl = Goals.plan(x.target, mv.map { it.date to it.amount }, x.targetDate, today); val img by vm.db.catalog().attachments("GOAL", x.id).asState(emptyList()); val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, img) { value = img.lastOrNull()?.let { a -> withContext(Dispatchers.IO) { runCatching { vm.files.read(a)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 2 }) }?.asImageBitmap() }.getOrNull() } } }
            Panel(Modifier.padding(top = 14.dp), { open = if (open == x.id) null else x.id }) {
                bmp?.let { Image(it, null, Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop); Spacer(Modifier.height(14.dp)) }
                Row(verticalAlignment = Alignment.CenterVertically) { Badge(x.icon, x.color); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(x.name, style = F.t.titleMedium); Text(if (pl.remaining == 0L) "Done" else x.targetDate?.let { "By ${p.date(it)}" } ?: "No deadline", style = F.t.bodySmall, color = F.c.muted) }; Text("${pl.progressBp / 100}%", style = F.t.titleMedium, color = F.c.muted) }
                Spacer(Modifier.height(14.dp)); Progress(pl.progressBp, hue(x.color), height = 10.dp); Spacer(Modifier.height(10.dp)); Row { Amount(pl.saved, x.currency, style = F.t.titleSmall); Text(" of ", style = F.t.bodyMedium, color = F.c.muted); Amount(x.target, x.currency, style = F.t.bodyMedium, color = F.c.muted) }
                if (pl.remaining > 0 && !p.hideBalances) { pl.requiredMonthly?.let { Note("Set aside ${p.money.format(it, x.currency, true)} a month to finish on time.") }; pl.estimated?.let { Note("At your current pace, done around ${p.date(it)}.") } }
                if (open == x.id) { Spacer(Modifier.height(8.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Add or take out", true) { fund = x }; Chip("Edit", false) { edit = x } }; mv.take(8).forEach { KV(p.date(it.date) + if (it.note.isNotBlank()) ", ${it.note}" else "", if (p.hideBalances) "•••" else p.money.format(it.amount, x.currency, true, true)) } }
            }
        }
    }
    edit?.let { GoalSheet(it, g) { edit = null } }
    fund?.let { x -> var a by remember { mutableStateOf<Long?>(null) }; var out by remember { mutableStateOf(false) }; var note by remember { mutableStateOf("") }; val have = m.filter { it.goalId == x.id }.sumOf { it.amount }
        Sheet(x.name, { fund = null }) { Segmented(listOf(false to "Set aside", true to "Take out"), out) { out = it }; MoneyField("Amount", a, x.currency) { a = it }; Field("Note", note) { note = it }; Note("This labels money you already have. No account balance changes."); Primary("Save", Modifier.fillMaxWidth(), (a ?: 0) > 0) { if (out && a!! > have) vm.say("Only ${p.money.format(have, x.currency)} is set aside here.") else vm.act("Saved", { fund = null }) { vm.db.plan().add(GoalMove(0, x.id, if (out) -a!! else a!!, today, note)) } } } }
    party?.let { x -> GoalDone(x) { party = null; vm.act { vm.db.plan().save(x.copy(celebrated = true)) } } }
}

@Composable
private fun GoalDone(g: Goal, onDismiss: () -> Unit) {
    val s = remember { Animatable(.4f) }; val hap = LocalHapticFeedback.current; val still = reducedMotion(); LaunchedEffect(Unit) { hap.performHapticFeedback(HapticFeedbackType.Confirm); if (still) s.snapTo(1f) else s.animateTo(1f, spring(.45f, 260f)) }
    AlertDialog(onDismiss, { TextButton(onDismiss) { Text("Nice", color = F.c.accent) } }, containerColor = F.c.surface, icon = { Box(Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value }) { Badge(g.icon, g.color, 84.dp) } }, title = { Text("${g.name} is funded", textAlign = TextAlign.Center) }, text = { Text("You set aside the full amount. Archive the goal once you've spent it.", color = F.c.muted, textAlign = TextAlign.Center) })
}

@Composable
private fun GoalSheet(start: Goal, all: List<Goal>, onDismiss: () -> Unit) {
    val vm = LocalVm.current; var g by remember { mutableStateOf(start) }; var img by remember { mutableStateOf<android.net.Uri?>(null) }; var del by remember { mutableStateOf(false) }; var cur by remember { mutableStateOf(false) }; var pct by remember { mutableStateOf(if (start.autoPercent > 0) "${start.autoPercent}" else "") }; val pic = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { img = it }; val others = all.filter { it.id != start.id && !it.archived }.sumOf { it.autoPercent }
    Sheet(if (start.id == 0L) "New goal" else "Edit goal", onDismiss) {
        Field("What is it for?", g.name) { g = g.copy(name = it) }; MoneyField("Target", g.target, g.currency) { g = g.copy(target = it ?: 0) }; if (start.id == 0L) PickField("Currency", g.currency) { cur = true }
        DateField("Target date", g.targetDate, clearable = true) { g = g.copy(targetDate = it) }; Segmented(listOf(0 to "Low", 1 to "Normal", 2 to "High"), g.priority) { g = g.copy(priority = it) }; LookPicker(g.icon, g.color) { i, c -> g = g.copy(icon = i, color = c) }
        Field("Set aside from every income (%)", pct, number = true, hint = "Up to ${100 - others}% is free. Works for goals in your main currency.") { s -> pct = s.filter(Char::isDigit).take(3) }; Secondary(if (img == null) "Add a picture" else "Picture chosen", Modifier.fillMaxWidth()) { pic.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (start.id != 0L) Toggle("Archived", "Releases the money set aside from your totals", g.archived) { g = g.copy(archived = it) }
        Primary("Save", Modifier.fillMaxWidth(), g.name.isNotBlank() && g.target > 0) { val n = pct.toIntOrNull() ?: 0; if (n + others > 100) vm.say("Your goals can't take more than 100% of income together.") else vm.act("Goal saved", onDismiss) { val id = vm.db.plan().save(g.copy(autoPercent = n)).let { if (g.id == 0L) it else g.id }; img?.let { vm.files.add("GOAL", id, it) } } }
        if (start.id != 0L) Secondary("Delete", Modifier.fillMaxWidth(), true) { del = true }
    }
    if (cur) CurrencyPicker({ cur = false }, g.currency) { g = g.copy(currency = it) }
    if (del) Confirm("Delete ${start.name}?", "The money stays in your accounts. Only the goal and its history go.", "Delete", { del = false }) { vm.act("Goal deleted", onDismiss) { vm.db.plan().deleteMoves(start.id); vm.db.plan().delete(start) } }
}

// ---------------------------------------------------------------- debts

@Composable
fun DebtsScreen() {
    val vm = LocalVm.current; val go = LocalGo.current; val p = LocalPrefs.current; vm.fx.asState().value; val d by vm.db.plan().debts().asState(emptyList()); val pays by vm.db.plan().debtPayments().asState(emptyList()); var add by remember { mutableStateOf(false) }; val acc by vm.accounts.asState(); val cards = acc.filter { it.account.type.liability && it.balance < 0 }
    Screen(stringResource(R.string.debts), fab = { if (d.isNotEmpty()) Fab("Add debt") { add = true } }) {
        if (d.isEmpty() && cards.isEmpty()) item { Empty(Icons.Rounded.Handshake, "Nothing owed", "Track a loan, an EMI, or money between you and a friend.", "Add a debt") { add = true } }
        if (d.isNotEmpty()) item { Row(Modifier.padding(vertical = 10.dp)) { listOf(false to "You owe", true to "Owed to you").forEach { (l, t) -> com.nitincreates.finora.ui.home.Stat(t, d.filter { it.lent == l }.sumOf { vm.toBase(vm.repo.outstanding(it, pays), it.currency) ?: 0 }, if (l) F.c.income else F.c.expense, Modifier.weight(1f)) } } }
        items(d, key = { it.id }) { x -> val left = vm.repo.outstanding(x, pays); Column(Modifier.clickable { go("debt/${x.id}") }.padding(vertical = 8.dp)) { Line(x.name, if (left == 0L) "Settled" else listOfNotNull(if (x.lent) "You lent" else "You borrowed", x.contact.takeIf { it.isNotBlank() && it != x.name }, if (x.rateBp > 0) "${BigDecimal.valueOf(x.rateBp.toLong(), 2).stripTrailingZeros().toPlainString()}% a year" else null).joinToString(", "), { BadgeV(if (x.lent) Icons.Rounded.CallMade else Icons.Rounded.CallReceived, if (left == 0L) F.c.muted else if (x.lent) F.c.income else F.c.expense) }) { Amount(left, x.currency) }; Progress(MoneyMath.ratioBp(x.principal - left, x.principal), if (x.lent) F.c.income else F.c.accent) } }
        if (cards.isNotEmpty()) { item { Section("Cards and loan accounts") }; items(cards, key = { "c${it.account.id}" }) { a -> Line(a.account.name, a.account.dueDay?.let { "Due on day $it" }, { Badge(a.account.icon, a.account.color) }, onClick = { go("account/${a.account.id}") }) { Amount(-a.balance, a.account.currency, color = F.c.expense) } } }
    }
    if (add) DebtSheet { add = false }
}

@Composable
private fun DebtSheet(onDismiss: () -> Unit) {
    val vm = LocalVm.current; val p = LocalPrefs.current; val acc by vm.accounts.asState(); val today = LocalDate.now(); var d by remember { mutableStateOf(Debt(name = "", principal = 0, currency = p.base, start = today)) }; var rate by remember { mutableStateOf("") }; var mo by remember { mutableStateOf("") }; var a by remember { mutableStateOf<Long?>(null) }; var pick by remember { mutableStateOf("") }
    val bp = rate.toBigDecimalOrNull()?.movePointRight(2)?.toInt() ?: 0; val n = mo.toIntOrNull(); val emi = if (d.principal > 0 && n != null && n in 1..600) runCatching { Loans.emi(d.principal, bp, n) }.getOrNull() else null
    Sheet("Add a debt", onDismiss) {
        Segmented(listOf(false to "I borrowed", true to "I lent"), d.lent) { d = d.copy(lent = it) }; Field("Person or lender", d.contact) { d = d.copy(contact = it) }; Field("Name", d.name, hint = "Optional. For example: Bike loan") { d = d.copy(name = it) }
        PickField("Kind", d.kind) { pick = "kind" }; PickField("Currency", d.currency) { pick = "cur" }; MoneyField("Amount", d.principal, d.currency) { d = d.copy(principal = it ?: 0) }; DateField("Date", d.start) { d = d.copy(start = it!!) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field("Interest % a year", rate, Modifier.weight(1f), number = true) { rate = it.filter { c -> c.isDigit() || c == '.' } }; Field("Months", mo, Modifier.weight(1f), number = true) { mo = it.filter(Char::isDigit).take(3) } }
        emi?.let { Panel { Text("Monthly payment", style = F.t.bodySmall, color = F.c.muted); Text(p.money.format(it, d.currency), style = F.t.titleLarge); val s = remember(d.principal, bp, n) { Loans.schedule(d.principal, bp, n!!, today) }; Note("Total interest ${p.money.format(s.sumOf { x -> x.interest }, d.currency)}") } }; if (n != null) DateField("First payment", d.firstDue) { d = d.copy(firstDue = it) }
        PickField(if (d.lent) "Paid from" else "Received in", acc.firstOrNull { it.account.id == a }?.account?.name ?: "Don't record a transaction", onClear = if (a != null) ({ a = null }) else null) { pick = "acc" }; Note("Borrowed money is never counted as income, and lending is never counted as spending.")
        Primary("Save", Modifier.fillMaxWidth(), d.principal > 0 && (d.contact.isNotBlank() || d.name.isNotBlank())) { vm.act("Debt added", onDismiss) { vm.repo.addDebt(d.copy(rateBp = bp, months = n, emi = emi, firstDue = d.firstDue ?: n?.let { d.start.plusMonths(1) }), a) } }
    }
    when (pick) { "kind" -> Picker("Kind", listOf("Personal", "Bank loan", "Mortgage", "Vehicle loan", "Education loan", "Card EMI", "Other").map { Option(it, it) }, { pick = "" }, d.kind) { d = d.copy(kind = it) }; "cur" -> CurrencyPicker({ pick = "" }, d.currency) { d = d.copy(currency = it, principal = 0) }; "acc" -> Picker("Account", acc.filter { !it.account.archived }.map { Option(it.account.id, it.account.name, it.account.currency, it.account.icon, it.account.color) }, { pick = "" }) { a = it } }
}

@Composable
fun DebtScreen(id: Long) {
    val vm = LocalVm.current; val back = LocalBack.current; val p = LocalPrefs.current; val all by vm.db.plan().debts().asState(emptyList()); val d = all.firstOrNull { it.id == id } ?: return; val pays by vm.db.plan().debtPayments().asState(emptyList()); val mine = pays.filter { it.debtId == id }; val left = vm.repo.outstanding(d, pays); var pay by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }; val acc by vm.accounts.asState()
    val plan = remember(d) { if (d.months != null) runCatching { Loans.schedule(d.principal, d.rateBp, d.months, d.firstDue ?: d.start.plusMonths(1), d.emi ?: Loans.emi(d.principal, d.rateBp, d.months)) }.getOrDefault(emptyList()) else emptyList() }
    Screen(d.name, actions = { IconButton({ del = true }) { Icon(Icons.Rounded.Delete, "Delete") } }) {
        item { Hero(color = note(if (d.lent) 0 else 3), seed = d.id.toInt() + 2) { HeroAmount(if (d.lent) "Still owed to you" else "Still to repay", left, d.currency) }; Spacer(Modifier.height(12.dp)); Progress(MoneyMath.ratioBp(d.principal - left, d.principal)); Spacer(Modifier.height(16.dp)); if (left > 0) Primary(if (d.lent) "Record money received" else "Record a payment", Modifier.fillMaxWidth()) { pay = true } }
        item { Spacer(Modifier.height(16.dp)); Panel { KV("Original amount", p.money.format(d.principal, d.currency)); KV("Interest paid so far", p.money.format(mine.sumOf { it.interest }, d.currency)); if (d.rateBp > 0) KV("Interest rate", "${BigDecimal.valueOf(d.rateBp.toLong(), 2).stripTrailingZeros().toPlainString()}% a year"); d.emi?.let { KV("Monthly payment", p.money.format(it, d.currency)) }; KV("Started", p.date(d.start)) } }
        if (mine.isNotEmpty()) { item { Section("Payments") }; items(mine.reversed(), key = { it.id }) { x -> Line(p.date(x.date), "Principal ${p.money.format(x.principal, d.currency)}, interest ${p.money.format(x.interest, d.currency)}") { Amount(x.principal + x.interest, d.currency) } } }
        if (plan.isNotEmpty()) { item { Section("Repayment schedule"); Note("Based on the original terms.") }; items(plan, key = { "p${it.number}" }) { x -> Line("${x.number}. ${p.date(x.date)}", "Principal ${p.money.format(x.principal, d.currency)}, interest ${p.money.format(x.interest, d.currency)}") { Text(p.money.format(x.payment, d.currency), style = F.t.titleSmall); Text("${p.money.format(x.balance, d.currency)} left", style = F.t.bodySmall, color = F.c.muted) } } }
    }
    if (pay) { val sug = d.emi?.let { minOf(it, left + Loans.monthlyInterest(left, d.rateBp)) } ?: left; var t by remember { mutableStateOf<Long?>(sug) }; var i by remember { mutableStateOf<Long?>(Loans.splitPayment(left, d.rateBp, sug).first) }; var a by remember { mutableStateOf(acc.firstOrNull { !it.account.archived }?.account?.id) }; var on by remember { mutableStateOf(LocalDate.now()) }; var pk by remember { mutableStateOf(false) }
        Sheet("Record a payment", { pay = false }) { MoneyField("Total paid", t, d.currency) { t = it }; MoneyField("Of which interest", i, d.currency, hint = if (d.rateBp > 0) "One month of interest is suggested. Change it to match your statement." else null) { i = it }; val pr = (t ?: 0) - (i ?: 0); KV("Reduces the debt by", p.money.format(pr, d.currency), true); PickField("Account", acc.firstOrNull { it.account.id == a }?.account?.name ?: "") { pk = true }; DateField("Date", on) { on = it!! }
            Primary("Save", Modifier.fillMaxWidth(), (t ?: 0) > 0 && a != null) { vm.act("Payment recorded", { pay = false }) { vm.repo.payDebt(id, t!!, i ?: 0, a!!, on) } } }; if (pk) Picker("Account", acc.filter { !it.account.archived }.map { Option(it.account.id, it.account.name, it.account.currency, it.account.icon, it.account.color) }, { pk = false }) { a = it } }
    if (del) Confirm("Delete ${d.name}?", "Its transactions are deleted too, and account balances go back to what they were without them.", "Delete", { del = false }) { vm.act("Debt deleted", back) { vm.repo.deleteDebt(d) } }
}
