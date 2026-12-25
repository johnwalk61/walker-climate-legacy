package com.walker.walkerweather

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.GZIPOutputStream
import kotlin.math.floor
import kotlin.math.roundToInt

/** Gadgetbridge generic weather broadcast (Sameera-Overcast/Breezy-style):
 *  gzipped JSON weather for Gadgetbridge-compatible watches/apps, sent to
 *  every discovered package that declares a receiver for the action.
 *  Field names/units per gadgetbridge.org weather-support internals. */
object Gadgetbridge {
    const val ACTION = "nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER"
    const val EXTRA_GZ = "WeatherGz"
    const val PREF_ENABLED = "gadgetbridge_enabled"

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean(PREF_ENABLED, false)

    private fun owmCode(icon: String): Int = when {
        icon == "clear-day" || icon == "clear-night" -> 800
        icon.startsWith("partly-cloudy") -> 802
        icon == "cloudy" || icon == "overcast" -> 804
        icon == "fog" -> 741
        icon == "drizzle" -> 300
        icon == "rain" -> 501
        icon == "sleet" -> 611
        icon == "snow" -> 601
        icon == "hail" -> 906
        icon == "thunderstorm" -> 211
        else -> 3200
    }

    fun payload(data: WeatherData, placeName: String, units: String, provider: String, isCurrentLocation: Boolean): ByteArray {
        val isUs = units == "us"
        fun toC(displayTemp: Double): Double = if (isUs) (displayTemp - 32.0) * 5.0 / 9.0 else displayTemp
        fun kelvin(displayTemp: Double?): Int? = displayTemp?.let { (toC(it) + 273.15).roundToInt() }
        // Wind canonical unit of the stored values (mirrors windCanonicalUnit).
        fun windKph(displayWind: Double): Double = when {
            units == "us" || units == "uk2" -> displayWind * 1.60934
            units == "ca" -> displayWind
            provider == "pirate" -> displayWind // Pirate SI windSpeed is km/h
            else -> displayWind * 3.6 // m/s
        }
        fun pressureHpa(displayPressure: Double): Double =
            if (units == "ca" && provider == "pirate") displayPressure * 10.0 else displayPressure
        fun pct(fracOrPct: Double?): Int? =
            fracOrPct?.let { if (it <= 1.0) (it * 100).roundToInt() else it.roundToInt() }
        fun degrees(v: Double?): Int? = v?.let { Math.floorMod(it.roundToInt(), 360) }
        fun putNum(o: JSONObject, key: String, v: Number?) { if (v != null) o.put(key, v) }

        val cur = data.currently
        fun curD(key: String): Double? = cur[key]?.toDoubleOrNull()
        val today = data.daily.firstOrNull()
        val place = JSONObject()
        place.put("timestamp", (System.currentTimeMillis() / 1000).toInt())
        place.put("location", placeName)
        putNum(place, "currentTemp", kelvin(curD("temperature")))
        putNum(place, "todayMinTemp", kelvin(today?.tempLow))
        putNum(place, "todayMaxTemp", kelvin(today?.tempHigh))
        putNum(place, "feelsLikeTemp", kelvin(curD("apparentTemperature")))
        putNum(place, "dewPoint", kelvin(curD("dewPoint")))
        place.put("currentCondition", cur["summary"]?.takeIf { it.isNotBlank() }
            ?: conditionDisplay(cur["icon"] ?: "").second)
        place.put("currentConditionCode", owmCode(cur["icon"] ?: ""))
        putNum(place, "currentHumidity", pct(curD("humidity")))
        putNum(place, "cloudCover", pct(curD("cloudCover")))
        putNum(place, "precipProbability", pct(curD("precipProbability")))
        curD("windSpeed")?.let { putNum(place, "windSpeed", windKph(it)) }
        putNum(place, "windDirection", degrees(curD("windBearing")))
        curD("uvIndex")?.let { putNum(place, "uvIndex", it) }
        curD("pressure")?.let { putNum(place, "pressure", pressureHpa(it)) }
        curD("visibility")?.let { putNum(place, "visibility", if (units == "us" || units == "uk2") it * 1609.34 else it * 1000.0) }
        today?.let {
            if (it.sunriseEpoch > 0) place.put("sunRise", it.sunriseEpoch.toInt())
            if (it.sunsetEpoch > 0) place.put("sunSet", it.sunsetEpoch.toInt())
        }
        val moonDeg = (moonIllumination(java.time.LocalDate.now()) * 360.0).let { Math.floorMod(it.roundToInt(), 360) }
        place.put("moonPhase", moonDeg)
        place.put("isCurrentLocation", if (isCurrentLocation) 1 else 0)

        val forecasts = JSONArray()
        data.daily.drop(1).forEach { day ->
            val f = JSONObject()
            f.put("conditionCode", owmCode(day.icon))
            putNum(f, "maxTemp", kelvin(day.tempHigh))
            putNum(f, "minTemp", kelvin(day.tempLow))
            day.windSpeed?.let { putNum(f, "windSpeed", windKph(it)) }
            day.uvIndex?.let { putNum(f, "uvIndex", it) }
            putNum(f, "precipProbability", pct(day.precipProbability))
            if (day.sunriseEpoch > 0) f.put("sunRise", day.sunriseEpoch.toInt())
            if (day.sunsetEpoch > 0) f.put("sunSet", day.sunsetEpoch.toInt())
            forecasts.put(f)
        }
        if (forecasts.length() > 0) place.put("forecasts", forecasts)

        val nowSec = System.currentTimeMillis() / 1000
        val hourly = JSONArray()
        data.hourly.filter { it.epoch + 3600 > nowSec }.forEach { h ->
            val o = JSONObject()
            o.put("timestamp", h.epoch.toInt())
            putNum(o, "temp", kelvin(h.temperature))
            o.put("conditionCode", owmCode(h.icon))
            putNum(o, "humidity", pct(h.humidity))
            h.windSpeed?.let { putNum(o, "windSpeed", windKph(it)) }
            h.uvIndex?.let { putNum(o, "uvIndex", it) }
            putNum(o, "precipProbability", pct(h.precipProbability))
            putNum(o, "cloudCover", pct(h.cloudCover))
            hourly.put(o)
        }
        if (hourly.length() > 0) place.put("hourly", hourly)

        val json = JSONArray().put(place).toString()
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        return baos.toByteArray()
    }

    /** Broadcasts to every discovered Gadgetbridge receiver package, when
     *  the user enabled sharing in Settings. */
    fun maybeSend(context: Context, data: WeatherData, units: String, provider: String) {
        if (!enabled(context)) return
        runCatching {
            val app = context.applicationContext
            val pm = app.packageManager
            val receivers = pm.queryBroadcastReceivers(Intent(ACTION), 0)
            val packages = receivers.mapNotNull { it.activityInfo?.packageName }.distinct()
            if (packages.isEmpty()) return
            val placeName = "%.2f, %.2f".format(Locale.US, data.latitude, data.longitude)
            val isCurrent = AutoRefresh.followLocation(app)
            val bytes = payload(data, placeName, units, provider, isCurrent)
            packages.forEach { pkg ->
                val intent = Intent(ACTION).apply {
                    setPackage(pkg)
                    putExtra(EXTRA_GZ, bytes)
                }
                app.sendBroadcast(intent)
            }
        }
    }
}
