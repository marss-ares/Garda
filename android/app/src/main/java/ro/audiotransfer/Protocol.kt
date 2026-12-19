package ro.audiotransfer

import java.nio.ByteBuffer

/** Protocolul UDP. Trebuie să fie identic cu linux/src/protocol.rs (vezi PROTOCOL.md). */
object Protocol {
    const val PORT = 51515
    const val SAMPLE_RATE = 48000
    const val VERSION: Byte = 1

    const val T_AUDIO: Byte = 1
    const val T_HELLO: Byte = 2
    const val T_DISCOVER: Byte = 3
    const val T_DISCOVER_REPLY: Byte = 4
    const val T_BYE: Byte = 5
    const val T_PING: Byte = 6
    const val T_PONG: Byte = 7

    const val CODEC_PCM16 = 0
    const val CODEC_OPUS = 1

    const val F_WANT_SPEAKER = 1
    const val F_SEND_MIC = 2

    const val AUDIO_HEADER_LEN = 12

    fun header(t: Byte) = byteArrayOf('A'.code.toByte(), 'T'.code.toByte(), VERSION, t)

    /** Tipul pachetului sau -1 dacă nu e al nostru. */
    fun type(b: ByteArray, len: Int): Int =
        if (len >= 4 && b[0] == 'A'.code.toByte() && b[1] == 'T'.code.toByte() && b[2] == VERSION) b[3].toInt() else -1

    fun writeAudioHeader(out: ByteArray, seq: Int, codec: Int, channels: Int, frameSamples: Int) {
        val bb = ByteBuffer.wrap(out) // big-endian implicit
        bb.put(header(T_AUDIO))
        bb.putInt(seq)
        bb.put(codec.toByte())
        bb.put(channels.toByte())
        bb.putShort(frameSamples.toShort())
    }
}
