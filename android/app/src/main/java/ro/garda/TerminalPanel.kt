package ro.garda

import android.app.Activity
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.provider.CalendarContract
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Terminalul Garda (panoul din dreapta): comenzi scurte despre telefon și PC.
 * Totul e jos: butoanele cu comenzi dese, apoi rândul de scris; răspunsul apare chiar deasupra.
 */
class TerminalPanel(private val a: Activity, private val box: LinearLayout, private val close: () -> Unit) {
    private val d = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val green = 0xFF7FE0B0.toInt()

    private val log = TextView(a).apply {
        typeface = Typeface.MONOSPACE; textSize = 13f; setTextColor(Color.WHITE); setLineSpacing(0f, 1.15f)
    }
    private val scroll = ScrollView(a).apply {
        isFillViewport = true; isVerticalScrollBarEnabled = false
        addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM; addView(log) })
    }
    private val input = EditText(a).apply {
        typeface = Typeface.MONOSPACE; textSize = 15f; setTextColor(Color.WHITE); setHintTextColor(0x66FFFFFF)
        hint = "type a command…"; isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = null
    }
    private var last = ""

    init {
        box.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        // comenzile dese, pe două rânduri (fără tastatură)
        for (row in listOf(listOf("help", "battery", "calendar", "wifi"), listOf("bt", "flash", "lock pc", "↑"))) {
            val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in row) r.addView(TextView(a).apply {
                text = c; typeface = Typeface.MONOSPACE; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                maxLines = 1
                background = GradientDrawable().apply { setColor(0x1FFFFFFF); cornerRadius = 14 * d }
                setOnClickListener {
                    if (c == "↑") { input.setText(last); input.setSelection(input.text.length) } else run(c)
                }
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
            box.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        val line = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(6), 0)
            background = GradientDrawable().apply { setColor(0xFF000000.toInt()); cornerRadius = 16 * d; setStroke(dp(1), 0x33FFFFFF) }
        }
        line.addView(TextView(a).apply { text = "›"; textSize = 20f; setTextColor(green) })
        line.addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
        box.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        input.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_GO || (ev?.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                val t = input.text.toString()
                input.setText("")
                run(t)
                true
            } else false
        }
        print("Garda terminal. Type help.", 0x99FFFFFF.toInt())
    }

    fun hideKeyboard() {
        (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
    }

    /** Ce se vede în terminal (pentru teste). */
    val output: String get() = log.text.toString()

    fun print(s: String, color: Int = Color.WHITE) {
        val t = android.text.SpannableString((if (log.text.isEmpty()) "" else "\n") + s)
        t.setSpan(android.text.style.ForegroundColorSpan(color), 0, t.length, 0)
        log.append(t)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun run(line: String) {
        val cmd = line.trim()
        if (cmd.isEmpty()) return
        last = cmd
        print("› $cmd", green)
        val words = cmd.split(Regex("\\s+"))
        val arg = words.drop(1).joinToString(" ")
        runCatching {
            when (words[0].lowercase(Locale.ROOT)) {
                "help", "?" -> print(HELP)
                "clear", "cls" -> log.text = ""
                "exit", "close" -> close()
                "time", "date" -> print(SimpleDateFormat("EEEE, d MMMM yyyy · HH:mm", Locale.ENGLISH).format(Date()))
                "battery", "bat" -> battery()
                "calendar", "cal" -> calendar()
                "wifi" -> wifi(arg)
                "bt", "bluetooth" -> bluetooth(arg)
                "flash", "torch" -> flash(arg)
                "rotate", "flip" -> rotate()
                "vol", "volume" -> volume(arg)
                "bright", "brightness" -> brightness(arg)
                "dnd" -> dnd(arg)
                "open" -> open(arg)
                "apps", "find" -> apps(arg)
                "lock" -> if (arg.lowercase(Locale.ROOT) == "pc") lockPc() else print("Only: lock pc")
                "pc" -> print(Engine.control.let { if (it?.connected == true) "Tandem: connected to " + Engine.pcLabel(a) else "Tandem: not connected" })
                "tandem" -> a.startActivity(Intent(a, TandemActivity::class.java))
                "settings" -> a.startActivity(
                    if (arg.lowercase(Locale.ROOT) == "garda") Intent(a, LauncherSettingsActivity::class.java) else Intent(Settings.ACTION_SETTINGS))
                else -> print("Unknown command: ${words[0]}. Type help.", 0xFFFF8A80.toInt())
            }
        }.onFailure { print("Error: ${it.message ?: it.javaClass.simpleName}", 0xFFFF8A80.toInt()) }
    }

    private fun onOff(arg: String, now: Boolean): Boolean? = when (arg.lowercase(Locale.ROOT)) {
        "on" -> true
        "off" -> false
        "", "toggle" -> !now
        else -> null
    }

    private fun battery() {
        val bi = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (lvl < 0) return print("Battery: unknown")
        val chg = bi?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING
        print("Battery: ${lvl * 100 / sc}%" + if (chg) " (charging)" else "")
    }

    private fun calendar() {
        if (a.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), 31)
            return print("Allow the calendar, then type calendar again.")
        }
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, now); ContentUris.appendId(it, now + 7 * 86_400_000L); it.build()
        }
        var n = 0
        a.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
            null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            while (c.moveToNext() && n < 6) {
                val allDay = c.getInt(2) == 1
                // evenimentele de zi întreagă sunt memorate în UTC
                val f = SimpleDateFormat(if (allDay) "EEE d MMM" else "EEE d MMM HH:mm", Locale.ENGLISH)
                if (allDay) f.timeZone = java.util.TimeZone.getTimeZone("UTC")
                print(f.format(Date(c.getLong(1))) + "  " + (c.getString(0) ?: "(no title)"))
                n++
            }
        }
        if (n == 0) print("No events in the next 7 days.")
    }

    private fun wifi(arg: String) {
        val wm = a.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val want = onOff(arg, wm.isWifiEnabled) ?: return print("Use: wifi on | off")
        @Suppress("DEPRECATION")
        if (wm.setWifiEnabled(want)) print("Wi-Fi " + if (want) "on" else "off")
        else { print("Android refused. Opening Wi-Fi settings."); a.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun bluetooth(arg: String) {
        val ad = (a.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return print("No Bluetooth")
        val want = onOff(arg, ad.isEnabled) ?: return print("Use: bt on | off")
        if (if (want) ad.enable() else ad.disable()) print("Bluetooth " + if (want) "on" else "off")
        else { print("Android refused. Opening Bluetooth settings."); a.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }

    private fun flash(arg: String) {
        val want = onOff(arg, Torch.on) ?: return print("Use: flash on | off")
        if (want != Torch.on) Torch.toggle(a)
        print("Flashlight " + if (Torch.on) "on" else "off")
    }

    private fun rotate() {
        if (!Rotation.canDraw(a)) {
            a.startActivity(Rotation.permissionIntent(a))
            return print("Allow \"Display over other apps\", then type rotate again.")
        }
        Rotation.toggleFlip(a)
        print("Screen flipped.")
    }

    private fun volume(arg: String) {
        val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        arg.toIntOrNull()?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(it.coerceIn(0, 100) * max / 100f), 0) }
        print("Volume: ${am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max}%" + if (arg.isEmpty()) "  (set: vol 40)" else "")
    }

    private fun brightness(arg: String) {
        val v = arg.toIntOrNull() ?: return print("Use: bright 0-100")
        if (!Settings.System.canWrite(a)) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + a.packageName)))
            return print("Allow \"Modify system settings\", then try again.")
        }
        Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v.coerceIn(1, 100) * 255 / 100)
        print("Brightness: ${v.coerceIn(1, 100)}%")
    }

    private fun dnd(arg: String) {
        val nm = a.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return print("Allow Do Not Disturb access, then try again.")
        }
        val want = onOff(arg, nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) ?: return print("Use: dnd on | off")
        nm.setInterruptionFilter(if (want) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        print("Do not disturb " + if (want) "on" else "off")
    }

    private fun open(arg: String) {
        if (arg.isEmpty()) return print("Use: open spotify")
        val found = AppRepo.search(a, arg)
        val app = found.firstOrNull { it.label.equals(arg, true) } ?: found.firstOrNull() ?: return print("No app called $arg")
        print("Opening ${app.label}…")
        close()
        AppRepo.launch(a, app)
    }

    private fun apps(arg: String) {
        val found = if (arg.isEmpty()) AppRepo.visible(a) else AppRepo.search(a, arg)
        print(if (found.isEmpty()) "Nothing found." else found.take(20).joinToString(", ") { it.label } +
            if (found.size > 20) "… (${found.size} total)" else "")
    }

    private fun lockPc() {
        val c = Engine.control
        if (c?.connected != true) return print("Tandem isn't connected to the PC.")
        c.lockPc()
        print("Locking the PC…")
    }

    private companion object {
        val HELP = """
            battery · calendar · time
            wifi on|off · bt on|off
            flash on|off · rotate
            vol 0-100 · bright 0-100 · dnd on|off
            open <app> · apps <name>
            lock pc · pc · tandem
            settings · settings garda
            clear · exit
        """.trimIndent()
    }
}
