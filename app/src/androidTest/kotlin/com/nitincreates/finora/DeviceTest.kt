package com.nitincreates.finora

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.services.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Things only a real Android system can prove: SQLCipher, the Keystore and PDF drawing. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun databaseIsEncryptedAndReopens() = runBlocking {
        ctx.deleteDatabase("finora.db"); val db = AppModule.db(ctx); val id = db.accounts().save(Account(name = "SecretBankName", type = AccountType.BANK, currency = "NPR", opening = 4_200, openingDate = LocalDate.now())); assertEquals(4_200, db.accounts().balance(id)); db.close()
        val raw = ctx.getDatabasePath("finora.db").readBytes().toString(Charsets.ISO_8859_1); assertFalse("file must not be plain SQLite", raw.startsWith("SQLite format 3")); assertFalse(raw.contains("SecretBankName"))
        val again = AppModule.db(ctx); assertEquals("SecretBankName", again.accounts().get(id)!!.name); again.close(); ctx.deleteDatabase("finora.db"); Unit
    }
    @Test fun keystoreSealsSecrets() { val s = Vault.sealText("hello"); assertFalse("hello" in s); assertEquals("hello", Vault.openText(s)); assertNotEquals(s, Vault.sealText("hello")) }
    @Test fun invoiceAndReportRender() = runBlocking {
        ctx.deleteDatabase("finora.db"); val db = AppModule.db(ctx); val st = SettingsStore(PreferenceDataStoreFactory.create { File(ctx.cacheDir, "t${System.nanoTime()}.preferences_pb") }); val repo = LedgerRepo(db, st); val ex = Exporter(ctx, repo, st); val t = LocalDate.now(); repo.seed(); st.update { it.copy(base = "USD", bizName = "Demo Studio", bizAddress = "Kathmandu, Nepal", bizEmail = "hello@example.com", bizPayment = "Bank transfer\nDetails on request") }
        val a = repo.saveAccount(Account(name = "Payoneer", type = AccountType.WALLET, currency = "USD", openingDate = t)); repo.save(TxDraft(date = t, accountId = a, amount = 4_599, currency = "USD", merchant = "Adobe", categoryId = repo.categoryNamed("Software"))); val d = repo.saveDeal(Deal(brand = "Northwind AI", campaign = "Launch reel", agreed = 80_000, currency = "USD", deliverables = "1 reel\n2 stories with link", dueDate = t.plusDays(15), contact = "Asha Rai")); repo.payDeal(d, 30_000, 900, 0, a, t)
        listOf(ex.invoice(repo.assignInvoice(db.business().deal(d)!!, t)) to "invoice", ex.reportPdf(DateRange.month(t)) to "report").forEach { (f, n) -> PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { r -> assertTrue(r.pageCount >= 1); r.openPage(0).use { p -> val b = Bitmap.createBitmap(p.width * 2, p.height * 2, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }; p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); File(ctx.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); assertTrue("$n is blank", px.count { it != -1 } > 2_000) } } }
        db.close(); ctx.deleteDatabase("finora.db"); Unit
    }
}
