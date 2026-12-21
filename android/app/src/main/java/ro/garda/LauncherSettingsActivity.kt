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
        Themes.applyBars(this, th)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun round(c: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(c); cornerRadius = 6 * d; stroke?.let { setStroke(dp(1), it) }
    }

    private fun clickable(c: Int, stroke: Int? = null) =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, stroke), round(Color.WHITE))

    private fun text(s: String, size: Float, color: Int = th.text, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun section(title: String, icon: Int): LinearLayout {
        root.addView(text(title.uppercase(), 12f, th.sub, true).apply {
            setPadding(dp(4), dp(20), 0, dp(6)); letterSpacing = 0.06f
            setCompoundDrawablesRelative(resources.getDrawable(icon, theme).mutate().apply { setTint(th.sub); setBounds(0, 0, dp(14), dp(14)) }, null, null, null)
            compoundDrawablePadding = dp(8)
        })
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(th.card); setPadding(dp(14), dp(12), dp(14), dp(12)) }
        root.addView(c, LinearLayout.LayoutParams(-1, -2))
        return c
    }

    private fun action(parent: LinearLayout, label: String, icon: Int, onClick: () -> Unit) {
        parent.addView(text(label, 15f).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = clickable(th.tile)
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
        val input = android.widget.EditText(this).apply { hint = "Ce aștepți? (ex. Vacanța)"; isSingleLine = true }
        android.app.AlertDialog.Builder(this)
            .setTitle("Numărătoare inversă")
            .setView(android.widget.FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) })
            .setPositiveButton("Alege data") { _, _ ->
                val title = input.text.toString().trim().ifEmpty { "Eveniment" }
                val c = java.util.Calendar.getInstance()
                android.app.DatePickerDialog(this, { _, y, m, day ->
                    android.app.TimePickerDialog(this, { _, h, min ->
                        c.set(y, m, day, h, min, 0)
                        Countdowns.add(this, title, c.timeInMillis)
                        build()
                    }, 9, 0, true).show()
                }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
            }
            .setNegativeButton("Renunță", null)
            .show()
    }

    /** Alege ce face un gest al butonului: o acțiune sau o aplicație. */
    private fun chooseAction(gesture: String, title: String) {
        val defs = Actions.all
        val labels = (defs.map { it.label } + "Deschide o aplicație…").toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels) { _, i ->
                if (i < defs.size) { Actions.set(this, gesture, defs[i].id); build() }
                else {
                    val apps = AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.apps
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Alege aplicația")
                        .setItems(apps.map { it.label }.toTypedArray()) { _, j -> Actions.set(this, gesture, "app:" + apps[j].key); build() }
                        .show()
                }
            }
            .show()
    }

    private fun build() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(20), dp(16), dp(32)) }
        root.addView(text("Setări", 26f, th.text, true))

        val home = section("Ecran principal", R.drawable.lc_smartphone)
        if (DefaultHome.isDefault(this)) {
            home.addView(text("Garda e ecranul tău principal.", 14f, th.text).apply {
                setCompoundDrawablesRelative(resources.getDrawable(R.drawable.lc_check, theme).mutate().apply { setTint(th.accent); setBounds(0, 0, dp(18), dp(18)) }, null, null, null)
                compoundDrawablePadding = dp(10)
            })
        } else {
            home.addView(text("Garda nu e încă ecranul principal. Apasă mai jos și alege Garda.", 13f, th.sub))
            action(home, "Setează Garda ca ecran principal", R.drawable.lc_check) { DefaultHome.request(this) }
        }

        home.addView(text("Bara de litere (marginea din dreapta)", 13f, th.sub).apply { setPadding(0, dp(12), 0, 0) })
        val mode = lp.getString("alphaMode", "list")
        chips(home, listOf("Listă completă" to (mode != "panel"), "Panou (alegi direct)" to (mode == "panel"))) {
            lp.edit().putString("alphaMode", if (it == 0) "list" else "panel").apply(); build()
        }
        home.addView(text(if (mode != "panel") "Tragi pe litere și lista cu toate aplicațiile se derulează la litera aceea; apoi atingi aplicația."
            else "Tragi pe litere, apare panoul cu aplicațiile literei; tragi degetul pe aplicație și ridici, ca s-o deschizi.", 12f, th.sub)
            .apply { setPadding(0, dp(6), 0, 0) })

        val tandem = section("Tandem · legătura cu PC-ul", R.drawable.lc_monitor)
        tandem.addView(text("Sunetul PC-ului pe telefon, microfonul telefonului pe PC, telefonul ca tastatură, clipboard și rotirea ecranului.", 13f, th.sub))
        switch(tandem, "Mod Tandem", "tandem", false, R.drawable.lc_monitor,
            { if (it) "Pornit · iconița Tandem apare jos pe ecranul principal" else "Oprit · atinge ca să pornești" }) { build() }
        if (lp.getBoolean("tandem", false)) {
            action(tandem, "Deschide Tandem", R.drawable.lc_monitor_up) { startActivity(Intent(this, TandemActivity::class.java)) }
        }

        val wd = section("Widget-uri pe ecranul principal", R.drawable.lc_layout_grid)
        if (!Notifs.hasAccess(this)) {
            wd.addView(text("Pentru muzica ce cântă acum și notificările din listă, Garda are nevoie de „Acces la notificări”. " +
                "Dacă Android scrie „setare restricționată”: Info aplicație › ⋮ › Permite setările restricționate, apoi încearcă din nou.", 13f, th.sub))
            action(wd, "Permite accesul la notificări", R.drawable.lc_bell) { startActivity(Notifs.accessIntent()) }
            action(wd, "Info aplicație", R.drawable.lc_info) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
        }
        switch(wd, "Muzica ce cântă acum", "wMedia", true, R.drawable.lc_music)
        switch(wd, "Notificări sub aplicațiile favorite", "wNotifs", true, R.drawable.lc_bell)
        switch(wd, "Următoarea alarmă", "wAlarm", true, R.drawable.lc_alarm_clock)
        switch(wd, "Vremea", "wWeather", true, R.drawable.lc_cloud_sun)
        val cityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val city = android.widget.EditText(this).apply {
            hint = "Orașul (ex. Chișinău)"; setText(Weather.city(this@LauncherSettingsActivity))
            setTextColor(th.text); setHintTextColor(th.dim); isSingleLine = true; textSize = 15f
            background = round(th.tile); setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        cityRow.addView(city, LinearLayout.LayoutParams(0, -2, 1f))
        cityRow.addView(text("Salvează", 14f).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10)); background = clickable(th.accentBg, th.accent)
            setOnClickListener {
                lp.edit().putString("weatherCity", city.text.toString().trim()).apply()
                Weather.refresh(this@LauncherSettingsActivity, true) {
                    val w = Weather.now
                    android.widget.Toast.makeText(this@LauncherSettingsActivity,
                        if (w != null) "Vremea: ${w.city}, ${w.temp}°" else "Nu găsesc orașul sau nu am internet", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        wd.addView(cityRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        // numărători inverse
        wd.addView(text("Numărători inverse", 13f, th.sub).apply { setPadding(0, dp(14), 0, 0) })
        Countdowns.all(this).forEachIndexed { i, c ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            r.addView(text("${c.title} · ${java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale("ro")).format(java.util.Date(c.at))}", 14f),
                LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_x); imageTintList = ColorStateList.valueOf(th.sub)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(th.tile)
                setOnClickListener { Countdowns.remove(this@LauncherSettingsActivity, i); build() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            wd.addView(r)
        }
        action(wd, "Adaugă numărătoare inversă", R.drawable.lc_hourglass) { addCountdown() }

        // widget-uri din alte aplicații
        wd.addView(text("Widget-uri din aplicații", 13f, th.sub).apply { setPadding(0, dp(14), 0, 0) })
        val lpr = getSharedPreferences("launcher", MODE_PRIVATE)
        val ids = lpr.getString("widgets", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        for (id in ids) {
            val info = awm.getAppWidgetInfo(id)
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            r.addView(text(info?.loadLabel(packageManager) ?: "Widget dispărut", 14f), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_trash_2); imageTintList = ColorStateList.valueOf(th.sub)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(th.tile)
                setOnClickListener {
                    runCatching { android.appwidget.AppWidgetHost(this@LauncherSettingsActivity, LauncherActivity.WIDGET_HOST_ID).deleteAppWidgetId(id) }
                    lpr.edit().putString("widgets", ids.filter { it != id }.joinToString(",")).apply()
                    build()
                }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            wd.addView(r)
        }
        action(wd, "Adaugă widget (orice aplicație, inclusiv Garda)", R.drawable.lc_plus) {
            startActivity(Intent(this, LauncherActivity::class.java).putExtra(LauncherActivity.EXTRA_ADD_WIDGET, true))
        }

        val ab = section("Butonul de acțiune (jos în dreapta)", R.drawable.lc_sparkles)
        ab.addView(text("Butonul rotund de pe ecranul principal face câte ceva pentru fiecare gest. Atinge un rând ca să alegi.", 13f, th.sub))
        for ((g, gName) in Actions.gestures) {
            val (label, icon) = Actions.describe(this, Actions.get(this, g))
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12)); background = clickable(th.tile)
                setOnClickListener { chooseAction(g, gName) }
            }
            r.addView(text(gName, 14f, th.sub), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(ImageView(this).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(th.text) },
                LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
            r.addView(text(label, 14f))
            ab.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        ab.addView(text("Glisează de la stânga la dreapta pe ecranul principal pentru setările rapide.", 12f, th.sub).apply { setPadding(0, dp(10), 0, 0) })

        val favs = section("Favorite", R.drawable.lc_history)
        favs.addView(text("Adaugi o aplicație ținând apăsat pe ea în listă (bara de litere sau căutarea).", 13f, th.sub))
        for (a in AppRepo.apply { if (apps.isEmpty()) load(this@LauncherSettingsActivity) }.favorites(this)) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            r.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
            r.addView(text(a.label, 15f).apply { isSingleLine = true }, LinearLayout.LayoutParams(0, -2, 1f))
            fun btn(icon: Int, f: () -> Unit) = r.addView(ImageView(this).apply {
                setImageResource(icon); imageTintList = ColorStateList.valueOf(th.sub)
                setPadding(dp(8), dp(8), dp(8), dp(8)); background = clickable(th.tile)
                setOnClickListener { f(); build() }
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) })
            btn(R.drawable.lc_arrow_up) { AppRepo.moveFavorite(this, a, -1) }
            btn(R.drawable.lc_arrow_down) { AppRepo.moveFavorite(this, a, +1) }
            btn(R.drawable.lc_x) { AppRepo.toggleFavorite(this, a) }
            favs.addView(r)
        }

        val look = section("Aspect", R.drawable.lc_palette)
        val packs = IconPacks.installed(this)
        val curPack = IconPacks.current(this)
        val curLabel = packs.firstOrNull { it.pkg == curPack }?.label ?: "Iconițele aplicațiilor"
        action(look, "Pachet de iconițe: $curLabel", R.drawable.lc_layout_grid) {
            val names = arrayOf("Iconițele aplicațiilor (implicit)") + packs.map { it.label } + arrayOf("Caută pachete în Play Store…")
            android.app.AlertDialog.Builder(this)
                .setTitle("Pachet de iconițe")
                .setItems(names) { _, i ->
                    when {
                        i == 0 -> IconPacks.set(this, "")
                        i <= packs.size -> IconPacks.set(this, packs[i - 1].pkg)
                        else -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=icon pack&c=apps"))) }
                    }
                    build()
                }
                .show()
        }
        switch(look, "Iconițe lângă nume", "showIcons", true, R.drawable.lc_layout_grid)
        look.addView(text("Mărimea textului", 13f, th.sub).apply { setPadding(0, dp(10), 0, 0) })
        val sizes = listOf("Mic" to 20, "Mediu" to 26, "Mare" to 32)
        val cur = lp.getInt("favSize", 26)
        chips(look, sizes.map { it.first to (it.second == cur) }) { lp.edit().putInt("favSize", sizes[it].second).apply(); build() }
        look.addView(text("Temă (panouri, liste, Tandem)", 13f, th.sub).apply { setPadding(0, dp(10), 0, 0) })
        val ti = Themes.index(this)
        chips(look, Themes.all.mapIndexed { i, p -> p.name to (i == ti) }) { Themes.set(this, it); recreate() }

        // fără salt automat la câmpul de text (orașul); titlul rămâne sus
        root.isFocusableInTouchMode = true
        root.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        root.requestFocus()
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(th.bg)
            addView(root, ViewGroup.LayoutParams(-1, -2))
        })
    }
}
