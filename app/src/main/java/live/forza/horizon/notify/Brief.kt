package live.forza.horizon.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import live.forza.horizon.MainActivity
import live.forza.horizon.R
import live.forza.horizon.data.Aurora
import live.forza.horizon.data.Day
import live.forza.horizon.data.Hour
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Store
import live.forza.horizon.data.Warning
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.codeLabel
import live.forza.horizon.data.degrees
import live.forza.horizon.data.windText

/** One notification a day about the day ahead. After 16:00 it is about tomorrow. */
object Brief {
    private const val ID = 3
    private const val EVENING = 16

    /** A title and a few short lines. Null when the forecast does not reach that far. */
    fun write(w: Weather, now: Double, evening: Boolean, warnings: List<Warning> = emptyList(), aurora: Aurora? = null): Pair<String, List<String>>? {
        val (day, hours) = reach(w, now, evening) ?: return null
        fun from(h: Hour) = if (h === hours.first()) if (hours.first().time < day.start + 11 * 3600) "in the morning" else "now" else "from ${clock(h.time.toDouble(), w.offset)}"
        val gust = hours.maxOf { it.gust }
        val thunder = hours.firstOrNull { Sky.of(it.code) == Sky.Thunder }?.let { "thunder ${from(it)}" }
        val storm = hours.firstOrNull { it.gust >= Prefs.windLimit }?.let { "strong wind ${from(it)}" }
        val rain = hours.firstOrNull(::wet)?.let { "${if (Sky.of(it.code) == Sky.Snow) "snow" else "rain"} ${from(it)}" }
        val news = listOfNotNull(thunder, storm, rain)

        val title = "${if (evening) "Tomorrow" else "Today"} ${degrees(day.high)}, ${news.firstOrNull() ?: codeLabel(day.code, false).lowercase()}"
        val cold = hours.mapNotNull { it.feels }.minOrNull() ?: day.low
        val lines = buildList {
            warnings.firstOrNull { it.from < day.start + 86400 && it.until > hours.first().time }?.let { add("${it.title}, ${it.time(now, w.offset)}") }
            news.drop(1).joinToString(", ").takeIf { it.isNotEmpty() }?.let { add(it.replaceFirstChar(Char::uppercase)) }
            add(
                when {
                    cold < -8 -> "Dress in warm layers"
                    cold < 5 -> "Wear a warm coat"
                    cold < 16 -> "Take a light jacket"
                    else -> "Wear light clothes"
                } + ", it can feel like ${degrees(cold)}",
            )
            add("Low ${degrees(day.low)}, gusts to ${windText(gust)}")
            if (day.sunset - day.sunrise in 1..20 * 3600) add("Light from ${clock(day.sunrise.toDouble(), w.offset)} to ${clock(day.sunset.toDouble(), w.offset)}")
            // The night that begins on this day.
            aurora?.nights(now)?.firstOrNull { it.from >= day.start + 12 * 3600 && it.from < day.start + 30 * 3600 }?.let { n ->
                n.best(now)?.takeIf { it.score >= 40 }?.let { add("Aurora: ${Aurora.chance(it.score).lowercase()} at ${clock(it.time, w.offset)}") }
            }
        }
        return title to lines
    }

    /** The day it is about, and the hours of it when people are up. */
    private fun reach(w: Weather, now: Double, evening: Boolean): Pair<Day, List<Hour>>? {
        val today = w.days.indexOfFirst { now >= it.start && now < it.start + 86400 }.takeIf { it >= 0 } ?: return null
        val day = w.days.getOrNull(if (evening) today + 1 else today) ?: return null
        val hours = w.hours.filter { it.time >= maxOf(day.start + 6 * 3600.0, now - 1800) && it.time < day.start + 24 * 3600 }
        return if (hours.size < 3) null else day to hours
    }

    private fun wet(h: Hour) = h.mm >= .1f && Sky.of(h.code) in listOf(Sky.Rain, Sky.Snow, Sky.Thunder)

    /** The same news for the alerts, so that they don't repeat it. */
    fun said(w: Weather, now: Double, evening: Boolean): List<Said> {
        val hours = reach(w, now, evening)?.second ?: return emptyList()
        return listOfNotNull(
            hours.firstOrNull { Sky.of(it.code) == Sky.Thunder }?.let { Said(Kind.Thunder, it.time.toDouble(), 0f) },
            hours.firstOrNull { it.gust >= Prefs.windLimit }?.let { Said(Kind.Wind, it.time.toDouble(), hours.maxOf { h -> h.gust }) },
            hours.firstOrNull(::wet)?.let { Said(Kind.Rain, it.time.toDouble(), 0f) },
        )
    }

    private fun intent(c: Context) =
        PendingIntent.getBroadcast(c, ID, Intent(c, BriefReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Sets the next alarm. Android may move it by some minutes, which saves battery. */
    fun plan(c: Context) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        if (!Prefs.brief || !Notifier.allowed(c)) { alarms.cancel(intent(c)); return }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(Prefs.briefAt, 0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent(c))
    }

    /** Sends it when it is time and today's was not sent. The background update calls this too, in case the alarm was lost. */
    fun send(store: Store) {
        val c = store.context
        if (!Prefs.brief || !Notifier.allowed(c)) return
        val clock = LocalDateTime.now()
        val today = LocalDate.now().toString()
        if (clock.hour < Prefs.briefAt || clock.hour > Prefs.briefAt + 1 || store.prefs.getString("brief", null) == today) return
        val spot = Notifier.spot(store) ?: return
        val w = store.weather[spot.id] ?: return
        val now = System.currentTimeMillis() / 1000.0
        if (now - w.fetched / 1000 > 12 * 3600) return // too old to trust
        val (title, lines) = write(w, now, Prefs.briefAt >= EVENING, store.warningsAt(spot, now), store.aurora[spot.id]) ?: return
        store.prefs.edit { putString("brief", today); putString("said", said(w, now, Prefs.briefAt >= EVENING).joinToString(";")) }
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("brief", "Daily summary", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            ID,
            Notification.Builder(c, "brief")
                .setSmallIcon(R.drawable.n_brief)
                .setColor(0xFF3D7BD0.toInt())
                .setContentTitle(title)
                .setContentText(lines.first())
                .setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
                .setSubText(spot.name)
                .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 3600_000L)
                .build(),
        )
    }
}

class BriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val store = Store.get(context)
                // Fresh numbers when there is a connection, else the last ones.
                withTimeoutOrNull(8_000) { store.refresh(20, locate = false, only = Notifier.spot(store)) }
                Brief.send(store)
                Brief.plan(store.context)
            } finally {
                done.finish()
            }
        }
    }
}
