package live.forza.horizon.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import live.forza.horizon.data.Curve
import live.forza.horizon.data.Day
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeIcon
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.compassShort
import live.forza.horizon.data.degrees
import live.forza.horizon.data.fineDegrees
import live.forza.horizon.data.distanceNumber
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.pressureNumber
import live.forza.horizon.data.rainText
import live.forza.horizon.data.shown
import live.forza.horizon.data.windNumber
import live.forza.horizon.data.windText
import live.forza.horizon.sky.SkyState

@Composable
fun CardTitle(icon: ImageVector, text: String, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = Soft)
        Spacer(Modifier.width(7.dp))
        Text(text, Modifier.weight(1f), color = Soft, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        trailing()
    }
}

@Composable
private fun Big(value: String, unit: String = "") = Row(Modifier.padding(top = 6.dp)) {
    Text(value, Modifier.alignByBaseline(), fontSize = 30.sp, fontWeight = FontWeight.Medium, letterSpacing = (-.5).sp)
    if (unit.isNotEmpty()) Text(" $unit", Modifier.alignByBaseline(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 2.dp), color = Soft, fontSize = 13.sp, lineHeight = 17.sp)

/** Drag along the curve and the whole sky follows; let go and it springs back to now. */
@Composable
fun HoursCard(state: SkyState) {
    val w = state.weather
    val scope = rememberCoroutineScope()
    val ahead = remember { Animatable(0f) }
    LaunchedEffect(ahead.value) { state.ahead = ahead.value.coerceIn(0f, 24f) }
    val measurer = rememberTextMeasurer()
    val steps = (0..24 step 4).toList()
    val icons = steps.map {
        val t = state.now + it * 3600
        val code = if (it == 0) w.code else w.hour(t).code
        painterResource(codeIcon(code, Sun.height(state.spot, t) < 0))
    }
    val arrow = rememberVectorPainter(Icons.NavigationArrow)
    val bold = TextStyle(color = Color.White, fontFamily = Hanken, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    val plain = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 13.sp)
    val show = Prefs.curve
    // The new curve grows out of the floor.
    val grow = remember { Animatable(1f) }
    LaunchedEffect(show) {
        if (grow.value < 1f || grow.targetValue == 1f) { grow.snapTo(.25f); grow.animateTo(1f, spring(.72f, 260f)) }
    }

    /** What the curve says at a moment, in words. */
    fun says(t: Double) = when (show) {
        Curve.Temp -> fineDegrees(w.tempAt(t, state.now))
        Curve.Rain -> w.hour(t).let { if (it.mm < .05f) "Dry" else rainText(it.mm) }
        Curve.Wind -> "${windNumber(w.windAt(t, state.now))}, gusts ${windText(w.gustAt(t, state.now))}"
    }

    Column(Modifier.padding(top = 10.dp, bottom = 16.dp)) {
        Row(Modifier.padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.ahead > .08f) Text(
                "${clock(state.time, w.offset)}   ${says(state.time)}", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            ) else Box(Modifier.weight(1f)) { CardTitle(Icons.Clock, "Next 24 hours") }
            for ((c, icon) in listOf(Curve.Temp to Icons.ThermometerSimple, Curve.Rain to Icons.Drop, Curve.Wind to Icons.Wind)) Box(
                Modifier.size(44.dp, 40.dp).selectable(show == c, null, null, role = Role.Tab) { if (show != c) { Feel.tap(); Prefs.curve = c } },
                Alignment.Center,
            ) {
                Box(Modifier.size(38.dp, 30.dp).background(Color.White.copy(if (show == c) .24f else 0f), RoundedRectangle(15.dp)), Alignment.Center) {
                    Icon(icon, c.label, Modifier.size(18.dp), tint = if (show == c) Color.White else Soft)
                }
            }
        }
        Canvas(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = "${show.label} for the next 24 hours. Drag to see each hour." }
                .pointerInput(Unit) {
                    fun at(x: Float) = ((x - 26.dp.toPx()) / (size.width - 52.dp.toPx())).coerceIn(0f, 1f) * 24
                    var last = 0
                    fun back() = scope.launch { ahead.animateTo(0f, spring(.72f, 95f)) }
                    detectHorizontalDragGestures(
                        onDragStart = { p -> Feel.tap(); scope.launch { ahead.animateTo(at(p.x), spring(.9f, 600f)) } },
                        onDragEnd = { back() },
                        onDragCancel = { back() },
                    ) { change, _ ->
                        change.consume()
                        val h = at(change.position.x)
                        if (h.roundToInt() != last) {
                            val from = state.now + last * 3600.0
                            last = h.roundToInt()
                            val to = state.now + last * 3600.0
                            val live = state.weather
                            val change1 = when (Prefs.curve) {
                                Curve.Temp -> abs(live.tempAt(to, state.now) - live.tempAt(from, state.now)) * .5f
                                Curve.Rain -> live.hour(to).mm * .4f
                                Curve.Wind -> abs(live.gustAt(to, state.now) - live.gustAt(from, state.now)) * .15f
                            }
                            // Sunrise and sunset click; other hours tick harder when more changes.
                            if ((Sun.height(state.spot, from) < 0) != (Sun.height(state.spot, to) < 0)) Feel.mark()
                            else Feel.notch((.25f + change1).coerceAtMost(.8f))
                        }
                        scope.launch { ahead.animateTo(h, spring(.9f, 900f)) }
                    }
                },
        ) {
            val base = state.now
            val inset = 26.dp.toPx()
            val floor = 114.dp.toPx()
            fun x(u: Float) = inset + u / 24 * (size.width - 2 * inset)
            fun value(u: Float) = when (show) {
                Curve.Temp -> w.tempAt(base + u * 3600, base)
                Curve.Rain -> w.hour(base + u * 3600).mm
                Curve.Wind -> w.gustAt(base + u * 3600, base)
            }
            val all = FloatArray(97) { value(it / 4f) }
            val lo = if (show == Curve.Temp) all.min() else 0f
            val hi = if (show == Curve.Temp) maxOf(all.max(), lo + 2) else maxOf(all.max(), if (show == Curve.Rain) 2f else 12f)
            fun y(v: Float): Float {
                val k = (v - lo) / (hi - lo)
                val top = if (show == Curve.Temp) 88.dp.toPx() - k * 32.dp.toPx() else 112.dp.toPx() - k * 58.dp.toPx()
                return floor - (floor - top) * grow.value
            }
            fun line(of: (Float) -> Float) = smoothPath((0..24).map { Offset(x(it.toFloat()), y(of(it.toFloat()))) })
            fun fill(curve: Path, alpha: Float) = drawPath(
                Path().apply { addPath(curve); lineTo(x(24f), floor); lineTo(x(0f), floor); close() },
                Brush.verticalGradient(listOf(Color.White.copy(alpha), Color.Transparent), 50.dp.toPx(), floor),
            )
            val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
            when (show) {
                Curve.Temp -> line(::value).let { fill(it, .32f); drawPath(it, Color.White, style = stroke) }
                // Gusts are the soft shape, the wind itself is the line inside.
                Curve.Wind -> {
                    line(::value).let { fill(it, .34f); drawPath(it, Color.White.copy(.55f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)) }
                    drawPath(line { w.windAt(base + it * 3600, base) }, Color.White, style = stroke)
                }
                Curve.Rain -> {
                    val wide = (x(1f) - x(0f)) * .62f
                    for (h in 0..24) {
                        val hour = w.hour(base + h * 3600)
                        val top = if (hour.mm < .05f) floor - 2.dp.toPx() else minOf(y(hour.mm), floor - 5.dp.toPx())
                        drawRoundRect(
                            if (hour.mm < .05f) Color.White.copy(.28f) else if (Sky.of(hour.code) == Sky.Snow) Color(0xFFC4ECFF) else Color(0xFF54BDFF),
                            Offset(x(h.toFloat()) - wide / 2, top), Size(wide, floor - top), CornerRadius(minOf(wide / 2, 3.dp.toPx())),
                        )
                    }
                }
            }
            steps.forEachIndexed { i, h ->
                val u = h.toFloat()
                if (show == Curve.Wind) {
                    val from = if (h == 0) w.windFrom else w.hour(base + u * 3600).from
                    val s = 16.dp.toPx()
                    // The arrow points where the wind goes. The icon itself points up and left.
                    if (from != null) translate(x(u) - s / 2, 3.dp.toPx()) { rotate(from + 225, Offset(s / 2, s / 2)) { with(arrow) { draw(Size(s, s)) } } }
                } else {
                    val s = 27.dp.toPx()
                    translate(x(u) - s / 2, -3.dp.toPx()) { with(icons[i]) { draw(Size(s, s)) } }
                }
                val v = value(u)
                val text = when (show) {
                    Curve.Temp -> degrees(v)
                    Curve.Rain -> if (v < .05f) "" else rainText(v).substringBefore(' ')
                    Curve.Wind -> windNumber(v)
                }
                val t = measurer.measure(text, bold)
                val above = if (show == Curve.Temp) 10.dp.toPx() else 4.dp.toPx()
                drawText(t, topLeft = Offset(x(u) - t.size.width / 2, (y(v) - above - t.size.height).coerceAtLeast(24.dp.toPx())), alpha = grow.value.coerceIn(0f, 1f))
                val l = measurer.measure(if (h == 0) "Now" else hourLabel(hourOf(base + u * 3600, w.offset)), plain)
                drawText(l, topLeft = Offset(x(u) - l.size.width / 2, 120.dp.toPx()))
            }
            val u = state.ahead
            val dot = when (show) {
                Curve.Temp -> y(value(u))
                Curve.Wind -> y(w.windAt(base + u * 3600, base))
                Curve.Rain -> floor
            }
            drawLine(Color.White.copy(.6f), Offset(x(u), if (show == Curve.Rain) 50.dp.toPx() else dot), Offset(x(u), floor), 1.5.dp.toPx(), alpha = if (show == Curve.Rain && u < .05f) 0f else 1f)
            drawCircle(Color(0xFF23385A), 8.5.dp.toPx(), Offset(x(u), dot))
            drawCircle(Color.White, 6.dp.toPx(), Offset(x(u), dot))
        }
    }
}

/** A smooth line through every point that never swings past them. */
internal fun smoothPath(p: List<Offset>, path: Path = Path(), start: Boolean = true): Path {
    if (start) path.moveTo(p[0].x, p[0].y) else path.lineTo(p[0].x, p[0].y)
    val slope = List(p.size - 1) { (p[it + 1].y - p[it].y) / (p[it + 1].x - p[it].x) }
    fun tangent(i: Int): Float {
        val a = slope.getOrElse(i - 1) { slope.first() }
        val b = slope.getOrElse(i) { slope.last() }
        return if (a * b <= 0) 0f else 2 * a * b / (a + b)
    }
    for (i in 1 until p.size) {
        val d = (p[i].x - p[i - 1].x) / 3
        path.cubicTo(p[i - 1].x + d, p[i - 1].y + tangent(i - 1) * d, p[i].x - d, p[i].y - tangent(i) * d, p[i].x, p[i].y)
    }
    return path
}

internal val Warm = Color(0xFFFFE08A)
internal val Cold = Color(0xFF8FD0FF)

@Composable
fun DaysCard(state: SkyState) {
    val days = state.weather.days
    var curve by remember { mutableStateOf(false) }
    Column(Modifier.padding(18.dp, 12.dp, 18.dp, 8.dp)) {
        CardTitle(Icons.CalendarBlank, "7 days") {
            Switcher(curve) { if (curve != it) Feel.land(); curve = it }
        }
        AnimatedContent(
            curve,
            transitionSpec = {
                (fadeIn(tween(260, 90)) togetherWith fadeOut(tween(140))) using SizeTransform(clip = true) { _, _ -> spring(.82f, 320f) }
            },
            label = "days",
        ) { if (it) DaysCurve(days) else DaysBars(state, days) }
    }
}

@Composable
private fun Switcher(right: Boolean, set: (Boolean) -> Unit) {
    val x by animateDpAsState(if (right) 62.dp else 0.dp, spring(.62f, 420f), label = "switch")
    Box(Modifier.offset(x = 8.dp).background(Color.White.copy(.12f), RoundedRectangle(18.dp)).padding(3.dp)) {
        Box(Modifier.offset(x = x).size(62.dp, 30.dp).background(Color.White.copy(.24f), RoundedRectangle(15.dp)))
        Row {
            for ((label, on) in listOf("Bars" to false, "Curve" to true)) Box(
                Modifier.size(62.dp, 30.dp).clickable(null, null, role = Role.Tab) { set(on) }, Alignment.Center,
            ) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun DaysBars(state: SkyState, days: List<Day>) {
    val lo = days.minOf { it.low }; val hi = days.maxOf { it.high }
    var open by remember { mutableIntStateOf(-1) }
    Column(Modifier.padding(top = 6.dp)) {
        days.forEachIndexed { i, d ->
            Column(
                Modifier
                    .animateContentSize(spring(.8f, 380f))
                    .clickable(null, null, onClickLabel = "Show details") {
                        open = if (open == i) -1 else i
                        Feel.tap()
                    },
            ) {
                Row(Modifier.height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(d.name, Modifier.width(52.dp), fontWeight = FontWeight.Medium, maxLines = 1)
                    Image(painterResource(codeIcon(d.code, false)), codeLabel(d.code, false), Modifier.size(28.dp))
                    Text(degrees(d.low), Modifier.width(38.dp), color = Soft, textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
                    Canvas(Modifier.weight(1f).height(5.dp)) {
                        val r = CornerRadius(size.height / 2)
                        drawRoundRect(Color.White.copy(.16f), cornerRadius = r)
                        val span = (hi - lo).coerceAtLeast(1f)
                        val a = (d.low - lo) / span * size.width
                        val b = ((d.high - lo) / span * size.width).coerceAtLeast(a + size.height)
                        drawRoundRect(Brush.horizontalGradient(listOf(Cold, Warm), a, b), Offset(a, 0f), Size(b - a, size.height), r)
                    }
                    Text(degrees(d.high), Modifier.width(38.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
                }
                if (open == i) DayHours(state, d)
                if (open == i) Row(Modifier.padding(bottom = 14.dp)) {
                    Detail("Wind", windText(d.wind), Modifier.weight(1f))
                    Detail("Rain or snow", rainText(d.mm), Modifier.weight(1f))
                    val m = ((d.sunset - d.sunrise) / 60).toInt().coerceAtLeast(0)
                    Detail("Daylight", "${m / 60} h ${m % 60} min", Modifier.weight(1f))
                }
            }
        }
    }
}

/** Every hour of one day, side by side. Another day than today starts at 6 in the morning. */
@Composable
private fun DayHours(state: SkyState, day: Day) {
    val w = state.weather
    val hours = remember(w, day) { w.hoursOf(day, state.now) }
    if (hours.isEmpty()) return
    val wide = 50.dp
    val px = with(LocalDensity.current) { wide.roundToPx() }
    val scroll = rememberScrollState(if (hours.size < 24) 0 else 6 * px)
    var room by remember { mutableIntStateOf(0) }
    LaunchedEffect(scroll) {
        snapshotFlow { (scroll.value + px / 2) / px }.drop(1).collect { if (scroll.isScrollInProgress) Feel.notch(.1f) }
    }
    Row(
        Modifier
            .padding(top = 2.dp, bottom = 14.dp)
            .fillMaxWidth()
            .onSizeChanged { room = it.width }
            .horizontalScroll(scroll),
    ) {
        hours.forEachIndexed { i, h ->
            val night = Sun.height(state.spot, h.time.toDouble()) < 0
            Column(
                Modifier.width(wide).graphicsLayer {
                    // Fades out at the ends, where there is more to see.
                    val left = (i * px - scroll.value).toFloat()
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = if (room == 0) 1f else (1 + minOf(left, room - left - px) / px * 1.4f).coerceIn(0f, 1f)
                }.clearAndSetSemantics {
                    contentDescription = "${clock(h.time.toDouble(), w.offset)}, ${codeLabel(h.code, night)}, ${degrees(h.temp)}, ${rainText(h.mm)}" +
                        (h.wind?.let { ", wind ${windText(it)}" } ?: "")
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(hourLabel(hourOf(h.time.toDouble(), w.offset)), color = Soft, fontSize = 13.sp, maxLines = 1)
                Image(painterResource(codeIcon(h.code, night)), null, Modifier.padding(vertical = 5.dp).size(28.dp))
                Text(degrees(h.temp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (h.mm < .05f) "" else rainText(h.mm).substringBefore(' '),
                    color = Color(0xFF9AD8FF), fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium,
                )
                if (h.wind != null) Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                    // The arrow points where the wind goes. The icon itself points up and left.
                    if (h.from != null) Icon(Icons.NavigationArrow, null, Modifier.size(10.dp).graphicsLayer { rotationZ = h.from + 180 + 45 }, tint = Soft)
                    Text(windNumber(h.wind), color = Soft, fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
private fun DaysCurve(days: List<Day>) {
    val measurer = rememberTextMeasurer()
    val icons = days.map { painterResource(codeIcon(it.code, false)) }
    val style = TextStyle(color = Color.White, fontFamily = Hanken, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val draw = remember { Animatable(0f) }
    LaunchedEffect(Unit) { draw.animateTo(1f, tween(900, 120)) }
    Canvas(
        Modifier.padding(top = 14.dp, bottom = 6.dp).fillMaxWidth().height(208.dp).semantics {
            contentDescription = days.joinToString { "${it.name}: ${degrees(it.low)} to ${degrees(it.high)}" }
        },
    ) {
        val lo = days.minOf { it.low }; val hi = days.maxOf { it.high }
        val wide = size.width + 20.dp.toPx()
        fun x(i: Int) = wide * (i + .5f) / days.size - 10.dp.toPx()
        fun y(t: Float) = 164.dp.toPx() - (t - lo) / (hi - lo).coerceAtLeast(1f) * 70.dp.toPx()
        val tops = days.mapIndexed { i, d -> Offset(x(i), y(d.high)) }
        val lows = days.mapIndexed { i, d -> Offset(x(i), y(d.low)) }
        val brush = Brush.verticalGradient(listOf(Warm, Cold), 94.dp.toPx(), 166.dp.toPx())
        drawPath(smoothPath(lows.reversed(), smoothPath(tops), false).apply { close() }, brush, alpha = .26f * draw.value)
        for (line in listOf(smoothPath(tops), smoothPath(lows))) {
            val m = PathMeasure().apply { setPath(line, false) }
            val part = Path()
            m.getSegment(0f, m.length * draw.value, part, true)
            drawPath(part, brush, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
        days.forEachIndexed { i, d ->
            fun label(text: String, y: Float, soft: Boolean = false) {
                val t = measurer.measure(text, if (soft) style.copy(color = Soft) else style)
                drawText(t, topLeft = Offset(x(i) - t.size.width / 2, y))
            }
            label(d.name, 0f)
            val s = 28.dp.toPx()
            translate(x(i) - s / 2, 22.dp.toPx()) { with(icons[i]) { draw(Size(s, s)) } }
            label(degrees(d.high), y(d.high) - 27.dp.toPx())
            label(degrees(d.low), y(d.low) + 7.dp.toPx(), true)
        }
    }
}

private val Scale = listOf(Color(0xFF7FE3B0), Warm, Color(0xFFFFB36B), Color(0xFFFF7F7A), Color(0xFFC79BFF))

@Composable
fun AirCard(state: SkyState) {
    val aqi = state.weather.aqi
    val uv = state.weather.hour(state.now).uv.roundToInt()
    Column(Modifier.padding(18.dp, 16.dp)) {
        CardTitle(Icons.Leaf, "Air")
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1.7f)) {
                // European index: each band is 20 wide.
                Big(aqi?.toString() ?: "\u2013", if (aqi == null) "No data" else listOf("Good", "Fair", "Moderate", "Poor", "Very poor")[(aqi / 20).coerceIn(0, 4)])
                Ticks(30, (aqi ?: 0) / 100f) { Scale[it / 6] }
                Small("Air quality index")
            }
            Column(Modifier.weight(1f)) {
                Big("$uv", if (uv < 3) "Low" else if (uv < 6) "Medium" else "High")
                Ticks(11, uv / 11f) { Scale[if (it < 3) 0 else if (it < 6) 1 else if (it < 8) 2 else 3] }
                Small("UV index now")
            }
        }
    }
}

@Composable
private fun Ticks(count: Int, value: Float, color: (Int) -> Color) {
    val v by animateFloatAsState(value.coerceIn(0f, 1f), spring(.6f, 90f), label = "ticks")
    Canvas(Modifier.padding(top = 8.dp, bottom = 4.dp).fillMaxWidth().height(26.dp)) {
        val gap = 3.dp.toPx()
        val w = (size.width - gap * (count - 1)) / count
        val at = v * (count - 1)
        for (i in 0 until count) {
            val near = (1 - abs(i - at)).coerceIn(0f, 1f)
            val h = (if (i <= at) 18.dp.toPx() else 12.dp.toPx()).let { it + (size.height - it) * near }
            drawRoundRect(color(i), Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(w / 2), alpha = if (i <= at + .5f) 1f else .28f)
        }
    }
}

private val Pad = Modifier.padding(18.dp, 16.dp)

@Composable
fun WindCard(state: SkyState) = Box(Modifier.fillMaxSize()) {
    val w = state.weather
    Column(Pad) {
        CardTitle(Icons.Wind, "Wind")
        Big(windNumber(w.wind), Prefs.wind.label)
        Small("Gusts ${windNumber(w.gust)}\nFrom ${compassShort(w.windFrom)}")
    }
    Canvas(Modifier.align(Alignment.BottomEnd).padding(12.dp).size(82.dp)) {
        state.tick
        val c = center
        val out = size.minDimension / 2
        val k = out / 42
        for (i in 0 until 24) rotate(i * 15f, c) {
            val main = i % 6 == 0
            drawLine(
                Color.White.copy(if (main) .95f else .4f), Offset(c.x, c.y - 41 * k), Offset(c.x, c.y - (if (main) 33 else 37) * k),
                (if (main) 2 else 1).dp.toPx(), StrokeCap.Round,
            )
        }
        rotate(state.needle.x, c) {
            fun o(x: Int, y: Int) = Offset(c.x + x * k, c.y + y * k)
            drawPath(polygon(listOf(o(0, -30), o(8, -12), o(2, -12), o(2, 28), o(-2, 28), o(-2, -12), o(-8, -12))), Color.White)
        }
    }
}

private fun polygon(p: List<Offset>) = Path().apply {
    moveTo(p[0].x, p[0].y)
    for (i in 1 until p.size) lineTo(p[i].x, p[i].y)
    close()
}

@Composable
fun SunCard(state: SkyState) = Box(Modifier.fillMaxSize()) {
    val w = state.weather
    val events = w.days.flatMap { listOf(it.sunrise to "Sunrise", it.sunset to "Sunset") }.filter { it.first > 0 }
    val next = events.firstOrNull { it.first > state.now }
    Canvas(Modifier.fillMaxSize()) {
        val top = size.height - 74.dp.toPx()
        fun y(t: Float): Float {
            val f = if (t < .5f) t * 2 else 2 - t * 2
            return top + (62 - 50 * f * f * (3 - 2 * f)).dp.toPx()
        }
        val arc = Path().apply {
            moveTo(0f, y(0f))
            for (i in 1..40) lineTo(size.width * i / 40, y(i / 40f))
        }
        drawPath(arc, Color.White.copy(.45f), style = Stroke(2.dp.toPx()))
        // The arc crosses this line where the sun rises and sets.
        val line = y(.3f)
        drawLine(Color.White.copy(.3f), Offset(0f, line), Offset(size.width, line), 1.dp.toPx())
        val t = state.time
        val day = w.days.minByOrNull { abs((it.sunrise + it.sunset) / 2 - t) } ?: return@Canvas
        val length = (day.sunset - day.sunrise).toDouble().coerceIn(60.0, 86340.0)
        val p = (t - day.sunrise) / length
        val night = (86400 - length) / 2
        val at = when {
            p < 0 -> .3 - (day.sunrise - t) / night * .3
            p > 1 -> .7 + (t - day.sunset) / night * .3
            else -> .3 + p * .4
        }.toFloat().coerceIn(.05f, .95f)
        val c = Offset(at * size.width, y(at))
        val a = if (p in 0.0..1.0) 1f else .5f
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFCF6A).copy(.6f * a), Color.Transparent), c, 26.dp.toPx()), 26.dp.toPx(), c)
        drawCircle(Warm, 8.dp.toPx(), c, alpha = a)
    }
    Column(Pad) {
        CardTitle(Icons.SunHorizon, "Sun")
        Big(next?.let { clock(it.first.toDouble(), w.offset) } ?: "\u2013")
        Small(next?.second ?: "No sunrise this week")
    }
}

@Composable
fun HumidityCard(state: SkyState) = Box(Modifier.fillMaxSize()) {
    val w = state.weather
    val level by animateFloatAsState(w.humidity / 100f, spring(.6f, 60f), label = "humidity")
    Canvas(Modifier.fillMaxSize().clip(CardShape)) {
        state.tick
        wave(state, level, -7f, 3.4f, 1.5f, .7f, Color(0x339FD4FF))
        wave(state, level, 0f, 2.6f, 2.1f, 1f, Color(0x4D8CC8FF))
    }
    Column(Pad) {
        CardTitle(Icons.Drop, "Humidity")
        Big("${w.humidity}", "%")
        Small("Dew point ${degrees(w.hour(state.now).dew)}")
    }
}

/** Water that keeps moving and tilts when the list is scrolled. */
private fun DrawScope.wave(s: SkyState, level: Float, lift: Float, height: Float, speed: Float, tilt: Float, color: Color) {
    val y0 = size.height * (1 - level * .62f)
    val path = Path().apply {
        moveTo(0f, size.height)
        for (i in 0..24) {
            val ripple = sin(i * .38f + s.clock * speed + lift) * (height + abs(s.slosh.x) * .18f)
            lineTo(size.width * i / 24, y0 + (lift + ripple + s.slosh.x * (i / 12f - 1) * tilt).dp.toPx())
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, color)
}

@Composable
fun PressureCard(state: SkyState) = Box(Modifier.fillMaxSize()) {
    val w = state.weather
    val change = w.hour(state.now + 3 * 3600).hPa - w.hour(state.now).hPa
    val fill by animateFloatAsState(((w.pressure - 950) / 100).coerceIn(.02f, 1f), spring(.6f, 60f), label = "pressure")
    Column(Pad) {
        CardTitle(Icons.Gauge, "Pressure")
        Big(pressureNumber(w.pressure), Prefs.pressure.label)
        Small(if (change > 1) "Rising" else if (change < -1) "Falling" else "Steady")
    }
    Canvas(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).size(104.dp, 52.dp)) {
        val s = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
        val box = Size(size.width - s.width, size.width - s.width)
        val at = Offset(s.width / 2, s.width / 2)
        drawArc(Color.White.copy(.3f), 180f, 180f, false, at, box, style = s)
        drawArc(Color.White, 180f, 180f * fill, false, at, box, style = s)
    }
}

@Composable
fun FeelsCard(state: SkyState) = Box(Modifier.fillMaxSize()) {
    val w = state.weather
    val gap = shown(w.feels) - shown(w.temp)
    fun at(t: Float) = ((t + 25) / 65).coerceIn(.04f, .96f)
    val feels by animateFloatAsState(at(w.feels), spring(.5f, 90f), label = "feels")
    Column(Pad) {
        CardTitle(Icons.ThermometerSimple, "Feels like")
        Big(degrees(w.feels))
        Small(
            if (gap < 0) "${-gap}° colder than the air" else if (gap > 0) "$gap° warmer than the air" else "Same as the air",
            Modifier.widthIn(max = 96.dp),
        )
    }
    Canvas(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp).size(22.dp, 104.dp)) {
        val tube = 8.dp.toPx()
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFFFFD27A), Color.White, Color(0xFF86C5FF))),
            Offset((size.width - tube) / 2, 0f), Size(tube, size.height), CornerRadius(tube / 2),
        )
        val air = size.height * (1 - at(w.temp))
        drawLine(Color.White.copy(.85f), Offset(0f, air), Offset(size.width, air), 3.dp.toPx(), StrokeCap.Round)
        val c = Offset(center.x, size.height * (1 - feels))
        drawCircle(Color.Black.copy(.25f), 12.dp.toPx(), c + Offset(0f, 1.dp.toPx()))
        drawCircle(Color.White, 11.dp.toPx(), c)
    }
}

@Composable
fun VisibilityCard(state: SkyState) = Box(Modifier.fillMaxSize()) {
    val km = state.weather.hour(state.now).km
    val far by animateFloatAsState((km / 70).coerceIn(.02f, .3f), label = "far")
    val mid by animateFloatAsState((km / 40).coerceIn(.04f, .3f), label = "mid")
    Canvas(Modifier.fillMaxSize().clip(CardShape)) {
        val top = size.height - 78.dp.toPx()
        fun hills(alpha: Float, vararg p: Pair<Float, Float>) = drawPath(
            Path().apply {
                moveTo(0f, size.height)
                for ((x, y) in p) lineTo(x * size.width, top + y.dp.toPx())
                lineTo(size.width, size.height); close()
            },
            Color.White, alpha,
        )
        hills(far, 0f to 40f, .22f to 14f, .39f to 34f, .62f to 4f, 1f to 44f)
        hills(mid, 0f to 52f, .19f to 40f, .46f to 56f, .72f to 32f, 1f to 54f)
        hills(.3f, 0f to 62f, .2f to 57f, .5f to 65f, .8f to 67f, 1f to 60f)
    }
    Column(Pad) {
        CardTitle(Icons.Eye, "Visibility")
        Big(distanceNumber(km), Prefs.distance.label)
        Small(if (km < 1) "Very poor" else if (km < 5) "Poor" else if (km < 15) "Moderate" else "Very good")
    }
}

/** Up to three short tips, most important first. */
private fun tips(state: SkyState): List<Triple<ImageVector, String, String>> {
    val w = state.weather
    val feels = degrees(w.feels)
    val soon = (0..5).map { w.hour(state.now + it * 3600) }
    val skies = soon.map { Sky.of(it.code) }
    return buildList {
        if (Sky.Thunder in skies) add(Triple(Icons.Lightning, "Stay indoors", "Thunder in the next hours"))
        if (w.gust >= 18) add(Triple(Icons.CarProfile, "Hold your car door", "Gusts reach ${windText(w.gust)}"))
        if (soon.minOf { it.km } < 1) add(Triple(Icons.Eye, "Drive slowly", "Visibility will be very poor"))
        if (Sky.Snow in skies) add(Triple(Icons.Snowflake, "Clear the car early", "Snow in the next hours"))
        else if (soon.minOf { it.temp } < 1.5f) add(Triple(Icons.Snowflake, "Watch for ice", "The temperature is near or below zero"))
        if (Sky.Rain in skies) {
            if (w.wind >= 9) add(Triple(Icons.UmbrellaSimple, "Wear a rain jacket", "It is too windy for an umbrella"))
            else add(Triple(Icons.UmbrellaSimple, "Take an umbrella", "Rain in the next hours"))
        }
        if (soon.maxOf { it.uv } >= 3) add(Triple(Icons.Sun, "Use sunscreen", "UV index reaches ${soon.maxOf { it.uv }.roundToInt()}"))
        val wear = when {
            w.feels < -8 -> "Dress in warm layers"
            w.feels < 5 -> "Wear a warm coat"
            w.feels < 16 -> "Take a light jacket"
            else -> "Wear light clothes"
        }
        add(Triple(Icons.TShirt, wear, "It feels like $feels"))
        add(Triple(Icons.Wind, if (w.wind < 8) "Good time for a walk" else if (w.wind < 14) "It is windy" else "Expect strong wind", "Wind is ${windText(w.wind)}"))
    }.take(3)
}

@Composable
fun TipsCard(state: SkyState) = Column(Modifier.padding(18.dp, 16.dp)) {
    CardTitle(Icons.Lightbulb, "Before you go out")
    for ((icon, title, text) in tips(state)) Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(Color.White.copy(.12f), RoundedRectangle(15.dp)), Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp))
        }
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
            Text(text, color = Soft, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}
