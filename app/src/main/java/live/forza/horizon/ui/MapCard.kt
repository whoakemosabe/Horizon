package live.forza.horizon.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.shapes.RoundedRectangle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import live.forza.horizon.data.clock
import live.forza.horizon.sky.SkyState

private const val FRESH = 40 * 60_000L

/**
 * A picture of the rain map. A live map in the list would cost a lot of memory, so the map runs for a
 * moment, takes its own picture, reads what the full map will need, and stops. The picture is kept until it is 40 minutes old.
 */
@Composable
fun MapCard(state: SkyState, open: () -> Unit) {
    val context = LocalContext.current
    val spot = state.spot
    val file = remember(spot.id) { File(context.filesDir, "map/${spot.id}.jpg") }
    var picture by remember(spot.id) { mutableStateOf<ImageBitmap?>(null) }
    var taken by remember(spot.id) { mutableStateOf(0L) }
    var working by remember(spot.id) { mutableStateOf(false) }
    // The place "here" can move, and then the old picture is of somewhere else.
    val place = "%.1f,%.1f".format(spot.lat, spot.lon)

    LaunchedEffect(spot.id, place, state.weather.fetched) {
        val note = File(file.path + ".txt")
        val old = withContext(Dispatchers.IO) {
            runCatching { if (note.readText() == place) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null }.getOrNull()
        }
        picture = old
        taken = if (old != null) file.lastModified() else 0
        if (System.currentTimeMillis() - taken > FRESH) {
            delay(1800) // the first seconds belong to the sky
            working = true
            delay(45_000)
            working = false
        }
    }
    LaunchedEffect(taken) {
        val p = picture ?: return@LaunchedEffect
        if (!working) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                file.parentFile?.mkdirs()
                file.outputStream().use { p.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                File(file.path + ".txt").writeText(place)
            }
        }
    }

    Column(Modifier.clickable(null, null, onClickLabel = "Open the rain map", role = Role.Button) { Feel.tap(); open() }.padding(18.dp, 16.dp, 18.dp, 18.dp)) {
        CardTitle(Icons.CloudRain, "Rain map") { Icon(Icons.CaretRight, null, Modifier.size(16.dp), tint = Soft) }
        Text(state.weather.outlook(state.now), Modifier.padding(top = 6.dp, bottom = 12.dp), fontSize = 19.sp, fontWeight = FontWeight.Medium)
        Box(Modifier.fillMaxWidth().height(172.dp).clip(RoundedRectangle(16.dp)).background(Color(0xFF0D1628))) {
            if (working) key(spot.id) {
                AndroidView(
                    { c ->
                        MapPage(c, spot, still = true) { m ->
                            when (m.optString("what")) {
                                "photo" -> {
                                    val b = Base64.decode(m.getString("data").substringAfter(','), Base64.DEFAULT)
                                    BitmapFactory.decodeByteArray(b, 0, b.size)?.let { picture = it.asImageBitmap(); taken = System.currentTimeMillis() }
                                }
                                "done", "problem" -> working = false
                            }
                        }.apply { isClickable = false; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
                    },
                    Modifier.fillMaxSize().alpha(.02f),
                    onRelease = { it.close() },
                )
            }
            val p = picture
            if (p != null) {
                Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.align(Alignment.Center).size(16.dp).background(Color.White, RoundedRectangle(8.dp)), Alignment.Center) {
                    Box(Modifier.size(10.dp).background(Color(0xFF2F80FF), RoundedRectangle(5.dp)))
                }
                Text(
                    clock(taken / 1000.0, state.weather.offset),
                    Modifier.align(Alignment.BottomStart).padding(10.dp).background(Color(0xB30B1224), RoundedRectangle(10.dp)).padding(8.dp, 3.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
            } else Text(if (working) "Drawing the map" else "Open the map", Modifier.align(Alignment.Center), color = Soft, fontSize = 14.sp)
            // The picture must take the tap, not the page behind it.
            Box(Modifier.fillMaxSize().clickable(null, null) { Feel.tap(); open() })
        }
    }
}
