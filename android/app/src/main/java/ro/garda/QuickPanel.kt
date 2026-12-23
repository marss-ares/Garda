package ro.garda

import android.app.Activity
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Setările rapide Garda, așezate jos (unde ajunge degetul și unde ecranul merge):
 * dale mari în 2 coloane (atingere = comută, apăsare lungă = setările de sistem),
 * glisoare pentru luminozitate și volum, iar dedesubt butoanele de setări.
 */
class QuickPanel(private val a: Activity, private val box: LinearLayout, private val close: () -> Unit) {
    private val d = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    // dalele aprinse: culoarea din fundal, mai slabă (amestecată cu alb), ca textul închis să se citească
    private val ON = tileColor(a)
    private val OFF = 0x1FFFFFFF
    private val G get() = Accent.c(a)
    private val audio = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val nm = a.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        /** Culoarea dalelor aprinse: din fundal (deschisă), din tema telefonului (Material You) sau aleasă. */
        fun tileColor(ctx: Context): Int {
            val p = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
            return when (p.getString("qsColor", "wall")) {
                "system" -> if (Build.VERSION.SDK_INT >= 31) ctx.getColor(android.R.color.system_accent1_100) else soft(Accent.c(ctx))
                "custom" -> p.getInt("qsCustom", 0xFFB8E6CF.toInt())
                else -> soft(Accent.c(ctx))
            }
        }

        /** Culoarea de accent, deschisă: 72% alb + 28% accent. */
        fun soft(c: Int): Int {
            fun mix(x: Int) = (x * 0.28f + 255 * 0.72f).toInt().coerceIn(0, 255)
            return android.graphics.Color.rgb(mix(android.graphics.Color.red(c)), mix(android.graphics.Color.green(c)), mix(android.graphics.Color.blue(c)))
        }
    }

    private fun later(ms: Long = 350) { box.postDelayed({ if (box.visibility == View.VISIBLE) build() }, ms) }

    fun build() {
        // cu partea de sus ignorată (ecran stricat) locul e puțin: conținutul se derulează,
        // iar butoanele de setări rămân mereu fixe jos
        val oldScroll = (box.getChildAt(0) as? ScrollView)?.scrollY ?: 0
        box.removeAllViews()
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        val scroll = ScrollView(a).apply {
            isFillViewport = true; isVerticalScrollBarEnabled = false
            addView(col, FrameLayout.LayoutParams(-1, -2))
        }
        box.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // antet: ora mare, data și bateria
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(dp(4), 0, dp(4), dp(14)) }
        val ht = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        ht.addView(TextView(a).apply {
            text = SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date()); textSize = 40f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); includeFontPadding = false
        })
        ht.addView(TextView(a).apply {
            text = SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(Date()); textSize = 13f; setTextColor(0x99FFFFFF.toInt())
        })
        head.addView(ht, LinearLayout.LayoutParams(0, -2, 1f))
        // bateria: mare, în dreapta orei
        battery()?.let { (lvl, chg) ->
            head.addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply { setColor(if (lvl <= 15 && !chg) 0x55E0565B else OFF); cornerRadius = 18 * d }
                addView(ImageView(a).apply {
                    setImageResource(if (chg) R.drawable.lc_battery_charging else R.drawable.lc_battery_medium)
                    imageTintList = ColorStateList.valueOf(if (chg) 0xFF34C759.toInt() else Color.WHITE)
                }, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(TextView(a).apply {
                    text = "$lvl%"; textSize = 20f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, 0)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
            })
        }
        col.addView(head)
        calendar(col)

        // dalele
        val tiles = mutableListOf<View>()
        // numele Wi-Fi cere locația: întrebăm o singură dată, la prima deschidere
        val lp = a.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        if (!lp.getBoolean("askedLoc", false) && a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            lp.edit().putBoolean("askedLoc", true).apply()
            a.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), 33)
        }
        tiles += wifiTile()
        tiles += bluetoothTile()
        tiles += tile(R.drawable.lc_flashlight, "Flashlight", if (Torch.on) "On" else "Off", Torch.on,
            { Torch.toggle(a); later(150) }, null)
        tiles += soundTile()
        tiles += dndTile()
        tiles += tile(R.drawable.lc_rotate_cw, "Flip screen", if (Rotation.current(a) == 2) "Upside down" else "Normal", Rotation.current(a) == 2,
            { Rotation.toggleFlip(a); later(300) }, null)
        val loc = (a.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager).let {
            if (Build.VERSION.SDK_INT >= 28) it.isLocationEnabled else true
        }
        tiles += tile(if (loc) R.drawable.lc_map_pin else R.drawable.lc_map_pin_off, "Location", if (loc) "On" else "Off", loc,
            { open(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }, Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        if (a.getSharedPreferences("launcher", Context.MODE_PRIVATE).getBoolean("tandem", false)) {
            val on = Engine.current != null
            tiles += tile(R.drawable.lc_monitor, "Tandem", if (on) Engine.pcLabel(a) else "Not connected", on,
                { a.startActivity(Intent(a, TandemActivity::class.java)) }, null)
        } else {
            tiles += tile(R.drawable.lc_plane, "Airplane", if (Settings.Global.getInt(a.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) "On" else "Off",
                Settings.Global.getInt(a.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1,
                { open(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }, Settings.ACTION_AIRPLANE_MODE_SETTINGS)
        }
        for (i in tiles.indices step 2) {
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(tiles[i], LinearLayout.LayoutParams(0, dp(68), 1f).apply { marginEnd = dp(5) })
            if (i + 1 < tiles.size) row.addView(tiles[i + 1], LinearLayout.LayoutParams(0, dp(68), 1f).apply { marginStart = dp(5) })
            else row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }

        // glisoare
        col.addView(brightnessSlider(), LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(4); bottomMargin = dp(10) })
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        col.addView(Slider(a, R.drawable.lc_volume_2, audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max) { v, _ ->
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * max), 0)
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(14) })

        // jos: butoanele de setări (cele mai la îndemână)
        val bar = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun btn(icon: Int, label: String, f: () -> Unit) {
            bar.addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply { setColor(OFF); cornerRadius = 24 * d }, null)
                addView(ImageView(a).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(Color.WHITE) }, LinearLayout.LayoutParams(dp(18), dp(18)))
                addView(TextView(a).apply { text = label; textSize = 13f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, 0) })
                setOnClickListener { f() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        btn(R.drawable.lc_settings, "Phone") { open(Settings.ACTION_SETTINGS) }
        btn(R.drawable.lc_sliders_horizontal, "Garda") { a.startActivity(Intent(a, LauncherSettingsActivity::class.java)) }
        btn(R.drawable.lc_sun_medium, "Display") { open(Settings.ACTION_DISPLAY_SETTINGS) }
        box.addView(bar, LinearLayout.LayoutParams(-1, -2))
        if (oldScroll > 0) scroll.post { scroll.scrollTo(0, oldScroll) }
        box.addView(TextView(a).apply {
            text = "Hold a tile for its settings · swipe left to close"; textSize = 11f; setTextColor(0x66FFFFFF); gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
    }

    /** Următoarele evenimente din calendar (Google Calendar se sincronizează aici). */
    private fun calendar(col: LinearLayout) {
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { setColor(OFF); cornerRadius = 22 * d }
        }
        if (a.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            card.addView(TextView(a).apply {
                text = "Show your calendar here"; textSize = 14f; setTextColor(Color.WHITE)
                setCompoundDrawablesRelative(a.getDrawable(R.drawable.lc_calendar)!!.mutate().apply { setTint(Color.WHITE); setBounds(0, 0, dp(18), dp(18)) }, null, null, null)
                compoundDrawablePadding = dp(10); setPadding(0, dp(4), 0, dp(4))
            })
            card.setOnClickListener { a.requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), 31) }
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            return
        }
        val evs = events(3)
        val tf = SimpleDateFormat("HH:mm", Locale.ENGLISH)
        if (evs.isEmpty()) card.addView(TextView(a).apply { text = "No events today or tomorrow"; textSize = 13f; setTextColor(0x99FFFFFF.toInt()); setPadding(0, dp(4), 0, dp(4)) })
        for ((title, begin, allDay, color) in evs) {
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            r.addView(View(a).apply { background = GradientDrawable().apply { setColor(if (color != 0) color else G); cornerRadius = 2 * d } },
                LinearLayout.LayoutParams(dp(4), dp(28)).apply { marginEnd = dp(10) })
            val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            t.addView(TextView(a).apply { text = title; textSize = 14f; setTextColor(Color.WHITE); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
            val day = if (android.text.format.DateUtils.isToday(begin)) "Today" else "Tomorrow"
            t.addView(TextView(a).apply { text = if (allDay) "$day · all day" else "$day · ${tf.format(Date(begin))}"; textSize = 12f; setTextColor(0x99FFFFFF.toInt()) })
            r.addView(t)
            card.addView(r)
        }
        card.setOnClickListener {
            runCatching {
                a.startActivity(Intent(Intent.ACTION_VIEW, android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
                    .appendPath(System.currentTimeMillis().toString()).build()))
            }
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private data class Ev(val title: String, val begin: Long, val allDay: Boolean, val color: Int)

    private fun events(max: Int): List<Ev> = runCatching {
        val now = System.currentTimeMillis()
        val cal = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 2); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0) }
        val I = android.provider.CalendarContract.Instances::class.java
        val uri = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon().let {
            android.content.ContentUris.appendId(it, now - 86_400_000L); android.content.ContentUris.appendId(it, cal.timeInMillis); it.build()
        }
        val out = ArrayList<Ev>()
        a.contentResolver.query(uri, arrayOf(android.provider.CalendarContract.Instances.TITLE, android.provider.CalendarContract.Instances.BEGIN,
            android.provider.CalendarContract.Instances.END, android.provider.CalendarContract.Instances.ALL_DAY, android.provider.CalendarContract.Instances.DISPLAY_COLOR),
            null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            while (c.moveToNext() && out.size < max) {
                val allDay = c.getInt(3) == 1
                val begin = c.getLong(1); val endT = c.getLong(2)
                if (endT < now) continue
                // evenimentele de o zi întreagă sunt în UTC: le arătăm doar dacă sunt azi/mâine local
                out += Ev(c.getString(0) ?: "(no title)", if (allDay) begin - java.util.TimeZone.getDefault().getOffset(begin) else begin, allDay, c.getInt(4))
            }
        }
        @Suppress("UNUSED_VARIABLE") val unused = I
        out
    }.getOrDefault(emptyList())

    private fun open(action: String) { runCatching { a.startActivity(Intent(action)) } }

    private fun battery(): Pair<Int, Boolean>? {
        val bi = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (lvl < 0) return null
        return lvl * 100 / sc to (bi.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING)
    }

    /** O dală: iconiță în cerc, nume și stare; aprinsă = deschisă la culoare. */
    private fun tile(icon: Int, label: String, state: String, on: Boolean, tap: () -> Unit, settings: String?,
                     waitFor: (() -> Boolean)? = null): View {
        val fg = if (on) 0xFF15161A.toInt() else Color.WHITE
        return LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(10), 0)
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply { setColor(if (on) ON else OFF); cornerRadius = 22 * d }, null)
            addView(ImageView(a).apply {
                setImageResource(icon); imageTintList = ColorStateList.valueOf(fg)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (on) 0x22000000 else 0x1AFFFFFF) }
            }, LinearLayout.LayoutParams(dp(38), dp(38)))
            val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
            t.addView(TextView(a).apply { text = label; textSize = 14f; setTextColor(fg); isSingleLine = true; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            t.addView(TextView(a).apply {
                text = state; textSize = 12f; setTextColor(if (on) 0x99000000.toInt() else 0x99FFFFFF.toInt()); isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                tap()
                if (waitFor != null) loading(this, waitFor)
            }
            if (settings != null) setOnLongClickListener { open(settings); true }
        }
    }

    /** Cât se schimbă starea (Wi-Fi / Bluetooth durează o clipă): iconița pulsează și scrie „…”, apoi dala se actualizează. */
    private fun loading(tile: LinearLayout, done: () -> Boolean) {
        val icon = tile.getChildAt(0)
        val sub = (tile.getChildAt(1) as LinearLayout).getChildAt(1) as TextView
        sub.text = "Working…"
        val t0 = System.currentTimeMillis()
        var pulse: Tween? = null
        fun beat(up: Boolean) { pulse = Tween(420, Tween.EASE, { icon.alpha = if (up) 0.35f + 0.65f * it else 1f - 0.65f * it }, { if (tile.isAttachedToWindow) beat(!up) }).start() }
        beat(false)
        val check = object : Runnable {
            override fun run() {
                if (!tile.isAttachedToWindow) { pulse?.cancel(); return }
                if (runCatching(done).getOrDefault(true) || System.currentTimeMillis() - t0 > 6000) { pulse?.cancel(); icon.alpha = 1f; build() }
                else tile.postDelayed(this, 150)
            }
        }
        tile.postDelayed(check, 150)
    }

    // ---- Wi-Fi: comutat direct dintr-o atingere
    private fun wifiTile(): View {
        val wm = a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val on = wm.isWifiEnabled
        val cm = a.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val state = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> ssid(wm) ?: "Connected"
            on -> "On · not connected"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Off · mobile data"
            else -> "Off"
        }
        return tile(if (on) R.drawable.lc_wifi else R.drawable.lc_wifi_off, "Wi-Fi", state, on, {
            // direct (merge pentru că Garda țintește Android 9); dacă sistemul refuză, panoul de jos
            @Suppress("DEPRECATION")
            val ok = runCatching { wm.setWifiEnabled(!on) }.getOrDefault(false)
            if (!ok) open(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
        }, Settings.ACTION_WIFI_SETTINGS, waitFor = { wm.isWifiEnabled != on && wm.wifiState != WifiManager.WIFI_STATE_ENABLING && wm.wifiState != WifiManager.WIFI_STATE_DISABLING })
    }

    /** Numele rețelei Wi-Fi (Android îl dă doar cu permisiunea de locație și locația pornită). */
    private fun ssid(wm: WifiManager): String? {
        if (a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        @Suppress("DEPRECATION")
        val s = runCatching { wm.connectionInfo?.ssid }.getOrNull()?.trim('"') ?: return null
        return s.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }

    /** Dispozitivul Bluetooth conectat acum (căști, boxă, ceas...), dacă e unul. */
    @Suppress("MissingPermission")
    private fun btConnected(ad: android.bluetooth.BluetoothAdapter?): String? = runCatching {
        ad?.bondedDevices?.firstOrNull { d -> runCatching { d.javaClass.getMethod("isConnected").invoke(d) as Boolean }.getOrDefault(false) }
            ?.let { d -> runCatching { d.javaClass.getMethod("getAlias").invoke(d) as? String }.getOrNull() ?: d.name }
    }.getOrNull()

    // ---- Bluetooth: pornit / oprit direct dintr-o atingere
    private fun bluetoothTile(): View {
        val ad = (a.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val on = runCatching { ad?.isEnabled == true }.getOrDefault(false)
        val dev = if (on) btConnected(ad) else null
        return tile(if (on) R.drawable.lc_bluetooth else R.drawable.lc_bluetooth_off, "Bluetooth", dev ?: if (on) "On" else "Off", on, {
            if (ad != null) {
                @Suppress("DEPRECATION", "MissingPermission")
                val ok = runCatching { if (on) ad.disable() else ad.enable() }.getOrDefault(false)
                if (ok) {}
                else if (on) open(Settings.ACTION_BLUETOOTH_SETTINGS)
                else runCatching {
                    @Suppress("MissingPermission")
                    a.startActivity(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
                }
            }
        }, Settings.ACTION_BLUETOOTH_SETTINGS, waitFor = { runCatching { ad?.isEnabled != on }.getOrDefault(true) })
    }

    // ---- Sunet: sonerie -> vibrații -> silențios (silențios doar cu acces „Nu deranja”)
    private fun soundTile(): View {
        val m = audio.ringerMode
        val (icon, state) = when (m) {
            AudioManager.RINGER_MODE_NORMAL -> R.drawable.lc_bell to "Ring"
            AudioManager.RINGER_MODE_VIBRATE -> R.drawable.lc_vibrate to "Vibrate"
            else -> R.drawable.lc_bell_off to "Silent"
        }
        return tile(icon, "Sound", state, m == AudioManager.RINGER_MODE_NORMAL, {
            val next = when (m) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> if (nm.isNotificationPolicyAccessGranted) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            runCatching { audio.ringerMode = next }
            later(200)
        }, Settings.ACTION_SOUND_SETTINGS)
    }

    // ---- Nu deranja: direct, după ce dai o dată accesul
    private fun dndTile(): View {
        val on = nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        return tile(if (on) R.drawable.lc_moon else R.drawable.lc_bell_off, "No disturb", if (on) "On" else "Off", on, {
            if (nm.isNotificationPolicyAccessGranted) {
                nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                later(250)
            } else open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        }, "android.settings.ZEN_MODE_SETTINGS")
    }

    // ---- Luminozitate: cere o dată „Modify system settings”
    private fun brightnessSlider(): View {
        val cr = a.contentResolver
        val cur = runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128) / 255f
        return Slider(a, R.drawable.lc_sun_medium, cur) { v, done ->
            if (!Settings.System.canWrite(a)) {
                if (done) runCatching {
                    a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + a.packageName)))
                }
                return@Slider
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            // curbă: jumătatea de jos a glisorului = luminozități mici (ochiul vede logaritmic)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v * v * 254 + 1).toInt())
        }.also { s -> s.valueToPos = { kotlin.math.sqrt(it) } ; s.value = kotlin.math.sqrt(cur.coerceIn(0f, 1f)) }
    }
}

/** Glisor gros, rotunjit, cu iconiță (umplerea arată valoarea). */
class Slider(ctx: Context, private val icon: Int, initial: Float, private val change: (Float, Boolean) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    var value = initial.coerceIn(0f, 1f)
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var valueToPos: (Float) -> Float = { it }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1FFFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = QuickPanel.tileColor(ctx) }
    private val ic = context.getDrawable(icon)!!.mutate()
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat(); val rad = h / 2
        r.set(0f, 0f, w, h); c.drawRoundRect(r, rad, rad, track)
        val fw = (h + (w - h) * value)
        r.set(0f, 0f, fw, h); c.drawRoundRect(r, rad, rad, fill)
        val s = (22 * d).toInt(); val x = (h / 2 - s / 2).toInt(); val y = (h / 2 - s / 2).toInt()
        ic.setTint(if (fw > h * 0.9f) 0xFF15161A.toInt() else Color.WHITE)
        ic.setBounds(x, y, x + s, y + s); ic.draw(c)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {}
            else -> return true
        }
        val h = height.toFloat()
        value = ((e.x - h / 2) / (width - h)).coerceIn(0f, 1f)
        change(value, e.actionMasked == MotionEvent.ACTION_UP)
        return true
    }
}
