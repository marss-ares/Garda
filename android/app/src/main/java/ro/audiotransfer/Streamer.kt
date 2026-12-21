package ro.audiotransfer

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Config(
    val host: String,
    val speaker: Boolean,
    val mic: Boolean,
    val micCodec: Int,
    val micBitrateKbps: Int,
    val micFrameTenthMs: Int,
    bufferMs: Int,
    val name: String,
    /** Numele PC-ului (din „Caută”), ca să-l regăsim dacă i se schimbă IP-ul. */
    val pcName: String? = null,
) {
    /** Se poate schimba din mers. */
    @Volatile var bufferMs: Int = bufferMs
    /** Buffer calculat automat după cât de stabil e Wi-Fi-ul. Se poate schimba din mers. */
    @Volatile var autoBuffer: Boolean = false
}

class Stats {
    @Volatile var rttMs = -1f
    @Volatile var rxPackets = 0L
    @Volatile var lost = 0L
    @Volatile var bufferedMs = 0f
    @Volatile var underruns = 0
    @Volatile var restarts = 0
    /** Buffer-ul țintă folosit acum (automat sau manual), ms. */
    @Volatile var targetMs = 0
    @Volatile var dropped = 0L
    @Volatile var micPackets = 0L
    @Volatile var rxFormat = ""
    @Volatile var error: String? = null
    @Volatile var lastRx = 0L
    /** Ultimul răspuns de la PC (PONG), ms. 0 = niciodată. */
    @Volatile var lastPong = 0L
    @Volatile var searching = false
    /** Setat când PC-ul a fost regăsit la alt IP; UI-ul îl salvează. */
    @Volatile var movedTo: String? = null
    @Volatile var currentHost = ""
    val startedAt = System.currentTimeMillis()
}

/**
 * Tot ce ține de rețea și audio. Trei fire:
 *  - hello: anunță PC-ul că suntem aici (la 500 ms) + ping pentru măsurarea întârzierii
 *  - rx: primește sunetul PC-ului, îl decodează și îl redă
 *  - mic: înregistrează microfonul și îl trimite
 */
class Streamer(val cfg: Config, private val ctx: android.content.Context) {
    /** Setat când se conectează/deconectează căști, Bluetooth etc. -> refacem AudioTrack pe noua ieșire. */
    @Volatile private var routeChanged = false
    private val deviceCallback = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>?) { routeChanged = true }
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>?) { routeChanged = true }
    }

    val stats = Stats()
    @Volatile private var running = false
    private lateinit var sock: DatagramSocket
    @Volatile private lateinit var server: InetSocketAddress
    private val threads = mutableListOf<Thread>()

    fun start() {
        running = true
        threads += Thread({ runCatching { setup() }.onFailure { fail(it) }.onSuccess { helloLoop() } }, "hello")
        threads[0].start()
    }

    private fun setup() {
        stats.currentHost = cfg.host
        server = InetSocketAddress(InetAddress.getByName(cfg.host), Protocol.PORT)
        sock = DatagramSocket()
        sock.trafficClass = 0xB8 // DSCP EF: "voce", prioritate în WMM pe Wi-Fi
        sock.soTimeout = 300
        sock.receiveBufferSize = 64 * 1024
        if (cfg.speaker) Thread({ guard { rxLoop() } }, "rx").also { threads += it; it.start() }
        if (cfg.mic) Thread({ guard { micLoop() } }, "mic").also { threads += it; it.start() }
        // fără sunet PC tot avem nevoie de recepție pentru PONG
        if (!cfg.speaker) Thread({ guard { rxLoop() } }, "rx").also { threads += it; it.start() }
    }

    private fun guard(f: () -> Unit) = runCatching(f).onFailure { fail(it) }

    private fun fail(t: Throwable) {
        if (running) stats.error = t.message ?: t.toString()
    }

    fun stop() {
        if (!running) return
        running = false
        Thread {
            runCatching { send(Protocol.header(Protocol.T_BYE)) }
            threads.forEach { it.join(1000) }
            runCatching { sock.close() }
        }.start()
    }

    private fun send(b: ByteArray, len: Int = b.size) {
        sock.send(DatagramPacket(b, len, server))
    }

    private fun helloLoop() {
        val flags = (if (cfg.speaker) Protocol.F_WANT_SPEAKER else 0) or (if (cfg.mic) Protocol.F_SEND_MIC else 0)
        val hello = Protocol.header(Protocol.T_HELLO) + byteArrayOf(flags.toByte()) + cfg.name.toByteArray()
        val ping = ByteArray(12)
        var n = 0
        val started = System.currentTimeMillis()
        var lastSearch = 0L
        while (running) {
            // PC-ul nu răspunde (ex. i s-a schimbat IP-ul după restart)? Îl căutăm în rețea.
            val now = System.currentTimeMillis()
            val silentSince = maxOf(stats.lastPong, started)
            if (now - silentSince > 3000 && now - lastSearch > 8000) {
                lastSearch = now
                stats.searching = true
                val found = runCatching { discover() }.getOrDefault(emptyList())
                stats.searching = false
                val pick = found.firstOrNull { cfg.pcName != null && it.second == cfg.pcName }
                    ?: found.singleOrNull()
                if (pick != null && pick.first != stats.currentHost && running) {
                    server = InetSocketAddress(InetAddress.getByName(pick.first), Protocol.PORT)
                    stats.currentHost = pick.first
                    stats.movedTo = pick.first
                    stats.rttMs = -1f
                }
            }
            runCatching {
                send(hello)
                if (n % 2 == 0) {
                    ByteBuffer.wrap(ping).put(Protocol.header(Protocol.T_PING)).putLong(System.nanoTime())
                    send(ping)
                }
            }.onFailure { fail(it) }
            n++
            Thread.sleep(500)
        }
    }

    // ---------------- sunet PC -> telefon ----------------

    private fun rxLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val buf = ByteArray(65536)
        val pkt = DatagramPacket(buf, buf.size)
        var pcm = ShortArray(5760 * 2)
        var track: AudioTrack? = null
        var trackCh = 0
        var trackBuf = 0
        var written = 0L
        var playing = false
        var lastSeq = -1L
        val decoders = arrayOfNulls<OpusDecoder>(3)
        var dropping = false
        val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        am.registerAudioDeviceCallback(deviceCallback, android.os.Handler(android.os.Looper.getMainLooper()))
        routeChanged = false
        val auto = AutoBuffer()
        var lastHead = -1L
        var headMovedAt = System.currentTimeMillis()
        val le = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)

        fun queuedFrames(t: AudioTrack) = written - (t.playbackHeadPosition.toLong() and 0xffffffffL)

        try {
            while (running) {
                try {
                    sock.receive(pkt)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val len = pkt.length
                when (Protocol.type(buf, len)) {
                    Protocol.T_PONG.toInt() -> if (len >= 12) {
                        val t = ByteBuffer.wrap(buf, 4, 8).long
                        stats.rttMs = (System.nanoTime() - t) / 1e6f
                        stats.lastPong = System.currentTimeMillis()
                        stats.error = null
                    }
                    Protocol.T_AUDIO.toInt() -> {
                        if (len < Protocol.AUDIO_HEADER_LEN || !cfg.speaker) continue
                        val bb = ByteBuffer.wrap(buf)
                        val seq = bb.getInt(4).toLong() and 0xffffffffL
                        val codec = buf[8].toInt()
                        val ch = buf[9].toInt()
                        val fs = bb.getShort(10).toInt() and 0xffff
                        if (ch !in 1..2 || fs == 0 || fs > 5760) continue
                        stats.rxPackets++
                        stats.lastRx = System.currentTimeMillis()

                        var lostNow = 0L
                        if (lastSeq >= 0) {
                            val d = (seq - lastSeq) and 0xffffffffL
                            if (d > 0x7fffffffL && ((lastSeq - seq) and 0xffffffffL) > 500) {
                                // PC-ul a repornit programul și numără iar de la 0: o luăm de la capăt
                                lastSeq = -1
                                auto.reset()
                            }
                        }
                        if (lastSeq >= 0) {
                            val d = (seq - lastSeq) and 0xffffffffL
                            if (d == 0L || d > 0x7fffffffL) continue // duplicat / întârziat
                            lostNow = d - 1
                            stats.lost += lostNow
                        }
                        lastSeq = seq

                        // (re)creăm AudioTrack dacă s-a schimbat formatul sau buffer-ul
                        val frameMs = fs * 1000.0 / Protocol.SAMPLE_RATE
                        auto.onPacket(System.nanoTime(), seq, frameMs)
                        val target = if (cfg.autoBuffer) Math.round(auto.targetMs).toInt() else cfg.bufferMs
                        stats.targetMs = target
                        // în modul automat capacitatea e fixă (nu adaugă întârziere, noi controlăm cât e în coadă)
                        val wantBuf = if (cfg.autoBuffer) 700 else maxOf(target * 2 + 40, 80)
                        if (routeChanged && track != null) {
                            // căști / Bluetooth conectate sau scoase: AudioTrack nou, pe ieșirea curentă
                            routeChanged = false
                            track?.release(); track = null
                            stats.restarts++
                        }
                        if (track == null || trackCh != ch || trackBuf != wantBuf) {
                            track?.release()
                            routeChanged = false
                            track = makeTrack(ch, wantBuf)
                            trackCh = ch
                            trackBuf = wantBuf
                            written = 0
                            playing = false
                            stats.rxFormat = (if (codec == Protocol.CODEC_OPUS) "Opus" else "PCM") +
                                " ${if (ch == 2) "stereo" else "mono"}, pachet ${fs * 1000f / Protocol.SAMPLE_RATE} ms"
                        }
                        val t = track!!

                        // decodare
                        var samples = 0 // per canal
                        val payloadLen = len - Protocol.AUDIO_HEADER_LEN
                        if (pcm.size < fs * ch * 4) pcm = ShortArray(fs * ch * 4)
                        if (codec == Protocol.CODEC_OPUS) {
                            val dec = decoders[ch] ?: OpusDecoder(Protocol.SAMPLE_RATE, ch).also { decoders[ch] = it }
                            // ascundem până la 3 pachete pierdute (PLC)
                            for (i in 0 until minOf(lostNow, 3L).toInt()) {
                                samples += dec.decode(null, 0, 0, pcm, samples * ch, fs, false)
                            }
                            samples += dec.decode(buf, Protocol.AUDIO_HEADER_LEN, payloadLen, pcm, samples * ch, fs, false)
                        } else if (codec == Protocol.CODEC_PCM16) {
                            val n = payloadLen / 2
                            for (i in 0 until n) pcm[i] = le.getShort(Protocol.AUDIO_HEADER_LEN + i * 2)
                            samples = n / ch
                        } else continue

                        // control al întârzierii
                        val targetFrames = target * Protocol.SAMPLE_RATE / 1000L
                        val queued = queuedFrames(t)
                        if (playing && queued <= 0) {
                            // buffer gol: pauză și umplem din nou până la țintă
                            t.pause()
                            playing = false
                            stats.underruns++
                            auto.onUnderrun()
                            written = (t.playbackHeadPosition.toLong() and 0xffffffffL)
                        }
                        if (queued > targetFrames + maxOf(targetFrames, 960L)) dropping = true
                        else if (queued <= targetFrames) dropping = false
                        if (dropping) {
                            stats.dropped++
                        } else {
                            val w = t.write(pcm, 0, samples * ch, AudioTrack.WRITE_NON_BLOCKING)
                            if (w > 0) written += w / ch
                            else if (w < 0) {
                                // AudioTrack "mort" (ex. s-a schimbat ieșirea: căști, Bluetooth). Îl refacem.
                                t.release(); track = null; stats.restarts++
                                continue
                            }
                        }

                        // Paznic: dacă redarea a înghețat (sistemul a oprit fluxul), refacem AudioTrack-ul.
                        // Altfel buffer-ul rămâne plin, aruncăm tot și nu se mai aude nimic.
                        val now = System.currentTimeMillis()
                        val head = t.playbackHeadPosition.toLong() and 0xffffffffL
                        if (head != lastHead) {
                            lastHead = head
                            headMovedAt = now
                        } else if (playing && now - headMovedAt > 700) {
                            t.release(); track = null; stats.restarts++
                            lastHead = -1L; headMovedAt = now
                            continue
                        }
                        if (playing && t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
                        stats.bufferedMs = queuedFrames(t) * 1000f / Protocol.SAMPLE_RATE
                        if (!playing && queuedFrames(t) >= targetFrames) {
                            t.play()
                            playing = true
                        }
                    }
                }
            }
        } finally {
            track?.release()
            runCatching { am.unregisterAudioDeviceCallback(deviceCallback) }
        }
    }

    private fun makeTrack(ch: Int, bufMs: Int): AudioTrack {
        val mask = if (ch == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val min = AudioTrack.getMinBufferSize(Protocol.SAMPLE_RATE, mask, AudioFormat.ENCODING_PCM_16BIT)
        val bytes = maxOf(min, Protocol.SAMPLE_RATE / 1000 * bufMs * 2 * ch)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(Protocol.SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(mask)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(bytes)
            .build()
    }

    // ---------------- microfon telefon -> PC ----------------

    @SuppressLint("MissingPermission")
    private fun micLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val fs = Protocol.SAMPLE_RATE * cfg.micFrameTenthMs / 10000
        val min = AudioRecord.getMinBufferSize(Protocol.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, Protocol.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, fs * 2 * 4)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Nu pot deschide microfonul (permisiune?)")
        }
        val enc = if (cfg.micCodec == Protocol.CODEC_OPUS) {
            OpusEncoder(Protocol.SAMPLE_RATE, 1, OpusApplication.OPUS_APPLICATION_RESTRICTED_LOWDELAY).apply {
                setBitrate(cfg.micBitrateKbps * 1000)
                setUseVBR(false)
            }
        } else null
        val pcm = ShortArray(fs)
        val out = ByteArray(Protocol.AUDIO_HEADER_LEN + fs * 2 + 16)
        val le = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        var seq = 0
        rec.startRecording()
        try {
            while (running) {
                var got = 0
                while (got < fs && running) {
                    val r = rec.read(pcm, got, fs - got)
                    if (r < 0) throw IllegalStateException("eroare microfon: $r")
                    got += r
                }
                if (!running) break
                Protocol.writeAudioHeader(out, seq++, cfg.micCodec, 1, fs)
                val n = if (enc != null) {
                    enc.encode(pcm, 0, fs, out, Protocol.AUDIO_HEADER_LEN, out.size - Protocol.AUDIO_HEADER_LEN)
                } else {
                    for (i in 0 until fs) le.putShort(Protocol.AUDIO_HEADER_LEN + i * 2, pcm[i])
                    fs * 2
                }
                send(out, Protocol.AUDIO_HEADER_LEN + n)
                stats.micPackets++
            }
        } finally {
            rec.stop()
            rec.release()
        }
    }

    companion object {
        /** Caută PC-uri în rețea (broadcast). Blochează ~1.5 s. */
        fun discover(): List<Pair<String, String>> {
            val found = linkedMapOf<String, String>()
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 300
                val msg = Protocol.header(Protocol.T_DISCOVER)
                val buf = ByteArray(512)
                val end = System.currentTimeMillis() + 1500
                var nextSend = 0L
                while (System.currentTimeMillis() < end) {
                    if (System.currentTimeMillis() >= nextSend) {
                        runCatching {
                            s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), Protocol.PORT))
                        }
                        nextSend = System.currentTimeMillis() + 500
                    }
                    val p = DatagramPacket(buf, buf.size)
                    try {
                        s.receive(p)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    if (Protocol.type(buf, p.length) == Protocol.T_DISCOVER_REPLY.toInt()) {
                        val ip = p.address.hostAddress ?: continue
                        found[ip] = String(buf, 4, p.length - 4)
                    }
                }
            }
            return found.map { it.key to it.value }
        }
    }
}
