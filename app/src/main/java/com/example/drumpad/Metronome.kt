package com.example.drumpad

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Click track. Runs on its own streaming AudioTrack and writes exactly the right number of
 * frames between clicks, so the tempo stays steady no matter what the UI is doing.
 *
 * [onBeat] is called from the audio thread with the beat number inside the bar (0 = first beat).
 */
class Metronome(private val onBeat: (Int) -> Unit) {

    @Volatile var bpm: Int = 100
    @Volatile var beats: Int = 4
    @Volatile var volume: Float = 0.8f

    private var session: Session? = null

    val isRunning: Boolean get() = session?.running == true

    fun start() {
        stop()
        session = Session().also { it.start() }
    }

    fun stop() {
        session?.running = false
        session = null
    }

    private inner class Session : Thread("metronome") {
        @Volatile var running = true

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val sr = DrumSynth.SAMPLE_RATE
            val minBuf = AudioTrack.getMinBufferSize(
                sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuf, 2048) * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
            } catch (e: Exception) {
                running = false
                return
            }

            val accent = makeClick(sr, 1800.0, 45)
            val normal = makeClick(sr, 1100.0, 40)
            val chunk = ShortArray(1024)
            try {
                track.play()
                var beat = 0
                var carry = 0.0
                while (running) {
                    // Exact (fractional) frames per beat; the remainder is carried to the next beat.
                    val total = sr * 60.0 / bpm.coerceIn(20, 300) + carry
                    val n = total.toInt()
                    carry = total - n

                    val perBar = beats.coerceIn(1, 16)
                    if (beat >= perBar) beat = 0
                    val click = if (beat == 0) accent else normal
                    val vol = volume
                    onBeat(beat)

                    // Written in small chunks so Stop reacts within a few milliseconds.
                    var pos = 0
                    while (pos < n && running) {
                        val len = min(chunk.size, n - pos)
                        for (i in 0 until len) {
                            val k = pos + i
                            chunk[i] = if (k < click.size) (click[k] * vol).toInt().toShort() else 0
                        }
                        track.write(chunk, 0, len)
                        pos += len
                    }
                    beat++
                }
            } catch (e: Exception) {
                // audio system went away; just stop
            } finally {
                try { track.stop() } catch (e: IllegalStateException) { }
                track.release()
            }
        }
    }

    private companion object {
        /** A short decaying sine "tick". */
        fun makeClick(sr: Int, freq: Double, ms: Int): ShortArray {
            val n = sr * ms / 1000
            return ShortArray(n) { i ->
                val t = i / sr.toDouble()
                val env = exp(-t * 110.0)
                val s = sin(2.0 * PI * freq * t) + 0.35 * sin(2.0 * PI * freq * 2.0 * t)
                (s * env * 0.75 * 32767.0 / 1.35).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }
}
