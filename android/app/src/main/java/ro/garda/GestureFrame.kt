package ro.garda

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot

/** Rădăcina launcher-ului: recunoaște glisarea orizontală (dreapta = setări rapide, stânga = închide). */
class GestureFrame(ctx: Context) : FrameLayout(ctx) {
    var onSwipeRight: (() -> Unit)? = null
    var onSwipeLeft: (() -> Unit)? = null
    /** Tragere în jos (modul pentru ecran stricat sus): dacă e voie acum, distanța în timp real și la final. */
    var canPull: (() -> Boolean)? = null
    var onPull: ((Float) -> Unit)? = null
    /** E coborât acum? (atunci tragerea în sus îl urcă) */
    var canPullUp: (() -> Boolean)? = null
    var onPullStart: (() -> Unit)? = null
    var onPullEnd: ((Float) -> Unit)? = null
    private var pulling = false

    /** Gest desenat: e voie acum? traseul în timp real și la final (coordonate în vedere). */
    var canDraw: ((Float, Float) -> Boolean)? = null
    var onStroke: ((List<Gestures.P>) -> Unit)? = null
    var onStrokeEnd: ((List<Gestures.P>) -> Unit)? = null
    private var drawing = false
    private val pts = ArrayList<Gestures.P>()

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val edge = (100 * resources.displayMetrics.density)
    private var x0 = 0f
    private var y0 = 0f
    private var tracking = false
    private var fired = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; fired = false; pulling = false; drawing = false
                pts.clear(); pts += Gestures.P(e.x, e.y)
                // marginea din dreapta e a barei de litere
                tracking = x0 < width - edge
            }
            MotionEvent.ACTION_MOVE -> if (tracking && !fired) {
                pts += Gestures.P(e.x, e.y)
                val dx = e.x - x0
                val dy = e.y - y0
                val steep = abs(dy) > slop * 3 && abs(dy) > abs(dx) * 1.4f
                if (steep && ((dy > 0 && canPull?.invoke() == true) || (dy < 0 && canPullUp?.invoke() == true))) {
                    pulling = true; fired = true
                    y0 = e.y
                    onPullStart?.invoke()
                    return true
                }
                val steepDown = dy > 0 && dy > abs(dx) * 1.4f && canPull?.invoke() == true
                if (!steepDown && hypot(dx, dy) > slop * 3 && canDraw?.invoke(dx, dy) == true) {
                    // desen (sau glisare): hotărâm la ridicarea degetului
                    drawing = true; fired = true
                    onStroke?.invoke(pts.toList())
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
        if (drawing) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { pts += Gestures.P(e.x, e.y); onStroke?.invoke(pts.toList()) }
                MotionEvent.ACTION_UP -> {
                    drawing = false
                    pts += Gestures.P(e.x, e.y)
                    val dx = e.x - x0; val dy = e.y - y0
                    // linie dreaptă orizontală = glisarea obișnuită
                    if (Gestures.straightness(pts) > 0.88f && abs(dx) > slop * 4 && abs(dx) > abs(dy) * 1.6f) {
                        onStrokeEnd?.invoke(emptyList())
                        if (dx > 0) onSwipeRight?.invoke() else onSwipeLeft?.invoke()
                    } else onStrokeEnd?.invoke(pts.toList())
                }
                MotionEvent.ACTION_CANCEL -> { drawing = false; onStrokeEnd?.invoke(emptyList()) }
            }
            return true
        }
        if (pulling) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> onPull?.invoke(e.y - y0)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pulling = false; onPullEnd?.invoke(e.y - y0) }
            }
        }
        return fired
    }
}
