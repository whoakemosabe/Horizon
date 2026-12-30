package live.forza.horizon.sky

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Rain and snow that land on the cards: drops splash, flakes pile up and shake off when scrolling. */
class Precip {
    private class P(var x: Float, var y: Float, val z: Float, val phase: Float, var push: Float = 0f)
    private class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, var life: Float) {
        val full = life
    }

    private fun r() = Random.nextFloat()
    private val drops = List(230) { P(r(), r(), r(), 0f) }
    private val flakes = List(190) { P(r(), r(), r(), r() * 9) }
    private val bits = ArrayList<Bit>()
    private val piles = HashMap<Int, FloatArray>()
    private val path = Path()
    private var bolt: List<Pair<List<Offset>, Float>> = emptyList()
    private var boltLife = 0f
    private var speed = 0f

    private var star: Offset? = null
    private var starLife = 0f
    private var starIn = 2f

    fun clear() { piles.clear(); bits.clear(); star = null; boltLife = 0f }

    fun bolt(size: Size, dp: Float) {
        val out = ArrayList<Pair<List<Offset>, Float>>()
        fun run(x0: Float, y0: Float, a0: Float, n: Int, w: Float) {
            var x = x0; var y = y0; var a = a0
            val pts = arrayListOf(Offset(x, y))
            repeat(n) {
                a = (a + (r() - .5f) * 1.1f) * .86f
                x += sin(a) * 15 * dp; y += cos(a) * 15 * dp
                pts += Offset(x, y)
                if (w > 1 && r() < .16f) run(x, y, a + if (r() < .5f) -.8f else .8f, 6 + (r() * 7).toInt(), w * .45f)
            }
            out += pts to w
        }
        run(size.width * (.2f + r() * .6f), 40 * dp, 0f, (size.height * .5f / (15 * dp)).toInt(), 2.6f)
        bolt = out
        boltLife = .34f
    }

    private fun splash(x: Float, y: Float, vx: Float, vy: Float, radius: Float, life: Float) {
        if (bits.size < 260) bits += Bit(x, y, vx, vy, radius, life)
    }

    private fun landing(s: SkyState, x: Float, before: Float, after: Float): Map.Entry<Int, Rect>? {
        val edge = 8 * s.density
        val top = 120 * s.density
        return s.cards.entries.firstOrNull { (_, c) ->
            x > c.left + edge && x < c.right - edge && before <= c.top && after >= c.top && c.top > top && c.top < s.size.height
        }
    }

    fun step(s: SkyState, dt: Float, scrolled: Float) {
        val w = s.size.width; val h = s.size.height; val dp = s.density
        if (w <= 0f) return
        boltLife = max(0f, boltLife - dt)
        if (star != null) { starLife -= dt; if (starLife <= 0) star = null }
        else if (s.height < -.12f && s.cloud < .4f) {
            starIn -= dt
            if (starIn < 0) {
                starIn = 5 + r() * 8
                starLife = .9f
                star = Offset(w * (.35f + r() * .6f), h * (.05f + r() * .2f))
            }
        }
        val v = scrolled / dt
        val jerk = abs(v - speed)
        speed = v

        if (s.rain > .02f) for (i in 0 until (drops.size * min(1f, s.rain / 1.3f)).toInt()) {
            val d = drops[i]
            val vx = s.windNow * (12 + d.z * 16) * dp
            var x = d.x * w + vx * dt
            val y0 = d.y * h
            var y = y0 + (620 + d.z * 760) * dp * dt - scrolled * d.z * .25f
            if (d.z > .5f) landing(s, x, y0 - 2 * dp, y)?.let { (_, c) ->
                repeat(3) { splash(x, c.top - dp, ((r() - .5f) * 130 + s.windNow * 4) * dp, (-60 - r() * 130) * dp, (.8f + r() * .7f) * dp, .42f) }
                y = (-20 - r() * 200) * dp
                x = r() * w * 1.3f - w * .3f
            }
            if (y > h + 30 * dp) { y = (-30 - r() * 60) * dp; x = r() * w * 1.4f - w * .4f }
            if (x > w + 20 * dp) x -= w + 40 * dp
            d.x = x / w; d.y = y / h
        }

        val touch = s.touch
        if (s.snow > .02f) for (i in 0 until (flakes.size * min(1f, s.snow)).toInt()) {
            val f = flakes[i]
            var x = f.x * w
            val y0 = f.y * h
            if (touch != null) {
                val dx = (x - touch.x) / dp; val dy = (y0 - touch.y) / dp
                val near = 1 - (dx * dx + dy * dy) / 9000
                if (near > 0) f.push += dx * .06f * near
            }
            f.push *= .95f
            x += (s.windNow * (3 + f.z * 7) + sin(s.clock * 1.3f + f.phase) * (8 + f.z * 16) + f.push * 3) * dp * dt
            var y = y0 + (26 + f.z * 66) * dp * dt - scrolled * f.z * .35f
            if (f.z > .35f) landing(s, x, y0 - 3 * dp, y)?.let { (id, c) ->
                val p = piles.getOrPut(id) { FloatArray(BINS) }
                val b = ((x - c.left) / c.width * BINS).toInt().coerceIn(1, BINS - 2)
                if (p[b] < 9) { p[b] += .9f + f.z; p[b - 1] += .45f; p[b + 1] += .45f }
                y = -10 * dp - r() * h * .5f
                x = r() * w
            }
            if (y > h + 8 * dp) { y = -8 * dp; x = r() * w }
            if (y < -h) y = -8 * dp
            if (x > w + 8 * dp) x = -8 * dp else if (x < -8 * dp) x = w + 8 * dp
            f.x = x / w; f.y = y / h
        }

        val shake = jerk > 900 * dp
        for ((id, p) in piles) {
            val c = s.cards[id] ?: continue
            for (i in 1 until BINS - 1) {
                p[i] += ((p[i - 1] + p[i + 1]) / 2 - p[i]) * dt * 1.4f
                p[i] = max(0f, p[i] - dt * if (s.snow > .4f) .02f else 1.6f)
                if (shake && p[i] > 1.2f && r() < .3f) {
                    splash(c.left + c.width * i / BINS, c.top - p[i] * dp, (r() - .5f) * 70 * dp, (-20 - r() * 70) * dp, (1 + r() * 1.7f) * dp, .9f)
                    p[i] *= .55f
                }
            }
        }

        val it = bits.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.life -= dt
            if (b.life <= 0) { it.remove(); continue }
            b.vy += 620 * dp * dt
            b.x += b.vx * dt; b.y += b.vy * dt - scrolled
        }
    }

    /** Behind the cards. */
    fun drawFalling(s: SkyState, on: DrawScope) = with(on) {
        val w = size.width; val h = size.height; val dp = s.density
        if (boltLife > 0) for ((pts, bw) in bolt) for (i in 1 until pts.size) {
            val a = min(1f, boltLife * 4)
            drawLine(Color(0xFF9DB0FF), pts[i - 1], pts[i], bw * 5 * dp, StrokeCap.Round, alpha = a * .18f)
            drawLine(Color(0xFFE8ECFF), pts[i - 1], pts[i], bw * dp, StrokeCap.Round, alpha = a)
        }
        star?.let { from ->
            val p = 1 - starLife / .9f
            val e = 1 - (1 - p) * (1 - p) * (1 - p)
            val head = from + Offset(-190 * e, 84 * e) * dp
            val tail = head + Offset(88f, -39f) * dp * min(1f, p * 3)
            drawLine(
                Brush.linearGradient(listOf(Color.White, Color.Transparent), head, tail), head, tail,
                1.8f * dp, StrokeCap.Round, alpha = sin(PI.toFloat() * p).coerceIn(0f, 1f),
            )
        }
        if (s.rain > .02f) for (i in 0 until (drops.size * min(1f, s.rain / 1.3f)).toInt()) {
            val d = drops[i]
            val len = .012f + d.z * .013f
            val at = Offset(d.x * w, d.y * h)
            drawLine(
                Color(0xFFDCECFF), at,
                at - Offset(s.windNow * (12 + d.z * 16) * dp * len, (620 + d.z * 760) * dp * len),
                (.6f + d.z * .9f) * dp, StrokeCap.Round, alpha = (.10f + d.z * .34f) * min(1f, s.rain),
            )
        }
        if (s.snow > .02f) for (i in 0 until (flakes.size * min(1f, s.snow)).toInt()) {
            val f = flakes[i]
            val at = Offset(f.x * w, f.y * h)
            // The nearest flakes are out of focus.
            if (f.z > .93f) {
                val size = (9 + (f.z - .93f) * 130) * dp
                drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(.55f), Color.Transparent), at, size), size, at, alpha = .30f * min(1f, s.snow))
            } else drawCircle(Color.White, (.8f + f.z * 2.3f) * dp, at, alpha = (.35f + f.z * .6f) * min(1f, s.snow))
        }
    }

    /** On top of the cards: settled snow and splashes. */
    fun drawSettled(s: SkyState, on: DrawScope) = with(on) {
        val dp = s.density
        for ((id, p) in piles) {
            val c = s.cards[id] ?: continue
            if (c.top < 112 * dp || c.top > size.height || p.max() < .3f) continue
            val x0 = c.left + 18 * dp; val x1 = c.right - 18 * dp
            fun x(i: Int) = x0 + (x1 - x0) * i / (BINS - 1)
            fun y(i: Int) = c.top - p[i] * dp * min(1f, min(i, BINS - 1 - i) / 4f)
            path.rewind()
            path.moveTo(x0, c.top + 1.5f * dp)
            path.lineTo(x(0), y(0))
            for (i in 0 until BINS - 1) path.quadraticTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2)
            path.lineTo(x1, c.top + 1.5f * dp)
            path.close()
            drawPath(path, Color(0xFFF3F8FF), alpha = smooth(112f, 150f, c.top / dp))
        }
        for (b in bits) drawCircle(Color(0xFFEEF6FF), b.r, Offset(b.x, b.y), alpha = (b.life / b.full).coerceIn(0f, 1f) * .85f)
    }

    private companion object { const val BINS = 48 }
}
