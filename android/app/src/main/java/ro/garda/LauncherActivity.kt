package ro.garda

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ecranul principal Garda: o listă simplă cu aplicațiile favorite, bara de litere pe margine
 * (tragi cu degetul și alegi orice aplicație), căutare și, jos, setările și Tandem (legătura cu PC-ul).
 */
class LauncherActivity : Activity() {
    private val th by lazy { Themes.current(this) }
    private val prefs by lazy { getSharedPreferences("launcher", Context.MODE_PRIVATE) }
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    private lateinit var root: FrameLayout
    private lateinit var home: LinearLayout
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var favList: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var bar: AlphabetBar
    private lateinit var panel: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var listView: ListView
    private val adapter = DrawerAdapter()

    private var panelApps: List<AppEntry> = emptyList()
    private var panelTop = 0f
    private var hovered = -1
    private val onAppsChanged: () -> Unit = { rebuild() }

    private val textOnWall = Color.WHITE
    private val subOnWall = 0xCCFFFFFF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        AppRepo.load(this)
        buildUi()
        AppRepo.addListener(onAppsChanged)
        rebuild()
    }

    override fun onDestroy() {
        AppRepo.removeListener(onAppsChanged)
        super.onDestroy()
    }

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = updateClock()
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(tick, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        updateClock()
        rebuild() // setările se pot fi schimbat (favorite, mărime text, Tandem)
    }

    override fun onPause() {
        super.onPause()
        runCatching { unregisterReceiver(tick) }
    }

    /** Butonul Home apăsat pe ecranul principal: închidem lista și ne întoarcem sus. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeDrawer()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (drawer.visibility == View.VISIBLE) closeDrawer()
    }

    // ------------------------------------------------------------------ UI

    private fun tv(s: String, size: Float, color: Int = textOnWall, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        setShadowLayer(6f, 0f, 1f, 0x66000000)
    }

    private fun iconButton(res: Int, color: Int = textOnWall, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { onClick() }
    }

    private fun buildUi() {
        root = FrameLayout(this)

        home = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(40), dp(8)) }

        // antet: ceas, dată, căutare
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val clockBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clock = tv("", 56f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        date = tv("", 15f, subOnWall)
        clockBox.addView(clock); clockBox.addView(date)
        clockBox.setOnClickListener { openClockApp() }
        header.addView(clockBox, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(iconButton(R.drawable.lc_search) { openDrawer(null, true) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        home.addView(header)

        // favoritele
        favList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        val favScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(favList) }
        home.addView(favScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // jos: setări + Tandem
        bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        home.addView(bottom, LinearLayout.LayoutParams(-1, dp(52)))
        root.addView(home, FrameLayout.LayoutParams(-1, -1))

        // panoul cu aplicațiile literei (apare lângă deget)
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(th.card); cornerRadius = 8 * d }
            elevation = 12 * d
            setPadding(dp(6), dp(6), dp(6), dp(6))
            visibility = View.GONE
        }
        root.addView(panel, FrameLayout.LayoutParams(dp(240), -2, Gravity.TOP or Gravity.END).apply { marginEnd = dp(84) })

        // lista cu toate aplicațiile + căutare
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(th.bg and 0x00FFFFFF or (0xF2 shl 24))
            setPadding(dp(16), dp(12), dp(40), 0)
            visibility = View.GONE
            isClickable = true
        }
        search = EditText(this).apply {
            hint = "Caută aplicații"
            setHintTextColor(th.dim)
            setTextColor(th.text)
            textSize = 18f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO
            background = GradientDrawable().apply { setColor(th.tile); cornerRadius = 6 * d }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(R.drawable.lc_search, th.sub), null, null, null)
            compoundDrawablePadding = dp(10)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) = adapter.setQuery(e.toString())
            })
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    adapter.firstApp()?.let { launch(it) }; true
                } else false
            }
        }
        drawer.addView(search, LinearLayout.LayoutParams(-1, -2))
        listView = ListView(this).apply {
            adapter = this@LauncherActivity.adapter
            divider = null
            isVerticalScrollBarEnabled = false
            setOnItemClickListener { _, _, pos, _ -> this@LauncherActivity.adapter.appAt(pos)?.let { launch(it) } }
            setOnItemLongClickListener { _, v, pos, _ -> this@LauncherActivity.adapter.appAt(pos)?.let { appMenu(v, it, false) }; true }
        }
        drawer.addView(listView, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))

        // bara de litere: deasupra tuturor
        bar = AlphabetBar(this).apply {
            color = textOnWall
            accent = th.accent
            onLetter = { l, y -> showPanel(l, y) }
            onMove = { x, y -> hover(x, y) }
            onRelease = { l, x, y -> release(l, x, y) }
        }
        root.addView(bar, FrameLayout.LayoutParams(dp(100), -1, Gravity.END))

        // ferestrele sistemului (bara de sus / jos): păstrăm conținutul liber
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            val top = ins.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bot = ins.systemWindowInsetBottom
            home.setPadding(dp(24), top + dp(12), dp(40), bot + dp(4))
            drawer.setPadding(dp(16), top + dp(12), dp(40), bot)
            bar.setPadding(0, top, 0, bot)
            ins
        }
        setContentView(root)
    }

    private fun tinted(res: Int, color: Int) = resources.getDrawable(res, theme).mutate().apply {
        setTint(color); setBounds(0, 0, dp(20), dp(20))
    }

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        date.text = SimpleDateFormat("EEEE, d MMMM", Locale("ro")).format(now).replaceFirstChar { it.uppercase() }
    }

    private fun openClockApp() {
        runCatching { startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ------------------------------------------------------------------ conținut

    private fun rebuild() {
        if (!this::favList.isInitialized) return
        bar.letters = AppRepo.letters()
        adapter.reload()

        favList.removeAllViews()
        val size = prefs.getInt("favSize", 26).toFloat()
        val icons = prefs.getBoolean("showIcons", true)
        val favs = AppRepo.favorites(this)
        if (favs.isEmpty()) {
            favList.addView(tv("Nicio aplicație favorită.\nTrage cu degetul pe marginea din dreapta și ține apăsat pe o aplicație ca s-o adaugi.", 15f, subOnWall)
                .apply { setPadding(0, dp(8), 0, dp(8)) })
        }
        for (a in favs) favList.addView(appRow(a, size, icons, true))

        // jos: setări și (dacă e activat) Tandem
        bottom.removeAllViews()
        bottom.addView(iconButton(R.drawable.lc_settings, subOnWall) { startActivity(Intent(this, LauncherSettingsActivity::class.java)) },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        if (getSharedPreferences("launcher", MODE_PRIVATE).getBoolean("tandem", false)) {
            val connected = Engine.current != null
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(12), 0)
                setOnClickListener { startActivity(Intent(this@LauncherActivity, TandemActivity::class.java)) }
            }
            t.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_monitor)
                imageTintList = ColorStateList.valueOf(if (connected) th.accent else subOnWall)
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            t.addView(tv(if (connected) "Tandem · conectat" else "Tandem", 14f, subOnWall).apply { setPadding(dp(8), 0, 0, 0) })
            bottom.addView(t, LinearLayout.LayoutParams(-2, dp(48)))
        }
    }

    private fun appRow(a: AppEntry, size: Float, icons: Boolean, fav: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
            setOnClickListener { launch(a, it) }
            setOnLongClickListener { appMenu(it, a, fav); true }
        }
        if (icons) row.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp((size * 1.35f).toInt()), dp((size * 1.35f).toInt())).apply { marginEnd = dp(16) })
        row.addView(tv(a.label, size).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        return row
    }

    private fun launch(a: AppEntry, v: View? = null) {
        val r = v?.let { val loc = IntArray(2); it.getLocationOnScreen(loc); Rect(loc[0], loc[1], loc[0] + it.width, loc[1] + it.height) }
        AppRepo.launch(this, a, r)
        root.postDelayed({ closeDrawer() }, 300)
    }

    private fun appMenu(anchor: View, a: AppEntry, inFavorites: Boolean) {
        val m = PopupMenu(this, anchor)
        val fav = AppRepo.isFavorite(this, a)
        m.menu.add(0, 1, 0, if (fav) "Scoate din favorite" else "Adaugă la favorite")
        if (inFavorites) {
            m.menu.add(0, 2, 1, "Mută mai sus")
            m.menu.add(0, 3, 2, "Mută mai jos")
        }
        m.menu.add(0, 4, 3, "Info aplicație")
        m.menu.add(0, 5, 4, "Dezinstalează")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> AppRepo.toggleFavorite(this, a)
                2 -> AppRepo.moveFavorite(this, a, -1)
                3 -> AppRepo.moveFavorite(this, a, +1)
                4 -> AppRepo.openInfo(this, a)
                5 -> startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.component.packageName)))
            }
            rebuild(); true
        }
        m.show()
    }

    // ------------------------------------------------------------------ bara de litere + panou

    private val rowH get() = dp(48)

    private fun showPanel(letter: String, fingerY: Float) {
        panelApps = AppRepo.apps.filter { it.letter == letter }
        panel.removeAllViews()
        panel.addView(TextView(this).apply {
            text = letter; textSize = 13f; setTextColor(th.sub); setPadding(dp(10), dp(4), 0, dp(4))
        }, LinearLayout.LayoutParams(-1, dp(26)))
        for (a in panelApps.take(12)) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
            }
            r.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
            r.addView(TextView(this).apply {
                text = a.label; textSize = 16f; setTextColor(th.text); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            panel.addView(r, LinearLayout.LayoutParams(-1, rowH))
        }
        hovered = -1
        val h = dp(26) + minOf(panelApps.size, 12) * rowH + dp(12)
        val loc = IntArray(2); root.getLocationOnScreen(loc)
        panelTop = (fingerY - loc[1] - h / 2f).coerceIn(dp(24).toFloat(), (root.height - h - dp(24)).toFloat().coerceAtLeast(dp(24).toFloat()))
        panel.translationY = panelTop
        panel.visibility = View.VISIBLE
    }

    private fun hover(x: Float, y: Float) {
        if (panel.visibility != View.VISIBLE) return
        val loc = IntArray(2); panel.getLocationOnScreen(loc)
        val inside = x < loc[0] + panel.width + dp(24) && x > loc[0] - dp(40)
        val idx = if (inside) ((y - loc[1] - dp(6) - dp(26)) / rowH).toInt() else -1
        val n = minOf(panelApps.size, 12)
        val h = if (idx in 0 until n) idx else -1
        if (h != hovered) {
            hovered = h
            for (i in 0 until n) {
                panel.getChildAt(i + 1).background = if (i == h) GradientDrawable().apply { setColor(th.accentBg); cornerRadius = 4 * d } else null
            }
            if (h >= 0) panel.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun release(letter: String?, x: Float, y: Float) {
        val pick = panelApps.getOrNull(hovered)
        panel.visibility = View.GONE
        hovered = -1
        when {
            pick != null -> launch(pick)
            letter != null && x >= 0 -> openDrawer(letter, false)
        }
    }

    // ------------------------------------------------------------------ lista completă

    private fun openDrawer(letter: String?, focusSearch: Boolean) {
        drawer.visibility = View.VISIBLE
        search.setText("")
        adapter.setQuery("")
        if (letter != null) listView.setSelection(adapter.positionOf(letter))
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (focusSearch) {
            search.requestFocus()
            search.post { imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        } else {
            imm.hideSoftInputFromWindow(search.windowToken, 0)
        }
    }

    private fun closeDrawer() {
        if (!this::drawer.isInitialized) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        drawer.visibility = View.GONE
        panel.visibility = View.GONE
    }

    /** Lista: titluri de literă + aplicații; la căutare doar rezultatele. */
    inner class DrawerAdapter : BaseAdapter() {
        private var items: List<Any> = emptyList()

        fun reload() = setQuery(if (this@LauncherActivity::search.isInitialized) search.text.toString() else "")

        fun setQuery(q: String) {
            items = if (q.isBlank()) {
                val out = mutableListOf<Any>()
                var last = ""
                for (a in AppRepo.apps) {
                    if (a.letter != last) { out += a.letter; last = a.letter }
                    out += a
                }
                out
            } else AppRepo.search(q)
            notifyDataSetChanged()
        }

        fun appAt(pos: Int) = items.getOrNull(pos) as? AppEntry
        fun firstApp() = items.firstOrNull { it is AppEntry } as? AppEntry
        fun positionOf(letter: String) = items.indexOf(letter).coerceAtLeast(0)

        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (items[p] is String) 0 else 1
        override fun isEnabled(p: Int) = items[p] is AppEntry

        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val it = items[p]
            if (it is String) {
                val v = (convert as? TextView) ?: TextView(this@LauncherActivity).apply {
                    textSize = 13f; setTextColor(th.sub); setPadding(dp(4), dp(14), 0, dp(4))
                    setTypeface(typeface, Typeface.BOLD)
                }
                v.text = it
                return v
            }
            val a = it as AppEntry
            val row = (convert as? LinearLayout) ?: LinearLayout(this@LauncherActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(8), dp(4), dp(8))
                addView(ImageView(context), LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(16) })
                addView(TextView(context).apply { textSize = 18f; setTextColor(th.text); isSingleLine = true })
            }
            (row.getChildAt(0) as ImageView).setImageDrawable(a.icon)
            (row.getChildAt(1) as TextView).text = a.label
            return row
        }
    }
}
