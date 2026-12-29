package live.forza.horizon.data

import androidx.compose.ui.graphics.vector.ImageVector
import live.forza.horizon.ui.Icons
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the sky draws for each kind of weather. */
enum class Sky(
    val label: String, val cloud: Float, val rain: Float, val snow: Float,
    val fog: Float, val aurora: Float, val storm: Float,
) {
    Clear("Clear", .12f, 0f, 0f, 0f, 0f, 0f),
    Cloudy("Cloudy", .62f, 0f, 0f, .05f, 0f, 0f),
    Rain("Rain", .86f, 1f, 0f, .22f, 0f, 0f),
    Snow("Snow", .60f, 0f, 1f, .12f, .35f, 0f),
    Fog("Fog", .60f, 0f, 0f, 1f, 0f, 0f),
    Thunder("Thunder", .95f, 1.3f, 0f, .20f, 0f, 1f),
    Aurora("Aurora", .10f, 0f, 0f, 0f, 1f, 0f);

    fun icon(night: Boolean): ImageVector = when (this) {
        Clear -> if (night) Icons.MoonStars else Icons.Sun
        Aurora -> Icons.MoonStars
        Cloudy -> if (night) Icons.CloudMoon else Icons.CloudSun
        Rain -> Icons.CloudRain
        Snow -> Icons.CloudSnow
        Fog -> Icons.CloudFog
        Thunder -> Icons.CloudLightning
    }
}

data class Day(val name: String, val sky: Sky, val low: Float, val high: Float, val wind: Int, val mm: Float)

data class Place(
    val name: String, val condition: String, val sky: Sky, val now: Float,
    val mid: Float, val swing: Float, val sunrise: Float, val sunset: Float, val sunMax: Float,
    val wind: Float, val gust: Float, val windFrom: Float, val days: List<Day>,
) {
    fun temp(hour: Float): Float =
        (mid + swing * cos((hour - 14) / 12 * PI) + sin(hour * 1.7 + 987) * .35).toFloat()

    /** Sun height for the shader: 0 at the horizon, negative at night. */
    fun sunHeight(hour: Float): Float {
        val h = wrap(hour)
        val day = sunset - sunrise
        return if (h > sunrise && h < sunset) (sin(PI * (h - sunrise) / day) * sunMax).toFloat()
        else (-sin(PI * wrap(h - sunset) / (24 - day)) * .5).toFloat()
    }

    fun sunX(hour: Float): Float =
        (((wrap(hour) - sunrise) / (sunset - sunrise)).coerceIn(-.2f, 1.2f) - .5f) * .24f + .09f

    companion object {
        fun wrap(h: Float): Float = ((h % 24) + 24) % 24
    }
}

fun degrees(t: Float): String {
    val r = t.roundToInt()
    return (if (r < 0) "\u2212" else "") + abs(r) + "°"
}

fun clock(hour: Float): String {
    val m = (Place.wrap(hour) * 60).roundToInt() % 1440
    return "%02d:%02d".format(m / 60, m % 60)
}

private val compass = listOf("north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest")
fun compassName(deg: Float): String = compass[(deg / 45).roundToInt().mod(8)]

/** Sample weather for the first test build. Live data replaces this in the next one. */
val SamplePlace = Place(
    name = "Njarðvík", condition = "Snow showers", sky = Sky.Snow, now = 19.4f,
    mid = -1.5f, swing = 1.6f, sunrise = 11.35f, sunset = 15.72f, sunMax = .12f,
    wind = 9f, gust = 16f, windFrom = 35f,
    days = listOf(
        Day("Today", Sky.Snow, -3f, 0f, 9, 2.4f), Day("Wed", Sky.Cloudy, -6f, -2f, 13, 0f),
        Day("Thu", Sky.Snow, -4f, 1f, 8, 4.1f), Day("Fri", Sky.Clear, -2f, 3f, 5, 0f),
        Day("Sat", Sky.Rain, -1f, 2f, 11, 6.8f), Day("Sun", Sky.Cloudy, -4f, 0f, 7, 0f),
        Day("Mon", Sky.Snow, -3f, 1f, 10, 3.2f),
    ),
)
