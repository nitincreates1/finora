package com.nitincreates.finora.core

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

private fun d(s: String) = LocalDate.parse(s)
private fun line(date: String, flow: Flow, amt: Long, cat: Long? = 1, acc: Long = 1, m: String = "", tags: List<String> = emptyList()) = LedgerLine(0, d(date), flow, amt, cat, acc, m, tags)

class MoneyTest {
    @Test fun minorUnitsRespectCurrencyDigits() {
        assertEquals(150050L, MoneyMath.toMinor(BigDecimal("1500.50"), "NPR"))
        assertEquals(1500L, MoneyMath.toMinor(BigDecimal("1500"), "JPY"))
        assertEquals(1234L, MoneyMath.toMinor(BigDecimal("1.234"), "KWD"))
        assertEquals(12345678L, MoneyMath.toMinor(BigDecimal("0.12345678"), "BTC"))
    }
    @Test fun convertsAcrossDifferentDigits() {
        assertEquals(1335000L, MoneyMath.convert(10000, "USD", "NPR", BigDecimal("133.50")))
        assertEquals(15000L, MoneyMath.convert(10000, "USD", "JPY", BigDecimal("150")))
    }
    @Test fun noBinaryFloatingPointDrift() { var m = Money(0, "USD"); repeat(1000) { m += Money(10, "USD") }; assertEquals(10000L, m.minor) }
    @Test(expected = IllegalArgumentException::class) fun cannotAddDifferentCurrencies() { Money(1, "USD") + Money(1, "NPR") }
    @Test(expected = IllegalArgumentException::class) fun rejectsZeroRate() { MoneyMath.convert(100, "USD", "NPR", BigDecimal.ZERO) }
    @Test(expected = ArithmeticException::class) fun overflowFailsLoudly() { Money(Long.MAX_VALUE, "USD") + Money(1, "USD") }
    @Test fun allocationAlwaysAddsUp() {
        assertEquals(listOf(34L, 33L, 33L), MoneyMath.allocate(100, listOf(1, 1, 1)))
        for (t in 1L..500L) assertEquals(t, MoneyMath.allocate(t, listOf(3, 7, 11, 2)).sum())
    }
    @Test fun indianAndInternationalGrouping() {
        assertEquals("₹12,34,567.89", MoneyFormatter(Grouping.INDIAN).format(123456789, "INR"))
        assertEquals("₹1,234,567.89", MoneyFormatter(Grouping.INTERNATIONAL).format(123456789, "INR"))
        assertEquals("−Rs 1,500", MoneyFormatter().format(-150000, "NPR", trimZeros = true))
        assertEquals("Rs 1.2L", MoneyFormatter().compact(12345600, "NPR"))
    }
    @Test fun supportsFeaturedCurrencies() { listOf("NPR", "INR", "USD", "EUR", "GBP", "AUD", "CAD", "AED").forEach { assertTrue(it in Currencies.all) }; assertTrue(Currencies.all.size > 150) }
    @Test fun calculator() {
        assertEquals(0, BigDecimal("170").compareTo(Calculator.eval("50+30×4")))
        assertEquals(0, BigDecimal("25").compareTo(Calculator.eval("100÷4+")))
        assertEquals(0, BigDecimal("13").compareTo(Calculator.eval("100×13%")))
        assertNull(Calculator.eval("5÷0")); assertNull(Calculator.eval(""))
    }
}

class LedgerTest {
    private fun eff(t: TxType, s: TxStatus = TxStatus.CLEARED) = Ledger.effect(t, s, 1000, if (t == TxType.TRANSFER) 1000 else null, 1000)
    @Test fun transferNeverTouchesIncomeOrExpense() { val e = eff(TxType.TRANSFER); assertEquals(-1000, e.accountDelta); assertEquals(1000, e.toAccountDelta); assertEquals(0, e.flowBase); assertEquals(Flow.NEUTRAL, e.flow) }
    @Test fun creditCardRepaymentIsNotASecondExpense() {
        val purchase = eff(TxType.EXPENSE); val repay = eff(TxType.TRANSFER)
        assertEquals(1000, purchase.flowBase + repay.flowBase)
        assertEquals("card is settled", 0, purchase.accountDelta + repay.toAccountDelta)
    }
    @Test fun refundReducesSpendingInsteadOfAddingIncome() { val e = eff(TxType.REFUND); assertEquals(1000, e.accountDelta); assertEquals(Flow.EXPENSE, e.flow); assertEquals(-1000, e.flowBase) }
    @Test fun pendingAffectsNothing() { val e = eff(TxType.INCOME, TxStatus.PENDING); assertEquals(0, e.accountDelta); assertEquals(0, e.flowBase) }
    @Test fun loansInvestmentsAndCorrectionsAreNeutral() = listOf(TxType.DEBT_IN, TxType.DEBT_OUT, TxType.INVEST_BUY, TxType.INVEST_SELL, TxType.ADJUST_UP, TxType.ADJUST_DOWN).forEach { assertEquals(Flow.NEUTRAL, eff(it).flow); assertEquals(0, eff(it).flowBase) }
    @Test(expected = IllegalArgumentException::class) fun rejectsZeroAmount() { Ledger.effect(TxType.EXPENSE, TxStatus.CLEARED, 0, null, 0) }
    @Test(expected = IllegalArgumentException::class) fun transferNeedsDestinationAmount() { Ledger.effect(TxType.TRANSFER, TxStatus.CLEARED, 10, null, 10) }
}

class ReportsTest {
    private val lines = listOf(line("2026-01-05", Flow.INCOME, 100_000, 9), line("2026-01-10", Flow.EXPENSE, 30_000, 2, m = "Shop"), line("2026-01-11", Flow.EXPENSE, -5_000, 2, m = "shop"), line("2026-02-01", Flow.EXPENSE, 10_000, 3), line("2026-01-12", Flow.NEUTRAL, 0))
    @Test fun summaryNetsRefunds() { val s = Reports.summary(lines.filter { it.date.monthValue == 1 }); assertEquals(100_000, s.income); assertEquals(25_000, s.expense); assertEquals(7500, s.savingsRateBp) }
    @Test fun savingsRateWithoutIncomeIsZero() = assertEquals(0, Summary(0, 500).savingsRateBp)
    @Test fun monthlyIncludesEmptyMonths() { val m = Reports.monthly(lines, YearMonth.of(2025, 12), YearMonth.of(2026, 2)); assertEquals(3, m.size); assertEquals(0, m[YearMonth.of(2025, 12)]!!.expense) }
    @Test fun categoryRollup() = assertEquals(listOf<Pair<Long?, Long>>(1L to 35_000L), Reports.byCategory(lines, Flow.EXPENSE, mapOf(2L to 1L, 3L to 1L)))
    @Test fun merchantsIgnoreCase() = assertEquals(listOf("Shop" to 25_000L), Reports.byMerchant(lines))
    @Test fun forecastDoesNotMultiplyFixedBills() { assertEquals(3000 + 1000L * 20 / 10 + 500, Reports.forecast(3000, 2000, 500, 10, 30)); assertEquals(500, Reports.forecast(0, 0, 500, 0, 30)) }
    @Test fun comparisonWithoutHistoryIsNull() { assertNull(Reports.changeBp(5, 0)); assertEquals(5000, Reports.changeBp(150, 100)) }
    @Test fun sankeyBalances() { val l = Reports.sankey(lines, { "c$it" }, emptyMap()); assertEquals(l.filter { it.to == "Income" }.sumOf { it.value }, l.filter { it.from == "Income" }.sumOf { it.value }) }
    @Test fun sankeyShowsShortfall() { val l = Reports.sankey(listOf(line("2026-01-01", Flow.INCOME, 100), line("2026-01-01", Flow.EXPENSE, 150)), { "x" }, emptyMap()); assertEquals(50, l.first { it.from == "From savings" }.value) }
    @Test fun balances() = assertEquals(listOf(90L, 90L, 140L), Reports.balanceSeries(100, mapOf(d("2026-01-01") to -10L, d("2026-01-03") to 50L), DateRange(d("2026-01-01"), d("2026-01-03"))).map { it.second })
    @Test fun financialYear() { assertEquals(d("2025-04-01"), DateRange.financialYear(d("2026-03-31"), 4).start); assertEquals(d("2027-03-31"), DateRange.financialYear(d("2026-04-01"), 4).end) }
    @Test fun healthIsBounded() { assertEquals(100, Reports.health(Summary(1000, 500), 5000, 5000, 0).score); assertTrue(Reports.health(Summary(0, 500), 0, 0, 100).score in 0..100) }
}

class RecurrenceTest {
    @Test fun monthEndDoesNotDrift() = assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30").map(::d), Recurrence(d("2027-01-31"), Freq.MONTHLY).sequence().take(4).toList())
    @Test fun leapYear() { assertEquals(d("2028-02-29"), Recurrence(d("2028-01-31"), Freq.MONTHLY).sequence().elementAt(1)); assertEquals(listOf("2028-02-29", "2029-02-28", "2030-02-28", "2031-02-28", "2032-02-29").map(::d), Recurrence(d("2028-02-29"), Freq.YEARLY).sequence().take(5).toList()) }
    @Test fun weekdaysAndInterval() = assertEquals(listOf("2027-01-06", "2027-01-08", "2027-01-18", "2027-01-20").map(::d), Recurrence(d("2027-01-06"), Freq.WEEKLY, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)).sequence().take(5).toList().let { listOf(it[0], it[1], it[2], it[3]) })
    @Test fun nthAndLastWeekday() { assertEquals(d("2027-02-09"), Recurrence(d("2027-01-12"), Freq.MONTHLY, nthWeekday = 2).sequence().elementAt(1)); assertEquals(d("2027-02-23"), Recurrence(d("2027-01-26"), Freq.MONTHLY, nthWeekday = -1).sequence().elementAt(1)) }
    @Test fun lastDay() = assertEquals(d("2027-02-28"), Recurrence(d("2027-01-15"), Freq.MONTHLY, lastDayOfMonth = true).sequence().elementAt(1))
    @Test fun limits() { assertEquals(3, Recurrence(d("2027-01-01"), Freq.DAILY, count = 3).sequence().count()); assertEquals(d("2027-01-03"), Recurrence(d("2027-01-01"), Freq.DAILY, until = d("2027-01-03")).sequence().last()) }
    @Test fun costs() { assertEquals(100, Recurrence(d("2027-01-01"), Freq.YEARLY).monthlyCost(1200)); assertEquals(400, Recurrence(d("2027-01-01"), Freq.MONTHLY, 3).annualCost(100)) }
}

class BudgetGoalLoanTest {
    private val b = BudgetSpec(BudgetPeriod.MONTHLY, 30_000, d("2026-01-01"), categoryIds = setOf(1))
    @Test fun statusAndAllowance() { val s = Budgets.status(b, listOf(line("2026-04-05", Flow.EXPENSE, 10_000), line("2026-04-06", Flow.EXPENSE, 999, cat = 7)), d("2026-04-11")); assertEquals(10_000, s.spent); assertEquals(3333, s.usedBp); assertEquals(20, s.daysLeft); assertEquals(1000, s.dailyAllowance) }
    @Test fun subcategoriesCount() = assertEquals(500, Budgets.status(b, listOf(line("2026-04-05", Flow.EXPENSE, 500, cat = 8)), d("2026-04-11"), mapOf(8L to 1L)).spent)
    @Test fun rolloverCarriesBothWays() { val s = Budgets.status(b.copy(rollover = true), listOf(line("2026-01-05", Flow.EXPENSE, 20_000), line("2026-02-05", Flow.EXPENSE, 35_000)), d("2026-03-01")); assertEquals(5_000, s.carried); assertEquals(35_000, s.available) }
    @Test fun refundFreesBudget() = assertEquals(4_000, Budgets.status(b, listOf(line("2026-04-05", Flow.EXPENSE, 10_000), line("2026-04-06", Flow.EXPENSE, -6_000)), d("2026-04-11")).spent)
    @Test fun thresholdsFireOnce() { assertEquals(listOf(75, 90), Budgets.crossed(9100, listOf(50, 75, 90, 100), setOf(50))); assertEquals(emptyList<Int>(), Budgets.crossed(9100, listOf(50, 75, 90), setOf(50, 75, 90))) }
    @Test fun projectTag() = assertEquals(100, Budgets.status(b.copy(categoryIds = emptySet(), tag = "Trip"), listOf(line("2026-04-05", Flow.EXPENSE, 100, tags = listOf("trip")), line("2026-04-05", Flow.EXPENSE, 50)), d("2026-04-11")).spent)
    @Test fun recommendation() { assertEquals(20_000L * 1, Budgets.recommend(listOf(15_000, 19_500, 40_000), "NPR")); assertNull(Budgets.recommend(listOf(100), "NPR")) }

    @Test fun goal() { val p = Goals.plan(120_000, listOf(d("2026-01-01") to 30_000L), d("2026-12-01"), d("2026-04-01")); assertEquals(90_000, p.remaining); assertEquals(10_000L, p.requiredMonthly); assertEquals(d("2026-12-27"), p.estimated) }
    @Test fun goalDone() = assertEquals(0, Goals.plan(100, listOf(d("2026-01-01") to 150L), null, d("2026-02-01")).remaining)
    @Test fun goalsNeverCreateMoney() = assertEquals(7_000, Goals.unallocated(10_000, 3_000))
    @Test(expected = IllegalArgumentException::class) fun cannotAllocateOver100() { Goals.autoAllocate(100, listOf(1L to 60, 2L to 50)) }

    @Test fun emiMatchesKnownValue() = assertEquals(888_488, Loans.emi(10_000_000, 1200, 12))
    @Test fun scheduleClosesExactly() { val s = Loans.schedule(10_000_000, 1200, 12, d("2027-01-31")); assertEquals(12, s.size); assertEquals(10_000_000, s.sumOf { it.principal }); assertEquals(0, s.last().balance); assertEquals(d("2027-02-28"), s[1].date); s.forEach { assertEquals(it.payment, it.principal + it.interest) } }
    @Test fun zeroInterest() { val s = Loans.schedule(1000, 0, 3, d("2027-01-01")); assertEquals(listOf(334L, 334L, 332L), s.map { it.payment }) }
    @Test fun paymentSplitsInterestFirst() { assertEquals(100_000L to 400_000L, Loans.splitPayment(10_000_000, 1200, 500_000)); assertEquals(1L to 100L, Loans.splitPayment(100, 1200, 5000)) }
    @Test(expected = IllegalArgumentException::class) fun tooSmallPayment() { Loans.schedule(10_000_000, 1200, 12, d("2027-01-01"), emi = 50_000) }
}

class BusinessTest {
    private fun t(ty: TradeType, day: String, q: String, p: String, f: Long = 0) = Trade(ty, d(day), BigDecimal(q), BigDecimal(p), f)
    @Test fun averageCost() { val p = Portfolio.position(listOf(t(TradeType.BUY, "2026-01-01", "10", "100"), t(TradeType.BUY, "2026-02-01", "10", "200", 1000), t(TradeType.SELL, "2026-03-01", "5", "180", 500), t(TradeType.DIVIDEND, "2026-03-02", "15", "2")), BigDecimal("160"), "USD"); assertEquals(0, BigDecimal("15").compareTo(p.quantity)); assertEquals(225_750, p.cost); assertEquals(240_000, p.value); assertEquals(14_250, p.realized); assertEquals(24_250 - 10_000, p.realized); assertEquals(14_250, p.unrealized); assertEquals(3_000, p.dividends); assertEquals(1_500, p.fees) }
    @Test fun sellingEverythingLeavesNoCost() { val p = Portfolio.position(listOf(t(TradeType.BUY, "2026-01-01", "3", "33.33"), t(TradeType.SELL, "2026-01-02", "3", "40")), null, "USD"); assertEquals(0, p.cost); assertEquals(2001, p.realized) }
    @Test(expected = IllegalArgumentException::class) fun cannotOversell() { Portfolio.position(listOf(t(TradeType.BUY, "2026-01-01", "1", "1"), t(TradeType.SELL, "2026-01-02", "2", "1")), null, "USD") }

    @Test fun unpaidInvoiceIsNotIncome() { val f = Creator.financials(50_000, emptyList()); assertEquals(0, f.net); assertEquals(50_000, f.outstanding) }
    @Test fun partialPaymentAndFees() { val f = Creator.financials(50_000, listOf(DealPayment(20_000, 800, 1_000))); assertEquals(18_200, f.net); assertEquals(30_000, f.outstanding); assertEquals(DealStatus.PARTIALLY_PAID, Creator.effectiveStatus(DealStatus.INVOICED, f, d("2027-02-01"), d("2027-01-01"))); assertEquals(DealStatus.OVERDUE, Creator.effectiveStatus(DealStatus.INVOICED, f, d("2026-12-01"), d("2027-01-01"))) }
    @Test fun paidWinsOverOverdue() = assertEquals(DealStatus.PAID, Creator.effectiveStatus(DealStatus.INVOICED, Creator.financials(100, listOf(DealPayment(100, 0, 0))), d("2020-01-01"), d("2027-01-01")))
    @Test fun deletedPaymentRevertsStatus() = assertEquals(DealStatus.INVOICED, Creator.effectiveStatus(DealStatus.PAID, Creator.financials(100, emptyList()), null, d("2027-01-01")))
    @Test fun negotiatingAndCancelledAreNotReceivable() { val f = Creator.financials(100, emptyList()); assertEquals(0, Creator.receivable(DealStatus.NEGOTIATING, f)); assertEquals(0, Creator.receivable(DealStatus.CANCELLED, f)); assertEquals(100, Creator.receivable(DealStatus.INVOICED, f)) }
    @Test fun invoiceNumbers() = assertEquals("INV-2027-008", Creator.nextInvoiceNumber(listOf("INV-2027-007", "INV-2026-099", "custom"), 2027))
    @Test(expected = IllegalArgumentException::class) fun feesCannotExceedPayment() { DealPayment(100, 80, 30) }

    @Test fun settleUp() { val b = GroupSplit.balances(listOf(1, 2, 3), listOf(Triple(1L, 900L, mapOf(1L to 300L, 2L to 300L, 3L to 300L)), Triple(2L, 300L, mapOf(3L to 300L)))); assertEquals(mapOf(1L to 600L, 2L to 0L, 3L to -600L), b); assertEquals(listOf(Settlement(3, 1, 600)), GroupSplit.settle(b)) }
}

class SmartTest {
    private val today = d("2026-12-31")
    private fun tx(s: String) = NaturalLanguage.parse(s, today) as ParsedTx
    @Test fun dinner() { val p = tx("Spent 1500 NPR on dinner yesterday."); assertEquals(TxType.EXPENSE, p.type); assertEquals(0, BigDecimal(1500).compareTo(p.amount)); assertEquals("NPR", p.currency); assertEquals(d("2026-12-30"), p.date); assertEquals("Dinner", p.note); assertEquals("Food", p.categoryHint) }
    @Test fun brandIncome() { val p = tx("Received 500 USD from a brand collaboration."); assertEquals(TxType.INCOME, p.type); assertEquals("USD", p.currency); assertEquals("Creator income", p.categoryHint) }
    @Test fun transfer() { val p = tx("Transferred 10000 INR from bank to cash."); assertEquals(TxType.TRANSFER, p.type); assertEquals("bank", p.fromAccount); assertEquals("cash", p.toAccount) }
    @Test fun lakhSymbolsAndMerchant() { assertEquals(0, BigDecimal(150000).compareTo(tx("received 1.5 lakh from client").amount)); val p = tx("paid $12.50 for coffee at Himalayan Java on 5 Jan"); assertEquals("USD", p.currency); assertEquals("Himalayan Java", p.merchant); assertEquals(d("2026-01-05"), p.date) }
    @Test fun dateNumbersAreNotAmounts() { val p = tx("Spent 200 on lunch 3 days ago"); assertEquals(0, BigDecimal(200).compareTo(p.amount)); assertEquals(d("2026-12-28"), p.date) }
    @Test fun noAmountIsRefused() = assertTrue(NaturalLanguage.parse("bought some milk", today) is NotUnderstood)
    @Test fun queries() {
        val q = NaturalLanguage.parse("Show my total business expenses this month.", today) as Query.Spending; assertEquals(true, q.business); assertEquals(d("2026-12-01"), q.range.start)
        assertEquals(Query.PendingBrands, NaturalLanguage.parse("Which brands have pending payments?", today))
        val i = NaturalLanguage.parse("How much did I earn from Instagram this year?", today) as Query.Income; assertEquals("Instagram", i.platform); assertEquals(d("2026-01-01"), i.range.start)
        assertEquals("food", (NaturalLanguage.parse("How much did I spend on food last month?", today) as Query.Spending).topic)
    }
    @Test fun receipt() { val r = ReceiptParser.parse("BHAT BHATENI STORE\nTax Invoice\nDate: 12/11/2026\nRice 850.00\nSub Total 1,200.00\nVAT 13% 156.00\nGrand Total NPR 1,356.00\nCash 1500.00", today); assertEquals(0, BigDecimal("1356").compareTo(r.amount)); assertEquals("BHAT BHATENI STORE", r.merchant); assertEquals(d("2026-11-12"), r.date); assertEquals("NPR", r.currency) }
    @Test fun receiptWithoutTotalStillAsks() = assertNull(ReceiptParser.parse("hello\nworld", today).amount)
    @Test fun notificationRejectsCodes() { assertNull(NotificationParser.parse("Your OTP is 123456 for payment of Rs 500")); assertNull(NotificationParser.parse("Get cashback up to Rs 500 offer")); assertNull(NotificationParser.parse("Payment of Rs 200 failed")) }
    @Test fun notificationPayment() { val n = NotificationParser.parse("NPR 1,250.00 paid to Daraz Nepal via eSewa")!!; assertEquals(TxType.EXPENSE, n.type); assertEquals("Daraz Nepal", n.merchant); assertEquals("NPR", n.currency) }
    @Test fun rules() { val r = listOf(Rule(1, RuleField.ANY, RuleOp.CONTAINS, "uber", 5), Rule(2, RuleField.MERCHANT, RuleOp.EQUALS, "uber eats", 6, priority = 1)); assertEquals(6L, Categorizer.apply(r, "Uber Eats", "", 1)!!.categoryId); assertEquals(5L, Categorizer.apply(r, "UBER TRIP", "", 1)!!.categoryId); assertNull(Categorizer.apply(r, "Ola", "", 1)) }
    @Test fun duplicates() { val a = TxLite(1, d("2026-01-01"), 500, "KFC", 1); assertEquals(1, Detection.duplicates(listOf(a, a.copy(id = 2), a.copy(id = 3, date = d("2026-01-09")), a.copy(id = 4, accountId = 2))).size) }
    @Test fun unusual() { val h = listOf(100L, 120, 110, 90, 105, 115); assertTrue(Detection.unusual(h, 900)); assertFalse(Detection.unusual(h, 150)); assertFalse(Detection.unusual(listOf(1), 900)) }
    @Test fun findsSubscriptions() { val l = listOf("2026-09-30", "2026-10-31", "2026-11-30").mapIndexed { i, s -> TxLite(i.toLong(), d(s), 649, "Netflix", 1) }; val g = Detection.recurring(l, today).single(); assertEquals(Freq.MONTHLY, g.freq); assertEquals(d("2026-12-30"), g.next) }
    @Test fun matchesPlannedPayment() { val p = TxLite(9, d("2026-12-01"), 1000, "WorldLink", 1); assertEquals(p, Detection.matchPlanned(1000, d("2026-12-03"), 1, "WORLDLINK COMM 8872", listOf(p))); assertNull(Detection.matchPlanned(1000, d("2026-12-13"), 1, "WorldLink", listOf(p))); assertNull(Detection.matchPlanned(1000, d("2026-12-01"), 2, "WorldLink", listOf(p))) }
}

class FilesTest {
    @Test fun csvQuotesAndMapping() {
        val rows = Importers.csv("\uFEFFDate,Description,Debit,Credit\r\n31/01/2026,\"Shop, \"\"Main\"\"\",\"1,200.50\",\r\n01/02/2026,Salary,,50000\r\nbad,x,1,\r\n")
        val r = Importers.map(rows.drop(1), Importers.guess(rows[0])!!)
        assertEquals(2, r.rows.size); assertEquals(1, r.errors.size); assertEquals("Shop, \"Main\"", r.rows[0].description); assertEquals(0, BigDecimal("-1200.50").compareTo(r.rows[0].amount)); assertEquals(TxType.INCOME, r.rows[1].type)
    }
    @Test fun detectsMonthFirst() { assertEquals("M/d/yyyy", Importers.detectPattern(listOf("1/2/2026", "1/25/2026"))) }
    @Test fun amounts() { assertEquals(0, BigDecimal("-5.5").compareTo(Importers.amount("(5.50)"))); assertEquals(0, BigDecimal("-10").compareTo(Importers.amount("10.00 DR"))); assertNull(Importers.amount("abc")) }
    @Test fun ofxAndQif() {
        val o = Importers.ofx("<OFX><BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20260105120000<TRNAMT>-45.10<FITID>A1<NAME>Cafe &amp; Co</STMTTRN><STMTTRN><DTPOSTED>20260106<TRNAMT>100<FITID>A2<NAME>Pay</STMTTRN></BANKTRANLIST></OFX>")
        assertEquals(2, o.rows.size); assertEquals("Cafe & Co", o.rows[0].description); assertEquals("A1", o.rows[0].externalId)
        val q = Importers.qif("!Type:Bank\nD01/25/2026\nT-12.00\nPStore\n^\nD01/26/2026\nT20.00\nPRefund\n^\n"); assertEquals(2, q.rows.size); assertEquals(d("2026-01-25"), q.rows[0].date)
    }
    @Test fun fingerprintsAreStableAndKeepGenuineRepeats() { val r = ImportRow(d("2026-01-01"), BigDecimal("-5.00"), "Tea"); val a = Importers.fingerprints(1, listOf(r, r)); assertEquals(2, a.toSet().size); assertEquals(a, Importers.fingerprints(1, listOf(r.copy(amount = BigDecimal("-5")), r))); assertNotEquals(a, Importers.fingerprints(2, listOf(r, r))) }
    @Test fun xlsxRoundTrip() { val o = java.io.ByteArrayOutputStream(); Xlsx.write(listOf("A/B" to listOf(listOf("Date", "Description", "Amount"), listOf("2026-01-01", "Tea <&> \"x\"", BigDecimal("-12.50")))), o); val r = Importers.xlsx(o.toByteArray()); assertEquals(listOf("2026-01-01", "Tea <&> \"x\"", "-12.50"), r[1]) }
    @Test fun csvBlocksFormulas() { assertEquals("'=SUM(A1)", Csv.cell("=SUM(A1)")); assertEquals("-12.50", Csv.cell("-12.50")); assertEquals("\"a,b\"", Csv.cell("a,b")) }
    @Test fun backupRoundTripAndTamper() {
        val pw = "correct horse".toCharArray(); val e = BackupCrypto.encrypt("data".toByteArray(), pw, 1000)
        assertEquals("data", String(BackupCrypto.decrypt(e, pw)))
        assertThrows(BackupException::class.java) { BackupCrypto.decrypt(e, "wrong password".toCharArray()) }
        assertThrows(BackupException::class.java) { BackupCrypto.decrypt(e.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }, pw) }
        assertThrows(BackupException::class.java) { BackupCrypto.decrypt(e.copyOf(20), pw) }
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.encrypt(ByteArray(1), "short".toCharArray()) }
    }
}
