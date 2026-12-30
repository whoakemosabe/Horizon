package live.forza.horizon.data

import org.json.JSONArray
import org.json.JSONObject

/** One hour of a night. [score] is 0 to 100: activity, clouds, moon and darkness together. */
class AuroraHour(val time: Double, val score: Int, val cloud: Int, val kp: Float, val spots: List<AuroraSpot>)

/** How good another place is in the same hour. */
class AuroraSpot(val name: String, val km: Float, val score: Int, val cloud: Int)

class AuroraNight(val hours: List<AuroraHour>, val from: Double, val until: Double) {
    /** The best hour that is not over. */
    fun best(now: Double): AuroraHour? = hours.filter { it.time + 3600 > now }.maxByOrNull { it.score }

    /** The hours around the best one that are almost as good: start and end. */
    fun window(now: Double): Pair<Double, Double>? {
        val left = hours.filter { it.time + 3600 > now }
        val top = left.indexOf(best(now) ?: return null)
        val good = maxOf(left[top].score * .75f, 15f)
        var a = top
        var b = top
        while (a > 0 && left[a - 1].score >= good) a--
        while (b < left.lastIndex && left[b + 1].score >= good) b++
        return left[a].time to left[b].time + 3600
    }
}

/** The aurora forecast of Ljós, for tonight and tomorrow night. It knows Iceland only. */
class Aurora(private val nights: List<AuroraNight>) {
    /** Tonight, which lasts until it gets light, and the night after. */
    fun nights(now: Double): List<AuroraNight> = nights.filter { it.until > now }

    companion object {
        fun chance(score: Int): String = when {
            score >= 80 -> "Very good chance"
            score >= 60 -> "Good chance"
            score >= 40 -> "Possible"
            score >= 20 -> "Unlikely"
            else -> "Not visible"
        }

        fun parse(json: String): Aurora {
            val o = JSONObject(json)
            fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
            val places = o.optJSONArray("spots")?.objects().orEmpty().associate { it.getString("id") to (it.getString("name") to it.getDouble("distanceKm").toFloat()) }
            fun night(n: JSONObject): AuroraNight? {
                if (n.isNull("darkFrom") || n.isNull("darkUntil")) return null
                val from = n.getLong("darkFrom") / 1000.0
                val until = n.getLong("darkUntil") / 1000.0
                val hours = n.getJSONArray("hours").objects().map { h ->
                    val near = h.optJSONArray("spots") ?: JSONArray()
                    AuroraHour(
                        h.getLong("time") / 1000.0, h.getInt("score"), h.optInt("cloud", -1), h.optDouble("kp", 0.0).toFloat(),
                        // [id, score, clouds, rank]
                        (0 until near.length()).map(near::getJSONArray).mapNotNull { a ->
                            places[a.getString(0)]?.takeIf { a.getString(0) != "home" }?.let { (name, km) -> AuroraSpot(name, km, a.getInt(1), a.getInt(2)) }
                        },
                    )
                }.filter { it.time >= from && it.time < until }
                return if (hours.isEmpty()) null else AuroraNight(hours, from, until)
            }
            return Aurora(listOfNotNull(night(o.getJSONObject("tonight")), night(o.getJSONObject("tomorrow"))))
        }
    }
}
