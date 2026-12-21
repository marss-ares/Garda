package ro.audiotransfer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Ecranul principal. Interfața e construită din cod ca să fie totul într-un singur loc. */
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("cfg", Context.MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var ip: EditText
    private lateinit var swSpeaker: Switch
    private lateinit var swMic: Switch
    private lateinit var swAuto: Switch
    private lateinit var bufLabel: TextView
    private lateinit var bufBar: SeekBar
    private lateinit var codecGroup: RadioGroup
    private lateinit var brLabel: TextView
    private lateinit var brBar: SeekBar
    private lateinit var frameGroup: RadioGroup
    private lateinit var btnConnect: Button
    private lateinit var status: TextView

    private val frames = intArrayOf(25, 50, 100, 200)
    private val bitrates = intArrayOf(16, 24, 32, 48, 64, 96, 128, 160, 192, 256)

    private var pendingConnect = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        load()
        // IP-ul se salvează imediat ce e scris
        ip.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                prefs.edit().putString("ip", e.toString().trim()).apply()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        refresh()
        if (savedInstanceState == null && Engine.current == null && swAuto.isChecked && ip.text.isNotBlank()) connect()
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

    // ------------------------------------------------------------------ UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun LinearLayout.title(t: String) = addView(TextView(context).apply {
        text = t
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(6))
    })

    private fun LinearLayout.hint(t: String) = addView(TextView(context).apply {
        text = t
        textSize = 12f
        alpha = 0.7f
    })

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        root.addView(TextView(this).apply { text = "AudioTransfer"; textSize = 26f; setTypeface(typeface, Typeface.BOLD) })

        root.title("PC")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        ip = EditText(this).apply {
            hint = "IP-ul PC-ului, ex. 192.168.1.10"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }
        row.addView(ip, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this).apply { text = "Caută"; setOnClickListener { discover() } })
        row.addView(Button(this).apply { text = "Recente"; setOnClickListener { showRecent() } })
        root.addView(row)

        swSpeaker = Switch(this).apply { text = "🔊  Ascult sunetul PC-ului pe telefon"; setPadding(0, dp(8), 0, dp(8)) }
        swMic = Switch(this).apply { text = "🎤  Trimit microfonul telefonului la PC"; setPadding(0, dp(8), 0, dp(8)) }
        root.addView(swSpeaker)
        root.addView(swMic)
        swAuto = Switch(this).apply {
            text = "⚡  Conectare automată când deschid aplicația"
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("auto", on).apply() }
        }

        root.addView(swAuto)

        btnConnect = Button(this).apply { textSize = 18f; setOnClickListener { toggle() } }
        root.addView(btnConnect, LinearLayout.LayoutParams(-1, dp(60)).apply { topMargin = dp(8) })

        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun tool(label: String, f: () -> Unit) = tools.addView(Button(this).apply {
            text = label; isAllCaps = false; setOnClickListener { f() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        tool("⌨ Tastatură") {
            if (Engine.control == null) Toast.makeText(this, "Conectează-te mai întâi", Toast.LENGTH_SHORT).show()
            else startActivity(android.content.Intent(this, KeyboardActivity::class.java))
        }
        tool("📋 → PC") { clipToPc() }
        tool("PC → 📋") {
            Engine.control?.requestClipboard() ?: Toast.makeText(this, "Conectează-te mai întâi", Toast.LENGTH_SHORT).show()
        }
        root.addView(tools)

        status = TextView(this).apply { typeface = Typeface.MONOSPACE; setPadding(0, dp(12), 0, 0) }
        root.addView(status)

        root.title("Redare (sunet PC)")
        bufLabel = TextView(this)
        root.addView(bufLabel)
        bufBar = SeekBar(this).apply { max = 295 } // 5..300 ms
        bufBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val ms = p + 5
                bufLabel.text = "Buffer: $ms ms"
                Engine.current?.cfg?.bufferMs = ms // se aplică imediat
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) = save()
        })
        root.addView(bufBar)
        root.hint("Mai mic = întârziere mai mică. Dacă sunetul se aude sacadat, mărește-l puțin. " +
            "Codecul, bitrate-ul și mărimea pachetului pentru sunetul PC-ului se aleg în aplicația de pe Linux.")

        root.title("Microfon (telefon → PC)")
        codecGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        codecGroup.addView(RadioButton(this).apply { id = 100; text = "Opus" })
        codecGroup.addView(RadioButton(this).apply { id = 101; text = "PCM (fără compresie)" })
        codecGroup.setOnCheckedChangeListener { _, _ -> brBar.isEnabled = codecGroup.checkedRadioButtonId == 100; settingsChanged() }
        root.addView(codecGroup)

        brLabel = TextView(this)
        root.addView(brLabel)
        brBar = SeekBar(this).apply { max = bitrates.size - 1 }
        brBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                brLabel.text = "Bitrate Opus: ${bitrates[p]} kbps"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) = settingsChanged()
        })
        root.addView(brBar)

        root.addView(TextView(this).apply { text = "Mărime pachet" })
        frameGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        frames.forEachIndexed { i, f ->
            frameGroup.addView(RadioButton(this).apply { id = 200 + i; text = "${f / 10f} ms" })
        }
        frameGroup.setOnCheckedChangeListener { _, _ -> settingsChanged() }
        root.addView(frameGroup)
        root.hint("Pachete mai mici = întârziere mai mică, dar mai multe pachete pe secundă.")

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun load() {
        ip.setText(prefs.getString("ip", ""))
        swSpeaker.isChecked = prefs.getBoolean("speaker", true)
        swMic.isChecked = prefs.getBoolean("mic", false)
        swAuto.isChecked = prefs.getBoolean("auto", false)
        bufBar.progress = prefs.getInt("buffer", 40) - 5
        codecGroup.check(if (prefs.getInt("micCodec", Protocol.CODEC_OPUS) == Protocol.CODEC_OPUS) 100 else 101)
        brBar.progress = bitrates.indexOf(prefs.getInt("micBitrate", 64)).coerceAtLeast(0)
        frameGroup.check(200 + frames.indexOf(prefs.getInt("micFrame", 50)).coerceAtLeast(0))
        bufLabel.text = "Buffer: ${bufBar.progress + 5} ms"
        brLabel.text = "Bitrate Opus: ${bitrates[brBar.progress]} kbps"
    }

    private fun save() {
        prefs.edit()
            .putString("ip", ip.text.toString().trim())
            .putBoolean("speaker", swSpeaker.isChecked)
            .putBoolean("mic", swMic.isChecked)
            .putInt("buffer", bufBar.progress + 5)
            .putInt("micCodec", if (codecGroup.checkedRadioButtonId == 100) Protocol.CODEC_OPUS else Protocol.CODEC_PCM16)
            .putInt("micBitrate", bitrates[brBar.progress])
            .putInt("micFrame", frames[(frameGroup.checkedRadioButtonId - 200).coerceIn(0, frames.size - 1)])
            .apply()
    }

    private fun currentConfig() = Config(
        host = ip.text.toString().trim(),
        speaker = swSpeaker.isChecked,
        mic = swMic.isChecked,
        micCodec = if (codecGroup.checkedRadioButtonId == 100) Protocol.CODEC_OPUS else Protocol.CODEC_PCM16,
        micBitrateKbps = bitrates[brBar.progress],
        micFrameTenthMs = frames[(frameGroup.checkedRadioButtonId - 200).coerceIn(0, frames.size - 1)],
        bufferMs = bufBar.progress + 5,
        name = Build.MODEL ?: "Android",
        pcName = prefs.getString("name_${ip.text.toString().trim()}", null),
    )

    /** Setările microfonului cer repornirea fluxului. */
    private fun settingsChanged() {
        if (Engine.current != null && swMic.isChecked) connect()
    }

    // ------------------------------------------------------------------ acțiuni

    private fun toggle() {
        if (Engine.current != null) {
            Engine.stop(this)
            refresh()
        } else {
            connect()
        }
    }

    private fun clipToPc() {
        val c = Engine.control ?: return Toast.makeText(this, "Conectează-te mai întâi", Toast.LENGTH_SHORT).show()
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (t.isNullOrEmpty()) {
            Toast.makeText(this, "Clipboard-ul telefonului e gol", Toast.LENGTH_SHORT).show()
            return
        }
        c.sendClipboard(t)
        Toast.makeText(this, "📋 Trimis la PC", Toast.LENGTH_SHORT).show()
    }

    private fun connect() {
        save()
        val cfg = currentConfig()
        if (cfg.host.isEmpty()) {
            Toast.makeText(this, "Scrie IP-ul PC-ului sau apasă „Caută”", Toast.LENGTH_SHORT).show()
            return
        }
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
        if (!pendingConnect) return
        pendingConnect = false
        if (swMic.isChecked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Fără permisiunea de microfon pot doar să redau sunetul PC-ului", Toast.LENGTH_LONG).show()
            swMic.isChecked = false
        }
        connect()
    }

    private fun discover() {
        Toast.makeText(this, "Caut PC-uri în rețea…", Toast.LENGTH_SHORT).show()
        Thread {
            val found = runCatching { Streamer.discover() }.getOrDefault(emptyList())
            ui.post {
                when {
                    found.isEmpty() -> Toast.makeText(
                        this, "N-am găsit niciun PC. Pornește AudioTransfer pe Linux și verifică să fiți pe același Wi-Fi.",
                        Toast.LENGTH_LONG
                    ).show()
                    found.size == 1 -> ip.setText(found[0].first).also { pcName(found[0].first, found[0].second) }
                    else -> AlertDialog.Builder(this)
                        .setTitle("Alege PC-ul")
                        .setItems(found.map { "${it.second}  (${it.first})" }.toTypedArray()) { _, i -> ip.setText(found[i].first) }
                        .also { found.forEach { (a, n) -> pcName(a, n) } }
                        .show()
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
        if (l.isEmpty()) {
            Toast.makeText(this, "Niciun PC încă. După prima conectare apare aici.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = l.map { a -> prefs.getString("name_$a", null)?.let { "$it  ($a)" } ?: a }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("PC-uri folosite recent")
            .setItems(labels) { _, i -> ip.setText(l[i]) }
            .setNegativeButton("Șterge lista") { _, _ -> prefs.edit().remove("recent").apply() }
            .show()
    }

    private fun refresh() {
        val s = Engine.current
        btnConnect.text = if (s == null) "Conectează" else "Deconectează"
        ip.isEnabled = s == null
        swSpeaker.isEnabled = s == null
        swMic.isEnabled = s == null
        if (s == null) {
            status.visibility = View.GONE
            return
        }
        status.visibility = View.VISIBLE
        val st = s.stats
        st.movedTo?.let { newIp ->
            st.movedTo = null
            ip.setText(newIp)
            s.cfg.pcName?.let { pcName(newIp, it) }
            rememberPc(newIp)
            Toast.makeText(this, "PC-ul are acum alt IP: $newIp (l-am salvat)", Toast.LENGTH_LONG).show()
        }
        val sb = StringBuilder()
        st.error?.let { sb.append("⚠ ").append(it).append('\n') }
        val noAnswer = System.currentTimeMillis() - maxOf(st.lastPong, st.startedAt) > 3000
        if (noAnswer) {
            sb.append("⚠ PC-ul nu răspunde la ").append(st.currentHost).append('\n')
            sb.append(if (st.searching) "  îl caut în rețea…\n" else "  verifică: AudioTransfer e pornit pe PC? același Wi-Fi? firewall (port UDP 51515)?\n")
        } else {
            sb.append("✅ Conectat la ").append(st.currentHost).append('\n')
        }
        sb.append("Ping (dus-întors): ").append(if (st.rttMs < 0) "—" else "%.1f ms".format(st.rttMs)).append('\n')
        if (s.cfg.speaker) {
            val silent = st.lastRx == 0L || System.currentTimeMillis() - st.lastRx > 1500
            sb.append("Sunet PC: ").append(if (silent) "aștept sunet…" else st.rxFormat).append('\n')
            sb.append("  buffer acum: %.0f ms   pachete: %d   pierdute: %d\n".format(st.bufferedMs, st.rxPackets, st.lost))
            sb.append("  goluri (buffer gol): %d   aruncate (prea mult buffer): %d   reporniri redare: %d\n".format(st.underruns, st.dropped, st.restarts))
        }
        if (s.cfg.mic) sb.append("Microfon: ").append(st.micPackets).append(" pachete trimise\n")
        sb.append("Tastatură / clipboard: ").append(if (Engine.control?.connected == true) "gata ⌨" else "mă conectez…").append('\n')
        status.text = sb
    }
}
