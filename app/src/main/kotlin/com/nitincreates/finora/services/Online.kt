package com.nitincreates.finora.services

import com.nitincreates.finora.core.*
import com.nitincreates.finora.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/** Both sources are public, need no account, and receive no personal data: only currency codes or coin names. */
@Singleton
class Online @Inject constructor(private val http: OkHttpClient, private val db: FinoraDb, private val settings: SettingsStore, private val repo: LedgerRepo) {

    private suspend fun get(url: String): JsonObject = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                if (!r.isSuccessful) throw UserError(if (r.code == 429) "The rate service is busy. Try again in a minute." else "The service answered with error ${r.code}.")
                Json.parseToJsonElement(r.body!!.string()).jsonObject
            }
        } catch (e: IOException) { throw UserError("You're offline. Saved rates are still used.") }
    }

    fun parseRates(j: JsonObject): List<RateRow> {
        if (j["result"]?.jsonPrimitive?.content != "success") throw UserError("The rate service returned no data.")
        val base = j.getValue("base_code").jsonPrimitive.content
        val date = Instant.ofEpochSecond(j.getValue("time_last_update_unix").jsonPrimitive.long).atZone(ZoneOffset.UTC).toLocalDate()
        return j.getValue("rates").jsonObject.mapNotNull { (q, v) -> v.jsonPrimitive.content.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && q != base }?.let { RateRow(base, q, date, it, false, SOURCE) } }
    }

    suspend fun refreshRates(): Int { val r = parseRates(get("https://open.er-api.com/v6/latest/${FxTable.PIVOT}")); db.business().save(r); settings.update { it.copy(ratesAt = System.currentTimeMillis()) }; return r.size }

    suspend fun setManual(from: String, to: String, rate: BigDecimal, date: LocalDate = LocalDate.now()) { if (rate.signum() <= 0) throw UserError("The rate must be greater than zero."); db.business().save(listOf(RateRow(from, to, date, rate, true, "You"))) }

    /** Live prices for holdings that have a CoinGecko id. Other assets are priced by hand. */
    suspend fun refreshCrypto(): Int {
        val h = db.business().holdingsOnce().filter { it.asset == AssetClass.CRYPTO && it.coinId.matches(Regex("[a-z0-9-]+")) }; if (h.isEmpty()) return 0
        val j = get("https://api.coingecko.com/api/v3/simple/price?ids=${h.map { it.coinId }.distinct().joinToString(",")}&vs_currencies=${h.map { it.currency.lowercase() }.distinct().joinToString(",")}")
        var n = 0
        h.forEach { x -> j[x.coinId]?.jsonObject?.get(x.currency.lowercase())?.jsonPrimitive?.content?.toBigDecimalOrNull()?.let { repo.setPrice(x, it, "CoinGecko", LocalDate.now()); n++ } }
        return n
    }
    companion object { const val SOURCE = "ExchangeRate-API" }
}
