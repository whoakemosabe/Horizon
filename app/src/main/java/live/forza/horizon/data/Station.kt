package live.forza.horizon.data

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import org.json.JSONArray
import org.json.JSONObject

/** What a real weather station read a few minutes ago. */
class Measured(
    val name: String, val time: Double, val temp: Float, val wind: Float, val gust: Float, val from: Float?,
    val humidity: Int?, val pressure: Float?,
) {
    fun json(): JSONObject = JSONObject().put("name", name).put("time", time).put("temp", temp.toDouble()).put("wind", wind.toDouble())
        .put("gust", gust.toDouble()).putOpt("from", from?.toDouble()).putOpt("humidity", humidity).putOpt("pressure", pressure?.toDouble())

    companion object {
        fun of(o: JSONObject): Measured {
            fun f(k: String) = if (o.has(k)) o.getDouble(k).toFloat() else null
            return Measured(o.getString("name"), o.getDouble("time"), f("temp")!!, f("wind")!!, f("gust")!!, f("from"), if (o.has("humidity")) o.getInt("humidity") else null, f("pressure"))
        }
    }
}

/** An automatic weather station in Iceland. */
class Station(val id: Int, val name: String, val lat: Double, val lon: Double, val height: Double) {
    /** How badly it stands for a place, in kilometers. 15 m up or down is as bad as one kilometer away. */
    fun off(spot: Spot, ground: Double): Double =
        hypot((lat - spot.lat) * 111.3, (lon - spot.lon) * 111.3 * cos(Math.toRadians(spot.lat))) + abs(height - ground) / 15

    companion object {
        fun list(json: String): List<Station> = JSONArray(json).let { a -> (0 until a.length()).map(a::getJSONObject) }.map {
            Station(it.getInt("station"), it.getString("name"), it.getDouble("lat"), it.getDouble("lon"), it.optDouble("ele", 0.0))
        }

        /** The best stations for a place, the best first. Farther than 25 km says little in this country. */
        fun near(all: List<Station>, spot: Spot, ground: Double) = all.map { it to it.off(spot, ground) }.filter { it.second < 25 }.sortedBy { it.second }.take(6).map { it.first }

        /** The reading of the best station that measures temperature and wind, and did so in the last 40 minutes. */
        fun read(json: String, best: List<Station>, now: Double): Measured? {
            val a = JSONArray(json)
            val rows = (0 until a.length()).map(a::getJSONObject).associateBy { it.getInt("station") }
            for (s in best) {
                val o = rows[s.id] ?: continue
                fun f(k: String) = if (o.isNull(k)) null else o.getDouble(k).toFloat()
                val time = runCatching { LocalDateTime.parse(o.getString("time")).toEpochSecond(ZoneOffset.UTC).toDouble() }.getOrNull() ?: continue
                if (now - time !in -600.0..2400.0) continue
                val t = f("t") ?: continue
                val wind = f("f") ?: continue
                return Measured(s.name, time, t, wind, maxOf(f("fg") ?: wind, wind), f("d"), f("rh")?.toInt()?.coerceIn(0, 100), f("p"))
            }
            return null
        }
    }
}

/** How warm it feels, by Steadman: humid air feels warmer, wind colder. */
fun steadman(temp: Float, humidity: Float, wind: Float): Float =
    temp + .33f * (humidity / 100 * 6.105f * exp(17.27f * temp / (237.7f + temp))) - .70f * wind - 4
