package live.forza.horizon

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import java.time.Instant
import kotlin.concurrent.thread

/**
 * Remembers why the app closed by itself, and offers it once on the next start. It stays on the phone
 * until the user sends it, and it never holds a place.
 */
object Crash {
    /** The report that waits for an answer. */
    var report by mutableStateOf<String?>(null)
        private set

    private fun file(c: Context) = File(c.filesDir, "crash.txt")

    private fun head(what: String, time: Long) =
        "Horizon ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n$what, ${Instant.ofEpochMilli(time)}\n\n"

    fun watch(c: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file(c).writeText(head("Closed by an error", System.currentTimeMillis()) + clean(e.stackTraceToString())) }
            before?.uncaughtException(t, e)
        }
        thread {
            runCatching {
                val saved = file(c).takeIf { it.exists() }?.readText()
                report = saved ?: frozen(c)
            }
        }
    }

    /** Android itself keeps a note when the app hung or a part below Kotlin failed. */
    private fun frozen(c: Context): String? {
        val prefs = c.getSharedPreferences("crash", Context.MODE_PRIVATE)
        val seen = prefs.getLong("seen", 0)
        val all = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 5)
        prefs.edit { putLong("seen", System.currentTimeMillis()) }
        if (seen == 0L) return null
        val x = all.firstOrNull { it.timestamp > seen && it.reason in listOf(ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_CRASH_NATIVE) } ?: return null
        val hung = x.reason == ApplicationExitInfo.REASON_ANR
        // The first thread in the list is the one that draws the screen. The other kind is not text.
        val trace = if (hung) x.traceInputStream?.bufferedReader()?.use { r -> r.lineSequence().dropWhile { !it.startsWith("\"main\"") }.takeWhile { it.isNotBlank() }.take(80).joinToString("\n") } else null
        return head(if (hung) "Did not respond" else "Closed by the system", x.timestamp) + clean(listOfNotNull(x.description, trace).joinToString("\n"))
    }

    /** Takes places out of addresses, and keeps it short enough for a message. */
    fun clean(text: String) = text.replace(Regex("(lat|lon|latitude|longitude)=[-0-9.,%A-Fa-f]+"), "$1=x").take(12_000)

    fun send(c: Context) {
        val text = report ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Horizon report").putExtra(Intent.EXTRA_TEXT, text)
        c.startActivity(Intent.createChooser(send, null))
        drop(c)
    }

    fun drop(c: Context) {
        report = null
        file(c).delete()
    }
}
