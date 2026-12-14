package com.example.drumpad

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process

/**
 * Bluetooth (A2DP) speakers and headphones go to sleep when nothing is playing, and wake up
 * with a delay that clips or swallows the first hits. While a Bluetooth output is connected
 * this plays an inaudible stream so the link stays open and every hit is as fast as the
 * link allows. Nothing runs on speaker / wired output.
 *
 * Note: Bluetooth itself adds roughly 100 to 250 ms. That is the codec and the buffer in the
 * headphones, and no app can remove it. Wired / USB audio, or a headset with a low-latency
 * codec, is the only real fix for live playing.
 */
class OutputKeepAlive(ctx: Context, private val onBluetoothChanged: (Boolean) -> Unit) {

    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var thread: Thread? = null
    private var registered = false

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = update()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = update()
    }

    fun start() {
        if (!registered) {
            am.registerAudioDeviceCallback(callback, main)
            registered = true
        }
        update()
    }

    fun stop() {
        if (registered) {
            am.unregisterAudioDeviceCallback(callback)
            registered = false
        }
        closeStream()
    }

    fun isBluetoothOutput(): Boolean =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }

    private fun update() {
        val bt = isBluetoothOutput()
        onBluetoothChanged(bt)
        if (bt) openStream() else closeStream()
    }

    private fun openStream() {
        if (thread != null) return
        val t = Thread(Runnable {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val sr = 44100
            val track = try {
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
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(sr / 5 * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) { return@Runnable }
            try {
                track.play()
                // +1/-1 LSB: inaudible, but never digital silence (some stacks suspend on silence).
                val buf = ShortArray(sr / 20) { if (it % 2 == 0) 1 else -1 }
                while (thread === Thread.currentThread()) {
                    if (track.write(buf, 0, buf.size) < 0) break
                }
            } catch (e: Exception) {
            } finally {
                try { track.stop() } catch (e: Exception) { }
                track.release()
            }
        }, "bt-keepalive")
        thread = t
        t.start()
    }

    private fun closeStream() { thread = null }
}
