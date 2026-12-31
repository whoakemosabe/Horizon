package live.forza.horizon.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import live.forza.horizon.BuildConfig
import live.forza.horizon.MainActivity
import live.forza.horizon.R
import live.forza.horizon.notify.Notifier
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** [behind] is how many versions this phone skips with it; [notes] are the news of all of them. */
data class Release(val version: String, val url: String, val size: Long, val notes: List<String>, val behind: Int = 1)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Ready(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class Failed(val message: String, val release: Release?) : UpdateState
}

val UpdateState.release: Release?
    get() = when (this) {
        is UpdateState.Ready -> release
        is UpdateState.Downloading -> release
        is UpdateState.Installing -> release
        is UpdateState.Failed -> release
        else -> null
    }

/** Finds the newest release on GitHub, downloads its APK and installs it over this one. */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/whoakemosabe/horizon/releases?per_page=20"
    private const val NEWEST = "https://github.com/whoakemosabe/horizon/releases/latest"
    private const val CHANNEL = "updates"
    private const val ID = 2
    const val OPEN = "live.forza.horizon.UPDATE"

    // A download goes on when its screen closes.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)

    /** The popup. It opens by itself once for each version. */
    var open by mutableStateOf(false)
        private set

    /** The app is on the screen, so no notification is needed. */
    var visible = false

    private var wanted = false

    /** What the newest release says it changed. */
    var latest by mutableStateOf<Release?>(null)
        private set

    private val busy get() = state is UpdateState.Downloading || state is UpdateState.Installing || state is UpdateState.Checking

    private fun prefs(c: Context) = c.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Opens the popup, now or as soon as the release is known. */
    fun show() {
        if (state.release != null) open = true else wanted = true
    }

    /** Closes the popup. The card on the first page still offers the update. */
    fun later(context: Context) {
        open = false
        state.release?.let { r -> prefs(context).edit { putString("later", r.version) } }
    }

    /**
     * A quiet look for something new. It first reads where the link to the newest release leads, which has
     * no limit, and asks for the details only when that is a version it does not know yet.
     */
    suspend fun look(context: Context) {
        if (busy) return
        try {
            val tag = withContext(Dispatchers.IO) { newest() } ?: return
            if (tag == latest?.version && (state.release != null || state == UpdateState.UpToDate)) return
            val found = withContext(Dispatchers.IO) { fetch() } ?: return
            if (!busy) take(context, found)
        } catch (_: IOException) {
        } catch (_: JSONException) {
        }
    }

    /** The button in Settings. */
    suspend fun check(context: Context) {
        if (busy) return
        state = UpdateState.Checking
        try {
            val found = withContext(Dispatchers.IO) { fetch() }
            if (found != null) { wanted = true; take(context, found) } else state = UpdateState.UpToDate
        } catch (e: CancellationException) {
            state = UpdateState.Idle
            throw e
        } catch (_: Exception) {
            state = UpdateState.Failed("Could not reach GitHub. Try again later.", null)
        }
    }

    private fun take(context: Context, release: Release) {
        latest = release
        if (isNewer(release.version, BuildConfig.VERSION_NAME)) {
            state = UpdateState.Ready(release)
            if (wanted || prefs(context).getString("later", null) != release.version) open = true
            if (!visible) tell(context, release)
        } else state = UpdateState.UpToDate
        wanted = false
    }

    /** One notification for each version, for when the app is closed. */
    private fun tell(c: Context, release: Release) {
        if (!Notifier.allowed(c) || prefs(c).getString("told", null) == release.version) return
        prefs(c).edit { putString("told", release.version) }
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            ID,
            Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.n_update)
                .setColor(0xFF3D7BD0.toInt())
                .setContentTitle("Horizon ${release.version} is ready")
                .setContentText(release.notes.firstOrNull() ?: "Tap to see what is new")
                .setStyle(Notification.BigTextStyle().bigText(release.notes.take(4).joinToString("\n").ifEmpty { "Tap to see what is new" }))
                .setContentIntent(
                    PendingIntent.getActivity(
                        c, ID, Intent(c, MainActivity::class.java).setAction(OPEN),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                .setAutoCancel(true)
                .build(),
        )
    }

    /** The notification has done its work once the popup is on the screen. */
    fun seen(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(ID)

    fun install(context: Context, release: Release) {
        if (busy) return
        val c = context.applicationContext
        if (!c.packageManager.canRequestPackageInstalls()) {
            state = UpdateState.Failed("Allow Horizon to install updates, then come back and tap again.", release)
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        state = UpdateState.Downloading(release, 0f)
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { download(c, release) }
                state = UpdateState.Installing(release)
                withContext(Dispatchers.IO) { commit(c, apk) }
            } catch (_: Exception) {
                state = UpdateState.Failed("The download failed. Try again.", release)
            }
        }
    }

    /** The version behind the "latest" link, without following it. */
    private fun newest(): String? {
        val c = open(NEWEST).apply { instanceFollowRedirects = false; requestMethod = "HEAD" }
        try {
            return c.getHeaderField("Location")?.substringAfter("/tag/v", "")?.ifEmpty { null }
        } finally {
            c.disconnect()
        }
    }

    private fun fetch(): Release? {
        val c = open(RELEASES)
        try {
            if (c.responseCode != 200) throw IOException("GitHub returned ${c.responseCode}")
            return parse(c.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_NAME)
        } finally {
            c.disconnect()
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

    /** The newest release, with the news of every version after [local]. */
    fun parse(json: String, local: String): Release? {
        val list = JSONArray(json)
        val all = (0 until list.length()).map(list::getJSONObject)
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .mapNotNull { o ->
                val assets = o.getJSONArray("assets")
                val apk = (0 until assets.length()).map(assets::getJSONObject)
                    .firstOrNull { it.getString("name").endsWith(".apk") } ?: return@mapNotNull null
                Release(
                    o.getString("tag_name").removePrefix("v"), apk.getString("browser_download_url"),
                    apk.optLong("size"), whatsNew(o.optString("body")),
                )
            }
            .sortedWith { a, b -> if (isNewer(a.version, b.version)) -1 else if (isNewer(b.version, a.version)) 1 else 0 }
        val top = all.firstOrNull() ?: return null
        val missed = all.filter { isNewer(it.version, local) }
        if (missed.isEmpty()) return top
        return top.copy(notes = missed.flatMap { it.notes }.distinct().take(12), behind = missed.size)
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
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { ask ->
                    // Only Android sends this. Even so, it may open the installer only: no page of this app, and no access to its files.
                    if (ask.resolveActivity(context.packageManager)?.packageName == context.packageName) {
                        Updater.state = UpdateState.Failed("Android did not install the update.", (Updater.state as? UpdateState.Installing)?.release)
                        return
                    }
                    ask.removeFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                    )
                    context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            PackageInstaller.STATUS_SUCCESS -> Updater.state = UpdateState.Idle
            else -> {
                val release = (Updater.state as? UpdateState.Installing)?.release
                Updater.state = UpdateState.Failed("Android did not install the update.", release)
            }
        }
    }
}
