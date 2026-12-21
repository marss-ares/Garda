package ro.garda

import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Launcher-ul, setările și Tandem pornesc fără erori. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LauncherTest {
    @Test
    fun launcherStarts() {
        val a = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        assertNotNull(a.window.decorView)
        // modul Tandem pornit: iconița de jos se construiește și ea
        a.getSharedPreferences("launcher", 0).edit().putBoolean("tandem", true).commit()
        Robolectric.buildActivity(LauncherActivity::class.java).setup()
    }

    @Test
    fun launcherWithWidgets() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("launcher", 0).edit()
            .putString("countdowns", "Vacanța|" + (System.currentTimeMillis() + 3L * 86_400_000))
            .putString("weatherCity", "Chișinău")
            .putBoolean("tandem", true)
            .commit()
        val a = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        assertNotNull(a.window.decorView)
        Robolectric.buildActivity(LauncherSettingsActivity::class.java).setup()
    }

    @Test
    fun panelModeAndIconPack() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("launcher", 0).edit().putString("alphaMode", "panel").putString("iconPack", "nu.exista").commit()
        Robolectric.buildActivity(LauncherActivity::class.java).setup()
        Robolectric.buildActivity(LauncherSettingsActivity::class.java).setup()
    }

    @Test
    fun settingsStart() {
        Robolectric.buildActivity(LauncherSettingsActivity::class.java).setup()
    }

    @Test
    fun tandemStarts() {
        Robolectric.buildActivity(TandemActivity::class.java).setup()
    }
}
