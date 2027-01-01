package com.nitincreates.finora.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

// ---------------------------------------------------------------- imports

data class ImportRow(val date: LocalDate, val amount: BigDecimal, val description: String, val externalId: String? = null) {
    val type get() = if (amount.signum() < 0) TxType.EXPENSE else TxType.INCOME
}
data class ImportResult(val rows: List<ImportRow>, val errors: List<String>)
data class ColumnMap(val date: Int, val description: Int, val amount: Int?, val debit: Int? = null, val credit: Int? = null, val datePattern: String? = null)

object Importers {
    fun csv(text: String): List<List<String>> {
        val body = text.removePrefix("\uFEFF")
        val sep = body.lineSequence().firstOrNull { it.isNotBlank() }?.let { l -> listOf(',', ';', '\t', '|').maxByOrNull { c -> l.count { it == c } } } ?: ','
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder(); var q = false; var i = 0
        fun endCell() { row.add(cell.toString().trim()); cell.clear() }
        fun endRow() { endCell(); if (row.any { it.isNotEmpty() }) rows.add(row); row = mutableListOf() }
        while (i < body.length) {
            val c = body[i]
            when {
                q && c == '"' && body.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> q = !q
                !q && c == sep -> endCell()
                !q && c == '\n' -> endRow()
                !q && c == '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /** First worksheet of an .xlsx file, with shared strings and serial dates resolved. */
    fun xlsx(bytes: ByteArray): List<List<String>> {
        val parts = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            var total = 0L
            generateSequence { z.nextEntry }.forEach { e ->
                if (e.name == "xl/sharedStrings.xml" || e.name == "xl/styles.xml" || e.name.startsWith("xl/worksheets/sheet")) {
                    val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
                    while (true) { val n = z.read(buf); if (n < 0) break; total += n; require(total < 80_000_000) { "Spreadsheet is too large" }; out.write(buf, 0, n) }
                    parts[e.name] = out.toByteArray()
                }
            }
        }
        val strings = parts["xl/sharedStrings.xml"]?.let { doc(it) }?.let { r -> r.kids("si").map { si -> si.deep("t").joinToString("") { it.textContent } } }.orEmpty()
        val dateStyles = parts["xl/styles.xml"]?.let { doc(it) }?.let { r ->
            val custom = r.deep("numFmt").filter { f -> Regex("[ymd]", RegexOption.IGNORE_CASE).containsMatchIn(f.getAttribute("formatCode").replace(Regex("\"[^\"]*\"|\\[[^]]*]"), "")) }.map { it.getAttribute("numFmtId") }.toSet()
            r.deep("cellXfs").firstOrNull()?.kids("xf")?.mapIndexedNotNull { i, x -> i.takeIf { x.getAttribute("numFmtId").let { id -> id in custom || (id.toIntOrNull() ?: 0) in 14..22 } } }?.toSet()
        }.orEmpty()
        val sheet = parts.keys.filter { it.startsWith("xl/worksheets/sheet") }.minByOrNull { it.filter(Char::isDigit).toIntOrNull() ?: 0 } ?: return emptyList()
        return doc(parts.getValue(sheet)).deep("row").map { r ->
            val cells = sortedMapOf<Int, String>()
            r.kids("c").forEachIndexed { idx, c ->
                val col = c.getAttribute("r").takeWhile(Char::isLetter).fold(0) { a, ch -> a * 26 + (ch - 'A' + 1) } - 1
                val v = c.kids("v").firstOrNull()?.textContent.orEmpty()
                cells[if (col >= 0) col else idx] = when (c.getAttribute("t")) {
                    "s" -> strings.getOrElse(v.toIntOrNull() ?: -1) { "" }
                    "inlineStr" -> c.deep("t").joinToString("") { it.textContent }
                    else -> if (c.getAttribute("s").toIntOrNull() in dateStyles && v.toBigDecimalOrNull() != null)
                        LocalDate.of(1899, 12, 30).plusDays(v.toBigDecimal().toLong()).toString() else v
                }
            }
            (0..(cells.keys.maxOrNull() ?: -1)).map { cells[it].orEmpty().trim() }
        }.filter { it.any(String::isNotEmpty) }
    }

    private fun doc(b: ByteArray): Element {
        val f = DocumentBuilderFactory.newInstance()
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        require(!String(b, 0, minOf(b.size, 2000), Charsets.UTF_8).contains("<!DOCTYPE", true)) { "Unsupported file" }
        return f.newDocumentBuilder().parse(ByteArrayInputStream(b)).documentElement
    }
    private fun Element.kids(n: String) = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { it.tagName.substringAfter(':') == n }
    private fun Element.deep(n: String): List<Element> { val l = getElementsByTagName(n); return (0 until l.length).map { l.item(it) as Element } }

    fun guess(header: List<String>): ColumnMap? {
        fun find(vararg k: String) = header.indexOfFirst { h -> k.any { it in h.lowercase() } }.takeIf { it >= 0 }
        val date = find("date", "posted", "miti") ?: return null
        val debit = find("debit", "withdraw", "paid out", "money out"); val credit = find("credit", "deposit", "paid in", "money in")
        val amount = if (debit != null && credit != null) null else find("amount", "value") ?: return null
        return ColumnMap(date, find("description", "narration", "particular", "detail", "merchant", "payee", "remark") ?: date, amount, debit.takeIf { amount == null }, credit.takeIf { amount == null })
    }

    fun amount(s: String): BigDecimal? {
        val t = s.trim(); if (t.isEmpty() || t == "-") return null
        val neg = t.startsWith("(") || '-' in t || '−' in t || t.endsWith("DR", true)
        val n = Regex("\\d[\\d,]*(?:\\.\\d+)?|\\.\\d+").find(t)?.value?.replace(",", "")?.toBigDecimalOrNull() ?: return null
        return if (neg) n.negate() else n
    }

    private val patterns = listOf("yyyy-MM-dd", "yyyy/MM/dd", "dd/MM/yyyy", "dd-MM-yyyy", "dd.MM.yyyy", "d/M/yyyy", "M/d/yyyy", "dd MMM yyyy", "d MMM yyyy", "dd-MMM-yyyy", "MMM d, yyyy", "dd/MM/yy", "yyyyMMdd")
    fun date(s: String, pattern: String? = null): LocalDate? {
        val t = s.trim().let { if (Regex("^\\S+[ T]\\d{1,2}:\\d{2}").containsMatchIn(it)) it.substringBefore(' ').substringBefore('T') else it }
        return (listOfNotNull(pattern) + patterns).firstNotNullOfOrNull { p -> runCatching { LocalDate.parse(t, DateTimeFormatter.ofPattern(p, java.util.Locale.ENGLISH)) }.getOrNull() }
    }

    /** Picks day-first or month-first by checking which pattern reads every date in the column. */
    fun detectPattern(samples: List<String>): String? = patterns.firstOrNull { p -> samples.isNotEmpty() && samples.all { s -> runCatching { LocalDate.parse(s.trim(), DateTimeFormatter.ofPattern(p, java.util.Locale.ENGLISH)) }.isSuccess } }

    fun map(rows: List<List<String>>, m: ColumnMap): ImportResult {
        val pattern = m.datePattern ?: detectPattern(rows.mapNotNull { it.getOrNull(m.date)?.takeIf(String::isNotBlank) })
        val ok = mutableListOf<ImportRow>(); val bad = mutableListOf<String>()
        rows.forEachIndexed { i, r ->
            val d = r.getOrNull(m.date)?.let { date(it, pattern) }
            val a = if (m.amount != null) r.getOrNull(m.amount)?.let(::amount)
            else (r.getOrNull(m.credit!!)?.let(::amount)?.takeIf { it.signum() != 0 }?.abs() ?: r.getOrNull(m.debit!!)?.let(::amount)?.abs()?.negate())
            when {
                d == null -> bad += "Row ${i + 2}: date not recognised"
                a == null || a.signum() == 0 -> bad += "Row ${i + 2}: no amount"
                else -> ok += ImportRow(d, a, r.getOrNull(m.description).orEmpty())
            }
        }
        return ImportResult(ok, bad)
    }

    fun ofx(text: String): ImportResult {
        val ok = mutableListOf<ImportRow>(); val bad = mutableListOf<String>()
        Regex("<STMTTRN>(.*?)(?=</STMTTRN>|<STMTTRN>|</BANKTRANLIST>)", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(text).forEachIndexed { i, m ->
            fun tag(n: String) = Regex("<$n>([^<\\r\\n]*)", RegexOption.IGNORE_CASE).find(m.groupValues[1])?.groupValues?.get(1)?.trim()?.ifEmpty { null }
            val d = tag("DTPOSTED")?.take(8)?.let { date(it, "yyyyMMdd") }; val a = tag("TRNAMT")?.replace(",", "")?.toBigDecimalOrNull()
            if (d == null || a == null || a.signum() == 0) bad += "Entry ${i + 1}: date or amount missing"
            else ok += ImportRow(d, a, (tag("NAME") ?: tag("MEMO")).orEmpty().replace("&amp;", "&"), tag("FITID"))
        }
        return ImportResult(ok, bad)
    }

    fun qif(text: String): ImportResult {
        val ok = mutableListOf<ImportRow>(); val bad = mutableListOf<String>()
        val recs = text.split(Regex("(?m)^\\^\\s*$")).map { r -> r.lines().filter { it.isNotBlank() && !it.startsWith("!") } }.filter { it.isNotEmpty() }
        val pat = detectPattern(recs.mapNotNull { r -> r.firstOrNull { it.startsWith("D") }?.drop(1)?.replace("'", "/")?.replace(" ", "") })
        recs.forEachIndexed { i, r ->
            fun f(c: Char) = r.firstOrNull { it.startsWith(c) }?.drop(1)?.trim()
            val d = f('D')?.replace("'", "/")?.replace(" ", "")?.let { date(it, pat) }; val a = f('T')?.let(::amount)
            if (d == null || a == null || a.signum() == 0) bad += "Entry ${i + 1}: date or amount missing"
            else ok += ImportRow(d, a, (f('P') ?: f('M')).orEmpty())
        }
        return ImportResult(ok, bad)
    }

    /**
     * Stable ids used to skip rows that were imported before. Identical rows inside one file get an index,
     * so two genuine purchases of the same amount on the same day are both kept.
     */
    fun fingerprints(accountId: Long, rows: List<ImportRow>): List<String> {
        val seen = mutableMapOf<String, Int>()
        return rows.map { r ->
            val key = r.externalId?.let { "$accountId|id|$it" } ?: "$accountId|${r.date}|${r.amount.stripTrailingZeros().toPlainString()}|${Categorizer.merchantKey(r.description)}"
            val n = seen.merge(key, 1, Int::plus)!!
            sha256("$key|$n")
        }
    }

    fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

// ---------------------------------------------------------------- exports

object Csv {
    /** Cells that a spreadsheet could run as a formula are neutralised. */
    fun cell(v: String): String {
        val safe = if (v.isNotEmpty() && v[0] in "=+@\t" || v.startsWith("-") && v.toBigDecimalOrNull() == null) "'$v" else v
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
    fun write(rows: List<List<String>>) = rows.joinToString("\r\n", postfix = "\r\n") { r -> r.joinToString(",") { cell(it) } }
}

/** Minimal .xlsx writer. BigDecimal cells become real numbers, everything else is text. */
object Xlsx {
    fun write(sheets: List<Pair<String, List<List<Any?>>>>, out: OutputStream) {
        fun esc(s: String) = s.filter { it >= ' ' || it == '\n' || it == '\t' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun col(i: Int): String { var n = i + 1; var s = ""; while (n > 0) { s = ('A' + (n - 1) % 26) + s; n = (n - 1) / 26 }; return s }
        val names = sheets.mapIndexed { i, s -> esc(s.first.replace(Regex("[\\\\/*?:\\[\\]]"), " ").take(31).ifBlank { "Sheet${i + 1}" }) }
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val ns = "http://schemas.openxmlformats.org"
        ZipOutputStream(out).use { z ->
            fun put(n: String, b: String) { z.putNextEntry(ZipEntry(n)); z.write((head + b).toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", "<Types xmlns=\"$ns/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } + "</Types>")
            put("_rels/.rels", "<Relationships xmlns=\"$ns/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$ns/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            put("xl/workbook.xml", "<workbook xmlns=\"$ns/spreadsheetml/2006/main\" xmlns:r=\"$ns/officeDocument/2006/relationships\"><sheets>" + names.mapIndexed { i, n -> "<sheet name=\"$n\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"$ns/package/2006/relationships\">" + sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$ns/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } + "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"$ns/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>")
            put("xl/styles.xml", "<styleSheet xmlns=\"$ns/spreadsheetml/2006/main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"1\"><fill><patternFill patternType=\"none\"/></fill></fills><borders count=\"1\"><border/></borders><cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"3\"><xf fontId=\"0\"/><xf fontId=\"1\" applyFont=\"1\"/><xf fontId=\"0\" numFmtId=\"4\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>")
            sheets.forEachIndexed { i, (_, rows) ->
                put("xl/worksheets/sheet${i + 1}.xml", buildString {
                    append("<worksheet xmlns=\"$ns/spreadsheetml/2006/main\"><sheetData>")
                    rows.forEachIndexed { r, cells ->
                        append("<row r=\"${r + 1}\">")
                        cells.forEachIndexed { c, v ->
                            val ref = col(c) + (r + 1)
                            when (v) {
                                null -> Unit
                                is BigDecimal -> append("<c r=\"$ref\" s=\"2\"><v>${v.toPlainString()}</v></c>")
                                else -> append("<c r=\"$ref\" t=\"inlineStr\"${if (r == 0) " s=\"1\"" else ""}><is><t xml:space=\"preserve\">${esc(v.toString())}</t></is></c>")
                            }
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                })
            }
        }
    }
}

// ---------------------------------------------------------------- backup encryption

class BackupException(message: String) : Exception(message)

/** AES-256-GCM with a PBKDF2-HMAC-SHA256 key. GCM authentication detects a wrong password or any damaged byte. */
object BackupCrypto {
    private val MAGIC = "FINORA1".toByteArray()
    const val ITERATIONS = 310_000
    const val MIN_PASSWORD = 8

    private fun key(pw: CharArray, salt: ByteArray, iter: Int): SecretKeySpec {
        val spec = PBEKeySpec(pw, salt, iter, 256)
        try { return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
    }

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        require(password.size >= MIN_PASSWORD) { "Use at least $MIN_PASSWORD characters" }
        val rnd = SecureRandom(); val salt = ByteArray(16).also(rnd::nextBytes); val iv = ByteArray(12).also(rnd::nextBytes)
        val header = MAGIC + java.nio.ByteBuffer.allocate(4).putInt(iterations).array() + salt + iv
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv)); updateAAD(header) }
        return header + c.doFinal(plain)
    }

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        val h = MAGIC.size + 32
        if (data.size < h + 16 || !data.copyOf(MAGIC.size).contentEquals(MAGIC)) throw BackupException("This is not a Finora backup file.")
        val iter = java.nio.ByteBuffer.wrap(data, MAGIC.size, 4).int
        if (iter !in 1_000..5_000_000) throw BackupException("The backup header is damaged.")
        val salt = data.copyOfRange(MAGIC.size + 4, MAGIC.size + 20); val iv = data.copyOfRange(MAGIC.size + 20, h)
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(password, salt, iter), GCMParameterSpec(128, iv)); updateAAD(data, 0, h); doFinal(data, h, data.size - h) }
        } catch (_: AEADBadTagException) { throw BackupException("Wrong password, or the file is damaged.") }
    }
}
