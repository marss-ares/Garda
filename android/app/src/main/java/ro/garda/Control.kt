package ro.garda

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Canalul de control pe TCP: tastatură și clipboard. TCP ca să nu se piardă nicio literă.
 * Cadru: [u32 lungime = 1 + payload][tip u8][payload]. Vezi PROTOCOL.md.
 */
class Control(private val ctx: Context, private val hostProvider: () -> String, private val name: String) {
    companion object {
        const val C_HELLO = 0x01
        const val C_PING = 0x02
        const val C_PONG = 0x03
        const val C_TEXT = 0x10
        const val C_KEY = 0x11
        const val C_CLIP_SET = 0x20
        const val C_CLIP_GET = 0x21
        const val C_CLIP_IMAGE = 0x22
        const val C_LOCK_PC = 0x30   // telefon -> PC: blochează ecranul PC-ului
        const val C_RING = 0x31      // PC -> telefon: „găsește-mi telefonul”

        // coduri speciale (trebuie să fie identice cu linux/src/input.rs)
        const val K_BACKSPACE = 1
        const val K_ENTER = 2
        const val K_TAB = 3
        const val K_ESC = 4
        const val K_LEFT = 5
        const val K_RIGHT = 6
        const val K_UP = 7
        const val K_DOWN = 8
        const val K_DELETE = 9
        const val K_HOME = 10
        const val K_END = 11
        const val K_PGUP = 12
        const val K_PGDN = 13
        const val K_F1 = 20
        const val K_VOL_UP = 40
        const val K_VOL_DOWN = 41
        const val K_MUTE = 42
        const val K_PLAY_PAUSE = 43
        const val K_NEXT = 44
        const val K_PREV = 45

        const val MOD_CTRL = 1
        const val MOD_SHIFT = 2
        const val MOD_ALT = 4
        const val MOD_SUPER = 8
    }

    @Volatile var connected = false
        private set
    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val main = Handler(Looper.getMainLooper())
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread({ loop() }, "control").also { it.start() }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        thread?.interrupt()
    }

    private fun frame(t: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val len = payload.size + 1
        val b = ByteArray(4 + len)
        b[0] = (len ushr 24).toByte(); b[1] = (len ushr 16).toByte(); b[2] = (len ushr 8).toByte(); b[3] = len.toByte()
        b[4] = t.toByte()
        System.arraycopy(payload, 0, b, 5, payload.size)
        return b
    }

    // ---- API folosit de tastatură / clipboard / widget
    fun text(s: String) { if (s.isNotEmpty()) queue.offer(frame(C_TEXT, s.toByteArray())) }
    fun key(code: Int, mods: Int = 0) = queue.offer(frame(C_KEY, byteArrayOf(mods.toByte(), code.toByte())))
    fun combo(mods: Int, ch: Char) = queue.offer(frame(C_KEY, byteArrayOf(mods.toByte(), 0) + ch.toString().toByteArray()))
    fun sendClipboard(s: String) = queue.offer(frame(C_CLIP_SET, s.toByteArray()))
    fun lockPc() = queue.offer(frame(C_LOCK_PC))
    fun requestClipboard() = queue.offer(frame(C_CLIP_GET))
    fun sendImage(mime: String, data: ByteArray) {
        val m = mime.toByteArray()
        queue.offer(frame(C_CLIP_IMAGE, byteArrayOf(m.size.toByte()) + m + data))
    }

    private fun loop() {
        while (running) {
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(hostProvider(), Protocol.PORT), 2000)
                socket = s
                val out = s.getOutputStream()
                out.write(frame(C_HELLO, name.toByteArray()))
                connected = true
                Engine.changed(ctx)
                val reader = Thread({ readLoop(s) }, "control-rx").also { it.start() }
                writeLoop(out)
                reader.interrupt()
            } catch (_: InterruptedException) {
                break
            } catch (_: Exception) {
            } finally {
                runCatching { socket?.close() }
                if (connected) {
                    connected = false
                    Engine.changed(ctx)
                }
            }
            if (running) runCatching { Thread.sleep(1500) }
        }
    }

    private fun writeLoop(out: OutputStream) {
        var lastPing = 0L
        while (running) {
            val f = queue.poll(1, TimeUnit.SECONDS)
            if (f != null) {
                out.write(f)
                // trimitem tot ce s-a adunat dintr-o dată
                while (true) out.write(queue.poll() ?: break)
                out.flush()
            }
            val now = System.currentTimeMillis()
            if (now - lastPing > 3000) {
                lastPing = now
                out.write(frame(C_PING, ByteArray(8))) // ține conexiunea vie, detectează căderea
                out.flush()
            }
            if (socket?.isClosed != false) return
        }
    }

    private fun readLoop(s: Socket) {
        try {
            val inp = DataInputStream(s.getInputStream())
            while (running) {
                val len = inp.readInt()
                if (len <= 0 || len > 48 * 1024 * 1024) break
                val body = ByteArray(len)
                inp.readFully(body)
                when (body[0].toInt()) {
                    C_RING -> main.post { FindPhone.start(ctx) }
                    C_CLIP_IMAGE -> if (len > 2) {
                        val ml = body[1].toInt() and 0xff
                        if (len > 2 + ml) {
                            val mime = String(body, 2, ml)
                            val data = body.copyOfRange(2 + ml, len)
                            val msg = runCatching { ClipUtil.receiveImage(ctx, mime, data) }
                                .getOrElse { "Can't receive the image: ${it.message}" }
                            main.post { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
                        }
                    }
                    C_CLIP_SET -> {
                        val text = String(body, 1, len - 1)
                        if (text.isEmpty()) {
                            main.post { Toast.makeText(ctx, "The PC clipboard is empty", Toast.LENGTH_SHORT).show() }
                            continue
                        }
                        main.post {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("PC", text))
                            Toast.makeText(ctx, "Clipboard from PC: ${text.take(40)}${if (text.length > 40) "…" else ""}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        runCatching { s.close() }
    }
}
