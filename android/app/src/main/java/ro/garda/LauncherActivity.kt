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

    private lateinit var root: GestureFrame
    private lateinit var topSpace: View
    private lateinit var bottomSpace: View
    private lateinit var favScroll: ScrollView
    private var style: HomeStyle? = null
    private var insetTop = 0
    private var insetBot = 0
    private lateinit var quick: LinearLayout
    private lateinit var scrim: View
    private lateinit var actionBtn: ImageView
    private lateinit var home: LinearLayout
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var favList: LinearLayout
    private lateinit var widgets: LinearLayout
    private lateinit var info: LinearLayout
    private lateinit var host: android.appwidget.AppWidgetHost
    private val onNotifs: () -> Unit = { refreshLive(); refreshMediaButton() }
    private var mediaBtn: ImageView? = null
    private lateinit var bottom: LinearLayout
    private lateinit var bar: AlphabetBar
    private lateinit var letterBubble: TextView
    private lateinit var panelScrim: View
    private lateinit var reachHint: TextView
    private lateinit var morph: MorphOverlay
    private lateinit var trail: GestureTrail
    private var morphReturn = false
    private fun dur(ms: Int): Long = (style ?: HomeStyle(this)).dur(ms.toLong())
    private lateinit var panel: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var listView: ListView
    private lateinit var fab: ImageView
    private val adapter = DrawerAdapter()

    private var panelApps: List<AppEntry> = emptyList()
    private var panelTop = 0f
    private val panelRows = ArrayList<LinearLayout>()
    private var hovered = -1
    private val onAppsChanged: () -> Unit = { rebuild(); AppRepo.prewarm() }

    private val GREEN = 0xFF34C759.toInt()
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
        AppRepo.prewarm()
        buildUi()
        prefs.registerOnSharedPreferenceChangeListener(prefWatch)
        AppRepo.addListener(onAppsChanged)
        Notifs.addListener(onNotifs)
        host = android.appwidget.AppWidgetHost(this, WIDGET_HOST_ID)
        rebuild()
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        runCatching { host.startListening() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { host.stopListening() }
    }

    override fun onDestroy() {
        AppRepo.removeListener(onAppsChanged)
        Notifs.removeListener(onNotifs)
        super.onDestroy()
    }

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { updateClock(); refreshLive() }
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(tick, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        updateClock()
        Notifs.startMedia(this)
        // refacem ecranul doar dacă s-a schimbat ceva (setări, aplicații, Tandem); altfel doar datele vii
        val tk = tandemKey()
        if (dirty || tk != lastTandem) { dirty = false; lastTandem = tk; rebuild() }
        else { refreshLive(); refreshMediaButton() }
        if (this::quick.isInitialized && quick.visibility == View.VISIBLE) buildQuick() // ex. după panoul Wi-Fi
        else if (this::quick.isInitialized && term.visibility != View.VISIBLE) {
            // întors dintr-o aplicație: nicio animație rămasă la jumătate (ecran estompat / umbră)
            scrim.visibility = View.GONE; scrim.alpha = 0f
            quick.visibility = View.GONE
            if (panel.visibility != View.VISIBLE) {
                bar.visibility = View.VISIBLE
                home.alpha = 1f; Tween.prop(home, "a", 1f, 0)
                if (android.os.Build.VERSION.SDK_INT >= 31) home.setRenderEffect(null)
            }
        }
        Weather.refresh(this) { refreshLive() }
        if (this::morph.isInitialized) root.post { playReturn() }
        askDefaultOnce()
    }

    override fun onPause() {
        super.onPause()
        resetReach()
        runCatching { unregisterReceiver(tick) }
    }

    /** Butonul Home apăsat pe ecranul principal: închidem lista și ne întoarcem sus. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeDrawer()
        closePanel()
        if (this::quick.isInitialized) { closeQuick(); closeTerminal() }
        resetReach()
        handleIntent(intent)
    }

    /** Prima dată: Garda cere să devină ecranul principal (o singură dată; din Setări oricând). */
    private fun askDefaultOnce() {
        if (prefs.getBoolean("askedDefault", false) || DefaultHome.isDefault(this)) return
        prefs.edit().putBoolean("askedDefault", true).apply()
        root.postDelayed({ DefaultHome.request(this) }, 600)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_ADD_WIDGET, false) == true) {
            i.removeExtra(EXTRA_ADD_WIDGET)
            root.post { pickWidget() }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            home.translationY != 0f -> resetReach()
            panel.visibility == View.VISIBLE -> closePanel()
            quick.visibility == View.VISIBLE -> closeQuick()
            term.visibility == View.VISIBLE -> closeTerminal()
            drawer.visibility == View.VISIBLE -> closeDrawer()
        }
    }

    // ------------------------------------------------------------------ UI

    private fun tv(s: String, size: Float, color: Int = textOnWall, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        setShadowLayer(3f, 0f, 1f, 0x55000000)
    }

    private fun iconButton(res: Int, color: Int = textOnWall, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { onClick() }
    }

    private fun buildUi() {
        root = GestureFrame(this).apply {
            // glisare de la stânga la dreapta pe ecranul principal: setările rapide
            // setările rapide urmează degetul: spre dreapta se deschid, spre stânga se închid
            // spre dreapta: setările rapide; spre stânga: terminalul (din dreapta)
            canHDrag = { dx -> drawer.visibility != View.VISIBLE && panel.visibility != View.VISIBLE && when {
                quick.visibility == View.VISIBLE -> dx < 0
                term.visibility == View.VISIBLE -> dx > 0
                else -> true
            }.also { if (it) dragTerm = term.visibility == View.VISIBLE || (quick.visibility != View.VISIBLE && dx < 0) } }
            onHDrag = { dx -> if (dragTerm) dragTerminal(dx) else dragQuick(dx) }
            onHDragEnd = { dx, vx -> if (dragTerm) endDragTerminal(dx, vx) else endDragQuick(dx, vx) }
            edgeFree = { quick.visibility == View.VISIBLE || term.visibility == View.VISIBLE }
            onPullCancel = { resetReach() }
            // ecran stricat sus: tragi în jos și tot ecranul principal coboară după deget
            canPull = {
                (style ?: HomeStyle(this@LauncherActivity)).reach && drawer.visibility != View.VISIBLE &&
                    quick.visibility != View.VISIBLE && term.visibility != View.VISIBLE && !favScroll.canScrollVertically(-1)
            }
            canPullUp = { home.translationY > 0f && drawer.visibility != View.VISIBLE && term.visibility != View.VISIBLE }
            onPullStart = { pullBase = home.translationY; root.removeCallbacks(reachReset) }
            onPull = { dy -> setReach((pullBase + dy).coerceIn(0f, root.height * 0.75f)) }
            onPullEnd = { _ -> pullEnd(home.translationY) }
            // gesturi desenate (cerc, triunghi...) pe ecranul principal
            canDraw = { dx, dy ->
                Gestures.enabled(this@LauncherActivity) && drawer.visibility != View.VISIBLE && quick.visibility != View.VISIBLE &&
                    term.visibility != View.VISIBLE &&
                    // o mișcare verticală e derulare, dacă lista de favorite chiar se poate derula
                    !(kotlin.math.abs(dy) > kotlin.math.abs(dx) * 2 && favScroll.canScrollVertically(if (dy > 0) -1 else 1))
            }
            onStroke = { pts -> trail.draw(pts) }
            onStrokeEnd = { pts -> strokeEnd(pts) }
        }

        home = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(40), dp(8)) }

        // antet: ceas, dată, căutare
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val clockBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clock = tv("", 64f).apply { typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); letterSpacing = -0.03f; includeFontPadding = false }
        date = tv("", 15f, subOnWall).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = 0.02f; setPadding(dp(2), dp(2), 0, 0) }
        info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, 0) }
        clockBox.addView(clock); clockBox.addView(date); clockBox.addView(info)
        clockBox.setOnClickListener { openClockApp() }
        header.addView(clockBox, LinearLayout.LayoutParams(0, -2, 1f))
        home.addView(header)

        // widget-uri (muzică, numărători, widget-uri din alte aplicații) + favorite jos
        widgets = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        favList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(widgets, LinearLayout.LayoutParams(-1, -2))
        topSpace = View(this); bottomSpace = View(this)
        col.addView(topSpace, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(favList, LinearLayout.LayoutParams(-1, -2))
        col.addView(bottomSpace, LinearLayout.LayoutParams(-1, 0, 0.001f))
        // apăsare lungă pe o zonă goală a ecranului principal: meniul ecranului principal
        col.setOnLongClickListener { homeMenu(); true }
        // dacă widget-urile își schimbă înălțimea (ex. apare muzica), aplicațiile rămân la locul ales
        widgets.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot) favList.post { applyFavTop() } }
        home.setOnLongClickListener { homeMenu(); true }
        favScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(col) }
        home.addView(favScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // jos: setări + Tandem
        bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        root.addView(home, FrameLayout.LayoutParams(-1, -1))
        // bara de jos stă pe toată lățimea: setările la stânga și butonul de acțiune la dreapta, la aceeași distanță de margine
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // panoul cu aplicațiile literei (apare lângă deget)
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        // ecran coborât: zona goală de deasupra; o atingere îl urcă înapoi
        reachHint = TextView(this).apply {
            text = "Tap or swipe up to go back"; textSize = 13f; setTextColor(0xCCFFFFFF.toInt())
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM; setPadding(0, 0, 0, dp(10))
            setShadowLayer(4f, 0f, 1f, 0x66000000)
            visibility = View.GONE
            setOnClickListener { resetReach() }
        }
        root.addView(reachHint, FrameLayout.LayoutParams(-1, 1, Gravity.TOP))

        // lista literei (stil Niagara): doar aplicațiile literei, în stânga, peste fundal estompat
        panelScrim = View(this).apply {
            setBackgroundColor(0x73000000); visibility = View.GONE
            setOnClickListener { closePanel() }
        }
        root.addView(panelScrim, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.START).apply { marginStart = dp(20); marginEnd = dp(150) })

        // lista cu toate aplicațiile + căutare
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // peste imaginea de fundal, întunecată, ca lista să se citească bine
            setBackgroundColor(0xE60C0D0F.toInt())
            setPadding(dp(16), dp(12), dp(40), 0)
            visibility = View.GONE
            isClickable = true
        }
        search = EditText(this).apply {
            hint = "Search apps"
            setHintTextColor(th.dim)
            setTextColor(th.text)
            textSize = 18f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 6 * d }
            setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
            setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(R.drawable.lc_search, 0xCCFFFFFF.toInt()), null, null, null)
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

        // butonul de căutare din colțul de jos (în listă): deschide căutarea cu tastatura pregătită
        fab = ImageView(this).apply {
            setImageResource(R.drawable.lc_search)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 28 * d; setStroke(dp(1), 0x26FFFFFF) }, null)
            elevation = 6 * d
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
            setOnClickListener { showSearch() }
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { marginEnd = dp(56); bottomMargin = dp(24) })

        // setările rapide (glisare spre dreapta pe ecranul principal)
        scrim = View(this).apply {
            setBackgroundColor(0x66000000); visibility = View.GONE; alpha = 0f
            setOnClickListener { closeQuick(); closeTerminal() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        quick = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF2121316.toInt())
            setPadding(dp(20), dp(24), dp(20), dp(24))
            visibility = View.GONE
            isClickable = true
            elevation = 16 * d
        }
        root.addView(quick, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.86f).toInt(), -1, Gravity.START))
        // terminalul: la fel, dar din dreapta (glisare spre stânga)
        term = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF60B0C0E.toInt())
            visibility = View.GONE
            isClickable = true
            elevation = 16 * d
        }
        root.addView(term, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.86f).toInt(), -1, Gravity.END))
        terminal = TerminalPanel(this, term) { closeTerminal() }

        // animația butonului de acțiune (deasupra a tot)
        morph = MorphOverlay(this).apply { visibility = View.GONE; elevation = 30 * d }
        trail = GestureTrail(this).apply { visibility = View.GONE; elevation = 28 * d }

        // cercul mare cu litera curentă, sus în stânga (cât timp tragi pe litere)
        letterBubble = TextView(this).apply {
            textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Accent.GARDA) }
            elevation = 12 * d
            visibility = View.GONE
        }
        root.addView(letterBubble, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.START).apply { leftMargin = dp(20); topMargin = dp(48) })

        // bara de litere: deasupra tuturor
        bar = AlphabetBar(this).apply {
            color = textOnWall
            // litera curentă: cerc deschis la culoare, cu litera închisă (ca în Niagara)
            accent = 0xEEE8EAED.toInt(); onAccent = 0xFF2A2B2F.toInt()
            // în lista completă (sau modul „Full list”) bara derulează lista; altfel doar aplicațiile literei
            // modul „litera”: doar aplicațiile literei, și când lista completă e deschisă (o ascundem cât ții degetul)
            onLetter = { l, y -> showBubble(l); if (listMode()) scrollToLetter(l) else showPanel(l, y) }
            onMove = { x, y -> if (!listMode()) hover(x, y) }
            onRelease = { l, x, y -> hideBubble(); if (listMode()) adapter.setActive(null) else release(l, x, y) }
        }
        root.addView(bar, FrameLayout.LayoutParams(-1, -1, Gravity.END))
        root.addView(trail, FrameLayout.LayoutParams(-1, -1))
        root.addView(morph, FrameLayout.LayoutParams(-1, -1))

        // ferestrele sistemului (bara de sus / jos): păstrăm conținutul liber
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            val top = ins.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bot = ins.systemWindowInsetBottom
            insetTop = top; insetBot = bot
            applyInsets()
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin = bot + dp(24)

            ins
        }
        setContentView(root)
    }

    /** Gest terminat: forma recunoscută (arătată ideal pentru o clipă) și acțiunea ei. */
    private fun strokeEnd(pts: List<Gestures.P>) {
        if (pts.isEmpty()) { trail.hide(); return }
        val m = Gestures.recognize(pts)
        val action = m?.let { Gestures.action(this, it.shape.id) }
        if (m == null || action == null || action == "none") { trail.fail(); return }
        val ideal = Gestures.idealIn(m.shape, pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
        root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
        trail.showIdeal(ideal, Actions.describe(this, action).first, (style ?: HomeStyle(this)).dur(700)) {
            Actions.run(this, action) { launcherAction(it) }
        }
    }

    private val reachReset = Runnable { resetReach() }

    private var pullBase = 0f

    /** Ecranul principal coborât cu [y]; deasupra, zona goală se poate atinge ca să-l urci. */
    private fun setReach(y: Float) {
        home.translationY = y
        bottom.translationY = y
        reachHint.visibility = if (y > dp(40)) View.VISIBLE else View.GONE
        reachHint.layoutParams.height = y.toInt().coerceAtLeast(1)
        reachHint.requestLayout()
    }

    private fun pullEnd(y: Float) {
        val st = style ?: HomeStyle(this)
        if (st.reachSnap || y < dp(60)) { resetReach(); return }
        // rămâne coborât, ca să poți atinge ce era sus; revine la o atingere sus, glisare în sus, Înapoi sau după 15 s
        root.postDelayed(reachReset, 15_000)
    }

    private fun resetReach() {
        root.removeCallbacks(reachReset)
        if (!this::home.isInitialized || home.translationY == 0f) return
        val from = home.translationY
        Tween(dur(150), Tween.DECEL, { t -> setReach(from * (1 - t)) }).start()
    }

    /** Marginile ecranului + zona de sus ignorată (ecran stricat sus) + marginea aleasă. */
    private fun applyInsets() {
        val st = style ?: HomeStyle(this)
        val off = st.topOffsetPx(root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels)
        home.setPadding(dp(st.side), insetTop + off + dp(16), dp(40), insetBot + dp(10) + dp(64))
        bottom.setPadding(dp(st.side), 0, dp(st.side), 0)
        // butonul de acțiune și Tandem: aceeași distanță de jos ca de la margini
        (bottom.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBot + dp(st.side)
        // bara de litere se oprește deasupra barei de jos, ca butonul de acțiune să primească atingerea
        (bar.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBot + dp(st.side) + dp(st.actionSize) + dp(12)
        bar.letterSizeDp = st.letterSize.toFloat()
        date.textSize = st.dateSize.toFloat()
        bottom.requestLayout()
        quick.setPadding(dp(20), insetTop + off + dp(20), dp(20), insetBot + dp(20))
        quick.gravity = Gravity.BOTTOM
        // cu tastatura deschisă și partea de sus ignorată rămâne prea puțin: urcăm cât să se vadă rândul de scris
        val h = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val termTop = minOf(insetTop + off, h - insetBot - dp(230)).coerceAtLeast(insetTop)
        term.setPadding(dp(12), termTop + dp(8), dp(12), insetBot + dp(12))
        drawer.setPadding(dp(st.listSide), insetTop + off + dp(12), dp(40), insetBot)
        (panel.layoutParams as FrameLayout.LayoutParams).marginStart = dp(st.side)
        bar.setPadding(0, insetTop + off, 0, 0)
    }

    private fun tinted(res: Int, color: Int) = resources.getDrawable(res, theme).mutate().apply {
        setTint(color); setBounds(0, 0, dp(20), dp(20))
    }

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        date.text = SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(now).replaceFirstChar { it.uppercase() }
    }

    private fun openClockApp() {
        runCatching { startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ------------------------------------------------------------------ conținut

    private fun rebuild() {
        if (!this::favList.isInitialized) return
        bar.letters = AppRepo.letters(this)
        adapter.reload()

        favList.removeAllViews()
        val st = HomeStyle(this).also { style = it }
        applyInsets()
        if (prefs.getInt("favTop", -1) >= 0) {
            // poziția aleasă cu „Move widgets”: aplicațiile încep la o înălțime fixă a ecranului
            (topSpace.layoutParams as LinearLayout.LayoutParams).weight = 0f
            (bottomSpace.layoutParams as LinearLayout.LayoutParams).weight = 1f
            favList.post { applyFavTop() }
        } else {
            (topSpace.layoutParams as LinearLayout.LayoutParams).apply { weight = st.align.toFloat().coerceAtLeast(0.001f); height = 0 }
            (bottomSpace.layoutParams as LinearLayout.LayoutParams).weight = (100 - st.align).toFloat().coerceAtLeast(0.001f)
        }
        topSpace.requestLayout()
        clock.visibility = if (st.clockSize > 0) View.VISIBLE else View.GONE
        clock.textSize = st.clockSize.toFloat().coerceAtLeast(1f)
        clock.typeface = Typeface.create(when (st.clockWeight) { 1 -> "sans-serif-light"; 2 -> "sans-serif-medium"; else -> "sans-serif-thin" }, Typeface.NORMAL)
        date.visibility = if (st.showDate) View.VISIBLE else View.GONE
        bar.idleVisible = st.lettersOnHome || drawer.visibility == View.VISIBLE
        bar.arc = !listMode()
        bar.bandHeight = st.alphaHeight / 100f
        bar.bandCenter = st.alphaPos / 100f
        bar.follow = st.alphaFollow
        bar.touchDp = st.alphaTouch.toFloat()
        bar.slow = st.alphaSlow / 100f
        val size = st.textSize.toFloat()
        val icons = st.iconSize > 0
        val favs = AppRepo.favorites(this)
        if (favs.isEmpty()) {
            favList.addView(tv("No favorite apps yet.\nSlide along the right edge and long-press an app to add it.", 15f, subOnWall)
                .apply { setPadding(0, dp(8), 0, dp(8)) })
        }
        for (a in favs) favList.addView(appRow(a, size, icons, true))
        refreshLive()
        buildHostedWidgets()

        // jos: setări și (dacă e activat) Tandem; în dreapta butonul de acțiune
        bottom.removeAllViews()
        // setările Garda: din setările rapide (glisare spre dreapta), nu mai sunt pe ecranul principal
        if (getSharedPreferences("launcher", MODE_PRIVATE).getBoolean("tandem", false)) {
            val connected = Engine.current != null
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(16), 0)
                background = glass(22)
                // ca la butonul de acțiune: forma crește din cip până umple ecranul, apoi apare Tandem
                setOnClickListener { v -> openWithMorph(v, R.drawable.lc_monitor) { startActivity(Intent(this@LauncherActivity, TandemActivity::class.java)) } }
            }
            t.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_monitor)
                imageTintList = ColorStateList.valueOf(if (connected) GREEN else subOnWall)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            t.addView(tv(if (connected) "Tandem · " + Engine.pcLabel(this) else "Tandem", 14f, textOnWall).apply {
                setPadding(dp(8), 0, 0, 0); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = dp(170)
            })
            // aceeași înălțime ca butonul de acțiune
            t.background = glass(st.actionSize / 2)
            bottom.addView(t, LinearLayout.LayoutParams(-2, dp(st.actionSize)))
        }
        bottom.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        mediaBtn = mediaButton()
        bottom.addView(mediaBtn, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(12) })
        refreshMediaButton()
        val asz = dp(st.actionSize)
        bottom.addView(actionButton(), LinearLayout.LayoutParams(asz, asz))
    }

    private fun appRow(a: AppEntry, size: Float, icons: Boolean, fav: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val sp = dp((style ?: HomeStyle(this@LauncherActivity)).spacing)
            setPadding(dp(8), sp, dp(8), sp)
            background = pressable(16)
            setOnClickListener { launch(a, it) }
            setOnLongClickListener { appMenu(it, a, fav); true }
        }
        val isz = (style ?: HomeStyle(this)).iconSize
        if (icons) row.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(isz), dp(isz)).apply { marginEnd = dp(18) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nameRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nameRow.addView(tv(a.label, size, textOnWall).apply {
            typeface = (style ?: HomeStyle(this@LauncherActivity)).typeface(); letterSpacing = 0.01f
            isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        // notificările aplicației, direct în listă
        val ns = if (fav && prefs.getBoolean("wNotifs", true)) Notifs.byPackage[a.component.packageName].orEmpty() else emptyList()
        if (ns.isNotEmpty()) {
            // numărul: o bulină mică pe colțul iconiței
            (row.getChildAt(0) as? ImageView)?.let { iv ->
                row.removeView(iv)
                val holder = FrameLayout(this)
                holder.addView(iv, FrameLayout.LayoutParams(dp(isz), dp(isz), Gravity.CENTER))
                holder.addView(TextView(this).apply {
                    text = if (ns.size > 9) "9+" else ns.size.toString(); textSize = 10f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = GradientDrawable().apply { setColor(Accent.c(this@LauncherActivity)); cornerRadius = 9 * d; setStroke(dp(2), 0x66000000) }
                    setPadding(dp(5), 0, dp(5), 0); minWidth = dp(18)
                }, FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP or Gravity.END).apply { topMargin = -dp(4); rightMargin = -dp(4) })
                holder.clipChildren = false
                row.clipChildren = false
                row.addView(holder, 0, LinearLayout.LayoutParams(dp(isz) + dp(4), dp(isz) + dp(4)).apply { marginEnd = dp(14) })
            }
            val n = ns[0]
            texts.addView(nameRow)
            // previzualizare discretă: cine (îngroșat) · ce, pe un rând
            val who = n.title.ifBlank { "" }
            val sp = android.text.SpannableStringBuilder()
            if (who.isNotBlank()) {
                sp.append(who, android.text.style.StyleSpan(Typeface.BOLD), 0)
                if (n.text.isNotBlank()) sp.append("  ")
            }
            sp.append(n.text)
            texts.addView(TextView(this).apply {
                text = sp; textSize = 13f; setTextColor(0xCCFFFFFF.toInt()); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
                setShadowLayer(4f, 0f, 1f, 0x66000000)
                setPadding(0, dp(1), 0, 0)
                setOnClickListener { runCatching { n.intent?.send() }.onFailure { launch(a) } }
            })
        } else texts.addView(nameRow)
        row.addView(texts)
        return row
    }

    // ------------------------------------------------------------------ widget-uri

    private var mediaCard: View? = null
    private var liveBox: LinearLayout? = null
    private var notifsShown: Map<String, List<NotifItem>>? = null

    /** Partea care se schimbă des: vreme, alarmă, muzică, numărători, notificări. */
    private fun refreshLive() {
        if (!this::info.isInitialized) return
        // sub ceas: vremea și următoarea alarmă
        info.removeAllViews()
        val stl = style ?: HomeStyle(this)
        if (stl.showBattery) {
            val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = bi?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val sc = bi?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            val chg = (bi?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, 0) ?: 0) == android.os.BatteryManager.BATTERY_STATUS_CHARGING
            if (lvl >= 0) info.addView(infoLine(R.drawable.lc_battery_medium, "${lvl * 100 / sc}%" + if (chg) " · charging" else ""))
        }
        if (stl.showCalendar) nextEvent()?.let { info.addView(infoLine(R.drawable.lc_calendar, it)) }
        val w = Weather.now
        if (prefs.getBoolean("wWeather", true) && w != null) {
            val (txt, ic) = Weather.describe(w.code)
            info.addView(infoLine(ic, "${w.temp}°  $txt · ${w.city}  ${w.min}° / ${w.max}°"))
        }
        if (prefs.getBoolean("wAlarm", true)) {
            val am = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
            am.nextAlarmClock?.let {
                info.addView(infoLine(R.drawable.lc_alarm_clock, "Alarm " + SimpleDateFormat("EEE HH:mm", Locale.ENGLISH).format(Date(it.triggerTime))))
            }
        }

        // muzică + numărători
        val box = liveBox ?: LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { liveBox = it; widgets.addView(it, 0) }
        box.removeAllViews()
        if (prefs.getBoolean("wMedia", true)) Notifs.mediaInfo()?.let { box.addView(mediaCard(it)) }
        for (c in Countdowns.all(this)) {
            box.addView(card().apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply { setImageResource(R.drawable.lc_hourglass); imageTintList = ColorStateList.valueOf(subOnWall) },
                    LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(14) })
                addView(TextView(context).apply { text = c.title; textSize = 15f; setTextColor(textOnWall); isSingleLine = true },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(context).apply { text = Countdowns.left(c.at); textSize = 15f; setTextColor(textOnWall); setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)) })
            })
        }
        // notificările s-au schimbat: refacem lista de favorite
        if (notifsShown !== Notifs.byPackage) {
            val first = notifsShown == null
            notifsShown = Notifs.byPackage
            if (!first) rebuildFavoritesOnly()
        }
    }

    /** Următorul eveniment din calendar (azi / mâine), dacă e permis accesul. */
    private fun nextEvent(): String? {
        if (checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val now = System.currentTimeMillis()
        val uri = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon()
            .let { android.content.ContentUris.appendId(it, now); android.content.ContentUris.appendId(it, now + 2 * 86_400_000L); it.build() }
        return runCatching {
            contentResolver.query(uri, arrayOf(android.provider.CalendarContract.Instances.TITLE, android.provider.CalendarContract.Instances.BEGIN,
                android.provider.CalendarContract.Instances.ALL_DAY), null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    val begin = c.getLong(1)
                    val allDay = c.getInt(2) == 1
                    if (!allDay && begin < now) continue
                    val day = if (android.text.format.DateUtils.isToday(begin)) "" else "Tomorrow "
                    return@use c.getString(0) + " · " + (if (allDay) day.ifEmpty { "Today" }.trim() else day + SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(begin)))
                }
                null
            }
        }.getOrNull()
    }

    // ------------------------------------------------------------------ meniul ecranului principal

    /** Apăsare lungă pe ecranul principal: o foaie de jos cu opțiunile ecranului principal. */
    private fun homeMenu() {
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        fun tog(key: String, def: Boolean, after: (Boolean) -> Unit = {}): (Boolean) -> Unit = { on -> prefs.edit().putBoolean(key, on).apply(); after(on); rebuild() }
        Sheet(this).title("Home screen")
            .item(R.drawable.lc_clock, "Clock style", "Thin, normal, bold, small or hidden", chevron = true) { clockStyle() }
            .toggle(R.drawable.lc_calendar, "Calendar", "Next event under the date", prefs.getBoolean("showCalendar", false), set = tog("showCalendar", false) { on ->
                if (on && checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), 31)
            })
            .toggle(R.drawable.lc_sun, "Weather", Weather.city(this).ifBlank { "Set your city in settings" }, prefs.getBoolean("wWeather", true),
                set = tog("wWeather", true) { Weather.refresh(this, true) { refreshLive() } })
            .item(R.drawable.lc_plus, "Add custom widget", chevron = true) { pickWidget() }
            .item(R.drawable.lc_chevrons_up_down, "Move widgets", "Choose where the apps start", chevron = true) { moveWidgets() }
            .toggle(R.drawable.lc_play, "Show media player", "While playing music", prefs.getBoolean("wMedia", true), set = tog("wMedia", true))
            .toggle(R.drawable.lc_battery_medium, "Show battery percentage", null, prefs.getBoolean("showBattery", false), set = tog("showBattery", false))
            .toggle(R.drawable.lc_music, "Music button", "In the bottom bar: tap to pause, slide for next / previous / mute", prefs.getBoolean("mediaButton", true), set = tog("mediaButton", true))
            .gap()
            .item(R.drawable.lc_star, "Edit favorites", chevron = true) { openSettings("Favorites") }
            .item(R.drawable.lc_settings, "Home screen settings", chevron = true) { openSettings("Home screen") }
            .item(R.drawable.lc_sliders_horizontal, "All Garda settings", chevron = true) { openSettings(null) }
            .show()
    }

    private fun clockStyle() {
        val cur = when { prefs.getInt("clockSize", 64) == 0 -> 4; prefs.getInt("clockSize", 64) < 40 -> 3; else -> prefs.getInt("clockWeight", 0) }
        val sh = Sheet(this).title("Clock style")
        listOf("Thin", "Normal", "Bold", "Small", "Hidden").forEachIndexed { i, n ->
            sh.item(R.drawable.lc_clock, n, selected = i == cur) {
                val e = prefs.edit()
                when (i) {
                    0, 1, 2 -> { e.putInt("clockWeight", i); if (prefs.getInt("clockSize", 64) < 40) e.putInt("clockSize", 64) }
                    3 -> e.putInt("clockSize", 36)
                    4 -> e.putInt("clockSize", 0)
                }
                e.apply(); rebuild()
            }
        }
        sh.show()
    }

    // ------------------------------------------------------------------ mutarea widget-urilor (unde încep aplicațiile)

    /** Pune începutul listei de favorite la înălțimea aleasă (favTop, ‰ din înălțimea ecranului). */
    private fun applyFavTop(pm: Int = prefs.getInt("favTop", -1)) {
        if (pm < 0 || root.height == 0) return
        val target = pm / 1000f * root.height
        val lp = topSpace.layoutParams as LinearLayout.LayoutParams
        val loc = IntArray(2); val rl = IntArray(2)
        favList.getLocationOnScreen(loc); root.getLocationOnScreen(rl)
        val now = (loc[1] - rl[1]).toFloat()
        val h = (lp.height + (target - now)).toInt().coerceAtLeast(0)
        if (kotlin.math.abs(h - lp.height) > 1) { lp.weight = 0f; lp.height = h; topSpace.requestLayout() }
    }

    /**
     * Ca în Niagara: o bară pe ecranul principal arată unde încep aplicațiile; o tragi în sus sau în jos.
     * Deasupra ei stau ceasul și widget-urile.
     */
    private fun moveWidgets() {
        closeDrawer()
        val loc = IntArray(2); val rl = IntArray(2)
        favList.getLocationOnScreen(loc); root.getLocationOnScreen(rl)
        var y = (loc[1] - rl[1]).toFloat()
        val ov = FrameLayout(this).apply { setBackgroundColor(0x55000000); elevation = 27 * d; isClickable = true }
        val line = View(this).apply { setBackgroundColor(0xFF34C759.toInt()) }
        val pill = TextView(this).apply {
            text = "⇕  Apps start here"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply { setColor(Accent.c(this@LauncherActivity)); cornerRadius = 22 * d }
        }
        ov.addView(line, FrameLayout.LayoutParams(-1, dp(3)))
        ov.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
        fun place() {
            line.translationY = y - dp(1)
            pill.translationY = y - dp(22)
        }
        place()
        // jos: gata, adaugă, elimină
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun b(label: String, primary: Boolean, f: () -> Unit) = btns.addView(TextView(this).apply {
            text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply { setColor(if (primary) Accent.c(this@LauncherActivity) else 0xE6232428.toInt()); cornerRadius = 22 * d }
            setOnClickListener { f() }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5); marginEnd = dp(5) })
        b("Reset", false) { prefs.edit().remove("favTop").apply(); root.removeView(ov); rebuild() }
        b("Remove widgets", false) { root.removeView(ov); removeWidgetsSheet() }
        b("Add", false) { root.removeView(ov); pickWidget() }
        b("Done", true) { root.removeView(ov) }
        ov.addView(btns, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = insetBot + dp(20) })
        ov.addView(TextView(this).apply {
            text = "Drag anywhere to move where the apps start"; textSize = 13f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = insetBot + dp(80) })
        ov.setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN || e.actionMasked == android.view.MotionEvent.ACTION_MOVE) {
                val maxY = root.height - insetBot - dp(160).toFloat()
                y = e.y.coerceIn(insetTop + dp(40).toFloat(), maxY)
                place()
                val pm = (y / root.height * 1000).toInt()
                prefs.edit().putInt("favTop", pm).apply()
                (topSpace.layoutParams as LinearLayout.LayoutParams).weight = 0f
                (bottomSpace.layoutParams as LinearLayout.LayoutParams).weight = 1f
                applyFavTop(pm)
            }
            true
        }
        root.addView(ov, FrameLayout.LayoutParams(-1, -1))
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    private fun removeWidgetsSheet() {
        val ids = widgetIds()
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        val sh = Sheet(this).title("Remove widgets", if (ids.isEmpty()) "No widgets from other apps yet" else "Tap a widget to remove it")
        for (id in ids) {
            val info = awm.getAppWidgetInfo(id)
            val label = info?.loadLabel(packageManager) ?: "Widget"
            val ic = info?.let { runCatching { packageManager.getApplicationIcon(it.provider.packageName) }.getOrNull() }
            sh.item(R.drawable.lc_trash_2, label, info?.provider?.packageName?.let { p ->
                runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrNull()
            }, drawable = ic) {
                setWidgetIds(widgetIds() - id)
                runCatching { host.deleteAppWidgetId(id) }
                buildHostedWidgets()
            }
        }
        sh.show()
    }

    private fun openSettings(page: String?) {
        startActivity(Intent(this, LauncherSettingsActivity::class.java).apply { if (page != null) putExtra("page", page) })
    }

    private fun rebuildFavoritesOnly() {
        favList.removeAllViews()
        val st = style ?: HomeStyle(this)
        val size = st.textSize.toFloat()
        val icons = st.iconSize > 0
        for (a in AppRepo.favorites(this)) favList.addView(appRow(a, size, icons, true))
    }

    private fun infoLine(icon: Int, text: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3), 0, 0)
        addView(ImageView(context).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(subOnWall) },
            LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
        addView(tv(text, 14f, subOnWall))
    }

    private fun card() = LinearLayout(this).apply {
        background = glass(18)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }

    /** „Sticlă”: negru translucid cu o margine fină deschisă, peste imaginea de fundal. */
    private fun glass(radius: Int) = GradientDrawable().apply {
        setColor(0x59101114); cornerRadius = radius * d; setStroke(dp(1), 0x1FFFFFFF)
    }

    /** Fundal care se luminează discret la apăsare. */
    private fun pressable(radius: Int) = android.graphics.drawable.RippleDrawable(
        ColorStateList.valueOf(0x26FFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius * d }
    )

    private fun glassIcon(res: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(textOnWall)
        setPadding(dp(11), dp(11), dp(11), dp(11))
        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), glass(22), null)
        setOnClickListener { onClick() }
    }

    private fun mediaCard(m: Notifs.MediaInfo): View {
        val c = card().apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this).apply {
            if (m.art != null) setImageBitmap(m.art) else { setImageResource(R.drawable.lc_music); imageTintList = ColorStateList.valueOf(th.sub); setPadding(dp(10), dp(10), dp(10), dp(10)) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 10 * d }
            clipToOutline = true
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(14) })
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(TextView(this).apply { text = m.title; textSize = 15f; setTextColor(textOnWall); setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        t.addView(TextView(this).apply { text = m.artist; textSize = 13f; setTextColor(subOnWall); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        top.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        runCatching { packageManager.getApplicationIcon(m.app) }.getOrNull()?.let { ic ->
            top.addView(ImageView(this).apply { setImageDrawable(ic) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(10) })
        }
        c.addView(top)
        // butoanele pe un rând separat, cu loc destul
        val ctr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
        val tc = Notifs.media?.transportControls
        fun btn(icon: Int, big: Boolean = false, f: () -> Unit) = ctr.addView(ImageView(this).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(textOnWall)
            val p = if (big) dp(12) else dp(11)
            setPadding(p, p, p, p); background = pressable(24); setOnClickListener { f() }
        }, LinearLayout.LayoutParams(if (big) dp(52) else dp(46), if (big) dp(52) else dp(46)).apply { marginStart = dp(14); marginEnd = dp(14) })
        btn(R.drawable.lc_skip_back) { tc?.skipToPrevious() }
        btn(if (m.playing) R.drawable.lc_pause else R.drawable.lc_play, true) { if (m.playing) tc?.pause() else tc?.play() }
        btn(R.drawable.lc_skip_forward) { tc?.skipToNext() }
        c.addView(ctr, LinearLayout.LayoutParams(-1, -2))
        c.setOnClickListener { packageManager.getLaunchIntentForPackage(m.app)?.let { startActivity(it) } }
        return c
    }

    // ---- widget-uri din alte aplicații (și al nostru)

    private fun widgetIds(): List<Int> = prefs.getString("widgets", "")!!.split(',').mapNotNull { it.toIntOrNull() }
    private fun setWidgetIds(l: List<Int>) = prefs.edit().putString("widgets", l.joinToString(",")).apply()

    private fun buildHostedWidgets() {
        // păstrăm cardul „live” (primul copil) și refacem restul
        while (widgets.childCount > 1) widgets.removeViewAt(1)
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        for (id in widgetIds()) {
            val info = awm.getAppWidgetInfo(id) ?: continue
            val v = runCatching { host.createView(this, id, info) }.getOrNull() ?: continue
            v.setAppWidget(id, info)
            val h = maxOf(info.minHeight, dp(80))
            widgets.addView(v, LinearLayout.LayoutParams(-1, h).apply { topMargin = dp(10) })
        }
    }

    /** Alegi un widget: grupate pe aplicații, cu iconița aplicației și previzualizarea widget-ului. */
    private fun pickWidget() {
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        val pm = packageManager
        val groups = awm.installedProviders.groupBy { it.provider.packageName }
            .map { (pkg, list) ->
                val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
                Triple(ai?.let { pm.getApplicationLabel(it).toString() } ?: pkg, ai?.let { pm.getApplicationIcon(it) }, list)
            }.sortedBy { it.first.lowercase() }
        if (groups.isEmpty()) return
        val previews = ArrayList<Pair<ImageView, android.appwidget.AppWidgetProviderInfo>>()
        val dlg = Sheet(this).title("Add widget")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dlg.view(col)
        for ((label, icon, list) in groups) {
            // antet: iconița și numele aplicației
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(14), 0, dp(8)) }
            head.addView(ImageView(this).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) })
            head.addView(TextView(this).apply { text = label; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            col.addView(head)
            for (p in list) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                        GradientDrawable().apply { setColor(0xFF25262B.toInt()); cornerRadius = 16 * d }, null)
                    setOnClickListener { dlg.dismiss { bindWidget(p) } }
                }
                // previzualizarea se încarcă în fundal (foaia apare imediat); până atunci iconița aplicației
                val img = ImageView(this).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    background = GradientDrawable().apply { setColor(0xFF1A1B1F.toInt()); cornerRadius = 10 * d }
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                }
                card.addView(img, LinearLayout.LayoutParams(-1, dp(120)))
                previews += img to p
                val cells = if (android.os.Build.VERSION.SDK_INT >= 31 && p.targetCellWidth > 0) "${p.targetCellWidth}×${p.targetCellHeight}"
                    else "${maxOf(1, (p.minWidth / resources.displayMetrics.density + 30).toInt() / 70)}×${maxOf(1, (p.minHeight / resources.displayMetrics.density + 30).toInt() / 70)}"
                card.addView(TextView(this).apply {
                    text = "${p.loadLabel(pm)}  ·  $cells"; textSize = 14f; setTextColor(0xDDFFFFFF.toInt()); setPadding(dp(4), dp(10), 0, 0)
                })
                col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            }
        }
        dlg.show()
        val dpi = resources.displayMetrics.densityDpi
        Thread {
            for ((iv, p) in previews) {
                val prev = runCatching { p.loadPreviewImage(this, dpi) }.getOrNull() ?: continue
                iv.post { iv.setImageDrawable(prev) }
            }
        }.start()
    }

    private var pendingWidget = -1

    private fun bindWidget(p: android.appwidget.AppWidgetProviderInfo) {
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        val id = host.allocateAppWidgetId()
        pendingWidget = id
        if (awm.bindAppWidgetIdIfAllowed(id, p.profile, p.provider, null)) {
            configureWidget(id)
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.profile), REQ_BIND)
        }
    }

    private fun configureWidget(id: Int) {
        val info = android.appwidget.AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.configure != null) {
            runCatching { host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null) }
                .onFailure { addWidget(id) }
        } else addWidget(id)
    }

    private fun addWidget(id: Int) {
        setWidgetIds(widgetIds() + id)
        pendingWidget = -1
        buildHostedWidgets()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val id = pendingWidget
        if (id < 0) return
        when {
            resultCode != RESULT_OK -> { host.deleteAppWidgetId(id); pendingWidget = -1 }
            requestCode == REQ_BIND -> configureWidget(id)
            requestCode == REQ_CONFIG -> addWidget(id)
        }
    }

    companion object {
        const val WIDGET_HOST_ID = 1024
        const val EXTRA_ADD_WIDGET = "addWidget"
        private const val REQ_BIND = 11
        private const val REQ_CONFIG = 12
    }

    private fun launch(a: AppEntry, v: View? = null) {
        val r = v?.let { val loc = IntArray(2); it.getLocationOnScreen(loc); Rect(loc[0], loc[1], loc[0] + it.width, loc[1] + it.height) }
        AppRepo.launch(this, a, r)
        root.postDelayed({ closeDrawer() }, 300)
    }

    /** Meniul de la apăsare lungă: un card cu iconițe, lângă aplicație. */
    /** Apăsare lungă pe o aplicație: foaie de jos cu opțiunile ei. */
    private fun appMenu(anchor: View, a: AppEntry, inFavorites: Boolean) {
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val fav = AppRepo.isFavorite(this, a)
        val sh = Sheet(this)
        sh.onDismiss = { rebuild() }
        // antet: iconița (altă iconiță) + numele (redenumire), info în dreapta
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(12)) }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(14), dp(8))
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), GradientDrawable().apply { setColor(Sheet.ROW); cornerRadius = 16 * d }, null)
        }
        val icon = ImageView(this).apply { setImageDrawable(a.icon) }
        pill.addView(icon, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
        pill.addView(TextView(this).apply {
            text = a.label; textSize = 19f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = dp(190)
            setCompoundDrawablesRelative(null, null, tinted(R.drawable.lc_pencil, 0x99FFFFFF.toInt()).apply { setBounds(0, 0, dp(16), dp(16)) }, null)
            compoundDrawablePadding = dp(10)
            setOnClickListener { sh.dismiss { IconPicker.rename(this@LauncherActivity, a) { rebuild() } } }
        })
        icon.setOnClickListener { sh.dismiss { IconPicker.pick(this, a) { rebuild() } } }
        head.addView(pill)
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.lc_info); imageTintList = ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Sheet.ROW) }, null)
            setOnClickListener { sh.dismiss { AppRepo.openInfo(this@LauncherActivity, a) } }
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        sh.view(head)
        sh.item(if (fav) R.drawable.lc_star_off else R.drawable.lc_star, if (fav) "Remove from favorites" else "Add to favorites") { AppRepo.toggleFavorite(this, a) }
        if (inFavorites) {
            sh.item(R.drawable.lc_arrow_up, "Move up", keep = false) { AppRepo.moveFavorite(this, a, -1) }
            sh.item(R.drawable.lc_arrow_down, "Move down") { AppRepo.moveFavorite(this, a, +1) }
        }
        val system = runCatching { packageManager.getApplicationInfo(a.component.packageName, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
        sh.item(R.drawable.lc_eye_off, "Hide from app list", if (system) "System app, can't be uninstalled" else null) { AppRepo.setHidden(this, a, true) }
        sh.more {
            item(R.drawable.lc_image, "Change icon") { IconPicker.pick(this@LauncherActivity, a) { rebuild() } }
            item(R.drawable.lc_pencil, "Rename") { IconPicker.rename(this@LauncherActivity, a) { rebuild() } }
            item(R.drawable.lc_info, "App info") { AppRepo.openInfo(this@LauncherActivity, a) }
            if (!system) item(R.drawable.lc_trash_2, "Uninstall", danger = true) {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.component.packageName)))
            }
        }
        sh.gap()
        sh.item(R.drawable.lc_settings, "Garda settings", chevron = true) { openSettings(null) }
        sh.show()
    }

    // ------------------------------------------------------------------ butonul de muzică (bara de jos)

    /**
     * Aplicația care cântă (Spotify, YouTube, SoundCloud…): atingere = pauză / redare; ții apăsat
     * sau tragi = următorul (sus), anteriorul (stânga), fără sunet (diagonală). Gri când e pe pauză.
     */
    private fun mediaButton(): ImageView {
        val b = ImageView(this).apply {
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = glass(23)
            visibility = View.GONE
        }
        var x0 = 0f; var y0 = 0f
        val hint = Runnable {
            showHint(b, listOf(
                Triple("act_left", "Previous", R.drawable.lc_skip_back),
                Triple("act_up", "Next", R.drawable.lc_skip_forward),
                Triple("act_diag", "Open app", R.drawable.lc_external_link),
            ))
        }
        b.setOnTouchListener { v, e ->
            val dx = e.rawX - x0; val dy = e.rawY - y0
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true) // gesturile ecranului nu fură tragerea
                    x0 = e.rawX; y0 = e.rawY; Tween.prop(v, "s", 0.9f, dur(90)); v.postDelayed(hint, 380)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val g = gestureOf(dx, dy)
                    // tragi direct: schema apare imediat, de la prima mișcare
                    if (!hintShown && kotlin.math.hypot(dx, dy) > dp(10)) { v.removeCallbacks(hint); hint.run() }
                    if (hintShown) highlightHint(g)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(hint); Tween.prop(v, "s", 1f, dur(120))
                    val g = if (e.actionMasked == android.view.MotionEvent.ACTION_UP) gestureOf(dx, dy) else null
                    val wasHint = hintShown
                    hideActionHint()
                    val tc = Notifs.media?.transportControls
                    when {
                        g == "act_tap" && !wasHint -> {
                            if (Notifs.mediaInfo()?.playing == true) tc?.pause() else tc?.play()
                        }
                        g == "act_up" -> tc?.skipToNext()
                        g == "act_left" -> tc?.skipToPrevious()
                        g == "act_diag" -> Notifs.mediaInfo()?.app?.let { pkg -> packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } }
                    }
                    if (g != null && g != "act_tap" || (g == "act_tap" && !wasHint)) v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    v.postDelayed({ refreshMediaButton() }, 300)
                }
            }
            true
        }
        return b
    }

    private fun isMuted() = (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).isStreamMute(android.media.AudioManager.STREAM_MUSIC)

    private fun refreshMediaButton() {
        val b = mediaBtn ?: return
        val m = Notifs.mediaInfo()
        if (m == null || !prefs.getBoolean("mediaButton", true)) { b.visibility = View.GONE; stopPulse(b); return }
        b.visibility = View.VISIBLE
        val icon = runCatching { packageManager.getApplicationIcon(m.app) }.getOrNull()
        // iconița mereu rotundă (SoundCloud & co. au iconițe pătrate)
        b.setImageDrawable(IconShape.apply(this, icon, "circle"))
        // pe pauză: gri și estompat
        b.colorFilter = if (m.playing) null else android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        b.imageAlpha = if (m.playing) 255 else 140
        (b.background as? GradientDrawable)?.setStroke(dp(2), if (m.playing) Accent.c(this) else 0x1FFFFFFF)
        if (m.playing) startPulse(b) else stopPulse(b)
    }

    // marginea butonului de muzică „respiră” cât cântă muzica
    private var pulse: Tween? = null
    private fun startPulse(b: ImageView) {
        if (pulse != null) return
        val bg = b.background as? GradientDrawable ?: return
        val base = Accent.c(this)
        fun beat(up: Boolean) {
            pulse = Tween(650, Tween.EASE, { t ->
                val k = if (up) t else 1 - t
                bg.setStroke(dp(2) + (k * dp(2)).toInt(), android.graphics.Color.argb((140 + 115 * k).toInt(), android.graphics.Color.red(base), android.graphics.Color.green(base), android.graphics.Color.blue(base)))
                b.scaleX = 1f + 0.05f * k; b.scaleY = b.scaleX
            }, { if (pulse != null && b.isAttachedToWindow) beat(!up) else pulse = null }).start()
        }
        beat(true)
    }
    private fun stopPulse(b: ImageView) { pulse?.cancel(); pulse = null; b.scaleX = 1f; b.scaleY = 1f }

    // ------------------------------------------------------------------ butonul de acțiune

    /** Atingere, glisare în sus sau la stânga: fiecare face ce alegi în setări. */
    private fun actionButton(): View {
        val st = style ?: HomeStyle(this)
        actionBtn = ImageView(this).apply {
            setActionIcon(this, st)
            val pad = (st.actionSize * 0.28f * d).toInt()
            setPadding(pad, pad, pad, pad)
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), glass(st.actionSize / 2), null)
        }
        var x0 = 0f; var y0 = 0f
        val showHint = Runnable { showActionHint() }
        actionBtn.setOnTouchListener { v, e ->
            val dx = e.rawX - x0; val dy = e.rawY - y0
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    x0 = e.rawX; y0 = e.rawY; v.isPressed = true; Tween.prop(v, "s", 0.92f, dur(90))
                    // ții apăsat fără să miști: apare schema cu direcțiile
                    v.postDelayed(showHint, 380)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.hypot(dx, dy) > dp(12)) v.removeCallbacks(showHint)
                    if (hintShown) highlightHint(gestureOf(dx, dy))
                }
                android.view.MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(showHint)
                    v.isPressed = false; Tween.prop(v, "s", 1f, dur(120))
                    val g = gestureOf(dx, dy)
                    val wasHint = hintShown
                    hideActionHint()
                    // cu schema deschisă, ridicarea pe loc doar închide schema
                    if (g != null && !(wasHint && g == "act_tap")) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                        animateAction(g, Actions.get(this, g))
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(showHint); hideActionHint()
                    v.isPressed = false; Tween.prop(v, "s", 1f, dur(120))
                }
            }
            true
        }
        return actionBtn
    }

    private fun setActionIcon(iv: ImageView, st: HomeStyle) {
        when (st.actionIcon) {
            "garda" -> { iv.setImageResource(R.drawable.ic_garda_mono); iv.imageTintList = null }
            "tap" -> Actions.setIcon(iv, Actions.get(this, "act_tap"))
            else -> {
                val id = resources.getIdentifier(st.actionIcon, "drawable", packageName)
                iv.setImageResource(if (id != 0) id else R.drawable.ic_garda_mono)
                iv.imageTintList = if (id != 0) ColorStateList.valueOf(Color.WHITE) else null
            }
        }
    }

    /** Direcția gestului pe buton: atingere, stânga, sus sau diagonală sus-stânga. */
    private fun gestureOf(dx: Float, dy: Float): String? {
        val ax = kotlin.math.abs(dx); val ay = kotlin.math.abs(dy)
        val far = dp(40)
        return when {
            ax < dp(16) && ay < dp(16) -> "act_tap"
            dx < -far && dy < -far && ax / ay in 0.45f..2.2f -> "act_diag"
            dy < -far && ay > ax -> "act_up"
            dx < -far && ax > ay -> "act_left"
            else -> null
        }
    }

    // ---- schema care arată ce face fiecare direcție (la apăsare lungă pe buton)

    private var hintShown = false
    private var hintView: FrameLayout? = null
    private val hintBubbles = HashMap<String, View>()

    /** Iconițele aplicațiilor pentru direcțiile schemei (dacă acțiunea e o aplicație). */
    private val hintApps = HashMap<String, android.graphics.drawable.Drawable?>()

    private fun showActionHint() = showHint(actionBtn, listOf("act_left", "act_up", "act_diag").map { g ->
        val (label, icon) = Actions.describe(this, Actions.get(this, g)); hintApps[g] = Actions.appIcon(Actions.get(this, g)); Triple(g, label, icon)
    })

    /** Schema cu opțiunile din jurul unui buton: stânga, sus, diagonală (cheile act_left/act_up/act_diag). */
    private fun showHint(anchor: View, options: List<Triple<String, String, Int>>) {
        hintShown = true
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val loc = IntArray(2); val rl = IntArray(2)
        anchor.getLocationOnScreen(loc); root.getLocationOnScreen(rl)
        // poziția pe ecran include micșorarea de la apăsare: centrul real e la jumătatea mărimii micșorate
        val cx = loc[0] - rl[0] + anchor.width * anchor.scaleX / 2f
        val cy = loc[1] - rl[1] + anchor.height * anchor.scaleY / 2f
        val f = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()); elevation = 26 * d }
        hintBubbles.clear()
        val dist = dp(140).toFloat()
        val posOf = mapOf(
            "act_left" to (cx - dist to cy),
            "act_up" to (cx to cy - dist),
            "act_diag" to (cx - dist * 0.72f to cy - dist * 0.72f),
        )
        // copia butonului deasupra umbrei, ca să se vadă de unde pleci
        val ghost = android.graphics.Bitmap.createBitmap(anchor.width.coerceAtLeast(1), anchor.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        anchor.draw(android.graphics.Canvas(ghost))
        f.addView(ImageView(this).apply { setImageBitmap(ghost); scaleX = anchor.scaleX; scaleY = anchor.scaleY },
            FrameLayout.LayoutParams(anchor.width, anchor.height).apply { leftMargin = (cx - anchor.width / 2f).toInt(); topMargin = (cy - anchor.height / 2f).toInt() })
        for ((g, label, icon) in options) {
            val pos = posOf[g] ?: continue
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context).apply {
                    val app = if (anchor === actionBtn) hintApps[g] else null
                    if (app != null) { setImageDrawable(app); setPadding(dp(8), dp(8), dp(8), dp(8)) }
                    else { setImageResource(icon); imageTintList = ColorStateList.valueOf(Color.WHITE); setPadding(dp(14), dp(14), dp(14), dp(14)) }
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2A2B30.toInt()); setStroke(dp(1), 0x33FFFFFF) }
                }, LinearLayout.LayoutParams(dp(54), dp(54)))
                addView(TextView(context).apply { text = label; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) },
                    LinearLayout.LayoutParams(dp(96), -2))
            }
            f.addView(b, FrameLayout.LayoutParams(dp(96), -2).apply { leftMargin = (pos.first - dp(48)).toInt(); topMargin = (pos.second - dp(27)).toInt() })
            hintBubbles[g] = b
            b.scaleX = 0.5f; b.scaleY = 0.5f; b.alpha = 0f
            Tween.prop(b, "s", 1f, dur(200), Tween.OVERSHOOT); Tween.prop(b, "a", 1f, dur(160))
        }
        f.addView(TextView(this).apply {
            text = "Slide to an option and lift · lift here to close"; textSize = 12f; setTextColor(0xCCFFFFFF.toInt())
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = insetBot + dp(8) })
        root.addView(f, FrameLayout.LayoutParams(-1, -1))
        hintView = f
    }

    private fun highlightHint(g: String?) {
        for ((k, v) in hintBubbles) {
            val on = k == g
            ((v as LinearLayout).getChildAt(0).background as GradientDrawable).setColor(if (on) Accent.c(this) else 0xFF2A2B30.toInt())
            Tween.prop(v, "s", if (on) 1.15f else 1f, dur(120))
        }
    }

    private fun hideActionHint() {
        hintShown = false
        hintView?.let { v -> Tween.prop(v, "a", 0f, dur(140)) { root.removeView(v) } }
        hintView = null
    }

    /** Forma care pornește din buton: stânga / sus = bandă → pătrat rotunjit → tot ecranul; atingere = cerc. */
    private fun animateAction(gesture: String, action: String) {
        val opensScreen = action.startsWith("app:") || action in setOf("web", "assist", "camera", "tandem", "search", "apps", "quick", "terminal")
        val st = style ?: HomeStyle(this)
        if (!opensScreen || st.animSpeed <= 0) {
            Actions.run(this, action) { launcherAction(it) }; return
        }
        val loc = IntArray(2); val rl = IntArray(2)
        actionBtn.getLocationOnScreen(loc); root.getLocationOnScreen(rl)
        val b = android.graphics.RectF((loc[0] - rl[0]).toFloat(), (loc[1] - rl[1]).toFloat(),
            (loc[0] - rl[0] + actionBtn.width).toFloat(), (loc[1] - rl[1] + actionBtn.height).toFloat())
        val w = root.width.toFloat(); val h = root.height.toFloat()
        val m = dp(st.side).toFloat()
        val r = dp(st.morphRadius).toFloat()
        val side = w - 2 * m
        val square = android.graphics.RectF(m, (h - side) / 2, w - m, (h + side) / 2)
        val full = android.graphics.RectF(0f, 0f, w, h)
        val bh = b.height() / 2
        val frames = when (gesture) {
            "act_left", "act_diag" -> listOf(
                MorphOverlay.Frame(android.graphics.RectF(b), bh),
                MorphOverlay.Frame(android.graphics.RectF(m, b.top, b.right, b.bottom), bh),
                MorphOverlay.Frame(square, r),
                MorphOverlay.Frame(full, 0f))
            "act_up" -> listOf(
                MorphOverlay.Frame(android.graphics.RectF(b), bh),
                MorphOverlay.Frame(android.graphics.RectF(b.left, insetTop + m, b.right, b.bottom), b.width() / 2),
                MorphOverlay.Frame(square, r),
                MorphOverlay.Frame(full, 0f))
            else -> {
                val cx = b.centerX(); val cy = b.centerY()
                val rad = maxOf(kotlin.math.hypot(cx, cy), kotlin.math.hypot(w - cx, cy), kotlin.math.hypot(cx, h - cy), kotlin.math.hypot(w - cx, h - cy))
                listOf(MorphOverlay.Frame(android.graphics.RectF(b), bh),
                    MorphOverlay.Frame(android.graphics.RectF(cx - rad, cy - rad, cx + rad, cy + rad), rad))
            }
        }
        val icon = Actions.appIcon(action)?.constantState?.newDrawable()?.mutate()
            ?: resources.getDrawable(Actions.describe(this, action).second, theme).mutate().apply { setTint(Color.WHITE) }
        val step = st.dur(if (gesture == "act_tap") 340 else 200)
        morph.play(frames, step, icon) {
            if (action in setOf("search", "apps", "quick", "terminal")) {
                launcherAction(action)
                Tween.prop(morph, "a", 0f, dur(180)) { morph.hide(); morph.alpha = 1f }
            } else {
                morphReturn = true
                Actions.run(this, action) { launcherAction(it) }
                @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, 0)
            }
        }
    }

    /** Forma pornește din [v] (ex. cipul Tandem), se lățește, devine pătrat și umple ecranul; apoi [open]. */
    private fun openWithMorph(v: View, icon: Int, open: () -> Unit) {
        val st = style ?: HomeStyle(this)
        if (st.animSpeed <= 0) { open(); return }
        val loc = IntArray(2); val rl = IntArray(2)
        v.getLocationOnScreen(loc); root.getLocationOnScreen(rl)
        val b = android.graphics.RectF((loc[0] - rl[0]).toFloat(), (loc[1] - rl[1]).toFloat(),
            (loc[0] - rl[0] + v.width).toFloat(), (loc[1] - rl[1] + v.height).toFloat())
        val w = root.width.toFloat(); val h = root.height.toFloat()
        val m = dp(st.side).toFloat(); val r = dp(st.morphRadius).toFloat()
        val side = w - 2 * m
        val frames = listOf(
            MorphOverlay.Frame(android.graphics.RectF(b), b.height() / 2),
            MorphOverlay.Frame(android.graphics.RectF(b.left, b.top, w - m, b.bottom), b.height() / 2),
            MorphOverlay.Frame(android.graphics.RectF(m, (h - side) / 2, w - m, (h + side) / 2), r),
            MorphOverlay.Frame(android.graphics.RectF(0f, 0f, w, h), 0f))
        val ic = resources.getDrawable(icon, theme).mutate().apply { setTint(Color.WHITE) }
        morph.setColor(0xFF17191C.toInt()) // culoarea de sus a paginii Tandem
        morph.play(frames, st.dur(200), ic) {
            morphReturn = true
            open()
            // fără animația sistemului: forma are deja culoarea paginii Tandem, trecerea e directă
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    /** Întoarcere în Garda după o acțiune: forma se strânge înapoi în buton. */
    private fun playReturn() {
        if (!morphReturn) return
        morphReturn = false
        val frames = morph.last.reversed()
        if (frames.size < 2) { morph.hide(); return }
        morph.play(frames, (style ?: HomeStyle(this)).dur(170), null) { morph.hide(); morph.setColor(0xFF1B1C20.toInt()) }
    }

    private fun launcherAction(a: String) {
        when (a) {
            "search" -> openDrawer(null, true)
            "apps" -> openDrawer(null, false)
            "quick" -> openQuick()
            "terminal" -> openTerminal()
            "folder" -> quickFolder()
        }
    }

    /** Dosarul rapid: aplicațiile alese în setări, într-o grilă care urcă de jos. */
    private fun quickFolder() {
        val keys = prefs.getString("folderApps", "")!!.split('|').filter { it.isNotBlank() }
        val apps = keys.mapNotNull { AppRepo.find(it) }
        val sh = Sheet(this).title(prefs.getString("folderName", "Quick folder")!!,
            if (apps.isEmpty()) "Choose its apps in Settings › Gestures" else null)
        val grid = android.widget.GridLayout(this).apply { columnCount = 4 }
        val cell = (resources.displayMetrics.widthPixels - dp(32)) / 4
        for (a in apps) {
            grid.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(10), 0, dp(10))
                background = pressable(18)
                addView(ImageView(context).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(52), dp(52)))
                addView(TextView(context).apply {
                    text = a.label; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(4), dp(6), dp(4), 0)
                }, LinearLayout.LayoutParams(-1, -2))
                setOnClickListener { sh.dismiss { launch(a) } }
            }, android.widget.GridLayout.LayoutParams().apply { width = cell })
        }
        if (apps.isEmpty()) sh.item(R.drawable.lc_settings, "Choose apps", chevron = true) { openSettings("Gestures (draw on the home screen)") }
        else sh.view(grid)
        sh.show()
    }

    // ------------------------------------------------------------------ setări rapide

    /** Ecranul principal estompat (blur) sub listă / setări rapide, pe Android 12+. */
    private fun blurHome(on: Boolean) {
        // pe orice versiune: ecranul principal se estompează, ca lista de deasupra să se citească
        Tween.prop(home, "a", if (on) 0.2f else 1f, dur(180))
        if (android.os.Build.VERSION.SDK_INT < 31) return
        home.setRenderEffect(if (on) android.graphics.RenderEffect.createBlurEffect(28 * d, 28 * d, android.graphics.Shader.TileMode.CLAMP) else null)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        rebuild()
        if (quick.visibility == View.VISIBLE) buildQuick()
    }

    private var dirty = true
    private var lastTandem = ""
    private val prefWatch = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> dirty = true }
    private fun tandemKey() = "${prefs.getBoolean("tandem", false)}|${Engine.current != null}|${Engine.pcLabel(this)}"

    private var dragOpening = false

    /** Panoul urmează degetul. La început hotărâm dacă deschidem sau închidem. */
    private fun dragQuick(dx: Float) {
        val w = quick.layoutParams.width.toFloat()
        if (quick.visibility != View.VISIBLE) {
            dragOpening = true
            bar.visibility = View.GONE
            buildQuick()
            quick.visibility = View.VISIBLE
            scrim.visibility = View.VISIBLE; scrim.alpha = 0f
            blurHome(true)
        } else if (quick.translationX == 0f && dx < 0) dragOpening = false
        val tx = (if (dragOpening) -w + dx else dx).coerceIn(-w, 0f)
        quick.translationX = tx
        scrim.alpha = 1f + tx / w
    }

    private fun endDragQuick(dx: Float, vx: Float) {
        val w = quick.layoutParams.width.toFloat()
        val open = if (dragOpening) (dx > w * 0.3f || vx > 900f) && vx > -600f else !(dx < -w * 0.3f || vx < -900f) || vx > 600f
        if (open) {
            Tween.prop(quick, "x", 0f, dur(180), Tween.DECEL)
            Tween.prop(scrim, "a", 1f, dur(180))
        } else closeQuick()
    }

    internal fun openQuick() {
        // cât sunt deschise setările rapide, marginea din dreapta nu mai deschide alfabetul
        // (gestul „înapoi” de pe margine nu trebuie să ajungă la bara de litere)
        bar.visibility = View.GONE
        blurHome(true)
        buildQuick()
        quick.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        quick.translationX = -quick.layoutParams.width.toFloat()
        Tween.prop(quick, "x", 0f, dur(260), Tween.DECEL)
        Tween.prop(scrim, "a", 1f, dur(260))
    }

    private fun closeQuick() {
        if (quick.visibility != View.VISIBLE) return
        bar.visibility = View.VISIBLE
        blurHome(false)
        Tween.prop(quick, "x", -quick.width.toFloat(), dur(200)) { quick.visibility = View.GONE }
        Tween.prop(scrim, "a", 0f, dur(200)) { scrim.visibility = View.GONE }
    }

    // ------------------------------------------------------------------ terminalul (din dreapta)

    private lateinit var term: LinearLayout
    internal lateinit var terminal: TerminalPanel
    private var dragTerm = false
    private var termOpening = false

    private fun showTerminal() {
        bar.visibility = View.GONE
        term.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        blurHome(true)
    }

    private fun dragTerminal(dx: Float) {
        val w = term.layoutParams.width.toFloat()
        if (term.visibility != View.VISIBLE) {
            termOpening = true
            showTerminal(); scrim.alpha = 0f
        } else if (term.translationX == 0f && dx > 0) termOpening = false
        val tx = (if (termOpening) w + dx else dx).coerceIn(0f, w)
        term.translationX = tx
        scrim.alpha = 1f - tx / w
    }

    private fun endDragTerminal(dx: Float, vx: Float) {
        val w = term.layoutParams.width.toFloat()
        val open = if (termOpening) (dx < -w * 0.3f || vx < -900f) && vx < 600f else !(dx > w * 0.3f || vx > 900f) || vx < -600f
        if (open) {
            Tween.prop(term, "x", 0f, dur(180), Tween.DECEL)
            Tween.prop(scrim, "a", 1f, dur(180))
        } else closeTerminal()
    }

    internal fun openTerminal() {
        closeQuick()
        showTerminal()
        term.translationX = term.layoutParams.width.toFloat()
        Tween.prop(term, "x", 0f, dur(260), Tween.DECEL)
        Tween.prop(scrim, "a", 1f, dur(260))
    }

    private fun closeTerminal() {
        if (term.visibility != View.VISIBLE) return
        terminal.hideKeyboard()
        bar.visibility = View.VISIBLE
        blurHome(false)
        Tween.prop(term, "x", term.layoutParams.width.toFloat(), dur(200)) { term.visibility = View.GONE }
        Tween.prop(scrim, "a", 0f, dur(200)) { scrim.visibility = View.GONE }
    }

    private fun buildQuick() {
        QuickPanel(this, quick) { closeQuick() }.build()
    }

    // ------------------------------------------------------------------ bara de litere + panou

    private val rowH get() = dp(maxOf((style ?: HomeStyle(this)).listIcon, 24) + 2 * (style ?: HomeStyle(this)).listSpacing)
    private val headH get() = dp(64)

    /** Antetul unui grup de litere: identic în lista literei și în lista completă. */
    private fun letterHeader() = TextView(this).apply {
        textSize = 20f; setPadding(dp(8), dp(30), 0, dp(8))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(4f, 0f, 1f, 0x66000000)
    }

    /** Doar aplicațiile literei, ca o listă simplă în stânga (stil Niagara). */
    private fun showPanel(letter: String, fingerY: Float) {
        panelApps = AppRepo.forList(this).filter { it.letter == letter }
        val st = style ?: HomeStyle(this)
        panel.removeAllViews()
        // antetul cu litera mică nu se vede cât ții degetul (litera e în cercul mare); locul lui rămâne,
        // ca la ridicarea degetului lista completă să aibă antetul exact acolo
        panel.addView(letterHeader().apply { text = letter; visibility = View.INVISIBLE }, LinearLayout.LayoutParams(-1, -2))
        val maxRows = ((root.height * (1 - st.panelTop / 100f) - headH - insetBot - dp(24)) / rowH).toInt().coerceIn(3, 14)
        // rândurile se refolosesc (schimbarea literei e instantanee, fără vederi noi)
        val isz = if (st.listIcon > 0) st.listIcon else 44
        for ((k, a) in panelApps.take(maxRows).withIndex()) {
            val r = panelRows.getOrNull(k) ?: LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context))
                addView(TextView(context).apply {
                    setTextColor(Color.WHITE); isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END; setShadowLayer(4f, 0f, 1f, 0x66000000)
                })
            }.also { panelRows += it }
            // aceleași margini ca rândurile din lista completă -> aceeași înălțime, nimic nu se mișcă
            r.setPadding(dp(8), dp(st.listSpacing), dp(8), dp(st.listSpacing))
            r.setOnClickListener { closePanel(); launch(a) }
            r.setOnLongClickListener { appMenu(it, a, false); true }
            (r.getChildAt(0) as ImageView).apply {
                setImageDrawable(a.icon)
                layoutParams = LinearLayout.LayoutParams(dp(isz), dp(isz)).apply { marginEnd = dp(18) }
            }
            (r.getChildAt(1) as TextView).apply { text = a.label; textSize = st.listText.toFloat(); typeface = st.typeface() }
            panel.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        hovered = -1
        val h = headH + minOf(panelApps.size, maxRows) * rowH
        val loc = IntArray(2); root.getLocationOnScreen(loc)
        // nu sub cercul mare cu litera (sus în stânga) și nu sub marginile ecranului
        // lista literei începe mereu la aceeași înălțime (implicit 30% din ecran), sus rămâne gol
        panelTop = maxOf(root.height * st.panelTop / 100f, (insetTop + st.topOffsetPx(root.height) + dp(8)).toFloat())
        placeBubble()
        panel.translationY = panelTop
        if (panel.visibility != View.VISIBLE) {
            drawerUnder = drawer.visibility == View.VISIBLE
            if (drawerUnder) { drawer.visibility = View.INVISIBLE; fab.visibility = View.GONE }
            panel.visibility = View.VISIBLE
            panelScrim.visibility = View.VISIBLE
            home.visibility = View.INVISIBLE
            bottom.visibility = View.INVISIBLE
            panel.alpha = 0f; Tween.prop(panel, "a", 1f, st.dur(140))
        }
    }

    private fun hover(x: Float, y: Float) {
        // ridicarea degetului nu mai deschide aplicații: alegi din lista completă care se deschide
        return
        val loc = IntArray(2); panel.getLocationOnScreen(loc)
        val inside = x < root.width * 0.5f
        val idx = if (inside) ((y - loc[1] - headH) / rowH).toInt() else -1
        val n = panel.childCount - 1
        val h = if (idx in 0 until n && y >= loc[1] + headH) idx else -1
        if (h != hovered) {
            hovered = h
            for (i in 0 until n) {
                panel.getChildAt(i + 1).background = if (i == h) GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 16 * d } else null
            }
            if (h >= 0) panel.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /** Ridici degetul: pe o aplicație = o deschide; pe literă = lista rămâne, ca s-o atingi. */
    private fun release(letter: String?, x: Float, y: Float) {
        val pick = panelApps.getOrNull(hovered)
        hovered = -1
        for (i in 1 until panel.childCount) panel.getChildAt(i).background = pressable(16)
        when {
            letter == null || x < 0 -> closePanel()
            // ridici degetul pe literă: lista completă, deschisă la litera aceea
            else -> {
                val y = panelTop
                closePanel()
                openDrawer(letter, false, fromAlphabet = true)
                // antetul literei rămâne exact unde era în lista literei: nimic nu sare
                // lista începe sub marginea de sus a listei (8 dp): o scădem, altfel lista coboară cu un pas
                listView.setSelectionFromTop(adapter.positionOf(letter), (y - drawer.paddingTop - dp(8)).toInt().coerceAtLeast(0))
            }
        }
    }

    private var drawerUnder = false

    private fun closePanel() {
        if (panel.visibility != View.VISIBLE) return
        panel.visibility = View.GONE
        if (drawerUnder) { drawerUnder = false; drawer.visibility = View.VISIBLE; fab.visibility = View.VISIBLE }
        panelScrim.visibility = View.GONE
        if (drawer.visibility != View.VISIBLE) { home.visibility = View.VISIBLE; bottom.visibility = View.VISIBLE }
    }

    /** „Listă” (implicit, ca în Niagara): bara derulează lista completă. „Panou”: alegi direct din panou. */
    private fun listMode() = prefs.getString("alphaMode2", "letter") == "list"

    /** Cercul cu litera: chiar deasupra listei literei (în locul antetului mic), sau sus dacă nu e listă. */
    private fun placeBubble() {
        val lp = letterBubble.layoutParams as FrameLayout.LayoutParams
        val st = style ?: HomeStyle(this)
        // centrul cercului = locul literei din capul listei (unde apare litera când iei degetul)
        val hdr = letterHeader().apply { text = "W"; measure(0, 0) }
        val lx = dp(st.side) + dp(8) + hdr.paint.measureText("W") / 2
        val ly = dp(30) + (hdr.measuredHeight - dp(38)) / 2f
        if (!listMode() && panelTop > 0) {
            lp.leftMargin = (lx - dp(32)).toInt().coerceAtLeast(dp(4))
            lp.topMargin = (panelTop + ly - dp(32)).toInt().coerceAtLeast(insetTop + dp(4))
        } else { lp.leftMargin = dp(st.side) + dp(8); lp.topMargin = insetTop + dp(16) }
        letterBubble.layoutParams = lp
    }

    private fun showBubble(l: String) {
        val st = style ?: HomeStyle(this)
        if (!st.bubble) return
        (letterBubble.background as? GradientDrawable)?.setColor(Accent.c(this))
        letterBubble.text = l
        placeBubble()
        if (letterBubble.visibility != View.VISIBLE) {
            letterBubble.visibility = View.VISIBLE
            letterBubble.scaleX = 0.4f; letterBubble.scaleY = 0.4f; letterBubble.alpha = 0f
            Tween.prop(letterBubble, "s", 1f, st.dur(180), Tween.OVERSHOOT); Tween.prop(letterBubble, "a", 1f, st.dur(140))
        }
    }

    private fun hideBubble() {
        if (letterBubble.visibility != View.VISIBLE) return
        val ms = (style ?: HomeStyle(this)).dur(140)
        // se strânge în litera din capul listei
        Tween.prop(letterBubble, "s", 0.35f, ms); Tween.prop(letterBubble, "a", 0f, ms) { letterBubble.visibility = View.GONE }
    }

    private fun scrollToLetter(l: String) {
        if (drawer.visibility != View.VISIBLE) openDrawer(null, false)
        adapter.setActive(l)
        // litera ajunge sub cercul mare din stânga sus, nu sub el
        val st = style ?: HomeStyle(this)
        val under = if (st.bubble) (insetTop + dp(16) + dp(64) + dp(8) - drawer.paddingTop).coerceAtLeast(0) else 0
        listView.setSelectionFromTop(adapter.positionOf(l), under)
    }

    private fun showSearch() {
        search.visibility = View.VISIBLE
        adapter.reload()
        listView.setSelection(0)
        search.requestFocus()
        search.post { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
    }

    // ------------------------------------------------------------------ lista completă

    internal fun openDrawer(letter: String?, focusSearch: Boolean, fromAlphabet: Boolean = false) {
        if (drawer.visibility != View.VISIBLE) {
            if (fromAlphabet) { drawer.alpha = 1f; drawer.translationY = 0f }
            else {
                drawer.alpha = 0f; drawer.translationY = 24 * d
                Tween.prop(drawer, "a", 1f, dur(200)); Tween.prop(drawer, "y", 0f, dur(220), Tween.DECEL)
            }
        }
        // în listă nu se vede deloc ecranul principal în spate (doar imaginea de fundal), nici bara de jos
        home.visibility = View.INVISIBLE
        bottom.visibility = View.INVISIBLE
        bar.idleVisible = true
        drawer.visibility = View.VISIBLE
        fab.visibility = View.VISIBLE
        search.setText("")
        search.visibility = View.GONE
        adapter.setQuery("")
        if (letter != null) listView.setSelectionFromTop(adapter.positionOf(letter), 0)
        if (focusSearch) showSearch()
        else (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun closeDrawer() {
        if (!this::drawer.isInitialized) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        drawer.visibility = View.GONE
        fab.visibility = View.GONE
        home.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE
        bar.idleVisible = (style ?: HomeStyle(this)).lettersOnHome
        if (!this::quick.isInitialized || quick.visibility != View.VISIBLE) blurHome(false)
        panel.visibility = View.GONE
        adapter.setActive(null)
    }

    /** Lista: titluri de literă + aplicații; la căutare doar rezultatele. */
    inner class DrawerAdapter : BaseAdapter() {
        private var items: List<Any> = emptyList()
        private var active: String? = null

        fun setActive(l: String?) { if (l != active) { active = l; notifyDataSetChanged() } }

        fun reload() = setQuery(if (this@LauncherActivity::search.isInitialized) search.text.toString() else "")

        fun setQuery(q: String) {
            val searching = this@LauncherActivity::search.isInitialized && search.visibility == View.VISIBLE
            items = if (q.isBlank() && searching) {
                // căutare deschisă, încă nimic scris: aplicațiile instalate cel mai recent
                AppRepo.recent(this@LauncherActivity, 20).let { r ->
                    if (r.isEmpty()) listOf<Any>("Nothing installed in the last 3 days") else listOf<Any>("Installed in the last 3 days") + r
                }
            } else if (q.isBlank()) {
                val out = mutableListOf<Any>()
                var last = ""
                for (a in AppRepo.forList(this@LauncherActivity)) {
                    if (a.letter != last) { out += a.letter; last = a.letter }
                    out += a
                }
                out
            } else AppRepo.search(this@LauncherActivity, q)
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
                val v = (convert as? TextView) ?: letterHeader()
                v.text = it
                // aceeași mărime mereu (doar culoarea arată litera activă), ca lista să nu sară
                v.setTextColor(if (it == active) th.accent else 0xCCFFFFFF.toInt())
                return v
            }
            val a = it as AppEntry
            val row = (convert as? LinearLayout) ?: LinearLayout(this@LauncherActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(9), dp(8), dp(9))
                background = pressable(14)
                addView(ImageView(context), LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(18) })
                addView(TextView(context).apply { textSize = 19f; setTextColor(Color.WHITE); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
            }
            val st = style ?: HomeStyle(this@LauncherActivity)
            row.setPadding(dp(8), dp(st.listSpacing), dp(8), dp(st.listSpacing))
            val iv = row.getChildAt(0) as ImageView
            iv.visibility = if (st.listIcon > 0) View.VISIBLE else View.GONE
            (iv.layoutParams as LinearLayout.LayoutParams).apply { width = dp(st.listIcon); height = dp(st.listIcon) }
            iv.setImageDrawable(a.icon)
            (row.getChildAt(1) as TextView).apply { text = a.label; textSize = st.listText.toFloat(); typeface = st.typeface() }
            return row
        }
    }
}
