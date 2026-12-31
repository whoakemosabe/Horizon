package live.forza.horizon

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import live.forza.horizon.data.Store
import live.forza.horizon.sky.Scene
import live.forza.horizon.sky.warmSky
import live.forza.horizon.ui.Feel
import live.forza.horizon.ui.HomeScreen
import live.forza.horizon.ui.HorizonTheme
import live.forza.horizon.update.Updater

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        Feel.start(this)
        Store.get(this).spot?.let { warmSky(applicationContext, Scene.of(it)) }
        setContent { HorizonTheme { HomeScreen() } }
        if (savedInstanceState == null) onNewIntent(intent)
    }

    /** The notification about a new version leads to its popup. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Updater.OPEN) Updater.show()
    }
}
