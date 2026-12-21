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
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    private val loadIcon: () -> Drawable?,
) {
    val key: String = component.flattenToString()
    /** Litera din bara de alfabet (fără diacritice; cifre/simboluri = "#"). */
    val letter: String = letterOf(label)
    private var iconCache: Drawable? = null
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
                    // pachetul de iconițe ales (dacă are iconiță pentru aplicație), altfel iconița ei
                    runCatching { IconPacks.iconFor(app, a.componentName) }.getOrNull() ?: runCatching { a.getBadgedIcon(0) }.getOrNull()
                }
            }
        }
        apps = list.sortedWith { x, y -> collator.compare(x.label, y.label) }
    }

    private fun reload(ctx: Context) {
        load(ctx)
        listeners.toList().forEach { it() }
    }

    fun setForTest(list: List<AppEntry>) { apps = list; frozen = true }

    fun find(key: String) = apps.firstOrNull { it.key == key }

    fun clearIcons() { apps.forEach { it.clearIcon() } }

    fun launch(ctx: Context, a: AppEntry, bounds: android.graphics.Rect? = null) {
        val la = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        runCatching { la.startMainActivity(a.component, a.user, bounds, null) }
            .onFailure { android.widget.Toast.makeText(ctx, "Nu pot deschide ${a.label}", android.widget.Toast.LENGTH_SHORT).show() }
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
        return visible(ctx).filter { norm(it.label).contains(n) }
            .sortedBy { if (norm(it.label).startsWith(n)) 0 else 1 }
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
}
