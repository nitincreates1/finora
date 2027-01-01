package com.nitincreates.finora.data

import androidx.room.*
import androidx.sqlite.db.SupportSQLiteQuery
import com.nitincreates.finora.core.TxType
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

private const val LIVE = "deletedAt IS NULL"

@Dao
interface AccountDao {
    @Query("SELECT a.*, a.opening + COALESCE((SELECT SUM(delta) FROM tx WHERE accountId = a.id AND $LIVE), 0) + COALESCE((SELECT SUM(toDelta) FROM tx WHERE toAccountId = a.id AND $LIVE), 0) AS balance FROM accounts a ORDER BY a.archived, a.sort, a.id")
    fun balances(): Flow<List<AccountBalance>>
    @Query("SELECT a.opening + COALESCE((SELECT SUM(delta) FROM tx WHERE accountId = a.id AND $LIVE), 0) + COALESCE((SELECT SUM(toDelta) FROM tx WHERE toAccountId = a.id AND $LIVE), 0) FROM accounts a WHERE a.id = :id")
    suspend fun balance(id: Long): Long
    @Query("SELECT * FROM accounts WHERE id = :id") suspend fun get(id: Long): Account?
    @Query("SELECT * FROM accounts") suspend fun all(): List<Account>
    @Upsert suspend fun save(a: Account): Long
    @Query("SELECT COUNT(*) FROM tx WHERE (accountId = :id OR toAccountId = :id)") suspend fun usage(id: Long): Int
    @Query("DELETE FROM accounts WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT accountId, date, SUM(delta) AS delta FROM (SELECT accountId, date, delta FROM tx WHERE $LIVE AND delta != 0 AND date >= :from UNION ALL SELECT toAccountId, date, toDelta FROM tx WHERE $LIVE AND toDelta != 0 AND date >= :from) GROUP BY accountId, date")
    suspend fun deltasSince(from: LocalDate): List<DayDelta>
}

@Dao
interface TxDao {
    @Insert suspend fun insert(t: Tx): Long
    @Update suspend fun update(t: Tx)
    @Update suspend fun updateAll(t: List<Tx>)
    @Query("SELECT * FROM tx WHERE id = :id") suspend fun get(id: Long): Tx?
    @Query("SELECT * FROM tx WHERE id IN (:ids)") suspend fun get(ids: List<Long>): List<Tx>
    @RawQuery(observedEntities = [Tx::class, Split::class, Attachment::class]) fun search(q: SupportSQLiteQuery): Flow<List<Tx>>
    @RawQuery suspend fun searchOnce(q: SupportSQLiteQuery): List<Tx>
    @Query("SELECT * FROM tx WHERE $LIVE ORDER BY date DESC, minute DESC, id DESC LIMIT :n") fun recent(n: Int): Flow<List<Tx>>
    @Query("SELECT * FROM tx WHERE $LIVE AND status = 'PENDING' ORDER BY date") fun pending(): Flow<List<Tx>>
    @Query("SELECT * FROM tx WHERE $LIVE AND date BETWEEN :a AND :b ORDER BY date DESC, minute DESC, id DESC") suspend fun between(a: LocalDate, b: LocalDate): List<Tx>
    @Query("SELECT * FROM tx WHERE $LIVE AND warrantyUntil IS NOT NULL ORDER BY warrantyUntil") fun warranties(): Flow<List<Tx>>
    @Query("SELECT * FROM tx ORDER BY id LIMIT :n OFFSET :o") suspend fun page(n: Int, o: Int): List<Tx>
    @Query("SELECT COUNT(*) FROM tx WHERE $LIVE") fun count(): Flow<Int>

    @Query("SELECT t.id AS txId, t.date, t.flow, COALESCE(s.flowBase, t.flowBase) AS baseMinor, COALESCE(s.categoryId, t.categoryId) AS categoryId, t.accountId, t.merchant, t.tags, t.business FROM tx t LEFT JOIN splits s ON s.txId = t.id WHERE t.$LIVE AND t.flowBase != 0 AND t.date BETWEEN :a AND :b")
    fun lines(a: LocalDate, b: LocalDate): Flow<List<LineRow>>
    @Query("SELECT t.id AS txId, t.date, t.flow, COALESCE(s.flowBase, t.flowBase) AS baseMinor, COALESCE(s.categoryId, t.categoryId) AS categoryId, t.accountId, t.merchant, t.tags, t.business FROM tx t LEFT JOIN splits s ON s.txId = t.id WHERE t.$LIVE AND t.flowBase != 0 AND t.date BETWEEN :a AND :b")
    suspend fun linesOnce(a: LocalDate, b: LocalDate): List<LineRow>

    @Query("UPDATE tx SET deletedAt = :at WHERE $LIVE AND (id IN (:ids) OR linkedTxId IN (:ids))") suspend fun softDelete(ids: List<Long>, at: Long): Int
    @Query("UPDATE tx SET deletedAt = NULL WHERE deletedAt = :at") suspend fun restore(at: Long): Int
    @Query("DELETE FROM tx WHERE deletedAt IS NOT NULL AND deletedAt < :before AND importHash IS NULL") suspend fun purge(before: Long): Int
    @Query("SELECT importHash FROM tx WHERE importHash IN (:h)") suspend fun knownHashes(h: List<String>): List<String>
    @Query("SELECT * FROM tx WHERE $LIVE AND type = :type AND status != 'PENDING' AND dealId IS NULL AND date BETWEEN :a AND :b ORDER BY date DESC") suspend fun unlinked(type: TxType, a: LocalDate, b: LocalDate): List<Tx>
    @Query("SELECT DISTINCT merchant FROM tx WHERE $LIVE AND merchant != '' AND merchant LIKE :q || '%' ORDER BY merchant LIMIT 6") suspend fun merchants(q: String): List<String>
    @Query("SELECT DISTINCT tags FROM tx WHERE tags != ''") suspend fun tagSets(): List<String>
    @Query("UPDATE tx SET categoryId = :to WHERE categoryId = :from") suspend fun moveCategory(from: Long, to: Long?)
    @Query("UPDATE splits SET categoryId = :to WHERE categoryId = :from") suspend fun moveSplitCategory(from: Long, to: Long?)
    @Query("SELECT baseAmount FROM tx WHERE $LIVE AND type = 'EXPENSE' AND categoryId = :cat AND id != :not ORDER BY date DESC LIMIT 60") suspend fun history(cat: Long, not: Long): List<Long>

    @Query("SELECT categoryId AS id, COUNT(*) AS uses FROM (SELECT categoryId FROM tx WHERE $LIVE AND categoryId IS NOT NULL ORDER BY id DESC LIMIT 300) GROUP BY categoryId") suspend fun categoryUse(): List<CategoryUse>
    @Query("SELECT * FROM splits WHERE txId = :id") suspend fun splits(id: Long): List<Split>
    @Query("SELECT * FROM splits WHERE txId IN (:ids)") suspend fun splitsOf(ids: List<Long>): List<Split>
    @Insert suspend fun addSplits(s: List<Split>)
    @Query("DELETE FROM splits WHERE txId = :id") suspend fun clearSplits(id: Long)
}

@Dao
interface CatalogDao {
    @Query("SELECT * FROM categories ORDER BY archived, name COLLATE NOCASE") fun categories(): Flow<List<Category>>
    @Query("SELECT * FROM categories") suspend fun categoriesOnce(): List<Category>
    @Upsert suspend fun save(c: Category): Long
    @Insert suspend fun addAll(c: List<Category>): List<Long>
    @Query("DELETE FROM categories WHERE id = :id") suspend fun deleteCategory(id: Long)
    @Query("UPDATE categories SET parentId = :to WHERE parentId = :from") suspend fun reparent(from: Long, to: Long?)
    @Query("SELECT * FROM rules ORDER BY priority DESC, id") fun rules(): Flow<List<RuleRow>>
    @Query("SELECT * FROM rules WHERE enabled = 1") suspend fun activeRules(): List<RuleRow>
    @Upsert suspend fun save(r: RuleRow): Long
    @Delete suspend fun delete(r: RuleRow)
    @Query("SELECT * FROM learned WHERE merchant = :m") suspend fun learned(m: String): Learned?
    @Upsert suspend fun save(l: Learned)
    @Query("UPDATE rules SET categoryId = :to WHERE categoryId = :from") suspend fun moveRules(from: Long, to: Long)
    @Query("UPDATE learned SET categoryId = :to WHERE categoryId = :from") suspend fun moveLearned(from: Long, to: Long)
    @Query("UPDATE schedules SET categoryId = :to WHERE categoryId = :from") suspend fun moveSchedules(from: Long, to: Long)
    @Query("SELECT * FROM templates ORDER BY uses DESC, name") fun templates(): Flow<List<Template>>
    @Upsert suspend fun save(t: Template): Long
    @Delete suspend fun delete(t: Template)
    @Query("SELECT * FROM attachments WHERE ownerType = :t AND ownerId = :id") fun attachments(t: String, id: Long): Flow<List<Attachment>>
    @Query("SELECT * FROM attachments") suspend fun allAttachments(): List<Attachment>
    @Insert suspend fun add(a: Attachment): Long
    @Delete suspend fun delete(a: Attachment)
    @Query("SELECT * FROM shop_items ORDER BY list, done, id") fun shopping(): Flow<List<ShopItem>>
    @Upsert suspend fun save(i: ShopItem)
    @Delete suspend fun delete(i: ShopItem)
    @Query("SELECT * FROM notices ORDER BY at DESC LIMIT 200") fun notices(): Flow<List<Notice>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(n: Notice): Long
    @Query("UPDATE notices SET read = 1") suspend fun readAll()
    @Query("DELETE FROM notices") suspend fun clearNotices()
    @Query("SELECT * FROM boards ORDER BY id") fun boards(): Flow<List<Board>>
    @Upsert suspend fun save(b: Board): Long
    @Delete suspend fun delete(b: Board)
    @Query("UPDATE boards SET selected = (id = :id)") suspend fun selectBoard(id: Long)
    @Query("SELECT * FROM inbox ORDER BY id DESC") fun inbox(): Flow<List<InboxItem>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(i: InboxItem): Long
    @Delete suspend fun delete(i: InboxItem)
    @Insert suspend fun add(b: ImportBatch): Long
    @Update suspend fun update(b: ImportBatch)
    @Query("SELECT * FROM import_batches ORDER BY at DESC") fun batches(): Flow<List<ImportBatch>>
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM budgets ORDER BY id") fun budgets(): Flow<List<Budget>>
    @Query("SELECT * FROM budgets") suspend fun budgetsOnce(): List<Budget>
    @Upsert suspend fun save(b: Budget): Long
    @Delete suspend fun delete(b: Budget)
    @Query("SELECT threshold FROM budget_alerts WHERE budgetId = :id AND windowStart = :w") suspend fun alerted(id: Long, w: LocalDate): List<Int>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(a: BudgetAlert)

    @Query("SELECT * FROM schedules ORDER BY name") fun schedules(): Flow<List<Schedule>>
    @Query("SELECT * FROM schedules") suspend fun schedulesOnce(): List<Schedule>
    @Query("SELECT * FROM schedules WHERE id = :id") suspend fun schedule(id: Long): Schedule?
    @Upsert suspend fun save(s: Schedule): Long
    @Delete suspend fun delete(s: Schedule)
    @Query("SELECT o.* FROM occurrences o LEFT JOIN tx t ON t.id = o.txId WHERE o.status = 'SKIPPED' OR t.deletedAt IS NULL") fun occurrences(): Flow<List<Occurrence>>
    @Query("SELECT o.* FROM occurrences o LEFT JOIN tx t ON t.id = o.txId WHERE o.status = 'SKIPPED' OR t.deletedAt IS NULL") suspend fun occurrencesOnce(): List<Occurrence>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun claim(o: Occurrence): Long
    @Query("DELETE FROM occurrences WHERE scheduleId = :s AND due = :d AND txId IN (SELECT id FROM tx WHERE deletedAt IS NOT NULL)") suspend fun releaseDeleted(s: Long, d: LocalDate)
    @Update suspend fun update(o: Occurrence)

    @Query("SELECT * FROM goals ORDER BY archived, priority DESC, id") fun goals(): Flow<List<Goal>>
    @Query("SELECT * FROM goals WHERE archived = 0 AND autoPercent > 0") suspend fun autoGoals(): List<Goal>
    @Upsert suspend fun save(g: Goal): Long
    @Delete suspend fun delete(g: Goal)
    @Query("SELECT m.* FROM goal_moves m LEFT JOIN tx t ON t.id = m.txId WHERE t.deletedAt IS NULL ORDER BY m.date DESC, m.id DESC") fun goalMoves(): Flow<List<GoalMove>>
    @Query("SELECT COALESCE(SUM(amount), 0) FROM goal_moves m WHERE goalId = :g AND (txId IS NULL OR (SELECT deletedAt FROM tx WHERE id = txId) IS NULL)") suspend fun goalSaved(g: Long): Long
    @Insert suspend fun add(m: GoalMove)
    @Query("DELETE FROM goal_moves WHERE txId = :tx") suspend fun clearGoalMoves(tx: Long)
    @Query("DELETE FROM goal_moves WHERE goalId = :g") suspend fun deleteMoves(g: Long)

    @Query("SELECT * FROM debts ORDER BY closed, id") fun debts(): Flow<List<Debt>>
    @Query("SELECT * FROM debts WHERE id = :id") suspend fun debt(id: Long): Debt?
    @Upsert suspend fun save(d: Debt): Long
    @Delete suspend fun delete(d: Debt)
    @Query("SELECT p.* FROM debt_payments p LEFT JOIN tx t ON t.id = p.txId WHERE t.deletedAt IS NULL ORDER BY p.date, p.id") fun debtPayments(): Flow<List<DebtPayment>>
    @Query("SELECT p.* FROM debt_payments p LEFT JOIN tx t ON t.id = p.txId WHERE p.debtId = :d AND t.deletedAt IS NULL ORDER BY p.date, p.id") suspend fun paymentsOf(d: Long): List<DebtPayment>
    @Insert suspend fun add(p: DebtPayment)
    @Query("DELETE FROM debt_payments WHERE debtId = :d") suspend fun deletePayments(d: Long)
}

@Dao
interface BusinessDao {
    @Query("SELECT * FROM deals ORDER BY id DESC") fun deals(): Flow<List<Deal>>
    @Query("SELECT * FROM deals WHERE id = :id") suspend fun deal(id: Long): Deal?
    @Query("SELECT invoiceNo FROM deals") suspend fun invoiceNumbers(): List<String>
    @Upsert suspend fun save(d: Deal): Long
    @Delete suspend fun delete(d: Deal)
    @Query("SELECT p.* FROM deal_payments p JOIN tx t ON t.id = p.txId WHERE t.deletedAt IS NULL ORDER BY p.date") fun dealPayments(): Flow<List<DealPaymentRow>>
    @Query("SELECT p.* FROM deal_payments p JOIN tx t ON t.id = p.txId WHERE t.deletedAt IS NULL AND p.dealId = :d") suspend fun paymentsOf(d: Long): List<DealPaymentRow>
    @Insert suspend fun add(p: DealPaymentRow): Long

    @Query("SELECT * FROM holdings ORDER BY name") fun holdings(): Flow<List<Holding>>
    @Query("SELECT * FROM holdings") suspend fun holdingsOnce(): List<Holding>
    @Query("SELECT * FROM holdings WHERE id = :id") suspend fun holding(id: Long): Holding?
    @Upsert suspend fun save(h: Holding): Long
    @Delete suspend fun delete(h: Holding)
    @Query("SELECT r.* FROM trades r LEFT JOIN tx t ON t.id = r.txId WHERE t.deletedAt IS NULL ORDER BY r.date, r.id") fun trades(): Flow<List<TradeRow>>
    @Query("SELECT r.* FROM trades r LEFT JOIN tx t ON t.id = r.txId WHERE t.deletedAt IS NULL AND r.holdingId = :h ORDER BY r.date, r.id") suspend fun tradesOf(h: Long): List<TradeRow>
    @Insert suspend fun add(t: TradeRow)
    @Query("DELETE FROM trades WHERE holdingId = :h") suspend fun deleteTrades(h: Long)
    @Upsert suspend fun save(p: PricePoint)
    @Query("SELECT * FROM prices ORDER BY date") fun prices(): Flow<List<PricePoint>>

    @Query("SELECT * FROM rates") fun rates(): Flow<List<RateRow>>
    @Query("SELECT * FROM rates") suspend fun ratesOnce(): List<RateRow>
    @Upsert suspend fun save(r: List<RateRow>)
    @Query("DELETE FROM rates WHERE base = :b AND quote = :q AND manual = 1") suspend fun clearManual(b: String, q: String)

    @Query("SELECT * FROM groups ORDER BY id DESC") fun groups(): Flow<List<GroupRow>>
    @Insert suspend fun add(g: GroupRow): Long
    @Delete suspend fun delete(g: GroupRow)
    @Query("SELECT * FROM group_members") fun members(): Flow<List<GroupMember>>
    @Insert suspend fun addMembers(m: List<GroupMember>)
    @Query("SELECT * FROM group_expenses ORDER BY date DESC, id DESC") fun groupExpenses(): Flow<List<GroupExpense>>
    @Insert suspend fun add(e: GroupExpense)
    @Delete suspend fun delete(e: GroupExpense)
}

@Database(
    entities = [
        Account::class, Category::class, Tx::class, Split::class, Attachment::class, RuleRow::class, Learned::class, Budget::class, BudgetAlert::class,
        Schedule::class, Occurrence::class, Goal::class, GoalMove::class, Debt::class, DebtPayment::class, Holding::class, TradeRow::class, PricePoint::class,
        Deal::class, DealPaymentRow::class, RateRow::class, Template::class, ShopItem::class, GroupRow::class, GroupMember::class, GroupExpense::class,
        Notice::class, Board::class, ImportBatch::class, InboxItem::class,
    ],
    version = 1, exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FinoraDb : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun tx(): TxDao
    abstract fun catalog(): CatalogDao
    abstract fun plan(): PlanDao
    abstract fun business(): BusinessDao
}
