package com.example.drumpad

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Turns a picked audio file into mono 16-bit PCM at 44.1 kHz (what the drum engine plays).
 * .wav goes through [WavLoader]; MP3 / M4A / AAC / OGG / FLAC and anything else Android can decode
 * goes through MediaCodec.
 */
object SampleDecoder {
    private const val OUT_RATE = DrumSynth.SAMPLE_RATE

    fun decode(b: ByteArray): ShortArray {
        val isWav = b.size >= 12 &&
            String(b, 0, 4, Charsets.ISO_8859_1) in setOf("RIFF", "RF64", "BW64") &&
            String(b, 8, 4, Charsets.ISO_8859_1) == "WAVE"
        if (isWav) return WavLoader.decode(b)
        return decodeCompressed(b)
    }

    private class BytesSource(private val data: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val n = min(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }
        override fun getSize(): Long = data.size.toLong()
        override fun close() {}
    }

    private fun decodeCompressed(b: ByteArray): ShortArray {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try { ex.setDataSource(BytesSource(b)) }
            catch (e: Exception) { throw IllegalArgumentException("That file isn't a sound this phone can read") }

            val idx = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("That file has no audio")
            ex.selectTrack(idx)
            val inFmt = ex.getTrackFormat(idx)
            val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
            var rate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inFmt, null, null, 0)
            codec.start()

            val maxFrames = WavLoader.MAX_SECONDS * 48000 // generous cap before resampling
            var mono = FloatArray(OUT_RATE * 2)
            var frames = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var guard = 0

            while (!outputDone && frames < maxFrames) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    oi >= 0 -> {
                        val out = codec.getOutputBuffer(oi)!!
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        val shorts = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val ch = max(1, channels)
                        val n = shorts.remaining() / ch
                        if (frames + n > mono.size) mono = mono.copyOf(max(mono.size * 2, frames + n))
                        for (f in 0 until n) {
                            var sum = 0f
                            for (c in 0 until ch) sum += shorts.get() / 32768f
                            mono[frames++] = sum / ch
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    else -> if (inputDone && ++guard > 500) outputDone = true
                }
            }
            if (frames == 0) throw IllegalArgumentException("The file is empty")

            val keep = min(frames, WavLoader.MAX_SECONDS * rate)
            val n = max(1, (keep.toLong() * OUT_RATE / rate).toInt())
            val res = FloatArray(n) { i ->
                if (rate == OUT_RATE) mono[min(i, keep - 1)] else {
                    val p = i.toDouble() * rate / OUT_RATE
                    val i0 = min(p.toInt(), keep - 1)
                    val i1 = min(i0 + 1, keep - 1)
                    mono[i0] + (mono[i1] - mono[i0]) * (p - i0).toFloat()
                }
            }
            return ShortArray(n) { (res[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
        } finally {
            try { codec?.stop() } catch (e: Exception) { }
            try { codec?.release() } catch (e: Exception) { }
            ex.release()
        }
    }
}
