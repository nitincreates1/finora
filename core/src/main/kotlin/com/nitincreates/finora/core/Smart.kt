package com.nitincreates.finora.core

import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// ---------------------------------------------------------------- rules and detection

enum class RuleField { MERCHANT, DESCRIPTION, ANY }
enum class RuleOp(val label: String) { CONTAINS("contains"), EQUALS("is exactly"), STARTS("starts with") }

data class Rule(
    val id: Long, val field: RuleField, val op: RuleOp, val value: String, val categoryId: Long?, val tags: List<String> = emptyList(),
    val minAmount: Long? = null, val maxAmount: Long? = null, val priority: Int = 0,
)

object Categorizer {
    fun matches(r: Rule, merchant: String, description: String, amount: Long): Boolean {
        if (r.value.isBlank()) return false
        if (r.minAmount != null && amount < r.minAmount || r.maxAmount != null && amount > r.maxAmount) return false
        val v = r.value.trim().lowercase()
        fun hit(t: String): Boolean = t.trim().lowercase().let { when (r.op) { RuleOp.CONTAINS -> v in it; RuleOp.EQUALS -> it == v; RuleOp.STARTS -> it.startsWith(v) } }
        return when (r.field) { RuleField.MERCHANT -> hit(merchant); RuleField.DESCRIPTION -> hit(description); RuleField.ANY -> hit(merchant) || hit(description) }
    }

    fun apply(rules: List<Rule>, merchant: String, description: String, amount: Long): Rule? =
        rules.sortedByDescending { it.priority }.firstOrNull { matches(it, merchant, description, amount) }

    fun merchantKey(m: String) = m.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\b\\d{3,}\\b"), " ").replace(Regex("\\s+"), " ").trim()

    private val keywords = mapOf(
        "Food" to listOf("dinner", "lunch", "breakfast", "restaurant", "cafe", "coffee", "tea", "momo", "pizza", "food", "snack", "swiggy", "zomato", "foodmandu", "burger"),
        "Groceries" to listOf("grocery", "groceries", "vegetable", "supermarket", "bhatbhateni", "bigbasket", "blinkit", "milk"),
        "Transport" to listOf("taxi", "bus", "fuel", "petrol", "diesel", "uber", "ola", "pathao", "indrive", "train", "metro", "parking"),
        "Bills" to listOf("electricity", "internet", "wifi", "water bill", "recharge", "mobile bill", "rent", "gas"),
        "Shopping" to listOf("amazon", "daraz", "flipkart", "clothes", "shoes", "shopping"),
        "Entertainment" to listOf("netflix", "spotify", "movie", "cinema", "game", "youtube premium", "prime"),
        "Health" to listOf("medicine", "doctor", "hospital", "pharmacy", "gym"),
        "Education" to listOf("course", "book", "college", "tuition", "exam"),
        "Travel" to listOf("flight", "hotel", "trip", "visa", "booking"),
        "Software" to listOf("subscription", "adobe", "capcut", "canva", "chatgpt", "claude", "hosting", "domain"),
        "Equipment" to listOf("camera", "lens", "microphone", "tripod", "laptop"),
        "Creator income" to listOf("brand", "collaboration", "collab", "sponsor", "affiliate", "adsense", "instagram", "tiktok"),
        "Salary" to listOf("salary", "wage", "payroll"),
        "Freelance" to listOf("freelance", "client", "upwork", "fiverr"),
    )

    /** Suggests a default category name from everyday words. Always shown to the user before saving. */
    fun suggestName(text: String): String? { val t = " ${text.lowercase()} "; return keywords.entries.firstOrNull { e -> e.value.any { Regex("\\b${Regex.escape(it)}").containsMatchIn(t) } }?.key }
}

data class TxLite(val id: Long, val date: LocalDate, val amount: Long, val merchant: String, val accountId: Long, val categoryId: Long? = null, val type: TxType = TxType.EXPENSE)

data class RecurringGuess(val merchant: String, val amount: Long, val freq: Freq, val interval: Int, val last: LocalDate, val next: LocalDate, val seen: Int)

object Detection {
    fun duplicates(all: List<TxLite>, dayWindow: Long = 1): List<Pair<TxLite, TxLite>> =
        all.groupBy { Triple(it.accountId, it.amount, it.type) }.values.filter { it.size > 1 }.flatMap { g ->
            g.sortedBy { it.date }.zipWithNext().filter { (a, b) ->
                ChronoUnit.DAYS.between(a.date, b.date) <= dayWindow &&
                    (a.merchant.isBlank() || b.merchant.isBlank() || Categorizer.merchantKey(a.merchant) == Categorizer.merchantKey(b.merchant))
            }
        }

    /** Flags an amount at least three times the category median and beyond a robust spread. Needs six earlier entries. */
    fun unusual(history: List<Long>, amount: Long): Boolean {
        if (history.size < 6) return false
        val s = history.sorted(); val med = s[s.size / 2]
        val mad = s.map { kotlin.math.abs(it - med) }.sorted()[s.size / 2].coerceAtLeast(med / 10)
        return amount >= med * 3 && amount > med + 5 * mad
    }

    fun recurring(all: List<TxLite>, today: LocalDate): List<RecurringGuess> =
        all.filter { it.type == TxType.EXPENSE && it.merchant.isNotBlank() }.groupBy { Categorizer.merchantKey(it.merchant) }.values.mapNotNull { g ->
            val s = g.sortedBy { it.date }.takeLast(12)
            if (s.size < 3) return@mapNotNull null
            val gaps = s.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.date, b.date) }
            val amounts = s.map { it.amount }.sorted(); val med = amounts[amounts.size / 2]
            if (amounts.any { kotlin.math.abs(it - med) * 100 > med * 15 }) return@mapNotNull null
            val (f, n) = when {
                gaps.all { it in 6..8 } -> Freq.WEEKLY to 1
                gaps.all { it in 26..35 } -> Freq.MONTHLY to 1
                gaps.all { it in 85..97 } -> Freq.MONTHLY to 3
                gaps.all { it in 355..375 } -> Freq.YEARLY to 1
                else -> return@mapNotNull null
            }
            val last = s.last()
            val next = Recurrence(last.date, f, n).sequence().drop(1).first()
            if (ChronoUnit.DAYS.between(next, today) > 45) null
            else RecurringGuess(last.merchant, last.amount, f, n, last.date, next, s.size)
        }.sortedByDescending { it.amount }

    /** Finds a planned payment that an imported or manual entry already covers, so it is not posted twice. */
    fun matchPlanned(amount: Long, date: LocalDate, accountId: Long, merchant: String, planned: List<TxLite>): TxLite? =
        planned.filter {
            it.accountId == accountId && kotlin.math.abs(ChronoUnit.DAYS.between(it.date, date)) <= 5 && kotlin.math.abs(it.amount - amount) * 100 <= it.amount * 5 &&
                (merchant.isBlank() || it.merchant.isBlank() || Categorizer.merchantKey(merchant).let { m -> val k = Categorizer.merchantKey(it.merchant); k in m || m in k })
        }.minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(it.date, date)) }
}

// ---------------------------------------------------------------- natural language, fully on-device

sealed interface Command
data class ParsedTx(
    val type: TxType, val amount: BigDecimal, val currency: String?, val date: LocalDate, val note: String,
    val merchant: String, val fromAccount: String?, val toAccount: String?, val categoryHint: String?, val warnings: List<String>,
) : Command
sealed interface Query : Command {
    data class Spending(val range: DateRange, val label: String, val business: Boolean?, val topic: String?) : Query
    data class Income(val range: DateRange, val label: String, val platform: String?) : Query
    data object PendingBrands : Query
    data object Balance : Query
    data object NetWorth : Query
}
data class NotUnderstood(val reason: String) : Command

object NaturalLanguage {
    private val codes = mapOf(
        "npr" to "NPR", "rs" to null, "rs." to null, "रू" to "NPR", "inr" to "INR", "₹" to "INR", "rupees" to null, "usd" to "USD", "$" to "USD", "dollars" to "USD", "dollar" to "USD",
        "eur" to "EUR", "€" to "EUR", "euros" to "EUR", "gbp" to "GBP", "£" to "GBP", "pounds" to "GBP", "aud" to "AUD", "cad" to "CAD", "aed" to "AED", "dirhams" to "AED",
    )
    private val cur = codes.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val amountRe = Regex("(?:(?<![\\p{L}])($cur)\\s*)?(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|lakhs?|lacs?|crores?|million)?(?![\\d\\p{L}])\\s*(?:($cur)(?![\\p{L}]))?", RegexOption.IGNORE_CASE)
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val platforms = listOf("Instagram", "TikTok", "YouTube", "Facebook", "LinkedIn", "Snapchat")

    fun parse(text: String, today: LocalDate): Command {
        val t = text.trim().trimEnd('.', '!').trim()
        if (t.isEmpty()) return NotUnderstood("Type something like \"Spent 500 on lunch\".")
        val low = t.lowercase()
        val isQuestion = low.endsWith("?") || Regex("^(show|how|which|what|who|list|tell|total)\\b").containsMatchIn(low)
        return if (isQuestion) query(low, today) else transaction(t, low, today)
    }

    fun period(low: String, today: LocalDate): Pair<DateRange, String>? {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return when {
            "today" in low -> DateRange(today, today) to "today"
            "yesterday" in low -> today.minusDays(1).let { DateRange(it, it) } to "yesterday"
            "last week" in low -> DateRange(monday.minusWeeks(1), monday.minusDays(1)) to "last week"
            "this week" in low -> DateRange(monday, monday.plusDays(6)) to "this week"
            "last month" in low -> DateRange.month(YearMonth.from(today).minusMonths(1)) to "last month"
            "this month" in low -> DateRange.month(today) to "this month"
            "last year" in low -> DateRange.year(today.year - 1) to "last year"
            "this year" in low -> DateRange.year(today.year) to "this year"
            else -> {
                val m = Regex("\\b(?:in|for|during)\\s+(${months.joinToString("|")})[a-z]*(?:\\s+(\\d{4}))?").find(low) ?: return null
                val mo = months.indexOf(m.groupValues[1]) + 1
                val y = m.groupValues[2].toIntOrNull() ?: if (mo > today.monthValue) today.year - 1 else today.year
                val ym = YearMonth.of(y, mo)
                DateRange.month(ym) to "in ${ym.month.name.lowercase().replaceFirstChar(Char::uppercase)} $y"
            }
        }
    }

    private fun query(low: String, today: LocalDate): Command {
        val (range, label) = period(low, today) ?: (DateRange.month(today) to "this month")
        val platform = platforms.firstOrNull { it.lowercase() in low }
        return when {
            Regex("brand|client|invoice").containsMatchIn(low) && Regex("pending|owe|unpaid|outstanding|due|overdue").containsMatchIn(low) -> Query.PendingBrands
            "net worth" in low -> Query.NetWorth
            "balance" in low || "how much money do i have" in low -> Query.Balance
            Regex("earn|income|receive|made|revenue").containsMatchIn(low) -> Query.Income(range, label, platform)
            Regex("spen[dt]|expense|cost|paid").containsMatchIn(low) -> {
                val biz = if ("business" in low) true else if ("personal" in low) false else null
                val topic = Regex("\\bon\\s+([\\p{L} ]+?)(?=\\s+(?:today|yesterday|this|last|in|during)\\b|\\?|$)").find(low)?.groupValues?.get(1)?.trim()
                Query.Spending(range, label, biz, topic?.ifBlank { null })
            }
            else -> NotUnderstood("I can answer questions about spending, income, balances, net worth and pending brand payments.")
        }
    }

    fun parseDate(low: String, today: LocalDate): Pair<LocalDate, String>? {
        Regex("\\b(day before yesterday|yesterday|today)\\b").find(low)?.let {
            return today.minusDays(when (it.value) { "today" -> 0L; "yesterday" -> 1L; else -> 2L }) to it.value
        }
        Regex("\\b(\\d{1,3}) days? ago\\b").find(low)?.let { return today.minusDays(it.groupValues[1].toLong()) to it.value }
        Regex("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b").find(low)?.let { m -> runCatching { LocalDate.parse(m.value) }.getOrNull()?.let { return it to m.value } }
        val mn = months.joinToString("|")
        (Regex("\\b(?:on\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+($mn)[a-z]*(?:\\s+(\\d{4}))?\\b").find(low)?.let { Triple(it, it.groupValues[1], it.groupValues[2]) }
            ?: Regex("\\b(?:on\\s+)?($mn)[a-z]*\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?\\b").find(low)?.let { Triple(it, it.groupValues[2], it.groupValues[1]) })?.let { (m, d, mo) ->
            val month = months.indexOf(mo) + 1
            val y = m.groupValues[3].toIntOrNull()
            val date = runCatching { LocalDate.of(y ?: today.year, month, d.toInt()) }.getOrNull() ?: return null
            return (if (y == null && date.isAfter(today)) date.minusYears(1) else date) to m.value
        }
        Regex("\\b(?:on\\s+|last\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b").find(low)?.let {
            return today.with(TemporalAdjusters.previous(DayOfWeek.valueOf(it.groupValues[1].uppercase()))) to it.value
        }
        return null
    }

    private fun transaction(original: String, low: String, today: LocalDate): Command {
        val type = when {
            Regex("\\brefund").containsMatchIn(low) -> TxType.REFUND
            Regex("\\breimburs").containsMatchIn(low) -> TxType.REIMBURSEMENT
            Regex("\\b(transfer|transferred|moved|move|withdrew|deposited)\\b").containsMatchIn(low) -> TxType.TRANSFER
            Regex("\\b(received|receive|earned|got|income|salary|credited)\\b").containsMatchIn(low) -> TxType.INCOME
            Regex("\\b(spent|spend|paid|pay|bought|buy|purchased|expense)\\b").containsMatchIn(low) -> TxType.EXPENSE
            else -> null
        }
        val warnings = mutableListOf<String>()
        val dated = parseDate(low, today)
        val work = if (dated == null) original else original.replaceFirst(Regex(Regex.escape(dated.second), RegexOption.IGNORE_CASE), " ")
        val m = amountRe.findAll(work).maxByOrNull { (if (it.groupValues[1].isNotEmpty() || it.groupValues[4].isNotEmpty()) 1_000 else 0) - it.range.first }
            ?: return NotUnderstood("I couldn't find an amount in that.")
        var amount = m.groupValues[2].replace(",", "").toBigDecimal()
        when (m.groupValues[3].lowercase().trimEnd('s')) {
            "k" -> amount = amount.multiply(BigDecimal(1_000)); "lakh", "lac" -> amount = amount.multiply(BigDecimal(100_000))
            "crore" -> amount = amount.multiply(BigDecimal(10_000_000)); "million" -> amount = amount.multiply(BigDecimal(1_000_000))
        }
        if (amount.signum() <= 0) return NotUnderstood("The amount must be greater than zero.")
        val currency = codes[(m.groupValues[4].ifEmpty { m.groupValues[1] }).lowercase()]
        val rest = work.removeRange(m.range).replace(Regex("\\s+"), " ").trim()
        fun after(word: String, stop: String) = Regex("\\b$word\\s+(?:my\\s+|the\\s+|a\\s+|an\\s+)?(.+?)(?=\\s+(?:$stop)\\b|$)", RegexOption.IGNORE_CASE).find(rest)?.groupValues?.get(1)?.trim()?.ifBlank { null }
        val finalType = type ?: TxType.EXPENSE.also { warnings += "Assumed this is an expense." }
        if (currency == null) warnings += "No currency given, so the account's currency is used."
        if (dated == null) warnings += "No date given, so today is used."
        var from: String? = null; var to: String? = null; var merchant = ""; var note: String? = null
        when (finalType) {
            TxType.TRANSFER -> {
                from = after("from", "to|on"); to = after("(?:to|into)", "from|on")
                if (from == null || to == null) warnings += "Choose both accounts."
                note = "Transfer"
            }
            TxType.INCOME, TxType.REFUND, TxType.REIMBURSEMENT -> {
                note = after("(?:for|as)", "from|in|into|on") ?: after("from", "for|in|into|on")
                merchant = after("from", "for|in|into|on").orEmpty(); to = after("(?:in|into)", "from|for|on")
            }
            else -> {
                note = after("(?:on|for)", "at|from|with|using|via") ?: after("bought", "at|from|for|with|using")
                merchant = after("at", "on|for|from|with|using|via").orEmpty()
                from = after("(?:from|using|via|with)", "on|for|at")
            }
        }
        val desc = (note ?: rest.replace(Regex("(?i)\\b(spent|paid|received|got|bought|earned)\\b"), "").trim()).replaceFirstChar(Char::uppercase)
        return ParsedTx(finalType, amount, currency, dated?.first ?: today, desc, merchant, from, to, Categorizer.suggestName("$desc $merchant"), warnings)
    }
}

// ---------------------------------------------------------------- receipts and payment notifications

data class ReceiptData(val amount: BigDecimal?, val merchant: String?, val date: LocalDate?, val currency: String?)

object ReceiptParser {
    private val num = Regex("(?<![\\d.])(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)(?![\\d%])")

    fun parse(text: String, today: LocalDate): ReceiptData {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        fun nums(l: String) = num.findAll(l).mapNotNull { it.value.replace(",", "").toBigDecimalOrNull() }.toList()
        val strong = Regex("grand\\s*total|total\\s*(amount|due|payable)|amount\\s*(due|paid|payable)|net\\s*(amount|total|payable)", RegexOption.IGNORE_CASE)
        val weak = Regex("(?<!sub)(?<!sub )(?<!sub-)\\btotal\\b", RegexOption.IGNORE_CASE)
        fun near(re: Regex) = lines.indices.reversed().filter { re.containsMatchIn(lines[it]) }
            .firstNotNullOfOrNull { i -> nums(lines[i]).lastOrNull() ?: lines.getOrNull(i + 1)?.let { nums(it).lastOrNull() } }
        val amount = near(strong) ?: near(weak) ?: lines.flatMap { l -> num.findAll(l).filter { '.' in it.value }.map { it.value.replace(",", "").toBigDecimal() } }.maxOrNull()
        val merchant = lines.take(5).firstOrNull { l -> l.count(Char::isLetter) >= 3 && !Regex("invoice|receipt|bill|tax|vat|pan|gst|date|tel|phone", RegexOption.IGNORE_CASE).containsMatchIn(l) }
        val cur = when { Regex("NPR|रू", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "NPR"; Regex("₹|INR|GSTIN").containsMatchIn(text) -> "INR"; "$" in text || "USD" in text -> "USD"; "€" in text -> "EUR"; "£" in text -> "GBP"; else -> null }
        return ReceiptData(amount?.takeIf { it.signum() > 0 }, merchant, lines.firstNotNullOfOrNull { date(it, today) }, cur)
    }

    fun date(s: String, today: LocalDate): LocalDate? {
        Regex("\\b(20\\d{2})[-/.](\\d{1,2})[-/.](\\d{1,2})\\b").find(s)?.destructured?.let { (y, m, d) -> valid(y, m, d, today)?.let { return it } }
        Regex("\\b(\\d{1,2})[-/.](\\d{1,2})[-/.](20\\d{2}|\\d{2})\\b").find(s)?.destructured?.let { (d, m, y) ->
            val yy = if (y.length == 2) "20$y" else y
            (valid(yy, m, d, today) ?: valid(yy, d, m, today))?.let { return it }
        }
        return NaturalLanguage.parseDate(s.lowercase(), today)?.takeIf { Regex("\\d").containsMatchIn(it.second) && "ago" !in it.second }?.first
    }

    private fun valid(y: String, m: String, d: String, today: LocalDate) =
        runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()?.takeIf { !it.isAfter(today.plusDays(1)) }
}

data class NotificationTx(val type: TxType, val amount: BigDecimal, val currency: String?, val merchant: String)

object NotificationParser {
    private val secret = Regex("\\b(otp|one[- ]time|verification code|passcode|password|pin|cvv|do not share|login code)\\b", RegexOption.IGNORE_CASE)
    private val amt = Regex("(NPR|INR|Rs\\.?|₹|रू|USD|\\$|€|EUR|£|GBP)\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)

    /** Returns null for anything that is not clearly a completed payment. Security codes are always rejected. */
    fun parse(text: String): NotificationTx? {
        if (secret.containsMatchIn(text)) return null
        val low = text.lowercase()
        if (Regex("fail|declin|request(ed)? (money|payment)|offer|cashback up to|due on|reminder|will be").containsMatchIn(low)) return null
        val out = Regex("\\b(debited|paid|spent|sent|purchase|withdrawn)\\b").find(low)
        val inn = Regex("\\b(credited|received|deposited|refund(ed)?)\\b").find(low)
        val type = when { out != null && (inn == null || out.range.first < inn.range.first) -> TxType.EXPENSE; inn != null -> TxType.INCOME; else -> return null }
        val m = amt.find(text) ?: return null
        val value = m.groupValues[2].replace(",", "").toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
        val cur = when (m.groupValues[1].uppercase().trimEnd('.')) { "NPR", "रू" -> "NPR"; "INR", "₹" -> "INR"; "USD", "$" -> "USD"; "EUR", "€" -> "EUR"; "GBP", "£" -> "GBP"; else -> null }
        val who = Regex("\\b(?:to|at|from|by)\\s+([A-Za-z][\\w&.' -]{1,40}?)(?=\\s+(?:on|via|ref|using|for|successfully|is|has|from|to|at|a/c|upi)\\b|[.,;(]|$)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.trim().orEmpty()
        return NotificationTx(type, value, cur, who)
    }
}
