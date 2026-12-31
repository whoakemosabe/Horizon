package live.forza.horizon.ui

import android.content.res.Configuration
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import live.forza.horizon.R

@OptIn(ExperimentalTextApi::class)
private fun hanken(weight: Int) =
    Font(R.font.hanken_grotesk, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Hanken = FontFamily(hanken(300), hanken(400), hanken(500), hanken(600))

val Soft = Color.White.copy(alpha = .84f)

@Composable
fun HorizonTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, onPrimary = Color(0xFF111827))) {
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalTextStyle provides TextStyle(color = Color.White, fontFamily = Hanken, fontSize = 16.sp),
            content = content,
        )
    }
}

/** Charts and cards have a fixed place for every text. It grows with the text size of the phone, but only this far. */
private const val MOST = 1.3f

@Composable
fun Readable(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val capped = remember(context, density) {
        if (density.fontScale <= MOST) density
        else Density(context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = MOST }))
    }
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}

/** A width that holds text, so it grows with the text. */
@Composable
fun Dp.text(): Dp = this * LocalDensity.current.fontScale.coerceIn(1f, MOST)
