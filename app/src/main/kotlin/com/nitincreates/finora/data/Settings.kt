package com.nitincreates.finora.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.nitincreates.finora.core.Grouping
import com.nitincreates.finora.core.MoneyFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

enum class ThemeMode(val label: String) { SYSTEM("System"), DARK("Dark"), LIGHT("Light") }
enum class Accent(val label: String) { EMERALD("Emerald"), COBALT("Cobalt"), AMBER("Amber"), ROSE("Rose") }

data class Prefs(
    val onboarded: Boolean = false,
    val base: String = "NPR",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Accent = Accent.EMERALD,
    val grouping: Grouping = Grouping.INDIAN,
    val datePattern: String = "d MMM yyyy",
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
    val fyStart: Int = 1,
    val hideBalances: Boolean = false,
    val blockScreenshots: Boolean = false,
    val pin: String = "",
    val biometric: Boolean = false,
    val lockAfterSec: Int = 30,
    val autoRates: Boolean = true,
    val ratesAt: Long = 0,
    val notifApps: Set<String> = emptySet(),
    val backupFolder: String = "",
    val backupSecret: String = "",
    val lastBackup: Long = 0,
    val alerts: Boolean = true,
    val bizName: String = "",
    val bizAddress: String = "",
    val bizEmail: String = "",
    val bizPayment: String = "",
    val invoicePrefix: String = "INV",
) {
    val locked get() = pin.isNotEmpty()
    val money by lazy { MoneyFormatter(grouping) }
    fun date(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(datePattern, Locale.getDefault()))
}

class SettingsStore(private val store: DataStore<Preferences>) {
    private object K {
        val onboarded = booleanPreferencesKey("onboarded"); val base = stringPreferencesKey("base"); val theme = stringPreferencesKey("theme"); val accent = stringPreferencesKey("accent")
        val grouping = stringPreferencesKey("grouping"); val date = stringPreferencesKey("date"); val week = stringPreferencesKey("week"); val fy = intPreferencesKey("fy")
        val hide = booleanPreferencesKey("hide"); val shots = booleanPreferencesKey("shots"); val pin = stringPreferencesKey("pin"); val bio = booleanPreferencesKey("bio"); val lockSec = intPreferencesKey("lockSec")
        val autoRates = booleanPreferencesKey("autoRates"); val ratesAt = longPreferencesKey("ratesAt"); val notif = stringSetPreferencesKey("notif")
        val folder = stringPreferencesKey("folder"); val secret = stringPreferencesKey("secret"); val lastBackup = longPreferencesKey("lastBackup"); val alerts = booleanPreferencesKey("alerts")
        val bn = stringPreferencesKey("bn"); val ba = stringPreferencesKey("ba"); val be = stringPreferencesKey("be"); val bp = stringPreferencesKey("bp"); val ip = stringPreferencesKey("ip")
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(k: Preferences.Key<String>, d: E): E = this[k]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: d

    val flow: Flow<Prefs> = store.data.map(::read)
    private fun read(p: Preferences): Prefs {
        val d = Prefs()
        return Prefs(
            p[K.onboarded] ?: false, p[K.base] ?: d.base, p.enum(K.theme, d.theme), p.enum(K.accent, d.accent), p.enum(K.grouping, d.grouping), p[K.date] ?: d.datePattern,
            p.enum(K.week, d.weekStart), p[K.fy] ?: 1, p[K.hide] ?: false, p[K.shots] ?: false, p[K.pin] ?: "", p[K.bio] ?: false, p[K.lockSec] ?: 30, p[K.autoRates] ?: true,
            p[K.ratesAt] ?: 0, p[K.notif] ?: emptySet(), p[K.folder] ?: "", p[K.secret] ?: "", p[K.lastBackup] ?: 0, p[K.alerts] ?: true,
            p[K.bn] ?: "", p[K.ba] ?: "", p[K.be] ?: "", p[K.bp] ?: "", p[K.ip] ?: "INV",
        )
    }
    suspend fun now() = flow.first()

    suspend fun update(f: (Prefs) -> Prefs) {
        store.edit { p ->
            val n = f(read(p))
            p[K.onboarded] = n.onboarded; p[K.base] = n.base; p[K.theme] = n.theme.name; p[K.accent] = n.accent.name; p[K.grouping] = n.grouping.name; p[K.date] = n.datePattern
            p[K.week] = n.weekStart.name; p[K.fy] = n.fyStart; p[K.hide] = n.hideBalances; p[K.shots] = n.blockScreenshots; p[K.pin] = n.pin; p[K.bio] = n.biometric; p[K.lockSec] = n.lockAfterSec
            p[K.autoRates] = n.autoRates; p[K.ratesAt] = n.ratesAt; p[K.notif] = n.notifApps; p[K.folder] = n.backupFolder; p[K.secret] = n.backupSecret; p[K.lastBackup] = n.lastBackup; p[K.alerts] = n.alerts
            p[K.bn] = n.bizName; p[K.ba] = n.bizAddress; p[K.be] = n.bizEmail; p[K.bp] = n.bizPayment; p[K.ip] = n.invoicePrefix
        }
    }
}

/** PIN is stored only as a salted PBKDF2 hash. */
object Pin {
    private fun derive(pin: String, salt: ByteArray): ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded
    private fun enc(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun dec(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    fun hash(pin: String): String { require(pin.length in 4..8 && pin.all(Char::isDigit)) { "Use 4 to 8 digits" }; val s = ByteArray(16).also { SecureRandom().nextBytes(it) }; return enc(s) + ":" + enc(derive(pin, s)) }
    fun check(pin: String, stored: String): Boolean = runCatching { MessageDigest.isEqual(derive(pin, dec(stored.substringBefore(':'))), dec(stored.substringAfter(':'))) }.getOrDefault(false)
}

/** Wraps secrets with a non-exportable AES key held by the Android Keystore. */
object Vault {
    private const val ALIAS = "finora_master"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    fun seal(plain: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key()); byteArrayOf(iv.size.toByte()) + iv + doFinal(plain) }
    fun open(data: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { val n = data[0].toInt(); init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 1, n)); doFinal(data, 1 + n, data.size - 1 - n) }
    fun sealText(s: String): String = Base64.encodeToString(seal(s.toByteArray()), Base64.NO_WRAP)
    fun openText(s: String): String = String(open(Base64.decode(s, Base64.NO_WRAP)))

    /** Random 256-bit database key, created once and stored only in wrapped form. */
    fun databaseKey(ctx: Context): ByteArray {
        val sp = ctx.getSharedPreferences("vault", Context.MODE_PRIVATE)
        sp.getString("db", null)?.let { return open(Base64.decode(it, Base64.NO_WRAP)) }
        val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
        check(sp.edit().putString("db", Base64.encodeToString(seal(k), Base64.NO_WRAP)).commit()) { "Could not save the database key" }
        return k
    }
}
