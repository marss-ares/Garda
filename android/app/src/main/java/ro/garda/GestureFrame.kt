package ro.garda

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/** Rădăcina launcher-ului: recunoaște glisarea orizontală (dreapta = setări rapide, stânga = închide). */
class GestureFrame(ctx: Context) : FrameLayout(ctx) {
    var onSwipeRight: (() -> Unit)? = null
    var onSwipeLeft: (() -> Unit)? = null
    /** Tragere în jos (modul pentru ecran stricat sus): dacă e voie acum, distanța în timp real și la final. */
    var canPull: (() -> Boolean)? = null
    var onPull: ((Float) -> Unit)? = null
    var onPullEnd: ((Float) -> Unit)? = null
    private var pulling = false

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val edge = (100 * resources.displayMetrics.density)
    private var x0 = 0f
    private var y0 = 0f
    private var tracking = false
    private var fired = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; fired = false; pulling = false
                // marginea din dreapta e a barei de litere
                tracking = x0 < width - edge
            }
            MotionEvent.ACTION_MOVE -> if (tracking && !fired) {
                val dx = e.x - x0
                val dy = e.y - y0
                if (dy > slop * 3 && dy > abs(dx) * 1.4f && canPull?.invoke() == true) {
                    pulling = true; fired = true
                    y0 = e.y
                    return true
                }
                if (abs(dx) > slop * 4 && abs(dx) > abs(dy) * 1.6f) {
                    fired = true
                    if (dx > 0) onSwipeRight?.invoke() else onSwipeLeft?.invoke()
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pulling) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> onPull?.invoke((e.y - y0).coerceAtLeast(0f))
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pulling = false; onPullEnd?.invoke((e.y - y0).coerceAtLeast(0f)) }
            }
        }
        return fired
    }
}
