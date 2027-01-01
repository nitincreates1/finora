package com.nitincreates.finora.core

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

// ---------------------------------------------------------------- portfolio

enum class AssetClass(val label: String) {
    STOCK("Stock"), ETF("ETF"), FUND("Mutual fund"), CRYPTO("Crypto"), GOLD("Gold"),
    FIXED_DEPOSIT("Fixed deposit"), REAL_ESTATE("Real estate"), CUSTOM("Custom"),
}
enum class TradeType { BUY, SELL, DIVIDEND, FEE }

data class Trade(val type: TradeType, val date: LocalDate, val quantity: BigDecimal, val price: BigDecimal, val fee: Long = 0)

data class Position(
    val quantity: BigDecimal, val cost: Long, val averageCost: BigDecimal, val value: Long,
    val realized: Long, val unrealized: Long, val dividends: Long, val fees: Long,
) { val totalReturn get() = realized + unrealized + dividends }

/** Average-cost accounting. Buy fees are part of cost; sell fees reduce the realised gain. */
object Portfolio {
    fun position(trades: List<Trade>, currentPrice: BigDecimal?, currency: String): Position {
        val d = Currencies.digits(currency)
        var qty = BigDecimal.ZERO; var cost = BigDecimal.ZERO
        var realized = 0L; var dividends = 0L; var fees = 0L
        for (t in trades.sortedBy { it.date }) {
            val gross = t.quantity.multiply(t.price)
            when (t.type) {
                TradeType.BUY -> { qty += t.quantity; cost += gross + BigDecimal.valueOf(t.fee, d); fees += t.fee }
                TradeType.SELL -> {
                    require(t.quantity <= qty) { "Cannot sell more than you hold" }
                    val out = if (t.quantity.compareTo(qty) == 0) cost else cost.multiply(t.quantity).divide(qty, MathContext.DECIMAL64)
                    realized += MoneyMath.toMinor(gross - out, currency) - t.fee
                    qty -= t.quantity; cost -= out; fees += t.fee
                }
                TradeType.DIVIDEND -> dividends += MoneyMath.toMinor(gross, currency) - t.fee
                TradeType.FEE -> { fees += t.fee; realized -= t.fee }
            }
        }
        val costMinor = MoneyMath.toMinor(cost, currency)
        val value = if (currentPrice == null) costMinor else MoneyMath.toMinor(qty.multiply(currentPrice), currency)
        val avg = if (qty.signum() == 0) BigDecimal.ZERO else cost.divide(qty, MathContext.DECIMAL64)
        return Position(qty, costMinor, avg, value, realized, value - costMinor, dividends, fees)
    }
}

// ---------------------------------------------------------------- creator business

enum class DealStatus(val label: String) {
    NEGOTIATING("Negotiating"), CONFIRMED("Confirmed"), IN_PROGRESS("In progress"), DELIVERED("Delivered"),
    INVOICED("Invoiced"), PARTIALLY_PAID("Partially paid"), PAID("Paid"), OVERDUE("Overdue"), CANCELLED("Cancelled"),
}
enum class DealKind(val label: String) {
    COLLAB("Brand collaboration"), SPONSORSHIP("Sponsorship"), AD_REVENUE("Platform revenue"), AFFILIATE("Affiliate"),
    FREELANCE("Freelancing"), PRODUCT("Digital product"), AGENCY("Agency payment"), OTHER("Other"),
}

data class DealPayment(val gross: Long, val fee: Long, val tax: Long) {
    val net get() = gross - fee - tax
    init {
        require(gross > 0) { "Payment must be greater than zero" }
        require(fee >= 0 && tax >= 0) { "Fees and tax cannot be negative" }
        require(fee + tax <= gross) { "Fees and tax are more than the payment" }
    }
}

data class DealFinancials(val agreed: Long, val gross: Long, val fees: Long, val tax: Long) {
    val net get() = gross - fees - tax
    val outstanding get() = (agreed - gross).coerceAtLeast(0)
}

object Creator {
    fun financials(agreed: Long, payments: List<DealPayment>) =
        DealFinancials(agreed, payments.sumOf { it.gross }, payments.sumOf { it.fee }, payments.sumOf { it.tax })

    /** Payments and the due date drive the status; the stored status only covers what they cannot tell. */
    fun effectiveStatus(stored: DealStatus, f: DealFinancials, due: LocalDate?, today: LocalDate): DealStatus = when {
        stored == DealStatus.CANCELLED || stored == DealStatus.NEGOTIATING && f.gross == 0L -> stored
        f.agreed > 0 && f.outstanding == 0L -> DealStatus.PAID
        due != null && today.isAfter(due) -> DealStatus.OVERDUE
        f.gross > 0 -> DealStatus.PARTIALLY_PAID
        stored == DealStatus.PAID || stored == DealStatus.PARTIALLY_PAID || stored == DealStatus.OVERDUE -> DealStatus.INVOICED
        else -> stored
    }

    /** Money you can reasonably expect: agreed work that is not cancelled or still being negotiated. */
    fun receivable(status: DealStatus, f: DealFinancials) =
        if (status == DealStatus.CANCELLED || status == DealStatus.NEGOTIATING) 0L else f.outstanding

    fun nextInvoiceNumber(existing: List<String>, year: Int, prefix: String = "INV"): String {
        val head = "$prefix-$year-"
        val max = existing.filter { it.startsWith(head) }.mapNotNull { it.removePrefix(head).toIntOrNull() }.maxOrNull() ?: 0
        return head + (max + 1).toString().padStart(3, '0')
    }
}

// ---------------------------------------------------------------- group expenses

data class Settlement(val from: Long, val to: Long, val amount: Long)

object GroupSplit {
    /** Positive balance: the member is owed money. */
    fun balances(members: List<Long>, expenses: List<Triple<Long, Long, Map<Long, Long>>>): Map<Long, Long> {
        val b = members.associateWith { 0L }.toMutableMap()
        for ((payer, amount, shares) in expenses) {
            require(shares.values.sum() == amount) { "Shares must add up to the expense" }
            b[payer] = (b[payer] ?: 0) + amount
            shares.forEach { (m, s) -> b[m] = (b[m] ?: 0) - s }
        }
        return b
    }

    fun settle(balances: Map<Long, Long>): List<Settlement> {
        val owe = balances.filter { it.value < 0 }.map { it.key to -it.value }.sortedByDescending { it.second }.toMutableList()
        val due = balances.filter { it.value > 0 }.map { it.key to it.value }.sortedByDescending { it.second }.toMutableList()
        val out = mutableListOf<Settlement>()
        while (owe.isNotEmpty() && due.isNotEmpty()) {
            val (a, x) = owe.first(); val (c, y) = due.first()
            val m = minOf(x, y)
            out += Settlement(a, c, m)
            if (x == m) owe.removeAt(0) else owe[0] = a to x - m
            if (y == m) due.removeAt(0) else due[0] = c to y - m
        }
        return out
    }
}

// ---------------------------------------------------------------- keypad calculator

object Calculator {
    /** Evaluates + − × ÷ and % with normal precedence. Returns null while the expression is incomplete. */
    fun eval(input: String): BigDecimal? {
        val s = input.replace("×", "*").replace("÷", "/").replace("−", "-").replace(",", "").replace(" ", "").trimEnd('+', '-', '*', '/', '.')
        if (s.isEmpty()) return null
        var i = 0
        fun number(): BigDecimal? {
            val st = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            val n = s.substring(st, i).toBigDecimalOrNull() ?: return null
            if (i < s.length && s[i] == '%') { i++; return n.movePointLeft(2) }
            return n
        }
        fun term(): BigDecimal? {
            var v = number() ?: return null
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]; val r = number() ?: return null
                v = if (op == '*') v.multiply(r) else { if (r.signum() == 0) return null; v.divide(r, MathContext.DECIMAL64) }
            }
            return v
        }
        var v = term() ?: return null
        while (i < s.length) {
            val op = s[i++]; if (op != '+' && op != '-') return null
            val r = term() ?: return null
            v = if (op == '+') v + r else v - r
        }
        return v
    }
}
