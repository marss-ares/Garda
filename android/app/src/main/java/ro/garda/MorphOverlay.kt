package ro.garda

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.PathInterpolator

/**
 * Animația butonului de acțiune: o formă (dreptunghi rotunjit sau cerc) care pornește din buton
 * și trece prin mai multe cadre până umple ecranul. Merge și înapoi (la întoarcere în Garda).
 */
class MorphOverlay(ctx: Context) : View(ctx) {
    class Frame(val rect: RectF, val radius: Float)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1C20.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = resources.displayMetrics.density; color = 0x33FFFFFF }
    private var cur = Frame(RectF(), 0f)
    private var icon: Drawable? = null
    private var iconAlpha = 1f
    private var anim: ValueAnimator? = null

    /** Ultimele cadre jucate, ca să le putem juca înapoi. */
    var last: List<Frame> = emptyList()
        private set

    fun setColor(c: Int) { paint.color = c }

    override fun onDraw(c: Canvas) {
        if (cur.rect.isEmpty) return
        c.drawRoundRect(cur.rect, cur.radius, cur.radius, paint)
        c.drawRoundRect(cur.rect, cur.radius, cur.radius, border)
        icon?.let { d ->
            val s = (40 * resources.displayMetrics.density).toInt()
            val cx = cur.rect.centerX().toInt(); val cy = cur.rect.centerY().toInt()
            d.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
            d.alpha = (255 * iconAlpha).toInt()
            d.draw(c)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Joacă cadrele în ordine; [each] = durata fiecărui pas. */
    fun play(frames: List<Frame>, each: Long, icon: Drawable?, end: () -> Unit) {
        anim?.cancel()
        last = frames
        this.icon = icon?.mutate()
        visibility = VISIBLE
        if (each <= 0L || frames.size < 2) {
            cur = frames.last(); invalidate(); end(); return
        }
        val steps = frames.size - 1
        anim = ValueAnimator.ofFloat(0f, steps.toFloat()).apply {
            duration = each * steps
            interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            addUpdateListener {
                val v = it.animatedValue as Float
                val i = v.toInt().coerceAtMost(steps - 1)
                val t = v - i
                val a = frames[i]; val b = frames[i + 1]
                cur = Frame(
                    RectF(lerp(a.rect.left, b.rect.left, t), lerp(a.rect.top, b.rect.top, t), lerp(a.rect.right, b.rect.right, t), lerp(a.rect.bottom, b.rect.bottom, t)),
                    lerp(a.radius, b.radius, t)
                )
                // iconița acțiunii se vede la început și dispare când forma umple ecranul
                iconAlpha = (1f - v / steps).coerceIn(0f, 1f)
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = end()
            })
            start()
        }
    }

    fun hide() {
        anim?.cancel()
        visibility = GONE
        cur = Frame(RectF(), 0f)
    }
}
