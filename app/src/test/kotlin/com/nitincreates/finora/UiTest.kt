package com.nitincreates.finora

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.ui.AppRoot
import com.nitincreates.finora.ui.FinoraVm
import com.nitincreates.finora.ui.kit.palette
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/** Drives the real screens against a real database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = TestApp::class, qualifiers = "w393dp-h852dp-xhdpi")
class UiTest {
    @get:Rule val c = createAndroidComposeRule<ComponentActivity>()
    private lateinit var w: World; private lateinit var vm: FinoraVm; private val route = mutableStateOf<String?>(null); private val unlocked = mutableStateOf(false)
    @After fun close() { c.waitForIdle() }

    private fun launch(prep: suspend World.() -> Unit) { w = World(); runBlocking { w.prep() }; vm = w.vm(); c.setContent { AppRoot(vm, unlocked.value, { unlocked.value = true }, route.value) { route.value = null } }; settle() }
    private fun settle() { repeat(6) { c.waitForIdle(); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(40) }; c.waitForIdle() }
    private fun open(r: String) { c.runOnUiThread { route.value = r }; settle() }
    private fun see(t: String) = c.waitUntil(8_000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); c.onAllNodes(hasText(t, true) or hasContentDescription(t, true)).fetchSemanticsNodes().isNotEmpty() }
    private fun shot(n: String) { val dir = System.getProperty("shots").orEmpty(); if (dir.isEmpty()) return; settle(); val b = Bitmap.createBitmap(786, 1704, Bitmap.Config.ARGB_8888); c.runOnUiThread { c.activity.window.decorView.draw(android.graphics.Canvas(b)) }; File(dir).mkdirs(); File(dir, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    private suspend fun World.demo() {
        start(); val t = LocalDate.now(); rate("USD", "NPR", "142.9"); rate("USD", "INR", "89.4"); settings.update { it.copy(bizName = "Demo Studio", bizAddress = "Kathmandu, Nepal", bizEmail = "hello@example.com", bizPayment = "Bank transfer\nAccount details on request") }
        val bank = repo.saveAccount(Account(name = "Nabil Bank", type = AccountType.BANK, currency = "NPR", opening = 18_450_000, openingDate = t.minusMonths(7), color = 2, icon = "bank")); val cash = repo.saveAccount(Account(name = "Cash", type = AccountType.CASH, currency = "NPR", opening = 1_200_000, openingDate = t.minusMonths(7), color = 0, icon = "cash")); val pay = repo.saveAccount(Account(name = "Payoneer", type = AccountType.WALLET, currency = "USD", opening = 32_000, openingDate = t.minusMonths(7), color = 1, icon = "phone", business = true)); val card = repo.saveAccount(Account(name = "Visa card", type = AccountType.CREDIT_CARD, currency = "NPR", openingDate = t.minusMonths(7), color = 4, icon = "card", creditLimit = 20_000_000, dueDay = 18))
        suspend fun e(m: Long, d: Int, a: Long, amt: Long, k: String, who: String, ty: TxType = TxType.EXPENSE, cur: String = "NPR", biz: Boolean = false) { val dt = t.minusMonths(m).let { it.withDayOfMonth(minOf(d, it.lengthOfMonth())) }; if (!dt.isAfter(t)) repo.save(TxDraft(type = ty, date = dt, minute = 600 + d, accountId = a, amount = amt, currency = cur, categoryId = cat(k), merchant = who, business = biz)) }
        for (m in 6L downTo 0) { val v = 100 + (m * 37 % 23); e(m, 1, bank, 9_500_000, "Salary", "Studio salary", TxType.INCOME); e(m, 2, bank, 2_500_000, "Home", "Rent"); e(m, 4, bank, 14_500 * v, "Groceries", "Bhatbhateni"); e(m, 6, cash, 1_100 * v, "Food", "Momo House"); e(m, 9, card, 6_900 * v, "Shopping", "Daraz"); e(m, 11, bank, 176_000, "Bills", "WorldLink"); e(m, 13, cash, 2_100 * v, "Transport", "Pathao"); e(m, 15, card, 64_900, "Entertainment", "Netflix"); e(m, 18, bank, 3_300 * v, "Health", "City Pharmacy"); e(m, 21, cash, 5_200 * v, "Food", "Himalayan Java"); e(m, 24, pay, 2_299, "Software", "Adobe", cur = "USD", biz = true) }
        val d1 = repo.saveDeal(Deal(brand = "Northwind AI", campaign = "Launch reel", agreed = 80_000, currency = "USD", platform = "Instagram", deliverables = "1 reel, 2 stories", status = DealStatus.INVOICED, dueDate = t.minusDays(4), postDate = t.minusDays(20))); repo.payDeal(d1, 40_000, 1_200, 0, pay, t.minusDays(12)); repo.saveDeal(Deal(brand = "Lumen Notes", campaign = "App walkthrough", agreed = 45_000, currency = "USD", platform = "TikTok", status = DealStatus.CONFIRMED, dueDate = t.plusDays(18))); val d3 = repo.saveDeal(Deal(brand = "Kite Cam", agreed = 60_000, currency = "USD", platform = "YouTube", status = DealStatus.INVOICED)); repo.payDeal(d3, 60_000, 1_800, 3_000, pay, t.minusMonths(2))
        db.plan().save(Budget(name = "Food and groceries", period = BudgetPeriod.MONTHLY, amount = 3_000_000, currency = "NPR", start = t.withDayOfMonth(1), categoryIds = packList(listOf(cat("Food"), cat("Groceries"))))); db.plan().save(Budget(name = "Shopping", period = BudgetPeriod.MONTHLY, amount = 700_000, currency = "NPR", start = t.withDayOfMonth(1), categoryIds = packList(listOf(cat("Shopping")))))
        db.plan().save(Schedule(name = "Rent", type = TxType.EXPENSE, amount = 2_500_000, currency = "NPR", accountId = bank, start = t.plusDays(2), freq = Freq.MONTHLY, categoryId = cat("Home"))); db.plan().save(Schedule(name = "Netflix", type = TxType.EXPENSE, amount = 64_900, currency = "NPR", accountId = card, start = t.plusDays(9), freq = Freq.MONTHLY, subscription = true, categoryId = cat("Entertainment")))
        db.plan().save(Goal(name = "Cinema camera", target = 35_000_000, currency = "NPR", targetDate = t.plusMonths(9), color = 3, icon = "camera")); db.plan().add(GoalMove(0, 1, 12_600_000, t.minusMonths(3)))
    }

    @Test fun firstRunThenAddAnExpense() {
        launch { }; see("Know where your money is"); shot("01-welcome")
        c.onNodeWithText("Money in it now", true).performScrollTo().performTextInput("5000"); c.onNodeWithText("Start using Finora").performScrollTo().performClick(); see("Net worth"); see("Rs 5,000")
        c.onNodeWithContentDescription("Add transaction").performClick(); see("Merchant"); listOf("1", "2", "0", "0").forEach { c.onNodeWithText(it).performClick() }; c.onNodeWithContentDescription("Plus").performClick(); listOf("5", "0").forEach { c.onNodeWithText(it).performClick() }; see("= Rs 1,250.00")
        c.onAllNodesWithText("Food").onFirst().performClick(); c.onNodeWithText("Save").performClick(); see("Rs 3,750"); runBlocking { assertEquals(125_000, w.db.tx().get(1)!!.amount); assertEquals(w.cat("Food"), w.db.tx().get(1)!!.categoryId) }
    }
    @Test fun everyScreenOpens() {
        launch { demo() }; see("Net worth")
        listOf("activity" to "Himalayan Java", "plan" to "Still to pay", "more" to "Creator", "accounts" to "Nabil Bank", "account/1" to "Correct balance", "accountEdit/1" to "Save account", "budgets" to "Safe each day", "planned" to "Rent", "goals" to "Cinema camera", "debts" to "Visa card", "invest" to "Track what you own", "creator" to "Northwind AI", "deal/1" to "Record a payment", "dealEdit/0" to "Deliverables", "categories" to "Bills", "rules" to "Create a rule", "import" to "Choose a file", "assistant" to "Say it in a sentence", "converter" to "ExchangeRate-API", "calendar" to "Planned", "shopping" to "Add to", "groups" to "Create a group", "notifications" to "Notifications", "inbox" to "Nothing to confirm", "templates" to "No templates", "review" to "This month in short", "warranties" to "proof of purchase", "settings" to "Main currency", "backup" to "Save a backup", "security" to "PIN", "business" to "Name on invoices", "boards" to "Blocks", "reports" to "Spending", "tx/1" to "Account").forEach { (r, t) -> open(r); try { see(t) } catch (e: Throwable) { throw AssertionError("Screen $r did not show \"$t\"", e) } }
    }
    @Test fun assistantAnswersFromTheLedger() { launch { demo() }; open("assistant"); see("Say it"); c.onNodeWithText("Which brands have pending payments?").performClick(); see("2 brand payments pending"); shot("09-assistant") }
    @Test fun assistantFillsTheFormAndWaits() { launch { demo() }; val before = runBlocking { w.db.tx().searchOnce(TxFilter().query(9999)).size }; open("assistant"); see("Say it"); c.onNodeWithText("Spent 1500 NPR on dinner yesterday").performClick(); see("Merchant"); see("Yesterday"); assertEquals("nothing is saved before confirmation", before, runBlocking { w.db.tx().searchOnce(TxFilter().query(9999)).size }) }
    @Test fun lockHidesEverythingUntilThePinIsRight() { launch { demo(); settings.update { it.copy(pin = Pin.hash("4821")) } }; see("Enter your PIN"); c.onAllNodesWithText("Net worth").assertCountEquals(0); shot("10-lock"); listOf("1", "1", "1", "1").forEach { c.onNodeWithText(it).performClick() }; c.onNodeWithText("Unlock").performClick(); see("not right"); listOf("4", "8", "2", "1").forEach { c.onNodeWithText(it).performClick() }; c.onNodeWithText("Unlock").performClick(); see("Net worth") }
    @Test fun hiddenBalancesShowNoAmounts() { launch { demo(); settings.update { it.copy(hideBalances = true) } }; see("Net worth"); c.onAllNodesWithText("Rs ", true).assertCountEquals(0); shot("11-hidden") }
    @Test fun deleteCanBeUndone() { launch { demo() }; open("tx/1"); see("Account"); c.onNodeWithContentDescription("Delete").performClick(); c.onAllNodesWithText("Delete").onLast().performClick(); see("Undo"); assertNotNull(runBlocking { w.db.tx().get(1)!!.deletedAt }); c.onNodeWithText("Undo").performClick(); c.waitUntil(5000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); runBlocking { w.db.tx().get(1)!!.deletedAt == null } } }

    @Test fun openingHomeClosesADetailScreen() { launch { demo() }; open("budgets"); see("Safe each day"); open("home"); see("Net worth"); c.onAllNodesWithText("Safe each day").assertCountEquals(0) }

    @Test fun shotsDark() { launch { demo(); settings.update { it.copy(theme = ThemeMode.DARK) } }; see("Net worth"); Thread.sleep(300); shot("02-home-dark"); open("add"); see("Merchant"); listOf("2", "4", "5", "0").forEach { c.onNodeWithText(it).performClick() }; shot("03-add-dark"); open("creator"); see("Northwind"); shot("04-creator-dark"); open("reports"); see("Where it went"); shot("05-reports-dark"); open("budgets"); see("Safe each day"); shot("06-budgets-dark"); open("home"); c.onNode(hasScrollToIndexAction()).performScrollToIndex(5); settle(); shot("20-home-low-dark"); runBlocking { w.settings.update { it.copy(accent = Accent.COBALT) } }; c.onNode(hasScrollToIndexAction()).performScrollToIndex(0); settle(); shot("21-home-cobalt") }
    @Test fun shotsLight() { launch { demo(); settings.update { it.copy(theme = ThemeMode.LIGHT) } }; see("Net worth"); Thread.sleep(300); shot("07-home-light"); open("reports"); see("Where it went"); c.onNodeWithText("Cash flow").performClick(); see("How money moved"); shot("08-cashflow-light"); open("activity"); see("Himalayan Java"); shot("12-activity-light"); open("goals"); see("Cinema"); shot("13-goals-light"); open("deal/1"); see("Record a payment"); shot("14-deal-light"); open("more"); see("Tools"); shot("15-more-light"); open("account/1"); see("Correct balance"); shot("16-account-light"); open("rules"); see("Create a rule"); shot("17-empty-light"); open("plan"); see("Still to pay"); shot("18-plan-light"); open("home"); c.onNode(hasScrollToIndexAction()).performScrollToIndex(2); settle(); shot("19-home-mid-light") }

    @Test fun spreadsheetExportsMatchTheLedger() = runBlocking { val x = World(); x.demo(); val r = DateRange(LocalDate.now().minusMonths(6), LocalDate.now()); val rows = Importers.xlsx(x.exporter.xlsx(r).readBytes()); assertEquals("Income", rows[1][0]); assertEquals(0, rows[1][1].toBigDecimal().compareTo(MoneyMath.toDecimal(Reports.summary(x.repo.linesOnce(r)).income, "NPR"))); assertTrue(x.exporter.csv(r).readLines().size > 40); x.db.close() }

    @Test fun textContrastMeetsWcagAA() {
        fun ratio(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return maxOf(x, y) / minOf(x, y) }
        val bad = mutableListOf<String>()
        listOf(true, false).forEach { d -> Accent.entries.forEach { a -> val p = palette(d, a); listOf("ink" to p.ink, "muted" to p.muted, "accent" to p.accent, "income" to p.income, "expense" to p.expense, "warn" to p.warn, "info" to p.info).forEach { (n, col) -> listOf(p.bg, p.surface, p.raised).minOf { ratio(col, it) }.let { if (it < 4.5f) bad += "$n ${if (d) "dark" else "light"} $a $it" } }; ratio(p.onAccent, p.accent).let { if (it < 4.5f) bad += "button $d $a $it" } } }
        // White and near-white text sits on the hero grounds and on every account note.
        listOf(true, false).forEach { d -> Accent.entries.forEach { a -> val p = palette(d, a); listOf("spark" to p.spark, "down" to p.heroDown, "white" to Color.White.copy(alpha = .86f).compositeOver(p.hero)).forEach { (n, c) -> ratio(c, p.hero).let { if (it < 4.5f) bad += "$n on hero $a $it" } } } }
        com.nitincreates.finora.ui.kit.Notes.forEachIndexed { i, n -> ratio(Color.White.copy(alpha = .86f).compositeOver(n), n).let { if (it < 4.5f) bad += "white on note $i $it" } }
        assertEquals(emptyList<String>(), bad)
    }
}
