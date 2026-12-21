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

/** Widget: starea conexiunii, ping, sunet/microfon, buffer, pierderi, ieșirea audio și butoane. */
class StatusWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ACTION_CLIP_FROM_PC -> {
                val c = Engine.control
                if (c == null) Toast.makeText(ctx, "Nu ești conectat la PC", Toast.LENGTH_SHORT).show()
                else c.requestClipboard()
            }
            ACTION_ROTATE -> Rotation.toggleFlip(ctx)
            else -> super.onReceive(ctx, intent)
        }
    }

    companion object {
        const val ACTION_CLIP_FROM_PC = "ro.audiotransfer.CLIP_FROM_PC"
        const val ACTION_ROTATE = "ro.audiotransfer.ROTATE"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, StatusWidget::class.java))
            if (ids.isEmpty()) return
            val v = build(ctx)
            for (id in ids) mgr.updateAppWidget(id, v)
        }

        fun buildViews(ctx: Context): RemoteViews = build(ctx)

        private fun build(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            val s = Engine.current
            val c = Engine.control
            val pc = Engine.pcLabel(ctx)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val speakerOn = s?.cfg?.speaker ?: p.getBoolean("speaker", true)
            val micOn = s?.cfg?.mic ?: p.getBoolean("mic", false)

            v.setTextViewText(R.id.w_title, pc)
            if (s == null) {
                v.setTextColor(R.id.w_dot, Color.parseColor("#6A6C70"))
                v.setTextViewText(R.id.w_sub, "Deconectat")
                v.setTextViewText(R.id.w_ping, "—")
                v.setTextViewText(R.id.w_power, "⏻ Conectează")
                v.setTextViewText(R.id.w_s_sound, if (speakerOn) "pornit" else "oprit")
                v.setTextViewText(R.id.w_s_buf, if (p.getBoolean("bufAuto", true)) "auto" else "${p.getInt("buffer", 40)} ms")
                v.setTextViewText(R.id.w_s_mic, if (micOn) "pornit" else "oprit")
                v.setTextViewText(R.id.w_s_loss, "—")
                v.setTextViewText(R.id.w_out, "Atinge ⏻ ca să te conectezi la ultimul PC")
            } else {
                val st = s.stats
                val alive = st.lastPong > 0 && System.currentTimeMillis() - st.lastPong < 3000
                v.setTextColor(R.id.w_dot, Color.parseColor(if (alive) "#34C759" else "#E09A1A"))
                v.setTextViewText(R.id.w_sub, when {
                    alive -> "Conectat · ${st.currentHost}" + if (c?.connected == true) " · ⌨ gata" else ""
                    st.searching -> "Caut PC-ul…"
                    else -> "PC-ul nu răspunde"
                })
                v.setTextViewText(R.id.w_ping, if (alive && st.rttMs >= 0) "%.0f ms".format(st.rttMs) else "—")
                v.setTextViewText(R.id.w_power, "⏻ Oprește")
                val playing = st.lastRx > 0 && System.currentTimeMillis() - st.lastRx < 1500
                v.setTextViewText(R.id.w_s_sound, when {
                    !s.cfg.speaker -> "oprit"
                    playing -> "se aude"
                    else -> "liniște"
                })
                v.setTextViewText(R.id.w_s_buf, if (s.cfg.speaker && st.targetMs > 0) "${st.targetMs} ms" + if (s.cfg.autoBuffer) " A" else "" else "—")
                v.setTextViewText(R.id.w_s_mic, if (s.cfg.mic) "${st.micPackets / 100}k pach." else "oprit")
                val total = st.rxPackets + st.lost
                v.setTextViewText(R.id.w_s_loss, if (total > 0) "%.1f%%".format(st.lost * 100.0 / total) else "0%")
                v.setTextViewText(R.id.w_out, if (s.cfg.speaker) "🎧 Se aude pe: ${st.output}" else "Sunetul PC-ului e oprit")
            }
            // rotirea curentă
            val rot = if (Rotation.canWrite(ctx)) Rotation.current(ctx) else Rotation.AUTO
            v.setTextViewText(R.id.w_rot, if (rot == 2) "⟲ 180°" else "⟲")
            v.setInt(R.id.w_rot, "setBackgroundResource", if (rot == 2) R.drawable.widget_btn_on else R.drawable.widget_btn)
            v.setInt(R.id.w_speaker, "setBackgroundResource", if (speakerOn) R.drawable.widget_btn_on else R.drawable.widget_btn)
            v.setInt(R.id.w_mic, "setBackgroundResource", if (micOn) R.drawable.widget_btn_on else R.drawable.widget_btn)

            fun service(code: Int, action: String) =
                PendingIntent.getForegroundService(ctx, code, Intent(ctx, AudioService::class.java).setAction(action), flags)

            val power = when {
                s != null -> PendingIntent.getService(ctx, 12, Intent(ctx, AudioService::class.java).setAction(AudioService.ACTION_STOP), flags)
                Engine.savedConfig(ctx) == null -> PendingIntent.getActivity(ctx, 10, Intent(ctx, MainActivity::class.java), flags)
                else -> service(11, AudioService.ACTION_CONNECT)
            }
            v.setOnClickPendingIntent(R.id.w_power, power)
            v.setOnClickPendingIntent(R.id.w_speaker, service(17, AudioService.ACTION_TOGGLE_SPEAKER))
            v.setOnClickPendingIntent(R.id.w_mic, service(18, AudioService.ACTION_TOGGLE_MIC))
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
            v.setOnClickPendingIntent(
                R.id.w_rot,
                PendingIntent.getBroadcast(ctx, 19, Intent(ctx, StatusWidget::class.java).setAction(ACTION_ROTATE), flags)
            )
            return v
        }
    }
}
