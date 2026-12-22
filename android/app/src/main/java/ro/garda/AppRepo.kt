package ro.garda

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** O aplicație din lista launcher-ului. */
class AppEntry(
    val originalLabel: String,
    val component: ComponentName,
    val user: UserHandle,
    private val loadIcon: () -> Drawable?,
) {
    val key: String = component.flattenToString()
    /** Numele ales de utilizator (redenumire), altfel cel al aplicației. */
    var customLabel: String? = null
    val label: String get() = customLabel ?: originalLabel
    /** Litera din bara de alfabet (fără diacritice; cifre/simboluri = "#"). */
    val letter: String get() = letterOf(label)
    @Volatile private var iconCache: Drawable? = null
    val icon: Drawable? get() = iconCache ?: loadIcon().also { iconCache = it }
    fun clearIcon() { iconCache = null }

    companion object {
        fun letterOf(s: String): String {
            val c = Normalizer.normalize(s.trim().take(1), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "").uppercase(Locale.ROOT).firstOrNull() ?: return "#"
            return if (c.isLetter()) c.toString() else "#"
        }
    }
}

/** Aplicațiile instalate și favoritele. Se actualizează singur la instalări/dezinstalări. */
object AppRepo {
    @Volatile var apps: List<AppEntry> = emptyList()
        private set
    private val listeners = mutableListOf<() -> Unit>()
    private var registered = false
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: () -> Unit) { listeners += l }

    private val installTime = HashMap<String, Long>()

    /** Aplicațiile instalate în ultimele [days] zile, cea mai nouă prima. */
    fun recent(ctx: Context, n: Int, days: Int = 3): List<AppEntry> {
        val pm = ctx.packageManager
        val since = System.currentTimeMillis() - days * 86_400_000L
        fun t(a: AppEntry) = installTime.getOrPut(a.component.packageName) {
            runCatching { pm.getPackageInfo(a.component.packageName, 0).firstInstallTime }.getOrDefault(0L)
        }
        return visible(ctx).filter { t(it) >= since }.sortedByDescending { t(it) }.take(n)
    }

    /** Încarcă iconițele în fundal, ca lista și alfabetul să nu aștepte după ele. */
    fun prewarm() {
        val list = apps.toList()
        Thread { for (a in list) runCatching { a.icon } }.apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    }
    fun removeListener(l: () -> Unit) { listeners -= l }

    /** În teste lista e dată din afară și nu se reîncarcă din sistem. */
    @Volatile var frozen = false

    fun load(ctx: Context) {
        if (frozen) return
        val la = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        if (!registered) {
            registered = true
            la.registerCallback(object : LauncherApps.Callback() {
                override fun onPackageRemoved(p: String?, u: UserHandle?) = reload(ctx)
                override fun onPackageAdded(p: String?, u: UserHandle?) = reload(ctx)
                override fun onPackageChanged(p: String?, u: UserHandle?) = reload(ctx)
                override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = reload(ctx)
                override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = reload(ctx)
            }, main)
        }
        val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        val list = mutableListOf<AppEntry>()
        for (user in la.profiles) {
            for (a in la.getActivityList(null, user)) {
                if (a.componentName.packageName == ctx.packageName && user == Process.myUserHandle()) continue
                val app = ctx.applicationContext
                list += AppEntry(a.label?.toString() ?: a.componentName.packageName, a.componentName, user) {
                    // iconița aleasă pentru aplicația asta, apoi pachetul de iconițe, apoi iconița ei
                    IconShape.apply(app, customIcon(app, a.componentName.flattenToString())
                        ?: runCatching { IconPacks.iconFor(app, a.componentName) }.getOrNull()
                        ?: runCatching { a.getBadgedIcon(0) }.getOrNull())
                }
            }
        }
        apps = list
        applyOverrides(ctx)
    }

    // ---------------- nume și iconițe alese de utilizator, folosire

    private val collator: Collator get() = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }

    /** Aplică numele schimbate și sortează din nou. */
    fun applyOverrides(ctx: Context) {
        val p = prefs(ctx)
        for (a in apps) a.customLabel = p.getString("label_" + a.key, null)?.takeIf { it.isNotBlank() }
        val c = collator
        apps = apps.sortedWith { x, y -> c.compare(x.label, y.label) }
    }

    fun rename(ctx: Context, a: AppEntry, name: String?) {
        val e = prefs(ctx).edit()
        if (name.isNullOrBlank() || name == a.originalLabel) e.remove("label_" + a.key) else e.putString("label_" + a.key, name.trim())
        e.apply()
        applyOverrides(ctx)
        listeners.toList().forEach { it() }
    }

    /** Iconiță aleasă: „pachet|nume_drawable”, sau null = automat. */
    fun setCustomIcon(ctx: Context, a: AppEntry, value: String?) {
        val e = prefs(ctx).edit()
        if (value == null) e.remove("icon_" + a.key) else e.putString("icon_" + a.key, value)
        e.apply()
        a.clearIcon()
        listeners.toList().forEach { it() }
    }

    fun hasCustomIcon(ctx: Context, a: AppEntry) = prefs(ctx).contains("icon_" + a.key)

    private fun customIcon(ctx: Context, key: String): Drawable? {
        val v = prefs(ctx).getString("icon_$key", null) ?: return null
        val i = v.indexOf('|')
        if (i <= 0) return null
        return IconPacks.drawable(ctx, v.substring(0, i), v.substring(i + 1))
    }

    fun uses(ctx: Context, a: AppEntry) = prefs(ctx).getInt("uses_" + a.key, 0)

    private fun reload(ctx: Context) {
        load(ctx)
        listeners.toList().forEach { it() }
    }

    fun setForTest(list: List<AppEntry>) { apps = list; frozen = true }

    /** Lista pentru bara de litere: fără cele ascunse; la fiecare literă, după folosire (dacă e pornit). */
    fun forList(ctx: Context): List<AppEntry> {
        val v = visible(ctx)
        if (!prefs(ctx).getBoolean("sortUsage", true)) return v
        val p = prefs(ctx)
        val c = collator
        return v.groupBy { it.letter }.toSortedMap(compareBy<String> { if (it == "#") 1 else 0 }.thenBy { it })
            .values.flatMap { g -> g.sortedWith(compareByDescending<AppEntry> { p.getInt("uses_" + it.key, 0) }.thenComparator { x, y -> c.compare(x.label, y.label) }) }
    }

    fun find(key: String) = apps.firstOrNull { it.key == key }

    fun clearIcons() { apps.forEach { it.clearIcon() } }

    fun launch(ctx: Context, a: AppEntry, bounds: android.graphics.Rect? = null) {
        // de câte ori e deschisă: în listă, la fiecare literă, cele folosite des apar primele
        prefs(ctx).edit().putInt("uses_" + a.key, uses(ctx, a) + 1).apply()
        val la = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        runCatching { la.startMainActivity(a.component, a.user, bounds, null) }
            .onFailure { android.widget.Toast.makeText(ctx, "Can't open ${a.label}", android.widget.Toast.LENGTH_SHORT).show() }
    }

    fun openInfo(ctx: Context, a: AppEntry) {
        val la = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        runCatching { la.startAppDetailsActivity(a.component, a.user, null, null) }
    }

    // ---------------- favorite

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun favorites(ctx: Context): List<AppEntry> {
        val p = prefs(ctx)
        if (!p.contains("favs")) {
            // prima pornire: câteva aplicații obișnuite, dacă există
            val guess = listOf("dialer", "contacts", "messag", "mms", "chrome", "camera", "gallery", "photos", "whatsapp", "telegram")
            val picked = guess.mapNotNull { g -> apps.firstOrNull { it.component.packageName.contains(g, true) || it.label.contains(g, true) } }
                .distinct().take(6)
            setFavorites(ctx, picked.map { it.key })
        }
        return p.getString("favs", "")!!.split('\n').filter { it.isNotBlank() }.mapNotNull { find(it) }
    }

    fun favoriteKeys(ctx: Context) = prefs(ctx).getString("favs", "")!!.split('\n').filter { it.isNotBlank() }

    fun setFavorites(ctx: Context, keys: List<String>) = prefs(ctx).edit().putString("favs", keys.distinct().joinToString("\n")).apply()

    fun isFavorite(ctx: Context, a: AppEntry) = a.key in favoriteKeys(ctx)

    fun toggleFavorite(ctx: Context, a: AppEntry) {
        val k = favoriteKeys(ctx).toMutableList()
        if (!k.remove(a.key)) k += a.key
        setFavorites(ctx, k)
    }

    fun moveFavorite(ctx: Context, a: AppEntry, delta: Int) {
        val k = favoriteKeys(ctx).toMutableList()
        val i = k.indexOf(a.key)
        val j = (i + delta).coerceIn(0, k.size - 1)
        if (i < 0 || i == j) return
        k.removeAt(i); k.add(j, a.key)
        setFavorites(ctx, k)
    }

    /** Literele care au aplicații, în ordine. */
    // ---------------- aplicații ascunse (nu apar în listă / căutare, dar se văd în setări)

    @Volatile private var hiddenCache: Set<String> = emptySet()

    fun hidden(ctx: Context): Set<String> {
        hiddenCache = prefs(ctx).getString("hidden", "")!!.split('\n').filter { it.isNotBlank() }.toSet()
        return hiddenCache
    }

    fun setHidden(ctx: Context, a: AppEntry, hide: Boolean) {
        val h = hidden(ctx).toMutableSet()
        if (hide) h += a.key else h -= a.key
        prefs(ctx).edit().putString("hidden", h.joinToString("\n")).apply()
        hiddenCache = h
        if (hide) setFavorites(ctx, favoriteKeys(ctx) - a.key)
    }

    /** Aplicațiile din listă (fără cele ascunse). */
    fun visible(ctx: Context): List<AppEntry> {
        val h = hidden(ctx)
        return if (h.isEmpty()) apps else apps.filter { it.key !in h }
    }

    fun letters(ctx: Context): List<String> {
        val l = visible(ctx).map { it.letter }.distinct()
        return l.filter { it != "#" } + l.filter { it == "#" }
    }

    fun search(ctx: Context, q: String): List<AppEntry> {
        val n = norm(q)
        if (n.isEmpty()) return emptyList()
        // căutarea găsește și aplicațiile ascunse, după numele (schimbat) afișat
        return apps.filter { norm(it.label).contains(n) || norm(it.originalLabel).contains(n) }
            .sortedBy { if (norm(it.label).startsWith(n)) 0 else 1 }
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
}
