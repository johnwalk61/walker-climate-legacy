package com.walker.walkerweather.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.unit.ColorProvider
import androidx.glance.unit.FixedColorProvider
import androidx.glance.LocalSize
import androidx.compose.runtime.remember
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.width
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.walker.walkerweather.MainActivity
import com.walker.walkerweather.WeatherApi
import com.walker.walkerweather.WeatherData
import kotlin.math.roundToInt

/** Per-widget-instance place chosen in the widget configuration screen. */
val WidgetPlaceNameKey = stringPreferencesKey("widget_place_name")
val WidgetPlaceLatitudeKey = stringPreferencesKey("widget_place_latitude")
val WidgetPlaceLongitudeKey = stringPreferencesKey("widget_place_longitude")

/** Reverse-geocode a place name ("Toronto, Ontario") for widget labels when
 *  the configured name is missing or the generic "Main location" fallback. */
private suspend fun resolveWidgetPlaceName(context: Context, latitude: Double, longitude: Double): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val results = android.location.Geocoder(context, java.util.Locale.getDefault())
                .getFromLocation(latitude, longitude, 1)
            val place = results?.firstOrNull()
            listOfNotNull(place?.locality ?: place?.subAdminArea, place?.adminArea)
                .filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

/** Home-screen widget: current temperature/condition, today's high/low, next precip chance. */
class WalkerWeatherWidget : GlanceAppWidget() {
    // Exact gives us the real size on every resize (like Overcast), so the
    // temperature bitmap and forecast strip can be sized to fit.
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact


    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Per-instance place (set by ConfigureWidgetActivity); falls back to
        // the main cached location when this widget instance has none chosen.
        val glancePrefs = getAppWidgetState<Preferences>(context, id)
        val placeName = glancePrefs[WidgetPlaceNameKey]
        val placeLat = glancePrefs[WidgetPlaceLatitudeKey]?.toDoubleOrNull()
        val placeLon = glancePrefs[WidgetPlaceLongitudeKey]?.toDoubleOrNull()
        val securePrefs = EncryptedSharedPreferences.create(
            "walker_weather_secure",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        val widgetUnits = securePrefs.getString("units", "si") ?: "si"
        val widgetOwmKey = securePrefs.getString("owm_key", "") ?: ""
        val cachedData = WeatherApi.loadCache(context)?.first?.let { raw ->
            runCatching { WeatherApi.parse(raw, widgetUnits) }.getOrNull()
        }
        val data = if (placeLat != null && placeLon != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val apiKey = securePrefs.getString("api_key", "") ?: ""
                    val storedProvider = securePrefs.getString("provider", "pirate") ?: "pirate"
                    val provider = when {
                        storedProvider == "pirate" && apiKey.isBlank() -> "openmeteo"
                        storedProvider == "openweather" && widgetOwmKey.isBlank() -> "openmeteo"
                        else -> storedProvider
                    }
                    val raw = WeatherApi.fetchRaw(
                        apiKey,
                        "%.5f".format(java.util.Locale.ROOT, placeLat),
                        "%.5f".format(java.util.Locale.ROOT, placeLon),
                        widgetUnits,
                        provider,
                        widgetOwmKey
                    )
                    WeatherApi.parse(raw, widgetUnits)
                }.getOrNull()
            } ?: cachedData
        } else {
            cachedData
        }
        val temp = data?.currently?.get("temperature")?.toDoubleOrNull()
        val icon = data?.currently?.get("icon") ?: ""
        val (emoji, label) = conditionDisplay(icon)
        val today = data?.daily?.firstOrNull()
        val nextPrecip = data?.hourly?.firstOrNull()?.precipProbability
        val bgMode = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_background", "theme") ?: "theme"
        val stripMode = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_forecast_strip", "hours") ?: "hours"
        val iconStyle = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("weather_icon_style", "emoji") ?: "emoji"
        // Foreground darkness follows the chosen widget background, not the
        // system theme — otherwise a Light background in system night mode
        // ended up with white text/icons on a light surface.
        val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val themePrefs = context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE)
        val themeDark = if (themePrefs.contains("dark_theme")) {
            themePrefs.getBoolean("dark_theme", systemNight)
        } else {
            systemNight
        }
        val useLightText = when (bgMode) {
            "light" -> false
            "dark", "translucent", "sky", "transparent" -> true
            else -> themeDark
        }

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = when (bgMode) {
                    "dark" -> FixedColorProvider(Color(0xFF10151D))
                    "light" -> FixedColorProvider(Color(0xFFF4F8FB))
                    "translucent" -> FixedColorProvider(Color(0x99000000))
                    "transparent", "sky" -> null
                    else -> FixedColorProvider(if (themeDark) Color(0xFF141218) else Color(0xFFFFFBFE))
                }
                Box(GlanceModifier.fillMaxSize()) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                ) {
                    if (data == null || temp == null) {
                        Text(
                            text = "Open Walker Climate to load",
                            style = TextStyle(
                                color = subColor,
                                fontSize = 13.sp,
                            ),
                        )
                    } else {
                        // Scale the tall temperature to the actual widget height.
                        val widgetSize = LocalSize.current
                        // Wide widgets (>=300dp) use a time-left / temp-right layout.
                        val isWide = widgetSize.width >= 300.dp
                        // Like Overcast: the forecast strip gets a share of the height
                        // once the widget is tall enough; temperature takes the rest.
                        // The strip only appears at >=120dp, and its height is
                        // capped so the hero row always keeps ~48dp (image +
                        // second line) — otherwise at some heights the date/
                        // condition line overflowed the hero row and was
                        // clipped in half at the widget's bottom edge.
                        val showStrip = stripMode != "off" && widgetSize.height >= 120.dp
                        val desiredStripHeight = (widgetSize.height * 0.48f).coerceIn(76.dp, 92.dp)
                        val maxStripHeight = (widgetSize.height - 85.dp).coerceAtLeast(32.dp)
                        val forecastHeight = if (showStrip) desiredStripHeight.coerceAtMost(maxStripHeight) else 0.dp
                        // Actual strip chrome: 6dp spacer + 1dp divider + 6dp spacer.
                        val stripOverhead = if (showStrip) 13.dp else 0.dp
                        // Wide mode puts the second line inside the hero row,
                        // so it needs almost no reserve below it.
                        val labelsReserve = if (isWide) 8.dp else 40.dp
                        val tempHeight = (widgetSize.height - 24.dp - labelsReserve - forecastHeight - stripOverhead).coerceAtLeast(28.dp)
                        // True hero-row height left after padding/strip, and the
                        // image height that leaves room for the second line
                        // (~18dp) inside it. Wide time/temp images use this so
                        // image + second line can never overflow the row.
                        val heroAvailHeight = (widgetSize.height - 24.dp - stripOverhead - forecastHeight).coerceAtLeast(34.dp)
                        val heroImageHeight = (heroAvailHeight - 18.dp).coerceAtLeast(16.dp)
                        val tempBitmap = remember(temp, widgetSize, bgMode) {
                            val density = context.resources.displayMetrics.density
                            runCatching {
                                renderTallTemperature(
                                    context = context,
                                    temperature = "${temp.roundToInt()}°",
                                    maxWidthPx = (widgetSize.width.value * density * 0.9f).toInt(),
                                    maxHeightPx = (tempHeight.value * density).toInt(),
                                    color = if (useLightText) 0xFFFFFFFF.toInt() else 0xFF1A1C1E.toInt()
                                )
                            }.getOrNull()
                        }
                        val nowEpoch = System.currentTimeMillis() / 1000
                        val timeBitmap = remember(nowEpoch / 60, widgetSize, bgMode) {
                            val density = context.resources.displayMetrics.density
                            runCatching {
                                renderTallTemperature(
                                    context = context,
                                    temperature = epochTimeLabel(nowEpoch, "h:mm"),
                                    maxWidthPx = (widgetSize.width.value * density * 0.42f).toInt(),
                                    maxHeightPx = (tempHeight.value * density * 0.85f).toInt(),
                                    color = if (useLightText) 0xFFFFFFFF.toInt() else 0xFF1A1C1E.toInt()
                                )
                            }.getOrNull()
                        }
                        Row(
                            modifier = GlanceModifier.defaultWeight()
                                .then(if (isWide) GlanceModifier.fillMaxWidth() else GlanceModifier),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isWide) {
                                Column(horizontalAlignment = Alignment.Start) {
                                    if (timeBitmap != null) {
                                        Image(
                                            provider = ImageProvider(timeBitmap),
                                            contentDescription = null,
                                            modifier = GlanceModifier.height(heroImageHeight)
                                        )
                                    } else {
                                        Text(
                                            epochTimeLabel(System.currentTimeMillis() / 1000, "h:mm"),
                                            style = TextStyle(color = contentColor, fontSize = (heroImageHeight.value * 0.7f).sp, fontWeight = FontWeight.Bold)
                                        )
                                    }
                                    Text(
                                        epochTimeLabel(System.currentTimeMillis() / 1000, "EEE, MMM d"),
                                        style = TextStyle(color = subColor, fontSize = 11.sp)
                                    )
                                }
                                Spacer(modifier = GlanceModifier.defaultWeight())
                            } else when (iconStyle) {
                                "none" -> {}
                                "symbols" -> {
                                    Text(
                                        text = symbolFor(icon),
                                        modifier = GlanceModifier.padding(bottom = (tempHeight * 0.05f)),
                                        style = TextStyle(
                                            color = contentColor,
                                            fontSize = (tempHeight.value * 0.34f).sp,
                                        ),
                                    )
                                    Spacer(modifier = GlanceModifier.width(6.dp))
                                }
                                "drawn" -> {
                                    val glyphBitmap = remember(icon, tempHeight, useLightText) {
                                        val density = context.resources.displayMetrics.density
                                        runCatching {
                                            renderWeatherGlyphBitmap(
                                                icon = icon,
                                                sizePx = (tempHeight.value * density * 0.8f).toInt().coerceAtLeast(1),
                                                lightText = useLightText
                                            )
                                        }.getOrNull()
                                    }
                                    if (glyphBitmap != null) {
                                        Image(
                                            provider = ImageProvider(glyphBitmap),
                                            contentDescription = null,
                                            modifier = GlanceModifier.height(tempHeight * 0.8f)
                                        )
                                    } else {
                                        Text(
                                            text = emoji,
                                        modifier = GlanceModifier.padding(bottom = (tempHeight * 0.05f)),
                                            style = TextStyle(
                                                color = contentColor,
                                                fontSize = (tempHeight.value * 0.34f).sp,
                                            ),
                                        )
                                    }
                                    Spacer(modifier = GlanceModifier.width(6.dp))
                                }
                                else -> {
                                    Text(
                                        text = emoji,
                                        modifier = GlanceModifier.padding(bottom = (tempHeight * 0.05f)),
                                        style = TextStyle(
                                            color = contentColor,
                                            fontSize = (tempHeight.value * 0.34f).sp,
                                        ),
                                    )
                                    Spacer(modifier = GlanceModifier.width(6.dp))
                                }
                            }
                            if (isWide) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (iconStyle != "none") {
                                            Text(emoji, style = TextStyle(color = contentColor, fontSize = 22.sp))
                                            Spacer(modifier = GlanceModifier.width(6.dp))
                                        }
                                        if (tempBitmap != null) {
                                            Image(
                                                provider = ImageProvider(tempBitmap),
                                                contentDescription = null,
                                                modifier = GlanceModifier.height(heroImageHeight)
                                            )
                                        } else {
                                            Text(
                                                "${temp.roundToInt()}°",
                                                style = TextStyle(
                                                    color = contentColor,
                                                    fontSize = (heroImageHeight.value * 0.7f).sp,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                            )
                                        }
                                    }
                                    Text(
                                        "$label · H ${today?.tempHigh?.roundToInt() ?: "—"}° L ${today?.tempLow?.roundToInt() ?: "—"}°",
                                        style = TextStyle(color = subColor, fontSize = 12.sp),
                                    )
                                }
                            } else if (tempBitmap != null) {
                                Image(
                                    provider = ImageProvider(tempBitmap),
                                    contentDescription = null,
                                    modifier = GlanceModifier.fillMaxHeight()
                                )
                            } else {
                                Text(
                                    text = "${temp.roundToInt()}°",
                                    style = TextStyle(
                                        color = contentColor,
                                        fontSize = (tempHeight.value * 0.5f).sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                )
                            }
                        }
                        if (!isWide) {
                            Text(
                                text = "$label · H ${today?.tempHigh?.roundToInt() ?: "—"}° L ${today?.tempLow?.roundToInt() ?: "—"}°",
                                style = TextStyle(
                                    color = subColor,
                                    fontSize = 13.sp,
                                ),
                            )
                        }
                        if (showStrip) {
                            Spacer(modifier = GlanceModifier.height(6.dp))
                            Box(GlanceModifier.fillMaxWidth().height(1.dp).background(subColor)) {}
                            Spacer(modifier = GlanceModifier.height(6.dp))
                            if (stripMode == "hours") {
                                val sparkValues = data.hourly.drop(1).take(12).mapNotNull { it.temperature }
                                val sparkBitmap = remember(sparkValues, useLightText) {
                                    val density = context.resources.displayMetrics.density
                                    runCatching {
                                        renderSparklineBitmap(
                                            values = sparkValues,
                                            colorInt = if (useLightText) 0xFFFFFFFF.toInt() else 0xFF1A1C1E.toInt(),
                                            widthPx = (widgetSize.width.value * density * 0.92f).toInt().coerceAtLeast(2),
                                            heightPx = (14 * density).toInt().coerceAtLeast(2)
                                        )
                                    }.getOrNull()
                                }
                                if (!isWide && forecastHeight >= 88.dp && sparkBitmap != null && sparkValues.size >= 2) {
                                    Image(
                                        provider = ImageProvider(sparkBitmap),
                                        contentDescription = null,
                                        modifier = GlanceModifier.fillMaxWidth().height(14.dp)
                                    )
                                    Spacer(modifier = GlanceModifier.height(2.dp))
                                }
                                Row(
                                    GlanceModifier.fillMaxWidth().height((forecastHeight - if (!isWide && forecastHeight >= 88.dp && sparkBitmap != null && sparkValues.size >= 2) 16.dp else 0.dp).coerceAtLeast(32.dp))
                                        .clickable(
                                            androidx.glance.appwidget.action.actionStartActivity(
                                                Intent(context, MainActivity::class.java).apply {
                                                    putExtra("open_section", "hourly")
                                                    setData(android.net.Uri.parse("walkerweather://hourly"))
                                                }
                                            )
                                        ),
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    data.hourly.drop(1).take((widgetSize.width.value / 68f).toInt().coerceIn(3, 12)).forEach { hour ->
                                        val (hEmoji, _) = conditionDisplay(hour.icon)
                                        Column(
                                            modifier = GlanceModifier.defaultWeight(),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(hEmoji, style = TextStyle(color = contentColor, fontSize = 18.sp))
                                            Text(
                                                "${hour.temperature?.roundToInt() ?: "—"}°",
                                                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            )
                                            hour.precipProbability?.let { p ->
                                                val pct = (if (p <= 1.0) p * 100 else p).roundToInt()
                                                Text("💧$pct%", style = TextStyle(color = subColor, fontSize = 11.sp))
                                            }
                                            Text(
                                                epochTimeLabel(hour.epoch, "h a"),
                                                style = TextStyle(color = subColor, fontSize = 12.sp)
                                            )
                                        }
                                    }
                                }
                            } else {
                                // Daily strip: include today while its daytime
                                // is still ahead; once the sun has set (today's
                                // sunset, or 20:00 fallback), the first column
                                // switches to tomorrow. Also self-corrects for
                                // a stale cache whose first day is yesterday.
                                val firstDayIndex = data.daily.firstOrNull()?.let { first ->
                                    val cutoff = if (first.sunsetEpoch > 0) {
                                        first.sunsetEpoch
                                    } else {
                                        val d = java.time.Instant.ofEpochSecond(first.epoch)
                                            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                                        d.atTime(20, 0).atZone(java.time.ZoneId.systemDefault()).toEpochSecond()
                                    }
                                    if (nowEpoch >= cutoff) 1 else 0
                                } ?: 0
                                Row(
                                    GlanceModifier.fillMaxWidth().height(forecastHeight)
                                        .clickable(
                                            androidx.glance.appwidget.action.actionStartActivity(
                                                Intent(context, MainActivity::class.java).apply {
                                                    putExtra("open_section", "daily")
                                                    setData(android.net.Uri.parse("walkerweather://daily"))
                                                }
                                            )
                                        ),
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    data.daily.drop(firstDayIndex).take((widgetSize.width.value / 76f).toInt().coerceIn(2, 10)).forEach { day ->
                                        val (dEmoji, _) = conditionDisplay(day.icon)
                                        Column(
                                            modifier = GlanceModifier.defaultWeight(),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                epochTimeLabel(day.epoch, "EEE d"),
                                                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            )
                                            Text(dEmoji, style = TextStyle(color = contentColor, fontSize = 18.sp))
                                            Text(
                                                "${day.tempHigh?.roundToInt() ?: "—"}°/${day.tempLow?.roundToInt() ?: "—"}°",
                                                style = TextStyle(color = subColor, fontSize = 13.sp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherWidget().updateAll(context)
        }
    }
}

/** Compact lock-screen widget: current temp/condition, today's H/L and next
 *  precip chance. Uses the same per-instance place configuration as the
 *  home-screen widget. */
class WalkerWeatherLockscreenWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val glancePrefs = getAppWidgetState<Preferences>(context, id)
        val placeName = glancePrefs[WidgetPlaceNameKey]
        val placeLat = glancePrefs[WidgetPlaceLatitudeKey]?.toDoubleOrNull()
        val placeLon = glancePrefs[WidgetPlaceLongitudeKey]?.toDoubleOrNull()
        val resolvedPlaceName = if ((placeName.isNullOrBlank() || placeName == "Main location") && placeLat != null && placeLon != null) {
            resolveWidgetPlaceName(context, placeLat, placeLon) ?: placeName
        } else {
            placeName
        }
        val securePrefs = EncryptedSharedPreferences.create(
            "walker_weather_secure",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        val widgetUnits = securePrefs.getString("units", "si") ?: "si"
        val widgetOwmKey = securePrefs.getString("owm_key", "") ?: ""
        val cachedData = WeatherApi.loadCache(context)?.first?.let { raw ->
            runCatching { WeatherApi.parse(raw, widgetUnits) }.getOrNull()
        }
        val data = if (placeLat != null && placeLon != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val apiKey = securePrefs.getString("api_key", "") ?: ""
                    val storedProvider = securePrefs.getString("provider", "pirate") ?: "pirate"
                    val provider = when {
                        storedProvider == "pirate" && apiKey.isBlank() -> "openmeteo"
                        storedProvider == "openweather" && widgetOwmKey.isBlank() -> "openmeteo"
                        else -> storedProvider
                    }
                    val raw = WeatherApi.fetchRaw(
                        apiKey,
                        "%.5f".format(java.util.Locale.ROOT, placeLat),
                        "%.5f".format(java.util.Locale.ROOT, placeLon),
                        widgetUnits,
                        provider,
                        widgetOwmKey
                    )
                    WeatherApi.parse(raw, widgetUnits)
                }.getOrNull()
            } ?: cachedData
        } else {
            cachedData
        }
        val temp = data?.currently?.get("temperature")?.toDoubleOrNull()
        val icon = data?.currently?.get("icon") ?: ""
        val (emoji, label) = conditionDisplay(icon)
        val today = data?.daily?.firstOrNull()
        val nextPrecip = data?.hourly?.firstOrNull()?.precipProbability

        provideContent {
            GlanceTheme {
                Box(
                    GlanceModifier.fillMaxSize()
                        .background(GlanceTheme.colors.surface)
                        .padding(10.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (data == null || temp == null) {
                        Text(
                            "Open Walker Climate to load",
                            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
                        )
                    } else {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(emoji, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 20.sp))
                                Spacer(modifier = GlanceModifier.width(6.dp))
                                Text(
                                    "${temp.roundToInt()}°",
                                    style = TextStyle(
                                        color = GlanceTheme.colors.onSurface,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Spacer(modifier = GlanceModifier.width(8.dp))
                                Column {
                                    Text(label, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                                    Text(
                                        "H ${today?.tempHigh?.roundToInt() ?: "—"}° L ${today?.tempLow?.roundToInt() ?: "—"}°",
                                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp)
                                    )
                                }
                            }
                            val footerParts = mutableListOf<String>()
                            if (!resolvedPlaceName.isNullOrBlank()) footerParts += resolvedPlaceName
                            nextPrecip?.let { p ->
                                val pct = if (p <= 1.0) p * 100 else p
                                footerParts += "💧${pct.roundToInt()}%"
                            }
                            if (footerParts.isNotEmpty()) {
                                Text(
                                    footerParts.joinToString(" · "),
                                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

class WalkerWeatherLockscreenReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherLockscreenWidget()
}

/** Shared data loader for the forecast widgets below: per-instance place
 *  fetch when configured, otherwise the main cached location. */
private suspend fun GlanceAppWidget.loadForecastWidgetData(context: Context, id: GlanceId): Pair<WeatherData?, String?> {
    val glancePrefs = getAppWidgetState<Preferences>(context, id)
    val placeName = glancePrefs[WidgetPlaceNameKey]
    val placeLat = glancePrefs[WidgetPlaceLatitudeKey]?.toDoubleOrNull()
    val placeLon = glancePrefs[WidgetPlaceLongitudeKey]?.toDoubleOrNull()
    val resolvedPlaceName = if ((placeName.isNullOrBlank() || placeName == "Main location") && placeLat != null && placeLon != null) {
        resolveWidgetPlaceName(context, placeLat, placeLon) ?: placeName
    } else {
        placeName
    }
    val securePrefs = EncryptedSharedPreferences.create(
        "walker_weather_secure",
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    val widgetUnits = securePrefs.getString("units", "si") ?: "si"
    val widgetOwmKey = securePrefs.getString("owm_key", "") ?: ""
    val cachedData = WeatherApi.loadCache(context)?.first?.let { raw ->
        runCatching { WeatherApi.parse(raw, widgetUnits) }.getOrNull()
    }
    val data = if (placeLat != null && placeLon != null) {
        withContext(Dispatchers.IO) {
            runCatching {
                val apiKey = securePrefs.getString("api_key", "") ?: ""
                val storedProvider = securePrefs.getString("provider", "pirate") ?: "pirate"
                val provider = when {
                    storedProvider == "pirate" && apiKey.isBlank() -> "openmeteo"
                    storedProvider == "openweather" && widgetOwmKey.isBlank() -> "openmeteo"
                    else -> storedProvider
                }
                val raw = WeatherApi.fetchRaw(
                    apiKey,
                    "%.5f".format(java.util.Locale.ROOT, placeLat),
                    "%.5f".format(java.util.Locale.ROOT, placeLon),
                    widgetUnits,
                    provider,
                    widgetOwmKey
                )
                WeatherApi.parse(raw, widgetUnits)
            }.getOrNull()
        } ?: cachedData
    } else {
        cachedData
    }
    return data to resolvedPlaceName
}

/** Hourly forecast widget: next-hours columns (time, icon, temp, precip)
 *  under a 12-hour temperature sparkline. Column count adapts to width. */
class WalkerWeatherHourlyWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)
        val bgMode = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_background", "theme") ?: "theme"
        val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val themePrefs = context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE)
        val themeDark = if (themePrefs.contains("dark_theme")) {
            themePrefs.getBoolean("dark_theme", systemNight)
        } else {
            systemNight
        }
        val useLightText = when (bgMode) {
            "light" -> false
            "dark", "translucent", "sky", "transparent" -> true
            else -> themeDark
        }

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = when (bgMode) {
                    "dark" -> FixedColorProvider(Color(0xFF10151D))
                    "light" -> FixedColorProvider(Color(0xFFF4F8FB))
                    "translucent" -> FixedColorProvider(Color(0x99000000))
                    "transparent", "sky" -> null
                    else -> FixedColorProvider(if (themeDark) Color(0xFF141218) else Color(0xFFFFFBFE))
                }
                Box(
                    GlanceModifier.fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                placeName?.takeIf { it.isNotBlank() } ?: "Hourly forecast",
                                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier.defaultWeight()
                            )
                            Text(
                                "Next hours",
                                style = TextStyle(color = subColor, fontSize = 11.sp)
                            )
                        }
                        Spacer(modifier = GlanceModifier.height(8.dp))
                        if (data == null) {
                            Text(
                                "Open Walker Climate to load",
                                style = TextStyle(color = subColor, fontSize = 13.sp)
                            )
                        } else {
                            val widgetSize = LocalSize.current
                            val cols = (widgetSize.width.value / 68f).toInt().coerceIn(3, 12)
                            val sparkValues = data.hourly.drop(1).take(12).mapNotNull { it.temperature }
                            val sparkBitmap = remember(sparkValues, useLightText) {
                                val density = context.resources.displayMetrics.density
                                runCatching {
                                    renderSparklineBitmap(
                                        values = sparkValues,
                                        colorInt = if (useLightText) 0xFFFFFFFF.toInt() else 0xFF1A1C1E.toInt(),
                                        widthPx = (widgetSize.width.value * density * 0.94f).toInt().coerceAtLeast(2),
                                        heightPx = (16 * density).toInt().coerceAtLeast(2)
                                    )
                                }.getOrNull()
                            }
                            if (sparkBitmap != null && sparkValues.size >= 2) {
                                Image(
                                    provider = ImageProvider(sparkBitmap),
                                    contentDescription = null,
                                    modifier = GlanceModifier.fillMaxWidth().height(16.dp)
                                )
                                Spacer(modifier = GlanceModifier.height(6.dp))
                            }
                            Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                data.hourly.drop(1).take(cols).forEach { hour ->
                                    val (hEmoji, _) = conditionDisplay(hour.icon)
                                    Column(
                                        modifier = GlanceModifier.defaultWeight(),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            epochTimeLabel(hour.epoch, "h a"),
                                            style = TextStyle(color = contentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        )
                                        Text(hEmoji, style = TextStyle(color = contentColor, fontSize = 20.sp))
                                        Text(
                                            "${hour.temperature?.roundToInt() ?: "—"}°",
                                            style = TextStyle(color = contentColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        )
                                        hour.precipProbability?.let { p ->
                                            val pct = (if (p <= 1.0) p * 100 else p).roundToInt()
                                            Text(
                                                "💧$pct%",
                                                style = TextStyle(color = subColor, fontSize = 11.sp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherHourlyWidget().updateAll(context)
        }
    }
}

class WalkerWeatherHourlyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherHourlyWidget()
}

/** Daily forecast widget: day columns (weekday/date, icon, H/L, precip)
 *  starting today. Column count adapts to width. */
class WalkerWeatherDailyWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)

        val bgMode = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_background", "theme") ?: "theme"
        val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val themePrefs = context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE)
        val themeDark = if (themePrefs.contains("dark_theme")) {
            themePrefs.getBoolean("dark_theme", systemNight)
        } else {
            systemNight
        }
        val useLightText = when (bgMode) {
            "light" -> false
            "dark", "translucent", "sky", "transparent" -> true
            else -> themeDark
        }

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = when (bgMode) {
                    "dark" -> FixedColorProvider(Color(0xFF10151D))
                    "light" -> FixedColorProvider(Color(0xFFF4F8FB))
                    "translucent" -> FixedColorProvider(Color(0x99000000))
                    "transparent", "sky" -> null
                    else -> FixedColorProvider(if (themeDark) Color(0xFF141218) else Color(0xFFFFFBFE))
                }
                Box(
                    GlanceModifier.fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                placeName?.takeIf { it.isNotBlank() } ?: "Daily forecast",
                                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier.defaultWeight()
                            )
                            Text(
                                "Next days",
                                style = TextStyle(color = subColor, fontSize = 11.sp)
                            )
                        }
                        Spacer(modifier = GlanceModifier.height(8.dp))
                        if (data == null || data.daily.isEmpty()) {
                            Text(
                                "Open Walker Climate to load",
                                style = TextStyle(color = subColor, fontSize = 13.sp)
                            )
                        } else {
                            val widgetSize = LocalSize.current
                            val cols = (widgetSize.width.value / 76f).toInt().coerceIn(3, 10)
                            Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                data.daily.take(cols).forEachIndexed { index, day ->
                                    val (dEmoji, _) = conditionDisplay(day.icon)
                                    Column(
                                        modifier = GlanceModifier.defaultWeight(),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            if (index == 0) "Today" else epochTimeLabel(day.epoch, "EEE"),
                                            style = TextStyle(color = contentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            epochTimeLabel(day.epoch, "MMM d"),
                                            style = TextStyle(color = subColor, fontSize = 10.sp)
                                        )
                                        Text(dEmoji, style = TextStyle(color = contentColor, fontSize = 20.sp))
                                        Text(
                                            "${day.tempHigh?.roundToInt() ?: "—"}°/${day.tempLow?.roundToInt() ?: "—"}°",
                                            style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        )
                                        day.precipProbability?.let { p ->
                                            val pct = (if (p <= 1.0) p * 100 else p).roundToInt()
                                            Text(
                                                "💧$pct%",
                                                style = TextStyle(color = subColor, fontSize = 11.sp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherDailyWidget().updateAll(context)
        }
    }
}

class WalkerWeatherDailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherDailyWidget()
}

private fun widgetBackgroundMode(context: Context): String =
    context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
        .getString("widget_background", "theme") ?: "theme"

private fun widgetUseLightText(context: Context, bgMode: String): Boolean {
    val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val themePrefs = context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE)
    val themeDark = if (themePrefs.contains("dark_theme")) {
        themePrefs.getBoolean("dark_theme", systemNight)
    } else {
        systemNight
    }
    return when (bgMode) {
        "light" -> false
        "dark", "translucent", "sky", "transparent" -> true
        else -> themeDark
    }
}

private fun widgetBgProvider(bgMode: String, themeDark: Boolean): ColorProvider? = when (bgMode) {
    "dark" -> FixedColorProvider(Color(0xFF10151D))
    "light" -> FixedColorProvider(Color(0xFFF4F8FB))
    "translucent" -> FixedColorProvider(Color(0x99000000))
    "transparent", "sky" -> null
    else -> FixedColorProvider(if (themeDark) Color(0xFF141218) else Color(0xFFFFFBFE))
}

private fun widgetThemeDark(context: Context): Boolean {
    val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val themePrefs = context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE)
    return if (themePrefs.contains("dark_theme")) themePrefs.getBoolean("dark_theme", systemNight) else systemNight
}

/** Card widget (Sameera-Overcast-style): place, big temperature and a
 *  detail column (H/L, precip, feels-like, sunrise/sunset). */
class WalkerWeatherCardWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)
        val bgMode = widgetBackgroundMode(context)
        val useLightText = widgetUseLightText(context, bgMode)
        val themeDark = widgetThemeDark(context)

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = widgetBgProvider(bgMode, themeDark)
                Box(
                    GlanceModifier.fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .padding(14.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                    if (data == null) {
                        Text("Open Walker Climate to load", style = TextStyle(color = subColor, fontSize = 13.sp))
                    } else {
                        val temp = data.currently["temperature"]?.toDoubleOrNull()
                        val (emoji, label) = conditionDisplay(data.currently["icon"] ?: "")
                        val today = data.daily.firstOrNull()
                        val feels = data.currently["apparentTemperature"]?.toDoubleOrNull()
                        val nextPrecip = data.hourly.firstOrNull()?.precipProbability
                        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Column(GlanceModifier.defaultWeight()) {
                                Text(
                                    placeName?.takeIf { it.isNotBlank() } ?: "Walker Climate",
                                    style = TextStyle(color = subColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(emoji, style = TextStyle(color = contentColor, fontSize = 30.sp))
                                    Spacer(modifier = GlanceModifier.width(8.dp))
                                    Text(
                                        "${temp?.roundToInt() ?: "—"}°",
                                        style = TextStyle(color = contentColor, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                                Text(label, style = TextStyle(color = subColor, fontSize = 13.sp))
                            }
                            Column {
                                Text(
                                    "H ${today?.tempHigh?.roundToInt() ?: "—"}°  L ${today?.tempLow?.roundToInt() ?: "—"}°",
                                    style = TextStyle(color = contentColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                )
                                nextPrecip?.let { p ->
                                    val pct = (if (p <= 1.0) p * 100 else p).roundToInt()
                                    Text("💧 Rain $pct%", style = TextStyle(color = subColor, fontSize = 12.sp))
                                }
                                feels?.let {
                                    Text("Feels ${it.roundToInt()}°", style = TextStyle(color = subColor, fontSize = 12.sp))
                                }
                                val (sunrise, sunset) = today?.let { it.sunriseEpoch to it.sunsetEpoch } ?: (0L to 0L)
                                if (sunrise > 0 && sunset > 0) {
                                    Text(
                                        "🌅 ${epochTimeLabel(sunrise, "h:mm a")}  🌇 ${epochTimeLabel(sunset, "h:mm a")}",
                                        style = TextStyle(color = subColor, fontSize = 12.sp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherCardWidget().updateAll(context)
        }
    }
}

class WalkerWeatherCardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherCardWidget()
}

/** Pill widget (Sameera-Overcast-style): one compact row — icon,
 *  temperature, condition, H/L and precip chance. */
class WalkerWeatherPillWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)
        val bgMode = widgetBackgroundMode(context)
        val useLightText = widgetUseLightText(context, bgMode)
        val themeDark = widgetThemeDark(context)

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = widgetBgProvider(bgMode, themeDark)
                Box(
                    GlanceModifier.fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                    if (data == null) {
                        Text("Open Walker Climate to load", style = TextStyle(color = subColor, fontSize = 13.sp))
                    } else {
                        val temp = data.currently["temperature"]?.toDoubleOrNull()
                        val (emoji, label) = conditionDisplay(data.currently["icon"] ?: "")
                        val today = data.daily.firstOrNull()
                        val nextPrecip = data.hourly.firstOrNull()?.precipProbability
                        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Text(emoji, style = TextStyle(color = contentColor, fontSize = 20.sp))
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Text(
                                "${temp?.roundToInt() ?: "—"}°",
                                style = TextStyle(color = contentColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            )
                            Spacer(modifier = GlanceModifier.width(8.dp))
                            Text(
                                label,
                                style = TextStyle(color = subColor, fontSize = 13.sp),
                                modifier = GlanceModifier.defaultWeight()
                            )
                            val parts = mutableListOf<String>()
                            parts += "H ${today?.tempHigh?.roundToInt() ?: "—"}° L ${today?.tempLow?.roundToInt() ?: "—"}°"
                            nextPrecip?.let { p ->
                                val pct = (if (p <= 1.0) p * 100 else p).roundToInt()
                                parts += "💧$pct%"
                            }
                            Text(parts.joinToString("  "), style = TextStyle(color = subColor, fontSize = 12.sp))
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherPillWidget().updateAll(context)
        }
    }
}

class WalkerWeatherPillWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherPillWidget()
}

/** Nowcast widget (Sameera-Overcast-style): next-hour precip bars with a
 *  plain-language "rain in ~N min / no rain this hour" headline. */
class WalkerWeatherNowcastWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)
        val bgMode = widgetBackgroundMode(context)
        val useLightText = widgetUseLightText(context, bgMode)
        val themeDark = widgetThemeDark(context)

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = widgetBgProvider(bgMode, themeDark)
                Box(
                    GlanceModifier.fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .padding(14.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                placeName?.takeIf { it.isNotBlank() } ?: "Nowcast",
                                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier.defaultWeight()
                            )
                            Text("Next hour", style = TextStyle(color = subColor, fontSize = 11.sp))
                        }
                        Spacer(modifier = GlanceModifier.height(8.dp))
                        if (data == null) {
                            Text("Open Walker Climate to load", style = TextStyle(color = subColor, fontSize = 13.sp))
                        } else {
                            val probs = data.minutely.map { m ->
                                val p = m.precipProbability
                                when {
                                    p == null -> if ((m.precipIntensity ?: 0.0) > 0.0) 0.6 else 0.0
                                    p <= 1.0 -> p
                                    else -> p / 100.0
                                }
                            }
                            val rainInMin = probs.indexOfFirst { it >= 0.5 }
                            val headline = when {
                                probs.isEmpty() -> {
                                    val hp = data.hourly.firstOrNull()?.precipProbability
                                    val pct = hp?.let { (if (it <= 1.0) it * 100 else it).roundToInt() }
                                    if (pct != null && pct >= 50) "Rain likely this hour 💧$pct%" else "No rain expected this hour"
                                }
                                rainInMin < 0 -> "No rain in the next hour"
                                rainInMin == 0 -> "Rain now 🌧"
                                else -> "Rain likely in ~$rainInMin min 🌧"
                            }
                            val temp = data.currently["temperature"]?.toDoubleOrNull()
                            val (emoji, _) = conditionDisplay(data.currently["icon"] ?: "")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(emoji, style = TextStyle(color = contentColor, fontSize = 18.sp))
                                Spacer(modifier = GlanceModifier.width(6.dp))
                                Text(
                                    "${temp?.roundToInt() ?: "—"}°",
                                    style = TextStyle(color = contentColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                )
                                Spacer(modifier = GlanceModifier.width(10.dp))
                                Text(headline, style = TextStyle(color = subColor, fontSize = 13.sp))
                            }
                            Spacer(modifier = GlanceModifier.height(10.dp))
                            if (probs.size >= 2) {
                                val widgetSize = LocalSize.current
                                val density = context.resources.displayMetrics.density
                                val bars = remember(probs, useLightText) {
                                    runCatching {
                                        renderPrecipBarsBitmap(
                                            values = probs,
                                            colorInt = 0xFF4AA3FF.toInt(),
                                            widthPx = (widgetSize.width.value * density * 0.94f).toInt().coerceAtLeast(2),
                                            heightPx = (36 * density).toInt().coerceAtLeast(2)
                                        )
                                    }.getOrNull()
                                }
                                if (bars != null) {
                                    Image(
                                        provider = ImageProvider(bars),
                                        contentDescription = null,
                                        modifier = GlanceModifier.fillMaxWidth().height(36.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherNowcastWidget().updateAll(context)
        }
    }
}

class WalkerWeatherNowcastWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherNowcastWidget()
}

/** Air-quality widget (Sameera-Overcast-style): current US AQI with
 *  category, PM2.5 and a 12-hour trend sparkline. */
class WalkerWeatherAqiWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)
        val aqi = if (data != null) {
            withContext(Dispatchers.IO) {
                runCatching { WeatherApi.fetchAqi(data.latitude, data.longitude) }.getOrNull()
            }
        } else {
            null
        }
        val bgMode = widgetBackgroundMode(context)
        val useLightText = widgetUseLightText(context, bgMode)
        val themeDark = widgetThemeDark(context)

        provideContent {
            GlanceTheme {
                val contentColor = if (useLightText) FixedColorProvider(Color.White) else FixedColorProvider(Color(0xFF1A1C1E))
                val subColor = if (useLightText) FixedColorProvider(Color(0xCCFFFFFF)) else FixedColorProvider(Color(0xFF5F6368))
                val bgProvider = widgetBgProvider(bgMode, themeDark)
                Box(
                    GlanceModifier.fillMaxSize()
                        .then(if (bgProvider != null) GlanceModifier.background(bgProvider) else GlanceModifier)
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .padding(14.dp)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    if (bgMode == "sky") {
                        Image(
                            provider = ImageProvider(skyGradientBitmap()),
                            contentDescription = null,
                            modifier = GlanceModifier.fillMaxSize(),
                            contentScale = androidx.glance.layout.ContentScale.Crop
                        )
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                placeName?.takeIf { it.isNotBlank() } ?: "Air quality",
                                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier.defaultWeight()
                            )
                            Text("US AQI", style = TextStyle(color = subColor, fontSize = 11.sp))
                        }
                        Spacer(modifier = GlanceModifier.height(8.dp))
                        val aqiValue = aqi?.aqi
                        if (aqiValue == null) {
                            Text(
                                "Open Walker Climate to load AQI",
                                style = TextStyle(color = subColor, fontSize = 13.sp)
                            )
                        } else {
                            val (category, _) = aqiCategory(aqiValue)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "$aqiValue",
                                    style = TextStyle(color = contentColor, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                                )
                                Spacer(modifier = GlanceModifier.width(10.dp))
                                Column {
                                    Text(category, style = TextStyle(color = subColor, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                                    aqi.pm25?.let { pm ->
                                        Text(
                                            "PM2.5 ${pm.roundToInt()} µg/m³",
                                            style = TextStyle(color = subColor, fontSize = 12.sp)
                                        )
                                    }
                                }
                            }
                            val sparkValues = aqi.hourly.map { it.second }
                            if (sparkValues.size >= 2) {
                                Spacer(modifier = GlanceModifier.height(6.dp))
                                val widgetSize = LocalSize.current
                                val density = context.resources.displayMetrics.density
                                val spark = remember(sparkValues, useLightText) {
                                    runCatching {
                                        renderSparklineBitmap(
                                            values = sparkValues,
                                            colorInt = if (useLightText) 0xFFFFFFFF.toInt() else 0xFF1A1C1E.toInt(),
                                            widthPx = (widgetSize.width.value * density * 0.94f).toInt().coerceAtLeast(2),
                                            heightPx = (16 * density).toInt().coerceAtLeast(2)
                                        )
                                    }.getOrNull()
                                }
                                if (spark != null) {
                                    Image(
                                        provider = ImageProvider(spark),
                                        contentDescription = null,
                                        modifier = GlanceModifier.fillMaxWidth().height(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherAqiWidget().updateAll(context)
        }
    }
}

class WalkerWeatherAqiWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherAqiWidget()
}

private fun aqiCategory(aqi: Int): Pair<String, Int> = when {
    aqi <= 50 -> "Good" to 0xFF2E7D32.toInt()
    aqi <= 100 -> "Moderate" to 0xFFF9A825.toInt()
    aqi <= 150 -> "Unhealthy for sensitive groups" to 0xFFEF6C00.toInt()
    aqi <= 200 -> "Unhealthy" to 0xFFC62828.toInt()
    aqi <= 300 -> "Very unhealthy" to 0xFF6A1B9A.toInt()
    else -> "Hazardous" to 0xFFAD1457.toInt()
}

/** Rounded vertical bars (0–1 probabilities) for the nowcast widget. */
private fun renderPrecipBarsBitmap(values: List<Double>, colorInt: Int, widthPx: Int, heightPx: Int): Bitmap {
    val width = widthPx.coerceAtLeast(2)
    val height = heightPx.coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (values.isEmpty()) return bmp
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        style = Paint.Style.FILL
    }
    val gap = 1.5f
    val barW = (width.toFloat() / values.size).coerceAtLeast(2f)
    values.forEachIndexed { index, p ->
        val frac = p.coerceIn(0.0, 1.0).toFloat()
        val barH = (height * frac).coerceAtLeast(if (frac > 0f) 3f else 0f)
        val left = index * barW + gap / 2f
        val top = height - barH
        val rect = android.graphics.RectF(left, top, left + barW - gap, height.toFloat())
        canvas.drawRoundRect(rect, barW * 0.3f, barW * 0.3f, paint)
    }
    return bmp
}

class WalkerWeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetTimeScheduler.scheduleIfWide(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetTimeScheduler.cancel(context)
    }
}

private var cachedTallTypeface: Typeface? = null

/** Widgets can't load custom fonts, so draw the temperature bitmap with
 *  Google Sans Flex at condensed width (52), like Overcast's widget. */
private fun tallTempTypeface(context: Context): Typeface {
    cachedTallTypeface?.let { return it }
    val face = try {
        val file = java.io.File(context.cacheDir, "widget_google_sans_flex.ttf")
        synchronized(Unit) {
            if (!file.exists() || file.length() == 0L) {
                context.resources.openRawResource(com.walker.walkerweather.R.font.google_sans_flex).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
        }
        Typeface.Builder(file).setFontVariationSettings("'wdth' 52, 'wght' 400, 'ROND' 100").build()
    } catch (e: Exception) {
        null
    } ?: Typeface.DEFAULT
    cachedTallTypeface = face
    return face
}

private fun renderTallTemperature(
    context: Context,
    temperature: String,
    maxWidthPx: Int,
    maxHeightPx: Int,
    color: Int
): Bitmap {
    val face = tallTempTypeface(context)
    val hasDegree = temperature.endsWith("°")
    val digits = temperature.removeSuffix("°")
    fun paint(size: Float, paintColor: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = paintColor
        typeface = face
        letterSpacing = -0.03f
        textSize = size
    }
    val measureSize = 300f
    val baseDigits = Rect()
    paint(measureSize, color).getTextBounds(digits, 0, digits.length, baseDigits)
    val degreeBounds = Rect()
    if (hasDegree) paint(measureSize * 0.42f, color).getTextBounds("°", 0, 1, degreeBounds)
    val baseSide = if (hasDegree) degreeBounds.width() + measureSize * 0.05f else 0f
    val totalW = baseDigits.width() + 2 * baseSide
    val scale = minOf(
        maxWidthPx.coerceAtLeast(1).toFloat() / totalW.coerceAtLeast(1f),
        maxHeightPx.coerceAtLeast(1).toFloat() / baseDigits.height().coerceAtLeast(1)
    )
    val size = measureSize * scale
    val digitBounds = Rect()
    paint(size, color).getTextBounds(digits, 0, digits.length, digitBounds)
    val side = if (hasDegree) (degreeBounds.width() * scale) + size * 0.05f else 0f
    val pad = 2
    val width = kotlin.math.ceil(digitBounds.width() + 2 * side).toInt() + pad * 2
    val height = digitBounds.height() + pad * 2
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val digitsLeft = pad + side
    canvas.drawText(digits, digitsLeft - digitBounds.left, (pad - digitBounds.top).toFloat(), paint(size, color))
    if (hasDegree) {
        val degreeLeft = digitsLeft + digitBounds.width() + size * 0.05f
        val degBounds = Rect()
        paint(size * 0.42f, color).getTextBounds("°", 0, 1, degBounds)
        canvas.drawText("°", degreeLeft - degBounds.left, (pad - degBounds.top).toFloat(), paint(size * 0.42f, color))
    }
    return bitmap
}

/** Thin temperature trend line for the widget hourly strip (next 12 hours). */
private fun renderSparklineBitmap(values: List<Double>, colorInt: Int, widthPx: Int, heightPx: Int): Bitmap {
    val width = widthPx.coerceAtLeast(2)
    val height = heightPx.coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (values.size < 2) return bmp
    val canvas = Canvas(bmp)
    val minV = values.min()
    val range = (values.max() - minV).coerceAtLeast(0.5)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        style = Paint.Style.STROKE
        strokeWidth = height * 0.12f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val path = android.graphics.Path()
    values.forEachIndexed { index, value ->
        val x = index * (width - 1).toFloat() / (values.size - 1)
        val y = height - ((value - minV) / range * height).toFloat()
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    canvas.drawPath(path, paint)
    return bmp
}

private fun skyGradientBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(16, 128, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint().apply {
        shader = android.graphics.LinearGradient(
            0f, 0f, 0f, 128f,
            android.graphics.Color.parseColor("#2F80ED"),
            android.graphics.Color.parseColor("#9ED8FF"),
            android.graphics.Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, 16f, 128f, paint)
    return bmp
}

private fun epochTimeLabel(epochSeconds: Long, pattern: String): String =
    java.time.Instant.ofEpochSecond(epochSeconds).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()))

private fun symbolFor(icon: String): String = when (icon) {
    "clear-day" -> "☀"
    "clear-night" -> "☾"
    "partly-cloudy-day", "partly-cloudy-night" -> "⛅"
    "cloudy", "overcast" -> "☁"
    "rain", "drizzle" -> "☂"
    "snow", "sleet" -> "❄"
    "fog" -> "≋"
    "wind" -> "≋"
    "hail" -> "❄"
    "thunderstorm" -> "⚡"
    else -> "◎"
}

/** Draws the selected "drawn" glyph style to a bitmap for Glance (widgets can't use Compose Canvas). */
private fun renderWeatherGlyphBitmap(icon: String, sizePx: Int, lightText: Boolean): Bitmap {
    val size = sizePx.coerceAtLeast(1).toFloat()
    val bmp = Bitmap.createBitmap(sizePx.coerceAtLeast(1), sizePx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val sunColor = 0xFFFFC94D.toInt()
    val cloudColor = if (lightText) 0xFFFFFFFF.toInt() else 0xFF5B7A99.toInt()
    val rainColor = 0xFF7FB2E5.toInt()
    fun fillPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    fun strokePaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
    }
    fun sun(cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r, fillPaint(sunColor))
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            val x1 = cx + (r * 1.3f) * kotlin.math.cos(a).toFloat()
            val y1 = cy + (r * 1.3f) * kotlin.math.sin(a).toFloat()
            val x2 = cx + (r * 1.65f) * kotlin.math.cos(a).toFloat()
            val y2 = cy + (r * 1.65f) * kotlin.math.sin(a).toFloat()
            canvas.drawLine(x1, y1, x2, y2, strokePaint(sunColor, size * 0.045f))
        }
    }
    fun cloud(cx: Float, cy: Float, scale: Float) {
        val p = fillPaint(cloudColor)
        canvas.drawCircle(cx - size * 0.14f * scale, cy, size * 0.16f * scale, p)
        canvas.drawCircle(cx, cy - size * 0.05f * scale, size * 0.21f * scale, p)
        canvas.drawCircle(cx + size * 0.15f * scale, cy, size * 0.13f * scale, p)
        canvas.drawRoundRect(
            android.graphics.RectF(cx - size * 0.26f * scale, cy - size * 0.02f * scale, cx + size * 0.26f * scale, cy + size * 0.14f * scale),
            size * 0.08f * scale,
            size * 0.08f * scale,
            p
        )
    }
    fun moon(cx: Float, cy: Float, r: Float) {
        val path = android.graphics.Path()
        path.addArc(android.graphics.RectF(cx - r, cy - r, cx + r, cy + r), -90f, -180f)
        path.addArc(android.graphics.RectF(cx - r * 0.35f, cy - r, cx - r * 0.35f + 2 * r, cy + r), 90f, -180f)
        path.close()
        canvas.drawPath(path, fillPaint(0xFFFFE9A8.toInt()))
    }
    fun rainLines(cy: Float) {
        val p = strokePaint(rainColor, size * 0.035f)
        for (i in -1..1) {
            val x = size * 0.5f + i * size * 0.16f
            canvas.drawLine(x, cy, x - size * 0.04f, cy + size * 0.16f, p)
        }
    }
    fun snowDots(cy: Float) {
        val p = fillPaint(cloudColor)
        for (i in -1..1) {
            canvas.drawCircle(size * 0.5f + i * size * 0.16f, cy, size * 0.035f, p)
            canvas.drawCircle(size * 0.5f + i * size * 0.16f + size * 0.05f, cy + size * 0.12f, size * 0.028f, p)
        }
    }
    when (icon) {
        "clear-day" -> sun(size * 0.5f, size * 0.5f, size * 0.22f)
        "clear-night" -> moon(size * 0.5f, size * 0.5f, size * 0.24f)
        "partly-cloudy-day" -> {
            sun(size * 0.38f, size * 0.38f, size * 0.16f)
            cloud(size * 0.58f, size * 0.62f, 0.8f)
        }
        "partly-cloudy-night" -> {
            moon(size * 0.38f, size * 0.38f, size * 0.17f)
            cloud(size * 0.58f, size * 0.62f, 0.8f)
        }
        "rain", "drizzle" -> {
            cloud(size * 0.5f, size * 0.42f, 1f)
            rainLines(size * 0.62f)
        }
        "snow", "sleet", "hail" -> {
            cloud(size * 0.5f, size * 0.42f, 1f)
            snowDots(size * 0.68f)
        }
        "thunderstorm" -> {
            cloud(size * 0.5f, size * 0.4f, 1f)
            val bolt = android.graphics.Path().apply {
                moveTo(size * 0.55f, size * 0.55f)
                lineTo(size * 0.44f, size * 0.74f)
                lineTo(size * 0.52f, size * 0.74f)
                lineTo(size * 0.4f, size * 0.92f)
                lineTo(size * 0.62f, size * 0.68f)
                lineTo(size * 0.53f, size * 0.68f)
                close()
            }
            canvas.drawPath(bolt, fillPaint(sunColor))
        }
        "fog" -> {
            cloud(size * 0.5f, size * 0.38f, 0.9f)
            val p = strokePaint(cloudColor, size * 0.04f).apply { alpha = 200 }
            for (i in 0..2) {
                val y = size * (0.62f + i * 0.11f)
                canvas.drawLine(size * 0.28f, y, size * 0.72f, y, p)
            }
        }
        "wind" -> {
            val p = strokePaint(cloudColor, size * 0.045f).apply { alpha = 220 }
            for (i in 0..2) {
                val y = size * (0.35f + i * 0.18f)
                canvas.drawLine(size * 0.2f, y, size * 0.72f, y, p)
                canvas.drawLine(size * 0.72f, y, size * 0.62f, y - size * 0.08f, p)
            }
        }
        else -> cloud(size * 0.5f, size * 0.52f, 1.15f)
    }
    return bmp
}

private fun conditionDisplay(icon: String): Pair<String, String> = when (icon) {
    "clear-day" -> "☀️" to "Clear"
    "clear-night" -> "🌙" to "Clear"
    "partly-cloudy-day" -> "⛅" to "Partly cloudy"
    "partly-cloudy-night" -> "☁️" to "Partly cloudy"
    "cloudy" -> "☁️" to "Cloudy"
    "overcast" -> "☁️" to "Overcast"
    "rain" -> "🌧️" to "Rain"
    "drizzle" -> "🌦️" to "Drizzle"
    "snow" -> "❄️" to "Snow"
    "sleet" -> "🌨️" to "Sleet"
    "fog" -> "🌫️" to "Fog"
    "wind" -> "💨" to "Windy"
    "hail" -> "🧊" to "Hail"
    "thunderstorm" -> "⛈️" to "Thunderstorm"
    "tornado" -> "🌪️" to "Tornado"
    else -> "🌡️" to icon.replace('-', ' ').replaceFirstChar { it.uppercase() }
}

/** Animated background bitmap for the Animated widget: condition gradient
 *  with sun glow / stars / rain streaks / drifting snow. The effect phase
 *  is seeded by the current minute, and the widget clock ticker repaints
 *  every minute, so rain and snow visibly step-animate. */
private fun animatedBackgroundBitmap(icon: String): Bitmap {
    val w = 900
    val h = 450
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val (top, bottom) = when {
        icon.contains("rain") || icon.contains("drizzle") || icon.contains("thunder") ->
            android.graphics.Color.rgb(0x26, 0x31, 0x3F) to android.graphics.Color.rgb(0x4A, 0x5A, 0x6A)
        icon.contains("snow") || icon.contains("sleet") ->
            android.graphics.Color.rgb(0x8F, 0xA8, 0xBF) to android.graphics.Color.rgb(0xE8, 0xF1, 0xF8)
        icon.contains("night") ->
            android.graphics.Color.rgb(0x07, 0x0B, 0x1E) to android.graphics.Color.rgb(0x17, 0x26, 0x4A)
        icon == "clear-day" ->
            android.graphics.Color.rgb(0x2F, 0x6F, 0xD0) to android.graphics.Color.rgb(0x9E, 0xD8, 0xFF)
        else ->
            android.graphics.Color.rgb(0x3E, 0x6F, 0xA3) to android.graphics.Color.rgb(0x9D, 0xB8, 0xCF)
    }
    val bgPaint = Paint().apply {
        shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, android.graphics.Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
    val minute = (System.currentTimeMillis() / 60000L)
    val phase = ((minute % 10L) / 10f)
    if (icon == "clear-day") {
        val glow = Paint().apply {
            shader = android.graphics.RadialGradient(
                w * 0.82f, h * 0.2f, w * 0.5f,
                android.graphics.Color.argb(140, 255, 201, 77), android.graphics.Color.TRANSPARENT,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glow)
    }
    if (icon.contains("night")) {
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 70) {
            val x = (((i * 137) % 1000) / 1000f) * w
            val y = (((i * 89) % 1000) / 1000f) * h * 0.75f
            starPaint.color = android.graphics.Color.argb(70 + (i * 31) % 170, 255, 255, 255)
            canvas.drawCircle(x, y, 1.5f + (i % 3), starPaint)
        }
        val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(0xFF, 0xE9, 0xA8) }
        canvas.drawCircle(w * 0.8f, h * 0.2f, w * 0.05f, moonPaint)
    }
    when {
        icon == "rain" || icon == "drizzle" || icon == "thunderstorm" || icon == "hail" -> {
            val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(110, 127, 178, 229)
                strokeWidth = 3f
            }
            for (i in 0 until 90) {
                val seedX = (((i * 97) % 1000) / 1000f) * w
                val seedY = (((i * 57) % 1000) / 1000f)
                val y = ((seedY + phase) % 1f) * h
                canvas.drawLine(seedX, y, seedX - 6f, y + 20f, rainPaint)
            }
        }
        icon == "snow" || icon == "sleet" -> {
            val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(190, 255, 255, 255) }
            val drift = kotlin.math.sin(minute.toDouble()).toFloat()
            for (i in 0 until 70) {
                val seedX = (((i * 131) % 1000) / 1000f) * w
                val seedY = (((i * 71) % 1000) / 1000f)
                val y = ((seedY + phase) % 1f) * h
                val x = (seedX + drift * 14f * (i % 3 + 1) + w) % w
                canvas.drawCircle(x, y, 3f + (i % 3), snowPaint)
            }
        }
    }
    return bmp
}

/** Animated widget (Sameera-Overcast-style): effect-animated background
 *  bitmap (stepped each minute by the widget clock ticker) with a large
 *  temperature and condition/H-L line overlaid. */
class WalkerWeatherAnimatedWidget : GlanceAppWidget() {
    override val sizeMode = androidx.glance.appwidget.SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (data, placeName) = loadForecastWidgetData(context, id)
        // Units for the temp label only (° suffix is unit-agnostic here);
        // values are already in display units from the cache parse path used
        // by loadForecastWidgetData's repository units — read them directly.
        val units = runCatching {
            EncryptedSharedPreferences.create(
                "walker_weather_secure",
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            ).getString("units", "si") ?: "si"
        }.getOrDefault("si")
        val tempUnit = if (units == "us") "°F" else "°C"

        provideContent {
            GlanceTheme {
                Box(
                    GlanceModifier.fillMaxSize()
                        .cornerRadius(android.R.dimen.system_app_widget_background_radius)
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    Image(
                        provider = ImageProvider(animatedBackgroundBitmap(data?.currently?.get("icon") ?: "")),
                        contentDescription = null,
                        modifier = GlanceModifier.fillMaxSize(),
                        contentScale = androidx.glance.layout.ContentScale.Crop
                    )
                    if (data == null) {
                        Text(
                            "Open Walker Climate to load",
                            style = TextStyle(color = FixedColorProvider(Color.White), fontSize = 13.sp),
                            modifier = GlanceModifier.padding(14.dp)
                        )
                    } else {
                        val temp = data.currently["temperature"]?.toDoubleOrNull()
                        val (emoji, label) = conditionDisplay(data.currently["icon"] ?: "")
                        val today = data.daily.firstOrNull()
                        Column(
                            modifier = GlanceModifier.fillMaxSize().padding(14.dp)
                        ) {
                            Spacer(modifier = GlanceModifier.defaultWeight())
                            Text(
                                "${temp?.roundToInt() ?: "—"}°$tempUnit",
                                style = TextStyle(
                                    color = FixedColorProvider(Color.White),
                                    fontSize = 40.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            val hl = today?.let { day ->
                                val hi = day.tempHigh?.roundToInt()?.let { "H $it°" } ?: "H —°"
                                val lo = day.tempLow?.roundToInt()?.let { "L $it°" } ?: "L —°"
                                "$hi  $lo"
                            } ?: ""
                            Text(
                                listOfNotNull(
                                    "$emoji ${data.currently["summary"]?.takeIf { it.isNotBlank() } ?: label}",
                                    hl.takeIf { it.isNotBlank() },
                                    placeName?.takeIf { it.isNotBlank() && !it.startsWith("Main location") }
                                ).joinToString("  ·  "),
                                style = TextStyle(color = FixedColorProvider(Color(0xE6FFFFFF)), fontSize = 13.sp)
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAllWidgets(context: Context) {
            WalkerWeatherAnimatedWidget().updateAll(context)
        }
    }
}

class WalkerWeatherAnimatedWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WalkerWeatherAnimatedWidget()
}
