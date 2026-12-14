package com.example.drumpad

import kotlin.math.max
import kotlin.math.min

/**
 * Decodes a .wav file (PCM 8/16/24/32-bit or 32/64-bit float, any channel count, any sample rate)
 * into mono 16-bit PCM at 44.1 kHz, which is what the drum engine plays.
 */
object WavLoader {
    const val MAX_SECONDS = 8
    private const val OUT_RATE = DrumSynth.SAMPLE_RATE

    fun decode(b: ByteArray): ShortArray {
        require(b.size >= 44 && tag(b, 8) == "WAVE" && tag(b, 0) in setOf("RIFF", "RF64", "BW64")) {
            "That is not a WAV file"
        }

        var fmtTag = 0
        var channels = 0
        var rate = 0
        var bits = 0
        var dataOff = -1
        var dataLen = 0

        fun readFmt(body: Int, len: Long) {
            fmtTag = le16(b, body)
            channels = le16(b, body + 2)
            rate = le32(b, body + 4)
            bits = le16(b, body + 14)
            if (fmtTag == 0xFFFE && len >= 26 && body + 26 <= b.size) fmtTag = le16(b, body + 24)
        }

        fun readData(body: Int, len: Long) {
            val remaining = (b.size - body).toLong()
            // len 0 or 0xFFFFFFFF = writer never filled in the size (streamed / live-recorded files)
            dataOff = body
            dataLen = (if (len == 0L || len > remaining) remaining else len).toInt()
        }

        // Walk the chunks. Unlike a strict reader this keeps going after "data" (some files put
        // "fmt " after it) and tolerates writers that forget the pad byte after odd-sized chunks.
        var pos = 12L
        while (pos + 8 <= b.size) {
            val id = tag(b, pos.toInt())
            val len = le32(b, pos.toInt() + 4).toLong() and 0xFFFFFFFFL // chunk size sits right after the 4-byte id
            val body = (pos + 8).toInt()
            if (id == "fmt " && channels == 0 && body + 16 <= b.size) readFmt(body, len)
            else if (id == "data" && dataOff < 0) readData(body, len)
            if (channels > 0 && dataOff >= 0) break

            val unpadded = body + len
            val padded = unpadded + (len and 1L)
            pos = if (padded != unpadded && !looksLikeChunk(b, padded) && looksLikeChunk(b, unpadded)) unpadded else padded
        }

        // Last resort for badly written headers: look for the markers directly.
        if (channels == 0) {
            val i = indexOf(b, "fmt ", 12)
            if (i >= 0 && i + 24 <= b.size) readFmt(i + 8, le32(b, i + 4).toLong() and 0xFFFFFFFFL)
        }
        if (dataOff < 0) {
            val i = indexOf(b, "data", 12)
            if (i >= 0 && i + 8 <= b.size) readData(i + 8, le32(b, i + 4).toLong() and 0xFFFFFFFFL)
        }

        require(channels > 0 && rate > 0) { "This WAV has no readable format header" }
        require(dataOff >= 0) { "This WAV has no audio data" }
        val supported = (fmtTag == 1 && bits in intArrayOf(8, 16, 24, 32)) ||
            (fmtTag == 3 && bits in intArrayOf(32, 64))
        require(supported) { "Unsupported WAV format. Use a normal PCM or float .wav (not MP3 / ADPCM)." }

        val bytesPer = bits / 8
        val frameSize = bytesPer * channels
        var frames = dataLen / frameSize
        require(frames > 0) { "The WAV file is empty" }
        frames = min(frames, MAX_SECONDS * rate)

        // Mix down to mono.
        val mono = FloatArray(frames)
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) sum += sample(b, dataOff + f * frameSize + c * bytesPer, fmtTag, bits)
            mono[f] = sum / channels
        }

        // Resample to 44.1 kHz (linear interpolation).
        val out: FloatArray = if (rate == OUT_RATE) mono else {
            val n = max(1, (frames.toLong() * OUT_RATE / rate).toInt())
            FloatArray(n) { i ->
                val p = i.toDouble() * rate / OUT_RATE
                val i0 = min(p.toInt(), frames - 1)
                val i1 = min(i0 + 1, frames - 1)
                val fr = (p - i0).toFloat()
                mono[i0] + (mono[i1] - mono[i0]) * fr
            }
        }

        return ShortArray(out.size) { (out[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
    }

    private fun sample(b: ByteArray, o: Int, fmtTag: Int, bits: Int): Float = when {
        fmtTag == 3 && bits == 32 -> java.lang.Float.intBitsToFloat(le32(b, o))
        fmtTag == 3 -> java.lang.Double.longBitsToDouble(le32(b, o).toLong() and 0xFFFFFFFFL or (le32(b, o + 4).toLong() shl 32)).toFloat()
        bits == 8 -> ((b[o].toInt() and 0xFF) - 128) / 128f
        bits == 16 -> ((b[o + 1].toInt() shl 8) or (b[o].toInt() and 0xFF)) / 32768f
        bits == 24 -> ((b[o + 2].toInt() shl 16) or ((b[o + 1].toInt() and 0xFF) shl 8) or (b[o].toInt() and 0xFF)) / 8388608f
        else -> le32(b, o) / 2147483648f
    }

    private fun tag(b: ByteArray, o: Int) = String(b, o, 4, Charsets.ISO_8859_1)

    /** True if 4 printable ASCII bytes (and a size field) follow at [o], i.e. a chunk header plausibly starts there. */
    private fun looksLikeChunk(b: ByteArray, o: Long): Boolean {
        if (o < 0 || o + 8 > b.size) return false
        for (i in 0 until 4) {
            val c = b[(o + i).toInt()].toInt()
            if (c < 0x20 || c > 0x7E) return false
        }
        return true
    }

    private fun indexOf(b: ByteArray, marker: String, from: Int): Int {
        val m = marker.toByteArray(Charsets.ISO_8859_1)
        var i = from
        while (i + m.size <= b.size) {
            var ok = true
            for (j in m.indices) if (b[i + j] != m[j]) { ok = false; break }
            if (ok) return i
            i++
        }
        return -1
    }
    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun le32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
}
