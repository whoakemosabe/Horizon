package live.forza.horizon.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kyant.shapes.RoundedRectangle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import live.forza.horizon.BuildConfig
import live.forza.horizon.data.Card
import live.forza.horizon.data.DistanceUnit
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.PressureUnit
import live.forza.horizon.data.RainUnit
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.TempUnit
import live.forza.horizon.data.Warning
import live.forza.horizon.data.WindUnit
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.windText
import live.forza.horizon.notify.Notifier
import live.forza.horizon.update.UpdateState
import live.forza.horizon.update.Updater

private enum class Page(val title: String) { Main("Settings"), Cards("Cards"), Sources("Sources and licenses") }

@Composable
fun SettingsScreen(open: Boolean, store: Store, onClose: () -> Unit) = AnimatedVisibility(
    open,
    enter = if (Prefs.calm) fadeIn() else slideInHorizontally(spring(.9f, 380f)) { it / 3 } + fadeIn(),
    exit = if (Prefs.calm) fadeOut() else slideOutHorizontally(spring(1f, 420f)) { it / 3 } + fadeOut(),
) {
    var page by rememberSaveable { mutableStateOf(Page.Main) }
    val back = { if (page == Page.Main) onClose() else page = Page.Main }
    BackHandler(onBack = back)
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101C36), Color(0xFF0B1224))))
            .pointerInput(Unit) {} // touches stay on this page
            .statusBarsPadding().sidePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedRectangle(24.dp)).clickable(role = Role.Button, onClick = back), Alignment.Center) {
                Icon(Icons.ArrowLeft, "Back", Modifier.size(22.dp))
            }
            Text(page.title, Modifier.padding(start = 6.dp), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        }
        AnimatedContent(
            page,
            transitionSpec = {
                val d = if (targetState == Page.Main) -1 else 1
                if (Prefs.calm) fadeIn() togetherWith fadeOut()
                else (slideInHorizontally(spring(.9f, 420f)) { d * it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally(spring(1f, 420f)) { -d * it / 4 } + fadeOut())
            },
            label = "page",
        ) { p ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp, 4.dp, 16.dp, 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 528.dp)) {
                    when (p) {
                        Page.Main -> MainPage(store) { page = it }
                        Page.Cards -> CardsPage()
                        Page.Sources -> SourcesPage()
                    }
                }
            }
        }
    }
}

@Composable
private fun MainPage(store: Store, go: (Page) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(Notifier.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (ok) Notifier.show(store) else context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    var follows by remember { mutableStateOf(store.canFollow) }
    // Stays on when the phone settings open: coming back with the permission completes it.
    val all = rememberAsk(Manifest.permission.ACCESS_BACKGROUND_LOCATION, "Tap Permissions, Location, then \"Allow all the time\"") { follows = store.canFollow }
    LifecycleResumeEffect(Unit) {
        follows = store.canFollow
        allowed = Notifier.allowed(context)
        onPauseOrDispose {}
    }
    // Any change to the notification or alerts takes effect at once.
    LaunchedEffect(
        Prefs.status, Prefs.place, Prefs.minutes, Prefs.anyAlert, Prefs.brief, Prefs.briefAt, Prefs.temp, Prefs.wind, Prefs.clock24,
    ) { allowed = Notifier.allowed(context); Notifier.show(store) }

    Section("Units") {
        Pick("Temperature", TempUnit.entries, Prefs.temp, { it.label }) { Prefs.temp = it }
        Pick("Wind", WindUnit.entries, Prefs.wind, { it.label }) { Prefs.wind = it }
        Pick("Rain", RainUnit.entries, Prefs.rain, { it.label }) { Prefs.rain = it }
        Pick("Pressure", PressureUnit.entries, Prefs.pressure, { it.label }) { Prefs.pressure = it }
        Pick("Distance", DistanceUnit.entries, Prefs.distance, { it.label }) { Prefs.distance = it }
        Pick("Clock", listOf(true, false), Prefs.clock24, { if (it) "24 h" else "12 h" }) { Prefs.clock24 = it }
    }

    Section("Notification") {
        if (!allowed) Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Notifications are off for Horizon.", Modifier.weight(1f).padding(end = 12.dp))
            Pill("Allow") { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        Toggle("Weather in the status bar", Prefs.status) { Prefs.status = it }
        Pick("Update every", listOf(15, 30, 60), Prefs.minutes, { if (it == 60) "1 h" else "$it min" }) { Prefs.minutes = it }
        if (store.spots.size > 1) {
            Text("Place for the notification and alerts", Modifier.padding(top = 12.dp), color = Soft, fontSize = 14.sp)
            val chosen = Notifier.spot(store)?.id
            for (s in store.spots) Row(
                Modifier.fillMaxWidth().height(48.dp).selectable(s.id == chosen, role = Role.RadioButton) { Prefs.place = s.id },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (s.id == Spot.HERE) "My location" else s.name, Modifier.weight(1f))
                if (s.id == chosen) Icon(Icons.Check, null, Modifier.size(20.dp))
            }
        }
        if (Notifier.spot(store)?.isHere == true) Toggle(
            "Follow my location", Prefs.follow && follows, "Also when the app is closed. Choose \"Allow all the time\" when Android asks",
        ) { on ->
            Prefs.follow = on
            if (on && !store.canFollow) all()
        }
        Toggle("Daily summary", Prefs.brief, "One notification with the day ahead. In the evening it tells about tomorrow") {
            Prefs.brief = it
            if (it && !allowed) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        AnimatedVisibility(Prefs.brief) { HourStep("Time", Prefs.briefAt) { Prefs.briefAt = it } }
    }

    Section("Alerts") {
        if (store.spots.any(Warning::near)) Toggle("Official warnings", Prefs.alertOfficial, "Icelandic Met Office. Orange and red also come in quiet hours") { Prefs.alertOfficial = it }
        Toggle("Strong wind", Prefs.alertWind) { Prefs.alertWind = it }
        AnimatedVisibility(Prefs.alertWind) {
            Column {
                Row { Text("Alert when gusts reach", Modifier.weight(1f), color = Soft); Text(windText(Prefs.windLimit.toFloat()), fontWeight = FontWeight.SemiBold) }
                Slider(Prefs.windLimit.toFloat(), { val v = it.roundToInt(); if (v != Prefs.windLimit) { Prefs.windLimit = v; Feel.notch(v / 50f) } }, valueRange = 10f..35f)
            }
        }
        Toggle("Ice", Prefs.alertIce) { Prefs.alertIce = it }
        Toggle("Rain or snow soon", Prefs.alertRain) { Prefs.alertRain = it }
        Toggle("Thunder", Prefs.alertThunder) { Prefs.alertThunder = it }
        Toggle("Aurora", Prefs.alertAurora, "When it is strong and the sky is clear") { Prefs.alertAurora = it }
        Toggle("Quiet hours", Prefs.quiet, "No other alerts during this time") { Prefs.quiet = it }
        AnimatedVisibility(Prefs.quiet) {
            Column {
                HourStep("From", Prefs.quietFrom) { Prefs.quietFrom = it }
                HourStep("To", Prefs.quietTo) { Prefs.quietTo = it }
            }
        }
    }

    Section("Look") {
        Link("Cards", if (Prefs.hidden.isEmpty()) "Order and hide" else "${Prefs.hidden.size} hidden") { go(Page.Cards) }
        Toggle("Reduced motion", Prefs.calm, "No rain, snow or springs. Uses less battery") { Prefs.calm = it }
        Toggle("Vibration", Prefs.vibrate) { Prefs.vibrate = it }
    }

    Section("App") {
        val update = Updater.state
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Horizon ${BuildConfig.VERSION_NAME}")
                Text(
                    when (update) {
                        UpdateState.Checking -> "Checking"
                        UpdateState.UpToDate -> "This is the newest version"
                        is UpdateState.Ready -> "Version ${update.release.version} is ready"
                        is UpdateState.Downloading -> "Downloading ${(update.progress * 100).roundToInt()}%"
                        is UpdateState.Installing -> "Installing"
                        is UpdateState.Failed -> update.message
                        UpdateState.Idle -> "Not checked yet"
                    },
                    color = Soft, fontSize = 14.sp,
                )
            }
            when (update) {
                is UpdateState.Ready, is UpdateState.Downloading -> Pill("Show") { Updater.show() }
                is UpdateState.Installing, UpdateState.Checking -> {}
                else -> Pill("Check") { scope.launch { Updater.check(context) } }
            }
        }
        Updater.latest?.takeIf { it.notes.isNotEmpty() }?.let { r ->
            Text("New in ${r.version}", Modifier.padding(top = 6.dp), color = Soft, fontSize = 14.sp)
            r.notes.forEach { Text(it, Modifier.padding(top = 4.dp)) }
        }
        Link("Sources and licenses", "") { go(Page.Sources) }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp), color = Soft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Column(Modifier.fillMaxWidth().background(Color.White.copy(.07f), CardShape).padding(18.dp, 6.dp), content = content)
}

@Composable
private fun Toggle(text: String, on: Boolean, note: String? = null, set: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch) { set(it); Feel.switch(it) }.padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(text)
        if (note != null) Text(note, color = Soft, fontSize = 13.sp, lineHeight = 17.sp)
    }
    Switch(on, null)
}

@Composable
private fun Link(text: String, value: String, go: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(56.dp).clickable(role = Role.Button, onClick = go), verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f))
    Text(value, Modifier.padding(end = 8.dp), color = Soft)
    Icon(Icons.CaretRight, null, Modifier.size(16.dp), tint = Soft)
}

/** A row of choices with one sliding highlight. Four choices get a line of their own. */
@Composable
private fun <T> Pick(text: String, items: List<T>, on: T, label: (T) -> String, set: (T) -> Unit) {
    if (items.size > 3) Column(Modifier.padding(vertical = 10.dp)) {
        Text(text, Modifier.padding(bottom = 8.dp))
        Segments(items, on, label, Modifier.fillMaxWidth(), set)
    } else Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Segments(items, on, label, Modifier.width((62 * items.size + 6).dp), set)
    }
}

@Composable
private fun <T> Segments(items: List<T>, on: T, label: (T) -> String, modifier: Modifier, set: (T) -> Unit) {
    BoxWithConstraints(modifier.background(Color.White.copy(.10f), RoundedRectangle(20.dp)).padding(3.dp)) {
        val w = maxWidth / items.size
        val x by animateDpAsState(w * items.indexOf(on).coerceAtLeast(0), spring(.68f, 420f), label = "pick")
        Box(Modifier.offset(x = x).size(w, 36.dp).background(Color.White.copy(.24f), RoundedRectangle(17.dp)))
        Row {
            for (i in items) Box(
                Modifier.size(w, 36.dp).selectable(i == on, null, null, role = Role.RadioButton) {
                    if (i != on) Feel.tap()
                    set(i)
                },
                Alignment.Center,
            ) { Text(label(i), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
        }
    }
}

@Composable
private fun HourStep(text: String, hour: Int, set: (Int) -> Unit) = Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), color = Soft)
    @Composable
    fun Step(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, by: Int) = Box(
        Modifier.size(48.dp).clip(RoundedRectangle(24.dp)).clickable(role = Role.Button) { Feel.tap(); set((hour + by).mod(24)) }, Alignment.Center,
    ) { Icon(icon, label, Modifier.size(18.dp)) }
    Step(Icons.Minus, "$text, one hour earlier", -1)
    Box(Modifier.width(64.dp), Alignment.Center) { Text(if (Prefs.clock24) hourLabel(hour) + ":00" else hourLabel(hour), fontWeight = FontWeight.SemiBold) }
    Step(Icons.Plus, "$text, one hour later", 1)
}

/** Drag a card by its handle to move it; switch it off to hide it. */
@Composable
private fun CardsPage() {
    val rowHeight = 60.dp
    val px = with(LocalDensity.current) { rowHeight.toPx() }
    var held by remember { mutableStateOf<Card?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }
    fun move(c: Card, by: Int): Boolean {
        val list = Prefs.order.toMutableList()
        val at = list.indexOf(c)
        if (at + by !in list.indices) return false
        list.add(at + by, list.removeAt(at))
        Prefs.order = list
        return true
    }
    Column(Modifier.padding(bottom = 16.dp).fillMaxWidth().background(Color.White.copy(.07f), CardShape).padding(18.dp, 6.dp)) {
        Toggle("Smart card", Prefs.smart, "The card that matters now moves up under the 24 hours, such as wind before a storm") { Prefs.smart = it }
    }
    Text("Drag the handle to change the order.", Modifier.padding(start = 4.dp, bottom = 12.dp), color = Soft)
    Column(Modifier.fillMaxWidth().background(Color.White.copy(.07f), CardShape).padding(vertical = 6.dp)) {
        for (c in Prefs.order) key(c) {
            val lifted = held == c
            Row(
                Modifier.zIndex(if (lifted) 1f else 0f).fillMaxWidth().height(rowHeight)
                    .graphicsLayer { translationY = if (lifted) shift else 0f; val s = if (lifted) 1.02f else 1f; scaleX = s; scaleY = s }
                    .background(if (lifted) Color(0xFF2B3A5A) else Color.Transparent, RoundedRectangle(18.dp))
                    .padding(start = 6.dp, end = 18.dp)
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction("Move up") { move(c, -1) }, CustomAccessibilityAction("Move down") { move(c, 1) },
                        )
                    },
                Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.fillMaxHeight().width(48.dp).pointerInput(c) {
                        detectDragGestures(
                            onDragStart = { held = c; shift = 0f; Feel.grab() },
                            onDragEnd = { held = null; Feel.land() }, onDragCancel = { held = null },
                        ) { change, d ->
                            change.consume()
                            shift += d.y
                            val by = if (shift > px * .55f) 1 else if (shift < -px * .55f) -1 else 0
                            if (by != 0 && move(c, by)) {
                                shift -= by * px
                                Feel.notch(.7f)
                            }
                        }
                    },
                    Alignment.Center,
                ) { Icon(Icons.DotsSixVertical, "Move ${c.title}", Modifier.size(22.dp), tint = Soft) }
                val shown = c !in Prefs.hidden
                Row(
                    Modifier.weight(1f).fillMaxHeight().toggleable(shown, role = Role.Switch) {
                        Feel.switch(it)
                        Prefs.hidden = if (it) Prefs.hidden - c else Prefs.hidden + c
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(c.title, Modifier.weight(1f), color = if (shown) Color.White else Soft)
                    Switch(shown, null)
                }
            }
        }
    }
}

@Composable
private fun SourcesPage() {
    val context = LocalContext.current
    var open by remember { mutableStateOf<String?>(null) }
    fun browse(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    Section("Weather data") {
        Link("Open-Meteo", "CC BY 4.0") { browse("https://open-meteo.com/") }
        Link("Icelandic Met Office, stations and warnings", "CC BY 4.0") { browse("https://en.vedur.is/") }
        Link("RainViewer radar", "Personal use") { browse("https://www.rainviewer.com/") }
        Link("Danish weather model, by DMI", "CC BY 4.0") { browse("https://www.dmi.dk/") }
        Link("OpenStreetMap", "ODbL") { browse("https://www.openstreetmap.org/copyright") }
        Link("OpenFreeMap and OpenMapTiles", "CC BY 4.0") { browse("https://openfreemap.org/") }
        Link("Ljós aurora forecast", "") { browse("https://ljos.forza.live/") }
        Link("NOAA space weather", "Public domain") { browse("https://www.swpc.noaa.gov/") }
    }
    Section("Scenes") {
        Link("Land shapes, Copernicus DEM", "ESA") { browse("https://doi.org/10.5270/ESA-c5d3d65") }
        Text(
            "\u00A9 DLR e.V. 2010-2014 and \u00A9 Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved",
            Modifier.padding(bottom = 14.dp), color = Soft, fontSize = 13.sp, lineHeight = 18.sp,
        )
        Link("Land colors, ESA WorldCover 2021", "CC BY 4.0") { browse("https://esa-worldcover.org/") }
        Text(
            "\u00A9 ESA WorldCover project 2021. Contains modified Copernicus Sentinel data (2021) processed by ESA WorldCover consortium. Changed for the scenes.",
            Modifier.padding(bottom = 14.dp), color = Soft, fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Section("Made with") {
        for ((name, file) in listOf(
            "Backdrop by Kyant" to "Backdrop-Apache-2.0.txt", "Phosphor Icons" to "Phosphor-MIT.txt",
            "Meteocons by Bas Milius" to "Meteocons-MIT.txt", "MapLibre" to "MapLibre-BSD-3-Clause.txt", "Open-Meteo file reader" to "OmFileReader-MIT.txt",
            "Hanken Grotesk" to "HankenGrotesk-OFL.txt", "AndroidX and Kotlin" to "Backdrop-Apache-2.0.txt",
        )) {
            Link(name, file.substringAfter('-').removeSuffix(".txt").replace('-', ' ')) { open = if (open == name) null else name }
            if (open == name) Text(
                remember(file) { context.assets.open(file).bufferedReader().use { it.readText() } },
                Modifier.padding(bottom = 14.dp), color = Soft, fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
}

@Composable
fun Pill(text: String, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedRectangle(24.dp)).background(Color.White).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 12.dp),
    color = Color(0xFF111827), fontWeight = FontWeight.SemiBold,
)
