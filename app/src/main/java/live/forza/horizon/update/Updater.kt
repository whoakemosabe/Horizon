package live.forza.horizon.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import live.forza.horizon.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val url: String, val size: Long, val notes: List<String>)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Ready(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class Failed(val message: String, val release: Release?) : UpdateState
}

/** Finds the newest release on GitHub, downloads its APK and installs it over this one. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/whoakemosabe/horizon/releases/latest"

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)

    /** What the newest release says it changed. */
    var latest by mutableStateOf<Release?>(null)
        private set

    suspend fun check() {
        if (state is UpdateState.Downloading || state is UpdateState.Installing) return
        state = UpdateState.Checking
        state = try {
            val release = withContext(Dispatchers.IO) {
                val c = open(LATEST)
                try {
                    when (c.responseCode) {
                        200 -> parse(c.inputStream.bufferedReader().use { it.readText() })
                        404 -> null
                        else -> throw IOException("GitHub returned ${c.responseCode}")
                    }
                } finally {
                    c.disconnect()
                }
            }
            latest = release
            if (release != null && isNewer(release.version, BuildConfig.VERSION_NAME)) UpdateState.Ready(release)
            else UpdateState.UpToDate
        } catch (e: CancellationException) {
            state = UpdateState.Idle
            throw e
        } catch (_: Exception) {
            UpdateState.Failed("Could not reach GitHub. Try again later.", null)
        }
    }

    suspend fun install(context: Context, release: Release) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        state = UpdateState.Downloading(release, 0f)
        try {
            val apk = withContext(Dispatchers.IO) { download(context, release) }
            state = UpdateState.Installing(release)
            withContext(Dispatchers.IO) { commit(context, apk) }
        } catch (e: CancellationException) {
            state = UpdateState.Ready(release)
            throw e
        } catch (_: Exception) {
            state = UpdateState.Failed("The download failed. Try again.", release)
        }
    }

    private fun download(context: Context, release: Release): File {
        val out = File(context.cacheDir, "horizon.apk")
        val c = open(release.url)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            var done = 0L
            var shown = 0
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val percent = (done * 100 / release.size.coerceAtLeast(1)).toInt().coerceAtMost(100)
                        if (percent != shown) {
                            shown = percent
                            state = UpdateState.Downloading(release, percent / 100f)
                        }
                    }
                }
            }
            if (release.size > 0 && done != release.size) throw IOException("Incomplete download")
        } finally {
            c.disconnect()
        }
        return out
    }

    /** Android checks that the new APK has the same signing key before it replaces this one. */
    private fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // Skips the prompt once Horizon has installed itself at least once.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("horizon.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val done = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(done.intentSender)
        }
    }

    fun parse(json: String): Release? {
        val o = JSONObject(json)
        val assets = o.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject)
            .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        return Release(
            o.getString("tag_name").removePrefix("v"), apk.getString("browser_download_url"),
            apk.optLong("size"), whatsNew(o.optString("body")),
        )
    }

    /** The "- " lines under "## What's new"; CI writes them from the commits. */
    fun whatsNew(body: String): List<String> =
        body.lines().dropWhile { it.trim() != "## What's new" }.drop(1)
            .dropWhile { it.isBlank() }.takeWhile { it.startsWith("- ") }.map { it.removePrefix("- ").trim() }

    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 60_000
        setRequestProperty("User-Agent", "Horizon/${BuildConfig.VERSION_NAME}")
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> Updater.state = UpdateState.Idle
            else -> {
                val release = (Updater.state as? UpdateState.Installing)?.release
                Updater.state = UpdateState.Failed("Android did not install the update.", release)
            }
        }
    }
}
