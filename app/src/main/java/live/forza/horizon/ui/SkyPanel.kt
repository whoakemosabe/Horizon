package live.forza.horizon.ui

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import live.forza.horizon.data.Store
import live.forza.horizon.notify.Notifier
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch
import live.forza.horizon.BuildConfig
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Sun
import live.forza.horizon.data.clock
import live.forza.horizon.sky.SkyState
import live.forza.horizon.update.UpdateState
import live.forza.horizon.update.Updater
import kotlin.math.roundToInt

class Options(val lens: Boolean, val stats: Boolean, val sharp: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkyPanel(state: SkyState, store: Store, options: Options, onOptions: (Options) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xF01A2233),
        contentColor = Color.White,
        scrimColor = Color(0x5502040A),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
            Heading("Try another sky")
            val items = Sky.entries.map { it.label to it.icon(false) } + ("Real" to Icons.ArrowCounterClockwise)
            items.chunked(4).forEachIndexed { r, row ->
                Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { c, (label, icon) ->
                        val sky = Sky.entries.getOrNull(r * 4 + c)
                        Choice(label, icon, sky != null && sky == state.trySky, Modifier.weight(1f)) {
                            if (sky == null) state.reset() else {
                                state.trySky = sky
                                // The aurora needs a dark sky.
                                if (sky == Sky.Aurora && Sun.height(state.spot, state.base) > -.1f) state.tryHour = 23f
                            }
                        }
                    }
                }
            }
            Label("Time", clock(state.base, state.weather.offset))
            Slider(
                Math.floorMod(state.base.toLong() + state.weather.offset, 86400L) / 3600f,
                { state.tryHour = it }, valueRange = 0f..23.98f,
            )
            Label("Wind", "${state.wind.roundToInt()} m/s")
            Slider(state.wind, { state.tryWind = it }, valueRange = 0f..30f)

            Spacer(Modifier.height(14.dp))
            Heading("Settings")
            val context = LocalContext.current
            var on by remember { mutableStateOf(Notifier.active(store)) }
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                if (ok) Notifier.show(store) else context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
                on = ok
            }
            Toggle("Weather in the status bar", on) { want ->
                Notifier.enable(store, want)
                if (want && !Notifier.allowed(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else on = want
            }
            Toggle("Show frame rate", options.stats) { onOptions(Options(options.lens, it, options.sharp)) }
            Toggle("Lens on the glass edges", options.lens) { onOptions(Options(it, options.stats, options.sharp)) }
            Toggle("Full resolution sky", options.sharp) { onOptions(Options(options.lens, options.stats, it)) }

            Spacer(Modifier.height(14.dp))
            Heading("Updates")
            val update = Updater.state
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Horizon ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Medium)
                    Text(
                        when (update) {
                            UpdateState.Checking -> "Checking"
                            UpdateState.UpToDate -> "This is the newest version"
                            is UpdateState.Ready -> "Version ${update.release.version} is ready"
                            is UpdateState.Downloading -> "Downloading"
                            is UpdateState.Installing -> "Installing"
                            is UpdateState.Failed -> update.message
                            UpdateState.Idle -> ""
                        },
                        color = Soft, fontSize = 14.sp,
                    )
                }
                Pill("Check") { scope.launch { Updater.check() } }
            }
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(bottom = 12.dp), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Label(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
    Text(name, Modifier.weight(1f))
    Text(value, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Toggle(text: String, on: Boolean, set: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().height(52.dp).toggleable(on, role = Role.Switch, onValueChange = set),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f))
    Switch(on, null)
}

@Composable
private fun Choice(label: String, icon: ImageVector, on: Boolean, modifier: Modifier, pick: () -> Unit) {
    val back by animateColorAsState(if (on) Color.White else Color.White.copy(.09f), label = "choice")
    val ink by animateColorAsState(if (on) Color(0xFF111827) else Color.White, label = "ink")
    Column(
        modifier.height(78.dp).clip(RoundedRectangle(20.dp)).background(back).clickable(role = Role.Button, onClick = pick),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(26.dp), tint = ink)
        Text(label, Modifier.padding(top = 4.dp), color = ink, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
fun Pill(text: String, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedRectangle(24.dp)).background(Color.White).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 12.dp),
    color = Color(0xFF111827), fontWeight = FontWeight.SemiBold,
)
