package com.nitincreates.finora

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.services.*
import com.nitincreates.finora.ui.FinoraVm
import okhttp3.OkHttpClient
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

class TestApp : android.app.Application()
/** Stands in for the Android Keystore, which does not exist on a desktop JVM. Not used by the app. */
object PlainSealer : Sealer { override fun seal(b: ByteArray) = b.reversedArray(); override fun open(b: ByteArray) = b.reversedArray() }

fun day(s: String): LocalDate = LocalDate.parse(s)

class World(file: String? = null) {
    val ctx: Context = ApplicationProvider.getApplicationContext()
    val db = (if (file == null) Room.inMemoryDatabaseBuilder(ctx, FinoraDb::class.java) else Room.databaseBuilder(ctx, FinoraDb::class.java, file)).allowMainThreadQueries().build()
    val settings = SettingsStore(PreferenceDataStoreFactory.create { File(ctx.cacheDir, "${UUID.randomUUID()}.preferences_pb") })
    val repo = LedgerRepo(db, settings); val files = AttachmentStore(ctx, db, PlainSealer); val backup = BackupManager(ctx, db, settings, files); val online = Online(OkHttpClient(), db, settings, repo); val exporter = Exporter(ctx, repo, settings); val alerts = Alerts(ctx, repo, settings)
    fun vm() = FinoraVm(repo, settings, files, backup, online, exporter, alerts)

    suspend fun start(base: String = "NPR") = apply { repo.seed(); settings.update { it.copy(onboarded = true, base = base, autoRates = false) } }
    suspend fun account(name: String, cur: String = "NPR", type: AccountType = AccountType.BANK, opening: Long = 0) = repo.saveAccount(Account(name = name, type = type, currency = cur, opening = opening, openingDate = day("2026-01-01")))
    suspend fun rate(b: String, q: String, r: String, d: String = "2026-01-01") = db.business().save(listOf(RateRow(b, q, day(d), BigDecimal(r), false, "test")))
    suspend fun bal(id: Long) = db.accounts().balance(id)
    suspend fun sum(a: String = "2026-01-01", b: String = "2026-12-31") = Reports.summary(repo.linesOnce(DateRange(day(a), day(b))))
    suspend fun cat(n: String) = repo.categoryNamed(n)!!
}
