package ro.garda

import android.view.Choreographer
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator

/**
 * Animații proprii, legate de cadrele ecranului: merg și când animațiile de sistem sunt oprite
 * (Opțiuni dezvoltator › scară animator 0 / „Elimină animațiile”). Viteza vine din setările Garda.
 */
class Tween(
    private val durationMs: Long,
    private val interp: Interpolator = EASE,
    private val update: (Float) -> Unit,
    private val end: () -> Unit = {},
) : Choreographer.FrameCallback {
    private var start = -1L
    private var cancelled = false

    fun start(): Tween {
        if (durationMs <= 0L) { update(1f); end(); return this }
        update(0f)
        Choreographer.getInstance().postFrameCallback(this)
        return this
    }

    fun cancel() { cancelled = true; Choreographer.getInstance().removeFrameCallback(this) }

    override fun doFrame(frameTimeNanos: Long) {
        if (cancelled) return
        if (start < 0) start = frameTimeNanos
        val t = ((frameTimeNanos - start) / 1_000_000f / durationMs).coerceIn(0f, 1f)
        update(interp.getInterpolation(t))
        if (t < 1f) Choreographer.getInstance().postFrameCallback(this) else end()
    }

    companion object {
        val EASE: Interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
        val DECEL: Interpolator = PathInterpolator(0f, 0f, 0.2f, 1f)
        val OVERSHOOT: Interpolator = android.view.animation.OvershootInterpolator(1.6f)

        private val running = HashMap<Pair<View, String>, Tween>()

        /** Animează o proprietate a unei vederi (anulează animația anterioară pe aceeași proprietate). */
        fun prop(v: View, name: String, to: Float, ms: Long, interp: Interpolator = EASE, end: () -> Unit = {}) {
            val get: () -> Float; val set: (Float) -> Unit
            when (name) {
                "x" -> { get = { v.translationX }; set = { v.translationX = it } }
                "y" -> { get = { v.translationY }; set = { v.translationY = it } }
                "a" -> { get = { v.alpha }; set = { v.alpha = it } }
                "s" -> { get = { v.scaleX }; set = { v.scaleX = it; v.scaleY = it } }
                else -> error(name)
            }
            val key = v to name
            running.remove(key)?.cancel()
            val from = get()
            running[key] = Tween(ms, interp, { set(from + (to - from) * it) }, { running.remove(key); end() }).start()
        }
    }
}
