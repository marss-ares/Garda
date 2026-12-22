package ro.garda

import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView

/**
 * ScrollView pentru ecranul cu partea de sus stricată: când ești sus de tot și tragi în jos,
 * tot conținutul coboară după deget (sus rămâne gol). Rămâne jos până tragi înapoi în sus
 * sau, dacă e ales „revine când ridici degetul”, urcă singur.
 */
class PullScrollView(ctx: Context) : ScrollView(ctx) {
    private var y0 = 0f
    private var base = 0f
    private var pulling = false
    private val enabled get() = HomeStyle(context).reach
    private val snap get() = HomeStyle(context).reachSnap

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (enabled) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; base = getChildAt(0)?.translationY ?: 0f; pulling = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - y0
                    // în jos de sus de tot, sau în sus cât e coborât
                    if ((scrollY == 0 && dy > 24) || (base > 0 && dy < -24)) { pulling = true; return true }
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
                if (snap || child.translationY < 60 * resources.displayMetrics.density) child.animate().translationY(0f).setDuration(200).start()
            }
        }
        return true
    }
}
