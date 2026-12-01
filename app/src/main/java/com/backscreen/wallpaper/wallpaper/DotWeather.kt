package com.backscreen.wallpaper.wallpaper

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.core.BackScreen
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

internal data class WeatherCity(val label: String, val latitude: Double, val longitude: Double)

internal enum class WeatherKind(val label: Int, vararg val rows: String) {
    CLEAR(R.string.weather_clear, "...#...", "#.....#", "..###..", "#.###.#", "..###..", "#.....#", "...#..."),
    PARTLY_CLOUDY(R.string.weather_partly_cloudy, "..#....", ".###...", "###.#..", ".######", "..#####", ".......", "......."),
    CLOUD(R.string.weather_cloud, ".......", "..##...", ".####..", "######.", "#######", ".#####.", "......."),
    FOG(R.string.weather_fog, ".......", "#####..", ".......", ".#####.", ".......", "..#####", "......."),
    RAIN(R.string.weather_rain, "..###..", ".#####.", "#######", ".#####.", ".......", ".#.#.#.", "#.#.#.."),
    SNOW(R.string.weather_snow, "#..#..#", ".#.#.#.", "..###..", "#######", "..###..", ".#.#.#.", "#..#..#"),
    STORM(R.string.weather_storm, "..###..", ".#####.", "#######", "..###..", "..##...", "...#...", "..#...."),
    UNKNOWN(R.string.weather_unknown, "..###..", ".#...#.", ".....#.", "....#..", "...#...", ".......", "...#...");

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
    private val worker = Executors.newSingleThreadExecutor()
    private var refreshing: WeatherCity? = null
    private var failedCity: WeatherCity? = null
    private var retryAfter = 0L
    private val listeners = mutableSetOf<() -> Unit>()

    private fun prefs(context: Context) = context.getSharedPreferences("dot_weather", Context.MODE_PRIVATE)

    fun city(context: Context): WeatherCity? = prefs(context).getString("city", null)?.let { json ->
        val value = JSONObject(json)
        WeatherCity(value.getString("label"), value.getDouble("latitude"), value.getDouble("longitude"))
    }

    fun setCity(context: Context, city: WeatherCity?) {
        val store = prefs(context)
        if (city == city(context)) return
        val editor = store.edit().remove("reading")
        if (city == null) editor.remove("city") else editor.putString("city", JSONObject()
            .put("label", city.label).put("latitude", city.latitude).put("longitude", city.longitude).toString())
        editor.apply()
        failedCity = null
        listeners.toList().forEach { it() }
    }

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    fun isLoading(city: WeatherCity) = refreshing == city || failedCity != city

    fun reading(context: Context, city: WeatherCity, refresh: Boolean): WeatherReading? {
        val store = prefs(context)
        val value = store.getString("reading", null)?.let(::JSONObject)
        val age = value?.let { System.currentTimeMillis() - it.getLong("at") }
        if (refresh && (age == null || age !in 0 until REFRESH_MS) && refreshing == null &&
            (failedCity != city || SystemClock.elapsedRealtime() >= retryAfter)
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
                    if (city == city(app)) {
                        if (result == null) {
                            failedCity = city
                            retryAfter = SystemClock.elapsedRealtime() + RETRY_MS
                        } else {
                            failedCity = null
                            store.edit().putString("reading", result.toString()).apply()
                        }
                    }
                    listeners.toList().forEach { it() }
                }
            }
        }
        return if (value != null && age != null && age in 0 until EXPIRY_MS) {
            WeatherReading(value.getInt("celsius"), WeatherKind.fromCode(value.getInt("code")))
        } else null
    }

    fun search(name: String, language: String, onResult: (Result<List<WeatherCity>>) -> Unit) {
        worker.execute {
            val result = runCatching {
                val hits = request("geocoding-api.open-meteo.com", "/v1/search",
                    mapOf("name" to name, "count" to "8", "language" to language)).optJSONArray("results")
                List(hits?.length() ?: 0) { index ->
                    val hit = checkNotNull(hits).getJSONObject(index)
                    val label = listOf(hit.optString("name"), hit.optString("admin1"), hit.optString("country"))
                        .filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    WeatherCity(label, hit.getDouble("latitude"), hit.getDouble("longitude"))
                }
            }
            BackScreen.mainHandler.post { onResult(result) }
        }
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
