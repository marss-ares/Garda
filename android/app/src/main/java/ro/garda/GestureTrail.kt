package ro.garda

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Urma degetului cât desenezi un gest; la recunoaștere arată pentru o clipă forma ideală
 * (cerc perfect etc.) în verde, cu numele acțiunii, apoi se stinge.
 */
class GestureTrail(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 5 * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xCCFFFFFF.toInt()
    }
    private val idealPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 7 * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFF2BD68F.toInt()
        setShadowLayer(14 * d, 0f, 0f, 0xAA13885B.toInt())
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 18 * d; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private var ideal: Path? = null
    private var idealText = ""
    private var textX = 0f; private var textY = 0f
    private var anim: ValueAnimator? = null

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // pentru umbra (strălucirea) formei

    fun draw(points: List<Gestures.P>) {
        anim?.cancel(); ideal = null; alpha = 1f; scaleX = 1f; scaleY = 1f
        path.reset()
        points.firstOrNull()?.let { path.moveTo(it.x, it.y) }
        for (p in points.drop(1)) path.lineTo(p.x, p.y)
        visibility = VISIBLE
        invalidate()
    }

    /** Recunoscut: forma ideală peste desen, apoi dispare (durata după viteza animațiilor). */
    fun showIdeal(points: List<Gestures.P>, text: String, durationMs: Long, done: () -> Unit) {
        path.reset()
        ideal = Path().apply {
            points.firstOrNull()?.let { moveTo(it.x, it.y) }
            for (p in points.drop(1)) lineTo(p.x, p.y)
        }
        idealText = text
        textX = points.map { it.x }.average().toFloat()
        textY = points.maxOf { it.y } + 34 * d
        invalidate()
        if (durationMs <= 0L) { hide(); done(); return }
        pivotX = textX; pivotY = points.map { it.y }.average().toFloat()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            addUpdateListener {
                val t = it.animatedValue as Float
                val s = 0.92f + 0.12f * t
                scaleX = s; scaleY = s
                alpha = if (t < 0.6f) 1f else 1f - (t - 0.6f) / 0.4f
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { hide() }
            })
            start()
        }
        // acțiunea pornește pe la jumătatea animației, ca forma să se vadă
        postDelayed(done, durationMs / 2)
    }

    /** Nerecunoscut: urma se stinge repede. */
    fun fail() {
        animate().alpha(0f).setDuration(220).withEndAction { hide() }.start()
    }

    fun hide() {
        anim?.cancel()
        visibility = GONE; alpha = 1f; scaleX = 1f; scaleY = 1f
        path.reset(); ideal = null
    }

    override fun onDraw(c: Canvas) {
        c.drawPath(path, trail)
        ideal?.let {
            c.drawPath(it, idealPaint)
            c.drawText(idealText, textX, textY, label)
        }
    }
}
