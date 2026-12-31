package live.forza.horizon.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import live.forza.horizon.data.Prefs

/**
 * Where a card that slides up is, in pixels from the lower edge of the screen. It rests at a part of the
 * screen or at its full height, and leaves when it goes to 0. Everything reads [rise] while drawing only.
 */
@Stable
class Sheet(private val scope: CoroutineScope, private val dp: Float) {
    var rise by mutableFloatStateOf(0f)
        private set
    /** The height of the screen, the most that the card may take, and what its content needs. */
    var screen by mutableFloatStateOf(1f)
    var roof by mutableFloatStateOf(1f)
    var tall by mutableFloatStateOf(0f)
    private var moving by mutableStateOf(false)
    private var job: Job? = null

    val full get() = if (tall > 0) minOf(roof, tall) else roof
    /** One stop is enough when the content is short, or the screen is low. */
    val part get() = (screen * PART).let { if (screen < 480 * dp || full < it + 72 * dp) full else it }
    /** How far the page behind has stepped back, 0..1. */
    val lift get() = (rise / (screen * PART)).coerceIn(0f, 1f)
    /** Nothing behind it can be seen, so nothing there has to move. */
    val covers by derivedStateOf { !moving && rise > 0 && rise >= roof - dp }

    fun reset() { job?.cancel(); rise = 0f; tall = 0f; moving = false }

    /** Follows the finger. [dy] is positive when it goes down. Past the top it gives a little. */
    fun drag(dy: Float) {
        job?.cancel()
        moving = true
        val before = rise
        rise = (rise - if (rise > full || rise == full && dy < 0) dy * .22f else dy).coerceIn(0f, full + 40 * dp)
        if (part < full && (before < part) != (rise < part)) Feel.notch(.5f)
    }

    /** Follows the back gesture, without any feedback of its own. */
    fun hold(at: Float) { job?.cancel(); moving = true; rise = at }

    /** Lets go with a speed in pixels per second, positive down. A flick goes one stop on, a hard one down closes. */
    fun release(v: Float, gone: () -> Unit) {
        val stops = listOf(0f, part, full).distinct()
        val aim = when {
            v > HARD * dp -> 0f
            v > FLICK * dp -> stops.lastOrNull { it < rise - dp } ?: 0f
            v < -FLICK * dp -> stops.firstOrNull { it > rise + dp } ?: full
            else -> stops.minBy { abs(it - (rise - v * .1f)) }
        }
        to(aim, v, felt = true, gone)
    }

    fun to(aim: Float, v: Float = 0f, felt: Boolean = false, gone: () -> Unit) {
        job?.cancel()
        moving = true
        job = scope.launch {
            var told = !felt || aim == 0f || abs(rise - aim) < 2 * dp
            // Going away it does not bounce.
            val how = if (aim == 0f) spring(1f, 380f, dp) else spring<Float>(if (Prefs.calm) 1f else .84f, 300f, dp / 2)
            AnimationState(rise, -v).animateTo(aim, how) {
                if (aim == 0f && value <= 0f) { rise = 0f; cancelAnimation(); return@animateTo }
                rise = value.coerceAtMost(full + 40 * dp)
                if (!told && abs(value - aim) < 10 * dp) { told = true; Feel.land() }
            }
            rise = aim
            moving = false
            if (aim == 0f) gone()
        }
    }

    /** Between the content and the card: up, the card goes first; down, it goes when the content is at its top. */
    fun link(gone: () -> Unit) = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val dy = available.y
            if (source != NestedScrollSource.UserInput || dy >= 0 || rise >= full) return Offset.Zero
            val used = dy.coerceAtLeast(rise - full)
            drag(used)
            return Offset(0f, used)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
            drag(available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            // At rest at the top the content takes the flick.
            if (!moving || rise == full && available.y < 0) { if (moving) release(0f, gone); return Velocity.Zero }
            release(available.y, gone)
            return available
        }
    }

    private companion object {
        const val PART = .78f
        const val FLICK = 420f
        const val HARD = 2600f
    }
}

/** A card of glass that slides up over the page. Drag it, flick it, or tap the sky to close it. */
@Composable
fun SheetCard(sheet: Sheet, title: String, note: String, top: Dp, backdrop: Backdrop, onClose: () -> Unit, content: @Composable () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dp = LocalDensity.current.density
        val room = maxHeight - top - 10.dp
        val screen = maxHeight.value * dp
        SideEffect { sheet.screen = screen; sheet.roof = room.value * dp }
        LaunchedEffect(sheet) {
            sheet.reset()
            snapshotFlow { sheet.tall }.first { it > 0 }
            sheet.to(sheet.part, gone = onClose)
        }
        fun close() = sheet.to(0f, gone = onClose)
        // The back gesture pulls the card down a little before it lets go.
        PredictiveBackHandler { steps ->
            val from = sheet.rise
            try {
                steps.collect { sheet.hold(from * (1 - .14f * it.progress)) }
                close()
            } catch (e: CancellationException) {
                sheet.to(if (from > sheet.part + 1) sheet.full else sheet.part, gone = onClose)
                throw e
            }
        }

        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = sheet.lift }.background(Color(0x3D060D1E))
                .clickable(null, null, onClickLabel = "Close", role = Role.Button) { Feel.tap(); close() },
        )
        val link = remember(sheet) { sheet.link(onClose) }
        val pull = rememberDraggableState { sheet.drag(it) }
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .sidePadding()
                .widthIn(max = 600.dp)
                .offset { IntOffset(0, (screen - sheet.rise).roundToInt()) }
                .fillMaxWidth()
                // Longer than the room, so that no gap shows under it when it swings past the top.
                .height(room + 90.dp)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Top },
                    effects = { vibrancy(); blur(26.dp.toPx()) },
                    highlight = { Highlight(width = 1.dp, alpha = .6f) },
                    shadow = { Shadow(radius = 24.dp, color = Color.Black.copy(alpha = .28f)) },
                    onDrawSurface = { drawRect(Color(0xFF0D1830), alpha = .66f) },
                )
                .pointerInput(Unit) {} // touches stay on the card
                .semantics {
                    paneTitle = title
                    dismiss { close(); true }
                    if (sheet.part < sheet.full) {
                        expand { sheet.to(sheet.full, gone = onClose); true }
                        collapse { sheet.to(sheet.part, gone = onClose); true }
                    }
                }
                .draggable(pull, Orientation.Vertical, onDragStopped = { sheet.release(it, onClose) })
                .nestedScroll(link),
        ) {
            Column(Modifier.height(room)) {
                var head by remember { mutableFloatStateOf(0f) }
                var body by remember { mutableFloatStateOf(0f) }
                LaunchedEffect(head, body) { if (head > 0 && body > 0) sheet.tall = head + body }
                Column(Modifier.fillMaxWidth().onSizeChanged { head = it.height.toFloat() }) {
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).size(96.dp, 26.dp)
                            .clickable(null, null, role = Role.Button) {
                                Feel.tap()
                                sheet.to(if (sheet.rise > sheet.part + 1 || sheet.part == sheet.full) (if (sheet.part == sheet.full) 0f else sheet.part) else sheet.full, gone = onClose)
                            }
                            .semantics { contentDescription = "Taller or shorter" },
                        Alignment.Center,
                    ) { Box(Modifier.size(38.dp, 5.dp).background(Color.White.copy(.5f), Capsule())) }
                    Row(Modifier.fillMaxWidth().padding(20.dp, 2.dp, 20.dp, 10.dp)) {
                        Text(title, Modifier.alignByBaseline().weight(1f), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text(note, Modifier.alignByBaseline(), color = Soft, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Box(Modifier.fillMaxWidth().onSizeChanged { body = it.height.toFloat() }.navigationBarsPadding().padding(16.dp, 0.dp, 16.dp, 24.dp)) { content() }
                }
            }
        }
    }

private val Top = RoundedRectangle(32.dp)
