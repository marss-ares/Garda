package ro.audiotransfer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Rotirea ecranului pentru tot telefonul.
 *
 * Setarea de sistem („rotire blocată”) e ignorată de multe ecrane (launcher, aplicații blocate pe
 * vertical), așa că ținem o fereastră invizibilă de 0×0 peste toate aplicațiile, care cere orientarea
 * aleasă. Android aplică orientarea ei oriunde ai fi. Cere o dată permisiunea „Afișare peste alte aplicații”.
 */
object Rotation {
    const val AUTO = -1

    val modes = listOf(AUTO to "Auto", 0 to "Normal", 1 to "90°", 2 to "Întors", 3 to "270°")

    fun canDraw(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun permissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun current(ctx: Context): Int =
        if (RotationService.running) ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getInt("rotMode", AUTO) else AUTO

    fun label(mode: Int) = modes.firstOrNull { it.first == mode }?.second ?: "?"

    /** true dacă s-a aplicat; false dacă lipsește permisiunea (am deschis ecranul ei). */
    fun set(ctx: Context, mode: Int): Boolean {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit().putInt("rotMode", mode).apply()
        if (mode == AUTO) {
            ctx.stopService(Intent(ctx, RotationService::class.java))
            StatusWidget.updateAll(ctx.applicationContext)
            return true
        }
        if (!canDraw(ctx)) {
            Toast.makeText(ctx, "Permite „Afișare peste alte aplicații” pentru AudioTransfer, apoi apasă din nou", Toast.LENGTH_LONG).show()
            ctx.startActivity(permissionIntent(ctx))
            return false
        }
        ctx.startForegroundService(Intent(ctx, RotationService::class.java).putExtra("mode", mode))
        return true
    }

    /** Comutator rapid: ecran întors sau rotire automată. */
    fun toggleFlip(ctx: Context) = set(ctx, if (current(ctx) == 2) AUTO else 2)
}

/** Ține fereastra invizibilă care impune orientarea. */
class RotationService : android.app.Service() {
    private var view: android.view.View? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val mode = intent?.getIntExtra("mode", p.getInt("rotMode", Rotation.AUTO)) ?: p.getInt("rotMode", Rotation.AUTO)
        if (intent?.action == ACTION_AUTO) {
            Rotation.set(this, Rotation.AUTO)
            return START_NOT_STICKY
        }
        startForegroundNow(mode)
        if (mode == Rotation.AUTO || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val orientation = when (mode) {
            0 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        }
        val wm = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        val lp = android.view.WindowManager.LayoutParams(
            0, 0,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply { screenOrientation = orientation }
        val v = view
        if (v == null) {
            view = android.view.View(this).also { wm.addView(it, lp) }
        } else {
            wm.updateViewLayout(v, lp)
        }
        running = true
        StatusWidget.updateAll(applicationContext)
        return START_STICKY
    }

    private fun startForegroundNow(mode: Int) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("rotation", "Rotire ecran", android.app.NotificationManager.IMPORTANCE_MIN))
        val auto = PendingIntent.getService(this, 2, Intent(this, RotationService::class.java).setAction(ACTION_AUTO), PendingIntent.FLAG_IMMUTABLE)
        val n = android.app.Notification.Builder(this, "rotation")
            .setSmallIcon(R.drawable.lc_rotate_cw)
            .setContentTitle("Ecran: ${Rotation.label(mode)}")
            .setContentText("Rotire impusă de AudioTransfer")
            .addAction(android.app.Notification.Action.Builder(null, "Rotire automată", auto).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(3, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(3, n)
        }
    }

    override fun onDestroy() {
        view?.let { runCatching { (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).removeView(it) } }
        view = null
        running = false
        StatusWidget.updateAll(applicationContext)
        super.onDestroy()
    }

    companion object {
        const val ACTION_AUTO = "ro.audiotransfer.ROTATION_AUTO"
        @Volatile var running = false
    }
}

/** Butonul din panoul rapid (trage de sus în jos): întoarce ecranul cu 180°. */
class RotationTile : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        if (!Rotation.canDraw(this)) {
            val i = Rotation.permissionIntent(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(i)
            }
            return
        }
        Rotation.toggleFlip(this)
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val flipped = Rotation.current(this) == 2
        t.state = if (flipped) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Ecran întors"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (flipped) "180°" else "normal"
        t.updateTile()
    }
}
