package live.forza.horizon.ui

import android.content.Context
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Warning
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.compassShort
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.rainText
import live.forza.horizon.data.windText
import org.json.JSONArray
import org.json.JSONObject

private val Panel = Color(0xF0101A32)
private val Blue = Color(0xFF54BDFF)
private const val AHEAD = 36 // hours

/**
 * The time line of the map: what the radar measured on the left, the forecast on the right. Two hours of
 * radar and 36 hours of forecast get different scales, or the radar part would be too short to touch.
 */
class MapTime(val opened: Double) {
    var radar by mutableStateOf<List<Double>>(emptyList())
    var note by mutableStateOf("")
    val now get() = radar.lastOrNull() ?: opened
    val split get() = if (radar.isEmpty()) 0f else .24f
    private val end = floor(opened / 3600) * 3600 + AHEAD * 3600.0

    fun time(at: Float): Double =
        if (at <= split && radar.isNotEmpty()) radar.first() + (now - radar.first()) * (at / split)
        else now + (end - now) * ((at - split) / (1 - split))

    fun place(time: Double): Float =
        if (time <= now && radar.isNotEmpty()) (split * (time - radar.first()) / (now - radar.first())).toFloat()
        else (split + (1 - split) * (time - now) / (end - now)).toFloat()

    /** Number of the notch at a place: one for each radar picture and each hour. */
    fun notch(at: Float): Int = if (at < split - .001f) (at / split * (radar.size - 1)).roundToInt() - radar.size else floor(time(at) / 3600).toInt() - floor(now / 3600).toInt()
}

/** The map page and everything the controls know. It lives on for a while after closing, so opening again is instant. */
private class MapModel(context: Context, val spot: Spot, warnings: List<Warning>) {
    private val born = System.currentTimeMillis()
    private val unit = Prefs.temp
    private val calm = Prefs.calm
    val time = MapTime(born / 1000.0)
    var at by mutableFloatStateOf(0f)
    var playing by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var problem by mutableStateOf(false)

    /** Up to this time the map has everything. Playing slows down before it gets there, and does not stop and go. */
    var until by mutableDoubleStateOf(0.0)
    var moved by mutableStateOf(false)
    var point by mutableStateOf(JSONObject())
    val page = MapPage(
        context, spot, still = false,
        JSONObject().put("rain", Prefs.mapRain).put("wind", Prefs.mapWind).put("cloud", Prefs.mapCloud).put("warnings", JSONArray(warnings.map { it.shape() })),
        ::hear,
    )
    private var hid = false

    fun fits(s: Spot) = !page.gone && s.id == spot.id && abs(s.lat - spot.lat) < .03 && abs(s.lon - spot.lon) < .03 &&
        unit == Prefs.temp && calm == Prefs.calm && System.currentTimeMillis() - born < 10 * 60_000

    fun hide() { hid = true; playing = false; page.onPause() }
    fun show() {
        if (!hid) return
        hid = false
        page.onResume()
        at = time.split
        moved = false
        page.tell("back()")
    }

    fun hear(m: JSONObject) {
        when (m.optString("what")) {
            "ready" -> ready = true
            "loading" -> { loading = m.optBoolean("on"); if (!loading) problem = false }
            "point" -> point = m
            "buffer" -> until = m.getDouble("until")
            "picked" -> { moved = true; Feel.tap() }
            "problem" -> { problem = true; playing = false }
            "radar" -> {
                val t = m.getJSONArray("times")
                val fine = m.optBoolean("covered") && !m.optBoolean("off") && t.length() > 1
                time.note = if (fine || m.optBoolean("failed")) "" else if (m.optBoolean("off")) "The radar here looks offline" else "No radar here"
                val was = time.time(at)
                val touched = abs(at - time.split) > .001f
                time.radar = if (fine) List(t.length()) { t.getLong(it).toDouble() } else emptyList()
                at = if (touched) time.place(was).coerceIn(0f, 1f) else time.split
            }
        }
    }
}

private class Held { var model: MapModel? = null }

@Composable
fun MapScreen(open: Boolean, spot: Spot, weather: Weather, warnings: List<Warning>, onClose: () -> Unit) {
    val held = remember { Held() }
    val context = LocalContext.current
    if (open && held.model?.fits(spot) != true) {
        held.model?.page?.close()
        held.model = MapModel(context, spot, warnings)
    }
    LaunchedEffect(open) {
        val m = held.model ?: return@LaunchedEffect
        if (open) m.show() else {
            delay(600) // the closing motion
            m.hide()
            delay(4 * 60_000)
            m.page.close()
            held.model = null
        }
    }
    DisposableEffect(Unit) { onDispose { held.model?.page?.close(); held.model = null } }
    AnimatedVisibility(
        open,
        enter = if (Prefs.calm) fadeIn() else slideInVertically(spring(.9f, 380f)) { it / 8 } + fadeIn(),
        exit = if (Prefs.calm) fadeOut() else slideOutVertically(spring(1f, 420f)) { it / 8 } + fadeOut(),
    ) { held.model?.let { MapContent(it, weather, onClose) } }
}

@Composable
private fun MapContent(m: MapModel, weather: Weather, onClose: () -> Unit) = with(m) {
    BackHandler(onBack = onClose)
    var waiting by remember { mutableStateOf(false) }
    val layers = { page.tell("layers(${Prefs.mapRain},${Prefs.mapWind},${Prefs.mapCloud})") }
    LaunchedEffect(ready) {
        if (ready) snapshotFlow { time.time(at) }.collect { page.tell("time($it)") }
    }
    LaunchedEffect(playing) {
        waiting = false
        if (!playing) return@LaunchedEffect
        page.tell("ahead(${time.time(1f)})")
        if (at > .995f) at = 0f
        var last = 0L
        while (at < 1) withFrameNanos { n ->
            val near = if (at < time.split) 1f else ((until - time.time(at)) / 3600).coerceIn(0.0, 1.0).toFloat()
            waiting = near < .03f
            if (last != 0L) at = (at + ((n - last) / 1e9f).coerceAtMost(.1f) * near * if (at < time.split) .06f else .035f).coerceAtMost(1f)
            last = n
        }
        playing = false
        waiting = false
        at = time.split
        Feel.land()
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0D1628)).pointerInput(Unit) {}) {
        AndroidView({ (page.parent as? ViewGroup)?.removeView(page); page }, Modifier.fillMaxSize())

        // Shades behind the status bar and the controls.
        Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Color(0xB30B1224), Color.Transparent))))
        Row(Modifier.statusBarsPadding().sidePadding().fillMaxWidth().padding(14.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Round(Icons.ArrowLeft, "Back") { Feel.tap(); onClose() }
            Text(spot.name, Modifier.weight(1f).padding(start = 4.dp), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().sidePadding().widthIn(max = 560.dp).padding(14.dp, 0.dp, 14.dp, 10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                Layer(Icons.Drop, "Rain", Prefs.mapRain) { Prefs.mapRain = it; layers() }
                Layer(Icons.Wind, "Wind", Prefs.mapWind) { Prefs.mapWind = it; layers() }
                Layer(Icons.Cloud, "Clouds", Prefs.mapCloud) { Prefs.mapCloud = it; layers() }
                Spacer(Modifier.weight(1f))
                if (moved) Round(Icons.Crosshair, "Back to ${spot.name}") { Feel.land(); moved = false; page.tell("home()") }
            }
            Column(Modifier.fillMaxWidth().background(Panel, CardShape).padding(18.dp, 14.dp, 18.dp, 12.dp)) {
                val t = time.time(at)
                val past = at < time.split - .001f
                val here = abs(at - time.split) < .001f
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedRectangle(24.dp)).background(Color.White)
                            .clickable(role = Role.Button) { Feel.tap(); playing = !playing },
                        Alignment.Center,
                    ) { Icon(if (playing) Icons.Pause else Icons.Play, if (playing) "Pause" else "Play", Modifier.size(20.dp), tint = Color(0xFF111827)) }
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        // Now: what is coming. Any other time: which time.
                        Text(
                            if (here) weather.outlook(time.opened) else dayAndTime(t, time.opened, weather.offset),
                            fontSize = if (here) 17.sp else 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = if (here) 2 else 1,
                        )
                        Text(
                            when {
                                problem -> "No connection, trying again"
                                (if (playing) waiting else loading) && !here -> "Loading"
                                here && time.radar.isNotEmpty() -> "Now, measured by radar"
                                past -> "Measured by radar"
                                time.note.isNotEmpty() -> "Forecast. ${time.note}"
                                here -> "Now"
                                else -> "Forecast"
                            },
                            color = Soft, fontSize = 13.sp, maxLines = 1,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        if (Prefs.mapRain && point.has("mm")) {
                            val mm = point.getDouble("mm").toFloat()
                            Text(
                                if (mm < .05f) "Dry" else "${if (point.optDouble("snow", 0.0) > mm * .5) "Snow" else "Rain"} ${rainText(mm)}",
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            )
                        }
                        if (Prefs.mapWind && point.has("wind")) Text(
                            "${windText(point.getDouble("wind").toFloat())} ${compassShort(point.getDouble("from").toFloat())}",
                            fontSize = 15.sp, color = Soft, fontWeight = FontWeight.Medium, maxLines = 1,
                        )
                    }
                }
                TimeLine(time, at, weather, Modifier.padding(top = 10.dp)) { to, start ->
                    if (start) { playing = false; page.tell("ahead(${time.time(1f)})") }
                    at = to
                }
                if (Prefs.mapRain) Scale(Modifier.padding(top = 8.dp))
                Credits(Modifier.padding(top = 8.dp))
            }
        }
    }
}

internal fun dayAndTime(t: Double, now: Double, offset: Int): String {
    fun day(x: Double) = Math.floorDiv((x + offset).toLong(), 86400L)
    // Whole ten minutes: the numbers would only flicker otherwise.
    val round = (t / 600).roundToInt() * 600.0
    val name = when (day(round) - day(now)) {
        0L -> ""
        1L -> "Tomorrow "
        else -> listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")[Math.floorMod(day(round), 7L).toInt()] + " "
    }
    return name + clock(round, offset)
}

/** Drag anywhere on it. The bars are the rain and snow of each hour at this place. */
@Composable
private fun TimeLine(time: MapTime, at: Float, weather: Weather, modifier: Modifier, set: (Float, Boolean) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 12.sp)
    val wet = remember(weather) { weather.hours.filter { it.mm >= .05f } }
    Canvas(
        modifier.fillMaxWidth().height(62.dp)
            .semantics {
                contentDescription = "Time"
                stateDescription = dayAndTime(time.time(at), time.opened, weather.offset)
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                setProgress { set(it.coerceIn(0f, 1f), true); true }
            }
            .pointerInput(time) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun of(x: Float): Float {
                        val raw = (x / size.width).coerceIn(0f, 1f)
                        // "Now" holds on a little.
                        return if (time.split > 0 && abs(raw - time.split) < .012f) time.split else raw
                    }
                    var notch = time.notch(of(down.position.x))
                    Feel.tap()
                    set(of(down.position.x), true)
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        val to = of(c.position.x)
                        val n = time.notch(to)
                        if (n != notch) {
                            // "Now" clicks. Wet hours tick harder than dry ones.
                            val mm = weather.hour(time.time(to)).mm
                            if ((n < 0) != (notch < 0)) Feel.mark() else Feel.notch(if (n < 0) .3f else (.22f + mm * .35f).coerceAtMost(.85f))
                            notch = n
                        }
                        set(to, false)
                    }
                }
            },
    ) {
        val line = 32.dp.toPx()
        val high = 4.dp.toPx()
        fun x(t: Double) = time.place(t) * size.width
        for (h in wet) {
            val a = h.time - 3600.0
            val b = h.time.toDouble()
            if (b <= time.now || a > time.time(1f)) continue
            val l = x(a.coerceAtLeast(time.now)) + .8f.dp.toPx()
            val r = (x(b) - .8f.dp.toPx()).coerceAtMost(size.width)
            if (r - l < 1) continue
            val tall = (3 + 21 * (h.mm / 4).coerceAtMost(1f)).dp.toPx()
            drawRoundRect(if (Sky.of(h.code) == Sky.Snow) Color(0xFFC4ECFF) else Blue, Offset(l, line - 6.dp.toPx() - tall), Size(r - l, tall), CornerRadius(1.5f.dp.toPx()))
        }
        val s = time.split * size.width
        val r = CornerRadius(high / 2)
        drawRoundRect(Color.White.copy(.18f), Offset(0f, line - high / 2), Size(size.width, high), r)
        if (s > 0) drawRoundRect(Color.White.copy(.42f), Offset(0f, line - high / 2), Size(s, high), r)
        fun label(text: String, x: Float) {
            val m = measurer.measure(text, style)
            drawText(m, topLeft = Offset((x - m.size.width / 2).coerceIn(0f, size.width - m.size.width), 45.dp.toPx()))
        }
        label("Now", s)
        if (s > 0) label(clock(time.radar.first(), weather.offset), 0f)
        for (h in 1..AHEAD) {
            val t = (floor(time.now / 3600) + h) * 3600
            val hour = hourOf(t, weather.offset)
            if (hour % 6 != 0 || h < 3) continue
            val px = x(t)
            if (px > size.width - 6.dp.toPx()) continue
            drawLine(Color.White.copy(if (hour == 0) .7f else .35f), Offset(px, line + 5.dp.toPx()), Offset(px, line + 10.dp.toPx()), 1.dp.toPx())
            label(hourLabel(hour), px)
        }
        val p = Offset(at * size.width, line)
        drawCircle(Color.Black.copy(.3f), 12.dp.toPx(), p)
        drawCircle(Color.White, 10.dp.toPx(), p)
    }
}

/** The same colors as the map, light to heavy. */
@Composable
private fun Scale(modifier: Modifier) = Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val small = TextStyle(color = Soft, fontFamily = Hanken, fontSize = 12.sp)
    for ((name, colors) in listOf(
        "Rain" to listOf(0xFF88DDEE, 0xFF00A3E0, 0xFF005588, 0xFFFFEE00, 0xFFFF7700),
        "Snow" to listOf(0xFFBFFFFF, 0xFF9FDFFF, 0xFF6BACFF, 0xFF3F7FFF),
    )) {
        Text(name, style = small)
        Spacer(Modifier.weight(1f).height(6.dp).background(Brush.horizontalGradient(colors.map { Color(it) }), RoundedRectangle(3.dp)))
    }
    Text("Heavy", style = small)
}

@Composable
private fun Credits(modifier: Modifier) = Text(
    buildAnnotatedString {
        listOf(
            "RainViewer" to "https://www.rainviewer.com/", "Open-Meteo" to "https://open-meteo.com/", "DMI" to "https://www.dmi.dk/",
            "OpenFreeMap" to "https://openfreemap.org/", "©\u00A0OpenMapTiles" to "https://www.openmaptiles.org/",
            "©\u00A0OpenStreetMap" to "https://www.openstreetmap.org/copyright",
        ).forEachIndexed { i, (name, url) ->
            if (i > 0) append("  ")
            withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle()))) { append(name) }
        }
    },
    modifier.fillMaxWidth(), color = Color.White.copy(.6f), fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
)

@Composable
private fun Round(icon: ImageVector, label: String, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).clip(RoundedRectangle(24.dp)).background(Panel).clickable(role = Role.Button, onClick = onClick), Alignment.Center,
) { Icon(icon, label, Modifier.size(22.dp)) }

@Composable
private fun Layer(icon: ImageVector, name: String, on: Boolean, set: (Boolean) -> Unit) = Row(
    Modifier.height(48.dp).clip(Capsule()).background(if (on) Color.White else Panel)
        .toggleable(on, role = Role.Switch) { Feel.switch(it); set(it) }.padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val c = if (on) Color(0xFF111827) else Color.White
    Icon(icon, null, Modifier.size(18.dp), tint = c)
    Spacer(Modifier.width(6.dp))
    Text(name, color = c, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}
