package live.forza.horizon.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import live.forza.horizon.data.Card
import live.forza.horizon.data.Hour
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Store
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.compassName
import live.forza.horizon.data.degrees
import live.forza.horizon.data.distanceNumber
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.pressureNumber
import live.forza.horizon.data.windNumber
import live.forza.horizon.sky.SkyState

/** One thing the forecast knows for every hour, and how to show it. */
class Metric(
    val title: String, val icon: ImageVector, val now: String, val unit: String,
    /** The one thing worth knowing about the next day. */
    val line: String, val about: String,
    val colors: List<Color>, val show: (Float) -> String,
    /** Limits the scale always holds, and the smallest height it can have. */
    val from: Float? = null, val to: Float? = null, val span: Float = 1f,
    val also: Pair<String, (Hour) -> Float?>? = null,
    val value: (Hour) -> Float?,
)

/** Cards that open. */
val opens = setOf(Card.Aurora, Card.Air, Card.Wind, Card.Sun, Card.Humidity, Card.Pressure, Card.Feels, Card.Visibility)

private val Blues = listOf(Color(0xFFCBE9FF), Color(0xFF54BDFF))

fun metrics(card: Card, w: Weather, now: Double): List<Metric> {
    val day = w.hours.filter { it.time > now && it.time <= now + 24 * 3600 }
    fun at(h: Hour) = dayAndTime(h.time.toDouble(), now, w.offset).replaceFirstChar(Char::lowercase)
    /** "at 21:00", "tomorrow at 05:00" */
    fun on(h: Hour) = at(h).let { if (it.startsWith("tomorrow ")) "tomorrow at ${it.substringAfter(' ')}" else "at $it" }
    val here = w.hour(now)
    if (day.isEmpty()) return emptyList()
    return when (card) {
        Card.Wind -> {
            val top = day.maxBy { it.gust }
            val calmer = day.firstOrNull { it.gust < w.gust * .7f }
            listOf(
                Metric(
                    "Wind", Icons.Wind, windNumber(w.wind), "${Prefs.wind.label} from the ${compassName(w.windFrom)}, gusts ${windNumber(w.gust)}",
                    when {
                        top.gust > w.gust * 1.2f -> "Strongest ${on(top)}, gusts reach ${windNumber(top.gust)}."
                        w.gust > 8 && calmer != null -> "It eases from ${at(calmer)}."
                        else -> "It stays about the same for a day."
                    },
                    "The line is the average wind. The soft shape is the gusts, the short peaks you feel at a corner or on a bridge.",
                    listOf(Color(0xFFFFE08A), Color.White), ::windNumber, from = 0f, span = 12f, also = "gusts" to { it.gust },
                ) { it.wind },
            )
        }
        Card.Humidity -> {
            val top = day.filter { it.humidity != null }.maxByOrNull { it.humidity!! }
            listOf(
                Metric(
                    "Humidity", Icons.Drop, "${w.humidity}", "%, dew point ${degrees(here.dew)}",
                    if (top != null && top.humidity!! > w.humidity + 5) "Most humid ${on(top)}, ${top.humidity.roundToInt()}%." else "It does not rise much in the next day.",
                    "How much water the air holds, compared to the most it can hold. When the temperature falls to the dew point, there is fog, dew or frost.",
                    Blues, { "${it.roundToInt()}" }, from = 0f, to = 100f,
                ) { it.humidity },
            )
        }
        Card.Pressure -> {
            val later = w.hour(now + 12 * 3600)
            val change = later.hPa - w.pressure
            val low = day.minBy { it.hPa }
            listOf(
                Metric(
                    "Pressure", Icons.Gauge, pressureNumber(w.pressure), Prefs.pressure.label,
                    when {
                        change < -8 -> "It falls fast. Expect wind and rain or snow."
                        change < -2 -> "It falls slowly, lowest ${on(low)}."
                        change > 8 -> "It rises fast. The weather settles, but it can be windy."
                        change > 2 -> "It rises slowly. The weather settles."
                        else -> "It is steady."
                    },
                    "The weight of the air above, as if this place were at sea level. The number itself matters less than how fast it changes.",
                    listOf(Color.White, Color(0xFFB9C7FF)), ::pressureNumber, span = 14f,
                ) { it.hPa },
            )
        }
        Card.Feels -> {
            val cold = day.filter { it.feels != null }.minByOrNull { it.feels!! }
            listOf(
                Metric(
                    "Feels like", Icons.ThermometerSimple, degrees(w.feels), "the air is ${degrees(w.temp)}",
                    if (cold != null && cold.feels!! < w.feels - 1.5f) "Coldest ${on(cold)}, it feels like ${degrees(cold.feels)}." else "It does not feel colder than now in the next day.",
                    "What the air temperature feels like on skin, with the wind, the humidity and the sun. The soft shape is the real temperature.",
                    listOf(Warm, Cold), ::degrees, span = 6f, also = "air" to { it.temp },
                ) { it.feels },
            )
        }
        Card.Visibility -> {
            val low = day.minBy { it.km }
            listOf(
                Metric(
                    "Visibility", Icons.Eye, distanceNumber(here.km), Prefs.distance.label,
                    if (low.km < 5) "Lowest ${on(low)}, ${distanceNumber(low.km)} ${Prefs.distance.label}." else "Good to drive for the next day.",
                    "How far you can see along the ground. Below 1 km is fog.",
                    listOf(Color.White, Color(0xFF9FB2D6)), ::distanceNumber, from = 0f, span = 10f,
                ) { it.km },
            )
        }
        Card.Air -> buildList {
            val clean = day.filter { it.aqi != null }
            if (w.aqi != null && clean.isNotEmpty()) {
                val top = clean.maxBy { it.aqi!! }
                fun name(v: Float) = listOf("good", "fair", "moderate", "poor", "very poor")[(v / 20).toInt().coerceIn(0, 4)]
                add(
                    Metric(
                        "Air quality", Icons.Leaf, "${w.aqi}", name(w.aqi.toFloat()),
                        if (name(top.aqi!!) == name(w.aqi.toFloat())) "It stays ${name(top.aqi)} for a day." else "Worst ${on(top)}, ${name(top.aqi)}.",
                        "The European index, from dust, smoke and gases. Below 20 is good, above 60 is poor.",
                        listOf(Color(0xFFFFD27A), Color(0xFF8EE6B0)), { "${it.roundToInt()}" }, from = 0f, span = 40f,
                    ) { it.aqi },
                )
            }
            val sun = day.maxBy { it.uv }
            add(
                Metric(
                    "UV index", Icons.Sun, "${here.uv.roundToInt()}", if (here.uv < 3) "low" else if (here.uv < 6) "medium" else "high",
                    if (sun.uv < 3) "You don't need sunscreen in the next day." else "Highest ${on(sun)}, ${sun.uv.roundToInt()}. Use sunscreen.",
                    "How fast the sun burns skin. From 3 you need protection.",
                    listOf(Warm, Color.White), { "${it.roundToInt()}" }, from = 0f, span = 4f,
                ) { it.uv },
            )
        }
        else -> emptyList()
    }
}

/** A card grown to a full page. It starts exactly where the card is, and goes back there. */
@Composable
fun Details(card: Card, state: SkyState, from: Rect?, onClose: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val dp = LocalDensity.current.density
    val pageWide = maxWidth
    val pageHigh = maxHeight
    val full = Rect(0f, 0f, maxWidth.value * dp, maxHeight.value * dp)
    val start = from ?: Rect(full.width * .1f, full.height * .5f, full.width * .9f, full.height * .8f)
    val open = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { open.animateTo(1f, spring(.86f, 330f)) }
    fun close() { scope.launch { open.animateTo(0f, spring(1f, 520f)); onClose() } }
    BackHandler { close() }

    val p = open.value
    val left = lerp(start.left, 0f, p)
    val top = lerp(start.top, 0f, p)
    val wide = lerp(start.width, full.width, p).coerceAtLeast(1f)
    val high = lerp(start.height, full.height, p).coerceAtLeast(1f)
    Box(Modifier.fillMaxSize().background(Color.Black.copy((p * .5f).coerceIn(0f, .5f))).pointerInput(Unit) {})
    Box(
        Modifier
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size((wide / dp).dp, (high / dp).dp)
            .graphicsLayer { alpha = (p * 5).coerceIn(0f, 1f) }
            .clip(RoundedRectangle((26 * (1 - p)).coerceAtLeast(0f).dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF1B2B50), Color(0xFF0B1224)))),
        Alignment.TopCenter,
    ) {
        // The page is always laid out at its full size. Only the window onto it grows.
        Column(
            Modifier.requiredSize(pageWide, pageHigh).graphicsLayer { alpha = ((p - .35f) / .5f).coerceIn(0f, 1f) }.statusBarsPadding().sidePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedRectangle(24.dp)).clickable(role = Role.Button) { Feel.tap(); close() }, Alignment.Center) {
                    Icon(Icons.ArrowLeft, "Back", Modifier.size(22.dp))
                }
                Text(card.title, Modifier.padding(start = 6.dp).weight(1f), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Text(state.spot.name, Modifier.padding(end = 12.dp), color = Soft)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp, 4.dp, 16.dp, 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 528.dp), Arrangement.spacedBy(14.dp)) {
                    if (card == Card.Sun) SunPage(state)
                    else if (card == Card.Aurora) Store.get(LocalContext.current).aurora[state.spot.id]?.let { AuroraPage(it, state) }
                    else {
                        val all = remember(card, state.weather) { metrics(card, state.weather, state.now) }
                        for (m in all) MetricPage(m, state, titled = all.size > 1)
                    }
                    state.weather.measured?.takeIf { card in setOf(Card.Wind, Card.Humidity, Card.Pressure, Card.Feels) }?.let {
                        Text(
                            "Now is measured at ${it.name}, ${clock(it.time, state.weather.offset)}. The hours after that are the forecast.",
                            color = Soft, fontSize = 13.sp, lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun Panel(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().background(Color.White.copy(.07f), CardShape).padding(18.dp, 16.dp)) { content() }

@Composable
private fun MetricPage(m: Metric, state: SkyState, titled: Boolean) {
    val w = state.weather
    Column(Modifier.padding(4.dp, 4.dp)) {
        if (titled) CardTitle(m.icon, m.title)
        Row {
            Text(m.now, Modifier.alignByBaseline(), fontSize = 60.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp)
            Text("  ${m.unit}", Modifier.alignByBaseline(), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Text(m.line, Modifier.padding(top = 2.dp), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    }
    Panel { MetricChart(m, state) }
    val days = w.days.map { d -> d to w.hoursOf(d, 0.0).mapNotNull(m.value) }.filter { it.second.size > 3 }
    if (days.size > 1) Panel {
        val high = m.also?.takeIf { it.first == "gusts" }?.second
        val rows = days.map { (d, v) -> Triple(d.name, v.min(), if (high != null) w.hoursOf(d, 0.0).mapNotNull(high).max() else v.max()) }
        val lo = m.from ?: rows.minOf { it.second }
        val hi = m.to ?: maxOf(rows.maxOf { it.third }, lo + m.span)
        for ((name, a, b) in rows) Row(Modifier.height(40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(name, Modifier.width(52.dp), fontWeight = FontWeight.Medium, maxLines = 1)
            Text(m.show(a), Modifier.width(48.dp), color = Soft, textAlign = TextAlign.End)
            Canvas(Modifier.weight(1f).height(5.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(.14f), cornerRadius = r)
                val x0 = (a - lo) / (hi - lo) * size.width
                val x1 = ((b - lo) / (hi - lo) * size.width).coerceAtLeast(x0 + size.height)
                drawRoundRect(Brush.horizontalGradient(m.colors.reversed(), x0, x1), Offset(x0, 0f), Size(x1 - x0, size.height), r)
            }
            Text(m.show(b), Modifier.width(48.dp), fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
        }
    }
    Text(m.about, Modifier.padding(horizontal = 4.dp), color = Soft, fontSize = 14.sp, lineHeight = 20.sp)
}

/** The next day, three days or week. Drag to read any hour. */
@Composable
private fun MetricChart(m: Metric, state: SkyState) {
    val w = state.weather
    var range by remember { mutableIntStateOf(24) }
    val hours = remember(range, w) { w.hours.filter { it.time > state.now - 3600 && it.time <= state.now + range * 3600 && m.value(it) != null } }
    var held by remember(range) { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val small = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 12.sp)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(range) { grow.snapTo(.2f); grow.animateTo(1f, spring(.8f, 160f)) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        val h = held?.let(hours::getOrNull)
        Text(
            if (h == null) "Drag to read" else dayAndTime(h.time.toDouble(), state.now, w.offset) + "   " + m.show(m.value(h)!!) +
                (m.also?.let { (n, f) -> f(h)?.let { ", $n ${m.show(it)}" } } ?: ""),
            Modifier.weight(1f), color = if (h == null) Soft else Color.White, fontSize = if (h == null) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
        for ((label, r) in listOf("1 d" to 24, "3 d" to 72, "7 d" to 168)) Box(
            Modifier.size(46.dp, 40.dp).selectable(range == r, null, null, role = Role.Tab) { if (range != r) { Feel.tap(); range = r } }, Alignment.Center,
        ) {
            Box(Modifier.size(42.dp, 28.dp).background(Color.White.copy(if (range == r) .22f else 0f), RoundedRectangle(14.dp)), Alignment.Center) {
                Text(label, color = if (range == r) Color.White else Soft, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    if (hours.size < 3) return
    Canvas(
        Modifier.padding(top = 10.dp).fillMaxWidth().height(190.dp)
            .semantics { contentDescription = "${m.title}. ${m.line}" }
            .pointerInput(hours) {
                val side = 40.dp.toPx()
                fun of(x: Float) = (x / (size.width - side) * (hours.size - 1)).roundToInt().coerceIn(hours.indices)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun read(x: Float) {
                        val i = of(x)
                        if (i == held) return
                        // On a week, every third hour is enough to feel.
                        if (held == null) Feel.tap() else if (range == 24 || i % 3 == 0) Feel.notch(.35f)
                        held = i
                    }
                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume(); read(c.position.x) }
                    if (first != null) horizontalDrag(first.id) { it.consume(); read(it.position.x) }
                    held = null
                }
            },
    ) {
        val side = 40.dp.toPx()
        val right = size.width - side
        val floor = size.height - 24.dp.toPx()
        val roof = 8.dp.toPx()
        val main = hours.map { m.value(it)!! }
        val second = m.also?.second?.let { f -> hours.map { f(it) ?: m.value(it)!! } }
        val every = main + second.orEmpty()
        var lo = m.from ?: every.min()
        var hi = m.to ?: every.max()
        if (hi - lo < m.span) if (m.from != null) hi = lo + m.span else ((hi + lo) / 2).let { lo = it - m.span / 2; hi = it + m.span / 2 }
        fun x(i: Int) = right * i / (hours.size - 1)
        fun y(v: Float) = floor - (v - lo) / (hi - lo) * (floor - roof) * grow.value

        for (k in 0..2) {
            val v = lo + (hi - lo) * k / 2
            val yy = floor - (floor - roof) * k / 2
            drawLine(Color.White.copy(.12f), Offset(0f, yy), Offset(right, yy), 1.dp.toPx())
            val t = measurer.measure(m.show(v), small)
            drawText(t, topLeft = Offset(size.width - t.size.width, yy - t.size.height / 2))
        }
        hours.forEachIndexed { i, h ->
            val hour = hourOf(h.time.toDouble(), w.offset)
            val text = when {
                range == 24 -> if (hour % 6 == 0) hourLabel(hour) else null
                hour == 0 -> null
                hour == 12 -> w.days.firstOrNull { h.time in it.start until it.start + 86400 }?.name
                else -> null
            }
            if (hour == 0 && i > 0) drawLine(Color.White.copy(.22f), Offset(x(i), roof), Offset(x(i), floor), 1.dp.toPx())
            if (text != null) {
                val t = measurer.measure(text, small)
                val tx = x(i) - t.size.width / 2
                if (tx > -4.dp.toPx() && tx + t.size.width < right + 8.dp.toPx()) drawText(t, topLeft = Offset(tx, floor + 7.dp.toPx()))
            }
        }
        fun line(v: List<Float>) = smoothPath(v.mapIndexed { i, s -> Offset(x(i), y(s)) })
        fun shape(c: Path, alpha: Float) = drawPath(
            Path().apply { addPath(c); lineTo(right, floor); lineTo(0f, floor); close() },
            Brush.verticalGradient(listOf(m.colors[0].copy(alpha), m.colors[0].copy(alpha * .1f)), roof, floor),
        )
        val c = line(main)
        if (second != null) line(second).let { shape(it, .26f); drawPath(it, Color.White.copy(.4f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)) } else shape(c, .30f)
        drawPath(c, Brush.verticalGradient(m.colors, roof, floor), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        held?.takeIf { it in hours.indices }?.let { i ->
            drawLine(Color.White.copy(.6f), Offset(x(i), roof), Offset(x(i), floor), 1.5.dp.toPx())
            drawCircle(Color(0xFF16233F), 8.5.dp.toPx(), Offset(x(i), y(main[i])))
            drawCircle(Color.White, 6.dp.toPx(), Offset(x(i), y(main[i])))
        }
    }
}

@Composable
private fun SunPage(state: SkyState) {
    val w = state.weather
    val today = w.days.first()
    fun long(d: live.forza.horizon.data.Day) = d.sunset - d.sunrise
    fun text(s: Long) = "${s / 3600} h ${s % 3600 / 60} min"
    val change = w.days.getOrNull(1)?.let { long(it) - long(today) } ?: 0
    Column(Modifier.padding(4.dp)) {
        Text(text(long(today).coerceAtLeast(0)), fontSize = 44.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp)
        Text(
            when {
                abs(change) < 20 -> "Tomorrow is as long as today."
                else -> "Tomorrow is ${(abs(change) / 60).let { if (it == 0L) "${abs(change)} seconds" else "$it min ${abs(change) % 60} s" }} ${if (change > 0) "longer" else "shorter"}."
            },
            fontSize = 18.sp, fontWeight = FontWeight.Medium,
        )
    }
    Panel {
        for (d in w.days) Row(Modifier.height(44.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(d.name, Modifier.width(52.dp), fontWeight = FontWeight.Medium, maxLines = 1)
            Text(clock(d.sunrise.toDouble(), w.offset), Modifier.width(54.dp), color = Soft, textAlign = TextAlign.End, maxLines = 1)
            Canvas(Modifier.weight(1f).height(6.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(.14f), cornerRadius = r)
                val a = ((d.sunrise - d.start) / 86400f).coerceIn(0f, 1f) * size.width
                val b = ((d.sunset - d.start) / 86400f).coerceIn(0f, 1f) * size.width
                drawRoundRect(Warm, Offset(a, 0f), Size((b - a).coerceAtLeast(size.height), size.height), r)
            }
            Text(clock(d.sunset.toDouble(), w.offset), Modifier.width(54.dp), fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
    Text("The bar is the whole day, from midnight to midnight. The bright part is from sunrise to sunset.", Modifier.padding(horizontal = 4.dp), color = Soft, fontSize = 14.sp, lineHeight = 20.sp)
}
