package ro.garda

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews

/** Widget Tandem pentru toată lumea: 6 butoane mari, fără ping, pachete sau buffer. */
class SimpleWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    companion object {
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SimpleWidget::class.java))
            if (ids.isEmpty()) return
            val v = build(ctx)
            for (id in ids) mgr.updateAppWidget(id, v)
        }

        private fun build(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_simple)
            val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            val s = Engine.current
            val speakerOn = s?.cfg?.speaker ?: p.getBoolean("speaker", true)
            val micOn = s?.cfg?.mic ?: p.getBoolean("mic", false)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

            val alive = s != null && s.stats.lastPong > 0 && System.currentTimeMillis() - s.stats.lastPong < 3000
            v.setTextViewText(R.id.s_title, "Tandem · " + Engine.pcLabel(ctx))
            v.setTextViewText(R.id.s_state, when { s == null -> "Off"; alive -> "Connected"; else -> "Connecting…" })
            v.setInt(R.id.s_dot, "setColorFilter", Color.parseColor(when { s == null -> "#6A6C70"; alive -> "#34C759"; else -> "#E09A1A" }))

            fun tile(id: Int, on: Boolean) = v.setInt(id, "setBackgroundResource", if (on) R.drawable.wsimple_tile_on else R.drawable.wsimple_tile)
            tile(R.id.s_power, s != null)
            v.setTextViewText(R.id.s_power_t, if (s != null) "Disconnect" else "Connect")
            tile(R.id.s_sound, speakerOn)
            v.setTextViewText(R.id.s_sound_t, if (speakerOn) "PC sound on" else "PC sound off")
            tile(R.id.s_mic, micOn)
            v.setTextViewText(R.id.s_mic_t, if (micOn) "Mic on" else "Mic off")
            v.setImageViewResource(R.id.s_sound_i, if (speakerOn) R.drawable.lc_volume_2 else R.drawable.lc_volume_x)

            fun service(code: Int, action: String) =
                PendingIntent.getForegroundService(ctx, code, Intent(ctx, AudioService::class.java).setAction(action), flags)
            val power = when {
                s != null -> PendingIntent.getService(ctx, 112, Intent(ctx, AudioService::class.java).setAction(AudioService.ACTION_STOP), flags)
                Engine.savedConfig(ctx) == null -> PendingIntent.getActivity(ctx, 110, Intent(ctx, TandemActivity::class.java), flags)
                else -> service(111, AudioService.ACTION_CONNECT)
            }
            v.setOnClickPendingIntent(R.id.s_power, power)
            v.setOnClickPendingIntent(R.id.s_sound, service(117, AudioService.ACTION_TOGGLE_SPEAKER))
            v.setOnClickPendingIntent(R.id.s_mic, service(118, AudioService.ACTION_TOGGLE_MIC))
            v.setOnClickPendingIntent(R.id.s_head, PendingIntent.getActivity(ctx, 113, Intent(ctx, TandemActivity::class.java), flags))
            v.setOnClickPendingIntent(R.id.s_kb, PendingIntent.getActivity(ctx, 114,
                Intent(ctx, KeyboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
            v.setOnClickPendingIntent(R.id.s_out, PendingIntent.getActivity(ctx, 115,
                Intent(ctx, ClipSendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
            v.setOnClickPendingIntent(R.id.s_in, PendingIntent.getBroadcast(ctx, 116,
                Intent(ctx, StatusWidget::class.java).setAction(StatusWidget.ACTION_CLIP_FROM_PC), flags))
            v.setOnClickPendingIntent(R.id.s_screen, PendingIntent.getActivity(ctx, 119,
                Intent(ctx, ScreenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
            v.setOnClickPendingIntent(R.id.s_rot, PendingIntent.getBroadcast(ctx, 120,
                Intent(ctx, StatusWidget::class.java).setAction(StatusWidget.ACTION_ROTATE), flags))
            tile(R.id.s_rot, Rotation.canDraw(ctx) && Rotation.current(ctx) == 2)
            return v
        }
    }
}
