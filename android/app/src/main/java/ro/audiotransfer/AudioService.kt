package ro.audiotransfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Ține aplicația vie în fundal (ecran stins) cât timp transmitem. */
class AudioService : Service() {
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Engine.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CONNECT && Engine.current == null) {
            // pornit din widget
            val cfg = Engine.savedConfig(this)
            if (cfg != null) {
                // trebuie să intrăm în foreground imediat, apoi pornim conexiunea
                startForegroundCompat(cfg)
                Engine.start(this, cfg)
            }
        }
        val s = Engine.current
        if (s == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(s.cfg)

        // Wi-Fi în modul "low latency": fără economisire de energie care adaugă zeci de ms
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
        if (wifiLock == null) wifiLock = wm.createWifiLock(mode, "AudioTransfer:wifi").apply { acquire() }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock == null) wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioTransfer:cpu").apply { acquire() }
        // widget-ul arată ping-ul: îl actualizăm din când în când
        handler.removeCallbacks(widgetTick)
        handler.postDelayed(widgetTick, 2000)
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(cfg: Config) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Transmisie audio", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AudioService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val what = listOfNotNull(if (cfg.speaker) "sunet PC" else null, if (cfg.mic) "microfon" else null).joinToString(" + ")
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle("AudioTransfer conectat la ${cfg.host}")
            .setContentText(what)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Oprește", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            if (cfg.mic && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(1, n, type)
        } else {
            startForeground(1, n)
        }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val widgetTick = object : Runnable {
        override fun run() {
            if (Engine.current == null) return
            Engine.changed(this@AudioService)
            handler.postDelayed(this, 3000)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(widgetTick)
        wifiLock?.takeIf { it.isHeld }?.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "stream"
        const val ACTION_STOP = "ro.audiotransfer.STOP"
        const val ACTION_CONNECT = "ro.audiotransfer.CONNECT"
    }
}

