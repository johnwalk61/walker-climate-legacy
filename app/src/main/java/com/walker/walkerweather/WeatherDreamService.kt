package com.walker.walkerweather

import android.service.dreams.DreamService
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** System DayDream screensaver (shows in Settings > Display > Screen
 *  saver): big clock + current temperature/condition over the condition
 *  gradient. Complements the in-app charging preview dialog. */
class WeatherDreamService : DreamService(), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = true
        val decor = window.decorView
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
        decor.setViewTreeViewModelStoreOwner(this)
        setContentView(ComposeView(this).apply {
            setContent { DreamContent(onDismiss = { this@WeatherDreamService.finish() }) }
        })
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDreamingStopped() {
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        super.onDetachedFromWindow()
    }
}

@Composable
private fun DreamContent(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var data by remember { mutableStateOf<WeatherData?>(null) }
    var tick by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) {
        data = withContext(Dispatchers.IO) {
            runCatching {
                val secure = androidx.security.crypto.EncryptedSharedPreferences.create(
                    "walker_weather_secure",
                    androidx.security.crypto.MasterKeys.getOrCreate(androidx.security.crypto.MasterKeys.AES256_GCM_SPEC),
                    context.applicationContext,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                val units = secure.getString("units", "si") ?: "si"
                WeatherApi.loadCache(context.applicationContext)?.let { WeatherApi.parse(it.first, units) }
            }.getOrNull()
        }
        while (true) {
            delay(20_000)
            tick = System.currentTimeMillis() / 1000
        }
    }
    val icon = data?.currently?.get("icon") ?: ""
    val colors = when {
        icon.contains("rain") || icon.contains("drizzle") || icon.contains("thunder") ->
            listOf(Color(0xFF26313F), Color(0xFF4A5A6A))
        icon.contains("snow") || icon.contains("sleet") ->
            listOf(Color(0xFF8FA8BF), Color(0xFFE8F1F8))
        icon.contains("night") ->
            listOf(Color(0xFF070B1E), Color(0xFF17264A))
        icon == "clear-day" ->
            listOf(Color(0xFF2F6FD0), Color(0xFF9ED8FF))
        else ->
            listOf(Color(0xFF3E6FA3), Color(0xFF9DB8CF))
    }
    val timeText = java.time.Instant.ofEpochSecond(tick).atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm", Locale.getDefault()))
    val dateText = java.time.Instant.ofEpochSecond(tick).atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
    val temp = data?.currently?.get("temperature")?.toDoubleOrNull()
    val condition = data?.currently?.get("summary")?.takeIf { it.isNotBlank() }
        ?: conditionDisplay(icon).second
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(colors))
            .clickable { onDismiss() }
    ) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
        ) {
            Text(timeText, fontSize = 110.sp, fontWeight = FontWeight.Light, color = Color.White)
            if (data != null) {
                Text("${temp?.roundToInt() ?: "—"}° · $condition", fontSize = 34.sp, color = Color.White)
            }
            Text(dateText, fontSize = 20.sp, color = Color.White.copy(alpha = 0.75f))
            Text("Tap anywhere to dismiss", fontSize = 15.sp, color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.padding(top = 28.dp))
        }
    }
}
