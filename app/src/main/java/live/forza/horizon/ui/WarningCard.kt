package live.forza.horizon.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import live.forza.horizon.data.Warning

/** An official warning. Closed it says what and when, open it says it in the words of the forecaster. */
@Composable
fun WarningCard(w: Warning, now: Double, offset: Int) {
    var open by rememberSaveable(w.id) { mutableStateOf(false) }
    Column(
        Modifier
            .clickable(null, null, onClickLabel = if (open) "Show less" else "Show the full warning", role = Role.Button) { Feel.tap(); open = !open }
            .animateContentSize(spring(.8f, 380f))
            .padding(16.dp, 14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Color(w.level.color), RoundedRectangle(13.dp)), Alignment.Center) {
                Icon(Icons.Warning, null, Modifier.size(24.dp), tint = Color(0xFF1B1408))
            }
            Column(Modifier.weight(1f)) {
                Text(w.title, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                Text(w.time(now, offset), color = Soft, fontSize = 14.sp)
            }
            Icon(Icons.CaretRight, null, Modifier.size(16.dp).graphicsLayer { rotationZ = if (open) -90f else 90f }, tint = Soft)
        }
        if (open) {
            Text(w.text, Modifier.padding(top = 12.dp), fontSize = 15.sp, lineHeight = 21.sp)
            Text("${w.area}. Icelandic Met Office", Modifier.padding(top = 8.dp), color = Soft, fontSize = 13.sp)
        }
    }
}
