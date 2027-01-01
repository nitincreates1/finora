package com.nitincreates.finora.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.nitincreates.finora.core.*
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate

class Converters {
    @TypeConverter fun date(v: LocalDate?): Long? = v?.toEpochDay()
    @TypeConverter fun toDate(v: Long?): LocalDate? = v?.let(LocalDate::ofEpochDay)
    @TypeConverter fun dec(v: BigDecimal?): String? = v?.toPlainString()
    @TypeConverter fun toDec(v: String?): BigDecimal? = v?.toBigDecimalOrNull()
}

/** Tags and id lists are stored as |a|b| so an exact entry can be found with LIKE. */
fun packList(v: Collection<Any>): String = v.map { it.toString().trim().replace("|", " ") }.filter { it.isNotEmpty() }.distinct().let { if (it.isEmpty()) "" else it.joinToString("|", "|", "|") }
fun unpackList(s: String): List<String> = s.split('|').filter { it.isNotEmpty() }
fun unpackIds(s: String): Set<Long> = unpackList(s).mapNotNull { it.toLongOrNull() }.toSet()

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: AccountType,
    val currency: String,
    /** Signed. Money owed on a card or loan is negative. */
    val opening: Long = 0,
    val openingDate: LocalDate,
    val color: Int = 0,
    val icon: String = "wallet",
    val groupName: String = "",
    val creditLimit: Long? = null,
    val statementDay: Int? = null,
    val dueDay: Int? = null,
    val inNetWorth: Boolean = true,
    val archived: Boolean = false,
    val business: Boolean = false,
    val sort: Int = 0,
)

@Entity(tableName = "categories", indices = [Index("parentId")])
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val income: Boolean = false,
    val parentId: Long? = null,
    val color: Int = 0,
    val icon: String = "tag",
    val archived: Boolean = false,
)

@Entity(
    tableName = "tx",
    indices = [
        Index("date"), Index("accountId", "deletedAt", "delta"), Index("toAccountId", "deletedAt", "toDelta"), Index("categoryId"),
        Index("importHash", unique = true), Index("dealId"), Index("debtId"), Index("holdingId"), Index("linkedTxId"), Index("scheduleId"),
    ],
)
data class Tx(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxType,
    val status: TxStatus = TxStatus.CLEARED,
    val date: LocalDate,
    val minute: Int = 720,
    val accountId: Long,
    val toAccountId: Long? = null,
    /** Always positive, in [currency] (the account currency). */
    val amount: Long,
    val toAmount: Long? = null,
    val currency: String,
    /** What was actually charged when it differs from the account currency. Never rewritten. */
    val origAmount: Long? = null,
    val origCurrency: String? = null,
    val origRate: BigDecimal? = null,
    val baseCurrency: String,
    val baseRate: BigDecimal,
    val baseAmount: Long,
    // Derived by core.Ledger when the row is written. Nothing else may compute these.
    val delta: Long = 0,
    val toDelta: Long = 0,
    val flow: Flow = Flow.NEUTRAL,
    val flowBase: Long = 0,
    val categoryId: Long? = null,
    val merchant: String = "",
    val payee: String = "",
    val method: String = "",
    val description: String = "",
    val notes: String = "",
    val tags: String = "",
    val place: String = "",
    val warrantyUntil: LocalDate? = null,
    val linkedTxId: Long? = null,
    val scheduleId: Long? = null,
    val debtId: Long? = null,
    val dealId: Long? = null,
    val holdingId: Long? = null,
    val importHash: String? = null,
    val importBatchId: Long? = null,
    val business: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null,
) {
    val title get() = merchant.ifBlank { description.ifBlank { payee.ifBlank { type.label } } }
    /** Created by the debt, deal or investment screens, so amounts are changed there. */
    val managed get() = debtId != null || dealId != null || holdingId != null
}

@Entity(tableName = "splits", indices = [Index("txId"), Index("categoryId")])
data class Split(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val txId: Long, val categoryId: Long?, val amount: Long, val flowBase: Long, val note: String = "",
)

@Entity(tableName = "attachments", indices = [Index("ownerType", "ownerId")])
data class Attachment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val ownerType: String, val ownerId: Long, val name: String, val mime: String, val file: String, val createdAt: Long)

@Entity(tableName = "rules")
data class RuleRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val field: RuleField = RuleField.ANY, val op: RuleOp = RuleOp.CONTAINS, val value: String,
    val categoryId: Long? = null, val tags: String = "", val minAmount: Long? = null, val maxAmount: Long? = null, val priority: Int = 0, val enabled: Boolean = true,
) { fun core() = Rule(id, field, op, value, categoryId, unpackList(tags), minAmount, maxAmount, priority) }

@Entity(tableName = "learned")
data class Learned(@PrimaryKey val merchant: String, val categoryId: Long, val hits: Int)

@Entity(tableName = "budgets")
data class Budget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val period: BudgetPeriod, val amount: Long, val currency: String,
    val start: LocalDate, val end: LocalDate? = null, val categoryIds: String = "", val accountIds: String = "", val tag: String = "",
    val rollover: Boolean = false, val alerts: String = "|50|75|90|100|",
) { fun spec(weekStart: DayOfWeek) = BudgetSpec(period, amount, start, end, unpackIds(categoryIds), unpackIds(accountIds), tag.ifBlank { null }, rollover, weekStart) }

@Entity(tableName = "budget_alerts", primaryKeys = ["budgetId", "windowStart", "threshold"])
data class BudgetAlert(val budgetId: Long, val windowStart: LocalDate, val threshold: Int)

@Entity(tableName = "schedules")
data class Schedule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val type: TxType, val amount: Long, val currency: String,
    val accountId: Long, val toAccountId: Long? = null, val categoryId: Long? = null,
    val start: LocalDate, val freq: Freq? = null, val interval: Int = 1, val weekdays: String = "", val nthWeekday: Int? = null, val lastDay: Boolean = false,
    val until: LocalDate? = null, val count: Int? = null, val autoPost: Boolean = false, val subscription: Boolean = false, val remindDays: Int = 1,
    val lastUsed: LocalDate? = null, val active: Boolean = true, val business: Boolean = false,
) {
    /** A one-time planned payment is a recurrence that happens once. */
    fun recurrence() = Recurrence(start, freq ?: Freq.DAILY, interval, unpackList(weekdays).map { DayOfWeek.valueOf(it) }.toSet(), nthWeekday, lastDay, until, if (freq == null) 1 else count)
}
enum class OccStatus { POSTED, SKIPPED, MATCHED }
/** The primary key makes posting the same due date twice impossible. */
@Entity(tableName = "occurrences", primaryKeys = ["scheduleId", "due"], indices = [Index("txId")])
data class Occurrence(val scheduleId: Long, val due: LocalDate, val status: OccStatus, val txId: Long? = null)

@Entity(tableName = "goals")
data class Goal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val target: Long, val currency: String, val targetDate: LocalDate? = null,
    val priority: Int = 1, val color: Int = 0, val icon: String = "flag", val autoPercent: Int = 0, val archived: Boolean = false, val celebrated: Boolean = false,
)
@Entity(tableName = "goal_moves", indices = [Index("goalId"), Index("txId")])
data class GoalMove(@PrimaryKey(autoGenerate = true) val id: Long = 0, val goalId: Long, val amount: Long, val date: LocalDate, val note: String = "", val txId: Long? = null)

@Entity(tableName = "debts")
data class Debt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val contact: String = "", val lent: Boolean = false, val kind: String = "Personal",
    val principal: Long, val currency: String, val rateBp: Int = 0, val months: Int? = null, val emi: Long? = null,
    val start: LocalDate, val firstDue: LocalDate? = null, val remind: Boolean = true, val closed: Boolean = false, val notes: String = "",
)
/** [txId] is the principal entry. A payment counts only while that entry is not deleted. */
@Entity(tableName = "debt_payments", indices = [Index("debtId"), Index("txId")])
data class DebtPayment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val debtId: Long, val date: LocalDate, val principal: Long, val interest: Long, val txId: Long? = null)

@Entity(tableName = "holdings")
data class Holding(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val symbol: String = "", val asset: AssetClass, val currency: String,
    val price: BigDecimal? = null, val priceAt: Long? = null, val priceSource: String = "", val coinId: String = "",
)
@Entity(tableName = "trades", indices = [Index("holdingId"), Index("txId")])
data class TradeRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val holdingId: Long, val type: TradeType, val date: LocalDate, val quantity: BigDecimal, val price: BigDecimal, val fee: Long = 0, val txId: Long? = null) {
    fun core() = Trade(type, date, quantity, price, fee)
}
@Entity(tableName = "prices", primaryKeys = ["holdingId", "date"])
data class PricePoint(val holdingId: Long, val date: LocalDate, val price: BigDecimal, val source: String)

@Entity(tableName = "deals", indices = [Index("status"), Index("invoiceNo")])
data class Deal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val brand: String, val contact: String = "", val contactEmail: String = "", val campaign: String = "",
    val kind: DealKind = DealKind.COLLAB, val platform: String = "Instagram", val deliverables: String = "", val agreed: Long, val currency: String,
    val status: DealStatus = DealStatus.NEGOTIATING, val invoiceNo: String = "", val invoiceDate: LocalDate? = null, val postDate: LocalDate? = null, val dueDate: LocalDate? = null,
    val method: String = "", val expectedFee: Long = 0, val expectedTax: Long = 0, val notes: String = "", val createdAt: Long = 0,
)
@Entity(tableName = "deal_payments", indices = [Index("dealId"), Index("txId")])
data class DealPaymentRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val dealId: Long, val date: LocalDate, val gross: Long, val fee: Long, val tax: Long, val txId: Long) {
    fun core() = DealPayment(gross, fee, tax)
}

@Entity(tableName = "rates", primaryKeys = ["base", "quote", "date", "manual"])
data class RateRow(val base: String, val quote: String, val date: LocalDate, val rate: BigDecimal, val manual: Boolean, val source: String) { fun core() = FxRate(base, quote, date, rate, manual) }

@Entity(tableName = "templates")
data class Template(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val type: TxType, val amount: Long?, val accountId: Long, val toAccountId: Long? = null, val categoryId: Long? = null, val merchant: String = "", val description: String = "", val tags: String = "", val uses: Int = 0)

@Entity(tableName = "shop_items")
data class ShopItem(@PrimaryKey(autoGenerate = true) val id: Long = 0, val list: String, val name: String, val quantity: String = "", val price: Long? = null, val done: Boolean = false)

@Entity(tableName = "groups")
data class GroupRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val currency: String)
@Entity(tableName = "group_members", indices = [Index("groupId")])
data class GroupMember(@PrimaryKey(autoGenerate = true) val id: Long = 0, val groupId: Long, val name: String)
@Entity(tableName = "group_expenses", indices = [Index("groupId")])
data class GroupExpense(@PrimaryKey(autoGenerate = true) val id: Long = 0, val groupId: Long, val payerId: Long, val title: String, val amount: Long, val date: LocalDate, /** |memberId:share|… */ val shares: String, val settlement: Boolean = false) {
    fun shareMap() = unpackList(shares).associate { it.substringBefore(':').toLong() to it.substringAfter(':').toLong() }
}

@Entity(tableName = "notices", indices = [Index("dedupe", unique = true)])
data class Notice(@PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: String, val title: String, val body: String, val route: String = "", val at: Long, val read: Boolean = false, val dedupe: String)

@Entity(tableName = "boards")
data class Board(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, /** Ordered widget keys. */ val widgets: String, val selected: Boolean = false, val months: Int = 6, val barChart: Boolean = true, val accountIds: String = "")

@Entity(tableName = "import_batches")
data class ImportBatch(@PrimaryKey(autoGenerate = true) val id: Long = 0, val source: String, val accountId: Long, val at: Long, val added: Int, val skipped: Int)

/** Payments read from selected apps' notifications wait here until confirmed. */
@Entity(tableName = "inbox", indices = [Index("dedupe", unique = true)])
data class InboxItem(@PrimaryKey(autoGenerate = true) val id: Long = 0, val app: String, val type: TxType, val amount: BigDecimal, val currency: String?, val merchant: String, val date: LocalDate, val dedupe: String)

// ---- query results

data class AccountBalance(@Embedded val account: Account, val balance: Long)
data class LineRow(val txId: Long, val date: LocalDate, val flow: Flow, val baseMinor: Long, val categoryId: Long?, val accountId: Long, val merchant: String, val tags: String, val business: Boolean) {
    fun core() = LedgerLine(txId, date, flow, baseMinor, categoryId, accountId, merchant, unpackList(tags), business)
}
data class CategoryUse(val id: Long, val uses: Int)
data class DayDelta(val accountId: Long, val date: LocalDate, val delta: Long)
