package live.forza.horizon.data

import org.json.JSONObject

/** The open sea nearest to a place, from Open-Meteo. */
class Sea(
    val height: Float, val from: Float?, val period: Float?, val water: Float?,
    /** How far away the point is that the numbers are for. */
    val km: Float, val fetched: Long, private val waves: Map<Long, Float>,
) {
    fun at(time: Long): Float? = waves[time]

    /** The height at this moment. Null when the forecast is over. */
    fun now(time: Double): Float? = if (time - fetched / 1000.0 < 90 * 60) height else waves[Math.round(time / 3600) * 3600]

    companion object {
        /** Null when there is no open sea here: inland, or deep in a fjord. */
        fun parse(json: String, spot: Spot, fetched: Long): Sea? {
            val o = JSONObject(json)
            val c = o.getJSONObject("current")
            fun f(k: String) = if (c.isNull(k)) null else c.getDouble(k).toFloat()
            val h = o.getJSONObject("hourly")
            val times = h.getJSONArray("time")
            val heights = h.getJSONArray("wave_height")
            val r = Math.PI / 180
            val km = kotlin.math.hypot(o.getDouble("latitude") - spot.lat, (o.getDouble("longitude") - spot.lon) * kotlin.math.cos(spot.lat * r)) * 111.2
            return Sea(
                f("wave_height") ?: return null, f("wave_direction"), f("wave_period"), f("sea_surface_temperature"), km.toFloat(), fetched,
                (0 until times.length()).filter { !heights.isNull(it) }.associate { times.getLong(it) to heights.getDouble(it).toFloat() },
            )
        }
    }
}

/** Waves are told in the unit that goes with the distance. */
val waveUnit get() = if (Prefs.distance == DistanceUnit.Km) "m" else "ft"
fun waveNumber(m: Float): String = "%.1f".format(if (Prefs.distance == DistanceUnit.Km) m else m * 3.28084f)
