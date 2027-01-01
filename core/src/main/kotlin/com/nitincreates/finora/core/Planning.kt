package com.nitincreates.finora.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// ---------------------------------------------------------------- recurrence

enum class Freq(val label: String) { DAILY("day"), WEEKLY("week"), MONTHLY("month"), YEARLY("year") }

/**
 * Dates are always derived from [start] rather than from the previous date, so a rule that starts on 31 January
 * gives 28/29 February and then 31 March again.
 */
data class Recurrence(
    val start: LocalDate,
    val freq: Freq,
    val interval: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** 1..4 for first to fourth, -1 for last. Used with monthly rules such as "second Tuesday". */
    val nthWeekday: Int? = null,
    val lastDayOfMonth: Boolean = false,
    val until: LocalDate? = null,
    val count: Int? = null,
) {
    init { require(interval >= 1) { "Interval must be at least 1" } }

    fun sequence(): Sequence<LocalDate> = raw().filter { !it.isBefore(start) }
        .let { s -> if (until != null) s.takeWhile { !it.isAfter(until) } else s }
        .let { s -> if (count != null) s.take(count) else s }

    private fun raw(): Sequence<LocalDate> = when (freq) {
        Freq.DAILY -> generateSequence(0L) { it + 1 }.map { start.plusDays(it * interval) }
        Freq.WEEKLY -> {
            val days = weekdays.ifEmpty { setOf(start.dayOfWeek) }.sorted()
            val monday = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            generateSequence(0L) { it + 1 }.flatMap { w -> days.asSequence().map { monday.plusWeeks(w * interval).plusDays((it.value - 1).toLong()) } }
        }
        Freq.MONTHLY -> generateSequence(0L) { it + 1 }.map { i ->
            val ym = YearMonth.from(start).plusMonths(i * interval)
            when {
                nthWeekday != null -> ym.atDay(1).with(
                    if (nthWeekday == -1) TemporalAdjusters.lastInMonth(start.dayOfWeek)
                    else TemporalAdjusters.dayOfWeekInMonth(nthWeekday, start.dayOfWeek)
                )
                lastDayOfMonth -> ym.atEndOfMonth()
                else -> ym.atDay(minOf(start.dayOfMonth, ym.lengthOfMonth()))
            }
        }
        Freq.YEARLY -> generateSequence(0L) { it + 1 }.map { i ->
            val ym = YearMonth.of(start.year, start.month).plusYears(i * interval)
            ym.atDay(minOf(start.dayOfMonth, ym.lengthOfMonth()))
        }
    }

    fun between(from: LocalDate, to: LocalDate): List<LocalDate> =
        sequence().takeWhile { !it.isAfter(to) }.filter { !it.isBefore(from) }.toList()

    fun nextOnOrAfter(d: LocalDate): LocalDate? = sequence().firstOrNull { !it.isBefore(d) }

    fun monthlyCost(amount: Long): Long = when (freq) {
        Freq.DAILY -> amount * 365 / (12L * interval)
        Freq.WEEKLY -> amount * weekdays.size.coerceAtLeast(1) * 52 / (12L * interval)
        Freq.MONTHLY -> amount / interval
        Freq.YEARLY -> amount / (12L * interval)
    }

    fun annualCost(amount: Long): Long = when (freq) {
        Freq.DAILY -> amount * 365 / interval
        Freq.WEEKLY -> amount * weekdays.size.coerceAtLeast(1) * 52 / interval
        Freq.MONTHLY -> amount * 12 / interval
        Freq.YEARLY -> amount / interval
    }

    fun describe(): String {
        val every = if (interval == 1) "Every ${freq.label}" else "Every $interval ${freq.label}s"
        return every + when {
            freq == Freq.WEEKLY && weekdays.isNotEmpty() -> " on " + weekdays.sorted().joinToString { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
            freq == Freq.MONTHLY && nthWeekday != null -> " on the ${mapOf(1 to "first", 2 to "second", 3 to "third", 4 to "fourth", -1 to "last")[nthWeekday]} ${start.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase)}"
            freq == Freq.MONTHLY && lastDayOfMonth -> " on the last day"
            freq == Freq.MONTHLY -> " on day ${start.dayOfMonth}"
            else -> ""
        }
    }
}

// ---------------------------------------------------------------- budgets

enum class BudgetPeriod(val label: String) { DAILY("Daily"), WEEKLY("Weekly"), MONTHLY("Monthly"), YEARLY("Yearly"), CUSTOM("Custom dates") }

data class BudgetSpec(
    val period: BudgetPeriod,
    val limit: Long,
    val start: LocalDate,
    val end: LocalDate? = null,
    val categoryIds: Set<Long> = emptySet(),
    val accountIds: Set<Long> = emptySet(),
    val tag: String? = null,
    val rollover: Boolean = false,
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,
)

data class BudgetStatus(
    val window: DateRange, val limit: Long, val carried: Long, val spent: Long,
    val usedBp: Int, val dailyAllowance: Long, val daysLeft: Int, val predicted: Long,
) {
    val available get() = limit + carried
    val remaining get() = available - spent
    val willExceed get() = predicted > available
}

object Budgets {
    fun window(b: BudgetSpec, on: LocalDate): DateRange = when (b.period) {
        BudgetPeriod.DAILY -> DateRange(on, on)
        BudgetPeriod.WEEKLY -> on.with(TemporalAdjusters.previousOrSame(b.weekStart)).let { DateRange(it, it.plusDays(6)) }
        BudgetPeriod.MONTHLY -> DateRange.month(on)
        BudgetPeriod.YEARLY -> DateRange.year(on.year)
        BudgetPeriod.CUSTOM -> DateRange(b.start, b.end ?: b.start)
    }

    fun matches(b: BudgetSpec, l: LedgerLine, parents: Map<Long, Long?> = emptyMap()): Boolean =
        l.flow == Flow.EXPENSE &&
            (b.categoryIds.isEmpty() || l.categoryId in b.categoryIds || l.categoryId?.let { parents[it] } in b.categoryIds) &&
            (b.accountIds.isEmpty() || l.accountId in b.accountIds) &&
            (b.tag.isNullOrBlank() || l.tags.any { it.equals(b.tag, true) })

    fun spent(b: BudgetSpec, lines: Iterable<LedgerLine>, w: DateRange, parents: Map<Long, Long?>) =
        lines.sumOf { if (it.date in w && matches(b, it, parents)) it.baseMinor else 0L }

    /** Unused money carried forward from every period since the budget began. Overspending carries as a negative. */
    fun carried(b: BudgetSpec, lines: List<LedgerLine>, current: DateRange, parents: Map<Long, Long?>): Long {
        if (!b.rollover || b.period == BudgetPeriod.CUSTOM) return 0
        var carry = 0L
        var w = window(b, b.start)
        var guard = 0
        while (w.start.isBefore(current.start) && guard++ < 1000) {
            carry += b.limit - spent(b, lines, w, parents)
            w = window(b, w.end.plusDays(1))
        }
        return carry
    }

    fun status(b: BudgetSpec, lines: List<LedgerLine>, on: LocalDate, parents: Map<Long, Long?> = emptyMap(), planned: Long = 0, fixedSpent: Long = 0): BudgetStatus {
        val w = window(b, on)
        val spent = spent(b, lines, w, parents)
        val carried = carried(b, lines, w, parents)
        val available = b.limit + carried
        val day = if (on.isAfter(w.end)) w.end else if (on.isBefore(w.start)) w.start else on
        val elapsed = DateRange(w.start, day).days
        val left = w.days - elapsed + 1
        return BudgetStatus(
            window = w, limit = b.limit, carried = carried, spent = spent,
            usedBp = if (available <= 0) (if (spent > 0) 10_000 else 0) else MoneyMath.ratioBp(spent, available),
            dailyAllowance = ((available - spent - planned) / left).coerceAtLeast(0),
            daysLeft = left,
            predicted = Reports.forecast(spent, fixedSpent, planned, elapsed, w.days),
        )
    }

    fun crossed(usedBp: Int, thresholds: List<Int>, already: Set<Int>): List<Int> = thresholds.filter { usedBp >= it * 100 && it !in already }

    /** Median of the previous full months, rounded up to a tidy number. Null with fewer than two months of data. */
    fun recommend(monthlyTotals: List<Long>, currency: String): Long? {
        val v = monthlyTotals.filter { it > 0 }.sorted()
        if (v.size < 2) return null
        val median = if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
        val unit = BigDecimal.TEN.pow(Currencies.digits(currency)).toLong()
        val step = if (median / unit >= 1000) 100 * unit else 10 * unit
        return (median + step - 1) / step * step
    }
}

// ---------------------------------------------------------------- goals

data class GoalPlan(val saved: Long, val remaining: Long, val progressBp: Int, val requiredMonthly: Long?, val estimated: LocalDate?)

object Goals {
    fun plan(target: Long, contributions: List<Pair<LocalDate, Long>>, targetDate: LocalDate?, today: LocalDate): GoalPlan {
        require(target > 0) { "Target must be greater than zero" }
        val saved = contributions.sumOf { it.second }
        val remaining = (target - saved).coerceAtLeast(0)
        val months = targetDate?.let { ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(it)).coerceAtLeast(0) + 1 }
        val required = months?.let { (remaining + it - 1) / it }
        val first = contributions.minOfOrNull { it.first }
        val estimated = when {
            remaining == 0L -> contributions.maxOfOrNull { it.first } ?: today
            first == null || saved <= 0 -> null
            else -> {
                val active = ChronoUnit.DAYS.between(first, today).coerceAtLeast(30)
                val days = BigDecimal.valueOf(remaining).multiply(BigDecimal.valueOf(active)).divide(BigDecimal.valueOf(saved), 0, RoundingMode.CEILING).toLong()
                if (days > 36_500) null else today.plusDays(days)
            }
        }
        return GoalPlan(saved, remaining, MoneyMath.ratioBp(saved, target).coerceAtLeast(0), required, estimated)
    }

    /** Goals are labels on money you already have; they never add to net worth. */
    fun unallocated(balance: Long, allocated: Long): Long = balance - allocated

    /** Splits an incoming amount by percentage rules without allocating more than the amount. */
    fun autoAllocate(income: Long, percents: List<Pair<Long, Int>>): List<Pair<Long, Long>> {
        val total = percents.sumOf { it.second }
        require(total in 0..100) { "Allocation rules add up to more than 100%" }
        return percents.map { it.first to MoneyMath.ofBasisPoints(income, it.second * 100) }.filter { it.second > 0 }
    }
}

// ---------------------------------------------------------------- loans

data class Installment(val number: Int, val date: LocalDate, val payment: Long, val principal: Long, val interest: Long, val balance: Long)

object Loans {
    private val MC = MathContext.DECIMAL64
    private fun monthlyRate(annualBp: Int) = BigDecimal.valueOf(annualBp.toLong()).divide(BigDecimal(120_000), MC)

    fun emi(principal: Long, annualRateBp: Int, months: Int): Long {
        require(principal > 0) { "Principal must be greater than zero" }
        require(months > 0) { "Term must be at least one month" }
        require(annualRateBp >= 0) { "Interest rate cannot be negative" }
        if (annualRateBp == 0) return (principal + months - 1) / months
        val r = monthlyRate(annualRateBp)
        val f = BigDecimal.ONE.add(r).pow(months, MC)
        return BigDecimal.valueOf(principal).multiply(r, MC).multiply(f, MC).divide(f.subtract(BigDecimal.ONE), MC).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    fun monthlyInterest(outstanding: Long, annualRateBp: Int): Long =
        BigDecimal.valueOf(outstanding).multiply(monthlyRate(annualRateBp), MC).setScale(0, MoneyMath.ROUND).longValueExact()

    /** Interest is taken first; the rest reduces principal. Never repays more than is owed. */
    fun splitPayment(outstanding: Long, annualRateBp: Int, payment: Long): Pair<Long, Long> {
        val interest = minOf(monthlyInterest(outstanding, annualRateBp), payment)
        return interest to minOf(payment - interest, outstanding)
    }

    /** The final instalment absorbs rounding, so principal adds up exactly to the loan. */
    fun schedule(principal: Long, annualRateBp: Int, months: Int, first: LocalDate, emi: Long = emi(principal, annualRateBp, months)): List<Installment> {
        val out = mutableListOf<Installment>()
        var balance = principal
        val dates = Recurrence(first, Freq.MONTHLY).sequence().iterator()
        var n = 1
        while (balance > 0 && n <= 1200) {
            val interest = monthlyInterest(balance, annualRateBp)
            require(emi > interest) { "Payment does not cover the interest" }
            val last = n >= months || balance + interest <= emi
            val pay = if (last) balance + interest else emi
            val p = pay - interest
            balance -= p
            out += Installment(n++, dates.next(), pay, p, interest, balance)
        }
        return out
    }
}
