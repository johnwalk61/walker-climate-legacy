package com.walker.walkerweather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Rendered weather share card (Sameera-Overcast-style share image):
 *  a portrait condition-gradient poster with place, big temperature,
 *  feels-like, H/L, rain outlook, alerts and the next hours. */
object ShareArt {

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

    private fun paint(size: Float, alpha: Int = 255, bold: Boolean = false): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = Color.argb(alpha, 255, 255, 255)
            typeface = if (bold) android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                       else android.graphics.Typeface.DEFAULT
        }

    fun weatherCard(data: WeatherData, placeName: String, units: String, providerName: String): Bitmap {
        val w = 1200
        val h = 1500
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val icon = data.currently["icon"] ?: ""
        val (top, bottom) = gradientColors(icon)
        val grad = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = grad })
        val tempUnit = if (units == "us") "°F" else "°C"
        val temp = data.currently["temperature"]?.toDoubleOrNull()
        val tempText = temp?.let { "${it.roundToInt()}°" } ?: "—"
        val (emoji, label) = conditionDisplay(icon)
        val summary = data.currently["summary"]?.takeIf { it.isNotBlank() } ?: label
        val today = data.daily.firstOrNull()

        var y = 120f
        canvas.drawText("🌤️ Walker Climate", 72f, y, paint(44f, alpha = 210, bold = true))
        y += 92f
        val place = placeName.ifBlank { "%.4f, %.4f".format(Locale.ROOT, data.latitude, data.longitude) }
        canvas.drawText(place.take(30), 72f, y, paint(64f, bold = true))
        y += 66f
        val dateText = Instant.ofEpochSecond(System.currentTimeMillis() / 1000).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEEE, MMM d · h:mm a", Locale.getDefault()))
        canvas.drawText(dateText, 72f, y, paint(40f, alpha = 200))
        y += 150f
        canvas.drawText(emoji, 72f, y, paint(150f))
        y += 330f
        val bigPaint = paint(340f, bold = true)
        canvas.drawText(tempText, 64f, y, bigPaint)
        canvas.drawText(tempUnit, 64f + bigPaint.measureText(tempText) + 24f, y, paint(120f))
        y += 96f
        canvas.drawText(summary.take(36), 72f, y, paint(56f, alpha = 235, bold = true))
        y += 72f
        val feels = data.currently["apparentTemperature"]?.toDoubleOrNull()
        val hl = today?.let { d ->
            val hi = d.tempHigh?.roundToInt()?.let { "H $it°" } ?: "H —°"
            val lo = d.tempLow?.roundToInt()?.let { "L $it°" } ?: "L —°"
            val pp = d.precipProbability?.let { p -> " · 💧${(if (p <= 1.0) p * 100 else p).roundToInt()}%" } ?: ""
            "$hi  $lo$pp"
        } ?: ""
        val sub = listOfNotNull(
            feels?.let { "Feels like ${it.roundToInt()}$tempUnit" },
            hl.takeIf { it.isNotBlank() }
        ).joinToString("   ·   ")
        if (sub.isNotBlank()) {
            canvas.drawText(sub.take(44), 72f, y, paint(46f, alpha = 220))
            y += 72f
        }
        // Next hours strip.
        val hours = data.hourly.drop(1).take(6)
        if (hours.isNotEmpty()) {
            y += 36f
            canvas.drawText("Next hours", 72f, y, paint(40f, alpha = 210, bold = true))
            y += 56f
            val slotW = (w - 144f) / hours.size
            hours.forEachIndexed { idx, hour ->
                val cx = 72f + idx * slotW
                val tText = Instant.ofEpochSecond(hour.epoch).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("h a", Locale.getDefault()))
                canvas.drawText(tText, cx, y, paint(34f, alpha = 200))
                val (hEmoji, _) = conditionDisplay(hour.icon)
                canvas.drawText(hEmoji, cx, y + 64f, paint(52f))
                canvas.drawText("${hour.temperature?.roundToInt() ?: "—"}°", cx, y + 124f, paint(44f, bold = true))
            }
            y += 170f
        }
        if (data.alerts.isNotEmpty()) {
            canvas.drawText("⚠️ ${data.alerts.size} weather alert(s) active", 72f, y + 40f, paint(42f, bold = true))
            y += 100f
        }
        val footerY = h - 84f
        canvas.drawText("Walker Climate · Data: $providerName", 72f, footerY, paint(34f, alpha = 170))
        return bmp
    }
}
