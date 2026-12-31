package live.forza.horizon.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Warning
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.degrees
import live.forza.horizon.sky.Scene
import live.forza.horizon.sky.SkyState
import live.forza.horizon.sky.SkyView

/** Your location first, then the cities you add by name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CitiesPanel(store: Store, scope: CoroutineScope, onPick: (Int) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Spot>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf<Pair<Spot, Int>?>(null) }
    var editing by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<String?>(null) }
    var dressing by remember { mutableStateOf<String?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }
    val step = with(LocalDensity.current) { 102.dp.toPx() } // a row and the gap
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scope.launch { store.refresh(15) }
    }
    LaunchedEffect(text) {
        failed = false
        if (text.trim().length < 2) { found = null; return@LaunchedEffect }
        delay(300)
        try {
            found = store.search(text.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    LaunchedEffect(removed) { if (removed != null) { delay(6000); removed = null } }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xF01A2233), contentColor = Color.White, scrimColor = Color(0x5502040A),
    ) {
        Column(
            Modifier.fillMaxHeight(.86f).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            store.spots.firstOrNull { it.id == dressing }?.let { s ->
                Scenes(s, { store.dress(s, it) }) { dressing = null }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cities", Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                if (store.spots.isNotEmpty() && found == null) Text(
                    if (editing) "Done" else "Edit",
                    Modifier.clip(RoundedRectangle(24.dp)).clickable(role = Role.Button) { Feel.tap(); editing = !editing }.padding(18.dp, 13.dp),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                Modifier.fillMaxWidth().height(52.dp).background(Color.White.copy(.09f), RoundedRectangle(20.dp)).padding(horizontal = 16.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Icon(Icons.MagnifyingGlass, null, Modifier.size(20.dp), tint = Soft)
                BasicTextField(
                    text, { text = it }, Modifier.weight(1f), singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontFamily = Hanken, fontSize = 16.sp),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Search),
                ) { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text("Add a city", color = Soft)
                        field()
                    }
                }
            }
            val results = found
            when {
                failed -> Text("Could not search. Check your connection.", color = Soft)
                results != null && results.isEmpty() -> Text("No place with that name", color = Soft)
                results != null -> results.forEach { s ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedRectangle(16.dp)).clickable(role = Role.Button) {
                            scope.launch { store.add(s) }
                            onClose()
                        }.padding(12.dp, 10.dp),
                    ) {
                        Text(s.name, fontWeight = FontWeight.SemiBold)
                        Text(s.region, color = Soft, fontSize = 14.sp)
                    }
                }
                else -> {
                    if (!store.canLocate) Row(
                        Modifier.fillMaxWidth().clip(RoundedRectangle(22.dp)).background(Color.White.copy(.09f))
                            .clickable(role = Role.Button) { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }.padding(18.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Icon(Icons.NavigationArrow, null, Modifier.size(22.dp))
                        Text("Use my location", fontWeight = FontWeight.SemiBold)
                    }
                    store.spots.forEachIndexed { i, s ->
                        key(s.id) {
                            val lifted = held == s.id
                            CityRow(
                                s, store.weather[s.id], store.warningsAt(s, System.currentTimeMillis() / 1000.0).firstOrNull(), i == store.index, editing,
                                Modifier.zIndex(if (lifted) 1f else 0f).graphicsLayer {
                                    translationY = if (lifted) shift else 0f
                                    scaleX = if (lifted) 1.03f else 1f
                                    scaleY = scaleX
                                }.semantics {
                                    if (editing) customActions = listOf(
                                        CustomAccessibilityAction("Move up") { store.move(i, i - 1); true }, CustomAccessibilityAction("Move down") { store.move(i, i + 1); true },
                                    )
                                },
                                Modifier.pointerInput(s.id) {
                                    detectDragGestures(
                                        onDragStart = { held = s.id; shift = 0f; Feel.grab() },
                                        onDragEnd = { held = null; Feel.land() }, onDragCancel = { held = null },
                                    ) { change, d ->
                                        change.consume()
                                        shift += d.y
                                        val at = store.spots.indexOfFirst { it.id == s.id }
                                        val by = if (shift > step * .55f) 1 else if (shift < -step * .55f) -1 else 0
                                        if (by != 0 && at + by in store.spots.indices) {
                                            store.move(at, at + by)
                                            shift -= by * step
                                            Feel.notch(.7f)
                                        }
                                    }
                                },
                                { onPick(i); onClose() }, { dressing = s.id }, { removed = s to i; store.remove(s) },
                            )
                        }
                    }
                    removed?.let { (s, at) ->
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Removed ${s.name}", Modifier.weight(1f), color = Soft)
                            Pill("Undo") { store.restore(s, at); removed = null }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CityRow(s: Spot, w: Weather?, warning: Warning?, on: Boolean, editing: Boolean, modifier: Modifier, handle: Modifier, pick: () -> Unit, dress: () -> Unit, remove: () -> Unit) {
    val now = remember(w) { System.currentTimeMillis() / 1000.0 }
    val height = Sun.height(s, now)
    val wet = w != null && Sky.of(w.code) !in listOf(Sky.Clear, Sky.Cloudy)
    val colors = when {
        height < -.05f -> listOf(Color(0xFF16233F), Color(0xFF34507A))
        height < .09f -> listOf(Color(0xFF3B3A66), Color(0xFFA9685A))
        wet || (w?.cloud ?: 0f) > 80 -> listOf(Color(0xFF3A4A60), Color(0xFF6B8093))
        else -> listOf(Color(0xFF1C62B8), Color(0xFF4E9BD6))
    }
    val shape = RoundedRectangle(24.dp)
    BoxWithConstraints(
        modifier.fillMaxWidth().height(94.dp).clip(shape).background(Brush.horizontalGradient(colors))
            .then(if (on) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .clickable(enabled = !editing, role = Role.Button, onClick = pick),
    ) {
        // The same scene as on the first page, drawn once. The row is a window on the top of the land.
        if (w != null) {
            val scene = remember(s, w) { SkyState(s, w).settle() }
            val high = maxWidth * 2.2f
            Box(Modifier.matchParentSize().wrapContentHeight(Alignment.Top, unbounded = true)) {
                SkyView(scene, .6f, Modifier.fillMaxWidth().offset(y = -high * (.378f - Scene.of(s).peak / 3313f).coerceIn(.2f, .297f)).height(high), small = true)
            }
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xA80A1428), Color(0x380A1428), Color(0x700A1428)))))
        }
        Row(Modifier.fillMaxSize().padding(start = 18.dp, end = if (editing) 6.dp else 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.name, Modifier.weight(1f, fill = false), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.isHere) Icon(Icons.NavigationArrow, "Your location", Modifier.size(14.dp))
                }
                if (w != null) Text("${clock(now, w.offset)}, ${codeLabel(w.code, height < 0).lowercase()}", fontSize = 14.sp, maxLines = 1)
                if (w != null && warning != null) Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    Icon(Icons.Warning, "${warning.level.label} warning", Modifier.size(14.dp), tint = Color(warning.level.color))
                    Text(
                        "${warning.event.lowercase().replaceFirstChar(Char::uppercase)}, ${warning.time(now, w.offset).replaceFirstChar(Char::lowercase)}",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (w != null && !editing) Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End) {
                Text(degrees(w.temp), fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Light)
                val today = w.days.first()
                Text("${degrees(today.high)} / ${degrees(today.low)}", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            if (editing) Box(Modifier.size(48.dp).clickable(role = Role.Button) { Feel.tap(); dress() }, Alignment.Center) {
                Icon(Icons.Mountains, "Scene for ${s.name}", Modifier.size(22.dp))
            }
            if (editing && !s.isHere) Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = remove), Alignment.Center) {
                Icon(Icons.Plus, "Remove ${s.name}", Modifier.size(18.dp).rotate(45f), tint = Color.White)
            }
            if (editing) Box(handle.size(48.dp), Alignment.Center) { Icon(Icons.DotsSixVertical, "Move ${s.name}", Modifier.size(24.dp)) }
        }
    }
}

/** Every scene as a small picture. The first one is the choice that the app makes by itself. */
@Composable
private fun Scenes(s: Spot, choose: (String?) -> Unit, done: () -> Unit) {
    BackHandler(onBack = done)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Scene", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(s.name, color = Soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "Done", Modifier.clip(RoundedRectangle(24.dp)).clickable(role = Role.Button) { Feel.tap(); done() }.padding(18.dp, 13.dp),
            fontWeight = FontWeight.SemiBold,
        )
    }
    val own = Scene.at(s)
    for (pair in (listOf<Scene?>(null) + Scene.entries).chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for (scene in pair) {
            val on = s.scene == scene?.name
            val shape = RoundedRectangle(20.dp)
            Box(
                Modifier.weight(1f).height(104.dp).clip(shape).then(if (on) Modifier.border(2.dp, Color.White, shape) else Modifier)
                    .semantics { selected = on }.clickable(role = Role.RadioButton) { Feel.tap(); choose(scene?.name) },
            ) {
                Image(painterResource((scene ?: own).small), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x000A1428), Color(0x000A1428), Color(0xB80A1428)))))
                Text(
                    if (scene == null) "Automatic" else scene.label, Modifier.align(Alignment.BottomStart).padding(12.dp, 9.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (pair.size == 1) Box(Modifier.weight(1f))
    }
}
