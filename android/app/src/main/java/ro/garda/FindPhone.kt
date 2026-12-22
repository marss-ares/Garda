package ro.garda

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** „Găsește-mi telefonul”: cerut de pe PC, telefonul sună tare (și pe silențios) și vibrează. */
object FindPhone {
    private var player: MediaPlayer? = null
    private var oldVol = -1
    private const val NOTIF = 77

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (player != null) return
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        oldVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(app, uri); isLooping = true; prepare(); start()
            }
        }.getOrNull()
        val vib = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        runCatching { vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)) }
        // notificare cu ecran complet (merge și cu telefonul blocat) + încercare directă
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("find", "Find my phone", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(app, 70, Intent(app, FindPhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = android.app.Notification.Builder(app, "find")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Your PC is looking for this phone")
            .setContentText("Tap to stop the sound")
            .setCategory(android.app.Notification.CATEGORY_ALARM)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        nm.notify(NOTIF, n)
        runCatching { app.startActivity(Intent(app, FindPhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun stop(ctx: Context) {
        val app = ctx.applicationContext
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        (app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel()
        if (oldVol >= 0) runCatching {
            (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0)
        }
        oldVol = -1
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF)
    }
}

/** Ecran mare, cu un buton: „Found it”. Apare și peste ecranul de blocare. */
class FindPhoneActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Accent.c(this@FindPhoneActivity))
        }
        col.addView(TextView(this).apply { text = "Here I am!"; textSize = 40f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
        col.addView(TextView(this).apply {
            text = "Your PC asked this phone to ring"; textSize = 16f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER
            setPadding(0, (8 * d).toInt(), 0, (40 * d).toInt())
        })
        col.addView(TextView(this).apply {
            text = "Found it"; textSize = 22f; setTextColor(Color.BLACK); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 40 * d }
            setOnClickListener { FindPhone.stop(this@FindPhoneActivity); finish() }
        }, LinearLayout.LayoutParams((220 * d).toInt(), (80 * d).toInt()))
        setContentView(col)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { FindPhone.stop(this); super.onBackPressed() }
}
