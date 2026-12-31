package live.forza.horizon.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.reflect.KProperty

enum class TempUnit(val label: String) { C("°C"), F("°F") }
enum class WindUnit(val label: String, val per: Float) { Ms("m/s", 1f), Kmh("km/h", 3.6f), Mph("mph", 2.23694f), Knots("kn", 1.94384f) }
enum class RainUnit(val label: String) { Mm("mm"), Inch("in") }
enum class PressureUnit(val label: String) { HPa("hPa"), InHg("inHg") }
enum class DistanceUnit(val label: String) { Km("km"), Miles("mi") }

enum class Card(val title: String, val small: Boolean = false) {
    Hours("Next 24 hours"), Map("Rain map"), Days("7 days"), Aurora("Aurora"), Air("Air"), Wind("Wind", true), Sun("Sun", true), Moon("Moon", true),
    Humidity("Humidity", true), Pressure("Pressure", true), Feels("Feels like", true), Visibility("Visibility", true), Sea("Sea", true),
    Tips("Before you go out"),
}

/** What the 24-hour curve shows. */
enum class Curve(val label: String) { Temp("Temperature"), Rain("Rain"), Wind("Wind") }

/** Everything in Settings. Reading a value in the UI keeps it up to date; writing one saves it. */
object Prefs {
    private var disk: SharedPreferences? = null
    private val all = ArrayList<Saved<*>>()

    class Saved<T>(private val key: String, first: T, private val read: (String) -> T?, private val write: (T) -> String) {
        private var state by mutableStateOf(first)
        init { all += this }

        operator fun getValue(owner: Any?, p: KProperty<*>): T = state
        operator fun setValue(owner: Any?, p: KProperty<*>, value: T) {
            state = value
            disk?.edit()?.putString(key, write(value))?.apply()
        }

        fun load(from: SharedPreferences) {
            from.getString(key, null)?.let(read)?.let { state = it }
        }
    }

    private fun flag(key: String, first: Boolean) = Saved(key, first, String::toBooleanStrictOrNull, Boolean::toString)
    private fun number(key: String, first: Int) = Saved(key, first, String::toIntOrNull, Int::toString)
    private inline fun <reified E : Enum<E>> pick(key: String, first: E) =
        Saved(key, first, { s -> enumValues<E>().firstOrNull { it.name == s } }, { it.name })

    var temp by pick("s_temp", TempUnit.C)
    var wind by pick("s_wind", WindUnit.Ms)
    var rain by pick("s_rain", RainUnit.Mm)
    var pressure by pick("s_pressure", PressureUnit.HPa)
    var distance by pick("s_distance", DistanceUnit.Km)
    var clock24 by flag("s_clock24", true)

    var status by flag("s_status", true)
    var place by Saved("s_place", Spot.HERE, { it }, { it })
    /** Look up the location in the background too, so that the notification moves along. */
    var follow by flag("s_follow", false)
    var minutes by number("s_minutes", 30)

    /** The summary once a day. Off until it is asked for. */
    var brief by flag("s_brief", false)
    var briefAt by number("s_brief_at", 7)

    var alertOfficial by flag("s_alert_official", true)
    var alertWind by flag("s_alert_wind", true)
    var windLimit by number("s_wind_limit", 18)
    var alertIce by flag("s_alert_ice", true)
    var alertRain by flag("s_alert_rain", true)
    var alertThunder by flag("s_alert_thunder", true)
    var alertAurora by flag("s_alert_aurora", true)
    var quiet by flag("s_quiet", true)
    var quietFrom by number("s_quiet_from", 0)
    var quietTo by number("s_quiet_to", 7)
    val anyAlert get() = alertOfficial || alertWind || alertIce || alertRain || alertThunder || alertAurora

    /** Always holds every card once, also after an update adds a new one. */
    var order: List<Card> by Saved("s_order", Card.entries.toList(), { withNew(cards(it)) }, { l -> l.joinToString(",") { it.name } })
    var hidden: Set<Card> by Saved("s_hidden", emptySet(), { cards(it).toSet() }, { l -> l.joinToString(",") { it.name } })
    /** The card that matters now moves up by itself. */
    var smart by flag("s_smart", true)
    var curve by pick("s_curve", Curve.Temp)
    var mapRain by flag("s_map_rain", true)
    var mapWind by flag("s_map_wind", true)
    var mapCloud by flag("s_map_cloud", false)
    var calm by flag("s_calm", false)
    var vibrate by flag("s_vibrate", true)

    /** Sky resolution in percent. Not a setting: the app lowers it by itself on a slow phone. */
    var detail by number("detail", 62)

    /** A card that this phone has not seen yet goes behind the one it follows by default. */
    private fun withNew(seen: List<Card>): List<Card> = Card.entries.fold(seen) { l, c ->
        if (c in l) l else l.toMutableList().apply { add(if (c.ordinal == 0) 0 else indexOf(Card.entries[c.ordinal - 1]) + 1, c) }
    }

    private fun cards(s: String) = s.split(',').mapNotNull { n -> Card.entries.firstOrNull { it.name == n } }.distinct()

    fun load(from: SharedPreferences) {
        if (disk != null) return
        disk = from
        all.forEach { it.load(from) }
        // The switch from version 0.1.5.
        if (from.contains("notify")) {
            if (!from.getBoolean("notify", true)) status = false
            from.edit().remove("notify").apply()
        }
    }

    fun isQuiet(hour: Int): Boolean =
        quiet && quietFrom != quietTo && if (quietFrom < quietTo) hour in quietFrom until quietTo else hour >= quietFrom || hour < quietTo
}

private const val MINUS = "\u2212"

fun degrees(t: Float): String {
    val r = (if (Prefs.temp == TempUnit.F) t * 1.8f + 32 else t).roundToInt()
    return (if (r < 0) MINUS else "") + abs(r) + "°"
}

/** With one decimal, for a finger that moves along the hours: a mild day changes less than a degree in an hour. */
fun fineDegrees(t: Float): String {
    val r = ((if (Prefs.temp == TempUnit.F) t * 1.8f + 32 else t) * 10).roundToInt()
    return (if (r < 0) MINUS else "") + abs(r) / 10 + "." + abs(r) % 10 + "°"
}

/** The same number that [degrees] shows, for comparing two temperatures. */
fun shown(t: Float): Int = (if (Prefs.temp == TempUnit.F) t * 1.8f + 32 else t).roundToInt()

/** What an update did to the temperature on the screen. */
fun change(before: Float, after: Float): String {
    val d = shown(after) - shown(before)
    return if (d == 0) "no change" else "${abs(d)}° ${if (d > 0) "warmer" else "colder"}"
}

fun windNumber(ms: Float): String = "${(ms * Prefs.wind.per).roundToInt()}"
fun windText(ms: Float): String = "${windNumber(ms)} ${Prefs.wind.label}"
fun rainText(mm: Float): String = if (Prefs.rain == RainUnit.Mm) "%.1f mm".format(mm) else "%.2f in".format(mm / 25.4f)
fun pressureNumber(hPa: Float): String = if (Prefs.pressure == PressureUnit.HPa) "${hPa.roundToInt()}" else "%.2f".format(hPa * .02953f)
fun distanceNumber(km: Float): String {
    val d = if (Prefs.distance == DistanceUnit.Km) km else km * .621371f
    return if (d < 10) "%.1f".format(d) else "${d.roundToInt()}"
}

/** Local clock time at the place. */
fun clock(time: Double, offset: Int): String {
    val m = Math.floorMod(((time + offset) / 60).roundToInt(), 1440)
    return if (Prefs.clock24) "%02d:%02d".format(m / 60, m % 60) else "%d:%02d %s".format((m / 60 + 11) % 12 + 1, m % 60, half(m / 60))
}

/** Just the hour: 21 or 9 PM. */
fun hourLabel(hour: Int): String = if (Prefs.clock24) "%02d".format(hour) else "${(hour + 11) % 12 + 1} ${half(hour)}"
fun hourOf(time: Double, offset: Int): Int = Math.floorMod(((time + offset) / 60).roundToInt(), 1440) / 60
private fun half(hour: Int) = if (hour < 12) "AM" else "PM"
