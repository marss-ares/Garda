package ro.garda

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Ecranul PC-ului pe telefon: video H.264 de la Garda de pe PC (TCP 51516), decodat de telefon
 * direct pe ecran; atingerile se trimit înapoi ca mouse. Sunetul PC-ului merge separat, prin Tandem.
 */
class ScreenActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var view: SurfaceView
    private lateinit var info: TextView
    private lateinit var box: FrameLayout
    @Volatile private var running = false
    private var sock: Socket? = null
    private var out: DataOutputStream? = null
    private var codec: MediaCodec? = null
    private var vw = 0; private var vh = 0
    private val d get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    companion object {
        const val PORT = 51516
        fun host(ctx: Context): String {
            val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            return Engine.current?.stats?.currentHost?.ifEmpty { null } ?: p.getString("ip", "")!!.trim()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = SurfaceView(this)
        view.holder.addCallback(this)
        view.setOnTouchListener { v, e -> touch(v, e); true }
        box.addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        info = TextView(this).apply {
            textSize = 15f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER
            text = "Connecting to the PC…\nOn the PC, choose the screen to share if asked."
        }
        box.addView(info, FrameLayout.LayoutParams(-1, -1))
        // butonul mic din colțul de jos: sunet, calitate, ieșire
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.lc_sliders_horizontal); imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10)); alpha = 0.55f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
            setOnClickListener { menu() }
        }, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(14), dp(14)) })
        setContentView(box)
    }

    private fun menu() {
        val p = getSharedPreferences("cfg", MODE_PRIVATE)
        val sound = Engine.current?.cfg?.speaker ?: p.getBoolean("speaker", true)
        val hq = p.getBoolean("screenHQ", false)
        Sheet(this).title("PC screen", host(this))
            .toggle(R.drawable.lc_volume_2, "PC sound", if (Engine.current != null) "Sound of the PC on the phone" else "Connect Tandem for sound", sound) {
                startService(Intent(this, AudioService::class.java).setAction(AudioService.ACTION_TOGGLE_SPEAKER))
            }
            .toggle(R.drawable.lc_monitor, "Sharp (1080p)", "Off = smooth 720p, less Wi-Fi", hq) {
                p.edit().putBoolean("screenHQ", it).apply(); restart()
            }
            .item(R.drawable.lc_x, "Close") { finish() }
            .show()
    }

    override fun surfaceCreated(h: SurfaceHolder) { start() }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) { stop() }

    private fun restart() { stop(); start() }

    private fun start() {
        if (running) return
        val host = host(this)
        if (host.isEmpty()) { info.text = "No PC yet: connect once in Tandem"; return }
        running = true
        val hq = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("screenHQ", false)
        val dm = resources.displayMetrics
        val long = maxOf(dm.widthPixels, dm.heightPixels); val short = minOf(dm.widthPixels, dm.heightPixels)
        val (mw, mh) = if (hq) minOf(long, 1920) to minOf(short, 1080) else minOf(long, 1280) to minOf(short, 720)
        thread(name = "screen") {
            try {
                val s = Socket().apply { tcpNoDelay = true; connect(InetSocketAddress(host, PORT), 4000) }
                sock = s
                val o = DataOutputStream(s.getOutputStream().buffered())
                out = o
                o.writeInt(mw); o.writeInt(mh); o.writeInt(60); o.writeInt(if (hq) 12000 else 6000); o.flush()
                val inp = DataInputStream(s.getInputStream().buffered(1 shl 16))
                val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, mw, mh).apply {
                    if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    setInteger(MediaFormat.KEY_PRIORITY, 0)
                }
                c.configure(fmt, view.holder.surface, null, 0)
                c.start()
                codec = c
                val bi = MediaCodec.BufferInfo()
                var first = true
                var buf = ByteArray(1 shl 18)
                while (running) {
                    val len = inp.readInt()
                    if (len <= 0 || len > 16 shl 20) break
                    if (buf.size < len) buf = ByteArray(len)
                    inp.readFully(buf, 0, len)
                    val ii = c.dequeueInputBuffer(20_000)
                    if (ii >= 0) {
                        c.getInputBuffer(ii)!!.apply { clear(); put(buf, 0, len) }
                        c.queueInputBuffer(ii, 0, len, System.nanoTime() / 1000, 0)
                    }
                    // afișăm tot ce e gata, imediat (fără așteptare = latență minimă)
                    while (true) {
                        val oi = c.dequeueOutputBuffer(bi, 0)
                        if (oi >= 0) c.releaseOutputBuffer(oi, true)
                        else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val f = c.outputFormat
                            val w = f.getInteger(MediaFormat.KEY_WIDTH); val h = f.getInteger(MediaFormat.KEY_HEIGHT)
                            runOnUiThread { fit(w, h) }
                        } else break
                    }
                    if (first) { first = false; runOnUiThread { info.visibility = View.GONE } }
                }
            } catch (e: Exception) {
                if (running) runOnUiThread {
                    info.visibility = View.VISIBLE
                    info.text = "Can't show the PC screen: ${e.message ?: e.javaClass.simpleName}\nUpdate Garda on the PC too (it must be the same version)."
                }
            } finally {
                runCatching { codec?.stop() }; runCatching { codec?.release() }; codec = null
                runCatching { sock?.close() }
            }
        }
    }

    /** Video-ul încape pe ecran păstrând proporția (benzi negre dacă e nevoie). */
    private fun fit(w: Int, h: Int) {
        vw = w; vh = h
        val bw = box.width.toFloat(); val bh = box.height.toFloat()
        if (bw <= 0 || w <= 0) return
        val sc = minOf(bw / w, bh / h)
        view.layoutParams = FrameLayout.LayoutParams((w * sc).toInt(), (h * sc).toInt(), Gravity.CENTER)
    }

    private fun touch(v: View, e: MotionEvent) {
        val o = out ?: return
        val action = when (e.actionMasked) { MotionEvent.ACTION_DOWN -> 0; MotionEvent.ACTION_MOVE -> 1; MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 2; else -> return }
        val x = (e.x / v.width).coerceIn(0f, 1f); val y = (e.y / v.height).coerceIn(0f, 1f)
        val b = ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).put(1).put(action.toByte()).putFloat(x).putFloat(y).array()
        thread { runCatching { synchronized(o) { o.write(b); o.flush() } } }
    }

    private fun stop() {
        running = false
        runCatching { sock?.close() }
    }

    override fun onDestroy() { stop(); super.onDestroy() }
}
