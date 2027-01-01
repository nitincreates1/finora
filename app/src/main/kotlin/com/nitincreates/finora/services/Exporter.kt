package com.nitincreates.finora.services

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.core.Flow
import com.nitincreates.finora.data.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Exporter @Inject constructor(@param:ApplicationContext private val ctx: Context, private val repo: LedgerRepo, private val settings: SettingsStore) {
    private fun file(name: String) = File(ctx.cacheDir, "shared").apply { mkdirs() }.resolve(name)

    private suspend fun rows(r: DateRange): List<List<Any?>> {
        val acc = repo.db.accounts().all().associateBy { it.id }; val cat = repo.db.catalog().categoriesOnce().associateBy { it.id }; val tx = repo.db.tx().between(r.start, r.end)
        val splits = tx.map { it.id }.chunked(500).flatMap { repo.db.tx().splitsOf(it) }.groupBy { it.txId }
        val head = listOf("Date", "Type", "Status", "Account", "To account", "Amount", "Currency", "Original amount", "Original currency", "Rate used", "Reporting amount", "Reporting currency", "Category", "Merchant", "Payee", "Method", "Description", "Tags", "Notes", "Business")
        return listOf(head) + tx.map { t ->
            val c = splits[t.id]?.joinToString("; ") { s -> "${cat[s.categoryId]?.name ?: "None"} ${MoneyMath.toDecimal(s.amount, t.origCurrency ?: t.currency).toPlainString()}" } ?: t.categoryId?.let { cat[it]?.name }.orEmpty()
            listOf(t.date.toString(), t.type.label, t.status.name.lowercase(), acc[t.accountId]?.name.orEmpty(), t.toAccountId?.let { acc[it]?.name }.orEmpty(), MoneyMath.toDecimal(if (t.type.sign < 0) -t.amount else t.amount, t.currency), t.currency,
                t.origAmount?.let { MoneyMath.toDecimal(it, t.origCurrency!!) }, t.origCurrency.orEmpty(), t.origRate?.stripTrailingZeros(), MoneyMath.toDecimal(t.baseAmount, t.baseCurrency), t.baseCurrency, c, t.merchant, t.payee, t.method, t.description, unpackList(t.tags).joinToString(", "), t.notes, if (t.business) "Yes" else "No")
        }
    }

    suspend fun csv(r: DateRange): File = withContext(Dispatchers.IO) {
        val f = file("Finora ${r.start} to ${r.end}.csv"); f.writeText("\uFEFF" + Csv.write(rows(r).map { l -> l.map { (it as? java.math.BigDecimal)?.toPlainString() ?: it?.toString().orEmpty() } })); f
    }

    suspend fun xlsx(r: DateRange): File = withContext(Dispatchers.IO) {
        val p = settings.now(); val lines = repo.linesOnce(r); val names = repo.db.catalog().categoriesOnce().associate { it.id to it.name }
        fun d(m: Long) = MoneyMath.toDecimal(m, p.base)
        val s = Reports.summary(lines)
        val f = file("Finora ${r.start} to ${r.end}.xlsx")
        f.outputStream().use { out ->
            Xlsx.write(listOf(
                "Summary" to listOf(listOf("Item", "Amount (${p.base})"), listOf("Income", d(s.income)), listOf("Expenses", d(s.expense)), listOf("Saved", d(s.savings))),
                "By month" to listOf<List<Any?>>(listOf("Month", "Income", "Expenses", "Saved")) + Reports.monthly(lines, YearMonth.from(r.start), YearMonth.from(r.end)).map { (m, v) -> listOf(m.toString(), d(v.income), d(v.expense), d(v.savings)) },
                "By category" to listOf<List<Any?>>(listOf("Category", "Spent")) + Reports.byCategory(lines, Flow.EXPENSE).map { listOf(it.first?.let(names::get) ?: "Uncategorised", d(it.second)) },
                "Transactions" to rows(r),
            ), out)
        }; f
    }

    // ------------------------------------------------------------ PDF

    private inner class Page(val doc: PdfDocument) {
        val regular: Typeface = runCatching { ResourcesCompat.getFont(ctx, R.font.manrope) }.getOrNull() ?: Typeface.DEFAULT
        var n = 0; lateinit var page: PdfDocument.Page; lateinit var c: Canvas; var y = 0f
        val w = 595; val h = 842; val m = 44f
        fun open() { n++; page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create()); c = page.canvas; y = m }
        fun close() { text("Page $n", w - m, h - 24f, 8f, MUTED, right = true); doc.finishPage(page) }
        fun need(space: Float) { if (y + space > h - 50) { close(); open() } }
        fun paint(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = regular; fontVariationSettings = if (bold) "'wght' 700" else "'wght' 500" }
        fun text(s: String, x: Float, y: Float, size: Float, color: Int = INK, bold: Boolean = false, right: Boolean = false, max: Float = 0f) {
            val p = paint(size, color, bold); var t = s
            if (max > 0) while (t.length > 1 && p.measureText(t) > max) t = t.dropLast(2) + "…"
            c.drawText(t, if (right) x - p.measureText(t) else x, y, p)
        }
        fun para(s: String, x: Float, width: Int, size: Float, color: Int = INK): Float { val l = StaticLayout.Builder.obtain(s, 0, s.length, paint(size, color), width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).build(); c.save(); c.translate(x, y); l.draw(c); c.restore(); return l.height.toFloat() }
        fun rule(yy: Float, color: Int = RULE) = c.drawLine(m, yy, w - m, yy, Paint().apply { this.color = color; strokeWidth = 0.8f })
    }

    suspend fun reportPdf(r: DateRange): File = withContext(Dispatchers.IO) {
        val p = settings.now(); val lines = repo.linesOnce(r); val cats = repo.db.catalog().categoriesOnce(); val names = cats.associate { it.id to it.name }; val s = Reports.summary(lines)
        val doc = PdfDocument(); val f = file("Finora report ${r.start} to ${r.end}.pdf")
        fun a(m: Long) = p.money.format(m, p.base)
        Page(doc).run {
            open()
            text("Finora", m, y + 12, 12f, GREEN, true); y += 40
            text("Money report", m, y, 24f, INK, true); y += 20
            text("${p.date(r.start)} to ${p.date(r.end)}. Amounts in ${p.base}.", m, y, 10f, MUTED); y += 34
            listOf("Income" to s.income, "Expenses" to s.expense, "Saved" to s.savings).forEachIndexed { i, (l, v) -> val x = m + i * 170; text(l, x, y, 9f, MUTED); text(a(v), x, y + 20, 15f, INK, true, max = 160f) }
            y += 54
            fun table(title: String, cols: List<String>, rows: List<List<String>>) {
                if (rows.isEmpty()) return
                need(60f); text(title, m, y, 13f, INK, true); y += 20
                val cw = (w - 2 * m) / cols.size
                fun line(l: List<String>, bold: Boolean, color: Int) = l.forEachIndexed { i, t -> if (i == 0) text(t, m, y, 9f, color, bold, max = cw * 1.4f) else text(t, m + cw * (i + 1), y, 9f, color, bold, right = true) }
                line(cols, true, MUTED); y += 6; rule(y); y += 14
                rows.forEach { need(18f); line(it, false, INK); y += 16 }
                y += 18
            }
            table("By month", listOf("Month", "Income", "Expenses", "Saved"), Reports.monthly(lines, YearMonth.from(r.start), YearMonth.from(r.end)).map { (k, v) -> listOf("${k.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase)} ${k.year}", a(v.income), a(v.expense), a(v.savings)) })
            table("Spending by category", listOf("Category", "Share", "Amount"), Reports.byCategory(lines, Flow.EXPENSE, cats.associate { it.id to it.parentId }).map { listOf(it.first?.let(names::get) ?: "Uncategorised", "${MoneyMath.ratioBp(it.second, s.expense) / 100}%", a(it.second)) })
            table("Top merchants", listOf("Merchant", "Amount"), Reports.byMerchant(lines).take(15).map { listOf(it.first, a(it.second)) })
            close()
        }
        f.outputStream().use { doc.writeTo(it) }; doc.close(); f
    }

    suspend fun invoice(d: Deal): File = withContext(Dispatchers.IO) {
        if (d.invoiceNo.isBlank()) throw UserError("Create an invoice number first.")
        val p = settings.now(); if (p.bizName.isBlank()) throw UserError("Add your business name in Settings first. It appears on the invoice.")
        val paid = repo.db.business().paymentsOf(d.id).sumOf { it.gross }; val fm = MoneyFormatter(if (d.currency in listOf("NPR", "INR")) p.grouping else Grouping.INTERNATIONAL)
        fun a(m: Long) = fm.format(m, d.currency)
        val doc = PdfDocument(); val f = file("${d.invoiceNo.replace(Regex("[^\\w-]"), "_")} ${d.brand.replace(Regex("[^\\w -]"), "")}.pdf")
        Page(doc).run {
            open()
            text(p.bizName, m, y + 14, 16f, INK, true, max = 300f); text("INVOICE", w - m, y + 14, 16f, GREEN, true, right = true); y += 28
            y += maxOf(para(listOf(p.bizAddress, p.bizEmail).filter { it.isNotBlank() }.joinToString("\n"), m, 260, 9.5f, MUTED), 14f) + 26
            val top = y
            text("Billed to", m, y, 9f, MUTED); y += 16; text(d.brand, m, y, 12f, INK, true, max = 250f); y += 14
            listOf(d.contact, d.contactEmail).filter { it.isNotBlank() }.forEach { text(it, m, y, 9.5f, MUTED, max = 250f); y += 13 }
            val bottom = y; y = top
            listOf("Invoice number" to d.invoiceNo, "Invoice date" to (d.invoiceDate?.let(p::date) ?: ""), "Payment due" to (d.dueDate?.let(p::date) ?: "On receipt")).forEach { (l, v) -> text(l, 360f, y, 9.5f, MUTED); text(v, w - m, y, 9.5f, INK, true, right = true); y += 16 }
            y = maxOf(bottom, y) + 26
            text("Description", m, y, 9f, MUTED, true); text("Amount", w - m, y, 9f, MUTED, true, right = true); y += 8; rule(y); y += 20
            text(d.campaign.ifBlank { d.kind.label } + " on ${d.platform}", m, y, 11f, INK, true, max = 360f); text(a(d.agreed), w - m, y, 11f, INK, right = true); y += 8
            y += para(listOf(d.deliverables, d.postDate?.let { "Posting date: ${p.date(it)}" }.orEmpty()).filter { it.isNotBlank() }.joinToString("\n"), m, 360, 9.5f, MUTED) + 16; rule(y); y += 24
            fun total(l: String, v: String, big: Boolean = false) { text(l, 360f, y, if (big) 12f else 10f, if (big) INK else MUTED, big); text(v, w - m, y, if (big) 14f else 10f, INK, big, right = true); y += if (big) 26 else 18 }
            total("Total", a(d.agreed)); if (paid > 0) total("Received", a(paid)); total("Amount due", a((d.agreed - paid).coerceAtLeast(0)), true)
            y += 20
            if (p.bizPayment.isNotBlank()) { text("How to pay", m, y, 9f, MUTED, true); y += 8; y += para(p.bizPayment, m, 400, 10f) + 10 }
            close()
        }
        f.outputStream().use { doc.writeTo(it) }; doc.close(); f
    }
    private companion object { const val INK = 0xFF10181A.toInt(); const val MUTED = 0xFF5E6B6E.toInt(); const val GREEN = 0xFF0B5B45.toInt(); const val RULE = 0xFFD9E0DE.toInt() }
}
