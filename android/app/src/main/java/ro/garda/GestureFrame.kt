package ro.garda

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Rădăcina launcher-ului: tragere orizontală care urmează degetul (setări rapide, deschis/închis),
 * tragere în jos (ecran stricat sus) și gesturi desenate.
 */
class GestureFrame(ctx: Context) : FrameLayout(ctx) {
    /** Tragere orizontală: e voie pentru deplasarea dx? distanța în timp real; la final dx și viteza (px/s). */
    var canHDrag: ((Float) -> Boolean)? = null
    var onHDrag: ((Float) -> Unit)? = null
    var onHDragEnd: ((Float, Float) -> Unit)? = null
    /** Marginea din dreapta (bara de litere) nu e folosită acum (ex. setări rapide deschise). */
    var edgeFree: (() -> Boolean)? = null

    /** Tragere în jos (modul pentru ecran stricat sus). */
    var canPull: (() -> Boolean)? = null
    var onPull: ((Float) -> Unit)? = null
    var canPullUp: (() -> Boolean)? = null
    var onPullStart: (() -> Unit)? = null
    var onPullEnd: ((Float) -> Unit)? = null
    /** Tragerea în jos s-a transformat în desen (ex. bifa): ecranul revine. */
    var onPullCancel: (() -> Unit)? = null

    /** Gest desenat: e voie acum? traseul în timp real și la final (coordonate în vedere). */
    var canDraw: ((Float, Float) -> Boolean)? = null
    var onStroke: ((List<Gestures.P>) -> Unit)? = null
    var onStrokeEnd: ((List<Gestures.P>) -> Unit)? = null

    private enum class Mode { NONE, PULL, DRAW, HDRAG }
    private var mode = Mode.NONE
    private val pts = ArrayList<Gestures.P>()
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val d = resources.displayMetrics.density
    private val edge = 100 * d
    private var x0 = 0f
    private var y0 = 0f
    private var tracking = false
    private var vt: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; mode = Mode.NONE
                pts.clear(); pts += Gestures.P(e.x, e.y)
                // marginea din dreapta e a barei de litere
                tracking = x0 < width - edge || edgeFree?.invoke() == true
            }
            MotionEvent.ACTION_MOVE -> if (tracking && mode == Mode.NONE) {
                pts += Gestures.P(e.x, e.y)
                val dx = e.x - x0
                val dy = e.y - y0
                // tragere în jos/sus: doar aproape verticală (o bifă începe pe diagonală și rămâne desen)
                val steep = abs(dy) > slop * 4 && abs(dy) > abs(dx) * 2.5f
                if (steep && ((dy > 0 && canPull?.invoke() == true) || (dy < 0 && canPullUp?.invoke() == true))) {
                    mode = Mode.PULL; y0 = e.y
                    onPullStart?.invoke()
                    return true
                }
                if (hypot(dx, dy) > slop * 3 && canDraw?.invoke(dx, dy) == true) {
                    mode = Mode.DRAW
                    onStroke?.invoke(pts.toList())
                    return true
                }
                if (abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.6f && canHDrag?.invoke(dx) == true) {
                    mode = Mode.HDRAG; x0 = e.x
                    return true
                }
            }
        }
        return false
    }

    private fun track(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { vt?.recycle(); vt = VelocityTracker.obtain() }
        vt?.addMovement(e)
    }

    private fun velocityX(): Float { vt?.computeCurrentVelocity(1000); return vt?.xVelocity ?: 0f }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        track(e)
        val up = e.actionMasked == MotionEvent.ACTION_UP
        val end = up || e.actionMasked == MotionEvent.ACTION_CANCEL
        when (mode) {
            Mode.DRAW -> {
                pts += Gestures.P(e.x, e.y)
                val dx = e.x - pts[0].x; val dy = e.y - pts[0].y
                if (!end) {
                    // o linie lungă, dreaptă, orizontală = tragerea setărilor rapide (panoul urmează degetul)
                    if (abs(dx) > width * 0.28f && abs(dx) > abs(dy) * 2.2f && Gestures.straightness(pts) > 0.92f && canHDrag?.invoke(dx) == true) {
                        onStrokeEnd?.invoke(emptyList())
                        mode = Mode.HDRAG; x0 = pts[0].x
                        onHDrag?.invoke(dx)
                    } else onStroke?.invoke(pts.toList())
                } else {
                    mode = Mode.NONE
                    onStrokeEnd?.invoke(if (up) pts.toList() else emptyList())
                }
            }
            Mode.HDRAG -> {
                val dx = e.x - x0
                if (!end) onHDrag?.invoke(dx) else { mode = Mode.NONE; onHDragEnd?.invoke(dx, if (up) velocityX() else 0f) }
            }
            Mode.PULL -> {
                pts += Gestures.P(e.x, e.y)
                if (!end && abs(e.x - pts[0].x) > 48 * d && canDraw?.invoke(e.x - pts[0].x, e.y - pts[0].y) == true) {
                    // s-a dus mult într-o parte: nu e tragere, e desen (bifa)
                    onPullCancel?.invoke()
                    mode = Mode.DRAW
                    onStroke?.invoke(pts.toList())
                } else if (!end) onPull?.invoke(e.y - y0)
                else { mode = Mode.NONE; onPullEnd?.invoke(e.y - y0) }
            }
            Mode.NONE -> return false
        }
        return true
    }
}
