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
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import live.forza.horizon.data.Moon
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Weather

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

    /** Hours ahead while a finger drags the temperature curve. */
    var ahead by mutableFloatStateOf(0f)

    /** Now, in seconds; moves on once a minute. */
    var now by mutableDoubleStateOf(System.currentTimeMillis() / 1000.0)
    val time: Double get() = now + ahead * 3600.0

    fun show(s: Spot, w: Weather) {
        if (s.id != spot.id) { precip.clear(); moving = 3f }
        spot = s
        weather = w
    }

    var tick by mutableIntStateOf(0)
        private set

    var size = Size.Zero
    var density = 1f
    var touch: Offset? = null

    /** The shoreline, as a part of the height. It sits just above the first card. */
    var shore = .408f

    /** Phone tilt, -1..1, for a little depth. */
    var tilt = Offset.Zero
    private var moon = Triple(.1f, .26f, 0f)
    private var white = 0f
    private var drift = Random.nextFloat() * 2560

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

    /** Seconds left of a change that must look smooth, also with reduced motion. */
    var moving = 3f
        private set

    /** Rain, snow or lightning: these need every frame. */
    val falling get() = rain > .03f || snow > .03f || storm > .03f

    fun step(dt: Float, at: Float, calm: Boolean) {
        val scroll = if (calm) 0f else at
        moving = if (ahead > 0) 1.5f else moving - dt
        val look = weather.look(spot, time, now)
        val dragging = ahead > .05f
        val k = 1 - exp(-dt * if (dragging) 5f else 1.7f)
        cloud += (look.cloud - cloud) * k; rain += (look.rain - rain) * k; snow += (look.snow - snow) * k
        fog += (look.fog - fog) * k; aurora += (look.aurora - aurora) * k; storm += (look.storm - storm) * k
        windNow += (weather.wind - windNow) * k
        val follow = 1 - exp(-dt * if (dragging) 14f else 3.5f)
        height += (Sun.height(spot, time) - height) * follow
        sunX += (Sun.x(spot, time) - sunX) * follow
        clock += dt
        white += (weather.white(time) - white) * k
        drift = (drift + dt * (1.2f + windNow * .6f)) % 2560
        val (up, side) = Moon.at(spot, time)
        moon = Triple(.125f + (side / 1.6f).coerceIn(-1.4f, 1.4f) * .045f, .15f + up.coerceIn(0f, 1f) * .16f, smooth(-.02f, .08f, up))

        flash *= exp(-dt * 5.5f)
        if (storm > .6f && !calm) {
            boltIn -= dt
            if (boltIn < 0) {
                boltIn = 5 + Random.nextFloat() * 6
                flash = 1f
                precip.bolt(size, density)
            }
        }
        val gusts = if (calm) 0f else (sin(clock * 1.9f) * .5f + sin(clock * 4.3f + 1) * .3f + sin(clock * .7f) * .6f) * min(windNow, 20f) * 1.3f
        needle.step(weather.windFrom + 180 + gusts, 38f, 4.2f, dt)
        slosh.step(((scroll - lastScroll) / dt / density * .012f).coerceIn(-26f, 26f), 60f, 3.2f, dt)
        if (calm) precip.clear() else precip.step(this, dt, scroll - lastScroll)
        lastScroll = scroll
        tick++
    }

    /** Goes straight to how it looks now, for a picture that stands still. */
    fun settle() = apply { step(30f, 0f, calm = true) }

    fun apply(shader: RuntimeShader, w: Float, h: Float, scene: Scene) {
        val d = (height - .005f) / .085f
        fun set(name: String, v: Float) = shader.setFloatUniform(name, v)
        shader.setFloatUniform("R", w, h)
        set("T", clock); set("E", height); set("sx", sunX); set("HZ", shore)
        set("lit", if (scene.lamp != null) 1f else 0f); set("dry", if (scene == Scene.Desert) 1f else 0f)
        set("cl", cloud); set("fo", fog); set("au", aurora); set("fl", flash)
        set("dark", (rain * .55f + storm * .5f).coerceIn(0f, 1f)); set("wet", rain.coerceIn(0f, 1f))
        set("sn", white.coerceAtLeast(snow * .9f).coerceIn(0f, 1f))
        set("day", smooth(-.06f, .24f, height)); set("dusk", exp(-d * d) * (1 - smooth(.5f, 1f, cloud) * .85f))
        set("phase", Moon.phase(time)); set("drift", drift)
        set("scroll", if (size.height > 0) -(lastScroll / size.height).coerceIn(-.3f, 1f) else 0f)
        shader.setFloatUniform("mo", moon.first, moon.second, moon.third)
        shader.setFloatUniform("tilt", tilt.x, tilt.y)
    }
}

fun smooth(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}
