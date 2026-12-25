package com.walker.walkerweather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Optional Gemini-powered weather advice/ask (Sameera-Overcast-style AI card).
 *  Only active when the user saves a Gemini API key in Settings; prompts send
 *  a compact weather summary to Google's Gemini API. */
object AiWeather {

    suspend fun ask(apiKey: String, prompt: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", prompt) })
                        })
                    })
                })
                put("generationConfig", JSONObject().apply { put("maxOutputTokens", 260) })
            }
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("x-goog-api-key", apiKey)
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 25_000
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            root.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                ?.optString("text")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun contextSummary(data: WeatherData): String {
        val cur = data.currently
        val parts = mutableListOf<String>()
        cur["temperature"]?.let { parts += "Now $it degrees, ${cur["summary"] ?: cur["icon"] ?: "clear-ish"}" }
        cur["apparentTemperature"]?.let { parts += "feels like $it" }
        cur["humidity"]?.toDoubleOrNull()?.let { parts += "humidity ${(it * 100).toInt()}%" }
        cur["windSpeed"]?.let { parts += "wind $it" }
        cur["uvIndex"]?.let { parts += "UV $it" }
        data.daily.firstOrNull()?.let { day ->
            parts += "Today high ${day.tempHigh} low ${day.tempLow}"
        }
        data.hourly.drop(1).take(12).firstOrNull { (it.precipProbability ?: 0.0) >= 0.5 }?.let { entry ->
            val label = java.time.format.DateTimeFormatter.ofPattern("h a", java.util.Locale.getDefault())
                .withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.ofEpochSecond(entry.epoch))
            parts += "Rain likely around $label"
        }
        if (data.alerts.isNotEmpty()) {
            parts += "Active alerts: ${data.alerts.joinToString("; ") { it.title }}"
        }
        return parts.joinToString(", ")
    }
}
