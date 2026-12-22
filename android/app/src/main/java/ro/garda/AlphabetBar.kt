package ro.garda

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.exp

/**
 * Bara de litere de pe marginea dreaptă. Când o atingi, literele de lângă deget se măresc și ies
 * spre stânga, ca un val. Raportează litera curentă și poziția degetului (și în afara barei),
 * ca launcher-ul să poată alege o aplicație din panoul de lângă.
 */
class AlphabetBar(ctx: Context) : View(ctx) {
    var letters: List<String> = emptyList()
        set(v) { field = v; invalidate() }
    /** Literele se văd și când nu le atingi (altfel apar doar la atingere). */
    var idleVisible = true
        set(v) { field = v; invalidate() }
    /** Mărimea literelor în repaus (dp). */
    var letterSizeDp = 10f
        set(v) { field = v; invalidate() }
    var color = 0xFFECECEC.toInt()
    var onAccent = 0xFF111214.toInt()
    /** Stil Niagara: arc mare și larg în jurul degetului (altfel un val mic). */
    var arc = true
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    var accent = 0xFFA8B0BC.toInt()

    /** (literă, y în ecran) când se schimbă litera sub deget. */
    var onLetter: ((String, Float) -> Unit)? = null
    /** Fiecare mișcare: x, y în ecran (degetul poate ieși din bară, spre panoul cu aplicații). */
    var onMove: ((Float, Float) -> Unit)? = null
    /** Degetul s-a ridicat: litera la care a rămas și x, y în ecran. */
    var onRelease: ((String?, Float, Float) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private var touching = false
    private var fingerY = 0f
    private var current: String? = null
    private val loc = IntArray(2)

    /** Zona verticală pe care stau literele (70% din înălțime, centrat). */
    // zona literelor: între marginile (padding) barei, cu puțin spațiu sus și jos
    private fun inner() = (height - paddingTop - paddingBottom).toFloat().coerceAtLeast(1f)

    /** Cât din înălțime ocupă literele și unde stă centrul lor (0 sus, 1 jos). */
    var bandHeight = 0.55f
    var bandCenter = 0.62f
    /** Literele se centrează unde atingi (mișcări mici ajung la toate literele). */
    var follow = true
    private var anchorY = -1f

    private fun span() = inner() * bandHeight.coerceIn(0.2f, 1f)
    private fun top(): Float {
        val sp = span()
        val c = if (follow && touching && anchorY >= 0) anchorY else paddingTop + inner() * bandCenter
        return (c - sp / 2).coerceIn(paddingTop.toFloat(), paddingTop + inner() - sp)
    }
    private fun step() = if (letters.isEmpty()) 0f else span() / letters.size

    private fun indexAt(y: Float): Int {
        if (letters.isEmpty()) return -1
        return ((y - top()) / step()).toInt().coerceIn(0, letters.size - 1)
    }

    override fun onDraw(c: Canvas) {
        if (letters.isEmpty()) return
        if (!touching && !idleVisible) return
        val st = step()
        val base = minOf(letterSizeDp * d, st * 0.85f)
        for ((i, l) in letters.withIndex()) {
            val cy = top() + st * (i + 0.5f)
            var x = width - 14 * d
            var size = base
            var col = color and 0x00FFFFFF or (0x70 shl 24)
            if (touching) {
                // valul: deplasare și mărire după distanța față de deget (clopot Gauss).
                // Arc (Niagara): larg și adânc, toate literele se curbează spre stânga.
                val spread = if (arc) st * 7f else st * 2.2f
                val depth = if (arc) width * 0.42f else 56 * d
                val dist = (cy - fingerY) / spread
                val w = exp(-(dist * dist)).toFloat()
                x -= w * depth
                size = base + w * (if (arc) 7 else 16) * d
                col = color
            }
            paint.textSize = size
            if (touching && l == current) {
                // litera curentă: mai mare, într-un cerc colorat
                bubblePaint.color = accent
                c.drawCircle(x, cy, size * 1.15f, bubblePaint)
                paint.color = onAccent
            } else paint.color = col
            c.drawText(l, x, cy + size * 0.35f, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        getLocationOnScreen(loc)
        val sx = e.rawX
        val sy = e.rawY
        // bara e lată (ca valul să aibă loc), dar atingerea pornește doar de pe marginea din dreapta
        if (e.actionMasked == MotionEvent.ACTION_DOWN && e.x < width - 34 * d) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) anchorY = e.y
                parent?.requestDisallowInterceptTouchEvent(true)
                touching = true
                fingerY = e.y
                // cât timp degetul e pe bară (sau aproape), alegem litera; spre stânga alege launcher-ul aplicația
                if (e.x > width - 64 * d) {
                    val l = letters[indexAt(e.y)]
                    if (l != current) {
                        current = l
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onLetter?.invoke(l, sy)
                    }
                }
                onMove?.invoke(sx, sy)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                anchorY = -1f
                val l = current
                current = null
                invalidate()
                if (e.actionMasked == MotionEvent.ACTION_UP) onRelease?.invoke(l, sx, sy) else onRelease?.invoke(null, -1f, -1f)
            }
        }
        return true
    }
}
