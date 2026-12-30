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
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import kotlin.math.floor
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
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Weather
import live.forza.horizon.data.codeIcon
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.compassShort
import live.forza.horizon.data.degrees
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.windText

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
        schedule(c, allowed(c) && (Prefs.status || Prefs.anyAlert))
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
        fun night(t: Double) = Sun.height(spot, t) < 0
        val condition = codeLabel(w.code, night(now))
        val official = store.warningsAt(spot, now).firstOrNull()
        val warning = official?.let { "${it.title}. ${it.time(now, w.offset)}" } ?: w.warning(now)
        val text = "Feels like ${degrees(w.feels)}, wind ${windText(w.wind)}"
        val today = w.days.first()

        val small = RemoteViews(c.packageName, R.layout.notify_small).apply {
            setImageViewResource(R.id.icon, codeIcon(w.code, night(now), notification = true))
            setTextViewText(R.id.title, "${degrees(w.temp)}  $condition")
            setTextViewText(R.id.text, warning ?: text)
            setTextViewText(R.id.high, degrees(today.high))
            setTextViewText(R.id.low, degrees(today.low))
        }
        val open = RemoteViews(c.packageName, R.layout.notify_open).apply {
            setInt(R.id.sky, "setBackgroundResource", sky(w.code, Sun.height(spot, now)))
            setImageViewResource(R.id.icon, codeIcon(w.code, night(now)))
            setTextViewText(R.id.temp, degrees(w.temp))
            setTextViewText(R.id.title, condition)
            setTextViewText(R.id.text, "Feels ${degrees(w.feels)}, ${windText(w.wind)} ${compassShort(w.windFrom)}")
            setTextViewText(R.id.high, degrees(today.high))
            setTextViewText(R.id.low, degrees(today.low))
            setViewVisibility(R.id.warning, if (warning == null) View.GONE else View.VISIBLE)
            setTextViewText(R.id.warning_text, warning)
            setInt(
                R.id.warning, "setBackgroundResource",
                when (official?.level) {
                    Level.Yellow -> R.drawable.n_level_yellow
                    Level.Orange -> R.drawable.n_level_orange
                    Level.Red -> R.drawable.n_level_red
                    null -> R.drawable.n_level_none // our own reading of the forecast is not an official warning
                },
            )
            val ink = if (official == null) Color.WHITE else 0xFF1B1408.toInt()
            setTextColor(R.id.warning_text, ink)
            setInt(R.id.warning_icon, "setColorFilter", ink)
            removeAllViews(R.id.hours)
            removeAllViews(R.id.temps)
            for (i in 0 until COLUMNS) {
                val t = column(i.toFloat(), now)
                addView(
                    R.id.hours,
                    RemoteViews(c.packageName, R.layout.notify_hour).apply {
                        setTextViewText(R.id.hour, if (i == 0) "Now" else hourLabel(hourOf(t, w.offset)))
                        setImageViewResource(R.id.icon, codeIcon(if (i == 0) w.code else w.hour(t).code, night(t)))
                    },
                )
                addView(R.id.temps, RemoteViews(c.packageName, R.layout.notify_temp).apply { setTextViewText(R.id.temp, degrees(w.tempAt(t, now))) })
            }
            // With large system text the room is needed for the text.
            if (c.resources.configuration.fontScale > 1.15f) setViewVisibility(R.id.curve, View.GONE)
            else setImageViewBitmap(R.id.curve, curve(c, w, now))
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return Notification.Builder(c, CHANNEL)
            .setSmallIcon(Icon.createWithBitmap(number(c, degrees(w.temp))))
            .setColor(official?.level?.color?.toInt() ?: 0xFF3D7BD0.toInt())
            // For watches and phones that show their own layout.
            .setContentTitle("${degrees(w.temp)} $condition")
            .setContentText(warning ?: text)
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

    private const val COLUMNS = 7
    private const val STEP = 2 // hours

    /** The time of a column: now, and then every second whole hour. */
    private fun column(i: Float, now: Double): Double {
        val base = floor(now / 3600) * 3600
        return if (i < 1) now + (base + STEP * 3600 - now) * i else base + i * STEP * 3600
    }

    /** The panel has the color of the sky outside. */
    private fun sky(code: Int, height: Float): Int = when {
        Sky.of(code) == Sky.Thunder -> R.drawable.n_sky_storm
        height < -.08f -> R.drawable.n_sky_night
        code >= 3 -> R.drawable.n_sky_gray
        height < .06f -> R.drawable.n_sky_dusk
        else -> R.drawable.n_sky_day
    }

    /** The temperature of the next 12 hours as a line with a dot under each icon, and rain or snow as bars below it. */
    private fun curve(c: Context, w: Weather, now: Double): Bitmap {
        val d = c.resources.displayMetrics.density
        val wide = 330 * d
        val high = 26 * d
        val out = Bitmap.createBitmap(wide.roundToInt(), high.roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val hours = (COLUMNS - 1) * STEP
        fun x(h: Float) = wide * (h / STEP + .5f) / COLUMNS
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (h in 0..hours) {
            val hour = w.hour(column(h / STEP.toFloat(), now))
            if (hour.mm < .05f) continue
            val tall = (3 + 15 * (hour.mm / 3).coerceAtMost(1f)) * d
            paint.color = if (Sky.of(hour.code) == Sky.Snow) 0x8CDDF3FF.toInt() else 0xA654BDFF.toInt()
            canvas.drawRoundRect(x(h - .32f), high - tall, x(h + .32f), high, 2 * d, 2 * d, paint)
        }
        val temps = FloatArray(hours * 4 + 1) { w.tempAt(column(it / 4f / STEP, now), now) }
        val lo = temps.min()
        val span = (temps.max() - lo).coerceAtLeast(2f)
        fun y(t: Float) = 20 * d - (t - lo) / span * 14 * d
        val path = Path()
        temps.forEachIndexed { i, t -> if (i == 0) path.moveTo(x(0f), y(t)) else path.lineTo(x(i / 4f), y(t)) }
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * d
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        for (i in 0 until COLUMNS) canvas.drawCircle(x((i * STEP).toFloat()), y(temps[i * STEP * 4]), (if (i == 0) 4f else 2.8f) * d, paint)
        return out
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
            store.refresh(Prefs.minutes - 5, locate = false, only = Notifier.spot(store))
            Alerts.check(store)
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
