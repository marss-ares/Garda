package ro.garda

import android.content.Context
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Gesturile desenate pe ecranul principal (cerc, triunghi, pătrat, bifă, zigzag, săgeată).
 * Recunoaștere de tip „$1 unistroke”: traseul e reeșantionat, adus la aceeași mărime și comparat
 * cu formele ideale. Orientarea contează (^ nu e V), punctul de start și sensul nu (la formele închise).
 */
object Gestures {
    class P(val x: Float, val y: Float)

    class Shape(val id: String, val label: String, val glyph: String, val ideal: List<P>, val closed: Boolean)

    private fun circle(): List<P> = (0..64).map { i -> val a = 2 * PI * i / 64 - PI / 2; P((0.5 + 0.5 * cos(a)).toFloat(), (0.5 + 0.5 * sin(a)).toFloat()) }
    private fun poly(vararg xy: Float): List<P> = xy.toList().chunked(2).map { P(it[0], it[1]) }

    val shapes = listOf(
        Shape("circle", "Circle", "◯", circle(), true),
        Shape("triangle", "Triangle", "△", poly(0.5f, 0f, 1f, 0.9f, 0f, 0.9f, 0.5f, 0f), true),
        Shape("square", "Square", "□", poly(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f, 0f, 0f), true),
        Shape("check", "Check mark", "✓", poly(0f, 0.55f, 0.35f, 1f, 1f, 0f), false),
        Shape("zigzag", "Zigzag (Z)", "Z", poly(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), false),
        Shape("caret", "Arrow up (^)", "^", poly(0f, 1f, 0.5f, 0f, 1f, 1f), false),
    )

    private const val N = 64
    private const val SIZE = 250f

    // ---------------- prelucrarea traseului

    private fun pathLength(p: List<P>) = p.zipWithNext().sumOf { (a, b) -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) }.toFloat()

    private fun resample(pts: List<P>, n: Int = N): List<P> {
        if (pts.size < 2) return List(n) { pts.firstOrNull() ?: P(0f, 0f) }
        val interval = pathLength(pts) / (n - 1)
        if (interval <= 0f) return List(n) { pts[0] }
        val src = pts.toMutableList()
        val out = mutableListOf(src[0])
        var acc = 0f
        var i = 1
        while (i < src.size) {
            val a = src[i - 1]; val b = src[i]
            val d = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
            if (acc + d >= interval && d > 0f) {
                val t = (interval - acc) / d
                val q = P(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y))
                out += q
                src.add(i, q)
                acc = 0f
            } else acc += d
            i++
        }
        while (out.size < n) out += src.last()
        return out.take(n)
    }

    private fun normalize(pts: List<P>): List<P> {
        val r = resample(pts)
        val minX = r.minOf { it.x }; val maxX = r.maxOf { it.x }
        val minY = r.minOf { it.y }; val maxY = r.maxOf { it.y }
        // păstrăm proporțiile (scalare uniformă), ca o linie să nu devină pătrat
        val s = maxOf(maxX - minX, maxY - minY).coerceAtLeast(1e-3f)
        val scaled = r.map { P((it.x - minX) / s * SIZE, (it.y - minY) / s * SIZE) }
        val cx = scaled.sumOf { it.x.toDouble() }.toFloat() / scaled.size
        val cy = scaled.sumOf { it.y.toDouble() }.toFloat() / scaled.size
        return scaled.map { P(it.x - cx, it.y - cy) }
    }

    private fun distance(a: List<P>, b: List<P>): Float =
        a.indices.sumOf { i -> hypot((a[i].x - b[i].x).toDouble(), (a[i].y - b[i].y).toDouble()) }.toFloat() / a.size

    /** Variante ale formei ideale: ambele sensuri; la formele închise, puncte de start diferite. */
    private val templates: List<Pair<Shape, List<P>>> by lazy {
        shapes.flatMap { sh ->
            val base = resample(sh.ideal)
            val variants = mutableListOf<List<P>>()
            val dirs = listOf(base, base.reversed())
            for (d in dirs) {
                if (sh.closed) {
                    val ring = d.dropLast(1)
                    for (k in 0 until 16) { val off = k * ring.size / 16; variants += (ring.drop(off) + ring.take(off) + ring[off]) }
                } else variants += d
            }
            variants.map { sh to normalize(it) }
        }
    }

    /** Linie aproape dreaptă? (atunci e o glisare, nu un desen) */
    fun straightness(pts: List<P>): Float {
        if (pts.size < 2) return 1f
        val chord = hypot((pts.last().x - pts.first().x).toDouble(), (pts.last().y - pts.first().y).toDouble()).toFloat()
        val len = pathLength(pts)
        return if (len <= 0f) 1f else chord / len
    }

    class Match(val shape: Shape, val score: Float)

    /** Cea mai potrivită formă, sau null dacă desenul nu seamănă destul cu niciuna. */
    fun recognize(pts: List<P>): Match? {
        if (pts.size < 8) return null
        val n = normalize(pts)
        var best: Shape? = null
        var bestD = Float.MAX_VALUE
        for ((sh, t) in templates) {
            val d = distance(n, t)
            if (d < bestD) { bestD = d; best = sh }
        }
        val half = 0.5f * sqrt(2f * SIZE * SIZE)
        val score = 1f - bestD / half
        return if (best != null && score >= 0.82f) Match(best, score) else null
    }

    /** Forma ideală potrivită peste chenarul desenului (cercul rămâne cerc). */
    fun idealIn(shape: Shape, minX: Float, minY: Float, maxX: Float, maxY: Float): List<P> {
        var w = maxX - minX; var h = maxY - minY
        var x0 = minX; var y0 = minY
        if (shape.id == "circle" || shape.id == "square") {
            val s = maxOf(w, h); x0 -= (s - w) / 2; y0 -= (s - h) / 2; w = s; h = s
        }
        return shape.ideal.map { P(x0 + it.x * w, y0 + it.y * h) }
    }

    // ---------------- ce face fiecare formă (setări)

    private val defaults = mapOf("circle" to "rotate")

    fun enabled(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getBoolean("gestures", true)

    fun action(ctx: Context, shape: String): String =
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("gest_$shape", defaults[shape] ?: "none")!!

    fun setAction(ctx: Context, shape: String, action: String) =
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("gest_$shape", action).apply()

    @Suppress("unused")
    private fun angle(a: P, b: P) = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
}
