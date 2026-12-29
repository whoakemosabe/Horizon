package live.forza.horizon.sky

import android.graphics.RuntimeShader
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Weather
import live.forza.horizon.data.Sky
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** A damped spring stepped by hand, for things that move every frame. */
class Spring(var x: Float = 0f, var v: Float = 0f) {
    fun step(target: Float, stiffness: Float, damping: Float, dt: Float): Float {
        val n = (dt / .006f).toInt() + 1
        val d = dt / n
        repeat(n) {
            v += (-stiffness * (x - target) - damping * v) * d
            x += v * d
        }
        return x
    }
}

/** Everything that moves in the sky. [step] runs once per frame; drawing reads [tick]. */
@Stable
class SkyState(spot: Spot, weather: Weather) {
    var spot by mutableStateOf(spot)
    var weather by mutableStateOf(weather)

    /** Set in the sky panel, to try other weather. Null shows the real thing. */
    var trySky by mutableStateOf<Sky?>(null)
    var tryWind by mutableStateOf<Float?>(null)
    var tryHour by mutableStateOf<Float?>(null)

    /** Hours ahead while a finger drags the temperature curve. */
    var ahead by mutableFloatStateOf(0f)

    /** Now, in seconds; moves on once a minute. */
    var now by mutableDoubleStateOf(System.currentTimeMillis() / 1000.0)
    val base: Double get() = tryHour?.let { h ->
        val midnight = Math.floorDiv(now.toLong() + weather.offset, 86400L) * 86400 - weather.offset
        midnight + h * 3600.0
    } ?: now
    val time: Double get() = base + ahead * 3600.0
    val wind: Float get() = tryWind ?: weather.wind

    /** Real weather code for the hour on screen. */
    val sky: Sky get() = trySky ?: Sky.of(if (ahead < .5f) weather.code else weather.hour(time).code)

    fun reset() { trySky = null; tryWind = null; tryHour = null }

    fun show(s: Spot, w: Weather) {
        if (s.id != spot.id) { reset(); precip.clear() }
        spot = s
        weather = w
    }

    var tick by mutableIntStateOf(0)
        private set

    var size = Size.Zero
    var density = 1f
    var touch: Offset? = null

    /** Card outlines in screen pixels, for rain and snow to land on. */
    val cards = LinkedHashMap<Int, Rect>()

    internal var cloud = .4f; internal var rain = 0f; internal var snow = 0f; internal var fog = .4f
    internal var aurora = 0f; internal var storm = 0f
    internal var windNow = 3f
    var height = -.3f
        private set
    private var sunX = 0f
    internal var flash = 0f
    internal var clock = 40f
    private var boltIn = 2.5f
    val needle = Spring(weather.windFrom + 180)
    val slosh = Spring()
    val precip = Precip()
    private var lastScroll = 0f

    fun step(dt: Float, scroll: Float) {
        val look = trySky?.look ?: weather.look(spot, time, now)
        val dragging = ahead > .05f
        val k = 1 - exp(-dt * if (dragging) 5f else 1.7f)
        cloud += (look.cloud - cloud) * k; rain += (look.rain - rain) * k; snow += (look.snow - snow) * k
        fog += (look.fog - fog) * k; aurora += (look.aurora - aurora) * k; storm += (look.storm - storm) * k
        windNow += (wind - windNow) * k
        val follow = 1 - exp(-dt * if (dragging) 14f else 3.5f)
        height += (Sun.height(spot, time) - height) * follow
        sunX += (Sun.x(spot, time) - sunX) * follow
        clock += dt

        flash *= exp(-dt * 5.5f)
        if (storm > .6f) {
            boltIn -= dt
            if (boltIn < 0) {
                boltIn = 5 + Random.nextFloat() * 6
                flash = 1f
                precip.bolt(size, density)
            }
        }
        val gusts = (sin(clock * 1.9f) * .5f + sin(clock * 4.3f + 1) * .3f + sin(clock * .7f) * .6f) * min(windNow, 20f) * 1.3f
        needle.step(weather.windFrom + 180 + gusts, 38f, 4.2f, dt)
        slosh.step(((scroll - lastScroll) / dt / density * .012f).coerceIn(-26f, 26f), 60f, 3.2f, dt)
        precip.step(this, dt, scroll - lastScroll)
        lastScroll = scroll
        tick++
    }

    fun apply(shader: RuntimeShader, w: Float, h: Float) {
        val day = smooth(-.10f, .22f, height)
        val d = (height - .02f) / .13f
        shader.setFloatUniform("R", w, h)
        shader.setFloatUniform("T", clock)
        shader.setFloatUniform("E", height)
        shader.setFloatUniform("sx", sunX)
        shader.setFloatUniform("cl", cloud)
        shader.setFloatUniform("fo", fog)
        shader.setFloatUniform("au", aurora)
        shader.setFloatUniform("fl", flash)
        shader.setFloatUniform("sn", (if (weather.temp < 1) .8f else 0f).coerceAtLeast(snow).coerceIn(0f, 1f))
        shader.setFloatUniform("par", if (size.height > 0) -lastScroll / size.height * .10f else 0f)
        shader.setFloatUniform("day", day)
        shader.setFloatUniform("dusk", exp(-d * d))
        shader.setFloatUniform("wd", -2.2f, .4f)
    }
}

fun smooth(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}
