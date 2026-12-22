package ro.garda

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Ecranul principal. Interfața e construită din cod ca să fie totul într-un singur loc. */
class TandemActivity : Activity() {
    // ---- culori
    private val th by lazy { Themes.current(this) }
    private val cBg get() = th.bg
    private val cCard get() = th.card
    private val cTile get() = th.tile
    private val cAccent get() = th.accent
    private val cAccentBg get() = th.accentBg
    private val cText get() = th.text
    private val cGreen = Color.parseColor("#34C759")
    // design Tandem: verdele Garda pentru „activ”, carduri închise
    private val G get() = Accent.c(this)
    private val CARD = 0xFF1C1D21.toInt()
    private val TILE = 0xFF26272C.toInt()
    private val cAmber = Color.parseColor("#FFB020")
    private val cRed = Color.parseColor("#FF5A5F")
    private val cGray get() = th.dim
    private val cSub get() = th.sub

    private val prefs by lazy { getSharedPreferences("cfg", Context.MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var dot: TextView
    private lateinit var stTitle: TextView
    private lateinit var stSub: TextView
    private lateinit var btnConnect: TextView
    private lateinit var pcBox: LinearLayout
    private lateinit var ip: EditText
    private lateinit var tileSpeaker: Tile
    private lateinit var tileMic: Tile
    private lateinit var presetChips: List<Pair<Int, TextView>>
    private lateinit var bufLabel: TextView
    private lateinit var bufBar: SeekBar
    private lateinit var details: TextView
    private lateinit var advanced: LinearLayout
    private lateinit var codecChips: List<Pair<Int, TextView>>
    private lateinit var frameChips: List<Pair<Int, TextView>>
    private lateinit var brLabel: TextView
    private lateinit var brBar: SeekBar
    private lateinit var hero: LinearLayout
    private var autoConnect = false

    private var speaker = true
    private var mic = false
    private var micCodec = Protocol.CODEC_OPUS
    private var micFrame = 50

    private val bitrates = intArrayOf(16, 24, 32, 48, 64, 96, 128, 160, 192, 256)
    private val presets = listOf(Triple(R.drawable.lc_zap, "Small", 15), Triple(R.drawable.lc_timer, "Medium", 40), Triple(R.drawable.lc_wifi, "Large", 100))
    private var autoBuf = true
    private lateinit var autoChip: TextView
    private lateinit var rotChips: List<Pair<Int, TextView>>
    private lateinit var rotHint: TextView
    private lateinit var widgetBox: LinearLayout
    private var widgetShownAt = 0L

    private var pendingConnect = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // fundalul ferestrei = culoarea paginii, ca trecerea din animația Garda să nu clipească
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF17191C.toInt()))
        Themes.applyBars(this, th)
        buildUi()
        load()
        ip.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                prefs.edit().putString("ip", e.toString().trim()).apply()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        refresh()
        if (savedInstanceState == null && Engine.current == null && autoConnect && ip.text.isNotBlank()) connect()
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
        save()
    }

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 300)
        }
    }

    // ------------------------------------------------------------------ piese de UI

    // închiderea: fără animația sistemului, ca Garda să joace forma care se strânge în cipul Tandem
    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        stroke?.let { setStroke(dp(1), it) }
    }

    private fun clickable(color: Int, radiusDp: Int, stroke: Int? = null) =
        RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), round(color, radiusDp, stroke), round(Color.WHITE, radiusDp))

    private fun text(s: String, size: Float, color: Int = cText, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun card(parent: LinearLayout, top: Int = 12): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(CARD, 20, 0x1FFFFFFF)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        parent.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
        return c
    }

    /** Iconiță Lucide colorată, pentru TextView-uri. */
    private fun ico(res: Int, color: Int, sizeDp: Int = 18): android.graphics.drawable.Drawable =
        resources.getDrawable(res, theme).mutate().apply {
            setTint(color)
            setBounds(0, 0, dp(sizeDp), dp(sizeDp))
        }

    private fun imageIcon(res: Int, color: Int) = android.widget.ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
    }

    private fun sectionTitle(parent: LinearLayout, s: String) =
        parent.addView(text(s, 12f, cSub, true).apply { setPadding(dp(6), dp(22), 0, dp(4)); letterSpacing = 0.08f })

    /** Tile pătrățos: iconiță + titlu + subtitlu. */
    inner class Tile(parent: LinearLayout, icon: Int, title: String, private val sub: String, onClick: () -> Unit) {
        val view = LinearLayout(this@TandemActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(16))
            setOnClickListener { onClick() }
        }
        private val e = imageIcon(icon, cText)
        private val t = text(title, 15f, cText, true).apply { setPadding(0, dp(6), 0, 0) }
        private val s = text(sub, 12f, cSub)

        init {
            view.addView(e, LinearLayout.LayoutParams(dp(26), dp(26))); view.addView(t); view.addView(s)
            parent.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
            setActive(false)
        }

        fun setActive(on: Boolean, subText: String? = null) {
            view.background = clickable(if (on) G else TILE, 18)
            s.text = subText ?: sub
            s.setTextColor(if (on) 0xDDFFFFFF.toInt() else cSub)
            t.setTextColor(if (on) Color.WHITE else cText)
            e.imageTintList = ColorStateList.valueOf(if (on) Color.WHITE else cText)
        }
    }

    private fun row(parent: LinearLayout, top: Int = 8) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top); marginStart = -dp(4); marginEnd = -dp(4) })
    }

    private fun chip(parent: LinearLayout, label: String, icon: Int? = null, onClick: () -> Unit) = text(label, 13f).apply {
        gravity = Gravity.CENTER
        // un singur rând: textul nu se mai rupe pe mai multe linii
        isSingleLine = true
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (icon != null) {
            // doar iconiță: o punem deasupra (așa stă centrată); cu text: în stânga textului
            if (label.isEmpty()) setCompoundDrawablesRelative(null, ico(icon, cSub), null, null)
            else setCompoundDrawablesRelative(ico(icon, cSub), null, null, null)
            compoundDrawablePadding = if (label.isEmpty()) 0 else dp(6)
        }
        setPadding(dp(6), dp(11), dp(6), dp(11))
        setOnClickListener { onClick() }
        parent.addView(this, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
    }

    private fun setChip(v: TextView, on: Boolean) {
        v.background = clickable(if (on) G else TILE, 12)
        v.setTextColor(if (on) Color.WHITE else cSub)
        v.compoundDrawableTintList = ColorStateList.valueOf(if (on) Color.WHITE else cSub)
    }

    private fun slider(max: Int, onChange: (Int) -> Unit, onStop: () -> Unit = {}) = SeekBar(this).apply {
        this.max = max
        progressTintList = ColorStateList.valueOf(G)
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange(p)
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) = onStop()
        })
    }

    /** Rând cu text și comutator propriu (verde = pornit). */
    private fun toggleRow(label: String, key: String): View {
        var on = prefs.getBoolean(key, false)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(10), dp(4), dp(10)) }
        row.addView(text(label, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        val track = android.widget.FrameLayout(this).apply { background = GradientDrawable().apply { setColor(if (on) G else 0xFF5A5E66.toInt()); cornerRadius = dp(15).toFloat() } }
        val knob = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            translationX = if (on) dp(22).toFloat() else 0f
        }
        track.addView(knob, android.widget.FrameLayout.LayoutParams(dp(24), dp(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(3) })
        row.addView(track, LinearLayout.LayoutParams(dp(52), dp(30)))
        row.setOnClickListener {
            on = !on
            prefs.edit().putBoolean(key, on).apply()
            if (key == "auto") autoConnect = on
            (track.background as GradientDrawable).setColor(if (on) G else 0xFF5A5E66.toInt())
            knob.animate().translationX(if (on) dp(22).toFloat() else 0f).setDuration(150).start()
        }
        return row
    }

    /** Antet care deschide/închide o secțiune. */
    private fun collapsible(parent: LinearLayout, title: String, icon: Int, startOpen: Boolean, key: String): LinearLayout {
        val c = card(parent)
        val head = text("", 15f, cText, true).apply { compoundDrawablePadding = dp(10); gravity = Gravity.CENTER_VERTICAL }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        fun upd() {
            head.text = title
            head.setCompoundDrawablesRelative(ico(icon, cText), null,
                ico(if (body.visibility == View.VISIBLE) R.drawable.lc_chevron_down else R.drawable.lc_chevron_right, cSub), null)
        }
        body.visibility = if (prefs.getBoolean(key, startOpen)) View.VISIBLE else View.GONE
        head.setOnClickListener {
            body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            prefs.edit().putBoolean(key, body.visibility == View.VISIBLE).apply()
            upd()
        }
        upd()
        c.addView(head)
        c.addView(body)
        return body
    }

    // ------------------------------------------------------------------ ecranul

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(32))
        }

        HomeStyle.topOffsetPx(this).takeIf { it > 0 }?.let { root.addView(View(this), LinearLayout.LayoutParams(-1, it)) }
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), 0, dp(8)) }
        titleRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            background = GradientDrawable().apply { setColor(G); cornerRadius = dp(12).toFloat() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })
        val tt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tt.addView(text("Tandem", 26f, cText).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        tt.addView(text("Your phone and your PC, together", 13f, cSub))
        titleRow.addView(tt)
        root.addView(titleRow)

        // ---- cardul de stare
        hero = card(root, 8)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        dot = text("●", 18f, cGray)
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        stTitle = text("Disconnected", 20f, cText, true)
        stSub = text("", 13f, cSub)
        titles.addView(stTitle); titles.addView(stSub)
        head.addView(dot); head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(head)

        pcBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        ip = EditText(this).apply {
            hint = "PC IP address"
            setHintTextColor(cGray)
            setTextColor(cText)
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
            background = round(TILE, 14)
            setPadding(dp(16), dp(13), dp(16), dp(13))
        }
        pcBox.addView(ip, LinearLayout.LayoutParams(0, -2, 1f))
        fun iconBtn(res: Int, f: () -> Unit) = pcBox.addView(imageIcon(res, cText).apply {
            setPadding(dp(13), dp(13), dp(13), dp(13))
            background = clickable(TILE, 14)
            setOnClickListener { f() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        iconBtn(R.drawable.lc_search) { discover() }
        iconBtn(R.drawable.lc_history) { showRecent() }
        hero.addView(pcBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        btnConnect = text("Connect", 17f, cText, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { toggle() }
        }
        hero.addView(btnConnect, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(14) })

        // ---- ce merge prin conexiune
        sectionTitle(root, "SOUND")
        val r1 = row(root, 6)
        tileSpeaker = Tile(r1, R.drawable.lc_volume_2, "PC sound", "off") { speaker = !speaker; save(); applyLive() }
        tileMic = Tile(r1, R.drawable.lc_mic, "Microphone", "off") { toggleMic() }

        sectionTitle(root, "ACTIONS")
        val r2 = row(root, 6)
        Tile(r2, R.drawable.lc_keyboard, "Keyboard", "type on PC") {
            if (Engine.control == null) toast("Connect first")
            else startActivity(Intent(this, KeyboardActivity::class.java))
        }
        Tile(r2, R.drawable.lc_monitor_up, "Send", "clipboard → PC") { clipToPc() }
        Tile(r2, R.drawable.lc_monitor_down, "Receive", "clipboard ← PC") {
            Engine.control?.requestClipboard() ?: toast("Connect first")
        }
        // ecranul PC-ului pe telefon: ascuns până e gata (ScreenActivity rămâne în cod)
        val r3 = row(root, 6)
        Tile(r3, R.drawable.lc_lock, "Lock PC", "lock the PC screen") {
            val c = Engine.control
            if (c == null || !c.connected) toast("Not connected to the PC yet") else { c.lockPc(); toast("Locking the PC…") }
        }

        // ---- întârziere
        sectionTitle(root, "SCREEN ROTATION (WHOLE PHONE)")
        val rot = card(root, 6)
        val rr = row(rot, 0)
        val rotUi = mapOf(
            Rotation.AUTO to ("" to R.drawable.lc_rotate_cw), 0 to ("" to R.drawable.lc_arrow_up),
            1 to ("" to R.drawable.lc_arrow_right), 2 to ("" to R.drawable.lc_arrow_down), 3 to ("" to R.drawable.lc_arrow_left),
        )
        rotChips = Rotation.modes.map { (m, _) ->
            val (l, ic) = rotUi[m]!!
            m to chip(rr, l, ic) { rotate(m) }
        }
        rotHint = text("", 12f, cSub).apply { setPadding(dp(4), dp(10), 0, 0) }
        rot.addView(rotHint)

        sectionTitle(root, "LATENCY")
        val lat = card(root, 6)
        val pr = row(lat, 0)
        autoChip = chip(pr, "Auto", R.drawable.lc_activity) { setAuto(true) }
        presetChips = presets.map { (ic, n, ms) -> ms to chip(pr, n, ic) { setBuffer(ms) } }
        bufLabel = text("", 13f, cSub).apply { setPadding(dp(4), dp(12), 0, 0) }
        lat.addView(bufLabel)
        bufBar = slider(295, { p -> onBuffer(p + 5) }, { setAuto(false); save() })
        lat.addView(bufBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        lat.addView(text("Auto measures your Wi-Fi and picks the smallest buffer without stutter. Manual: smaller = faster.", 12f, cSub).apply { setPadding(dp(4), dp(4), 0, 0) })

        // ---- detalii
        details = text("", 12f, cText).apply { typeface = Typeface.MONOSPACE }
        collapsible(root, "Connection details", R.drawable.lc_activity, false, "openDetails").addView(details)

        // ---- previzualizarea widget-ului (încărcat exact ca în launcher; dacă e o eroare, o arătăm)
        widgetBox = collapsible(root, "Widget", R.drawable.lc_smartphone, false, "openWidget")

        // ---- avansate
        advanced = collapsible(root, "Advanced settings", R.drawable.lc_settings, false, "openAdvanced")
        advanced.addView(toggleRow("Auto-connect on open", "auto"))
        advanced.addView(text("Mic: codec", 13f, cSub).apply { setPadding(dp(4), dp(14), 0, dp(6)) })
        val cr = row(advanced, 0)
        codecChips = listOf(
            Protocol.CODEC_OPUS to chip(cr, "Opus") { micCodec = Protocol.CODEC_OPUS; micSettingsChanged() },
            Protocol.CODEC_PCM16 to chip(cr, "PCM") { micCodec = Protocol.CODEC_PCM16; micSettingsChanged() },
        )
        brLabel = text("", 13f, cSub).apply { setPadding(dp(4), dp(14), 0, 0) }
        advanced.addView(brLabel)
        brBar = slider(bitrates.size - 1, { p -> brLabel.text = "Mic: Opus bitrate ${bitrates[p]} kbps" }, { micSettingsChanged() })
        advanced.addView(brBar)
        advanced.addView(text("Mic: packet size", 13f, cSub).apply { setPadding(dp(4), dp(14), 0, dp(6)) })
        val fr = row(advanced, 0)
        frameChips = listOf(25, 50, 100, 200).map { f -> f to chip(fr, "${f / 10f} ms") { micFrame = f; micSettingsChanged() } }
        advanced.addView(text("Theme", 13f, cSub).apply { setPadding(dp(4), dp(14), 0, dp(6)) })
        val tr = row(advanced, 0)
        Themes.all.forEachIndexed { i, p ->
            val v = chip(tr, p.name) { Themes.set(this, i); recreate() }
            setChip(v, i == Themes.index(this))
        }
        advanced.addView(text("Codec and packet size for PC sound are set in the PC app.", 12f, cSub)
            .apply { setPadding(dp(4), dp(14), 0, 0) })

        setContentView(PullScrollView(this).apply {
            // sub bara de stare, nu peste ceas
            fitsSystemWindows = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF17191C.toInt(), 0xFF0C0D0F.toInt()))
            addView(root, ViewGroup.LayoutParams(-1, -2))
        })
    }

    // ------------------------------------------------------------------ setări

    private fun load() {
        ip.setText(prefs.getString("ip", ""))
        speaker = prefs.getBoolean("speaker", true)
        mic = prefs.getBoolean("mic", false)
        autoConnect = prefs.getBoolean("auto", false)
        micCodec = prefs.getInt("micCodec", Protocol.CODEC_OPUS)
        micFrame = prefs.getInt("micFrame", 50)
        brBar.progress = bitrates.indexOf(prefs.getInt("micBitrate", 64)).coerceAtLeast(0)
        brLabel.text = "Mic: Opus bitrate ${bitrates[brBar.progress]} kbps"
        bufBar.progress = prefs.getInt("buffer", 40) - 5
        autoBuf = prefs.getBoolean("bufAuto", true)
        onBuffer(bufBar.progress + 5)
        setAuto(autoBuf)
        refreshChips()
    }

    private fun save() {
        prefs.edit()
            .putString("ip", ip.text.toString().trim())
            .putBoolean("speaker", speaker)
            .putBoolean("mic", mic)
            .putInt("buffer", bufBar.progress + 5)
            .putBoolean("bufAuto", autoBuf)
            .putInt("micCodec", micCodec)
            .putInt("micBitrate", bitrates[brBar.progress])
            .putInt("micFrame", micFrame)
            .apply()
        StatusWidget.updateAll(applicationContext)
    }

    private fun refreshChips() {
        codecChips.forEach { (c, v) -> setChip(v, c == micCodec) }
        frameChips.forEach { (f, v) -> setChip(v, f == micFrame) }
        brBar.isEnabled = micCodec == Protocol.CODEC_OPUS
        brBar.alpha = if (brBar.isEnabled) 1f else 0.4f
    }

    private fun setAuto(on: Boolean) {
        autoBuf = on
        Engine.current?.cfg?.autoBuffer = on
        setChip(autoChip, on)
        presetChips.forEach { (p, v) -> setChip(v, !on && p == bufBar.progress + 5) }
        bufBar.alpha = if (on) 0.4f else 1f
        updateBufLabel()
        save()
    }

    private fun updateBufLabel() {
        if (!this::bufLabel.isInitialized) return
        bufLabel.text = if (autoBuf) {
            val t = Engine.current?.stats?.targetMs ?: 0
            if (t > 0) "Auto buffer: now $t ms" else "Auto buffer: calculated after connecting"
        } else "Playback buffer: ${bufBar.progress + 5} ms"
    }

    private fun setBuffer(ms: Int) {
        autoBuf = false
        Engine.current?.cfg?.autoBuffer = false
        setChip(autoChip, false)
        bufBar.alpha = 1f
        bufBar.progress = ms - 5
        onBuffer(ms)
        save()
    }

    private fun onBuffer(ms: Int) {
        presetChips.forEach { (p, v) -> setChip(v, !autoBuf && p == ms) }
        updateBufLabel()
        Engine.current?.cfg?.bufferMs = ms // se aplică imediat
    }

    private fun micSettingsChanged() {
        refreshChips()
        save()
        if (Engine.current != null && mic) connect()
    }

    private fun toggleMic() {
        if (!mic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingConnect = false
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }
        mic = !mic
        save()
        applyLive()
    }

    /** Pornirea/oprirea sunetului sau a microfonului se aplică imediat, chiar dacă ești conectat. */
    private fun applyLive() {
        if (Engine.current != null) connect()
        refresh()
    }

    private fun currentConfig() = Config(
        host = ip.text.toString().trim(),
        speaker = speaker,
        mic = mic,
        micCodec = micCodec,
        micBitrateKbps = bitrates[brBar.progress],
        micFrameTenthMs = micFrame,
        bufferMs = bufBar.progress + 5,
        name = Build.MODEL ?: "Android",
        pcName = prefs.getString("name_${ip.text.toString().trim()}", null),
    ).also { it.autoBuffer = autoBuf }

    // ------------------------------------------------------------------ acțiuni

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun toggle() {
        if (Engine.current != null) {
            Engine.stop(this)
            refresh()
        } else {
            connect()
        }
    }

    private fun clipToPc() {
        val c = Engine.control ?: return toast("Connect first")
        toast(ClipUtil.sendPhoneClipboard(this, c))
    }

    private fun connect() {
        save()
        val cfg = currentConfig()
        if (cfg.host.isEmpty()) return toast("Type the PC's IP or tap the magnifier")
        val need = mutableListOf<String>()
        if (cfg.mic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("askedNotif", false)
        ) {
            need += Manifest.permission.POST_NOTIFICATIONS
            prefs.edit().putBoolean("askedNotif", true).apply()
        }
        if (need.isNotEmpty()) {
            pendingConnect = true
            requestPermissions(need.toTypedArray(), 1)
            return
        }
        rememberPc(cfg.host)
        Engine.start(this, cfg)
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (requestCode == 2) {
            if (micOk) { mic = true; save(); applyLive() } else toast("Without microphone permission I can't send the microphone")
            return
        }
        if (!pendingConnect) return
        pendingConnect = false
        if (mic && !micOk) {
            Toast.makeText(this, "Without microphone permission I can only play PC sound", Toast.LENGTH_LONG).show()
            mic = false
        }
        connect()
    }

    private fun discover() {
        toast("Looking for PCs on the network…")
        Thread {
            val found = runCatching { Streamer.discover() }.getOrDefault(emptyList())
            ui.post {
                found.forEach { (a, n) -> pcName(a, n) }
                when {
                    found.isEmpty() -> Toast.makeText(
                        this, "No PC found. Start Garda on the PC and check you're on the same Wi-Fi.",
                        Toast.LENGTH_LONG
                    ).show()
                    found.size == 1 -> { ip.setText(found[0].first); toast("Found: ${found[0].second}") }
                    else -> Sheet(this).title("Choose the PC").apply {
                        for ((addr, n) in found) item(R.drawable.lc_monitor, n, addr) { ip.setText(addr); save() }
                    }.show()
                }
                save()
            }
        }.start()
    }

    // ------------------------------------------------------------------ PC-uri ținute minte

    private fun recent(): List<String> =
        prefs.getString("recent", "")!!.split(';').filter { it.isNotBlank() }

    private fun pcName(addr: String, name: String) = prefs.edit().putString("name_$addr", name).apply()

    private fun rememberPc(addr: String) {
        val l = (listOf(addr) + recent().filter { it != addr }).take(8)
        prefs.edit().putString("recent", l.joinToString(";")).apply()
    }

    private fun showRecent() {
        val l = recent()
        if (l.isEmpty()) return toast("No PC yet. It appears here after the first connection.")
        val sh = Sheet(this).title("Recent PCs")
        l.forEachIndexed { i, a -> sh.item(R.drawable.lc_monitor, prefs.getString("name_$a", null) ?: a, if (prefs.contains("name_$a")) a else null) { ip.setText(l[i]) } }
        sh.gap().item(R.drawable.lc_trash_2, "Clear list", danger = true) { prefs.edit().remove("recent").apply() }
        sh.show()
    }

    // ------------------------------------------------------------------ stare

    /**
     * Rotire din aplicație. Dacă lipsește permisiunea, explicăm pașii: pe Android 13+ aplicațiile
     * instalate din APK au permisiunea „Afișare peste alte aplicații” blocată până o deblochezi manual.
     */
    private fun rotate(m: Int) {
        if (m == Rotation.AUTO || Rotation.canDraw(this)) {
            Rotation.set(this, m)
            refresh()
            return
        }
        val steps = if (Build.VERSION.SDK_INT >= 33)
            "Android blocks this permission for apps installed from an APK. Unlock it once:\n\n" +
                "1. Tap \"App info\" below.\n" +
                "2. Top right tap ⋮ (three dots) › \"Allow restricted settings\" and confirm with PIN/fingerprint.\n" +
                "3. Come back here, tap rotation again, then enable \"Display over other apps\"."
        else "Enable \"Display over other apps\" for Garda, then tap rotation again."
        Sheet(this).title("Rotation permission")
            .view(TextView(this).apply { text = steps; textSize = 14f; setTextColor(0xCCFFFFFF.toInt()); setPadding(dp(6), 0, dp(6), dp(14)) })
            .item(R.drawable.lc_info, "App info", chevron = true) {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
            .item(R.drawable.lc_layout_grid, "Display over other apps", chevron = true) { startActivity(Rotation.permissionIntent(this)) }
            .show()
    }

    private fun refreshRotation() {
        val ok = Rotation.canDraw(this)
        val cur = if (ok) Rotation.current(this) else Int.MIN_VALUE
        rotChips.forEach { (m, v) -> setChip(v, m == cur) }
        val name = when (cur) { Rotation.AUTO -> "auto-rotate"; 0 -> "vertical"; 1 -> "landscape (90°)"; 2 -> "flipped (180°)"; 3 -> "landscape (270°)"; else -> "auto-rotate" }
        rotHint.text = if (ok) "Now: $name. Applies to the whole phone; you can add the \"Flip screen\" tile to Quick Settings."
        else "The first time, Android asks for \"Display over other apps\" for Garda."
    }

    private fun refreshWidgetPreview() {
        if (!this::widgetBox.isInitialized || widgetBox.visibility != View.VISIBLE) return
        val now = System.currentTimeMillis()
        if (now - widgetShownAt < 2000) return
        widgetShownAt = now
        widgetBox.removeAllViews()
        try {
            val host = android.widget.FrameLayout(this)
            val v = StatusWidget.buildViews(this).apply(this, host)
            widgetBox.addView(v, LinearLayout.LayoutParams(-1, dp(230)))
            widgetBox.addView(text("This is the widget. Add it by long-pressing your home screen › Widgets › Garda.", 12f, cSub)
                .apply { setPadding(dp(4), dp(10), 0, 0) })
        } catch (e: Throwable) {
            widgetBox.addView(text("Error loading the widget:\n${e.javaClass.simpleName}: ${e.message}\n${e.cause?.message ?: ""}", 12f, cRed)
                .apply { setTextIsSelectable(true) })
        }
    }

    private fun refresh() {
        refreshRotation()
        refreshWidgetPreview()
        val s = Engine.current
        tileSpeaker.setActive(speaker, if (speaker) "on phone" else "off")
        tileMic.setActive(mic, if (mic) "to PC" else "off")

        if (s == null) {
            dot.setTextColor(cGray)
            stTitle.text = "Disconnected"
            val host = ip.text.toString().trim()
            stSub.text = if (host.isEmpty()) "Tap the magnifier to find your PC" else Engine.pcLabel(this).let { if (it == host) host else "$it · $host" }
            pcBox.visibility = View.VISIBLE
            btnConnect.text = "Connect"
            btnConnect.setTextColor(th.onAccent)
            btnConnect.background = clickable(G, 28)
            btnConnect.setTextColor(Color.WHITE)
            hero.background = round(CARD, 20, 0x1FFFFFFF)
            details.text = "Not connected."
            return
        }

        updateBufLabel()
        val st = s.stats
        st.movedTo?.let { newIp ->
            st.movedTo = null
            ip.setText(newIp)
            s.cfg.pcName?.let { pcName(newIp, it) }
            rememberPc(newIp)
            Toast.makeText(this, "The PC has a new IP: $newIp (saved)", Toast.LENGTH_LONG).show()
        }
        pcBox.visibility = View.GONE
        btnConnect.text = "Disconnect"
        btnConnect.setTextColor(cText)
        btnConnect.background = clickable(0xFF2A2B30.toInt(), 28, cRed)
        // conectat: cardul de stare devine verde Garda
        hero.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF17996A.toInt(), 0xFF0E6A47.toInt())).apply { cornerRadius = dp(20).toFloat() }

        val noAnswer = System.currentTimeMillis() - maxOf(st.lastPong, st.startedAt) > 3000
        val pc = Engine.pcLabel(this)
        when {
            st.lastPong == 0L && !noAnswer -> {
                dot.setTextColor(cAmber); stTitle.text = "Connecting…"; stSub.text = pc
            }
            noAnswer -> {
                dot.setTextColor(cAmber)
                stTitle.text = if (st.searching) "Looking for the PC…" else "The PC isn't responding"
                stSub.text = "Start Garda on the PC · same Wi-Fi"
            }
            else -> {
                dot.setTextColor(cGreen)
                stTitle.text = "Connected"
                stSub.text = "$pc · ${"%.0f".format(st.rttMs)} ms" + if (s.cfg.speaker && st.output != "—") " · ${st.output}" else ""
            }
        }

        val sb = StringBuilder()
        st.error?.let { sb.append("").append(it).append('\n') }
        sb.append("PC:        ").append(st.currentHost).append('\n')
        sb.append("Ping:      ").append(if (st.rttMs < 0) "—" else "%.1f ms".format(st.rttMs)).append('\n')
        if (s.cfg.speaker) {
            val silent = st.lastRx == 0L || System.currentTimeMillis() - st.lastRx > 1500
            sb.append("Sound:     ").append(if (silent) "waiting for sound…" else st.rxFormat).append('\n')
            sb.append("Output:    ").append(st.output).append('\n')
            sb.append("Buffer:    %.0f ms  (target %d ms%s)\n".format(st.bufferedMs, st.targetMs, if (s.cfg.autoBuffer) ", auto" else ""))
            sb.append("Packets:   %d  (lost %d)\n".format(st.rxPackets, st.lost))
            sb.append("Gaps:      %d   dropped: %d   restarts: %d\n".format(st.underruns, st.dropped, st.restarts))
        }
        if (s.cfg.mic) sb.append("Mic:       ").append(st.micPackets).append(" packets sent\n")
        sb.append("Keyboard:  ").append(if (Engine.control?.connected == true) "gata" else "connecting…")
        details.text = sb
    }
}
