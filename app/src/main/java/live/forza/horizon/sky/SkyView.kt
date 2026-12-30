package live.forza.horizon.sky

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import live.forza.horizon.R
import live.forza.horizon.data.Prefs
import kotlin.math.roundToInt

/** The pictures the shader lights. Loaded once, in the graphics memory only. */
private object SkyArt {
    private val files = mapOf(
        "land" to R.drawable.art_land, "info" to R.drawable.art_info, "litL" to R.drawable.art_left, "litR" to R.drawable.art_right,
        "cl0" to R.drawable.art_cloud0, "cl1" to R.drawable.art_cloud1, "cl2" to R.drawable.art_cloud2, "moon" to R.drawable.art_moon,
    )
    private var loaded: Map<String, Bitmap>? = null

    suspend fun load(context: Context): Map<String, Bitmap> = loaded ?: withContext(Dispatchers.IO) {
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE; inScaled = false }
        files.map { (name, id) -> async { name to BitmapFactory.decodeResource(context.resources, id, options) } }.awaitAll().toMap()
    }.also { loaded = it }
}

/** Draws the scene at [quality] of the screen size into its own layer, then scales it up. */
@Composable
fun SkyView(state: SkyState, quality: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var brush by remember { mutableStateOf<ShaderBrush?>(null) }
    val shader = remember { RuntimeShader(SKY_AGSL) }
    val show = remember { Animatable(0f) }
    LaunchedEffect(shader) {
        for ((name, bitmap) in SkyArt.load(context.applicationContext)) shader.setInputShader(
            name,
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR },
        )
        brush = ShaderBrush(shader)
        show.animateTo(1f, tween(500))
    }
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
                brush?.let {
                    state.apply(shader, size.width, size.height)
                    drawRect(it, alpha = show.value)
                }
            },
    )
}

/** Watches the time between frames and lowers the sky resolution, step by step, if the phone can't keep up. */
class Pace {
    private var frames = -60 // the first second is always busy
    private var sum = 0f

    fun frame(dt: Float) {
        if (dt > .2f) return // a pause, not a slow frame
        if (++frames <= 0) return
        sum += dt
        if (frames < 90) return
        if (sum / frames > .0215f && Prefs.detail > 32) {
            Prefs.detail = (Prefs.detail - 10).coerceAtLeast(32)
            frames = -30
        } else frames = 0
        sum = 0f
    }
}

/** Moves the mountain and clouds a little when the phone tilts. The way you hold it becomes the middle. */
@Composable
fun Tilt(state: SkyState, on: Boolean) {
    val context = LocalContext.current
    LifecycleResumeEffect(state, on) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val gravity = if (on) sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) else null
        val listener = object : SensorEventListener {
            var middle: Offset? = null
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                val now = Offset(e.values[0], e.values[1])
                val m = middle?.let { it + (now - it) * .01f } ?: now
                middle = m
                val aim = Offset(((now.x - m.x) / 3f).coerceIn(-1f, 1f), ((now.y - m.y) / 3f).coerceIn(-1f, 1f))
                state.tilt += (aim - state.tilt) * .12f
            }
        }
        if (gravity != null) sensors.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_GAME) else state.tilt = Offset.Zero
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
}
