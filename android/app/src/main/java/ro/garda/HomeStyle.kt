package ro.garda

import android.content.Context
import android.graphics.Typeface

/** Aspectul ecranului principal: toate valorile reglabile din setări, cu cele implicite. */
class HomeStyle(ctx: Context) {
    private val p = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    val textSize = p.getInt("favSize", 22)          // sp
    val iconSize = p.getInt("iconSize", 36)         // dp, 0 = fără iconițe
    val spacing = p.getInt("favSpacing", 10)        // dp deasupra și dedesubt de fiecare rând
    val align = p.getInt("favAlign", 100)           // 0 = sus, 50 = centru, 100 = jos
    val side = p.getInt("sidePad", 20)              // dp marginea din stânga
    val weight = p.getInt("favWeight", 1)           // 0 subțire, 1 normal, 2 gros
    val clockSize = p.getInt("clockSize", 64)       // sp, 0 = ascuns
    val dateSize = p.getInt("dateSize", 15)         // sp
    private val same = p.getBoolean("listSame", true) // lista arată ca ecranul principal
    val listText = if (same) textSize else p.getInt("listSize", 19)   // sp, lista cu toate aplicațiile
    val listIcon = if (same) iconSize else p.getInt("listIcon", 38)   // dp, 0 = fără
    val letterSize = p.getInt("letterSize", 10)     // dp, literele din bară
    val listSpacing = if (same) spacing else p.getInt("listSpacing", 9) // dp, distanța dintre aplicații în listă
    val listSide = if (same) side else 16
    val animSpeed = p.getInt("animSpeed", 100)      // %, 0 = fără animații
    val morphRadius = p.getInt("morphRadius", 28)   // dp, colțurile animației butonului de acțiune
    val bubble = p.getBoolean("letterBubble", true) // cercul mare cu litera, sus în stânga
    val alphaHeight = p.getInt("alphaHeight2", 55)   // % din înălțime ocupat de alfabet
    val alphaPos = p.getInt("alphaPos2", 100)        // % poziția (0 sus, 100 jos, ca în Niagara)
    val panelTop = p.getInt("panelTop", 30)          // %, unde începe lista literei
    val alphaSlow = p.getInt("alphaSlow", 200)        // %, cât trebuie mișcat degetul pentru o literă
    val alphaTouch = p.getInt("alphaTouch", 34)       // dp, cât de lată e zona de atingere a alfabetului
    val alphaFollow = p.getBoolean("alphaFollow2", false) // alfabetul se centrează unde pui degetul
    val clockWeight = p.getInt("clockWeight", 0)    // 0 subțire, 1 normal, 2 gros
    val showBattery = p.getBoolean("showBattery", false)
    val showCalendar = p.getBoolean("showCalendar", false)
    val actionSize = p.getInt("actionSize2", 48)       // dp, butonul de acțiune
    val actionIcon = p.getString("actionIcon", "garda")!! // garda | tap | o iconiță Lucide

    /** Durata unei animații după viteza aleasă (0 = instant). */
    fun dur(ms: Long): Long = if (animSpeed <= 0) 0L else ms * 100 / animSpeed
    val showDate = p.getBoolean("showDate", true)
    val lettersOnHome = p.getBoolean("lettersHome", true)
    val usableTop = p.getInt("usableTop", 0)        // % de sus ignorat (ecran stricat sus)
    val reach = p.getBoolean("reach", false)        // trage în jos ca să cobori ecranul
    val reachSnap = p.getBoolean("reachSnap", false) // revine la ridicarea degetului

    fun typeface(): Typeface = Typeface.create(
        when (weight) { 0 -> "sans-serif-light"; 2 -> "sans-serif-medium"; else -> "sans-serif" }, Typeface.NORMAL
    )

    /** Câți pixeli de sus nu se folosesc. */
    fun topOffsetPx(screenH: Int) = screenH * usableTop / 100

    companion object {
        fun topOffsetPx(ctx: Context) = HomeStyle(ctx).topOffsetPx(ctx.resources.displayMetrics.heightPixels)
    }
}
