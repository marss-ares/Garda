package ro.garda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Recunoașterea formelor desenate, cu desene „de mână” (tremurate, alt start, alt sens). */
class GesturesTest {
    private val rnd = Random(7)
    private fun jitter(v: Float, a: Float = 6f) = v + (rnd.nextFloat() - 0.5f) * a

    private fun circle(cx: Float, cy: Float, r: Float, start: Double, ccw: Boolean, ry: Float = r): List<Gestures.P> =
        (0..60).map { i ->
            val a = start + (if (ccw) -1 else 1) * 2 * Math.PI * i / 60
            Gestures.P(jitter(cx + r * cos(a).toFloat()), jitter(cy + ry * sin(a).toFloat()))
        }

    private fun line(vararg xy: Float): List<Gestures.P> {
        val pts = xy.toList().chunked(2).map { Gestures.P(it[0], it[1]) }
        return pts.zipWithNext().flatMap { (a, b) -> (0 until 15).map { t -> Gestures.P(jitter(a.x + (b.x - a.x) * t / 15f), jitter(a.y + (b.y - a.y) * t / 15f)) } } + pts.last()
    }

    @Test fun circles() {
        assertEquals("circle", Gestures.recognize(circle(300f, 600f, 120f, 0.0, false))?.shape?.id)
        assertEquals("circle", Gestures.recognize(circle(200f, 900f, 90f, 2.0, true))?.shape?.id)
        // oval și mic, desenat jos
        assertEquals("circle", Gestures.recognize(circle(400f, 1500f, 80f, 4.0, false, 60f))?.shape?.id)
    }

    @Test fun otherShapes() {
        assertEquals("triangle", Gestures.recognize(line(300f, 400f, 450f, 650f, 150f, 650f, 300f, 400f))?.shape?.id)
        assertEquals("square", Gestures.recognize(line(100f, 100f, 400f, 100f, 400f, 400f, 100f, 400f, 100f, 100f))?.shape?.id)
        assertEquals("check", Gestures.recognize(line(100f, 300f, 200f, 420f, 400f, 120f))?.shape?.id)
        assertEquals("zigzag", Gestures.recognize(line(100f, 100f, 400f, 100f, 100f, 400f, 400f, 400f))?.shape?.id)
        assertEquals("caret", Gestures.recognize(line(100f, 400f, 250f, 100f, 400f, 400f))?.shape?.id)
    }

    @Test fun scribbleIsRejected() {
        val r = Random(3)
        val scribble = (0..60).map { Gestures.P(r.nextFloat() * 400, r.nextFloat() * 400) }
        assertNull(Gestures.recognize(scribble))
    }

    @Test fun straightLineIsSwipe() {
        assertTrue(Gestures.straightness(line(100f, 500f, 700f, 520f)) > 0.88f)
    }
}
