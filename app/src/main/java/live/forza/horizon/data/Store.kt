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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import live.forza.horizon.BuildConfig
import live.forza.horizon.notify.Notifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** The saved places and their weather. Kept on the phone, so the app opens with the last forecast. */
class Store private constructor(val context: Context) {
    val prefs = context.getSharedPreferences("horizon", Context.MODE_PRIVATE)
    private val files = File(context.filesDir, "weather").apply { mkdirs() }

    val spots = mutableStateListOf<Spot>()
    val weather = mutableStateMapOf<String, Weather>()
    val aurora = mutableStateMapOf<String, Aurora>()
    /** Official warnings for Iceland, the worst first. */
    var warnings by mutableStateOf<List<Warning>>(emptyList())
        private set
    private var warned = 0L
    private val messages = HashMap<String, JSONObject>()
    var index by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)

    val spot get() = spots.getOrNull(index.coerceIn(0, (spots.size - 1).coerceAtLeast(0)))

    init {
        Prefs.load(prefs)
        runCatching {
            val a = JSONArray(prefs.getString("spots", "[]"))
            for (i in 0 until a.length()) spots += Spot.of(a.getJSONObject(i))
        }
        for (s in spots) runCatching {
            val o = JSONObject(File(files, s.id).readText())
            weather[s.id] = Weather.parse(o.getString("f"), o.optString("a").ifEmpty { null }, o.optDouble("k", 0.0).toFloat(), o.getLong("t"), o.optJSONObject("m")?.let(Measured::of))
            File(files, "${s.id}.aurora").takeIf { it.exists() }?.let { aurora[s.id] = Aurora.parse(it.readText()) }
        }
    }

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

    /** Finds the phone, then gets the weather for every place that is older than [olderThan] minutes. */
    suspend fun refresh(olderThan: Int, locate: Boolean = true, only: Spot? = null) {
        if (loading) return
        loading = true
        problem = null
        try {
            if (locate && canLocate) locate()
            val now = System.currentTimeMillis()
            coroutineScope {
                launch { loadWarnings() }
                // The phone can have moved just now, and then the place has new coordinates.
                for (s in only?.let { o -> listOf(spots.firstOrNull { it.id == o.id } ?: o) } ?: spots.toList()) {
                    val old = weather[s.id]
                    if (old == null || now - old.fetched > olderThan * 60_000L) launch { load(s) }
                }
            }
        } finally {
            loading = false
            Notifier.show(this)
        }
    }

    /** Tonight's aurora. The place is rounded to about a kilometer, which is more than it needs. */
    private suspend fun loadAurora(s: Spot) {
        try {
            aurora[s.id] = withContext(Dispatchers.IO) {
                val json = get("$AURORA?lat=${"%.2f".format(Locale.ROOT, s.lat)}&lon=${"%.2f".format(Locale.ROOT, s.lon)}", wait = 6_000)
                Aurora.parse(json).also { File(files, "${s.id}.aurora").writeText(json) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // The last one stays. It hides by itself when its nights are over.
        }
    }

    private suspend fun load(s: Spot) = coroutineScope {
        if (Warning.near(s)) launch { loadAurora(s) }
        loadWeather(s)
    }

    private suspend fun loadWeather(s: Spot) {
        try {
            val w = withContext(Dispatchers.IO) {
                coroutineScope {
                    val at = "latitude=${s.lat}&longitude=${s.lon}&timezone=auto"
                    val f = async { get("$FORECAST&$at") }
                    val a = async { runCatching { get("https://air-quality-api.open-meteo.com/v1/air-quality?current=european_aqi&hourly=european_aqi&forecast_days=5&timeformat=unixtime&$at") }.getOrNull() }
                    val k = async { runCatching { kp(get("https://services.swpc.noaa.gov/json/planetary_k_index_1m.json")) }.getOrDefault(0f) }
                    val t = System.currentTimeMillis()
                    val m = runCatching { measure(s, JSONObject(f.await()).optDouble("elevation", 0.0)) }.getOrNull()
                    val out = Weather.parse(f.await(), a.await(), k.await(), t, m)
                    File(files, s.id).writeText(
                        JSONObject().put("f", f.await()).put("a", a.await() ?: "").put("k", k.await().toDouble()).put("t", t).putOpt("m", m?.json()).toString(),
                    )
                    out
                }
            }
            weather[s.id] = w
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            problem = if (weather[s.id] == null) "Could not get the weather. Check your connection." else "Could not update. This is the last forecast."
        }
    }

    /** What the best station near a place reads now. Only Iceland has them here. */
    private fun measure(s: Spot, ground: Double): Measured? {
        if (!Warning.near(s)) return null
        val file = File(files, STATIONS)
        // Stations come and go slowly, so the list is good for two weeks.
        if (System.currentTimeMillis() - file.lastModified() > 14 * 86_400_000L) {
            val list = runCatching { get("$STATION/stations?active=true&station_type=sj") }.getOrNull()
            if (list != null) file.writeText(list)
        }
        if (!file.exists()) return null
        val best = Station.near(Station.list(file.readText()), s, ground)
        if (best.isEmpty()) return null
        return Station.read(get("$STATION/observations/aws/10min/latest?" + best.joinToString("&") { "station_id=${it.id}" }), best, System.currentTimeMillis() / 1000.0)
    }

    private fun kp(json: String): Float {
        val a = JSONArray(json)
        return a.getJSONObject(a.length() - 1).let { it.optDouble("estimated_kp", it.optDouble("kp_index", 0.0)) }.toFloat()
    }

    private suspend fun locate() {
        val l = position()
        if (l == null) {
            if (spots.none { it.isHere }) problem = "Could not find your location. Turn on location, or add a city."
            return
        }
        val old = spots.firstOrNull { it.isHere }
        val moved = old == null || FloatArray(1).also { Location.distanceBetween(old.lat, old.lon, l.latitude, l.longitude, it) }[0] > 2000
        if (!moved && old?.name != "My location") return
        val here = Spot(Spot.HERE, placeName(l) ?: "My location", l.latitude, l.longitude, scene = old?.scene, high = if (l.hasAltitude()) l.altitude.toFloat() else 0f)
        if (old == null) spots.add(0, here) else spots[spots.indexOf(old)] = here
        if (moved) { File(files, Spot.HERE).delete(); File(files, "${Spot.HERE}.aurora").delete(); aurora.remove(Spot.HERE) }
        if (moved && old != null) weather.remove(Spot.HERE)
        save()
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
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val IMO = "https://api.vedur.is/cap/v1/capbroker"
        private const val AURORA = "https://ljos.forza.live/v1/forecast"
        private const val STATION = "https://api.vedur.is/weather"
        private const val STATIONS = "stations.json"
        private const val WARNINGS = "warnings.json"
        private const val FORECAST = "https://api.open-meteo.com/v1/forecast?wind_speed_unit=ms&timeformat=unixtime&forecast_days=7" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
            "&hourly=temperature_2m,weather_code,cloud_cover,precipitation,uv_index,visibility,dew_point_2m,pressure_msl,wind_gusts_10m,wind_speed_10m,wind_direction_10m,apparent_temperature,relative_humidity_2m,snow_depth" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,wind_speed_10m_max,precipitation_sum"

        @SuppressLint("StaticFieldLeak") // holds the application context only
        private var one: Store? = null
        fun get(context: Context): Store = one ?: Store(context.applicationContext).also { one = it }
    }
}
