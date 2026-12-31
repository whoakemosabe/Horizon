package live.forza.horizon.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import live.forza.horizon.BuildConfig
import live.forza.horizon.notify.Notifier
import org.json.JSONArray
import org.json.JSONObject

/** The saved places and their weather. Kept on the phone, so the app opens with the last forecast. */
class Store private constructor(val context: Context) {
    val prefs = context.getSharedPreferences("horizon", Context.MODE_PRIVATE)
    private val files = File(context.filesDir, "weather").apply { mkdirs() }

    val spots = mutableStateListOf<Spot>()
    val weather = mutableStateMapOf<String, Weather>()
    val aurora = mutableStateMapOf<String, Aurora>()
    val sea = mutableStateMapOf<String, Sea>()
    /** Official warnings for Iceland, the worst first. */
    var warnings by mutableStateOf<List<Warning>>(emptyList())
        private set
    private var warned = 0L
    private val messages = HashMap<String, JSONObject>()
    var index by mutableIntStateOf(0)
    private var loads by mutableIntStateOf(0)
    /** True while something is on its way that the screen waits for. */
    val loading get() = loads > 0
    private var busy = false
    /** For work that goes on after the screen has its weather. */
    private val own = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var finding: Job? = null
    var problem by mutableStateOf<String?>(null)

    val spot get() = spots.getOrNull(index.coerceIn(0, (spots.size - 1).coerceAtLeast(0)))

    init {
        Prefs.load(prefs)
        runCatching {
            val a = JSONArray(prefs.getString("spots", "[]"))
            for (i in 0 until a.length()) spots += Spot.of(a.getJSONObject(i))
        }
        // Only what the first screen and the notification need. The other places follow a moment later.
        for (s in setOfNotNull(spots.firstOrNull(), Notifier.spot(this))) read(s)?.let { put(s, it) }
    }

    private fun read(s: Spot): Pair<Weather, Aurora?>? = runCatching {
        val o = JSONObject(File(files, s.id).readText())
        Weather.parse(o.getString("f"), o.optString("a").ifEmpty { null }, o.optDouble("k", 0.0).toFloat(), o.getLong("t"), o.optJSONObject("m")?.let(Measured::of)) to
            runCatching { File(files, "${s.id}.aurora").takeIf { it.exists() }?.let { Aurora.parse(it.readText()) } }.getOrNull()
    }.getOrNull()

    private fun put(s: Spot, found: Pair<Weather, Aurora?>) {
        found.first.at(System.currentTimeMillis() / 1000.0)?.let { weather[s.id] = it }
        own.launch { withContext(Dispatchers.IO) { savedSea(s) }?.takeIf { still(s) }?.let { sea[s.id] = it } }
        found.second?.let { aurora[s.id] = it }
    }

    private val reading = own.launch {
        for (s in spots.toList()) if (weather[s.id] == null) {
            val found = withContext(Dispatchers.IO) { read(s) } ?: continue
            if (weather[s.id] == null && still(s)) put(s, found)
        }
    }

    /** Without a connection a forecast gets old: yesterday goes, and now moves on. */
    private fun age() {
        val now = System.currentTimeMillis() / 1000.0
        for ((id, w) in weather.toMap()) w.at(now).let { if (it == null) weather.remove(id) else if (it !== w) weather[id] = it }
    }

    /** False when the place has moved since [s] was asked for. */
    private fun still(s: Spot) = spots.firstOrNull { it.id == s.id }.let { it == null || it.lat == s.lat && it.lon == s.lon }

    init {
        runCatching {
            val a = JSONArray(File(files, WARNINGS).readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { messages[it.getJSONObject("alert").getString("identifier")] = it }
            sort()
        }
    }

    private fun sort() {
        warnings = messages.values.flatMap { runCatching { Warning.parse(it) }.getOrDefault(emptyList()) }.sortedWith(compareBy({ -it.level.ordinal }, { it.from }))
    }

    /** The warnings for a place that are not over. */
    fun warningsAt(spot: Spot, now: Double) = if (Warning.near(spot)) warnings.filter { it.until > now && it.covers(spot) } else emptyList()

    /** Gets the list of warnings, then only the ones that are new. When it fails the old ones stay. */
    private suspend fun loadWarnings() {
        if (System.currentTimeMillis() - warned < 9 * 60_000L || spots.none(Warning::near)) return
        try {
            withContext(Dispatchers.IO) {
                val list = JSONArray(get("$IMO/active/category/Met")).let { a -> (0 until a.length()).map(a::getJSONObject) }
                val fresh = list.associate { o ->
                    val id = o.getString("identifier")
                    id to (messages[id] ?: JSONObject(get("$IMO/sender/${o.getString("sender")}/identifier/$id/sent/${o.getString("sent")}/json")))
                }
                messages.clear()
                messages.putAll(fresh)
                File(files, WARNINGS).writeText(JSONArray(fresh.values.toList()).toString())
            }
            warned = System.currentTimeMillis()
            sort()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun save() = prefs.edit { putString("spots", JSONArray(spots.map { it.json() }).toString()) }

    val canLocate get() = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Android gives this only when the user picks "Allow all the time". */
    val canFollow get() = canLocate && context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Gets the weather for every place that is older than [olderThan] minutes. Finding the phone takes seconds, so the
     * last known place gets its weather in the meantime. A new place comes in by itself, see [find].
     */
    suspend fun refresh(olderThan: Int, locate: Boolean = true, only: Spot? = null) {
        age()
        if (busy) return
        busy = true
        loads++
        problem = null
        try {
            reading.join()
            if (locate && canLocate && finding?.isActive != true) finding = own.launch { find() }
            val now = System.currentTimeMillis()
            coroutineScope {
                launch { loadWarnings() }
                // The phone can have moved just now, and then the place has new coordinates.
                for (s in only?.let { o -> listOf(spots.firstOrNull { it.id == o.id } ?: o) } ?: spots.toList()) {
                    val old = weather[s.id]
                    if (old == null || now - old.fetched > olderThan * 60_000L) launch { load(s) }
                }
            }
            // In the background there is no later, and without a place there is nothing to show.
            if (locate && (only != null || spots.none { it.isHere })) finding?.join()
        } finally {
            loads--
            busy = false
            Notifier.show(this)
        }
    }

    /** Tonight's aurora. The place is rounded to about a kilometer, which is more than it needs. */
    private suspend fun loadAurora(s: Spot, ready: Job) {
        try {
            val json = withContext(Dispatchers.IO) { get("$AURORA?lat=${"%.2f".format(Locale.ROOT, s.lat)}&lon=${"%.2f".format(Locale.ROOT, s.lon)}", wait = 6_000) }
            val found = withContext(Dispatchers.IO) { Aurora.parse(json) }
            ready.join()
            if (!still(s)) return
            aurora[s.id] = found
            withContext(Dispatchers.IO) { File(files, "${s.id}.aurora").writeText(json) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // The last one stays. It hides by itself when its nights are over.
        }
    }

    private fun seaFile(s: Spot) = File(files, "${s.id}.sea")
    private fun savedSea(s: Spot): Sea? = runCatching { seaFile(s).takeIf { it.exists() }?.let { Sea.parse(it.readText(), s, it.lastModified()) } }.getOrNull()

    /** Waves change slowly, so this asks every three hours. A place without a sea is asked again after a month. */
    private suspend fun loadSea(s: Spot, ready: Job) {
        try {
            val known = known(s)
            val age = if (known) withContext(Dispatchers.IO) { System.currentTimeMillis() - seaFile(s).lastModified() } else Long.MAX_VALUE
            // At the start the saved one may still be on its way.
            val have = sea[s.id] ?: if (known) withContext(Dispatchers.IO) { savedSea(s) }?.also { if (still(s)) sea[s.id] = it } else null
            if (age < if (have != null) 3 * 3600_000L else 30 * 86400_000L) return
            val json = withContext(Dispatchers.IO) { get("$SEA&latitude=${s.lat}&longitude=${s.lon}", wait = 6_000) }
            val found = withContext(Dispatchers.IO) { Sea.parse(json, s, System.currentTimeMillis()) }
            ready.join()
            if (!still(s)) return
            if (found != null) sea[s.id] = found else sea.remove(s.id)
            withContext(Dispatchers.IO) { seaFile(s).writeText(json) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // The last one stays. A wave forecast is good for days.
        }
    }

    /** [arrive] runs once, just before the first answer shows, or when there is none. */
    private suspend fun load(s: Spot, arrive: () -> Unit = {}) = coroutineScope {
        val ready = Job()
        if (Warning.near(s)) launch { loadAurora(s, ready) }
        launch { loadSea(s, ready) }
        // A place that is not new does not wait.
        if (known(s)) ready.complete()
        loadWeather(s) { arrive(); ready.complete() }
    }

    private fun known(s: Spot) = spots.any { it.id == s.id && it.lat == s.lat && it.lon == s.lon }

    private suspend fun loadWeather(s: Spot, arrive: () -> Unit) {
        var first = true
        fun come() { if (first) { first = false; arrive() } }
        try {
            // What was here before fills the gaps until the slower answers come.
            val known = known(s)
            val old = if (known) withContext(Dispatchers.IO) { runCatching { JSONObject(File(files, s.id).readText()) }.getOrNull() } else null
            val young = old?.takeIf { System.currentTimeMillis() - it.optLong("t") < 3 * 3600_000L }
            val seen = old?.optJSONObject("m")?.takeIf { System.currentTimeMillis() / 1000.0 - it.optDouble("time", 0.0) < 40 * 60 }
            coroutineScope {
                val at = "latitude=${s.lat}&longitude=${s.lon}&timezone=auto"
                val f = async(Dispatchers.IO) { get("$FORECAST&$at") }
                val a = async(Dispatchers.IO) { runCatching { get("https://air-quality-api.open-meteo.com/v1/air-quality?current=european_aqi&hourly=european_aqi&forecast_days=5&timeformat=unixtime&$at") }.getOrNull() }
                val k = async(Dispatchers.IO) { kp() }
                val m = async(Dispatchers.IO) {
                    runCatching { measure(s) { JSONObject(old?.optString("f")?.ifEmpty { null } ?: f.await()).optDouble("elevation", 0.0) } }.getOrNull()
                }
                f.await()
                val t = System.currentTimeMillis()
                suspend fun show(air: String?, kp: Float?, seenNow: Measured?) {
                    val airs = air ?: young?.optString("a")?.ifEmpty { null }
                    val kps = kp ?: young?.optDouble("k", 0.0)?.toFloat() ?: 0f
                    val measured = seenNow ?: seen?.let { runCatching { Measured.of(it) }.getOrNull() }
                    val w = withContext(Dispatchers.IO) { Weather.parse(f.await(), airs, kps, t, measured) }
                    come()
                    if (!still(s)) return
                    weather[s.id] = w
                    withContext(Dispatchers.IO) {
                        File(files, s.id).writeText(JSONObject().put("f", f.await()).put("a", airs ?: "").put("k", kps.toDouble()).put("t", t).putOpt("m", measured?.json()).toString())
                    }
                }
                // Most of the time all is there at once. A slow source does not hold up the forecast.
                val rest = listOf(a, k, m)
                if (withTimeoutOrNull(500) { rest.joinAll() } == null) show(a.now(), k.now(), m.now())
                show(a.await(), k.await(), m.await())
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            come()
            problem = if (weather[s.id] == null) "Could not get the weather. Check your connection." else "Could not update. This is the last forecast."
        }
    }

    /** The answer, or null when it is not there yet. */
    private suspend fun <T> Deferred<T?>.now(): T? = if (isCompleted) await() else null

    private val kpLock = Mutex()
    private var kpAsked = 0L
    private var kpLast: Float? = null

    /** How strong the aurora is now. It is the same for the whole planet, so one answer serves every place. */
    private suspend fun kp(): Float? = kpLock.withLock {
        val now = System.currentTimeMillis()
        if (now - kpAsked > if (kpLast == null) 60_000L else 4 * 60_000L) {
            kpLast = runCatching { kp(get("https://services.swpc.noaa.gov/json/planetary_k_index_1m.json")) }.getOrNull()
            kpAsked = System.currentTimeMillis()
        }
        kpLast
    }

    /** What the best station near a place reads now. Only Iceland has them here. */
    private suspend fun measure(s: Spot, ground: suspend () -> Double): Measured? {
        if (!Warning.near(s)) return null
        val file = File(files, STATIONS)
        // Stations come and go slowly, so the list is good for two weeks.
        if (System.currentTimeMillis() - file.lastModified() > 14 * 86_400_000L) {
            val list = runCatching { get("$STATION/stations?active=true&station_type=sj") }.getOrNull()
            if (list != null) file.writeText(list)
        }
        if (!file.exists()) return null
        val best = Station.near(Station.list(file.readText()), s, ground())
        if (best.isEmpty()) return null
        return Station.read(get("$STATION/observations/aws/10min/latest?" + best.joinToString("&") { "station_id=${it.id}" }), best, System.currentTimeMillis() / 1000.0)
    }

    private fun kp(json: String): Float {
        val a = JSONArray(json)
        return a.getJSONObject(a.length() - 1).let { it.optDouble("estimated_kp", it.optDouble("kp_index", 0.0)) }.toFloat()
    }

    /** Finds the phone. When it has moved, the new place takes over together with its weather. */
    private suspend fun find() {
        val l = position()
        if (l == null) {
            if (spots.none { it.isHere }) problem = "Could not find your location. Turn on location, or add a city."
            return
        }
        val old = spots.firstOrNull { it.isHere }
        val moved = old == null || FloatArray(1).also { Location.distanceBetween(old.lat, old.lon, l.latitude, l.longitude, it) }[0] > 2000
        if (!moved && old?.name != "My location") return
        val name = placeName(l) ?: "My location"
        if (!moved) {
            val at = spots.indexOfFirst { it.isHere }
            if (at >= 0) { spots[at] = spots[at].copy(name = name); save() }
            return
        }
        val here = Spot(Spot.HERE, name, l.latitude, l.longitude, high = if (l.hasAltitude()) l.altitude.toFloat() else 0f)
        fun settle() {
            val at = spots.indexOfFirst { it.isHere }
            if (at < 0) spots.add(0, here) else spots[at] = here.copy(scene = spots[at].scene)
            File(files, Spot.HERE).delete(); File(files, "${Spot.HERE}.aurora").delete(); File(files, "${Spot.HERE}.sea").delete()
            aurora.remove(Spot.HERE); sea.remove(Spot.HERE); weather.remove(Spot.HERE)
            save()
        }
        if (old == null) settle()
        loads++
        try {
            load(here) { if (old != null) settle() }
        } finally {
            loads--
            Notifier.show(this)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun position(): Location? {
        val m = context.getSystemService(LocationManager::class.java)
        val providers = m.getProviders(true)
        val best = providers.mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (best != null && System.currentTimeMillis() - best.time < 15 * 60_000) return best
        val p = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { it in providers } ?: return best
        return withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine<Location?> { c ->
                val stop = CancellationSignal()
                c.invokeOnCancellation { stop.cancel() }
                runCatching { m.getCurrentLocation(p, stop, context.mainExecutor) { if (c.isActive) c.resume(it) } }
                    .onFailure { if (c.isActive) c.resume(null) }
            }
        } ?: best
    }

    private suspend fun placeName(l: Location): String? = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { c ->
            runCatching {
                Geocoder(context, Locale.getDefault()).getFromLocation(
                    l.latitude, l.longitude, 1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(found: MutableList<Address>) {
                            val a = found.firstOrNull()
                            if (c.isActive) c.resume(a?.locality ?: a?.subAdminArea ?: a?.adminArea)
                        }

                        override fun onError(message: String?) {
                            if (c.isActive) c.resume(null)
                        }
                    },
                )
            }.onFailure { if (c.isActive) c.resume(null) }
        }
    }

    suspend fun search(text: String): List<Spot> = withContext(Dispatchers.IO) {
        val o = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=8&language=en&name=" + URLEncoder.encode(text, "UTF-8")))
        val a = o.optJSONArray("results") ?: return@withContext emptyList()
        (0 until a.length()).map(a::getJSONObject).map {
            Spot(
                it.getLong("id").toString(), it.getString("name"), it.getDouble("latitude"), it.getDouble("longitude"),
                listOf(it.optString("admin1"), it.optString("country")).filter(String::isNotEmpty).distinct().joinToString(", "),
                high = it.optDouble("elevation", 0.0).toFloat(), people = it.optInt("population"),
            )
        }
    }

    suspend fun add(s: Spot) {
        val at = spots.indexOfFirst { it.id == s.id }
        if (at >= 0) { index = at; return }
        spots += s
        save()
        load(s)
        index = spots.indexOf(s).coerceAtLeast(0)
    }

    fun remove(s: Spot) {
        val at = spots.indexOf(s)
        spots.remove(s)
        if (index >= at && index > 0) index--
        save()
    }

    /** Moves a place in the list. The one on the screen stays the same. */
    fun move(from: Int, to: Int) {
        if (from !in spots.indices || to !in spots.indices || from == to) return
        val shown = spot
        spots.add(to, spots.removeAt(from))
        index = spots.indexOf(shown).coerceAtLeast(0)
        save()
    }

    /** The scene behind the weather of a place. Null: the one that fits the location. */
    fun dress(s: Spot, scene: String?) {
        val at = spots.indexOfFirst { it.id == s.id }
        if (at < 0) return
        spots[at] = spots[at].copy(scene = scene)
        save()
    }

    fun restore(s: Spot, at: Int) {
        spots.add(at.coerceIn(0, spots.size), s)
        if (index >= at && spots.size > 1) index++
        save()
    }

    private fun get(url: String, wait: Int = 15_000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = minOf(wait, 10_000)
        c.readTimeout = wait
        c.setRequestProperty("User-Agent", "Horizon/${BuildConfig.VERSION_NAME}")
        // Read to the end and not disconnected: the next city uses the same connection.
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            c.disconnect()
            throw e
        }
    }

    companion object {
        private const val IMO = "https://api.vedur.is/cap/v1/capbroker"
        private const val AURORA = "https://ljos.forza.live/v1/forecast"
        private const val STATION = "https://api.vedur.is/weather"
        private const val STATIONS = "stations.json"
        private const val WARNINGS = "warnings.json"
        private const val SEA = "https://marine-api.open-meteo.com/v1/marine?timeformat=unixtime&timezone=auto&forecast_days=7" +
            "&current=wave_height,wave_direction,wave_period,sea_surface_temperature&hourly=wave_height"
        private const val FORECAST = "https://api.open-meteo.com/v1/forecast?wind_speed_unit=ms&timeformat=unixtime&forecast_days=7" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
            "&hourly=temperature_2m,weather_code,cloud_cover,precipitation,uv_index,visibility,dew_point_2m,pressure_msl,wind_gusts_10m,wind_speed_10m,wind_direction_10m,apparent_temperature,relative_humidity_2m,snow_depth" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,wind_speed_10m_max,precipitation_sum"

        @SuppressLint("StaticFieldLeak") // holds the application context only
        private var one: Store? = null
        fun get(context: Context): Store = one ?: Store(context.applicationContext).also { one = it }
    }
}
