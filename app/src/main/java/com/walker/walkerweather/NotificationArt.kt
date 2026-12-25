package com.walker.walkerweather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.roundToInt

/** Rendered notification artwork (Sameera-Overcast-style preview images):
 *  a condition-gradient card with the big temperature, used as the
 *  BigPictureStyle image for day-preview / evening-summary / alert
 *  notifications instead of a plain text block. */
object NotificationArt {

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

    private fun textPaint(size: Float, alpha: Int = 255, bold: Boolean = false): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = Color.argb(alpha, 255, 255, 255)
            typeface = if (bold) android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                       else android.graphics.Typeface.DEFAULT
        }

    /** Weather card: gradient, condition emoji, big temp, H/L line. */
    fun weatherBitmap(data: WeatherData, units: String, day: DayEntry?): Bitmap {
        val bmp = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val icon = data.currently["icon"] ?: (day?.icon ?: "")
        val (top, bottom) = gradientColors(icon)
        val grad = LinearGradient(0f, 0f, 0f, 512f, top, bottom, Shader.TileMode.CLAMP)
        val bgPaint = Paint().apply { shader = grad }
        canvas.drawRect(0f, 0f, 1024f, 512f, bgPaint)
        val tempUnit = if (units == "us") "°F" else "°C"
        val temp = data.currently["temperature"]?.toDoubleOrNull()
        val tempText = temp?.let { "${it.roundToInt()}°" } ?: "—"
        val (emoji, _) = conditionDisplay(icon)
        canvas.drawText(emoji, 64f, 210f, textPaint(120f))
        canvas.drawText(tempText, 56f, 400f, textPaint(190f, bold = true))
        canvas.drawText(tempUnit, 56f + textPaint(190f, bold = true).measureText(tempText) + 16f, 400f, textPaint(80f))
        val summary = data.currently["summary"]?.takeIf { it.isNotBlank() }
            ?: conditionDisplay(icon).second
        canvas.drawText(summary.take(28), 64f, 462f, textPaint(44f, alpha = 220))
        val hl = day?.let { d ->
            val hi = d.tempHigh?.roundToInt()?.let { "H $it°" } ?: "H —°"
            val lo = d.tempLow?.roundToInt()?.let { "L $it°" } ?: "L —°"
            "$hi  $lo"
        }
        if (hl != null) {
            val p = textPaint(52f, alpha = 235, bold = true)
            canvas.drawText(hl, 1024f - 64f - p.measureText(hl), 400f, p)
        }
        return bmp
    }

    /** Alert card: dark red/amber gradient (by rank), warning glyph, title. */
    fun alertBitmap(title: String, severity: String?): Bitmap {
        val bmp = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val severe = severityRankForArt(severity) >= 3
        val (top, bottom) = if (severe) {
            Color.rgb(0x5C, 0x1A, 0x1A) to Color.rgb(0xB0, 0x30, 0x24)
        } else {
            Color.rgb(0x4A, 0x3A, 0x14) to Color.rgb(0x9C, 0x7A, 0x24)
        }
        val grad = LinearGradient(0f, 0f, 0f, 512f, top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1024f, 512f, Paint().apply { shader = grad })
        canvas.drawText("⚠️", 64f, 190f, textPaint(130f))
        canvas.drawText(title.take(34), 64f, 330f, textPaint(64f, bold = true))
        val sev = severity?.takeIf { it.isNotBlank() } ?: "Weather alert"
        canvas.drawText(sev.take(40), 64f, 412f, textPaint(46f, alpha = 220))
        return bmp
    }

    private fun severityRankForArt(severity: String?): Int = when {
        severity.isNullOrBlank() -> 2
        severity.contains("extreme", ignoreCase = true) -> 4
        severity.contains("severe", ignoreCase = true) || severity.contains("watch", ignoreCase = true) ||
            severity.contains("warning", ignoreCase = true) -> 3
        severity.contains("moderate", ignoreCase = true) -> 2
        else -> 1
    }
}
