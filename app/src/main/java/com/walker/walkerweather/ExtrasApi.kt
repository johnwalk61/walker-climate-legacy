package com.walker.walkerweather

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sqrt

/** One day of (archive) history, metric. Normal high is the 10-year ERA5
 *  mean for that day-of-year when available. */
data class HistoryDay(
    val epochSec: Long,
    val highC: Double,
    val lowC: Double?,
    val precipMm: Double?,
    val normalHighC: Double?
)

data class RiverData(val todayM3s: Double, val peakM3s: Double, val peakEpochSec: Long)

/** Everything the Insights card shows after one round of free Open-Meteo
 *  calls: 30 days of history with normals, today's normal, ensemble
 *  forecast confidence, and nearby river discharge (when meaningful). */
data class InsightsData(
    val history: List<HistoryDay>,
    val normalTodayC: Double?,
    val confidence: String?,
    val river: RiverData?
)

/** Archive/ensemble/flood extras (Sameera-Overcast-style insights), all
 *  key-free Open-Meteo services, cached in plain prefs per location. */
object ExtrasApi {
    private const val PREFS = "walker_weather_extras"

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "WalkerClimate Android (github.com/johnwalk61)")
        }
        val code = conn.responseCode
        if (code !in 200..299) throw IOException("Extras API returned $code")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun cacheKey(lat: Double, lon: Double) =
        "%.2f,%.2f".format(java.util.Locale.US, lat, lon)

    private fun cachedJson(context: Context, key: String, maxAgeMs: Long): JSONObject? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = prefs.getLong("${key}_at", 0L)
        if (System.currentTimeMillis() - at > maxAgeMs) return null
        val text = prefs.getString(key, null) ?: return null
        return runCatching { JSONObject(text) }.getOrNull()
    }

    private fun putCache(context: Context, key: String, obj: JSONObject) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key, obj.toString())
            .putLong("${key}_at", System.currentTimeMillis())
            .apply()
    }

    private fun epochOf(date: LocalDate): Long =
        date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()

    /** 10-year mean daily high per day-of-year from ERA5 archive, smoothed
     *  over a ±7-day window. Map keys are day-of-year (1..366). */
    fun fetchNormals(context: Context, lat: Double, lon: Double): Map<Int, Double>? {
        val key = "normals_${cacheKey(lat, lon)}"
        cachedJson(context, key, 24 * 3600_000L)?.let { obj ->
            val map = mutableMapOf<Int, Double>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                obj.optDouble(k, Double.NaN).takeIf { !it.isNaN() }?.let { map[k.toInt()] = it }
            }
            if (map.isNotEmpty()) return map
        }
        val today = LocalDate.now()
        val start = today.minusYears(10)
        val end = today.minusDays(14)
        val fmt = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE
        val url = "https://archive-api.open-meteo.com/v1/archive?latitude=$lat&longitude=$lon" +
            "&start_date=${fmt.format(start)}&end_date=${fmt.format(end)}" +
            "&daily=temperature_2m_max&timezone=auto"
        val daily = JSONObject(httpGet(url)).optJSONObject("daily") ?: return null
        val times = daily.optJSONArray("time") ?: return null
        val highs = daily.optJSONArray("temperature_2m_max") ?: return null
        val byDoy = mutableMapOf<Int, MutableList<Double>>()
        for (i in 0 until minOf(times.length(), highs.length())) {
            if (highs.isNull(i)) continue
            val date = runCatching { LocalDate.parse(times.optString(i)) }.getOrNull() ?: continue
            byDoy.getOrPut(date.dayOfYear) { mutableListOf() }.add(highs.optDouble(i))
        }
        if (byDoy.values.sumOf { it.size } < 365) return null
        fun doyDist(a: Int, b: Int): Int {
            val d = kotlin.math.abs(a - b)
            return minOf(d, 366 - d)
        }
        val normals = mutableMapOf<Int, Double>()
        for (doy in 1..366) {
            val vals = mutableListOf<Double>()
            for ((d, list) in byDoy) {
                if (doyDist(d, doy) <= 7) vals.addAll(list)
            }
            if (vals.size >= 10) normals[doy] = vals.average()
        }
        if (normals.isEmpty()) return null
        val obj = JSONObject()
        normals.forEach { (k, v) -> obj.put(k.toString(), v) }
        putCache(context, key, obj)
        return normals
    }

    /** Past 30 days (+ today) of high/low/precipitation from the forecast
     *  API's past_days window, with normals overlaid when available. */
    fun fetchHistory(context: Context, lat: Double, lon: Double, normals: Map<Int, Double>?): List<HistoryDay> {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum" +
            "&past_days=30&forecast_days=1&timezone=auto"
        val daily = JSONObject(httpGet(url)).optJSONObject("daily") ?: return emptyList()
        val times = daily.optJSONArray("time") ?: return emptyList()
        val highs = daily.optJSONArray("temperature_2m_max") ?: return emptyList()
        val lows = daily.optJSONArray("temperature_2m_min")
        val precs = daily.optJSONArray("precipitation_sum")
        fun arrD(arr: JSONArray?, i: Int): Double? =
            if (arr == null || i >= arr.length() || arr.isNull(i)) null else arr.optDouble(i).takeIf { !it.isNaN() }
        val out = mutableListOf<HistoryDay>()
        for (i in 0 until minOf(times.length(), highs.length())) {
            val high = arrD(highs, i) ?: continue
            val date = runCatching { LocalDate.parse(times.optString(i)) }.getOrNull() ?: continue
            out += HistoryDay(
                epochSec = epochOf(date),
                highC = high,
                lowC = arrD(lows, i),
                precipMm = arrD(precs, i),
                normalHighC = normals?.get(date.dayOfYear)
            )
        }
        return out.sortedBy { it.epochSec }
    }

    /** Ensemble-spread confidence for tomorrow's high: ICON ensemble member
     *  spread (population SD of temperature_2m_max at index 1). */
    fun fetchConfidence(context: Context, lat: Double, lon: Double): String? {
        val key = "confidence_${cacheKey(lat, lon)}"
        cachedJson(context, key, 3 * 3600_000L)?.let { obj ->
            if (obj.has("v")) return obj.optString("v").takeIf { it.isNotBlank() }
        }
        val result = runCatching {
            val url = "https://ensemble-api.open-meteo.com/v1/ensemble?latitude=$lat&longitude=$lon" +
                "&models=icon_seamless&daily=temperature_2m_max&forecast_days=3"
            val daily = JSONObject(httpGet(url)).optJSONObject("daily") ?: return@runCatching null
            val members = mutableListOf<Double>()
            val keys = daily.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (!k.startsWith("temperature_2m_max")) continue
                val arr = daily.optJSONArray(k) ?: continue
                if (arr.length() > 1 && !arr.isNull(1)) {
                    arr.optDouble(1).takeIf { !it.isNaN() }?.let { members += it }
                }
            }
            if (members.size < 5) return@runCatching null
            val mean = members.average()
            val sd = sqrt(members.sumOf { (it - mean) * (it - mean) } / members.size)
            when {
                sd < 1.5 -> "High"
                sd < 3.0 -> "Medium"
                else -> "Low"
            }
        }.getOrNull()
        putCache(context, key, JSONObject().put("v", result ?: ""))
        return result
    }

    /** Nearby river discharge (GloFAS via Open-Meteo flood API); null when
     *  the grid cell is a ditch (peak < 10 m³/s) so the card stays noise-free. */
    fun fetchRiver(context: Context, lat: Double, lon: Double): RiverData? {
        val key = "river_${cacheKey(lat, lon)}"
        cachedJson(context, key, 6 * 3600_000L)?.let { obj ->
            val today = obj.optDouble("today", Double.NaN)
            val peak = obj.optDouble("peak", Double.NaN)
            val at = obj.optLong("atEpoch", 0L)
            if (!today.isNaN() && !peak.isNaN() && at > 0) return RiverData(today, peak, at)
            if (obj.has("none")) return null
        }
        val result = runCatching {
            val url = "https://flood-api.open-meteo.com/v1/flood?latitude=$lat&longitude=$lon" +
                "&daily=river_discharge&forecast_days=7&timeformat=unixtime"
            val daily = JSONObject(httpGet(url)).optJSONObject("daily") ?: return@runCatching null
            val times = daily.optJSONArray("time") ?: return@runCatching null
            val vals = daily.optJSONArray("river_discharge") ?: return@runCatching null
            val points = mutableListOf<Pair<Long, Double>>()
            for (i in 0 until minOf(times.length(), vals.length())) {
                if (vals.isNull(i)) continue
                points += times.optLong(i) to vals.optDouble(i)
            }
            if (points.isEmpty() || vals.isNull(0)) return@runCatching null
            val peak = points.maxByOrNull { it.second } ?: return@runCatching null
            if (peak.second < 10.0) return@runCatching null
            RiverData(todayM3s = points.first().second, peakM3s = peak.second, peakEpochSec = peak.first)
        }.getOrNull()
        val obj = JSONObject()
        if (result != null) {
            obj.put("today", result.todayM3s).put("peak", result.peakM3s).put("atEpoch", result.peakEpochSec)
        } else {
            obj.put("none", true)
        }
        putCache(context, key, obj)
        return result
    }

    /** All insights for a place, fetched on the caller's (IO) thread. */
    fun fetchAll(context: Context, lat: Double, lon: Double): InsightsData {
        val normals = runCatching { fetchNormals(context, lat, lon) }.getOrNull()
        val history = runCatching { fetchHistory(context, lat, lon, normals) }.getOrDefault(emptyList())
        val normalToday = normals?.get(LocalDate.now().dayOfYear)
        val confidence = runCatching { fetchConfidence(context, lat, lon) }.getOrNull()
        val river = runCatching { fetchRiver(context, lat, lon) }.getOrNull()
        return InsightsData(
            history = history.takeIf { it.size >= 7 } ?: emptyList(),
            normalTodayC = normalToday,
            confidence = confidence,
            river = river
        )
    }
}
