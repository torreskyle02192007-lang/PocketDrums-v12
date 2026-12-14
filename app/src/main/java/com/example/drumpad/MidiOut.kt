package com.example.drumpad

import android.content.Context
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.os.Handler
import android.os.Looper

class MidiOut(ctx: Context) {
    private val mgr: MidiManager? = try {
        ctx.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    } catch (e: Throwable) {
        null
    }
    private val h = Handler(Looper.getMainLooper())
    @Volatile private var port: MidiInputPort? = null

    /** General MIDI drum note for each kind of pad. */
    private fun noteFor(type: PadType): Int = when (type) {
        PadType.KICK -> 36
        PadType.SNARE -> 38
        PadType.LOW_SNARE -> 40
        PadType.SNARE_RIM, PadType.LOW_SNARE_RIM -> 37
        PadType.CLOSED_HAT -> 42
        PadType.OPEN_HAT -> 46
        PadType.CRASH -> 49
        PadType.SPLASH -> 55
        PadType.CRASH2 -> 57
        PadType.RIDE -> 51
        PadType.TOM -> 48
        PadType.FLOOR_TOM -> 41
        PadType.TOM_HIGH -> 50
        PadType.TOM_MID -> 47
        PadType.TOM_LOW -> 45
    }

    fun connect() {
        val m = mgr ?: return
        try {
            m.devices.forEach { open(it) }
            m.registerDeviceCallback(object : MidiManager.DeviceCallback() {
                override fun onDeviceAdded(d: MidiDeviceInfo) { open(d) }
                override fun onDeviceRemoved(d: MidiDeviceInfo) { port = null }
            }, h)
        } catch (e: Throwable) {
        }
    }

    private fun open(info: MidiDeviceInfo) {
        try {
            val m = mgr ?: return
            if (info.inputPortCount == 0 || port != null) return
            m.openDevice(info, { dev ->
                try {
                    if (port == null) port = dev?.openInputPort(0)
                } catch (e: Throwable) {
                }
            }, h)
        } catch (e: Throwable) {
        }
    }

    fun hit(type: PadType, velocity: Int = 110, channel: Int = 9) {
        val p = port ?: return
        val n = noteFor(type)
        try {
            p.send(byteArrayOf((0x90 or (channel and 0x0f)).toByte(), n.toByte(), velocity.toByte()), 0, 3)
            h.postDelayed({
                try { p.send(byteArrayOf((0x80 or (channel and 0x0f)).toByte(), n.toByte(), 0), 0, 3) } catch (e: Throwable) {}
            }, 100)
        } catch (e: Throwable) {
        }
    }

    fun close() {
        try { port?.close() } catch (e: Throwable) {}
        port = null
    }
}
