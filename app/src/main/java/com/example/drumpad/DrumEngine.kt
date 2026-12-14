package com.example.drumpad

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

private const val BLEND_LO = 0.40f // at or below this velocity: fully the soft layer
private const val BLEND_HI = 0.85f // at or above this velocity: fully the normal sound
private const val MAX_VOICES = 48  // sounds playing at the same time
private const val MAX_PER_PAD = 4  // overlapping hits of one pad before the oldest is faded out
private const val FADE_FRAMES = 96 // short fade so a choke or a cut-off voice never clicks

/**
 * Drum sound output through ONE low-latency AudioTrack fed by our own mixer.
 *
 * The old design gave every pad several static AudioTracks. Android only allows a handful of "fast"
 * (low-latency) tracks at once, so most pads ended up on the slow path and played late, and starting a
 * backing track made it worse. Now every hit just adds a voice to this mixer, and a single stream with a
 * tiny buffer (about 4 ms per block) plays them all, so every pad has the same, lowest possible delay.
 *
 * The mixer thread runs while the app is on screen ([sleep] / [wake] pause it in the background).
 */
class DrumEngine {

    /** One pad's sound at the output sample rate: the normal layer and the darker soft layer. */
    private class Sound(val normal: ShortArray, val soft: ShortArray)

    private class Voice(val pad: Int, val data: ShortArray, val vel: Float) {
        var pos = 0
        var fade = -1 // -1 = playing, otherwise frames left of the fade-out
    }

    private val sounds = ConcurrentHashMap<Int, Sound>()
    private val gains = ConcurrentHashMap<Int, Float>()
    private val cmds = ConcurrentLinkedQueue<() -> Unit>()
    private val prepare = Executors.newSingleThreadExecutor { r -> Thread(r, "drum-prepare") }

    /** When on, soft hits crossfade to the darker "soft" layer; when off they are just quieter. */
    @Volatile
    private var dynamicTimbre = true

    @Volatile
    private var master = 1f

    @Volatile private var reverb = 0f
    @Volatile private var delayMix = 0f

    @Volatile
    private var released = false

    @Volatile
    private var active = true
    private val lock = Object()

    private val rate: Int = try {
        AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it in 8000..192000 } ?: DrumSynth.SAMPLE_RATE
    } catch (e: Exception) {
        DrumSynth.SAMPLE_RATE
    }
    private val block = max(64, rate / 250) // about 4 ms per mixing block
    private val effectBuffer = FloatArray(rate / 3)
    private var effectPos = 0

    fun setEffects(reverbAmount: Float, delayAmount: Float) {
        reverb = reverbAmount.coerceIn(0f, 0.8f)
        delayMix = delayAmount.coerceIn(0f, 0.7f)
    }

    /** Measured delay between handing a frame to the output and hearing it (ms), 0 until known. */
    @Volatile
    var outputLatencyMs: Int = 0
        private set

    // audio thread only
    private val voices = ArrayList<Voice>(MAX_VOICES + 8)

    private val thread = Thread({ runMixer() }, "drum-mixer").apply { start() }

    fun setDynamicTimbre(on: Boolean) { dynamicTimbre = on }

    /** Live per-pad mixer volume (0..1). No re-render needed. */
    fun setGain(id: Int, g: Float) { gains[id] = g.coerceIn(0f, 1f) }

    /** Live master volume (0..1). */
    fun setMaster(m: Float) { master = m.coerceIn(0f, 1f) }

    /** Install (or replace) the sound for a pad. The soft layer is derived here, off the audio thread. */
    fun setSound(id: Int, pcm: ShortArray) {
        if (released) return
        try {
            prepare.execute {
                if (released) return@execute
                val soft = DrumSynth.softVariant(pcm)
                sounds[id] = Sound(resample(pcm), resample(soft))
            }
        } catch (e: Exception) {
            // engine already released
        }
    }

    /** [vel] 0..1 scales this one hit on top of the pad's mixer volume (touch strength). */
    fun trigger(id: Int, vel: Float = 1f) {
        val s = sounds[id] ?: return
        cmds.add {
            if (!dynamicTimbre) {
                addVoice(id, s.normal, vel)
            } else {
                // Hard hits use the normal sound, gentle hits the soft layer, in between both are mixed.
                val n = ((vel - BLEND_LO) / (BLEND_HI - BLEND_LO)).coerceIn(0f, 1f)
                when {
                    n >= 1f -> addVoice(id, s.normal, vel)
                    n <= 0f -> addVoice(id, s.soft, vel)
                    else -> {
                        addVoice(id, s.normal, vel * sqrt(n))
                        addVoice(id, s.soft, vel * sqrt(1f - n))
                    }
                }
            }
        }
    }

    /** Frees a pad's sound completely (used when a pad is deleted from the kit). */
    fun remove(id: Int) {
        sounds.remove(id)
        gains.remove(id)
        cmds.add { voices.removeAll { it.pad == id } }
    }

    /** Silence a pad right away (used for hi-hat choke). */
    fun stop(id: Int) {
        cmds.add { voices.forEach { if (it.pad == id && it.fade < 0) it.fade = FADE_FRAMES } }
    }

    /** Pause the output while the app is in the background. */
    fun sleep() {
        cmds.add { voices.clear() }
        active = false
    }

    /** Resume after [sleep]. */
    fun wake() {
        synchronized(lock) {
            active = true
            lock.notifyAll()
        }
    }

    /** Stops the mixer and frees the output. Safe to call twice. */
    fun release() {
        if (released) return
        released = true
        prepare.shutdown()
        synchronized(lock) { lock.notifyAll() }
    }

    // ------------------------------------------------------------------ audio thread

    private fun addVoice(pad: Int, data: ShortArray, vel: Float) {
        if (data.isEmpty() || vel <= 0f) return
        // too many overlapping hits of one pad: let the oldest one fade out
        var same = 0
        var oldest: Voice? = null
        for (v in voices) if (v.pad == pad && v.fade < 0) { same++; if (oldest == null) oldest = v }
        if (same >= MAX_PER_PAD) oldest?.fade = FADE_FRAMES
        if (voices.size >= MAX_VOICES) {
            val v = voices.firstOrNull { it.fade < 0 }
            if (v != null) v.fade = FADE_FRAMES
            if (voices.size >= MAX_VOICES + 8) voices.removeAt(0)
        }
        voices.add(Voice(pad, data, vel))
    }

    private fun runMixer() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val acc = FloatArray(block)
        val out = ShortArray(block)
        while (!released) {
            val track = buildTrack()
            if (track == null) {
                try { Thread.sleep(500) } catch (e: InterruptedException) { return }
                continue
            }
            var written = 0L
            try {
                // start with a little silence so the first hits never meet an empty buffer
                java.util.Arrays.fill(out, 0.toShort())
                written += track.write(out, 0, block)
                written += track.write(out, 0, block)
                track.play()
                var lastUnderruns = 0
                var blocks = 0
                while (!released) {
                    if (!active) {
                        track.pause()
                        synchronized(lock) { while (!active && !released) lock.wait() }
                        if (released) break
                        cmds.clear()
                        voices.clear()
                        track.flush()
                        written = 0L
                        java.util.Arrays.fill(out, 0.toShort())
                        written += track.write(out, 0, block)
                        written += track.write(out, 0, block)
                        track.play()
                    }
                    while (true) { (cmds.poll() ?: break).invoke() }
                    mix(acc)
                    for (i in 0 until block) out[i] = toPcm(acc[i])
                    val w = track.write(out, 0, block)
                    if (w < 0) break // the audio device went away: build a new track
                    written += w
                    blocks++
                    if (blocks % 50 == 0) {
                        measureLatency(track, written)
                        // buffer too small for this phone: grow it a little, never shrink
                        val under = track.underrunCount
                        if (under > lastUnderruns) {
                            lastUnderruns = under
                            track.setBufferSizeInFrames(min(track.bufferSizeInFrames + block, track.bufferCapacityInFrames))
                        }
                    }
                }
            } catch (e: Exception) {
                // fall through and rebuild
            } finally {
                try { track.stop() } catch (e: Exception) { }
                track.release()
            }
            voices.clear()
        }
    }

    private fun mix(acc: FloatArray) {
        java.util.Arrays.fill(acc, 0f)
        val m = master
        var i = 0
        while (i < voices.size) {
            val v = voices[i]
            val g = (gains[v.pad] ?: 1f) * m * v.vel * (1f / 32768f)
            val data = v.data
            val n = min(block, data.size - v.pos)
            var done = false
            if (v.fade < 0) {
                for (k in 0 until n) acc[k] += data[v.pos + k] * g
            } else {
                val f = min(n, v.fade)
                val inv = 1f / FADE_FRAMES
                for (k in 0 until f) acc[k] += data[v.pos + k] * g * ((v.fade - k) * inv)
                v.fade -= f
                if (v.fade <= 0) done = true
            }
            v.pos += n
            if (done || v.pos >= data.size) voices.removeAt(i) else i++
        }
        // Lightweight feedback delay / room tail, processed on the audio thread.
        val rv = reverb
        val dl = delayMix
        for (k in acc.indices) {
            val dry = acc[k]
            val echo = effectBuffer[effectPos]
            val wet = dry + echo * (0.22f + rv * 0.58f)
            effectBuffer[effectPos] = dry * (0.10f + rv * 0.42f) + echo * 0.34f
            acc[k] = dry * (1f - dl * 0.45f) + echo * dl + (wet - dry) * rv
            effectPos++; if (effectPos >= effectBuffer.size) effectPos = 0
        }
    }

    /** Soft limiter, then to 16-bit. */
    private fun toPcm(x: Float): Short {
        var y = x
        val a = abs(y)
        if (a > 0.8f) {
            val s = 0.8f + 0.2f * tanh((a - 0.8f) / 0.2f)
            y = if (y < 0f) -s else s
        }
        return (y * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }

    private fun buildTrack(): AudioTrack? = try {
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(max(minBuf, block * 2 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        // as small as the device allows: two mixing blocks, but never below the minimum it asked for
        val frames = max(minBuf / 2, block * 2)
        t.setBufferSizeInFrames(min(frames, t.bufferCapacityInFrames))
        t
    } catch (e: Exception) {
        null
    }

    private fun measureLatency(track: AudioTrack, written: Long) {
        try {
            val ts = AudioTimestamp()
            if (track.getTimestamp(ts)) {
                val sinceMs = (System.nanoTime() - ts.nanoTime) / 1_000_000.0
                val ms = (written - ts.framePosition) * 1000.0 / rate - sinceMs
                if (ms in 0.0..500.0) outputLatencyMs = (outputLatencyMs * 0.7 + ms * 0.3).toInt()
            }
        } catch (e: Exception) {
        }
    }

    /** Converts a sound from the synth's 44.1 kHz to the output's native rate (smooth 4-point interpolation). */
    private fun resample(src: ShortArray): ShortArray {
        if (rate == DrumSynth.SAMPLE_RATE || src.size < 4) return src
        val ratio = DrumSynth.SAMPLE_RATE.toDouble() / rate
        val n = (src.size / ratio).toInt()
        val dst = ShortArray(n)
        for (i in 0 until n) {
            val p = i * ratio
            val i1 = floor(p).toInt()
            val t = (p - i1).toFloat()
            val y0 = src[max(i1 - 1, 0)].toFloat()
            val y1 = src[min(i1, src.size - 1)].toFloat()
            val y2 = src[min(i1 + 1, src.size - 1)].toFloat()
            val y3 = src[min(i1 + 2, src.size - 1)].toFloat()
            val v = y1 + 0.5f * t * (y2 - y0 + t * (2f * y0 - 5f * y1 + 4f * y2 - y3 + t * (3f * (y1 - y2) + y3 - y0)))
            dst[i] = v.toInt().coerceIn(-32768, 32767).toShort()
        }
        return dst
    }
}
