package com.nitincreates.finora.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/** Currency metadata. Amounts are always integer minor units; no Float or Double is used for money. */
object Currencies {
    private val cryptoDigits = mapOf("BTC" to 8, "ETH" to 8, "SOL" to 8, "BNB" to 8, "XRP" to 6, "USDT" to 6, "USDC" to 6)
    private val symbols = mapOf(
        "NPR" to "Rs ", "INR" to "₹", "USD" to "$", "EUR" to "€", "GBP" to "£", "AUD" to "A$", "CAD" to "C$",
        "AED" to "AED ", "JPY" to "¥", "CNY" to "CN¥", "KRW" to "₩", "BDT" to "৳", "BTC" to "₿",
    )
    val featured = listOf("NPR", "INR", "USD", "EUR", "GBP", "AUD", "CAD", "AED")

    val all: List<String> by lazy {
        val iso = Currency.getAvailableCurrencies()
            .filter { it.defaultFractionDigits >= 0 && !it.currencyCode.startsWith("X") || it.currencyCode in setOf("XAF", "XOF", "XPF", "XCD") }
            .map { it.currencyCode }.sorted()
        featured + iso.filter { it !in featured } + cryptoDigits.keys
    }

    fun digits(code: String): Int = cryptoDigits[code]
        ?: runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)

    fun isKnown(code: String) = code in cryptoDigits || runCatching { Currency.getInstance(code) }.isSuccess
    fun symbol(code: String): String = symbols[code] ?: "$code "
    fun displayName(code: String): String = runCatching { Currency.getInstance(code).getDisplayName(java.util.Locale.ENGLISH) }.getOrDefault(code)
}

data class Money(val minor: Long, val currency: String) {
    operator fun plus(o: Money): Money { requireSame(o); return copy(minor = Math.addExact(minor, o.minor)) }
    operator fun minus(o: Money): Money { requireSame(o); return copy(minor = Math.subtractExact(minor, o.minor)) }
    private fun requireSame(o: Money) = require(currency == o.currency) { "Cannot combine $currency with ${o.currency}" }
}

object MoneyMath {
    val ROUND: RoundingMode = RoundingMode.HALF_EVEN

    fun toMinor(value: BigDecimal, currency: String): Long =
        value.movePointRight(Currencies.digits(currency)).setScale(0, ROUND).longValueExact()

    fun toDecimal(minor: Long, currency: String): BigDecimal =
        BigDecimal.valueOf(minor, Currencies.digits(currency))

    /** Converts using [rate] = units of [to] per one unit of [from]. */
    fun convert(minor: Long, from: String, to: String, rate: BigDecimal): Long {
        if (from == to) return minor
        require(rate.signum() > 0) { "Exchange rate must be positive" }
        return toMinor(toDecimal(minor, from).multiply(rate), to)
    }

    /** Rate implied by an actual cross-currency transfer. */
    fun impliedRate(fromMinor: Long, from: String, toMinor: Long, to: String): BigDecimal {
        require(fromMinor > 0) { "Amount must be positive" }
        return toDecimal(toMinor, to).divide(toDecimal(fromMinor, from), 10, ROUND).stripTrailingZeros()
    }

    /** Percentage in basis points (1% = 100). */
    fun ofBasisPoints(minor: Long, bp: Int): Long =
        BigDecimal.valueOf(minor).multiply(BigDecimal.valueOf(bp.toLong())).divide(BigDecimal(10_000), 0, ROUND).longValueExact()

    fun ratioBp(part: Long, whole: Long): Int =
        if (whole == 0L) 0 else BigDecimal.valueOf(part).multiply(BigDecimal(10_000)).divide(BigDecimal.valueOf(whole), 0, ROUND)
            .toLong().coerceIn(-1_000_000, 1_000_000).toInt()

    /** Splits [total] by weights so the parts always add up exactly to the total (largest remainder). */
    fun allocate(total: Long, weights: List<Long>): List<Long> {
        require(weights.isNotEmpty() && weights.all { it >= 0 } && weights.sum() > 0) { "Weights must be positive" }
        val sum = BigDecimal.valueOf(weights.sum())
        val exact = weights.map { BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(it)) }
        val base = exact.map { it.divide(sum, 0, RoundingMode.DOWN).toLong() }.toMutableList()
        var left = total - base.sum()
        val order = exact.indices.sortedByDescending { exact[it].remainder(sum).abs() }
        var i = 0
        while (left != 0L) {
            val step = if (left > 0) 1 else -1
            base[order[i % order.size]] += step.toLong(); left -= step; i++
        }
        return base
    }
}

enum class Grouping { INDIAN, INTERNATIONAL }

class MoneyFormatter(val grouping: Grouping = Grouping.INDIAN) {
    fun number(minor: Long, currency: String, trimZeros: Boolean = false): String {
        val plain = MoneyMath.toDecimal(kotlin.math.abs(minor), currency).toPlainString()
        val whole = plain.substringBefore('.')
        var frac = plain.substringAfter('.', "")
        if (trimZeros && frac.all { it == '0' }) frac = ""
        return group(whole) + if (frac.isEmpty()) "" else ".$frac"
    }

    fun format(minor: Long, currency: String, trimZeros: Boolean = false, plus: Boolean = false): String {
        val sign = if (minor < 0) "−" else if (plus && minor > 0) "+" else ""
        return sign + Currencies.symbol(currency) + number(minor, currency, trimZeros)
    }

    /** Short form for charts and tiles, e.g. 1.2L or 120K. */
    fun compact(minor: Long, currency: String): String {
        val v = MoneyMath.toDecimal(kotlin.math.abs(minor), currency)
        val units = if (grouping == Grouping.INDIAN) listOf(10_000_000L to "Cr", 100_000L to "L", 1_000L to "K")
        else listOf(1_000_000_000L to "B", 1_000_000L to "M", 1_000L to "K")
        val u = units.firstOrNull { v >= BigDecimal.valueOf(it.first) }
        val body = if (u == null) v.setScale(0, RoundingMode.HALF_UP).toPlainString()
        else v.divide(BigDecimal.valueOf(u.first), 1, RoundingMode.DOWN).stripTrailingZeros().toPlainString() + u.second
        return (if (minor < 0) "−" else "") + Currencies.symbol(currency) + body
    }

    fun group(digits: String): String {
        if (digits.length <= 3) return digits
        val last = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val size = if (grouping == Grouping.INDIAN) 2 else 3
        return rest.reversed().chunked(size).joinToString(",").reversed() + "," + last
    }
}
