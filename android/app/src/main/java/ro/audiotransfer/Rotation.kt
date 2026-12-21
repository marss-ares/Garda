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
 * Rotirea ecranului pentru tot telefonul (nu doar în aplicație), prin setările sistemului.
 * Android cere o permisiune specială („Modificare setări sistem”), dată o singură dată.
 */
object Rotation {
    const val AUTO = -1

    val modes = listOf(AUTO to "🔄 Auto", 0 to "⬆ Normal", 1 to "➡ 90°", 2 to "⬇ Întors", 3 to "⬅ 270°")

    fun canWrite(ctx: Context) = Settings.System.canWrite(ctx)

    fun permissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun current(ctx: Context): Int {
        val cr = ctx.contentResolver
        val auto = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
        return if (auto) AUTO else Settings.System.getInt(cr, Settings.System.USER_ROTATION, 0)
    }

    fun label(mode: Int) = modes.firstOrNull { it.first == mode }?.second ?: "?"

    /** true dacă s-a aplicat; false dacă lipsește permisiunea (am deschis ecranul ei). */
    fun set(ctx: Context, mode: Int): Boolean {
        if (!canWrite(ctx)) {
            Toast.makeText(ctx, "Permite „Modificare setări sistem” pentru AudioTransfer, apoi încearcă din nou", Toast.LENGTH_LONG).show()
            ctx.startActivity(permissionIntent(ctx))
            return false
        }
        val cr = ctx.contentResolver
        if (mode == AUTO) {
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        } else {
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)
            Settings.System.putInt(cr, Settings.System.USER_ROTATION, mode)
        }
        StatusWidget.updateAll(ctx.applicationContext)
        return true
    }

    /** Comutator rapid: ecran întors ↔ rotire automată. */
    fun toggleFlip(ctx: Context) = set(ctx, if (current(ctx) == 2) AUTO else 2)
}

/** Butonul din panoul rapid (trage de sus în jos): întoarce ecranul cu 180°. */
class RotationTile : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        if (!Rotation.canWrite(this)) {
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
        val flipped = Rotation.canWrite(this) && Rotation.current(this) == 2
        t.state = if (flipped) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Ecran întors"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (flipped) "180°" else "normal"
        t.updateTile()
    }
}
