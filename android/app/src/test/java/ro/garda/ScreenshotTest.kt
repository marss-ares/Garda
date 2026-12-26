package ro.garda

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.os.Looper
import android.os.Process
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * „Fotografii” ale ecranelor, ca designul să poată fi verificat fără telefon.
 * Imaginile ajung în build/screens/ (CI le afișează).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w392dp-h830dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    private val names = listOf("Telefon", "Mesaje", "Chrome", "Cameră", "Galerie", "Spotify", "Telegram", "WhatsApp", "YouTube",
        "Gmail", "Hărți", "Calendar", "Ceas", "Calculator", "Setări", "Play Store", "Instagram", "Netflix", "Notițe", "Vremea",
        "Banca", "Bolt", "Discord", "Drive", "Facebook")
    private val colors = listOf(0xFF4CAF50, 0xFF2196F3, 0xFFFFC107, 0xFF9C27B0, 0xFFE91E63, 0xFF1DB954, 0xFF29B6F6, 0xFF25D366, 0xFFFF0000)

    private fun setup() {
        val ctx = RuntimeEnvironment.getApplication()
        val apps = names.mapIndexed { i, n ->
            AppEntry(n, ComponentName("com.demo.app$i", "Main"), Process.myUserHandle()) {
                ShapeDrawable(OvalShape()).apply { paint.color = colors[i % colors.size].toInt(); intrinsicWidth = 96; intrinsicHeight = 96 }
            }
        }.sortedBy { it.label }
        AppRepo.setForTest(apps)
        AppRepo.setFavorites(ctx, listOf("Telefon", "Mesaje", "Chrome", "Spotify", "Telegram", "Cameră").map { n -> apps.first { it.label == n }.key })
        ctx.getSharedPreferences("launcher", 0).edit()
            .putBoolean("askedDefault", true)
            .putBoolean("tandem", true)
            .putString("countdowns", "Vacanța de iarnă|" + (System.currentTimeMillis() + 5L * 86_400_000 + 3 * 3_600_000))
            .commit()
    }

    private fun shot(v: View, name: String) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        // imagine de fundal de probă: un gradient închis
        c.drawRect(0f, 0f, v.width.toFloat(), v.height.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, v.width.toFloat(), v.height.toFloat(), 0xFF2B3A55.toInt(), 0xFF6B4E71.toInt(), Shader.TileMode.CLAMP)
        })
        v.draw(c)
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun screens() {
        setup()
        val ctl = Robolectric.buildActivity(LauncherActivity::class.java).setup()
        val a = ctl.get()
        val root = a.window.decorView
        shot(root, "1-home")
        a.openDrawer(null, false)
        shot(root, "2-lista")
        ctl.newIntent(android.content.Intent())
        a.openQuick()
        shot(root, "3-setari-rapide")
        // terminalul din dreapta, cu câteva comenzi
        ctl.newIntent(android.content.Intent())
        a.openTerminal()
        a.terminal.run("help")
        a.terminal.run("battery")
        a.terminal.run("nimic")
        org.junit.Assert.assertTrue(a.terminal.output.contains("lock pc"))
        org.junit.Assert.assertTrue(a.terminal.output.contains("Unknown command: nimic"))
        shot(root, "8-terminal")
        val s = Robolectric.buildActivity(LauncherSettingsActivity::class.java).setup().get()
        shot(s.window.decorView, "4-setari")

        // ecran stricat sus (60%), litere ascunse, listă centrată, iconițe mari
        RuntimeEnvironment.getApplication().getSharedPreferences("launcher", 0).edit()
            .putInt("usableTop", 55).putBoolean("lettersHome", false).putInt("favAlign", 100).putInt("iconSize", 44).putInt("favSpacing", 6)
            .commit()
        val b = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        shot(b.window.decorView, "5-ecran-jos")
        // setările rapide cu partea de sus ignorată: butoanele de jos trebuie să rămână în ecran
        b.openQuick()
        shot(b.window.decorView, "7-setari-rapide-jos")

        RuntimeEnvironment.getApplication().getSharedPreferences("launcher", 0).edit().putInt("usableTop", 0).commit()
        val t = Robolectric.buildActivity(TandemActivity::class.java).setup().get()
        shot(t.window.decorView, "6-tandem")
    }
}
