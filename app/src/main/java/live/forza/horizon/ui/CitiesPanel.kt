package live.forza.horizon.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.degrees

/** Your location first, then the cities you add by name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CitiesPanel(store: Store, scope: CoroutineScope, onPick: (Int) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Spot>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf<Pair<Spot, Int>?>(null) }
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
            Text("Cities", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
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
                        CityRow(s, store.weather[s.id], i == store.index, { onPick(i); onClose() }, { removed = s to i; store.remove(s) })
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
private fun CityRow(s: Spot, w: Weather?, on: Boolean, pick: () -> Unit, remove: () -> Unit) {
    val now = System.currentTimeMillis() / 1000.0
    val height = Sun.height(s, now)
    val wet = w != null && Sky.of(w.code) !in listOf(Sky.Clear, Sky.Cloudy)
    val colors = when {
        height < -.05f -> listOf(Color(0xFF16233F), Color(0xFF34507A))
        height < .09f -> listOf(Color(0xFF3B3A66), Color(0xFFA9685A))
        wet || (w?.cloud ?: 0f) > 80 -> listOf(Color(0xFF3A4A60), Color(0xFF6B8093))
        else -> listOf(Color(0xFF1C62B8), Color(0xFF4E9BD6))
    }
    val shape = RoundedRectangle(22.dp)
    Row(
        Modifier.fillMaxWidth().height(72.dp).clip(shape).background(Brush.horizontalGradient(colors))
            .then(if (on) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .clickable(role = Role.Button, onClick = pick).padding(start = 18.dp, end = if (s.isHere) 18.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (s.isHere) Icon(Icons.NavigationArrow, "Your location", Modifier.size(14.dp))
            }
            if (w != null) Text("${clock(now, w.offset)}, ${codeLabel(w.code, height < 0)}", fontSize = 14.sp, maxLines = 1)
        }
        if (w != null) Text(degrees(w.temp), fontSize = 30.sp)
        if (!s.isHere) Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = remove), Alignment.Center) {
            Icon(Icons.X, "Remove ${s.name}", Modifier.size(18.dp), tint = Soft)
        }
    }
}
