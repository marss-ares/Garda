package ro.garda

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView

/**
 * ScrollView pentru ecranul cu partea de sus stricată: sus de tot, tragi în jos și tot conținutul
 * coboară după deget (sus rămâne gol); tragi în sus și urcă. În timpul tragerii pagina e mutată ca
 * imagine (strat grafic), deci rămâne fluidă și cu multe elemente.
 */
class PullScrollView(ctx: Context) : ScrollView(ctx) {
    private var y0 = 0f
    private var base = 0f
    private var pulling = false
    private var enabled = false
    private var snap = false
    private val d = resources.displayMetrics.density

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // setările se citesc o dată pe atingere, nu la fiecare mișcare
                val st = HomeStyle(context); enabled = st.reach; snap = st.reachSnap
                y0 = e.rawY; base = getChildAt(0)?.translationY ?: 0f; pulling = false
            }
            MotionEvent.ACTION_MOVE -> if (enabled) {
                val dy = e.rawY - y0
                if ((scrollY == 0 && dy > 20 * d) || (base > 0 && dy < -20 * d)) {
                    pulling = true
                    y0 = e.rawY
                    getChildAt(0)?.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!pulling) return super.onTouchEvent(e)
        val child = getChildAt(0) ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> child.translationY = (base + e.rawY - y0).coerceIn(0f, height * 0.8f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pulling = false
                val back = snap || child.translationY < 60 * d
                val to = if (back) 0f else child.translationY
                if (to == child.translationY) child.setLayerType(View.LAYER_TYPE_NONE, null)
                else Tween.prop(child, "y", to, HomeStyle(context).dur(150), Tween.DECEL) { child.setLayerType(View.LAYER_TYPE_NONE, null) }
            }
        }
        return true
    }
}
