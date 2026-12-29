package live.forza.horizon.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** Pulls past the edge with growing resistance, then springs back with the finger's speed. */
@Stable
class RubberBand(
    private val scope: CoroutineScope, private val reach: () -> Float, private val onRelease: (Float) -> Unit,
) : OverscrollEffect {
    private val offset = Animatable(0f)

    /** Pixels past the edge: positive at the top, negative at the bottom. */
    val pull: Float get() = offset.value

    override val isInProgress: Boolean get() = offset.value != 0f
    override val node: DelegatableNode = object : Modifier.Node() {}

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        val now = offset.value
        // Dragging back first takes up the slack.
        val slack = if (now != 0f && sign(delta.y) != sign(now)) {
            if (abs(delta.y) > abs(now)) -now else delta.y
        } else 0f
        if (slack != 0f) scope.launch { offset.snapTo(now + slack) }
        val rest = Offset(delta.x, delta.y - slack)
        val used = performScroll(rest)
        val over = rest.y - used.y
        if (abs(over) > .5f && source == NestedScrollSource.UserInput) {
            val give = .5f * (1 - (abs(now) / reach()).coerceIn(0f, 1f))
            scope.launch { offset.snapTo(now + slack + over * give) }
            return delta
        }
        return Offset(used.x, used.y + slack)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        onRelease(offset.value)
        val left = if (offset.value != 0f) velocity else velocity - performFling(velocity)
        offset.animateTo(0f, spring(dampingRatio = .82f, stiffness = 190f), initialVelocity = left.y * .5f)
    }
}
