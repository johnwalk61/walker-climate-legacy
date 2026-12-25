package com.walker.walkerweather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** AI weather advice/ask over a selectable provider (Sameera-Overcast-style):
 *  off, on-device Gemini Nano (ML Kit, no key/leaves-device), Gemini
 *  (AI Studio), OpenRouter, OpenAI, or a custom OpenAI-compatible endpoint
 *  (base URL + model + optional key). Prompts send a compact forecast
 *  summary only. */
object AiWeather {

    data class Config(
        val provider: String,
        val apiKey: String = "",
        val model: String = "",
        val baseUrl: String = ""
    )

    fun defaultModel(provider: String): String = when (provider) {
        "gemini" -> "gemini-2.0-flash"
        "openai" -> "gpt-4o-mini"
        "openrouter" -> "google/gemini-2.5-flash-lite"
        else -> ""
    }

    fun defaultBaseUrl(provider: String): String = when (provider) {
        "openai" -> "https://api.openai.com/v1"
        "openrouter" -> "https://openrouter.ai/api/v1"
        else -> ""
    }

    fun displayName(provider: String): String = when (provider) {
        "ondevice" -> "On-device (Gemini Nano)"
        "gemini" -> "Gemini (AI Studio)"
        "openai" -> "OpenAI"
        "openrouter" -> "OpenRouter"
        "custom" -> "Custom (OpenAI-compatible)"
        else -> "Off"
    }

    fun isUsable(cfg: Config): Boolean = when (cfg.provider) {
        "off" -> false
        "ondevice" -> true
        "custom" -> cfg.baseUrl.isNotBlank()
        else -> cfg.apiKey.isNotBlank()
    }

    suspend fun ask(cfg: Config, prompt: String): String? {
        if (!isUsable(cfg)) return null
        return when (cfg.provider) {
            "ondevice" -> OnDeviceAi.generate(prompt)
            "gemini" -> askGemini(cfg, prompt)
            else -> askOpenAiCompatible(cfg, prompt)
        }
    }

    /** Legacy Gemini-only entry point (kept for compatibility). */
    suspend fun ask(apiKey: String, prompt: String): String? =
        ask(Config("gemini", apiKey), prompt)

    private suspend fun askGemini(cfg: Config, prompt: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val model = cfg.model.ifBlank { defaultModel("gemini") }
            val body = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", prompt) })
                        })
                    })
                })
                put("generationConfig", JSONObject().apply {
                    put("maxOutputTokens", 260)
                    put("temperature", 0.6)
                })
            }
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 25_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", cfg.apiKey)
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return@runCatching null
            val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            root.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                ?.optString("text")?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private suspend fun askOpenAiCompatible(cfg: Config, prompt: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val base = cfg.baseUrl.ifBlank { defaultBaseUrl(cfg.provider) }.trimEnd('/')
            if (base.isBlank()) return@runCatching null
            val model = cfg.model.ifBlank { defaultModel(cfg.provider) }
            if (model.isBlank()) return@runCatching null
            val body = JSONObject().apply {
                put("model", model)
                put("max_tokens", 260)
                put("temperature", 0.6)
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
            }
            val conn = (URL("$base/chat/completions")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 25_000
                setRequestProperty("Content-Type", "application/json")
                if (cfg.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return@runCatching null
            val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val choice = root.optJSONArray("choices")?.optJSONObject(0)
            choice?.optJSONObject("message")?.optString("content")?.trim()?.takeIf { it.isNotBlank() }
                ?: choice?.optString("text")?.trim()?.takeIf { it.isNotBlank() }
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
