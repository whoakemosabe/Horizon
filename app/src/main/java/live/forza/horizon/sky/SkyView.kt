package live.forza.horizon.sky

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Bitmap
import android.graphics.Matrix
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import live.forza.horizon.R
import live.forza.horizon.data.Prefs
import kotlin.math.roundToInt

/** The pictures the shader lights, in the graphics memory only. Clouds and moon stay; of the scenes only the last ones used. */
private object SkyArt {
    private val sky = mapOf("cl0" to R.drawable.art_cloud0, "cl1" to R.drawable.art_cloud1, "cl2" to R.drawable.art_cloud2, "moon" to R.drawable.art_moon)
    private val own = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val kept = object : LinkedHashMap<Pair<Scene?, Int>, Deferred<Map<String, Bitmap>>>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Pair<Scene?, Int>, Deferred<Map<String, Bitmap>>>) = size > 10
    }
    private val black by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) } }

    /** [part]: 1 for the whole size, 2 for half of it in both directions. Two that ask for the same get the same. Main thread only. */
    fun load(context: Context, scene: Scene?, part: Int): Deferred<Map<String, Bitmap>> = kept.getOrPut(scene to part) {
        own.async {
            val files = if (scene == null) sky else mapOf("land" to scene.land, "info" to scene.info, "litL" to scene.left, "litR" to scene.right, "lamp" to scene.lamp)
            files.map { (name, id) ->
                async {
                    val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE; inScaled = false; inSampleSize = part }
                    name to (id?.let { BitmapFactory.decodeResource(context.resources, it, options) } ?: black)
                }
            }.awaitAll().toMap()
        }
    }.also {
        // Two whole scenes at most: the one on the screen and the one before it.
        kept.keys.filter { it.first != null && it.second == 1 }.dropLast(2).forEach(kept::remove)
    }

    suspend fun into(shader: RuntimeShader, context: Context, scene: Scene?, part: Int) {
        for ((name, bitmap) in load(context, scene, part).await()) shader.setInputShader(
            name,
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
                // The shader counts in pixels of the whole picture.
                if (part > 1 && bitmap.width > 1) setLocalMatrix(Matrix().apply { setScale(WIDE / bitmap.width, HIGH / bitmap.height) })
            },
        )
    }

    private const val WIDE = 1656f
    private const val HIGH = 761f
}

/** Starts reading the pictures before there is a screen to draw them on. */
fun warmSky(context: Context, scene: Scene) {
    SkyArt.load(context, null, 1)
    SkyArt.load(context, scene, 1)
}

/** Draws the scene at [quality] of the screen size into its own layer, then scales it up. */
@Composable
fun SkyView(state: SkyState, quality: Float, modifier: Modifier = Modifier, small: Boolean = false) {
    val context = LocalContext.current
    var brush by remember { mutableStateOf<ShaderBrush?>(null) }
    val shader = remember { RuntimeShader(SKY_AGSL) }
    val show = remember { Animatable(0f) }
    val scene = Scene.of(state.spot)
    var shown by remember { mutableStateOf(scene) }
    LaunchedEffect(shader, scene) {
        val app = context.applicationContext
        val opening = brush == null
        val part = if (small) 2 else 1
        // The land loads while the old one fades, or while the clouds do.
        SkyArt.load(app, scene, part)
        if (opening) SkyArt.into(shader, app, null, 1) else show.animateTo(0f, tween(180))
        SkyArt.into(shader, app, scene, part)
        shown = scene
        brush = ShaderBrush(shader)
        show.animateTo(1f, tween(if (opening) 260 else 500))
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
                    state.apply(shader, size.width, size.height, shown)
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
