package ro.garda

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast

/**
 * Acțiunile pe care le poate face butonul de pe ecranul principal (atingere, glisare în sus,
 * glisare la stânga) și scurtăturile din setările rapide.
 */
object Actions {
    class Def(val id: String, val label: String, val icon: Int)

    val all = listOf(
        Def("web", "Google search", R.drawable.lc_globe),
        Def("assist", "Voice assistant", R.drawable.lc_mic),
        Def("camera", "Camera", R.drawable.lc_camera),
        Def("search", "Search apps", R.drawable.lc_search),
        Def("apps", "All apps", R.drawable.lc_layout_grid),
        Def("quick", "Quick settings", R.drawable.lc_sliders_horizontal),
        Def("flash", "Flashlight", R.drawable.lc_flashlight),
        Def("rotate", "Flip screen", R.drawable.lc_rotate_cw),
        Def("tandem", "Tandem (PC)", R.drawable.lc_monitor),
        Def("lockpc", "Lock the PC", R.drawable.lc_lock),
        Def("folder", "Quick folder", R.drawable.lc_folder),
        Def("terminal", "Terminal", R.drawable.lc_terminal),
        Def("none", "Nothing", R.drawable.lc_x),
    )

    /** Ce face fiecare gest, cu valorile implicite. */
    val gestures = listOf("act_tap" to "Tap", "act_up" to "Swipe up", "act_left" to "Swipe left", "act_diag" to "Swipe diagonal (up-left)")
    private val defaults = mapOf("act_tap" to "web", "act_up" to "assist", "act_left" to "camera", "act_diag" to "quick")

    fun get(ctx: Context, gesture: String): String =
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString(gesture, defaults[gesture] ?: "none")!!

    fun set(ctx: Context, gesture: String, action: String) =
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString(gesture, action).apply()

    /** Numele și iconița unei acțiuni (inclusiv „app:<componentă>”). */
    fun describe(ctx: Context, action: String): Pair<String, Int> {
        if (action.startsWith("app:")) {
            val a = AppRepo.find(action.removePrefix("app:"))
            return (a?.label ?: "App") to R.drawable.lc_smartphone
        }
        val d = all.firstOrNull { it.id == action } ?: all.last()
        return d.label to d.icon
    }

    /** Iconița aplicației, dacă acțiunea deschide o aplicație (altfel null: se folosește iconița acțiunii). */
    fun appIcon(action: String): android.graphics.drawable.Drawable? =
        if (action.startsWith("app:")) AppRepo.find(action.removePrefix("app:"))?.icon else null

    /** Pune în [iv] iconița acțiunii: a aplicației (colorată) sau simbolul acțiunii (alb / [tint]). */
    fun setIcon(iv: android.widget.ImageView, action: String, tint: Int = android.graphics.Color.WHITE) {
        val app = appIcon(action)
        if (app != null) { iv.setImageDrawable(app); iv.imageTintList = null }
        else { iv.setImageResource(describe(iv.context, action).second); iv.imageTintList = android.content.res.ColorStateList.valueOf(tint) }
    }

    /** Execută acțiunea. [launcher] tratează ce ține de ecranul principal (căutare, listă, panou). */
    fun run(a: Activity, action: String, launcher: (String) -> Unit) {
        fun start(i: Intent): Boolean = runCatching { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        when {
            action.startsWith("app:") -> AppRepo.find(action.removePrefix("app:"))?.let { AppRepo.launch(a, it) }
            action == "lockpc" -> {
                val c = Engine.control
                if (c == null || !c.connected) Toast.makeText(a, "Tandem isn't connected to the PC", Toast.LENGTH_SHORT).show()
                else { c.lockPc(); Toast.makeText(a, "Locking the PC…", Toast.LENGTH_SHORT).show() }
            }
            action == "folder" -> launcher("folder")
            action == "terminal" -> launcher("terminal")
            action == "web" -> {
                val g = a.packageManager.getLaunchIntentForPackage("com.google.android.googlequicksearchbox")
                if (g == null || !start(g)) start(Intent(Intent.ACTION_WEB_SEARCH))
            }
            action == "assist" -> if (!start(Intent(Intent.ACTION_VOICE_COMMAND))) start(Intent(Intent.ACTION_ASSIST))
            action == "camera" -> start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            action == "flash" -> Torch.toggle(a)
            action == "rotate" -> Rotation.toggleFlip(a)
            action == "tandem" -> a.startActivity(Intent(a, TandemActivity::class.java))
            action == "none" -> {}
            else -> launcher(action) // search, apps, quick
        }
    }

    // scurtături de sistem pentru setările rapide
    fun openWifi(a: Activity) = runCatching {
        a.startActivity(Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS))
    }
    fun openBluetooth(a: Activity) = runCatching { a.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    fun openVolume(a: Activity) = runCatching {
        if (Build.VERSION.SDK_INT >= 29) a.startActivity(Intent(Settings.Panel.ACTION_VOLUME))
        else (a.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager)
            .adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_SAME, android.media.AudioManager.FLAG_SHOW_UI)
    }
    fun openDnd(a: Activity) = runCatching { a.startActivity(Intent("android.settings.ZEN_MODE_SETTINGS")) }
    fun openDisplay(a: Activity) = runCatching { a.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
    fun openSettings(a: Activity) = runCatching { a.startActivity(Intent(Settings.ACTION_SETTINGS)) }
}

/** Lanterna (bliț-ul camerei), fără permisiuni speciale. */
object Torch {
    @Volatile var on = false
        private set
    private var registered = false

    private fun cameraId(cm: CameraManager) = cm.cameraIdList.firstOrNull {
        cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    }

    fun watch(ctx: Context, changed: () -> Unit) {
        if (registered) return
        registered = true
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        runCatching {
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) { on = enabled; changed() }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
    }

    fun toggle(ctx: Context) {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = runCatching { cameraId(cm) }.getOrNull()
        if (id == null) {
            Toast.makeText(ctx, "This phone has no flashlight", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { cm.setTorchMode(id, !on); on = !on }
            .onFailure { Toast.makeText(ctx, "Can't turn on the flashlight (camera in use?)", Toast.LENGTH_SHORT).show() }
    }
}
