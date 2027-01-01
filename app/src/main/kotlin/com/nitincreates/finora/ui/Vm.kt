package com.nitincreates.finora.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import com.nitincreates.finora.services.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

data class Message(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null)

/** Shared app state and the one path for changes: every write reports success or a plain-language error. */
@HiltViewModel
class FinoraVm @Inject constructor(
    val repo: LedgerRepo, val settings: SettingsStore, val files: AttachmentStore, val backup: BackupManager, val online: Online, val exporter: Exporter, val alerts: Alerts,
) : ViewModel() {
    val db get() = repo.db
    val prefs: StateFlow<Prefs?> = settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val accounts = repo.accounts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = repo.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val fx = repo.fx.stateIn(viewModelScope, SharingStarted.Eagerly, FxTable(emptyList()))
    val worth = repo.worth.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 8); val messages = _messages.asSharedFlow()
    val go = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private var after: Job? = null
    /** Filled by the assistant, inbox and templates; the entry screen shows it for confirmation. */
    val pendingDraft = MutableStateFlow<TxDraft?>(null)
    var lastAccount: Long? = null

    fun say(text: String, action: String? = null, f: (() -> Unit)? = null) { _messages.tryEmit(Message(text, action, f)) }

    fun act(ok: String? = null, done: () -> Unit = {}, block: suspend () -> Unit): Job = viewModelScope.launch {
        try { block(); if (ok != null) say(ok); done(); settle() } catch (e: CancellationException) { throw e } catch (e: NeedRate) { say(e.message!!, "Add rate") { go.tryEmit("converter") } }
        catch (e: UserError) { say(e.message!!) } catch (e: BackupException) { say(e.message!!) } catch (e: IllegalArgumentException) { say(e.message ?: "Check what you entered.") }
        catch (e: ArithmeticException) { say("That number is too large.") } catch (e: Exception) { say("Something went wrong and nothing was changed.") }
    }
    /** Budget and bill checks run once shortly after a burst of edits. */
    private fun settle() { after?.cancel(); after = viewModelScope.launch { delay(1200); runCatching { alerts.run() } } }

    fun delete(ids: List<Long>, done: () -> Unit = {}) = act(done = done) { val t = repo.delete(ids); say(if (ids.size == 1) "Transaction deleted" else "${ids.size} transactions deleted", "Undo") { act("Restored") { repo.undo(t) } } }
    fun startup() = viewModelScope.launch { val p = settings.now(); if (p.onboarded) { val n = runCatching { repo.postAutomatic(LocalDate.now()) }.getOrDefault(0); if (n > 0) say(if (n == 1) "1 planned payment was posted" else "$n planned payments were posted"); runCatching { alerts.run() }; if (p.autoRates && System.currentTimeMillis() - p.ratesAt > 12 * 3_600_000L) runCatching { online.refreshRates() } } }

    /** Converts for display only. Null when no rate is known, so callers can say so instead of showing a wrong total. */
    fun toBase(minor: Long, currency: String, on: LocalDate = LocalDate.now()): Long? { val b = prefs.value?.base ?: return null; if (minor == 0L) return 0; return fx.value.rate(currency, b, on)?.let { MoneyMath.convert(minor, currency, b, it) } }
}

val LocalVm = staticCompositionLocalOf<FinoraVm> { error("No view model") }
val LocalGo = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable fun <T> Flow<T>.asState(initial: T): State<T> = collectAsStateWithLifecycle(initial)
@Composable fun <T> StateFlow<T>.asState(): State<T> = collectAsStateWithLifecycle()

fun Context.shareFile(f: File, mime: String, view: Boolean = false) {
    val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
    val i = if (view) Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime) else Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); i.clipData = android.content.ClipData.newRawUri("", uri)
    startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
