package live.forza.horizon.ui

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import live.forza.horizon.data.Prefs
import live.forza.horizon.update.UpdateState
import live.forza.horizon.update.Updater
import live.forza.horizon.update.release

private val Ink = Color(0xFF111827)
private val Sky = Color(0xFF9CCBFF)

/** Shows itself once when a new version is out: what is new, and one bar that updates and then fills up. */
@Composable
fun UpdatePopup() {
    val update = Updater.state
    if (!Updater.open || update.release == null) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val show = remember { Animatable(0f) }
    val close: () -> Unit = {
        scope.launch { show.animateTo(0f, tween(150)); Updater.later(context) }
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window?.setDimAmount(.45f)
            window?.attributes = window.attributes.apply { blurBehindRadius = 60 }
        }
        LaunchedEffect(Unit) {
            Updater.seen(context)
            Feel.land()
            if (Prefs.calm) show.snapTo(1f) else show.animateTo(1f, spring(.72f, 320f))
        }
        Box(
            Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Close", onClick = close).safeDrawingPadding().padding(18.dp),
            Alignment.Center,
        ) {
            UpdatePanel(
                update,
                Modifier.graphicsLayer {
                    val k = show.value
                    alpha = (k * 1.6f).coerceIn(0f, 1f)
                    scaleX = lerp(.90f, 1f, k); scaleY = scaleX
                    translationY = (1 - k) * 46.dp.toPx()
                }.clickable(null, null) {},
                { Feel.tap(); Updater.install(context, update.release!!) },
                { Feel.tap(); close() },
            )
        }
    }
}

@Composable
fun UpdatePanel(update: UpdateState, modifier: Modifier = Modifier, start: () -> Unit, close: () -> Unit) {
    val release = update.release ?: return
    val loading = update is UpdateState.Downloading || update is UpdateState.Installing
    // GitHub reports whole percents; the bar glides between them.
    val progress by animateFloatAsState(
        when (update) { is UpdateState.Downloading -> update.progress; is UpdateState.Installing -> 1f; else -> 0f },
        if (loading) tween(260, easing = LinearEasing) else tween(0), label = "progress",
    )
    Column(
        modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedRectangle(32.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF16233F), Color(0xFF0D1629))))
            .border(1.dp, Color.White.copy(.14f), RoundedRectangle(32.dp)),
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp).drawBehind { sunrise(progress) }.padding(22.dp, 14.dp), Alignment.BottomStart) {
            Column {
                Text("Horizon ${release.version}", fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (release.behind > 1) "${release.behind} updates in one" else "New version",
                    Modifier.padding(top = 2.dp), color = Color.White.copy(.9f), fontSize = 15.sp,
                )
            }
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(22.dp, 20.dp, 22.dp, 6.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            release.notes.ifEmpty { listOf("Fixes and improvements") }.forEach { note ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).background(Sky.copy(.15f), RoundedRectangle(13.dp)), Alignment.Center) {
                        Icon(noteIcon(note), null, Modifier.size(20.dp), tint = Sky)
                    }
                    Text(note, Modifier.padding(start = 14.dp).weight(1f), fontSize = 16.sp, lineHeight = 21.sp)
                }
            }
            if (update is UpdateState.Failed) Text(update.message, color = Color(0xFFFFC2B8), fontSize = 15.sp, lineHeight = 20.sp)
        }
        Row(Modifier.padding(18.dp, 16.dp, 18.dp, 18.dp), verticalAlignment = Alignment.CenterVertically) {
            UpdateBar(update, progress, Modifier.weight(1f), start)
            // It makes room, so that the button grows into the full progress bar.
            AnimatedVisibility(
                !loading, enter = expandHorizontally(spring(.85f, 380f)) + fadeIn(), exit = shrinkHorizontally(spring(.85f, 380f)) + fadeOut(tween(90)),
            ) {
                Box(
                    Modifier.padding(start = 10.dp).height(56.dp).clip(Capsule()).background(Color.White.copy(.12f))
                        .clickable(role = Role.Button, onClick = close).padding(horizontal = 20.dp),
                    Alignment.Center,
                ) { Text("Later", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
            }
        }
    }
}

/** The button that is also the progress bar. */
@Composable
fun UpdateBar(update: UpdateState, progress: Float, modifier: Modifier = Modifier, start: () -> Unit) {
    val loading = update is UpdateState.Downloading || update is UpdateState.Installing
    val label = when (update) {
        is UpdateState.Downloading -> "Downloading ${(update.progress * 100).roundToInt()}%"
        is UpdateState.Installing -> "Installing"
        is UpdateState.Failed -> "Try again"
        else -> "Update now"
    }
    val track by animateFloatAsState(if (loading) .16f else 1f, tween(220), label = "track")
    val shine = if (update is UpdateState.Installing && !Prefs.calm) rememberInfiniteTransition(label = "shine")
        .animateFloat(-.4f, 1.4f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "shine") else null
    Box(
        modifier.height(56.dp).clip(Capsule())
            .clickable(enabled = !loading, role = Role.Button, onClick = start)
            .semantics { if (loading) progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }
            .drawBehind {
                drawRect(Color.White, alpha = track)
                if (loading) drawPath(filled(progress), Color.White)
                shine?.value?.let { x ->
                    val w = size.width * .28f
                    drawRect(
                        Brush.horizontalGradient(listOf(Color.Transparent, Sky.copy(.75f), Color.Transparent), x * size.width - w, x * size.width + w),
                    )
                }
            },
        Alignment.Center,
    ) {
        if (!loading) BarLabel(label, Icons.DownloadSimple, Ink) else {
            // The letters change color exactly where the bar passes them.
            BarLabel(label, null, Color.White, Modifier.drawWithContent { clipPath(filled(progress), ClipOp.Difference) { this@drawWithContent.drawContent() } })
            BarLabel(label, null, Ink, Modifier.clearAndSetSemantics {}.drawWithContent { clipPath(filled(progress)) { this@drawWithContent.drawContent() } })
        }
    }
}

private fun DrawScope.filled(progress: Float) = Path().apply {
    val r = CornerRadius(size.height / 2)
    // It slides in from the left edge, so the round end keeps its shape from the first percent.
    val end = size.width * progress
    addRoundRect(RoundRect(end - size.width, 0f, end, size.height, r))
}

@Composable
private fun BarLabel(text: String, icon: ImageVector?, color: Color, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 9.dp).size(20.dp), tint = color)
        Text(text, color = color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }

/** The app's icon as a landscape. The sun comes up with the download. */
private fun DrawScope.sunrise(progress: Float) {
    val line = size.height * .49f
    val r = 31.dp.toPx()
    val c = Offset(size.width - 78.dp.toPx(), line - r * 1.02f * progress)
    drawRect(Brush.verticalGradient(listOf(Color(0xFF143A86), Color(0xFF7DB8EA)), 0f, line))
    clipRect(bottom = line) {
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(.55f), Color.Transparent), c, r * 3.4f), r * 3.4f, c)
        drawCircle(Color.White, r, c)
    }
    drawRect(Brush.verticalGradient(listOf(Color(0xFF2F6DB5), Color(0xFF16305F)), line, size.height), Offset(0f, line), Size(size.width, size.height - line))
    for ((i, w) in listOf(24f, 14f, 7f).withIndex()) {
        val y = line + (13 + i * 13).dp.toPx()
        drawLine(Color.White.copy(.75f - i * .2f), Offset(c.x - w.dp.toPx(), y), Offset(c.x + w.dp.toPx(), y), 4.dp.toPx(), StrokeCap.Round)
    }
}

/** A picture for one line of news, from the words in it. */
fun noteIcon(note: String): ImageVector {
    val text = note.lowercase()
    fun has(vararg words: String) = words.any { Regex("\\b$it").containsMatchIn(text) }
    return when {
        has("fix", "no longer", "again", "crash") -> Icons.Check
        has("update", "version") -> Icons.DownloadSimple
        has("notification") -> Icons.Bell
        has("warning") -> Icons.Warning
        has("haptic", "vibrat", "touch feedback") -> Icons.Vibrate
        has("map", "radar") -> Icons.MapTrifold
        has("battery") -> Icons.BatteryCharging
        has("fast", "smooth", "speed", "quick") -> Icons.RocketLaunch
        has("wind") -> Icons.Wind
        has("rain", "snow") -> Icons.CloudRain
        has("cloud") -> Icons.Cloud
        has("station", "measured", "temperature") -> Icons.ThermometerSimple
        has("day", "days") -> Icons.CalendarBlank
        has("hour") -> Icons.Clock
        has("setting") -> Icons.GearSix
        else -> Icons.Sparkle
    }
}

/** The small card on the first page, for after "Later" and while it downloads. */
@Composable
fun UpdateCard(update: UpdateState) {
    val release = update.release ?: return
    Row(Modifier.padding(18.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.DownloadSimple, null, Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text("Horizon ${release.version}", fontWeight = FontWeight.SemiBold)
            Text(
                when (update) {
                    is UpdateState.Downloading -> "Downloading ${(update.progress * 100).roundToInt()}%"
                    is UpdateState.Installing -> "Installing"
                    is UpdateState.Failed -> update.message
                    else -> "Tap to see what is new"
                },
                color = Soft, fontSize = 14.sp,
            )
        }
        Icon(Icons.CaretRight, null, Modifier.size(16.dp), tint = Soft)
    }
}
