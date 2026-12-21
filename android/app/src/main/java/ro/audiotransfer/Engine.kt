package ro.audiotransfer

import android.content.Context
import android.content.Intent
import android.os.Build

/** Conexiunea curentă cu PC-ul (sunet + tastatură/clipboard), comună pentru ecrane, serviciu și widget. */
object Engine {
    @Volatile var current: Streamer? = null
        private set
    @Volatile var control: Control? = null
        private set

    fun start(ctx: Context, cfg: Config) {
        val app = ctx.applicationContext
        stopInternal()
        val s = Streamer(cfg, app).also { it.start() }
        current = s
        control = Control(app, { s.stats.currentHost.ifEmpty { cfg.host } }, cfg.name).also { it.start() }
        app.startForegroundService(Intent(app, AudioService::class.java))
        changed(app)
    }

    fun stop(ctx: Context) {
        val app = ctx.applicationContext
        stopInternal()
        app.stopService(Intent(app, AudioService::class.java))
        changed(app)
    }

    private fun stopInternal() {
        current?.stop()
        control?.stop()
        current = null
        control = null
    }

    /** Starea s-a schimbat: actualizăm widget-ul. */
    fun changed(ctx: Context) = StatusWidget.updateAll(ctx.applicationContext)

    /** Config din setările salvate (folosit de widget și de conectarea automată). */
    fun savedConfig(ctx: Context): Config? {
        val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val host = p.getString("ip", "")!!.trim()
        if (host.isEmpty()) return null
        return Config(
            host = host,
            speaker = p.getBoolean("speaker", true),
            mic = p.getBoolean("mic", false) &&
                ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED,
            micCodec = p.getInt("micCodec", Protocol.CODEC_OPUS),
            micBitrateKbps = p.getInt("micBitrate", 64),
            micFrameTenthMs = p.getInt("micFrame", 50),
            bufferMs = p.getInt("buffer", 40),
            name = Build.MODEL ?: "Android",
            pcName = p.getString("name_$host", null),
        ).also { it.autoBuffer = p.getBoolean("bufAuto", true) }
    }

    fun pcLabel(ctx: Context): String {
        val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val host = current?.stats?.currentHost?.ifEmpty { null } ?: p.getString("ip", "")!!
        return p.getString("name_$host", null) ?: host.ifEmpty { "niciun PC" }
    }
}
