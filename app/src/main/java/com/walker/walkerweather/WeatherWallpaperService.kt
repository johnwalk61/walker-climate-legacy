package com.walker.walkerweather

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.compose.ui.graphics.asAndroidPath
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlin.math.roundToInt
import kotlin.math.sin

/** Live weather wallpaper: condition gradient sky with animated effects,
 *  the location scene silhouette (or generic hills), and current
 *  temperature/condition text, straight from the cached forecast. */
class WeatherWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = WeatherEngine()

    inner class WeatherEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var width = 0
        private var height = 0
        private var data: WeatherData? = null
        private var units = "si"
        private var scenePaths: List<Pair<android.graphics.Path, Float>>? = null
        private var sceneIdForPaths: String? = null
        private var tickCount = 0

        private val redraw = object : Runnable {
            override fun run() {
                if (!visible) return
                drawFrame()
                val effects = effectsEnabled()
                handler.postDelayed(this, if (effects) 100L else 60_000L)
            }
        }

        private fun effectsEnabled(): Boolean =
            getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
                .getBoolean("wallpaper_effects", true)

        private fun loadData() {
            runCatching {
                val secure = EncryptedSharedPreferences.create(
                    "walker_weather_secure",
                    MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                    applicationContext,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                units = secure.getString("units", "si") ?: "si"
                val cached = WeatherApi.loadCache(applicationContext)
                data = cached?.let { WeatherApi.parse(it.first, units) }
            }
        }

        override fun onVisibilityChanged(newVisible: Boolean) {
            visible = newVisible
            handler.removeCallbacks(redraw)
            if (visible) {
                if (data == null) loadData()
                drawFrame()
                handler.postDelayed(redraw, if (effectsEnabled()) 100L else 60_000L)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            width = w
            height = h
            if (data == null) loadData()
            drawFrame()
        }

        override fun onDestroy() {
            handler.removeCallbacks(redraw)
            super.onDestroy()
        }

        private fun gradientColors(icon: String): Pair<Int, Int> = when {
            icon.contains("rain") || icon.contains("drizzle") || icon.contains("thunder") ->
                Color.rgb(0x26, 0x31, 0x3F) to Color.rgb(0x4A, 0x5A, 0x6A)
            icon.contains("snow") || icon.contains("sleet") ->
                Color.rgb(0x8F, 0xA8, 0xBF) to Color.rgb(0xE8, 0xF1, 0xF8)
            icon.contains("night") ->
                Color.rgb(0x07, 0x0B, 0x1E) to Color.rgb(0x17, 0x26, 0x4A)
            icon == "clear-day" ->
                Color.rgb(0x2F, 0x6F, 0xD0) to Color.rgb(0x9E, 0xD8, 0xFF)
            else ->
                Color.rgb(0x3E, 0x6F, 0xA3) to Color.rgb(0x9D, 0xB8, 0xCF)
        }

        private fun drawFrame() {
            val holder = surfaceHolder ?: return
            if (width == 0 || height == 0) return
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas != null) draw(canvas)
            } catch (_: Exception) {
                // Surface went away mid-draw; next frame recovers.
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas)
            }
        }

        private fun draw(canvas: Canvas) {
            if (++tickCount % 600 == 0) loadData()
            val d = data
            val icon = d?.currently?.get("icon") ?: ""
            val hourNow = java.time.LocalTime.now().hour
            val night = icon.contains("night") || hourNow >= 20 || hourNow < 6
            val effects = effectsEnabled()
            val nowMs = System.currentTimeMillis()
            val w = width.toFloat()
            val h = height.toFloat()
            val (top, bottom) = gradientColors(icon)
            val bg = Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, w, h, bg)
            if (icon == "clear-day") {
                val glow = Paint().apply {
                    shader = android.graphics.RadialGradient(
                        w * 0.82f, h * 0.16f, w * 0.55f,
                        Color.argb(150, 255, 201, 77), Color.TRANSPARENT, Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, glow)
            }
            if (night) {
                val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 90) {
                    val x = (((i * 137) % 1000) / 1000f) * w
                    val y = (((i * 89) % 1000) / 1000f) * h * 0.7f
                    val a = (60 + (i * 31) % 180)
                    starPaint.color = Color.argb(a, 255, 255, 255)
                    canvas.drawCircle(x, y, 1.5f + (i % 3), starPaint)
                }
                val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xFF, 0xE9, 0xA8) }
                canvas.drawCircle(w * 0.8f, h * 0.18f, w * 0.055f, moonPaint)
            }
            if (effects) {
                when {
                    icon == "rain" || icon == "drizzle" || icon == "thunderstorm" || icon == "hail" -> {
                        val progress = (nowMs % 650L) / 650f
                        val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(110, 127, 178, 229)
                            strokeWidth = 2.5f
                        }
                        for (i in 0 until 110) {
                            val seedX = (((i * 97) % 1000) / 1000f) * w
                            val seedY = (((i * 57) % 1000) / 1000f)
                            val y = ((seedY + progress) % 1f) * h
                            canvas.drawLine(seedX, y, seedX - 5f, y + 16f, rainPaint)
                        }
                    }
                    icon == "snow" || icon == "sleet" -> {
                        val progress = (nowMs % 5000L) / 5000f
                        val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 255, 255, 255) }
                        val drift = sin(nowMs / 900.0).toFloat()
                        for (i in 0 until 80) {
                            val seedX = (((i * 131) % 1000) / 1000f) * w
                            val seedY = (((i * 71) % 1000) / 1000f)
                            val y = ((seedY + progress) % 1f) * h
                            val x = (seedX + drift * 12f * (i % 3 + 1) + w) % w
                            canvas.drawCircle(x, y, 2.5f + (i % 3), snowPaint)
                        }
                    }
                }
            }
            // Scene silhouette or generic hills along the bottom.
            val scenePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val landRgb = if (night) Triple(0x0A, 0x0F, 0x1E) else Triple(0x22, 0x39, 0x2B)
            val scene = d?.let { SceneCatalog.sceneFor(applicationContext, it.latitude, it.longitude) }
            if (scene == null) {
                val hills = AndroidPath().apply {
                    moveTo(0f, h)
                    lineTo(0f, h * 0.88f)
                    lineTo(w * 0.3f, h * 0.83f)
                    lineTo(w * 0.55f, h * 0.87f)
                    lineTo(w * 0.8f, h * 0.84f)
                    lineTo(w, h * 0.86f)
                    lineTo(w, h)
                    close()
                }
                scenePaint.color = Color.rgb(landRgb.first, landRgb.second, landRgb.third)
                canvas.drawPath(hills, scenePaint)
            } else {
                if (sceneIdForPaths != scene.id) {
                    sceneIdForPaths = scene.id
                    scenePaths = ScenePainter.parsedLayers(scene).map { (p, alpha, _) -> p.asAndroidPath() to alpha }
                }
                val sceneH = w * 140f / 360f
                canvas.save()
                canvas.translate(0f, h - sceneH)
                canvas.scale(w / 360f, sceneH / 140f)
                scenePaths?.forEach { (path, alpha) ->
                    scenePaint.color = Color.argb((alpha * 255).roundToInt(), landRgb.first, landRgb.second, landRgb.third)
                    canvas.drawPath(path, scenePaint)
                }
                canvas.restore()
            }
            // Current conditions text (bottom-left, above the silhouette).
            if (d != null) {
                val tempUnit = if (units == "us") "°F" else "°C"
                val tempText = d.currently["temperature"]?.toDoubleOrNull()?.let { "${it.roundToInt()}°" } ?: "—"
                val condition = d.currently["summary"]?.takeIf { it.isNotBlank() }
                    ?: conditionDisplay(icon).second
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    setShadowLayer(12f, 0f, 4f, Color.argb(120, 0, 0, 0))
                }
                textPaint.textSize = w * 0.17f
                textPaint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                val baseY = h - (h * 0.10f)
                canvas.drawText(tempText, w * 0.07f, baseY, textPaint)
                textPaint.textSize = w * 0.055f
                textPaint.typeface = android.graphics.Typeface.DEFAULT
                canvas.drawText(condition, w * 0.07f + 4f, baseY + w * 0.085f, textPaint)
                val today = d.daily.firstOrNull()
                val hl = today?.let {
                    val hi = it.tempHigh?.roundToInt()?.let { v -> "H $v°" } ?: "H —°"
                    val lo = it.tempLow?.roundToInt()?.let { v -> "L $v°" } ?: "L —°"
                    "$hi  $lo$tempUnit"
                }
                if (hl != null) {
                    textPaint.textSize = w * 0.045f
                    canvas.drawText(hl, w * 0.07f + 4f, baseY + w * 0.145f, textPaint)
                }
            }
        }
    }
}
