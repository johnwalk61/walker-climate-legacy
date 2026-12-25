package com.walker.walkerweather

import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.IOException
import java.io.StringReader
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** US National Weather Service + IMGW-PIB (Poland) providers, normalized to
 *  the same Pirate-shaped JSON as ExtraProviders. */
object NwsImgwProviders {

    private fun windStringMaxKph(s: String): Double? =
        Regex("""\d+(\.\d+)?""").findAll(s).mapNotNull { it.value.toDoubleOrNull() }.maxOrNull()

    private fun nwCond(text: String): String {
        val t = text.lowercase(Locale.US)
        return when {
            t.contains("thunder") -> "thunder"
            t.contains("sleet") || t.contains("freezing") || t.contains("wintry") || t.contains("ice") -> "sleet"
            t.contains("snow") || t.contains("flurries") || t.contains("blizzard") -> "snow"
            t.contains("heavy rain") -> "heavyrain"
            t.contains("drizzle") -> "drizzle"
            t.contains("rain") || t.contains("showers") -> "rain"
            t.contains("fog") || t.contains("haze") || t.contains("smoke") || t.contains("mist") -> "fog"
            t.contains("partly") -> "partly"
            t.contains("mostly cloudy") || t.contains("cloudy") || t.contains("overcast") -> "cloudy"
            t.contains("sunny") || t.contains("clear") || t.contains("fair") -> "clear"
            else -> "cloudy"
        }
    }

    fun nws(latStr: String, lonStr: String, units: String): String {
        val lat = latStr.toDoubleOrNull() ?: throw IOException("Bad latitude")
        val lon = lonStr.toDoubleOrNull() ?: throw IOException("Bad longitude")
        val c = ExtraProviders.Conv(units)
        val headers = mapOf("Accept" to "application/geo+json")
        val pointsUrl = "https://api.weather.gov/points/$latStr,$lonStr"
        val pointsText = try {
            Norm.httpGet(pointsUrl, headers)
        } catch (e: IOException) {
            throw IOException("NWS only covers the United States (points lookup failed: ${e.message})")
        }
        val props = JSONObject(pointsText).optJSONObject("properties") ?: throw IOException("NWS: no properties")
        val hourlyUrl = props.optString("forecastHourly").ifBlank { throw IOException("NWS: no hourly forecast URL") }
        val dailyUrl = props.optString("forecast")
        fun periodsFrom(url: String): JSONArray {
            val root = JSONObject(Norm.httpGet(url, headers))
            return root.optJSONObject("properties")?.optJSONArray("periods") ?: JSONArray()
        }
        val hourlyPeriods = periodsFrom("$hourlyUrl?units=si")
        val b = NormBuilder(lat, lon)
        fun periodEpoch(p: JSONObject): Long =
            runCatching { OffsetDateTime.parse(p.optString("startTime")).toEpochSecond() }
                .getOrElse { Norm.parseInstant(p.optString("startTime")) }
        fun periodTempC(p: JSONObject): Double? = p.d("temperature")
        fun periodHumidity01(p: JSONObject): Double? =
            p.optJSONObject("relativeHumidity")?.d("value")?.let { it / 100.0 }
        fun periodWindKph(p: JSONObject): Double? = windStringMaxKph(p.optString("windSpeed"))
        fun periodPop01(p: JSONObject): Double? =
            p.optJSONObject("probabilityOfPrecipitation")?.d("value")?.let { it / 100.0 }
        fun periodIcon(p: JSONObject): String =
            Norm.iconFor(nwCond(p.optString("shortForecast")), p.optBoolean("isDaytime", true))

        hourlyPeriods.optJSONObject(0)?.let { p ->
            val tempC = periodTempC(p)
            val rh = p.optJSONObject("relativeHumidity")?.d("value")
            val windKph = periodWindKph(p)
            b.curS("summary", p.optString("shortForecast").ifBlank { Norm.labelFor(nwCond(p.optString("shortForecast"))) })
            b.curS("icon", periodIcon(p))
            b.cur("temperature", tempC?.let { c.temp(it) })
            // Australian apparent temperature (NWS has no feels-like field).
            if (tempC != null && rh != null && windKph != null) {
                val e = rh / 100.0 * 6.105 * exp(17.27 * tempC / (237.7 + tempC))
                val apparentC = tempC + 0.33 * e - 0.70 * (windKph / 3.6) - 4.0
                b.cur("apparentTemperature", c.temp(apparentC))
            }
            b.cur("humidity", periodHumidity01(p))
            b.cur("windSpeed", windKph?.let { c.windFromKph(it) })
            val first24 = (0 until minOf(hourlyPeriods.length(), 24)).mapNotNull { hourlyPeriods.optJSONObject(it)?.let { periodTempC(it) } }
            if (first24.isNotEmpty()) {
                b.cur("precipProbability", (0 until minOf(hourlyPeriods.length(), 12))
                    .mapNotNull { hourlyPeriods.optJSONObject(it)?.let { periodPop01(it) } }.maxOrNull())
            }
        }
        for (i in 0 until minOf(hourlyPeriods.length(), 48)) {
            val p = hourlyPeriods.optJSONObject(i) ?: continue
            val windKph = periodWindKph(p)
            b.hour(periodEpoch(p), periodIcon(p),
                temperature = periodTempC(p)?.let { c.temp(it) },
                precipProbability01 = periodPop01(p),
                windSpeed = windKph?.let { c.windFromKph(it) },
                summary = p.optString("shortForecast"),
                humidity01 = periodHumidity01(p))
        }
        // Daily from the day/night period forecast (grouped by local date).
        if (dailyUrl.isNotBlank()) {
            runCatching {
                val periods = periodsFrom("$dailyUrl?units=si")
                val byDate = linkedMapOf<String, MutableList<JSONObject>>()
                val dateOf = mutableMapOf<String, java.time.LocalDate>()
                for (i in 0 until periods.length()) {
                    val p = periods.optJSONObject(i) ?: continue
                    val odt = runCatching { OffsetDateTime.parse(p.optString("startTime")) }.getOrNull() ?: continue
                    val date = odt.toLocalDate()
                    byDate.getOrPut(date.toString()) { mutableListOf() }.add(p)
                    dateOf[date.toString()] = date
                }
                for ((_, plist) in byDate) {
                    val date = dateOf[plist.first().let {
                        runCatching { OffsetDateTime.parse(it.optString("startTime")).toLocalDate() }.getOrNull()
                    }?.toString()] ?: continue
                    val dayP = plist.firstOrNull { it.optBoolean("isDaytime", false) }
                    val nightP = plist.firstOrNull { !it.optBoolean("isDaytime", true) }
                    val temps = plist.mapNotNull { periodTempC(it) }
                    val highC = dayP?.let { periodTempC(it) } ?: temps.maxOrNull()
                    val lowC = nightP?.let { periodTempC(it) } ?: temps.minOrNull()
                    val rep = dayP ?: plist.first()
                    val pop = plist.mapNotNull { periodPop01(it) }.maxOrNull()
                    val wind = plist.mapNotNull { periodWindKph(it) }.maxOrNull()
                    b.day(date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond(), periodIcon(rep),
                        tempHigh = highC?.let { c.temp(it) },
                        tempLow = lowC?.let { c.temp(it) },
                        precipProbability01 = pop,
                        windSpeed = wind?.let { c.windFromKph(it) },
                        summary = rep.optString("shortForecast"))
                }
            }
        }
        runCatching {
            val text = Norm.httpGet("https://api.weather.gov/alerts/active?point=$latStr,$lonStr", headers)
            val feats = JSONObject(text).optJSONArray("features") ?: JSONArray()
            for (i in 0 until feats.length()) {
                val p = feats.optJSONObject(i)?.optJSONObject("properties") ?: continue
                b.alert(p.optString("headline").ifBlank { p.optString("event") },
                    p.optString("severity").lowercase(Locale.US).ifBlank { "warning" },
                    Norm.parseInstant(p.optString("effective")),
                    Norm.parseInstant(p.optString("expires")),
                    p.optString("description"),
                    p.optString("areaDesc"))
            }
        }
        return b.build()
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 6371.0 * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun imgwFresh(obj: JSONObject, field: String): Double? {
        val raw = obj.opt(field)?.toString()?.toDoubleOrNull() ?: return null
        val tsText = obj.optString("${field}_data")
        if (tsText.isBlank()) return null
        val ts = runCatching {
            LocalDateTime.parse(tsText, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                .atZone(ZoneId.of("UTC")).toEpochSecond()
        }.getOrNull() ?: return null
        val ageSec = System.currentTimeMillis() / 1000 - ts
        return if (ageSec in 0..(2 * 3600)) raw else null
    }

    fun imgw(lat: Double, lon: Double, units: String): String {
        if (lat !in 48.9..55.0 || lon !in 14.0..24.3) {
            throw IOException("IMGW-PIB only covers Poland — pick another source for this location")
        }
        val c = ExtraProviders.Conv(units)
        val baseRaw = WeatherApi.fetchRaw("", "%.5f".format(Locale.US, lat), "%.5f".format(Locale.US, lon), units, "openmeteo", "", "")
        val base = WeatherApi.parse(baseRaw, units)
        val b = NormBuilder(lat, lon)
        // Copy base current/hourly/daily (already display-unit values).
        base.currently.forEach { (k, v) -> v.toDoubleOrNull()?.let { b.cur(k, it) } ?: b.curS(k, v) }
        base.hourly.forEach { h ->
            b.hour(h.epoch, h.icon, h.temperature, h.precipProbability, h.windSpeed, h.summary,
                h.apparentTemperature, h.dewPoint, h.humidity, h.uvIndex, h.precipIntensity,
                h.precipAccumulation, h.windGust, h.cloudCover, h.pressure)
        }
        base.daily.forEach { d ->
            b.day(d.epoch, d.icon, d.tempHigh, d.tempLow, d.precipProbability, d.windSpeed,
                d.sunriseEpoch, d.sunsetEpoch, d.apparentHigh, d.apparentLow, d.precipAccumulation,
                d.windGust, d.uvIndex, d.humidity)
        }
        // Station measurement overlay.
        runCatching {
            val stations = JSONArray(Norm.httpGet("https://danepubliczne.imgw.pl/api/data/meteo"))
            val userElev = runCatching {
                val elevRoot = JSONObject(Norm.httpGet("https://api.open-meteo.com/v1/elevation?latitude=%.2f&longitude=%.2f".format(Locale.US, lat, lon)))
                elevRoot.optJSONArray("elevation")?.optDouble(0)
            }.getOrNull() ?: 0.0
            data class Cand(val code: String, val score: Double)
            val cands = mutableListOf<Cand>()
            for (i in 0 until stations.length()) {
                val s = stations.optJSONObject(i) ?: continue
                val tempRaw = s.opt("temperatura_powietrza") ?: continue
                if (s.isNull("temperatura_powietrza")) continue
                tempRaw.toString().toDoubleOrNull() ?: continue
                val slat = s.optString("lat").toDoubleOrNull() ?: continue
                val slon = s.optString("lon").toDoubleOrNull() ?: continue
                val selev = s.optString("wysokosc_npm").toDoubleOrNull() ?: userElev
                val score = haversineKm(lat, lon, slat, slon) + kotlin.math.abs(selev - userElev) / 10.0
                if (score <= 75.0) cands += Cand(s.optString("kod_stacji"), score)
            }
            cands.sortBy { it.score }
            val baseTempDisp = base.currently["temperature"]?.toDoubleOrNull()
            val baseApparentDisp = base.currently["apparentTemperature"]?.toDoubleOrNull()
            var overlaid = false
            for (cand in cands.take(3)) {
                if (overlaid) break
                val detail = runCatching {
                    JSONArray(Norm.httpGet("https://danepubliczne.imgw.pl/api/data/meteo/id/${cand.code}")).optJSONObject(0)
                }.getOrNull() ?: continue
                val measuredC = imgwFresh(detail, "temperatura_powietrza") ?: continue
                b.cur("temperature", c.temp(measuredC))
                if (baseTempDisp != null && baseApparentDisp != null) {
                    val baseC = if (units == "us") (baseTempDisp - 32.0) * 5.0 / 9.0 else baseTempDisp
                    val deltaC = measuredC - baseC
                    val deltaDisp = if (units == "us") deltaC * 9.0 / 5.0 else deltaC
                    b.cur("apparentTemperature", baseApparentDisp + deltaDisp)
                }
                imgwFresh(detail, "wilgotnosc_wzgledna")?.let { b.cur("humidity", it / 100.0) }
                imgwFresh(detail, "wiatr_srednia_predkosc")?.let { b.cur("windSpeed", c.windFromKph(it * 3.6)) }
                imgwFresh(detail, "wiatr_predkosc_maksymalna")?.let { b.cur("windGust", c.windFromKph(it * 3.6)) }
                imgwFresh(detail, "wiatr_kierunek")?.let { b.cur("windBearing", it) }
                overlaid = true
            }
        }
        // Official warnings for the user's county (TERYT prefix via Nominatim).
        runCatching {
            val warnings = JSONArray(Norm.httpGet("https://danepubliczne.imgw.pl/api/data/warningsmeteo"))
            val terc = runCatching {
                val rev = JSONObject(Norm.httpGet(
                    "https://nominatim.openstreetmap.org/reverse?lat=%.2f&lon=%.2f&format=jsonv2&zoom=8&extratags=1"
                        .format(Locale.US, lat, lon)))
                rev.optJSONObject("extratags")?.optString("teryt:terc")?.take(4)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (terc != null) {
                val warsaw = ZoneId.of("Europe/Warsaw")
                val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                fun parseWarsaw(s: String): Long =
                    runCatching { LocalDateTime.parse(s, fmt).atZone(warsaw).toEpochSecond() }.getOrDefault(0L)
                for (i in 0 until warnings.length()) {
                    val w = warnings.optJSONObject(i) ?: continue
                    val teryt = w.optJSONArray("teryt") ?: continue
                    val codes = (0 until teryt.length()).map { teryt.optString(it) }
                    if (!codes.contains(terc)) continue
                    val level = w.optString("stopien")
                    val severity = when (level) {
                        "1" -> "moderate"; "2" -> "severe"; "3" -> "extreme"; else -> "warning"
                    }
                    val title = if (level.isNotBlank()) "${w.optString("nazwa_zdarzenia")}, stopień $level"
                                else w.optString("nazwa_zdarzenia")
                    b.alert(title, severity,
                        parseWarsaw(w.optString("obowiazuje_od")),
                        parseWarsaw(w.optString("obowiazuje_do")),
                        w.optString("tresc"))
                }
            }
        }
        return b.build()
    }
}

/** FOSS Public Alert Server (alerts.kde.org) CAP alerts for sources without
 *  their own warnings. Two-step: area lookup by bounding box, then CAP XML
 *  per alert id, filtered to Actual/Alert-or-Update meteorological messages
 *  whose area contains the point, superseded updates dropped. Attribution:
 *  the issuing office (senderName) is kept in the alert areas. */
object PublicAlerts {

    private data class CapInfo(
        val language: String, val event: String, val headline: String, val description: String,
        val instruction: String, val severity: String, val onset: String, val effective: String,
        val expires: String, val senderName: String, val categories: List<String>,
        val urgency: String, val responseTypes: List<String>, val areaDesc: String,
        val polygons: List<List<Pair<Double, Double>>>, val circles: List<Triple<Double, Double, Double>>
    )

    private data class CapMsg(val identifier: String, val references: Set<String>, val infos: List<CapInfo>)

    private fun children(el: Element, local: String): List<Element> {
        val out = mutableListOf<Element>()
        val nodes = el.childNodes
        for (i in 0 until nodes.length) {
            val n: Node = nodes.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && (n as? Element)?.localName == local) out += n
        }
        return out
    }

    private fun childText(el: Element, local: String): String =
        children(el, local).firstOrNull()?.textContent?.trim() ?: ""

    private fun pointInPolygon(lat: Double, lon: Double, poly: List<Pair<Double, Double>>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val (yi, xi) = poly[i]
            val (yj, xj) = poly[j]
            val intersect = (yi > lat) != (yj > lat) &&
                lon < (xj - xi) * (lat - yi) / (yj - yi) + xi
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    private fun parseCap(xml: String): CapMsg? {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = runCatching {
            factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(xml)))
        }.getOrNull() ?: return null
        val rootEl = doc.documentElement ?: return null
        if (rootEl.localName != "alert") return null
        val identifier = childText(rootEl, "identifier")
        if (childText(rootEl, "status") != "Actual") return null
        val msgType = childText(rootEl, "msgType")
        if (msgType != "Alert" && msgType != "Update") return null
        val refs = mutableSetOf<String>()
        childText(rootEl, "references").split(",").forEach { part ->
            val bits = part.trim().split(" ").map { it.trim() }.filter { it.isNotBlank() }
            if (bits.size >= 2) refs += bits[1]
        }
        val infos = mutableListOf<CapInfo>()
        for (infoEl in children(rootEl, "info")) {
            val polygons = mutableListOf<List<Pair<Double, Double>>>()
            val circles = mutableListOf<Triple<Double, Double, Double>>()
            var areaDesc = ""
            for (areaEl in children(infoEl, "area")) {
                if (areaDesc.isBlank()) areaDesc = childText(areaEl, "areaDesc")
                childText(areaEl, "polygon").takeIf { it.isNotBlank() }?.let { text ->
                    val pts = text.trim().split(Regex("\\s+")).mapNotNull { pair ->
                        val xy = pair.split(",")
                        if (xy.size == 2) {
                            val la = xy[0].toDoubleOrNull(); val lo = xy[1].toDoubleOrNull()
                            if (la != null && lo != null) la to lo else null
                        } else null
                    }
                    if (pts.size >= 3) polygons += pts
                }
                childText(areaEl, "circle").takeIf { it.isNotBlank() }?.let { text ->
                    val bits = text.trim().split(Regex("\\s+"))
                    if (bits.size == 2) {
                        val xy = bits[0].split(",")
                        val la = xy.getOrNull(0)?.toDoubleOrNull(); val lo = xy.getOrNull(1)?.toDoubleOrNull()
                        val r = bits[1].toDoubleOrNull()
                        if (la != null && lo != null && r != null) circles += Triple(la, lo, r)
                    }
                }
            }
            infos += CapInfo(
                language = childText(infoEl, "language").ifBlank { "en-US" },
                event = childText(infoEl, "event"),
                headline = childText(infoEl, "headline"),
                description = childText(infoEl, "description"),
                instruction = childText(infoEl, "instruction"),
                severity = childText(infoEl, "severity"),
                onset = childText(infoEl, "onset"),
                effective = childText(infoEl, "effective"),
                expires = childText(infoEl, "expires"),
                senderName = childText(infoEl, "senderName"),
                categories = children(infoEl, "category").map { it.textContent.trim() },
                urgency = childText(infoEl, "urgency"),
                responseTypes = children(infoEl, "responseType").map { it.textContent.trim() },
                areaDesc = areaDesc,
                polygons = polygons,
                circles = circles
            )
        }
        if (infos.isEmpty()) return null
        return CapMsg(identifier, refs, infos)
    }

    private fun infoContainsPoint(info: CapInfo, lat: Double, lon: Double): Boolean {
        if (info.polygons.isEmpty() && info.circles.isEmpty()) return true
        if (info.polygons.any { pointInPolygon(lat, lon, it) }) return true
        return info.circles.any { (clat, clon, radiusKm) ->
            val dLatKm = (lat - clat) * 111.2
            val dLonKm = (lon - clon) * 111.2 * cos(Math.toRadians(lat))
            sqrt(dLatKm * dLatKm + dLonKm * dLonKm) <= radiusKm
        }
    }

    fun fetch(lat: Double, lon: Double): List<WeatherAlert> {
        fun f(v: Double): String = "%.2f".format(Locale.US, v)
        val minLat = f((lat - 0.01).coerceIn(-90.0, 89.98))
        val maxLat = f((lat + 0.01).coerceIn(-90.0, 89.98))
        val minLon = f((lon - 0.01).coerceIn(-180.0, 179.98))
        val maxLon = f((lon + 0.01).coerceIn(-180.0, 179.98))
        val idsText = Norm.httpGet("https://alerts.kde.org/alert/area?min_lat=$minLat&max_lat=$maxLat&min_lon=$minLon&max_lon=$maxLon")
        val idsArr = runCatching { JSONArray(idsText) }.getOrNull() ?: return emptyList()
        val ids = (0 until minOf(idsArr.length(), 40)).map { idsArr.optString(it) }.filter { it.isNotBlank() }
        if (ids.isEmpty()) return emptyList()
        val msgs = ids.mapNotNull { id ->
            runCatching { parseCap(Norm.httpGet("https://alerts.kde.org/alert/${Norm.enc(id)}")) }.getOrNull()
        }
        val referenced = msgs.flatMap { it.references }.toSet()
        val kept = msgs.filter { it.identifier !in referenced }
        val nowSec = System.currentTimeMillis() / 1000
        val wantedLang = Locale.getDefault().toLanguageTag().lowercase(Locale.US)
        val wantedShort = wantedLang.substringBefore('-')
        val out = mutableListOf<WeatherAlert>()
        for ((_, group) in kept.groupBy { it.identifier }) {
            val allInfos = group.flatMap { it.infos }
            val chosen = allInfos.firstOrNull { it.language.equals(wantedLang, ignoreCase = true) }
                ?: allInfos.filter { it.language.lowercase(Locale.US).startsWith(wantedShort) }.minByOrNull { it.language.length }
                ?: allInfos.filter { it.language.lowercase(Locale.US).startsWith("en") }.minByOrNull { it.language.length }
                ?: allInfos.firstOrNull()
                ?: continue
            if (!chosen.categories.contains("Met")) continue
            if (chosen.urgency.equals("Past", ignoreCase = true)) continue
            if (chosen.responseTypes.any { it.equals("AllClear", ignoreCase = true) }) continue
            if (chosen.event.isBlank()) continue
            val expires = Norm.parseInstant(chosen.expires)
            if (expires <= nowSec) continue
            if (!infoContainsPoint(chosen, lat, lon)) continue
            val start = Norm.parseInstant(chosen.onset.ifBlank { chosen.effective })
            val description = buildString {
                append(chosen.description)
                if (chosen.instruction.isNotBlank()) {
                    if (isNotEmpty()) append("\n\n")
                    append(chosen.instruction)
                }
            }
            val areas = chosen.areaDesc.ifBlank { chosen.senderName }
            out += WeatherAlert(
                title = chosen.headline.ifBlank { chosen.event },
                severity = chosen.severity.lowercase(Locale.US).ifBlank { "warning" },
                startEpoch = start,
                endEpoch = expires,
                description = description,
                areas = areas
            )
        }
        return out
    }
}
