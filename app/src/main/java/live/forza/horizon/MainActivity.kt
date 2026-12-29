package live.forza.horizon

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import live.forza.horizon.ui.FrameStats
import live.forza.horizon.ui.HomeScreen
import live.forza.horizon.ui.HorizonTheme
import live.forza.horizon.update.Updater

class MainActivity : ComponentActivity() {
    private val stats = FrameStats()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        stats.attach(window)
        setContent { HorizonTheme { HomeScreen(stats) } }
        if (savedInstanceState == null) lifecycleScope.launch { Updater.check() }
    }

    override fun onDestroy() {
        stats.detach(window)
        super.onDestroy()
    }
}
