package live.forza.horizon.ui

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * Asks for a permission after a tap. When it was refused for good, Android gives no question and says no at once.
 * Then only the settings of the phone can change it, so this opens them. [hint] says what to choose there.
 */
@Composable
fun rememberAsk(permission: String, hint: String, done: (Boolean) -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val asked = remember { object { var at = 0L; var reason = false } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        done(ok)
        val a = activity ?: return@rememberLauncherForActivityResult
        // A real question takes a person longer than this, and after a first "no" Android wants a reason next time.
        val silent = SystemClock.elapsedRealtime() - asked.at < 500 && !asked.reason && !a.shouldShowRequestPermissionRationale(permission)
        if (!ok && silent) runCatching {
            a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null)))
            Toast.makeText(a, hint, Toast.LENGTH_LONG).show()
        }
    }
    return {
        asked.at = SystemClock.elapsedRealtime()
        asked.reason = activity?.shouldShowRequestPermissionRationale(permission) == true
        launcher.launch(permission)
    }
}

/** Keeps text away from the camera and the buttons when the phone lies on its side. */
@Composable
fun Modifier.sidePadding(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
