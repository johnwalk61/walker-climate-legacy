package com.walker.walkerweather

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One SVG layer of a location scene (path data, alpha, fill rule). */
data class SceneLayer(val alpha: Float, val pathData: String, val evenOdd: Boolean = false)

/** A place landmark scene (Sameera-Overcast location scenes, MIT):
 *  wide silhouette layers (360x140) plus a landmark (64x64). */
data class PlaceScene(
    val id: String,
    val name: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
    val radiusKm: Double,
    val credit: String,
    val scene: List<SceneLayer>,
    val landmark: List<SceneLayer>
)

/** Minimal SVG path parser covering the shipped scenes (M/L/H/V/Q/C/Z,
 *  absolute and relative). Returns a Compose Path in scene coordinates. */
object SvgPathParser {
    fun parse(data: String): Path {
        val path = Path()
        val tokens = mutableListOf<Any>() // Char for commands, Double for numbers
        var i = 0
        while (i < data.length) {
            val ch = data[i]
            when {
                ch.isWhitespace() || ch == ',' -> i++
                ch.isLetter() -> {
                    tokens += ch
                    i++
                }
                else -> {
                    var j = i
                    if (data[j] == '-' || data[j] == '+') j++
                    var dot = false
                    while (j < data.length && (data[j].isDigit() || data[j] == '.')) {
                        if (data[j] == '.') {
                            if (dot) break
                            dot = true
                        }
                        j++
                    }
                    if (j == i) {
                        i++
                    } else {
                        data.substring(i, j).toDoubleOrNull()?.let { tokens += it }
                        i = j
                    }
                }
            }
        }
        var idx = 0
        var cmd = ' '
        var curX = 0.0; var curY = 0.0
        var startX = 0.0; var startY = 0.0
        var lastCx = 0.0; var lastCy = 0.0
        var lastQx = 0.0; var lastQy = 0.0
        var prevCmd = ' '
        fun num(): Double = if (idx < tokens.size && tokens[idx] is Double) tokens[idx++] as Double else 0.0
        fun hasNum(): Boolean = idx < tokens.size && tokens[idx] is Double
        while (idx < tokens.size) {
            val t = tokens[idx]
            if (t is Char) {
                cmd = t
                idx++
                if (cmd == 'Z' || cmd == 'z') {
                    path.close()
                    curX = startX; curY = startY
                    prevCmd = cmd
                    continue
                }
            }
            val rel = cmd.isLowerCase()
            when (cmd.uppercaseChar()) {
                'M' -> {
                    var x = num(); var y = num()
                    if (rel) { x += curX; y += curY }
                    path.moveTo(x.toFloat(), y.toFloat())
                    curX = x; curY = y; startX = x; startY = y
                    // Subsequent implicit pairs are lineto.
                    cmd = if (rel) 'l' else 'L'
                }
                'L' -> {
                    var x = num(); var y = num()
                    if (rel) { x += curX; y += curY }
                    path.lineTo(x.toFloat(), y.toFloat())
                    curX = x; curY = y
                }
                'H' -> {
                    var x = num()
                    if (rel) x += curX
                    path.lineTo(x.toFloat(), curY.toFloat())
                    curX = x
                }
                'V' -> {
                    var y = num()
                    if (rel) y += curY
                    path.lineTo(curX.toFloat(), y.toFloat())
                    curY = y
                }
                'C' -> {
                    var x1 = num(); var y1 = num(); var x2 = num(); var y2 = num(); var x = num(); var y = num()
                    if (rel) { x1 += curX; y1 += curY; x2 += curX; y2 += curY; x += curX; y += curY }
                    path.cubicTo(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), x.toFloat(), y.toFloat())
                    lastCx = x2; lastCy = y2
                    curX = x; curY = y
                }
                'S' -> {
                    var x2 = num(); var y2 = num(); var x = num(); var y = num()
                    if (rel) { x2 += curX; y2 += curY; x += curX; y += curY }
                    val x1 = if (prevCmd == 'C' || prevCmd == 'S') 2 * curX - lastCx else curX
                    val y1 = if (prevCmd == 'C' || prevCmd == 'S') 2 * curY - lastCy else curY
                    path.cubicTo(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), x.toFloat(), y.toFloat())
                    lastCx = x2; lastCy = y2
                    curX = x; curY = y
                }
                'Q' -> {
                    var x1 = num(); var y1 = num(); var x = num(); var y = num()
                    if (rel) { x1 += curX; y1 += curY; x += curX; y += curY }
                    path.quadraticTo(x1.toFloat(), y1.toFloat(), x.toFloat(), y.toFloat())
                    lastQx = x1; lastQy = y1
                    curX = x; curY = y
                }
                'T' -> {
                    var x = num(); var y = num()
                    if (rel) { x += curX; y += curY }
                    val x1 = if (prevCmd == 'Q' || prevCmd == 'T') 2 * curX - lastQx else curX
                    val y1 = if (prevCmd == 'Q' || prevCmd == 'T') 2 * curY - lastQy else curY
                    path.quadraticTo(x1.toFloat(), y1.toFloat(), x.toFloat(), y.toFloat())
                    lastQx = x1; lastQy = y1
                    curX = x; curY = y
                }
                else -> {
                    // Unknown command: skip a number to avoid stalling.
                    if (hasNum()) num()
                }
            }
            prevCmd = cmd
        }
        return path
    }
}

/** Location-scene catalogue: bundled scenes.json (from Overcast, MIT) plus
 *  a daily-checked remote copy at sameerasw.com/overcast/scenes.json.
 *  Everyone downloads the same whole catalogue and matching happens on
 *  device, so requests never hint at the user's location. */
object SceneCatalog {
    private const val PREFS = "walker_weather_scenes"
    private const val REMOTE_URL = "https://sameerasw.com/overcast/scenes.json"
    private const val CHECK_INTERVAL_MS = 24 * 3600_000L

    @Volatile private var cache: List<PlaceScene>? = null

    private fun parseAll(root: JSONObject): List<PlaceScene> {
        val arr = root.optJSONArray("scenes") ?: return emptyList()
        val out = mutableListOf<PlaceScene>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            fun layers(key: String): List<SceneLayer> {
                val la = o.optJSONArray(key) ?: return emptyList()
                return (0 until la.length()).mapNotNull { j ->
                    val l = la.optJSONObject(j) ?: return@mapNotNull null
                    val d = l.optString("path")
                    if (d.isBlank()) null else SceneLayer(
                        alpha = l.optDouble("alpha", 1.0).toFloat(),
                        pathData = d,
                        evenOdd = l.optBoolean("evenOdd", false)
                    )
                }
            }
            out += PlaceScene(
                id = o.optString("id"),
                name = o.optString("name"),
                country = o.optString("country"),
                latitude = o.optDouble("latitude"),
                longitude = o.optDouble("longitude"),
                radiusKm = o.optDouble("radiusKm", 25.0),
                credit = o.optString("credit"),
                scene = layers("scene"),
                landmark = layers("landmark")
            )
        }
        return out
    }

    private fun revisionOf(file: File): Int =
        runCatching { JSONObject(file.readText()).optInt("revision", -1) }.getOrDefault(-1)

    /** Bundled catalogue, or the newer downloaded copy when present. */
    fun load(context: Context): List<PlaceScene> {
        cache?.let { return it }
        val app = context.applicationContext
        val downloaded = File(app.filesDir, "scenes_remote.json")
        val bundledRev = runCatching {
            JSONObject(app.assets.open("scenes.json").bufferedReader().use { it.readText() }).optInt("revision", -1)
        }.getOrDefault(-1)
        val useDownloaded = downloaded.exists() && revisionOf(downloaded) > bundledRev
        val scenes = runCatching {
            val text = if (useDownloaded) downloaded.readText()
                       else app.assets.open("scenes.json").bufferedReader().use { it.readText() }
            parseAll(JSONObject(text))
        }.getOrDefault(emptyList())
        cache = scenes
        return scenes
    }

    /** Daily catalogue check (call on an IO thread). */
    fun refreshRemote(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong("last_check", 0L)
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) return
        prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
        runCatching {
            val conn = (URL(REMOTE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val rev = JSONObject(text).optInt("revision", -1)
            if (rev < 0) return
            val file = File(app.filesDir, "scenes_remote.json")
            val existingRev = if (file.exists()) revisionOf(file) else -1
            if (rev > existingRev) {
                file.writeText(text)
                cache = null
            }
        }
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 6371.0 * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Scene for a place, honouring the user's override setting
     *  ("auto" = nearest within radius, "none" = generic, else a scene id). */
    fun sceneFor(context: Context, lat: Double, lon: Double): PlaceScene? {
        val scenes = load(context)
        if (scenes.isEmpty()) return null
        val override = context.getSharedPreferences("walker_weather_prefs", Context.MODE_PRIVATE)
            .getString("scene_override", "auto") ?: "auto"
        return when (override) {
            "none" -> null
            "auto" -> {
                var best: PlaceScene? = null
                var bestDist = Double.MAX_VALUE
                for (s in scenes) {
                    val d = haversineKm(lat, lon, s.latitude, s.longitude)
                    if (d <= s.radiusKm && d < bestDist) {
                        best = s
                        bestDist = d
                    }
                }
                best
            }
            else -> scenes.firstOrNull { it.id == override }
        }
    }
}

/** Parsed scene layers ready to draw (Compose paths in scene coordinates). */
object ScenePainter {
    fun parsedLayers(scene: PlaceScene): List<Triple<Path, Float, PathFillType>> =
        scene.scene.map { layer ->
            val p = SvgPathParser.parse(layer.pathData)
            if (layer.evenOdd) p.fillType = PathFillType.EvenOdd
            Triple(p, layer.alpha, p.fillType)
        }
}
