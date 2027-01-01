package com.nitincreates.finora.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nitincreates.finora.MainActivity
import com.nitincreates.finora.R
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Works out what needs attention. Each notice has a dedupe key, so nothing is announced twice. */
@Singleton
class Alerts @Inject constructor(@param:ApplicationContext private val ctx: Context, private val repo: LedgerRepo, private val settings: SettingsStore) {
    private val db = repo.db

    suspend fun run(today: LocalDate = LocalDate.now()): List<Notice> {
        val p = settings.now(); if (!p.alerts) return emptyList()
        val out = mutableListOf<Notice>(); val now = System.currentTimeMillis()
        suspend fun add(kind: String, title: String, body: String, route: String, key: String) { val n = Notice(0, kind, title, body, route, now, false, key); if (db.catalog().add(n) != -1L) out += n }

        val sch = db.plan().schedulesOnce()
        repo.dueFrom(sch, db.plan().occurrencesOnce(), today.minusDays(60), today.plusDays(14)).filter { !it.schedule.autoPost || it.date.isAfter(today) }.forEach { d ->
            val s = d.schedule; val amt = p.money.format(s.amount, s.currency)
            when {
                d.date.isBefore(today) -> add("bill", "${s.name} is overdue", "$amt was due on ${p.date(d.date)}.", "planned", "over:${s.id}:${d.date}")
                !d.date.isAfter(today.plusDays(s.remindDays.toLong())) -> add("bill", if (s.subscription) "${s.name} renews ${rel(d.date, today)}" else "${s.name} is due ${rel(d.date, today)}", amt, "planned", "due:${s.id}:${d.date}")
            }
        }
        db.plan().budgetsOnce().forEach { b ->
            val st = repo.budgetStatus(b, today); val fired = db.plan().alerted(b.id, st.window.start).toSet()
            val hit = Budgets.crossed(st.usedBp, unpackList(b.alerts).mapNotNull { it.toIntOrNull() }, fired)
            hit.forEach { db.plan().add(BudgetAlert(b.id, st.window.start, it)) }
            hit.maxOrNull()?.let { t -> add("budget", if (t >= 100) "${b.name} budget is used up" else "${b.name} budget is $t% used", if (st.remaining >= 0) "${p.money.format(st.remaining, b.currency)} left for ${st.daysLeft} days." else "Over by ${p.money.format(-st.remaining, b.currency)}.", "budgets", "bud:${b.id}:${st.window.start}:$t") }
        }
        val pays = db.business().dealPayments().first().groupBy { it.dealId }
        db.business().deals().first().forEach { d ->
            val f = Creator.financials(d.agreed, pays[d.id].orEmpty().map { it.core() }); val st = Creator.effectiveStatus(d.status, f, d.dueDate, today); val due = d.dueDate ?: return@forEach
            if (Creator.receivable(st, f) == 0L) return@forEach; val amt = p.money.format(f.outstanding, d.currency)
            if (st == DealStatus.OVERDUE) add("deal", "${d.brand} payment is overdue", "$amt was due on ${p.date(due)}.", "deal/${d.id}", "deal-over:${d.id}:${today.toEpochDay() / 7}")
            else if (!due.isAfter(today.plusDays(3))) add("deal", "${d.brand} payment due ${rel(due, today)}", amt, "deal/${d.id}", "deal-due:${d.id}:$due")
        }
        db.plan().debts().first().forEach { d ->
            if (!d.remind) return@forEach; val first = d.firstDue ?: return@forEach
            val paid = db.plan().paymentsOf(d.id); if (repo.outstanding(d, paid) <= 0) return@forEach
            Recurrence(first, Freq.MONTHLY).nextOnOrAfter(today)?.takeIf { !it.isAfter(today.plusDays(2)) }?.let { add("debt", "${d.name} payment due ${rel(it, today)}", d.emi?.let { e -> p.money.format(e, d.currency) } ?: "Outstanding ${p.money.format(repo.outstanding(d, paid), d.currency)}", "debts", "debt:${d.id}:$it") }
        }
        db.accounts().all().filter { it.type == AccountType.CREDIT_CARD && it.dueDay != null && !it.archived }.forEach { a ->
            val bal = db.accounts().balance(a.id); if (bal >= 0) return@forEach
            Recurrence(java.time.YearMonth.from(today).let { it.atDay(minOf(a.dueDay!!, it.lengthOfMonth())) }.let { if (it.isBefore(today)) java.time.YearMonth.from(today).plusMonths(1).let { m -> m.atDay(minOf(a.dueDay!!, m.lengthOfMonth())) } else it }, Freq.MONTHLY).start.takeIf { !it.isAfter(today.plusDays(3)) }?.let { add("card", "${a.name} bill due ${rel(it, today)}", "${p.money.format(-bal, a.currency)} owed.", "account/${a.id}", "card:${a.id}:$it") }
        }
        db.tx().warranties().first().filter { it.warrantyUntil!! in DateRange(today, today.plusDays(14)) }.forEach { add("warranty", "Warranty ends ${rel(it.warrantyUntil!!, today)}", it.title, "tx/${it.id}", "war:${it.id}") }
        out.forEach { push(it) }
        return out
    }

    private fun rel(d: LocalDate, today: LocalDate) = when (val n = d.toEpochDay() - today.toEpochDay()) { 0L -> "today"; 1L -> "tomorrow"; else -> "in $n days" }

    private fun push(n: Notice) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("reminders", "Bills, budgets and payments", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(ctx, n.dedupe.hashCode(), Intent(ctx, MainActivity::class.java).putExtra("route", n.route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val public = NotificationCompat.Builder(ctx, "reminders").setSmallIcon(R.drawable.ic_stat).setContentTitle("Finora reminder").build()
        runCatching { NotificationManagerCompat.from(ctx).notify(n.dedupe.hashCode(), NotificationCompat.Builder(ctx, "reminders").setSmallIcon(R.drawable.ic_stat).setContentTitle(n.title).setContentText(n.body).setContentIntent(pi).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).build()) }
    }
}

@HiltWorker
class DailyWorker @AssistedInject constructor(@Assisted c: Context, @Assisted w: WorkerParameters, private val repo: LedgerRepo, private val alerts: Alerts, private val online: Online, private val backup: BackupManager, private val settings: SettingsStore) : CoroutineWorker(c, w) {
    override suspend fun doWork(): Result {
        val p = settings.now(); if (!p.onboarded) return Result.success()
        // Each job is independent: being offline must not stop bills from posting.
        val a = runCatching { repo.postAutomatic(LocalDate.now()); repo.purgeOldDeleted(); alerts.run() }
        if (p.autoRates) { runCatching { online.refreshRates() }; runCatching { online.refreshCrypto() } }
        if (p.backupFolder.isNotEmpty() && System.currentTimeMillis() - p.lastBackup > 20 * 3_600_000L) runCatching { backup.scheduled() }
        SummaryWidget.refresh(applicationContext)
        return if (a.isFailure && runAttemptCount < 3) Result.retry() else Result.success()
    }
    companion object {
        fun schedule(c: Context) = WorkManager.getInstance(c).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<DailyWorker>(12, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build())
    }
}

/** On-device text recognition with the model bundled in the app. Images never leave the phone. */
object Ocr {
    suspend fun read(ctx: Context, uri: android.net.Uri): String {
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return suspendCancellableCoroutine { k ->
                rec.process(InputImage.fromFilePath(ctx, uri)).addOnSuccessListener { t ->
                    // Rebuild rows by height so a label and its amount stay on one line.
                    val lines = t.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }.sortedBy { it.boundingBox!!.centerY() }
                    val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
                    lines.forEach { l -> val r = rows.lastOrNull(); if (r != null && kotlin.math.abs(r[0].boundingBox!!.centerY() - l.boundingBox!!.centerY()) < l.boundingBox!!.height() * 0.6) r += l else rows += mutableListOf(l) }
                    k.resume(rows.joinToString("\n") { r -> r.sortedBy { it.boundingBox!!.left }.joinToString("  ") { it.text } })
                }.addOnFailureListener { k.resumeWithException(it) }
            }
        } finally { rec.close() }
    }
}

/**
 * Off until the user turns it on in Android settings and picks apps here. Only text from picked apps is looked at,
 * nothing except a recognised payment is kept, and it waits in the inbox until confirmed.
 */
@AndroidEntryPoint
class PaymentListener : NotificationListenerService() {
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var db: FinoraDb
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onNotificationPosted(n: StatusBarNotification) {
        val pkg = n.packageName; if (pkg == packageName) return
        scope.launch {
            if (pkg !in settings.now().notifApps) return@launch
            val e = n.notification.extras; val text = listOf("android.title", "android.bigText", "android.text").mapNotNull { e.getCharSequence(it)?.toString() }.distinct().joinToString(". ")
            val t = NotificationParser.parse(text) ?: return@launch
            val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            db.catalog().add(InboxItem(0, app, t.type, t.amount, t.currency, t.merchant, LocalDate.now(), Importers.sha256("$pkg|${n.postTime / 60_000}|${t.amount}|${t.merchant}")))
        }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

class AddTile : TileService() {
    override fun onClick() {
        val i = Intent(this, MainActivity::class.java).putExtra("route", "add").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }
}

class SummaryWidget : AppWidgetProvider() {
    @EntryPoint @InstallIn(SingletonComponent::class) interface Deps { fun repo(): LedgerRepo; fun settings(): SettingsStore }

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { draw(c, m, ids) } finally { pending.finish() } }
    }
    companion object {
        suspend fun draw(c: Context, m: AppWidgetManager, ids: IntArray) {
            val e = EntryPointAccessors.fromApplication(c.applicationContext, Deps::class.java); val p = e.settings().now()
            val v = RemoteViews(c.packageName, R.layout.widget_summary)
            // A locked app never shows amounts on the home screen.
            val hidden = p.hideBalances || p.locked
            val s = if (p.onboarded) Reports.summary(e.repo().linesOnce(DateRange.month(LocalDate.now()))) else Summary(0, 0)
            v.setTextViewText(R.id.w_spent, if (hidden) "••••" else p.money.format(s.expense, p.base, trimZeros = true))
            v.setTextViewText(R.id.w_income, if (hidden) "" else "In " + p.money.compact(s.income, p.base))
            fun go(route: String, code: Int) = PendingIntent.getActivity(c, code, Intent(c, MainActivity::class.java).putExtra("route", route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_add, go("add", 11)); v.setOnClickPendingIntent(R.id.w_root, go("home", 12))
            ids.forEach { m.updateAppWidget(it, v) }
        }
        fun refresh(c: Context) { val m = AppWidgetManager.getInstance(c); val ids = m.getAppWidgetIds(ComponentName(c, SummaryWidget::class.java)); if (ids.isNotEmpty()) CoroutineScope(Dispatchers.IO).launch { draw(c, m, ids) } }
    }
}
