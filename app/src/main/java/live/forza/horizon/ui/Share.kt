package live.forza.horizon.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.kyant.shapes.Capsule
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import live.forza.horizon.R
import live.forza.horizon.data.Card
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sun
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.degrees
import live.forza.horizon.sky.SkyState

/** Holding a card offers to share it. Nothing about it is on the screen before that. */
@Stable
class Sharing(val sky: GraphicsLayer, val card: GraphicsLayer, private val density: Density, private val direction: LayoutDirection) {
    /** The card with the button on it. */
    var offered by mutableStateOf<Int?>(null)

    /** The card whose picture is being taken. */
    var taking by mutableStateOf<Int?>(null)
        private set

    fun offer(id: Int) {
        Feel.grab()
        offered = id
    }

    suspend fun send(context: Context, id: Int, state: SkyState, credit: String) {
        if (taking != null) return
        offered = null
        taking = id
        try {
            // Wait until the button is gone and both layers are drawn.
            sky.record(density, direction, IntSize.Zero) {}
            card.record(density, direction, IntSize.Zero) {}
            var frames = 0
            while (frames++ < 60 && (frames < 3 || sky.size == IntSize.Zero || card.size == IntSize.Zero)) withFrameNanos {}
            val sky = sky.toImageBitmap().asAndroidBitmap()
            val card = card.toImageBitmap().asAndroidBitmap()
            taking = null
            val file = withContext(Dispatchers.Default) {
                val out = picture(context, sky.copy(Bitmap.Config.ARGB_8888, false), card.copy(Bitmap.Config.ARGB_8888, false), state, credit)
                File(context.cacheDir, "share/horizon.png").also { f ->
                    f.parentFile?.mkdirs()
                    f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
            val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("Weather", uri)
            context.startActivity(Intent.createChooser(send, null))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No picture, no harm: the page stays as it is.
        } finally {
            taking = null
        }
    }
}

@Composable
fun rememberSharing(): Sharing {
    val sky = rememberGraphicsLayer()
    val card = rememberGraphicsLayer()
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember { Sharing(sky, card, density, direction) }
}

/** Keeps a copy of what is drawn here, but only while [on]. */
fun Modifier.copyTo(layer: GraphicsLayer, on: () -> Boolean) = drawWithContent {
    if (on()) {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    } else drawContent()
}

/** Sees the finger before the card does, so that holding works everywhere on it, also on its buttons. */
fun Modifier.holdToShare(sharing: Sharing, id: Int) = this
    .semantics { customActions = listOf(CustomAccessibilityAction("Share") { sharing.offer(id); true }) }
    .pointerInput(id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            fun moved(e: PointerEvent) = e.changes.any { (it.position - down.position).getDistance() > viewConfiguration.touchSlop }
            val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                do { val e = awaitPointerEvent(PointerEventPass.Initial) } while (e.changes.any { it.pressed } && !moved(e))
            }
            if (early != null || sharing.offered == id) return@awaitEachGesture
            sharing.offer(id)
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                // It was the start of a drag after all.
                if (moved(e)) { sharing.offered = null; break }
                if (e.changes.none { it.pressed }) { e.changes.forEach { it.consume() }; break } // not a tap
            }
        }
    }

/** The button that comes up on a held card, and goes away by itself. */
@Composable
fun ShareButton(sharing: Sharing, id: Int, modifier: Modifier, send: () -> Unit) {
    if (sharing.taking == id) return
    LaunchedEffect(sharing.offered) {
        if (sharing.offered == id) { delay(4000); sharing.offered = null }
    }
    AnimatedVisibility(
        sharing.offered == id, modifier,
        enter = scaleIn(spring(.62f, 420f), .6f) + fadeIn(), exit = scaleOut(spring(1f, 500f), .8f) + fadeOut(),
    ) {
        Row(
            Modifier.padding(8.dp).clip(Capsule()).background(Color.White).clickable(role = Role.Button, onClick = send).height(48.dp).padding(horizontal = 22.dp),
            Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Share, null, Modifier.size(20.dp), tint = Color(0xFF111827))
            Text("Share", color = Color(0xFF111827), fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Everyone whose data is in the picture of a card. */
fun credit(card: Card?, state: SkyState): String = "Horizon. Data: " + buildList {
    add("Open-Meteo")
    if (state.weather.measured != null) add("Icelandic Met Office")
    if (card == Card.Map) { add("DMI"); add("OpenFreeMap"); add("\u00A9 OpenStreetMap") }
    if (card == Card.Aurora) { add("Ljós"); add("NOAA") }
}.joinToString()

/** The scene with the place and the temperature, and the card below. */
private fun picture(c: Context, sky: Bitmap, card: Bitmap, state: SkyState, credit: String): Bitmap {
    val wide = 1080f
    val side = 48f
    val scale = (wide - 2 * side) / card.width
    // A small card stays small.
    val k = scale.coerceAtMost(1080f / sky.width * 1.05f)
    val cardHigh = card.height * k
    val high = (690 + cardHigh + 110).coerceAtLeast(1350f)
    val out = Bitmap.createBitmap(wide.toInt(), high.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val cover = maxOf(wide / sky.width, high / sky.height)
    canvas.drawBitmap(sky, null, RectF((wide - sky.width * cover) / 2, 0f, (wide + sky.width * cover) / 2, sky.height * cover), paint)

    val font: Typeface = c.resources.getFont(R.font.hanken_grotesk)
    fun write(text: String, x: Float, y: Float, size: Float, weight: Int, alpha: Int = 255) {
        paint.typeface = font
        paint.fontVariationSettings = "'wght' $weight"
        paint.textSize = size
        paint.color = android.graphics.Color.WHITE
        paint.alpha = alpha
        paint.setShadowLayer(26f, 0f, 2f, 0x66000000)
        canvas.drawText(text, x, y, paint)
    }
    val w = state.weather
    val date = Instant.ofEpochSecond(state.now.toLong()).atOffset(ZoneOffset.ofTotalSeconds(w.offset))
    write(state.spot.name, 60f, 118f, 58f, 600)
    write(date.format(DateTimeFormatter.ofPattern(if (Prefs.clock24) "EEEE d MMMM, HH:mm" else "EEEE d MMMM, h:mm a", Locale.ENGLISH)), 62f, 172f, 34f, 500, 230)
    write(degrees(w.temp), 46f, 470f, 330f, 300)
    write(codeLabel(w.code, Sun.height(state.spot, state.now) < 0), 60f, 560f, 52f, 600)
    write("Feels like ${degrees(w.feels)}", 60f, 616f, 38f, 500, 235)
    paint.clearShadowLayer()
    paint.alpha = 255

    val x = (wide - card.width * k) / 2
    val y = high - 100 - cardHigh
    canvas.drawBitmap(card, null, RectF(x, y, x + card.width * k, y + cardHigh), paint)
    // One line, however many there are.
    paint.textSize = 26f
    write(credit, 60f, high - 40, 26f * ((wide - 120) / paint.measureText(credit)).coerceAtMost(1f), 500, 200)
    return out
}
