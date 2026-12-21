package ro.audiotransfer

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Telefonul ca tastatură pentru PC: ce scrii aici apare imediat pe PC. */
class KeyboardActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var input: RemoteInput
    private lateinit var echo: TextView
    private lateinit var status: TextView
    private lateinit var btnCtrl: Button
    private lateinit var btnAlt: Button
    private lateinit var btnWin: Button
    private var mods = 0
    private val echoBuf = StringBuilder()
    /** cuvântul în lucru (mod cu sugestii): se vede pe telefon, ajunge pe PC după ce îl alegi */
    private var pending = ""
    private val th by lazy { Themes.current(this) }
    private val prefs by lazy { getSharedPreferences("cfg", Context.MODE_PRIVATE) }

    private val ctl get() = Engine.control

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        Themes.applyBars(this, th)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(6))
            setBackgroundColor(th.bg)
        }
        root.addView(TextView(this).apply {
            text = "⌨  Tastatură PC"; textSize = 22f; setTextColor(th.text); setTypeface(typeface, Typeface.BOLD)
        })
        status = TextView(this).apply { textSize = 13f; setTextColor(th.sub); setPadding(0, dp(2), 0, 0) }
        root.addView(status)

        echo = TextView(this).apply {
            textSize = 20f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.BOTTOM
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextColor(th.text)
            setHintTextColor(th.dim)
            background = GradientDrawable().apply { cornerRadius = 6 * d; setColor(th.card) }
            hint = "Atinge aici și scrie. Textul apare direct pe PC, în fereastra activă."
        }
        input = RemoteInput(this).apply { addView(echo, LinearLayout.LayoutParams(-1, -1)) }
        root.addView(input, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(8) })
        input.setOnClickListener { showIme() }

        // rândul 1: modificatori și navigare
        val r1 = row()
        btnCtrl = key(r1, "Ctrl") { toggleMod(Control.MOD_CTRL) }
        btnAlt = key(r1, "Alt") { toggleMod(Control.MOD_ALT) }
        btnWin = key(r1, "Win") { toggleMod(Control.MOD_SUPER) }
        key(r1, "Esc") { special(Control.K_ESC) }
        key(r1, "Tab") { special(Control.K_TAB) }
        key(r1, "←") { special(Control.K_LEFT) }
        key(r1, "↑") { special(Control.K_UP) }
        key(r1, "↓") { special(Control.K_DOWN) }
        key(r1, "→") { special(Control.K_RIGHT) }
        key(r1, "Home") { special(Control.K_HOME) }
        key(r1, "End") { special(Control.K_END) }
        key(r1, "PgUp") { special(Control.K_PGUP) }
        key(r1, "PgDn") { special(Control.K_PGDN) }
        key(r1, "Del") { special(Control.K_DELETE) }
        for (i in 1..12) key(r1, "F$i") { special(Control.K_F1 + i - 1) }
        root.addView(scroll(r1))

        // rândul 2: media + clipboard + opțiuni
        val r2 = row()
        key(r2, "⏯") { special(Control.K_PLAY_PAUSE) }
        key(r2, "⏮") { special(Control.K_PREV) }
        key(r2, "⏭") { special(Control.K_NEXT) }
        key(r2, "🔉") { special(Control.K_VOL_DOWN) }
        key(r2, "🔊") { special(Control.K_VOL_UP) }
        key(r2, "🔇") { special(Control.K_MUTE) }
        key(r2, "📋→PC") { sendClipboard() }
        key(r2, "PC→📋") { ctl?.requestClipboard() ?: notConnected() }
        key(r2, "⌫ ecran") { echoBuf.clear(); showEcho() }
        root.addView(scroll(r2))

        val sw = Switch(this).apply {
            text = "Sugestii: cuvânt cu cuvânt (alegi sugestia, apoi ajunge pe PC)"
            setTextColor(th.sub)
            textSize = 13f
            isChecked = prefs.getBoolean("kbSuggest", true)
            setOnCheckedChangeListener { _, on ->
                // cuvântul neterminat pleacă pe PC înainte de schimbarea modului
                if (pending.isNotEmpty()) { ctl?.text(pending); echoBuf.append(pending); onComposing("") }
                prefs.edit().putBoolean("kbSuggest", on).apply()
                input.suggestions = on
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(input)
            }
        }
        input.suggestions = sw.isChecked
        root.addView(sw)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        input.requestFocus()
        ui.postDelayed({ showIme() }, 150)
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            val c = ctl
            status.text = when {
                c == null -> "⚠ Nu ești conectat la PC. Conectează-te din ecranul principal sau din widget."
                !c.connected -> "⏳ Mă conectez la ${Engine.pcLabel(this@KeyboardActivity)}… (verifică dacă AudioTransfer rulează pe PC)"
                else -> "⌨ Scrii pe ${Engine.pcLabel(this@KeyboardActivity)}"
            }
            ui.postDelayed(this, 500)
        }
    }

    private fun showIme() {
        input.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun scroll(v: View) = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(v) }
    private fun key(parent: LinearLayout, label: String, onClick: () -> Unit): Button {
        val d = resources.displayMetrics.density
        val b = Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(th.text)
            stateListAnimator = null
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
                GradientDrawable().apply { cornerRadius = 4 * d; setColor(th.tile) }, null
            )
            minWidth = 0; minimumWidth = 0
            setPadding((14 * resources.displayMetrics.density).toInt(), 0, (14 * resources.displayMetrics.density).toInt(), 0)
            isFocusable = false // ca tastatura telefonului să rămână deschisă
            setOnClickListener { onClick() }
        }
        parent.addView(b, LinearLayout.LayoutParams(-2, (44 * d).toInt()).apply {
            marginEnd = (6 * d).toInt(); topMargin = (6 * d).toInt()
        })
        return b
    }

    private fun notConnected() = Toast.makeText(this, "Nu ești conectat la PC", Toast.LENGTH_SHORT).show()

    private fun toggleMod(m: Int) {
        mods = mods xor m
        refreshMods()
    }

    private fun refreshMods() {
        for ((b, m) in listOf(btnCtrl to Control.MOD_CTRL, btnAlt to Control.MOD_ALT, btnWin to Control.MOD_SUPER)) {
            b.alpha = if (mods and m != 0) 1f else 0.6f
            b.setTextColor(if (mods and m != 0) th.accent else th.text)
        }
    }

    private fun special(code: Int) {
        val c = ctl ?: return notConnected()
        c.key(code, mods)
        if (mods != 0) { mods = 0; refreshMods() }
    }

    private fun sendClipboard() {
        val c = ctl ?: return notConnected()
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (t.isNullOrEmpty()) {
            Toast.makeText(this, "Clipboard-ul telefonului e gol", Toast.LENGTH_SHORT).show()
            return
        }
        c.sendClipboard(t)
        Toast.makeText(this, "📋 Trimis la PC", Toast.LENGTH_SHORT).show()
    }

    // ---- ce vine de la tastatura telefonului

    /** Textul de pe ecran: ce s-a trimis + cuvântul în lucru (subliniat, în culoarea temei). */
    private fun showEcho() {
        val sp = android.text.SpannableStringBuilder(echoBuf)
        if (pending.isNotEmpty()) {
            val st = sp.length
            sp.append(pending)
            sp.setSpan(android.text.style.UnderlineSpan(), st, sp.length, 0)
            sp.setSpan(android.text.style.ForegroundColorSpan(th.accent), st, sp.length, 0)
        }
        echo.text = sp
    }

    fun onComposing(w: String) {
        pending = w
        showEcho()
    }

    fun onText(t: String) {
        val c = ctl ?: return
        if (mods != 0 && t.length == 1 && t[0] != ' ') {
            c.combo(mods, t[0])
            mods = 0; refreshMods()
        } else {
            c.text(t)
        }
        echoBuf.append(t)
        if (echoBuf.length > 2000) echoBuf.delete(0, echoBuf.length - 1500)
        showEcho()
    }

    fun onBackspace(n: Int) {
        val c = ctl ?: return
        repeat(n) { c.key(Control.K_BACKSPACE, 0) }
        echoBuf.setLength(maxOf(0, echoBuf.length - n))
        showEcho()
    }

    fun onKey(code: Int) {
        if (code == Control.K_ENTER) { echoBuf.append('\n'); showEcho() }
        special(code)
    }

    /**
     * Vederea care primește tastatura telefonului. Nu ține text: trimite diferențele.
     * Cu sugestii, Gboard „compune” cuvântul și îl schimbă din mers; trimitem doar ce s-a schimbat
     * (Backspace-uri + literele noi), deci pe PC apare la fel ca pe telefon.
     */
    class RemoteInput(private val act: KeyboardActivity) : LinearLayout(act) {
        var suggestions = false
        private var composing = ""

        init {
            isFocusable = true
            isFocusableInTouchMode = true
        }

        override fun onCheckIsTextEditor() = true

        override fun onCreateInputConnection(out: EditorInfo): InputConnection {
            composing = ""
            out.inputType = if (suggestions) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            } else {
                // fără compunere: fiecare literă vine imediat
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            out.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
            out.initialSelStart = 0
            out.initialSelEnd = 0
            return object : BaseInputConnection(this, false) {
                private fun replaceComposing(new: String) {
                    if (suggestions) {
                        // cuvânt cu cuvânt: nu trimitem încă, doar arătăm pe telefon
                        composing = new
                        act.onComposing(new)
                        return
                    }
                    val old = composing
                    var p = 0
                    while (p < old.length && p < new.length && old[p] == new[p]) p++
                    if (old.length > p) act.onBackspace(old.length - p)
                    if (new.length > p) act.onText(new.substring(p))
                    composing = new
                }

                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    val t = text?.toString() ?: ""
                    if (suggestions) {
                        // cuvântul ales (sau corectat de tastatură) pleacă acum pe PC, întreg
                        composing = ""
                        act.onComposing("")
                        if (t == "\n") act.onKey(Control.K_ENTER) else act.onText(t)
                        return true
                    }
                    if (t == "\n") {
                        replaceComposing(""); composing = ""
                        act.onKey(Control.K_ENTER)
                    } else {
                        replaceComposing(t)
                        composing = ""
                    }
                    return true
                }

                override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    replaceComposing(text?.toString() ?: "")
                    return true
                }

                override fun finishComposingText(): Boolean {
                    if (suggestions && composing.isNotEmpty()) {
                        val w = composing
                        composing = ""
                        act.onComposing("")
                        act.onText(w)
                    }
                    composing = ""
                    return true
                }

                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    if (suggestions && composing.isNotEmpty() && beforeLength > 0) {
                        composing = composing.dropLast(beforeLength)
                        act.onComposing(composing)
                        return true
                    }
                    if (beforeLength > 0) {
                        val fromComposing = minOf(beforeLength, composing.length)
                        composing = composing.dropLast(fromComposing)
                        act.onBackspace(beforeLength)
                    }
                    repeat(afterLength) { act.onKey(Control.K_DELETE) }
                    return true
                }

                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    if (event.action != KeyEvent.ACTION_DOWN) return true
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DEL -> {
                            if (suggestions && composing.isNotEmpty()) {
                                composing = composing.dropLast(1); act.onComposing(composing)
                            } else { composing = ""; act.onBackspace(1) }
                        }
                        KeyEvent.KEYCODE_FORWARD_DEL -> act.onKey(Control.K_DELETE)
                        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            finishComposingText()
                            act.onKey(Control.K_ENTER)
                        }
                        KeyEvent.KEYCODE_TAB -> act.onKey(Control.K_TAB)
                        KeyEvent.KEYCODE_ESCAPE -> act.onKey(Control.K_ESC)
                        KeyEvent.KEYCODE_DPAD_LEFT -> act.onKey(Control.K_LEFT)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> act.onKey(Control.K_RIGHT)
                        KeyEvent.KEYCODE_DPAD_UP -> act.onKey(Control.K_UP)
                        KeyEvent.KEYCODE_DPAD_DOWN -> act.onKey(Control.K_DOWN)
                        KeyEvent.KEYCODE_MOVE_HOME -> act.onKey(Control.K_HOME)
                        KeyEvent.KEYCODE_MOVE_END -> act.onKey(Control.K_END)
                        else -> {
                            val u = event.unicodeChar
                            if (u != 0) act.onText(String(Character.toChars(u)))
                        }
                    }
                    return true
                }

                override fun performEditorAction(actionCode: Int): Boolean {
                    finishComposingText()
                    act.onKey(Control.K_ENTER)
                    return true
                }

                // editorul pare mereu gol: Backspace-ul vine ca tastă, nu ca ștergere de text
                override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = composing
                override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""
            }
        }
    }
}
