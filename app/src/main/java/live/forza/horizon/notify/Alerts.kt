package live.forza.horizon.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.content.edit
import live.forza.horizon.MainActivity
import live.forza.horizon.R
import live.forza.horizon.data.Aurora
import live.forza.horizon.data.Level
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Store
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Warning
import live.forza.horizon.data.Weather
import live.forza.horizon.data.clock
import live.forza.horizon.data.hourOf
import live.forza.horizon.data.windText

/** [again] is how many hours must pass before the same kind of alert can come back. */
enum class Kind(val again: Int) { Thunder(6), Wind(12), Ice(18), Rain(5), Aurora(14) }

class Alert(val kind: Kind, val what: String, val time: Double, val text: String, val strength: Float = 0f)

/** Something the daily summary has told already. */
class Said(val kind: Kind, val time: Double, val strength: Float) {
    /** The same thing again: about the same time, and not clearly stronger. */
    fun covers(a: Alert) = a.kind == kind && a.time > time - 3600 && a.time < time + 3 * 3600 && a.strength < strength + 6

    override fun toString() = "$kind,$time,$strength"

    companion object {
        fun read(text: String?): List<Said> = text.orEmpty().split(';').mapNotNull { line ->
            val p = line.split(',')
            if (p.size != 3) null else runCatching { Said(Kind.valueOf(p[0]), p[1].toDouble(), p[2].toFloat()) }.getOrNull()
        }
    }
}

object Alerts {
    /** What is worth an alert right now. Only things that are about to change, not what you already see. */
    fun due(w: Weather, spot: Spot, now: Double, aurora: Aurora? = null): List<Alert> {
        if (Prefs.isQuiet(hourOf(now, w.offset))) return emptyList()
        fun next(hours: Int) = w.hours.filter { it.time > now && it.time <= now + hours * 3600 }
        val sky = Sky.of(w.code)
        return buildList {
            if (Prefs.alertThunder && sky != Sky.Thunder) next(6).firstOrNull { Sky.of(it.code) == Sky.Thunder }?.let {
                add(Alert(Kind.Thunder, "Thunder", it.time.toDouble(), "Stay near shelter."))
            }
            if (Prefs.alertWind) next(12).filter { it.gust >= Prefs.windLimit }.takeIf { it.isNotEmpty() }?.let { h ->
                val top = h.maxOf { it.gust }
                add(Alert(Kind.Wind, "Strong wind", h[0].time.toDouble(), "Gusts reach ${windText(top)}.", top))
            }
            if (Prefs.alertIce && w.temp >= 1) next(12).firstOrNull { it.temp < .5f }?.let {
                add(Alert(Kind.Ice, "Ice is possible", it.time.toDouble(), "The temperature drops to freezing."))
            }
            val wet = listOf(Sky.Rain, Sky.Snow)
            if (Prefs.alertRain && sky !in wet && sky != Sky.Thunder) next(2).firstOrNull { Sky.of(it.code) in wet && it.mm >= .2f }?.let {
                add(Alert(Kind.Rain, if (Sky.of(it.code) == Sky.Snow) "Snow" else "Rain", it.time.toDouble(), "It is dry until then."))
            }
            // In Iceland the same forecast as on the card decides, elsewhere the activity and the sky.
            val hour = aurora?.nights(now)?.flatMap { it.hours }?.firstOrNull { now >= it.time && now < it.time + 3600 }
            val likely = if (hour != null) hour.score >= 60
            else Sun.height(spot, now) < -.14f && w.cloud < 40 && sky in listOf(Sky.Clear, Sky.Cloudy) && w.aurora(spot) >= .6f
            if (Prefs.alertAurora && likely) {
                add(Alert(Kind.Aurora, "Aurora is likely now", now, "The sky is clear and activity is high."))
            }
        }
    }

    /** True when an official warning is about the same thing at the same time. Then it says it better. */
    fun covered(a: Alert, warnings: List<Warning>): Boolean = warnings.any { w ->
        val kinds = when {
            w.event.contains("storm", true) || w.event.contains("blizzard", true) -> listOf(Kind.Wind, Kind.Rain, Kind.Ice)
            w.event.contains("thunder", true) || w.event.contains("lightning", true) -> listOf(Kind.Thunder)
            w.event.contains("wind", true) || w.event.contains("gale", true) -> listOf(Kind.Wind)
            w.event.contains("rain", true) || w.event.contains("snow", true) || w.event.contains("sleet", true) -> listOf(Kind.Rain)
            Regex("\\b(ice|icing|icy|frost)", RegexOption.IGNORE_CASE).containsMatchIn(w.event) -> listOf(Kind.Ice)
            else -> emptyList()
        }
        a.kind in kinds && a.time > w.from - 3 * 3600 && a.time < w.until
    }

    /** One title for everything that comes: "Strong wind and snow from 19:00", or with a time for each. */
    fun title(all: List<Alert>, offset: Int): String {
        if (all[0].kind == Kind.Aurora) return all[0].what
        return all.sortedBy { it.time }.groupBy { it.time }.entries.joinToString(", ") { (time, same) ->
            same.map { it.what.lowercase() }.let { if (it.size == 1) it[0] else it.dropLast(1).joinToString() + " and " + it.last() } + " from ${clock(time, offset)}"
        }.replaceFirstChar(Char::uppercase)
    }

    /**
     * Official warnings. A changed warning comes with a new number, so it is known by its area and kind: it is
     * told once, and again only when it gets worse. Orange and red do not wait for the end of the quiet hours.
     */
    private fun official(store: Store, spot: Spot, now: Double, quiet: Boolean) {
        if (!Prefs.alertOfficial) return
        val c = store.context
        val manager = c.getSystemService(NotificationManager::class.java)
        val told = store.prefs.getStringSet("told", emptySet())!!.filter { it.substringAfterLast('|').toDouble() > now }.toMutableSet()
        for (w in store.warningsAt(spot, now)) {
            val bad = w.level != Level.Yellow
            if (quiet && !bad) continue
            val name = "${w.area}|${w.event}"
            val old = told.firstOrNull { it.startsWith("$name|") }
            if (old != null && old.split('|')[2].toInt() >= w.level.ordinal) continue
            old?.let(told::remove)
            told += "$name|${w.level.ordinal}|${w.until}"
            manager.createNotificationChannel(
                if (bad) NotificationChannel("danger", "Orange and red warnings", NotificationManager.IMPORTANCE_HIGH)
                else NotificationChannel("alerts", "Weather alerts", NotificationManager.IMPORTANCE_DEFAULT),
            )
            val time = w.time(now, store.weather[spot.id]?.offset ?: 0)
            manager.notify(
                "official $name".hashCode(),
                Notification.Builder(c, if (bad) "danger" else "alerts")
                    .setSmallIcon(R.drawable.n_warning)
                    .setColor(w.level.color.toInt())
                    .setContentTitle(w.title)
                    .setContentText("$time, ${w.area}")
                    .setStyle(Notification.BigTextStyle().bigText("$time, ${w.area}\n${w.text}"))
                    .setSubText("Icelandic Met Office")
                    .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    .setAutoCancel(true)
                    .setTimeoutAfter(((w.until - now) * 1000).toLong().coerceAtLeast(60_000))
                    .build(),
            )
        }
        store.prefs.edit { putStringSet("told", told) }
    }

    fun check(store: Store) {
        val c = store.context
        if (!Prefs.anyAlert || !Notifier.allowed(c)) return
        val spot = Notifier.spot(store) ?: return
        val w = store.weather[spot.id] ?: return
        val now = System.currentTimeMillis() / 1000.0
        official(store, spot, now, Prefs.isQuiet(hourOf(now, w.offset)))
        if (now - w.fetched / 1000 > 3 * 3600) return // too old to trust
        val manager = c.getSystemService(NotificationManager::class.java)
        val warnings = if (Prefs.alertOfficial) store.warningsAt(spot, now) else emptyList()
        val said = Said.read(store.prefs.getString("said", null))
        // One storm is one message: what the official warning or the summary has told does not come again.
        val fresh = due(w, spot, now, store.aurora[spot.id]).filter { a ->
            if (covered(a, warnings) || said.any { it.covers(a) }) return@filter false
            val key = "sent_${a.kind}_${spot.id}"
            val last = store.prefs.getLong(key, 0)
            val before = store.prefs.getFloat("${key}_v", 0f)
            // Much stronger than last time is news again.
            now - last >= a.kind.again * 3600 || a.strength >= before + 6
        }
        if (fresh.isEmpty()) return
        store.prefs.edit {
            for (a in fresh) { putLong("sent_${a.kind}_${spot.id}", now.toLong()); putFloat("sent_${a.kind}_${spot.id}_v", a.strength) }
        }
        manager.createNotificationChannel(NotificationChannel("alerts", "Weather alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val (sky, bad) = fresh.partition { it.kind == Kind.Aurora }
        for (group in listOf(bad, sky)) if (group.isNotEmpty()) {
            val text = group.joinToString(" ") { it.text }
            manager.notify(
                10 + group[0].kind.ordinal,
                Notification.Builder(c, "alerts")
                    .setSmallIcon(
                        when (group[0].kind) {
                            Kind.Thunder -> R.drawable.n_cloud_lightning
                            Kind.Wind -> R.drawable.n_wind
                            Kind.Ice -> R.drawable.n_snowflake
                            Kind.Rain -> R.drawable.n_cloud_rain
                            Kind.Aurora -> R.drawable.n_moon_stars
                        },
                    )
                    .setContentTitle(title(group, w.offset))
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setSubText(spot.name)
                    .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    .setAutoCancel(true)
                    .setTimeoutAfter(12 * 3600_000L)
                    .build(),
            )
        }
    }
}
