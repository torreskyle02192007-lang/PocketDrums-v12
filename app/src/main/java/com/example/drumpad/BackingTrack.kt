package com.example.drumpad

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Process
import android.os.SystemClock
import java.io.File
import kotlin.math.max

/**
 * Streams an MP3 (or any audio file Android can decode: AAC, OGG, FLAC, WAV...) through
 * MediaCodec into a low-latency AudioTrack. Nothing is decoded up front, so a 6 minute song
 * starts quickly and uses almost no memory.
 *
 * [start] reports the exact SystemClock.elapsedRealtime() at which the first audio frame was
 * handed to the output, so the drum recorder / player can use it as time zero.
 */
class BackingTrack {

    @Volatile var volume: Float = 0.8f
        set(v) { field = v.coerceIn(0f, 1f); session?.applyVolume() }

    /** Estimated delay between writing audio and hearing it (large on Bluetooth). 0 if unknown. */
    @Volatile var latencyMs: Int = 0
        private set

    private var session: Session? = null

    val isPlaying: Boolean get() = session?.alive == true

    /**
     * @param onStarted elapsedRealtime of the moment playback began, or -1 if it failed
     * @param onEnded   called once when the song ends, is stopped, or fails (any thread)
     */
    fun start(file: File, startMs: Long = 0L, onStarted: (Long) -> Unit, onEnded: () -> Unit) {
        stop()
        session = Session(file, startMs, onStarted, onEnded).also { it.start() }
    }

    fun stop() {
        session?.halt()
        session = null
    }

    private inner class Session(
        val file: File,
        val startMs: Long,
        val onStarted: (Long) -> Unit,
        val onEnded: () -> Unit
    ) : Thread("backing-track") {

        @Volatile var alive = true
        @Volatile private var track: AudioTrack? = null

        /** Silences queued audio at once, so seeking never overlaps the old position. */
        fun halt() {
            alive = false
            try { track?.pause(); track?.flush() } catch (e: Exception) { }
        }

        fun applyVolume() {
            try { track?.setVolume(volume) } catch (e: Exception) { }
        }

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            var started = false
            try {
                extractor.setDataSource(file.path)
                var idx = -1
                var fmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { idx = i; fmt = f; break }
                }
                if (idx < 0 || fmt == null) return
                extractor.selectTrack(idx)
                val startUs = startMs * 1000
                if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
                codec.configure(fmt, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var framesWritten = 0L
                var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var scratch = ByteArray(0)

                while (alive && !outputDone) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = extractor.readSampleData(buf, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val o = codec.dequeueOutputBuffer(info, 5_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        o >= 0 -> {
                            // After a seek, drop the audio that comes before the requested time.
                            val early = (startUs - info.presentationTimeUs).coerceAtLeast(0L)
                            val skip = (early * sr / 1_000_000 * 2 * ch).coerceAtMost(info.size.toLong()).toInt()
                            val size = info.size - skip
                            if (size > 0) {
                                if (track == null) track = buildTrack(sr, ch)
                                val t = track ?: return
                                val out = codec.getOutputBuffer(o)!!
                                if (scratch.size < size) scratch = ByteArray(size)
                                out.position(info.offset + skip)
                                out.get(scratch, 0, size)
                                var off = 0
                                while (off < size && alive) {
                                    val w = t.write(scratch, off, size - off) // blocks when the buffer is full
                                    if (w < 0) return
                                    off += w
                                    // Not playing yet: stop filling once ~120 ms is queued, then go.
                                    if (!started && (framesWritten + off / (2 * ch)) >= sr / 8) {
                                        t.setVolume(volume)
                                        t.play()
                                        started = true
                                        latencyMs = estimateLatencyMs(t)
                                        onStarted(SystemClock.elapsedRealtime())
                                    }
                                }
                                framesWritten += size / (2 * ch)
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }

                // Short songs may end before the pre-roll threshold was reached.
                val t = track
                if (t != null && alive) {
                    if (!started) {
                        t.setVolume(volume); t.play(); started = true
                        latencyMs = estimateLatencyMs(t)
                        onStarted(SystemClock.elapsedRealtime())
                    }
                    // Let what is queued finish playing.
                    val deadline = SystemClock.elapsedRealtime() + 5_000 + latencyMs
                    while (alive && t.playbackHeadPosition < framesWritten && SystemClock.elapsedRealtime() < deadline) {
                        sleep(20)
                    }
                }
            } catch (e: Exception) {
                // unreadable file / audio system went away
            } finally {
                alive = false
                if (!started) onStarted(-1L)
                try { track?.stop() } catch (e: Exception) { }
                try { track?.release() } catch (e: Exception) { }
                try { codec?.stop() } catch (e: Exception) { }
                try { codec?.release() } catch (e: Exception) { }
                try { extractor.release() } catch (e: Exception) { }
                onEnded()
            }
        }

        private fun buildTrack(sr: Int, ch: Int): AudioTrack? = try {
            val mask = if (ch >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val minBuf = AudioTrack.getMinBufferSize(sr, mask, AudioFormat.ENCODING_PCM_16BIT)
            // ~250 ms: small enough that Stop is quick, big enough that the decoder never starves it.
            val want = sr / 4 * 2 * ch
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(mask)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuf * 2, want))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE) // power saving is fine for a song
                .build()
        } catch (e: Exception) { null }
    }

    private companion object {
        /**
         * Downstream latency (mixer + Bluetooth) via the framework's own number. AudioTrack.getLatency()
         * is hidden API, so this is best effort; the manual offset slider covers devices where it fails.
         * Our own buffer is subtracted because it delays the song, not the drums.
         */
        fun estimateLatencyMs(t: AudioTrack): Int = try {
            val m = AudioTrack::class.java.getMethod("getLatency")
            val total = (m.invoke(t) as Int)
            val bufMs = t.bufferSizeInFrames * 1000 / t.sampleRate
            (total - bufMs).coerceIn(0, 800)
        } catch (e: Throwable) { 0 }
    }
}
