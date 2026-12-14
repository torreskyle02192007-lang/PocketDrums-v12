package com.example.drumpad

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** The kinds of drum sound the synthesizer can build. */
enum class PadType(val mixLabel: String) {
    KICK("Click"),
    SNARE("Snare wires"),
    LOW_SNARE("Snare wires"),
    SNARE_RIM("Body"),
    LOW_SNARE_RIM("Body"),
    CLOSED_HAT("Metal vs noise"),
    OPEN_HAT("Metal vs noise"),
    CRASH("Shimmer"),
    CRASH2("Shimmer"),
    SPLASH("Shimmer"),
    RIDE("Ping / bell"),
    TOM("Stick attack"),
    FLOOR_TOM("Stick attack"),
    TOM_HIGH("Stick attack"),
    TOM_MID("Stick attack"),
    TOM_LOW("Stick attack")
}

/** User-editable sound settings for one pad. */
data class SoundParams(
    val pitchSemitones: Float = 0f,   // -12..+12
    val decay: Float = 1f,            // 0.3..2.0 (length multiplier)
    val tone: Float = 0.5f,           // 0..1 (dark -> bright)
    val mix: Float = 0.5f,            // 0..1 (meaning depends on PadType.mixLabel)
    val volume: Float = 0.8f          // 0..1
) {
    companion object {
        fun defaultFor(type: PadType): SoundParams = when (type) {
            PadType.KICK -> SoundParams(mix = 0.35f, volume = 0.95f)
            PadType.SNARE -> SoundParams(mix = 0.65f)
            PadType.LOW_SNARE -> SoundParams(mix = 0.45f)
            PadType.SNARE_RIM -> SoundParams(mix = 0.4f, volume = 0.85f)
            PadType.LOW_SNARE_RIM -> SoundParams(pitchSemitones = -3f, mix = 0.4f, volume = 0.85f)
            PadType.CLOSED_HAT -> SoundParams(mix = 0.5f, volume = 0.7f)
            PadType.OPEN_HAT -> SoundParams(mix = 0.5f, volume = 0.7f)
            PadType.CRASH -> SoundParams(mix = 0.5f, volume = 0.7f)
            PadType.CRASH2 -> SoundParams(pitchSemitones = 2f, mix = 0.5f, volume = 0.7f)
            PadType.SPLASH -> SoundParams(mix = 0.45f, volume = 0.7f)
            PadType.RIDE -> SoundParams(mix = 0.35f, volume = 0.7f)
            PadType.TOM -> SoundParams(mix = 0.3f)
            PadType.FLOOR_TOM -> SoundParams(mix = 0.3f)
            PadType.TOM_HIGH -> SoundParams(mix = 0.3f)
            PadType.TOM_MID -> SoundParams(mix = 0.3f)
            PadType.TOM_LOW -> SoundParams(mix = 0.3f)
        }
    }
}

/** Simple RBJ biquad filter. */
private class Biquad(kind: Int, freq: Double, q: Double) {
    companion object {
        const val LOW = 0
        const val HIGH = 1
        const val BAND = 2
    }

    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    init {
        val f = freq.coerceIn(20.0, DrumSynth.SAMPLE_RATE * 0.45)
        val w0 = 2.0 * PI * f / DrumSynth.SAMPLE_RATE
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        val nb0: Double
        val nb1: Double
        val nb2: Double
        when (kind) {
            LOW -> { nb0 = (1 - cw) / 2; nb1 = 1 - cw; nb2 = (1 - cw) / 2 }
            HIGH -> { nb0 = (1 + cw) / 2; nb1 = -(1 + cw); nb2 = (1 + cw) / 2 }
            else -> { nb0 = alpha; nb1 = 0.0; nb2 = -alpha }
        }
        b0 = nb0 / a0
        b1 = nb1 / a0
        b2 = nb2 / a0
        a1 = -2.0 * cw / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x
        y2 = y1; y1 = y
        return y
    }
}

private class CymbalSpec(
    val partials: DoubleArray,
    val duration: Double,
    val tau: Double,
    val noiseHp: Double,
    val ping: Boolean
)

/**
 * Procedural drum synthesizer. Every sound is built from math only
 * (sines with pitch envelopes, filtered noise, inharmonic partials).
 * Output: mono 16-bit PCM at 44.1 kHz, peak-normalised then scaled by volume.
 */
object DrumSynth {
    const val SAMPLE_RATE = 44100
    private const val SR = 44100.0
    private const val TWO_PI = 2.0 * PI

    private val CRASH_PARTIALS = doubleArrayOf(410.0, 587.0, 764.0, 1103.0, 1531.0, 2147.0, 2971.0, 3817.0, 5233.0)
    private val SPLASH_PARTIALS = CRASH_PARTIALS.map { it * 1.5 }.toDoubleArray()
    private val RIDE_PARTIALS = doubleArrayOf(523.0, 783.0, 1319.0, 1931.0, 2767.0, 3797.0, 5107.0)

    private val CRASH_SPEC = CymbalSpec(CRASH_PARTIALS, 2.8, 0.85, 3200.0, false)
    private val SPLASH_SPEC = CymbalSpec(SPLASH_PARTIALS, 1.2, 0.30, 4500.0, false)
    private val RIDE_SPEC = CymbalSpec(RIDE_PARTIALS, 3.0, 1.05, 5500.0, true)

    fun render(type: PadType, p: SoundParams): ShortArray {
        val pitch = 2.0.pow(p.pitchSemitones / 12.0)
        val d = p.decay.toDouble().coerceIn(0.3, 2.0)
        val tone = p.tone.toDouble().coerceIn(0.0, 1.0)
        val mix = p.mix.toDouble().coerceIn(0.0, 1.0)
        val raw = when (type) {
            PadType.KICK -> kick(pitch, d, tone, mix)
            PadType.SNARE -> snare(pitch, d, tone, mix, 190.0, 21L)
            PadType.LOW_SNARE -> snare(pitch, d, tone, mix, 140.0, 22L)
            PadType.SNARE_RIM -> rim(pitch, d, tone, mix, 1750.0, 23L)
            PadType.LOW_SNARE_RIM -> rim(pitch, d, tone, mix, 1450.0, 24L)
            PadType.CLOSED_HAT -> hat(pitch, d, tone, mix, false, 31L)
            PadType.OPEN_HAT -> hat(pitch, d, tone, mix, true, 32L)
            PadType.CRASH -> cymbal(CRASH_SPEC, pitch, d, tone, mix, 41L)
            PadType.CRASH2 -> cymbal(CRASH_SPEC, pitch, d, tone, mix, 42L)
            PadType.SPLASH -> cymbal(SPLASH_SPEC, pitch, d, tone, mix, 43L)
            PadType.RIDE -> cymbal(RIDE_SPEC, pitch, d, tone, mix, 44L)
            PadType.TOM -> tom(pitch, d, tone, mix, 260.0, 170.0, 0.22, 51L)
            PadType.FLOOR_TOM -> tom(pitch, d, tone, mix, 150.0, 85.0, 0.32, 52L)
            PadType.TOM_HIGH -> tom(pitch, d, tone, mix, 340.0, 235.0, 0.18, 53L)
            PadType.TOM_MID -> tom(pitch, d, tone, mix, 235.0, 155.0, 0.24, 54L)
            PadType.TOM_LOW -> tom(pitch, d, tone, mix, 175.0, 108.0, 0.28, 55L)
        }
        return toPcm(raw, p.volume.toDouble().coerceIn(0.0, 1.0))
    }

    /**
     * Plays a user WAV through the same controls as the synth sounds:
     * pitch = playback speed, decay < 1 = shorter with a fade-out,
     * tone < 0.5 = darker (low-pass), tone > 0.5 = brighter, volume = peak level.
     */
    fun renderSample(src: ShortArray, p: SoundParams): ShortArray {
        val ratio = 2.0.pow(p.pitchSemitones / 12.0)
        val d = p.decay.toDouble().coerceIn(0.3, 2.0)
        val tone = p.tone.toDouble().coerceIn(0.0, 1.0)

        val keep = if (d < 1.0) d else 1.0
        val srcLen = max(1, (src.size * keep).toInt())
        val n = max(1, (srcLen / ratio).toInt())
        val out = DoubleArray(n)
        for (i in 0 until n) {
            val pos = i * ratio
            val i0 = min(pos.toInt(), src.size - 1)
            val i1 = min(i0 + 1, src.size - 1)
            val fr = pos - i0
            out[i] = (src[i0] + (src[i1] - src[i0]) * fr) / 32768.0
        }
        if (d < 1.0) {
            val f = max(1, (n * 0.3).toInt())
            for (i in (n - f) until n) out[i] *= (n - 1 - i).toDouble() / f
        }
        if (tone < 0.5) {
            val fc = 400.0 * (20000.0 / 400.0).pow(tone / 0.5)
            val a = 1.0 - exp(-TWO_PI * fc / SR)
            var y = 0.0
            for (i in 0 until n) { y += a * (out[i] - y); out[i] = y }
        } else if (tone > 0.5) {
            val amt = (tone - 0.5) * 2.0
            val a = 1.0 - exp(-TWO_PI * 2500.0 / SR)
            var y = 0.0
            for (i in 0 until n) {
                val x = out[i]
                y += a * (x - y)
                out[i] = x + amt * 0.8 * (x - y)
            }
        }
        return toPcm(out, p.volume.toDouble().coerceIn(0.0, 1.0))
    }

    /**
     * The "soft hit" version of a rendered sound: darker (two low-pass stages) and with a faster decay,
     * which is what a real drum does when it is hit gently. The engine crossfades between this and the
     * normal sound according to hit velocity, so soft hits and ghost notes are not just quieter copies.
     */
    fun softVariant(src: ShortArray): ShortArray {
        val n = src.size
        if (n == 0) return src
        val rc = 1.0 / (TWO_PI * 3200.0)
        val dt = 1.0 / SR
        val a = dt / (rc + dt)
        val tau = max(n * 0.35, SR * 0.15) // decay time constant in samples
        var y1 = 0.0
        var y2 = 0.0
        val out = ShortArray(n)
        for (i in 0 until n) {
            y1 += a * (src[i] - y1)
            y2 += a * (y1 - y2)
            val v = y2 * 1.15 * exp(-i / tau)
            out[i] = v.coerceIn(-32767.0, 32767.0).toInt().toShort()
        }
        return out
    }

    // ---------- helpers ----------

    private fun attack(t: Double, a: Double) = if (t >= a) 1.0 else t / a

    private fun toPcm(x: DoubleArray, volume: Double): ShortArray {
        var peak = 1e-9
        for (v in x) peak = max(peak, abs(v))
        val g = 0.9 * volume / peak
        val fade = min(220, max(1, x.size / 10)) // ~5 ms fade-out avoids end clicks
        return ShortArray(x.size) { i ->
            var v = x[i] * g
            val tail = x.size - 1 - i
            if (tail < fade) v *= tail.toDouble() / fade
            (v.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
        }
    }

    // ---------- drums ----------

    /** Sine with fast pitch drop 150 Hz -> 45 Hz, punchy decay, noise click. */
    private fun kick(pitch: Double, d: Double, tone: Double, mix: Double): DoubleArray {
        val n = (0.65 * d * SR).toInt()
        val out = DoubleArray(n)
        val fStart = 150.0 * pitch
        val fEnd = 45.0 * pitch
        val pitchTau = 0.045
        val ampTau = 0.16 * d
        val drive = 1.0 + tone * 4.0
        val norm = tanh(drive)
        val rnd = Random(11L)
        val clickLp = Biquad(Biquad.LOW, 2500.0 + 4000.0 * tone, 0.7)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i / SR
            val f = fEnd + (fStart - fEnd) * exp(-t / pitchTau)
            phase += TWO_PI * f / SR
            val amp = exp(-t / ampTau) * attack(t, 0.0008)
            val body = tanh(sin(phase) * drive) / norm * amp
            val click = clickLp.process(rnd.nextDouble() * 2 - 1) * exp(-t / 0.004) * mix * 0.6
            out[i] = body + click
        }
        return out
    }

    /** Short mid-frequency tone + filtered white-noise burst. */
    private fun snare(pitch: Double, d: Double, tone: Double, mix: Double, base: Double, seed: Long): DoubleArray {
        val n = (0.42 * d * SR).toInt()
        val out = DoubleArray(n)
        val rnd = Random(seed)
        val hp = Biquad(Biquad.HIGH, (1400.0 + 2600.0 * tone) * kotlin.math.sqrt(pitch), 0.7)
        val lp = Biquad(Biquad.LOW, 11000.0, 0.7)
        var ph1 = 0.0
        var ph2 = 0.0
        for (i in 0 until n) {
            val t = i / SR
            val f1 = base * pitch * (1.0 + 0.4 * exp(-t / 0.015))
            ph1 += TWO_PI * f1 / SR
            ph2 += TWO_PI * f1 * 1.76 / SR
            val body = (sin(ph1) + 0.45 * sin(ph2)) * exp(-t / (0.06 * d))
            val noise = lp.process(hp.process(rnd.nextDouble() * 2 - 1)) * exp(-t / (0.11 * d))
            out[i] = (body * (1.0 - 0.55 * mix) + noise * (0.25 + mix) * 0.9) * attack(t, 0.0005)
        }
        return out
    }

    /** Rim click / side stick: a sharp woody "tock" (short ringing tones + a bright noise tick). */
    private fun rim(pitch: Double, d: Double, tone: Double, mix: Double, base: Double, seed: Long): DoubleArray {
        val n = (0.16 * d * SR).toInt()
        val out = DoubleArray(n)
        val rnd = Random(seed)
        val bp = Biquad(Biquad.BAND, (3200.0 + 2500.0 * tone) * pitch, 1.4)
        var ph1 = 0.0
        var ph2 = 0.0
        var ph3 = 0.0
        for (i in 0 until n) {
            val t = i / SR
            ph1 += TWO_PI * base * pitch / SR
            ph2 += TWO_PI * base * 1.62 * pitch / SR
            ph3 += TWO_PI * base * 0.5 * pitch / SR
            val wood = (sin(ph1) + 0.6 * sin(ph2)) * exp(-t / (0.018 * d))
            val low = sin(ph3) * exp(-t / (0.03 * d)) * (1.0 - mix) * 0.5
            val tick = bp.process(rnd.nextDouble() * 2 - 1) * exp(-t / (0.012 * d)) * (0.4 + mix)
            out[i] = (wood * 0.8 + low + tick) * attack(t, 0.0002)
        }
        return out
    }

    /** Hi-hat: high-passed noise plus inharmonic square oscillators. */
    private fun hat(pitch: Double, d: Double, tone: Double, mix: Double, open: Boolean, seed: Long): DoubleArray {
        val dur = if (open) 1.0 * d else 0.18 * d
        val tau = if (open) 0.22 * d else 0.03 * d
        val n = (dur * SR).toInt()
        val out = DoubleArray(n)
        val rnd = Random(seed)
        val freqs = doubleArrayOf(205.3, 304.4, 369.6, 522.7, 540.0, 800.0)
        val phases = DoubleArray(freqs.size)
        val cutoff = ((5500.0 + 4500.0 * tone) * pitch).coerceAtMost(17000.0)
        val hp1 = Biquad(Biquad.HIGH, cutoff, 0.8)
        val hp2 = Biquad(Biquad.HIGH, cutoff, 0.8)
        for (i in 0 until n) {
            val t = i / SR
            var metal = 0.0
            for (k in freqs.indices) {
                phases[k] += TWO_PI * freqs[k] * 3.0 * pitch / SR
                if (phases[k] > TWO_PI) phases[k] -= TWO_PI
                metal += if (phases[k] < PI) 1.0 else -1.0
            }
            metal /= freqs.size
            val noise = rnd.nextDouble() * 2 - 1
            val y = hp2.process(hp1.process(metal * mix + noise * (1.0 - mix)))
            out[i] = y * exp(-t / tau) * attack(t, 0.0004)
        }
        return out
    }

    /** Crash / splash / ride: shimmering inharmonic partials + noise wash. */
    private fun cymbal(spec: CymbalSpec, pitch: Double, d: Double, tone: Double, mix: Double, seed: Long): DoubleArray {
        val dur = (spec.duration * d).coerceAtMost(4.0)
        val tau = spec.tau * d
        val n = (dur * SR).toInt()
        val out = DoubleArray(n)
        val rnd = Random(seed)
        val np = spec.partials.size
        val ph = DoubleArray(np) { rnd.nextDouble() * TWO_PI }
        val inc = DoubleArray(np) { TWO_PI * spec.partials[it] * pitch / SR }
        val lfoRate = DoubleArray(np) { 3.0 + rnd.nextDouble() * 8.0 }
        val lfoPh = DoubleArray(np) { rnd.nextDouble() * TWO_PI }
        val gain = DoubleArray(np) { k ->
            (1.0 / (1.0 + k * 0.35)) * (0.65 + tone * 0.9 * k / np)
        }
        val cutoff = (spec.noiseHp * (0.6 + 0.8 * tone) * pitch).coerceAtMost(17000.0)
        val hp1 = Biquad(Biquad.HIGH, cutoff, 0.7)
        val hp2 = Biquad(Biquad.HIGH, cutoff, 0.7)
        var pingPhase = 0.0
        for (i in 0 until n) {
            val t = i / SR
            var tonal = 0.0
            for (k in 0 until np) {
                ph[k] += inc[k]
                val shimmer = 1.0 + 0.35 * sin(TWO_PI * lfoRate[k] * t + lfoPh[k])
                tonal += sin(ph[k]) * gain[k] * shimmer
            }
            val noise = hp2.process(hp1.process(rnd.nextDouble() * 2 - 1))
            val envT = 0.65 * exp(-t / (tau * 0.35)) + 0.35 * exp(-t / tau)
            val envN = exp(-t / (tau * 0.7))
            var s = tonal * (1.0 - 0.6 * mix) * 0.6 * envT + noise * (0.25 + 0.9 * mix) * envN
            if (spec.ping) {
                pingPhase += TWO_PI * 2100.0 * pitch / SR
                s += sin(pingPhase) * exp(-t / 0.04) * 0.8 * (1.0 - mix * 0.5)
            }
            out[i] = s * attack(t, 0.0015)
        }
        return out
    }

    /** Pitched sine with smooth downward pitch envelope + stick click. */
    private fun tom(
        pitch: Double, d: Double, tone: Double, mix: Double,
        fStart: Double, fEnd: Double, tau: Double, seed: Long
    ): DoubleArray {
        val n = (0.8 * d * SR).toInt()
        val out = DoubleArray(n)
        val rnd = Random(seed)
        val bp = Biquad(Biquad.BAND, 2500.0, 1.0)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i / SR
            val f = (fEnd + (fStart - fEnd) * exp(-t / 0.05)) * pitch
            phase += TWO_PI * f / SR
            val body = sin(phase) + tone * 0.3 * sin(phase * 1.59)
            val env = exp(-t / (tau * d)) * attack(t, 0.001)
            val stick = bp.process(rnd.nextDouble() * 2 - 1) * exp(-t / 0.006) * mix * 0.7
            out[i] = body * env + stick
        }
        return out
    }
}
