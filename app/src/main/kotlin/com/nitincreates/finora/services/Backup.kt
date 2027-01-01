package com.nitincreates.finora.services

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import com.nitincreates.finora.core.BackupCrypto
import com.nitincreates.finora.core.BackupException
import com.nitincreates.finora.data.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** How attachment bytes are protected on disk. Replaced in tests, where no Android Keystore exists. */
interface Sealer { fun seal(b: ByteArray): ByteArray; fun open(b: ByteArray): ByteArray }
object KeystoreSealer : Sealer { override fun seal(b: ByteArray) = Vault.seal(b); override fun open(b: ByteArray) = Vault.open(b) }

@Singleton
class AttachmentStore @Inject constructor(@param:ApplicationContext private val ctx: Context, private val db: FinoraDb, private val sealer: Sealer) {
    private val dir get() = File(ctx.filesDir, "attachments").apply { mkdirs() }

    suspend fun add(ownerType: String, ownerId: Long, uri: Uri): Long = withContext(Dispatchers.IO) {
        val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
        val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Attachment"
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw UserError("That file could not be opened.")
        if (raw.size > 15_000_000) throw UserError("Files can be up to 15 MB.")
        val (bytes, type) = if (mime.startsWith("image/")) shrink(raw)?.let { it to "image/jpeg" } ?: (raw to mime) else raw to mime
        put(ownerType, ownerId, name, type, bytes)
    }

    private fun shrink(b: ByteArray): ByteArray? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
        val s = generateSequence(1) { it * 2 }.first { maxOf(o.outWidth, o.outHeight) / it <= 2400 }
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    suspend fun put(ownerType: String, ownerId: Long, name: String, mime: String, bytes: ByteArray): Long {
        val f = UUID.randomUUID().toString(); File(dir, f).writeBytes(sealer.seal(bytes))
        return db.catalog().add(Attachment(0, ownerType, ownerId, name, mime, f, System.currentTimeMillis()))
    }
    fun write(file: String, bytes: ByteArray) { require(file.matches(Regex("[0-9a-fA-F-]{36}"))); File(dir, file).writeBytes(sealer.seal(bytes)) }
    fun read(a: Attachment): ByteArray? = File(dir, a.file).takeIf { it.exists() }?.let { sealer.open(it.readBytes()) }
    suspend fun remove(a: Attachment) { db.catalog().delete(a); File(dir, a.file).delete() }
    fun wipe() { dir.listFiles()?.forEach { it.delete() } }

    /** Decrypted copy in the cache for viewing or sharing; cleared at the next launch. */
    fun share(a: Attachment): File? = read(a)?.let { b -> File(ctx.cacheDir, "shared").apply { mkdirs() }.resolve(a.name.replace(Regex("[^\\w. -]"), "_").ifBlank { "file" }).apply { writeBytes(b) } }
}

@Singleton
class BackupManager @Inject constructor(@param:ApplicationContext private val ctx: Context, private val db: FinoraDb, private val settings: SettingsStore, private val files: AttachmentStore) {

    private fun tables(): List<String> = db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('room_master_table', 'android_metadata') ORDER BY name").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    suspend fun create(password: CharArray, iterations: Int = BackupCrypto.ITERATIONS): ByteArray = withContext(Dispatchers.IO) {
        val out = ByteArrayOutputStream()
        db.withTransaction {
            JsonWriter(GZIPOutputStream(out).writer()).use { w ->
                w.beginObject(); w.name("schema").value(SCHEMA); w.name("created").value(System.currentTimeMillis())
                w.name("tables").beginObject()
                for (t in tables()) {
                    w.name(t).beginArray()
                    db.openHelper.readableDatabase.query("SELECT * FROM `$t`").use { c ->
                        while (c.moveToNext()) { w.beginArray(); for (i in 0 until c.columnCount) when (c.getType(i)) { Cursor.FIELD_TYPE_NULL -> w.nullValue(); Cursor.FIELD_TYPE_INTEGER -> w.value(c.getLong(i)); Cursor.FIELD_TYPE_FLOAT -> w.value(c.getDouble(i)); else -> w.value(c.getString(i)) }; w.endArray() }
                    }
                    w.endArray()
                }
                w.endObject()
                w.name("columns").beginObject()
                for (t in tables()) { w.name(t).beginArray(); db.openHelper.readableDatabase.query("SELECT * FROM `$t` LIMIT 0").use { c -> c.columnNames.forEach { w.value(it) } }; w.endArray() }
                w.endObject()
                w.name("files").beginObject()
                db.catalog().allAttachments().forEach { a -> files.read(a)?.let { w.name(a.file).value(Base64.encodeToString(it, Base64.NO_WRAP)) } }
                w.endObject()
                val p = settings.now(); w.name("prefs").beginObject()
                mapOf("base" to p.base, "theme" to p.theme.name, "accent" to p.accent.name, "grouping" to p.grouping.name, "date" to p.datePattern, "week" to p.weekStart.name, "fy" to p.fyStart.toString(), "bn" to p.bizName, "ba" to p.bizAddress, "be" to p.bizEmail, "bp" to p.bizPayment, "ip" to p.invoicePrefix).forEach { (k, v) -> w.name(k).value(v) }
                w.endObject(); w.endObject()
            }
        }
        BackupCrypto.encrypt(out.toByteArray(), password, iterations)
    }

    data class Summary(val created: Long, val transactions: Int, val accounts: Int, val attachments: Int)
    private class Parsed(val schema: Int, val created: Long, val tables: Map<String, List<List<Any?>>>, val columns: Map<String, List<String>>, val files: Map<String, String>, val prefs: Map<String, String>)

    private fun parse(data: ByteArray, password: CharArray): Parsed {
        val plain = BackupCrypto.decrypt(data, password)
        var schema = 0; var created = 0L; val tables = mutableMapOf<String, List<List<Any?>>>(); val cols = mutableMapOf<String, List<String>>(); val fl = mutableMapOf<String, String>(); val pr = mutableMapOf<String, String>()
        try {
            JsonReader(GZIPInputStream(ByteArrayInputStream(plain)).reader()).use { r ->
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "schema" -> schema = r.nextInt(); "created" -> created = r.nextLong()
                    "tables" -> { r.beginObject(); while (r.hasNext()) { val t = r.nextName(); val rows = mutableListOf<List<Any?>>(); r.beginArray(); while (r.hasNext()) { val row = mutableListOf<Any?>(); r.beginArray(); while (r.hasNext()) row += when (r.peek()) { JsonToken.NULL -> { r.nextNull(); null }; JsonToken.NUMBER -> r.nextString().let { it.toLongOrNull() ?: it.toDouble() }; else -> r.nextString() }; r.endArray(); rows += row }; r.endArray(); tables[t] = rows }; r.endObject() }
                    "columns" -> { r.beginObject(); while (r.hasNext()) { val t = r.nextName(); val l = mutableListOf<String>(); r.beginArray(); while (r.hasNext()) l += r.nextString(); r.endArray(); cols[t] = l }; r.endObject() }
                    "files" -> { r.beginObject(); while (r.hasNext()) fl[r.nextName()] = r.nextString(); r.endObject() }
                    "prefs" -> { r.beginObject(); while (r.hasNext()) pr[r.nextName()] = r.nextString(); r.endObject() }
                    else -> r.skipValue()
                }
                r.endObject()
            }
        } catch (e: java.io.IOException) { throw BackupException("The backup contents are damaged.") }
        if (schema > SCHEMA) throw BackupException("This backup was made by a newer version of Finora. Update the app first.")
        if (schema < 1 || "tx" !in tables) throw BackupException("The backup is incomplete.")
        return Parsed(schema, created, tables, cols, fl, pr)
    }

    /** Decrypts and reads the whole file without changing anything. */
    suspend fun verify(data: ByteArray, password: CharArray): Summary = withContext(Dispatchers.IO) { parse(data, password).let { Summary(it.created, it.tables.getValue("tx").size, it.tables["accounts"].orEmpty().size, it.files.size) } }

    /** Replaces everything in one transaction. If anything fails, current data stays untouched. */
    suspend fun restore(data: ByteArray, password: CharArray) = withContext(Dispatchers.IO) {
        val p = parse(data, password); val now = tables().toSet()
        db.withTransaction {
            val s = db.openHelper.writableDatabase
            now.forEach { s.execSQL("DELETE FROM `$it`") }
            p.tables.filterKeys { it in now }.forEach { (t, rows) ->
                val live = s.query("SELECT * FROM `$t` LIMIT 0").use { it.columnNames.toSet() }; val cols = p.columns[t] ?: throw BackupException("The backup is incomplete.")
                rows.forEach { row ->
                    val v = ContentValues(); cols.forEachIndexed { i, c -> if (c in live) when (val x = row[i]) { null -> v.putNull(c); is Long -> v.put(c, x); is Double -> v.put(c, x); else -> v.put(c, x.toString()) } }
                    s.insert(t, SQLiteDatabase.CONFLICT_ABORT, v)
                }
            }
        }
        db.invalidationTracker.refreshVersionsAsync()
        files.wipe(); p.files.forEach { (n, b) -> files.write(n, Base64.decode(b, Base64.NO_WRAP)) }
        settings.update { c ->
            fun <E : Enum<E>> en(k: String, all: List<E>, d: E) = all.firstOrNull { it.name == p.prefs[k] } ?: d
            c.copy(onboarded = true, base = p.prefs["base"] ?: c.base, theme = en("theme", ThemeMode.entries, c.theme), accent = en("accent", Accent.entries, c.accent), grouping = en("grouping", com.nitincreates.finora.core.Grouping.entries, c.grouping), datePattern = p.prefs["date"] ?: c.datePattern,
                weekStart = en("week", java.time.DayOfWeek.entries, c.weekStart), fyStart = p.prefs["fy"]?.toIntOrNull() ?: 1, bizName = p.prefs["bn"].orEmpty(), bizAddress = p.prefs["ba"].orEmpty(), bizEmail = p.prefs["be"].orEmpty(), bizPayment = p.prefs["bp"].orEmpty(), invoicePrefix = p.prefs["ip"] ?: "INV")
        }
    }

    suspend fun eraseEverything() { db.withTransaction { tables().forEach { db.openHelper.writableDatabase.execSQL("DELETE FROM `$it`") } }; files.wipe(); settings.update { Prefs() } }

    /** Writes a dated file into the folder chosen by the user and keeps the newest seven. */
    suspend fun scheduled(): Boolean = withContext(Dispatchers.IO) {
        val p = settings.now(); if (p.backupFolder.isEmpty() || p.backupSecret.isEmpty()) return@withContext false
        val tree = Uri.parse(p.backupFolder); val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val data = create(Vault.openText(p.backupSecret).toCharArray())
        val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, "application/octet-stream", "Finora ${LocalDate.now()}.finora") ?: return@withContext false
        ctx.contentResolver.openOutputStream(doc)?.use { it.write(data) } ?: return@withContext false
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) if (Regex("Finora \\d{4}-\\d{2}-\\d{2}.*\\.finora").matches(c.getString(1).orEmpty())) add(c.getString(1) to c.getString(0)) }
                .sortedByDescending { it.first }.drop(7).forEach { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, it.second)) } }
        }
        settings.update { it.copy(lastBackup = System.currentTimeMillis()) }; true
    }
    companion object { const val SCHEMA = 1 }
}
