package ro.garda

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Pachete de iconițe în formatul folosit de Nova / ADW / Niagara (aproape toate pachetele din Play Store).
 * Pachetul are un fișier appfilter.xml care leagă fiecare aplicație de o iconiță din el.
 */
object IconPacks {
    class Pack(val pkg: String, val label: String)

    private val ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME", "com.gau.go.launcherex.theme")

    private var loadedPkg: String? = null
    private var res: Resources? = null
    private var map: Map<String, String> = emptyMap()

    fun installed(ctx: Context): List<Pack> {
        val pm = ctx.packageManager
        val out = linkedMapOf<String, Pack>()
        for (a in ACTIONS) {
            for (ri in pm.queryIntentActivities(Intent(a), 0)) {
                val p = ri.activityInfo.packageName
                out.getOrPut(p) { Pack(p, ri.loadLabel(pm).toString()) }
            }
        }
        return out.values.sortedBy { it.label.lowercase() }
    }

    fun current(ctx: Context): String = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("iconPack", "")!!

    fun set(ctx: Context, pkg: String) {
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("iconPack", pkg).apply()
        loadedPkg = null
        AppRepo.clearIcons()
    }

    /** Iconița din pachet pentru o aplicație, sau null (atunci folosim iconița ei normală). */
    fun iconFor(ctx: Context, cn: ComponentName): Drawable? {
        val pkg = current(ctx)
        if (pkg.isEmpty()) return null
        if (loadedPkg != pkg) load(ctx, pkg)
        val r = res ?: return null
        val name = map["ComponentInfo{${cn.packageName}/${cn.className}}"]
            ?: map.entries.firstOrNull { it.key.startsWith("ComponentInfo{${cn.packageName}/") }?.value
            ?: return null
        val id = r.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: r.getIdentifier(name, "mipmap", pkg)
        if (id == 0) return null
        return runCatching { r.getDrawable(id, null) }.getOrNull()
    }

    private fun load(ctx: Context, pkg: String) {
        loadedPkg = pkg
        map = emptyMap()
        res = null
        val r = runCatching { ctx.packageManager.getResourcesForApplication(pkg) }.getOrNull() ?: return
        res = r
        val m = HashMap<String, String>()
        val parser: XmlPullParser? = r.getIdentifier("appfilter", "xml", pkg).takeIf { it != 0 }?.let { r.getXml(it) }
            ?: runCatching {
                XmlPullParserFactory.newInstance().newPullParser().apply { setInput(r.assets.open("appfilter.xml"), "UTF-8") }
            }.getOrNull()
        parser ?: return
        runCatching {
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val draw = parser.getAttributeValue(null, "drawable")
                    if (comp != null && draw != null) m[comp] = draw
                }
                ev = parser.next()
            }
        }
        map = m
    }

    // ---------------- alegerea unei iconițe anume pentru o aplicație

    private val resCache = HashMap<String, Resources>()

    private fun resOf(ctx: Context, pkg: String): Resources? =
        resCache[pkg] ?: runCatching { ctx.packageManager.getResourcesForApplication(pkg) }.getOrNull()?.also { resCache[pkg] = it }

    /** O iconiță din pachet, după numele ei. */
    fun drawable(ctx: Context, pkg: String, name: String): Drawable? {
        val r = resOf(ctx, pkg) ?: return null
        val id = r.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: r.getIdentifier(name, "mipmap", pkg)
        if (id == 0) return null
        return runCatching { r.getDrawable(id, null) }.getOrNull()
    }

    /** Toate iconițele din pachet (din drawable.xml dacă există, altfel din appfilter.xml). */
    fun allIcons(ctx: Context, pkg: String): List<String> {
        val r = resOf(ctx, pkg) ?: return emptyList()
        val out = LinkedHashSet<String>()
        fun scan(parser: XmlPullParser, tag: String, attr: String) {
            runCatching {
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && parser.name == tag) parser.getAttributeValue(null, attr)?.let { out += it }
                    ev = parser.next()
                }
            }
        }
        r.getIdentifier("drawable", "xml", pkg).takeIf { it != 0 }?.let { scan(r.getXml(it), "item", "drawable") }
        if (out.isEmpty()) {
            val p = r.getIdentifier("appfilter", "xml", pkg).takeIf { it != 0 }?.let { r.getXml(it) }
                ?: runCatching { XmlPullParserFactory.newInstance().newPullParser().apply { setInput(r.assets.open("appfilter.xml"), "UTF-8") } }.getOrNull()
            p?.let { scan(it, "item", "drawable") }
        }
        return out.toList()
    }
}
