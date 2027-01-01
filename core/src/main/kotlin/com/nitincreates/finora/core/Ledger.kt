package com.nitincreates.finora.core

import java.time.LocalDate
import java.time.YearMonth

enum class Flow { INCOME, EXPENSE, NEUTRAL }

/**
 * The single place that decides how a transaction affects balances and reports.
 * [sign] is the effect on the source account; [flowSign] is the contribution to the income or expense report.
 */
enum class TxType(val sign: Int, val flow: Flow, val flowSign: Int, val label: String) {
    EXPENSE(-1, Flow.EXPENSE, 1, "Expense"),
    INCOME(1, Flow.INCOME, 1, "Income"),
    TRANSFER(-1, Flow.NEUTRAL, 0, "Transfer"),
    REFUND(1, Flow.EXPENSE, -1, "Refund"),
    REIMBURSEMENT(1, Flow.EXPENSE, -1, "Reimbursement"),
    ADJUST_UP(1, Flow.NEUTRAL, 0, "Balance correction"),
    ADJUST_DOWN(-1, Flow.NEUTRAL, 0, "Balance correction"),
    DEBT_IN(1, Flow.NEUTRAL, 0, "Debt received"),
    DEBT_OUT(-1, Flow.NEUTRAL, 0, "Debt paid"),
    INVEST_BUY(-1, Flow.NEUTRAL, 0, "Investment bought"),
    INVEST_SELL(1, Flow.NEUTRAL, 0, "Investment sold"),
}

enum class TxStatus { CLEARED, PENDING, RECONCILED }

enum class AccountType(val label: String, val liability: Boolean = false) {
    CASH("Cash"), SAVINGS("Savings account"), CURRENT("Current account"), BANK("Bank account"),
    CREDIT_CARD("Credit card", true), DEBIT_CARD("Debit card"), WALLET("Digital wallet"), PAYPAL("PayPal"),
    ESEWA("eSewa"), KHALTI("Khalti"), INVESTMENT("Investment"), LOAN("Loan", true), MORTGAGE("Mortgage", true),
    CRYPTO("Crypto"), CUSTOM("Custom"),
}

/** Signed effects derived once, at write time, by [Ledger.effect]. */
data class LedgerEffect(val accountDelta: Long, val toAccountDelta: Long, val flow: Flow, val flowBase: Long)

object Ledger {
    /**
     * @param amountMinor positive amount in the account currency
     * @param toAmountMinor positive amount in the destination currency (transfers only)
     * @param baseMinor positive amount in the reporting currency at the transaction-date rate
     */
    fun effect(type: TxType, status: TxStatus, amountMinor: Long, toAmountMinor: Long?, baseMinor: Long): LedgerEffect {
        require(amountMinor > 0) { "Amount must be greater than zero" }
        require(baseMinor >= 0) { "Base amount cannot be negative" }
        if (type == TxType.TRANSFER) require(toAmountMinor != null && toAmountMinor > 0) { "Transfer needs a destination amount" }
        if (status == TxStatus.PENDING) return LedgerEffect(0, 0, type.flow, 0)
        return LedgerEffect(
            accountDelta = type.sign * amountMinor,
            toAccountDelta = if (type == TxType.TRANSFER) toAmountMinor!! else 0,
            flow = type.flow,
            flowBase = type.flowSign * baseMinor,
        )
    }
}

/** One reportable line. A split transaction yields one line per split. Refunds are negative expense lines. */
data class LedgerLine(
    val txId: Long,
    val date: LocalDate,
    val flow: Flow,
    val baseMinor: Long,
    val categoryId: Long? = null,
    val accountId: Long = 0,
    val merchant: String = "",
    val tags: List<String> = emptyList(),
    val business: Boolean = false,
)

data class Summary(val income: Long, val expense: Long) {
    val savings get() = income - expense
    /** Savings as basis points of income; zero when there is no income. */
    val savingsRateBp get() = if (income <= 0) 0 else MoneyMath.ratioBp(savings, income)
}

data class DateRange(val start: LocalDate, val end: LocalDate) {
    init { require(!end.isBefore(start)) { "End date is before start date" } }
    operator fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(end)
    val days: Int get() = (end.toEpochDay() - start.toEpochDay() + 1).toInt()
    fun previous() = DateRange(start.minusDays(days.toLong()), start.minusDays(1))

    companion object {
        fun month(ym: YearMonth) = DateRange(ym.atDay(1), ym.atEndOfMonth())
        fun month(d: LocalDate) = month(YearMonth.from(d))
        fun year(y: Int) = DateRange(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31))
        /** Financial year starting on the first day of [startMonth], e.g. 4 for April or 7 for mid-July style years. */
        fun financialYear(d: LocalDate, startMonth: Int): DateRange {
            val y = if (d.monthValue >= startMonth) d.year else d.year - 1
            val s = LocalDate.of(y, startMonth, 1)
            return DateRange(s, s.plusYears(1).minusDays(1))
        }
    }
}

data class CategoryNode(val id: Long, val name: String, val parentId: Long?)
data class SankeyLink(val from: String, val to: String, val value: Long)

/** All reporting maths. Every screen calls this object, so totals always agree. */
object Reports {
    fun summary(lines: Iterable<LedgerLine>): Summary {
        var inc = 0L; var exp = 0L
        for (l in lines) when (l.flow) {
            Flow.INCOME -> inc = Math.addExact(inc, l.baseMinor)
            Flow.EXPENSE -> exp = Math.addExact(exp, l.baseMinor)
            Flow.NEUTRAL -> Unit
        }
        return Summary(inc, exp)
    }

    fun monthly(lines: Iterable<LedgerLine>, from: YearMonth, to: YearMonth): Map<YearMonth, Summary> {
        val grouped = lines.groupBy { YearMonth.from(it.date) }
        val out = linkedMapOf<YearMonth, Summary>()
        var m = from
        while (!m.isAfter(to)) { out[m] = summary(grouped[m].orEmpty()); m = m.plusMonths(1) }
        return out
    }

    fun daily(lines: Iterable<LedgerLine>, range: DateRange, flow: Flow): Map<LocalDate, Long> {
        val sums = lines.filter { it.flow == flow && it.date in range }.groupBy { it.date }.mapValues { e -> e.value.sumOf { it.baseMinor } }
        return (0 until range.days).associate { val d = range.start.plusDays(it.toLong()); d to (sums[d] ?: 0L) }
    }

    /** Totals by category id. With [parents], subcategories roll up into their parent. */
    fun byCategory(lines: Iterable<LedgerLine>, flow: Flow, parents: Map<Long, Long?> = emptyMap()): List<Pair<Long?, Long>> =
        lines.filter { it.flow == flow }.groupBy { l -> l.categoryId?.let { parents[it] ?: it } }
            .map { (k, v) -> k to v.sumOf { it.baseMinor } }.sortedByDescending { it.second }

    fun byMerchant(lines: Iterable<LedgerLine>, flow: Flow = Flow.EXPENSE): List<Pair<String, Long>> =
        lines.filter { it.flow == flow && it.merchant.isNotBlank() }.groupBy { it.merchant.trim().lowercase() }
            .map { (_, v) -> v.first().merchant.trim() to v.sumOf { it.baseMinor } }.sortedByDescending { it.second }

    fun byWeekday(lines: Iterable<LedgerLine>): Map<java.time.DayOfWeek, Long> =
        java.time.DayOfWeek.entries.associateWith { d -> lines.filter { it.flow == Flow.EXPENSE && it.date.dayOfWeek == d }.sumOf { it.baseMinor } }

    /** Change from previous to current in basis points, or null when there is no previous value to compare. */
    fun changeBp(current: Long, previous: Long): Int? = if (previous == 0L) null else MoneyMath.ratioBp(current - previous, kotlin.math.abs(previous))

    fun dailyAverage(expense: Long, range: DateRange, today: LocalDate): Long {
        val end = if (today.isBefore(range.end)) today else range.end
        if (end.isBefore(range.start)) return 0
        return expense / DateRange(range.start, end).days
    }

    /**
     * Predicted period total = already spent + (average variable spend per elapsed day × days left) + known planned payments.
     * [fixedSpent] (posted planned payments) is left out of the daily average so rent is not multiplied.
     */
    fun forecast(spent: Long, fixedSpent: Long, plannedRemaining: Long, elapsedDays: Int, totalDays: Int): Long {
        if (elapsedDays <= 0) return plannedRemaining
        val variable = (spent - fixedSpent).coerceAtLeast(0)
        val left = (totalDays - elapsedDays).coerceAtLeast(0)
        return spent + variable * left / elapsedDays + plannedRemaining
    }

    /** Running balance at the end of each day. */
    fun balanceSeries(startBalance: Long, deltas: Map<LocalDate, Long>, range: DateRange): List<Pair<LocalDate, Long>> {
        var b = startBalance
        return (0 until range.days).map { val d = range.start.plusDays(it.toLong()); b += deltas[d] ?: 0; d to b }
    }

    fun sankey(lines: List<LedgerLine>, name: (Long?) -> String, parents: Map<Long, Long?>, maxNodes: Int = 6): List<SankeyLink> {
        fun top(flow: Flow): List<Pair<String, Long>> {
            val all = byCategory(lines, flow, parents).filter { it.second > 0 }.map { name(it.first) to it.second }
            val rest = all.drop(maxNodes).sumOf { it.second }
            return all.take(maxNodes) + if (rest > 0) listOf("Other" to rest) else emptyList()
        }
        val s = summary(lines)
        val out = top(Flow.INCOME).map { SankeyLink(it.first, "Income", it.second) }.toMutableList()
        out += top(Flow.EXPENSE).map { SankeyLink("Income", it.first, it.second) }
        if (s.savings > 0) out += SankeyLink("Income", "Saved", s.savings)
        if (s.savings < 0) out += SankeyLink("From savings", "Income", -s.savings)
        return out
    }

    data class Health(val score: Int, val savingsRateBp: Int, val monthsOfExpenses: Int, val debtToAssetsBp: Int, val notes: List<String>)

    /** Transparent 0–100 score: savings rate (40), emergency cover (35), debt load (25). */
    fun health(avgMonthly: Summary, liquid: Long, assets: Long, liabilities: Long): Health {
        val sr = avgMonthly.savingsRateBp
        val months = if (avgMonthly.expense <= 0) 0 else (liquid.coerceAtLeast(0) / avgMonthly.expense).toInt()
        val debt = if (assets <= 0) (if (liabilities > 0) 10_000 else 0) else MoneyMath.ratioBp(liabilities, assets)
        val a = (sr.coerceIn(0, 2000) * 40 / 2000)
        val b = months.coerceIn(0, 6) * 35 / 6
        val c = 25 - (debt.coerceIn(0, 10_000) * 25 / 10_000)
        val notes = buildList {
            add(if (sr >= 2000) "You keep at least 20% of what you earn." else "Saving 20% of income would add ${40 - a} points.")
            add(if (months >= 6) "You have 6 or more months of expenses set aside." else "Cash covers about $months months of expenses. Six is the target used here.")
            add(if (debt == 0) "No debt recorded." else "Debt equals ${debt / 100}% of your assets.")
        }
        return Health(a + b + c, sr, months, debt, notes)
    }
}
