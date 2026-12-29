package live.forza.horizon.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import live.forza.horizon.MainActivity
import live.forza.horizon.R
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.degrees
import kotlin.math.max
import kotlin.math.roundToInt

/** The weather notification that is always there. The status bar icon is the temperature itself. */
object Notifier {
    private const val CHANNEL = "weather"
    private const val ID = 1
    private const val JOB = 1

    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun wanted(store: Store) = store.prefs.getBoolean("notify", true)
    fun active(store: Store) = wanted(store) && allowed(store.context)

    /** True the first time only, so the app never nags. */
    fun askOnce(store: Store): Boolean {
        if (allowed(store.context) || store.prefs.getBoolean("asked", false)) return false
        store.prefs.edit { putBoolean("asked", true) }
        return true
    }

    fun enable(store: Store, on: Boolean) {
        store.prefs.edit { putBoolean("notify", on) }
        if (on) show(store) else {
            store.context.getSystemService(NotificationManager::class.java).cancel(ID)
            store.context.getSystemService(JobScheduler::class.java).cancel(JOB)
        }
    }

    fun show(store: Store) {
        if (!active(store)) return
        schedule(store.context)
        // Your own location if there is one, else the first city.
        val spot = store.spots.firstOrNull { it.isHere } ?: store.spots.firstOrNull() ?: return
        val manager = store.context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Current weather", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        manager.notify(ID, build(store, spot) ?: return)
    }

    private fun build(store: Store, spot: Spot): Notification? {
        val c = store.context
        val w = store.weather[spot.id] ?: return null
        val now = System.currentTimeMillis() / 1000.0
        val title = "${degrees(w.temp)} ${codeLabel(w.code, Sun.height(spot, now) < 0)}"
        val text = "Feels like ${degrees(w.feels)}, wind ${w.wind.roundToInt()} m/s"
        val warning = w.warning(now)
        val today = w.days.first()

        val open = RemoteViews(c.packageName, R.layout.notify_open).apply {
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.text, "$text\nHigh ${degrees(today.high)}, low ${degrees(today.low)}")
            setTextViewText(R.id.warning, warning)
            setViewVisibility(R.id.warning, if (warning == null) View.GONE else View.VISIBLE)
            removeAllViews(R.id.hours)
            for (h in w.hours.filter { it.time > now }.take(6)) addView(
                R.id.hours,
                RemoteViews(c.packageName, R.layout.notify_hour).apply {
                    setTextViewText(R.id.hour, clock(h.time.toDouble(), w.offset))
                    setImageViewResource(R.id.icon, icon(h.code, Sun.height(spot, h.time.toDouble()) < 0))
                    setTextViewText(R.id.temp, degrees(h.temp))
                },
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return Notification.Builder(c, CHANNEL)
            .setSmallIcon(Icon.createWithBitmap(number(c, degrees(w.temp))))
            .setContentTitle(title)
            .setContentText(warning ?: text)
            .setSubText(spot.name)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomBigContentView(open)
            .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), flags))
            // From Android 14 it can be swiped away; this puts it back.
            .setDeleteIntent(PendingIntent.getBroadcast(c, 0, Intent(c, NotifyReceiver::class.java), flags))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(w.fetched)
            .setShowWhen(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    /** The temperature drawn as large as the icon allows. */
    private fun number(c: Context, text: String): Bitmap {
        val size = (24 * c.resources.displayMetrics.density).roundToInt().coerceAtLeast(48)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = size.toFloat()
        }
        val box = Rect()
        paint.getTextBounds(text, 0, text.length, box)
        paint.textSize *= size / max(box.width() * 1.02f, box.height() * 1.25f)
        paint.getTextBounds(text, 0, text.length, box)
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawText(text, size / 2f - box.exactCenterX(), size / 2f - box.exactCenterY(), paint)
        }
    }

    private fun icon(code: Int, night: Boolean): Int = when (Sky.of(code)) {
        Sky.Clear, Sky.Aurora -> if (night) R.drawable.n_moon_stars else R.drawable.n_sun
        Sky.Cloudy -> if (code == 3) R.drawable.n_cloud else if (night) R.drawable.n_cloud_moon else R.drawable.n_cloud_sun
        Sky.Rain -> R.drawable.n_cloud_rain
        Sky.Snow -> R.drawable.n_cloud_snow
        Sky.Fog -> R.drawable.n_cloud_fog
        Sky.Thunder -> R.drawable.n_cloud_lightning
    }

    /** Android wakes the app about every 30 minutes when there is a network. No service runs in between. */
    private fun schedule(c: Context) {
        val s = c.getSystemService(JobScheduler::class.java)
        if (s.getPendingJob(JOB) != null) return
        s.schedule(
            JobInfo.Builder(JOB, ComponentName(c, RefreshJob::class.java))
                .setPeriodic(30 * 60_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build(),
        )
    }
}

class RefreshJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.Main).launch {
            Store.get(this@RefreshJob).refresh(20, locate = false)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }
}

/** After a restart, an update, or a swipe: show the last weather again at once. */
class NotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Notifier.show(Store.get(context))
}
