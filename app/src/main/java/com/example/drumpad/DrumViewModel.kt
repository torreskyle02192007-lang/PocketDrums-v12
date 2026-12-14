package com.example.drumpad

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.random.Random
import kotlin.math.roundToInt

/** One drum/cymbal on the kit. cx, cy, r are in the kit's reference space (REF_W x REF_H). */
/** Groups of pads that can roll (bit flags, stored together in preferences). */
const val ROLL_SNARE = 1
const val ROLL_TOM = 2
const val ROLL_KICK = 4
const val ROLL_HAT = 8
const val ROLL_CYMBAL = 16

data class Pad(
    val id: Int,                 // also the index in DrumViewModel.pads and DrumViewModel.params
    val label: String,
    val type: PadType,
    val cx: Float,
    val cy: Float,
    val r: Float,
    val color: Color,            // cymbal band / drum rim color
    val isCymbal: Boolean,
    val head: Color = Color(0xFF6B6459),
    val z: Int = id,             // draw order (lower is drawn first / underneath)
    val shown: String = label,   // text painted on the pad
    val rimId: Int = -1,         // pad id fired when the outer rim of this pad is hit (-1 = none)
    val hidden: Boolean = false, // true = no drawing / no own touch area (rim zones of another pad)
    val enabled: Boolean = true, // false = removed from the kit (can be restored)
    val showText: Boolean = true // false = no label painted on the pad
)

/** Look and default size used when a pad of this type is added to the kit. */
class PadStyle(val label: String, val color: Color, val isCymbal: Boolean, val head: Color, val r: Float)

object DrumKit {
    const val REF_W = 2400f
    const val REF_H = 925f

    // Factory kit. List order == draw order (later pads are drawn on top).
    val defaults: List<Pad> = listOf(
        Pad(0, "CRASH", PadType.CRASH, 450f, 230f, 220f, Color(0xFFEF6C3A), true),
        Pad(1, "SPLASH", PadType.SPLASH, 920f, 160f, 150f, Color(0xFFB5C23A), true),
        Pad(2, "CRASH 2", PadType.CRASH2, 1500f, 190f, 175f, Color(0xFFE5484D), true),
        Pad(3, "RIDE", PadType.RIDE, 1990f, 235f, 230f, Color(0xFFF2A91F), true),
        Pad(4, "TOM", PadType.TOM, 1200f, 225f, 150f, Color(0xFF14B8A6), false, Color(0xFF5E584F)),
        Pad(5, "LOW SNARE", PadType.LOW_SNARE, 825f, 420f, 155f, Color(0xFFB8C0CC), false, Color(0xFFB9BBC0), rimId = 14),
        Pad(6, "OPEN HH", PadType.OPEN_HAT, 1620f, 430f, 170f, Color(0xFFD2691E), true),
        Pad(7, "CLOSED HH", PadType.CLOSED_HAT, 2070f, 560f, 165f, Color(0xFF8B5CF6), true),
        Pad(8, "SNARE", PadType.SNARE, 1200f, 575f, 205f, Color(0xFFD81F3A), false, rimId = 13),
        Pad(9, "FLOOR", PadType.FLOOR_TOM, 230f, 735f, 180f, Color(0xFF3B82F6), false),
        Pad(10, "KICK", PadType.KICK, 800f, 780f, 145f, Color(0xFF22C55E), false, Color(0xFF2A2D33)),
        // Second kick (right) and second open hi-hat (right, under the closed hat). Appended so
        // saved settings for the original pads keep their ids.
        Pad(11, "KICK 2", PadType.KICK, 1600f, 780f, 145f, Color(0xFF16A34A), false, Color(0xFF2A2D33), shown = "KICK"),
        Pad(12, "OPEN HH 2", PadType.OPEN_HAT, 2110f, 785f, 140f, Color(0xFFD2691E), true, z = 6, shown = "OPEN HH"),
        // Rim zones (outer ring of a drum). Same position as their drum; drawn by the drum itself.
        Pad(13, "SNARE RIM", PadType.SNARE_RIM, 1200f, 575f, 205f, Color(0xFFD81F3A), false, hidden = true),
        Pad(14, "LOW SNARE RIM", PadType.LOW_SNARE_RIM, 825f, 420f, 155f, Color(0xFFB8C0CC), false, hidden = true),
        // Tom set (left side of the kit). Appended so saved settings for existing pads keep their ids.
        Pad(15, "HIGH TOM", PadType.TOM_HIGH, 165f, 405f, 95f, Color(0xFFF472B6), false, Color(0xFF5E584F)),
        Pad(16, "MID TOM", PadType.TOM_MID, 575f, 540f, 105f, Color(0xFF38BDF8), false, Color(0xFF5E584F)),
        Pad(17, "LOW TOM", PadType.TOM_LOW, 525f, 755f, 105f, Color(0xFFC084FC), false, Color(0xFF5E584F))
    )

    /** Touches beyond this fraction of a drum's radius (the rim and tension ring) hit its rim zone. */
    const val RIM_START = 0.84f

    val DEFAULT_SPOT = Color(0xFFFF7A3D)
    val DEFAULT_MAT = Color(0xFF151A22)

    val DEFAULT_COUNT: Int = defaults.size
    const val MAX_PADS = 40
    const val MIN_R = 60f
    const val MAX_R = 320f

    /** Pad types offered by "Add pad" (rim types are created automatically with their snare). */
    val addable = listOf(
        PadType.KICK, PadType.SNARE, PadType.LOW_SNARE,
        PadType.TOM, PadType.TOM_HIGH, PadType.TOM_MID, PadType.TOM_LOW, PadType.FLOOR_TOM,
        PadType.CLOSED_HAT, PadType.OPEN_HAT,
        PadType.CRASH, PadType.CRASH2, PadType.SPLASH, PadType.RIDE
    )

    fun styleFor(type: PadType): PadStyle {
        val dark = Color(0xFF5E584F)
        val std = Color(0xFF6B6459)
        return when (type) {
            PadType.KICK -> PadStyle("KICK", Color(0xFF22C55E), false, Color(0xFF2A2D33), 145f)
            PadType.SNARE -> PadStyle("SNARE", Color(0xFFD81F3A), false, std, 190f)
            PadType.LOW_SNARE -> PadStyle("LOW SNARE", Color(0xFFB8C0CC), false, Color(0xFFB9BBC0), 150f)
            PadType.SNARE_RIM -> PadStyle("SNARE RIM", Color(0xFFD81F3A), false, std, 190f)
            PadType.LOW_SNARE_RIM -> PadStyle("LOW SNARE RIM", Color(0xFFB8C0CC), false, std, 150f)
            PadType.CLOSED_HAT -> PadStyle("CLOSED HH", Color(0xFF8B5CF6), true, std, 160f)
            PadType.OPEN_HAT -> PadStyle("OPEN HH", Color(0xFFD2691E), true, std, 160f)
            PadType.CRASH -> PadStyle("CRASH", Color(0xFFEF6C3A), true, std, 190f)
            PadType.CRASH2 -> PadStyle("CRASH 2", Color(0xFFE5484D), true, std, 175f)
            PadType.SPLASH -> PadStyle("SPLASH", Color(0xFFB5C23A), true, std, 140f)
            PadType.RIDE -> PadStyle("RIDE", Color(0xFFF2A91F), true, std, 200f)
            PadType.TOM -> PadStyle("TOM", Color(0xFF14B8A6), false, dark, 140f)
            PadType.FLOOR_TOM -> PadStyle("FLOOR", Color(0xFF3B82F6), false, std, 180f)
            PadType.TOM_HIGH -> PadStyle("HIGH TOM", Color(0xFFF472B6), false, dark, 100f)
            PadType.TOM_MID -> PadStyle("MID TOM", Color(0xFF38BDF8), false, dark, 105f)
            PadType.TOM_LOW -> PadStyle("LOW TOM", Color(0xFFC084FC), false, dark, 105f)
        }
    }
}

/** A picture drawn instead of the painted drum / cymbal. [round] clips it to the pad's circle. */
class PadSkin(val image: ImageBitmap, val round: Boolean)

/** A whole-kit colour scheme. [factory] = the original colours (colors is only used for the preview dots). */
class LookTheme(
    val name: String,
    val colors: List<Color>,
    val head: Color,
    val spot: Color,
    val mat: Color,
    val factory: Boolean = false
)

object LookThemes {
    val all: List<LookTheme> = listOf(
        LookTheme(
            "Classic",
            listOf(Color(0xFFEF6C3A), Color(0xFFD81F3A), Color(0xFF22C55E), Color(0xFF3B82F6)),
            Color(0xFF6B6459), DrumKit.DEFAULT_SPOT, DrumKit.DEFAULT_MAT, factory = true
        ),
        LookTheme(
            "Neon",
            listOf(Color(0xFF00F5D4), Color(0xFFFF2E93), Color(0xFFFEE440), Color(0xFF9B5DE5), Color(0xFF00BBF9), Color(0xFF72EFDD)),
            Color(0xFF1B1B2F), Color(0xFFFF2E93), Color(0xFF0E0F1E)
        ),
        LookTheme(
            "Ocean",
            listOf(Color(0xFF38BDF8), Color(0xFF22D3EE), Color(0xFF2DD4BF), Color(0xFF60A5FA), Color(0xFF818CF8)),
            Color(0xFF1E3A5F), Color(0xFF22D3EE), Color(0xFF0F1B2A)
        ),
        LookTheme(
            "Sunset",
            listOf(Color(0xFFFF7A3D), Color(0xFFF43F5E), Color(0xFFFBBF24), Color(0xFFE11D48), Color(0xFFFB923C)),
            Color(0xFF5A2A2A), Color(0xFFFB7185), Color(0xFF1F1418)
        ),
        LookTheme(
            "Forest",
            listOf(Color(0xFF22C55E), Color(0xFF84CC16), Color(0xFF10B981), Color(0xFFA3E635), Color(0xFF16A34A)),
            Color(0xFF3B4A32), Color(0xFF4ADE80), Color(0xFF121A14)
        ),
        LookTheme(
            "Mono",
            listOf(Color(0xFFE5E7EB), Color(0xFF9CA3AF), Color(0xFFD1D5DB), Color(0xFF6B7280)),
            Color(0xFF3A3F47), Color.White, Color(0xFF15171B)
        ),
        LookTheme(
            "Candy",
            listOf(Color(0xFFF472B6), Color(0xFFA78BFA), Color(0xFF67E8F9), Color(0xFFFDE68A), Color(0xFFFCA5A5)),
            Color(0xFFD8C8F0), Color(0xFFF472B6), Color(0xFF1E1A2B)
        )
    )
}

class DrumViewModel(app: Application) : AndroidViewModel(app) {

    private val appCtx: Application = app
    private val engine = DrumEngine()
    private val midi = MidiOut(app)
    private val prefs = app.getSharedPreferences("drum_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Every pad on (or removed from) the kit. Index == pad id, so this list only ever grows at the end. */
    val pads = mutableStateListOf<Pad>()

    /** Message for the layout editor (e.g. "too many pads"). */
    var layoutStatus by mutableStateOf("")
        private set

    /** Current sound settings, indexed by pad id. */
    val params = mutableStateListOf<SoundParams>()

    /** File name of the WAV loaded on each pad (null = built-in synth sound). */
    val customNames = mutableStateListOf<String?>()

    /** Status / error text for the WAV loader. */
    var wavStatus by mutableStateOf("")
        private set

    /** Decoded user samples (mono, 44.1 kHz), by pad id. */
    private val samples = ConcurrentHashMap<Int, ShortArray>()

    /** Mixer volume per pad (0..1), indexed by pad id. Applied live, no sound re-render. */
    val gains = mutableStateListOf<Float>()

    /** Master volume (0..1). */
    var master by mutableStateOf(1f)
        private set

    /** Emits a pad id every time a pad sounds (touch, playback or preview) so the UI can flash it. */
    val hits = MutableSharedFlow<Int>(extraBufferCapacity = 64)

    var isRecording by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    // ---------- backing track (mp3) + Bluetooth ----------

    private val backing = BackingTrack()
    private val trackFile: File get() = File(appCtx.filesDir, "backing_track.bin")

    /** Display name of the loaded backing track, null when none. */
    var trackName by mutableStateOf<String?>(null)
        private set
    var trackStatus by mutableStateOf("")
        private set
    var trackVolume by mutableStateOf(prefs.getFloat("track_vol", 0.8f).coerceIn(0f, 1f))
        private set
    /** Manual sync trim in ms (added to the automatic Bluetooth estimate when recording over the song). */
    var syncOffsetMs by mutableIntStateOf(prefs.getInt("sync_offset", 0).coerceIn(-300, 500))
        private set
    /** Latency the system reports for the current output (0 when unknown). */
    var autoLatencyMs by mutableIntStateOf(0)
        private set
    var bluetoothOutput by mutableStateOf(false)
        private set

    /** Where playback is (or will resume from), in ms. */
    var positionMs by mutableStateOf(0L)
        private set
    /** Length of the loaded track in ms, 0 when unknown. */
    var durationMs by mutableStateOf(0L)
        private set
    private var playFrom = 0L
    @Volatile private var playClock = 0L
    @Volatile private var playGeneration = 0

    private fun readDuration(): Long {
        val ex = android.media.MediaExtractor()
        return try {
            ex.setDataSource(trackFile.path)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.containsKey(android.media.MediaFormat.KEY_DURATION) }
                ?.getLong(android.media.MediaFormat.KEY_DURATION)?.div(1000) ?: 0L
        } catch (e: Exception) { 0L } finally { ex.release() }
    }

    private fun currentPosition(): Long {
        if (playClock == 0L) return playFrom
        val p = playFrom + SystemClock.elapsedRealtime() - playClock - backing.latencyMs
        return p.coerceIn(playFrom, if (durationMs > 0) maxOf(durationMs, playFrom) else Long.MAX_VALUE)
    }

    fun seekTo(ms: Long) {
        if (isRecording) return
        val wasPlaying = isPlaying
        stopAllPlayback()
        positionMs = ms.coerceIn(0L, (durationMs - 500).coerceAtLeast(0L))
        if (wasPlaying) togglePlay()
    }

    fun restart() {
        if (isRecording) return
        stopAllPlayback()
        positionMs = 0L
        togglePlay()
    }

    private val keepAlive = OutputKeepAlive(app) { bt -> mainHandler.post { bluetoothOutput = bt } }

    init {
        backing.volume = trackVolume
        if (trackFile.exists()) trackName = prefs.getString("track_name", null)
        if (trackName != null) durationMs = readDuration()
    }

    /** Call from the activity's onStart / onStop. */
    fun onForeground() {
        engine.wake()
        keepAlive.start()
    }
    fun onBackground() {
        sequencerRunning = false; sequencerJob?.cancel()
        stopMetronome()
        stopAllPlayback()
        keepAlive.stop()
        engine.sleep()
    }

    fun loadTrack(uri: Uri) {
        trackStatus = "Loading..."
        scope.launch {
            try {
                stopAllPlayback()
                val tmp = File(appCtx.filesDir, "backing_track.tmp")
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_TRACK_BYTES) throw IllegalArgumentException("File too big (max 150 MB)")
                            out.write(buf, 0, n)
                        }
                    }
                } ?: throw IllegalArgumentException("Can't open that file")
                // Make sure Android can actually decode it before replacing the old one.
                val ex = android.media.MediaExtractor()
                val ok = try {
                    ex.setDataSource(tmp.path)
                    (0 until ex.trackCount).any {
                        ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    }
                } finally { ex.release() }
                if (!ok) { tmp.delete(); throw IllegalArgumentException("That file has no playable audio") }
                trackFile.delete()
                tmp.renameTo(trackFile)
                val name = queryName(uri) ?: "backing track"
                prefs.edit().putString("track_name", name).apply()
                val length = readDuration()
                withContext(Dispatchers.Main) {
                    trackName = name; durationMs = length; positionMs = 0L; trackStatus = "Loaded $name"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { trackStatus = e.message ?: "Couldn't load that file" }
            }
        }
    }

    fun clearTrack() {
        stopAllPlayback()
        trackFile.delete()
        prefs.edit().remove("track_name").apply()
        trackName = null
        trackStatus = ""
        durationMs = 0L
        positionMs = 0L
    }

    fun updateTrackVolume(v: Float) { trackVolume = v.coerceIn(0f, 1f); backing.volume = trackVolume }
    fun saveTrackVolume() { prefs.edit().putFloat("track_vol", trackVolume).apply() }
    fun setSyncOffset(ms: Int) { syncOffsetMs = ms.coerceIn(-300, 500) }
    fun saveSyncOffset() { prefs.edit().putInt("sync_offset", syncOffsetMs).apply() }

    /** Stops playback and recording; a playing song keeps its position so it can resume. */
    private fun stopAllPlayback() {
        if (isPlaying) positionMs = currentPosition()
        playGeneration++
        playClock = 0L
        playJob?.cancel()
        backing.stop()
        isPlaying = false
        isRecording = false
    }

    /**
     * Starts the song and returns the elapsedRealtime at which it began sounding,
     * or the current time if there is no song / it failed to start.
     */
    private suspend fun startBacking(startMs: Long = 0L): Long {
        if (trackName == null || !trackFile.exists()) return SystemClock.elapsedRealtime()
        val started = CompletableDeferred<Long>()
        backing.start(trackFile, startMs, { t -> started.complete(t) }, { started.complete(-1L) })
        val t = started.await()
        if (t < 0) {
            withContext(Dispatchers.Main) { trackStatus = "Couldn't play that file" }
            return SystemClock.elapsedRealtime()
        }
        val lat = backing.latencyMs
        withContext(Dispatchers.Main) { autoLatencyMs = lat }
        return t
    }

    /** How late the song is heard compared with when it was written; hits are timed against what the player heard. */
    private fun heardDelayMs(): Long = if (trackName != null) (backing.latencyMs + syncOffsetMs).toLong() else 0L

    /**
     * The song is heard [BackingTrack.latencyMs] after it is written, a drum hit [DrumEngine.outputLatencyMs] after.
     * Firing drums that much later (or earlier) when replaying keeps them on the beat of the song.
     */
    private fun playbackLeadMs(): Long {
        val song = backing.latencyMs
        val drums = engine.outputLatencyMs
        return if (song > 0 && drums > 0) (song - drums).coerceIn(-50, 250).toLong() else 0L
    }

    private val recorded = mutableListOf<Triple<Long, Int, Float>>()

    // Studio: 16-step pattern, loop playback and global send effects.
    val sequencerSteps = mutableStateListOf<Boolean>().apply { repeat(16) { add(false) } }
    var sequencerPad by mutableIntStateOf(10)
    var sequencerRunning by mutableStateOf(false)
        private set
    var overdubEnabled by mutableStateOf(false)
    var reverbAmount by mutableStateOf(prefs.getFloat("fx_reverb", 0.12f))
        private set
    var delayAmount by mutableStateOf(prefs.getFloat("fx_delay", 0f))
        private set
    var midiChannel by mutableIntStateOf(prefs.getInt("midi_channel", 10).coerceIn(1,16))
        private set
    private var sequencerJob: Job? = null

    fun toggleStep(step: Int) { if (step in 0..15) sequencerSteps[step] = !sequencerSteps[step] }
    fun undoLastHit() { if (recorded.isNotEmpty()) recorded.removeAt(recorded.lastIndex) }
    fun quantizeRecording(subdivision: Int = 4) {
        val grid = (60_000.0 / metroBpm / subdivision.coerceAtLeast(1)).toLong().coerceAtLeast(1L)
        for (i in recorded.indices) { val e=recorded[i]; recorded[i]=Triple(((e.first + grid/2) / grid) * grid,e.second,e.third) }
        recorded.sortBy { it.first }
    }
    fun selectSequencerPad(id: Int) { sequencerPad = id.coerceIn(0, pads.lastIndex) }
    fun setReverb(v: Float) { reverbAmount=v.coerceIn(0f,0.8f); engine.setEffects(reverbAmount,delayAmount); prefs.edit().putFloat("fx_reverb",reverbAmount).apply() }
    fun setDelay(v: Float) { delayAmount=v.coerceIn(0f,0.7f); engine.setEffects(reverbAmount,delayAmount); prefs.edit().putFloat("fx_delay",delayAmount).apply() }
    fun updateMidiChannel(v: Int) { midiChannel=v.coerceIn(1,16); prefs.edit().putInt("midi_channel",midiChannel).apply() }

    fun startSequencer() {
        if (sequencerRunning) { sequencerRunning=false; sequencerJob?.cancel(); return }
        sequencerRunning=true
        sequencerJob=scope.launch {
            var step=0
            while (sequencerRunning) {
                if (sequencerSteps[step]) fire(sequencerPad, 0.85f)
                val beatMs=60_000.0/metroBpm
                delay((beatMs/4.0).toLong().coerceAtLeast(1L))
                step=(step+1)%16
            }
        }
    }

    fun exportMidi(uri: Uri) { val events=recorded.toList().map { StudioTools.Event(it.first,it.second,it.third) }; appCtx.contentResolver.openOutputStream(uri)?.use { StudioTools.writeMidi(it,events,pads.toList(),metroBpm,midiChannel-1) } }
    fun exportWav(uri: Uri) { val events=recorded.toList().map { StudioTools.Event(it.first,it.second,it.third) }; appCtx.contentResolver.openOutputStream(uri)?.use { StudioTools.writeWav(it,events,pads.toList(),metroBpm) } }

    fun saveKitPreset(name: String) {
        val safe=name.trim().take(32).ifBlank { "My Kit" }
        val obj=org.json.JSONObject()
        prefs.all.forEach { (k,v) -> when(v) { is String -> obj.put(k,v); is Int -> obj.put(k,v); is Long -> obj.put(k,v); is Float -> obj.put(k,v.toDouble()); is Boolean -> obj.put(k,v); is Set<*> -> obj.put(k,org.json.JSONArray(v)) } }
        File(appCtx.filesDir,"preset_${safe.replace(Regex("[^A-Za-z0-9_-]"),"_")}.json").writeText(obj.toString())
        kitPresetStatus="Saved preset: $safe"
    }
    var kitPresetStatus by mutableStateOf("")
        private set
    fun loadKitPreset(name: String) {
        val file=File(appCtx.filesDir,"preset_${name.replace(Regex("[^A-Za-z0-9_-]"),"_")}.json")
        if (!file.exists()) { kitPresetStatus="Preset not found"; return }
        try { val obj=org.json.JSONObject(file.readText()); val edit=prefs.edit().clear(); obj.keys().forEach { k -> val v=obj.get(k); when(v) { is String -> edit.putString(k,v); is Int -> edit.putInt(k,v); is Long -> edit.putLong(k,v); is Double -> edit.putFloat(k,v.toFloat()); is Boolean -> edit.putBoolean(k,v) } }; edit.apply(); kitPresetStatus="Loaded $name — reopen app to apply all settings" }
        catch(e:Exception) { kitPresetStatus="Couldn't load preset: ${e.message}" }
    }
    fun availableKitPresets(): List<String> = appCtx.filesDir.listFiles()?.mapNotNull { f -> if(f.name.startsWith("preset_") && f.name.endsWith(".json")) f.name.removePrefix("preset_").removeSuffix(".json") else null } ?: emptyList()
    private var recordStart = 0L
    private var playJob: Job? = null

    init {
        midi.connect()
        buildPads()
        pads.forEach { gains.add(prefs.getFloat("pad${it.id}_gain", 1f)) }
        master = prefs.getFloat("master_gain", 1f)
        gains.forEachIndexed { i, g -> engine.setGain(i, g) }
        engine.setMaster(master)
        engine.setEffects(reverbAmount, delayAmount)
        pads.forEach { params.add(loadParams(it)) }
        pads.forEach {
            val name = prefs.getString("pad${it.id}_wav", null)
            customNames.add(if (name != null && sampleFile(it.id).exists()) name else null)
        }
        val snapshot = params.toList()
        val customSnapshot = customNames.toList()
        val padSnapshot = pads.toList()
        scope.launch {
            padSnapshot.forEach {
                if (customSnapshot[it.id] != null) {
                    try { samples[it.id] = readSample(it.id) } catch (e: Exception) { }
                }
                engine.setSound(it.id, renderPad(it.id, snapshot[it.id]))
            }
        }
    }


    // ---------- metronome ----------

    private val mainHandler = Handler(Looper.getMainLooper())
    private val metronome = Metronome { beat -> mainHandler.post { metroBeat = beat } }

    var metroBpm by mutableStateOf(prefs.getInt("metro_bpm", 100).coerceIn(METRO_MIN, METRO_MAX))
        private set
    var metroBeats by mutableStateOf(prefs.getInt("metro_beats", 4).coerceIn(1, 8))
        private set
    var metroVolume by mutableStateOf(prefs.getFloat("metro_vol", 0.8f).coerceIn(0f, 1f))
        private set
    var metroRunning by mutableStateOf(false)
        private set
    /** Beat currently sounding (0 = first beat of the bar), -1 when stopped. */
    var metroBeat by mutableIntStateOf(-1)
        private set

    private val tapTimes = ArrayList<Long>()

    init {
        metronome.bpm = metroBpm
        metronome.beats = metroBeats
        metronome.volume = metroVolume
    }

    fun toggleMetronome() {
        if (metroRunning) stopMetronome() else {
            metronome.start()
            metroRunning = true
        }
    }

    fun stopMetronome() {
        metronome.stop()
        metroRunning = false
        metroBeat = -1
    }

    fun updateMetroBpm(v: Int) {
        metroBpm = v.coerceIn(METRO_MIN, METRO_MAX)
        metronome.bpm = metroBpm
        prefs.edit().putInt("metro_bpm", metroBpm).apply()
    }

    fun nudgeMetroBpm(delta: Int) = updateMetroBpm(metroBpm + delta)

    fun updateMetroBeats(n: Int) {
        metroBeats = n.coerceIn(1, 8)
        metronome.beats = metroBeats
        prefs.edit().putInt("metro_beats", metroBeats).apply()
    }

    fun updateMetroVolume(v: Float) {
        metroVolume = v.coerceIn(0f, 1f)
        metronome.volume = metroVolume
    }

    fun saveMetroVolume() {
        prefs.edit().putFloat("metro_vol", metroVolume).apply()
    }

    /** Tap four or so times in rhythm; the tempo follows the average gap. A pause of 2 s starts over. */
    fun tapTempo() {
        val now = SystemClock.elapsedRealtime()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2000) tapTimes.clear()
        tapTimes.add(now)
        while (tapTimes.size > 5) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            val avg = (tapTimes.last() - tapTimes.first()).toDouble() / (tapTimes.size - 1)
            if (avg > 0) updateMetroBpm((60000.0 / avg).roundToInt())
        }
    }

    // ---------- touch strength ----------

    var touchOn by mutableStateOf(prefs.getBoolean("touch_on", true))
        private set
    /** 0 = every hit full volume, 1 = lightest taps are very quiet. */
    var touchStrength by mutableStateOf(prefs.getFloat("touch_str", 0.7f).coerceIn(0f, 1f))
        private set
    /** What the screen is reporting, shown in the Dynamics panel so you can tell if it works on your phone. */
    var touchSource by mutableStateOf("waiting for taps")
        private set

    private var pLo = 0f
    private var pHi = 0f
    private var sLo = 0f
    private var sHi = 0f
    private var touchCount = 0

    fun updateTouchOn(on: Boolean) {
        touchOn = on
        prefs.edit().putBoolean("touch_on", on).apply()
    }

    fun updateTouchStrength(v: Float) {
        touchStrength = v.coerceIn(0f, 1f)
    }

    fun saveTouchStrength() {
        prefs.edit().putFloat("touch_str", touchStrength).apply()
    }

    fun resetTouchCalibration() {
        touchCount = 0
        touchSource = "waiting for taps"
    }

    /**
     * Turns one finger-down into a hit volume (0..1). Phones differ a lot, so the range of pressure
     * (or, if the screen has no pressure, finger contact size) is learned from your own taps:
     * your lightest taps map to quiet, your hardest to full volume.
     * If the screen reports no variation at all, every hit stays at full volume.
     */
    fun touchVelocity(pressure: Float, size: Float): Float {
        if (!touchOn) return 1f
        touchCount++
        if (touchCount == 1) {
            pLo = pressure; pHi = pressure; sLo = size; sHi = size
        } else {
            // the learned range slowly relaxes, so a single odd tap doesn't distort it forever
            pLo = if (pressure < pLo) pressure else pLo + (pressure - pLo) * 0.01f
            pHi = if (pressure > pHi) pressure else pHi + (pressure - pHi) * 0.01f
            sLo = if (size < sLo) size else sLo + (size - sLo) * 0.01f
            sHi = if (size > sHi) size else sHi + (size - sHi) * 0.01f
        }
        if (touchCount < 6) return 1f // still learning your range
        val pSpread = pHi - pLo
        val sSpread = sHi - sLo
        val n: Float
        val src: String
        if (pSpread > 0.04f) {
            n = (pressure - pLo) / pSpread
            src = "pressure"
        } else if (sSpread > 0.015f) {
            n = (size - sLo) / sSpread
            src = "finger size"
        } else {
            if (touchSource != "no variation detected") touchSource = "no variation detected"
            return 1f
        }
        if (touchSource != src) touchSource = src
        val shaped = n.coerceIn(0f, 1f).pow(2f.pow(1f - 2f * touchCurve)) // curve 0.5 = linear
        return (1f - touchStrength * 0.9f * (1f - shaped)).coerceIn(0.05f, 1f)
    }

    // ---------- dynamics: curve, soft timbre, ghost notes, accents ----------

    /** 0 = you have to hit harder for loud sounds, 0.5 = linear, 1 = loud sounds come easily. */
    var touchCurve by mutableStateOf(prefs.getFloat("touch_curve", 0.5f).coerceIn(0f, 1f))
        private set
    /** Soft hits get a darker, shorter sound instead of only being quieter. */
    var softTimbre by mutableStateOf(prefs.getBoolean("soft_timbre", true))
        private set
    /** Velocity (0..1) of a ghost note, played while the GHOST button is held. */
    var ghostLevel by mutableStateOf(prefs.getFloat("ghost_level", 0.3f).coerceIn(0.1f, 0.6f))
        private set
    /** Held-down modifier buttons on the kit. */
    var ghostHeld by mutableStateOf(false)
    var accentHeld by mutableStateOf(false)
    /** Velocity of the last pad hit, shown in the Dynamics panel. */
    var lastHitText by mutableStateOf("")
        private set
    var lastVel by mutableStateOf(0f)
        private set

    init { engine.setDynamicTimbre(softTimbre) }

    fun updateTouchCurve(v: Float) { touchCurve = v.coerceIn(0f, 1f) }
    fun saveTouchCurve() { prefs.edit().putFloat("touch_curve", touchCurve).apply() }

    fun updateSoftTimbre(on: Boolean) {
        softTimbre = on
        engine.setDynamicTimbre(on)
        prefs.edit().putBoolean("soft_timbre", on).apply()
    }

    fun updateGhostLevel(v: Float) { ghostLevel = v.coerceIn(0.1f, 0.6f) }
    fun saveGhostLevel() { prefs.edit().putFloat("ghost_level", ghostLevel).apply() }

    /**
     * Velocity for one finger-down on a pad: a fixed soft level while GHOST is held, full while ACCENT is held,
     * otherwise from touch pressure / finger size.
     */
    fun padVelocity(pressure: Float, size: Float): Float {
        val v = when {
            ghostHeld -> ghostLevel
            accentHeld -> 1f
            else -> touchVelocity(pressure, size)
        }
        lastVel = v
        lastHitText = "Last hit: ${(v * 127f).roundToInt()} / 127" + if (ghostHeld) " (ghost)" else if (accentHeld) " (accent)" else ""
        return v
    }

    // ---------- playing ----------

    // ---------- 3D cymbal motion: where and how hard each pad was last struck ----------

    var cymbal3d by mutableStateOf(prefs.getBoolean("cymbal3d", true))
        private set
    fun updateCymbal3d(on: Boolean) { cymbal3d = on; prefs.edit().putBoolean("cymbal3d", on).apply() }

    private val pendingStrike = ConcurrentHashMap<Int, Pair<Float, Float>>()
    private val strikes = ConcurrentHashMap<Int, Pair<Float, Float>>()
    private val strikeVels = ConcurrentHashMap<Int, Float>()

    /** The touch layer reports where on pad [id] the finger landed, as -1..1 from its centre. */
    fun noteStrike(id: Int, nx: Float, ny: Float) { pendingStrike[id] = nx to ny }
    fun strikeOf(id: Int): Pair<Float, Float> = strikes[id] ?: (0f to 0f)
    fun strikeVelOf(id: Int): Float = strikeVels[id] ?: 1f

    // ---------- side buttons (GHOST / ACCENT / ROLL): what shows, where, how big ----------

    var railOn by mutableStateOf(prefs.getBoolean("rail_on", true))
        private set
    var railGhost by mutableStateOf(prefs.getBoolean("rail_ghost", true))
        private set
    var railAccent by mutableStateOf(prefs.getBoolean("rail_accent", true))
        private set
    var railRoll by mutableStateOf(prefs.getBoolean("rail_roll", true))
        private set
    var railRight by mutableStateOf(prefs.getBoolean("rail_right", false))
        private set
    var railSmall by mutableStateOf(prefs.getBoolean("rail_small", false))
        private set

    fun updateRailOn(on: Boolean) { railOn = on; prefs.edit().putBoolean("rail_on", on).apply() }
    fun updateRailGhost(on: Boolean) { railGhost = on; prefs.edit().putBoolean("rail_ghost", on).apply() }
    fun updateRailAccent(on: Boolean) { railAccent = on; prefs.edit().putBoolean("rail_accent", on).apply() }
    fun updateRailRoll(on: Boolean) { railRoll = on; prefs.edit().putBoolean("rail_roll", on).apply() }
    fun updateRailRight(on: Boolean) { railRight = on; prefs.edit().putBoolean("rail_right", on).apply() }
    fun updateRailSmall(on: Boolean) { railSmall = on; prefs.edit().putBoolean("rail_small", on).apply() }

    // ---------- roll: hold a pad and it keeps playing ----------

    var rollEnabled by mutableStateOf(prefs.getBoolean("roll_on", true))
        private set
    /** How long a finger has to stay on a pad before the roll starts (ms). */
    var rollDelayMs by mutableIntStateOf(prefs.getInt("roll_delay", 350).coerceIn(1, 800))
        private set
    /** Roll speed in hits per second. */
    var rollRate by mutableIntStateOf(prefs.getInt("roll_rate", 14).coerceIn(6, 24))
        private set
    /** 0 = steady, 1 = build up (crescendo), 2 = fade out. */
    var rollShape by mutableIntStateOf(prefs.getInt("roll_shape", 1).coerceIn(0, 2))
        private set
    /** Slight random timing and volume, and the "weaker hand" alternates, so it sounds played by a person. */
    var rollHumanize by mutableStateOf(prefs.getBoolean("roll_human", true))
        private set
    var rollGroups by mutableIntStateOf(prefs.getInt("roll_groups", ROLL_SNARE or ROLL_TOM or ROLL_CYMBAL))
        private set

    fun updateRollEnabled(on: Boolean) { rollEnabled = on; prefs.edit().putBoolean("roll_on", on).apply() }
    fun updateRollDelay(ms: Int) { rollDelayMs = ms.coerceIn(1, 800) }
    fun updateRollRate(r: Int) { rollRate = r.coerceIn(6, 24) }
    fun saveRoll() { prefs.edit().putInt("roll_delay", rollDelayMs).putInt("roll_rate", rollRate).apply() }
    fun updateRollShape(i: Int) { rollShape = i.coerceIn(0, 2); prefs.edit().putInt("roll_shape", rollShape).apply() }
    fun updateRollHumanize(on: Boolean) { rollHumanize = on; prefs.edit().putBoolean("roll_human", on).apply() }
    fun toggleRollGroup(bit: Int, on: Boolean) {
        rollGroups = if (on) rollGroups or bit else rollGroups and bit.inv()
        prefs.edit().putInt("roll_groups", rollGroups).apply()
    }

    private fun rollGroupOf(id: Int): Int {
        val p = pads.getOrNull(id) ?: return 0
        return when (p.type) {
            PadType.SNARE, PadType.LOW_SNARE, PadType.SNARE_RIM, PadType.LOW_SNARE_RIM -> ROLL_SNARE
            PadType.KICK -> ROLL_KICK
            PadType.CLOSED_HAT, PadType.OPEN_HAT -> ROLL_HAT
            PadType.CRASH, PadType.CRASH2, PadType.SPLASH, PadType.RIDE -> ROLL_CYMBAL
            else -> ROLL_TOM
        }
    }

    fun rollAllowed(id: Int): Boolean = rollEnabled && (rollGroups and rollGroupOf(id)) != 0

    /**
     * Runs while a finger stays on pad [id]: waits for the hold time, then keeps hitting the pad until the
     * coroutine is cancelled (finger lifted). [startVel] is the velocity of the first touch.
     */
    suspend fun runRoll(id: Int, startVel: Float, onTick: () -> Unit) {
        delay(rollDelayMs.toLong())
        val t0 = SystemClock.elapsedRealtime()
        var next = t0.toDouble()
        var n = 0
        while (true) {
            val elapsed = (SystemClock.elapsedRealtime() - t0).toFloat()
            // GHOST / ACCENT can be held in the middle of a roll
            val base = when {
                ghostHeld -> ghostLevel
                accentHeld -> 1f
                else -> startVel
            }
            val shaped = when (rollShape) {
                1 -> base * (0.45f + 0.55f * (elapsed / 1500f).coerceAtMost(1f))
                2 -> base * (1f - 0.65f * (elapsed / 2000f).coerceAtMost(1f))
                else -> base
            }
            var vel = shaped
            if (rollHumanize) {
                vel *= (0.9f + Random.nextFloat() * 0.2f)
                if (n % 2 == 1) vel *= 0.93f // the other hand is a little weaker
            }
            hit(id, vel.coerceIn(0.05f, 1f))
            onTick()
            n++
            var interval = 1000.0 / rollRate
            if (rollHumanize) interval *= 0.93 + Random.nextDouble() * 0.14
            next += interval
            delay((next - SystemClock.elapsedRealtime()).toLong().coerceAtLeast(1L))
        }
    }

    /** Called on finger-down. */
    fun hit(id: Int, vel: Float = 1f) {
        fire(id, vel)
        if (isRecording) recorded.add(Triple((SystemClock.elapsedRealtime() - recordStart - heardDelayMs()).coerceAtLeast(0L), id, vel))
    }

    private fun fire(id: Int, vel: Float = 1f) {
        val pad = pads.getOrNull(id) ?: return
        if (pad.type == PadType.CLOSED_HAT) pads.forEach { if (it.type == PadType.OPEN_HAT) engine.stop(it.id) } // hi-hat choke
        engine.trigger(id, vel)
        val midiVel = (gains[id] * master * vel * 127f).roundToInt().coerceIn(0, 127)
        if (midiVel > 0) midi.hit(pad.type, midiVel, midiChannel - 1) // mixer volume and touch strength also scale MIDI velocity
        // Hits that did not come from a touch (roll, playback, preview) strike near the last spot, with a little drift.
        val spot = pendingStrike.remove(id) ?: strikes[id]?.let { p ->
            (p.first * 0.7f + (Random.nextFloat() - 0.5f) * 0.5f).coerceIn(-1f, 1f) to
                (p.second * 0.7f + (Random.nextFloat() - 0.5f) * 0.5f).coerceIn(-1f, 1f)
        } ?: ((Random.nextFloat() - 0.5f) to (Random.nextFloat() - 0.5f))
        strikes[id] = spot
        strikeVels[id] = vel
        hits.tryEmit(id)
    }

    /** Plays a pad without recording it (used by the mixer). */
    fun preview(id: Int) = fire(id)

    // ---------- mixer ----------

    fun setGain(id: Int, v: Float) {
        val g = v.coerceIn(0f, 1f)
        gains[id] = g
        engine.setGain(id, g)
    }

    fun changeMaster(v: Float) {
        master = v.coerceIn(0f, 1f)
        engine.setMaster(master)
    }

    fun saveMixer() {
        val e = prefs.edit()
        gains.forEachIndexed { i, g -> e.putFloat("pad${i}_gain", g) }
        e.putFloat("master_gain", master).apply()
    }

    fun resetMixer() {
        pads.forEach { setGain(it.id, 1f) }
        changeMaster(1f)
        saveMixer()
    }

    // ---------- customizing ----------

    /** Live slider update (no audio rebuild yet). */
    fun setParams(id: Int, p: SoundParams) {
        params[id] = p
    }

    /** Rebuilds the pad's sound from its current params, saves it and plays a preview. */
    fun commit(id: Int, preview: Boolean = true) {
        val p = params[id]
        saveParams(id, p)
        scope.launch {
            engine.setSound(id, renderPad(id, p))
            if (preview) fire(id)
        }
    }

    fun applyPreset(id: Int, p: SoundParams) {
        params[id] = p.copy(decay = p.decay.coerceIn(0.3f, 2f), pitchSemitones = p.pitchSemitones.coerceIn(-12f, 12f))
        commit(id)
    }

    fun resetPad(id: Int) {
        removeWav(id)
        params[id] = SoundParams.defaultFor(pads[id].type)
        commit(id)
    }

    fun resetAll() {
        pads.forEach {
            removeWav(it.id)
            params[it.id] = SoundParams.defaultFor(it.type)
            commit(it.id, preview = false)
        }
    }

    // ---------- kit layout (move / resize / remove / add) ----------

    /** Pad is really on the kit. A rim zone counts as active when the drum it belongs to is. */
    fun isActive(p: Pad): Boolean =
        if (p.hidden) pads.firstOrNull { it.rimId == p.id }?.enabled == true else p.enabled

    /** Drag: moves a pad by (dx, dy) in kit units. */
    fun movePad(id: Int, dx: Float, dy: Float) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(cx = p.cx + dx, cy = p.cy + dy).clamped()
    }

    fun resizePad(id: Int, r: Float) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(r = r.coerceIn(DrumKit.MIN_R, DrumKit.MAX_R)).clamped()
    }

    private fun Pad.clamped(): Pad {
        val m = r * 0.4f
        return copy(cx = cx.coerceIn(m, DrumKit.REF_W - m), cy = cy.coerceIn(m, DrumKit.REF_H - m))
    }

    /** Saves position / size / on-off of one pad. Call when a drag, pinch or slider ends. */
    fun saveLayout(id: Int) {
        val p = pads.getOrNull(id) ?: return
        val k = "pad${id}_"
        prefs.edit()
            .putFloat(k + "cx", p.cx).putFloat(k + "cy", p.cy).putFloat(k + "r", p.r)
            .putBoolean(k + "on", p.enabled)
            .apply()
    }

    fun removePad(id: Int) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(enabled = false)
        engine.stop(id)
        if (p.rimId >= 0) engine.stop(p.rimId)
        saveLayout(id)
    }

    fun restorePad(id: Int) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(enabled = true).clamped()
        layoutStatus = ""
        saveLayout(id)
    }

    /** Adds a brand-new pad of this type in the emptiest spot. Returns its id, or -1 if the kit is full. */
    fun addPad(type: PadType): Int {
        val rimType = when (type) {
            PadType.SNARE -> PadType.SNARE_RIM
            PadType.LOW_SNARE -> PadType.LOW_SNARE_RIM
            else -> null
        }
        if (pads.size + (if (rimType != null) 2 else 1) > DrumKit.MAX_PADS) {
            layoutStatus = "The kit is full (max ${DrumKit.MAX_PADS} pads)."
            return -1
        }
        layoutStatus = ""
        val st = DrumKit.styleFor(type)
        val (x, y, r) = findSpot(st.r)
        val label = uniqueLabel(st.label)
        val rimId = if (rimType != null) createPad(rimType, "$label RIM", st.color, x, y, r, hidden = true, rimId = -1) else -1
        return createPad(type, label, st.color, x, y, r, hidden = false, rimId = rimId)
    }

    private fun uniqueLabel(base: String): String {
        if (pads.none { it.label == base }) return base
        var n = 2
        while (pads.any { it.label == "$base $n" }) n++
        return "$base $n"
    }

    /** Emptiest free spot (closest to the middle) for a pad of radius r; shrinks the pad if the kit is crowded. */
    private fun findSpot(r0: Float): Triple<Float, Float, Float> {
        val live = pads.filter { !it.hidden && it.enabled }
        var r = r0.coerceIn(DrumKit.MIN_R, DrumKit.MAX_R)
        for (attempt in 0 until 5) {
            var bx = -1f
            var by = -1f
            var best = Float.MAX_VALUE
            var y = r
            while (y <= DrumKit.REF_H - r) {
                var x = r
                while (x <= DrumKit.REF_W - r) {
                    if (live.all { hypot(x - it.cx, y - it.cy) >= r + it.r + 6f }) {
                        val score = hypot(x - DrumKit.REF_W / 2f, y - DrumKit.REF_H / 2f)
                        if (score < best) { best = score; bx = x; by = y }
                    }
                    x += 25f
                }
                y += 25f
            }
            if (bx >= 0f) return Triple(bx, by, r)
            r = (r * 0.8f).coerceAtLeast(DrumKit.MIN_R)
        }
        return Triple(DrumKit.REF_W / 2f, DrumKit.REF_H / 2f, r)
    }

    private fun createPad(
        type: PadType, label: String, color: Color,
        cx: Float, cy: Float, r: Float, hidden: Boolean, rimId: Int
    ): Int {
        val id = pads.size
        clearPadPrefs(id)
        val st = DrumKit.styleFor(type)
        pads.add(Pad(id, label, type, cx, cy, r, color, st.isCymbal, st.head, hidden = hidden, rimId = rimId))
        gains.add(1f)
        val p = SoundParams.defaultFor(type)
        params.add(p)
        customNames.add(null)
        engine.setGain(id, 1f)
        val k = "pad${id}_"
        prefs.edit()
            .putString(k + "type", type.name).putString(k + "label", label)
            .putInt(k + "color", color.toArgb()).putInt(k + "rim", rimId).putBoolean(k + "hidden", hidden)
            .putFloat(k + "cx", cx).putFloat(k + "cy", cy).putFloat(k + "r", r).putBoolean(k + "on", true)
            .putInt("extra_count", id + 1 - DrumKit.DEFAULT_COUNT)
            .apply()
        scope.launch { engine.setSound(id, renderPad(id, p)) }
        return id
    }

    /** Back to the factory kit: default positions and sizes, every factory pad on, added pads deleted. */
    fun resetLayout() {
        layoutStatus = ""
        while (pads.size > DrumKit.DEFAULT_COUNT) {
            val id = pads.size - 1
            engine.remove(id)
            samples.remove(id)
            try { sampleFile(id).delete() } catch (e: Exception) { }
            skins.remove(id)
            try { skinFile(id).delete() } catch (e: Exception) { }
            pads.removeAt(id)
            gains.removeAt(id)
            params.removeAt(id)
            customNames.removeAt(id)
            clearPadPrefs(id)
        }
        val e = prefs.edit()
        e.putInt("extra_count", 0)
        DrumKit.defaults.forEach {
            pads[it.id] = withSavedAppearance(it)
            val k = "pad${it.id}_"
            e.remove(k + "cx").remove(k + "cy").remove(k + "r").remove(k + "on")
        }
        e.apply()
        pads.toList().forEach { if (it.rimId >= 0) syncRim(it.id) }
    }

    private fun clearPadPrefs(id: Int) {
        val prefix = "pad${id}_"
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { e.remove(it) }
        e.apply()
    }

    /** Applies the colours / label the user picked in the Look menu (if any) on top of a pad. */
    private fun withSavedAppearance(p: Pad): Pad {
        val k = "pad${p.id}_"
        return p.copy(
            color = Color(prefs.getInt(k + "acolor", p.color.toArgb())),
            head = Color(prefs.getInt(k + "ahead", p.head.toArgb())),
            shown = prefs.getString(k + "ashown", p.shown) ?: p.shown,
            showText = prefs.getBoolean(k + "atext", true)
        )
    }

    private fun withSavedLayout(p0: Pad): Pad {
        val p = withSavedAppearance(p0)
        val k = "pad${p.id}_"
        return p.copy(
            cx = prefs.getFloat(k + "cx", p.cx),
            cy = prefs.getFloat(k + "cy", p.cy),
            r = prefs.getFloat(k + "r", p.r),
            enabled = prefs.getBoolean(k + "on", p.enabled)
        )
    }

    /** Factory pads (with any saved layout) followed by the pads the user added. */
    private fun buildPads() {
        DrumKit.defaults.forEach { pads.add(withSavedLayout(it)) }
        val extra = prefs.getInt("extra_count", 0)
        for (n in 0 until extra) {
            val id = DrumKit.DEFAULT_COUNT + n
            val k = "pad${id}_"
            val type = try { PadType.valueOf(prefs.getString(k + "type", "") ?: "") } catch (e: Exception) { null } ?: break
            val st = DrumKit.styleFor(type)
            val base = Pad(
                id = id,
                label = prefs.getString(k + "label", st.label) ?: st.label,
                type = type,
                cx = DrumKit.REF_W / 2f, cy = DrumKit.REF_H / 2f, r = st.r,
                color = Color(prefs.getInt(k + "color", st.color.toArgb())),
                isCymbal = st.isCymbal, head = st.head,
                rimId = prefs.getInt(k + "rim", -1),
                hidden = prefs.getBoolean(k + "hidden", false)
            )
            pads.add(withSavedLayout(base))
        }
        pads.toList().forEach { if (it.rimId >= 0) syncRim(it.id) }
    }

    // ---------- appearance (colours, labels, stage) ----------

    /** Colour of the spotlight glow behind the kit. */
    var stageSpot by mutableStateOf(Color(prefs.getInt("look_spot", DrumKit.DEFAULT_SPOT.toArgb())))
        private set
    /** Colour of the mat the kit sits on. */
    var stageMat by mutableStateOf(Color(prefs.getInt("look_mat", DrumKit.DEFAULT_MAT.toArgb())))
        private set
    /** Bumped when a reset changes values the Look menu's text field is showing. */
    var lookVersion by mutableIntStateOf(0)
        private set

    /** A rim zone has no look of its own; it follows the drum it belongs to (it shows up as a mixer knob). */
    private fun syncRim(id: Int) {
        val p = pads.getOrNull(id) ?: return
        if (p.rimId < 0) return
        val rim = pads.getOrNull(p.rimId) ?: return
        pads[p.rimId] = rim.copy(color = p.color)
    }

    /** Rim (drums) / band (cymbals) colour. Live; call [saveLook] when the user lets go. */
    fun setPadColor(id: Int, c: Color) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(color = c)
        syncRim(id)
    }

    fun setPadHead(id: Int, c: Color) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(head = c)
    }

    fun setPadText(id: Int, text: String) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(shown = text.take(12))
        saveLook(id)
    }

    fun setPadTextVisible(id: Int, on: Boolean) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = p.copy(showText = on)
        saveLook(id)
    }

    fun saveLook(id: Int) {
        val p = pads.getOrNull(id) ?: return
        val k = "pad${id}_"
        prefs.edit()
            .putInt(k + "acolor", p.color.toArgb())
            .putInt(k + "ahead", p.head.toArgb())
            .putString(k + "ashown", p.shown)
            .putBoolean(k + "atext", p.showText)
            .apply()
    }

    private fun defaultLookOf(p: Pad): Pad {
        val f = DrumKit.defaults.getOrNull(p.id)
        if (f != null) return p.copy(color = f.color, head = f.head, shown = f.shown, showText = true)
        val st = DrumKit.styleFor(p.type)
        return p.copy(color = st.color, head = st.head, shown = p.label, showText = true)
    }

    private fun clearLookPrefs(e: android.content.SharedPreferences.Editor, id: Int) {
        val k = "pad${id}_"
        e.remove(k + "acolor").remove(k + "ahead").remove(k + "ashown").remove(k + "atext").remove(k + "askinround")
    }

    /** Puts one pad's colours and label back to how it came. */
    fun resetPadLook(id: Int) {
        val p = pads.getOrNull(id) ?: return
        pads[id] = defaultLookOf(p)
        syncRim(id)
        val e = prefs.edit()
        clearLookPrefs(e, id)
        e.apply()
        removePadPicture(id)
        lookVersion++
    }

    /** Every pad, the spotlight and the mat back to the factory look. */
    fun resetLook() {
        val e = prefs.edit()
        pads.toList().forEach {
            if (it.hidden) return@forEach
            pads[it.id] = defaultLookOf(it)
            clearLookPrefs(e, it.id)
        }
        pads.toList().forEach { if (it.rimId >= 0) syncRim(it.id) }
        stageSpot = DrumKit.DEFAULT_SPOT
        stageMat = DrumKit.DEFAULT_MAT
        e.remove("look_spot").remove("look_mat")
        e.apply()
        removeAllPictures()
        lookVersion++
    }

    /** Recolours the whole kit and the stage. Labels are left alone. */
    fun applyTheme(t: LookTheme) {
        if (t.factory) {
            // keep any custom labels, only the colours go back
            val labels = pads.toList().associate { it.id to (it.shown to it.showText) }
            resetLook()
            labels.forEach { (id, v) ->
                val p = pads.getOrNull(id) ?: return@forEach
                if (p.hidden) return@forEach
                pads[id] = p.copy(shown = v.first, showText = v.second)
                saveLook(id)
            }
            return
        }
        var i = 0
        pads.toList().forEach { p ->
            if (p.hidden) return@forEach
            val rim = t.colors[i % t.colors.size]
            i++
            val head = if (p.type == PadType.KICK) lerp(t.head, Color.Black, 0.4f) else t.head
            pads[p.id] = p.copy(color = rim, head = head)
            syncRim(p.id)
            saveLook(p.id)
        }
        stageSpot = t.spot
        stageMat = t.mat
        saveStage()
    }

    fun updateStageSpot(c: Color) { stageSpot = c; saveStage() }
    fun updateStageMat(c: Color) { stageMat = c; saveStage() }

    private fun saveStage() {
        prefs.edit().putInt("look_spot", stageSpot.toArgb()).putInt("look_mat", stageMat.toArgb()).apply()
    }

    // ---------- pictures (skins) ----------

    /** Picture on each pad, by pad id. A pad with no entry is drawn with the painted look. */
    val skins = mutableStateMapOf<Int, PadSkin>()

    /** Picture behind the kit (null = the colour stage). */
    var stageBg by mutableStateOf<ImageBitmap?>(null)
        private set

    /** Progress / error text for picture loading. */
    var skinStatus by mutableStateOf("")
        private set

    private fun skinDir(): File = File(appCtx.filesDir, "skins").apply { mkdirs() }
    private fun skinFile(id: Int): File = File(skinDir(), "pad$id.png")
    private fun bgFile(): File = File(skinDir(), "stage_bg.jpg")

    init {
        // Load saved pictures in the background, then show them.
        val ids = pads.map { it.id }
        scope.launch {
            ids.forEach { id ->
                val f = skinFile(id)
                if (!f.exists()) return@forEach
                val bmp = try { BitmapFactory.decodeFile(f.path) } catch (e: Exception) { null } ?: return@forEach
                val round = prefs.getBoolean("pad${id}_askinround", true)
                withContext(Dispatchers.Main) { skins[id] = PadSkin(bmp.asImageBitmap(), round) }
            }
            val bf = bgFile()
            if (bf.exists()) {
                val bmp = try { BitmapFactory.decodeFile(bf.path) } catch (e: Exception) { null }
                if (bmp != null) withContext(Dispatchers.Main) { stageBg = bmp.asImageBitmap() }
            }
        }
    }

    /** Decodes, honours the photo's rotation, centre-crops to a square and shrinks to at most [max] px. */
    private fun decodeSquare(bytes: ByteArray, max: Int = 512): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        var bmp = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        val deg = try {
            when (android.media.ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f
                3 -> 180f
                8 -> 270f
                else -> 0f
            }
        } catch (e: Exception) { 0f }
        if (deg != 0f) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
        }
        val side = minOf(bmp.width, bmp.height)
        val sq = if (bmp.width == bmp.height) bmp
        else Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        return if (side > max) Bitmap.createScaledBitmap(sq, max, max, true) else sq
    }

    /** Decodes a wide picture for the stage backdrop (no crop), at most [maxW] px wide. */
    private fun decodeWide(bytes: ByteArray, maxW: Int = 1600): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxW) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        return if (bmp.width > maxW) {
            Bitmap.createScaledBitmap(bmp, maxW, (bmp.height * (maxW.toFloat() / bmp.width)).roundToInt(), true)
        } else bmp
    }

    private fun saveSkinFile(id: Int, bmp: Bitmap, round: Boolean) {
        FileOutputStream(skinFile(id)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        prefs.edit().putBoolean("pad${id}_askinround", round).apply()
    }

    private fun saveBgFile(bmp: Bitmap) {
        FileOutputStream(bgFile()).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }

    /** Puts a picture from the gallery / files on one pad. */
    fun loadPadPicture(id: Int, uri: Uri) {
        if (pads.getOrNull(id) == null) return
        skinStatus = "Loading..."
        scope.launch {
            try {
                val bytes = appCtx.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                    ?: throw IllegalArgumentException("Can't open that file")
                val bmp = decodeSquare(bytes) ?: throw IllegalArgumentException("That file isn't a picture")
                saveSkinFile(id, bmp, true)
                withContext(Dispatchers.Main) {
                    skins[id] = PadSkin(bmp.asImageBitmap(), true)
                    // the picture replaces the lettering, so the label goes away (can be turned back on)
                    pads[id] = pads[id].copy(showText = false)
                    saveLook(id)
                    skinStatus = "Picture set on ${pads[id].label}"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { skinStatus = e.message ?: "Couldn't load that picture" }
            }
        }
    }

    fun togglePictureRound(id: Int, round: Boolean) {
        val sk = skins[id] ?: return
        skins[id] = PadSkin(sk.image, round)
        prefs.edit().putBoolean("pad${id}_askinround", round).apply()
    }

    fun removePadPicture(id: Int) {
        val hadPicture = skins.containsKey(id)
        skins.remove(id)
        if (hadPicture) {
            // painted look is back, so bring the label back too
            pads.getOrNull(id)?.let { pads[id] = it.copy(showText = true) }
            prefs.edit().putBoolean("pad${id}_atext", true).apply()
        }
        try { skinFile(id).delete() } catch (e: Exception) { }
        prefs.edit().remove("pad${id}_askinround").apply()
    }

    fun loadStageBackground(uri: Uri) {
        skinStatus = "Loading..."
        scope.launch {
            try {
                val bytes = appCtx.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                    ?: throw IllegalArgumentException("Can't open that file")
                val bmp = decodeWide(bytes) ?: throw IllegalArgumentException("That file isn't a picture")
                saveBgFile(bmp)
                withContext(Dispatchers.Main) { stageBg = bmp.asImageBitmap(); skinStatus = "Background set" }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { skinStatus = e.message ?: "Couldn't load that picture" }
            }
        }
    }

    fun removeStageBackground() {
        stageBg = null
        try { bgFile().delete() } catch (e: Exception) { }
    }

    /** Every pad picture and the background go away; the painted look comes back. */
    fun removeAllPictures() {
        skins.keys.toList().forEach { removePadPicture(it) }
        removeStageBackground()
        skinStatus = ""
    }

    /** Which picture file(s) of a kit pack suit a pad type. Two entries = left / right variants. */
    private fun packNames(type: PadType): List<String> = when (type) {
        PadType.KICK -> listOf("kickl", "kickr")
        PadType.SNARE -> listOf("snare")
        PadType.LOW_SNARE -> listOf("tom1")
        PadType.TOM, PadType.TOM_HIGH, PadType.TOM_MID, PadType.TOM_LOW -> listOf("tom2")
        PadType.FLOOR_TOM -> listOf("floorl", "floorr")
        PadType.CLOSED_HAT -> listOf("closehhl", "closehhr")
        PadType.OPEN_HAT -> listOf("tom3") // in these packs the open hi-hat picture is stored as tom3
        PadType.CRASH -> listOf("crashl", "crashr")
        PadType.CRASH2 -> listOf("crashr", "crashl")
        PadType.SPLASH -> listOf("crashm")
        PadType.RIDE -> listOf("ride")
        else -> emptyList()
    }

    /** Reads every usable picture out of a .realdrum kit (or a .zip holding one) into [out], keyed by lower-case file name. */
    private fun readPack(input: InputStream, out: MutableMap<String, ByteArray>, depth: Int) {
        ZipInputStream(input).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.isDirectory) continue
                val base = e.name.substringAfterLast('/').substringAfterLast('\\').lowercase()
                when {
                    (base.endsWith(".realdrum") || base.endsWith(".zip")) && depth < 2 ->
                        readPack(ByteArrayInputStream(readLimited(zin)), out, depth + 1)
                    (base.endsWith(".png") || base.endsWith(".jpg") || base.endsWith(".jpeg")) &&
                        !base.contains("reflector") && !base.startsWith("thumbnail") && !base.startsWith("motion") ->
                        out[base] = readLimited(zin)
                }
            }
        }
    }

    /**
     * Applies a Real Drum style kit (.realdrum, or a .zip containing one): one picture per drum / cymbal
     * plus the background. Pictures go on matching pads by type; sounds in the pack are not used.
     */
    fun importKitPack(uri: Uri) {
        skinStatus = "Importing..."
        scope.launch {
            try {
                val files = HashMap<String, ByteArray>()
                appCtx.contentResolver.openInputStream(uri)?.use { readPack(it, files, 0) }
                    ?: throw IllegalArgumentException("Can't open that file")
                if (files.isEmpty()) throw IllegalArgumentException("No pictures found in that file")

                val seen = HashMap<PadType, Int>()
                val newSkins = HashMap<Int, Bitmap>()
                pads.toList().forEach { pad ->
                    if (pad.hidden) return@forEach
                    val names = packNames(pad.type)
                    if (names.isEmpty()) return@forEach
                    val n = seen.getOrDefault(pad.type, 0)
                    seen[pad.type] = n + 1
                    val bytes = files[names[n % names.size] + ".png"] ?: return@forEach
                    val bmp = decodeSquare(bytes) ?: return@forEach
                    saveSkinFile(pad.id, bmp, false)
                    newSkins[pad.id] = bmp
                }
                val bgBytes = files["fundo2x.jpg"] ?: files["fundo.jpg"]
                val bg = bgBytes?.let { decodeWide(it) }
                if (bg != null) saveBgFile(bg)
                if (newSkins.isEmpty() && bg == null) throw IllegalArgumentException("That kit has no pictures this app can use")

                val name = (queryName(uri) ?: "kit").substringBeforeLast('.')
                withContext(Dispatchers.Main) {
                    newSkins.forEach { (id, bmp) ->
                        skins[id] = PadSkin(bmp.asImageBitmap(), false)
                        val p = pads[id]
                        pads[id] = p.copy(showText = false) // the pictures already carry their own lettering
                        saveLook(id)
                    }
                    if (bg != null) stageBg = bg.asImageBitmap()
                    lookVersion++
                    skinStatus = "Applied $name: ${newSkins.size} pads" + if (bg != null) " + background" else ""
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { skinStatus = e.message ?: "Couldn't import that kit" }
            }
        }
    }

    // ---------- custom WAV sounds ----------

    private fun renderPad(id: Int, p: SoundParams): ShortArray {
        val sample = samples[id]
        return if (sample != null) DrumSynth.renderSample(sample, p)
        else DrumSynth.render(pads[id].type, p)
    }

    /** Puts decoded sound [pcm] on pad [id], resets that pad's sound knobs and saves it. */
    private suspend fun installSample(id: Int, pcm: ShortArray, name: String) {
        writeSample(id, pcm)
        samples[id] = pcm
        val p = params[id].copy(pitchSemitones = 0f, decay = 1f, tone = 0.5f)
        prefs.edit().putString("pad${id}_wav", name).apply()
        withContext(Dispatchers.Main) {
            params[id] = p
            customNames[id] = name
        }
        saveParams(id, p)
        engine.setSound(id, renderPad(id, p))
    }

    /** Loads a sound file (.wav, .mp3, .m4a, .ogg, .flac ...) picked by the user onto a pad. */
    fun loadWav(id: Int, uri: Uri) {
        if (pads.getOrNull(id) == null) return
        wavStatus = "Loading..."
        scope.launch {
            try {
                val bytes = appCtx.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                    ?: throw IllegalArgumentException("Can't open that file")
                val pcm = SampleDecoder.decode(bytes)
                val name = queryName(uri) ?: "sample"
                installSample(id, pcm, name)
                withContext(Dispatchers.Main) { wavStatus = "Loaded $name" }
                fire(id)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { wavStatus = e.message ?: "Couldn't load that file" }
            }
        }
    }

    /** Guesses which kind of pad a sound file belongs to from its file name (kick.wav, Snare_01.mp3 ...). */
    private fun padTypeForName(fileName: String): PadType? {
        val n = fileName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
        val words = n.split(" ")
        fun has(vararg k: String) = k.any { key -> words.any { it == key || it.startsWith(key) } }
        return when {
            has("kick", "bd", "bassdrum", "bass") -> PadType.KICK
            has("splash") -> PadType.SPLASH
            has("crash") -> if (n.contains("2") || has("right")) PadType.CRASH2 else PadType.CRASH
            has("ride") -> PadType.RIDE
            has("hihat", "hat", "hh", "closedhat") && (has("open", "oh") || n.contains("open")) -> PadType.OPEN_HAT
            has("hihat", "hat", "hh", "closedhat") -> PadType.CLOSED_HAT
            has("oh") -> PadType.OPEN_HAT
            has("floor", "ft") -> PadType.FLOOR_TOM
            has("tom") && (has("high", "hi") || n.contains("1")) -> PadType.TOM_HIGH
            has("tom") && (has("mid") || n.contains("2")) -> PadType.TOM_MID
            has("tom") && (has("low") || n.contains("3")) -> PadType.TOM_LOW
            has("tom") -> PadType.TOM
            has("snare", "sd", "snr") -> if (has("low")) PadType.LOW_SNARE else PadType.SNARE
            else -> null
        }
    }

    /**
     * Gives the kit new sounds from several files at once. Each file goes on the pad(s) it belongs to,
     * judged from its name (kick, snare, hihat, open hat, tom, floor, crash, ride, splash).
     */
    fun importSoundKit(uris: List<Uri>) {
        if (uris.isEmpty()) return
        wavStatus = "Importing ${uris.size} files..."
        scope.launch {
            var padsDone = 0
            val skipped = ArrayList<String>()
            val doneTypes = HashSet<PadType>()
            for (uri in uris) {
                val name = queryName(uri) ?: "sample"
                try {
                    val type = padTypeForName(name)
                    if (type == null || type in doneTypes) { skipped.add(name); continue }
                    val bytes = appCtx.contentResolver.openInputStream(uri)?.use { readLimited(it) }
                        ?: throw IllegalArgumentException("Can't open that file")
                    val pcm = SampleDecoder.decode(bytes)
                    pads.toList().filter { it.type == type && !it.hidden && it.enabled }.forEach {
                        installSample(it.id, pcm, name)
                        padsDone++
                    }
                    doneTypes.add(type)
                } catch (e: Exception) {
                    skipped.add(name)
                }
            }
            withContext(Dispatchers.Main) {
                wavStatus = if (padsDone == 0) "No file matched a pad. Name files like kick, snare, hihat, open hat, tom, floor, crash, ride."
                else "Sounds set on $padsDone pads" + if (skipped.isNotEmpty()) " (skipped: ${skipped.joinToString(", ")})" else ""
            }
        }
    }

    /** Goes back to the built-in synth sound for this pad. */
    fun clearWav(id: Int) {
        removeWav(id)
        wavStatus = ""
        commit(id)
    }

    private fun removeWav(id: Int) {
        samples.remove(id)
        customNames[id] = null
        prefs.edit().remove("pad${id}_wav").apply()
        try { sampleFile(id).delete() } catch (e: Exception) { }
    }

    private fun sampleFile(id: Int): File = File(File(appCtx.filesDir, "wav").apply { mkdirs() }, "pad$id.pcm")

    private fun writeSample(id: Int, pcm: ShortArray) {
        val buf = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.asShortBuffer().put(pcm)
        sampleFile(id).writeBytes(buf.array())
    }

    private fun readSample(id: Int): ShortArray {
        val bytes = sampleFile(id).readBytes()
        val out = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    private fun readLimited(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_FILE_BYTES) throw IllegalArgumentException("File too big (max 40 MB)")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun queryName(uri: Uri): String? = try {
        appCtx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null }

    private companion object {
        const val MAX_FILE_BYTES = 40 * 1024 * 1024
        const val MAX_TRACK_BYTES = 150L * 1024 * 1024
        const val METRO_MIN = 30
        const val METRO_MAX = 250
    }

    // ---------- record / play ----------

    fun toggleRecord() {
        if (isRecording) {
            isRecording = false
            backing.stop()
        } else {
            stopAllPlayback()
            positionMs = 0L
            if (!overdubEnabled) recorded.clear()
            recordStart = SystemClock.elapsedRealtime()
            isRecording = true
            if (trackName != null) {
                // The song's first sound is time zero, so drums and song line up when played back.
                scope.launch {
                    val t = startBacking()
                    if (isRecording) recordStart = t
                }
            }
        }
    }

    /** Play / pause: the backing track plus any recorded drums, from [positionMs]. */
    fun togglePlay() {
        if (isPlaying) {
            stopAllPlayback()
            return
        }
        if (isRecording) { isRecording = false; backing.stop() }
        val events = recorded.toList()
        val hasTrack = trackName != null
        if (events.isEmpty() && !hasTrack) return
        val from = positionMs
        val generation = ++playGeneration
        playFrom = from
        playClock = 0L
        isPlaying = true
        playJob = scope.launch {
            var ticker: Job? = null
            try {
                val start = startBacking(from)
                if (generation != playGeneration) return@launch
                playClock = start
                ticker = launch {
                    while (generation == playGeneration) {
                        positionMs = currentPosition()
                        delay(100)
                    }
                }
                val lead = playbackLeadMs()
                for ((t, id, v) in events) {
                    if (t < from) continue
                    val wait = t - from + lead - (SystemClock.elapsedRealtime() - start)
                    if (wait > 0) delay(wait)
                    fire(id, v)
                }
                if (hasTrack) while (backing.isPlaying) delay(100) // let the song finish
                ticker.cancel()
                if (generation == playGeneration) positionMs = 0L // finished: rewind
            } finally {
                ticker?.cancel()
                // An old job must not stop the playback that replaced it (seek / restart).
                if (generation == playGeneration) {
                    backing.stop()
                    playClock = 0L
                    isPlaying = false
                }
            }
        }
    }

    // ---------- persistence ----------

    private fun loadParams(pad: Pad): SoundParams {
        val d = SoundParams.defaultFor(pad.type)
        val k = "pad${pad.id}_"
        return SoundParams(
            pitchSemitones = prefs.getFloat(k + "pitch", d.pitchSemitones),
            decay = prefs.getFloat(k + "decay", d.decay),
            tone = prefs.getFloat(k + "tone", d.tone),
            mix = prefs.getFloat(k + "mix", d.mix),
            volume = prefs.getFloat(k + "vol", d.volume)
        )
    }

    private fun saveParams(id: Int, p: SoundParams) {
        val k = "pad${id}_"
        prefs.edit()
            .putFloat(k + "pitch", p.pitchSemitones)
            .putFloat(k + "decay", p.decay)
            .putFloat(k + "tone", p.tone)
            .putFloat(k + "mix", p.mix)
            .putFloat(k + "vol", p.volume)
            .apply()
    }

    /** Runs when the activity is finished for good: stop work and release every AudioTrack. */
    override fun onCleared() {
        playJob?.cancel()
        backing.stop()
        keepAlive.stop()
        metronome.stop()
        scope.cancel()
        engine.release()
        midi.close()
        super.onCleared()
    }
}
