package live.forza.horizon

import org.junit.Assert.assertNotNull
import kotlin.math.abs
import live.forza.horizon.data.date
import live.forza.horizon.data.longName
import live.forza.horizon.data.Sea
import live.forza.horizon.sky.Scene
import live.forza.horizon.data.fineDegrees
import live.forza.horizon.data.Aurora
import live.forza.horizon.data.Card
import live.forza.horizon.data.Hour
import live.forza.horizon.data.ago
import live.forza.horizon.ui.strongest
import live.forza.horizon.ui.wetLine
import live.forza.horizon.data.Level
import live.forza.horizon.data.Measured
import live.forza.horizon.data.Moon
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Sky
import live.forza.horizon.data.TempUnit
import live.forza.horizon.data.WindUnit
import live.forza.horizon.data.hourLabel
import live.forza.horizon.data.windText
import live.forza.horizon.data.lead
import live.forza.horizon.data.leading
import live.forza.horizon.notify.Alert
import live.forza.horizon.notify.Alerts
import live.forza.horizon.notify.Said
import live.forza.horizon.notify.Brief
import live.forza.horizon.notify.Kind
import live.forza.horizon.data.Spot
import live.forza.horizon.data.Station
import live.forza.horizon.data.Sun
import live.forza.horizon.data.Warning
import live.forza.horizon.data.Weather
import live.forza.horizon.data.change
import live.forza.horizon.data.clock
import live.forza.horizon.data.compassName
import live.forza.horizon.data.degrees
import live.forza.horizon.ui.MapTime
import live.forza.horizon.ui.metrics
import live.forza.horizon.ui.opens
import live.forza.horizon.update.Updater
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonTest {
    private val home = Spot("here", "Reykjavík", 64.15, -21.94)
    private val midnight = 1798502400L // 29 December 2026, 00:00 UTC

    /** Same shape as a real answer from Open-Meteo. */
    private fun forecast(offset: Int = 0): String {
        val h = 0 until 48
        fun all(v: (Int) -> Any) = h.joinToString(",", "[", "]") { v(it).toString() }
        return """{"utc_offset_seconds":$offset,"current":{"time":${midnight + 75600},"temperature_2m":1.0,"relative_humidity_2m":78,
            "apparent_temperature":-5.6,"precipitation":0.0,"weather_code":3,"cloud_cover":99,"pressure_msl":990.3,
            "wind_speed_10m":8.0,"wind_direction_10m":14,"wind_gusts_10m":12.4},
            "hourly":{"time":${all { midnight - offset + it * 3600 }},"temperature_2m":${all { it / 10.0 }},"weather_code":${all { if (it > 24) 73 else 3 }},
            "cloud_cover":${all { 90 }},"precipitation":${all { 0.2 }},"uv_index":${all { 0.1 }},"visibility":${all { if (it == 3) "null" else 50000 }},
            "wind_gusts_10m":${all { if (it == 23) 21 else 5 }},"dew_point_2m":${all { -2 }},"pressure_msl":${all { 990 + it }}},
            "daily":{"time":[${midnight - offset},${midnight - offset + 86400}],"weather_code":[51,3],"temperature_2m_max":[2.7,2.3],"temperature_2m_min":[-3.4,1.3],
            "sunrise":[1798543278,1798629638],"sunset":[1798558976,1798645473],"wind_speed_10m_max":[8.2,14.5],"precipitation_sum":[0.1,0.0]}}"""
    }

    @Test fun `forecast is read`() {
        val w = Weather.parse(forecast(), """{"current":{"european_aqi":27}}""", 2f, 0)
        assertEquals(27, w.aqi)
        assertEquals(48, w.hours.size)
        assertEquals(20f, w.hours[3].km)
        assertEquals(listOf("Today", "Wed"), w.days.map { it.name })
        assertEquals("11:21", clock(w.days[0].sunrise.toDouble(), 0))
        val now = midnight + 75600.0
        assertEquals(1.0f, w.tempAt(now, now), .01f)
        assertEquals(3.0f, w.tempAt(now + 9 * 3600, now), .01f)
        assertTrue(w.look(home, now + 6 * 3600, now).snow > .4f)
        assertEquals(0f, w.look(home, now, now).snow)
        assertNull(Weather.parse(forecast(), null, 0f, 0).aqi)
        assertEquals("Strong wind from 23:00, gusts to 21 m/s", w.warning(now))
    }

    @Test fun `days keep their names in other time zones`() {
        for (offset in listOf(-10 * 3600, 9 * 3600)) assertEquals("Wed", Weather.parse(forecast(offset), null, 0f, 0).days[1].name)
    }

    @Test fun `sun matches the real sunrise and sunset`() {
        // Height is almost 0 at both, and highest between them.
        assertEquals(0f, Sun.height(home, 1798543278.0), .02f)
        assertEquals(0f, Sun.height(home, 1798558976.0), .02f)
        assertTrue(Sun.height(home, midnight + 13.5 * 3600) > .05f)
        assertTrue(Sun.height(home, midnight + 1.5 * 3600) < -.4f)
    }

    @Test fun `codes and labels`() {
        assertEquals(Sky.Snow, Sky.of(86)); assertEquals(Sky.Rain, Sky.of(61)); assertEquals(Sky.Thunder, Sky.of(95))
        assertEquals("\u22121°", degrees(-1.2f)); assertEquals("0°", degrees(-.4f))
        assertEquals("north", compassName(350f)); assertEquals("23:30", clock(midnight - 1800.0, 0))
    }

    @Test fun `newer versions compare by number, not text`() {
        assertTrue(Updater.isNewer("0.1.10", "0.1.9")); assertFalse(Updater.isNewer("0.1.9", "0.1.9")); assertFalse(Updater.isNewer("0.1.8", "0.1.9"))
    }

    @Test fun `release json gives the newest version and the news of all that were missed`() {
        fun one(v: String, notes: String, more: String = "") = """{"tag_name":"v$v","body":"## What's new\r\n\r\n$notes\r\n\r\nTap\n- not a note",$more
            "assets":[{"name":"notes.txt","browser_download_url":"x"},{"name":"horizon.apk","size":5,"browser_download_url":"https://a/$v.apk"}]}"""
        val json = "[" + listOf(
            one("0.1.9", "- One\\r\\n- Two"), one("0.1.11", "- Not yet", "\"draft\":true,"), one("0.1.10", "- Three\\r\\n- Two"), one("0.1.8", "- Old"),
        ).joinToString() + "]"
        val r = Updater.parse(json, "0.1.8")!!
        assertEquals("0.1.10", r.version); assertEquals("https://a/0.1.10.apk", r.url); assertEquals(2, r.behind)
        assertEquals(listOf("Three", "Two", "One"), r.notes)
        val same = Updater.parse(json, "0.1.10")!!
        assertEquals("0.1.10", same.version); assertEquals(listOf("Three", "Two"), same.notes)
    }

    @Test fun `units change every number`() {
        try {
            Prefs.temp = TempUnit.F; Prefs.wind = WindUnit.Kmh; Prefs.clock24 = false
            assertEquals("34°", degrees(1f)); assertEquals("36 km/h", windText(10f))
            assertEquals("11:30 PM", clock(midnight - 1800.0, 0)); assertEquals("12 AM", hourLabel(0)); assertEquals("12 PM", hourLabel(12))
        } finally {
            Prefs.temp = TempUnit.C; Prefs.wind = WindUnit.Ms; Prefs.clock24 = true
        }
    }

    @Test fun `alerts come before the change and stay silent in quiet hours`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        val evening = midnight + 21 * 3600.0
        // Gusts of 21 m/s at 23:00. Snow starts at 01:00, more than two hours away.
        assertEquals(listOf(Kind.Wind), Alerts.due(w, home, evening).map { it.kind })
        assertEquals(listOf(Kind.Rain), Alerts.due(w, home, midnight + 23.5 * 3600).map { it.kind })
        assertEquals(emptyList<Kind>(), Alerts.due(w, home, midnight + 24.5 * 3600).map { it.kind })
        assertTrue(Prefs.isQuiet(6)); assertFalse(Prefs.isQuiet(7)); assertFalse(Prefs.isQuiet(23))
    }

    @Test fun `moon matches the almanac`() {
        // Full moon on 3 January 2026 at 10:03 UTC, new moon on 18 January at 19:52.
        assertEquals(.5f, Moon.phase(1767434580.0), .03f)
        val new = Moon.phase(1768765920.0)
        assertTrue(new < .03f || new > .97f)
        // A full moon in midwinter is high at midnight and down at noon.
        assertTrue(Moon.at(home, 1767398400.0).first > .5f)
        assertTrue(Moon.at(home, 1767441600.0).first < .1f)
    }

    @Test fun `map time goes from radar to forecast`() {
        val now = midnight + 37000.0
        val t = MapTime(now)
        assertEquals(now, t.time(0f), 1.0)
        t.radar = (6 downTo 0).map { now - 300 - it * 1200 }
        assertEquals(t.radar.first(), t.time(0f), 1.0)
        assertEquals(t.now, t.time(t.split), 1.0)
        assertEquals(midnight + 36000.0 + 36 * 3600, t.time(1f), 1.0)
        for (f in listOf(.1f, .24f, .5f, .9f)) assertEquals(f, t.place(t.time(f)), .001f)
        assertEquals(-7, t.notch(0f))
        assertEquals(0, t.notch(t.split))
    }

    @Test fun `outlook says when it starts`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        assertEquals("Dry for the next 12 hours", w.outlook(midnight + 3600.0))
        assertEquals("Snow from 01:00", w.outlook(midnight + 75600.0))
        assertEquals("Snow for the next 12 hours", w.outlook(midnight + 26 * 3600.0))
    }

    /** Same shape as a real message from the Icelandic Met Office. */
    private fun warning(color: String = "Yellow", type: String = "Update") = Warning.parse(
        org.json.JSONObject(
            """{"alert":{"identifier":"is-1","msgType":"$type","status":"Actual","info":[
            {"language":"is-IS","event":"Veðurviðvörun: Hríð"},
            {"language":"en-US","event":"Weather Warning: Snow Storm","severity":"Moderate","description":"Snow.","onset":"2026-12-29T17:00:00-00:00",
            "expires":"2026-12-30T00:00:00-00:00","parameter":{"value":"$color","valueName":"Color"},
            "area":{"areaDesc":"Faxaflói","polygon":"63.8,-23 64.5,-23 64.5,-21 63.8,-21 63.8,-23"}}]}}""",
        ),
    )

    @Test fun `official warnings are read`() {
        val w = warning().single()
        assertEquals("Yellow warning: snow storm", w.title)
        assertEquals("17:00 to 00:00", w.time(midnight + 3600.0, 0))
        assertEquals("Until 00:00", w.time(midnight + 18 * 3600.0, 0))
        assertEquals("Tue 17:00 to 00:00", w.time(midnight - 3600.0, 0))
        assertEquals(Level.Red, warning("Red").single().level)
        assertTrue(warning("Green").single().level == Level.Yellow) // unknown color: the severity decides
        assertTrue(warning(type = "Cancel").isEmpty())
        assertTrue(w.covers(home))
        assertFalse(w.covers(Spot("1", "Akureyri", 65.68, -18.09)))
        assertTrue("just off the edge", w.covers(Spot("2", "Shore", 63.78, -22.0)))
        assertFalse(w.covers(Spot("3", "Sea", 63.7, -22.0)))
    }

    @Test fun `every place gets the scene that fits`() {
        fun at(lat: Double, lon: Double, high: Float = 100f, people: Int = 5000, scene: String? = null) = Scene.of(Spot("1", "", lat, lon, scene = scene, high = high, people = people))
        assertEquals(Scene.Reykjanes, at(63.97, -22.52))
        assertEquals(Scene.Reykjavik, at(64.15, -21.94, people = 118_000))
        assertEquals(Scene.Akureyri, at(65.68, -18.09))
        assertEquals(Scene.Vik, at(63.42, -19.01))
        assertEquals(Scene.Hofn, at(64.25, -15.21))
        assertEquals(Scene.Herdubreid, at(64.75, -17.5))
        assertEquals(Scene.City, at(40.71, -74.0, people = 8_000_000))
        assertEquals(Scene.Desert, at(24.5, 25.0))
        assertEquals(Scene.Mountain, at(46.8, 9.8, high = 1560f))
        assertEquals(Scene.Coast, at(50.1, -5.5, high = 12f))
        assertEquals(Scene.Hills, at(48.0, 8.0, high = 280f))
        assertEquals("the choice of the user comes first", Scene.City, at(63.97, -22.52, scene = "City"))
        assertEquals("a choice that is gone", Scene.Reykjanes, at(63.97, -22.52, scene = "Gone"))
        val s = Spot("1", "A", 1.0, 2.0, "B", "City", 3f, 4)
        assertEquals(s, Spot.of(JSONObject(s.json().toString())))
        assertEquals(Spot("1", "A", 1.0, 2.0, "B"), Spot.of(JSONObject("""{"id":"1","name":"A","lat":1,"lon":2,"region":"B"}""")))
    }

    @Test fun `numbers under the finger`() {
        assertEquals("1.4°", fineDegrees(1.44f))
        assertEquals("\u22120.3°", fineDegrees(-.3f))
        assertEquals("0.0°", fineDegrees(-.02f))
        assertEquals("\u221212.0°", fineDegrees(-11.96f))
        val w = Weather.parse(forecast(), null, 0f, 0)
        val now = midnight + 12 * 3600.0
        assertEquals(w.feels, w.feelsAt(now, now), .01f)
        assertSame(w.days[0], w.day(now))
        assertSame(w.days[1], w.day(now + 13 * 3600))
    }

    /** Compared with the PyEphem library, for 60 days in winter. */
    @Test fun `the moon rises and sets on time`() {
        val here = Spot("1", "", 63.98, -22.55)
        for ((time, up) in listOf(1798685459L to true, 1798976358L to false, 1799582001L to true, 1799886555L to false, 1800183247L to true, 1800702104L to false, 1801009324L to true, 1801302984L to false, 1801908529L to true, 1802211186L to false, 1802509842L to true, 1803114544L to false, 1803425256L to true, 1803714806L to false)) {
            val found = Moon.events(here, time - 5400.0, time + 5400.0).filter { it.second == up }.minByOrNull { abs(it.first - time) }
            assertNotNull("$time $up", found)
            assertEquals("$time $up", time.toDouble(), found!!.first, 240.0)
        }
        val now = 1798675200.0 + 43200
        assertEquals(1799353458.0, Moon.next(.0, now), 1800.0)
        assertEquals(1800045267.0, Moon.next(.25, now), 1800.0)
        assertEquals(1800620238.0, Moon.next(.5, now), 1800.0)
        assertEquals(1801220124.0, Moon.next(.75, now), 1800.0)
        assertEquals(.428f, Moon.lit(now), .01f)
        assertEquals("Full moon", Moon.name(Moon.phase(1800620238.0)))
        assertEquals("New moon", Moon.name(Moon.phase(1799353458.0)))
        assertEquals("Last quarter", Moon.name(Moon.phase(1801220124.0)))
    }

    @Test fun `the sea, and places without one`() {
        fun json(h: String) = """{"latitude":64.17,"longitude":-22.58,"current":{"wave_height":$h,"wave_direction":334,"wave_period":7.05,"sea_surface_temperature":3.8},"hourly":{"time":[100,3700,7300],"wave_height":[$h,2.5,null]}}"""
        val here = Spot("1", "", 63.98, -22.55)
        val sea = Sea.parse(json("1.4"), here, 0)!!
        assertEquals(1.4f, sea.height, .001f)
        assertEquals(2.5f, sea.at(3700)!!, .001f)
        assertNull(sea.at(7300))
        assertEquals(21f, sea.km, 1f)
        assertNull(Sea.parse(json("null"), here, 0))
        assertEquals(1.4f, sea.now(600.0)!!, .001f)
        assertNull(sea.now(7 * 86400.0))
    }

    @Test fun `an old forecast moves on`() {
        // Seven days, one degree more each hour of the day, asked for at the first midnight.
        fun week(sun: (Int) -> String = { "${midnight + it * 86400 + 40000}" }, set: (Int) -> String = { "${midnight + it * 86400 + 56000}" }): Weather {
            fun h(v: (Int) -> Any) = (0 until 168).joinToString(",", "[", "]") { v(it).toString() }
            fun d(v: (Int) -> Any) = (0..6).joinToString(",", "[", "]") { v(it).toString() }
            return Weather.parse("""{"utc_offset_seconds":0,"current":{"temperature_2m":-9,"apparent_temperature":-15,"weather_code":3,"wind_speed_10m":4,"wind_direction_10m":10},
                "hourly":{"time":${h { midnight + it * 3600 }},"temperature_2m":${h { it % 24 }},"weather_code":${h { 3 }},"cloud_cover":${h { 5 }},"precipitation":${h { 0 }},"uv_index":${h { 0 }},
                "visibility":${h { 9000 }},"dew_point_2m":${h { 0 }},"pressure_msl":${h { 1000 }},"wind_gusts_10m":${h { 9 }},"wind_speed_10m":${h { "null" }}},
                "daily":{"time":${d { midnight + it * 86400 }},"weather_code":${d { 3 }},"temperature_2m_max":${d { it }},"temperature_2m_min":${d { -it }},"sunrise":${d { sun(it) }},"sunset":${d { set(it) }},"wind_speed_10m_max":${d { 5 }},"precipitation_sum":${d { 0 }}}}""", null, 0f, midnight * 1000)
        }
        val w = week()
        assertSame(w, w.at(midnight + 3600.0))
        val later = w.at(midnight + 2 * 86400 + 10 * 3600.0)!!
        assertEquals(listOf("Today", "Fri", "Sat", "Sun", "Mon"), later.days.map { it.name }) // the 31st is a Thursday
        assertEquals(2f, later.days[0].high, 0f)
        assertEquals(10f, later.temp, 0f)
        assertEquals(4f, later.wind, 0f) // the source had none for this hour
        assertSame(later, later.at(midnight + 2 * 86400 + 10 * 3600.0 + 60))
        assertNull(w.at(midnight + 6 * 86400 + 3600.0))
        assertTrue(w.days[0].turns)
        assertFalse(week({ "${midnight + it * 86400}" }, { "${midnight + it * 86400}" }).days[0].turns)
        assertEquals(listOf("just now", "59 min ago", "1 hour ago", "47 hours ago", "2 days ago"), listOf(0, 59, 119, 2879, 2880).map(::ago))
    }

    @Test fun `rain in words`() {
        fun day(vararg wet: Int, code: (Int) -> Int = { 63 }) = wetLine((0..23).map { Hour(midnight + it * 3600, 1f, if (it in wet) code(it) else 3, 0f, if (it in wet) 1f else 0f, 0f, 9f, 0f, 1000f, 5f, 0f, 3f, 0f, 0f, 50f, null) }, 0)
        assertEquals("It stays dry.", day())
        assertEquals("Rain until 03:00.", day(0, 1, 2))
        assertEquals("Snow from 22:00.", day(22, 23) { 73 })
        assertEquals("Rain and snow from 05:00 to 08:00.", day(5, 6, 7) { if (it == 5) 73 else 63 })
        assertEquals("Rain at times, from 02:00 to 21:00.", day(2, 3, 19, 20))
        assertEquals("Rain all the time.", day(*(0..23).toList().toIntArray()))
    }

    @Test fun `the strongest wind of now is the one that is measured`() {
        val now = midnight + 3 * 3600.0
        val w = Weather.parse(forecast(), null, 0f, 0, Measured("Station", now - 300, 2f, 20f, 30f, 200f, 70, 1000f))
        val (hour, from) = strongest(w, w.hours.filter { it.time > now - 1800 && it.time < now + 5 * 3600 }, now)
        assertEquals(now.toLong(), hour.time)
        assertEquals(200f, from!!, 0f)
        assertEquals(23, ((strongest(w, w.hours, midnight + 40 * 3600.0 - 86400 * 9).first.time - midnight) / 3600).toInt())
    }

    @Test fun `names of days`() {
        val now = 1798675200.0 + 43200 // Thursday 31 December 2026
        assertEquals("Today", longName(now, now, 0))
        assertEquals("Tomorrow", longName(now + 86400, now, 0))
        assertEquals("Saturday", longName(now + 2 * 86400, now, 0))
        assertEquals("2 January", date(now + 2 * 86400, 0))
    }

    @Test fun `hours of a day`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        assertEquals(24, w.hoursOf(w.days[1], midnight.toDouble()).size)
        assertEquals(4, w.hoursOf(w.days[0], midnight + 20.5 * 3600).size)
        assertNull(w.hours[0].wind) // a forecast saved by an older version
    }

    @Test fun `the best station is read`() {
        val all = Station.list(
            """[{"station":1,"name":"Airport","lat":64.13,"lon":-21.94,"ele":14.0},{"station":2,"name":"Hill","lat":64.15,"lon":-21.95,"ele":500.0},
            {"station":3,"name":"Roof","lat":64.151,"lon":-21.941,"ele":20.0},{"station":4,"name":"Far","lat":65.7,"lon":-18.1,"ele":20.0}]""",
        )
        val best = Station.near(all, home, 20.0)
        assertEquals(listOf("Roof", "Airport"), best.map { it.name })
        fun row(id: Int, time: String, t: String) = """{"station":$id,"time":"$time","t":$t,"f":9.1,"fg":15.5,"d":350,"rh":78,"p":1002.5}"""
        val now = midnight + 43500.0 // 12:05
        // The roof has no temperature, so the airport it is.
        val m = Station.read("[${row(3, "2026-12-29T12:00:00", "null")},${row(1, "2026-12-29T12:00:00", "0.6")}]", best, now)!!
        assertEquals("Airport", m.name)
        assertNull(Station.read("[${row(1, "2026-12-29T10:00:00", "0.6")}]", best, now)) // too old
        assertNull(Station.read("[${row(1, "6998-12-31T00:00:00", "0.6")}]", best, now)) // this really happens

        val w = Weather.parse(forecast(), null, 0f, 0, Measured.of(m.json()))
        assertEquals(.6f, w.temp)
        assertEquals(15.5f, w.gust)
        assertEquals(.6f, w.tempAt(now, now), .01f)
        assertEquals(9.1f, w.windAt(now, now), .01f)
        // Model: 1.0 degrees, 8 m/s, feels -5.6. Colder and windier must feel colder, and by a sane amount.
        assertTrue(w.feels in -7.5f..-6f)
    }

    @Test fun `opened cards say something sane`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        for (c in opens - Card.Sun) for (m in metrics(c, w, midnight + 3600.0, null, "")) assertTrue(m.line, m.line.endsWith("."))
        assertEquals("Strongest at 23:00, gusts reach 21.", metrics(Card.Wind, w, midnight + 3600.0, null, "")[0].line)
    }

    @Test fun `the headline is short and the most important thing`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        assertEquals("Strong wind from 23:00", w.event(midnight + 75600.0)?.text) // before the snow at 01:00
        assertEquals(midnight + 23 * 3600.0, w.event(midnight + 75600.0)!!.from, .1)
        assertEquals("Snow all day", w.event(midnight + 26 * 3600.0)?.text)
        assertNull(w.event(midnight + 3 * 3600.0)?.text?.takeIf { it.length > 24 })
    }

    @Test fun `an update says what changed, by the numbers on the screen`() {
        assertEquals("no change", change(1.4f, .6f)); assertEquals("1° colder", change(.6f, .4f)); assertEquals("3° warmer", change(-2f, 1f))
    }

    @Test fun `aurora nights give the best hours and drop what is over`() {
        val t = (midnight + 20 * 3600).toLong() * 1000
        fun hour(i: Int, score: Int, cloud: Int) = """{"time":${t + i * 3600_000L},"score":$score,"cloud":$cloud,"kp":4.0,"spots":[["a",${score + 5},10,60],["home",$score,$cloud,50]]}"""
        fun night(vararg h: String) = """{"darkFrom":$t,"darkUntil":${t + h.size * 3600_000L},"hours":[${h.joinToString()}]}"""
        val json = """{"spots":[{"id":"a","name":"Hafnir","distanceKm":8.5},{"id":"home","name":"Here","distanceKm":0}],
            "tonight":${night(hour(0, 10, 90), hour(1, 60, 20), hour(2, 70, 10), hour(3, 20, 60))},"tomorrow":{"darkFrom":null,"darkUntil":null,"hours":[]}}"""
        val a = Aurora.parse(json)
        val now = midnight + 18 * 3600.0
        val n = a.nights(now).single()
        assertEquals(70, n.best(now)!!.score); assertEquals(midnight + 21 * 3600.0 to midnight + 23 * 3600.0, n.window(now)!!)
        assertEquals(listOf("Hafnir"), n.best(now)!!.spots.map { it.name })
        assertEquals(20, n.best(midnight + 23.5 * 3600)!!.score)
        assertTrue(a.nights(midnight + 24.5 * 3600).isEmpty())
    }

    @Test fun `the daily summary leads with what matters`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        val (title, lines) = Brief.write(w, midnight + 7 * 3600.0, evening = false)!!
        assertTrue(title, title.startsWith("Today ") && title.endsWith("strong wind from 23:00"))
        assertTrue(lines.toString(), lines.first().contains("it can feel like"))
        assertTrue(Brief.write(w, midnight + 20 * 3600.0, evening = true)!!.first.startsWith("Tomorrow "))
    }

    @Test fun `a report never holds a place`() {
        val text = Crash.clean("java.io.IOException: https://a/b?latitude=63.98&longitude=-22.55&x=1 and ?lat=1.5&lon=-2.5")
        assertEquals("java.io.IOException: https://a/b?latitude=x&longitude=x&x=1 and ?lat=x&lon=x", text)
    }

    @Test fun `one storm is one message`() {
        val t = midnight + 19 * 3600.0
        val wind = Alert(Kind.Wind, "Strong wind", t, "", 20f)
        val snow = Alert(Kind.Rain, "Snow", t, "")
        assertEquals("Strong wind and snow from 19:00", Alerts.title(listOf(wind, snow), 0))
        assertEquals("Rain from 18:00, strong wind from 19:00", Alerts.title(listOf(wind, Alert(Kind.Rain, "Rain", t - 3600, "")), 0))
        val said = Said.read(listOf(Said(Kind.Wind, t, 20f), Said(Kind.Rain, t, 0f)).joinToString(";"))
        assertTrue(said.any { it.covers(wind) })
        assertFalse(said.any { it.covers(Alert(Kind.Wind, "", t, "", 27f)) }) // much stronger
        assertFalse(said.any { it.covers(Alert(Kind.Wind, "", t - 2 * 3600, "", 20f)) }) // earlier
        assertFalse(said.any { it.covers(Alert(Kind.Ice, "", t, "")) })
        val w = Weather.parse(forecast(), null, 0f, 0)
        assertEquals(listOf(Kind.Wind, Kind.Rain).filter { k -> Brief.said(w, midnight + 7 * 3600.0, false).any { it.kind == k } }, Brief.said(w, midnight + 7 * 3600.0, false).map { it.kind })
    }

    @Test fun `an official storm warning covers wind and snow, but not thunder`() {
        val w = warning().single()
        val at = w.from + 3600
        assertTrue(Alerts.covered(Alert(Kind.Wind, "", at, ""), listOf(w))); assertTrue(Alerts.covered(Alert(Kind.Rain, "", at, ""), listOf(w)))
        assertFalse(Alerts.covered(Alert(Kind.Thunder, "", at, ""), listOf(w))); assertFalse(Alerts.covered(Alert(Kind.Wind, "", w.until + 3600, ""), listOf(w)))
    }

    @Test fun `the card that matters moves up and the rest keep their order`() {
        val w = Weather.parse(forecast(), null, 0f, 0)
        assertEquals(listOf(Card.Wind, Card.Feels), lead(w, home, midnight + 15 * 3600.0, null))
        assertEquals(listOf(Card.Map), lead(w, home, midnight + 26 * 3600.0, null))
        assertEquals(emptyList<Card>(), lead(w, home, midnight + 5 * 3600.0, null))
        assertEquals(listOf(Card.Hours, Card.Wind, Card.Map, Card.Days), listOf(Card.Hours, Card.Map, Card.Days, Card.Wind).leading(listOf(Card.Wind, Card.Feels)))
        assertEquals(listOf(Card.Air, Card.Map), listOf(Card.Map, Card.Air).leading(listOf(Card.Air)))
    }
}
