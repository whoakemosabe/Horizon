package live.forza.horizon.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.launch
import live.forza.horizon.data.SamplePlace
import live.forza.horizon.sky.SkyState
import live.forza.horizon.sky.SkyView
import live.forza.horizon.sky.smooth
import live.forza.horizon.update.UpdateState
import live.forza.horizon.update.Updater
import kotlin.math.roundToInt

@Composable
fun HomeScreen(stats: FrameStats) = BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
    val density = LocalDensity.current
    val dp = density.density
    val screen = maxHeight
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val state = remember { SkyState(SamplePlace) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val band = remember { RubberBand(scope) { screen.value * dp * .6f } }
    val backdrop = rememberLayerBackdrop()
    var options by remember { mutableStateOf(Options(lens = true, stats = true, sharp = false)) }
    var panel by remember { mutableStateOf(false) }

    val collapse = 190 * dp
    fun progress() = smooth(0f, collapse, scroll.value.toFloat())

    // The sky moves at up to 60 frames a second; scrolling and springs run at the screen's own rate.
    LaunchedEffect(state) {
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last == 0L) last = now
            val dt = (now - last) / 1e9f
            if (dt > .0135f) {
                last = now
                state.step(dt.coerceAtMost(.04f), scroll.value - band.pull)
            }
        }
    }
    // Never rest with the header half collapsed.
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
            val v = scroll.value
            if (!moving && v > 0 && v < collapse && scroll.maxValue > collapse) {
                scope.launch { scroll.animateScrollTo(if (v > collapse / 2) collapse.roundToInt() else 0, spring(.9f, 200f)) }
            }
        }
    }

    // Only the sky is in the backdrop, so the glass never blurs itself.
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                state.size = androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())
                state.density = dp
            }
            .layerBackdrop(backdrop),
    ) { SkyView(state, if (options.sharp) 1f else .45f) }
    Canvas(Modifier.fillMaxSize()) { state.tick; state.precip.drawFalling(state, this) }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(state) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        state.touch = e.changes.firstOrNull { it.pressed }?.position
                    }
                }
            }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black), (top + 62.dp).toPx(), (top + 104.dp).toPx(),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .verticalScroll(scroll, overscrollEffect = band),
        Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).padding(horizontal = 14.dp)
                .offset { IntOffset(0, band.pull.roundToInt()) },
        ) {
            Spacer(Modifier.height(screen * .6f))
            var row = 0

            @Composable
            fun Glass(id: Int, content: @Composable () -> Unit) {
                val n = row++
                Box(
                    Modifier
                        .padding(bottom = 12.dp)
                        // Cards spread apart a little while the list is pulled past its edge.
                        .offset { IntOffset(0, (if (band.pull > 0) band.pull * .10f * n else band.pull * .10f * (2 - n)).roundToInt()) }
                        .onGloballyPositioned {
                            val p = it.positionInRoot()
                            state.cards[id] = Rect(p.x, p.y, p.x + it.size.width, p.y + it.size.height)
                        }
                        .fillMaxWidth()
                        .glass(backdrop, options.lens),
                ) { content() }
            }

            val update = Updater.state
            if (update is UpdateState.Ready || update is UpdateState.Downloading || update is UpdateState.Installing ||
                (update is UpdateState.Failed && update.release != null)
            ) Glass(0) { UpdateCard(update) }
            Glass(1) { HoursCard(state) }
            Glass(2) { DaysCard(state.place.days) }
            Glass(3) { WindCard(state) }
            Text(
                "Test build with sample weather",
                Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 24.dp + bottom),
                color = Soft, fontSize = 13.sp,
            )
        }
    }
    Canvas(Modifier.fillMaxSize()) { state.tick; state.precip.drawSettled(state, this) }

    Box(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxSize().padding(top = top)) {
        Hero(state, ::progress, { scroll.value.toFloat() }, { band.pull.coerceAtLeast(0f) })
        Column(Modifier.align(Alignment.TopEnd).padding(14.dp, 8.dp), horizontalAlignment = Alignment.End) {
            Box(
                Modifier.size(48.dp).glass(backdrop, options.lens, Capsule())
                    .clickable(null, null, role = Role.Button) { panel = true },
                Alignment.Center,
            ) { Icon(Icons.SlidersHorizontal, "Change the sky and settings", Modifier.size(22.dp)) }
        }
        if (options.stats) Text(
            stats.text,
            Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 8.dp)
                .background(Color.Black.copy(.55f), Capsule()).padding(14.dp, 6.dp),
            fontSize = 13.sp,
        )
    }

    if (panel) SkyPanel(state, options, { options = it }) { panel = false }
}

/** Place, temperature and condition. They shrink into one line at the top while scrolling. */
@Composable
private fun Hero(state: SkyState, progress: () -> Float, scroll: () -> Float, pull: () -> Float) {
    val glow = TextStyle(shadow = Shadow(Color.Black.copy(.3f), blurRadius = 28f))
    val origin = TransformOrigin(0f, 0f)
    var width by remember { mutableStateOf(0) }
    val temp = rememberTemperature(state)
    val dp = LocalDensity.current.density

    Text(
        state.place.name,
        Modifier.padding(start = 22.dp).graphicsLayer { translationY = lerp(17f, 9f, progress()) * dp },
        fontSize = 22.sp, fontWeight = FontWeight.SemiBold, style = glow,
    )
    // Two weights of the same number cross-fade, so it stays readable when small.
    for (weight in listOf(FontWeight.Light, FontWeight.SemiBold)) {
        val big = weight == FontWeight.Light
        Box(
            Modifier
                .padding(start = 22.dp)
                .graphicsLayer {
                    val p = progress()
                    val s = lerp(1f + pull() / dp * .0009f, .15f, p)
                    scaleX = s; scaleY = s
                    transformOrigin = origin
                    translationX = -6f * (1 - p) * dp
                    translationY = lerp(44f + pull() / dp * .28f, 34f, p) * dp
                    alpha = if (big) 1 - smooth(.55f, .9f, p) else smooth(.55f, .9f, p)
                }
                .onGloballyPositioned { if (!big) width = it.size.width }
                .clearAndSetSemantics { if (big) contentDescription = temp },
        ) { RollingNumber(temp, weight) }
    }
    val condition = if (state.sky == state.place.sky) state.place.condition else state.sky.label
    Text(
        condition,
        Modifier.padding(start = 22.dp).graphicsLayer {
            val p = progress()
            val s = lerp(1f, .8f, p)
            scaleX = s; scaleY = s
            transformOrigin = origin
            translationX = p * (width * .15f + 7 * dp)
            translationY = lerp(236f + pull() / dp * .36f, 39f, p) * dp
        },
        fontSize = 20.sp, fontWeight = FontWeight.Medium, style = glow,
    )
    val today = state.place.days.first()
    Text(
        "High ${live.forza.horizon.data.degrees(today.high)}   Low ${live.forza.horizon.data.degrees(today.low)}",
        Modifier.padding(start = 22.dp).graphicsLayer {
            translationY = (266 + pull() / dp * .42f) * dp - scroll() * .5f
            alpha = 1 - smooth(0f, .45f, progress())
        },
        color = Soft, style = glow,
    )
}

/** Digits roll like an odometer when the temperature changes. */
@Composable
private fun RollingNumber(text: String, weight: FontWeight) = Row {
    text.forEachIndexed { i, ch ->
        // Keyed from the right, so the ones column stays the ones column when a digit is added.
        androidx.compose.runtime.key(text.length - i) {
            AnimatedContent(
                ch,
                transitionSpec = {
                    (slideInVertically(spring(.75f, 260f, IntOffset(1, 1))) { it / 2 } + fadeIn(tween(180)))
                        .togetherWith(slideOutVertically(spring(1f, 300f)) { -it / 2 } + fadeOut(tween(140)))
                },
                label = "digit",
            ) { Text("$it", fontSize = 150.sp, lineHeight = 170.sp, letterSpacing = (-5).sp, fontWeight = weight, softWrap = false) }
        }
    }
}

@Composable
private fun UpdateCard(update: UpdateState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val release = when (update) {
        is UpdateState.Ready -> update.release
        is UpdateState.Downloading -> update.release
        is UpdateState.Installing -> update.release
        is UpdateState.Failed -> update.release
        else -> null
    } ?: return
    Column(Modifier.padding(18.dp, 16.dp)) {
        CardTitle(Icons.DownloadSimple, "Version ${release.version} is ready")
        release.notes.take(4).forEach { Text(it, Modifier.padding(top = 8.dp), fontSize = 15.sp, lineHeight = 20.sp) }
        if (update is UpdateState.Failed) Text(update.message, Modifier.padding(top = 8.dp), color = Color(0xFFFFC2B8))
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            when (update) {
                is UpdateState.Downloading -> Text("Downloading ${(update.progress * 100).roundToInt()}%", fontWeight = FontWeight.SemiBold)
                is UpdateState.Installing -> Text("Installing", fontWeight = FontWeight.SemiBold)
                else -> Pill("Update") { scope.launch { Updater.install(context.applicationContext, release) } }
            }
        }
    }
}
