package live.forza.horizon.data

import androidx.annotation.DrawableRes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import live.forza.horizon.R
import org.json.JSONArray
import org.json.JSONObject

/** What the sky shader draws. All values are 0..1, except rain and snow, which go to 1.3. */
data class Look(
    val cloud: Float = .3f, val rain: Float = 0f, val snow: Float = 0f,
    val fog: Float = 0f, val aurora: Float = 0f, val storm: Float = 0f,
)

enum class Sky(val label: String, val look: Look) {
    Clear("Clear", Look(.12f)),
    Cloudy("Cloudy", Look(.62f, fog = .05f)),
    Rain("Rain", Look(.86f, rain = 1f, fog = .22f)),
    Snow("Snow", Look(.92f, snow = 1f, fog = .14f)),
    Fog("Fog", Look(.92f, fog = 1f)),
    Thunder("Thunder", Look(.95f, rain = 1.3f, fog = .2f, storm = 1f)),
    Aurora("Aurora", Look(.10f, aurora = 1f));

    companion object {
        /** WMO weather codes, as Open-Meteo sends them. */
        fun of(code: Int): Sky = when (code) {
            0, 1 -> Clear
            2, 3 -> Cloudy
            45, 48 -> Fog
            in 71..77, 85, 86 -> Snow
            in 51..67, in 80..82 -> Rain
            in 95..99 -> Thunder
            else -> Cloudy
        }
    }
}

fun codeLabel(code: Int, night: Boolean): String = when (code) {
    0 -> if (night) "Clear" else "Sunny"
    1 -> if (night) "Mostly clear" else "Mostly sunny"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45 -> "Fog"
    48 -> "Freezing fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61 -> "Light rain"
    63 -> "Rain"
    65 -> "Heavy rain"
    66, 67 -> "Freezing rain"
    71 -> "Light snow"
    73 -> "Snow"
    75 -> "Heavy snow"
    77 -> "Snow grains"
    80, 81 -> "Rain showers"
    82 -> "Heavy showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorm"
    96, 99 -> "Thunderstorm with hail"
    else -> "Cloudy"
}

/** The picture for a WMO weather code. */
@DrawableRes
fun codeIcon(code: Int, night: Boolean): Int = when (code) {
    0, 1 -> if (night) R.drawable.w_moon else R.drawable.w_sun
    2 -> if (night) R.drawable.w_moon_cloud else R.drawable.w_sun_cloud
    45, 48 -> R.drawable.w_fog
    51, 53, 55 -> R.drawable.w_drizzle
    56, 57, 66, 67 -> R.drawable.w_sleet
    61, 63 -> R.drawable.w_rain
    65, 82 -> R.drawable.w_rain_heavy
    71, 73, 77 -> R.drawable.w_snow
    75 -> R.drawable.w_snow_heavy
    80, 81 -> if (night) R.drawable.w_showers_night else R.drawable.w_showers_day
    85, 86 -> if (night) R.drawable.w_snow_showers_night else R.drawable.w_snow_showers_day
    95 -> R.drawable.w_thunder
    96, 99 -> R.drawable.w_hail
    else -> R.drawable.w_cloud
}

/** Something worth knowing about the next hours. [from] may lie a little in the past. */
class Event(val text: String, val icon: Int, val from: Double)

/** A saved place. The first one, "here", follows the phone. */
data class Spot(val id: String, val name: String, val lat: Double, val lon: Double, val region: String = "",
    /** The scene that the user chose, the height above the sea and the people who live there. */
    val scene: String? = null, val high: Float = 0f, val people: Int = 0) {
    val isHere get() = id == HERE

    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("lat", lat).put("lon", lon).put("region", region)
        .put("scene", scene).put("high", high.toDouble()).put("people", people)

    companion object {
        const val HERE = "here"
        fun of(o: JSONObject) = Spot(o.getString("id"), o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), o.optString("region"),
            o.optString("scene").ifEmpty { null }, o.optDouble("high", 0.0).toFloat(), o.optInt("people"))
    }
}

class Hour(val time: Long, val temp: Float, val code: Int, val cloud: Float, val mm: Float, val uv: Float, val km: Float, val dew: Float, val hPa: Float, val gust: Float, val snow: Float,
    // Missing in a forecast that an older version saved.
    val wind: Float?, val from: Float?, val feels: Float?, val humidity: Float?, val aqi: Float?)
class Day(val start: Long, val name: String, val code: Int, val low: Float, val high: Float, val wind: Float, val mm: Float, val sunrise: Long, val sunset: Long) {
    val sky get() = Sky.of(code)
    /** False when the sun stays up or down all day. The source then gives midnight for both. */
    val turns get() = sunset - sunrise in 60..86340
}

/** "Today", "Tomorrow" or "Saturday". */
fun longName(time: Double, now: Double, offset: Int): String = when (val d = localDay(time, offset) - localDay(now, offset)) {
    0L -> "Today"
    1L -> "Tomorrow"
    else -> listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")[Math.floorMod(localDay(now, offset) + d + 4, 7L).toInt()]
}

/** How long ago, in the unit that fits. */
fun ago(minutes: Int): String = when {
    minutes < 1 -> "just now"
    minutes < 60 -> "$minutes min ago"
    minutes < 120 -> "1 hour ago"
    minutes < 48 * 60 -> "${minutes / 60} hours ago"
    else -> "${minutes / 1440} days ago"
}

/** "3 January" */
fun date(time: Double, offset: Int): String =
    java.time.LocalDate.ofEpochDay(localDay(time, offset)).let { "${it.dayOfMonth} ${it.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)}" }

private fun localDay(time: Double, offset: Int) = Math.floorDiv(time.toLong() + offset, 86400L)

class Weather(
    val offset: Int, val temp: Float, val feels: Float, val code: Int, val cloud: Float, val mm: Float,
    val humidity: Int, val pressure: Float, val wind: Float, val gust: Float, val windFrom: Float,
    val hours: List<Hour>, val days: List<Day>, val aqi: Int?, val kp: Float, val fetched: Long,
    /** Set when temperature, wind and the rest come from a station and not from the model. */
    val measured: Measured? = null,
    /** The hour that the values of now are from, when the forecast is old. */
    private val aged: Long = 0,
) {
    /**
     * An old forecast as it is at this moment: the days that are over are gone, and now is what it said for this
     * hour. Null when less than a day of it is left.
     */
    fun at(now: Double): Weather? {
        if (hours.last().time < now + 86400) return null
        val left = days.filter { it.start + 86400 > now }.ifEmpty { return null }
        val h = hour(now)
        val old = now - fetched / 1000.0 > 90 * 60
        if (left.size == days.size && (!old || aged == h.time)) return this
        val named = left.mapIndexed { i, d -> if (i > 0 || d.name == "Today") d else Day(d.start, "Today", d.code, d.low, d.high, d.wind, d.mm, d.sunrise, d.sunset) }
        return if (!old) Weather(offset, temp, feels, code, cloud, mm, humidity, pressure, wind, gust, windFrom, hours, named, aqi, kp, fetched, measured)
        else Weather(
            offset, h.temp, h.feels ?: h.temp, h.code, h.cloud, h.mm, h.humidity?.roundToInt() ?: humidity, h.hPa, h.wind ?: wind, h.gust,
            h.from ?: windFrom, hours, named, h.aqi?.roundToInt(), kp, fetched, null, h.time,
        )
    }

    fun hour(time: Double): Hour = hours[((time - hours[0].time) / 3600).roundToInt().coerceIn(0, hours.lastIndex)]

    fun day(time: Double): Day = days.lastOrNull { it.start <= time } ?: days.first()

    /** The hours of one day, from now on when it is today. */
    fun hoursOf(day: Day, now: Double): List<Hour> = hours.filter { it.time >= day.start && it.time < day.start + 86400 && it.time > now - 3600 }

    /** The most important thing to know about the next 12 hours, or null. */
    fun warning(now: Double): String? {
        val next = hours.filter { it.time > now - 3600 && it.time < now + 12 * 3600 }
        fun at(h: Hour) = if (h.time <= now) "now" else "from " + clock(h.time.toDouble(), offset)
        next.firstOrNull { Sky.of(it.code) == Sky.Thunder }?.let { return "Thunder ${at(it)}" }
        next.firstOrNull { it.gust >= Prefs.windLimit }?.let { h -> return "Strong wind ${at(h)}, gusts to ${windText(next.maxOf { it.gust })}" }
        next.firstOrNull { it.temp < 1 }?.let { return "Ice is possible ${at(it)}" }
        return null
    }

    /** The next thing that happens: a few words, a picture, and when it starts. Null when nothing does. */
    fun event(now: Double): Event? {
        val next = next(now)
        fun event(h: Hour, what: String, icon: Int) =
            Event("$what ${if (h.time <= now) "now" else "from ${clock(h.time.toDouble(), offset)}"}", icon, h.time.toDouble())
        next.firstOrNull { Sky.of(it.code) == Sky.Thunder }?.let { return event(it, "Thunder", R.drawable.n_cloud_lightning) }
        next.firstOrNull { it.gust >= Prefs.windLimit }?.let { return event(it, "Strong wind", R.drawable.n_wind) }
        next.firstOrNull(::wet)?.let {
            val icon = if (Sky.of(it.code) == Sky.Snow) R.drawable.n_snowflake else R.drawable.n_cloud_rain
            return Event(outlook(now).replace("for the next 12 hours", "all day"), icon, it.time.toDouble())
        }
        next.firstOrNull { it.temp < .5f }?.takeIf { temp >= 1 }?.let { return event(it, "Ice", R.drawable.n_snowflake) }
        return null
    }

    private fun next(now: Double) = hours.filter { it.time > now - 1800 && it.time < now + 12 * 3600 }
    private fun wet(h: Hour) = h.mm >= .1f && Sky.of(h.code) in listOf(Sky.Rain, Sky.Snow, Sky.Thunder)

    /** One line about rain and snow in the next 12 hours. */
    fun outlook(now: Double): String {
        val next = next(now)
        val first = next.firstOrNull(::wet) ?: return "Dry for the next 12 hours"
        val kind = if (Sky.of(first.code) == Sky.Snow) "Snow" else "Rain"
        if (first !== next.first()) return "$kind from ${clock(first.time.toDouble(), offset)}"
        val end = next.firstOrNull { !wet(it) } ?: return "$kind for the next 12 hours"
        return "$kind until ${clock(end.time.toDouble(), offset)}"
    }

    /** Hourly forecast, bent so that the curve starts at the temperature measured now. */
    fun tempAt(time: Double, now: Double): Float = bent(time, now, temp) { it.temp }
    fun feelsAt(time: Double, now: Double): Float = bent(time, now, feels) { it.feels ?: feels }
    fun windAt(time: Double, now: Double): Float = bent(time, now, wind) { it.wind ?: wind }.coerceAtLeast(0f)
    fun gustAt(time: Double, now: Double): Float = bent(time, now, gust) { it.gust }.coerceAtLeast(0f)

    private inline fun bent(time: Double, now: Double, current: Float, value: (Hour) -> Float): Float {
        val x = ((time - hours[0].time) / 3600).coerceIn(0.0, hours.lastIndex.toDouble())
        val i = x.toInt().coerceAtMost(hours.lastIndex - 1)
        val t = (x - i).toFloat()
        val base = value(hours[i]) + (value(hours[i + 1]) - value(hours[i])) * t
        val lead = (1 - abs(time - now) / 5400).coerceIn(0.0, 1.0).toFloat()
        val n = ((now - hours[0].time) / 3600).coerceIn(0.0, hours.lastIndex.toDouble())
        val j = n.toInt().coerceAtMost(hours.lastIndex - 1)
        val atNow = value(hours[j]) + (value(hours[j + 1]) - value(hours[j])) * (n - j).toFloat()
        return base + (current - atNow) * lead
    }

    fun look(spot: Spot, time: Double, now: Double): Look {
        val h = hour(time)
        val live = abs(time - now) < 1800
        val c = if (live) code else h.code
        val cover = (if (live) cloud else h.cloud) / 100
        val amount = if (live) mm * 4 else h.mm // the live value is a 15 minute sum
        val fall = (.45f + amount * .4f).coerceAtMost(1.2f)
        return when (Sky.of(c)) {
            Sky.Clear, Sky.Cloudy, Sky.Aurora -> Look(.02f + .92f * cover, aurora = aurora(spot) * (1 - cover).coerceIn(0f, 1f), fog = .03f * cover)
            Sky.Rain -> Look(.82f + .13f * cover, rain = fall, fog = .2f)
            Sky.Snow -> Look(.82f + .11f * cover, snow = fall.coerceAtMost(1f), fog = .14f)
            Sky.Fog -> Look(.92f, fog = 1f)
            Sky.Thunder -> Sky.Thunder.look
        }
    }

    /** How much of the mountain is white: snow on the ground here, and cold air higher up. */
    fun white(time: Double): Float {
        val h = hour(time)
        val cold = ((7 - h.temp) / 9).coerceIn(0f, 1f) * .62f
        return maxOf(cold, (h.snow / .10f).coerceIn(0f, 1f))
    }

    /** How strong the aurora can look here, from NOAA's Kp index and the magnetic latitude. */
    fun aurora(spot: Spot): Float {
        val r = PI / 180
        val m = asin(sin(spot.lat * r) * sin(80.7 * r) + cos(spot.lat * r) * cos(80.7 * r) * cos((spot.lon + 72.7) * r)) / r
        val edge = 66.5 - 2 * kp
        val near = ((abs(m) - edge + 4) / 5).coerceIn(0.0, 1.0)
        return (near * (.25 + .75 * (kp / 6).coerceIn(0f, 1f))).toFloat()
    }

    companion object {
        fun parse(forecast: String, air: String?, kp: Float, fetched: Long, measured: Measured? = null): Weather {
            val o = JSONObject(forecast)
            val c = o.getJSONObject("current")
            val h = o.getJSONObject("hourly")
            val d = o.getJSONObject("daily")
            val offset = o.getInt("utc_offset_seconds")
            fun JSONArray.f(i: Int, or: Float = 0f) = if (isNull(i)) or else getDouble(i).toFloat()
            fun JSONArray.orNull(i: Int) = if (isNull(i)) null else getDouble(i).toFloat()
            fun JSONObject.f(k: String, or: Float = 0f) = if (isNull(k)) or else getDouble(k).toFloat()
            val ht = h.getJSONArray("time")
            fun hv(k: String) = h.getJSONArray(k)
            val temps = hv("temperature_2m"); val codes = hv("weather_code"); val clouds = hv("cloud_cover")
            val mms = hv("precipitation"); val uvs = hv("uv_index"); val vis = hv("visibility")
            val gusts = h.optJSONArray("wind_gusts_10m")
            val winds = h.optJSONArray("wind_speed_10m")
            val froms = h.optJSONArray("wind_direction_10m")
            val feel = h.optJSONArray("apparent_temperature")
            val wets = h.optJSONArray("relative_humidity_2m")
            val clean = HashMap<Long, Float>()
            air?.let { a ->
                runCatching {
                    val x = JSONObject(a).getJSONObject("hourly")
                    val times = x.getJSONArray("time")
                    val values = x.getJSONArray("european_aqi")
                    for (i in 0 until times.length()) if (!values.isNull(i)) clean[times.getLong(i)] = values.getDouble(i).toFloat()
                }
            }
            val depth = h.optJSONArray("snow_depth")
            val dews = hv("dew_point_2m"); val hpas = hv("pressure_msl")
            // The last days can miss values, so the list stops at the first gap.
            val hours = (0 until ht.length()).takeWhile { !temps.isNull(it) }.map {
                Hour(
                    ht.getLong(it), temps.f(it), codes.optInt(it, 3), clouds.f(it), mms.f(it), uvs.f(it),
                    vis.f(it, 20000f) / 1000, dews.f(it), hpas.f(it, 1013f), gusts?.f(it) ?: 0f, depth?.f(it) ?: 0f,
                    winds?.orNull(it), froms?.orNull(it), feel?.orNull(it), wets?.orNull(it), clean[ht.getLong(it)],
                )
            }
            val dt = d.getJSONArray("time")
            fun dv(k: String) = d.getJSONArray(k)
            val hi = dv("temperature_2m_max"); val lo = dv("temperature_2m_min")
            val days = (0 until dt.length()).takeWhile { !hi.isNull(it) && !lo.isNull(it) }.map {
                val weekday = Math.floorMod(Math.floorDiv(dt.getLong(it) + offset + 3600, 86400L) + 4, 7L).toInt()
                Day(
                    dt.getLong(it),
                    if (it == 0) "Today" else listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")[weekday],
                    dv("weather_code").optInt(it, 3), lo.f(it), hi.f(it), dv("wind_speed_10m_max").f(it),
                    dv("precipitation_sum").f(it), dv("sunrise").optLong(it), dv("sunset").optLong(it),
                )
            }
            require(hours.size > 25 && days.isNotEmpty())
            val aqi = air?.let { runCatching { JSONObject(it).getJSONObject("current").getInt("european_aqi") }.getOrNull() }
            val model = Weather(
                offset, c.f("temperature_2m"), c.f("apparent_temperature"), c.optInt("weather_code", 3), c.f("cloud_cover"),
                c.f("precipitation"), c.f("relative_humidity_2m").roundToInt(), c.f("pressure_msl", 1013f),
                c.f("wind_speed_10m"), c.f("wind_gusts_10m"), c.f("wind_direction_10m"), hours, days, aqi, kp, fetched,
            )
            val m = measured ?: return model
            val humidity = m.humidity ?: model.humidity
            return Weather(
                offset, m.temp,
                // What the model says it feels like, moved by the difference in what was measured. That keeps the sun in it.
                model.feels + steadman(m.temp, humidity.toFloat(), m.wind) - steadman(model.temp, model.humidity.toFloat(), model.wind),
                model.code, model.cloud, model.mm, humidity, m.pressure ?: model.pressure, m.wind, m.gust, m.from ?: model.windFrom,
                hours, days, aqi, kp, fetched, m,
            )
        }
    }
}

/** Where the sun really is. */
object Sun {
    /** Sine of the sun's height, and the hour angle in radians (0 at noon, negative before). */
    private fun at(spot: Spot, time: Double): Pair<Double, Double> {
        val r = PI / 180
        val n = time / 86400 + 2440587.5 - 2451545.0
        val g = (357.529 + .98560028 * n) * r
        val l = (280.459 + .98564736 * n + 1.915 * sin(g) + .020 * sin(2 * g)) * r
        val e = 23.439 * r
        val dec = asin(sin(e) * sin(l))
        val ra = kotlin.math.atan2(cos(e) * sin(l), cos(l))
        val sidereal = (18.697374558 + 24.06570982441908 * n) * 15 * r + spot.lon * r
        var ha = (sidereal - ra) % (2 * PI)
        if (ha > PI) ha -= 2 * PI
        if (ha < -PI) ha += 2 * PI
        return (sin(spot.lat * r) * sin(dec) + cos(spot.lat * r) * cos(dec) * cos(ha)) to ha
    }

    /** For the shader: 0 at the horizon. Low sun is lifted a little so a winter noon is still day. */
    fun height(spot: Spot, time: Double): Float {
        val s = at(spot, time).first + .0145
        return (sign(s) * sqrt(abs(s)).pow(1.6) * .85).toFloat().coerceIn(-.5f, .75f)
    }

    fun x(spot: Spot, time: Double): Float = (.025 + (at(spot, time).second / 1.6).coerceIn(-1.4, 1.4) * .11).toFloat()
}

private val compass = listOf("north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest")
fun compassName(deg: Float): String = compass[(deg / 45).roundToInt().mod(8)]
fun compassShort(deg: Float): String = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(deg / 45).roundToInt().mod(8)]
