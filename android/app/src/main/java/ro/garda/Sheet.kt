package ro.garda

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Foaie care urcă de jos (toate meniurile Garda): totul stă în partea de jos a ecranului, unde
 * ajunge degetul — și unde ecranul funcționează. Rânduri mari, rotunjite, cu iconiță în cerc.
 * Se închide atingând deasupra, cu Înapoi sau trăgând-o în jos.
 */
class Sheet(private val a: Activity) {
    private val d = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val dlg = Dialog(a, android.R.style.Theme_Translucent_NoTitleBar)
    private val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(18)) }
    private var group: LinearLayout? = null
    private lateinit var sheet: View
    private var closing = false
    var onDismiss: (() -> Unit)? = null
    /** Foaia are un câmp de text: tastatura apare, iar foaia urcă deasupra ei. */
    var keyboard = false

    companion object {
        const val BG = 0xFF161719.toInt()
        const val ROW = 0xFF26272C.toInt()
        const val CIRCLE = 0xFF3A3B41.toInt()
    }

    init {
        // mânerul de sus
        col.addView(View(a).apply { background = GradientDrawable().apply { setColor(0x40FFFFFF); cornerRadius = 3 * d } },
            LinearLayout.LayoutParams(dp(40), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) })
    }

    fun title(t: String, sub: String? = null): Sheet {
        col.addView(TextView(a).apply {
            text = t; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(6), 0, 0, if (sub == null) dp(12) else dp(2))
        })
        if (sub != null) col.addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(0x99FFFFFF.toInt()); setPadding(dp(6), 0, 0, dp(12)) })
        return this
    }

    fun view(v: View, lp: LinearLayout.LayoutParams = LinearLayout.LayoutParams(-1, -2)): Sheet { target().addView(v, lp); return this }

    /** Următoarele rânduri merg într-un grup nou (cu spațiu deasupra). */
    fun gap(): Sheet { group = null; col.addView(View(a), LinearLayout.LayoutParams(1, dp(10))); return this }

    private fun target(): LinearLayout = group ?: col

    private fun rowBase(click: (() -> Unit)?): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPadding(dp(12), dp(8), dp(14), dp(8))
        background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), GradientDrawable().apply { setColor(ROW); cornerRadius = 18 * d }, null)
        if (click != null) setOnClickListener { click() }
    }

    private fun addRow(r: View) {
        col.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }

    private fun iconView(icon: Int, drawable: Drawable?, tint: Int?): View = ImageView(a).apply {
        if (drawable != null) setImageDrawable(drawable) else {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(tint ?: Color.WHITE)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(CIRCLE) }
        }
    }

    private fun texts(r: LinearLayout, label: String, sub: String?, color: Int) {
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0) }
        t.addView(TextView(a).apply { text = label; textSize = 16f; setTextColor(color) })
        if (sub != null) t.addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(0x99FFFFFF.toInt()) })
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
    }

    /** Un rând: atingerea închide foaia (dacă nu [keep]) și rulează [f]. */
    fun item(icon: Int, label: String, sub: String? = null, danger: Boolean = false, drawable: Drawable? = null,
             selected: Boolean = false, keep: Boolean = false, chevron: Boolean = false, f: () -> Unit): Sheet {
        val color = if (danger) 0xFFFF7A7A.toInt() else Color.WHITE
        val r = rowBase { if (keep) f() else dismiss(f) }
        r.addView(iconView(icon, drawable, if (danger) color else null), LinearLayout.LayoutParams(dp(38), dp(38)))
        texts(r, label, sub, color)
        if (selected) r.addView(ImageView(a).apply { setImageResource(R.drawable.lc_check); imageTintList = ColorStateList.valueOf(0xFF34C759.toInt()) },
            LinearLayout.LayoutParams(dp(20), dp(20)))
        else if (chevron) r.addView(ImageView(a).apply { setImageResource(R.drawable.lc_chevron_right); imageTintList = ColorStateList.valueOf(0x80FFFFFF.toInt()) },
            LinearLayout.LayoutParams(dp(20), dp(20)))
        addRow(r)
        return this
    }

    /** Rând cu comutator (foaia rămâne deschisă). */
    fun toggle(icon: Int, label: String, sub: String?, on: Boolean, drawable: Drawable? = null, set: (Boolean) -> Unit): Sheet {
        var state = on
        val track = FrameLayout(a)
        val knob = View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } }
        fun paint() {
            track.background = GradientDrawable().apply { setColor(if (state) 0xFF34C759.toInt() else 0xFF5A5E66.toInt()); cornerRadius = 15 * d }
        }
        paint(); knob.translationX = if (state) 22 * d else 0f
        track.addView(knob, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(3) })
        val r = rowBase {
            state = !state; paint()
            Tween.prop(knob, "x", if (state) 22 * d else 0f, HomeStyle(a).dur(150))
            set(state)
        }
        r.addView(iconView(icon, drawable, null), LinearLayout.LayoutParams(dp(38), dp(38)))
        texts(r, label, sub, Color.WHITE)
        r.addView(track, LinearLayout.LayoutParams(dp(52), dp(30)))
        addRow(r)
        return this
    }

    /** „More”: rânduri ascunse care se desfac la atingere. */
    fun more(label: String = "More", fill: Sheet.() -> Unit): Sheet {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val arrow = ImageView(a).apply { setImageResource(R.drawable.lc_chevron_down); imageTintList = ColorStateList.valueOf(0xB3FFFFFF.toInt()) }
        val r = rowBase {
            val open = box.visibility != View.VISIBLE
            box.visibility = if (open) View.VISIBLE else View.GONE
            arrow.rotation = if (open) 180f else 0f
        }
        r.addView(iconView(R.drawable.lc_ellipsis, null, null), LinearLayout.LayoutParams(dp(38), dp(38)))
        texts(r, label, null, Color.WHITE)
        r.addView(arrow, LinearLayout.LayoutParams(dp(20), dp(20)))
        addRow(r)
        col.addView(box, LinearLayout.LayoutParams(-1, -2))
        // rândurile din „More” se pun în box
        val saved = col.childCount
        fill()
        val added = (saved until col.childCount).map { col.getChildAt(it) }
        added.forEach { col.removeView(it); box.addView(it) }
        return this
    }

    /** Două butoane alăturate (ex. Reset / Save). */
    fun buttons(vararg b: Pair<String, () -> Unit>, primaryLast: Boolean = true): Sheet {
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        b.forEachIndexed { i, (label, f) ->
            val primary = primaryLast && i == b.size - 1
            r.addView(TextView(a).apply {
                text = label; textSize = 16f; gravity = Gravity.CENTER
                setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply { setColor(if (primary) Accent.c(a) else ROW); cornerRadius = 18 * d }, null)
                setOnClickListener { dismiss(f) }
            }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        col.addView(r, LinearLayout.LayoutParams(-1, -2))
        return this
    }

    /** Câmp de text rotunjit, în stilul foii. */
    fun input(text: String, hint: String): android.widget.EditText {
        keyboard = true
        val e = android.widget.EditText(a).apply {
            setText(text); setSelection(text.length); isSingleLine = true; this.hint = hint
            setTextColor(Color.WHITE); setHintTextColor(0x80FFFFFF.toInt()); textSize = 17f
            background = GradientDrawable().apply { setColor(ROW); cornerRadius = 18 * d }
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        col.addView(e, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        e.requestFocus()
        return e
    }

    fun show(): Sheet {
        val scroll = DragScroll(a).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
            background = GradientDrawable().apply { setColor(BG); cornerRadii = floatArrayOf(32 * d, 32 * d, 32 * d, 32 * d, 0f, 0f, 0f, 0f) }
            // pentru ecranul stricat sus: foaia nu urcă în zona care nu merge
            clipToOutline = true
        }
        sheet = scroll
        val screenH = a.resources.displayMetrics.heightPixels
        val maxH = (screenH - HomeStyle.topOffsetPx(a) - dp(70)).coerceAtLeast(dp(240))
        val frame = object : FrameLayout(a) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, h)
                if (scroll.measuredHeight > maxH) {
                    scroll.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY))
                }
            }
        }.apply {
            setBackgroundColor(0x80000000.toInt())
            setOnClickListener { dismiss() }
            addView(scroll, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        scroll.setOnClickListener { } // atingerile pe foaie nu o închid
        scroll.onDragEnd = { if (scroll.translationY > dp(90)) dismiss() else Tween.prop(scroll, "y", 0f, HomeStyle(a).dur(150)) }
        dlg.setContentView(frame, ViewGroup.LayoutParams(-1, -1))
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(-1, -1)
            if (keyboard) setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            @Suppress("DEPRECATION")
            navigationBarColor = BG
        }
        dlg.setOnDismissListener { onDismiss?.invoke() }
        dlg.setOnKeyListener { _, code, ev ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && ev.action == android.view.KeyEvent.ACTION_UP) { dismiss(); true } else false
        }
        dlg.show()
        scroll.translationY = screenH.toFloat()
        Tween.prop(scroll, "y", 0f, HomeStyle(a).dur(260), Tween.DECEL)
        return this
    }

    fun dismiss(then: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        if (!this::sheet.isInitialized) { dlg.dismiss(); then?.invoke(); return }
        Tween.prop(sheet, "y", sheet.height.toFloat(), HomeStyle(a).dur(170)) {
            runCatching { dlg.dismiss() }
            then?.invoke()
        }
    }
}

/**
 * Derularea foii: tragi în jos când e derulată sus de tot = foaia coboară după deget (și se închide).
 * Începutul atingerii e ținut minte aici, chiar dacă l-a primit un rând (de aceea derularea nu mai închide foaia din greșeală).
 */
class DragScroll(ctx: android.content.Context) : ScrollView(ctx) {
    private var y0 = 0f
    private var dragging = false
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop * 2
    var onDragEnd: (() -> Unit)? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { y0 = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> if (scrollY == 0 && e.rawY - y0 > slop) { dragging = true; y0 = e.rawY; return true }
        }
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { y0 = e.rawY; dragging = false }
        if (!dragging && e.actionMasked == MotionEvent.ACTION_MOVE && scrollY == 0 && e.rawY - y0 > slop) { dragging = true; y0 = e.rawY }
        if (!dragging) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationY = (e.rawY - y0).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; onDragEnd?.invoke() }
        }
        return true
    }
}
