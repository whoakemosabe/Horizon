package live.forza.horizon.notify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.floor
import kotlin.math.roundToInt
import live.forza.horizon.data.Event
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.degrees
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf

/** The next 12 hours for the notification: one line from warm to cold, and bars where it rains or snows. */
class NotifyChart(private val c: Context, private val w: Weather, private val now: Double, private val event: Event?) {
    private val scale = c.resources.configuration.fontScale.coerceIn(.9f, 1.25f)

    /** Now, and then every second whole hour. */
    private fun time(i: Float): Double {
        val base = floor(now / 3600) * 3600
        return if (i < 1) now + (base + 7200 - now) * i else base + i * 7200
    }

    private val temps = FloatArray(COLUMNS) { w.tempAt(time(it.toFloat()), now) }

    /** When the 12 hours end. */
    val end = time(COLUMNS - 1f).let { if (Prefs.clock24) clock(it, w.offset) else hourLabel(hourOf(it, w.offset)) }

    /** Where a time lies on the line, counted in columns. */
    private fun place(t: Double): Float {
        val second = time(1f)
        return (if (t < second) (t - now) / (second - now) else 1 + (t - second) / 7200).toFloat().coerceIn(0f, COLUMNS - 1f)
    }

    /** What stands in the bar, from now to the end: temperatures, and null where the event starts. */
    fun slots(): List<String?> {
        fun row(n: Int) = List(n) { degrees(w.tempAt(time((it + .5f) * (COLUMNS - 1) / n), now)) }
        // Wide numbers, such as −12°, get more room each.
        val row = row(when (temps.maxOf { degrees(it).length }) { 2 -> 6; 3 -> 5; else -> 3 })
        val at = event?.let { (place(it.from) / (COLUMNS - 1) * row.size).toInt().coerceAtMost(row.lastIndex) }
        return row.mapIndexed { i, t -> t.takeIf { i != at } }
    }

    private val lo = temps.min()
    private val hi = temps.max()

    /** Read aloud instead of the picture. */
    val words = "Next 12 hours, from ${degrees(temps.first())} to ${degrees(temps.last())}, ${w.outlook(now).replaceFirstChar(Char::lowercase)}"

    private fun color(t: Float, dark: Boolean): Int {
        // A day that hardly changes stays in the middle, or one degree would look like summer and winter.
        val span = (hi - lo).coerceAtLeast(4f)
        val k = ((t - (hi + lo) / 2) / span + .5f).coerceIn(0f, 1f) * 3
        val c = if (dark) DARK else LIGHT
        val i = k.toInt().coerceAtMost(2)
        val f = k - i
        fun mix(shift: Int) = ((c[i] shr shift and 255) * (1 - f) + (c[i + 1] shr shift and 255) * f).roundToInt()
        return Color.rgb(mix(16), mix(8), mix(0))
    }

    /** The colors for the closed notification. The layout stretches them and rounds the ends. */
    fun bar(): Bitmap {
        val out = Bitmap.createBitmap(256, 1, Bitmap.Config.ARGB_8888)
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, 256f, 0f, IntArray(COLUMNS) { color(temps[it], true) }, null, Shader.TileMode.CLAMP)
        Canvas(out).drawPaint(p)
        return out
    }

    fun draw(dark: Boolean): Bitmap {
        val d = 3f
        val wide = 336 * d
        val text = 14 * d * scale
        val note = 12 * d * scale
        val wet = (0..12).map { w.hour(time(it / 2f)) }
        val rainy = wet.any { it.mm >= .05f }
        // Without rain there is no empty strip for it.
        // An event that has begun is under the dot already.
        val mark = event?.takeIf { it.from > now }
        val roof = (if (mark == null) 9 else 12) * d
        val gap = (if (mark == null) 8 else 11) * d
        val fall = 22 * d
        val rain = if (rainy) 27 * d else 0f
        val ground = roof + fall + gap - 8 * d + text * 1.75f + rain
        val high = ground + note * 1.65f
        val out = Bitmap.createBitmap(wide.roundToInt(), high.roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val ink = if (dark) Color.WHITE else 0xFF1B1F27.toInt()
        val soft = if (dark) 0xFFB9C0CC.toInt() else 0xFF5A6270.toInt()
        val side = 18 * d
        fun x(i: Float) = side + (wide - 2 * side) * i / (COLUMNS - 1)
        val span = (hi - lo).coerceAtLeast(3f)
        fun y(t: Float) = roof + fall - (t - lo + (span - (hi - lo)) / 2) / span * fall

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        wet.forEachIndexed { i, h ->
            if (h.mm < .05f) return@forEachIndexed
            val tall = (5 + 20 * (h.mm / 3).coerceAtMost(1f)) * d
            p.color = if (Sky.of(h.code) == Sky.Snow) (if (dark) 0xFFBFE6FF.toInt() else 0xFF7FB9E6.toInt()) else (if (dark) 0xFF54BDFF.toInt() else 0xFF1E8FE0.toInt())
            canvas.drawRoundRect(x(i / 2f) - 5 * d, ground - tall, x(i / 2f) + 5 * d, ground, 3.5f * d, 3.5f * d, p)
        }

        val path = Path()
        for (i in 0 until COLUMNS) {
            val b = y(temps[i])
            if (i == 0) path.moveTo(x(0f), b) else {
                val m = x(i - .5f)
                path.cubicTo(m, y(temps[i - 1]), m, b, x(i.toFloat()), b)
            }
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4.5f * d
        p.strokeCap = Paint.Cap.ROUND
        p.shader = LinearGradient(x(0f), 0f, x(COLUMNS - 1f), 0f, IntArray(COLUMNS) { color(temps[it], dark) }, null, Shader.TileMode.CLAMP)
        // The line starts after a small gap, so that the dot stands free.
        val near = Path().apply { addCircle(x(0f), y(temps[0]), 11 * d, Path.Direction.CW) }
        canvas.save()
        canvas.clipOutPath(near)
        canvas.drawPath(path, p)
        canvas.restore()
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = ink
        canvas.drawCircle(x(0f), y(temps[0]), 7 * d, p)

        mark?.let {
            // Never on top of the dot.
            val at = place(it.from).coerceAtLeast(.44f)
            val cx = x(at)
            val cy = y(w.tempAt(time(at), now))
            // A clear ring sets it off from the line.
            p.blendMode = BlendMode.CLEAR
            canvas.drawCircle(cx, cy, 13.5f * d, p)
            p.blendMode = null
            canvas.drawCircle(cx, cy, 10.5f * d, p)
            val r = (6.5f * d).roundToInt()
            c.getDrawable(it.icon)!!.mutate().apply {
                setTint(if (dark) 0xFF16233F.toInt() else Color.WHITE)
                setBounds(cx.roundToInt() - r, cy.roundToInt() - r, cx.roundToInt() + r, cy.roundToInt() + r)
            }.draw(canvas)
        }

        p.textAlign = Paint.Align.CENTER
        for (i in 0 until COLUMNS) {
            p.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            p.textSize = text
            p.color = ink
            // The degree sign hangs to the right, so the number itself is centered.
            canvas.drawText(degrees(temps[i]), x(i.toFloat()) + text * .14f, y(temps[i]) + gap + text, p)
            p.typeface = Typeface.create(Typeface.DEFAULT, 400, false)
            p.textSize = note
            p.color = soft
            canvas.drawText(if (i == 0) "Now" else hourLabel(hourOf(time(i.toFloat()), w.offset)), x(i.toFloat()), high - note * .25f, p)
        }
        return out
    }

    private companion object {
        const val COLUMNS = 7
        val DARK = intArrayOf(0x6FB6FF, 0xBFE0FF, 0xF6E4B4, 0xFFD07A)
        val LIGHT = intArrayOf(0x2F7FE0, 0x6FB0F0, 0xF0B95A, 0xF09A2A)
    }
}
