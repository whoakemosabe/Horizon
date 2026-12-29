package live.forza.horizon.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangle

val CardShape: Shape = RoundedRectangle(26.dp)

/**
 * Liquid glass by Kyant's Backdrop: color boost, blur, then a lens on the edge only, so text in
 * the middle stays easy to read. Sinks a little while pressed.
 */
fun Modifier.glass(backdrop: Backdrop, lens: Boolean, shape: Shape = CardShape): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (down) .97f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "press",
    )
    this
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(16.dp.toPx())
                if (lens) lens(20.dp.toPx(), 40.dp.toPx())
            },
            highlight = { Highlight(width = 1.dp, alpha = .7f) },
            shadow = { Shadow(radius = 14.dp, color = Color.Black.copy(alpha = .14f)) },
            layerBlock = { scaleX = scale; scaleY = scale },
            onDrawSurface = { drawRect(Color(0xFF0B1730), alpha = .30f) },
        )
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                down = true
                waitForUpOrCancellation()
                down = false
            }
        }
}
