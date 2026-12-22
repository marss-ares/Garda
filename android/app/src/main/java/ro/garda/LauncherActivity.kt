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
    private val onNotifs: () -> Unit = { refreshLive() }
    private lateinit var bottom: LinearLayout
    private lateinit var bar: AlphabetBar
    private lateinit var panel: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var listView: ListView
    private lateinit var fab: ImageView
    private val adapter = DrawerAdapter()

    private var panelApps: List<AppEntry> = emptyList()
    private var panelTop = 0f
    private var hovered = -1
    private val onAppsChanged: () -> Unit = { rebuild() }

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
        buildUi()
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
        rebuild() // setările se pot fi schimbat (favorite, mărime text, Tandem, widget-uri)
        Weather.refresh(this) { refreshLive() }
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
        if (this::quick.isInitialized) closeQuick()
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
            quick.visibility == View.VISIBLE -> closeQuick()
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
            onSwipeRight = { if (drawer.visibility != View.VISIBLE && quick.visibility != View.VISIBLE) openQuick() }
            onSwipeLeft = { if (quick.visibility == View.VISIBLE) closeQuick() }
            // ecran stricat sus: tragi în jos și tot ecranul principal coboară după deget
            canPull = {
                (style ?: HomeStyle(this@LauncherActivity)).reach && drawer.visibility != View.VISIBLE &&
                    quick.visibility != View.VISIBLE && !favScroll.canScrollVertically(-1)
            }
            onPull = { dy -> root.removeCallbacks(reachReset); home.translationY = dy.coerceAtMost(root.height * 0.75f); this@LauncherActivity.bottom.translationY = home.translationY }
            onPullEnd = { dy -> pullEnd(dy) }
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
        favScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(col) }
        home.addView(favScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // jos: setări + Tandem
        bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        root.addView(home, FrameLayout.LayoutParams(-1, -1))
        // bara de jos stă pe toată lățimea: setările la stânga și butonul de acțiune la dreapta, la aceeași distanță de margine
        root.addView(bottom, FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM))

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
            setOnClickListener { closeQuick() }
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

        // bara de litere: deasupra tuturor
        bar = AlphabetBar(this).apply {
            color = textOnWall
            accent = th.accent
            onLetter = { l, y -> if (listMode()) scrollToLetter(l) else showPanel(l, y) }
            onMove = { x, y -> if (!listMode()) hover(x, y) }
            onRelease = { l, x, y -> if (listMode()) adapter.setActive(null) else release(l, x, y) }
        }
        root.addView(bar, FrameLayout.LayoutParams(dp(100), -1, Gravity.END))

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

    private val reachReset = Runnable { resetReach() }

    private fun pullEnd(dy: Float) {
        val st = style ?: HomeStyle(this)
        if (st.reachSnap || dy < dp(60)) { resetReach(); return }
        // rămâne coborât, ca să poți atinge ce era sus; revine singur după 10 s sau la orice atingere a unei aplicații
        root.postDelayed(reachReset, 10_000)
    }

    private fun resetReach() {
        root.removeCallbacks(reachReset)
        if (this::home.isInitialized && home.translationY != 0f) {
            home.animate().translationY(0f).setDuration(220).start()
            bottom.animate().translationY(0f).setDuration(220).start()
        }
    }

    /** Marginile ecranului + zona de sus ignorată (ecran stricat sus) + marginea aleasă. */
    private fun applyInsets() {
        val st = style ?: HomeStyle(this)
        val off = st.topOffsetPx(root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels)
        home.setPadding(dp(st.side), insetTop + off + dp(16), dp(40), insetBot + dp(10) + dp(64))
        bottom.setPadding(dp(st.side), 0, dp(st.side), 0)
        (bottom.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBot + dp(10)
        // bara de litere se oprește deasupra barei de jos, ca butonul de acțiune să primească atingerea
        (bar.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBot + dp(74)
        bar.letterSizeDp = st.letterSize.toFloat()
        date.textSize = st.dateSize.toFloat()
        bottom.requestLayout()
        quick.setPadding(dp(20), insetTop + off + dp(20), dp(20), insetBot + dp(20))
        quick.gravity = if (off > 0) Gravity.BOTTOM else Gravity.TOP
        drawer.setPadding(dp(16), insetTop + off + dp(12), dp(40), insetBot)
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
        (topSpace.layoutParams as LinearLayout.LayoutParams).weight = st.align.toFloat().coerceAtLeast(0.001f)
        (bottomSpace.layoutParams as LinearLayout.LayoutParams).weight = (100 - st.align).toFloat().coerceAtLeast(0.001f)
        topSpace.requestLayout()
        clock.visibility = if (st.clockSize > 0) View.VISIBLE else View.GONE
        clock.textSize = st.clockSize.toFloat().coerceAtLeast(1f)
        date.visibility = if (st.showDate) View.VISIBLE else View.GONE
        bar.idleVisible = st.lettersOnHome || drawer.visibility == View.VISIBLE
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
        bottom.addView(glassIcon(R.drawable.lc_settings) { startActivity(Intent(this, LauncherSettingsActivity::class.java)) },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        if (getSharedPreferences("launcher", MODE_PRIVATE).getBoolean("tandem", false)) {
            val connected = Engine.current != null
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(16), 0)
                background = glass(22)
                setOnClickListener { startActivity(Intent(this@LauncherActivity, TandemActivity::class.java)) }
            }
            t.addView(ImageView(this).apply {
                setImageResource(R.drawable.lc_monitor)
                imageTintList = ColorStateList.valueOf(if (connected) GREEN else subOnWall)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            t.addView(tv(if (connected) "Tandem · connected" else "Tandem", 14f, textOnWall).apply { setPadding(dp(8), 0, 0, 0) })
            bottom.addView(t, LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = dp(10) })
        }
        bottom.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bottom.addView(actionButton(), LinearLayout.LayoutParams(dp(56), dp(56)))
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
            nameRow.addView(TextView(this).apply {
                text = ns.size.toString(); textSize = 11f; setTextColor(th.onAccent); gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(th.accent); cornerRadius = 10 * d }
                setPadding(dp(6), 0, dp(6), 0)
            }, LinearLayout.LayoutParams(-2, dp(18)).apply { marginStart = dp(10) })
            val n = ns[0]
            texts.addView(nameRow)
            texts.addView(tv(listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(": "), 13f, subOnWall).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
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
        val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        c.addView(ImageView(this).apply {
            if (m.art != null) setImageBitmap(m.art) else { setImageResource(R.drawable.lc_music); imageTintList = ColorStateList.valueOf(th.sub); setPadding(dp(10), dp(10), dp(10), dp(10)) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 10 * d }
            clipToOutline = true
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(TextView(this).apply { text = m.title; textSize = 15f; setTextColor(textOnWall); setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        t.addView(TextView(this).apply { text = m.artist; textSize = 13f; setTextColor(subOnWall); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        c.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        val tc = Notifs.media?.transportControls
        fun btn(icon: Int, f: () -> Unit) = c.addView(ImageView(this).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(textOnWall)
            setPadding(dp(9), dp(9), dp(9), dp(9)); background = pressable(20); setOnClickListener { f() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        btn(R.drawable.lc_skip_back) { tc?.skipToPrevious() }
        btn(if (m.playing) R.drawable.lc_pause else R.drawable.lc_play) { if (m.playing) tc?.pause() else tc?.play() }
        btn(R.drawable.lc_skip_forward) { tc?.skipToNext() }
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

    /** Alegi un widget din lista celor instalate (inclusiv al Gardei). */
    private fun pickWidget() {
        val awm = android.appwidget.AppWidgetManager.getInstance(this)
        val providers = awm.installedProviders.sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        if (providers.isEmpty()) return
        val labels = providers.map { p ->
            val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p.provider.packageName, 0)) }.getOrNull()
            "${p.loadLabel(packageManager)}" + (app?.let { " · $it" } ?: "")
        }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle("Add widget")
            .setItems(labels) { _, i -> bindWidget(providers[i]) }
            .setNegativeButton("Cancel", null)
            .show()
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
    private fun appMenu(anchor: View, a: AppEntry, inFavorites: Boolean) {
        val fav = AppRepo.isFavorite(this, a)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xF51A1B1F.toInt()); cornerRadius = 18 * d; setStroke(dp(1), 0x1FFFFFFF) }
            setPadding(dp(6), dp(10), dp(6), dp(6))
            elevation = 18 * d
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(10)) }
        head.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) })
        head.addView(TextView(this).apply {
            text = a.label; textSize = 16f; setTextColor(Color.WHITE); setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); isSingleLine = true
        })
        box.addView(head)
        val pw = android.widget.PopupWindow(box, dp(260), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            elevation = 18 * d
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            animationStyle = android.R.style.Animation_Dialog
        }
        fun item(icon: Int, label: String, danger: Boolean = false, f: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12)); background = pressable(12)
                setOnClickListener { pw.dismiss(); f(); rebuild() }
            }
            val col = if (danger) 0xFFFF7A7A.toInt() else 0xE6FFFFFF.toInt()
            r.addView(ImageView(this).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(col) },
                LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(16) })
            r.addView(TextView(this).apply { text = label; textSize = 15f; setTextColor(col) })
            box.addView(r)
        }
        item(if (fav) R.drawable.lc_star_off else R.drawable.lc_star, if (fav) "Remove from favorites" else "Add to favorites") { AppRepo.toggleFavorite(this, a) }
        if (inFavorites) {
            item(R.drawable.lc_arrow_up, "Move up") { AppRepo.moveFavorite(this, a, -1) }
            item(R.drawable.lc_arrow_down, "Move down") { AppRepo.moveFavorite(this, a, +1) }
        }
        item(R.drawable.lc_eye_off, "Hide from list") { AppRepo.setHidden(this, a, true) }
        item(R.drawable.lc_info, "App info") { AppRepo.openInfo(this, a) }
        item(R.drawable.lc_trash_2, "Uninstall", true) {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.component.packageName)))
        }
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        pw.showAsDropDown(anchor, dp(8), -anchor.height / 3)
    }

    // ------------------------------------------------------------------ butonul de acțiune

    /** Atingere, glisare în sus sau la stânga: fiecare face ce alegi în setări. */
    private fun actionButton(): View {
        val (_, icon) = Actions.describe(this, Actions.get(this, "act_tap"))
        actionBtn = ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), glass(28), null)
        }
        var x0 = 0f; var y0 = 0f
        actionBtn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; v.isPressed = true; v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start() }
                android.view.MotionEvent.ACTION_UP -> {
                    v.isPressed = false; v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    val g = when {
                        dy < -dp(40) && -dy > kotlin.math.abs(dx) -> "act_up"
                        dx < -dp(40) && -dx > kotlin.math.abs(dy) -> "act_left"
                        kotlin.math.abs(dx) < dp(16) && kotlin.math.abs(dy) < dp(16) -> "act_tap"
                        else -> null
                    }
                    if (g != null) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                        Actions.run(this, Actions.get(this, g)) { launcherAction(it) }
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> { v.isPressed = false; v.animate().scaleX(1f).scaleY(1f).setDuration(120).start() }
            }
            true
        }
        return actionBtn
    }

    private fun launcherAction(a: String) {
        when (a) {
            "search" -> openDrawer(null, true)
            "apps" -> openDrawer(null, false)
            "quick" -> openQuick()
        }
    }

    // ------------------------------------------------------------------ setări rapide

    /** Ecranul principal estompat (blur) sub listă / setări rapide, pe Android 12+. */
    private fun blurHome(on: Boolean) {
        // pe orice versiune: ecranul principal se estompează, ca lista de deasupra să se citească
        home.animate().alpha(if (on) 0.2f else 1f).setDuration(180).start()
        if (android.os.Build.VERSION.SDK_INT < 31) return
        home.setRenderEffect(if (on) android.graphics.RenderEffect.createBlurEffect(28 * d, 28 * d, android.graphics.Shader.TileMode.CLAMP) else null)
    }

    internal fun openQuick() {
        blurHome(true)
        buildQuick()
        quick.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        quick.translationX = -quick.layoutParams.width.toFloat()
        quick.animate().translationX(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        scrim.animate().alpha(1f).setDuration(220).start()
    }

    private fun closeQuick() {
        if (quick.visibility != View.VISIBLE) return
        blurHome(false)
        quick.animate().translationX(-quick.width.toFloat()).setDuration(180).withEndAction { quick.visibility = View.GONE }.start()
        scrim.animate().alpha(0f).setDuration(180).withEndAction { scrim.visibility = View.GONE }.start()
    }

    private fun buildQuick() {
        quick.removeAllViews()
        quick.addView(TextView(this).apply {
            text = "Quick settings"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        quick.addView(TextView(this).apply {
            text = SimpleDateFormat("EEEE, d MMMM · HH:mm", Locale.ENGLISH).format(Date()).replaceFirstChar { it.uppercase() }
            textSize = 13f; setTextColor(0x99FFFFFF.toInt()); setPadding(0, dp(2), 0, dp(18))
        })
        Torch.watch(this) { if (quick.visibility == View.VISIBLE) buildQuick() }
        val tandemOn = prefs.getBoolean("tandem", false)
        val tiles = mutableListOf(
            Triple(R.drawable.lc_wifi, "Internet", false) to { Actions.openWifi(this); Unit },
            Triple(R.drawable.lc_bluetooth, "Bluetooth", false) to { Actions.openBluetooth(this); Unit },
            Triple(R.drawable.lc_flashlight, "Flashlight", Torch.on) to { Torch.toggle(this); quick.postDelayed({ buildQuick() }, 150); Unit },
            Triple(R.drawable.lc_volume_2, "Volume", false) to { Actions.openVolume(this); Unit },
            Triple(R.drawable.lc_rotate_cw, "Flip screen", Rotation.current(this) == 2) to { Rotation.toggleFlip(this); quick.postDelayed({ buildQuick() }, 300); Unit },
            Triple(R.drawable.lc_bell_off, "Do not disturb", false) to { Actions.openDnd(this); Unit },
            Triple(R.drawable.lc_sun_medium, "Display", false) to { Actions.openDisplay(this); Unit },
            Triple(R.drawable.lc_settings, "Phone settings", false) to { Actions.openSettings(this); Unit },
            Triple(R.drawable.lc_sliders_horizontal, "Garda settings", false) to { startActivity(Intent(this, LauncherSettingsActivity::class.java)); Unit },
        )
        if (tandemOn) {
            val connected = Engine.current != null
            tiles.add(5, Triple(R.drawable.lc_monitor, if (connected) "Tandem · on" else "Tandem", connected) to {
                startActivity(Intent(this, TandemActivity::class.java)); Unit
            })
        }
        var row: LinearLayout? = null
        tiles.forEachIndexed { i, (t, f) ->
            if (i % 3 == 0) row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also {
                quick.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            }
            val (icon, label, on) = t
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(6), dp(16), dp(6), dp(14))
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                    GradientDrawable().apply { setColor(if (on) 0xFFE8EAED.toInt() else 0x1AFFFFFF); cornerRadius = 20 * d }, null)
                setOnClickListener { f() }
            }
            val col = if (on) 0xFF15161A.toInt() else Color.WHITE
            tile.addView(ImageView(this).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(col) }, LinearLayout.LayoutParams(dp(24), dp(24)))
            tile.addView(TextView(this).apply {
                text = label; textSize = 12f; setTextColor(col); gravity = Gravity.CENTER; isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(8), 0, 0)
            })
            row!!.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        val rest = (3 - tiles.size % 3) % 3
        repeat(rest) { row?.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(4); marginEnd = dp(4) }) }
        quick.addView(TextView(this).apply {
            text = "Swipe left or tap outside to close."; textSize = 12f; setTextColor(0x66FFFFFF); setPadding(dp(4), dp(10), 0, 0)
        })
    }

    // ------------------------------------------------------------------ bara de litere + panou

    private val rowH get() = dp(48)

    private fun showPanel(letter: String, fingerY: Float) {
        panelApps = AppRepo.visible(this).filter { it.letter == letter }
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

    /** „Listă” (implicit, ca în Niagara): bara derulează lista completă. „Panou”: alegi direct din panou. */
    private fun listMode() = prefs.getString("alphaMode", "list") != "panel"

    private fun scrollToLetter(l: String) {
        if (drawer.visibility != View.VISIBLE) openDrawer(null, false)
        adapter.setActive(l)
        listView.setSelectionFromTop(adapter.positionOf(l), 0)
    }

    private fun showSearch() {
        search.visibility = View.VISIBLE
        search.requestFocus()
        search.post { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
    }

    // ------------------------------------------------------------------ lista completă

    internal fun openDrawer(letter: String?, focusSearch: Boolean) {
        if (drawer.visibility != View.VISIBLE) {
            drawer.alpha = 0f; drawer.translationY = 24 * d
            drawer.animate().alpha(1f).translationY(0f).setDuration(180).start()
        }
        // în listă nu se vede deloc ecranul principal în spate (doar imaginea de fundal)
        home.visibility = View.INVISIBLE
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
            items = if (q.isBlank()) {
                val out = mutableListOf<Any>()
                var last = ""
                for (a in AppRepo.visible(this@LauncherActivity)) {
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
                val v = (convert as? TextView) ?: TextView(this@LauncherActivity).apply {
                    setPadding(dp(4), dp(18), 0, dp(6))
                    setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
                }
                v.text = it
                val on = it == active
                v.textSize = if (on) 22f else 14f
                v.setTextColor(if (on) th.accent else 0x99FFFFFF.toInt())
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
            val iv = row.getChildAt(0) as ImageView
            iv.visibility = if (st.listIcon > 0) View.VISIBLE else View.GONE
            (iv.layoutParams as LinearLayout.LayoutParams).apply { width = dp(st.listIcon); height = dp(st.listIcon) }
            iv.setImageDrawable(a.icon)
            (row.getChildAt(1) as TextView).apply { text = a.label; textSize = st.listText.toFloat() }
            return row
        }
    }
}
