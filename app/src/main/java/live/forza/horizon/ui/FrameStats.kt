package live.forza.horizon.ui

import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Measures real frame times, so a slow effect shows up as a number. */
class FrameStats {
    var text by mutableStateOf("Measuring")
        private set

    private var thread: HandlerThread? = null
    private var count = 0
    private var gpu = 0L
    private var late = 0
    private var since = 0L

    private val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
        val now = System.nanoTime()
        if (since == 0L) since = now
        count++
        gpu += m.getMetric(FrameMetrics.GPU_DURATION)
        val t = m.getMetric(FrameMetrics.TOTAL_DURATION)
        if (t > m.getMetric(FrameMetrics.DEADLINE)) late++
        if (now - since > 1_000_000_000L) {
            val fps = count * 1_000_000_000L / (now - since)
            text = "$fps fps, GPU ${"%.1f".format(gpu / 1e6 / count)} ms, late ${late * 100 / count}%"
            count = 0; gpu = 0; late = 0; since = now
        }
    }

    fun attach(window: Window) {
        val t = HandlerThread("frame-stats").apply { start() }
        thread = t
        window.addOnFrameMetricsAvailableListener(listener, Handler(t.looper))
    }

    fun detach(window: Window) {
        window.removeOnFrameMetricsAvailableListener(listener)
        thread?.quitSafely()
    }
}
