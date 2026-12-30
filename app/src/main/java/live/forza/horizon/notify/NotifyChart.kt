package live.forza.horizon.notify

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.floor
import kotlin.math.roundToInt
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Weather
import live.forza.horizon.data.degrees
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf

/** The next 12 hours for the notification: one line from warm to cold, and bars where it rains or snows. */
class NotifyChart(private val w: Weather, private val now: Double, fontScale: Float) {
    private val scale = fontScale.coerceIn(.9f, 1.25f)

    /** Now, and then every second whole hour. */
    private fun time(i: Float): Double {
        val base = floor(now / 3600) * 3600
        return if (i < 1) now + (base + 7200 - now) * i else base + i * 7200
    }

    private val temps = FloatArray(COLUMNS) { w.tempAt(time(it.toFloat()), now) }
    val last get() = temps.last()
    private val lo = temps.min()
    private val hi = temps.max()

    /** Read aloud instead of the picture. */
    val words = "Next 12 hours, from ${degrees(temps.first())} to ${degrees(last)}, ${w.outlook(now).replaceFirstChar(Char::lowercase)}"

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

    /** For the closed notification. It is stretched to the width there is. */
    fun bar(): Bitmap {
        val out = Bitmap.createBitmap(600, 18, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 600f, 0f, IntArray(COLUMNS) { color(temps[it], true) }, null, Shader.TileMode.CLAMP)
        Canvas(out).drawRoundRect(0f, 0f, 600f, 18f, 9f, 9f, p)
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
        val roof = 9 * d
        val fall = 22 * d
        val rain = if (rainy) 27 * d else 0f
        val ground = roof + fall + text * 1.75f + rain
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

        p.textAlign = Paint.Align.CENTER
        for (i in 0 until COLUMNS) {
            p.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            p.textSize = text
            p.color = ink
            // The degree sign hangs to the right, so the number itself is centered.
            canvas.drawText(degrees(temps[i]), x(i.toFloat()) + text * .14f, y(temps[i]) + 8 * d + text, p)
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
