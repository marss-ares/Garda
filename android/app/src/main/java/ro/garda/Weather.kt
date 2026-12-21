package ro.garda

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Vremea de la Open-Meteo (gratuit, fără cont și fără cheie). Orașul îl alegi în setări;
 * nu cerem permisiunea de localizare.
 */
object Weather {
    class Now(val temp: Int, val min: Int, val max: Int, val code: Int, val city: String, val time: Long)

    @Volatile var now: Now? = null
        private set
    private var loading = false
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun city(ctx: Context) = prefs(ctx).getString("weatherCity", "")!!

    /** Reîmprospătează cel mult o dată la 30 de minute (sau forțat). */
    fun refresh(ctx: Context, force: Boolean = false, done: () -> Unit) {
        val p = prefs(ctx)
        val city = p.getString("weatherCity", "")!!
        if (city.isBlank() || loading) return
        val n = now
        if (!force && n != null && n.city == city && System.currentTimeMillis() - n.time < 30 * 60_000) return
        loading = true
        Thread {
            val r = runCatching {
                var lat = p.getFloat("weatherLat", Float.NaN)
                var lon = p.getFloat("weatherLon", Float.NaN)
                var name = p.getString("weatherName", city)!!
                if (lat.isNaN() || p.getString("weatherGeoFor", "") != city) {
                    val g = get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=ro&name=" + URLEncoder.encode(city, "UTF-8"))
                    val res = g.optJSONArray("results")?.optJSONObject(0) ?: error("Orașul „$city” nu a fost găsit")
                    lat = res.getDouble("latitude").toFloat(); lon = res.getDouble("longitude").toFloat()
                    name = res.optString("name", city)
                    p.edit().putFloat("weatherLat", lat).putFloat("weatherLon", lon).putString("weatherName", name).putString("weatherGeoFor", city).apply()
                }
                val w = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1")
                val cur = w.getJSONObject("current")
                val d = w.getJSONObject("daily")
                Now(
                    Math.round(cur.getDouble("temperature_2m")).toInt(),
                    Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)).toInt(),
                    Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)).toInt(),
                    cur.getInt("weather_code"), name, System.currentTimeMillis()
                )
            }
            main.post {
                loading = false
                r.onSuccess { now = it }
                done()
            }
        }.start()
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        return c.inputStream.use { JSONObject(it.readBytes().decodeToString()) }
    }

    /** Codurile WMO -> text în română + iconiță Lucide. */
    fun describe(code: Int): Pair<String, Int> = when (code) {
        0 -> "Senin" to R.drawable.lc_sun
        1, 2 -> "Parțial noros" to R.drawable.lc_cloud_sun
        3 -> "Înnorat" to R.drawable.lc_cloud
        45, 48 -> "Ceață" to R.drawable.lc_cloud_fog
        51, 53, 55, 56, 57 -> "Burniță" to R.drawable.lc_cloud_drizzle
        61, 63, 65, 66, 67, 80, 81, 82 -> "Ploaie" to R.drawable.lc_cloud_rain
        71, 73, 75, 77, 85, 86 -> "Ninsoare" to R.drawable.lc_cloud_snow
        95, 96, 99 -> "Furtună" to R.drawable.lc_cloud_lightning
        else -> "—" to R.drawable.lc_cloud
    }
}

/** Numărătoare inversă: titlu + data țintă. */
object Countdowns {
    class Item(val title: String, val at: Long)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Item> = prefs(ctx).getString("countdowns", "")!!.split('\n').mapNotNull { line ->
        val i = line.lastIndexOf('|')
        if (i <= 0) null else line.substring(i + 1).toLongOrNull()?.let { Item(line.substring(0, i), it) }
    }

    private fun save(ctx: Context, l: List<Item>) =
        prefs(ctx).edit().putString("countdowns", l.joinToString("\n") { it.title.replace("|", "/").replace("\n", " ") + "|" + it.at }).apply()

    fun add(ctx: Context, title: String, at: Long) = save(ctx, all(ctx) + Item(title, at))
    fun remove(ctx: Context, index: Int) = save(ctx, all(ctx).filterIndexed { i, _ -> i != index })

    /** „3 zile 4 ore”, „5 ore 10 min”, „a trecut”. */
    fun left(at: Long): String {
        val ms = at - System.currentTimeMillis()
        if (ms <= 0) return "a sosit"
        val m = ms / 60_000
        val d = m / (60 * 24); val h = (m / 60) % 24; val mm = m % 60
        return when {
            d > 0 -> "$d ${if (d == 1L) "zi" else "zile"} $h h"
            h > 0 -> "$h h $mm min"
            else -> "$mm min"
        }
    }
}
