package com.example.drumpad

import java.io.DataOutputStream
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.sin

/** Standard MIDI File type-0 writer and PCM WAV renderer for recorded drum events. */
object StudioTools {
    private fun le32(v: Int): Int = ((v and 0xff) shl 24) or ((v and 0xff00) shl 8) or ((v ushr 8) and 0xff00) or (v ushr 24)
    private fun le16(v: Int): Int = ((v and 0xff) shl 8) or ((v shr 8) and 0xff)
    data class Event(val timeMs: Long, val padId: Int, val velocity: Float)

    private fun note(type: PadType): Int = when (type) {
        PadType.KICK -> 36; PadType.SNARE -> 38; PadType.LOW_SNARE -> 40
        PadType.SNARE_RIM, PadType.LOW_SNARE_RIM -> 37; PadType.CLOSED_HAT -> 42
        PadType.OPEN_HAT -> 46; PadType.CRASH -> 49; PadType.SPLASH -> 55
        PadType.CRASH2 -> 57; PadType.RIDE -> 51; PadType.TOM -> 48
        PadType.FLOOR_TOM -> 41; PadType.TOM_HIGH -> 50; PadType.TOM_MID -> 47; PadType.TOM_LOW -> 45
    }

    fun writeMidi(out: OutputStream, events: List<Event>, pads: List<Pad>, bpm: Int, channel: Int = 9) {
        val ppq = 480
        val tempo = 60_000_000 / bpm.coerceIn(30, 250)
        val track = java.io.ByteArrayOutputStream()
        fun vlq(value: Int) { var v=value; val bytes=ArrayList<Int>(); bytes.add(v and 0x7f); v=v ushr 7; while(v>0){bytes.add((v and 0x7f) or 0x80);v=v ushr 7}; for(i in bytes.indices.reversed()) track.write(bytes[i]) }
        val messages = ArrayList<Triple<Long, ByteArray, Int>>()
        messages.add(Triple(0L, byteArrayOf(0xff.toByte(),0x51,0x03,(tempo shr 16).toByte(),(tempo shr 8).toByte(),tempo.toByte()), -1))
        events.forEach { e ->
            val pad = pads.getOrNull(e.padId) ?: return@forEach
            val tick = (e.timeMs.coerceAtLeast(0) * bpm * ppq / 60_000L).coerceAtLeast(0)
            val n = note(pad.type); val v=(e.velocity*127).toInt().coerceIn(1,127)
            messages.add(Triple(tick, byteArrayOf((0x90 or (channel and 15)).toByte(),n.toByte(),v.toByte()), 1))
            messages.add(Triple(tick+24, byteArrayOf((0x80 or (channel and 15)).toByte(),n.toByte(),0), 0))
        }
        var last=0L
        messages.sortedWith(compareBy<Triple<Long,ByteArray,Int>>{it.first}.thenBy{it.third}).forEach { (tick,data,_) ->
            vlq((tick-last).coerceAtLeast(0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()); track.write(data); last=tick
        }
        track.write(byteArrayOf(0,0xff.toByte(),0x2f,0))
        val body=track.toByteArray(); val d=DataOutputStream(out)
        d.writeBytes("MThd"); d.writeInt(6); d.writeShort(0); d.writeShort(1); d.writeShort(ppq)
        d.writeBytes("MTrk"); d.writeInt(body.size); d.write(body); d.flush()
    }

    /** Renders a simple synthesized drum preview mix from the event timeline to mono 16-bit PCM. */
    fun writeWav(out: OutputStream, events: List<Event>, pads: List<Pad>, bpm: Int, sampleRate: Int = 44100) {
        val durationMs = (events.maxOfOrNull { it.timeMs } ?: 0L) + 1800L
        val frames = (durationMs * sampleRate / 1000L).coerceIn(1, sampleRate * 60L * 5).toInt()
        val mix = FloatArray(frames)
        events.forEach { e ->
            val pad=pads.getOrNull(e.padId) ?: return@forEach
            val start=(e.timeMs.coerceAtLeast(0)*sampleRate/1000L).toInt().coerceIn(0,frames-1)
            val length=minOf(frames-start, (sampleRate*1.2f).toInt())
            val freq=when(pad.type){ PadType.KICK->58.0; PadType.SNARE,PadType.LOW_SNARE->190.0; PadType.CLOSED_HAT,PadType.OPEN_HAT->6500.0; PadType.CRASH,PadType.CRASH2,PadType.SPLASH,PadType.RIDE->4200.0; else->125.0 }
            val amp=e.velocity.coerceIn(0f,1f)*0.72f
            for(i in 0 until length){
                val t=i.toDouble()/sampleRate
                val env= when(pad.type){PadType.KICK->kotlin.math.exp(-t*8.0);PadType.CLOSED_HAT->kotlin.math.exp(-t*45.0);PadType.OPEN_HAT,PadType.CRASH,PadType.CRASH2,PadType.SPLASH,PadType.RIDE->kotlin.math.exp(-t*3.8);else->kotlin.math.exp(-t*10.0)}
                val wave=if(pad.type==PadType.KICK) sin(2*PI*(freq*t-12*t*t)) else sin(2*PI*freq*t)*(if(freq>1000) 0.65 else 1.0)+sin(2*PI*(freq*1.71)*t)*0.25
                mix[start+i]+=(wave*env*amp).toFloat()
            }
        }
        val d=DataOutputStream(out); val dataBytes=frames*2
        d.writeBytes("RIFF"); d.writeInt(le32(36+dataBytes)); d.writeBytes("WAVEfmt "); d.writeInt(le32(16)); d.writeShort(le16(1)); d.writeShort(le16(1)); d.writeInt(le32(sampleRate)); d.writeInt(le32(sampleRate*2)); d.writeShort(le16(2)); d.writeShort(le16(16)); d.writeBytes("data"); d.writeInt(le32(dataBytes))
        mix.forEach { x -> val y=(x/(1f+kotlin.math.abs(x))).coerceIn(-1f,1f); d.writeShort(le16((y*32767).toInt())) }; d.flush()
    }
}
