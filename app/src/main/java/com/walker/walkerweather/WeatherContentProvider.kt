package com.walker.walkerweather

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import org.json.JSONArray
import org.json.JSONObject

/**
 * Breezy-style data sharing: exposes the cached parsed weather (current,
 * hourly, daily, alerts) as one JSON payload via call("weather_json") so
 * Walker Info can consume it instead of fetching Pirate Weather itself
 * (both apps drawing from the internet). Walker Info falls back to its
 * Home Assistant weather when this provider is absent or stale.
 */
class WeatherContentProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "weather_json") return null
        val ctx = context ?: return emptyResult()
        val (raw, fetchedAt) = WeatherApi.loadCache(ctx) ?: return emptyResult()
        return runCatching {
            val securePrefs = EncryptedSharedPreferences.create(
                "walker_weather_secure",
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                ctx,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            val units = securePrefs.getString("units", "si") ?: "si"
            val apiKey = securePrefs.getString("api_key", "") ?: ""
            val owmKey = securePrefs.getString("owm_key", "") ?: ""
            val storedProvider = securePrefs.getString("provider", "pirate") ?: "pirate"
            val provider = when {
                storedProvider == "pirate" && apiKey.isBlank() -> "openmeteo"
                storedProvider == "openweather" && owmKey.isBlank() -> "openmeteo"
                else -> storedProvider
            }
            val data = WeatherApi.parse(raw, units)
            val root = JSONObject()
            root.put("fetchedAt", fetchedAt)
            root.put("units", units)
            root.put("provider", provider)
            root.put("latitude", data.latitude)
            root.put("longitude", data.longitude)
            root.put(
                "placeName",
                ctx.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE)
                    .getString("current_place", "") ?: ""
            )
            val cur = JSONObject()
            data.currently.forEach { (k, v) -> cur.put(k, v) }
            root.put("currently", cur)

            val hourlyArr = JSONArray()
            data.hourly.forEach { h ->
                val o = JSONObject()
                o.put("epoch", h.epoch)
                o.put("icon", h.icon)
                h.temperature?.let { o.put("temperature", it) }
                h.apparentTemperature?.let { o.put("apparentTemperature", it) }
                h.precipProbability?.let { o.put("precipProbability", it) }
                h.precipIntensity?.let { o.put("precipIntensity", it) }
                h.windSpeed?.let { o.put("windSpeed", it) }
                h.windGust?.let { o.put("windGust", it) }
                h.humidity?.let { o.put("humidity", it) }
                h.uvIndex?.let { o.put("uvIndex", it) }
                h.dewPoint?.let { o.put("dewPoint", it) }
                h.pressure?.let { o.put("pressure", it) }
                h.cloudCover?.let { o.put("cloudCover", it) }
                hourlyArr.put(o)
            }
            root.put("hourly", hourlyArr)

            val dailyArr = JSONArray()
            data.daily.forEach { d ->
                val o = JSONObject()
                o.put("epoch", d.epoch)
                o.put("icon", d.icon)
                d.tempHigh?.let { o.put("tempHigh", it) }
                d.tempLow?.let { o.put("tempLow", it) }
                d.precipProbability?.let { o.put("precipProbability", it) }
                d.windSpeed?.let { o.put("windSpeed", it) }
                o.put("sunriseEpoch", d.sunriseEpoch)
                o.put("sunsetEpoch", d.sunsetEpoch)
                d.apparentHigh?.let { o.put("apparentHigh", it) }
                d.precipAccumulation?.let { o.put("precipAccumulation", it) }
                d.uvIndex?.let { o.put("uvIndex", it) }
                d.humidity?.let { o.put("humidity", it) }
                dailyArr.put(o)
            }
            root.put("daily", dailyArr)

            val alertsArr = JSONArray()
            data.alerts.forEach { a ->
                val o = JSONObject()
                o.put("title", a.title)
                o.put("severity", a.severity)
                o.put("startEpoch", a.startEpoch)
                o.put("endEpoch", a.endEpoch)
                o.put("description", a.description)
                o.put("areas", a.areas)
                alertsArr.put(o)
            }
            root.put("alerts", alertsArr)

            Bundle().apply { putString("json", root.toString()) }
        }.getOrElse { emptyResult() }
    }

    private fun emptyResult(): Bundle = Bundle().apply { putString("json", "{}") }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
