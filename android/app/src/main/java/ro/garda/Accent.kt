package ro.garda

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Color
import android.os.Build

/**
 * Culoarea de accent a Garda: luată din imaginea de fundal (dacă e pornit în setări), altfel verdele Garda.
 * Ajustată ca textul alb să se citească bine pe ea.
 */
object Accent {
    const val GARDA = 0xFF13885B.toInt()
    private var cacheId = Int.MIN_VALUE
    private var cache = GARDA

    fun enabled(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getBoolean("wallColors", true)

    fun c(ctx: Context): Int {
        if (!enabled(ctx) || Build.VERSION.SDK_INT < 27) return GARDA
        val wm = WallpaperManager.getInstance(ctx)
        val id = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        if (id == cacheId && id != -1) return cache
        val col = runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        // culoarea cea mai colorată dintre cele trei principale
        val cands = listOfNotNull(col?.primaryColor, col?.secondaryColor, col?.tertiaryColor).map { it.toArgb() }
        val best = cands.maxByOrNull { hsl(it)[1] * (1 - kotlin.math.abs(hsl(it)[2] - 0.5f)) }
        cache = best?.let { tame(it) } ?: GARDA
        cacheId = id
        return cache
    }

    fun reset() { cacheId = Int.MIN_VALUE }

    private fun hsl(c: Int): FloatArray = FloatArray(3).also { androidx_hsl(c, it) }

    /** Luminozitate potrivită pentru text alb; fundal gri rămâne gri (elegant), dar nu prea închis. */
    private fun tame(c: Int): Int {
        val h = hsl(c)
        h[2] = h[2].coerceIn(0.30f, 0.42f)
        h[1] = if (h[1] < 0.12f) h[1] else h[1].coerceIn(0.35f, 0.75f)
        return fromHsl(h)
    }

    private fun androidx_hsl(c: Int, out: FloatArray) {
        val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val l = (max + min) / 2
        var h = 0f; var s = 0f
        if (max != min) {
            val d = max - min
            s = if (l > 0.5f) d / (2 - max - min) else d / (max + min)
            h = when (max) { r -> ((g - b) / d + (if (g < b) 6 else 0)); g -> ((b - r) / d + 2); else -> ((r - g) / d + 4) } * 60f
        }
        out[0] = h; out[1] = s; out[2] = l
    }

    private fun fromHsl(h: FloatArray): Int {
        val (hh, s, l) = Triple(h[0] / 360f, h[1], h[2])
        if (s == 0f) { val v = (l * 255).toInt(); return Color.rgb(v, v, v) }
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun f(t0: Float): Int { var t = t0; if (t < 0) t += 1; if (t > 1) t -= 1
            val v = when { t < 1f / 6 -> p + (q - p) * 6 * t; t < 0.5f -> q; t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6; else -> p }
            return (v * 255).toInt().coerceIn(0, 255) }
        return Color.rgb(f(hh + 1f / 3), f(hh), f(hh - 1f / 3))
    }
}
