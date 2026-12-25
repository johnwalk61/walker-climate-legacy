package com.walker.walkerweather

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import androidx.glance.appwidget.updateAll
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Auto-refresh schedule + alert-notification preferences (plain prefs). */
object AutoRefresh {
    const val PREFS = "auto_refresh"
    const val WORK_NAME = "weather_auto_refresh"

    fun intervalMinutes(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("interval_minutes", 30)

    fun notificationsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("notifications_enabled", false)

    fun speakEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("speak_enabled", false)

    fun setInterval(context: Context, minutes: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("interval_minutes", minutes).apply()
        val manager = WorkManager.getInstance(context.applicationContext)
        if (minutes <= 0) {
            manager.cancelUniqueWork(WORK_NAME)
        } else {
            val request = PeriodicWorkRequestBuilder<WeatherRefreshWorker>(minutes.toLong(), TimeUnit.MINUTES).build()
            manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.REPLACE, request)
        }
    }

    fun setNotificationsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("notifications_enabled", enabled).apply()
    }

    fun setSpeakEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("speak_enabled", enabled).apply()
    }

    fun flipAnnounceEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("flip_announce_enabled", false)

    fun setFlipAnnounceEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("flip_announce_enabled", enabled).apply()
    }

    fun honorDndEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("honor_dnd", true)

    fun setHonorDndEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("honor_dnd", enabled).apply()
    }

    fun followLocation(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("follow_location", false)

    fun setFollowLocation(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("follow_location", enabled).apply()
    }

    fun dayPreviewEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("day_preview_enabled", false)

    fun setDayPreviewEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("day_preview_enabled", enabled).apply()
    }

    fun previewHour(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("preview_hour", 7)

    fun setPreviewHour(context: Context, hour: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("preview_hour", hour).apply()
    }

    fun alertMinSeverity(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("alert_min_severity", "all") ?: "all"

    fun setAlertMinSeverity(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("alert_min_severity", value).apply()
    }

    fun rainNotificationsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("rain_notifications_enabled", true)

    fun setRainNotificationsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("rain_notifications_enabled", enabled).apply()
    }

    fun persistentEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("persistent_enabled", false)

    fun setPersistentEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("persistent_enabled", enabled).apply()
    }

    fun eveningEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("evening_enabled", false)

    fun setEveningEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("evening_enabled", enabled).apply()
    }

    fun eveningHour(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("evening_hour", 19)

    fun setEveningHour(context: Context, hour: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("evening_hour", hour).apply()
    }

    /** Hold non-severe notifications between 23:00 and 07:00 (they post with
     *  the first worker run after quiet time ends); severe alerts break through. */
    fun quietTimeEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("quiet_time_enabled", false)

    fun setQuietTimeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("quiet_time_enabled", enabled).apply()
    }

    fun isQuietTime(now: LocalTime = LocalTime.now()): Boolean =
        now.hour >= 23 || now.hour < 7

    // Condition-based alerts (frost/wind/UV/AQI/pollen): per-kind enable +
    // level index into the threshold lists in WeatherRefreshWorker.
    fun conditionEnabled(context: Context, kind: String, default: Boolean): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("cond_${kind}_enabled", default)

    fun setConditionEnabled(context: Context, kind: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("cond_${kind}_enabled", enabled).apply()
    }

    fun conditionLevel(context: Context, kind: String, defaultIndex: Int): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("cond_${kind}_level", defaultIndex)

    fun setConditionLevel(context: Context, kind: String, index: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("cond_${kind}_level", index).apply()
    }
}

/** Optional ongoing "current weather" shade notification (Breezy-style),
 *  refreshed by the worker and by in-app refreshes while enabled. */
object PersistentWeatherNotification {
    private const val CHANNEL_ID = "current_weather"
    private const val NOTIF_ID = 9100

    fun update(context: Context, data: WeatherData, units: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(CHANNEL_ID, "Current weather", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Ongoing current conditions at a glance"
            channel.setShowBadge(false)
            manager.createNotificationChannel(channel)
        }
        val tempUnit = if (units == "us") "°F" else "°C"
        val temp = data.currently["temperature"]?.toDoubleOrNull()?.let { "${kotlin.math.round(it).toInt()}$tempUnit" } ?: "—"
        val condition = data.currently["summary"]?.ifBlank { null }
            ?: (data.currently["icon"] ?: "").replace('-', ' ').replaceFirstChar { it.uppercase() }.ifBlank { "Weather" }
        val today = data.daily.firstOrNull()
        val parts = mutableListOf<String>()
        today?.let { day ->
            val hi = day.tempHigh?.let { "H ${kotlin.math.round(it).toInt()}°" }
            val lo = day.tempLow?.let { "L ${kotlin.math.round(it).toInt()}°" }
            listOfNotNull(hi, lo).takeIf { it.isNotEmpty() }?.let { parts += it.joinToString(" ") }
        }
        val nowEpoch = System.currentTimeMillis() / 1000
        data.hourly.drop(1).firstOrNull { entry ->
            entry.epoch in (nowEpoch + 1)..(nowEpoch + 12 * 3600) &&
                ((entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0) >= 0.5)
        }?.let { entry ->
            val label = Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
            parts += "Rain likely ~$label"
        }
        val openIntent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPi = PendingIntent.getActivity(context, 9201, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$temp $condition")
            .setContentText(parts.joinToString(" · "))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .setAutoCancel(false)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted yet.
        }
    }

    fun clear(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIF_ID)
    }
}

/** Severity ranking for the minimum-severity notification filter. */
private fun severityRank(severity: String?): Int = when {
    severity.isNullOrBlank() -> 2
    severity.contains("extreme", ignoreCase = true) -> 4
    severity.contains("severe", ignoreCase = true) -> 3
    severity.contains("watch", ignoreCase = true) -> 3
    severity.contains("warning", ignoreCase = true) -> 3
    severity.contains("moderate", ignoreCase = true) -> 2
    severity.contains("advisory", ignoreCase = true) -> 1
    severity.contains("statement", ignoreCase = true) -> 1
    severity.contains("minor", ignoreCase = true) -> 1
    else -> 2
}

private fun severityPasses(severity: String?, minSetting: String): Boolean {
    val minRank = when (minSetting) {
        "minor" -> 1
        "moderate" -> 2
        "severe" -> 3
        else -> 0
    }
    return severityRank(severity) >= minRank
}

/**
 * Periodic background refresh: fetches fresh Pirate Weather data, updates the
 * on-device cache (so the UI/widget-less app opens with recent data), and
 * notifies when the set of active alerts changes.
 */
class WeatherRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val ctx = applicationContext
            val securePrefs = EncryptedSharedPreferences.create(
                "walker_weather_secure",
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                ctx,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            val apiKey = securePrefs.getString("api_key", "") ?: ""
            val lat = securePrefs.getString("latitude", "") ?: ""
            val lon = securePrefs.getString("longitude", "") ?: ""
            val units = securePrefs.getString("units", "si") ?: "si"
            val storedProvider = securePrefs.getString("provider", "pirate") ?: "pirate"
            val owmKey = securePrefs.getString("owm_key", "") ?: ""
            val providerKey = securePrefs.getString("provider_key_$storedProvider", "") ?: ""
            val provider = when {
                storedProvider == "pirate" && apiKey.isBlank() -> "openmeteo"
                storedProvider == "openweather" && owmKey.isBlank() -> "openmeteo"
                ExtraProviders.keyRequired(storedProvider) && providerKey.isBlank() -> "openmeteo"
                else -> storedProvider
            }
            if ((provider == "pirate" && apiKey.isBlank()) || (provider == "openweather" && owmKey.isBlank()) || lat.isBlank() || lon.isBlank()) return@withContext Result.success()

            val omModel = ctx.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getString("openmeteo_model", "") ?: ""
            val raw = WeatherApi.fetchRaw(apiKey, lat, lon, units, provider, owmKey, omModel, providerKey)
            val parsed = WeatherApi.parse(raw, units)
            val data = WeatherApi.mergeFallbackAlerts(parsed, provider, lat, lon)
            WeatherApi.saveCache(ctx, raw)
            com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(ctx)
            if (AutoRefresh.persistentEnabled(ctx)) {
                PersistentWeatherNotification.update(ctx, data, units)
            } else {
                PersistentWeatherNotification.clear(ctx)
            }
            runCatching { Gadgetbridge.maybeSend(ctx, data, units, provider) }

            val prefs = ctx.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE)
            // Flush any quiet-time-held notification now that it's morning again.
            prefs.getString("pending_title", null)?.let { pendingTitle ->
                if (!AutoRefresh.isQuietTime()) {
                    val pendingBody = prefs.getString("pending_body", "") ?: ""
                    val pendingId = prefs.getInt("pending_id", 9202)
                    val pendingSection = prefs.getString("pending_section", "")?.takeIf { it.isNotBlank() }
                    val pendingRank = prefs.getInt("pending_rank", 2)
                    prefs.edit()
                        .remove("pending_title").remove("pending_body").remove("pending_id")
                        .remove("pending_section").remove("pending_rank")
                        .apply()
                    notify(ctx, pendingTitle, pendingBody, pendingId, pendingSection, pendingRank)
                }
            }
            // Rain-starting notification: first upcoming hour at >=50% precip
            // chance within 3 hours (mirrors the in-app rain-starting card),
            // notified once per rain-start time.
            if (AutoRefresh.rainNotificationsEnabled(ctx)) {
                fun prob(entry: HourEntry): Double =
                    entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                val nowEpoch = System.currentTimeMillis() / 1000
                var rainHour: HourEntry? = null
                for (i in data.hourly.indices) {
                    val entry = data.hourly[i]
                    if (entry.epoch <= nowEpoch) continue
                    if (entry.epoch > nowEpoch + 3 * 3600) break
                    if (prob(entry) >= 0.5) {
                        val prev = data.hourly.getOrNull(i - 1)
                        if (prev == null || prob(prev) < 0.5) rainHour = entry
                        break
                    }
                }
                if (rainHour != null) {
                    val dedupeKey = "rain_notified_${rainHour.epoch}"
                    if (!prefs.getBoolean(dedupeKey, false)) {
                        val pct = kotlin.math.round(prob(rainHour) * 100).toInt()
                        val timeLabel = Instant.ofEpochSecond(rainHour.epoch).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault()))
                        val title = "Rain starting soon 🌧"
                        val body = "Rain likely starting around $timeLabel ($pct% chance)."
                        val posted = notify(ctx, title, body, ("rain" + rainHour.epoch).hashCode())
                        if (posted && AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                            Speaker.speak(ctx, "$title $body")
                        }
                        prefs.edit().putBoolean(dedupeKey, true).apply()
                    }
                }
            }
            // Rain-stopping notification: after an upcoming rainy hour, the
            // first hour back below 50% (with the next hour also dry-ish).
            if (AutoRefresh.rainNotificationsEnabled(ctx)) {
                fun probStop(entry: HourEntry): Double =
                    entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                val nowEpochStop = System.currentTimeMillis() / 1000
                val rainyIdx = data.hourly.indexOfFirst { it.epoch > nowEpochStop && probStop(it) >= 0.5 }
                if (rainyIdx >= 0) {
                    var stopHour: HourEntry? = null
                    for (j in rainyIdx + 1 until data.hourly.size) {
                        val entry = data.hourly[j]
                        if (entry.epoch > nowEpochStop + 8 * 3600) break
                        val next = data.hourly.getOrNull(j + 1)
                        if (probStop(entry) < 0.5 && (next == null || probStop(next) < 0.5)) {
                            stopHour = entry
                            break
                        }
                    }
                    if (stopHour != null) {
                        val dedupeKey = "rain_stop_notified_${stopHour.epoch}"
                        if (!prefs.getBoolean(dedupeKey, false)) {
                            val pct = kotlin.math.round(probStop(stopHour) * 100).toInt()
                            val timeLabel = Instant.ofEpochSecond(stopHour.epoch).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault()))
                            val title = "Rain ending soon 🌤"
                            val body = "Rain likely easing off around $timeLabel ($pct% chance then). Dry window ahead."
                            val posted = notify(ctx, title, body, ("rainstop" + stopHour.epoch).hashCode())
                            if (posted && AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                                Speaker.speak(ctx, "$title $body")
                            }
                            prefs.edit().putBoolean(dedupeKey, true).apply()
                        }
                    }
                }
            }
            // Alert starts-soon heads-up: an alert whose window opens within the hour.
            if (AutoRefresh.notificationsEnabled(ctx)) {
                val nowEpochAlert = System.currentTimeMillis() / 1000
                val soon = data.alerts.firstOrNull {
                    it.startEpoch in (nowEpochAlert + 1)..(nowEpochAlert + 3600) &&
                        severityPasses(it.severity, AutoRefresh.alertMinSeverity(ctx))
                }
                if (soon != null) {
                    val dedupeKey = "alert_soon_${soon.startEpoch}_${soon.title.hashCode()}"
                    if (!prefs.getBoolean(dedupeKey, false)) {
                        val timeLabel = Instant.ofEpochSecond(soon.startEpoch).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault()))
                        val title = "Weather alert starting soon ⚠️"
                        val body = "${soon.title} begins around $timeLabel."
                        val posted = notify(ctx, title, body, ("alertsoon" + dedupeKey).hashCode(),
                            section = "alerts", severityRank = severityRank(soon.severity),
                            picture = NotificationArt.alertBitmap(soon.title, soon.severity))
                        if (posted && AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                            Speaker.speak(ctx, "$title $body")
                        }
                        prefs.edit().putBoolean(dedupeKey, true).apply()
                    }
                }
            }
            // Condition-based alerts (configurable thresholds, once per day
            // each): frost / wind gusts / UV / AQI / pollen, plus the legacy
            // heat threshold. Thresholds are canonical metric (°C, km/h);
            // hourly values are converted from the display units first.
            if (AutoRefresh.notificationsEnabled(ctx) || AutoRefresh.rainNotificationsEnabled(ctx)) {
                val todayEntry = data.daily.firstOrNull()
                val isUs = units == "us"
                val tempSuffix = if (isUs) "°F" else "°C"
                val dateKey = LocalDate.now().toString()
                val nowEpochSec = System.currentTimeMillis() / 1000
                suspend fun speakIfEnabled(text: String) {
                    if (AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                        Speaker.speak(ctx, text)
                    }
                }
                suspend fun postOnce(dedupeKey: String, title: String, body: String, rank: Int = 2) {
                    if (!prefs.getBoolean(dedupeKey, false)) {
                        val posted = notify(ctx, title, body, dedupeKey.hashCode(), severityRank = rank)
                        if (posted) speakIfEnabled("$title $body")
                        prefs.edit().putBoolean(dedupeKey, true).apply()
                    }
                }
                fun toC(v: Double): Double = if (isUs) (v - 32.0) * 5.0 / 9.0 else v
                fun gustKph(v: Double): Double = when (units) {
                    "us", "uk2" -> v * 1.60934
                    "ca" -> v
                    else -> v * 3.6
                }
                fun timeAt(epoch: Long): String =
                    Instant.ofEpochSecond(epoch).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
                // Frost: coldest hour in the next 14h at/below the level.
                if (AutoRefresh.conditionEnabled(ctx, "frost", true)) {
                    val levels = listOf(3.0, 0.0, -5.0, -10.0)
                    val thr = levels[AutoRefresh.conditionLevel(ctx, "frost", 1).coerceIn(levels.indices)]
                    val coldest = data.hourly
                        .filter { it.epoch in (nowEpochSec + 1)..(nowEpochSec + 14 * 3600) }
                        .maxByOrNull { -(it.temperature ?: Double.POSITIVE_INFINITY) }
                        ?.takeIf { it.temperature != null }
                    val coldestC = coldest?.temperature?.let { toC(it) }
                    if (coldest != null && coldestC != null && coldestC <= thr) {
                        val lowText = "${kotlin.math.round(coldest.temperature!!).toInt()}$tempSuffix"
                        postOnce("cond_frost_$dateKey", "Frost likely ❄",
                            "Low of $lowText around ${timeAt(coldest.epoch)}. Protect tender plants and pipes.")
                    }
                }
                // Wind gusts: strongest gust in the next 12h at/above the level.
                if (AutoRefresh.conditionEnabled(ctx, "wind", false)) {
                    val levels = listOf(40.0, 60.0, 80.0, 100.0)
                    val thr = levels[AutoRefresh.conditionLevel(ctx, "wind", 1).coerceIn(levels.indices)]
                    val gustiest = data.hourly
                        .filter { it.epoch in (nowEpochSec + 1)..(nowEpochSec + 12 * 3600) && it.windGust != null }
                        .maxByOrNull { gustKph(it.windGust!!) }
                    val gustVal = gustiest?.windGust?.let { gustKph(it) }
                    if (gustiest != null && gustVal != null && gustVal >= thr) {
                        val windDisp = when (units) {
                            "us", "uk2" -> "${kotlin.math.round(gustVal / 1.60934).toInt()} mph"
                            "ca" -> "${kotlin.math.round(gustVal).toInt()} km/h"
                            else -> "${kotlin.math.round(gustVal / 3.6).toInt()} m/s"
                        }
                        postOnce("cond_wind_$dateKey", "Strong gusts expected 💨",
                            "Gusts up to $windDisp around ${timeAt(gustiest.epoch)}.")
                    }
                }
                // UV: today's remaining peak at/above the level.
                if (AutoRefresh.conditionEnabled(ctx, "uv", false)) {
                    val levels = listOf(3.0, 6.0, 8.0)
                    val thr = levels[AutoRefresh.conditionLevel(ctx, "uv", 1).coerceIn(levels.indices)]
                    val today = LocalDate.now()
                    val peak = data.hourly
                        .filter { entry ->
                            entry.uvIndex != null && entry.epoch > nowEpochSec &&
                                Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).toLocalDate() == today
                        }
                        .maxByOrNull { it.uvIndex!! }
                    if (peak != null && (peak.uvIndex ?: 0.0) >= thr) {
                        postOnce("cond_uv_$dateKey", "High UV today ☀",
                            "UV index up to ${kotlin.math.round(peak.uvIndex!!).toInt()} around ${timeAt(peak.epoch)}. Use sunscreen.")
                    }
                }
                // AQI / pollen: needs an air-quality fetch (worker doesn't
                // otherwise load it).
                val needAqi = AutoRefresh.conditionEnabled(ctx, "aqi", false)
                val needPollen = AutoRefresh.conditionEnabled(ctx, "pollen", false)
                if (needAqi || needPollen) {
                    val la = lat.toDoubleOrNull()
                    val lo = lon.toDoubleOrNull()
                    val aqi = if (la == null || lo == null) null else
                        runCatching { WeatherApi.fetchAqi(la, lo) }.getOrNull()
                    if (needAqi && aqi?.aqi != null) {
                        val levels = listOf(51, 101, 151)
                        val thr = levels[AutoRefresh.conditionLevel(ctx, "aqi", 1).coerceIn(levels.indices)]
                        val v = aqi.aqi!!
                        if (v >= thr) {
                            postOnce("cond_aqi_$dateKey", "Poor air quality 🌫",
                                "AQI is $v today. Sensitive groups should limit prolonged outdoor exertion.")
                        }
                    }
                    if (needPollen) {
                        val top = aqi?.pollenTodayMax?.maxByOrNull { it.value }
                        if (top != null) {
                            val levels = listOf(10.0, 50.0, 200.0)
                            val thr = levels[AutoRefresh.conditionLevel(ctx, "pollen", 1).coerceIn(levels.indices)]
                            if (top.value >= thr) {
                                val lvl = when {
                                    top.value < 1 -> "None"; top.value < 10 -> "Low"
                                    top.value < 35 -> "Moderate"; top.value < 90 -> "High"; else -> "Very high"
                                }
                                postOnce("cond_pollen_$dateKey", "${top.key} pollen today 🌼",
                                    "${top.key} pollen is $lvl (${kotlin.math.round(top.value).toInt()} grains/m³ today). Allergy sufferers take care.")
                            }
                        }
                    }
                }
                // Legacy heat threshold for today (once per day).
                val high = todayEntry?.apparentHigh ?: todayEntry?.tempHigh
                high?.let { hi ->
                    if (hi >= if (isUs) 95.0 else 35.0) {
                        val key = "heat_$dateKey"
                        if (!prefs.getBoolean(key, false)) {
                            val title = "Heat today ☀"
                            val body = "High of ${kotlin.math.round(hi).toInt()}$tempSuffix expected. Stay hydrated and take care in the sun."
                            val posted = notify(ctx, title, body, ("heat" + dateKey).hashCode())
                            if (posted) speakIfEnabled("$title $body")
                            prefs.edit().putBoolean(key, true).apply()
                        }
                    }
                }
            }
            val fingerprint = WeatherApi.alertFingerprint(data)
            val previous = prefs.getString("alert_fingerprint", null)
            if (AutoRefresh.notificationsEnabled(ctx) && previous != null && fingerprint.isNotBlank() && fingerprint != previous) {
                val first = data.alerts.firstOrNull()
                val title = first?.title?.ifBlank { "Pirate Weather alert" } ?: "Pirate Weather alert"
                val body = listOf(first?.severity, first?.description)
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" — ")
                    .ifBlank { "A new weather alert is active. Open Walker Climate for details." }
                if (severityPasses(first?.severity, AutoRefresh.alertMinSeverity(ctx))) {
                    val posted = notify(ctx, title, body, fingerprint.hashCode(), section = "alerts",
                        severityRank = severityRank(first?.severity),
                        picture = first?.let { NotificationArt.alertBitmap(it.title, it.severity) })
                    if (posted && AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                        Speaker.speak(ctx, "$title. $body")
                    }
                }
            }
            // Alert cleared: active set went from non-empty to empty.
            if (AutoRefresh.notificationsEnabled(ctx) && !previous.isNullOrBlank() && fingerprint.isBlank()) {
                val title = "Weather alert ended ✅"
                val body = "The active weather alert has cleared."
                val posted = notify(ctx, title, body, ("cleared" + previous).hashCode())
                if (posted && AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                    Speaker.speak(ctx, "$title. $body")
                }
            }
            // Morning day preview: once per day, on the first worker run in the chosen preview hour.
            if (AutoRefresh.dayPreviewEnabled(ctx)) {
                val todayDate = LocalDate.now()
                if (LocalTime.now().hour == AutoRefresh.previewHour(ctx) && prefs.getString("last_preview_date", null) != todayDate.toString()) {
                    val day = data.daily.firstOrNull()
                    val tempUnit = if (units == "us") "°F" else "°C"
                    fun fmtTemp(v: Double?): String = v?.let { "${kotlin.math.round(it).toInt()}$tempUnit" } ?: "—"
                    val rainHour = data.hourly.firstOrNull { (it.precipProbability ?: 0.0) >= 0.3 }
                    val parts = mutableListOf<String>()
                    if (day != null) parts += "High ${fmtTemp(day.tempHigh)} · Low ${fmtTemp(day.tempLow)}"
                    if (rainHour != null) {
                        val rainTime = Instant.ofEpochSecond(rainHour.epoch).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("h a", Locale.ROOT))
                        parts += "Rain likely around $rainTime"
                    }
                    if (data.alerts.isNotEmpty()) parts += "${data.alerts.size} weather alert(s) active"
                    if (parts.isNotEmpty()) {
                        val title = "Today's weather 🌤️"
                        val body = parts.joinToString(". ") + "."
                        val posted = notify(ctx, title, body, ("preview" + todayDate).hashCode(),
                            picture = NotificationArt.weatherBitmap(data, units, day))
                        if (posted && AutoRefresh.speakEnabled(ctx) && !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))) {
                            Speaker.speak(ctx, "$title. $body")
                        }
                        prefs.edit().putString("last_preview_date", todayDate.toString()).apply()
                    }
                }
            }
            // Evening tomorrow-outlook summary: once per evening at the
            // chosen hour, only when tomorrow differs notably from today
            // (much colder/warmer, much wetter/drier) — avoids nightly spam.
            if (AutoRefresh.eveningEnabled(ctx)) {
                val todayDate = LocalDate.now()
                if (LocalTime.now().hour == AutoRefresh.eveningHour(ctx) &&
                    prefs.getString("last_evening_date", null) != todayDate.toString()
                ) {
                    val today = data.daily.getOrNull(0)
                    val tomorrow = data.daily.getOrNull(1)
                    if (today != null && tomorrow != null) {
                        fun toC(v: Double): Double = if (units == "us") (v - 32.0) * 5.0 / 9.0 else v
                        fun normProb(day: DayEntry): Double =
                            day.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                        val tempUnit = if (units == "us") "°F" else "°C"
                        fun fmtTemp(v: Double?): String = v?.let { "${kotlin.math.round(it).toInt()}$tempUnit" } ?: "—"
                        val notes = mutableListOf<String>()
                        val dHigh = tomorrow.tempHigh?.let { th -> today.tempHigh?.let { toC(th) - toC(it) } }
                        if (dHigh != null) when {
                            dHigh <= -5.0 -> notes += "Much colder than today"
                            dHigh >= 5.0 -> notes += "Much warmer than today"
                        }
                        val tomAccumMm = tomorrow.precipAccumulation?.let { if (units == "us") it * 25.4 else it }
                        val tomP = normProb(tomorrow)
                        val todayP = normProb(today)
                        when {
                            (tomAccumMm != null && tomAccumMm >= 5.0) || (tomP >= 0.7 && todayP <= 0.4) ->
                                notes += "Rain likely tomorrow"
                            tomP <= 0.2 && todayP >= 0.5 -> notes += "Much drier than today"
                        }
                        if (notes.isNotEmpty()) {
                            val title = "Tomorrow's weather 🌥"
                            val body = "Tomorrow: High ${fmtTemp(tomorrow.tempHigh)} · Low ${fmtTemp(tomorrow.tempLow)}. " +
                                notes.joinToString(". ") + "."
                            val posted = notify(ctx, title, body, ("evening" + todayDate).hashCode(),
                                picture = NotificationArt.weatherBitmap(data, units, tomorrow))
                            if (posted && AutoRefresh.speakEnabled(ctx) &&
                                !(AutoRefresh.honorDndEnabled(ctx) && Speaker.isDndOn(ctx))
                            ) {
                                Speaker.speak(ctx, "$title. $body")
                            }
                        }
                    }
                    prefs.edit().putString("last_evening_date", todayDate.toString()).apply()
                }
            }
            prefs.edit().putString("alert_fingerprint", fingerprint).apply()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    /** Posts a notification, honouring quiet time (23:00–07:00 holds
     *  non-severe items for the next morning run). Severity rank (see
     *  severityRank) picks the channel: >=3 severe (high importance,
     *  strong haptic pattern), 2 moderate (short pattern), else default.
     *  Returns true when actually posted (callers gate speech on this). */
    private fun notify(
        context: Context, title: String, body: String, id: Int, section: String? = null,
        severityRank: Int = 2, picture: Bitmap? = null
    ): Boolean {
        val prefs = context.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE)
        if (AutoRefresh.quietTimeEnabled(context) && AutoRefresh.isQuietTime() && severityRank < 3) {
            prefs.edit()
                .putString("pending_title", title)
                .putString("pending_body", body)
                .putInt("pending_id", id)
                .putString("pending_section", section ?: "")
                .putInt("pending_rank", severityRank)
                .apply()
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        fun ensureChannel(channelId: String, name: String, importance: Int, pattern: LongArray?) {
            if (manager.getNotificationChannel(channelId) == null) {
                val channel = NotificationChannel(channelId, name, importance)
                channel.description = "New weather alerts for your location"
                if (pattern != null) {
                    channel.enableVibration(true)
                    channel.vibrationPattern = pattern
                }
                manager.createNotificationChannel(channel)
            }
        }
        ensureChannel("weather_alerts", "Weather alerts", NotificationManager.IMPORTANCE_DEFAULT, null)
        ensureChannel("weather_alerts_moderate", "Weather alerts (moderate)", NotificationManager.IMPORTANCE_DEFAULT,
            longArrayOf(0, 180, 90, 180))
        ensureChannel("weather_alerts_severe", "Severe weather alerts", NotificationManager.IMPORTANCE_HIGH,
            longArrayOf(0, 500, 120, 500, 120, 800))
        val channelId = when {
            severityRank >= 3 -> "weather_alerts_severe"
            severityRank == 2 -> "weather_alerts_moderate"
            else -> "weather_alerts"
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (section != null) putExtra("open_section", section)
        }
        val openPi = PendingIntent.getActivity(context, 9200, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(if (severityRank >= 3) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPi)
            .setAutoCancel(true)
        if (picture != null) {
            builder.setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).setSummaryText(body))
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }
        return try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
            true
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted yet.
            false
        }
    }
}
