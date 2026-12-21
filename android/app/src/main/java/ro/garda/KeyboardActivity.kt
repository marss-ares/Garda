package ro.garda

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Telefonul ca tastatură pentru PC.
 *
 * Tastatura telefonului scrie într-un câmp de text real (așa merg corect sugestiile, corecturile,
 * swipe-ul și orice tastatură). După fiecare schimbare comparăm textul cu ce am trimis deja pe PC
 * și trimitem doar diferența: Backspace-uri + literele noi.
 *  - „Cuvânt cu cuvânt”: cuvântul în lucru (subliniat de tastatură) NU pleacă pe PC până nu e ales.
 *  - „Literă cu literă”: totul pleacă imediat.
 */
class KeyboardActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var edit: PcEdit
    private lateinit var status: TextView
    private lateinit var btnCtrl: Button
    private lateinit var btnAlt: Button
    private lateinit var btnWin: Button
    private var mods = 0
    private var wordMode = true
    private val th by lazy { Themes.current(this) }
    private val prefs by lazy { getSharedPreferences("cfg", Context.MODE_PRIVATE) }

    /** Textul care se află deja pe PC (din câmpul nostru). */
    private var sent = ""
    private var syncPosted = false
    private var resetting = false

    private val ctl get() = Engine.control

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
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
            text = "Tastatură PC"; textSize = 22f; setTextColor(th.text); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(10)
            setCompoundDrawablesRelative(icon(R.drawable.lc_keyboard, th.text, 24), null, null, null)
        })
        status = TextView(this).apply { textSize = 13f; setTextColor(th.sub); setPadding(0, dp(2), 0, 0) }
        root.addView(status)

        wordMode = prefs.getBoolean("kbSuggest", true)
        edit = PcEdit(this).apply {
            textSize = 20f
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextColor(th.text)
            setHintTextColor(th.dim)
            background = GradientDrawable().apply { cornerRadius = 6 * d; setColor(th.card) }
            hint = "Atinge aici și scrie. Textul apare pe PC, în fereastra activă."
            applyMode()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) = scheduleSync()
            })
        }
        root.addView(edit, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(8) })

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
        key(r2, "", R.drawable.lc_play) { special(Control.K_PLAY_PAUSE) }
        key(r2, "", R.drawable.lc_skip_back) { special(Control.K_PREV) }
        key(r2, "", R.drawable.lc_skip_forward) { special(Control.K_NEXT) }
        key(r2, "", R.drawable.lc_volume_1) { special(Control.K_VOL_DOWN) }
        key(r2, "", R.drawable.lc_volume_2) { special(Control.K_VOL_UP) }
        key(r2, "", R.drawable.lc_volume_x) { special(Control.K_MUTE) }
        key(r2, "Spre PC", R.drawable.lc_monitor_up) { sendClipboard() }
        key(r2, "De la PC", R.drawable.lc_monitor_down) { ctl?.requestClipboard() ?: notConnected() }
        key(r2, "Golește", R.drawable.lc_eraser) { flushAndClear() }
        root.addView(scroll(r2))

        val sw = Switch(this).apply {
            text = "Sugestii: cuvânt cu cuvânt (alegi sugestia, apoi ajunge pe PC)"
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(0xFF34C759.toInt(), 0xFF5A5E66.toInt()))
            setTextColor(th.sub)
            textSize = 13f
            isChecked = wordMode
            setOnCheckedChangeListener { _, on ->
                flushAndClear() // cuvântul neterminat pleacă pe PC înainte de schimbarea modului
                wordMode = on
                prefs.edit().putBoolean("kbSuggest", on).apply()
                edit.applyMode()
                imm().restartInput(edit)
            }
        }
        root.addView(sw)

        setContentView(root)
    }

    private fun imm() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    private fun EditText.applyMode() {
        inputType = if (wordMode) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        } else {
            // fără compunere: fiecare literă vine imediat
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        isSingleLine = false
    }

    override fun onResume() {
        super.onResume()
        edit.requestFocus()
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
                c == null -> "Nu ești conectat la PC. Conectează-te din ecranul principal sau din widget."
                !c.connected -> "Mă conectez la ${Engine.pcLabel(this@KeyboardActivity)}… (verifică dacă Garda rulează pe PC)"
                wordMode -> "Scrii pe ${Engine.pcLabel(this@KeyboardActivity)} · cuvântul subliniat pleacă după ce îl alegi"
                else -> "Scrii pe ${Engine.pcLabel(this@KeyboardActivity)} · literă cu literă"
            }
            ui.postDelayed(this, 500)
        }
    }

    private fun showIme() {
        edit.requestFocus()
        imm().showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun scroll(v: View) = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(v) }
    private fun icon(res: Int, color: Int, sizeDp: Int = 18): android.graphics.drawable.Drawable {
        val d = resources.displayMetrics.density
        return resources.getDrawable(res, theme).mutate().apply {
            setTint(color)
            setBounds(0, 0, (sizeDp * d).toInt(), (sizeDp * d).toInt())
        }
    }

    private fun key(parent: LinearLayout, label: String, iconRes: Int? = null, onClick: () -> Unit): Button {
        val d = resources.displayMetrics.density
        val b = Button(this).apply {
            text = label
            if (iconRes != null) {
                setCompoundDrawablesRelative(icon(iconRes, th.text), null, null, null)
                compoundDrawablePadding = if (label.isEmpty()) 0 else (6 * d).toInt()
            }
            isAllCaps = false
            setTextColor(th.text)
            stateListAnimator = null
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
                GradientDrawable().apply { cornerRadius = 4 * d; setColor(th.tile) }, null
            )
            minWidth = 0; minimumWidth = 0
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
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

    /** Tastă specială: întâi termină ce e scris (inclusiv cuvântul în lucru), apoi trimite tasta. */
    private fun special(code: Int) {
        val c = ctl ?: return notConnected()
        flushAndClear()
        c.key(code, mods)
        if (mods != 0) { mods = 0; refreshMods() }
    }

    private fun sendClipboard() {
        val c = ctl ?: return notConnected()
        Toast.makeText(this, ClipUtil.sendPhoneClipboard(this, c), Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------ sincronizarea cu PC-ul

    fun scheduleSync() {
        if (resetting || syncPosted) return
        syncPosted = true
        // după ce tastatura termină toată seria de modificări (ex. alegerea unei sugestii)
        ui.post { syncPosted = false; sync(false) }
    }

    /** Ce ar trebui să fie pe PC acum. */
    private fun target(all: Boolean): String {
        val e = edit.text ?: return ""
        if (all || !wordMode) return e.toString()
        val cs = BaseInputConnection.getComposingSpanStart(e)
        return if (cs >= 0) e.subSequence(0, cs).toString() else e.toString()
    }

    private fun sync(all: Boolean) {
        if (resetting) return
        val c = ctl ?: return
        val want = target(all)
        if (want == sent) return
        var p = 0
        while (p < sent.length && p < want.length && sent[p] == want[p]) p++
        // nu tăiem o pereche surogat (emoji) la jumătate
        if (p > 0 && p < sent.length && Character.isLowSurrogate(sent[p])) p--
        val removed = sent.substring(p)
        val added = want.substring(p)
        val back = removed.codePointCount(0, removed.length)

        if (mods != 0 && back == 0 && added.codePointCount(0, added.length) == 1 && added != " " && added != "\n") {
            // Ctrl/Alt/Win + literă: combinație, nu text; o scoatem și din câmp
            c.combo(mods, added[0])
            mods = 0; refreshMods()
            resetting = true
            edit.text?.delete(p, p + added.length)
            resetting = false
            return
        }
        repeat(back) { c.key(Control.K_BACKSPACE, 0) }
        if (added.isNotEmpty()) c.text(added)
        sent = want

        // după Enter (și fără cuvânt în lucru) golim câmpul, ca să nu crească la nesfârșit
        if (want.endsWith("\n") && want.length == (edit.text?.length ?: 0)) clearField()
    }

    /** Backspace când câmpul e gol: șterge pe PC ce era scris înainte. */
    fun remoteBackspace() {
        ctl?.key(Control.K_BACKSPACE, 0) ?: notConnected()
    }

    private fun clearField() {
        resetting = true
        edit.text?.clear()
        sent = ""
        resetting = false
        imm().restartInput(edit)
    }

    private fun flushAndClear() {
        sync(true)
        clearField()
    }

    /** Câmpul de text: anunță activitatea după orice operație a tastaturii. */
    class PcEdit(private val act: KeyboardActivity) : EditText(act) {
        override fun onCreateInputConnection(out: EditorInfo): InputConnection? {
            val base = super.onCreateInputConnection(out) ?: return null
            return object : InputConnectionWrapper(base, true) {
                private fun <T> after(r: T): T { act.scheduleSync(); return r }

                override fun commitText(text: CharSequence?, pos: Int) = after(super.commitText(text, pos))
                override fun setComposingText(text: CharSequence?, pos: Int) = after(super.setComposingText(text, pos))
                override fun setComposingRegion(start: Int, end: Int) = after(super.setComposingRegion(start, end))
                override fun finishComposingText() = after(super.finishComposingText())
                override fun endBatchEdit() = after(super.endBatchEdit())

                override fun deleteSurroundingText(before: Int, afterLen: Int): Boolean {
                    if ((text?.length ?: 0) == 0 && before > 0) {
                        repeat(before) { act.remoteBackspace() }
                        return true
                    }
                    return after(super.deleteSurroundingText(before, afterLen))
                }

                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    if (event.keyCode == KeyEvent.KEYCODE_DEL && (text?.length ?: 0) == 0) {
                        if (event.action == KeyEvent.ACTION_DOWN) act.remoteBackspace()
                        return true
                    }
                    return after(super.sendKeyEvent(event))
                }
            }
        }
    }
}
