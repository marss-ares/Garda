package ro.audiotransfer

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.Toast

/** Widget minimalist: starea conexiunii, ping, și butoane pentru conectare, tastatură și clipboard. */
class StatusWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION_CLIP_FROM_PC) {
            val c = Engine.control
            if (c == null) Toast.makeText(ctx, "Nu ești conectat la PC", Toast.LENGTH_SHORT).show()
            else c.requestClipboard()
            return
        }
        super.onReceive(ctx, intent)
    }

    companion object {
        const val ACTION_CLIP_FROM_PC = "ro.audiotransfer.CLIP_FROM_PC"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, StatusWidget::class.java))
            if (ids.isEmpty()) return
            val v = build(ctx)
            for (id in ids) mgr.updateAppWidget(id, v)
        }

        private fun build(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val s = Engine.current
            val c = Engine.control
            val pc = Engine.pcLabel(ctx)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

            if (s == null) {
                v.setTextViewText(R.id.w_dot, "●")
                v.setTextColor(R.id.w_dot, Color.parseColor("#8A8F98"))
                v.setTextViewText(R.id.w_title, pc)
                v.setTextViewText(R.id.w_sub, "Deconectat · atinge ⏻")
                v.setTextViewText(R.id.w_power, "⏻ Conectează")
            } else {
                val st = s.stats
                val alive = System.currentTimeMillis() - maxOf(st.lastPong, st.startedAt) < 3000 && st.lastPong > 0
                v.setTextViewText(R.id.w_dot, "●")
                v.setTextColor(R.id.w_dot, Color.parseColor(if (alive) "#4CD964" else "#FFB300"))
                v.setTextViewText(R.id.w_title, pc)
                val parts = mutableListOf<String>()
                parts += if (alive && st.rttMs >= 0) "%.0f ms".format(st.rttMs) else "caut PC-ul…"
                if (s.cfg.speaker) parts += "🔊"
                if (s.cfg.mic) parts += "🎤"
                if (c?.connected == true) parts += "⌨"
                v.setTextViewText(R.id.w_sub, parts.joinToString("  "))
                v.setTextViewText(R.id.w_power, "⏻ Oprește")
            }

            val power = if (s == null) {
                if (Engine.savedConfig(ctx) == null) {
                    PendingIntent.getActivity(ctx, 10, Intent(ctx, MainActivity::class.java), flags)
                } else {
                    PendingIntent.getForegroundService(ctx, 11, Intent(ctx, AudioService::class.java).setAction(AudioService.ACTION_CONNECT), flags)
                }
            } else {
                PendingIntent.getService(ctx, 12, Intent(ctx, AudioService::class.java).setAction(AudioService.ACTION_STOP), flags)
            }
            v.setOnClickPendingIntent(R.id.w_power, power)
            v.setOnClickPendingIntent(R.id.w_head, PendingIntent.getActivity(ctx, 13, Intent(ctx, MainActivity::class.java), flags))
            v.setOnClickPendingIntent(
                R.id.w_kb,
                PendingIntent.getActivity(ctx, 14, Intent(ctx, KeyboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
            )
            v.setOnClickPendingIntent(
                R.id.w_clip_out,
                PendingIntent.getActivity(ctx, 15, Intent(ctx, ClipSendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
            )
            v.setOnClickPendingIntent(
                R.id.w_clip_in,
                PendingIntent.getBroadcast(ctx, 16, Intent(ctx, StatusWidget::class.java).setAction(ACTION_CLIP_FROM_PC), flags)
            )
            return v
        }
    }
}
