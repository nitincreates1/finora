package com.nitincreates.finora.data

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.nitincreates.finora.core.*
import com.nitincreates.finora.core.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

class UserError(message: String) : Exception(message)
class NeedRate(val from: String, val to: String) : Exception("Add an exchange rate for $from to $to.")

data class SplitDraft(val categoryId: Long?, val amount: Long, val note: String = "")

/** What the entry screen knows. Everything derived is computed in [LedgerRepo.save]. */
data class TxDraft(
    val id: Long = 0, val type: TxType = TxType.EXPENSE, val status: TxStatus = TxStatus.CLEARED,
    val date: LocalDate, val minute: Int = LocalTime.now().let { it.hour * 60 + it.minute },
    val accountId: Long, val toAccountId: Long? = null,
    /** Positive minor units of [currency], which may differ from the account currency. */
    val amount: Long, val currency: String,
    val rate: BigDecimal? = null, val toAmount: Long? = null, val fxFee: Long = 0,
    val categoryId: Long? = null, val merchant: String = "", val payee: String = "", val method: String = "", val description: String = "", val notes: String = "",
    val tags: List<String> = emptyList(), val place: String = "", val warrantyUntil: LocalDate? = null, val linkedTxId: Long? = null, val business: Boolean = false,
    val splits: List<SplitDraft> = emptyList(),
    val scheduleId: Long? = null, val debtId: Long? = null, val dealId: Long? = null, val holdingId: Long? = null, val importHash: String? = null, val importBatchId: Long? = null,
)

data class TxFilter(
    val text: String = "", val types: Set<TxType> = emptySet(), val accountIds: Set<Long> = emptySet(), val categoryIds: Set<Long> = emptySet(), val tag: String = "",
    val from: LocalDate? = null, val to: LocalDate? = null, val min: Long? = null, val max: Long? = null, val status: TxStatus? = null, val business: Boolean? = null,
    val withReceipt: Boolean = false, val merchant: String = "", val flow: Flow? = null,
) {
    val activeCount get() = listOf(types.isNotEmpty(), accountIds.isNotEmpty(), categoryIds.isNotEmpty(), tag.isNotBlank(), from != null || to != null, min != null || max != null, status != null, business != null, withReceipt, merchant.isNotBlank(), flow != null).count { it }

    fun query(limit: Int): SimpleSQLiteQuery {
        val w = StringBuilder("SELECT * FROM tx WHERE deletedAt IS NULL"); val a = mutableListOf<Any>()
        fun marks(n: Int) = List(n) { "?" }.joinToString(",")
        if (text.isNotBlank()) {
            val q = "%" + text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            w.append(" AND (merchant LIKE ? ESCAPE '\\' OR payee LIKE ? ESCAPE '\\' OR description LIKE ? ESCAPE '\\' OR notes LIKE ? ESCAPE '\\' OR tags LIKE ? ESCAPE '\\' OR place LIKE ? ESCAPE '\\' OR categoryId IN (SELECT id FROM categories WHERE name LIKE ? ESCAPE '\\'))")
            repeat(7) { a += q }
        }
        if (types.isNotEmpty()) { w.append(" AND type IN (${marks(types.size)})"); a.addAll(types.map { it.name }) }
        if (accountIds.isNotEmpty()) { w.append(" AND (accountId IN (${marks(accountIds.size)}) OR toAccountId IN (${marks(accountIds.size)}))"); a.addAll(accountIds); a.addAll(accountIds) }
        if (categoryIds.isNotEmpty()) { val m = marks(categoryIds.size); w.append(" AND (categoryId IN ($m) OR categoryId IN (SELECT id FROM categories WHERE parentId IN ($m)) OR id IN (SELECT txId FROM splits WHERE categoryId IN ($m)))"); repeat(3) { a.addAll(categoryIds) } }
        if (tag.isNotBlank()) { w.append(" AND tags LIKE ?"); a += "%|${tag.trim()}|%" }
        if (merchant.isNotBlank()) { w.append(" AND LOWER(TRIM(merchant)) = ?"); a += merchant.trim().lowercase() }
        from?.let { w.append(" AND date >= ?"); a += it.toEpochDay() }; to?.let { w.append(" AND date <= ?"); a += it.toEpochDay() }
        min?.let { w.append(" AND baseAmount >= ?"); a += it }; max?.let { w.append(" AND baseAmount <= ?"); a += it }
        status?.let { w.append(" AND status = ?"); a += it.name }; business?.let { w.append(" AND business = ?"); a += if (it) 1 else 0 }
        flow?.let { w.append(" AND flow = ?"); a += it.name }
        if (withReceipt) w.append(" AND id IN (SELECT ownerId FROM attachments WHERE ownerType = 'TX')")
        w.append(" ORDER BY date DESC, minute DESC, id DESC LIMIT ?"); a += limit
        return SimpleSQLiteQuery(w.toString(), a.toTypedArray())
    }
}

@Singleton
class LedgerRepo @Inject constructor(val db: FinoraDb, val settings: SettingsStore) {
    private val tx = db.tx(); private val cat = db.catalog(); private val biz = db.business(); private val plan = db.plan()

    val accounts = db.accounts().balances()
    val categories = cat.categories()
    val fx = biz.rates().map { l -> FxTable(l.map(RateRow::core)) }
    suspend fun fxNow() = FxTable(biz.ratesOnce().map(RateRow::core))
    fun lines(r: DateRange) = tx.lines(r.start, r.end).map { l -> l.map(LineRow::core) }
    suspend fun linesOnce(r: DateRange) = tx.linesOnce(r.start, r.end).map(LineRow::core)

    // ------------------------------------------------------------ write path

    /** The only way transactions enter the ledger. Runs inside one database transaction. */
    suspend fun save(d: TxDraft): Long = db.withTransaction {
        val acc = db.accounts().get(d.accountId) ?: throw UserError("Choose an account.")
        if (d.amount <= 0) throw UserError("Enter an amount greater than zero.")
        val old = if (d.id != 0L) tx.get(d.id) ?: throw UserError("This transaction no longer exists.") else null
        val base = old?.baseCurrency?.takeIf { it == settings.now().base } ?: settings.now().base
        val table = fxNow()

        val amount = if (d.currency == acc.currency) d.amount
        else MoneyMath.convert(d.amount, d.currency, acc.currency, d.rate ?: table.rate(d.currency, acc.currency, d.date) ?: throw NeedRate(d.currency, acc.currency))
        if (amount <= 0) throw UserError("The converted amount is zero. Check the exchange rate.")

        var toAmount: Long? = null
        if (d.type == TxType.TRANSFER) {
            val to = d.toAccountId?.let { db.accounts().get(it) } ?: throw UserError("Choose the account to transfer to.")
            if (to.id == acc.id) throw UserError("Choose two different accounts.")
            toAmount = d.toAmount ?: if (to.currency == acc.currency) amount else MoneyMath.convert(amount, acc.currency, to.currency, table.rate(acc.currency, to.currency, d.date) ?: throw NeedRate(acc.currency, to.currency))
        }
        // Editing keeps the rate that applied when the entry was made, unless its date or account currency changed.
        val baseRate = if (acc.currency == base) BigDecimal.ONE
        else old?.takeIf { it.baseCurrency == base && it.currency == acc.currency && it.date == d.date }?.baseRate
            ?: if (d.currency == base && d.rate != null) BigDecimal.ONE.divide(d.rate, java.math.MathContext.DECIMAL64) else table.rate(acc.currency, base, d.date) ?: throw NeedRate(acc.currency, base)
        val baseAmount = if (d.currency == base) d.amount else MoneyMath.convert(amount, acc.currency, base, baseRate)
        val e = Ledger.effect(d.type, d.status, amount, toAmount, baseAmount)

        if (d.splits.isNotEmpty() && d.splits.sumOf { it.amount } != d.amount) throw UserError("The split amounts must add up to the total.")
        if (d.splits.any { it.amount <= 0 }) throw UserError("Each split needs an amount.")
        val now = System.currentTimeMillis()
        val row = Tx(
            d.id, d.type, d.status, d.date, d.minute, acc.id, d.toAccountId.takeIf { d.type == TxType.TRANSFER }, amount, toAmount, acc.currency,
            d.amount.takeIf { d.currency != acc.currency }, d.currency.takeIf { it != acc.currency }, if (d.currency != acc.currency) d.rate ?: MoneyMath.impliedRate(d.amount, d.currency, amount, acc.currency) else null,
            base, baseRate, baseAmount, e.accountDelta, e.toAccountDelta, e.flow, e.flowBase,
            d.categoryId.takeIf { d.type.flow != Flow.NEUTRAL }, d.merchant.trim(), d.payee.trim(), d.method.trim(), d.description.trim(), d.notes.trim(), packList(d.tags), d.place.trim(), d.warrantyUntil, d.linkedTxId,
            old?.scheduleId ?: d.scheduleId, old?.debtId ?: d.debtId, old?.dealId ?: d.dealId, old?.holdingId ?: d.holdingId, old?.importHash ?: d.importHash, old?.importBatchId ?: d.importBatchId,
            d.business, old?.createdAt ?: now, now, null,
        )
        val id = if (old == null) tx.insert(row) else { tx.update(row); d.id }
        tx.clearSplits(id)
        if (d.splits.isNotEmpty() && d.type.flow != Flow.NEUTRAL) {
            val parts = if (e.flowBase == 0L) d.splits.map { 0L } else MoneyMath.allocate(e.flowBase, d.splits.map { it.amount })
            tx.addSplits(d.splits.mapIndexed { i, s -> Split(0, id, s.categoryId, s.amount, parts[i], s.note) })
        }
        if (d.fxFee > 0 && old == null) save(TxDraft(type = TxType.EXPENSE, status = d.status, date = d.date, minute = d.minute, accountId = acc.id, amount = d.fxFee, currency = acc.currency, categoryId = categoryNamed("Fees"), description = "Exchange fee", linkedTxId = id, business = d.business))
        if (d.merchant.isNotBlank() && d.categoryId != null && d.splits.isEmpty()) learn(d.merchant, d.categoryId)
        // Goal allocations earmark income that arrived; they never create money.
        plan.clearGoalMoves(id)
        if (d.type == TxType.INCOME && d.status != TxStatus.PENDING) {
            val goals = plan.autoGoals().filter { it.currency == base }
            if (goals.isNotEmpty()) Goals.autoAllocate(baseAmount, goals.map { it.id to it.autoPercent }).forEach { (g, a) -> plan.add(GoalMove(0, g, a, d.date, "Automatic", id)) }
        }
        id
    }

    /** Also deletes linked fees. Returns a token that [undo] uses to restore exactly this set. */
    suspend fun delete(ids: List<Long>): Long = db.withTransaction { val at = System.currentTimeMillis(); ids.chunked(400).forEach { tx.softDelete(it, at) }; at }
    suspend fun undo(token: Long) = tx.restore(token)
    suspend fun purgeOldDeleted() = tx.purge(System.currentTimeMillis() - 30L * 86_400_000)

    suspend fun draftOf(id: Long): TxDraft? = tx.get(id)?.let { t ->
        TxDraft(t.id, t.type, t.status, t.date, t.minute, t.accountId, t.toAccountId, t.origAmount ?: t.amount, t.origCurrency ?: t.currency, t.origRate, t.toAmount, 0, t.categoryId, t.merchant, t.payee, t.method, t.description, t.notes,
            unpackList(t.tags), t.place, t.warrantyUntil, t.linkedTxId, t.business, tx.splits(id).map { SplitDraft(it.categoryId, it.amount, it.note) }, t.scheduleId, t.debtId, t.dealId, t.holdingId, t.importHash, t.importBatchId)
    }

    suspend fun duplicate(id: Long, today: LocalDate): Long = save(draftOf(id)!!.copy(id = 0, date = today, importHash = null, importBatchId = null, scheduleId = null, linkedTxId = null))
    suspend fun setStatus(id: Long, s: TxStatus) { draftOf(id)?.let { save(it.copy(status = s)) } }

    suspend fun bulk(ids: List<Long>, categoryId: Long? = null, addTag: String? = null, business: Boolean? = null) = db.withTransaction {
        ids.forEach { id -> draftOf(id)?.let { d -> save(d.copy(categoryId = categoryId ?: d.categoryId, splits = if (categoryId != null) emptyList() else d.splits, tags = if (addTag.isNullOrBlank()) d.tags else d.tags + addTag, business = business ?: d.business)) } }
    }

    /** Records a neutral correction so the balance matches the bank without touching income or expenses. */
    suspend fun reconcile(accountId: Long, actual: Long, date: LocalDate): Long? = db.withTransaction {
        val diff = actual - db.accounts().balance(accountId); if (diff == 0L) return@withTransaction null
        val a = db.accounts().get(accountId)!!
        save(TxDraft(type = if (diff > 0) TxType.ADJUST_UP else TxType.ADJUST_DOWN, status = TxStatus.RECONCILED, date = date, accountId = accountId, amount = kotlin.math.abs(diff), currency = a.currency, description = "Balance correction"))
    }

    suspend fun saveAccount(a: Account): Long { if (a.name.isBlank()) throw UserError("Give the account a name."); val r = db.accounts().save(a); return if (a.id == 0L) r else a.id }
    suspend fun deleteAccount(id: Long) { if (db.accounts().usage(id) > 0) throw UserError("This account has transactions. Archive it to keep your history."); db.accounts().delete(id) }

    /** Recalculates reporting amounts from each entry's own date. Original amounts never change. All or nothing. */
    suspend fun changeBase(to: String) = db.withTransaction {
        val table = fxNow(); var off = 0
        while (true) {
            val page = tx.page(500, off); if (page.isEmpty()) break; off += page.size
            val splits = tx.splitsOf(page.map { it.id }).groupBy { it.txId }
            tx.updateAll(page.map { t ->
                val r = if (t.origCurrency == to && t.origRate != null) BigDecimal.ONE.divide(t.origRate, java.math.MathContext.DECIMAL64) else table.rate(t.currency, to, t.date) ?: throw NeedRate(t.currency, to)
                val b = if (t.origCurrency == to) t.origAmount!! else MoneyMath.convert(t.amount, t.currency, to, r)
                val e = Ledger.effect(t.type, t.status, t.amount, t.toAmount, b)
                splits[t.id]?.let { s -> tx.clearSplits(t.id); val p = if (e.flowBase == 0L) s.map { 0L } else MoneyMath.allocate(e.flowBase, s.map { it.amount }); tx.addSplits(s.mapIndexed { i, x -> x.copy(id = 0, flowBase = p[i]) }) }
                t.copy(baseCurrency = to, baseRate = r, baseAmount = b, flowBase = e.flowBase)
            })
        }
        settings.update { it.copy(base = to) }
    }

    // ------------------------------------------------------------ categories

    suspend fun categoryNamed(name: String): Long? = cat.categoriesOnce().firstOrNull { it.name.equals(name, true) }?.id
    private suspend fun learn(merchant: String, categoryId: Long) {
        val k = Categorizer.merchantKey(merchant); if (k.isBlank()) return
        val l = cat.learned(k); cat.save(if (l?.categoryId == categoryId) l.copy(hits = l.hits + 1) else Learned(k, categoryId, 1))
    }

    data class Suggestion(val categoryId: Long?, val tags: List<String>, val why: String)
    /** Your rules first, then what you chose last time, then everyday keywords. */
    suspend fun suggest(merchant: String, description: String, amount: Long, income: Boolean): Suggestion? {
        Categorizer.apply(cat.activeRules().map { it.core() }, merchant, description, amount)?.let { return Suggestion(it.categoryId, it.tags, "Rule: ${it.value}") }
        if (merchant.isNotBlank()) cat.learned(Categorizer.merchantKey(merchant))?.let { return Suggestion(it.categoryId, emptyList(), "You used this for $merchant before") }
        val c = Categorizer.suggestName("$merchant $description")?.let { n -> cat.categoriesOnce().firstOrNull { it.name == n && it.income == income } } ?: return null
        return Suggestion(c.id, emptyList(), "Matched the word")
    }

    suspend fun mergeCategory(from: Long, to: Long) = db.withTransaction {
        require(from != to)
        tx.moveCategory(from, to); tx.moveSplitCategory(from, to); cat.moveRules(from, to); cat.moveLearned(from, to); cat.moveSchedules(from, to); cat.reparent(from, to)
        plan.budgetsOnce().filter { from in unpackIds(it.categoryIds) }.forEach { b -> plan.save(b.copy(categoryIds = packList(unpackIds(b.categoryIds) - from + to))) }
        cat.deleteCategory(from)
    }

    /** Transactions a rule would change, so the user can review them first. */
    suspend fun previewRule(r: RuleRow): List<Tx> = tx.searchOnce(TxFilter(types = setOf(TxType.EXPENSE, TxType.INCOME, TxType.REFUND)).query(100_000))
        .filter { !it.managed && it.categoryId != r.categoryId && Categorizer.matches(r.core(), it.merchant, it.description, it.baseAmount) }
    suspend fun applyRule(r: RuleRow, ids: List<Long>) = db.withTransaction { ids.forEach { id -> draftOf(id)?.let { save(it.copy(categoryId = r.categoryId ?: it.categoryId, tags = it.tags + unpackList(r.tags))) } } }

    // ------------------------------------------------------------ planned payments

    data class Due(val schedule: Schedule, val date: LocalDate)
    fun dueFrom(s: List<Schedule>, done: List<Occurrence>, from: LocalDate?, to: LocalDate): List<Due> {
        val taken = done.map { it.scheduleId to it.due }.toSet()
        return s.filter { it.active }.flatMap { x -> x.recurrence().between(from ?: x.start, to).map { Due(x, it) } }.filter { (it.schedule.id to it.date) !in taken }.sortedBy { it.date }
    }
    val due = combine(plan.schedules(), plan.occurrences()) { s, o -> { from: LocalDate?, to: LocalDate -> dueFrom(s, o, from, to) } }

    /** Returns null if this due date was already posted, skipped or matched. */
    suspend fun post(s: Schedule, due: LocalDate, on: LocalDate = due, amount: Long = s.amount): Long? = db.withTransaction {
        plan.releaseDeleted(s.id, due)
        if (plan.claim(Occurrence(s.id, due, OccStatus.POSTED)) == -1L) return@withTransaction null
        val id = save(TxDraft(type = s.type, date = on, accountId = s.accountId, toAccountId = s.toAccountId, amount = amount, currency = s.currency, categoryId = s.categoryId, merchant = s.name, scheduleId = s.id, business = s.business))
        plan.update(Occurrence(s.id, due, OccStatus.POSTED, id)); id
    }
    suspend fun skip(s: Schedule, due: LocalDate) { plan.releaseDeleted(s.id, due); plan.claim(Occurrence(s.id, due, OccStatus.SKIPPED)) }
    suspend fun postAutomatic(today: LocalDate): Int = dueFrom(plan.schedulesOnce().filter { it.autoPost }, plan.occurrencesOnce(), null, today).count { post(it.schedule, it.date) != null }

    // ------------------------------------------------------------ imports

    data class Candidate(val row: ImportRow, val hash: String, val duplicate: Boolean, val planned: Due?, val similar: Tx?, val categoryId: Long?)
    suspend fun previewImport(accountId: Long, rows: List<ImportRow>): List<Candidate> {
        if (rows.isEmpty()) return emptyList()
        val acc = db.accounts().get(accountId) ?: throw UserError("Choose an account.")
        val hashes = Importers.fingerprints(accountId, rows); val known = hashes.chunked(500).flatMap { tx.knownHashes(it) }.toSet()
        val a = rows.minOf { it.date }.minusDays(5); val b = rows.maxOf { it.date }.plusDays(5)
        val dues = dueFrom(plan.schedulesOnce().filter { it.accountId == accountId }, plan.occurrencesOnce(), a, b).toMutableList()
        val existing = tx.between(a, b).filter { it.accountId == accountId && it.importHash == null }.toMutableList()
        return rows.mapIndexed { i, r ->
            val amt = MoneyMath.toMinor(r.amount.abs(), acc.currency)
            val dup = hashes[i] in known
            val lite = dues.map { TxLite(it.schedule.id, it.date, it.schedule.amount, it.schedule.name, accountId, type = it.schedule.type) }.filter { it.type == r.type }
            val p = if (dup) null else Detection.matchPlanned(amt, r.date, accountId, r.description, lite)?.let { m -> dues.first { it.schedule.id == m.id && it.date == m.date } }?.also { dues.remove(it) }
            val same = if (dup) null else existing.firstOrNull { it.amount == amt && it.type.sign == r.type.sign && ChronoUnit.DAYS.between(it.date, r.date) in -2..2 }?.also { existing.remove(it) }
            Candidate(r, hashes[i], dup, p, same, if (dup) null else suggest(r.description, "", amt, r.type == TxType.INCOME)?.categoryId)
        }
    }

    /** Any failure rolls the whole import back. Rows matching an existing entry mark it reconciled instead of adding a copy. */
    suspend fun commitImport(source: String, accountId: Long, rows: List<Candidate>): Pair<Int, Int> = db.withTransaction {
        val acc = db.accounts().get(accountId)!!; var added = 0; var skipped = 0
        val batch = cat.add(ImportBatch(0, source, accountId, System.currentTimeMillis(), 0, 0))
        for (c in rows) {
            if (c.duplicate) { skipped++; continue }
            if (c.similar != null) { tx.get(c.similar.id)?.let { tx.update(it.copy(importHash = c.hash, importBatchId = batch, status = if (it.status == TxStatus.CLEARED) TxStatus.RECONCILED else it.status)) }; skipped++; continue }
            val id = save(TxDraft(type = c.row.type, date = c.row.date, minute = 720, accountId = accountId, amount = MoneyMath.toMinor(c.row.amount.abs(), acc.currency), currency = acc.currency, categoryId = c.planned?.schedule?.categoryId ?: c.categoryId,
                merchant = c.row.description, importHash = c.hash, importBatchId = batch, scheduleId = c.planned?.schedule?.id, business = acc.business))
            c.planned?.let { plan.releaseDeleted(it.schedule.id, it.date); plan.claim(Occurrence(it.schedule.id, it.date, OccStatus.MATCHED, id)) }
            added++
        }
        cat.update(ImportBatch(batch, source, accountId, System.currentTimeMillis(), added, skipped)); added to skipped
    }

    // ------------------------------------------------------------ debts

    suspend fun addDebt(d: Debt, accountId: Long?): Long = db.withTransaction {
        if (d.name.isBlank() && d.contact.isBlank()) throw UserError("Add a name or a person."); if (d.principal <= 0) throw UserError("Enter the amount.")
        val id = plan.save(d.copy(name = d.name.ifBlank { d.contact }))
        if (accountId != null) save(TxDraft(type = if (d.lent) TxType.DEBT_OUT else TxType.DEBT_IN, date = d.start, accountId = accountId, amount = d.principal, currency = d.currency, merchant = d.contact.ifBlank { d.name }, description = if (d.lent) "Money lent" else "Loan received", debtId = id))
        id
    }
    fun outstanding(d: Debt, p: List<DebtPayment>) = d.principal - p.filter { it.debtId == d.id }.sumOf { it.principal }

    /** Principal is neutral. Only interest reaches the expense (or income) reports. */
    suspend fun payDebt(debtId: Long, total: Long, interest: Long, accountId: Long, date: LocalDate) = db.withTransaction {
        val d = plan.debt(debtId)!!; val left = outstanding(d, plan.paymentsOf(debtId)); val principal = total - interest
        if (total <= 0 || interest < 0 || principal < 0) throw UserError("Check the payment and interest amounts.")
        if (principal > left) throw UserError("That is more than the outstanding principal.")
        val who = d.contact.ifBlank { d.name }
        var main: Long? = null
        if (principal > 0) main = save(TxDraft(type = if (d.lent) TxType.DEBT_IN else TxType.DEBT_OUT, date = date, accountId = accountId, amount = principal, currency = d.currency, merchant = who, description = "Principal", debtId = debtId))
        if (interest > 0) { val i = save(TxDraft(type = if (d.lent) TxType.INCOME else TxType.EXPENSE, date = date, accountId = accountId, amount = interest, currency = d.currency, merchant = who, description = "Interest", categoryId = categoryNamed(if (d.lent) "Interest earned" else "Interest"), debtId = debtId, linkedTxId = main)); if (main == null) main = i }
        plan.add(DebtPayment(0, debtId, date, principal, interest, main))
        plan.save(d.copy(closed = principal == left))
    }
    suspend fun deleteDebt(d: Debt) = db.withTransaction { delete(tx.searchOnce(SimpleSQLiteQuery("SELECT * FROM tx WHERE deletedAt IS NULL AND debtId = ?", arrayOf<Any>(d.id))).map { it.id }); plan.deletePayments(d.id); plan.delete(d) }

    // ------------------------------------------------------------ creator deals

    suspend fun saveDeal(d: Deal): Long {
        if (d.brand.isBlank()) throw UserError("Enter the brand name."); if (d.agreed < 0) throw UserError("The agreed payment cannot be negative.")
        val r = biz.save(if (d.id == 0L) d.copy(createdAt = System.currentTimeMillis()) else d); return if (d.id == 0L) r else d.id
    }
    suspend fun assignInvoice(d: Deal, today: LocalDate): Deal = db.withTransaction {
        if (d.invoiceNo.isNotBlank()) return@withTransaction d
        val n = d.copy(invoiceNo = Creator.nextInvoiceNumber(biz.invoiceNumbers(), today.year, settings.now().invoicePrefix.ifBlank { "INV" }), invoiceDate = d.invoiceDate ?: today, status = if (d.status in listOf(DealStatus.PAID, DealStatus.PARTIALLY_PAID)) d.status else DealStatus.INVOICED)
        biz.save(n); n
    }

    /** Income entries that could already be this payment. */
    suspend fun findDealMatches(d: Deal, net: Long, gross: Long, date: LocalDate): List<Tx> {
        val fx = fxNow()
        return tx.unlinked(TxType.INCOME, date.minusDays(10), date.plusDays(10)).filter { t ->
            val inDeal = if (t.origCurrency == d.currency) t.origAmount!! else if (t.currency == d.currency) t.amount else fx.rate(t.currency, d.currency, t.date)?.let { MoneyMath.convert(t.amount, t.currency, d.currency, it) } ?: return@filter false
            listOf(net, gross).any { it > 0 && kotlin.math.abs(inDeal - it) * 100 <= it * 2 }
        }
    }

    /**
     * Records money that actually arrived. Gross is income; platform fees and withheld tax are separate expenses,
     * so the account rises by exactly the net amount.
     * With [existing], the matching income entry is upgraded in place instead of adding a second one.
     */
    suspend fun payDeal(dealId: Long, gross: Long, fee: Long, tax: Long, accountId: Long, date: LocalDate, rate: BigDecimal? = null, existing: Long? = null) = db.withTransaction {
        val d = biz.deal(dealId)!!; DealPayment(gross, fee, tax)
        val f = Creator.financials(d.agreed, biz.paymentsOf(dealId).map { it.core() })
        if (d.agreed > 0 && gross > f.outstanding) throw UserError("That is more than the amount still due. Update the agreed payment first.")
        val acc = db.accounts().get(existing?.let { tx.get(it)!!.accountId } ?: accountId)!!; val cid = categoryNamed("Creator income")
        val draft = TxDraft(id = existing ?: 0, type = TxType.INCOME, date = existing?.let { tx.get(it)!!.date } ?: date, accountId = acc.id, amount = gross, currency = d.currency, rate = rate.takeIf { d.currency != acc.currency }, categoryId = cid, merchant = d.brand, method = d.method, description = d.campaign.ifBlank { d.kind.label }, tags = listOf(d.platform), dealId = dealId, business = true)
        val id = if (existing != null) { tx.get(existing)!!.let { tx.update(it.copy(dealId = dealId)) }; save(draft) } else save(draft)
        fun side(a: Long, what: String, c: Long?) = draft.copy(id = 0, type = TxType.EXPENSE, amount = a, description = what, categoryId = c, linkedTxId = id)
        if (fee > 0) save(side(fee, "Payment processing fee", categoryNamed("Fees")))
        if (tax > 0) save(side(tax, "Tax withheld", categoryNamed("Tax")))
        biz.add(DealPaymentRow(0, dealId, draft.date, gross, fee, tax, id)); id
    }
    suspend fun deleteDeal(d: Deal) { if (biz.paymentsOf(d.id).isNotEmpty()) throw UserError("This deal has received payments. Delete those transactions first, or mark the deal cancelled."); biz.delete(d) }

    // ------------------------------------------------------------ investments

    suspend fun trade(h: Holding, t: TradeRow, accountId: Long?) = db.withTransaction {
        if (t.quantity.signum() <= 0 || t.price.signum() < 0) throw UserError("Check the quantity and price.")
        val all = biz.tradesOf(h.id).map { it.core() } + t.core()
        try { Portfolio.position(all, h.price, h.currency) } catch (e: IllegalArgumentException) { throw UserError(e.message ?: "Check this trade.") }
        val gross = MoneyMath.toMinor(t.quantity.multiply(t.price), h.currency)
        val (type, amt) = when (t.type) { TradeType.BUY -> TxType.INVEST_BUY to gross + t.fee; TradeType.SELL -> TxType.INVEST_SELL to gross - t.fee; TradeType.DIVIDEND -> TxType.INCOME to gross - t.fee; TradeType.FEE -> TxType.EXPENSE to t.fee }
        val txId = if (accountId != null && amt > 0) save(TxDraft(type = type, date = t.date, accountId = accountId, amount = amt, currency = h.currency, merchant = h.name, description = t.type.name.lowercase().replaceFirstChar(Char::uppercase), categoryId = when (t.type) { TradeType.DIVIDEND -> categoryNamed("Dividends"); TradeType.FEE -> categoryNamed("Fees"); else -> null }, holdingId = h.id)) else null
        biz.add(t.copy(holdingId = h.id, txId = txId))
        if (h.price == null && t.type == TradeType.BUY) setPrice(h, t.price, "Your purchase price", t.date)
    }
    suspend fun setPrice(h: Holding, p: BigDecimal, source: String, date: LocalDate) = db.withTransaction { biz.save(h.copy(price = p, priceAt = System.currentTimeMillis(), priceSource = source)); biz.save(PricePoint(h.id, date, p, source)) }

    // ------------------------------------------------------------ net worth

    data class Worth(val assets: Long, val liabilities: Long, val liquid: Long, val invested: Long, val missingRates: Set<String>) { val net get() = assets - liabilities }
    fun worth(acc: List<AccountBalance>, debts: List<Debt>, pays: List<DebtPayment>, holdings: List<Holding>, trades: List<TradeRow>, fx: FxTable, base: String, today: LocalDate): Worth {
        var assets = 0L; var liab = 0L; var liquid = 0L; var inv = 0L; val missing = mutableSetOf<String>()
        fun conv(m: Long, c: String): Long { if (m == 0L) return 0; val r = fx.rate(c, base, today); if (r == null) { missing += c; return 0 }; return MoneyMath.convert(m, c, base, r) }
        fun add(v: Long) { if (v >= 0) assets += v else liab -= v }
        acc.filter { it.account.inNetWorth }.forEach { a -> val v = conv(a.balance, a.account.currency); add(v); if (!a.account.archived && !a.account.type.liability && a.account.type != AccountType.INVESTMENT) liquid += v }
        debts.forEach { d -> val v = conv(outstanding(d, pays), d.currency); add(if (d.lent) v else -v) }
        val byH = trades.groupBy { it.holdingId }
        holdings.forEach { h -> val v = conv(Portfolio.position(byH[h.id].orEmpty().map { it.core() }, h.price, h.currency).value, h.currency); inv += v; add(v) }
        return Worth(assets, liab, liquid, inv, missing)
    }
    val worth = combine(combine(accounts, plan.debts(), plan.debtPayments()) { a, d, p -> Triple(a, d, p) }, combine(biz.holdings(), biz.trades()) { h, t -> h to t }, fx, settings.flow) { a, h, f, s -> worth(a.first, a.second, a.third, h.first, h.second, f, s.base, LocalDate.now()) }

    /** Month-end account balances worked back from today's balance using the ledger itself, at current rates. */
    suspend fun balanceHistory(range: DateRange, only: Set<Long>, acc: List<AccountBalance>): List<Pair<LocalDate, Long>> {
        val fx = fxNow(); val base = settings.now().base; val today = LocalDate.now(); val per = db.accounts().deltasSince(range.start).groupBy { it.accountId }
        val totals = LongArray(range.days)
        acc.filter { (only.isEmpty() && it.account.inNetWorth) || it.account.id in only }.forEach { a ->
            val r = fx.rate(a.account.currency, base, today) ?: return@forEach
            val d = per[a.account.id].orEmpty().groupBy { it.date }.mapValues { e -> e.value.sumOf { it.delta } }
            Reports.balanceSeries(a.balance - d.values.sum(), d, range).forEachIndexed { i, (_, v) -> totals[i] += if (v == 0L) 0 else MoneyMath.convert(v, a.account.currency, base, r) }
        }
        return totals.mapIndexed { i, v -> range.start.plusDays(i.toLong()) to v }
    }

    // ------------------------------------------------------------ budgets

    suspend fun budgetStatus(b: Budget, today: LocalDate): BudgetStatus {
        val p = settings.now(); val spec = b.spec(p.weekStart); val w = Budgets.window(spec, today)
        val from = if (b.rollover) minOf(b.start, w.start).let { Budgets.window(spec, it).start } else w.start
        val parents = cat.categoriesOnce().associate { it.id to it.parentId }
        val lines = linesOnce(DateRange(from, w.end)); val fx = fxNow()
        val posted = tx.between(w.start, w.end).filter { it.scheduleId != null }.map { it.id }.toSet()
        val fixed = lines.filter { it.txId in posted && it.date in w && Budgets.matches(spec, it, parents) }.sumOf { it.baseMinor }
        val planned = dueFrom(plan.schedulesOnce(), plan.occurrencesOnce(), today, w.end).filter { it.schedule.type == TxType.EXPENSE }.sumOf { d ->
            val base = fx.rate(d.schedule.currency, p.base, today)?.let { MoneyMath.convert(d.schedule.amount, d.schedule.currency, p.base, it) } ?: 0
            if (Budgets.matches(spec, LedgerLine(0, d.date, Flow.EXPENSE, base, d.schedule.categoryId, d.schedule.accountId), parents)) base else 0
        }
        return Budgets.status(spec, lines, today, parents, planned, fixed)
    }
    suspend fun recommendBudget(categoryIds: Set<Long>, today: LocalDate): Long? {
        val parents = cat.categoriesOnce().associate { it.id to it.parentId }; val m = YearMonth.from(today)
        val spec = BudgetSpec(BudgetPeriod.MONTHLY, 1, today, categoryIds = categoryIds)
        val lines = linesOnce(DateRange(m.minusMonths(6).atDay(1), m.minusMonths(1).atEndOfMonth()))
        return Budgets.recommend((1L..6).map { Budgets.spent(spec, lines, DateRange.month(m.minusMonths(it)), parents) }, settings.now().base)
    }

    suspend fun seed() = db.withTransaction {
        if (cat.categoriesOnce().isNotEmpty()) return@withTransaction
        fun c(n: String, i: String, color: Int, inc: Boolean = false) = Category(0, n, inc, null, color, i)
        val top = listOf(c("Food", "food", 1), c("Groceries", "basket", 0), c("Transport", "car", 2), c("Home", "home", 3), c("Bills", "bolt", 4), c("Shopping", "bag", 5), c("Entertainment", "play", 6), c("Health", "health", 7), c("Education", "book", 2), c("Travel", "plane", 8), c("Family", "people", 5), c("Gifts", "gift", 1),
            c("Software", "laptop", 6), c("Equipment", "camera", 3), c("Fees", "receipt", 9), c("Tax", "bank", 9), c("Interest", "percent", 9), c("Other", "tag", 9),
            c("Salary", "work", 0, true), c("Creator income", "star", 4, true), c("Freelance", "laptop", 2, true), c("Business", "store", 3, true), c("Interest earned", "percent", 8, true), c("Dividends", "chart", 6, true), c("Gifts received", "gift", 1, true), c("Other income", "tag", 9, true))
        val ids = top.zip(cat.addAll(top)).associate { it.first.name to it.second }
        cat.addAll(listOf("Food" to "Restaurants", "Food" to "Coffee and snacks", "Transport" to "Fuel", "Transport" to "Taxi and bus", "Home" to "Rent", "Home" to "Repairs", "Bills" to "Electricity", "Bills" to "Internet", "Bills" to "Phone", "Health" to "Medicine")
            .map { (p, n) -> val t = top.first { it.name == p }; Category(0, n, false, ids[p], t.color, t.icon) })
        cat.save(Board(0, "Overview", DEFAULT_WIDGETS, true))
    }
    companion object { const val DEFAULT_WIDGETS = "|worth|month|accounts|budgets|due|trend|categories|recent|creator|goals|" }
}
