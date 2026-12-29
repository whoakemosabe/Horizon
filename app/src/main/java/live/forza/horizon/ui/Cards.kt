package live.forza.horizon.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import live.forza.horizon.data.Day
import live.forza.horizon.data.Place
import live.forza.horizon.data.clock
import live.forza.horizon.data.compassName
import live.forza.horizon.data.degrees
import live.forza.horizon.sky.SkyState
import kotlin.math.roundToInt

@Composable
fun CardTitle(icon: ImageVector, text: String, trailing: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = Soft)
        Spacer(Modifier.width(7.dp))
        Text(text, Modifier.weight(1f), color = Soft, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(trailing, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Drag along the curve and the whole sky follows; let go and it springs back to now. */
@Composable
fun HoursCard(state: SkyState) {
    val place = state.place
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val ahead = remember { Animatable(0f) }
    state.ahead = ahead.value.coerceIn(0f, 24f)
    val measurer = rememberTextMeasurer()
    val steps = (0..24 step 4).toList()
    val icons = steps.map { rememberVectorPainter(state.sky.icon(place.sunHeight(state.baseHour + it) < 0)) }
    val bold = TextStyle(color = Color.White, fontFamily = Hanken, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    val plain = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 13.sp)

    Column(Modifier.padding(vertical = 16.dp)) {
        Box(Modifier.padding(horizontal = 18.dp)) {
            CardTitle(Icons.Clock, "Next 24 hours", if (state.ahead < .08f) "" else clock(state.hour))
        }
        Canvas(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = "Temperature for the next 24 hours. Drag to see each hour." }
                .pointerInput(Unit) {
                    fun at(x: Float) = ((x - 26.dp.toPx()) / (size.width - 52.dp.toPx())).coerceIn(0f, 1f) * 24
                    var last = 0
                    fun back() = scope.launch { ahead.animateTo(0f, spring(.72f, 95f)) }
                    detectHorizontalDragGestures(
                        onDragStart = { p -> scope.launch { ahead.animateTo(at(p.x), spring(.9f, 600f)) } },
                        onDragEnd = { back() },
                        onDragCancel = { back() },
                    ) { change, _ ->
                        change.consume()
                        val h = at(change.position.x)
                        if (h.roundToInt() != last) {
                            last = h.roundToInt()
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                        scope.launch { ahead.animateTo(h, spring(.9f, 900f)) }
                    }
                },
        ) {
            val base = state.baseHour
            val temps = FloatArray(97) { place.temp(base + it / 4f) }
            val lo = temps.min(); val hi = temps.max()
            val inset = 26.dp.toPx()
            fun x(u: Float) = inset + u / 24 * (size.width - 2 * inset)
            fun y(u: Float) = 88.dp.toPx() - (place.temp(base + u) - lo) / (hi - lo).coerceAtLeast(.1f) * 32.dp.toPx()
            val floor = 114.dp.toPx()

            val curve = Path().apply {
                moveTo(x(0f), y(0f))
                for (i in 1..96) lineTo(x(i / 4f), y(i / 4f))
            }
            val area = Path().apply {
                addPath(curve); lineTo(x(24f), floor); lineTo(x(0f), floor); close()
            }
            drawPath(area, Brush.verticalGradient(listOf(Color.White.copy(.32f), Color.Transparent), 50.dp.toPx(), floor))
            drawPath(curve, Color.White, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))

            steps.forEachIndexed { i, h ->
                val u = h.toFloat()
                val s = 22.dp.toPx()
                translate(x(u) - s / 2, 0f) { with(icons[i]) { draw(Size(s, s)) } }
                val t = measurer.measure(degrees(place.temp(base + u)), bold)
                drawText(t, topLeft = Offset(x(u) - t.size.width / 2, y(u) - 10.dp.toPx() - t.size.height))
                val label = if (h == 0) "Now" else "%02d".format(Place.wrap(base + u).toInt())
                val l = measurer.measure(label, plain)
                drawText(l, topLeft = Offset(x(u) - l.size.width / 2, 120.dp.toPx()))
            }
            val u = state.ahead
            drawLine(Color.White.copy(.6f), Offset(x(u), y(u)), Offset(x(u), floor), 1.5.dp.toPx())
            drawCircle(Color(0xFF23385A), 8.5.dp.toPx(), Offset(x(u), y(u)))
            drawCircle(Color.White, 6.dp.toPx(), Offset(x(u), y(u)))
        }
    }
}

@Composable
fun DaysCard(days: List<Day>) {
    val lo = days.minOf { it.low }; val hi = days.maxOf { it.high }
    var open by remember { mutableIntStateOf(-1) }
    val haptics = LocalHapticFeedback.current
    Column(Modifier.padding(18.dp, 16.dp, 18.dp, 8.dp)) {
        CardTitle(Icons.CalendarBlank, "7 days")
        Spacer(Modifier.height(6.dp))
        days.forEachIndexed { i, d ->
            Column(
                Modifier
                    .animateContentSize(spring(.8f, 380f))
                    .clickable(null, null, onClickLabel = "Show details") {
                        open = if (open == i) -1 else i
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    },
            ) {
                Row(Modifier.height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(d.name, Modifier.width(52.dp), fontWeight = FontWeight.Medium, maxLines = 1)
                    Icon(d.sky.icon(false), d.sky.label, Modifier.size(23.dp))
                    Text(degrees(d.low), Modifier.width(38.dp), color = Soft, textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
                    Canvas(Modifier.weight(1f).height(5.dp)) {
                        val r = CornerRadius(size.height / 2)
                        drawRoundRect(Color.White.copy(.16f), cornerRadius = r)
                        val a = (d.low - lo) / (hi - lo) * size.width
                        val b = (d.high - lo) / (hi - lo) * size.width
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(Color(0xFF8FD0FF), Color(0xFFFFE08A)), a, b),
                            Offset(a, 0f), Size(b - a, size.height), r,
                        )
                    }
                    Text(degrees(d.high), Modifier.width(38.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
                }
                if (open == i) Row(Modifier.padding(bottom = 14.dp)) {
                    Detail("Wind", "${d.wind} m/s", Modifier.weight(1f))
                    Detail("Rain or snow", "${d.mm} mm", Modifier.weight(1f))
                    Detail("Sky", d.sky.label, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Detail(label: String, value: String, modifier: Modifier) = Column(modifier) {
    Text(label, color = Soft, fontSize = 13.sp)
    Text(value, fontSize = 15.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun WindCard(state: SkyState) {
    val place = state.place
    Row(Modifier.padding(18.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            CardTitle(Icons.Wind, "Wind")
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
                Text("${state.wind.roundToInt()}", Modifier.alignByBaseline(), fontSize = 40.sp, fontWeight = FontWeight.Medium)
                Text(" m/s", Modifier.alignByBaseline(), fontWeight = FontWeight.Medium)
            }
            Text(
                "Gusts ${(state.wind * place.gust / place.wind).roundToInt()} m/s, from the ${compassName(place.windFrom)}",
                Modifier.widthIn(max = 190.dp).padding(top = 2.dp), color = Soft, fontSize = 14.sp, lineHeight = 19.sp,
            )
        }
        Spacer(
            Modifier.size(112.dp).drawBehind {
                state.tick
                val c = center
                val out = size.minDimension / 2
                for (i in 0 until 24) rotate(i * 15f, c) {
                    val main = i % 6 == 0
                    drawLine(
                        Color.White.copy(if (main) .95f else .4f), Offset(c.x, c.y - out),
                        Offset(c.x, c.y - out + (if (main) 11 else 6).dp.toPx()), (if (main) 2 else 1).dp.toPx(), StrokeCap.Round,
                    )
                }
                rotate(state.needle.x, c) {
                    val k = out / 42
                    drawPath(
                        Path().apply {
                            moveTo(c.x, c.y - 28 * k); lineTo(c.x + 8 * k, c.y - 10 * k); lineTo(c.x + 2 * k, c.y - 10 * k)
                            lineTo(c.x + 2 * k, c.y + 26 * k); lineTo(c.x - 2 * k, c.y + 26 * k); lineTo(c.x - 2 * k, c.y - 10 * k)
                            lineTo(c.x - 8 * k, c.y - 10 * k); close()
                        },
                        Color.White,
                    )
                }
            },
        )
    }
}

/** The temperature as whole degrees; recomposes only when the number changes. */
@Composable
fun rememberTemperature(state: SkyState): String {
    val t by remember(state) { derivedStateOf { degrees(state.place.temp(state.hour)) } }
    return t
}
