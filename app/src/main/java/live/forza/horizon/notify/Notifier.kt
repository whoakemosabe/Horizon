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
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import live.forza.horizon.MainActivity
import live.forza.horizon.R
import live.forza.horizon.data.Level
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.degrees
import live.forza.horizon.data.windText
import live.forza.horizon.update.Updater

/** The weather notification that is always there. The status bar icon is the temperature itself. */
object Notifier {
    private const val CHANNEL = "weather"
    private const val ID = 1
    private const val JOB = 1

    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** The place chosen in Settings, else your location, else the first city. */
    fun spot(store: Store): Spot? =
        store.spots.firstOrNull { it.id == Prefs.place } ?: store.spots.firstOrNull { it.isHere } ?: store.spots.firstOrNull()

    /** True the first time only, so the app never nags. */
    fun askOnce(store: Store): Boolean {
        if (allowed(store.context) || store.prefs.getBoolean("asked", false)) return false
        store.prefs.edit { putBoolean("asked", true) }
        return true
    }

    /** Brings the notification and the background updates in line with Settings. */
    fun show(store: Store) {
        val c = store.context
        Brief.plan(c)
        schedule(c, allowed(c) && (Prefs.status || Prefs.anyAlert || Prefs.brief))
        if (!Prefs.status || !allowed(c)) {
            c.getSystemService(NotificationManager::class.java).cancel(ID)
            return
        }
        val spot = spot(store) ?: return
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
        val condition = codeLabel(w.code, Sun.height(spot, now) < 0)
        val official = store.warningsAt(spot, now).firstOrNull()
        val event = w.event(now)
        val title = official?.let { "${it.level.label}: ${it.event.lowercase()}" } ?: event?.text ?: condition
        val feels = "Feels like ${degrees(w.feels)}, wind ${windText(w.wind)}".replace(" m/s", "\u00A0m/\u2060s") // stays on one line
        val text = if (official != null) "${official.time(now, w.offset)}. $feels" else feels
        val chart = NotifyChart(c, w, now, event.takeIf { official == null }) // the icon must fit the title

        fun RemoteViews.both() {
            setTextViewText(R.id.temp, degrees(w.temp))
            setTextViewText(R.id.title, title)
            setViewVisibility(R.id.mark, if (official == null) View.GONE else View.VISIBLE)
            // Yellow on white can't be seen, so the light theme gets a deeper one.
            if (official != null) setColorInt(
                R.id.mark, "setColorFilter",
                when (official.level) { Level.Yellow -> 0xFFC98A00.toInt(); Level.Orange -> 0xFFDB6A00.toInt(); Level.Red -> 0xFFD32626.toInt() },
                official.level.color.toInt(),
            )
        }
        val small = RemoteViews(c.packageName, R.layout.notify_small).apply {
            both()
            // The triangle has the color of the warning, so its name can go. That leaves room for the rest.
            if (official != null) {
                setTextViewText(R.id.title, official.event.lowercase().replaceFirstChar(Char::uppercase))
                setContentDescription(R.id.mark, "${official.level.label} warning")
            }
            setTextViewText(R.id.end, chart.end)
            setImageViewBitmap(R.id.bar, chart.bar())
            setContentDescription(R.id.bar, chart.words)
            removeAllViews(R.id.slots)
            for (slot in chart.slots()) addView(
                R.id.slots,
                if (slot == null) RemoteViews(c.packageName, R.layout.notify_event).apply { setImageViewResource(R.id.icon, event!!.icon); setInt(R.id.icon, "setColorFilter", Color.WHITE) }
                else RemoteViews(c.packageName, R.layout.notify_temp).apply { setTextViewText(R.id.number, slot) },
            )
        }
        val open = RemoteViews(c.packageName, R.layout.notify_open).apply {
            both()
            setTextViewText(R.id.text, text)
            setIcon(R.id.chart, "setImageIcon", Icon.createWithBitmap(chart.draw(dark = false)), Icon.createWithBitmap(chart.draw(dark = true)))
            setContentDescription(R.id.chart, chart.words)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return Notification.Builder(c, CHANNEL)
            .setSmallIcon(Icon.createWithBitmap(number(c, degrees(w.temp))))
            .setColor(0xFF3D7BD0.toInt())
            // For watches and phones that show their own layout.
            .setContentTitle("${degrees(w.temp)} $title")
            .setContentText(text)
            .setSubText(spot.name)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(small)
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

    /** Android wakes the app now and then when there is a network. No service runs in between. */
    private fun schedule(c: Context, on: Boolean) {
        val s = c.getSystemService(JobScheduler::class.java)
        val old = s.getPendingJob(JOB)
        val every = Prefs.minutes * 60_000L
        if (!on) { if (old != null) s.cancel(JOB); return }
        if (old?.intervalMillis == every) return
        s.schedule(
            JobInfo.Builder(JOB, ComponentName(c, RefreshJob::class.java))
                .setPeriodic(every)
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
            val store = Store.get(this@RefreshJob)
            val spot = Notifier.spot(store)
            store.refresh(Prefs.minutes - 5, locate = Prefs.follow && spot?.isHere == true && store.canFollow, only = spot)
            Alerts.check(store)
            Brief.send(store)
            Updater.look(store.context)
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
