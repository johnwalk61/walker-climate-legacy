package com.walker.walkerweather

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Export/import of Walker Climate settings (plain prefs + provider keys and
 *  location from the encrypted store) as a single JSON file. */
object SettingsBackup {

    private val SECURE_KEYS = listOf(
        "api_key", "owm_key", "gemini_key", "latitude", "longitude", "units", "provider",
        "provider_key_tomorrow", "provider_key_visualcrossing", "provider_key_weatherapi",
        "provider_key_weatherchannel", "provider_key_yandex", "ai_provider", "ai_api_key",
        "ai_model", "ai_base_url"
    )

    private fun securePrefs(context: Context): SharedPreferences =
        EncryptedSharedPreferences.create(
            "walker_weather_secure",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

    private fun prefsToJson(prefs: SharedPreferences): JSONObject {
        val obj = JSONObject()
        prefs.all.forEach { (key, value) ->
            when (value) {
                is Boolean -> obj.put(key, value)
                is Int -> obj.put(key, value)
                is Long -> obj.put(key, value)
                is Float -> obj.put(key, value.toDouble())
                is String -> obj.put(key, value)
            }
        }
        return obj
    }

    private fun jsonToPrefs(obj: JSONObject, prefs: SharedPreferences) {
        val editor = prefs.edit().clear()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val v = obj.opt(key)) {
                is Boolean -> editor.putBoolean(key, v)
                is Int -> editor.putInt(key, v)
                is Long -> editor.putLong(key, v)
                is Double -> {
                    if (v % 1.0 == 0.0 && v >= Int.MIN_VALUE && v <= Int.MAX_VALUE) {
                        editor.putInt(key, v.toInt())
                    } else {
                        editor.putFloat(key, v.toFloat())
                    }
                }
                is String -> editor.putString(key, v)
                is JSONArray -> editor.putString(key, v.toString())
            }
        }
        editor.apply()
    }

    suspend fun exportTo(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject()
            root.put("format", "walker-climate-settings")
            root.put("version", 1)
            root.put(
                "walker_weather_prefs",
                prefsToJson(context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE))
            )
            root.put(
                "walker_weather_preferences",
                prefsToJson(context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE))
            )
            root.put(
                "auto_refresh",
                prefsToJson(context.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE))
            )
            val secure = securePrefs(context)
            val secureObj = JSONObject()
            SECURE_KEYS
                .forEach { key -> secure.getString(key, "")?.let { secureObj.put(key, it) } }
            root.put("secure", secureObj)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    suspend fun importFrom(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@runCatching false
            val root = JSONObject(text)
            if (root.optString("format") != "walker-climate-settings") return@runCatching false
            root.optJSONObject("walker_weather_prefs")?.let {
                jsonToPrefs(it, context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE))
            }
            root.optJSONObject("walker_weather_preferences")?.let {
                jsonToPrefs(it, context.getSharedPreferences("walker_weather_preferences", Context.MODE_PRIVATE))
            }
            root.optJSONObject("auto_refresh")?.let {
                jsonToPrefs(it, context.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE))
            }
            root.optJSONObject("secure")?.let { secureObj ->
                val editor = securePrefs(context).edit()
                SECURE_KEYS
                    .forEach { key ->
                        if (secureObj.has(key)) editor.putString(key, secureObj.optString(key))
                    }
                editor.apply()
            }
            true
        }.getOrDefault(false)
    }
}
