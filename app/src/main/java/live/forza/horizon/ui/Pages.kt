package live.forza.horizon.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import live.forza.horizon.R
import live.forza.horizon.data.Day
import live.forza.horizon.data.Hour
import live.forza.horizon.data.Moon
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeIcon
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.compassName
import live.forza.horizon.data.date
import live.forza.horizon.data.degrees
import live.forza.horizon.data.fineDegrees
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.longName
import live.forza.horizon.data.rainText
import live.forza.horizon.data.windNumber
import live.forza.horizon.data.windText
import live.forza.horizon.sky.SkyState

// What every open card is made of: a headline, panels, facts, rows for the days and a line that explains.

/** The number, what belongs to it, and the one thing worth knowing. */
@Composable
internal fun Headline(big: String, unit: String, line: String, soft: String = "", picture: (@Composable () -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().padding(4.dp, 0.dp, 4.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row {
                Text(big, Modifier.alignByBaseline(), fontSize = 56.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp, softWrap = false)
                if (soft.isNotEmpty()) Text(" $soft", Modifier.alignByBaseline(), color = Soft, fontSize = 34.sp, fontWeight = FontWeight.Light, softWrap = false)
                if (unit.isNotEmpty()) Text("  $unit", Modifier.alignByBaseline(), fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Text(line, Modifier.padding(top = 2.dp), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
        }
        picture?.invoke()
    }

/** Names at the left, values at the right. */
@Composable
internal fun Facts(facts: List<Pair<String, String>>) {
    if (facts.isNotEmpty()) Panel {
        facts.forEachIndexed { i, (name, value) ->
            Row(Modifier.padding(top = if (i == 0) 0.dp else 10.dp), Arrangement.spacedBy(14.dp)) {
                Text(name, color = Soft)
                Text(value, Modifier.weight(1f), fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
            }
        }
    }
}

/** Explains the card in small letters. */
@Composable
internal fun About(text: String) = Text(text, Modifier.padding(horizontal = 4.dp), color = Soft, fontSize = 14.sp, lineHeight = 20.sp)

/** One day of [Spans]: two times, and the parts of the day that are bright, from 0 to 1. */
internal class Span(val name: String, val first: String, val last: String, val bright: List<ClosedFloatingPointRange<Float>>)

/** A row for each day, with a bar from midnight to midnight. */
@Composable
internal fun Spans(first: String, last: String, color: Color, rows: List<Span>) = Panel(chart = true) {
    val name = 52.dp.text()
    // A clock with AM and PM needs more room.
    val time = (if (Prefs.clock24) 48.dp else 70.dp).text()
    Row(Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        Text("", Modifier.width(name))
        Text(first, Modifier.width(time), color = Soft, fontSize = 13.sp, textAlign = TextAlign.End, softWrap = false)
        Box(Modifier.weight(1f))
        Text(last, Modifier.width(time), color = Soft, fontSize = 13.sp, softWrap = false)
    }
    for (row in rows) Row(Modifier.height(42.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(row.name, Modifier.width(name), fontWeight = FontWeight.Medium, softWrap = false)
        Text(row.first, Modifier.width(time), textAlign = TextAlign.End, softWrap = false)
        Canvas(Modifier.weight(1f).height(6.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(.14f), cornerRadius = r)
            for (b in row.bright) {
                val a = b.start.coerceIn(0f, 1f) * size.width
                val c = b.endInclusive.coerceIn(0f, 1f) * size.width
                drawRoundRect(color, Offset(a, 0f), Size((c - a).coerceAtLeast(size.height), size.height), r)
            }
        }
        Text(row.last, Modifier.width(time), softWrap = false)
    }
}

private val RainBlue = Color(0xFF54BDFF)
private val SnowBlue = Color(0xFFC4ECFF)

private fun wet(h: Hour) = h.mm >= .1f && Sky.of(h.code) in listOf(Sky.Rain, Sky.Snow, Sky.Thunder)

/** Rain and snow of these hours in a few words. */
internal fun wetLine(hours: List<Hour>, offset: Int): String {
    val wet = hours.filter(::wet)
    if (wet.isEmpty()) return "It stays dry."
    val snow = wet.count { Sky.of(it.code) == Sky.Snow }
    val what = if (snow == 0) "Rain" else if (snow == wet.size) "Snow" else "Rain and snow"
    fun at(h: Hour, after: Int = 0) = clock(h.time + after * 3600.0, offset)
    val first = hours.indexOf(wet.first()); val last = hours.indexOf(wet.last())
    val starts = first == 0; val stays = last == hours.lastIndex
    val pauses = wet.size < (last - first + 1) * .7f
    return when {
        starts && stays -> if (pauses) "$what at times." else "$what all the time."
        starts -> "$what${if (pauses) " at times," else ""} until ${at(wet.last(), 1)}."
        stays -> "$what from ${at(wet.first())}${if (pauses) ", at times" else ""}."
        else -> "$what${if (pauses) " at times," else ""} from ${at(wet.first())} to ${at(wet.last(), 1)}."
    }
}

private fun isNow(h: Hour, now: Double) = h.time > now - 1800 && h.time < now + 1800

/** The hour with the most wind and where it comes from. The hour that it is now has the wind of the Wind card, which can be measured. */
internal fun strongest(w: Weather, hours: List<Hour>, now: Double): Pair<Hour, Float?> =
    hours.maxBy { w.gustAt(it.time.toDouble(), now) }.let { it to if (isNow(it, now)) w.windFrom else it.from }

/** A day, or the next 24 hours: everything on one time line, and one finger reads it all. [day] is null for the 24 hours. */
@Composable
internal fun HoursPage(state: SkyState, day: Day?) {
    val w = state.weather
    val now = state.now
    val hours = remember(w, day) {
        if (day == null) w.hours.filter { it.time > now - 1800 && it.time < now + 24.6 * 3600 } else w.hours.filter { it.time in day.start..day.start + 86400 }
    }
    if (hours.size < 3) return
    val within = if (day == null) hours else hours.filter { it.time < day.start + 86400 }
    val feels = within.map { w.feelsAt(it.time.toDouble(), now) }
    val code = day?.code ?: within.maxOf { it.code }
    val high = day?.high ?: within.maxOf { w.tempAt(it.time.toDouble(), now) }
    val low = day?.low ?: within.minOf { w.tempAt(it.time.toDouble(), now) }
    Headline(degrees(high), "", wetLine(within, w.offset), soft = degrees(low)) {
        Image(painterResource(codeIcon(code, false)), codeLabel(code, false), Modifier.size(64.dp))
    }
    Panel(chart = true) { Lanes(state, hours, within) }
    val (top, from) = strongest(w, within, now)
    // After sunset the next day is the one that counts.
    val light = day ?: w.day(now).let { d -> if (now > d.sunset) w.days.getOrNull(w.days.indexOf(d) + 1) ?: d else d }
    val length = if (light.turns) light.sunset - light.sunrise else 0
    val uv = within.maxOf { it.uv }.roundToInt()
    Facts(buildList {
        add("Feels like" to if (degrees(feels.min()) == degrees(feels.max())) degrees(feels.min()) else "${degrees(feels.min())} to ${degrees(feels.max())}")
        add("Strongest wind" to (if (isNow(top, now)) "Now" else clock(top.time.toDouble(), w.offset)) + (from?.let { ", from the ${compassName(it)}" } ?: ""))
        add("Clouds" to "${within.map { it.cloud }.average().roundToInt()}%")
        if (uv >= 3) add("UV index" to "$uv, use sunscreen")
        if (length > 0) add((if (day == null && light !== w.days.first()) "Daylight tomorrow" else "Daylight") to "${clock(light.sunrise.toDouble(), w.offset)} to ${clock(light.sunset.toDouble(), w.offset)}, ${length / 3600} h ${length % 3600 / 60} min")
    })
}

/** Temperature, rain and wind under each other. */
@Composable
private fun Lanes(state: SkyState, hours: List<Hour>, within: List<Hour>) {
    val w = state.weather
    val now = state.now
    var held by remember(hours) { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val small = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 12.sp)
    val name = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val value = TextStyle(color = Color.White, fontFamily = Hanken, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    fun night(h: Hour) = Sun.height(state.spot, h.time.toDouble()) < 0
    val every = hours.indices.filter { hourOf(hours[it].time.toDouble(), w.offset) % 3 == 0 && it in 1 until hours.lastIndex }
    val icons = every.map { painterResource(codeIcon(hours[it].code, night(hours[it]))) }
    val temps = remember(hours, w) { hours.map { w.tempAt(it.time.toDouble(), now) } }
    val winds = remember(hours, w) { hours.map { w.windAt(it.time.toDouble(), now) } }
    val gusts = remember(hours, w) { hours.map { w.gustAt(it.time.toDouble(), now) } }
    val total = within.sumOf { it.mm.toDouble() }.toFloat()

    val h = held?.let(hours::getOrNull)
    Text(
        if (h == null) "Drag to read" else dayAndTime(h.time.toDouble(), now, w.offset) + "   " + codeLabel(h.code, night(h)),
        Modifier.height(28.dp), color = if (h == null) Soft else Color.White, fontSize = if (h == null) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
    Canvas(
        Modifier.fillMaxWidth().height(288.dp)
            .semantics {
                contentDescription = "Hour by hour. " + every.joinToString(". ") { i ->
                    "${clock(hours[i].time.toDouble(), w.offset)}: ${codeLabel(hours[i].code, night(hours[i]))}, ${degrees(temps[i])}, ${if (hours[i].mm < .05f) "dry" else rainText(hours[i].mm)}, wind ${windText(winds[i])}"
                }
            }
            .pointerInput(hours) {
                fun of(x: Float) = (x / size.width * (hours.size - 1)).roundToInt().coerceIn(hours.indices)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun read(x: Float) {
                        val i = of(x)
                        if (i == held) return
                        if (held == null) Feel.tap() else Feel.notch(.35f)
                        held = i
                    }
                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume(); read(c.position.x) }
                    if (first != null) horizontalDrag(first.id) { it.consume(); read(it.position.x) }
                    held = null
                }
            },
    ) {
        fun x(i: Float) = size.width * i / (hours.size - 1)
        val floor = 264.dp.toPx()
        // Night is a little darker, so sunrise and sunset show by themselves.
        var from = -1
        for (i in 0..hours.size) {
            val dark = i < hours.size && night(hours[i])
            if (dark && from < 0) from = i
            if (!dark && from >= 0) {
                val edge = 8.dp.toPx()
                val a = if (from == 0) -edge else x(from - .5f); val b = if (i == hours.size) size.width + edge else x(i - .5f)
                drawRoundRect(Color(0x2E050B1C), Offset(a, -4.dp.toPx()), Size(b - a, floor + 4.dp.toPx()), CornerRadius(10.dp.toPx()))
                from = -1
            }
        }
        every.forEachIndexed { k, i ->
            val s = 26.dp.toPx()
            translate((x(i.toFloat()) - s / 2).coerceIn(0f, size.width - s), 0f) { with(icons[k]) { draw(Size(s, s)) } }
        }
        fun title(y: Float, text: String, says: String) {
            drawText(measurer.measure(text, name), topLeft = Offset(0f, y))
            val t = measurer.measure(says, value)
            drawText(t, topLeft = Offset(size.width - t.size.width.toFloat(), y - 1.dp.toPx()))
        }
        fun curve(v: List<Float>, y: (Float) -> Float) = smoothPath(v.mapIndexed { i, s -> Offset(x(i.toFloat()), y(s)) })
        fun fill(c: Path, color: Color, alpha: Float, top: Float, bottom: Float) = drawPath(
            Path().apply { addPath(c); lineTo(size.width, bottom); lineTo(0f, bottom); close() },
            Brush.verticalGradient(listOf(color.copy(alpha), color.copy(0f)), top, bottom),
        )
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        val i = held?.takeIf { it in hours.indices }

        // Temperature
        val t0 = 58.dp.toPx(); val t1 = 106.dp.toPx()
        val lo = temps.min(); val hi = maxOf(temps.max(), lo + 4)
        fun ty(v: Float) = t1 - (v - lo) / (hi - lo) * (t1 - t0)
        title(32.dp.toPx(), "Temperature", if (i == null) "${degrees(within.indices.minOf { temps[it] })} to ${degrees(within.indices.maxOf { temps[it] })}" else "${fineDegrees(temps[i])}, feels ${degrees(w.feelsAt(hours[i].time.toDouble(), now))}")
        curve(temps, ::ty).let { fill(it, Warm, .26f, t0, t1 + 8.dp.toPx()); drawPath(it, Brush.verticalGradient(listOf(Warm, Cold), t0, t1), style = stroke) }

        // Rain and snow
        val r0 = 146.dp.toPx(); val r1 = 178.dp.toPx()
        val most = maxOf(hours.maxOf { it.mm }, 2f)
        title(120.dp.toPx(), "Rain and snow", if (i != null) hours[i].mm.let { if (it < .05f) "Dry" else rainText(it) } else if (total < .05f) "None" else rainText(total))
        val wide = x(1f) * .62f
        hours.forEachIndexed { k, hour ->
            val dry = hour.mm < .05f
            val high = if (dry) 2.dp.toPx() else (hour.mm / most * (r1 - r0)).coerceAtLeast(5.dp.toPx())
            val at = (x(k.toFloat()) - wide / 2).coerceIn(0f, size.width - wide)
            drawRoundRect(
                if (dry) Color.White.copy(.24f) else if (Sky.of(hour.code) == Sky.Snow) SnowBlue else RainBlue,
                Offset(at, r1 - high), Size(wide, high), CornerRadius(minOf(wide / 2, 3.dp.toPx())), alpha = if (i == null || i == k) 1f else .55f,
            )
        }

        // Wind
        val w0 = 218.dp.toPx(); val w1 = 260.dp.toPx()
        val strong = maxOf(gusts.max(), 12f)
        fun wy(v: Float) = w1 - v / strong * (w1 - w0)
        title(192.dp.toPx(), "Wind", if (i == null) "up to ${windNumber(within.indices.maxOf { winds[it] })}, gusts ${windText(within.indices.maxOf { gusts[it] })}" else "${windNumber(winds[i])}, gusts ${windText(gusts[i])}")
        curve(gusts, ::wy).let { fill(it, Color.White, .26f, w0, w1); drawPath(it, Color.White.copy(.4f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)) }
        drawPath(curve(winds, ::wy), Color.White, style = stroke)

        // Hours
        hours.forEachIndexed { k, hour ->
            val o = hourOf(hour.time.toDouble(), w.offset)
            if (o == 0 && k in 1 until hours.lastIndex) drawLine(Color.White.copy(.22f), Offset(x(k.toFloat()), 30.dp.toPx()), Offset(x(k.toFloat()), floor), 1.dp.toPx())
            if (o % 6 == 0 && k in 1 until hours.lastIndex) {
                val t = measurer.measure(hourLabel(o), small)
                drawText(t, topLeft = Offset((x(k.toFloat()) - t.size.width / 2).coerceIn(0f, size.width - t.size.width), floor + 7.dp.toPx()))
            }
        }
        // Where now is, in a day that has begun.
        val past = ((now - hours[0].time) / 3600).toFloat()
        if (i == null && past > .6f && past < hours.size - 1) {
            drawLine(Color.White.copy(.5f), Offset(x(past), 30.dp.toPx()), Offset(x(past), floor), 1.5.dp.toPx())
            drawCircle(Color.White, 4.dp.toPx(), Offset(x(past), 30.dp.toPx()))
        }
        if (i != null) {
            val at = x(i.toFloat())
            drawLine(Color.White.copy(.6f), Offset(at, 30.dp.toPx()), Offset(at, floor), 1.5.dp.toPx())
            for (y in listOf(ty(temps[i]), wy(winds[i]))) {
                drawCircle(Color(0xFF16233F), 7.5.dp.toPx(), Offset(at, y))
                drawCircle(Color.White, 5.dp.toPx(), Offset(at, y))
            }
        }
    }
}

/** The moon as it looks at this moment. South of the equator it is upside down. */
internal fun DrawScope.moon(image: ImageBitmap, phase: Float, south: Boolean) {
    val r = size.minDimension / 2
    val whole = Path().apply { addOval(Rect(center, r)) }
    // The lit side: half of the edge, and back along the shadow, which is half an ellipse.
    val lit = Path().apply {
        val wax = phase < .5f
        val k = cos(phase * 2 * Math.PI).toFloat() // 1 new, 0 half, -1 full
        arcTo(Rect(center, r), -90f, if (wax) 180f else -180f, true)
        val thin = Rect(center.x - r * abs(k), center.y - r, center.x + r * abs(k), center.y + r)
        arcTo(thin, 90f, if (wax == k > 0) -180f else 180f, false)
        close()
    }
    val to = IntSize((2 * r).roundToInt(), (2 * r).roundToInt())
    val at = IntOffset((center.x - r).roundToInt(), (center.y - r).roundToInt())
    scale(if (south) -1f else 1f, if (south) -1f else 1f) {
        clipPath(whole) { drawImage(image, dstOffset = at, dstSize = to, alpha = .16f) }
        clipPath(lit) { drawImage(image, dstOffset = at, dstSize = to); drawRect(Color(0xFFFFF3D6), alpha = .16f) }
    }
}

@Composable
internal fun moonImage(): ImageBitmap = ImageBitmap.imageResource(R.drawable.art_moon)

@Composable
internal fun MoonPage(state: SkyState) {
    val w = state.weather
    val now = state.now
    val spot = state.spot
    val phase = Moon.phase(now)
    // Worked out once for the day, not for every frame.
    val coming = remember(w) { listOf("New moon" to .0, "First quarter" to .25, "Full moon" to .5, "Last quarter" to .75).map { (n, g) -> n to Moon.next(g, now) }.sortedBy { it.second } }
    val days = remember(w, spot) {
        w.days.map { d ->
            val a = d.start.toDouble(); val b = a + 86400
            val events = Moon.events(spot, a, b)
            var up = if (Moon.isUp(spot, a)) a else null
            val bright = buildList {
                for ((t, rise) in events) if (rise) up = t else { up?.let { add(((it - a) / 86400).toFloat()..((t - a) / 86400).toFloat()) }; up = null }
                up?.let { add(((it - a) / 86400).toFloat()..1f) }
            }
            fun first(rise: Boolean) = events.firstOrNull { it.second == rise }?.let { clock(it.first, w.offset) } ?: "\u2013"
            Span(d.name, first(true), first(false), bright)
        }
    }
    val image = moonImage()
    // Far north and south it can stay up or down for days.
    val turn = remember(w, spot) { Moon.events(spot, now, now + 15 * 86400).firstOrNull { it.first > now } }
    val line = turn?.let { (t, rise) ->
        val day = longName(t, now, w.offset).let { if (it == "Today") "" else if (it == "Tomorrow") "tomorrow " else if (t < now + 6 * 86400) "on $it " else "on ${date(t, w.offset)} " }
        "${if (rise) "Rises" else "Sets"} ${day}at ${clock(t, w.offset)}."
    } ?: if (Moon.isUp(spot, now)) "It stays up." else "It stays below the horizon."
    Headline("${(Moon.lit(now) * 100).roundToInt()}%", Moon.name(phase).lowercase(), line) {
        Canvas(Modifier.size(76.dp)) { moon(image, phase, spot.lat < 0) }
    }
    Spans("Rises", "Sets", Color(0xFFE6E9F5), days)
    Facts(coming.map { (n, t) -> n to "${longName(t, now, w.offset)}, ${date(t, w.offset)}" })
    About("The percentage is how much of the disc is lit. The bar is the whole day, and it is bright when the moon is up, also in daylight." + if (days.any { it.first == "\u2013" || it.last == "\u2013" }) " A dash means that it does not rise or set that day." else "")
}

@Composable
internal fun SunPage(state: SkyState) {
    val w = state.weather
    val today = w.days.first()
    val next = w.days.getOrNull(1)
    fun up(d: Day) = Sun.height(state.spot, d.start + 43200.0) > 0
    fun long(d: Day) = if (d.turns) d.sunset - d.sunrise else if (up(d)) 86400L else 0L
    val s = long(today)
    val change = next?.let { long(it) - s } ?: 0
    val how = (abs(change) / 60).let { if (it == 0L) "${abs(change)} seconds" else "$it min ${abs(change) % 60} s" }
    Headline(
        if (today.turns) "${s / 3600} h ${s % 3600 / 60} min" else "${s / 3600} h", if (today.turns) "" else "of daylight",
        when {
            !today.turns && next?.turns != true -> if (up(today)) "The sun does not set." else "The sun does not rise."
            abs(change) < 20 -> "Tomorrow is as long as today."
            else -> "Tomorrow is $how ${if (change > 0) "longer" else "shorter"}."
        },
    )
    Spans("Rises", "Sets", Warm, w.days.map { d ->
        if (d.turns) Span(d.name, clock(d.sunrise.toDouble(), w.offset), clock(d.sunset.toDouble(), w.offset), listOf((d.sunrise - d.start) / 86400f..(d.sunset - d.start) / 86400f))
        else Span(d.name, "\u2013", "\u2013", if (up(d)) listOf(0f..1f) else emptyList())
    })
    About("The bar is the whole day, from midnight to midnight, and it is bright from sunrise to sunset." + if (w.days.any { !it.turns }) " A dash means that the sun does not rise or set that day." else "")
}
