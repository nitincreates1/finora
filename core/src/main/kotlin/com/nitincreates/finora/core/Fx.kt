package com.nitincreates.finora.core

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate

/** One unit of [base] equals [rate] units of [quote] on [date]. */
data class FxRate(val base: String, val quote: String, val date: LocalDate, val rate: BigDecimal, val manual: Boolean)

class FxTable(rates: List<FxRate>) {
    private val byPair = rates.groupBy { it.base to it.quote }.mapValues { e -> e.value.sortedBy { it.date } }

    private fun pick(base: String, quote: String, on: LocalDate, manual: Boolean): FxRate? {
        val l = byPair[base to quote]?.filter { it.manual == manual } ?: return null
        return l.lastOrNull { !it.date.isAfter(on) } ?: l.firstOrNull()
    }

    private fun direct(from: String, to: String, on: LocalDate, manual: Boolean): BigDecimal? =
        pick(from, to, on, manual)?.rate ?: pick(to, from, on, manual)?.rate?.let { BigDecimal.ONE.divide(it, MathContext.DECIMAL64) }

    /**
     * Your own rate wins, then a stored market rate, then a cross rate through [PIVOT].
     * Uses the latest rate on or before the date. Returns null when nothing is known; a rate is never guessed.
     */
    fun rate(from: String, to: String, on: LocalDate): BigDecimal? {
        if (from == to) return BigDecimal.ONE
        direct(from, to, on, true)?.let { return it }
        direct(from, to, on, false)?.let { return it }
        val a = pick(PIVOT, from, on, false)?.rate ?: return null
        val b = pick(PIVOT, to, on, false)?.rate ?: return null
        return b.divide(a, MathContext.DECIMAL64)
    }

    companion object { const val PIVOT = "USD" }
}
