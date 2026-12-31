package live.forza.horizon.data

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/** Where the moon is and how much of it is lit. The main terms of Meeus, good to about a tenth of a degree. */
object Moon {
    private const val R = PI / 180
    private class Place(val lon: Double, val lat: Double, val sun: Double, val parallax: Double, val n: Double)

    private fun place(time: Double): Place {
        val n = time / 86400 + 2440587.5 - 2451545.0
        val d = (297.8501921 + 12.19074912 * n) * R // from the sun
        val s = (357.5291092 + .98560028 * n) * R // the sun's own angle
        val m = (134.9633964 + 13.06499295 * n) * R
        val f = (93.2720950 + 13.22935024 * n) * R
        val lon = 218.3164477 + 13.17639648 * n +
            6.288774 * sin(m) + 1.274027 * sin(2 * d - m) + .658314 * sin(2 * d) + .213618 * sin(2 * m) - .185116 * sin(s) -
            .114332 * sin(2 * f) + .058793 * sin(2 * d - 2 * m) + .057066 * sin(2 * d - s - m) + .053322 * sin(2 * d + m) +
            .045758 * sin(2 * d - s) - .040923 * sin(s - m) - .034720 * sin(d) - .030383 * sin(s + m)
        val lat = 5.128122 * sin(f) + .280602 * sin(m + f) + .277693 * sin(m - f) + .173237 * sin(2 * d - f) +
            .055413 * sin(2 * d - m + f) + .046271 * sin(2 * d - m - f) + .032573 * sin(2 * d + f)
        val sun = 280.4665 + .98564736 * n + 1.9146 * sin(s) + .0200 * sin(2 * s)
        val parallax = .950724 + .051818 * cos(m) + .009531 * cos(2 * d - m) + .007843 * cos(2 * d) + .002824 * cos(2 * m)
        return Place(lon * R, lat * R, sun * R, parallax, n)
    }

    /** 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter. */
    fun phase(time: Double): Float = exact(time).toFloat()

    private fun exact(time: Double) = place(time).let { ((it.lon - it.sun) / (2 * PI)).let { p -> p - floor(p) } }

    /** How much of the disc is lit, 0..1. */
    fun lit(time: Double): Float = ((1 - cos(exact(time) * 2 * PI)) / 2).toFloat()

    fun name(phase: Float): String = when ((phase * 100).toInt()) {
        in 0..2, in 98..100 -> "New moon"
        in 3..22 -> "Waxing crescent"
        in 23..26 -> "First quarter"
        in 27..47 -> "Waxing gibbous"
        in 48..51 -> "Full moon"
        in 52..72 -> "Waning gibbous"
        in 73..76 -> "Last quarter"
        else -> "Waning crescent"
    }

    /** Sine of its height, and the hour angle: 0 when it is due south, negative before. */
    fun at(spot: Spot, time: Double): Pair<Float, Float> = sky(spot, place(time)).let { (up, ha) -> up.toFloat() to ha.toFloat() }

    private fun sky(spot: Spot, p: Place): Pair<Double, Double> {
        val e = 23.4393 * R
        val dec = asin(sin(p.lat) * cos(e) + cos(p.lat) * sin(e) * sin(p.lon))
        val ra = atan2(sin(p.lon) * cos(e) - tan(p.lat) * sin(e), cos(p.lon))
        var ha = ((18.697374558 + 24.06570982441908 * p.n) * 15 * R + spot.lon * R - ra) % (2 * PI)
        if (ha > PI) ha -= 2 * PI
        if (ha < -PI) ha += 2 * PI
        return (sin(spot.lat * R) * sin(dec) + cos(spot.lat * R) * cos(dec) * cos(ha)) to ha
    }

    /** Degrees above the horizon that counts: its upper edge, seen through the air, from the surface of the earth. */
    private fun over(spot: Spot, time: Double) = place(time).let { asin(sky(spot, it).first) / R - (.7275 * it.parallax - .5667) }

    fun isUp(spot: Spot, time: Double) = over(spot, time) > 0

    /** Every time it rises (true) or sets (false) between two moments. */
    fun events(spot: Spot, from: Double, to: Double): List<Pair<Double, Boolean>> = buildList {
        var a = from
        while (a < to) {
            val b = minOf(a + 600, to)
            val up = isUp(spot, b)
            if (isUp(spot, a) != up) {
                var lo = a; var hi = b
                repeat(10) { ((lo + hi) / 2).let { if (isUp(spot, it) == up) hi = it else lo = it } }
                add(hi to up)
            }
            a = b
        }
    }

    /** The next time that it reaches [goal]: 0 new, 0.25, 0.5 full, 0.75. */
    fun next(goal: Double, after: Double): Double {
        fun left(t: Double) = (goal - exact(t)).let { it - floor(it) }
        var t = after
        // It moves about one round in 29.53 days, but not evenly, so it comes closer step by step.
        while (left(t) > .02) t += left(t) * 29.53 * 86400 * .8
        var hi = t + 86400
        repeat(20) { ((t + hi) / 2).let { if (left(it) > .5) hi = it else t = it } }
        return hi
    }
}
