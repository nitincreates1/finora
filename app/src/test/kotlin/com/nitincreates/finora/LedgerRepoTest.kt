package com.nitincreates.finora

import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApp::class)
class LedgerRepoTest {
    private fun world(base: String = "NPR", f: suspend World.() -> Unit) = runBlocking { World().start(base).also { it.f(); it.db.close() }; Unit }
    private suspend inline fun <reified T : Throwable> fails(f: suspend () -> Unit) { try { f() } catch (e: Throwable) { if (e is T) return; throw e }; fail("expected ${T::class.simpleName}") }
    private fun ex(acc: Long, amt: Long, d: String = "2026-03-10", cur: String = "NPR", type: TxType = TxType.EXPENSE) = TxDraft(type = type, date = day(d), accountId = acc, amount = amt, currency = cur)

    @Test fun addEditDeleteUndo() = world {
        val a = account("Bank", opening = 100_000); val id = repo.save(ex(a, 30_000)); assertEquals(70_000, bal(a)); assertEquals(30_000, sum().expense)
        repo.save(repo.draftOf(id)!!.copy(amount = 45_000)); assertEquals(55_000, bal(a)); assertEquals(45_000, sum().expense)
        val t = repo.delete(listOf(id)); assertEquals(100_000, bal(a)); assertEquals(0, sum().expense); repo.undo(t); assertEquals(55_000, bal(a))
    }
    @Test fun openingBalanceIsNotIncome() = world { account("Bank", opening = 500_000); assertEquals(0, sum().income) }
    @Test fun editingAnOldEntryMovesBothMonths() = world { val a = account("Bank"); val id = repo.save(ex(a, 100, "2026-01-31")); repo.save(repo.draftOf(id)!!.copy(date = day("2026-02-01"))); assertEquals(0, sum("2026-01-01", "2026-01-31").expense); assertEquals(100, sum("2026-02-01", "2026-02-28").expense) }
    @Test fun movingBetweenAccountsRestoresTheOldOne() = world { val a = account("A", opening = 1000); val b = account("B", opening = 1000); val id = repo.save(ex(a, 400)); repo.save(repo.draftOf(id)!!.copy(accountId = b)); assertEquals(1000, bal(a)); assertEquals(600, bal(b)) }
    @Test fun invalidInput() = world { val a = account("A"); fails<UserError> { repo.save(ex(a, 0)) }; fails<UserError> { repo.save(ex(a, -5)) }; fails<UserError> { repo.save(ex(999, 5)) }; fails<UserError> { repo.save(ex(a, 5, type = TxType.TRANSFER).copy(toAccountId = a)) }; assertEquals(0, db.tx().count().first()) }

    @Test fun transferWithFee() = world { val a = account("Bank", opening = 10_000); val b = account("Cash"); repo.save(ex(a, 4_000, type = TxType.TRANSFER).copy(toAccountId = b, fxFee = 50)); assertEquals(5_950, bal(a)); assertEquals(4_000, bal(b)); assertEquals(Summary(0, 50), sum()) }
    @Test fun crossCurrencyTransferKeepsActualAmounts() = world { rate("USD", "NPR", "133.5"); rate("USD", "INR", "83.5"); val u = account("PayPal", "USD", opening = 50_000); val n = account("Bank"); repo.save(ex(u, 10_000, cur = "USD", type = TxType.TRANSFER).copy(toAccountId = n, toAmount = 1_310_000)); assertEquals(40_000, bal(u)); assertEquals(1_310_000, bal(n)); assertEquals(Summary(0, 0), sum()) }
    @Test fun historyKeepsTheRateOfItsDay() = world {
        rate("USD", "NPR", "130", "2026-01-01"); val u = account("PayPal", "USD"); val id = repo.save(ex(u, 10_000, "2026-01-15", "USD", TxType.INCOME)); assertEquals(1_300_000, sum().income)
        rate("USD", "NPR", "150", "2026-01-10"); repo.save(repo.draftOf(id)!!.copy(notes = "edited")); assertEquals("editing a note must not re-price history", 1_300_000, sum().income); assertEquals(0, BigDecimal(130).compareTo(db.tx().get(id)!!.baseRate))
    }
    @Test fun foreignPurchaseKeepsOriginal() = world { val a = account("Bank", opening = 1_000_000); val id = repo.save(ex(a, 2_000, cur = "USD").copy(rate = BigDecimal("134.25"))); val t = db.tx().get(id)!!; assertEquals(268_500, t.amount); assertEquals(2_000L, t.origAmount); assertEquals("USD", t.origCurrency); assertEquals(731_500, bal(a)) }
    @Test fun missingRateIsNeverGuessed() = world { val e = account("Euro", "EUR"); fails<NeedRate> { repo.save(ex(e, 100, cur = "EUR")) }; assertEquals(0, db.tx().count().first()) }
    @Test fun inrPrimaryCrossRate() = world("INR") { rate("USD", "NPR", "160"); rate("USD", "INR", "100"); val n = account("Nabil", "NPR"); repo.save(ex(n, 16_000)); assertEquals(10_000, sum().expense) }

    @Test fun creditCardCycle() = world { val bank = account("Bank", opening = 100_000); val card = account("Card", type = AccountType.CREDIT_CARD); repo.save(ex(card, 20_000)); assertEquals(-20_000, bal(card)); repo.save(ex(bank, 20_000, type = TxType.TRANSFER).copy(toAccountId = card)); assertEquals(0, bal(card)); assertEquals(80_000, bal(bank)); assertEquals(20_000, sum().expense) }
    @Test fun refundAndReimbursement() = world { val a = account("Bank"); repo.save(ex(a, 5_000).copy(categoryId = cat("Shopping"))); repo.save(ex(a, 2_000, type = TxType.REFUND).copy(categoryId = cat("Shopping"))); repo.save(ex(a, 1_000, type = TxType.REIMBURSEMENT)); assertEquals(-2_000, bal(a)); assertEquals(Summary(0, 2_000), sum()) }
    @Test fun pendingIncomeStaysOut() = world { val a = account("Bank"); val id = repo.save(ex(a, 9_000, type = TxType.INCOME).copy(status = TxStatus.PENDING)); assertEquals(0, bal(a)); assertEquals(0, sum().income); repo.setStatus(id, TxStatus.CLEARED); assertEquals(9_000, bal(a)); assertEquals(9_000, sum().income) }
    @Test fun splitsAddUpExactly() = world { rate("USD", "NPR", "133.337"); val a = account("PP", "USD"); val id = repo.save(ex(a, 1_001, cur = "USD").copy(splits = listOf(SplitDraft(cat("Food"), 334), SplitDraft(cat("Travel"), 333), SplitDraft(cat("Bills"), 334)))); val l = repo.linesOnce(DateRange.year(2026)); assertEquals(3, l.size); assertEquals(db.tx().get(id)!!.baseAmount, l.sumOf { it.baseMinor }); fails<UserError> { repo.save(ex(a, 1_000, cur = "USD").copy(splits = listOf(SplitDraft(1, 1)))) } }
    @Test fun reconcileIsNeutral() = world { val a = account("Cash", opening = 1_000); repo.reconcile(a, 750, day("2026-03-01")); assertEquals(750, bal(a)); assertEquals(Summary(0, 0), sum()); assertNull(repo.reconcile(a, 750, day("2026-03-01"))) }

    @Test fun scheduleCannotPostTwice() = world {
        val a = account("Bank"); db.plan().save(Schedule(name = "Rent", type = TxType.EXPENSE, amount = 1_000, currency = "NPR", accountId = a, start = day("2026-01-31"), freq = Freq.MONTHLY, autoPost = true)); val s = db.plan().schedulesOnce().single()
        assertEquals(3, repo.postAutomatic(day("2026-03-31"))); assertEquals(0, repo.postAutomatic(day("2026-03-31"))); assertNull(repo.post(s, day("2026-02-28"))); assertEquals(3_000, sum().expense)
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31").map(::day), db.tx().between(day("2026-01-01"), day("2026-12-31")).map { it.date }.sorted())
        val feb = db.tx().between(day("2026-02-01"), day("2026-02-28")).single(); repo.delete(listOf(feb.id)); assertNotNull("a deleted payment can be recorded again", repo.post(s, day("2026-02-28"))); assertEquals(3_000, sum().expense)
    }
    @Test fun concurrentPostingIsSafe() = world { val a = account("Bank"); db.plan().save(Schedule(name = "Net", type = TxType.EXPENSE, amount = 10, currency = "NPR", accountId = a, start = day("2026-01-01"), freq = Freq.MONTHLY)); val s = db.plan().schedulesOnce().single(); val r = kotlinx.coroutines.coroutineScope { val cs = this; (1..8).map { cs.async(kotlinx.coroutines.Dispatchers.IO) { repo.post(s, day("2026-01-01")) } }.map { it.await() } }; assertEquals(1, r.count { it != null }); assertEquals(10, sum().expense) }

    @Test fun importTwiceAddsNothing() = world {
        val a = account("Bank"); val rows = Importers.map(Importers.csv("Date,Description,Amount\n2026-03-01,Tea,-50\n2026-03-01,Tea,-50\n2026-03-02,Salary,50000\n").drop(1), ColumnMap(0, 1, 2)).rows
        assertEquals(3 to 0, repo.commitImport("a.csv", a, repo.previewImport(a, rows))); val again = repo.previewImport(a, rows); assertTrue(again.all { it.duplicate }); assertEquals(0 to 3, repo.commitImport("a.csv", a, again)); assertEquals(4_990_000, bal(a))
    }
    @Test fun importMatchesManualEntryAndPlannedBill() = world {
        val a = account("Bank"); val m = repo.save(ex(a, 25_000, "2026-03-05").copy(merchant = "Momo place")); db.plan().save(Schedule(name = "WorldLink", type = TxType.EXPENSE, amount = 150_000, currency = "NPR", accountId = a, start = day("2026-03-10"), freq = Freq.MONTHLY, autoPost = true, categoryId = cat("Bills")))
        val c = repo.previewImport(a, listOf(ImportRow(day("2026-03-06"), BigDecimal("-250"), "POS 8821"), ImportRow(day("2026-03-11"), BigDecimal("-1500"), "WORLDLINK COMMUNICATIONS"))); assertEquals(m, c[0].similar!!.id); assertEquals("WorldLink", c[1].planned!!.schedule.name)
        repo.commitImport("b.csv", a, c); assertEquals(-175_000, bal(a)); assertEquals("the bill was already matched", 0, repo.postAutomatic(day("2026-03-31"))); assertEquals(175_000, sum().expense)
    }
    @Test fun failedImportChangesNothing() = world { val a = account("Euro", "EUR"); fails<NeedRate> { repo.commitImport("x", a, repo.previewImport(a, listOf(ImportRow(day("2026-03-01"), BigDecimal("-5"), "x")))) }; assertEquals(0, db.tx().count().first()); assertEquals(0, db.catalog().batches().first().size) }

    @Test fun creatorPaymentNetAndGross() = world {
        rate("USD", "NPR", "130"); val a = account("Payoneer", "USD"); val d = repo.saveDeal(Deal(brand = "Acme", agreed = 50_000, currency = "USD", platform = "Instagram", status = DealStatus.INVOICED)); assertEquals("unpaid invoice", 0, sum().income)
        repo.payDeal(d, 30_000, 900, 1_500, a, day("2026-04-01")); assertEquals(27_600, bal(a)); assertEquals(3_900_000, sum().income); assertEquals((2_400 * 130).toLong(), sum().expense); fails<UserError> { repo.payDeal(d, 30_000, 0, 0, a, day("2026-04-02")) }
        fails<UserError> { repo.deleteDeal(db.business().deal(d)!!) }; val p = db.business().paymentsOf(d).single(); val t = repo.delete(listOf(p.txId)); assertEquals(0, bal(a)); assertEquals(0, db.business().paymentsOf(d).size); repo.undo(t); assertEquals(27_600, bal(a)); assertEquals(1, db.business().paymentsOf(d).size)
    }
    @Test fun linkingAnExistingIncomeDoesNotDuplicate() = world {
        val a = account("Bank"); val t = repo.save(ex(a, 95_000, "2026-04-03", type = TxType.INCOME)); val d = repo.saveDeal(Deal(brand = "Foo", agreed = 100_000, currency = "NPR")); val deal = db.business().deal(d)!!
        assertEquals(t, repo.findDealMatches(deal, 95_000, 100_000, day("2026-04-05")).single().id); repo.payDeal(d, 100_000, 5_000, 0, a, day("2026-04-05"), existing = t); assertEquals(95_000, bal(a)); assertEquals(100_000, sum().income); assertEquals(5_000, sum().expense); assertEquals(2, db.tx().count().first())
    }
    @Test fun invoiceNumbersAreSequential() = world { val a = repo.saveDeal(Deal(brand = "A", agreed = 1, currency = "NPR")); val b = repo.saveDeal(Deal(brand = "B", agreed = 1, currency = "NPR")); assertEquals("INV-2026-001", repo.assignInvoice(db.business().deal(a)!!, day("2026-05-01")).invoiceNo); assertEquals("INV-2026-002", repo.assignInvoice(db.business().deal(b)!!, day("2026-05-01")).invoiceNo) }

    @Test fun loanSeparatesPrincipalAndInterest() = world {
        val a = account("Bank"); val d = repo.addDebt(Debt(name = "Bike", principal = 100_000, currency = "NPR", rateBp = 1200, start = day("2026-01-01")), a); assertEquals(100_000, bal(a)); assertEquals("a loan is not income", 0, sum().income); assertEquals(0, repo.worth.first().net)
        repo.payDebt(d, 11_000, 1_000, a, day("2026-02-01")); assertEquals(89_000, bal(a)); assertEquals(1_000, sum().expense); assertEquals(90_000, repo.outstanding(db.plan().debt(d)!!, db.plan().paymentsOf(d))); assertEquals(-1_000, repo.worth.first().net); fails<UserError> { repo.payDebt(d, 95_000, 0, a, day("2026-03-01")) }
        repo.deleteDebt(db.plan().debt(d)!!); assertEquals(0, bal(a))
    }
    @Test fun lendingIsNotSpending() = world { val a = account("Bank", opening = 50_000); val d = repo.addDebt(Debt(name = "Ram", lent = true, principal = 20_000, currency = "NPR", start = day("2026-01-01")), a); assertEquals(30_000, bal(a)); assertEquals(50_000, repo.worth.first().net); repo.payDebt(d, 21_000, 1_000, a, day("2026-02-01")); assertEquals(51_000, bal(a)); assertEquals(Summary(1_000, 0), sum()) }
    @Test fun investingIsNotSpending() = world {
        val a = account("Bank", opening = 1_000_000); val h = db.business().save(Holding(name = "NABIL", asset = AssetClass.STOCK, currency = "NPR")); suspend fun hold() = db.business().holding(h)!!
        repo.trade(hold(), TradeRow(0, h, TradeType.BUY, day("2026-01-05"), BigDecimal(10), BigDecimal(500), 2_000), a); assertEquals(498_000, bal(a)); assertEquals(Summary(0, 0), sum()); assertEquals(998_000, repo.worth.first().net)
        repo.setPrice(hold(), BigDecimal(600), "You", day("2026-02-01")); assertEquals(1_098_000, repo.worth.first().net); repo.trade(hold(), TradeRow(0, h, TradeType.DIVIDEND, day("2026-03-01"), BigDecimal(10), BigDecimal(5)), a); assertEquals(5_000, sum().income); fails<UserError> { repo.trade(hold(), TradeRow(0, h, TradeType.SELL, day("2026-04-01"), BigDecimal(11), BigDecimal(600)), a) }
    }
    @Test fun goalsDoNotChangeNetWorth() = world { val a = account("Bank"); db.plan().save(Goal(name = "Camera", target = 100_000, currency = "NPR", autoPercent = 10)); val id = repo.save(ex(a, 50_000, type = TxType.INCOME)); assertEquals(5_000, db.plan().goalSaved(1)); assertEquals(50_000, repo.worth.first().net); repo.save(repo.draftOf(id)!!.copy(amount = 80_000)); assertEquals("re-saving replaces the allocation", 8_000, db.plan().goalSaved(1)); repo.delete(listOf(id)); assertEquals(0, db.plan().goalSaved(1)) }

    @Test fun changingMainCurrencyIsAllOrNothing() = world {
        rate("USD", "NPR", "130"); val a = account("Bank"); val u = account("PP", "USD"); repo.save(ex(a, 13_000)); val id = repo.save(ex(u, 100, cur = "USD").copy(splits = listOf(SplitDraft(cat("Food"), 60), SplitDraft(cat("Bills"), 40)))); assertEquals(26_000, sum().expense)
        fails<NeedRate> { repo.changeBase("EUR") }; assertEquals("NPR", settings.now().base); assertEquals(26_000, sum().expense); repo.changeBase("USD"); assertEquals(200, sum().expense); assertEquals(100, db.tx().get(id)!!.amount)
    }
    @Test fun mergeKeepsEverything() = world { val a = account("Bank"); val f = cat("Food"); val g = cat("Groceries"); repo.save(ex(a, 100).copy(categoryId = f)); db.plan().save(Budget(name = "F", period = BudgetPeriod.MONTHLY, amount = 1000, currency = "NPR", start = day("2026-01-01"), categoryIds = packList(listOf(f)))); repo.mergeCategory(f, g); assertEquals(100, repo.budgetStatus(db.plan().budgetsOnce().single(), day("2026-03-15")).spent); assertNull(repo.categoryNamed("Food")); assertTrue(db.catalog().categoriesOnce().none { it.parentId == f }) }
    @Test fun learnsAndFollowsRules() = world { val a = account("Bank"); repo.save(ex(a, 100).copy(merchant = "Himalayan Java 221", categoryId = cat("Food"))); assertEquals(cat("Food"), repo.suggest("himalayan java", "", 100, false)!!.categoryId); val r = RuleRow(value = "java", categoryId = cat("Entertainment"), tags = "|cafe|"); db.catalog().save(r); assertEquals(cat("Entertainment"), repo.suggest("himalayan java", "", 100, false)!!.categoryId); val pv = repo.previewRule(r); assertEquals(1, pv.size); repo.applyRule(r, pv.map { it.id }); assertEquals("|cafe|", db.tx().get(pv[0].id)!!.tags) }
    @Test fun searchTreatsWildcardsAsText() = world { val a = account("Bank"); repo.save(ex(a, 100).copy(merchant = "50% off_shop")); repo.save(ex(a, 100).copy(merchant = "Other")); assertEquals(1, db.tx().searchOnce(TxFilter(text = "%").query(50)).size); assertEquals(1, db.tx().searchOnce(TxFilter(text = "f_s").query(50)).size); assertEquals(0, db.tx().searchOnce(TxFilter(text = "'; DROP TABLE tx; --").query(50)).size); assertEquals(2, db.tx().count().first()) }
    @Test fun bulkEditAndDuplicate() = world { val a = account("Bank"); val ids = (1..5).map { repo.save(ex(a, it * 100L)) }; repo.bulk(ids, categoryId = cat("Travel"), addTag = "trip"); assertEquals(5, db.tx().searchOnce(TxFilter(tag = "trip", categoryIds = setOf(cat("Travel"))).query(50)).size); repo.duplicate(ids[0], day("2026-05-05")); assertEquals(1_600, sum().expense) }
    @Test fun accountWithHistoryCannotBeDeleted() = world { val a = account("Bank"); repo.save(ex(a, 5)); fails<UserError> { repo.deleteAccount(a) } }
    @Test fun alertsFireOnce() = world { val a = account("Bank"); val t = LocalDate.now(); db.plan().save(Budget(name = "All", period = BudgetPeriod.MONTHLY, amount = 1_000, currency = "NPR", start = t.withDayOfMonth(1))); repo.save(ex(a, 950, t.toString())); assertEquals(listOf("All budget is 90% used"), alerts.run().map { it.title }); assertEquals(0, alerts.run().size); repo.save(ex(a, 100, t.toString())); assertEquals("All budget is used up", alerts.run().single().title) }
    @Test fun rateFeedParsing() = world { val r = online.parseRates(kotlinx.serialization.json.Json.parseToJsonElement("""{"result":"success","time_last_update_unix":1767139200,"base_code":"USD","rates":{"USD":1,"NPR":133.51,"INR":89.9}}""") as kotlinx.serialization.json.JsonObject); assertEquals(2, r.size); assertEquals("133.51", r.first { it.quote == "NPR" }.rate.toPlainString()) }

    @Test fun survivesRestart() = runBlocking { val f = "restart.db"; val w = World(f).start(); val a = w.account("Bank", opening = 1_000); w.repo.save(ex(a, 300)); w.db.close(); val w2 = World(f); assertEquals(700, w2.bal(a)); w2.db.close() }

    @Test fun hundredThousandTransactions() = world {
        val a = account("Bank", opening = 1_000_000_000); val c = cat("Food"); val t0 = System.nanoTime()
        db.openHelper.writableDatabase.apply { beginTransaction(); val s = compileStatement("INSERT INTO tx (type,status,date,minute,accountId,amount,currency,baseCurrency,baseRate,baseAmount,delta,toDelta,flow,flowBase,categoryId,merchant,payee,method,description,notes,tags,place,business,createdAt,updatedAt) VALUES ('EXPENSE','CLEARED',?,0,$a,100,'NPR','NPR','1',100,-100,0,'EXPENSE',100,$c,?,'','','','','','',0,0,0)"); val d0 = day("2016-01-01").toEpochDay(); repeat(100_000) { s.bindLong(1, d0 + it % 3650); s.bindString(2, "Shop ${it % 500}"); s.executeInsert() }; setTransactionSuccessful(); endTransaction() }
        fun ms(n: String, f: () -> Unit) { val t = System.nanoTime(); f(); println("PERF $n ${(System.nanoTime() - t) / 1_000_000} ms") }
        println("PERF insert 100k ${(System.nanoTime() - t0) / 1_000_000} ms")
        ms("account balance") { runBlocking { assertEquals(990_000_000, bal(a)) } }; ms("month report") { runBlocking { sum("2025-03-01", "2025-03-31") } }; ms("ten-year report") { runBlocking { assertEquals(10_000_000, sum("2016-01-01", "2026-12-31").expense) } }; ms("first page") { runBlocking { assertEquals(60, db.tx().searchOnce(TxFilter().query(60)).size) } }; ms("text search") { runBlocking { assertEquals(200, db.tx().searchOnce(TxFilter(text = "Shop 499").query(500)).size) } }; ms("one more entry") { runBlocking { repo.save(ex(a, 5)) } }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApp::class)
class BackupTest {
    private val pw = "a long password".toCharArray()
    @Test fun everythingComesBack() = runBlocking {
        val w = World().start(); val a = w.account("Bank", opening = 5_000); val id = w.repo.save(TxDraft(date = day("2026-03-01"), accountId = a, amount = 700, currency = "NPR", merchant = "Café \"X\"", splits = listOf(SplitDraft(w.cat("Food"), 300), SplitDraft(null, 400)))); w.files.put("TX", id, "r.jpg", "image/jpeg", byteArrayOf(1, 2, 3)); w.db.plan().save(Schedule(name = "Rent", type = TxType.EXPENSE, amount = 1, currency = "NPR", accountId = a, start = day("2026-01-01"), freq = Freq.MONTHLY)); w.db.plan().save(Goal(name = "G", target = 5, currency = "NPR")); w.db.plan().save(Budget(name = "B", period = BudgetPeriod.MONTHLY, amount = 5, currency = "NPR", start = day("2026-01-01"))); w.repo.saveDeal(Deal(brand = "Acme", agreed = 5, currency = "USD")); w.settings.update { it.copy(bizName = "Nitin", fyStart = 4, pin = "secret:hash") }
        val b = w.backup.create(pw, 1000); assertFalse(String(b, Charsets.ISO_8859_1).contains("Acme")); assertEquals(1, w.backup.verify(b, pw).transactions)
        val n = World().start("USD"); n.account("Old"); n.backup.restore(b, pw); assertEquals(4_300, n.bal(a)); assertEquals("Café \"X\"", n.db.tx().get(id)!!.merchant); assertEquals(2, n.db.tx().splits(id).size); assertEquals(1, n.db.accounts().all().size); assertEquals(1, n.db.plan().schedulesOnce().size); assertEquals(1, n.db.plan().goals().first().size); assertEquals(1, n.db.plan().budgetsOnce().size); assertEquals("Acme", n.db.business().deals().first().single().brand)
        assertArrayEquals(byteArrayOf(1, 2, 3), n.files.read(n.db.catalog().allAttachments().single())); val p = n.settings.now(); assertEquals("NPR", p.base); assertEquals("Nitin", p.bizName); assertEquals(4, p.fyStart); assertEquals("the PIN never travels in a backup", "", p.pin); w.db.close(); n.db.close()
    }
    @Test fun badBackupLeavesDataAlone() = runBlocking {
        val w = World().start(); val a = w.account("Bank", opening = 9); val b = w.backup.create(pw, 1000); w.repo.save(TxDraft(date = day("2026-03-01"), accountId = a, amount = 4, currency = "NPR"))
        listOf(b to "wrong password", b.copyOf(b.size - 5) to String(pw), b.copyOf().also { it[80] = (it[80] + 1).toByte() } to String(pw), "hello".toByteArray() to String(pw)).forEach { (d, p) -> try { w.backup.restore(d, p.toCharArray()); fail() } catch (_: BackupException) {} }; assertEquals(5, w.bal(a)); w.db.close()
    }
    @Test fun eraseClearsEverything() = runBlocking { val w = World().start(); w.account("Bank"); w.backup.eraseEverything(); assertEquals(0, w.db.accounts().all().size); assertFalse(w.settings.now().onboarded); w.db.close() }
    @Test fun pinIsHashedAndChecked() { val h = Pin.hash("4821"); assertFalse("4821" in h); assertTrue(Pin.check("4821", h)); assertFalse(Pin.check("4822", h)); assertNotEquals(h, Pin.hash("4821")); assertFalse(Pin.check("1", "")) }
}
