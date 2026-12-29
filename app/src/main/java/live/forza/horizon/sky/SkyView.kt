package live.forza.horizon.sky

import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * Draws the sky at [quality] of the screen size into its own layer, then scales it up. Clouds and
 * gradients are soft, so half size looks the same and costs a quarter of the GPU time.
 */
@Composable
fun SkyView(state: SkyState, quality: Float, modifier: Modifier = Modifier) {
    val shader = remember { RuntimeShader(SKY_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Spacer(
        modifier
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val pw = (w * quality).roundToInt().coerceAtLeast(1)
                val ph = (h * quality).roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(pw, ph))
                layout(w, h) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = w / pw.toFloat()
                        scaleY = h / ph.toFloat()
                        transformOrigin = TransformOrigin(0f, 0f)
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                }
            }
            .drawBehind {
                state.tick
                state.apply(shader, size.width, size.height)
                drawRect(brush)
            },
    )
}
