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

    data class Answer(val text: String?, val error: String?)

    suspend fun ask(cfg: Config, prompt: String): String? = askDetailed(cfg, prompt).text

    /** Like [ask] but surfaces a user-facing reason when the provider fails
     *  (model unavailable/downloading, bad key/model, timeout…). */
    /** Rounds every decimal number in generated text to a whole number
     *  (temperatures, wind, percentages), leaving times (4:45) untouched.
     *  Nano happily invents decimals like 4.6°C / -2.15°C from integer
     *  inputs; the prompts also ask for integers, this is the safety net. */
    private fun roundDecimals(text: String): String =
        Regex("""(?<![\d.:])-?\d+\.\d+""").replace(text) { m ->
            m.value.toDoubleOrNull()?.let { kotlin.math.round(it).toInt().toString() } ?: m.value
        }

    private fun roundInt(v: Double?): String =
        v?.let { kotlin.math.round(it).toInt().toString() } ?: "?"

    suspend fun askDetailed(cfg: Config, prompt: String): Answer {
        if (!isUsable(cfg)) {
            return Answer(null, "No AI provider is configured. Pick one in Settings → AI.")
        }
        val answer = when (cfg.provider) {
            "ondevice" -> OnDeviceAi.generateDetailed(prompt).let { Answer(it.text, it.error) }
            "gemini" -> {
                val t = askGemini(cfg, prompt)
                Answer(t, if (t == null) "Gemini didn't answer — check the API key and model in Settings → AI." else null)
            }
            else -> {
                val t = askOpenAiCompatible(cfg, prompt)
                Answer(
                    t,
                    if (t == null) "${displayName(cfg.provider)} didn't answer — check the key, model and base URL in Settings → AI." else null
                )
            }
        }
        return Answer(answer.text?.let { roundDecimals(it) }, answer.error)
    }

    /** Prompt for a "rest of today" summary: current conditions plus the
     *  hourly outlook from now until tonight, sunset, and tomorrow's high. */
    fun restOfDayPrompt(data: WeatherData): String {
        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.Instant.now()
        val today = now.atZone(zone).toLocalDate()
        val nowSec = now.epochSecond
        val cur = data.currently
        val parts = mutableListOf<String>()
        parts += "Now: ${roundInt(cur["temperature"]?.toDoubleOrNull())}° (${cur["summary"] ?: cur["icon"] ?: ""}), feels like ${roundInt(cur["apparentTemperature"]?.toDoubleOrNull())}°"
        val remaining = data.hourly.filter { h ->
            h.epoch >= nowSec &&
                java.time.Instant.ofEpochSecond(h.epoch).atZone(zone).toLocalDate() == today
        }.take(18)
        if (remaining.isNotEmpty()) {
            val fmt = java.time.format.DateTimeFormatter.ofPattern("h a", java.util.Locale.getDefault())
            parts += "Rest of today: " + remaining.joinToString("; ") { h ->
                val t = java.time.Instant.ofEpochSecond(h.epoch).atZone(zone).format(fmt)
                "$t ${h.temperature?.let { kotlin.math.round(it).toInt().toString() + "°" } ?: "?°"}" +
                    (h.precipProbability?.let { p ->
                        " 💧" + (if (p <= 1.0) (p * 100).toInt() else p.toInt()) + "%"
                    } ?: "") +
                    (h.summary.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
            }
        }
        data.daily.firstOrNull()?.let { day ->
            if (day.sunsetEpoch > 0) {
                val st = java.time.Instant.ofEpochSecond(day.sunsetEpoch).atZone(zone)
                    .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.getDefault()))
                parts += "Sunset today: $st"
            }
            parts += "Today high ${roundInt(day.tempHigh)} low ${roundInt(day.tempLow)}"
        }
        data.daily.getOrNull(1)?.let { tom ->
            parts += "Tomorrow high ${roundInt(tom.tempHigh)} low ${roundInt(tom.tempLow)}"
        }
        return "You are a helpful weather assistant. Summarize the rest of today from now through tonight " +
            "(conditions, temperature trend, any rain and when, wind, sunset) in 2-4 short friendly sentences, " +
            "with a brief practical tip if relevant. Use whole numbers only for every temperature, wind speed " +
            "and percentage (no decimals), and do not convert units — use the numbers exactly as given. " +
            "Forecast: ${parts.joinToString(". ")}"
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
        cur["temperature"]?.toDoubleOrNull()?.let {
            parts += "Now ${roundInt(it)} degrees, ${cur["summary"] ?: cur["icon"] ?: "clear-ish"}"
        }
        cur["apparentTemperature"]?.toDoubleOrNull()?.let { parts += "feels like ${roundInt(it)}" }
        cur["humidity"]?.toDoubleOrNull()?.let { parts += "humidity ${(it * 100).toInt()}%" }
        cur["windSpeed"]?.toDoubleOrNull()?.let { parts += "wind ${roundInt(it)}" }
        cur["uvIndex"]?.toDoubleOrNull()?.let { parts += "UV ${roundInt(it)}" }
        data.daily.firstOrNull()?.let { day ->
            parts += "Today high ${roundInt(day.tempHigh)} low ${roundInt(day.tempLow)}"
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
