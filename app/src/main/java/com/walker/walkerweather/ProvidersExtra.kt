package com.walker.walkerweather

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shared helpers for the extra forecast providers. Each upstream response
 *  is normalized into the Pirate-shaped JSON Climate's parser already
 *  understands (currently/hourly.data/daily.data/alerts), with values in
 *  display units exactly as Pirate would return them for the preset:
 *  temps °C/°F, wind mph|km/h|m/s by preset, pressure hPa, precip mm|in,
 *  visibility km|mi, humidity/precipProbability/cloudCover as fractions. */
internal object Norm {
    fun httpGet(url: String, headers: Map<String, String> = emptyMap(), postBody: String? = null): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = if (postBody != null) "POST" else "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "WalkerClimate Android (github.com/johnwalk61)")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (postBody != null) {
                doOutput = true
                outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
            }
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val body = runCatching { conn.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
            val snippet = body.replace(Regex("\\s+"), " ").trim().take(160).ifBlank { "no response body" }
            throw IOException("Provider API returned $code: $snippet")
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    fun JSONObject.d(key: String): Double? =
        if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    fun JSONArray.dAt(i: Int): Double? =
        if (i < 0 || i >= length() || isNull(i)) null else opt(i)?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    fun JSONArray.sAt(i: Int): String = if (i < 0 || i >= length() || isNull(i)) "" else optString(i)

    fun parseInstant(iso: String): Long = runCatching { Instant.parse(iso).epochSecond }
        .getOrElse { runCatching { OffsetDateTime.parse(iso).toEpochSecond() }.getOrDefault(0L) }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** Condition bucket -> Climate icon string (day/night variants for clear/partly). */
    fun iconFor(cond: String, isDay: Boolean): String = when (cond) {
        "clear" -> if (isDay) "clear-day" else "clear-night"
        "partly" -> if (isDay) "partly-cloudy-day" else "partly-cloudy-night"
        "cloudy" -> "cloudy"
        "fog" -> "fog"
        "drizzle" -> "drizzle"
        "rain", "heavyrain" -> "rain"
        "sleet" -> "sleet"
        "snow" -> "snow"
        "hail" -> "hail"
        "thunder" -> "thunderstorm"
        else -> "cloudy"
    }

    fun labelFor(cond: String): String = when (cond) {
        "clear" -> "Clear"
        "partly" -> "Partly cloudy"
        "cloudy" -> "Cloudy"
        "fog" -> "Fog"
        "drizzle" -> "Drizzle"
        "rain" -> "Rain"
        "heavyrain" -> "Heavy rain"
        "sleet" -> "Sleet"
        "snow" -> "Snow"
        "hail" -> "Hail"
        "thunder" -> "Thunderstorm"
        else -> "Unknown"
    }
}


/** Top-level copies of the Norm JSON helpers (object-member extensions are
 *  not in scope at call sites outside Norm). */
internal fun JSONObject.d(key: String): Double? =
    if (isNull(key)) null else opt(key)?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun JSONArray.dAt(i: Int): Double? =
    if (i < 0 || i >= length() || isNull(i)) null else opt(i)?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun JSONArray.sAt(i: Int): String = if (i < 0 || i >= length() || isNull(i)) "" else optString(i)

internal fun parseInstantTop(iso: String): Long = Norm.parseInstant(iso)

/** Builds the normalized (Pirate-shaped) JSON document. Values must already
 *  be in display units (see Norm conversions in ExtraProviders). */
internal class NormBuilder(private val lat: Double, private val lon: Double) {
    val currently = JSONObject()
    private val hourly = JSONArray()
    private val daily = JSONArray()
    private val alerts = JSONArray()

    fun cur(key: String, v: Double?) { if (v != null && v.isFinite()) currently.put(key, v) }
    fun curS(key: String, v: String?) { if (!v.isNullOrBlank()) currently.put(key, v) }

    fun hour(
        epoch: Long, icon: String, temperature: Double? = null, precipProbability01: Double? = null,
        windSpeed: Double? = null, summary: String = "", apparentTemperature: Double? = null,
        dewPoint: Double? = null, humidity01: Double? = null, uvIndex: Double? = null,
        precipIntensity: Double? = null, precipAccumulation: Double? = null, windGust: Double? = null,
        cloudCover01: Double? = null, pressureHpa: Double? = null, windBearing: Double? = null
    ) {
        val o = JSONObject()
        o.put("time", epoch); o.put("icon", icon)
        fun n(k: String, v: Double?) { if (v != null && v.isFinite()) o.put(k, v) }
        n("temperature", temperature); n("precipProbability", precipProbability01)
        n("windSpeed", windSpeed); n("apparentTemperature", apparentTemperature)
        n("dewPoint", dewPoint); n("humidity", humidity01); n("uvIndex", uvIndex)
        n("precipIntensity", precipIntensity); n("precipAccumulation", precipAccumulation)
        n("windGust", windGust); n("cloudCover", cloudCover01); n("pressure", pressureHpa)
        n("windBearing", windBearing)
        if (summary.isNotBlank()) o.put("summary", summary)
        hourly.put(o)
    }

    fun day(
        epoch: Long, icon: String, tempHigh: Double? = null, tempLow: Double? = null,
        precipProbability01: Double? = null, windSpeed: Double? = null,
        sunriseEpoch: Long = 0, sunsetEpoch: Long = 0,
        apparentHigh: Double? = null, apparentLow: Double? = null,
        precipAccumulation: Double? = null, windGust: Double? = null,
        uvIndex: Double? = null, humidity01: Double? = null, summary: String = ""
    ) {
        val o = JSONObject()
        o.put("time", epoch); o.put("icon", icon)
        fun n(k: String, v: Double?) { if (v != null && v.isFinite()) o.put(k, v) }
        n("temperatureHigh", tempHigh); n("temperatureLow", tempLow)
        n("precipProbability", precipProbability01); n("windSpeed", windSpeed)
        n("apparentTemperatureHigh", apparentHigh); n("apparentTemperatureLow", apparentLow)
        n("precipAccumulation", precipAccumulation); n("windGust", windGust)
        n("uvIndex", uvIndex); n("humidity", humidity01)
        if (sunriseEpoch > 0) o.put("sunriseTime", sunriseEpoch)
        if (sunsetEpoch > 0) o.put("sunsetTime", sunsetEpoch)
        if (summary.isNotBlank()) o.put("summary", summary)
        daily.put(o)
    }

    fun alert(title: String, severity: String, startEpoch: Long, endEpoch: Long, description: String, areas: String = "") {
        val o = JSONObject()
        o.put("title", title); o.put("severity", severity)
        o.put("time", startEpoch); o.put("expires", endEpoch)
        o.put("description", description)
        o.put("regions", JSONArray().put(areas))
        alerts.put(o)
    }

    fun build(): String = JSONObject().apply {
        put("latitude", lat); put("longitude", lon)
        put("currently", currently)
        put("hourly", JSONObject().put("data", hourly))
        put("daily", JSONObject().put("data", daily))
        put("alerts", alerts)
    }.toString()
}

/** Extra forecast providers (Tomorrow.io, Visual Crossing, WeatherAPI.com,
 *  The Weather Channel, Yandex, NWS, IMGW-PIB), each normalized to display
 *  units. API keys come from the encrypted generic per-provider slot. */
object ExtraProviders {
    private val KEYED = setOf("tomorrow", "visualcrossing", "weatherapi", "weatherchannel", "yandex")
    fun keyRequired(provider: String): Boolean = provider in KEYED
    fun isExtra(provider: String): Boolean =
        provider in KEYED || provider == "nws" || provider == "imgw"

    fun fetch(provider: String, latStr: String, lonStr: String, units: String, key: String): String {
        val lat = latStr.toDoubleOrNull() ?: throw IOException("Bad latitude")
        val lon = lonStr.toDoubleOrNull() ?: throw IOException("Bad longitude")
        val c = Conv(units)
        return when (provider) {
            "tomorrow" -> tomorrow(lat, lon, key, c)
            "visualcrossing" -> visualCrossing(lat, lon, key, c)
            "weatherapi" -> weatherApi(lat, lon, key, c)
            "weatherchannel" -> weatherChannel(lat, lon, key, c)
            "yandex" -> yandex(lat, lon, key, c)
            "nws" -> NwsImgwProviders.nws(latStr, lonStr, units)
            "imgw" -> NwsImgwProviders.imgw(lat, lon, units)
            else -> throw IOException("Unknown provider $provider")
        }
    }

    /** Metric -> display-unit conversions (display = Pirate preset units). */
    class Conv(private val units: String) {
        fun temp(c: Double): Double = if (units == "us") c * 9.0 / 5.0 + 32.0 else c
        fun windFromKph(kmh: Double): Double = when (units) {
            "us", "uk2" -> kmh / 1.60934
            "ca" -> kmh
            else -> kmh / 3.6
        }
        fun visFromKm(km: Double): Double = if (units == "us" || units == "uk2") km / 1.60934 else km
        fun precipFromMm(mm: Double): Double = if (units == "us") mm / 25.4 else mm
    }

    private fun tomorrow(lat: Double, lon: Double, key: String, c: Conv): String {
        if (key.isBlank()) throw IOException("Add your Tomorrow.io API key in Settings")
        val url = "https://api.tomorrow.io/v4/weather/forecast?location=$lat,$lon" +
            "&timesteps=1h,1d&units=metric&apikey=${Norm.enc(key)}"
        val root = JSONObject(Norm.httpGet(url))
        val timelines = root.optJSONObject("timelines") ?: throw IOException("Tomorrow.io: no timelines")
        val hourlyArr = timelines.optJSONArray("hourly") ?: JSONArray()
        val dailyArr = timelines.optJSONArray("daily") ?: JSONArray()
        val b = NormBuilder(lat, lon)
        fun cond(code: Double?): String = when (code?.toInt()) {
            1000, 1100 -> "clear"
            1101 -> "partly"
            1102, 1001 -> "cloudy"
            2000, 2100 -> "fog"
            4000, 4200 -> "drizzle"
            4001 -> "rain"
            4201 -> "heavyrain"
            5000, 5001, 5100, 5101 -> "snow"
            6000, 6001, 6200, 6201, 7000, 7101, 7102 -> "sleet"
            8000 -> "thunder"
            else -> "cloudy"
        }
        fun sunriseOf(dayIdx: Int): Long =
            Norm.parseInstant(dailyArr.optJSONObject(dayIdx)?.optJSONObject("values")?.optString("sunriseTime") ?: "")
        fun sunsetOf(dayIdx: Int): Long =
            Norm.parseInstant(dailyArr.optJSONObject(dayIdx)?.optJSONObject("values")?.optString("sunsetTime") ?: "")
        fun isDayAt(epochSec: Long, dayIdx: Int): Boolean {
            val sr = sunriseOf(dayIdx); val ss = sunsetOf(dayIdx)
            return if (sr > 0 && ss > 0) epochSec in sr until ss else true
        }
        val nowSec = System.currentTimeMillis() / 1000
        hourlyArr.optJSONObject(0)?.optJSONObject("values")?.let { v ->
            val cond = cond(v.d("weatherCode"))
            val isDay = v.opt("isDaytime")?.toString()?.toBooleanStrictOrNull()
                ?: isDayAt(nowSec, 0)
            b.cur("temperature", v.d("temperature")?.let { c.temp(it) })
            b.cur("apparentTemperature", v.d("temperatureApparent")?.let { c.temp(it) })
            b.cur("dewPoint", v.d("dewPoint")?.let { c.temp(it) })
            b.curS("summary", Norm.labelFor(cond))
            b.curS("icon", Norm.iconFor(cond, isDay))
            b.cur("humidity", v.d("humidity")?.let { it / 100.0 })
            b.cur("windSpeed", v.d("windSpeed")?.let { c.windFromKph(it * 3.6) })
            b.cur("windGust", v.d("windGust")?.let { c.windFromKph(it * 3.6) })
            b.cur("windBearing", v.d("windDirection"))
            b.cur("pressure", v.d("pressureSurfaceLevel"))
            b.cur("visibility", v.d("visibility")?.let { c.visFromKm(it) })
            b.cur("cloudCover", v.d("cloudCover")?.let { it / 100.0 })
            b.cur("uvIndex", v.d("uvIndex"))
            b.cur("precipIntensity", v.d("rainIntensity")?.let { c.precipFromMm(it) })
            val today = dailyArr.optJSONObject(0)?.optJSONObject("values")
            b.cur("precipProbability", (today?.d("precipitationProbabilityMax") ?: today?.d("precipitationProbabilityAvg"))?.let { it / 100.0 })
        }
        for (i in 0 until minOf(hourlyArr.length(), 48)) {
            val item = hourlyArr.optJSONObject(i) ?: continue
            val v = item.optJSONObject("values") ?: continue
            val epoch = Norm.parseInstant(item.optString("time"))
            val cond = cond(v.d("weatherCode"))
            b.hour(epoch, Norm.iconFor(cond, isDayAt(epoch, 0)),
                temperature = v.d("temperature")?.let { c.temp(it) },
                precipProbability01 = v.d("precipitationProbability")?.let { it / 100.0 },
                windSpeed = v.d("windSpeed")?.let { c.windFromKph(it * 3.6) },
                summary = Norm.labelFor(cond),
                apparentTemperature = v.d("temperatureApparent")?.let { c.temp(it) },
                dewPoint = v.d("dewPoint")?.let { c.temp(it) },
                humidity01 = v.d("humidity")?.let { it / 100.0 },
                uvIndex = v.d("uvIndex"),
                precipIntensity = v.d("rainIntensity")?.let { c.precipFromMm(it) },
                windGust = v.d("windGust")?.let { c.windFromKph(it * 3.6) },
                cloudCover01 = v.d("cloudCover")?.let { it / 100.0 },
                pressureHpa = v.d("pressureSurfaceLevel"),
                windBearing = v.d("windDirection"))
        }
        for (i in 0 until minOf(dailyArr.length(), 10)) {
            val item = dailyArr.optJSONObject(i) ?: continue
            val v = item.optJSONObject("values") ?: continue
            val cond = cond(v.d("weatherCodeMax") ?: v.d("weatherCode"))
            b.day(Norm.parseInstant(item.optString("time")), Norm.iconFor(cond, true),
                tempHigh = v.d("temperatureMax")?.let { c.temp(it) },
                tempLow = v.d("temperatureMin")?.let { c.temp(it) },
                precipProbability01 = v.d("precipitationProbabilityMax")?.let { it / 100.0 },
                sunriseEpoch = sunriseOf(i), sunsetEpoch = sunsetOf(i),
                summary = Norm.labelFor(cond))
        }
        return b.build()
    }

    private fun vcCond(icon: String): String = when {
        icon.startsWith("thunder") -> "thunder"
        icon.contains("snow") && icon.contains("rain") -> "sleet"
        icon.contains("snow") -> "snow"
        icon.contains("sleet") || icon.contains("freezing") -> "sleet"
        icon.contains("hail") -> "hail"
        icon.startsWith("showers") -> "rain"
        icon.contains("rain") -> "rain"
        icon == "fog" -> "fog"
        icon.startsWith("clear") -> "clear"
        icon.startsWith("partly-cloudy") -> "partly"
        else -> "cloudy"
    }

    private fun visualCrossing(lat: Double, lon: Double, key: String, c: Conv): String {
        if (key.isBlank()) throw IOException("Add your Visual Crossing API key in Settings")
        val url = "https://weather.visualcrossing.com/VisualCrossingWebServices/rest/services/timeline/$lat,$lon/next7days" +
            "?unitGroup=metric&include=current,hours,days,alerts&contentType=json&key=${Norm.enc(key)}"
        val root = JSONObject(Norm.httpGet(url))
        val b = NormBuilder(lat, lon)
        root.optJSONObject("currentConditions")?.let { v ->
            val icon = v.optString("icon")
            val cond = vcCond(icon)
            val isDay = !icon.endsWith("-night")
            b.cur("temperature", v.d("temp")?.let { c.temp(it) })
            b.cur("apparentTemperature", v.d("feelslike")?.let { c.temp(it) })
            b.cur("dewPoint", v.d("dew")?.let { c.temp(it) })
            b.curS("summary", v.optString("conditions").ifBlank { Norm.labelFor(cond) })
            b.curS("icon", Norm.iconFor(cond, isDay))
            b.cur("humidity", v.d("humidity")?.let { it / 100.0 })
            b.cur("windSpeed", v.d("windspeed")?.let { c.windFromKph(it) })
            b.cur("windGust", v.d("windgust")?.let { c.windFromKph(it) })
            b.cur("windBearing", v.d("winddir"))
            b.cur("pressure", v.d("pressure"))
            b.cur("visibility", v.d("visibility")?.let { c.visFromKm(it) })
            b.cur("cloudCover", v.d("cloudcover")?.let { it / 100.0 })
            b.cur("uvIndex", v.d("uvindex"))
            b.cur("precipIntensity", v.d("precip")?.let { c.precipFromMm(it) })
            val today = root.optJSONArray("days")?.optJSONObject(0)
            b.cur("precipProbability", today?.d("precipprob")?.let { it / 100.0 })
        }
        val days = root.optJSONArray("days") ?: JSONArray()
        var hourCount = 0
        for (di in 0 until days.length()) {
            val day = days.optJSONObject(di) ?: continue
            val hours = day.optJSONArray("hours") ?: continue
            for (hi in 0 until hours.length()) {
                if (hourCount >= 48) break
                val h = hours.optJSONObject(hi) ?: continue
                val icon = h.optString("icon")
                val cond = vcCond(icon)
                b.hour(h.optLong("datetimeEpoch"), Norm.iconFor(cond, !icon.endsWith("-night")),
                    temperature = h.d("temp")?.let { c.temp(it) },
                    precipProbability01 = h.d("precipprob")?.let { it / 100.0 },
                    windSpeed = h.d("windspeed")?.let { c.windFromKph(it) },
                    summary = Norm.labelFor(cond),
                    apparentTemperature = h.d("feelslike")?.let { c.temp(it) },
                    dewPoint = h.d("dew")?.let { c.temp(it) },
                    humidity01 = h.d("humidity")?.let { it / 100.0 },
                    uvIndex = h.d("uvindex"),
                    precipIntensity = h.d("precip")?.let { c.precipFromMm(it) },
                    windGust = h.d("windgust")?.let { c.windFromKph(it) },
                    pressureHpa = h.d("pressure"))
                hourCount++
            }
        }
        for (di in 0 until minOf(days.length(), 10)) {
            val day = days.optJSONObject(di) ?: continue
            val cond = vcCond(day.optString("icon"))
            b.day(day.optLong("datetimeEpoch"), Norm.iconFor(cond, true),
                tempHigh = day.d("tempmax")?.let { c.temp(it) },
                tempLow = day.d("tempmin")?.let { c.temp(it) },
                precipProbability01 = day.d("precipprob")?.let { it / 100.0 },
                windSpeed = day.d("windspeed")?.let { c.windFromKph(it) },
                sunriseEpoch = day.optLong("sunriseEpoch"), sunsetEpoch = day.optLong("sunsetEpoch"),
                apparentHigh = day.d("feelslikemax")?.let { c.temp(it) },
                apparentLow = day.d("feelslikemin")?.let { c.temp(it) },
                precipAccumulation = day.d("precip")?.let { c.precipFromMm(it) },
                windGust = day.d("windgust")?.let { c.windFromKph(it) },
                uvIndex = day.d("uvindex"),
                summary = Norm.labelFor(cond))
        }
        root.optJSONArray("alerts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                val start = if (a.optLong("onsetEpoch") > 0) a.optLong("onsetEpoch") else Norm.parseInstant(a.optString("onset"))
                val end = if (a.optLong("endsEpoch") > 0) a.optLong("endsEpoch") else Norm.parseInstant(a.optString("ends"))
                b.alert(a.optString("headline").ifBlank { a.optString("event") }, "warning",
                    start, end, a.optString("description"))
            }
        }
        return b.build()
    }

    private fun wapiCond(code: Int): String = when (code) {
        1000 -> "clear"
        1003 -> "partly"
        1006, 1009 -> "cloudy"
        1030, 1135, 1147 -> "fog"
        1063, 1150, 1153, 1180, 1183, 1240 -> "drizzle"
        1186, 1189, 1243 -> "rain"
        1192, 1195, 1246 -> "heavyrain"
        1069, 1072, 1168, 1171, 1198, 1201, 1204, 1207, 1249, 1252 -> "sleet"
        1066, 1114, 1117, 1210, 1213, 1216, 1219, 1222, 1225, 1255, 1258 -> "snow"
        1237, 1261, 1264 -> "hail"
        1087, 1273, 1276, 1279, 1282 -> "thunder"
        else -> "cloudy"
    }

    private fun weatherApi(lat: Double, lon: Double, key: String, c: Conv): String {
        if (key.isBlank()) throw IOException("Add your WeatherAPI.com key in Settings")
        val q = "%.2f,%.2f".format(Locale.US, lat, lon)
        val url = "https://api.weatherapi.com/v1/forecast.json?key=${Norm.enc(key)}&q=$q&days=3&aqi=no&alerts=yes"
        val root = JSONObject(Norm.httpGet(url))
        val b = NormBuilder(lat, lon)
        val tz = runCatching { ZoneId.of(root.optJSONObject("location")?.optString("tz_id") ?: "") }.getOrNull()
            ?: ZoneId.systemDefault()
        fun astroEpoch(dateEpoch: Long, timeText: String): Long {
            if (timeText.isBlank()) return 0
            val date = Instant.ofEpochSecond(dateEpoch).atZone(tz).toLocalDate()
            val time = runCatching {
                LocalTime.parse(timeText.trim(), DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
            }.getOrNull() ?: return 0
            return LocalDateTime.of(date, time).atZone(tz).toEpochSecond()
        }
        root.optJSONObject("current")?.let { v ->
            val condObj = v.optJSONObject("condition")
            val cond = wapiCond(condObj?.optInt("code") ?: -1)
            b.cur("temperature", v.d("temp_c")?.let { c.temp(it) })
            b.cur("apparentTemperature", v.d("feelslike_c")?.let { c.temp(it) })
            b.cur("dewPoint", v.d("dewpoint_c")?.let { c.temp(it) })
            b.curS("summary", condObj?.optString("text")?.ifBlank { Norm.labelFor(cond) } ?: Norm.labelFor(cond))
            b.curS("icon", Norm.iconFor(cond, v.optInt("is_day", 1) == 1))
            b.cur("humidity", v.d("humidity")?.let { it / 100.0 })
            b.cur("windSpeed", v.d("wind_kph")?.let { c.windFromKph(it) })
            b.cur("windGust", v.d("gust_kph")?.let { c.windFromKph(it) })
            b.cur("windBearing", v.d("wind_degree"))
            b.cur("pressure", v.d("pressure_mb"))
            b.cur("visibility", v.d("vis_km")?.let { c.visFromKm(it) })
            b.cur("cloudCover", v.d("cloud")?.let { it / 100.0 })
            b.cur("uvIndex", v.d("uv"))
            b.cur("precipIntensity", v.d("precip_mm")?.let { c.precipFromMm(it) })
        }
        val fdays = root.optJSONObject("forecast")?.optJSONArray("forecastday") ?: JSONArray()
        var hourCount = 0
        for (di in 0 until fdays.length()) {
            val fd = fdays.optJSONObject(di) ?: continue
            val hours = fd.optJSONArray("hour") ?: continue
            for (hi in 0 until hours.length()) {
                if (hourCount >= 48) break
                val h = hours.optJSONObject(hi) ?: continue
                val condObj = h.optJSONObject("condition")
                val cond = wapiCond(condObj?.optInt("code") ?: -1)
                val precipMm = h.d("precip_mm")
                b.hour(h.optLong("time_epoch"), Norm.iconFor(cond, h.optInt("is_day", 1) == 1),
                    temperature = h.d("temp_c")?.let { c.temp(it) },
                    precipProbability01 = h.d("chance_of_rain")?.let { it / 100.0 },
                    windSpeed = h.d("wind_kph")?.let { c.windFromKph(it) },
                    summary = condObj?.optString("text")?.ifBlank { Norm.labelFor(cond) } ?: Norm.labelFor(cond),
                    apparentTemperature = h.d("feelslike_c")?.let { c.temp(it) },
                    dewPoint = h.d("dewpoint_c")?.let { c.temp(it) },
                    humidity01 = h.d("humidity")?.let { it / 100.0 },
                    uvIndex = h.d("uv"),
                    precipIntensity = precipMm?.let { c.precipFromMm(it) },
                    windGust = h.d("gust_kph")?.let { c.windFromKph(it) },
                    cloudCover01 = h.d("cloud")?.let { it / 100.0 },
                    pressureHpa = h.d("pressure_mb"),
                    windBearing = h.d("wind_degree"))
                hourCount++
            }
        }
        for (di in 0 until fdays.length()) {
            val fd = fdays.optJSONObject(di) ?: continue
            val day = fd.optJSONObject("day") ?: continue
            val condObj = day.optJSONObject("condition")
            val cond = wapiCond(condObj?.optInt("code") ?: -1)
            val astro = fd.optJSONObject("astro")
            val dateEpoch = fd.optLong("date_epoch")
            b.day(dateEpoch, Norm.iconFor(cond, true),
                tempHigh = day.d("maxtemp_c")?.let { c.temp(it) },
                tempLow = day.d("mintemp_c")?.let { c.temp(it) },
                precipProbability01 = day.d("daily_chance_of_rain")?.let { it / 100.0 },
                sunriseEpoch = astroEpoch(dateEpoch, astro?.optString("sunrise") ?: ""),
                sunsetEpoch = astroEpoch(dateEpoch, astro?.optString("sunset") ?: ""),
                precipAccumulation = day.d("totalprecip_mm")?.let { c.precipFromMm(it) },
                summary = condObj?.optString("text")?.ifBlank { Norm.labelFor(cond) } ?: Norm.labelFor(cond))
        }
        // Today's precip chance onto current (parser doesn't carry it there).
        root.optJSONObject("forecast")?.optJSONArray("forecastday")?.optJSONObject(0)
            ?.optJSONObject("day")?.d("daily_chance_of_rain")?.let { b.cur("precipProbability", it / 100.0) }
        root.optJSONObject("alerts")?.optJSONArray("alert")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                b.alert(a.optString("headline").ifBlank { a.optString("event") },
                    a.optString("severity").ifBlank { "warning" },
                    Norm.parseInstant(a.optString("effective")),
                    Norm.parseInstant(a.optString("expires")),
                    a.optString("desc"))
            }
        }
        return b.build()
    }

    private fun twcCond(code: Int): String = when (code) {
        0, 1, 2, 3, 4, 37, 38, 47 -> "thunder"
        5, 6, 7, 10, 18 -> "sleet"
        8, 9 -> "drizzle"
        11, 12, 39, 45 -> "rain"
        40 -> "heavyrain"
        13, 14, 15, 16, 25, 41, 42, 43, 46 -> "snow"
        17, 35 -> "hail"
        19, 20, 21, 22 -> "fog"
        23, 24, 31, 32, 33, 34, 36 -> "clear"
        29, 30 -> "partly"
        else -> "cloudy"
    }

    private fun weatherChannel(lat: Double, lon: Double, key: String, c: Conv): String {
        if (key.isBlank()) throw IOException("Add your Weather Company (Weather Channel) API key in Settings")
        val geocode = "%.2f,%.2f".format(Locale.US, lat, lon)
        val base = "https://api.weather.com"
        val common = "?geocode=$geocode&units=m&language=en-US&format=json&apiKey=${Norm.enc(key)}"
        val dailyRoot = JSONObject(Norm.httpGet("$base/v3/wx/forecast/daily/5day$common"))
        val currentRoot = runCatching { JSONObject(Norm.httpGet("$base/v3/wx/observations/current$common")) }.getOrNull()
        val hourlyRoot = runCatching { JSONObject(Norm.httpGet("$base/v3/wx/forecast/hourly/2day$common")) }.getOrNull()
        val b = NormBuilder(lat, lon)
        fun col(obj: JSONObject?, key: String, i: Int): Double? = obj?.optJSONArray(key)?.dAt(i)
        fun colS(obj: JSONObject?, key: String, i: Int): String = obj?.optJSONArray(key)?.sAt(i) ?: ""
        fun colL(obj: JSONObject?, key: String, i: Int): Long =
            obj?.optJSONArray(key)?.let { if (i in 0 until it.length() && !it.isNull(i)) it.optLong(i) else 0L } ?: 0L

        // Hourly first (richest), current falls back to hourly[0] then daypart.
        val hourlyTimes = hourlyRoot?.optJSONArray("validTimeUtc")
        val hourN = hourlyTimes?.length() ?: 0
        for (i in 0 until minOf(hourN, 48)) {
            val cond = twcCond(col(hourlyRoot, "iconCode", i)?.toInt() ?: -1)
            val isDay = colS(hourlyRoot, "dayOrNight", i) != "N"
            b.hour(colL(hourlyRoot, "validTimeUtc", i), Norm.iconFor(cond, isDay),
                temperature = col(hourlyRoot, "temperature", i)?.let { c.temp(it) },
                precipProbability01 = col(hourlyRoot, "precipChance", i)?.let { it / 100.0 },
                windSpeed = col(hourlyRoot, "windSpeed", i)?.let { c.windFromKph(it) },
                summary = Norm.labelFor(cond),
                apparentTemperature = col(hourlyRoot, "temperatureFeelsLike", i)?.let { c.temp(it) },
                humidity01 = col(hourlyRoot, "relativeHumidity", i)?.let { it / 100.0 },
                uvIndex = col(hourlyRoot, "uvIndex", i),
                precipIntensity = col(hourlyRoot, "qpf", i)?.let { c.precipFromMm(it) },
                precipAccumulation = col(hourlyRoot, "qpfSnow", i)?.let { c.precipFromMm(it * 10.0) },
                windGust = col(hourlyRoot, "windGust", i)?.let { c.windFromKph(it) },
                cloudCover01 = col(hourlyRoot, "cloudCover", i)?.let { it / 100.0 })
        }
        fun putCurrentFrom(src: JSONObject?, i: Int) {
            if (src == null) return
            val cond = twcCond(col(src, "iconCode", i)?.toInt() ?: -1)
            val isDayRaw = colS(src, "dayOrNight", i)
            val isDay = isDayRaw != "N"
            b.cur("temperature", col(src, "temperature", i)?.let { c.temp(it) })
            b.cur("apparentTemperature", col(src, "temperatureFeelsLike", i)?.let { c.temp(it) })
            b.cur("dewPoint", col(src, "temperatureDewPoint", i)?.let { c.temp(it) })
            b.curS("summary", colS(src, "wxPhraseLong", i).ifBlank { Norm.labelFor(cond) })
            b.curS("icon", Norm.iconFor(cond, isDay))
            b.cur("humidity", col(src, "relativeHumidity", i)?.let { it / 100.0 })
            b.cur("windSpeed", col(src, "windSpeed", i)?.let { c.windFromKph(it) })
            b.cur("windGust", col(src, "windGust", i)?.let { c.windFromKph(it) })
            b.cur("windBearing", col(src, "windDirection", i))
            // Column name differs between observations (pressureAltimeter) and hourly.
            b.cur("pressure", col(src, "pressureMeanSeaLevel", i) ?: col(src, "pressureAltimeter", i))
            b.cur("visibility", col(src, "visibility", i)?.let { c.visFromKm(it) })
            b.cur("uvIndex", col(src, "uvIndex", i))
            b.cur("precipIntensity", col(src, "precip1Hour", i)?.let { c.precipFromMm(it) }
                ?: col(src, "qpf", i)?.let { c.precipFromMm(it) })
        }
        if (currentRoot != null && currentRoot.optJSONArray("temperature") != null) {
            putCurrentFrom(currentRoot, 0)
        } else if (hourlyRoot != null) {
            putCurrentFrom(hourlyRoot, 0)
        }
        // Daily (columnar + daypart pairs).
        val dayN = dailyRoot.optJSONArray("validTimeLocal")?.length() ?: 0
        val daypart = dailyRoot.optJSONArray("daypart")?.optJSONObject(0)
        for (i in 0 until minOf(dayN, 10)) {
            val localText = dailyRoot.optJSONArray("validTimeLocal")?.sAt(i) ?: ""
            val date = runCatching { LocalDate.parse(localText.take(10)) }.getOrNull() ?: continue
            val epoch = date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
            val dayCode = daypart?.let { col(it, "iconCode", 2 * i) }?.toInt()
            val nightCode = daypart?.let { col(it, "iconCode", 2 * i + 1) }?.toInt()
            val cond = twcCond(dayCode ?: nightCode ?: -1)
            val chances = listOfNotNull(
                daypart?.let { col(it, "precipChance", 2 * i) },
                daypart?.let { col(it, "precipChance", 2 * i + 1) })
            val winds = listOfNotNull(
                daypart?.let { col(it, "windSpeed", 2 * i) },
                daypart?.let { col(it, "windSpeed", 2 * i + 1) })
            val uv = daypart?.let { col(it, "uvIndex", 2 * i) }
                ?: daypart?.let { col(it, "uvIndex", 2 * i + 1) }
            b.day(epoch, Norm.iconFor(cond, true),
                tempHigh = col(dailyRoot, "calendarDayTemperatureMax", i)?.let { c.temp(it) }
                    ?: col(dailyRoot, "temperatureMax", i)?.let { c.temp(it) },
                tempLow = col(dailyRoot, "calendarDayTemperatureMin", i)?.let { c.temp(it) }
                    ?: col(dailyRoot, "temperatureMin", i)?.let { c.temp(it) },
                precipProbability01 = chances.maxOrNull()?.let { it / 100.0 },
                windSpeed = winds.maxOrNull()?.let { c.windFromKph(it) },
                sunriseEpoch = colL(dailyRoot, "sunriseTimeUtc", i),
                sunsetEpoch = colL(dailyRoot, "sunsetTimeUtc", i),
                precipAccumulation = col(dailyRoot, "qpf", i)?.let { c.precipFromMm(it) },
                uvIndex = uv,
                summary = Norm.labelFor(cond))
            if (i == 0) {
                b.cur("precipProbability", chances.maxOrNull()?.let { it / 100.0 })
            }
        }
        return b.build()
    }

    private fun yandexCond(cond: String): String = when (cond) {
        "CLEAR" -> "clear"
        "PARTLY_CLOUDY" -> "partly"
        "CLOUDY", "OVERCAST" -> "cloudy"
        "LIGHT_RAIN" -> "drizzle"
        "RAIN", "SHOWERS" -> "rain"
        "HEAVY_RAIN" -> "heavyrain"
        "SLEET" -> "sleet"
        "LIGHT_SNOW", "SNOW", "SNOWFALL" -> "snow"
        "HAIL" -> "hail"
        "THUNDERSTORM", "THUNDERSTORM_WITH_RAIN", "THUNDERSTORM_WITH_HAIL" -> "thunder"
        else -> "cloudy"
    }

    private fun yandex(lat: Double, lon: Double, key: String, c: Conv): String {
        if (key.isBlank()) throw IOException("Add your Yandex Weather API key in Settings")
        val rLat = "%.2f".format(Locale.US, lat)
        val rLon = "%.2f".format(Locale.US, lon)
        val query = "query { weatherByPoint(request:{lat:$rLat,lon:$rLon}) { now { temperature(unit:CELSIUS) feelsLike(unit:CELSIUS) windSpeed(unit:KILOMETERS_PER_HOUR) windGust(unit:KILOMETERS_PER_HOUR) windDirection uvIndex condition icon(format:CODE) } forecast { days(limit:2) { timestamp sunriseTimestamp sunsetTimestamp hours { timestamp temperature(unit:CELSIUS) condition icon(format:CODE) precProbability } } } } }"
        val body = JSONObject().put("query", query).toString()
        val root = JSONObject(Norm.httpGet("https://api.weather.yandex.ru/graphql/query",
            mapOf("X-Yandex-Weather-Key" to key, "Content-Type" to "application/json"), body))
        val point = root.optJSONObject("data")?.optJSONObject("weatherByPoint")
            ?: throw IOException("Yandex: ${root.optJSONArray("errors")?.optJSONObject(0)?.optString("message") ?: "bad response"}")
        val b = NormBuilder(lat, lon)
        val daysArr = point.optJSONObject("forecast")?.optJSONArray("days") ?: JSONArray()
        val day0 = daysArr.optJSONObject(0)
        val sunrise = day0?.optLong("sunriseTimestamp") ?: 0
        val sunset = day0?.optLong("sunsetTimestamp") ?: 0
        val nowSec = System.currentTimeMillis() / 1000
        point.optJSONObject("now")?.let { v ->
            val cond = yandexCond(v.optString("condition"))
            val isDay = if (sunrise > 0 && sunset > 0) nowSec in sunrise until sunset
                        else !v.optString("icon").endsWith("_n")
            val bearing = when (v.optString("windDirection")) {
                "NORTH" -> 0.0; "NORTH_EAST" -> 45.0; "EAST" -> 90.0; "SOUTH_EAST" -> 135.0
                "SOUTH" -> 180.0; "SOUTH_WEST" -> 225.0; "WEST" -> 270.0; "NORTH_WEST" -> 315.0
                else -> null
            }
            b.cur("temperature", v.d("temperature")?.let { c.temp(it) })
            b.cur("apparentTemperature", v.d("feelsLike")?.let { c.temp(it) })
            b.curS("summary", Norm.labelFor(cond))
            b.curS("icon", Norm.iconFor(cond, isDay))
            b.cur("windSpeed", v.d("windSpeed")?.let { c.windFromKph(it) })
            b.cur("windGust", v.d("windGust")?.let { c.windFromKph(it) })
            b.cur("windBearing", bearing)
            b.cur("uvIndex", v.d("uvIndex"))
        }
        var hourCount = 0
        for (di in 0 until daysArr.length()) {
            val day = daysArr.optJSONObject(di) ?: continue
            val hours = day.optJSONArray("hours") ?: continue
            for (hi in 0 until hours.length()) {
                if (hourCount >= 48) break
                val h = hours.optJSONObject(hi) ?: continue
                val cond = yandexCond(h.optString("condition"))
                val epoch = h.optLong("timestamp")
                val isDay = if (day.optLong("sunriseTimestamp") > 0 && day.optLong("sunsetTimestamp") > 0)
                    epoch in day.optLong("sunriseTimestamp") until day.optLong("sunsetTimestamp")
                else !h.optString("icon").endsWith("_n")
                b.hour(epoch, Norm.iconFor(cond, isDay),
                    temperature = h.d("temperature")?.let { c.temp(it) },
                    precipProbability01 = h.d("precProbability"),
                    summary = Norm.labelFor(cond))
                hourCount++
            }
        }
        // Synthetic daily from hourly (Yandex free tier: 2 days).
        for (di in 0 until daysArr.length()) {
            val day = daysArr.optJSONObject(di) ?: continue
            val hours = day.optJSONArray("hours") ?: continue
            val temps = (0 until hours.length()).mapNotNull { hours.optJSONObject(it)?.d("temperature") }
            if (temps.isEmpty()) continue
            val mid = hours.optJSONObject(minOf(12, hours.length() - 1))
            val cond = yandexCond(mid?.optString("condition") ?: "")
            val maxProb = (0 until hours.length()).mapNotNull { hours.optJSONObject(it)?.d("precProbability") }.maxOrNull()
            b.day(day.optLong("timestamp"), Norm.iconFor(cond, true),
                tempHigh = temps.maxOrNull()?.let { c.temp(it) },
                tempLow = temps.minOrNull()?.let { c.temp(it) },
                precipProbability01 = maxProb,
                sunriseEpoch = day.optLong("sunriseTimestamp"),
                sunsetEpoch = day.optLong("sunsetTimestamp"),
                summary = Norm.labelFor(cond))
            if (di == 0) b.cur("precipProbability", maxProb)
        }
        return b.build()
    }
}
