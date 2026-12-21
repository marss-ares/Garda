package ro.audiotransfer

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.View

/** Temele aplicației (aceleași ca pe PC). */
class Palette(
    val name: String,
    val light: Boolean,
    val bg: Int,
    val card: Int,
    val tile: Int,
    val accent: Int,
    val accentBg: Int,
    val onAccent: Int,
    val text: Int,
    val sub: Int,
    val dim: Int,
)

object Themes {
    private fun c(s: String) = Color.parseColor(s)

    val all = listOf(
        Palette("Gri", false, c("#262729"), c("#303134"), c("#3C3D41"), c("#A8B0BC"), c("#4E5259"), c("#1E1F21"), c("#ECECEC"), c("#A3A6AB"), c("#6A6C70")),
        Palette("Grafit", false, c("#111213"), c("#1B1C1E"), c("#27282B"), c("#8C96A3"), c("#34383E"), c("#111213"), c("#E6E6E6"), c("#92959B"), c("#55575B")),
        Palette("Luminos", true, c("#E4E5E7"), c("#F4F4F5"), c("#DBDCDF"), c("#3F4752"), c("#C3C8D0"), c("#FFFFFF"), c("#1A1B1E"), c("#5C6067"), c("#A0A3A8")),
        Palette("Albastru", false, c("#0E1014"), c("#181B22"), c("#222631"), c("#5B8CFF"), c("#233457"), c("#FFFFFF"), c("#FFFFFF"), c("#9AA0AA"), c("#5A5F68")),
    )

    fun index(ctx: Context) = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getInt("theme", 0).coerceIn(0, all.size - 1)
    fun current(ctx: Context) = all[index(ctx)]
    fun set(ctx: Context, i: Int) = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit().putInt("theme", i).apply()

    /** Bara de sus/jos în culoarea temei. */
    @Suppress("DEPRECATION")
    fun applyBars(a: Activity, p: Palette) {
        a.window.statusBarColor = p.bg
        a.window.navigationBarColor = p.bg
        var f = a.window.decorView.systemUiVisibility
        f = if (p.light) f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        else f and (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()
        a.window.decorView.systemUiVisibility = f
    }
}
