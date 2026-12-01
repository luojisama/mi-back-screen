package com.backscreen.wallpaper.wallpaper

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.location.LocationRequest
import android.net.Uri
import android.os.SystemClock
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.core.BackScreen
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

internal data class WeatherCity(val label: String, val latitude: Double, val longitude: Double) {
    fun samePoint(other: WeatherCity?) = other != null &&
        latitude == other.latitude && longitude == other.longitude
}

internal enum class WeatherKind(val label: Int, vararg val rows: String) {
    CLEAR(R.string.weather_clear,
        "......#......", ".#....#....#.", "..#.......#..", ".....###.....",
        "....#...#....", "...#.....#...", "##.#.....#.##", "...#.....#...",
        "....#...#....", ".....###.....", "..#.......#..", ".#....#....#.", "......#......"),
    PARTLY_CLOUDY(R.string.weather_partly_cloudy,
        "....#........", "#...#...#....", ".#.....#.....", "...###.......",
        "..#...#......", "#.#..###.....", "..#.#...#....", "...#.....##..",
        "..#........#.", ".#..........#", ".#..........#", "..##########.", "............."),
    CLOUD(R.string.weather_cloud,
        ".............", ".............", ".....###.....", "....#...#....",
        "...#.....#...", "...#.....##..", "..#........#.", ".#..........#",
        ".#..........#", "..##########.", ".............", ".............", "............."),
    FOG(R.string.weather_fog,
        ".............", ".....###.....", "....#...#....", "...#.....##..",
        "..#........#.", ".#..........#", "..##########.", ".............",
        ".#########...", ".............", "...#########.", ".............", ".#########..."),
    RAIN(R.string.weather_rain,
        ".....###.....", "....#...#....", "...#.....#...", "...#.....##..",
        "..#........#.", ".#..........#", "..##########.", ".............",
        "....#...#..#.", "...#...#..#..", "..#...#..#...", ".............", "............."),
    SNOW(R.string.weather_snow,
        "......#......", "..#...#...#..", "...#..#..#...", "....#.#.#....",
        ".....###.....", "..#..###..#..", "#############", "..#..###..#..",
        ".....###.....", "....#.#.#....", "...#..#..#...", "..#...#...#..", "......#......"),
    STORM(R.string.weather_storm,
        ".....###.....", "....#...#....", "...#.....#...", "...#.....##..",
        "..#........#.", ".#..........#", "..###...####.", ".....###.....",
        "....###......", ".....####....", ".......#.....", "......#......", ".....#......."),
    UNKNOWN(R.string.weather_unknown,
        ".............", "....#####....", "...#.....#...", "..#.......#..",
        ".........#...", "........#....", ".......#.....", "......#......",
        "......#......", ".............", "......#......", "......#......", ".............");

    companion object {
        fun fromCode(code: Int) = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY_CLOUDY
            3 -> CLOUD
            45, 48 -> FOG
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> RAIN
            71, 73, 75, 77, 85, 86 -> SNOW
            95, 96, 97, 99 -> STORM
            else -> UNKNOWN
        }
    }
}

internal data class WeatherReading(val celsius: Int, val kind: WeatherKind)

/** The wallpaper preview and rear display share one cache. Network calls run off the UI thread. */
internal object DotWeather {
    private const val REFRESH_MS = 30 * 60_000L
    private const val RETRY_MS = 5 * 60_000L
    private const val EXPIRY_MS = 2 * 60 * 60_000L
    private const val POSITION_REFRESH_MS = 60 * 60_000L
    private const val POSITION_RETRY_MS = 10 * 60_000L
    private val worker = Executors.newSingleThreadExecutor()
    private var refreshing: WeatherCity? = null
    private var failedCity: WeatherCity? = null
    private var retryAfter = 0L
    private val listeners = mutableSetOf<() -> Unit>()
    private var positioning = false
    private var positionVersion = 0
    private var positionFailed = false
    private var nextPositionCheck = 0L

    private fun prefs(context: Context) = context.getSharedPreferences("dot_weather", Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean("use_location", false)

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun setEnabled(context: Context, enabled: Boolean) {
        val edit = prefs(context).edit().putBoolean("use_location", enabled)
        if (!enabled) {
            edit.remove("city").remove("reading")
            positionVersion++
            positioning = false
            positionFailed = false
            nextPositionCheck = 0L
        }
        edit.apply()
        changed()
    }

    fun city(context: Context): WeatherCity? {
        if (!isEnabled(context) || !hasPermission(context)) return null
        val json = prefs(context).getString("city", null) ?: return null
        val value = JSONObject(json)
        return WeatherCity(value.getString("label"), value.getDouble("latitude"), value.getDouble("longitude"))
    }

    private fun setCity(context: Context, city: WeatherCity) {
        val previous = city(context)
        if (city == previous) return
        val editor = prefs(context).edit()
        if (!city.samePoint(previous)) {
            editor.remove("reading")
            failedCity = null
        }
        editor.putString("city", JSONObject()
            .put("label", city.label).put("latitude", city.latitude).put("longitude", city.longitude).toString())
        editor.apply()
        changed()
    }

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    private fun changed() = listeners.toList().forEach { it() }
    fun isLoading(city: WeatherCity) = city.samePoint(refreshing) || !city.samePoint(failedCity)

    fun locationMessage(context: Context): Int = when {
        !isEnabled(context) -> R.string.weather_no_location
        !hasPermission(context) -> R.string.weather_permission
        positionFailed -> R.string.weather_location_failed
        else -> R.string.weather_locating
    }

    /** Called from visible screens only. Weather can continue with the last fix when the device locks. */
    @SuppressLint("MissingPermission")
    fun locate(context: Context, force: Boolean = false) {
        if (!isEnabled(context) || !hasPermission(context) || positioning) return
        if (!force && SystemClock.elapsedRealtime() < nextPositionCheck) return
        val app = context.applicationContext
        val service = app.getSystemService(LocationManager::class.java)
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter(service::isProviderEnabled)
        val version = ++positionVersion
        val locale = context.resources.configuration.locales[0]
        positioning = true
        positionFailed = false
        val request = LocationRequest.Builder(0L).setDurationMillis(12_000L).build()

        fun attempt(index: Int) {
            if (version != positionVersion) return
            if (index >= providers.size || !hasPermission(app)) {
                positioning = false
                positionFailed = true
                nextPositionCheck = SystemClock.elapsedRealtime() + POSITION_RETRY_MS
                changed()
                return
            }
            try {
                service.getCurrentLocation(providers[index], request, null, app.mainExecutor) { fix ->
                    if (version != positionVersion) return@getCurrentLocation
                    if (fix == null || !hasPermission(app)) {
                        attempt(index + 1)
                    } else {
                        positioning = false
                        nextPositionCheck = SystemClock.elapsedRealtime() + POSITION_REFRESH_MS
                        val lat = (fix.latitude * 100).roundToInt() / 100.0
                        val lon = (fix.longitude * 100).roundToInt() / 100.0
                        val previous = city(app)
                        val place = WeatherCity("", lat, lon)
                        if (place.samePoint(previous)) {
                            changed()
                            return@getCurrentLocation
                        }
                        setCity(app, place)
                        if (Geocoder.isPresent()) runCatching {
                            Geocoder(app, locale).getFromLocation(lat, lon, 1) { hits ->
                                val address = hits.firstOrNull()
                                val name = address?.locality ?: address?.subAdminArea ?: address?.adminArea
                                if (name != null) BackScreen.mainHandler.post {
                                    if (version == positionVersion && place.samePoint(city(app))) {
                                        setCity(app, place.copy(label = name))
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: SecurityException) {
                attempt(index + 1)
            } catch (_: IllegalArgumentException) {
                attempt(index + 1)
            }
        }
        attempt(0)
    }

    fun reading(context: Context, city: WeatherCity, refresh: Boolean): WeatherReading? {
        val store = prefs(context)
        val value = store.getString("reading", null)?.let(::JSONObject)
        val age = value?.let { System.currentTimeMillis() - it.getLong("at") }
        if (refresh && (age == null || age !in 0 until REFRESH_MS) && refreshing == null &&
            (!city.samePoint(failedCity) || SystemClock.elapsedRealtime() >= retryAfter)
        ) {
            refreshing = city
            val app = context.applicationContext
            worker.execute {
                val result = runCatching {
                    val response = request("api.open-meteo.com", "/v1/forecast", mapOf(
                        "latitude" to city.latitude.toString(), "longitude" to city.longitude.toString(),
                        "current" to "temperature_2m,weather_code",
                    ))
                    val data = response.getJSONObject("current")
                    val temperature = data.getDouble("temperature_2m")
                    require(temperature.isFinite())
                    JSONObject().put("at", System.currentTimeMillis())
                        .put("celsius", temperature.roundToInt()).put("code", data.getInt("weather_code"))
                }.getOrNull()
                BackScreen.mainHandler.post {
                    refreshing = null
                    if (city.samePoint(city(app))) {
                        if (result == null) {
                            failedCity = city
                            retryAfter = SystemClock.elapsedRealtime() + RETRY_MS
                        } else {
                            failedCity = null
                            store.edit().putString("reading", result.toString()).apply()
                        }
                    }
                    changed()
                }
            }
        }
        return if (value != null && age != null && age in 0 until EXPIRY_MS) {
            WeatherReading(value.getInt("celsius"), WeatherKind.fromCode(value.getInt("code")))
        } else null
    }

    private fun request(host: String, path: String, query: Map<String, String>): JSONObject {
        val uri = Uri.Builder().scheme("https").authority(host).path(path)
        for ((key, value) in query) uri.appendQueryParameter(key, value)
        val connection = URL(uri.build().toString()).openConnection() as HttpsURLConnection
        return try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.instanceFollowRedirects = false
            check(connection.responseCode == 200)
            connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }
}
