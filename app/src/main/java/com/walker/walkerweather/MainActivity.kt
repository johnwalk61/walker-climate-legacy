package com.walker.walkerweather

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.glance.appwidget.updateAll
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.lifecycleScope
import com.walker.walkerweather.widget.WidgetPlaceNameKey
import com.walker.walkerweather.widget.WidgetPlaceLatitudeKey
import com.walker.walkerweather.widget.WidgetPlaceLongitudeKey
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalTextApi::class)
private val AppFontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.Normal.weight)
        )
    ),
    Font(
        R.font.google_sans_flex,
        FontWeight.Medium,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.Medium.weight)
        )
    ),
    Font(
        R.font.google_sans_flex,
        FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.SemiBold.weight)
        )
    ),
    Font(
        R.font.google_sans_flex,
        FontWeight.Bold,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("ROND", 100f),
            FontVariation.weight(FontWeight.Bold.weight)
        )
    )
)

/** Condensed-width variant for the big temperature, like Overcast's header digits. */
@OptIn(ExperimentalTextApi::class)
private val TallTempFontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.width(52f),
            FontVariation.Setting("ROND", 100f)
        )
    )
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = AppFontFamily, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = AppFontFamily, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = AppFontFamily, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp)
)

/** Expressive large-corner shapes for the optional shaped layout
 *  (Breezy Weather / M3 Expressive blocks), scoped to the main content. */
private val ShapedShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(32.dp),
    extraLarge = RoundedCornerShape(40.dp)
)

/** Alternating asymmetric tile corners for the shaped detail grid. */
private fun shapedTileShape(index: Int): RoundedCornerShape = when (index % 4) {
    0 -> RoundedCornerShape(topStart = 36.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 36.dp)
    1 -> RoundedCornerShape(topStart = 14.dp, topEnd = 36.dp, bottomStart = 36.dp, bottomEnd = 14.dp)
    2 -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
    else -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 28.dp, bottomEnd = 28.dp)
}

class MainActivity : ComponentActivity() {
    private lateinit var repository: WeatherRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = WeatherRepository(this)
        // One-time migration (v1.26): Respect Do Not Disturb used to default
        // OFF and saving Settings persisted "false", so spoken alerts talked
        // through DND at night. Turn it on once for existing installs; users
        // can disable it again in Settings.
        val autoPrefs = getSharedPreferences(AutoRefresh.PREFS, MODE_PRIVATE)
        if (!autoPrefs.getBoolean("honor_dnd_migrated_v126", false)) {
            autoPrefs.edit()
                .putBoolean("honor_dnd", true)
                .putBoolean("honor_dnd_migrated_v126", true)
                .apply()
        }
        // Re-establish the wide-widget clock ticker if a wide main widget is placed.
        com.walker.walkerweather.widget.WidgetTimeScheduler.scheduleIfWide(this)
        // Re-start the flip-to-Shhh announcer listener when enabled.
        FlipAnnounceService.update(this)
        val preferences = getSharedPreferences("walker_weather_preferences", MODE_PRIVATE)
        val displayPrefs = getSharedPreferences("walker_weather_prefs", MODE_PRIVATE)
        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkTheme by remember { mutableStateOf(preferences.getBoolean("dark_theme", systemDark)) }
            var useSystemFont by remember { mutableStateOf(displayPrefs.getBoolean("use_system_font", false)) }
            MaterialTheme(
                colorScheme = if (darkTheme) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this),
                typography = if (useSystemFont) Typography() else AppTypography
            ) {
                App(
                    repository = repository,
                    darkTheme = darkTheme,
                    initialSection = intent?.getStringExtra("open_section"),
                    onDarkThemeChange = { enabled ->
                        darkTheme = enabled
                        preferences.edit().putBoolean("dark_theme", enabled).apply()
                        com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(this)
                    },
                    onSystemFontChange = { enabled ->
                        useSystemFont = enabled
                        displayPrefs.edit().putBoolean("use_system_font", enabled).apply()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(
    repository: WeatherRepository,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onSystemFontChange: (Boolean) -> Unit = {},
    initialSection: String? = null
) {
    val state by repository.state.collectAsState()
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsPage by remember { mutableStateOf<String?>(null) }
    var appUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var updateDismissed by remember { mutableStateOf(false) }
    var lastUpdateCheck by remember { mutableLongStateOf(0L) }
    var placeLabel by remember { mutableStateOf("") }

    // Settings form state (loaded from prefs each time the dialog opens).
    var apiKeyInput by remember { mutableStateOf("") }
    var owmKeyInput by remember { mutableStateOf("") }
    var providerKeyInput by remember { mutableStateOf("") }
    var latInput by remember { mutableStateOf("") }
    var lonInput by remember { mutableStateOf("") }
    var unitsInput by remember { mutableStateOf("si") }
    var providerInput by remember { mutableStateOf("pirate") }
    var intervalInput by remember { mutableIntStateOf(30) }
    var notifOn by remember { mutableStateOf(false) }
    var speakOn by remember { mutableStateOf(false) }
    var flipAnnounceOn by remember { mutableStateOf(false) }
    var honorDndOn by remember { mutableStateOf(false) }
    var iconStyle by remember {
        mutableStateOf(
            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getString("weather_icon_style", "emoji") ?: "emoji"
        )
    }
    var iconStyleInput by remember { mutableStateOf("emoji") }
    var widgetBgInput by remember { mutableStateOf("theme") }
    var widgetStripInput by remember { mutableStateOf("hours") }
    var followOn by remember { mutableStateOf(false) }
    var dayPreviewOn by remember { mutableStateOf(false) }
    var rainOn by remember { mutableStateOf(true) }
    var previewHourInput by remember { mutableIntStateOf(7) }
    var alertMinSevInput by remember { mutableStateOf("all") }
    var persistentOn by remember { mutableStateOf(false) }
    var eveningOn by remember { mutableStateOf(false) }
    var eveningHourInput by remember { mutableIntStateOf(19) }
    var quietOn by remember { mutableStateOf(false) }
    var condFrostOn by remember { mutableStateOf(true) }
    var condFrostLevel by remember { mutableIntStateOf(1) }
    var condWindOn by remember { mutableStateOf(false) }
    var condWindLevel by remember { mutableIntStateOf(1) }
    var condUvOn by remember { mutableStateOf(false) }
    var condUvLevel by remember { mutableIntStateOf(1) }
    var condAqiOn by remember { mutableStateOf(false) }
    var condAqiLevel by remember { mutableIntStateOf(1) }
    var gadgetbridgeOn by remember { mutableStateOf(false) }
    var condPollenOn by remember { mutableStateOf(false) }
    var condPollenLevel by remember { mutableIntStateOf(1) }
    var flatLayoutOn by remember {
        mutableStateOf(
            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getBoolean("flat_layout", true)
        )
    }
    var flatInput by remember { mutableStateOf(false) }
    // Optional Breezy-style shaped layout (off by default): expressive
    // large-corner blocks + shaped detail tiles. While on it overrides the
    // flat/card presentation; turning it off restores the flat/card choice.
    var shapedLayoutOn by remember {
        mutableStateOf(
            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getBoolean("shaped_layout", false)
        )
    }
    var shapedInput by remember { mutableStateOf(false) }
    var systemFontInput by remember { mutableStateOf(false) }
    var weatherHapticsInput by remember { mutableStateOf(false) }
    var searchEngineInput by remember { mutableStateOf("google") }
    var sectionOrder by remember { mutableStateOf(loadSectionOrder(appContext)) }
    var sectionVisible by remember { mutableStateOf(loadSectionVisibility(appContext)) }
    var sectionOrderInput by remember { mutableStateOf(sectionOrder) }
    var detailOrder by remember { mutableStateOf(loadDetailOrder(appContext)) }
    var detailOrderInput by remember { mutableStateOf(detailOrder) }
    var sectionVisibleInput by remember { mutableStateOf(sectionVisible) }
    var screensaverOn by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getBoolean("screensaver_enabled", false))
    }
    var saverInput by remember { mutableStateOf(false) }
    var sceneInput by remember { mutableStateOf("auto") }
    var wallpaperFxInput by remember { mutableStateOf(true) }
    var showScreensaver by remember { mutableStateOf(false) }
    var showSkyView by remember { mutableStateOf(false) }
    var topBarMenuOpen by remember { mutableStateOf(false) }
    var showAskDialog by remember { mutableStateOf(false) }
    var askAnswer by remember { mutableStateOf<String?>(null) }
    var askLoading by remember { mutableStateOf(false) }
    var geminiKeyInput by remember { mutableStateOf("") }
    var aiProviderInput by remember { mutableStateOf("off") }
    var aiModelInput by remember { mutableStateOf("") }
    var aiBaseUrlInput by remember { mutableStateOf("") }
    var aiOnDeviceOk by remember { mutableStateOf<Boolean?>(null) }
    var omModelInput by remember { mutableStateOf("") }
    var iconPackInput by remember { mutableStateOf(false) }
    var iconPackStatus by remember { mutableStateOf("") }
    var windUnitOverride by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getString("wind_unit_override", "") ?: "")
    }
    var pressureUnitOverride by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getString("pressure_unit_override", "") ?: "")
    }
    var precipUnitOverride by remember {
        mutableStateOf(appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).getString("precip_unit_override", "") ?: "")
    }
    var windUnitInput by remember { mutableStateOf("") }
    var pressureUnitInput by remember { mutableStateOf("") }
    var precipUnitInput by remember { mutableStateOf("") }
    var followLocationPending by remember { mutableStateOf(false) }
    var settingsError by remember { mutableStateOf("") }
    var places by remember { mutableStateOf(loadPlaces(appContext)) }
    var currentPlace by remember { mutableStateOf(currentPlaceName(appContext)) }
    var pendingPlaceName by remember { mutableStateOf("") }
    var placeSearchInput by remember { mutableStateOf("") }
    var placeResults by remember { mutableStateOf<List<SavedPlace>>(emptyList()) }
    var placeSearching by remember { mutableStateOf(false) }

    fun fillFromLastKnownLocation() {
        val lm = appContext.getSystemService(LocationManager::class.java)
        val loc = lm?.let { manager ->
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstNotNullOfOrNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
        }
        if (loc == null) {
            Toast.makeText(appContext, "No recent device location — enter coordinates manually.", Toast.LENGTH_LONG).show()
        } else {
            latInput = "%.5f".format(Locale.ROOT, loc.latitude)
            lonInput = "%.5f".format(Locale.ROOT, loc.longitude)
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            fillFromLastKnownLocation()
            if (followLocationPending) {
                followLocationPending = false
                followOn = true
            }
        } else {
            followLocationPending = false
            Toast.makeText(appContext, "Location permission not granted — enter coordinates manually.", Toast.LENGTH_LONG).show()
        }
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            notifOn = true
        } else {
            Toast.makeText(appContext, "Notifications not granted — weather alerts stay off.", Toast.LENGTH_LONG).show()
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = SettingsBackup.exportTo(appContext, uri)
                Toast.makeText(appContext, if (ok) "Settings backed up" else "Backup failed", Toast.LENGTH_LONG).show()
            }
        }
    }
    val iconPackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val count = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { installIconPack(appContext, uri) }.getOrDefault(0)
                }
                iconPackStatus = if (count > 0) "Icon pack installed: $count icons" else "No usable icons found in that zip"
                iconPackInput = count > 0
                Toast.makeText(appContext, iconPackStatus, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun switchPlace(place: SavedPlace) {
        val lat = "%.5f".format(Locale.ROOT, place.latitude)
        val lon = "%.5f".format(Locale.ROOT, place.longitude)
        repository.saveSettings(repository.apiKey(), lat, lon, repository.units())
        setCurrentPlace(appContext, place.name)
        currentPlace = place.name
        scope.launch { repository.refresh() }
    }

    fun openSettings() {
        apiKeyInput = repository.apiKey()
        owmKeyInput = repository.owmKey()
        geminiKeyInput = repository.aiKey()
        aiProviderInput = repository.aiProvider()
        aiModelInput = repository.aiModel()
        aiBaseUrlInput = repository.aiBaseUrl()
        omModelInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("openmeteo_model", "") ?: ""
        iconPackInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean("icon_pack_enabled", false)
        latInput = repository.latitude()
        lonInput = repository.longitude()
        unitsInput = repository.units()
        providerInput = repository.provider()
        providerKeyInput = repository.providerKeyFor(providerInput)
        intervalInput = AutoRefresh.intervalMinutes(appContext)
        notifOn = AutoRefresh.notificationsEnabled(appContext)
        speakOn = AutoRefresh.speakEnabled(appContext)
        flipAnnounceOn = AutoRefresh.flipAnnounceEnabled(appContext)
        honorDndOn = Speaker.honorDndEnabled(appContext)
        widgetBgInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_background", "theme") ?: "theme"
        iconStyleInput = iconStyle
        widgetStripInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("widget_forecast_strip", "hours") ?: "hours"
        followOn = AutoRefresh.followLocation(appContext)
        dayPreviewOn = AutoRefresh.dayPreviewEnabled(appContext)
        rainOn = AutoRefresh.rainNotificationsEnabled(appContext)
        previewHourInput = AutoRefresh.previewHour(appContext)
        alertMinSevInput = AutoRefresh.alertMinSeverity(appContext)
        persistentOn = AutoRefresh.persistentEnabled(appContext)
        eveningOn = AutoRefresh.eveningEnabled(appContext)
        eveningHourInput = AutoRefresh.eveningHour(appContext)
        quietOn = AutoRefresh.quietTimeEnabled(appContext)
        condFrostOn = AutoRefresh.conditionEnabled(appContext, "frost", true)
        condFrostLevel = AutoRefresh.conditionLevel(appContext, "frost", 1)
        condWindOn = AutoRefresh.conditionEnabled(appContext, "wind", false)
        condWindLevel = AutoRefresh.conditionLevel(appContext, "wind", 1)
        condUvOn = AutoRefresh.conditionEnabled(appContext, "uv", false)
        condUvLevel = AutoRefresh.conditionLevel(appContext, "uv", 1)
        condAqiOn = AutoRefresh.conditionEnabled(appContext, "aqi", false)
        condAqiLevel = AutoRefresh.conditionLevel(appContext, "aqi", 1)
        gadgetbridgeOn = Gadgetbridge.enabled(appContext)
        condPollenOn = AutoRefresh.conditionEnabled(appContext, "pollen", false)
        condPollenLevel = AutoRefresh.conditionLevel(appContext, "pollen", 1)
        flatInput = flatLayoutOn
        shapedInput = shapedLayoutOn
        systemFontInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean("use_system_font", false)
        weatherHapticsInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean("weather_haptics", false)
        searchEngineInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("search_engine", "google") ?: "google"
        detailOrderInput = detailOrder
        sectionOrderInput = sectionOrder
        sectionVisibleInput = sectionVisible
        saverInput = screensaverOn
        sceneInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("scene_override", "auto") ?: "auto"
        wallpaperFxInput = appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean("wallpaper_effects", true)
        windUnitInput = windUnitOverride
        pressureUnitInput = pressureUnitOverride
        precipUnitInput = precipUnitOverride
        settingsError = ""
        pendingPlaceName = currentPlace
        placeSearchInput = ""
        placeResults = emptyList()
        settingsPage = null
        settingsOpen = true
    }

    val backupImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = SettingsBackup.importFrom(appContext, uri)
                Toast.makeText(
                    appContext,
                    if (ok) "Settings restored — review, then Save" else "Restore failed: not a Walker Climate backup",
                    Toast.LENGTH_LONG
                ).show()
                if (ok) openSettings()
            }
        }
    }

    fun useDeviceLocation() {
        if (Build.VERSION.SDK_INT >= 23 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            fillFromLastKnownLocation()
        }
    }

    fun shareWeather() {
        val d = state.data ?: return
        val tempUnit = if (repository.units() == "us") "°F" else "°C"
        val temp = d.currently["temperature"]?.toDoubleOrNull()?.let { kotlin.math.round(it).toInt() }
        val (emoji, label) = conditionDisplay(d.currently["icon"] ?: "")
        val today = d.daily.firstOrNull()
        val place = currentPlace.ifBlank { placeLabel }
        val lines = listOfNotNull(
            "🌤️ Walker Climate — $place",
            temp?.let { "$emoji $it$tempUnit · ${d.currently["summary"] ?: label}" },
            today?.let { "High ${today.tempHigh?.roundToInt() ?: "—"}° · Low ${today.tempLow?.roundToInt() ?: "—"}°" },
            rainSoonText(d.hourly),
            if (d.alerts.isNotEmpty()) "⚠️ ${d.alerts.size} weather alert(s) active" else null
        )
        val text = lines.joinToString("\n")
        // Share as a rendered card image (text summary rides along);
        // falls back to plain text if the bitmap/file step fails.
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(appContext.cacheDir, "shared").apply { mkdirs() }
                    val file = java.io.File(dir, "share-weather.png")
                    val bmp = ShareArt.weatherCard(d, place, repository.units(),
                        providerDisplayName(repository.effectiveProvider()))
                    file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    androidx.core.content.FileProvider.getUriForFile(
                        appContext, "com.walker.walkerclimate.fileprovider", file)
                }.getOrNull()
            }
            val intent = if (uri != null) {
                Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Walker Climate")
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Walker Climate")
                    putExtra(Intent.EXTRA_TEXT, text)
                }
            }
            appContext.startActivity(Intent.createChooser(intent, "Share weather"))
        }
    }

    fun checkForUpdates() {
        Toast.makeText(appContext, "Checking GitHub for updates…", Toast.LENGTH_SHORT).show()
        scope.launch {
            when (val outcome = UpdateChecker.checkVerbose(appContext, "walker-climate")) {
                is UpdateChecker.UpdateCheckOutcome.Found -> { appUpdate = outcome.update; updateDismissed = false }
                is UpdateChecker.UpdateCheckOutcome.UpToDate ->
                    Toast.makeText(appContext, "You're up to date (v${UpdateChecker.installedVersion(appContext)}; latest is v${outcome.latestTag})", Toast.LENGTH_LONG).show()
                is UpdateChecker.UpdateCheckOutcome.Failed ->
                    Toast.makeText(appContext, outcome.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!(repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank())) repository.refresh()
    }

    // Daily location-scene catalogue check (bundled copy is the fallback).
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { SceneCatalog.refreshRemote(appContext) } }
    }

    // Refresh on resume when we have no data yet or it's stale (>10 min), so
    // opening the app doesn't show an old temperature while widgets (updated
    // by the worker) already show newer data.
    DisposableEffect(Unit) {
        val activity = appContext as? ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            val isStale = state.fetchedAt == null ||
                System.currentTimeMillis() - (state.fetchedAt ?: 0L) > 10 * 60 * 1000L
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && (state.data == null || isStale) && !(repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank())) {
                scope.launch { repository.refresh() }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    // Shake to refresh.
    DisposableEffect(Unit) {
        val sm = appContext.getSystemService(android.hardware.SensorManager::class.java)
        val accel = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        var lastShakeMs = 0L
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                val (x, y, z) = event.values
                val mag = kotlin.math.sqrt((x * x + y * y + z * z).toDouble())
                val now = System.currentTimeMillis()
                if (mag > 25.0 && now - lastShakeMs > 2000) {
                    lastShakeMs = now
                    scope.launch { repository.refresh() }
                }
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        if (sm != null && accel != null) {
            sm.registerListener(listener, accel, android.hardware.SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose { sm?.unregisterListener(listener) }
    }

    // Screensaver when power connects (if enabled in Settings).
    DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_POWER_CONNECTED && screensaverOn) {
                    showScreensaver = true
                }
            }
        }
        val filter = android.content.IntentFilter(Intent.ACTION_POWER_CONNECTED)
        androidx.core.content.ContextCompat.registerReceiver(
            appContext, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED
        )
        onDispose { runCatching { appContext.unregisterReceiver(receiver) } }
    }

    // Re-check for app updates on resume (throttled to hourly); also repaint
    // the widget so theme/background changes are reflected immediately.
    DisposableEffect(Unit) {
        val activity = appContext as? ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(appContext)
                val now = System.currentTimeMillis()
                if (now - lastUpdateCheck > 3_600_000L) {
                    lastUpdateCheck = now
                    scope.launch {
                        val found = UpdateChecker.check(appContext, "walker-climate")
                        if (found != null) { appUpdate = found; updateDismissed = false }
                    }
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val data = state.data
    LaunchedEffect(data?.latitude, data?.longitude) {
        val lat = data?.latitude
        val lon = data?.longitude
        placeLabel = if (lat == null || lon == null) {
            ""
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val results = Geocoder(appContext, Locale.getDefault()).getFromLocation(lat, lon, 1)
                    val place = results?.firstOrNull()
                    val city = place?.locality ?: place?.subAdminArea ?: ""
                    val area = place?.adminArea ?: ""
                    listOf(city, area).filter { it.isNotBlank() }.joinToString(", ")
                }.getOrNull().orEmpty()
            }
        }
    }

    val scrollState = rememberScrollState()
    // Overcast-style scroll collapse: drives hero shrink, backdrop blur and
    // the sticky collapsed summary line (all from one scroll progress).
    val collapseProgress = (scrollState.value / with(LocalDensity.current) { 140.dp.toPx() }).coerceIn(0f, 1f)
    // Flat (Overcast-style) layout: transparent surfaces scoped to the main
    // scroll content only, so dialogs/settings keep their normal containers.
    // The optional shaped layout overrides flat while enabled.
    val effectiveFlat = flatLayoutOn && !shapedLayoutOn
    val contentColorScheme = if (effectiveFlat) {
        val base = MaterialTheme.colorScheme
        val fg = if (darkTheme) Color.White else Color(0xFF10151D)
        val fgVar = if (darkTheme) Color(0xCCFFFFFF) else Color(0xFF44474F)
        base.copy(
            surface = Color.Transparent,
            surfaceVariant = Color.Transparent,
            surfaceContainerLowest = Color.Transparent,
            surfaceContainerLow = Color.Transparent,
            surfaceContainer = Color.Transparent,
            surfaceContainerHigh = Color.Transparent,
            surfaceContainerHighest = Color.Transparent,
            background = Color.Transparent,
            onSurface = fg,
            onSurfaceVariant = fgVar,
            onBackground = fg
        )
    } else {
        MaterialTheme.colorScheme
    }
    // Flat-mode typography polish: tracked, semibold section titles.
    val contentTypography = if (effectiveFlat) {
        val typo = MaterialTheme.typography
        typo.copy(
            titleMedium = typo.titleMedium.copy(letterSpacing = 0.8.sp, fontWeight = FontWeight.Bold),
            titleSmall = typo.titleSmall.copy(letterSpacing = 0.5.sp, fontWeight = FontWeight.Bold),
            labelLarge = typo.labelLarge.copy(letterSpacing = 0.6.sp)
        )
    } else {
        MaterialTheme.typography
    }
    var chartSelectedIndex by remember { mutableIntStateOf(-1) }
    var selectedHour by remember { mutableStateOf<HourEntry?>(null) }
    var selectedDay by remember { mutableStateOf<DayEntry?>(null) }
    var expandedDayEpoch by remember { mutableLongStateOf(-1L) }
    var showAlertsDialog by remember { mutableStateOf(false) }
    // Widget tap-zone deep links: scroll to the hourly/daily section once measured.
    var hourlySectionY by remember { mutableIntStateOf(-1) }
    var dailySectionY by remember { mutableIntStateOf(-1) }
    var deepLinkScrolled by remember { mutableStateOf(false) }
    // Tapping an alert notification opens the alert popup directly.
    LaunchedEffect(initialSection, data?.alerts?.size) {
        if (initialSection == "alerts" && !data?.alerts.isNullOrEmpty()) {
            showAlertsDialog = true
        }
    }
    LaunchedEffect(initialSection, hourlySectionY, dailySectionY) {
        if (deepLinkScrolled) return@LaunchedEffect
        val target = when (initialSection) {
            "hourly" -> hourlySectionY
            "daily" -> dailySectionY
            else -> -1
        }
        if (target > 0) {
            scrollState.animateScrollTo(target)
            deepLinkScrolled = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                // One line, ellipsized: never let the title squeeze into a
                // letter-per-line column when the actions need the width
                // (the v1.28 Sky/Ask text buttons did exactly that).
                title = {
                    Text(
                        "Walker Climate",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    TextButton(
                        enabled = !state.loading && !(repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank()),
                        onClick = { scope.launch { repository.refresh() } }
                    ) { Text("⟳ Update") }
                    IconButton(onClick = { openSettings() }) {
                        Text(
                            "⚙",
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.semantics { contentDescription = "Settings" }
                        )
                    }
                    // Secondary actions live in the overflow menu: as labelled
                    // text buttons they took the whole bar and crushed the title.
                    Box {
                        IconButton(onClick = { topBarMenuOpen = true }) {
                            Text(
                                "⋮",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.semantics { contentDescription = "More actions" }
                            )
                        }
                        DropdownMenu(
                            expanded = topBarMenuOpen,
                            onDismissRequest = { topBarMenuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("🌌 Sky") },
                                enabled = state.data != null,
                                onClick = { topBarMenuOpen = false; showSkyView = true }
                            )
                            if (repository.aiUsable()) {
                                DropdownMenuItem(
                                    text = { Text("✨ AI summary") },
                                    onClick = { topBarMenuOpen = false; showAskDialog = true }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("↗ Share") },
                                enabled = state.data != null,
                                onClick = { topBarMenuOpen = false; shareWeather() }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            Box(
                Modifier.matchParentSize()
                    .progressiveBlur((collapseProgress * 18f).dp)
                    .background(conditionGradient(state.data?.currently?.get("icon") ?: "", darkTheme))
            ) {
                WeatherEffectLayer(
                    icon = state.data?.currently?.get("icon") ?: "",
                    modifier = Modifier.matchParentSize(),
                    hot = state.data?.currently?.get("temperature")?.toDoubleOrNull()?.let { t ->
                        if (repository.units() == "us") t >= 82 else t >= 28
                    } ?: false
                )
            }
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = { scope.launch { repository.refresh() } },
            modifier = Modifier.fillMaxSize()
        ) {
            if (repository.effectiveProvider() == "pirate" && repository.apiKey().isBlank()) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("🌤️", style = MaterialTheme.typography.displayMedium)
                    Spacer(Modifier.height(16.dp))
                    Text("Welcome to Walker Climate", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Add your free Pirate Weather API key and a location in Settings, then tap Update to load current conditions, hourly and daily forecasts, and alerts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { openSettings() }) { Text("Open settings") }
                }
            } else if (data == null) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.loading) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("Loading weather…", style = MaterialTheme.typography.bodyLarge)
                    } else {
                        Text("🌧️", style = MaterialTheme.typography.displayMedium)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            state.error ?: "No weather data yet. Tap ⟳ Update to load it.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { scope.launch { repository.refresh() } }) { Text("⟳ Update now") }
                    }
                }
            } else {
                val units = repository.units()
                val tempUnit = if (units == "us") "°F" else "°C"
                val windUnit = when (units) { "us", "uk2" -> "mph"; "ca" -> "km/h"; else -> "m/s" }
                val distUnit = if (units == "us" || units == "uk2") "mi" else "km"
                val pressureUnit = if (units == "us") "inHg" else "hPa"
                MaterialTheme(
                    colorScheme = contentColorScheme,
                    typography = contentTypography,
                    shapes = if (shapedLayoutOn) ShapedShapes else MaterialTheme.shapes
                ) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scrollState)
                        .padding(horizontal = if (shapedLayoutOn) 16.dp else if (effectiveFlat) 18.dp else 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shapedLayoutOn) 14.dp else if (effectiveFlat) 18.dp else 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                currentPlace.ifBlank { placeLabel.ifBlank { "%.4f, %.4f".format(Locale.ROOT, data.latitude, data.longitude) } },
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1
                            )
                            Text(
                                "Updated ${formatClock(state.fetchedAt)}${state.fetchedAt?.let { " (${ageText(it)})" }.orEmpty()}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (state.fromCache) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("Cached", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (places.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(places) { place ->
                                FilterChip(
                                    selected = place.name == currentPlace,
                                    onClick = { switchPlace(place) },
                                    label = { Text(place.name) },
                                    leadingIcon = { Text("📍") }
                                )
                            }
                        }
                    }
                    if (state.error != null) {
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Text(
                                "Update failed: ${state.error}" + if (state.fromCache || state.fetchedAt != null) " Showing last good data." else "",
                                Modifier.padding(12.dp),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    // Current conditions
                    Card(Modifier.fillMaxWidth()) {
                        Box {
                            WeatherEffectLayer(
                                icon = data.currently["icon"] ?: "",
                                modifier = Modifier.matchParentSize(),
                                hot = data.currently["temperature"]?.toDoubleOrNull()?.let { t ->
                                    if (tempUnit == "°F") t >= 82 else t >= 28
                                } ?: false
                            )
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("NOW", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            val (emoji, conditionLabel) = conditionDisplay(data.currently["icon"] ?: "")
                            // Overcast-style: hero temp shrinks as the content scrolls up.
                            val shrinkDistancePx = with(LocalDensity.current) { 140.dp.toPx() }
                            val collapseProgress = (scrollState.value / shrinkDistancePx).coerceIn(0f, 1f)
                            val heroTempSize = 120f + (52f - 120f) * collapseProgress
                            val heroEmojiSize = 36f + (20f - 36f) * collapseProgress
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = (8f - 6f * collapseProgress).dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val scrubHour = if (chartSelectedIndex >= 0) data.hourly.getOrNull(chartSelectedIndex) else null
                                if (scrubHour != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.clickable { chartSelectedIndex = -1 }
                                    ) {
                                        Text(
                                            "Preview ${epochTime(scrubHour.epoch, "h a")} ✕",
                                            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }
                                WeatherGlyph(icon = scrubHour?.icon ?: (data.currently["icon"] ?: ""), style = iconStyle, size = heroEmojiSize.dp)
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(
                                        scrubHour?.temperature?.let { formatNum(it.toString()) } ?: formatNum(data.currently["temperature"]),
                                        fontFamily = TallTempFontFamily,
                                        fontSize = heroTempSize.sp,
                                        lineHeight = (heroTempSize * 0.87f).sp,
                                        letterSpacing = ((-4f + 3f * collapseProgress).sp)
                                    )
                                    Text(
                                        tempUnit,
                                        fontFamily = TallTempFontFamily,
                                        fontSize = (36f + (20f - 36f) * collapseProgress).sp,
                                        lineHeight = (36f + (20f - 36f) * collapseProgress).sp,
                                        modifier = Modifier.padding(top = (14f - 8f * collapseProgress).dp)
                                    )
                                }
                                Text(
                                    scrubHour?.summary?.takeIf { it.isNotBlank() }
                                        ?: (data.currently["summary"]?.ifBlank { conditionLabel } ?: conditionLabel),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    if (scrubHour != null) {
                                        "💧${percentText(scrubHour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")} precip"
                                    } else {
                                        "Feels like ${formatNum(data.currently["apparentTemperature"])}$tempUnit"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (scrubHour == null) {
                                    val yesterdayTemp = remember(data) { WeatherApi.yesterdayTempAtSameHour(appContext) }
                                    val diff = yesterdayTemp?.let { y ->
                                        data.currently["temperature"]?.toDoubleOrNull()?.let { now ->
                                            kotlin.math.round(now - y).toInt()
                                        }
                                    }
                                    if (diff != null && diff != 0) {
                                        Text(
                                            if (diff > 0) "↗ $diff° warmer than yesterday at this hour"
                                            else "↘ ${-diff}° cooler than yesterday at this hour",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()
                            val uvPeak = data.hourly.filter { entry ->
                                entry.uvIndex != null &&
                                    Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
                            }.maxByOrNull { it.uvIndex ?: 0.0 }
                            val moonEvents = remember(data.latitude, data.longitude) {
                                moonRiseSet(LocalDate.now(), data.latitude, data.longitude)
                            }
                            val detailItems = mutableListOf<Pair<String, String>>().apply {
                                add("Humidity" to percentText(data.currently["humidity"]))
                                add("Wind" to windText(data.currently["windSpeed"], units, windUnitOverride, repository.effectiveProvider(), data.currently["windBearing"]))
                                add("Gusts" to windText(data.currently["windGust"], units, windUnitOverride, repository.effectiveProvider()))
                                add("Dew point" to "${formatNum(data.currently["dewPoint"])}$tempUnit")
                                add("Pressure" to pressureText(data.currently["pressure"], units, pressureUnitOverride, repository.effectiveProvider()))
                                add("UV index" to formatNum(data.currently["uvIndex"], 0))
                                uvPeak?.let { add("UV peak" to "${it.uvIndex!!.roundToInt()} at ${epochTime(it.epoch, "h:mm a")}") }
                                add("Visibility" to "${formatNum(data.currently["visibility"])} $distUnit")
                                add("Cloud cover" to percentText(data.currently["cloudCover"]))
                                add("Precip chance" to percentText(data.currently["precipProbability"]))
                                state.otherTemp?.let { altTemp ->
                                    add("Alt source (${state.otherProviderLabel ?: "other"})" to "${formatNum(altTemp.toString())}$tempUnit")
                                }
                                val todayD = data.daily.firstOrNull()
                                if (todayD != null && todayD.sunriseEpoch > 0) {
                                    add("Sunrise" to epochTime(todayD.sunriseEpoch, "h:mm a"))
                                }
                                if (todayD != null && todayD.sunsetEpoch > 0) {
                                    add("Sunset" to epochTime(todayD.sunsetEpoch, "h:mm a"))
                                }
                                add("Moon" to moonPhaseText(LocalDate.now()))
                                moonEvents.first?.let { add("Moonrise" to epochTime(it, "h:mm a")) }
                                moonEvents.second?.let { add("Moonset" to epochTime(it, "h:mm a")) }
                                state.storm?.let { stormData ->
                                    stormRiskLabel(stormData)?.let { label -> add("Storm risk" to label) }
                                }
                            }
                            val orderedDetailItems = detailOrder.mapNotNull { key ->
                                detailItems.firstOrNull { detailKeyForLabel(it.first) == key }
                            } + detailItems.filter { item ->
                                detailOrder.none { detailKeyForLabel(item.first) == it }
                            }
                            if (shapedLayoutOn) {
                                // Shaped layout: Breezy-style detail tiles in a
                                // two-column grid with alternating expressive corners.
                                orderedDetailItems.chunked(2).forEachIndexed { rowIdx, pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        pair.forEachIndexed { colIdx, (label, value) ->
                                            Surface(
                                                shape = shapedTileShape(rowIdx * 2 + colIdx),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(label, style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                                    Text(value, style = MaterialTheme.typography.bodyLarge,
                                                        fontWeight = FontWeight.SemiBold, maxLines = 2)
                                                }
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                orderedDetailItems.forEach { (label, value) -> DetailRow(label, value) }
                            }
                        }
                        }
                    }

                    DaySummaryCard(data, state.aqi, tempUnit)

                    AiAdviceCard(data, repository.aiConfig(), tempUnit)

                    // Rain starting soon (mirrors Walker Info): first upcoming hour at >=50% precip chance.
                    val rainSoon = data.hourly.drop(1).firstOrNull { entry ->
                        val p = entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
                        p >= 0.5
                    }
                    if (rainSoon != null) {
                        val rainPct = ((rainSoon.precipProbability ?: 0.0).let { if (it <= 1.0) it * 100 else it }).roundToInt()
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("🌧", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Rain likely starting around ${epochTime(rainSoon.epoch, "EEE h:mm a")} ($rainPct% chance)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    // Alerts: compact banner only; full details in a popup dialog.
                    if (data.alerts.isNotEmpty()) {
                        Card(
                            Modifier.fillMaxWidth().clickable { showAlertsDialog = true },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("⚠️", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${data.alerts.size} weather alert${if (data.alerts.size == 1) "" else "s"}: ${data.alerts.first().title}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                Text(
                                    "View ›",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Movable home sections (Settings → Home sections to reorder/hide).
                    sectionOrder.filter { sectionVisible[it] == true }.forEach { key ->
                        when (key) {
                            "aqi" -> state.aqi?.let { AqiCard(it) }
                            "pollen" -> state.aqi?.let { PollenCard(it) }
                            "marine" -> state.marine?.let { MarineCard(it, repository.units()) }
                            "graph" -> {
                                UnifiedHourlyGraphCard(
                                    data.hourly,
                                    data.minutely,
                                    repository.units(),
                                    repository.effectiveProvider(),
                                    windUnitOverride,
                                    pressureUnitOverride,
                                    chartSelectedIndex
                                ) { chartSelectedIndex = it }
                                DayDialCard(data.hourly, chartSelectedIndex) { chartSelectedIndex = it }
                            }
                            "temphistory" -> TempHistoryCard(appContext)
                            "insights" -> InsightsCard(data, repository.units())
                            "sun" -> SunArcCard(data.daily.firstOrNull(), data.latitude, data.longitude, data.hourly)
                            "activities" -> ActivitiesCard(data.hourly, data.daily.firstOrNull(), repository.units())
                            "radar" -> RadarCard(latitude = data.latitude, longitude = data.longitude)
                        }
                    }

                    // Hourly strip
                    Text("Next hours", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(top = 4.dp).onGloballyPositioned { hourlySectionY = it.positionInParent().y.toInt() })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(data.hourly) { hour ->
                            Card(Modifier.width(88.dp).clickable { selectedHour = hour }) {
                                Column(
                                    Modifier.padding(10.dp).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(epochTime(hour.epoch, "h a"), style = MaterialTheme.typography.labelLarge)
                                    WeatherGlyph(icon = hour.icon, style = iconStyle, size = 28.dp)
                                    Text(
                                        hour.temperature?.let { "${it.roundToInt()}°" } ?: "—",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                    Text(
                                        "💧${percentText(hour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Daily list (Overcast-style rows; tap a day to expand its hours)
                    Text("Next days", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(top = 4.dp).onGloballyPositioned { dailySectionY = it.positionInParent().y.toInt() })
                    val weekMin = data.daily.mapNotNull { it.tempLow }.minOrNull()
                    val weekMax = data.daily.mapNotNull { it.tempHigh }.maxOrNull()
                    val weekRange = ((weekMax ?: 0.0) - (weekMin ?: 0.0)).coerceAtLeast(1.0)
                    data.daily.forEachIndexed { dayIndex, day ->
                        val isExpanded = expandedDayEpoch == day.epoch
                        Card(Modifier.fillMaxWidth().clickable { expandedDayEpoch = if (isExpanded) -1L else day.epoch }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (effectiveFlat && dayIndex > 0) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(epochTime(day.epoch, "EEE, MMM d"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Text(conditionDisplay(day.icon).second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    }
                                    WeatherGlyph(icon = day.icon, style = iconStyle, size = 28.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "💧${percentText(day.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, color = Color(0xFF7FB2E5)),
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("${day.tempLow?.roundToInt() ?: "—"}°", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        Modifier.width(64.dp).height(6.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        val loFrac = if (weekMin != null && weekMax != null) (((day.tempLow ?: weekMin) - weekMin) / weekRange).coerceIn(0.0, 1.0) else 0.0
                                        val hiFrac = if (weekMin != null && weekMax != null) (((day.tempHigh ?: weekMax) - weekMin) / weekRange).coerceIn(0.0, 1.0) else 1.0
                                        Box(
                                            Modifier
                                                .offset(x = (64 * loFrac).dp)
                                                .width(((hiFrac - loFrac) * 64).dp.coerceAtLeast(6.dp))
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(50))
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(Color(0xFF7FB2E5), Color(0xFFFFC94D), Color(0xFFE8734A))
                                                    )
                                                )
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("${day.tempHigh?.roundToInt() ?: "—"}°", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isExpanded) "▴" else "▾", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (isExpanded) {
                                    val dayDate = Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate()
                                    val dayHours = data.hourly.filter { entry ->
                                        Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).toLocalDate() == dayDate
                                    }
                                    if (dayHours.isEmpty()) {
                                        Text("No hourly data for this day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(dayHours) { hour ->
                                                Column(
                                                    Modifier.width(60.dp).padding(4.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Text(epochTime(hour.epoch, "h a"), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                                    WeatherGlyph(icon = hour.icon, style = iconStyle, size = 20.dp)
                                                    Text("${hour.temperature?.roundToInt() ?: "—"}°", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                                    Text(
                                                        "💧${percentText(hour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: "")}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        ("Data: " + providerDisplayName(repository.effectiveProvider())) +
                            (state.fetchedAt?.let { " · updated ${formatClock(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                }
                }
            }
        }
        // Collapsed sticky summary (Overcast-style): fades in at the top once
        // the hero has scrolled away — temp · condition · H/L on one line.
        if (collapseProgress > 0.35f) {
            data?.let { wd ->
                val stickyTemp = wd.currently["temperature"]?.toDoubleOrNull()
                if (stickyTemp != null) {
                    val (_, stickyLabel) = conditionDisplay(wd.currently["icon"] ?: "")
                    val stickyToday = wd.daily.firstOrNull()
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .alpha(collapseProgress)
                    ) {
                        Surface(
                            onClick = { scope.launch { scrollState.animateScrollTo(0) } },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = if (effectiveFlat) 0.55f else 0.88f),
                            shadowElevation = 4.dp,
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Text(
                                "${stickyTemp.roundToInt()}° · $stickyLabel · H ${stickyToday?.tempHigh?.roundToInt() ?: "—"}° L ${stickyToday?.tempLow?.roundToInt() ?: "—"}°",
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        }
    }

    selectedHour?.let { hour ->
        AlertDialog(
            onDismissRequest = { selectedHour = null },
            title = { Text(epochTime(hour.epoch, "EEE h:mm a")) },
            text = {
                Column {
                    DetailRow("Temperature", "${formatNum(hour.temperature?.toString())}°")
                    hour.apparentTemperature?.let { DetailRow("Feels like", "${formatNum(it.toString())}°") }
                    DetailRow("Precip chance", percentText(hour.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: ""))
                    hour.precipIntensity?.let { DetailRow("Precip rate", precipRateText(it, repository.units(), precipUnitOverride)) }
                    hour.precipAccumulation?.let { DetailRow("Precip amount", precipAmountText(it, repository.units(), precipUnitOverride)) }
                    hour.humidity?.let { DetailRow("Humidity", percentText(it.toString())) }
                    hour.uvIndex?.let { DetailRow("UV index", formatNum(it.toString(), 0)) }
                    hour.dewPoint?.let { DetailRow("Dew point", "${formatNum(it.toString())}°") }
                    hour.windSpeed?.let { DetailRow("Wind", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    hour.windGust?.let { DetailRow("Gusts", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    hour.cloudCover?.let { DetailRow("Cloud cover", percentText(it.toString())) }
                    hour.pressure?.let { DetailRow("Pressure", "${formatNum(it.toString())} ${if (repository.units() == "us") "inHg" else "hPa"}") }
                }
            },
            confirmButton = { TextButton(onClick = { selectedHour = null }) { Text("Done") } }
        )
    }

    selectedDay?.let { day ->
        AlertDialog(
            onDismissRequest = { selectedDay = null },
            title = { Text(epochTime(day.epoch, "EEEE, MMM d")) },
            text = {
                Column {
                    DetailRow("High / Low", "${day.tempHigh?.let { formatNum(it.toString(), 0) } ?: "—"}° / ${day.tempLow?.let { formatNum(it.toString(), 0) } ?: "—"}°")
                    DetailRow("Day", conditionDisplay(day.icon).second)
                    val nightEntry = data?.hourly?.filter { entry ->
                        Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).toLocalDate() ==
                            Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate()
                    }?.minByOrNull { entry ->
                        kotlin.math.abs(Instant.ofEpochSecond(entry.epoch).atZone(ZoneId.systemDefault()).hour - 23)
                    }
                    nightEntry?.let { entry ->
                        DetailRow(
                            "Night",
                            "${conditionDisplay(entry.icon).second} · ${entry.temperature?.let { "${it.roundToInt()}°" } ?: "—"} at ${epochTime(entry.epoch, "h:mm a")}"
                        )
                    }
                    day.apparentHigh?.let { DetailRow("Feels high", "${formatNum(it.toString())}°") }
                    day.apparentLow?.let { DetailRow("Feels low", "${formatNum(it.toString())}°") }
                    DetailRow("Precip chance", percentText(day.precipProbability?.let { if (it <= 1.0) (it * 100).toString() else it.toString() } ?: ""))
                    day.precipAccumulation?.let { DetailRow("Precip total", "${formatNum(it.toString())} ${if (repository.units() == "us") "in" else "mm"}") }
                    day.windSpeed?.let { DetailRow("Wind", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    day.windGust?.let { DetailRow("Gusts", "${formatNum(it.toString())} ${windUnitFor(repository.units())}") }
                    day.uvIndex?.let { DetailRow("UV max", formatNum(it.toString(), 0)) }
                    if (day.sunriseEpoch > 0) DetailRow("Sunrise", epochTime(day.sunriseEpoch, "h:mm a"))
                    if (day.sunsetEpoch > 0) DetailRow("Sunset", epochTime(day.sunsetEpoch, "h:mm a"))
                    if (day.sunriseEpoch > 0 && day.sunsetEpoch > day.sunriseEpoch) {
                        val dayTwi = remember(day.epoch, data?.latitude, data?.longitude) {
                            civilTwilight(
                                Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate(),
                                data?.latitude ?: 0.0,
                                data?.longitude ?: 0.0
                            )
                        }
                        DetailRow("Golden hour (evening)", epochRangeLabel(day.sunsetEpoch - 3600, day.sunsetEpoch))
                        DetailRow(
                            "Blue hour (evening)",
                            epochRangeLabel(day.sunsetEpoch, dayTwi.second ?: day.sunsetEpoch + 1800)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedDay = null }) { Text("Done") } }
        )
    }

    if (showAlertsDialog) {
        val alerts = data?.alerts.orEmpty()
        AlertDialog(
            onDismissRequest = { showAlertsDialog = false },
            title = { Text("⚠️ Weather alerts") },
            text = {
                if (alerts.isEmpty()) {
                    Text("No active alerts right now.")
                } else {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        alerts.forEachIndexed { index, alert ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        alert.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (alert.severity.isNotBlank()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.error,
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                alert.severity.uppercase(Locale.ROOT),
                                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onError
                                            )
                                        }
                                    }
                                }
                                Text(
                                    "${epochTime(alert.startEpoch, "EEE h:mm a")} – ${epochTime(alert.endEpoch, "EEE h:mm a")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (alert.description.isNotBlank()) {
                                    Text(alert.description, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (alert.areas.isNotBlank()) {
                                    Text(
                                        "Areas: ${alert.areas}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (index < alerts.lastIndex) HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAlertsDialog = false }) { Text("Done") } }
        )
    }

    if (showSkyView) {
        data?.let { wd ->
            SkyViewScreen(wd, currentPlace.ifBlank { placeLabel }, onClose = { showSkyView = false })
        }
    }

    if (showAskDialog) {
        // ✨ button: straight to a "rest of today" summary — no prompt to
        // type. Generates on open; failures explain themselves in-dialog.
        LaunchedEffect(Unit) {
            val wd = data
            if (wd != null && !askLoading) {
                askLoading = true
                askAnswer = null
                val ans = AiWeather.askDetailed(
                    repository.aiConfig(),
                    AiWeather.restOfDayPrompt(wd)
                )
                askAnswer = ans.text ?: ("⚠️ " + (ans.error ?: "Couldn't generate a summary just now."))
                askLoading = false
            }
        }
        AlertDialog(
            onDismissRequest = { showAskDialog = false },
            title = { Text("✨ Rest of today") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (askLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            "Summarizing the rest of today…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    askAnswer?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text(
                        "Generated by ${AiWeather.displayName(repository.aiConfig().provider)} from the forecast for the rest of today.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showAskDialog = false }) { Text("Close") } }
        )
    }

    if (showScreensaver) {
        var saverTick by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
        LaunchedEffect(showScreensaver) {
            while (true) {
                kotlinx.coroutines.delay(20_000)
                saverTick = System.currentTimeMillis() / 1000
            }
        }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showScreensaver = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black)
                    .clickable { showScreensaver = false }
            ) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        epochTime(saverTick, "h:mm"),
                        fontFamily = TallTempFontFamily,
                        fontSize = 84.sp,
                        color = Color.White
                    )
                    data?.let { wd ->
                        val saverTemp = wd.currently["temperature"]?.toDoubleOrNull()
                        val saverLabel = conditionDisplay(wd.currently["icon"] ?: "").second
                        Text(
                            "${saverTemp?.roundToInt() ?: "—"}° · $saverLabel",
                            fontSize = 28.sp,
                            color = Color.White
                        )
                        Text(
                            epochTime(saverTick, "EEEE, MMM d"),
                            fontSize = 16.sp,
                            color = Color(0xFFBBBBBB)
                        )
                    }
                    Text("Tap anywhere to dismiss", fontSize = 14.sp, color = Color(0xFF888888))
                }
            }
        }
    }

    if (appUpdate != null && !updateDismissed) {
        UpdateAvailableDialog(appUpdate!!) { updateDismissed = true }
    }

    BackHandler(enabled = settingsOpen) {
        if (settingsPage != null) settingsPage = null else settingsOpen = false
    }

    if (settingsOpen) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { settingsOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val pageTitle = when (settingsPage) {
                    "source" -> "Weather source"
                    "ai" -> "AI advice"
                    "location" -> "Location & places"
                    "units" -> "Units & refresh"
                    "notifications" -> "Notifications & voice"
                    "display" -> "Display & layout"
                    "home" -> "Home screen"
                    "widgets" -> "Widgets"
                    "backup" -> "Backup & updates"
                    else -> "Walker Climate settings"
                }
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            if (settingsPage != null) settingsPage = null else settingsOpen = false
                        }) {
                            Text(if (settingsPage != null) "←" else "✕", style = MaterialTheme.typography.headlineSmall)
                        }
                        Text(pageTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider()
                    Box(Modifier.weight(1f)) {
                        key(settingsPage) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (settingsPage) {
                                null -> {
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "source" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("🌐", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Weather source", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("Data source: " + providerDisplayName(providerInput), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "ai" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("✨", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("AI advice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(AiWeather.displayName(aiProviderInput), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "location" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("📍", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Location & places", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(if (latInput.isBlank() || lonInput.isBlank()) "Not set" else "${latInput.trim()}, ${lonInput.trim()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "units" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("📏", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Units & refresh", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${unitsInput.uppercase()} · refresh " + if (intervalInput == 0) "off" else "${intervalInput} min", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "notifications" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("🔔", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Notifications & voice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(listOfNotNull(if (notifOn) "Alerts on" else "Alerts off", if (speakOn) "voice on" else null, if (quietOn) "quiet time" else null, if (flipAnnounceOn) "going dark" else null).joinToString(" \u00b7 "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "display" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("🎨", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Display & layout", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(listOfNotNull(when { shapedInput -> "Shaped"; flatInput -> "Flat"; else -> "Cards" }, if (systemFontInput) "system font" else null).joinToString(" \u00b7 "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "home" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("🏠", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Home screen", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${sectionOrderInput.size} sections \u00b7 ${detailOrderInput.size} details", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "widgets" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("🧩", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Widgets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("Background: $widgetBgInput \u00b7 strip: $widgetStripInput", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(
                                        Modifier.fillMaxWidth().clickable { settingsPage = "backup" }
                                    ) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("💾", fontSize = 22.sp)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Backup & updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("Export / import settings", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                "source" -> {
OutlinedTextField(
                        apiKeyInput, { apiKeyInput = it },
                        label = { Text("Pirate Weather API key") },
                        placeholder = { Text("Enter your API key") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Text(
                        "Get a free key at pirateweather.net — stored only on this device (encrypted).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Forecast provider", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "pirate" to "Pirate Weather",
                            "openmeteo" to "Open-Meteo (no key)",
                            "metnorway" to "MET Norway (no key)",
                            "openweather" to "OpenWeatherMap",
                            "tomorrow" to "Tomorrow.io",
                            "visualcrossing" to "Visual Crossing",
                            "weatherapi" to "WeatherAPI.com",
                            "weatherchannel" to "The Weather Channel",
                            "yandex" to "Yandex",
                            "nws" to "US NWS (no key)",
                            "imgw" to "IMGW-PIB (no key)"
                        ).forEach { (value, label) ->
                            FilterChip(selected = providerInput == value, onClick = {
                                providerInput = value
                                providerKeyInput = repository.providerKeyFor(value)
                            }, label = { Text(label) })
                        }
                    }
                    if (providerInput == "pirate" && apiKeyInput.isBlank()) {
                        Text(
                            "No key saved — Open-Meteo will be used until you add one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    } else if (providerInput == "openmeteo") {
                        Text(
                            "Open-Meteo needs no API key. Alerts come from MET Norway when available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Open-Meteo model", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "" to "Best mix (default)",
                                "ecmwf_ifs025" to "ECMWF IFS",
                                "ecmwf_aifs025_single" to "ECMWF AI",
                                "gfs_seamless" to "GFS",
                                "icon_seamless" to "ICON",
                                "ukmo_seamless" to "UKMO",
                                "gem_seamless" to "GEM"
                            ).forEach { (value, label) ->
                                FilterChip(selected = omModelInput == value, onClick = { omModelInput = value }, label = { Text(label) })
                            }
                        }
                        Text(
                            "Pin a single model instead of Open-Meteo's seamless blend.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (providerInput == "metnorway") {
                        Text(
                            "MET Norway (api.met.no) needs no API key and includes official warnings where issued. Data is converted from metric.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (providerInput == "openweather" && owmKeyInput.isBlank()) {
                        Text(
                            "No OpenWeatherMap key saved — Open-Meteo will be used until you add one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (providerInput == "openweather") {
                        OutlinedTextField(
                            owmKeyInput, { owmKeyInput = it },
                            label = { Text("OpenWeatherMap API key") },
                            placeholder = { Text("OneCall 3.0 key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text(
                            "Get a key at openweathermap.org (OneCall 3.0) — stored only on this device (encrypted). Alerts included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (ExtraProviders.keyRequired(providerInput)) {
                        OutlinedTextField(
                            providerKeyInput, { providerKeyInput = it },
                            label = { Text("${providerDisplayName(providerInput)} API key") },
                            placeholder = { Text("Stored only on this device (encrypted)") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text(
                            providerKeyHelp(providerInput),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (providerKeyInput.isBlank()) {
                            Text(
                                "No key saved — Open-Meteo will be used until you add one.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    } else if (providerInput == "nws") {
                        Text(
                            "US National Weather Service needs no key and only covers the United States. Daily highs/lows are derived from its day/night periods; alerts included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (providerInput == "imgw") {
                        Text(
                            "IMGW-PIB needs no key: Open-Meteo forecast with live Polish station measurements and official warnings. Poland only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                                }
                                "ai" -> {
Text("AI advice (optional)", style = MaterialTheme.typography.titleSmall)
                    LaunchedEffect(aiProviderInput) {
                        if (aiProviderInput == "ondevice") {
                            aiOnDeviceOk = OnDeviceAi.isSupported()
                            // Kick off the model download now (it can take
                            // minutes on first use) so summaries are ready later.
                            if (aiOnDeviceOk == true) OnDeviceAi.ensureDownloaded()
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("off", "ondevice", "gemini", "openrouter", "openai", "custom").forEach { value ->
                            FilterChip(selected = aiProviderInput == value,
                                onClick = { aiProviderInput = value },
                                label = { Text(AiWeather.displayName(value)) })
                        }
                    }
                    when (aiProviderInput) {
                        "off" -> Text(
                            "AI advice and the ✨ summary button are off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        "ondevice" -> Text(
                            "Gemini Nano runs entirely on this device — no API key, and prompts never leave the phone. The model may download on first use." +
                                when (aiOnDeviceOk) {
                                    true -> " ✓ Available on this device."
                                    false -> " ✗ Not available on this device (needs an AICore-capable phone). The summary will report it can't answer."
                                    null -> " Checking availability…"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        else -> {
                            OutlinedTextField(
                                geminiKeyInput, { geminiKeyInput = it },
                                label = { Text("${AiWeather.displayName(aiProviderInput)} API key") },
                                placeholder = { Text("For AI advice & Ask (optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                aiModelInput, { aiModelInput = it },
                                label = { Text("Model (blank = default)") },
                                placeholder = { Text(AiWeather.defaultModel(aiProviderInput).ifBlank { "e.g. gpt-4o-mini" }) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            if (aiProviderInput in setOf("openai", "openrouter", "custom")) {
                                OutlinedTextField(
                                    aiBaseUrlInput, { aiBaseUrlInput = it },
                                    label = { Text("Base URL (blank = default)") },
                                    placeholder = { Text(AiWeather.defaultBaseUrl(aiProviderInput).ifBlank { "https://your-endpoint/v1" }) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                            }
                            Text(
                                "Enables the AI advice card and the ✨ summary button (a summary of the rest of today, no prompt needed). A compact summary of the current forecast is sent to the chosen provider. Stored only on this device (encrypted).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                                }
                                "location" -> {
Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            latInput, { latInput = it; pendingPlaceName = "" },
                            label = { Text("Latitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            lonInput, { lonInput = it; pendingPlaceName = "" },
                            label = { Text("Longitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    OutlinedButton(onClick = { useDeviceLocation() }, modifier = Modifier.fillMaxWidth()) {
                        Text("📍 Use my location")
                    }
                    SettingsSwitchRow("Follow my location", "Update coordinates from device location on each refresh", followOn) { on ->
                        if (on && Build.VERSION.SDK_INT >= 23 &&
                            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                        ) {
                            followLocationPending = true
                            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        } else {
                            followOn = on
                        }
                    }
                    OutlinedTextField(
                        placeSearchInput, { placeSearchInput = it },
                        label = { Text("Search city") },
                        placeholder = { Text("e.g. Toronto") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedButton(
                        enabled = !placeSearching,
                        onClick = {
                            val query = placeSearchInput.trim()
                            if (query.isBlank()) {
                                settingsError = "Type a city name to search."
                                return@OutlinedButton
                            }
                            placeSearching = true
                            scope.launch {
                                val results = searchPlaces(query)
                                placeSearching = false
                                placeResults = results
                                if (results.isEmpty()) settingsError = "No places found for “$query”."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (placeSearching) "Searching…" else "🔍 Search places") }
                    placeResults.forEach { place ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                latInput = "%.5f".format(Locale.ROOT, place.latitude)
                                lonInput = "%.5f".format(Locale.ROOT, place.longitude)
                                pendingPlaceName = place.name
                                placeResults = emptyList()
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("📍 ${place.name}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (places.isNotEmpty()) {
                        Text("Saved places", style = MaterialTheme.typography.titleSmall)
                        places.forEach { place ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    place.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).clickable {
                                        latInput = "%.5f".format(Locale.ROOT, place.latitude)
                                        lonInput = "%.5f".format(Locale.ROOT, place.longitude)
                                        pendingPlaceName = place.name
                                        placeResults = emptyList()
                                    }.padding(vertical = 6.dp)
                                )
                                TextButton(onClick = {
                                    places = places.filterNot { it == place }
                                    savePlaces(appContext, places)
                                }) { Text("✕") }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val la = latInput.trim().toDoubleOrNull()
                            val lo = lonInput.trim().toDoubleOrNull()
                            if (la == null || lo == null) {
                                settingsError = "Enter valid latitude/longitude first."
                                return@OutlinedButton
                            }
                            val nm = pendingPlaceName.ifBlank { "%.4f, %.4f".format(Locale.ROOT, la, lo) }
                            val newPlace = SavedPlace(nm, la, lo)
                            if (places.none { it.latitude == la && it.longitude == lo }) {
                                places = places + newPlace
                                savePlaces(appContext, places)
                            }
                            pendingPlaceName = nm
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save current coordinates as a place") }

Text("Search engine", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("google" to "Google", "bing" to "Bing", "duckduckgo" to "DuckDuckGo").forEach { (value, label) ->
                            FilterChip(selected = searchEngineInput == value, onClick = { searchEngineInput = value }, label = { Text(label) })
                        }
                    }
                    OutlinedButton(onClick = {
                        val query = currentPlace.ifBlank { placeLabel }
                            .ifBlank { "${latInput.trim()}, ${lonInput.trim()}" }
                        val base = when (searchEngineInput) {
                            "bing" -> "https://www.bing.com/search?q="
                            "duckduckgo" -> "https://duckduckgo.com/?q="
                            else -> "https://www.google.com/search?q="
                        }
                        val url = base + java.net.URLEncoder.encode("$query weather", "UTF-8")
                        runCatching {
                            appContext.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure {
                            Toast.makeText(appContext, "No browser found", Toast.LENGTH_LONG).show()
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Search current place on the web")
                    }
                                }
                                "units" -> {
Text("Units", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("si" to "°C · m/s", "us" to "°F · mph", "ca" to "°C · km/h", "uk2" to "°C · mph").forEach { (value, label) ->
                            FilterChip(selected = unitsInput == value, onClick = { unitsInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Wind unit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "kmh" to "km/h", "mph" to "mph", "ms" to "m/s").forEach { (value, label) ->
                            FilterChip(selected = windUnitInput == value, onClick = { windUnitInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Pressure unit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "hpa" to "hPa", "inhg" to "inHg", "kpa" to "kPa").forEach { (value, label) ->
                            FilterChip(selected = pressureUnitInput == value, onClick = { pressureUnitInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Precipitation unit", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "Auto", "mm" to "mm", "in" to "in").forEach { (value, label) ->
                            FilterChip(selected = precipUnitInput == value, onClick = { precipUnitInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Auto-refresh", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 60 to "1h").forEach { (value, label) ->
                            FilterChip(selected = intervalInput == value, onClick = { intervalInput = value }, label = { Text(label) })
                        }
                    }
                                }
                                "notifications" -> {
Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Alert notifications", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (providerInput in setOf("openmeteo", "metnorway", "tomorrow", "weatherchannel", "yandex", "imgw")) "New weather alerts — official warnings are merged in for sources without their own alerts (needs an auto-refresh interval above)" else "New weather alerts (needs an auto-refresh interval above)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = notifOn,
                            onCheckedChange = { on ->
                                notifOn = on
                                if (on && Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                    }
                    if (notifOn) {
                        Text("Alert severity", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("all" to "All alerts", "minor" to "Minor+", "moderate" to "Moderate+", "severe" to "Severe+").forEach { (value, label) ->
                                FilterChip(selected = alertMinSevInput == value, onClick = { alertMinSevInput = value }, label = { Text(label) })
                            }
                        }
                        Text(
                            "Only notifications at this severity or above (the in-app banner still shows all).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SettingsSwitchRow("Speak alerts aloud", "Announce new alerts with the device voice", speakOn) { speakOn = it }
                    SettingsSwitchRow("Announce going dark", "Speak “Going dark.” a few seconds after Flip to Shhh turns DND on (needs Speak alerts aloud)", flipAnnounceOn) { flipAnnounceOn = it }
                    SettingsSwitchRow("Respect Do Not Disturb", "Voice announcements only speak while DND is off", honorDndOn) { honorDndOn = it }
                    SettingsSwitchRow("Morning day preview", "Daily summary at the chosen time (needs auto-refresh on)", dayPreviewOn) { dayPreviewOn = it }
                    if (dayPreviewOn) {
                        Text("Preview time", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(6, 7, 8, 9).forEach { hour ->
                                FilterChip(
                                    selected = previewHourInput == hour,
                                    onClick = { previewHourInput = hour },
                                    label = { Text("$hour AM") }
                                )
                            }
                        }
                    }
                    SettingsSwitchRow("Evening summary", "Notable changes for tomorrow (much colder/warmer or wetter/drier) at the chosen time (needs auto-refresh on)", eveningOn) { eveningOn = it }
                    if (eveningOn) {
                        Text("Evening time", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(18 to "6 PM", 19 to "7 PM", 20 to "8 PM", 21 to "9 PM").forEach { (hour, label) ->
                                FilterChip(
                                    selected = eveningHourInput == hour,
                                    onClick = { eveningHourInput = hour },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                    SettingsSwitchRow("Quiet time (23:00–07:00)", "Hold non-severe notifications overnight — they post in the morning; severe alerts still come through", quietOn) { quietOn = it }
                    Text("Condition alerts", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Threshold alerts from the forecast itself (needs an auto-refresh interval above). Each fires at most once per day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ConditionAlertRow("Frost ❄", "Lowest temperature in the next 14 hours", condFrostOn, { condFrostOn = it }, frostLevelLabels(unitsInput), condFrostLevel) { condFrostLevel = it }
                    ConditionAlertRow("Strong gusts 💨", "Strongest gust in the next 12 hours", condWindOn, { condWindOn = it }, windLevelLabels(unitsInput), condWindLevel) { condWindLevel = it }
                    ConditionAlertRow("High UV ☀", "Today's peak UV index", condUvOn, { condUvOn = it }, listOf("3", "6", "8"), condUvLevel) { condUvLevel = it }
                    ConditionAlertRow("Poor air quality 🌫", "Today's AQI", condAqiOn, { condAqiOn = it }, listOf("51+", "101+", "151+"), condAqiLevel) { condAqiLevel = it }
                    ConditionAlertRow("Pollen 🌼", "Today's top pollen count (grains/m³)", condPollenOn, { condPollenOn = it }, listOf("10+", "50+", "200+"), condPollenLevel) { condPollenLevel = it }
                    SettingsSwitchRow("Persistent notification", "Ongoing current-temp notification in the shade (needs auto-refresh on)", persistentOn) { persistentOn = it }
                    SettingsSwitchRow("Gadgetbridge broadcast", "Send weather to Gadgetbridge watches/apps on each refresh (nodomain.freeyourgadget.gadgetbridge)", gadgetbridgeOn) { gadgetbridgeOn = it }
                    SettingsSwitchRow("Rain starting & stopping", "When rain is likely starting (3h) or ending soon (needs auto-refresh on)", rainOn) { on ->
                        rainOn = on
                        if (on && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                Speaker.speak(appContext, "Walker Climate test voice. Weather alert announcements will sound like this.", userInitiated = true)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Test voice") }
                                }
                                "display" -> {
Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Dark theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Switch(checked = darkTheme, onCheckedChange = { onDarkThemeChange(it) })
                    }
                    SettingsSwitchRow("Flat layout (Overcast-style)", "Cards transparent — content sits directly on the gradient", flatInput) { flatInput = it }
                    SettingsSwitchRow("Shaped layout (Breezy-style)", "Optional expressive shaped blocks + shaped detail tiles — overrides Flat while on", shapedInput) { shapedInput = it }
                    SettingsSwitchRow("Use system font", "Use your device font instead of Google Sans Flex", systemFontInput) { systemFontInput = it }
                    SettingsSwitchRow("Screensaver while charging", "Full-screen clock/weather when power connects (tap to dismiss)", saverInput) { saverInput = it }
                    OutlinedButton(onClick = { showScreensaver = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Preview screensaver")
                    }

Text("Location scene", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Landmark silhouette in the Sky view (and wallpaper) for places with a scene. Automatic picks the nearest scene within its radius.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val sceneCatalog = remember { SceneCatalog.load(appContext) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = sceneInput == "auto", onClick = { sceneInput = "auto" }, label = { Text("Automatic") })
                        FilterChip(selected = sceneInput == "none", onClick = { sceneInput = "none" }, label = { Text("None") })
                        sceneCatalog.forEach { scene ->
                            FilterChip(selected = sceneInput == scene.id, onClick = { sceneInput = scene.id },
                                label = { Text(scene.name) })
                        }
                    }

SettingsSwitchRow("Wallpaper effects", "Animated rain/snow/stars in the live weather wallpaper", wallpaperFxInput) { wallpaperFxInput = it }
                    SettingsSwitchRow("Weather haptics", "Feel rain drops, hail ticks and thunder rumbles in the animated effects", weatherHapticsInput) { weatherHapticsInput = it }
                    OutlinedButton(onClick = {
                        runCatching {
                            val intent = Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                putExtra(
                                    android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                    android.content.ComponentName(appContext, WeatherWallpaperService::class.java)
                                )
                            }
                            appContext.startActivity(intent)
                        }.onFailure {
                            Toast.makeText(appContext, "Live wallpaper picker failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Set weather wallpaper")
                    }

Text("Weather icons", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("emoji" to "😀 Emoji", "drawn" to "✏️ Drawn", "symbols" to "☀ Symbols", "none" to "None").forEach { (value, label) ->
                            FilterChip(selected = iconStyleInput == value, onClick = { iconStyleInput = value }, label = { Text(label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("clear-day", "cloudy", "rain", "snow").forEach { sample ->
                            WeatherGlyph(icon = sample, style = iconStyleInput, size = 28.dp)
                        }
                        Text("Samples", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

Text("Icon pack", style = MaterialTheme.typography.titleSmall)
                    SettingsSwitchRow("Use custom icon pack", "Images from an imported .zip named by condition (rain.png, clear-day.webp, …)", iconPackInput) { iconPackInput = it }
                    OutlinedButton(
                        onClick = { iconPackLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("🎨 Import icon pack (.zip)") }
                    if (iconPackStatus.isNotBlank()) {
                        Text(iconPackStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                                }
                                "home" -> {
Text("Detail order", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Reorder the current-conditions details with ↑ ↓ (applies to Flat/Cards rows and Shaped tiles).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    detailOrderInput.forEachIndexed { index, key ->
                        val label = DETAIL_DEFS.firstOrNull { it.first == key }?.second ?: key
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            TextButton(
                                enabled = index > 0,
                                onClick = {
                                    val l = detailOrderInput.toMutableList()
                                    val tmp = l[index - 1]; l[index - 1] = l[index]; l[index] = tmp
                                    detailOrderInput = l
                                }
                            ) { Text("↑") }
                            TextButton(
                                enabled = index < detailOrderInput.lastIndex,
                                onClick = {
                                    val l = detailOrderInput.toMutableList()
                                    val tmp = l[index + 1]; l[index + 1] = l[index]; l[index] = tmp
                                    detailOrderInput = l
                                }
                            ) { Text("↓") }
                        }
                    }
                    Text("Home sections", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Reorder with ↑ ↓; hide sections you don't use.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    sectionOrderInput.forEachIndexed { index, key ->
                        val label = MOVABLE_SECTIONS.firstOrNull { it.first == key }?.second ?: key
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Switch(
                                checked = sectionVisibleInput[key] ?: true,
                                onCheckedChange = { sectionVisibleInput = sectionVisibleInput + (key to it) }
                            )
                            OutlinedButton(onClick = {
                                if (index > 0) {
                                    val l = sectionOrderInput.toMutableList()
                                    val tmp = l[index - 1]; l[index - 1] = l[index]; l[index] = tmp
                                    sectionOrderInput = l
                                }
                            }) { Text("↑") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = {
                                if (index < sectionOrderInput.lastIndex) {
                                    val l = sectionOrderInput.toMutableList()
                                    val tmp = l[index + 1]; l[index + 1] = l[index]; l[index] = tmp
                                    sectionOrderInput = l
                                }
                            }) { Text("↓") }
                        }
                    }
                                }
                                "widgets" -> {
Text("Widget background", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "theme" to "Theme", "sky" to "Sky", "dark" to "Dark",
                            "light" to "Light", "translucent" to "Translucent", "transparent" to "Transparent"
                        ).forEach { (value, label) ->
                            FilterChip(selected = widgetBgInput == value, onClick = { widgetBgInput = value }, label = { Text(label) })
                        }
                    }
                    Text("Widget forecast strip", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("off" to "Off", "hours" to "Next hours", "days" to "Next days").forEach { (value, label) ->
                            FilterChip(selected = widgetStripInput == value, onClick = { widgetStripInput = value }, label = { Text(label) })
                        }
                    }
                    Text(
                        "Shown below the temperature when the widget is tall enough.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                                }
                                "backup" -> {
Text("Backup & restore", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Export all settings (including API keys) to a JSON file, or restore from one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { backupExportLauncher.launch("walker-climate-settings.json") },
                            modifier = Modifier.weight(1f)
                        ) { Text("⬇ Backup settings") }
                        OutlinedButton(
                            onClick = { backupImportLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(1f)
                        ) { Text("⬆ Restore settings") }
                    }
                    if (settingsError.isNotBlank()) {
                        Text(settingsError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { checkForUpdates() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Check for updates")
                    }
                                }
                            }
                        }
                        }
                    }
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { settingsOpen = false }) { Text("Cancel") }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = {
                    val lat = latInput.trim().toDoubleOrNull()
                    val lon = lonInput.trim().toDoubleOrNull()
                    when {
                        lat == null || lat !in -90.0..90.0 -> settingsError = "Latitude must be between -90 and 90."
                        lon == null || lon !in -180.0..180.0 -> settingsError = "Longitude must be between -180 and 180."
                        else -> {
                            repository.saveSettings(apiKeyInput, latInput, lonInput, unitsInput, providerInput, owmKeyInput, null, providerKeyInput,
                                aiProvider = aiProviderInput, aiApiKey = geminiKeyInput, aiModel = aiModelInput, aiBaseUrl = aiBaseUrlInput)
                            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).edit()
                                .putString("openmeteo_model", omModelInput)
                                .putBoolean("icon_pack_enabled", iconPackInput)
                                .apply()
                            setCurrentPlace(appContext, pendingPlaceName)
                            currentPlace = pendingPlaceName
                            AutoRefresh.setInterval(appContext, intervalInput)
                            AutoRefresh.setNotificationsEnabled(appContext, notifOn)
                            AutoRefresh.setSpeakEnabled(appContext, speakOn)
                            AutoRefresh.setFlipAnnounceEnabled(appContext, flipAnnounceOn)
                            FlipAnnounceService.update(appContext)
                            AutoRefresh.setHonorDndEnabled(appContext, honorDndOn)
                            AutoRefresh.setFollowLocation(appContext, followOn)
                            AutoRefresh.setDayPreviewEnabled(appContext, dayPreviewOn)
                            AutoRefresh.setRainNotificationsEnabled(appContext, rainOn)
                            AutoRefresh.setPreviewHour(appContext, previewHourInput)
                            AutoRefresh.setAlertMinSeverity(appContext, alertMinSevInput)
                            AutoRefresh.setPersistentEnabled(appContext, persistentOn)
                            AutoRefresh.setEveningEnabled(appContext, eveningOn)
                            AutoRefresh.setEveningHour(appContext, eveningHourInput)
                            AutoRefresh.setQuietTimeEnabled(appContext, quietOn)
                            AutoRefresh.setConditionEnabled(appContext, "frost", condFrostOn)
                            AutoRefresh.setConditionLevel(appContext, "frost", condFrostLevel)
                            AutoRefresh.setConditionEnabled(appContext, "wind", condWindOn)
                            AutoRefresh.setConditionLevel(appContext, "wind", condWindLevel)
                            AutoRefresh.setConditionEnabled(appContext, "uv", condUvOn)
                            AutoRefresh.setConditionLevel(appContext, "uv", condUvLevel)
                            AutoRefresh.setConditionEnabled(appContext, "aqi", condAqiOn)
                            AutoRefresh.setConditionLevel(appContext, "aqi", condAqiLevel)
                            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).edit()
                                .putBoolean(Gadgetbridge.PREF_ENABLED, gadgetbridgeOn).apply()
                            AutoRefresh.setConditionEnabled(appContext, "pollen", condPollenOn)
                            AutoRefresh.setConditionLevel(appContext, "pollen", condPollenLevel)
                            if (!persistentOn) PersistentWeatherNotification.clear(appContext)
                            iconStyle = iconStyleInput
                            flatLayoutOn = flatInput
                            shapedLayoutOn = shapedInput
                            detailOrder = detailOrderInput
                            onSystemFontChange(systemFontInput)
                            sectionOrder = sectionOrderInput
                            sectionVisible = sectionVisibleInput
                            screensaverOn = saverInput
                            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).edit().apply {
                                putString("section_order", sectionOrderInput.joinToString(","))
                                sectionVisibleInput.forEach { (k, v) -> putBoolean("section_${k}_visible", v) }
                                putBoolean("screensaver_enabled", saverInput)
                                apply()
                            }
                            windUnitOverride = windUnitInput
                            pressureUnitOverride = pressureUnitInput
                            precipUnitOverride = precipUnitInput
                            appContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE).edit()
                                .putString("weather_icon_style", iconStyleInput)
                                .putString("widget_background", widgetBgInput)
                                .putString("widget_forecast_strip", widgetStripInput)
                                .putString("wind_unit_override", windUnitInput)
                                .putString("pressure_unit_override", pressureUnitInput)
                                .putString("precip_unit_override", precipUnitInput)
                                .putBoolean("flat_layout", flatInput)
                                .putBoolean("shaped_layout", shapedInput)
                                .putString("scene_override", sceneInput)
                                .putBoolean("wallpaper_effects", wallpaperFxInput)
                                .putBoolean("weather_haptics", weatherHapticsInput)
                                .putString("search_engine", searchEngineInput)
                                .putString("detail_order", detailOrderInput.joinToString(",")).apply()
                            com.walker.walkerweather.widget.WalkerWeatherWidgetProvider.updateAll(appContext)
                            settingsOpen = false
                            scope.launch { repository.refresh() }
                        }
                    }
                
                        }) { Text("Save") }
                    }
                }
            }
        }
    }
}

/** Full-screen ambient gradient by condition (Overcast-style sky background). */
private fun conditionGradient(icon: String, dark: Boolean): Brush {
    val stops = when (icon) {
        "clear-day" -> if (dark) listOf(Color(0xFF0B1E3A), Color(0xFF14406E)) else listOf(Color(0xFF4A90D9), Color(0xFFBFE3FF))
        "clear-night" -> listOf(Color(0xFF070B1E), Color(0xFF17264A))
        "rain", "drizzle", "thunderstorm", "hail" ->
            if (dark) listOf(Color(0xFF101820), Color(0xFF22303E)) else listOf(Color(0xFF5B7A99), Color(0xFFB9CBD9))
        "snow", "sleet" ->
            if (dark) listOf(Color(0xFF1B2735), Color(0xFF33455A)) else listOf(Color(0xFFDCE9F5), Color(0xFFF4F9FF))
        else -> if (dark) listOf(Color(0xFF14181D), Color(0xFF1E242E)) else listOf(Color(0xFFF2F5F9), Color(0xFFE3EAF2))
    }
    return Brush.verticalGradient(stops)
}

/** Animated weather backdrop (rain streaks, drifting snow, sun glow, stars)
 *  drawn behind the current-conditions card, inspired by Overcast's effects. */
/** Immersive sky viewfinder (inspired by sameerasw/Overcast's SkyView):
 *  rendered gradient sky with stars, a constellation, phase moon, land
 *  silhouette and the live weather effects over the top. */
@Composable
private fun SkyViewScreen(data: WeatherData, placeLabel: String, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val skyContext = LocalContext.current
        val skyScene = remember(data.latitude, data.longitude) {
            SceneCatalog.sceneFor(skyContext, data.latitude, data.longitude)
        }
        val sceneLayers = remember(skyScene) { skyScene?.let { ScenePainter.parsedLayers(it) } }
        Box(Modifier.fillMaxSize().clickable { onClose() }) {
            Canvas(Modifier.matchParentSize()) {
                val icon = data.currently["icon"] ?: ""
                val hourNow = java.time.LocalTime.now().hour
                val night = icon.contains("night") || hourNow >= 20 || hourNow < 6
                val colors = when {
                    icon == "clear-day" -> listOf(Color(0xFF2F6FD0), Color(0xFF9ED8FF))
                    icon == "rain" || icon == "drizzle" || icon == "thunderstorm" || icon == "hail" ->
                        listOf(Color(0xFF26313F), Color(0xFF4A5A6A))
                    icon == "snow" || icon == "sleet" -> listOf(Color(0xFF8FA8BF), Color(0xFFE8F1F8))
                    night -> listOf(Color(0xFF070B1E), Color(0xFF17264A))
                    else -> listOf(Color(0xFF3E6FA3), Color(0xFF9DB8CF))
                }
                drawRect(Brush.verticalGradient(colors), size = size)
                if (night) {
                    for (i in 0 until 160) {
                        val x = (((i * 137) % 1000) / 1000f) * size.width
                        val y = (((i * 89) % 1000) / 1000f) * size.height * 0.75f
                        val a = 0.25f + ((i * 31) % 10) / 10f * 0.7f
                        drawCircle(Color.White.copy(alpha = a), radius = 1.5f + (i % 3), center = Offset(x, y))
                    }
                    val pts = listOf(
                        Offset(size.width * 0.30f, size.height * 0.30f),
                        Offset(size.width * 0.36f, size.height * 0.37f),
                        Offset(size.width * 0.42f, size.height * 0.31f),
                        Offset(size.width * 0.38f, size.height * 0.43f),
                        Offset(size.width * 0.43f, size.height * 0.48f),
                        Offset(size.width * 0.39f, size.height * 0.56f),
                        Offset(size.width * 0.34f, size.height * 0.63f)
                    )
                    val links = listOf(0 to 1, 1 to 2, 1 to 3, 3 to 4, 3 to 5, 5 to 6)
                    links.forEach { (a, b) -> drawLine(Color.White.copy(alpha = 0.45f), pts[a], pts[b], strokeWidth = 1.5f) }
                    pts.forEach { drawCircle(Color.White.copy(alpha = 0.9f), radius = 3f, center = it) }
                    val ageDays = (((java.time.LocalDate.now().toEpochDay() - java.time.LocalDate.of(2000, 1, 6).toEpochDay()) % 29.53058867) + 29.53058867) % 29.53058867
                    val illum = ((1 - kotlin.math.cos(2 * Math.PI * ageDays / 29.53058867)) / 2).toFloat()
                    val moonCenter = Offset(size.width * 0.80f, size.height * 0.20f)
                    val moonR = size.width * 0.055f
                    drawCircle(Color(0xFFFFE9A8), radius = moonR, center = moonCenter)
                    drawCircle(
                        colors.first(), radius = moonR,
                        center = Offset(moonCenter.x + moonR * (1.6f - illum * 1.6f), moonCenter.y)
                    )
                }
                val landColor = if (night) Color(0xFF0A0F1E) else Color(0xFF22392B)
                if (!sceneLayers.isNullOrEmpty()) {
                    // Location scene silhouette (Overcast scenes, MIT) anchored
                    // to the bottom, replacing the generic hills.
                    val sceneH = size.width * 140f / 360f
                    val dy = size.height - sceneH
                    sceneLayers.forEach { (path, alpha, _) ->
                        withTransform({
                            translate(0f, dy)
                            scale(size.width / 360f, sceneH / 140f, pivot = Offset.Zero)
                        }) {
                            drawPath(path, landColor.copy(alpha = alpha))
                        }
                    }
                } else {
                    val land = androidx.compose.ui.graphics.Path().apply {
                        moveTo(0f, size.height)
                        lineTo(0f, size.height * 0.86f)
                        lineTo(size.width * 0.18f, size.height * 0.81f)
                        lineTo(size.width * 0.38f, size.height * 0.85f)
                        lineTo(size.width * 0.55f, size.height * 0.80f)
                        lineTo(size.width * 0.74f, size.height * 0.84f)
                        lineTo(size.width, size.height * 0.82f)
                        lineTo(size.width, size.height)
                        close()
                    }
                    drawPath(land, landColor)
                }
            }
            WeatherEffectLayer(
                icon = data.currently["icon"] ?: "",
                modifier = Modifier.matchParentSize(),
                hot = data.currently["temperature"]?.toDoubleOrNull()?.let { t -> t >= 28 } ?: false
            )
            Column(
                Modifier.align(Alignment.BottomCenter).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(placeLabel, fontSize = 18.sp, color = Color.White.copy(alpha = 0.85f))
                skyScene?.let { scene ->
                    Text(
                        "Scene: ${scene.name}" + scene.credit.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                        fontSize = 12.sp, color = Color.White.copy(alpha = 0.55f)
                    )
                }
                Text(
                    epochTime(System.currentTimeMillis() / 1000, "h:mm"),
                    fontFamily = TallTempFontFamily,
                    fontSize = 64.sp,
                    color = Color.White
                )
                Text(
                    "${data.currently["temperature"]?.toDoubleOrNull()?.roundToInt() ?: "—"}° · ${conditionDisplay(data.currently["icon"] ?: "").second}",
                    fontSize = 24.sp,
                    color = Color.White
                )
                Text("Tap anywhere to close", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            ) { Text("✕", color = Color.White) }
        }
    }
}

private const val PROGRESSIVE_BLUR_AGSL = """
uniform shader content;
uniform float maxRadius;
uniform float size_h;
half4 main(float2 p) {
  float t = clamp(p.y / size_h, 0.0, 1.0);
  float r = maxRadius * t;
  half4 s = content.eval(p);
  s += content.eval(p + float2(r, 0.0));
  s += content.eval(p - float2(r, 0.0));
  s += content.eval(p + float2(0.0, r));
  s += content.eval(p - float2(0.0, r));
  s += content.eval(p + float2(r * 0.7, r * 0.7));
  s += content.eval(p - float2(r * 0.7, r * 0.7));
  s += content.eval(p + float2(r * 0.7, -r * 0.7));
  s += content.eval(p - float2(r * 0.7, -r * 0.7));
  return s / 9.0;
}
"""

/** Blur that strengthens from top (sharp) to bottom (max radius), via an
 *  AGSL runtime shader on API 33+; uniform blur fallback below that.
 *  The shader/effect are created once (remembered) — creating a
 *  RuntimeShader per frame in the graphicsLayer block compiles a shader
 *  every draw, which crashed v1.28 on startup. Any failure falls back to
 *  a plain uniform blur, and radius 0 (at rest) skips the effect entirely. */
@Composable
private fun Modifier.progressiveBlur(maxRadius: androidx.compose.ui.unit.Dp): Modifier {
    if (android.os.Build.VERSION.SDK_INT < 33 || maxRadius == 0.dp) {
        return if (maxRadius == 0.dp) this else this.blur(radius = maxRadius)
    }
    val shaderAndEffect = remember {
        runCatching {
            val shader = android.graphics.RuntimeShader(PROGRESSIVE_BLUR_AGSL)
            val effect = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            shader to effect
        }.getOrNull()
    } ?: return this.blur(radius = maxRadius)
    val (shader, effect) = shaderAndEffect
    return this.then(
        Modifier.graphicsLayer {
            runCatching {
                shader.setFloatUniform("maxRadius", maxRadius.toPx())
                shader.setFloatUniform("size_h", size.height.toFloat().coerceAtLeast(1f))
            }
            renderEffect = effect
        }
    )
}

@Composable
private fun WeatherEffectLayer(icon: String, modifier: Modifier = Modifier, hot: Boolean = false) {
    val effect = when (icon) {
        "rain", "drizzle", "thunderstorm", "hail" -> "rain"
        "snow", "sleet" -> "snow"
        "clear-day", "partly-cloudy-day" -> "sun"
        "clear-night" -> "stars"
        else -> "none"
    }
    if (effect == "none") return
    // Weather haptics (opt-in): subtle rain-drop ticks, stronger hail
    // ticks, and a low thunder rumble on a slow cycle while the matching
    // effect is on screen. Cancelled automatically when the effect ends.
    val hapticsContext = LocalContext.current
    val weatherHapticsOn = remember {
        hapticsContext.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean("weather_haptics", false)
    }
    LaunchedEffect(effect, weatherHapticsOn) {
        if (!weatherHapticsOn) return@LaunchedEffect
        val vibrator = hapticsContext.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
            ?: return@LaunchedEffect
        fun tick(ms: Long, amplitude: Int) {
            runCatching {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(ms, amplitude))
            }
        }
        while (true) {
            when {
                icon == "hail" -> {
                    tick(22, 150)
                    kotlinx.coroutines.delay(650)
                }
                icon == "thunderstorm" -> {
                    runCatching {
                        vibrator.vibrate(
                            android.os.VibrationEffect.createWaveform(
                                longArrayOf(0, 90, 60, 140, 80, 220),
                                intArrayOf(0, 120, 40, 180, 60, 90),
                                -1
                            )
                        )
                    }
                    kotlinx.coroutines.delay(6000)
                }
                effect == "rain" -> {
                    tick(8, 55)
                    kotlinx.coroutines.delay(950)
                }
                else -> kotlinx.coroutines.delay(2000)
            }
        }
    }
    val duration = if (effect == "rain") 650 else 5000
    val transition = rememberInfiniteTransition(label = "weather-effect")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = duration, easing = LinearEasing), RepeatMode.Restart),
        label = "weather-effect-progress"
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (effect) {
            "sun" -> {
                // Animated sun: pulsing glow + disc, swaying rays, and light
                // motes drifting up through the sunshine. Previously this was
                // a single static radial glow, which read as "no animation"
                // next to the falling snow/rain. Partly cloudy gets a softer
                // version of the same effect.
                val soft = icon == "partly-cloudy-day"
                val sunCenter = Offset(w * 0.85f, h * 0.15f)
                val pulse = kotlin.math.sin(progress * 2f * Math.PI.toFloat())
                val glowRadius = w * 0.55f * (1f + 0.07f * pulse)
                val glowAlpha = ((if (soft) 0.22f else 0.38f) +
                    (if (soft) 0.04f else 0.08f) * pulse).coerceIn(0f, 0.6f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFFC94D).copy(alpha = glowAlpha), Color.Transparent),
                        center = sunCenter,
                        radius = glowRadius
                    ),
                    radius = glowRadius,
                    center = sunCenter
                )
                val discR = w * 0.055f * (1f + 0.05f * pulse)
                drawCircle(
                    Color(0xFFFFE9A8).copy(alpha = if (soft) 0.75f else 0.95f),
                    radius = discR,
                    center = sunCenter
                )
                val rayCount = if (soft) 8 else 12
                val sway = pulse * 0.18f
                for (i in 0 until rayCount) {
                    val ang = (i.toFloat() / rayCount) * 2f * Math.PI.toFloat() + sway
                    val long = i % 2 == 0
                    val lenPulse = 1f + 0.18f * kotlin.math.sin(progress * 2f * Math.PI.toFloat() + i * 1.3f)
                    val r1 = discR * 1.5f
                    val r2 = (if (long) w * 0.16f else w * 0.11f) * lenPulse * (if (soft) 0.7f else 1f)
                    val rayAlpha = ((if (soft) 0.28f else 0.5f) *
                        (0.7f + 0.3f * kotlin.math.sin(progress * 2f * Math.PI.toFloat() + i * 1.3f)))
                        .coerceIn(0f, 0.8f)
                    drawLine(
                        Color(0xFFFFD54F).copy(alpha = rayAlpha),
                        Offset(sunCenter.x + kotlin.math.cos(ang) * r1, sunCenter.y + kotlin.math.sin(ang) * r1),
                        Offset(sunCenter.x + kotlin.math.cos(ang) * r2, sunCenter.y + kotlin.math.sin(ang) * r2),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round
                    )
                }
                val moteCount = if (soft) 18 else 30
                for (i in 0 until moteCount) {
                    val seedX = ((i * 173) % 1000) / 1000f
                    val seedY = ((i * 101) % 1000) / 1000f
                    val yFrac = ((seedY - progress * 0.25f) % 1f + 1f) % 1f
                    val x = (seedX * w + kotlin.math.sin(progress * 2f * Math.PI.toFloat() + i) * 6f)
                        .coerceIn(0f, w)
                    val twinkle = 0.35f + 0.65f * kotlin.math.abs(
                        kotlin.math.sin(progress * 2f * Math.PI.toFloat() + i * 2.1f)
                    )
                    drawCircle(
                        Color(0xFFFFF3C4).copy(alpha = (if (soft) 0.35f else 0.55f) * twinkle),
                        radius = 1.8f + (i % 3),
                        center = Offset(x, yFrac * h)
                    )
                }
                if (hot) {
                    // Heat haze: shimmering wavy lines rising in the lower frame.
                    val wavePaint = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f)
                    for (row in 0..3) {
                        val baseY = h * (0.72f + row * 0.08f)
                        val path = androidx.compose.ui.graphics.Path()
                        var x = 0f
                        path.moveTo(x, baseY)
                        while (x < w) {
                            x += 18f
                            val y = baseY + kotlin.math.sin((x / w) * 25f + progress * 25f + row * 1.7f) * 5f
                            path.lineTo(x, y)
                        }
                        drawPath(path, Color.White.copy(alpha = 0.10f), style = wavePaint)
                    }
                }
            }
            "stars" -> {
                for (i in 0 until 60) {
                    val x = ((i * 137) % 1000) / 1000f * w
                    val y = ((i * 89) % 1000) / 1000f * h
                    drawCircle(Color.White.copy(alpha = 0.25f + (i % 5) * 0.12f), radius = 1.6f, center = Offset(x, y))
                }
            }
            "rain" -> {
                val count = (w / 14).toInt().coerceIn(40, 140)
                for (i in 0 until count) {
                    val seedX = ((i * 97) % 1000) / 1000f
                    val seedY = ((i * 57) % 1000) / 1000f
                    val x = seedX * w
                    val y = ((seedY + progress) % 1f) * h
                    drawLine(Color(0xFF7FB2E5).copy(alpha = 0.35f), Offset(x, y), Offset(x - 4f, y + 14f), strokeWidth = 2f)
                }
                // Rain on glass: static droplets with highlights over the streaks.
                val dropCount = (w / 26).toInt().coerceIn(24, 90)
                for (i in 0 until dropCount) {
                    val dx = (((i * 197) % 1000) / 1000f) * w
                    val dy = (((i * 113) % 1000) / 1000f) * h
                    val r = 2.5f + (i % 4) * 1.3f
                    drawCircle(Color.White.copy(alpha = 0.10f), radius = r, center = Offset(dx, dy))
                    drawCircle(Color.White.copy(alpha = 0.35f), radius = r * 0.35f, center = Offset(dx - r * 0.3f, dy - r * 0.3f))
                }
            }
            "snow" -> {
                val count = (w / 16).toInt().coerceIn(30, 110)
                val drift = kotlin.math.sin(progress * 6.283f)
                for (i in 0 until count) {
                    val seedX = ((i * 131) % 1000) / 1000f
                    val seedY = ((i * 71) % 1000) / 1000f
                    val x = (seedX * w + drift * 10f * (i % 3 + 1)).coerceIn(0f, w)
                    val y = ((seedY + progress) % 1f) * h
                    drawCircle(Color.White.copy(alpha = 0.75f), radius = 2f + (i % 3), center = Offset(x, y))
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableDialog(update: AppUpdate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val dialogScope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update available: v${update.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (update.notes.isNotBlank()) Text(update.notes.take(900), style = MaterialTheme.typography.bodySmall)
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Downloading…", style = MaterialTheme.typography.bodySmall)
                }
                downloadError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                downloadError = null
                dialogScope.launch {
                    try {
                        val file = UpdateChecker.download(context, update)
                        val opened = UpdateChecker.openInstaller(context, file)
                        if (!opened) Toast.makeText(context, "Allow installs from this app, then tap Download & install again.", Toast.LENGTH_LONG).show()
                        onDismiss()
                    } catch (e: Exception) {
                        downloadError = "Download failed: ${e.message}"
                        busy = false
                    }
                }
            }) { Text(if (busy) "Downloading…" else "Download & install") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } }
    )
}

private fun rainSoonText(hourly: List<HourEntry>): String {
    val next = hourly.take(12)
    val firstWet = next.indexOfFirst { (it.precipProbability ?: 0.0) >= 0.3 }
    return when {
        firstWet == 0 -> "Rain likely in the next hour"
        firstWet > 0 -> "Dry for about ${firstWet}h, then rain around ${epochTime(next[firstWet].epoch, "h a")}"
        else -> "Dry for the next 12 hours"
    }
}

private fun aqiColor(value: Double): Color = when {
    value <= 50 -> Color(0xFF2EAB66)
    value <= 100 -> Color(0xFFE8B93C)
    value <= 150 -> Color(0xFFF08C2E)
    value <= 200 -> Color(0xFFE05B4B)
    value <= 300 -> Color(0xFF8E5EA2)
    else -> Color(0xFF7E0023)
}

private fun aqiCategory(value: Int): String = when {
    value <= 50 -> "Good"
    value <= 100 -> "Moderate"
    value <= 150 -> "Unhealthy for sensitive groups"
    value <= 200 -> "Unhealthy"
    value <= 300 -> "Very unhealthy"
    else -> "Hazardous"
}

private fun aqiAdvice(value: Int): String = when {
    value <= 50 -> "Air quality is satisfactory — a great time to be outdoors."
    value <= 100 -> "Sensitive people should consider reducing prolonged outdoor exertion."
    value <= 150 -> "Sensitive groups may experience health effects; the general public is less likely to be affected."
    value <= 200 -> "Everyone may begin to experience health effects; sensitive groups should avoid prolonged outdoor exertion."
    value <= 300 -> "Health alert: everyone should avoid outdoor exertion where possible."
    else -> "Health warning of emergency conditions: avoid all outdoor exertion."
}

@Composable
private fun AqiCard(aqi: AirQuality) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Air quality",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                val value = aqi.aqi
                if (value != null) {
                    Surface(color = aqiColor(value.toDouble()), shape = RoundedCornerShape(50)) {
                        Text(
                            "$value",
                            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            val value = aqi.aqi
            if (value == null) {
                Text(
                    "No AQI data for this location right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    aqiCategory(value) + (aqi.pm25?.let { " · PM2.5 ${it.roundToInt()} µg/m³" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(aqiAdvice(value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(
                    Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth((value / 300f).coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(50))
                            .background(aqiColor(value.toDouble()))
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Good", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Hazardous", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (aqi.hourly.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().height(36.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        aqi.hourly.forEach { (_, hourAqi) ->
                            Box(
                                Modifier.weight(1f)
                                    .height(maxOf(3.0, hourAqi / 300.0 * 36).toInt().dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(aqiColor(hourAqi))
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(epochTime(aqi.hourly.first().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(epochTime(aqi.hourly.last().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Current-conditions detail keys in default order (Settings → Detail order). */
private val DETAIL_DEFS = listOf(
    "humidity" to "Humidity",
    "wind" to "Wind",
    "gusts" to "Gusts",
    "dewpoint" to "Dew point",
    "pressure" to "Pressure",
    "uv" to "UV index",
    "uvpeak" to "UV peak",
    "visibility" to "Visibility",
    "cloud" to "Cloud cover",
    "precipchance" to "Precip chance",
    "altsource" to "Alt source",
    "sunrise" to "Sunrise",
    "sunset" to "Sunset",
    "moon" to "Moon",
    "moonrise" to "Moonrise",
    "moonset" to "Moonset",
    "stormrisk" to "Storm risk"
)

private fun loadDetailOrder(context: Context): List<String> {
    val saved = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
        .getString("detail_order", "") ?: ""
    val known = DETAIL_DEFS.map { it.first }
    val fromPrefs = saved.split(",").map { it.trim() }.filter { it in known }
    return fromPrefs + known.filter { it !in fromPrefs }
}

private fun detailKeyForLabel(label: String): String = when {
    label.startsWith("Alt source") -> "altsource"
    else -> DETAIL_DEFS.firstOrNull { it.second == label }?.first ?: label.lowercase()
}

/** Movable home sections (Settings to reorder/show-hide), in default order. */
private val MOVABLE_SECTIONS = listOf(
    "aqi" to "Air quality",
    "pollen" to "Pollen",
    "marine" to "Marine",
    "graph" to "Hourly graph",
    "temphistory" to "Temperature history",
    "insights" to "History & normals",
    "sun" to "Sun path",
    "activities" to "Activities",
    "radar" to "Radar"
)

private fun loadSectionOrder(context: Context): List<String> {
    val saved = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
        .getString("section_order", "") ?: ""
    val known = MOVABLE_SECTIONS.map { it.first }
    val fromPrefs = saved.split(",").map { it.trim() }.filter { it in known }
    return fromPrefs + known.filter { it !in fromPrefs }
}

private fun loadSectionVisibility(context: Context): Map<String, Boolean> {
    val prefs = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
    return MOVABLE_SECTIONS.associate { (key, _) -> key to prefs.getBoolean("section_${key}_visible", true) }
}

/** WeatherMaster/Breezy-style plain-language wrap-up of today at the top of the list. */
@Composable
private fun DaySummaryCard(data: WeatherData, aqi: AirQuality?, tempUnit: String) {
    val day = data.daily.firstOrNull() ?: return
    val parts = mutableListOf<String>()
    val high = day.tempHigh?.let { "${kotlin.math.round(it).toInt()}°" }
    val low = day.tempLow?.let { "${kotlin.math.round(it).toInt()}°" }
    if (high != null || low != null) parts += "High ${high ?: "—"} · Low ${low ?: "—"}"
    val rainHour = data.hourly.drop(1).take(12).firstOrNull { entry ->
        val p = entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
        p >= 0.5
    }
    rainHour?.let { entry ->
        val pct = ((entry.precipProbability ?: 0.0).let { if (it <= 1.0) it * 100 else it }).roundToInt()
        parts += "Rain likely around ${epochTime(entry.epoch, "h a")} ($pct%)"
    }
    if (data.alerts.isNotEmpty()) {
        parts += "${data.alerts.size} weather alert${if (data.alerts.size == 1) "" else "s"} active"
    }
    aqi?.pollenTodayMax?.maxByOrNull { it.value }?.let { (name, value) ->
        parts += "$name pollen ${pollenLevel(value).lowercase(Locale.getDefault())}"
    }
    val isUs = tempUnit == "°F"
    day.tempLow?.let { lowValue ->
        if (lowValue <= if (isUs) 32.0 else 0.0) parts += "Frost likely tonight"
    }
    if (parts.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("📋 Today's summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(parts.joinToString(". ") + ".", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** AI daily advice (cached per hour) — hidden when no AI provider is usable.
 *  Failures surface an explanation + Retry instead of silently vanishing. */
@Composable
private fun AiAdviceCard(data: WeatherData, config: AiWeather.Config, tempUnit: String) {
    if (!AiWeather.isUsable(config)) return
    val context = LocalContext.current
    var advice by remember(data) { mutableStateOf<String?>(null) }
    var errorText by remember(data) { mutableStateOf<String?>(null) }
    var attempt by remember(data) { mutableIntStateOf(0) }
    LaunchedEffect(data, attempt) {
        val cacheKey = "ai_advice_${java.time.LocalDate.now()}_${java.time.LocalTime.now().hour}"
        val prefs = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
        val cached = prefs.getString(cacheKey, null)
        if (cached != null) {
            advice = cached
            return@LaunchedEffect
        }
        val ans = AiWeather.askDetailed(
            config,
            "You are a weather assistant. In 2-3 short friendly sentences, give practical " +
                "advice for today (clothing, timing, rain, UV, wind). Use whole numbers only " +
                "(no decimals) and do not convert units. Weather: " +
                AiWeather.contextSummary(data)
        )
        if (ans.text != null) {
            advice = ans.text
            errorText = null
            prefs.edit().putString(cacheKey, ans.text).apply()
        } else {
            errorText = ans.error
        }
    }
    val resolved = advice
    if (resolved == null) {
        // Still loading (or not yet attempted): stay hidden. Failed: explain.
        if (errorText == null) return
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("✨ AI advice", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    errorText ?: "Couldn't generate advice right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { attempt++ }) { Text("Retry") }
            }
        }
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("✨ AI advice", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(resolved, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Generated by ${AiWeather.displayName(config.provider)} from current weather data",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun pollenLevel(value: Double): String = when {
    value < 1 -> "None"
    value < 10 -> "Low"
    value < 35 -> "Moderate"
    value < 90 -> "High"
    else -> "Very high"
}

private fun pollenAdvice(value: Double): String = when {
    value < 1 -> "No pollen detected today."
    value < 10 -> "Low pollen — minimal symptoms expected."
    value < 35 -> "Moderate pollen — sensitive people may notice symptoms."
    value < 90 -> "High pollen — allergy sufferers: keep windows closed and shower after being outdoors."
    else -> "Very high pollen — allergy sufferers should limit outdoor exposure today."
}

@Composable
private fun PollenCard(aqi: AirQuality) {
    val pollen = aqi.pollenTodayMax
    if (pollen.isEmpty()) return
    val sorted = pollen.entries.sortedByDescending { it.value }
    val top = sorted.first()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Pollen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "🌼 ${top.key} pollen: ${pollenLevel(top.value)} (${top.value.roundToInt()} grains/m³ today)",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(pollenAdvice(top.value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            sorted.take(3).forEach { (name, value) ->
                Text(
                    "$name ${value.roundToInt()} · ${pollenLevel(value)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun epochRangeLabel(start: Long, end: Long): String =
    "${epochTime(start, "h:mm a")}–${epochTime(end, "h:mm a")}"

@Composable
private fun SunArcCard(day: DayEntry?, latitude: Double, longitude: Double, hourly: List<HourEntry>) {
    if (day == null || day.sunriseEpoch <= 0 || day.sunsetEpoch <= day.sunriseEpoch) return
    val nowSec = System.currentTimeMillis() / 1000
    val fraction = ((nowSec - day.sunriseEpoch).toFloat() / (day.sunsetEpoch - day.sunriseEpoch)).coerceIn(0f, 1f)
    val daylightMins = ((day.sunsetEpoch - day.sunriseEpoch) / 60).toInt()
    val dayDate = Instant.ofEpochSecond(day.epoch).atZone(ZoneId.systemDefault()).toLocalDate()
    val twilight = remember(day.epoch, latitude, longitude) { civilTwilight(dayDate, latitude, longitude) }
    val daylightEntries = hourly.filter { it.epoch in day.sunriseEpoch..day.sunsetEpoch && it.cloudCover != null }
    val sunshineHours = daylightEntries.count { (it.cloudCover ?: 1.0) <= 0.5 }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Sun path", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val r = minOf(size.width / 2f, size.height * 0.95f)
                val center = Offset(size.width / 2f, size.height * 0.92f)
                drawArc(
                    color = Color(0xFFFFC94D).copy(alpha = 0.5f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = 3f)
                )
                drawLine(Color(0xFF808080), Offset(0f, center.y), Offset(size.width, center.y), strokeWidth = 2f)
                val angleRad = Math.PI * (1 - fraction)
                val sx = center.x + (r * kotlin.math.cos(angleRad)).toFloat()
                val sy = center.y - (r * kotlin.math.sin(angleRad)).toFloat()
                drawCircle(Color(0xFFFFC94D).copy(alpha = 0.35f), radius = 16f, center = Offset(sx, sy))
                drawCircle(Color(0xFFFFC94D), radius = 9f, center = Offset(sx, sy))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("🌅 ${epochTime(day.sunriseEpoch, "h:mm a")}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "${daylightMins / 60}h ${daylightMins % 60}m daylight",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("${epochTime(day.sunsetEpoch, "h:mm a")} 🌇", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "🌄 Golden hour: ${epochRangeLabel(day.sunriseEpoch, day.sunriseEpoch + 3600)} · ${epochRangeLabel(day.sunsetEpoch - 3600, day.sunsetEpoch)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "🌆 Blue hour: ${epochRangeLabel(twilight.first ?: day.sunriseEpoch - 1800, day.sunriseEpoch)} · ${epochRangeLabel(day.sunsetEpoch, twilight.second ?: day.sunsetEpoch + 1800)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (daylightEntries.isNotEmpty()) {
                Text(
                    "☀️ Estimated sunshine ~${sunshineHours}h today",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Phase-2 unified hourly graph (Overcast-style): metric curve in the top
 *  section, precipitation-probability bars hanging below the axis, drag to
 *  scrub (drives the hero preview), and the next-hour minutely rain strip
 *  inside the same card. Replaces the old chart + minutely + table cards. */
/** DayDial (inspired by sameerasw/Overcast): drag around a 24-hour dial to
 *  scrub the day; the selected hour drives the hero preview like the graph. */
@Composable
private fun DayDialCard(
    hourly: List<HourEntry>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit
) {
    val dayHours = hourly.take(24)
    if (dayHours.size < 3) return
    val haptic = LocalHapticFeedback.current
    var lastHour by remember { mutableIntStateOf(-1) }
    val lineColor = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Day dial — drag to scrub today", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Canvas(
                Modifier.fillMaxWidth().height(190.dp).pointerInput(dayHours.size) {
                    fun hourAt(offset: Offset): Int {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        var deg = Math.toDegrees(kotlin.math.atan2((offset.y - center.y).toDouble(), (offset.x - center.x).toDouble())) + 90.0
                        if (deg < 0) deg += 360.0
                        return ((deg / 15.0).roundToInt() % 24).coerceIn(0, dayHours.size - 1)
                    }
                    fun applyHour(h: Int) {
                        if (h != lastHour) {
                            lastHour = h
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelectedIndexChange(h)
                    }
                    detectDragGestures(
                        onDragStart = { applyHour(hourAt(it)) },
                        onDrag = { change, _ -> applyHour(hourAt(change.position)); change.consume() }
                    )
                }
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = kotlin.math.min(size.width, size.height) * 0.42f
                drawCircle(lineColor.copy(alpha = 0.35f), radius = radius, center = center, style = Stroke(width = 2f))
                for (h in 0 until 24) {
                    val ang = Math.toRadians(-90.0 + h * 15.0)
                    val long = h % 6 == 0
                    val r1 = radius * (if (long) 0.80f else 0.90f)
                    val sx = center.x + kotlin.math.cos(ang).toFloat() * radius
                    val sy = center.y + kotlin.math.sin(ang).toFloat() * radius
                    val ex = center.x + kotlin.math.cos(ang).toFloat() * r1
                    val ey = center.y + kotlin.math.sin(ang).toFloat() * r1
                    drawLine(lineColor.copy(alpha = if (long) 0.8f else 0.4f), Offset(sx, sy), Offset(ex, ey), strokeWidth = if (long) 3f else 2f)
                }
                val sel = selectedIndex.coerceIn(0, dayHours.size - 1)
                val selAng = Math.toRadians(-90.0 + sel * 15.0)
                val dot = Offset(center.x + kotlin.math.cos(selAng).toFloat() * radius, center.y + kotlin.math.sin(selAng).toFloat() * radius)
                drawCircle(lineColor, radius = 7f, center = dot)
                drawCircle(Color.White, radius = 3f, center = dot)
            }
            Text(
                if (selectedIndex in dayHours.indices) {
                    val entry = dayHours[selectedIndex]
                    val pct = entry.precipProbability?.let { if (it <= 1.0) (it * 100).roundToInt() else it.roundToInt() }
                    "${epochTime(entry.epoch, "EEE h a")} · ${entry.temperature?.roundToInt() ?: "—"}° · ${conditionDisplay(entry.icon).second}" + (pct?.let { " · 💧$it%" } ?: "")
                } else {
                    "Drag around the dial to scrub today"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun UnifiedHourlyGraphCard(
    hourly: List<HourEntry>,
    minutely: List<MinuteEntry>,
    units: String,
    provider: String,
    windOverride: String,
    pressureOverride: String,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit
) {
    val dayHours = hourly.take(24)
    if (dayHours.size < 3) return
    var metric by remember { mutableStateOf("temp") }
    val hapticFeedback = LocalHapticFeedback.current
    LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    fun metricValue(entry: HourEntry): Double? = when (metric) {
        "feels" -> entry.apparentTemperature ?: entry.temperature
        "wind" -> entry.windSpeed?.let { convertWind(it, units, windOverride, provider).first }
        "pressure" -> entry.pressure?.let { convertPressure(it, units, pressureOverride, provider).first }
        else -> entry.temperature
    }
    val values = dayHours.map { metricValue(it) }
    val present = values.filterNotNull()
    if (present.size < 2) return
    val minV = present.min()
    val maxV = present.max()
    val range = maxOf(maxV - minV, 1.0)
    val lineColor = MaterialTheme.colorScheme.primary

    val minutePoints = minutely.take(61)
    val minuteThreshold = if (units == "us") 0.005 else 0.05
    fun isRainMinute(entry: MinuteEntry): Boolean {
        val intensity = entry.precipIntensity ?: 0.0
        val prob = entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
        return intensity >= minuteThreshold || (intensity > 0.0 && prob >= 0.5)
    }
    val firstRain = if (minutePoints.size >= 10) minutePoints.indexOfFirst { isRainMinute(it) } else -1
    val lastRain = if (minutePoints.size >= 10) minutePoints.indices.lastOrNull { isRainMinute(minutePoints[it]) } else null
    val minuteSummary = when {
        minutePoints.size < 10 -> ""
        firstRain < 0 -> "No rain expected in the next hour."
        firstRain == 0 -> "Rain now" + (lastRain?.let { idx ->
            if (idx < minutePoints.lastIndex) ", easing around ${epochTime(minutePoints[idx].epoch, "h:mm a")}" else ""
        } ?: "")
        else -> "Rain starting in ~$firstRain min (around ${epochTime(minutePoints[firstRain].epoch, "h:mm a")})" + (lastRain?.let { idx ->
            if (idx < minutePoints.lastIndex) ", easing by ${epochTime(minutePoints[idx].epoch, "h:mm a")}" else ""
        } ?: "")
    }
    val maxIntensity = minutePoints.maxOfOrNull { it.precipIntensity ?: 0.0 } ?: 0.0

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val metricLabel = when (metric) {
                "feels" -> "Feels like"
                "wind" -> "Wind"
                "pressure" -> "Pressure"
                else -> "Temperature"
            }
            Text("$metricLabel — next 24 hours", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("temp" to "Temp", "feels" to "Feels like", "wind" to "Wind", "pressure" to "Pressure").forEach { (value, label) ->
                    FilterChip(selected = metric == value, onClick = { metric = value; onSelectedIndexChange(-1) }, label = { Text(label) })
                }
            }
            Canvas(
                Modifier.fillMaxWidth().height(170.dp).pointerInput(dayHours.size) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            onSelectedIndexChange((offset.x / size.width * (dayHours.size - 1)).roundToInt().coerceIn(0, dayHours.size - 1))
                        },
                        onDrag = { change, _ ->
                            onSelectedIndexChange((change.position.x / size.width * (dayHours.size - 1)).roundToInt().coerceIn(0, dayHours.size - 1))
                            change.consume()
                        }
                    )
                }
            ) {
                val axisY = size.height * 0.62f
                val barSlot = size.width / dayHours.size
                dayHours.forEachIndexed { index, entry ->
                    val p = (entry.precipProbability?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0).coerceIn(0.0, 1.0)
                    if (p > 0) {
                        val barHeight = (p * size.height * 0.30f).toFloat()
                        drawRect(
                            Color(0xFF7FB2E5).copy(alpha = 0.45f),
                            topLeft = Offset(index * barSlot, axisY),
                            size = androidx.compose.ui.geometry.Size(barSlot * 0.7f, barHeight)
                        )
                    }
                }
                drawLine(lineColor.copy(alpha = 0.35f), Offset(0f, axisY), Offset(size.width, axisY), strokeWidth = 1f)
                val scaled = dayHours.mapIndexed { index, _ ->
                    val v = values[index]
                    if (v == null) null else Offset(
                        index * size.width / (dayHours.size - 1),
                        (1.0 - (v - minV) / range).toFloat() * size.height * 0.52f + size.height * 0.06f
                    )
                }
                for (i in 1 until scaled.size) {
                    val a = scaled[i - 1]
                    val b = scaled[i]
                    if (a != null && b != null) drawLine(lineColor, a, b, strokeWidth = 3f)
                }
                scaled.filterIndexed { index, _ -> index % 3 == 0 }.forEach { point ->
                    if (point != null) drawCircle(lineColor, radius = 4f, center = point)
                }
                if (selectedIndex in scaled.indices) {
                    val p = scaled[selectedIndex]
                    if (p != null) {
                        drawLine(lineColor.copy(alpha = 0.5f), Offset(p.x, 0f), Offset(p.x, size.height), strokeWidth = 2f)
                        drawCircle(lineColor, radius = 6f, center = p)
                        drawCircle(Color.White, radius = 3f, center = p)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(0, 6, 12, 18, dayHours.lastIndex).distinct().filter { it in dayHours.indices }.forEach { idx ->
                    Text(epochTime(dayHours[idx].epoch, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                if (selectedIndex in dayHours.indices) {
                    val entry = dayHours[selectedIndex]
                    val value = values[selectedIndex]
                    val precip = entry.precipProbability?.let { if (it <= 1.0) (it * 100).roundToInt() else it.roundToInt() }
                    val valueText = when (metric) {
                        "wind" -> value?.let { "${it.roundToInt()} ${windLabelFor(units, windOverride, provider)}" } ?: "—"
                        "pressure" -> value?.let { "${it.roundToInt()} ${pressureLabelFor(pressureOverride)}" } ?: "—"
                        else -> value?.let { "${it.roundToInt()}°" } ?: "—"
                    }
                    "${epochTime(entry.epoch, "EEE h a")} · $valueText · ${conditionDisplay(entry.icon).second}" + (precip?.let { " · 💧$it%" } ?: "")
                } else {
                    "Drag to scrub · bars: precipitation chance · ${rainSoonText(hourly)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (minutePoints.size >= 10) {
                HorizontalDivider()
                Text("Next hour rain", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(minuteSummary, style = MaterialTheme.typography.bodyMedium)
                Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                    val barWidth = size.width / minutePoints.size
                    minutePoints.forEachIndexed { idx, entry ->
                        val v = entry.precipIntensity ?: 0.0
                        val h = if (maxIntensity > 0) (v / maxIntensity * size.height).toFloat().coerceAtLeast(if (v > 0) 3f else 0f) else 0f
                        if (h > 0f) {
                            drawRect(
                                color = lineColor,
                                topLeft = Offset(idx * barWidth, size.height - h),
                                size = Size(barWidth * 0.7f, h)
                            )
                        }
                    }
                    drawLine(lineColor, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 2f)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Now", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("+30 min", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("+1 hour", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun TempHistoryCard(context: Context) {
    val cutoff = System.currentTimeMillis() / 1000 - 7 * 24 * 3600
    val history = remember(context) {
        WeatherApi.loadTempHistory(context).filter { it.first >= cutoff }
    }
    if (history.size < 12) return
    val minTemp = history.minOf { it.second }
    val maxTemp = history.maxOf { it.second }
    val primary = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Temperature history · 7 days", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                val range = (maxTemp - minTemp).coerceAtLeast(1.0)
                val stepX = if (history.size > 1) size.width / (history.size - 1) else size.width
                val path = Path()
                history.forEachIndexed { idx, (_, temp) ->
                    val x = idx * stepX
                    val y = size.height - ((temp - minTemp) / range * size.height).toFloat()
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = primary, style = Stroke(width = 3f))
                drawLine(primary.copy(alpha = 0.4f), Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1f)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Low ${minTemp.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("High ${maxTemp.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Archive insights (Sameera-Overcast-style): last 30 days of highs against
 *  their 10-year normals, today's high vs usual, ensemble confidence, and
 *  river discharge when a real river is in the grid cell. All key-free
 *  Open-Meteo services; hidden entirely when nothing comes back. */
@Composable
private fun InsightsCard(data: WeatherData, units: String) {
    val context = LocalContext.current
    var insights by remember(data.latitude, data.longitude) { mutableStateOf<InsightsData?>(null) }
    var loaded by remember(data.latitude, data.longitude) { mutableStateOf(false) }
    LaunchedEffect(data.latitude, data.longitude) {
        insights = withContext(Dispatchers.IO) {
            runCatching { ExtrasApi.fetchAll(context, data.latitude, data.longitude) }.getOrNull()
        }
        loaded = true
    }
    val ins = insights
    if (loaded && (ins == null || (ins.history.isEmpty() && ins.river == null && ins.confidence == null && ins.normalTodayC == null))) return
    val isUs = units == "us"
    fun dispTemp(c: Double): String = if (isUs) "${(c * 9.0 / 5.0 + 32.0).roundToInt()}°" else "${c.roundToInt()}°"
    fun dispDiff(c: Double): String = if (isUs) "${(c * 9.0 / 5.0).roundToInt()}°" else "${c.roundToInt()}°"
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("History & normals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ins?.confidence?.let { conf ->
                    val color = when (conf) {
                        "High" -> Color(0xFF2EAB66)
                        "Medium" -> Color(0xFFE8B93C)
                        else -> Color(0xFFE05B4B)
                    }
                    Surface(color = color.copy(alpha = 0.22f), shape = RoundedCornerShape(50)) {
                        Text("Confidence: $conf", Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (!loaded || ins == null) {
                Text("Loading history…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val lastDay = ins.history.lastOrNull()
                if (ins.normalTodayC != null) {
                    Text("Today's high is usually around ${dispTemp(ins.normalTodayC)}",
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (lastDay != null && lastDay.normalHighC != null) {
                    val diff = lastDay.highC - lastDay.normalHighC
                    val label = when {
                        diff > 0.5 -> "${dispDiff(diff)} above usual"
                        diff < -0.5 -> "${dispDiff(-diff)} below usual"
                        else -> "right at the usual high"
                    }
                    Text("Recent highs are $label.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val rain30 = ins.history.mapNotNull { it.precipMm }.sum()
                if (ins.history.isNotEmpty()) {
                    val rainText = if (isUs) "${"%.1f".format(java.util.Locale.getDefault(), rain30 / 25.4)} in" else "${rain30.roundToInt()} mm"
                    Text("Rain in the last 30 days: $rainText",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (ins.history.size >= 7) {
                    val primary = MaterialTheme.colorScheme.primary
                    val normalColor = Color(0xFFE8A33C)
                    val history = ins.history
                    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                        val allVals = history.flatMap { listOfNotNull(it.highC, it.normalHighC) }
                        val minV = allVals.minOrNull() ?: 0.0
                        val maxV = allVals.maxOrNull() ?: 1.0
                        val range = maxOf(maxV - minV, 1.0)
                        val slot = size.width / history.size
                        fun yFor(v: Double): Float = size.height - ((v - minV) / range * (size.height - 16f)).toFloat() - 4f
                        history.forEachIndexed { idx, day ->
                            val barH = (size.height - yFor(day.highC)).coerceAtLeast(3f)
                            drawRect(primary.copy(alpha = 0.65f),
                                topLeft = Offset(idx * slot + slot * 0.15f, yFor(day.highC)),
                                size = Size(slot * 0.7f, barH))
                        }
                        var prev: Offset? = null
                        history.forEachIndexed { idx, day ->
                            val n = day.normalHighC ?: return@forEachIndexed
                            val p = Offset(idx * slot + slot / 2f, yFor(n))
                            prev?.let { drawLine(normalColor, it, p, strokeWidth = 2.5f) }
                            prev = p
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(epochTime(history.first().epochSec, "MMM d"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("■ highs  ■ usual", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(epochTime(history.last().epochSec, "MMM d"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ins.river?.let { river ->
                    val peakDay = Instant.ofEpochSecond(river.peakEpochSec).atZone(ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.getDefault()))
                    Text("River discharge: ~${river.todayM3s.roundToInt()} m³/s today (peak ${river.peakM3s.roundToInt()} m³/s $peakDay)",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("History & normals: Open-Meteo archive (10-year ERA5) · Confidence: ICON ensemble spread",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WeatherGlyph(icon: String, style: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val packEnabled = remember {
        context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getBoolean("icon_pack_enabled", false)
    }
    val packBitmap = remember(icon, packEnabled) {
        if (!packEnabled || style == "none") null else loadIconPackBitmap(context, icon)
    }
    if (packBitmap != null) {
        androidx.compose.foundation.Image(
            bitmap = packBitmap,
            contentDescription = conditionDisplay(icon).second,
            modifier = modifier.size(size),
            contentScale = androidx.compose.ui.layout.ContentScale.Fit
        )
        return
    }
    when (style) {
        "none" -> Spacer(modifier.size(size))
        "symbols" -> Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(symbolFor(icon), fontSize = (size.value * 0.8f).sp, color = MaterialTheme.colorScheme.onSurface)
        }
        "drawn" -> Canvas(modifier.size(size)) { drawWeatherGlyph(icon) }
        else -> Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(conditionDisplay(icon).first, fontSize = (size.value * 0.85f).sp)
        }
    }
}

/** Custom icon packs: a .zip of images named by weather icon
 *  (clear-day.png, rain.webp, …) installed into filesDir/iconpack. */
private val ICON_PACK_NAMES = setOf(
    "clear-day", "clear-night", "partly-cloudy-day", "partly-cloudy-night",
    "cloudy", "overcast", "rain", "drizzle", "thunderstorm",
    "snow", "sleet", "hail", "fog", "wind"
)

private fun iconPackFile(context: Context, icon: String): java.io.File? {
    val dir = java.io.File(context.filesDir, "iconpack")
    if (!dir.exists()) return null
    return listOf("png", "webp", "jpg", "jpeg")
        .map { java.io.File(dir, "$icon.$it") }
        .firstOrNull { it.exists() && it.length() > 0 }
}

private fun loadIconPackBitmap(context: Context, icon: String): androidx.compose.ui.graphics.ImageBitmap? {
    val file = iconPackFile(context, icon) ?: return null
    val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath) ?: return null
    return bmp.asImageBitmap()
}

private fun installIconPack(context: Context, uri: android.net.Uri): Int {
    val dir = java.io.File(context.filesDir, "iconpack")
    dir.mkdirs()
    var count = 0
    context.contentResolver.openInputStream(uri)?.use { input ->
        java.util.zip.ZipInputStream(java.io.BufferedInputStream(input)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val base = entry.name.substringAfterLast('/').substringBeforeLast('.')
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    if (base in ICON_PACK_NAMES && ext in setOf("png", "webp", "jpg", "jpeg")) {
                        val dest = java.io.File(dir, "$base.$ext")
                        dest.outputStream().use { out -> zip.copyTo(out) }
                        if (android.graphics.BitmapFactory.decodeFile(dest.absolutePath) == null) {
                            dest.delete()
                        } else {
                            count++
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
    }
    return count
}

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

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWeatherGlyph(icon: String) {
    val s = size.minDimension
    val sunColor = Color(0xFFFFC94D)
    val cloudColor = Color.White
    val rainColor = Color(0xFF7FB2E5)

    fun drawSun(cx: Float, cy: Float, r: Float) {
        drawCircle(sunColor, radius = r, center = Offset(cx, cy))
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            val x1 = cx + (r * 1.3f) * kotlin.math.cos(a).toFloat()
            val y1 = cy + (r * 1.3f) * kotlin.math.sin(a).toFloat()
            val x2 = cx + (r * 1.65f) * kotlin.math.cos(a).toFloat()
            val y2 = cy + (r * 1.65f) * kotlin.math.sin(a).toFloat()
            drawLine(sunColor, Offset(x1, y1), Offset(x2, y2), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
        }
    }

    fun drawCloud(cx: Float, cy: Float, scale: Float) {
        drawCircle(cloudColor, radius = s * 0.16f * scale, center = Offset(cx - s * 0.14f * scale, cy))
        drawCircle(cloudColor, radius = s * 0.21f * scale, center = Offset(cx, cy - s * 0.05f * scale))
        drawCircle(cloudColor, radius = s * 0.13f * scale, center = Offset(cx + s * 0.15f * scale, cy))
        drawRoundRect(
            cloudColor,
            topLeft = Offset(cx - s * 0.26f * scale, cy - s * 0.02f * scale),
            size = Size(s * 0.52f * scale, s * 0.16f * scale),
            cornerRadius = CornerRadius(s * 0.08f * scale)
        )
    }

    fun drawMoon(cx: Float, cy: Float, r: Float) {
        val moon = Path().apply {
            arcTo(Rect(Offset(cx - r, cy - r), Size(r * 2, r * 2)), -90f, -180f, false)
            arcTo(Rect(Offset(cx - r * 0.35f, cy - r), Size(r * 2, r * 2)), 90f, -180f, false)
            close()
        }
        drawPath(moon, Color(0xFFFFE9A8))
    }

    fun drawRainLines(cy: Float) {
        for (i in -1..1) {
            val x = s * 0.5f + i * s * 0.16f
            drawLine(rainColor, Offset(x, cy), Offset(x - s * 0.04f, cy + s * 0.16f), strokeWidth = s * 0.035f, cap = StrokeCap.Round)
        }
    }

    fun drawSnowDots(cy: Float) {
        for (i in -1..1) {
            drawCircle(Color.White, radius = s * 0.035f, center = Offset(s * 0.5f + i * s * 0.16f, cy))
            drawCircle(Color.White, radius = s * 0.028f, center = Offset(s * 0.5f + i * s * 0.16f + s * 0.05f, cy + s * 0.12f))
        }
    }

    when (icon) {
        "clear-day" -> drawSun(s * 0.5f, s * 0.5f, s * 0.22f)
        "clear-night" -> drawMoon(s * 0.5f, s * 0.5f, s * 0.24f)
        "partly-cloudy-day" -> {
            drawSun(s * 0.38f, s * 0.38f, s * 0.16f)
            drawCloud(s * 0.58f, s * 0.62f, 0.8f)
        }
        "partly-cloudy-night" -> {
            drawMoon(s * 0.38f, s * 0.38f, s * 0.17f)
            drawCloud(s * 0.58f, s * 0.62f, 0.8f)
        }
        "rain", "drizzle" -> {
            drawCloud(s * 0.5f, s * 0.42f, 1f)
            drawRainLines(s * 0.62f)
        }
        "snow", "sleet" -> {
            drawCloud(s * 0.5f, s * 0.42f, 1f)
            drawSnowDots(s * 0.68f)
        }
        "thunderstorm" -> {
            drawCloud(s * 0.5f, s * 0.4f, 1f)
            val bolt = Path().apply {
                moveTo(s * 0.55f, s * 0.55f)
                lineTo(s * 0.44f, s * 0.74f)
                lineTo(s * 0.52f, s * 0.74f)
                lineTo(s * 0.4f, s * 0.92f)
                lineTo(s * 0.62f, s * 0.68f)
                lineTo(s * 0.53f, s * 0.68f)
                close()
            }
            drawPath(bolt, Color(0xFFFFC94D))
        }
        "hail" -> {
            drawCloud(s * 0.5f, s * 0.42f, 1f)
            drawSnowDots(s * 0.68f)
        }
        "fog" -> {
            drawCloud(s * 0.5f, s * 0.38f, 0.9f)
            for (i in 0..2) {
                val y = s * (0.62f + i * 0.11f)
                drawLine(Color.White.copy(alpha = 0.8f), Offset(s * 0.28f, y), Offset(s * 0.72f, y), strokeWidth = s * 0.04f, cap = StrokeCap.Round)
            }
        }
        "wind" -> {
            for (i in 0..2) {
                val y = s * (0.35f + i * 0.18f)
                drawLine(Color.White.copy(alpha = 0.85f), Offset(s * 0.2f, y), Offset(s * 0.72f, y), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.85f), Offset(s * 0.72f, y), Offset(s * 0.62f, y - s * 0.08f), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
            }
        }
        else -> drawCloud(s * 0.5f, s * 0.52f, 1.15f)
    }
}

@Composable
private fun MarineCard(marine: MarineData, units: String) {
    val heightM = marine.heightM ?: return
    val heightText = if (units == "us") "${(heightM * 3.281).roundToInt()} ft" else "${"%.1f".format(heightM)} m"
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🌊 Lake waves", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(heightText, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "Period ${marine.periodS?.roundToInt() ?: "—"}s",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        compass(marine.directionDeg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (marine.hourly.isNotEmpty()) {
                val maxH = maxOf(marine.hourly.maxOf { it.second }, 0.1)
                Row(
                    Modifier.fillMaxWidth().height(36.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    marine.hourly.forEach { (_, h) ->
                        Box(
                            Modifier.weight(1f)
                                .height(maxOf(3.0, h / maxH * 36).toInt().dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(epochTime(marine.hourly.first().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(epochTime(marine.hourly.last().first, "h a"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Waves: Open-Meteo Marine",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActivitiesCard(hourly: List<HourEntry>, today: DayEntry?, units: String) {
    if (hourly.size < 3) return
    fun toCelsius(v: Double?): Double? = v?.let { if (units == "us") (it - 32) * 5.0 / 9.0 else it }
    fun toKmh(v: Double?): Double? = v?.let {
        when (units) {
            "us", "uk2" -> it * 1.60934
            "ca" -> it
            else -> it * 3.6
        }
    }
    fun normProb(v: Double?): Double = v?.let { if (it <= 1.0) it else it / 100.0 } ?: 0.0
    data class Act(val name: String, val emoji: String, val window: Int)
    val acts = listOf(
        Act("Running", "🏃", 3),
        Act("Cycling", "🚴", 3),
        Act("Laundry", "🧺", 6),
        Act("Stargazing", "✨", 3)
    )

    fun score(act: Act, start: Int): Double? {
        val window = hourly.drop(start).take(act.window)
        if (window.size < act.window) return null
        fun avg(sel: (HourEntry) -> Double?): Double? =
            window.mapNotNull(sel).takeIf { it.isNotEmpty() }?.average()
        val temp = avg { toCelsius(it.temperature) } ?: return null
        val rainChance = window.maxOf { normProb(it.precipProbability) } * 100
        val rainMm = window.sumOf { (it.precipIntensity ?: 0.0) * if (units == "us") 25.4 else 1.0 }
        val wind = avg { toKmh(it.windSpeed) } ?: 0.0
        val humidity = (avg { it.humidity } ?: 0.6) * 100
        val uv = avg { it.uvIndex } ?: 0.0
        val cloud = (avg { it.cloudCover } ?: 0.5) * 100
        var score = 10.0
        fun outside(v: Double, lo: Double, hi: Double, per: Double) {
            if (v < lo) score -= (lo - v) * per
            if (v > hi) score -= (v - hi) * per
        }
        val first = window.first()
        val isDay = today != null && today.sunriseEpoch > 0 && first.epoch in today.sunriseEpoch until today.sunsetEpoch
        when (act.name) {
            "Running" -> {
                outside(temp, 6.0, 20.0, 0.4)
                score -= rainChance / 15 + rainMm * 1.5
                if (wind > 25) score -= (wind - 25) / 5
                if (humidity > 80) score -= (humidity - 80) / 8
                if (uv > 6) score -= (uv - 6) * 0.6
            }
            "Cycling" -> {
                outside(temp, 10.0, 25.0, 0.35)
                score -= rainChance / 12 + rainMm * 2
                if (wind > 15) score -= (wind - 15) / 4
            }
            "Laundry" -> {
                score -= rainChance / 8 + rainMm * 3
                if (humidity > 60) score -= (humidity - 60) / 6
                if (wind < 5) score -= 1.5
                if (temp < 10) score -= (10 - temp) * 0.3
                score -= cloud / 40
                if (!isDay) score -= 3
            }
            "Stargazing" -> {
                score -= cloud / 10
                score -= rainChance / 15
                score -= moonIllumination(LocalDate.now()) * 3
                if (isDay) score -= 2
            }
        }
        return score.coerceIn(0.0, 10.0)
    }

    fun ratingColor(s: Double): Color = when {
        s >= 8 -> Color(0xFF2EAB66)
        s >= 6 -> Color(0xFF7ED491)
        s >= 4 -> Color(0xFFFFD166)
        else -> Color(0xFFFF8A6B)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Activities", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            acts.forEach { act ->
                val current = score(act, 0)
                var bestStart = 0
                var bestScore = -1.0
                for (start in 0..minOf(24 - act.window, hourly.size - act.window)) {
                    val s = score(act, start) ?: continue
                    if (s > bestScore) {
                        bestScore = s
                        bestStart = start
                    }
                }
                if (current != null && bestScore >= 0) {
                    val bestHour = hourly.getOrNull(bestStart)
                    val bestEnd = hourly.getOrNull(bestStart + act.window - 1)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "${act.emoji} ${act.name}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${current.roundToInt()}/10",
                                color = ratingColor(current),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (bestHour != null && bestEnd != null) {
                                Text(
                                    "Best ${epochTime(bestHour.epoch, "h a")}–${epochTime(bestEnd.epoch, "h a")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ConditionAlertRow(
    title: String, subtitle: String, enabled: Boolean, onEnabledChange: (Boolean) -> Unit,
    levelLabels: List<String>, levelIndex: Int, onLevelChange: (Int) -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = enabled, onCheckedChange = onEnabledChange)
    }
    if (enabled) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            levelLabels.forEachIndexed { idx, label ->
                FilterChip(selected = levelIndex == idx, onClick = { onLevelChange(idx) }, label = { Text(label) })
            }
        }
    }
}

internal fun providerDisplayName(provider: String): String = when (provider) {
    "openmeteo" -> "Open-Meteo"
    "metnorway" -> "MET Norway"
    "openweather" -> "OpenWeatherMap"
    "tomorrow" -> "Tomorrow.io"
    "visualcrossing" -> "Visual Crossing"
    "weatherapi" -> "WeatherAPI.com"
    "weatherchannel" -> "The Weather Channel"
    "yandex" -> "Yandex Weather"
    "nws" -> "US National Weather Service"
    "imgw" -> "IMGW-PIB + Open-Meteo"
    else -> "Pirate Weather API"
}

private fun providerKeyHelp(provider: String): String = when (provider) {
    "tomorrow" -> "Get a free key at tomorrow.io — stored only on this device (encrypted). Official warnings are merged in from the KDE alert server."
    "visualcrossing" -> "Get a key at visualcrossing.com — stored only on this device (encrypted). Alerts included."
    "weatherapi" -> "Get a free key at weatherapi.com — stored only on this device (encrypted). Alerts included."
    "weatherchannel" -> "Weather Company key (e.g. a personal-weather-station key from wunderground.com) — stored only on this device (encrypted). Station-owner keys may only cover the daily forecast; current/hourly fill in when included. Official warnings are merged in from the KDE alert server."
    "yandex" -> "Free key for personal, non-commercial use at yandex.ru/weather — stored only on this device (encrypted). Today/tomorrow only, ~30 requests/day, no humidity/pressure. Yandex requires its attribution: weather data by Yandex Weather."
    else -> "Stored only on this device (encrypted)."
}

/** Frost alert levels are canonical °C ([3, 0, -5, -10]); label them in display units. */
private fun frostLevelLabels(units: String): List<String> =
    listOf(3.0, 0.0, -5.0, -10.0).map { c ->
        val v = if (units == "us") c * 9.0 / 5.0 + 32.0 else c
        "≤ ${v.roundToInt()}°"
    }

/** Wind alert levels are canonical km/h ([40, 60, 80, 100]); label them in display units. */
private fun windLevelLabels(units: String): List<String> =
    listOf(40.0, 60.0, 80.0, 100.0).map { kph ->
        when (units) {
            "us", "uk2" -> "≥ ${(kph / 1.60934).roundToInt()} mph"
            "ca" -> "≥ ${kph.roundToInt()} km/h"
            else -> "≥ ${(kph / 3.6).roundToInt()} m/s"
        }
    }

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

internal fun conditionDisplay(icon: String): Pair<String, String> = when (icon) {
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

private data class SavedPlace(val name: String, val latitude: Double, val longitude: Double)

private fun loadPlaces(context: Context): List<SavedPlace> {
    val json = context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE)
        .getString("places_json", null) ?: return emptyList()
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        SavedPlace(item.optString("name"), item.optDouble("latitude"), item.optDouble("longitude"))
    }
}

private fun savePlaces(context: Context, places: List<SavedPlace>) {
    val array = JSONArray()
    places.forEach { place ->
        array.put(JSONObject().apply {
            put("name", place.name)
            put("latitude", place.latitude)
            put("longitude", place.longitude)
        })
    }
    context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE).edit()
        .putString("places_json", array.toString()).apply()
}

private fun currentPlaceName(context: Context): String =
    context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE).getString("current_place", "") ?: ""

private fun setCurrentPlace(context: Context, name: String) {
    context.getSharedPreferences("walker_weather_places", Context.MODE_PRIVATE).edit()
        .putString("current_place", name).apply()
}

/** City search via the free Open-Meteo geocoding API (same source Overcast credits). */
private suspend fun searchPlaces(query: String): List<SavedPlace> = withContext(Dispatchers.IO) {
    val url = "https://geocoding-api.open-meteo.com/v1/search" +
        "?name=${URLEncoder.encode(query, "UTF-8")}&count=6&language=en&format=json"
    val text = httpGetText(url) ?: return@withContext emptyList()
    val results = runCatching { JSONObject(text).optJSONArray("results") }.getOrNull() ?: return@withContext emptyList()
    (0 until results.length()).mapNotNull { index ->
        val item = results.optJSONObject(index) ?: return@mapNotNull null
        val displayName = listOf(item.optString("name"), item.optString("admin1"), item.optString("country"))
            .filter { it.isNotBlank() }.distinct().joinToString(", ")
        if (displayName.isBlank()) null else SavedPlace(displayName, item.optDouble("latitude"), item.optDouble("longitude"))
    }
}

private fun httpGetText(url: String): String? = try {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/json")
    }
    if (connection.responseCode !in 200..299) null
    else connection.inputStream.bufferedReader().use { it.readText() }
} catch (e: Exception) {
    null
}

internal fun moonIllumination(date: LocalDate): Double {
    val synodic = 29.53058867
    val knownNewMoon = LocalDate.of(2000, 1, 6).toEpochDay().toDouble()
    val age = (((date.toEpochDay() - knownNewMoon) % synodic) + synodic) % synodic
    return (1 - kotlin.math.cos(2 * Math.PI * age / synodic)) / 2
}

private fun stormRiskLabel(storm: StormRiskData): String? {
    val cape = storm.cape
    val lightning = storm.lightning ?: 0.0
    if (cape == null && storm.lightning == null) return null
    val base = when {
        cape == null || cape < 300 -> "Low"
        cape < 1000 -> "Moderate"
        cape < 2500 -> "High"
        else -> "Very high"
    }
    val label = if (lightning > 0 && base == "Low") "Moderate" else base
    return if (cape != null) "$label (CAPE ${cape.roundToInt()})" else label
}

private fun windUnitFor(units: String): String = when (units) {
    "us", "uk2" -> "mph"
    "ca" -> "km/h"
    else -> "m/s"
}

/** Per-element display-unit overrides (Settings). Values arriving from the
 *  APIs are in the preset's canonical units: wind mph for us/uk2 else km/h
 *  (si-labelled fetch values are treated as km/h per Pirate/OWM conventions
 *  here — see windText), pressure hPa (kPa for ca), precip mm (in for us). */
private fun windCanonicalUnit(preset: String, provider: String): String = when {
    preset == "us" || preset == "uk2" -> "mph"
    preset == "ca" -> "kmh"
    provider == "pirate" -> "kmh" // Pirate SI windSpeed is km/h
    else -> "ms" // Open-Meteo / OpenWeatherMap SI wind is m/s
}

private fun convertWind(value: Double, preset: String, override: String, provider: String = ""): Pair<Double, String> {
    val baseUnit = windCanonicalUnit(preset, provider)
    val target = override.ifBlank { baseUnit }
    val kmh = when (baseUnit) {
        "mph" -> value * 1.609344
        "ms" -> value * 3.6
        else -> value
    }
    val converted = when (target) {
        "mph" -> kmh / 1.609344
        "ms" -> kmh / 3.6
        else -> kmh
    }
    val label = when (target) {
        "mph" -> "mph"
        "ms" -> "m/s"
        else -> "km/h"
    }
    return converted to label
}

private fun windLabelFor(preset: String, override: String, provider: String = ""): String =
    convertWind(0.0, preset, override, provider).second

private fun windText(raw: String?, preset: String, override: String, provider: String = "", bearingRaw: String? = null): String {
    val v = raw?.toDoubleOrNull() ?: return "—"
    val (converted, label) = convertWind(v, preset, override, provider)
    val compassText = bearingRaw?.toDoubleOrNull()?.let { compass(it) }.orEmpty()
    return "${formatNum(converted.toString())} $label $compassText".trim()
}

private fun convertPressure(value: Double, preset: String, override: String, provider: String = ""): Pair<Double, String> {
    val hpa = if (preset == "ca" && provider == "pirate") value * 10.0 else value
    val converted = when (override) {
        "inhg" -> hpa / 33.8639
        "kpa" -> hpa / 10.0
        else -> hpa
    }
    val label = when (override) {
        "inhg" -> "inHg"
        "kpa" -> "kPa"
        else -> "hPa"
    }
    return converted to label
}

private fun pressureLabelFor(override: String): String =
    convertPressure(0.0, "si", override).second

private fun pressureText(raw: String?, preset: String, override: String, provider: String = ""): String {
    val v = raw?.toDoubleOrNull() ?: return "—"
    val (converted, label) = convertPressure(v, preset, override, provider)
    return "${formatNum(converted.toString())} $label"
}

private fun convertPrecip(value: Double, preset: String, override: String): Pair<Double, String> {
    val baseUnit = if (preset == "us") "in" else "mm"
    val target = override.ifBlank { baseUnit }
    val mm = if (baseUnit == "in") value * 25.4 else value
    val converted = if (target == "in") mm / 25.4 else mm
    return converted to target
}

private fun precipAmountText(value: Double?, preset: String, override: String): String {
    val v = value ?: return "—"
    val (converted, label) = convertPrecip(v, preset, override)
    return "${formatNum(converted.toString(), 2)} $label"
}

private fun precipRateText(value: Double?, preset: String, override: String): String {
    val v = value ?: return "—"
    val (converted, label) = convertPrecip(v, preset, override)
    return "${formatNum(converted.toString(), 2)} $label/h"
}

/** Apparent solar altitude (degrees) at an epoch for lat/lon (low-precision
 *  geocentric sun position, same algorithm family as moonRiseSet below). */
private fun sunAltitudeAt(epoch: Long, latitude: Double, longitude: Double): Double {
    fun norm360(x: Double): Double {
        var v = x % 360.0
        if (v < 0) v += 360.0
        return v
    }
    val jd = epoch / 86400.0 + 2440587.5
    val d = jd - 2451543.5
    val w = 282.9404 + 4.70935E-5 * d
    val e = 0.016709 - 1.151E-9 * d
    val mDeg = norm360(356.0470 + 0.9856002585 * d)
    val mRad = Math.toRadians(mDeg)
    var eRad = mRad + e * kotlin.math.sin(mRad) * (1 + e * kotlin.math.cos(mRad))
    repeat(3) {
        eRad -= (eRad - e * kotlin.math.sin(eRad) - mRad) / (1 - e * kotlin.math.cos(eRad))
    }
    val xv = kotlin.math.cos(eRad) - e
    val yv = kotlin.math.sqrt(1 - e * e) * kotlin.math.sin(eRad)
    val lonDeg = norm360(Math.toDegrees(kotlin.math.atan2(yv, xv)) + w)
    val eps = Math.toRadians(23.4393 - 3.563E-7 * d)
    val lonRad = Math.toRadians(lonDeg)
    val sinDec = kotlin.math.sin(eps) * kotlin.math.sin(lonRad)
    val decRad = kotlin.math.asin(sinDec.coerceIn(-1.0, 1.0))
    val raDeg = norm360(Math.toDegrees(kotlin.math.atan2(
        kotlin.math.sin(lonRad) * kotlin.math.cos(eps),
        kotlin.math.cos(lonRad)
    )))
    val gmst0Hours = ((lonDeg + 180.0) / 15.0) % 24.0
    val utHours = (epoch % 86400) / 3600.0
    var lst = (gmst0Hours + utHours + longitude / 15.0) % 24.0
    if (lst < 0) lst += 24.0
    var hourAngle = lst - raDeg / 15.0
    hourAngle = ((hourAngle + 12.0) % 24.0 + 24.0) % 24.0 - 12.0
    val latObs = Math.toRadians(latitude)
    val sinAlt = kotlin.math.sin(decRad) * kotlin.math.sin(latObs) +
        kotlin.math.cos(decRad) * kotlin.math.cos(latObs) * kotlin.math.cos(Math.toRadians(hourAngle * 15.0))
    return Math.toDegrees(kotlin.math.asin(sinAlt.coerceIn(-1.0, 1.0)))
}

/** Civil twilight for a local date: (dawn, dusk) epochs when the sun's centre
 *  crosses −6° altitude. Either may be null (e.g. high-latitude summer days). */
private fun civilTwilight(date: LocalDate, latitude: Double, longitude: Double): Pair<Long?, Long?> {
    val dayStart = date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    var dawn: Long? = null
    var dusk: Long? = null
    var prevEpoch = dayStart
    var prevAlt = sunAltitudeAt(prevEpoch, latitude, longitude)
    var epoch = dayStart + 300
    while (epoch <= dayStart + 86400) {
        val alt = sunAltitudeAt(epoch, latitude, longitude)
        if (dawn == null && prevAlt < -6.0 && alt >= -6.0) {
            val frac = (-6.0 - prevAlt) / (alt - prevAlt)
            dawn = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        if (dusk == null && prevAlt >= -6.0 && alt < -6.0) {
            val frac = (prevAlt + 6.0) / (prevAlt - alt)
            dusk = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        prevEpoch = epoch
        prevAlt = alt
        epoch += 300
    }
    return dawn to dusk
}

/** Approximate moonrise/moonset for a local date (low-precision geocentric
 *  lunar position, altitude crossing zero). Returns (rise, set) epoch seconds. */
private fun moonRiseSet(date: LocalDate, latitude: Double, longitude: Double): Pair<Long?, Long?> {
    val zone = ZoneId.systemDefault()
    val dayStart = date.atStartOfDay(zone).toEpochSecond()
    fun norm360(x: Double): Double {
        var v = x % 360.0
        if (v < 0) v += 360.0
        return v
    }
    fun eccentricAnomaly(meanAnomalyDeg: Double, eccentricity: Double): Double {
        val mRad = Math.toRadians(norm360(meanAnomalyDeg))
        var eRad = mRad + eccentricity * kotlin.math.sin(mRad) * (1 + eccentricity * kotlin.math.cos(mRad))
        repeat(3) {
            eRad -= (eRad - eccentricity * kotlin.math.sin(eRad) - mRad) /
                (1 - eccentricity * kotlin.math.cos(eRad))
        }
        return eRad
    }
    fun altitudeAt(epoch: Long): Double {
        val jd = epoch / 86400.0 + 2440587.5
        val d = jd - 2451543.5
        // Sun true longitude (for sidereal time).
        val sunW = 282.9404 + 4.70935E-5 * d
        val sunE = 0.016709 - 1.151E-9 * d
        val sunM = norm360(356.0470 + 0.9856002585 * d)
        val sunERad = eccentricAnomaly(sunM, sunE)
        val sunXv = kotlin.math.cos(sunERad) - sunE
        val sunYv = kotlin.math.sqrt(1 - sunE * sunE) * kotlin.math.sin(sunERad)
        val sunLon = norm360(Math.toDegrees(kotlin.math.atan2(sunYv, sunXv)) + sunW)
        // Moon geocentric ecliptic coordinates.
        val moonN = norm360(125.1228 - 0.0529538083 * d)
        val moonI = 5.1454
        val moonW = norm360(318.0634 + 0.1643573223 * d)
        val moonERad = eccentricAnomaly(norm360(115.4608 + 13.065350420 * d), 0.0549)
        val xv = 60.2666 * (kotlin.math.cos(moonERad) - 0.0549)
        val yv = 60.2666 * kotlin.math.sqrt(1 - 0.0549 * 0.0549) * kotlin.math.sin(moonERad)
        val v = kotlin.math.atan2(yv, xv)
        val r = kotlin.math.hypot(xv, yv)
        val u = v + Math.toRadians(moonW)
        val cosN = kotlin.math.cos(Math.toRadians(moonN))
        val sinN = kotlin.math.sin(Math.toRadians(moonN))
        val cosI = kotlin.math.cos(Math.toRadians(moonI))
        val sinI = kotlin.math.sin(Math.toRadians(moonI))
        val xh = r * (cosN * kotlin.math.cos(u) - sinN * kotlin.math.sin(u) * cosI)
        val yh = r * (sinN * kotlin.math.cos(u) + cosN * kotlin.math.sin(u) * cosI)
        val zh = r * (kotlin.math.sin(u) * sinI)
        val lonDeg = norm360(Math.toDegrees(kotlin.math.atan2(yh, xh)))
        val latDeg = Math.toDegrees(kotlin.math.atan2(zh, kotlin.math.hypot(xh, yh)))
        // Equatorial coordinates.
        val eps = Math.toRadians(23.4393 - 3.563E-7 * d)
        val lonRad = Math.toRadians(lonDeg)
        val latRad = Math.toRadians(latDeg)
        val sinDec = kotlin.math.sin(latRad) * kotlin.math.cos(eps) +
            kotlin.math.cos(latRad) * kotlin.math.sin(lonRad) * kotlin.math.sin(eps)
        val decRad = kotlin.math.asin(sinDec.coerceIn(-1.0, 1.0))
        val raDeg = norm360(Math.toDegrees(kotlin.math.atan2(
            kotlin.math.sin(lonRad) * kotlin.math.cos(eps) - kotlin.math.tan(latRad) * kotlin.math.sin(eps),
            kotlin.math.cos(lonRad)
        )))
        val gmst0Hours = ((sunLon + 180.0) / 15.0) % 24.0
        val utHours = (epoch % 86400) / 3600.0
        var lst = (gmst0Hours + utHours + longitude / 15.0) % 24.0
        if (lst < 0) lst += 24.0
        var hourAngle = lst - raDeg / 15.0
        hourAngle = ((hourAngle + 12.0) % 24.0 + 24.0) % 24.0 - 12.0
        val latObs = Math.toRadians(latitude)
        val sinAlt = kotlin.math.sin(decRad) * kotlin.math.sin(latObs) +
            kotlin.math.cos(decRad) * kotlin.math.cos(latObs) * kotlin.math.cos(Math.toRadians(hourAngle * 15.0))
        return Math.toDegrees(kotlin.math.asin(sinAlt.coerceIn(-1.0, 1.0)))
    }
    var rise: Long? = null
    var set: Long? = null
    var prevEpoch = dayStart
    var prevAlt = altitudeAt(prevEpoch)
    var epoch = dayStart + 300
    while (epoch <= dayStart + 86400) {
        val alt = altitudeAt(epoch)
        if (rise == null && prevAlt < 0 && alt >= 0) {
            val frac = -prevAlt / (alt - prevAlt)
            rise = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        if (set == null && prevAlt >= 0 && alt < 0) {
            val frac = prevAlt / (prevAlt - alt)
            set = prevEpoch + ((epoch - prevEpoch) * frac).toLong()
        }
        prevEpoch = epoch
        prevAlt = alt
        epoch += 300
    }
    return rise to set
}

private fun moonPhaseText(date: LocalDate): String {
    val synodic = 29.53058867
    val knownNewMoon = LocalDate.of(2000, 1, 6).toEpochDay().toDouble()
    val age = (((date.toEpochDay() - knownNewMoon) % synodic) + synodic) % synodic
    val illumination = (1 - kotlin.math.cos(2 * Math.PI * age / synodic)) / 2
    val emoji = when {
        age < 1.84 -> "🌑"
        age < 5.53 -> "🌒"
        age < 9.22 -> "🌓"
        age < 12.91 -> "🌔"
        age < 16.61 -> "🌕"
        age < 20.30 -> "🌖"
        age < 23.99 -> "🌗"
        age < 27.68 -> "🌘"
        else -> "🌑"
    }
    return "$emoji ${(illumination * 100).roundToInt()}% lit"
}

private fun formatNum(raw: String?, decimals: Int = 0): String {
    val value = raw?.toDoubleOrNull() ?: return "—"
    return "%.${decimals}f".format(Locale.ROOT, value)
}

private fun percentText(raw: String?): String {
    val value = raw?.toDoubleOrNull() ?: return "—"
    val pct = if (value <= 1.0) value * 100 else value
    return "${pct.roundToInt()}%"
}

private fun compass(degrees: Double?): String {
    if (degrees == null) return ""
    val names = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    val index = ((degrees / 22.5).roundToInt() % 16 + 16) % 16
    return names[index]
}

private fun epochTime(epochSeconds: Long, pattern: String): String =
    Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

private fun formatClock(millis: Long?): String {
    if (millis == null || millis <= 0) return "never"
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.ROOT))
}

private fun ageText(millis: Long): String {
    val seconds = ((System.currentTimeMillis() - millis) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86400 -> "${seconds / 3600}h ago"
        else -> "${seconds / 86400}d ago"
    }
}

/** Per-widget configuration: pick the main location or any saved place for this widget instance. */
class ConfigureWidgetActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val places = loadPlaces(this)
        // Guarded: a failure here must never abort widget placement.
        val securePrefs = runCatching {
            androidx.security.crypto.EncryptedSharedPreferences.create(
                "walker_weather_secure",
                androidx.security.crypto.MasterKeys.getOrCreate(androidx.security.crypto.MasterKeys.AES256_GCM_SPEC),
                this,
                androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrNull()
        val mainLat = securePrefs?.getString("latitude", "")?.toDoubleOrNull()
        val mainLon = securePrefs?.getString("longitude", "")?.toDoubleOrNull()
        val mainName = currentPlaceName(this).ifBlank { "Main location" }
        setContent {
            var resolvedMainName by remember { mutableStateOf(mainName) }
            LaunchedEffect(mainLat, mainLon) {
                if (mainLat != null && mainLon != null && mainName == "Main location") {
                    val resolved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            val results = Geocoder(this@ConfigureWidgetActivity, Locale.getDefault())
                                .getFromLocation(mainLat, mainLon, 1)
                            val place = results?.firstOrNull()
                            listOfNotNull(place?.locality ?: place?.subAdminArea, place?.adminArea)
                                .filter { it.isNotBlank() }.joinToString(", ")
                        }.getOrNull().orEmpty()
                    }
                    if (resolved.isNotBlank()) resolvedMainName = resolved
                }
            }
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Choose widget location", style = MaterialTheme.typography.headlineSmall)
                    Text("This widget instance will show weather for:", style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = { choose(resolvedMainName, mainLat, mainLon) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("📍 $resolvedMainName (main)") }
                    places.forEach { place ->
                        OutlinedButton(
                            onClick = { choose(place.name, place.latitude, place.longitude) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("📍 ${place.name}") }
                    }
                    if (places.isEmpty()) {
                        Text(
                            "No saved places yet — add some in Walker Climate Settings (city search), then re-add the widget.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { finish() }) { Text("Cancel") }
                }
            }
        }
    }

    private fun choose(name: String, latitude: Double?, longitude: Double?) {
        lifecycleScope.launch {
            runCatching {
                val manager = GlanceAppWidgetManager(this@ConfigureWidgetActivity)
                val glanceId = manager.getGlanceIdBy(appWidgetId)
                updateAppWidgetState(this@ConfigureWidgetActivity, glanceId) { prefs ->
                    prefs[WidgetPlaceNameKey] = name
                    if (latitude != null && longitude != null) {
                        prefs[WidgetPlaceLatitudeKey] = latitude.toString()
                        prefs[WidgetPlaceLongitudeKey] = longitude.toString()
                    } else {
                        prefs.remove(WidgetPlaceLatitudeKey)
                        prefs.remove(WidgetPlaceLongitudeKey)
                    }
                }
                val providerClass = AppWidgetManager.getInstance(this@ConfigureWidgetActivity)
                    .getAppWidgetInfo(appWidgetId)?.provider?.className
                val widget: androidx.glance.appwidget.GlanceAppWidget = when {
                    providerClass?.contains("Lockscreen") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherLockscreenWidget()
                    providerClass?.contains("Hourly") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherHourlyWidget()
                    providerClass?.contains("Daily") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherDailyWidget()
                    providerClass?.contains("Card") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherCardWidget()
                    providerClass?.contains("Pill") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherPillWidget()
                    providerClass?.contains("Nowcast") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherNowcastWidget()
                    providerClass?.contains("Aqi") == true ->
                        com.walker.walkerweather.widget.WalkerWeatherAqiWidget()
                    else -> com.walker.walkerweather.widget.WalkerWeatherWidget()
                }
                widget.update(this@ConfigureWidgetActivity, glanceId)
            }
            setResult(
                RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            )
            finish()
        }
    }
}
