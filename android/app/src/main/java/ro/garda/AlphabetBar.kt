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
    /** Ce se desenează: urmează degetul lin (nu sare) și arcul crește/scade treptat. */
    private var shownY = 0f
    private var fingerX = 0f
    private var shownX = 0f
    private var amount = 0f
    private var lastFrame = 0L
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
    /** Lățimea zonei de atingere de pe marginea din dreapta (dp). */
    var touchDp = 34f
    /** De câte ori mai mult trebuie mișcat degetul pentru o literă (2 = dublu, mai calm). */
    var slow = 2f
    private var downY = 0f
    private var downIdx = 0
    private var curIdx = 0
    private var posF = 0f
    private var lastT = 0L
    private var anchorY = -1f

    private fun span() = inner() * bandHeight.coerceIn(0.2f, 1f)
    private fun idleTop(): Float {
        val sp = span()
        val c = paddingTop + inner() * bandCenter
        return (c - sp / 2).coerceIn(paddingTop.toFloat(), paddingTop + inner() - sp)
    }
    /** Coloana de litere: stă pe loc cât degetul e pe ea; dacă degetul iese peste capete, o trage după el. */
    private var colTop = -1f
    private var shownTop = -1f
    private fun top(): Float = if (shownTop < 0) idleTop() else shownTop
    private fun moveColumn(y: Float) {
        val sp = span()
        if (colTop < 0) colTop = idleTop()
        if (follow && anchorY >= 0) colTop = anchorY - sp / 2
        if (y < colTop) colTop = y
        if (y > colTop + sp) colTop = y - sp
        colTop = colTop.coerceIn(paddingTop.toFloat(), paddingTop + inner() - sp)
    }
    private fun step() = if (letters.isEmpty()) 0f else span() / letters.size

    private fun indexAt(y: Float): Int {
        if (letters.isEmpty()) return -1
        val t = if (colTop >= 0) colTop else top()
        return ((y - t) / step()).toInt().coerceIn(0, letters.size - 1)
    }

    override fun onDraw(c: Canvas) {
        if (letters.isEmpty()) return
        // animație: poziția arcului alunecă spre deget, mărimea arcului spre 1 (atingere) sau 0
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1e9f).coerceIn(0f, 0.05f)
        lastFrame = now
        val k = 1f - exp(-dt * 22f).toFloat()
        shownY += (fingerY - shownY) * k
        shownX += ((if (touching) fingerX else width.toFloat()) - shownX) * k
        val wantTop = if (touching && colTop >= 0) colTop else idleTop()
        if (shownTop < 0) shownTop = wantTop
        shownTop += (wantTop - shownTop) * k
        if (kotlin.math.abs(wantTop - shownTop) < 0.5f) shownTop = wantTop
        val target = if (touching) 1f else 0f
        amount += (target - amount) * (1f - exp(-dt * 16f).toFloat())
        if (kotlin.math.abs(target - amount) < 0.01f) amount = target
        // coloana urmează puțin degetul și pe orizontală (ca în Niagara)
        // vârful unghiului stă în fața degetului, în stânga lui (nu sub deget, unde nu se vede);
        // dacă tragi degetul spre stânga, toată coloana vine după el
        val depth0 = if (arc) minOf(width * 0.26f, 120 * d) else 40 * d
        val idleX = width - 14 * d
        val wantBase = minOf(idleX, shownX - 104 * d + depth0)
        val pullX = (wantBase - idleX) * amount
        val moving = kotlin.math.abs((if (touching) fingerX else width.toFloat()) - shownX) > 0.5f || kotlin.math.abs(fingerY - shownY) > 0.5f || amount != target || shownTop != wantTop
        if (moving) postInvalidateOnAnimation() else lastFrame = 0L
        if (amount == 0f && !idleVisible) return
        val st = step()
        val base = minOf(letterSizeDp * d, st * 0.85f)
        for ((i, l) in letters.withIndex()) {
            val cy = top() + st * (i + 0.5f)
            var x = width - 14 * d + pullX
            var size = base
            var col = color and 0x00FFFFFF or (0x70 shl 24)
            if (amount > 0f) {
                // valul: deplasare și mărire după distanța față de deget (clopot Gauss).
                // Arc (Niagara): larg și adânc, toate literele se curbează spre stânga.
                // Niagara: coloana se îndoaie în formă de V cu vârful la deget (scădere liniară, capete line)
                val spread = if (arc) st * 9f else st * 2.2f
                val depth = depth0
                val dist = kotlin.math.abs(cy - shownY) / spread
                val lin = (1f - dist).coerceIn(0f, 1f)
                val w = (if (arc) lin * lin * (3 - 2 * lin) else exp(-(dist * dist)).toFloat()) * amount
                x -= w * depth
                // literele de lângă deget sunt mai mari
                size = base + w * (if (arc) 10 else 8) * d
                col = if (amount > 0.5f) color else col
            }
            paint.textSize = size
            // litera curentă iese puțin în față (spre stânga), ca să nu se suprapună cu vecinele mărite
            if (amount > 0f && l == current) x -= 22 * d * amount
            if (touching && l == current) {
                // litera curentă: mai mare, într-un cerc colorat
                bubblePaint.color = accent
                c.drawCircle(x, cy, size * 1.2f + 4 * d, bubblePaint)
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
        if (e.actionMasked == MotionEvent.ACTION_DOWN && e.x < width - touchDp * d) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { anchorY = e.y; colTop = -1f; if (amount == 0f) { shownY = e.y; shownX = e.x } }
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { moveColumn(e.y); shownTop = colTop }
                anchorY = -1f
                parent?.requestDisallowInterceptTouchEvent(true)
                touching = true
                fingerX = e.x
                // cât timp degetul e pe jumătatea din dreapta (pe arc), alegem litera după înălțime;
                // mai la stânga alege launcher-ul aplicația din listă
                run {
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        downY = e.y; downIdx = indexAt(e.y); posF = downIdx + 0.5f; lastT = e.eventTime
                    } else {
                        // mișcare lentă = de [slow] ori mai mult drum pe literă (micro-mișcările nu schimbă litera);
                        // mișcare rapidă = normal, ca să ajungi repede de la A la Z
                        val dy = e.y - downY
                        val dt = (e.eventTime - lastT).coerceAtLeast(1)
                        val speed = kotlin.math.abs(dy) / dt * 1000f / d // dp/s
                        val f = if (speed > 900f) 1f else slow.coerceAtLeast(1f)
                        posF = (posF + dy / (step() * f)).coerceIn(0f, letters.size - 0.001f)
                        downY = e.y; lastT = e.eventTime
                    }
                    curIdx = posF.toInt().coerceIn(0, letters.size - 1)
                    val l = letters[curIdx]
                    if (l != current) {
                        current = l
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onLetter?.invoke(l, sy)
                    }
                }
                fingerY = top() + step() * (curIdx + 0.5f)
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
