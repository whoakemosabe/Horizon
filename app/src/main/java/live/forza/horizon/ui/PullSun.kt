package live.forza.horizon.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.change
import live.forza.horizon.sky.SkyState
import live.forza.horizon.sky.smooth

/** One update by hand: pull, wait, and say what changed. Distances are in dp. */
@Stable
class Refresh(private val store: Store, private val scope: CoroutineScope) {
    var loading by mutableStateOf(false)
        private set
    var result by mutableStateOf<String?>(null)
        private set
    val busy get() = loading || result != null
    var settle: suspend () -> Unit = {}

    /** The finger lets go after pulling this far. Returns where the page waits. */
    fun release(pull: Float): Float {
        if (busy) return if (pull > WAIT / 2) WAIT else 0f
        if (pull <= FAR) return 0f
        Feel.land()
        loading = true
        scope.launch {
            val spot = store.spot
            val before = spot?.let { store.weather[it.id] }
            // Long enough to see, also when the answer comes at once.
            val least = launch { delay(900) }
            try {
                store.refresh(0)
                // One that was already running counts too.
                while (store.loading) delay(50)
                least.join()
                val after = store.spot?.let { store.weather[it.id] }
                result = when {
                    store.problem != null -> "Could not update"
                    before == null || after == null || store.spot != spot -> "Updated"
                    else -> "Updated, ${change(before.temp, after.temp)}"
                }
                loading = false
                Feel.notch(.5f)
                delay(1700)
            } finally {
                loading = false
            }
            settle()
            result = null
        }
        return WAIT
    }

    companion object {
        const val FAR = 99f
        const val WAIT = 84f
    }
}

/** In the gap that opens above the cards: a sun, or at night a moon, that comes up with the finger. */
@Composable
fun PullSun(fresh: Refresh, state: SkyState, pull: () -> Float) {
    val shown by remember { derivedStateOf { pull() > 20 } }
    if (!shown) return
    val night = Sun.height(state.spot, state.now) < 0
    val up by remember { derivedStateOf { pull() >= Refresh.FAR } }
    val text = fresh.result ?: if (fresh.loading) "Updating" else if (up) "Let go to update" else "Pull to update"
    // It goes down again when the work is done.
    val set by animateFloatAsState(if (fresh.result == null) 1f else 0f, spring(1f, 60f), label = "set")
    val rays by animateFloatAsState(if (up || fresh.loading) 1f else 0f, spring(.6f, 420f), label = "rays")
    val turn = if (fresh.loading && !Prefs.calm) rememberInfiniteTransition(label = "turn")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "turn") else null
    Row(
        Modifier.padding(start = 22.dp).height(40.dp).graphicsLayer {
            val p = pull()
            // The middle between the last line of text and the first card.
            translationY = (337 + p * .74f - 20).dp.toPx()
            alpha = smooth(44f, 72f, p)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(46.dp, 40.dp)) {
            val line = 31.dp.toPx()
            val r = 8.5.dp.toPx()
            val rise = (if (fresh.busy) 1f else smooth(40f, Refresh.FAR, pull())) * set
            val c = Offset(size.width / 2, line + r * 1.4f - r * 3.2f * rise)
            val spin = turn?.value ?: 0f
            clipRect(-20.dp.toPx(), -20.dp.toPx(), size.width + 20.dp.toPx(), line) {
                val glow = r * (2.6f + if (turn != null) .5f * sin(spin * 2 * PI.toFloat()) else 0f)
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(.45f * rise), Color.Transparent), c, glow), glow, c)
                if (night) {
                    val full = Path().apply { addOval(Rect(c, r * 1.12f)) }
                    val bite = Path().apply { addOval(Rect(c + Offset(r * .55f, -r * .38f), r * .95f)) }
                    drawPath(Path.combine(PathOperation.Difference, full, bite), Color.White)
                } else {
                    drawCircle(Color.White, r * .82f, c)
                    if (rays > .02f) for (i in 0 until 8) {
                        val a = (i / 8f + spin / 4) * 2 * PI.toFloat()
                        val way = Offset(cos(a), sin(a))
                        drawLine(Color.White.copy(rays.coerceIn(0f, 1f)), c + way * (r * 1.2f), c + way * (r * (1.2f + .42f * rays)), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
            drawLine(Color.White, Offset(4.dp.toPx(), line + 2.dp.toPx()), Offset(size.width - 4.dp.toPx(), line + 2.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        }
        AnimatedContent(
            text, Modifier.padding(start = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            transitionSpec = { (slideInVertically { it / 2 } + fadeIn(tween(160))) togetherWith (slideOutVertically { -it / 2 } + fadeOut(tween(110))) using SizeTransform(clip = false) },
            label = "text",
        ) {
            Text(it, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, style = TextStyle(shadow = Shadow(Color.Black.copy(.45f), blurRadius = 22f)))
        }
    }
}
