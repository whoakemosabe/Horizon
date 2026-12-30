package live.forza.horizon.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import live.forza.horizon.data.Aurora
import live.forza.horizon.data.AuroraNight
import live.forza.horizon.data.clock
import live.forza.horizon.data.distanceNumber
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.Prefs
import live.forza.horizon.sky.SkyState

private val Glow = listOf(Color(0xFFC9A6FF), Color(0xFF7DF0B4), Color(0xFF35C98A))

private fun name(n: AuroraNight, now: Double) = if (n.from - now < 15 * 3600) "tonight" else "tomorrow night"

/** "Best 23:00 to 03:00, clear sky", or why there is nothing to see. */
private fun words(n: AuroraNight, now: Double, offset: Int): String {
    val best = n.best(now) ?: return ""
    val sky = when {
        best.cloud < 0 -> ""
        best.cloud <= 15 -> ", clear sky"
        else -> ", ${best.cloud}% clouds"
    }
    if (best.score < 20) return if (best.cloud >= 60) "Too many clouds" else "Low activity"
    val (a, b) = n.window(now)!!
    return "Best ${clock(a, offset)} to ${clock(b, offset)}$sky"
}

/** The chance for each hour of the night. */
@Composable
private fun NightBars(night: AuroraNight, state: SkyState, full: Dp) {
    // A bad night needs no empty space above its bars.
    val high = full * (night.hours.maxOf { it.score } / 100f + .06f).coerceIn(.3f, 1f)
    val offset = state.weather.offset
    val measurer = rememberTextMeasurer()
    val small = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 12.sp)
    val grow = remember { Animatable(if (Prefs.calm) 1f else .2f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(.7f, 150f)) }
    val window = night.window(state.now)?.takeIf { (night.best(state.now)?.score ?: 0) >= 20 }
    Canvas(
        Modifier.padding(top = 12.dp).fillMaxWidth().height(high + 20.dp).semantics { contentDescription = "Chance for each hour of the night" },
    ) {
        val n = night.hours.size
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val floor = high.toPx()
        night.hours.forEachIndexed { i, h ->
            val x = i * (w + gap)
            val tall = (6.dp.toPx() + (full.toPx() - 6.dp.toPx()) * h.score / 100f).coerceAtMost(floor) * if (h.score > 0) grow.value else 1f
            val over = h.time + 3600 <= state.now
            val top = window != null && h.time >= window.first && h.time < window.second
            val r = CornerRadius(minOf(w / 2, 5.dp.toPx()))
            if (h.score < 5) drawRoundRect(Color.White.copy(if (over) .10f else .20f), Offset(x, floor - 6.dp.toPx()), Size(w, 6.dp.toPx()), r)
            else drawRoundRect(
                Brush.verticalGradient(Glow, floor - full.toPx() * .9f, floor), Offset(x, floor - tall), Size(w, tall), r,
                alpha = if (over) .2f else if (top) 1f else .5f,
            )
            val hour = hourOf(h.time, offset)
            if (hour % 3 == 0) {
                val t = measurer.measure(hourLabel(hour), small)
                drawText(t, topLeft = Offset((x + w / 2 - t.size.width / 2).coerceIn(0f, size.width - t.size.width), floor + 5.dp.toPx()))
            }
        }
    }
}

@Composable
fun AuroraCard(aurora: Aurora, state: SkyState) {
    val offset = state.weather.offset
    val nights = aurora.nights(state.now)
    val night = nights.firstOrNull() ?: return
    val best = night.best(state.now) ?: return
    Column(Modifier.padding(18.dp, 16.dp)) {
        CardTitle(Icons.MoonStars, "Aurora ${name(night, state.now)}") { Icon(Icons.CaretRight, null, Modifier.size(14.dp), tint = Soft) }
        Text(Aurora.chance(best.score), Modifier.padding(top = 6.dp), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(words(night, state.now, offset), Modifier.padding(top = 1.dp), fontSize = 15.sp)
        NightBars(night, state, 44.dp)
        // Worth waiting for?
        nights.getOrNull(1)?.let { next ->
            val b = next.best(state.now)
            if (b != null && b.score >= 40 && b.score >= best.score + 20) Text(
                "${name(next, state.now).replaceFirstChar(Char::uppercase)} is better: ${Aurora.chance(b.score).lowercase()}, ${clock(b.time, offset)}",
                Modifier.padding(top = 10.dp), color = Glow[1], fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
fun AuroraPage(aurora: Aurora, state: SkyState) {
    val offset = state.weather.offset
    val nights = aurora.nights(state.now)
    for (n in nights) {
        val best = n.best(state.now) ?: continue
        Panel {
            CardTitle(Icons.MoonStars, name(n, state.now).replaceFirstChar(Char::uppercase))
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                Text("${best.score}", Modifier.alignByBaseline(), fontSize = 48.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp)
                Text("  of 100, ${Aurora.chance(best.score).lowercase()}", Modifier.alignByBaseline(), fontWeight = FontWeight.Medium)
            }
            Text(words(n, state.now, offset), fontSize = 17.sp, fontWeight = FontWeight.Medium)
            NightBars(n, state, 84.dp)
            for ((label, value) in listOf(
                "Dark" to "${clock(n.from, offset)} to ${clock(n.until, offset)}",
                "Activity at the best hour" to "Kp ${"%.1f".format(best.kp)}",
                "Clouds at the best hour" to if (best.cloud < 0) "Unknown" else "${best.cloud}%",
            )) Row(Modifier.padding(top = 10.dp)) {
                Text(label, Modifier.weight(1f), color = Soft)
                Text(value, fontWeight = FontWeight.Medium)
            }
            // Only places that are a short drive away.
            val near = best.spots.filter { it.km < 60 }.sortedByDescending { it.score }.take(4)
            if (near.isNotEmpty()) {
                Text("Nearby at ${clock(best.time, offset)}", Modifier.padding(top = 20.dp), color = Soft, fontSize = 14.sp)
                for (s in near) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium)
                        Text("${distanceNumber(s.km)} ${Prefs.distance.label}, ${if (s.cloud < 0) "clouds unknown" else "${s.cloud}% clouds"}", color = Soft, fontSize = 14.sp)
                    }
                    Canvas(Modifier.size(64.dp, 6.dp)) {
                        val r = CornerRadius(size.height / 2)
                        drawRoundRect(Color.White.copy(.14f), cornerRadius = r)
                        if (s.score > 0) drawRoundRect(Glow[1], size = Size((size.width * s.score / 100).coerceAtLeast(size.height), size.height), cornerRadius = r)
                    }
                    Box(Modifier.size(28.dp, 24.dp), Alignment.CenterEnd) { Text("${s.score}", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
    Text(
        "The number puts together how active the aurora is, the clouds, the moon and how dark it is. From Ljós, with data from NOAA and Open-Meteo.",
        Modifier.padding(horizontal = 4.dp), color = Soft, fontSize = 14.sp, lineHeight = 20.sp,
    )
}
