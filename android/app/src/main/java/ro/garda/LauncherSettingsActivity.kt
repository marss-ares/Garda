package ro.garda

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Setările launcher-ului: ecran principal, Tandem, favorite, aspect. */
class LauncherSettingsActivity : Activity() {
    private val th by lazy { Themes.current(this) }
    private val lp by lazy { getSharedPreferences("launcher", MODE_PRIVATE) }
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = intent.getStringExtra("page")
        Themes.applyBars(this, th)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun round(c: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(c); cornerRadius = 12 * d; stroke?.let { setStroke(dp(1), it) }
    }

    private fun rr(c: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(c); cornerRadius = radiusDp * d; stroke?.let { setStroke(dp(1), it) }
    }

    private fun clickable(c: Int, stroke: Int? = null) =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, stroke), round(Color.WHITE))

    private fun text(s: String, size: Float, color: Int = th.text, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    // ---- pagini: lista de categorii, apoi o categorie deschisă
    private var page: String? = null
    private val CARD = 0xFF1C1D21.toInt()
    private val G get() = Accent.c(this)

    /** Categoriile din pagina principală: titlu (= numele secțiunii), iconiță, culoare, descriere. */
    private val categories = listOf(
        listOf("Home screen", R.drawable.lc_smartphone, 0xFF13885B, "Default launcher, alphabet bar"),
        listOf("Appearance", R.drawable.lc_palette, 0xFF8E5BFF, "Sizes, icon shape, animations, theme"),
        listOf("Gestures (draw on the home screen)", R.drawable.lc_sparkles, 0xFFFF8A3D, "Circle, triangle, check…"),
        listOf("Action button (bottom right)", R.drawable.lc_globe, 0xFF3D8BFF, "Tap, swipe up, swipe left"),
        listOf("Home screen widgets", R.drawable.lc_layout_grid, 0xFF2BB6C9, "Now playing, weather, countdowns"),
        listOf("Favorites", R.drawable.lc_star, 0xFFE8B23A, "Order and remove"),
        listOf("Hidden apps", R.drawable.lc_eye_off, 0xFF7A7F88, "Apps not shown in the list"),
        listOf("Screen (broken top area)", R.drawable.lc_move_vertical, 0xFFE0565B, "Use only the bottom, pull down"),
        listOf("Permissions", R.drawable.lc_shield_check, 0xFF34A853, "Everything Garda can use on your phone"),
        listOf("Tandem · link with the PC", R.drawable.lc_monitor, 0xFF13885B, "PC sound, mic, keyboard, clipboard"),
    )

    /** Secțiunea se vede doar în pagina ei; în rest e construită „în gol” (nu apare). */
    private fun section(title: String, icon: Int): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rr(CARD, 20, 0x1FFFFFFF)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        if (page == title) root.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        return c
    }

    private fun header() {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(14)) }
        if (page == null) {
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_launcher_foreground)
                background = GradientDrawable().apply { setColor(G); cornerRadius = 12 * d }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(text("Settings", 26f).apply { typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL) })
            t.addView(text("Garda launcher", 13f, th.sub))
            r.addView(t)
        } else {
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_chevron_left); imageTintList = ColorStateList.valueOf(th.text)
                setPadding(dp(10), dp(10), dp(10), dp(10)); background = clickable(CARD)
                setOnClickListener { page = null; build() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
            r.addView(text(page!!.substringBefore(" (").substringBefore(" ·"), 22f).apply {
                typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
            })
        }
        root.addView(r)
    }

    /** Pagina principală: categoriile, ca rânduri mari cu iconiță colorată. */
    private fun menu() {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rr(CARD, 22, 0x1FFFFFFF); setPadding(dp(6), dp(6), dp(6), dp(6)) }
        for ((i, c) in categories.withIndex()) {
            val title = c[0] as String
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, rr(Color.WHITE, 16))
                setOnClickListener { page = title; build() }
            }
            r.addView(ImageView(this).apply {
                setImageResource(c[1] as Int); imageTintList = ColorStateList.valueOf(Color.WHITE)
                setPadding(dp(9), dp(9), dp(9), dp(9))
                background = GradientDrawable().apply { setColor((c[2] as Long).toInt()); cornerRadius = 12 * d }
            }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(text(title.substringBefore(" (").substringBefore(" ·"), 16f))
            t.addView(text(c[3] as String, 12f, th.sub))
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply { setImageResource(R.drawable.lc_chevron_right); imageTintList = ColorStateList.valueOf(th.dim) },
                LinearLayout.LayoutParams(dp(18), dp(18)))
            card.addView(r)
            if (i < categories.size - 1) card.addView(View(this).apply { setBackgroundColor(0x14FFFFFF) },
                LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(66); marginEnd = dp(12) })
        }
        root.addView(card)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        build()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page != null) { page = null; build() } else super.onBackPressed()
    }

    private fun action(parent: LinearLayout, label: String, icon: Int, onClick: () -> Unit) {
        parent.addView(text(label, 15f).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = clickable(0xFF26272C.toInt())
            setCompoundDrawablesRelative(resources.getDrawable(icon, theme).mutate().apply { setTint(th.text); setBounds(0, 0, dp(18), dp(18)) }, null, null, null)
            compoundDrawablePadding = dp(12)
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    private val ON = 0xFF34C759.toInt()
    private val OFF = 0xFF5A5E66.toInt()

    /** Comutator propriu, bine vizibil: verde = pornit, gri = oprit. */
    private fun toggle(on: Boolean): FrameLayout {
        val f = FrameLayout(this)
        f.background = GradientDrawable().apply { setColor(if (on) ON else OFF); cornerRadius = 15 * d }
        val knob = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            elevation = 2 * d
            translationX = if (on) 22 * d else 0f
        }
        f.addView(knob, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(3) })
        return f
    }

    private fun setToggle(f: FrameLayout, on: Boolean) {
        (f.background as GradientDrawable).setColor(if (on) ON else OFF)
        f.getChildAt(0).animate().translationX(if (on) 22 * d else 0f).setDuration(150).start()
    }

    /** Rând cu iconiță (opțional), titlu, subtitlu (opțional) și comutator; tot rândul se poate atinge. */
    private fun switch(parent: LinearLayout, label: String, key: String, def: Boolean, icon: Int? = null,
                       subtitle: ((Boolean) -> String)? = null, onChange: (Boolean) -> Unit = {}) {
        var on = lp.getBoolean(key, def)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        if (icon != null) row.addView(ImageView(this).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(th.text)
        }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(label, 15f))
        val sub = subtitle?.let { text(it(on), 12f, th.sub).also { t -> texts.addView(t) } }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val t = toggle(on)
        row.addView(t, LinearLayout.LayoutParams(dp(52), dp(30)).apply { marginStart = dp(12) })
        row.background = clickable(Color.TRANSPARENT)
        row.setOnClickListener {
            on = !on
            lp.edit().putBoolean(key, on).apply()
            setToggle(t, on)
            sub?.text = subtitle?.invoke(on)
            row.postDelayed({ onChange(on) }, 160)
        }
        parent.addView(row)
    }

    private fun chips(parent: LinearLayout, items: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEachIndexed { i, (label, on) ->
            row.addView(text(label, 13f, if (on) th.text else th.sub).apply {
                gravity = Gravity.CENTER; isSingleLine = true
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = clickable(if (on) th.accentBg else th.tile, if (on) th.accent else null)
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    /** Titlu, apoi data și ora. */
    private fun addCountdown() {
        val sh = Sheet(this).title("Countdown", "Then pick the date and time")
        val input = sh.input("", "What are you waiting for? (e.g. Holiday)")
        sh.buttons("Cancel" to {}, "Pick date" to {
            val title = input.text.toString().trim().ifEmpty { "Event" }
            val c = java.util.Calendar.getInstance()
            android.app.DatePickerDialog(this, { _, y, m, day ->
                android.app.TimePickerDialog(this, { _, h, min ->
                    c.set(y, m, day, h, min, 0)
                    Countdowns.add(this, title, c.timeInMillis)
                    build()
                }, 9, 0, true).show()
            }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
        })
        sh.show()
    }

    /** Alege ce face un gest al butonului: o acțiune sau o aplicație. */
    private fun chooseAction(gesture: String, title: String) = chooseActionFor(title) { Actions.set(this, gesture, it) }

    /** Alegi o acțiune (sau o aplicație) și o salvezi cu [save]. */
    private fun chooseActionFor(title: String, save: (String) -> Unit) {
        val sh = Sheet(this).title(title)
        for (a in Actions.all) {
            val (label, icon) = Actions.describe(this, a.id)
            sh.item(icon, label) { save(a.id); build() }
        }
        sh.item(R.drawable.lc_layout_grid, "Open an app…", chevron = true) {
            val apps = AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.visible(this)
            val s2 = Sheet(this).title("Choose app")
            for (ap in apps) s2.item(0, ap.label, drawable = ap.icon) { save("app:" + ap.key); build() }
            s2.show()
        }
        sh.show()
    }

    private var preview: FrameLayout? = null

    /** Rând cu titlu, valoare și slider; schimbarea se vede imediat în previzualizare. */
    private fun slider(parent: LinearLayout, label: String, key: String, def: Int, min: Int, max: Int, unit: String) {
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(4), dp(12), dp(4), 0) }
        head.addView(text(label, 14f), LinearLayout.LayoutParams(0, -2, 1f))
        val v = text("", 14f, th.sub)
        head.addView(v)
        parent.addView(head)
        val cur = lp.getInt(key, def).coerceIn(min, max)
        v.text = "$cur $unit"
        parent.addView(android.widget.SeekBar(this).apply {
            this.max = max - min
            progress = cur - min
            progressTintList = ColorStateList.valueOf(ON)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                    val x = p + min
                    v.text = "$x $unit"
                    lp.edit().putInt(key, x).apply()
                    refreshPreview()
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        })
    }

    /** Un ecran principal în miniatură, cu valorile curente (la mărime reală). */
    private fun refreshPreview() {
        val box = preview ?: return
        box.removeAllViews()
        val st = HomeStyle(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(st.side), dp(16), dp(24), dp(12)) }
        if (st.clockSize > 0) col.addView(TextView(this).apply {
            text = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            textSize = st.clockSize.toFloat(); setTextColor(Color.WHITE); typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL)
            includeFontPadding = false
        })
        if (st.showDate) col.addView(TextView(this).apply {
            text = java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.ENGLISH).format(java.util.Date()).replaceFirstChar { it.uppercase() }
            textSize = st.dateSize.toFloat(); setTextColor(0xCCFFFFFF.toInt())
        })
        col.addView(View(this), LinearLayout.LayoutParams(-1, 0, st.align.toFloat().coerceAtLeast(0.001f)))
        val favs = AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.favorites(this).take(5)
        val demo = if (favs.isEmpty()) listOf("Phone", "Messages", "Chrome").map { it to null } else favs.map { it.label to it.icon }
        for ((label, icon) in demo) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(st.spacing), 0, dp(st.spacing)) }
            if (st.iconSize > 0) r.addView(ImageView(this).apply {
                if (icon != null) setImageDrawable(icon) else background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66FFFFFF) }
            }, LinearLayout.LayoutParams(dp(st.iconSize), dp(st.iconSize)).apply { marginEnd = dp(16) })
            r.addView(TextView(this).apply { text = label; textSize = st.textSize.toFloat(); setTextColor(Color.WHITE); typeface = st.typeface(); isSingleLine = true })
            col.addView(r)
        }
        col.addView(View(this), LinearLayout.LayoutParams(-1, 0, (100 - st.align).toFloat().coerceAtLeast(0.001f)))
        box.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun build() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(20), dp(16), dp(32)) }
        // ecran stricat sus: pagina începe mai jos
        HomeStyle.topOffsetPx(this).takeIf { it > 0 }?.let { root.addView(View(this), LinearLayout.LayoutParams(-1, it)) }
        header()
        if (page == null) menu()

        val home = section("Home screen", R.drawable.lc_smartphone)
        if (DefaultHome.isDefault(this)) {
            home.addView(text("Garda is your home screen.", 14f, th.text).apply {
                setCompoundDrawablesRelative(resources.getDrawable(R.drawable.lc_check, theme).mutate().apply { setTint(th.accent); setBounds(0, 0, dp(18), dp(18)) }, null, null, null)
                compoundDrawablePadding = dp(10)
            })
        } else {
            home.addView(text("Garda is not your home screen yet. Tap below and choose Garda.", 13f, th.sub))
            action(home, "Set Garda as home screen", R.drawable.lc_check) { DefaultHome.request(this) }
        }

        home.addView(text("Alphabet bar (right edge)", 13f, th.sub).apply { setPadding(0, dp(12), 0, 0) })
        val mode = lp.getString("alphaMode2", "letter")
        chips(home, listOf("Letter apps (Niagara)" to (mode != "list"), "Full list" to (mode == "list"))) {
            lp.edit().putString("alphaMode2", if (it == 0) "letter" else "list").apply(); build()
        }
        home.addView(text(if (mode == "list") "Slide on the letters and the full app list scrolls to that letter; then tap the app."
            else "Slide on the letters: the letters curve around your finger and only that letter's apps show on the left. Slide onto an app and lift to open it, or lift on the letter and tap.", 12f, th.sub)
            .apply { setPadding(0, dp(6), 0, 0) })
        switch(home, "Alphabet follows your finger", "alphaFollow2", false, R.drawable.lc_move_vertical,
            { if (it) "Put your finger anywhere on the edge: the letters center there, small moves reach all of them" else "Letters stay in a fixed place" })
        slider(home, "Alphabet height", "alphaHeight2", 55, 25, 100, "%")
        slider(home, "Letter apps start at (from the top)", "panelTop", 30, 10, 60, "%")
        slider(home, "Finger distance per letter (higher = calmer)", "alphaSlow", 200, 100, 400, "%")
        slider(home, "Alphabet touch area (from the right edge)", "alphaTouch", 34, 16, 120, "dp")
        slider(home, "Alphabet position (top → bottom)", "alphaPos2", 100, 0, 100, "%")

        val tandem = section("Tandem · link with the PC", R.drawable.lc_monitor)
        tandem.addView(text("PC sound on the phone, phone mic on the PC, phone as keyboard, clipboard and screen rotation.", 13f, th.sub))
        switch(tandem, "Tandem mode", "tandem", false, R.drawable.lc_monitor,
            { if (it) "On · the Tandem icon appears at the bottom of the home screen" else "Off · tap to turn on" }) { build() }
        if (lp.getBoolean("tandem", false)) {
            action(tandem, "Open Tandem", R.drawable.lc_monitor_up) { startActivity(Intent(this, TandemActivity::class.java)) }
        }

        val wd = section("Home screen widgets", R.drawable.lc_layout_grid)
        if (!Notifs.hasAccess(this)) {
            wd.addView(text("For now playing and notifications in the list, Garda needs \"Notification access\". " +
                "If Android says \"restricted setting\": App info › ⋮ › Allow restricted settings, then try again.", 13f, th.sub))
            action(wd, "Allow notification access", R.drawable.lc_bell) { startActivity(Notifs.accessIntent()) }
            action(wd, "App info", R.drawable.lc_info) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
        }
        switch(wd, "Now playing", "wMedia", true, R.drawable.lc_music)
        switch(wd, "Notifications under favorite apps", "wNotifs", true, R.drawable.lc_bell)
        switch(wd, "Next alarm", "wAlarm", true, R.drawable.lc_alarm_clock)
        switch(wd, "Weather", "wWeather", true, R.drawable.lc_cloud_sun)
        val cityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val city = android.widget.EditText(this).apply {
            hint = "City (e.g. London)"; setText(Weather.city(this@LauncherSettingsActivity))
            setTextColor(th.text); setHintTextColor(th.dim); isSingleLine = true; textSize = 15f
            background = round(th.tile); setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        cityRow.addView(city, LinearLayout.LayoutParams(0, -2, 1f))
        cityRow.addView(text("Save", 14f).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10)); background = clickable(th.accentBg, th.accent)
            setOnClickListener {
                lp.edit().putString("weatherCity", city.text.toString().trim()).apply()
                Weather.refresh(this@LauncherSettingsActivity, true) {
                    val w = Weather.now
                    android.widget.Toast.makeText(this@LauncherSettingsActivity,
                        if (w != null) "Weather: ${w.city}, ${w.temp}°" else "City not found or no internet", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        wd.addView(cityRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // numărători inverse
        wd.addView(text("Countdowns", 13f, th.sub).apply { setPadding(0, dp(14), 0, 0) })
        Countdowns.all(this).forEachIndexed { i, c ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            r.addView(text("${c.title} · ${java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.ENGLISH).format(java.util.Date(c.at))}", 14f),
                LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_x); imageTintList = ColorStateList.valueOf(th.sub)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(0xFF26272C.toInt())
                setOnClickListener { Countdowns.remove(this@LauncherSettingsActivity, i); build() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            wd.addView(r)
        }
        action(wd, "Add countdown", R.drawable.lc_hourglass) { addCountdown() }

        // widget-uri din alte aplicații
        wd.addView(text("App widgets", 13f, th.sub).apply { setPadding(0, dp(14), 0, 0) })
        val lpr = getSharedPreferences("launcher", MODE_PRIVATE)
        val ids = lpr.getString("widgets", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        for (id in ids) {
            val info = awm.getAppWidgetInfo(id)
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            r.addView(text(info?.loadLabel(packageManager) ?: "Missing widget", 14f), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_trash_2); imageTintList = ColorStateList.valueOf(th.sub)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(0xFF26272C.toInt())
                setOnClickListener {
                    runCatching { android.appwidget.AppWidgetHost(this@LauncherSettingsActivity, LauncherActivity.WIDGET_HOST_ID).deleteAppWidgetId(id) }
                    lpr.edit().putString("widgets", ids.filter { it != id }.joinToString(",")).apply()
                    build()
                }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            wd.addView(r)
        }
        action(wd, "Add widget (any app, including Garda)", R.drawable.lc_plus) {
            startActivity(Intent(this, LauncherActivity::class.java).putExtra(LauncherActivity.EXTRA_ADD_WIDGET, true))
        }

        val ab = section("Action button (bottom right)", R.drawable.lc_sparkles)
        ab.addView(text("The round button on the home screen does something for each gesture. Tap a row to choose.", 13f, th.sub))
        for ((g, gName) in Actions.gestures) {
            val (label, icon) = Actions.describe(this, Actions.get(this, g))
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12)); background = clickable(0xFF26272C.toInt())
                setOnClickListener { chooseAction(g, gName) }
            }
            r.addView(text(gName, 14f, th.sub), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply { Actions.setIcon(this, Actions.get(this@LauncherSettingsActivity, g), th.text) },
                LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
            r.addView(text(label, 14f))
            ab.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        ab.addView(text("Hold the button without moving to see what each direction does.", 12f, th.sub).apply { setPadding(0, dp(10), 0, 0) })
        slider(ab, "Button size (also the Tandem chip)", "actionSize2", 48, 40, 88, "dp")
        ab.addView(text("Button icon", 13f, th.sub).apply { setPadding(0, dp(12), 0, 0) })
        val icons = listOf("garda" to "Garda", "tap" to "Tap action", "lc_sparkles" to "Sparkles", "lc_search" to "Search", "lc_globe" to "Globe", "lc_zap" to "Zap")
        val curIcon = lp.getString("actionIcon", "garda")
        chips(ab, icons.take(3).map { it.second to (it.first == curIcon) }) { lp.edit().putString("actionIcon", icons[it].first).apply(); build() }
        chips(ab, icons.drop(3).map { it.second to (it.first == curIcon) }) { lp.edit().putString("actionIcon", icons[it + 3].first).apply(); build() }

        // ecran stricat sus: folosești doar partea de jos
        val scr = section("Screen (broken top area)", R.drawable.lc_move_vertical)
        scr.addView(text("If the top of your screen can't be seen, Garda can use only the bottom part: home, app list, quick settings and this page start lower.", 13f, th.sub))
        slider(scr, "Ignored top area", "usableTop", 0, 0, 85, "%")
        switch(scr, "Pull down to lower the screen", "reach", false, R.drawable.lc_arrow_down,
            { if (it) "On the home screen pull down and the whole screen follows your finger" else "Off" })
        switch(scr, "Snap back when you lift your finger", "reachSnap", false, R.drawable.lc_rotate_ccw,
            { if (it) "The screen goes back up as soon as you lift your finger" else "Stays down so you can tap, returns after 10 s or on Back" })

        // toate permisiunile într-un loc
        val perm = section("Permissions", R.drawable.lc_shield_check)
        perm.addView(text("Tap a row to allow it. Green = allowed. If Android says a setting is restricted, open App info › ⋮ › Allow restricted settings first.", 13f, th.sub))
        val nmgr = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        val pmgr = getSystemService(POWER_SERVICE) as android.os.PowerManager
        fun runtime(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        fun permRow(icon: Int, title: String, why: String, ok: Boolean, grant: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12)); background = clickable(0xFF26272C.toInt())
                setOnClickListener { runCatching { grant() } }
            }
            r.addView(ImageView(this).apply {
                setImageResource(icon); imageTintList = ColorStateList.valueOf(Color.WHITE)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (ok) Accent.c(this@LauncherSettingsActivity) else 0xFF3A3B41.toInt()) }
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(text(title, 15f))
            t.addView(text(why, 12f, th.sub))
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(text(if (ok) "Allowed" else "Allow", 13f, if (ok) 0xFF34C759.toInt() else th.text).apply {
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply { setColor(if (ok) 0x2234C759 else 0x22FFFFFF); cornerRadius = 12 * d }
            })
            perm.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        fun open(action: String, pkg: Boolean = false) =
            startActivity(Intent(action).apply { if (pkg) data = android.net.Uri.parse("package:$packageName") })
        permRow(R.drawable.lc_smartphone, "Default home app", "Garda opens when you press Home", DefaultHome.isDefault(this)) { DefaultHome.request(this) }
        permRow(R.drawable.lc_bell, "Notification access", "Music button and player, notification counts", Notifs.hasAccess(this)) { startActivity(Notifs.accessIntent()) }
        permRow(R.drawable.lc_layout_grid, "Display over other apps", "Flip / rotate the whole screen", Rotation.canDraw(this)) { startActivity(Rotation.permissionIntent(this)) }
        permRow(R.drawable.lc_sun_medium, "Modify system settings", "Brightness slider in quick settings", android.provider.Settings.System.canWrite(this)) {
            open(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, true)
        }
        permRow(R.drawable.lc_moon, "Do not disturb access", "Do not disturb and silent mode in quick settings", nmgr.isNotificationPolicyAccessGranted) {
            open(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        }
        permRow(R.drawable.lc_wifi, "Location", "Shows the Wi-Fi name in quick settings (Android requires it)",
            runtime(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), 33)
        }
        permRow(R.drawable.lc_calendar, "Calendar", "Next events on the home screen and in quick settings", runtime(android.Manifest.permission.READ_CALENDAR)) {
            requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR), 31)
        }
        permRow(R.drawable.lc_mic, "Microphone", "Tandem: phone microphone on the PC", runtime(android.Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 32)
        }
        permRow(R.drawable.lc_bell, "Show notifications", "Tandem status while it runs", nmgr.areNotificationsEnabled()) {
            startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
        }
        permRow(R.drawable.lc_battery_charging, "No battery limits", "Tandem keeps sound going with the screen off", pmgr.isIgnoringBatteryOptimizations(packageName)) {
            open(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
        permRow(R.drawable.lc_info, "App info", "All other Android settings for Garda", true) { open(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }

        // aplicații ascunse
        val hid = section("Hidden apps", R.drawable.lc_eye_off)
        hid.addView(text("They don't appear in the list or search. You can also hide one by long-pressing it › Hide from list.", 13f, th.sub))
        val allApps = AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.apps
        val hiddenKeys = AppRepo.hidden(this)
        for (a in allApps.filter { it.key in hiddenKeys }) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            r.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
            r.addView(text(a.label, 15f).apply { isSingleLine = true }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_eye); imageTintList = ColorStateList.valueOf(th.text)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(0xFF26272C.toInt())
                setOnClickListener { AppRepo.setHidden(this@LauncherSettingsActivity, a, false); build() }
            }, LinearLayout.LayoutParams(dp(38), dp(38)))
            hid.addView(r)
        }
        action(hid, "Hide apps…", R.drawable.lc_eye_off) {
            val vis = allApps.filter { it.key !in AppRepo.hidden(this) }
            val sh = Sheet(this).title("Hide apps", "Tap the apps to hide")
            for (ap in vis) sh.item(0, ap.label, drawable = ap.icon) { AppRepo.setHidden(this, ap, true); build() }
            sh.show()
        }

        // gesturi desenate pe ecranul principal
        val gs = section("Gestures (draw on the home screen)", R.drawable.lc_sparkles)
        gs.addView(text("Draw a shape on an empty part of the home screen. When Garda recognizes it, the perfect shape flashes in green and the action runs.", 13f, th.sub))
        switch(gs, "Drawn gestures", "gestures", true, R.drawable.lc_sparkles, { if (it) "On" else "Off" })
        for (sh in Gestures.shapes) {
            val (label, icon) = Actions.describe(this, Gestures.action(this, sh.id))
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10)); background = clickable(0xFF26272C.toInt())
                setOnClickListener { chooseActionFor(sh.label) { Gestures.setAction(this@LauncherSettingsActivity, sh.id, it) } }
            }
            r.addView(text(sh.glyph, 22f).apply { gravity = Gravity.CENTER; minWidth = dp(36) })
            r.addView(text(sh.label, 14f, th.sub).apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply { Actions.setIcon(this, Gestures.action(this@LauncherSettingsActivity, sh.id), th.text) },
                LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
            r.addView(text(label, 14f))
            gs.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }

        // dosarul rapid (acțiunea „Quick folder”, pe un gest desenat sau pe butonul de acțiune)
        gs.addView(text("Quick folder: put the action “Quick folder” on a shape (e.g. square), then choose its apps here.", 13f, th.sub).apply { setPadding(0, dp(14), 0, 0) })
        action(gs, "Quick folder apps (${lp.getString("folderApps", "")!!.split('|').count { it.isNotBlank() }})", R.drawable.lc_folder) {
            val chosen = lp.getString("folderApps", "")!!.split('|').filter { it.isNotBlank() }.toMutableList()
            val sh = Sheet(this).title("Quick folder", "Tap to add or remove")
            for (ap in AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.visible(this)) {
                sh.toggle(0, ap.label, null, ap.key in chosen, ap.icon) { on ->
                    if (on) chosen += ap.key else chosen -= ap.key
                    lp.edit().putString("folderApps", chosen.joinToString("|")).apply()
                }
            }
            sh.onDismiss = { build() }
            sh.show()
        }

        val favs = section("Favorites", R.drawable.lc_history)
        favs.addView(text("Add an app by long-pressing it in the list (alphabet bar or search).", 13f, th.sub))
        for (a in AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.favorites(this)) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            r.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
            r.addView(text(a.label, 15f).apply { isSingleLine = true }, LinearLayout.LayoutParams(0, -2, 1f))
            fun btn(icon: Int, f: () -> Unit) = r.addView(ImageView(this).apply {
                setImageResource(icon); imageTintList = ColorStateList.valueOf(th.sub)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(0xFF26272C.toInt())
                setOnClickListener { f(); build() }
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) })
            btn(R.drawable.lc_arrow_up) { AppRepo.moveFavorite(this, a, -1) }
            btn(R.drawable.lc_arrow_down) { AppRepo.moveFavorite(this, a, +1) }
            btn(R.drawable.lc_x) { AppRepo.toggleFavorite(this, a) }
            favs.addView(r)
        }

        val look = section("Appearance", R.drawable.lc_palette)
        val packs = IconPacks.installed(this)
        val curPack = IconPacks.current(this)
        val curLabel = packs.firstOrNull { it.pkg == curPack }?.label ?: "App icons"
        action(look, "Icon pack: $curLabel", R.drawable.lc_layout_grid) {
            val sh = Sheet(this).title("Icon pack")
            sh.item(R.drawable.lc_smartphone, "App icons (default)", selected = curPack.isEmpty()) { IconPacks.set(this, ""); build() }
            for (p in packs) sh.item(0, p.label, drawable = runCatching { packageManager.getApplicationIcon(p.pkg) }.getOrNull(),
                selected = p.pkg == curPack) { IconPacks.set(this, p.pkg); build() }
            sh.item(R.drawable.lc_search, "Find packs on Play Store", chevron = true) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=icon pack&c=apps"))) }
            }
            sh.show()
        }
        switch(look, "Colors from your wallpaper", "wallColors", true, R.drawable.lc_palette,
            { if (it) "Buttons, letter circle and highlights take the main color of your wallpaper" else "Garda green" }) { Accent.reset(); build() }
        // culoarea setărilor rapide
        look.addView(text("Quick settings color", 13f, th.sub).apply { setPadding(0, dp(12), 0, 0) })
        val qc = lp.getString("qsColor", "wall")
        val qopts = listOf("wall" to "Wallpaper", "system" to "Phone theme", "custom" to "My color")
        chips(look, qopts.map { it.second to (it.first == qc) }) { lp.edit().putString("qsColor", qopts[it].first).apply(); build() }
        if (qc == "custom") {
            val cur = lp.getInt("qsCustom", 0xFFB8E6CF.toInt())
            val palette = listOf(0xFFB8E6CF, 0xFFA8D8FF, 0xFFC9C2FF, 0xFFFFC2E0, 0xFFFFD3B0, 0xFFFFF0A8, 0xFFD7F5A8, 0xFFE8EAED,
                0xFF7FD6B0, 0xFF6FB6FF, 0xFFA594FF, 0xFFFF8FB8, 0xFFFFA866, 0xFFFFDB4D, 0xFFB5E66B, 0xFF9AA0A6).map { it.toInt() }
            for (rowCols in palette.chunked(8)) {
                val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
                for (c in rowCols) r.addView(View(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); if (c == cur) setStroke(dp(3), Color.WHITE) }
                    setOnClickListener { lp.edit().putInt("qsCustom", c).apply(); build() }
                }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
                look.addView(r)
            }
        }

        look.addView(text("Icon shape", 13f, th.sub).apply { setPadding(0, dp(12), 0, 0) })
        val curShape = IconShape.current(this)
        chips(look, IconShape.shapes.take(3).map { it.second to (it.first == curShape) }) { IconShape.set(this, IconShape.shapes[it].first); build() }
        chips(look, IconShape.shapes.drop(3).map { it.second to (it.first == curShape) }) { IconShape.set(this, IconShape.shapes[it + 3].first); build() }

        // previzualizare live: schimbările se văd aici, fără să ieși pe ecranul principal
        look.addView(text("Preview", 13f, th.sub).apply { setPadding(0, dp(12), 0, dp(6)) })
        preview = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2B3A55.toInt(), 0xFF6B4E71.toInt())).apply { cornerRadius = 14 * d }
            clipToOutline = true
        }
        look.addView(preview, LinearLayout.LayoutParams(-1, dp(420)))
        refreshPreview()

        slider(look, "Text size", "favSize", 22, 12, 40, "sp")
        slider(look, "Icon size (0 = none)", "iconSize", 36, 0, 72, "dp")
        slider(look, "Spacing between apps", "favSpacing", 10, 0, 32, "dp")
        slider(look, "List position (top → center → bottom)", "favAlign", 100, 0, 100, "%")
        slider(look, "Left margin", "sidePad", 20, 0, 96, "dp")
        slider(look, "Clock size (0 = hidden)", "clockSize", 64, 0, 110, "sp")
        slider(look, "Date size", "dateSize", 15, 10, 28, "sp")
        slider(look, "Alphabet letter size", "letterSize", 10, 7, 20, "dp")
        switch(look, "App list looks like the home screen", "listSame", true, R.drawable.lc_layout_grid,
            { if (it) "Same text size, icon size, spacing and margin in the alphabet list" else "Set the app list separately" }) { build() }
        if (!lp.getBoolean("listSame", true)) {
            slider(look, "App list: text size", "listSize", 19, 12, 32, "sp")
            slider(look, "App list: icon size (0 = none)", "listIcon", 38, 0, 64, "dp")
            slider(look, "App list: spacing between apps", "listSpacing", 9, 0, 28, "dp")
        }
        switch(look, "Big letter bubble (top left)", "letterBubble", true, R.drawable.lc_circle,
            { if (it) "While you slide on the letters, the letter shows big in a circle" else "Off" })
        switch(look, "Sort apps by usage in each letter", "sortUsage", true, R.drawable.lc_activity,
            { if (it) "Under every letter, the apps you open most come first" else "Alphabetical" })

        look.addView(text("Animations", 13f, th.sub).apply { setPadding(0, dp(16), 0, 0) })
        slider(look, "Animation speed (0 = off)", "animSpeed", 100, 0, 300, "%")
        slider(look, "Action button animation: corner roundness", "morphRadius", 28, 0, 80, "dp")
        look.addView(text("Font weight", 13f, th.sub).apply { setPadding(0, dp(12), 0, 0) })
        val wsel = lp.getInt("favWeight", 1)
        chips(look, listOf("Thin", "Normal", "Bold").mapIndexed { i, n -> n to (i == wsel) }) { lp.edit().putInt("favWeight", it).apply(); build() }
        switch(look, "Date under the clock", "showDate", true, R.drawable.lc_history) { refreshPreview() }
        switch(look, "Letters on the home screen", "lettersHome", true, R.drawable.lc_sliders_horizontal,
            { if (it) "Always visible on the edge" else "Hidden on the home screen; they appear when you touch the edge or in the list" })
        look.addView(text("Theme (panels, lists, Tandem)", 13f, th.sub).apply { setPadding(0, dp(10), 0, 0) })
        val ti = Themes.index(this)
        chips(look, Themes.all.mapIndexed { i, p -> p.name to (i == ti) }) { Themes.set(this, it); recreate() }

        // fără salt automat la câmpul de text (orașul); titlul rămâne sus
        root.isFocusableInTouchMode = true
        root.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        root.requestFocus()
        setContentView(PullScrollView(this).apply {
            fitsSystemWindows = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF17191C.toInt(), 0xFF0C0D0F.toInt()))
            addView(root, ViewGroup.LayoutParams(-1, -2))
        })
    }
}
