package com.namanbansal.forge.core.util

import android.content.Context
import com.namanbansal.forge.ForgeApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Where a rate came from, as shown to the user. */
object RateSource {
    const val MAIN = "open.er-api.com"
    const val BACKUP = "currency-api"
    const val ECB = "ECB"
}

/** Units of a currency per one US dollar, with who published it and when (yyyy-MM-dd). */
@Serializable
data class Rate(val perUsd: Double, val source: String, val date: String)

/** Rates keyed by ISO code (USD is always 1), fetched at [fetchedAt] (epoch ms; 0 = the snapshot shipped with the app). */
@Serializable
data class CurrencyRates(val rates: Map<String, Rate>, val fetchedAt: Long) {
    fun convert(amount: Double, from: String, to: String): Double? {
        val f = rates[from]?.perUsd ?: return null
        val t = rates[to]?.perUsd ?: return null
        if (f <= 0.0) return null
        return amount / f * t
    }
    val codes: List<String> get() = rates.keys.sorted()
}

class CurrencyException(message: String) : Exception(message)

object CurrencyParse {
    private val json = Json { ignoreUnknownKeys = true }

    private fun read(body: String, block: (JsonObject) -> Map<String, Rate>): Map<String, Rate> = try {
        val out = block(json.parseToJsonElement(body).jsonObject)
        if (out.isEmpty()) throw CurrencyException("The rates response was empty")
        out + ("USD" to (out["USD"] ?: out.values.first().copy(perUsd = 1.0)))
    } catch (e: CurrencyException) {
        throw e
    } catch (_: Exception) {
        throw CurrencyException("The rates response could not be read")
    }

    private fun JsonObject.rates(source: String, date: String): Map<String, Rate> = entries.mapNotNull { (k, v) ->
        val code = k.uppercase(Locale.US)
        val n = v.jsonPrimitive.doubleOrNull
        if (code.length == 3 && n != null && n > 0 && !n.isInfinite()) code to Rate(n, source, date) else null
    }.toMap()

    private fun day(epochMs: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(epochMs))

    /** open.er-api.com/v6/latest/USD */
    fun main(body: String): Map<String, Rate> = read(body) { o ->
        if (o["result"]?.jsonPrimitive?.content != "success") throw CurrencyException("The rates service refused the request")
        val at = o["time_last_update_unix"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        (o["rates"] as JsonObject).rates(RateSource.MAIN, day(at * 1000))
    }

    /** fawazahmed0 currency-api: `{"date":"2026-12-22","usd":{"aed":3.67,...}}` (also lists crypto, which is ignored). */
    fun backup(body: String): Map<String, Rate> = read(body) { o ->
        val date = o["date"]?.jsonPrimitive?.content.orEmpty()
        (o["usd"] as JsonObject).rates(RateSource.BACKUP, date).filterKeys { isIso(it) }
    }

    /** frankfurter.app (European Central Bank), asked with `from=USD`. */
    fun ecb(body: String): Map<String, Rate> = read(body) { o ->
        if (o["base"]?.jsonPrimitive?.content != "USD") throw CurrencyException("Unexpected base currency")
        val date = o["date"]?.jsonPrimitive?.content.orEmpty()
        (o["rates"] as JsonObject).rates(RateSource.ECB, date) + ("USD" to Rate(1.0, RateSource.ECB, date))
    }

    /** The snapshot in assets: `{"date":..,"source":..,"rates":{..}}`. */
    fun snapshot(body: String): CurrencyRates = CurrencyRates(
        read(body) { o -> (o["rates"] as JsonObject).rates(o["source"]!!.jsonPrimitive.content, o["date"]!!.jsonPrimitive.content) }, 0L,
    )

    private fun isIso(code: String): Boolean = try { java.util.Currency.getInstance(code); true } catch (_: Exception) { false }

    fun toCache(r: CurrencyRates): String = json.encodeToString(CurrencyRates.serializer(), r)
    fun fromCache(text: String): CurrencyRates? = try {
        json.decodeFromString(CurrencyRates.serializer(), text).takeIf { it.rates.isNotEmpty() }
    } catch (_: Exception) { null }
}

/** Result of [CurrencyRepository.load]. [offline] = the network failed and saved rates are shown instead. */
data class RatesResult(val rates: CurrencyRates, val offline: Boolean, val error: String? = null)

/**
 * open.er-api.com first; the currency-api on jsDelivr when that fails or lacks a currency we promise; the ECB only when both
 * are unreachable. Every rate remembers its own source and date. The cache (and, before the first connection, the snapshot
 * shipped in the APK) keeps the whole set usable offline.
 */
class CurrencyRepository(
    private val cacheFile: File,
    private val fetch: suspend (url: String) -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = 6 * 3600_000L,
    private val snapshot: () -> String? = { null },
) {
    /** What is on this phone right now (cache over snapshot), without touching the network. */
    fun saved(): CurrencyRates? {
        val cached = try { if (cacheFile.exists()) CurrencyParse.fromCache(cacheFile.readText()) else null } catch (_: Exception) { null }
        val shipped = try { snapshot()?.let(CurrencyParse::snapshot) } catch (_: Exception) { null }
        return when {
            cached == null -> shipped
            shipped == null -> cached
            else -> CurrencyRates(shipped.rates + cached.rates, cached.fetchedAt)
        }
    }

    suspend fun load(forceRefresh: Boolean = false): RatesResult {
        val saved = saved()
        val now = clock()
        if (!forceRefresh && saved != null && saved.fetchedAt > 0 && now - saved.fetchedAt in 0 until maxAgeMs) return RatesResult(saved, offline = false)
        var failure: String? = null
        suspend fun attempt(url: String, parse: (String) -> Map<String, Rate>): Map<String, Rate> = try {
            parse(fetch(url))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "No connection"
            emptyMap()
        }
        var fresh = attempt(MAIN_URL, CurrencyParse::main)
        if (CurrencyInfo.required.any { it !in fresh }) fresh = attempt(BACKUP_URL, CurrencyParse::backup) + fresh
        if (fresh.isEmpty()) fresh = attempt(ECB_URL, CurrencyParse::ecb)
        if (fresh.isEmpty()) {
            if (saved != null) return RatesResult(saved, offline = true, error = failure)
            throw CurrencyException("No internet connection and no saved rates yet. Connect once to download them.")
        }
        val merged = CurrencyRates(saved?.rates.orEmpty() + fresh, now)
        write(merged)
        return RatesResult(merged, offline = false)
    }

    private fun write(r: CurrencyRates) {
        try {
            cacheFile.parentFile?.mkdirs()
            val tmp = File(cacheFile.path + ".tmp")
            tmp.writeText(CurrencyParse.toCache(r))
            if (!tmp.renameTo(cacheFile)) { cacheFile.writeText(tmp.readText()); tmp.delete() }
        } catch (_: Exception) { /* the cache is a convenience */ }
    }

    companion object {
        const val MAIN_URL = "https://open.er-api.com/v6/latest/USD"
        const val BACKUP_URL = "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.json"
        const val ECB_URL = "https://api.frankfurter.app/latest?from=USD"
        const val SNAPSHOT_ASSET = "fx-snapshot.json"

        fun create(context: Context): CurrencyRepository {
            val app = context.applicationContext
            return CurrencyRepository(
                File(app.filesDir, "currency_rates_v2.json"),
                { url ->
                    withContext(Dispatchers.IO) {
                        ForgeApp.from(app).http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                            if (!r.isSuccessful) throw IOException("The rates service answered ${r.code}")
                            r.body?.string() ?: throw IOException("Empty answer from the rates service")
                        }
                    }
                },
                snapshot = { app.assets.open(SNAPSHOT_ASSET).bufferedReader().use { it.readText() } },
            )
        }

        /** "Today 09:00", "Yesterday 18:10", "12 Dec"; the snapshot says when it was built. */
        fun asOf(rates: CurrencyRates, now: Long): String {
            if (rates.fetchedAt <= 0) return "Built-in rates of ${rates.rates.values.maxOfOrNull { it.date } ?: "an earlier date"}"
            val then = Calendar.getInstance().apply { timeInMillis = rates.fetchedAt }
            val today = Calendar.getInstance().apply { timeInMillis = now }
            fun sameDay(a: Calendar, b: Calendar) = a[Calendar.YEAR] == b[Calendar.YEAR] && a[Calendar.DAY_OF_YEAR] == b[Calendar.DAY_OF_YEAR]
            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(rates.fetchedAt))
            if (sameDay(then, today)) return "Today $time"
            today.add(Calendar.DAY_OF_YEAR, -1)
            if (sameDay(then, today)) return "Yesterday $time"
            return SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(rates.fetchedAt))
        }
    }
}

object CurrencyInfo {
    private class Meta(val name: String, val places: String, val words: List<String> = emptyList())

    /** "Popular from India": where Indians fly (IndiGo's international network) plus the everyday majors. */
    private val meta: Map<String, Meta> = linkedMapOf(
        "INR" to Meta("Indian rupee", "India, Delhi, Mumbai, Bengaluru", listOf("rupee", "rupees", "rs", "₹")),
        "AED" to Meta("UAE dirham", "Dubai, Abu Dhabi, Sharjah", listOf("dirham", "dirhams")),
        "SGD" to Meta("Singapore dollar", "Singapore"),
        "QAR" to Meta("Qatari riyal", "Doha"),
        "SAR" to Meta("Saudi riyal", "Jeddah, Riyadh, Dammam", listOf("riyal", "riyals")),
        "THB" to Meta("Thai baht", "Bangkok, Phuket, Krabi", listOf("baht")),
        "VND" to Meta("Vietnamese dong", "Hanoi, Ho Chi Minh City", listOf("dong")),
        "NPR" to Meta("Nepalese rupee", "Kathmandu"),
        "LKR" to Meta("Sri Lankan rupee", "Colombo, Jaffna"),
        "MVR" to Meta("Maldivian rufiyaa", "Malé, Maldives", listOf("rufiyaa")),
        "BDT" to Meta("Bangladeshi taka", "Dhaka, Chittagong", listOf("taka")),
        "MYR" to Meta("Malaysian ringgit", "Kuala Lumpur, Penang, Langkawi", listOf("ringgit")),
        "IDR" to Meta("Indonesian rupiah", "Jakarta, Bali", listOf("rupiah")),
        "HKD" to Meta("Hong Kong dollar", "Hong Kong"),
        "CNY" to Meta("Chinese yuan", "Guangzhou, China", listOf("yuan", "rmb")),
        "OMR" to Meta("Omani rial", "Muscat, Oman", listOf("rial")),
        "KWD" to Meta("Kuwaiti dinar", "Kuwait City", listOf("dinar")),
        "BHD" to Meta("Bahraini dinar", "Bahrain"),
        "GBP" to Meta("British pound", "London, Manchester", listOf("pound", "pounds", "£")),
        "EUR" to Meta("Euro", "Europe, Amsterdam, Athens", listOf("euros", "€")),
        "DKK" to Meta("Danish krone", "Copenhagen", listOf("krone", "kroner")),
        "USD" to Meta("US dollar", "United States, New York", listOf("dollar", "dollars", "$", "bucks")),
        "TRY" to Meta("Turkish lira", "Istanbul", listOf("lira")),
        "GEL" to Meta("Georgian lari", "Tbilisi", listOf("lari")),
        "AZN" to Meta("Azerbaijani manat", "Baku", listOf("manat")),
        "UZS" to Meta("Uzbekistani som", "Tashkent", listOf("som")),
        "KZT" to Meta("Kazakhstani tenge", "Almaty", listOf("tenge")),
        "KGS" to Meta("Kyrgyzstani som", "Bishkek"),
        "KES" to Meta("Kenyan shilling", "Nairobi", listOf("shilling")),
        "TZS" to Meta("Tanzanian shilling", "Zanzibar, Dar es Salaam"),
        "EGP" to Meta("Egyptian pound", "Cairo"),
    )

    /** Currencies the app must always offer. */
    val required: List<String> = meta.keys.toList()
    val popular: List<String> = required.filter { it != "INR" }

    fun name(code: String): String = meta[code]?.name ?: try { java.util.Currency.getInstance(code).getDisplayName(Locale.ENGLISH) } catch (_: Exception) { code }
    fun places(code: String): String = meta[code]?.places.orEmpty()

    fun symbol(code: String): String = when (code) {
        "INR" -> "₹"; "USD" -> "$"; "EUR" -> "€"; "GBP" -> "£"; "JPY" -> "¥"
        else -> "$code "
    }

    fun matches(code: String, query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || code.contains(q, ignoreCase = true) || name(code).contains(q, ignoreCase = true) || places(code).contains(q, ignoreCase = true)
    }

    /** "usd", "dollars", "₹", "dirham" -> ISO code, for typed questions; null if it is not a currency word. */
    fun fromWord(word: String): String? {
        val w = word.trim().lowercase(Locale.US)
        if (w.length == 3 && w.uppercase(Locale.US) in ALL_CODES) return w.uppercase(Locale.US)
        return meta.entries.firstOrNull { w in it.value.words }?.key
    }

    private val ALL_CODES: Set<String> by lazy { java.util.Currency.getAvailableCurrencies().map { it.currencyCode }.toSet() + required }

    private fun decimals(code: String) = when (code) { "KWD", "BHD", "OMR" -> 3; else -> 2 }

    /** Grouped the way the currency is read (lakhs for rupees), with the usual number of decimals. */
    fun format(value: Double, code: String, forceDecimals: Boolean = true): String {
        val d = if (!forceDecimals || kotlin.math.abs(value) >= 1_000_000) 0 else decimals(code)
        val text = java.math.BigDecimal.valueOf(value).setScale(d, java.math.RoundingMode.HALF_UP).toPlainString()
        val whole = text.substringBefore('.').removePrefix("-")
        val grouped = group(whole, code == "INR")
        return (if (text.startsWith("-")) "-" else "") + grouped + if (d > 0) "." + text.substringAfter('.') else ""
    }

    /** Digit grouping: 1,234,567 or (Indian) 12,34,567. */
    fun group(digits: String, indian: Boolean): String {
        if (digits.length <= 3) return digits
        val tail = digits.takeLast(3)
        val head = digits.dropLast(3)
        val size = if (indian) 2 else 3
        return head.reversed().chunked(size).joinToString(",").reversed() + "," + tail
    }
}

/** The currency keypad's editing rules, kept pure so they can be tested. */
object AmountPad {
    const val BACKSPACE = "⌫"
    fun press(current: String, key: String): String = when {
        key == BACKSPACE -> current.dropLast(1)
        key == "." -> if ('.' in current) current else current.ifEmpty { "0" } + "."
        key.length != 1 || !key[0].isDigit() -> current
        current == "0" -> key
        current.substringBefore('.').length >= 12 && '.' !in current -> current
        '.' in current && current.substringAfter('.').length >= 3 -> current
        else -> current + key
    }

    /** What the active row shows while typing: grouped, keeping a trailing "." or zeros exactly as typed. */
    fun display(typed: String, code: String): String {
        if (typed.isEmpty()) return "0"
        val whole = typed.substringBefore('.')
        return CurrencyInfo.group(whole, code == "INR") + if ('.' in typed) "." + typed.substringAfter('.') else ""
    }
}
