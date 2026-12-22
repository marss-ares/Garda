package ro.garda

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Forma iconițelor (setări): sistem, cerc, squircle, pătrat rotunjit, pătrat, picătură. */
object IconShape {
    val shapes = listOf("system" to "System", "circle" to "Circle", "squircle" to "Squircle", "rounded" to "Rounded", "square" to "Square", "teardrop" to "Teardrop")

    fun current(ctx: Context) = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("iconShape", "system")!!

    fun set(ctx: Context, v: String) {
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("iconShape", v).apply()
        AppRepo.clearIcons()
    }

    fun path(shape: String, s: Float): Path = Path().apply {
        val r = RectF(0f, 0f, s, s)
        when (shape) {
            "circle" -> addOval(r, Path.Direction.CW)
            "rounded" -> addRoundRect(r, s * 0.22f, s * 0.22f, Path.Direction.CW)
            "square" -> addRoundRect(r, s * 0.05f, s * 0.05f, Path.Direction.CW)
            "teardrop" -> addRoundRect(r, floatArrayOf(s / 2, s / 2, s / 2, s / 2, s * 0.1f, s * 0.1f, s / 2, s / 2), Path.Direction.CW)
            else -> { // squircle: superelipsă
                val n = 4.0
                for (i in 0..96) {
                    val a = 2 * Math.PI * i / 96
                    val c = cos(a); val si = sin(a)
                    val x = s / 2 + s / 2 * sign(c) * abs(c).pow(2 / n)
                    val y = s / 2 + s / 2 * sign(si) * abs(si).pow(2 / n)
                    if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
                }
                close()
            }
        }
    }

    /** Iconița în forma aleasă (sau neschimbată pentru „System”). */
    fun apply(ctx: Context, d: Drawable?, forced: String? = null): Drawable? {
        d ?: return null
        val shape = forced ?: current(ctx)
        if (shape == "system") return d
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.clipPath(path(shape, size.toFloat()))
        if (d is AdaptiveIconDrawable) {
            // straturile adaptive au margine de 1/6 pe fiecare parte, ascunsă de mască
            val o = size / 4
            d.background?.let { it.setBounds(-o, -o, size + o, size + o); it.draw(c) }
            d.foreground?.let { it.setBounds(-o, -o, size + o, size + o); it.draw(c) }
        } else {
            // iconiță veche: pe fundal alb, puțin micșorată, în forma aleasă
            c.drawColor(Color.WHITE)
            val m = (size * 0.14f).toInt()
            d.setBounds(m, m, size - m, size - m)
            d.draw(c)
        }
        return BitmapDrawable(ctx.resources, bmp)
    }

    @Suppress("unused") private val keep = Paint()
}
