package live.forza.horizon.data

import java.time.OffsetDateTime
import kotlin.math.cos
import kotlin.math.hypot
import org.json.JSONArray
import org.json.JSONObject

enum class Level(val label: String, val color: Long) {
    Yellow("Yellow", 0xFFFFD23F), Orange("Orange", 0xFFFF8A1F), Red("Red", 0xFFFF4545)
}

/** An official warning of the Icelandic Met Office for one area. Times are in seconds. */
class Warning(
    val id: String, val level: Level, val event: String, val text: String, val area: String,
    val from: Double, val until: Double, val ring: List<Pair<Double, Double>>, private val source: JSONObject,
) {
    val title get() = "${level.label} warning: ${event.lowercase()}"

    /** "Until 18:00", or "17:00 to Thu 02:00" when it is still to come. */
    fun time(now: Double, offset: Int): String {
        fun day(t: Double) = Math.floorDiv((t + offset).toLong(), 86400L)
        fun at(t: Double, near: Double): String {
            // Midnight belongs to the day that ends.
            val name = if (day(t - 1) == day(near)) "" else listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")[Math.floorMod(day(t), 7L).toInt()] + " "
            return name + clock(t, offset)
        }
        return if (from <= now) "Until ${at(until, now)}" else "${at(from, now).replaceFirstChar(Char::uppercase)} to ${at(until, from)}"
    }

    /** Whether it holds at a place. The areas are drawn roughly along the coast, so 4 km outside still counts. */
    fun covers(spot: Spot): Boolean {
        val east = cos(Math.toRadians(spot.lat)) * 111.3
        val p = ring.map { (lon, lat) -> (lon - spot.lon) * east to (lat - spot.lat) * 111.3 }
        var inside = false
        for (i in p.indices) {
            val (ax, ay) = p[i]
            val (bx, by) = p[(i + 1) % p.size]
            if ((ay > 0) != (by > 0) && 0 < (bx - ax) * -ay / (by - ay) + ax) inside = !inside
            val dx = bx - ax
            val dy = by - ay
            val t = if (dx == 0.0 && dy == 0.0) 0.0 else (-(ax * dx + ay * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            if (hypot(ax + t * dx, ay + t * dy) < 4) return true
        }
        return inside
    }

    fun json(): JSONObject = source

    /** For the map. */
    fun shape(): JSONObject = JSONObject().put("id", id).put("level", level.ordinal + 1).put("from", from).put("until", until)
        .put("ring", JSONArray(ring.map { JSONArray(listOf(it.first, it.second)) }))

    companion object {
        /** Where the warnings of the Icelandic Met Office can apply. */
        fun near(spot: Spot) = spot.lat in 62.8..67.4 && spot.lon in -26.0..-12.0

        private fun JSONObject.list(key: String): List<JSONObject> = when (val v = opt(key)) {
            is JSONArray -> (0 until v.length()).map(v::getJSONObject)
            is JSONObject -> listOf(v)
            else -> emptyList()
        }

        /** Reads one message. It holds the same warning in Icelandic and English, with one or more areas. */
        fun parse(message: JSONObject): List<Warning> {
            val alert = message.getJSONObject("alert")
            if (alert.optString("msgType") == "Cancel" || alert.optString("status", "Actual") != "Actual") return emptyList()
            val all = alert.list("info")
            val info = all.firstOrNull { it.optString("language").startsWith("en") } ?: all.firstOrNull() ?: return emptyList()
            val color = info.list("parameter").firstOrNull { it.optString("valueName") == "Color" }?.optString("value")
            val level = Level.entries.firstOrNull { it.label.equals(color, true) } ?: when (info.optString("severity")) {
                "Extreme" -> Level.Red
                "Severe" -> Level.Orange
                "Moderate" -> Level.Yellow
                else -> return emptyList() // green
            }
            fun time(key: String) = OffsetDateTime.parse(info.getString(key)).toEpochSecond().toDouble()
            return info.list("area").flatMap { area ->
                val rings = when (val v = area.opt("polygon")) {
                    is JSONArray -> (0 until v.length()).map(v::getString)
                    is String -> listOf(v)
                    else -> emptyList()
                }
                rings.mapIndexed { i, ring ->
                    Warning(
                        "${alert.getString("identifier")} $i", level, info.optString("event").substringAfter(": ").ifEmpty { "Weather" },
                        info.optString("description"), area.optString("areaDesc"), time("onset"), time("expires"),
                        ring.trim().split(Regex("\\s+")).map { p -> p.split(',').let { it[1].toDouble() to it[0].toDouble() } }, message,
                    )
                }
            }
        }
    }
}
