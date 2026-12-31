package live.forza.horizon.ui

import android.Manifest
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import live.forza.horizon.Crash
import live.forza.horizon.data.Card
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.ago
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.date
import live.forza.horizon.data.degrees
import live.forza.horizon.data.fineDegrees
import live.forza.horizon.data.lead
import live.forza.horizon.data.leading
import live.forza.horizon.data.longName
import live.forza.horizon.notify.Notifier
import live.forza.horizon.sky.Pace
import live.forza.horizon.sky.SkyState
import live.forza.horizon.sky.SkyView
import live.forza.horizon.sky.Tilt
import live.forza.horizon.sky.smooth
import live.forza.horizon.update.Updater
import live.forza.horizon.update.release
import org.intellij.lang.annotations.Language

/** Asks for the location once, keeps the weather fresh, and shows a first screen until there is some. */
@Composable
fun HomeScreen() {
    val store = Store.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    var cities by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var map by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<Card?>(null) }
    var day by rememberSaveable { mutableIntStateOf(0) }
    // The cards that open, in the order of the page: the ones next to the open card.
    var line by rememberSaveable { mutableStateOf(listOf<Card>()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scope.launch { store.refresh(15) }
    }
    val place = rememberAsk(Manifest.permission.ACCESS_COARSE_LOCATION, "Tap Permissions, then allow Location") { ok -> if (ok) scope.launch { store.refresh(15) } }
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            while (true) { store.refresh(15); delay(5 * 60_000L) }
        }
        // A new version shows up within two minutes while the app is open.
        val news = scope.launch {
            while (true) { Updater.look(store.context); delay(2 * 60_000L) }
        }
        Updater.visible = true
        onPauseOrDispose { job.cancel(); news.cancel(); Updater.visible = false }
    }
    LaunchedEffect(Unit) { if (!store.canLocate && store.spots.isEmpty()) ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }

    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Notifier.show(store) }
    LaunchedEffect(store.weather.isNotEmpty()) {
        if (store.weather.isNotEmpty() && Notifier.askOnce(store)) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val spot = store.spot
    val weather = spot?.let { store.weather[it.id] }
    val state = remember { mutableStateOf<SkyState?>(null) }
    if (spot != null && weather != null) {
        val s = state.value ?: SkyState(spot, weather).also { state.value = it }
        val density = LocalDensity.current.density
        val sheet = remember { Sheet(scope, density) }
        val backdrop = rememberLayerBackdrop()
        Readable { WeatherScreen(s, store, settings || map || opened != null && sheet.covers, backdrop, { if (opened == null) 0f else sheet.lift }, { cities = true }, { map = true }, { c, d, l -> line = l; day = d; opened = c }) { settings = true } }
        opened?.let { c ->
            val days = s.weather.days
            val ofDay = c == Card.Days
            val cards = line.ifEmpty { listOf(c) }
            SheetCard(
                sheet, if (ofDay) days.size else cards.size, if (ofDay) day.coerceIn(days.indices) else cards.indexOf(c).coerceAtLeast(0),
                title = { i -> if (ofDay) longName(days[i].start + 43200.0, s.now, s.weather.offset) else cards[i].title },
                note = { i -> if (ofDay) date(days[i].start + 43200.0, s.weather.offset) else null },
                turn = { i -> if (ofDay) day = i else opened = cards[i] },
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), backdrop, { opened = null },
            ) { i -> Details(if (ofDay) c else cards[i], i, s) }
        }
    } else Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0B1A3C), Color(0xFF2B4C77)))).padding(28.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text(spot?.name ?: "Horizon", fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
        Text(
            if (store.loading) "Getting the weather" else store.problem ?: "Use your location, or add a city.",
            Modifier.padding(top = 10.dp, bottom = 24.dp), color = Soft, textAlign = TextAlign.Center,
        )
        if (!store.loading) {
            if (spot == null) Pill(if (store.canLocate) "Try again" else "Use my location") {
                if (store.canLocate) scope.launch { store.refresh(0) } else place()
            } else Pill("Try again") { scope.launch { store.refresh(0) } }
            Text(
                "Add a city", Modifier.padding(top = 8.dp).clickable(role = Role.Button) { cities = true }.padding(16.dp),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    if (cities) CitiesPanel(store, scope, { store.index = it }) { cities = false }
    if (spot != null && weather != null) MapScreen(map, spot, weather, store.warnings) { map = false }
    SettingsScreen(settings, store) { settings = false }
    UpdatePopup()
}

@Composable
private fun WeatherScreen(state: SkyState, store: Store, hidden: Boolean, backdrop: LayerBackdrop, lift: () -> Float, openCities: () -> Unit, openMap: () -> Unit, openCard: (Card, Int, List<Card>) -> Unit, openSettings: () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0A1428))) {
    val dp = LocalDensity.current.density
    val screen = maxHeight
    val wide = maxWidth.value * dp
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val fresh = remember { Refresh(store, scope) }
    val band = remember { RubberBand(scope, { screen.value * dp * .6f }) { pull -> fresh.release(pull / dp) * dp }.also { fresh.settle = it::settle } }
    val calm = Prefs.calm
    val sharing = rememberSharing()
    val context = LocalContext.current

    val collapse = 190 * dp
    val extra = more()
    fun progress() = smooth(0f, collapse, scroll.value.toFloat())

    state.shore = (top + (336 + more() * 48).dp) / screen
    Tilt(state, on = !calm && !hidden)
    LaunchedEffect(state, calm, hidden) {
        // Nothing to draw while Settings covers the sky.
        if (hidden) { delay(500); awaitCancellation() }
        val pace = Pace()
        var last = 0L
        var clock = 0f
        var woke = 0L
        while (true) withFrameNanos { now ->
            if (last == 0L) last = now
            val dt = (now - last) / 1e9f
            // The sky moves at up to 60 frames a second; scrolling runs at the screen's own rate.
            // With reduced motion it drops to 10, unless something is changing.
            // When nothing falls, turns or gets touched, 30 a second look the same and cost half.
            val busy = state.moving > 0 || state.falling || state.touch != null || scroll.isScrollInProgress || band.pull != 0f
            val fast = busy || now - woke < 1_500_000_000L
            if (dt > if (calm && state.moving <= 0) .1f else if (fast) .0135f else .030f) {
                if (busy) woke = now
                last = now
                // Only full speed says how fast the phone is.
                if (!calm && fast) pace.frame(dt)
                state.step(dt.coerceAtMost(if (calm) .12f else .04f), scroll.value - band.pull, calm)
                clock += dt
                if (clock > 30) { clock = 0f; state.now = System.currentTimeMillis() / 1000.0 }
            }
        }
    }
    // Pulling down feels like stretching something: notches get stronger, then it catches.
    LaunchedEffect(band) {
        var step = 0
        snapshotFlow { (band.pull / dp / 11).toInt() }.collect { now ->
            if (now > step && now in 1..7 && !fresh.busy) Feel.notch(now / 9f)
            if (now >= 9 && step < 9 && !fresh.busy) Feel.grab()
            step = now
        }
    }
    // A small notch when the header docks.
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.value >= collapse }.drop(1).collect { Feel.notch(.35f) }
    }
    // Never rest with the header half collapsed.
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
            val v = scroll.value
            if (!moving && v > 0 && v < collapse && scroll.maxValue > collapse) {
                scope.launch { scroll.animateScrollTo(if (v > collapse / 2) collapse.roundToInt() else 0, spring(.9f, 200f)) }
            }
        }
    }

    // Changing city: the page slides out and fades, the sky melts into the next one.
    val slide = remember { Animatable(0f) }
    fun fade() = 1 - smooth(.05f, .42f, abs(slide.value) / wide)
    var speed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(store.index, store.spot, store.spot?.let { store.weather[it.id] }) {
        val s = store.spot ?: return@LaunchedEffect
        val w = store.weather[s.id] ?: return@LaunchedEffect
        if (s.id != state.spot.id) {
            val from = store.spots.indexOfFirst { it.id == state.spot.id }
            val dir = if (from >= 0 && from > store.index) -1 else 1
            slide.animateTo(-dir * wide * .45f, spring(1f, 420f, 1f), speed)
            speed = 0f
            state.now = System.currentTimeMillis() / 1000.0
            state.show(s, w)
            if (scroll.value > collapse) scroll.scrollTo(collapse.roundToInt())
            Feel.land()
            slide.snapTo(dir * wide * .42f)
        } else state.show(s, w)
        slide.animateTo(0f, spring(if (calm) 1f else .85f, 210f))
    }
    // While the old city leaves, a finger only counts how far it goes. Letting go then turns once more.
    fun leaving() = store.spot?.let { it.id != state.spot.id && store.weather[it.id] != null } == true
    var pulled by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    val drag = rememberDraggableState { d ->
        pulled += d
        if (!leaving()) scope.launch { slide.snapTo(slide.value + d) }
    }
    // With reduced motion a city fades but does not slide, unless a finger moves it.
    fun shift() = if (calm && !held) 0f else slide.value

    // Only the sky is in the backdrop, so the glass never blurs itself.
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                state.size = Size(it.size.width.toFloat(), it.size.height.toFloat())
                state.density = dp
            }
            .layerBackdrop(backdrop)
            .copyTo(sharing.sky) { sharing.taking != null },
    ) { SkyView(state, Prefs.detail / 100f) }
    if (!calm) Canvas(Modifier.fillMaxSize()) { state.tick; state.precip.drawFalling(state, this) }

    // Behind an open card the page steps back and goes out of focus. The sky stays as it is.
    var soft by remember { mutableStateOf<Pair<Int, BlurEffect?>>(0 to null) }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val back = lift()
            if (back == 0f) return@graphicsLayer
            alpha = 1 - .35f * back
            if (calm) return@graphicsLayer
            scaleX = 1 - .06f * back
            scaleY = scaleX
            transformOrigin = TransformOrigin(.5f, .3f)
            // Not on a slow phone. A new blur only for a step that can be seen.
            if (Prefs.detail >= 52) {
                val step = (back * 7).roundToInt()
                if (soft.first != step) soft = step to if (step == 0) null else (step * 1.3f * dp).let { BlurEffect(it, it, TileMode.Decal) }
                renderEffect = soft.second
            }
        },
    ) {
    val edge = remember { RuntimeShader(EDGE_AGSL) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(state) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        state.touch = e.changes.firstOrNull { it.pressed }?.position
                    }
                }
            }
            .draggable(
                drag, Orientation.Horizontal, enabled = store.spots.size > 1,
                onDragStarted = { pulled = 0f; held = true },
                onDragStopped = { v ->
                    held = false
                    val aim = pulled + v * .12f
                    val next = store.index + if (aim < 0) 1 else -1
                    if (abs(aim) > wide * .3f && next in store.spots.indices && store.weather[store.spots[next].id] != null) {
                        speed = v
                        store.index = next
                    } else if (!leaving()) slide.animateTo(0f, spring(if (calm) 1f else .8f, 210f), v)
                },
            )
            // Cards blur and fade as they pass under the header.
            .graphicsLayer {
                edge.setFloatUniform("a", (top + 58.dp).toPx())
                edge.setFloatUniform("b", (top + 108.dp).toPx())
                edge.setFloatUniform("r", 7.dp.toPx())
                renderEffect = RenderEffect.createRuntimeShaderEffect(edge, "content").asComposeRenderEffect()
                alpha = fade()
            }
            .verticalScroll(scroll, overscrollEffect = band),
        Alignment.TopCenter,
    ) {
        Column(
            Modifier.sidePadding().widthIn(max = 560.dp).padding(horizontal = 14.dp)
                .offset { IntOffset(shift().roundToInt(), band.pull.roundToInt()) },
        ) {
            Spacer(Modifier.height(top + (342 + more() * 48).dp))
            // It is chosen when the app opens, for another city, or while the page is at its top: never under a finger.
            var first by remember { mutableStateOf(lead(state.weather, state.spot, state.now, store.aurora[state.spot.id])) }
            var chosen by remember { mutableStateOf(state.spot.id) }
            val resumed by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
            LaunchedEffect(state.spot.id, state.weather, store.aurora[state.spot.id], resumed) {
                if (scroll.value == 0 || chosen != state.spot.id) {
                    first = lead(state.weather, state.spot, state.now, store.aurora[state.spot.id])
                    chosen = state.spot.id
                }
            }
            val rows = cardRows((if (Prefs.smart) Prefs.order.leading(first) else Prefs.order).filter {
                // In summer the nights are too light, and outside Iceland there is no forecast for it.
                it !in Prefs.hidden && (it != Card.Aurora || store.aurora[state.spot.id]?.nights(state.now)?.isNotEmpty() == true) && (it != Card.Sea || store.sea[state.spot.id]?.now(state.now) != null)
            })

            val turns = rows.flatten().filter { it in opens }

            @Composable
            fun Glass(id: Int, row: Int, modifier: Modifier = Modifier.fillMaxWidth(), onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
                // Cards rise into place one after the other.
                val rise = remember { Animatable(if (calm) 0f else 160f + row.coerceAtMost(6) * 45f) }
                DisposableEffect(id) { onDispose { state.cards.remove(id) } }
                LaunchedEffect(state.spot.id) {
                    if (calm) return@LaunchedEffect
                    if (rise.value == 0f) rise.snapTo(24f + row * 26f)
                    rise.animateTo(0f, spring(.78f, (150f - row * 9f).coerceAtLeast(80f)))
                }
                // A card that opens lights up for a moment.
                val glow = remember { Animatable(0f) }
                Box(
                    modifier
                        .padding(bottom = 12.dp)
                        // They also spread apart a little while the list is pulled past its edge.
                        .offset { IntOffset(0, (rise.value * dp + if (band.pull > 0) band.pull * .10f * row else band.pull * .10f * (rows.size - row).coerceAtLeast(0)).roundToInt()) }
                        .onGloballyPositioned {
                            val p = it.positionInRoot()
                            state.cards[id] = Rect(p.x, p.y, p.x + it.size.width, p.y + it.size.height)
                        }
                        .copyTo(sharing.card) { sharing.taking == id }
                        .glass(backdrop, lens = true)
                        // Warnings and updates are not for sharing.
                        .then(if (id <= 0 || id >= 100) Modifier else Modifier.holdToShare(sharing, id))
                        .then(if (onClick == null) Modifier else Modifier.clickable(null, null, onClickLabel = "Open", role = Role.Button) {
                            Feel.tap()
                            scope.launch { glow.snapTo(.24f); glow.animateTo(0f, tween(420)) }
                            onClick()
                        })
                        .drawWithContent {
                            drawContent()
                            if (glow.value > 0) drawRoundRect(Color.White.copy(glow.value), cornerRadius = CornerRadius(26.dp.toPx()))
                        },
                ) {
                    content()
                    ShareButton(sharing, id, Modifier.align(Alignment.Center)) { Feel.tap(); scope.launch { sharing.send(context, id, state, credit(Card.entries.getOrNull(id - 1), state)) } }
                }
            }

            store.warningsAt(state.spot, state.now).forEach { w ->
                key(w.id) { Glass(100 + w.id.hashCode().mod(1000), 0) { WarningCard(w, state.now, state.weather.offset) } }
            }
            if (Crash.report != null) Glass(-1, 0) { CrashCard() }
            val update = Updater.state
            if (update.release != null) Glass(0, 0, onClick = Updater::show) { UpdateCard(update) }
            rows.forEachIndexed { row, cards ->
                key(cards.joinToString()) {
                    if (!cards[0].small) Glass(1 + cards[0].ordinal, row, onClick = { openCard(cards[0], 0, turns) }.takeIf { cards[0] in opens }) { CardContent(cards[0], state, openMap) { openCard(Card.Days, it, turns) } }
                    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (c in cards) Glass(1 + c.ordinal, row, Modifier.weight(1f).height((184 + (LocalDensity.current.fontScale - 1).coerceAtLeast(0f) * 80).dp), { openCard(c, 0, turns) }.takeIf { c in opens }) { CardContent(c, state, openMap) {} }
                    }
                }
            }
            val age = ((state.now - state.weather.fetched / 1000) / 60).toInt().coerceAtLeast(0)
            Text(
                store.problem?.let { if (it.endsWith("the last forecast.")) it.dropLast(1) + ", updated ${ago(age)}." else it } ?: if (store.loading) "Updating" else "Forecast by Open-Meteo, updated " + ago(age),
                Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 24.dp + bottom),
                color = Soft, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }
    }
    if (!calm) Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = fade() }) { state.tick; state.precip.drawSettled(state, this) }

    PullSun(fresh, state, Modifier.align(Alignment.TopCenter).padding(top = top)) { band.pull.coerceAtLeast(0f) / dp }
    // The header makes room for it.
    Box(
        Modifier.align(Alignment.TopCenter).sidePadding().widthIn(max = 560.dp).fillMaxSize().padding(top = top)
            .graphicsLayer { translationY = band.pull.coerceAtLeast(0f) * .5f },
    ) {
        Box(Modifier.graphicsLayer { translationX = shift() * .9f; alpha = fade() }) {
            Hero(state, ::progress, { scroll.value.toFloat() }, { band.pull.coerceAtLeast(0f) })
        }
        if (store.spots.size > 1) Row(
            Modifier.padding(start = 22.dp).graphicsLayer { translationY = (50 + extra * 16) * dp; alpha = 1 - smooth(0f, .4f, progress()) },
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            // With many cities only the ones around this one show, and a small dot says that there are more.
            val from = (store.index - DOTS / 2).coerceIn(0, (store.spots.size - DOTS).coerceAtLeast(0))
            val shown = from..minOf(from + DOTS - 1, store.spots.lastIndex)
            for (i in shown) key(i) {
                val more = i == shown.first && i > 0 || i == shown.last && i < store.spots.lastIndex
                val w by animateDpAsState(if (i == store.index) 18.dp else if (more) 4.dp else 6.dp, spring(if (calm) 1f else .55f, 500f), label = "dot")
                Box(Modifier.size(w, if (more) 4.dp else 6.dp).background(Color.White.copy(if (i == store.index) 1f else .38f), Capsule()))
            }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(14.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
            for ((icon, label, open) in listOf(
                Triple(Icons.MapPin, "Cities", openCities),
                Triple(Icons.GearSix, "Settings", openSettings),
            )) Box(
                Modifier.size(48.dp).glass(backdrop, lens = true, Capsule()).clickable(null, null, role = Role.Button) { Feel.tap(); open() },
                Alignment.Center,
            ) { Icon(icon, label, Modifier.size(22.dp)) }
        }
    }
    }
}

/** How much larger the text is than normal: 0 to .3. The lines at the top need that much more room. */
@Composable
private fun more() = (LocalDensity.current.fontScale - 1).coerceAtLeast(0f)

/** Small cards that follow each other share a row. */
private fun cardRows(cards: List<Card>): List<List<Card>> = buildList {
    var i = 0
    while (i < cards.size) {
        val two = cards[i].small && cards.getOrNull(i + 1)?.small == true
        add(cards.subList(i, i + if (two) 2 else 1))
        i += if (two) 2 else 1
    }
}

@Composable
private fun CardContent(card: Card, state: SkyState, openMap: () -> Unit, openDay: (Int) -> Unit) = when (card) {
    Card.Hours -> HoursCard(state)
    Card.Map -> MapCard(state, openMap)
    Card.Days -> DaysCard(state, openDay)
    Card.Aurora -> Store.get(LocalContext.current).aurora[state.spot.id]?.let { AuroraCard(it, state) } ?: Unit
    Card.Air -> AirCard(state)
    Card.Wind -> WindCard(state)
    Card.Sun -> SunCard(state)
    Card.Moon -> MoonCard(state)
    Card.Sea -> Store.get(LocalContext.current).sea[state.spot.id]?.let { SeaCard(state, it) } ?: Unit
    Card.Humidity -> HumidityCard(state)
    Card.Pressure -> PressureCard(state)
    Card.Feels -> FeelsCard(state)
    Card.Visibility -> VisibilityCard(state)
    Card.Tips -> TipsCard(state)
}

private const val DOTS = 9

/** Fades out above b and blurs on the way, so cards melt under the header. */
@Language("AGSL")
private const val EDGE_AGSL = """
uniform shader content;
uniform float a, b, r;
half4 main(float2 p) {
    if (p.y >= b) return content.eval(p);
    if (p.y <= a) return half4(0);
    float k = 1 - smoothstep(a, b, p.y);
    half4 c = half4(0);
    for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++)
        c += content.eval(p + float2(float(x), float(y)) * r * k * .5);
    return c / 25 * half(1 - k);
}
"""

/** Place, temperature and condition. They shrink into one line at the top while scrolling. */
@Composable
private fun Hero(state: SkyState, progress: () -> Float, scroll: () -> Float, pull: () -> Float) {
    val glow = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(.3f), blurRadius = 28f))
    val origin = TransformOrigin(0f, 0f)
    // A soft shade behind the small lines, so they stay readable over snow and bright cloud.
    Spacer(
        Modifier.fillMaxWidth().height(420.dp).graphicsLayer { alpha = 1 - smooth(.1f, .7f, progress()) }.drawBehind {
            scale(1f, .52f, Offset(0f, 285.dp.toPx())) {
                val c = Offset(70.dp.toPx(), 285.dp.toPx())
                drawCircle(Brush.radialGradient(listOf(Color(0x8A060B18), Color(0x5C060B18), Color.Transparent), c, 215.dp.toPx()), 215.dp.toPx(), c)
            }
        },
    )
    var width by remember { mutableStateOf(0) }
    val extra = more()
    val dragging by remember(state) { derivedStateOf { state.ahead > .08f } }
    val temp by remember(state) {
        derivedStateOf { state.weather.tempAt(state.time, state.now).let { if (dragging) fineDegrees(it) else degrees(it) } }
    }
    val dp = LocalDensity.current.density

    Text(
        state.spot.name,
        // The two buttons are beside it.
        Modifier.padding(start = 22.dp, end = 128.dp).graphicsLayer { translationY = lerp(17f, 9f - extra * 14, progress()) * dp },
        autoSize = TextAutoSize.StepBased(16.sp, 22.sp, .5.sp), fontWeight = FontWeight.SemiBold, style = glow, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    // Two weights of the same number cross-fade, so it stays readable when small.
    for (weight in listOf(FontWeight.Light, FontWeight.SemiBold)) {
        val big = weight == FontWeight.Light
        Box(
            Modifier
                .padding(start = 22.dp)
                .graphicsLayer {
                    val p = progress()
                    val s = lerp(1f + pull() / dp * .0009f, .15f, p)
                    scaleX = s; scaleY = s
                    transformOrigin = origin
                    translationX = -6f * (1 - p) * dp
                    translationY = lerp(44f + pull() / dp * .28f, 34f, p) * dp
                    alpha = if (big) 1 - smooth(.55f, .9f, p) else smooth(.55f, .9f, p)
                }
                .onGloballyPositioned { if (!big) width = it.size.width }
                .clearAndSetSemantics { if (big) contentDescription = temp },
        ) { RollingNumber(temp, weight) }
    }
    val condition by remember(state) {
        derivedStateOf {
            codeLabel(
                if (state.ahead < .5f) state.weather.code else state.weather.hour(state.time).code,
                Sun.height(state.spot, state.time) < 0,
            )
        }
    }
    Text(
        condition,
        Modifier.padding(start = 22.dp).graphicsLayer {
            val p = progress()
            val s = lerp(1f, .8f, p)
            scaleX = s; scaleY = s
            transformOrigin = origin
            translationX = p * (width * .15f + 7 * dp)
            translationY = lerp(236f + pull() / dp * .36f, 39f, p) * dp
        },
        fontSize = 20.sp, fontWeight = FontWeight.Medium, style = glow,
    )
    // These lines follow the finger too.
    val lines by remember(state) {
        derivedStateOf {
            val w = state.weather
            val day = if (dragging) w.day(state.time) else w.days.first()
            val high = if (day === w.days.first()) "High" else "${day.name} high"
            listOfNotNull(
                "Feels like ${w.feelsAt(state.time, state.now).let { if (dragging) fineDegrees(it) else degrees(w.feels) }}",
                "$high ${degrees(day.high)}   ${if (high == "High") "Low" else "low"} ${degrees(day.low)}",
                if (dragging) "Forecast for ${clock(state.time, w.offset)}" else w.measured?.let { "Measured ${clock(it.time, w.offset)}, ${it.name}" },
            )
        }
    }
    for ((i, line) in lines.withIndex()) Text(
        line,
        Modifier.padding(start = 22.dp).graphicsLayer {
            translationY = (265 + extra * 12 + i * (25 + extra * 14) + pull() / dp * (.40f + i * .04f)) * dp - scroll() * .5f
            alpha = 1 - smooth(0f, .45f, progress())
        },
        color = Color.White.copy(if (i == 2) .80f else .93f), fontSize = if (i == 2) 13.sp else 16.sp, fontWeight = FontWeight.Medium, style = glow, maxLines = 1,
    )
}

/** Digits roll like an odometer when the temperature changes. */
@Composable
private fun RollingNumber(text: String, weight: FontWeight) = Row {
    val dot = text.indexOf('.')
    val whole = if (dot < 0) text.dropLast(1) else text.take(dot)
    whole.forEachIndexed { i, ch ->
        // Keyed from the right, so the ones column stays the ones column when a digit is added.
        key(whole.length - i) {
            AnimatedContent(
                ch,
                transitionSpec = {
                    if (Prefs.calm) fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    else (slideInVertically(spring(.75f, 260f, IntOffset(1, 1))) { it / 2 } + fadeIn(tween(180)))
                        .togetherWith(slideOutVertically(spring(1f, 300f)) { -it / 2 } + fadeOut(tween(140)))
                },
                label = "digit",
            ) { Text("$it", fontSize = 150.sp, lineHeight = 170.sp, letterSpacing = (-5).sp, fontWeight = weight, softWrap = false) }
        }
    }
    // The decimal is small and changes at once, so it keeps up with a fast finger. It stands on the line of the
    // degree sign: the rolling digits have no steady line of their own.
    if (dot >= 0) Text(text.substring(dot, dot + 2), Modifier.alignByBaseline(), fontSize = 64.sp, lineHeight = 72.sp, fontWeight = weight, softWrap = false)
    Text("°", Modifier.alignByBaseline(), fontSize = 150.sp, lineHeight = 170.sp, letterSpacing = (-5).sp, fontWeight = weight, softWrap = false)
}

/** Asks once, after the app closed by itself. */
@Composable
private fun CrashCard() {
    val context = LocalContext.current
    Column(Modifier.padding(18.dp, 16.dp)) {
        Text("Horizon closed by itself", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("A report helps to fix it. It has the error, the version and the phone model, but not where you are.", Modifier.padding(top = 4.dp), fontSize = 15.sp, lineHeight = 20.sp)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Pill("Send report") { Feel.tap(); Crash.send(context) }
            Text("No", Modifier.clickable(role = Role.Button) { Feel.tap(); Crash.drop(context) }.padding(20.dp, 12.dp), fontWeight = FontWeight.SemiBold)
        }
    }
}
