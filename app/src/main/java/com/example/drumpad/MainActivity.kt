package com.example.drumpad

import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.hypot

class MainActivity : ComponentActivity() {

    private val vm: DrumViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (CrashViewer.setup(this)) return
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Full-screen immersive
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                DrumApp(vm)
            }
        }
    }
    // Compose doesn't expose finger size, so read pressure and size here and let the pad
    // touch handler pick them up in the same event.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val a = ev.actionMasked
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            val i = ev.actionIndex
            TouchInfo.pressure = ev.getPressure(i)
            TouchInfo.size = ev.getSize(i)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground() // Bluetooth keep-alive
    }

    override fun onStop() {
        vm.onBackground() // no click track / backing track left running behind another app
        super.onStop()
    }

    // AudioTracks are released in DrumViewModel.onCleared(), which runs when the app is closed for good.
}

/** Pressure and contact size of the most recent finger-down, written by MainActivity.dispatchTouchEvent. */
object TouchInfo {
    @Volatile var pressure = 1f
    @Volatile var size = 0f
}

// ------------------------------------------------------------------ screen

private enum class Panel { NONE, SOUNDS, MIXER, LAYOUT, METRO, LOOK, SETTINGS, DYNAMICS, ROLL, STUDIO }

@Composable
fun DrumApp(vm: DrumViewModel) {
    var panel by remember { mutableStateOf(Panel.NONE) }
    var selected by remember { mutableIntStateOf(0) }
    var confirmReset by remember { mutableStateOf(false) }
    var trackOpen by remember { mutableStateOf(false) }
    var lookSel by remember { mutableIntStateOf(8) }
    var editSel by remember { mutableIntStateOf(8) }
    val midiExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")) { uri -> if (uri != null) vm.exportMidi(uri) }
    val wavExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri -> if (uri != null) vm.exportWav(uri) }

    // Only one panel is open at a time; tapping its button again closes it.
    fun toggle(p: Panel) { panel = if (panel == p) Panel.NONE else p }
    val panelOpen = panel == Panel.SOUNDS
    val mixerOpen = panel == Panel.MIXER
    val layoutOpen = panel == Panel.LAYOUT
    val metroOpen = panel == Panel.METRO
    val lookOpen = panel == Panel.LOOK
    val settingsOpen = panel == Panel.SETTINGS
    val dynamicsOpen = panel == Panel.DYNAMICS
    val rollOpen = panel == Panel.ROLL

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        TopBar(
            vm = vm,
            mixerOpen = mixerOpen,
            metroOpen = metroOpen,
            settingsOpen = settingsOpen || dynamicsOpen || rollOpen,
            onMixer = { toggle(Panel.MIXER) },
            onMetro = { toggle(Panel.METRO) },
            onSettings = { toggle(Panel.SETTINGS) },
            onStudio = { toggle(Panel.STUDIO) }
        )
        if (trackOpen) TrackDialog(vm = vm, onClose = { trackOpen = false })
        if (panel == Panel.STUDIO) {
            StudioPanel(vm, onMidi = { midiExporter.launch("PocketDrums.mid") }, onWav = { wavExporter.launch("PocketDrums.wav") }, onClose = { panel = Panel.NONE })
        } else KitArea(
            vm = vm,
            panelOpen = panelOpen,
            selected = selected.coerceIn(0, vm.pads.lastIndex),
            onSelect = { selected = it },
            onClose = { panel = Panel.NONE },
            layoutOpen = layoutOpen,
            editSelected = editSel.coerceIn(0, vm.pads.lastIndex),
            onEditSelect = { editSel = it },
            onLayoutClose = { panel = Panel.NONE },
            mixerOpen = mixerOpen,
            onMixerClose = { panel = Panel.NONE },
            metroOpen = metroOpen,
            onMetroClose = { panel = Panel.NONE },
            lookOpen = lookOpen,
            lookSelected = lookSel,
            onLookSelect = { lookSel = it },
            onLookClose = { panel = Panel.NONE },
            settingsOpen = settingsOpen,
            onSettingsClose = { panel = Panel.NONE },
            dynamicsOpen = dynamicsOpen,
            onDynamicsClose = { panel = Panel.NONE },
            rollOpen = rollOpen,
            onRollClose = { panel = Panel.NONE },
            onOpenSounds = { panel = Panel.SOUNDS },
            onOpenDynamics = { panel = Panel.DYNAMICS },
            onOpenRoll = { panel = Panel.ROLL },
            onOpenLayout = { panel = Panel.LAYOUT },
            onOpenLook = { panel = Panel.LOOK },
            onOpenTrack = { panel = Panel.NONE; trackOpen = true },
            onResetSounds = { panel = Panel.NONE; confirmReset = true },
            onPadHit = { id ->
                if (panelOpen) selected = id
                // a rim hit belongs to the drum it sits on
                if (lookOpen) lookSel = vm.pads.firstOrNull { it.rimId == id }?.id ?: id
            },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset all sounds?") },
            text = { Text("Every pad goes back to its default synthesized sound.") },
            confirmButton = {
                TextButton(onClick = { vm.resetAll(); confirmReset = false }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun KitArea(
    vm: DrumViewModel,
    panelOpen: Boolean,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    layoutOpen: Boolean,
    editSelected: Int,
    onEditSelect: (Int) -> Unit,
    onLayoutClose: () -> Unit,
    mixerOpen: Boolean,
    onMixerClose: () -> Unit,
    metroOpen: Boolean,
    onMetroClose: () -> Unit,
    lookOpen: Boolean,
    lookSelected: Int,
    onLookSelect: (Int) -> Unit,
    onLookClose: () -> Unit,
    settingsOpen: Boolean,
    onSettingsClose: () -> Unit,
    dynamicsOpen: Boolean,
    onDynamicsClose: () -> Unit,
    rollOpen: Boolean,
    onRollClose: () -> Unit,
    onOpenSounds: () -> Unit,
    onOpenDynamics: () -> Unit,
    onOpenRoll: () -> Unit,
    onOpenLayout: () -> Unit,
    onOpenLook: () -> Unit,
    onOpenTrack: () -> Unit,
    onResetSounds: () -> Unit,
    onPadHit: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier) {
        Row(Modifier.fillMaxSize()) {
            if (!vm.railRight) ModifierRail(vm)
            DrumKitView(
                vm = vm,
                onPadHit = onPadHit,
                editMode = layoutOpen,
                editSelected = editSelected,
                onEditSelect = onEditSelect,
                // While editing, the kit shrinks to the left of the panel so every pad stays reachable.
                // The Look panel also shrinks the kit so you can watch the colours change.
                modifier = Modifier.weight(1f).fillMaxHeight().padding(
                    end = if (layoutOpen) LayoutPanelWidth else if (lookOpen) LookPanelWidth else 0.dp
                )
            )
            if (vm.railRight) ModifierRail(vm)
        }
        AnimatedVisibility(
            visible = panelOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            CustomizePanel(
                vm = vm,
                selected = selected,
                onSelect = onSelect,
                onClose = onClose
            )
        }
        AnimatedVisibility(
            visible = layoutOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            LayoutPanel(
                vm = vm,
                selected = editSelected,
                onSelect = onEditSelect,
                onClose = onLayoutClose
            )
        }
        AnimatedVisibility(
            visible = lookOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            LookPanel(
                vm = vm,
                selected = lookSelected,
                onSelect = onLookSelect,
                onClose = onLookClose
            )
        }
        AnimatedVisibility(
            visible = settingsOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            SettingsPanel(
                vm = vm,
                onClose = onSettingsClose,
                onOpenSounds = onOpenSounds,
                onOpenDynamics = onOpenDynamics,
                onOpenRoll = onOpenRoll,
                onOpenLayout = onOpenLayout,
                onOpenLook = onOpenLook,
                onOpenTrack = onOpenTrack,
                onResetSounds = onResetSounds
            )
        }
        AnimatedVisibility(
            visible = rollOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            RollPanel(vm = vm, onClose = onRollClose)
        }
        AnimatedVisibility(
            visible = dynamicsOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            DynamicsPanel(vm = vm, onClose = onDynamicsClose)
        }
        AnimatedVisibility(
            visible = metroOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()
        ) {
            MetronomePanel(vm = vm, onClose = onMetroClose)
        }
        AnimatedVisibility(
            visible = mixerOpen,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            MixerPanel(vm = vm, onClose = onMixerClose)
        }
    }
}

private val LayoutPanelWidth = 300.dp
private val LookPanelWidth = 340.dp
private val LookPink = Color(0xFFF472B6)
private val Sky = Color(0xFF38BDF8)
private val Ember = Color(0xFFFF7A3D)
private val Cream = Color(0xFFF3EBDD)
private val Ink = Color(0xFF0B0E14)
private val PanelBg = Color(0xF2111620)
private val Muted = Color(0xFF9AA3B2)
private val MetroYellow = Color(0xFFFACC15)
private val TrackPurple = Color(0xFFA78BFA)
private val RollRose = Color(0xFFFB7185)

/** Pocket Drums logo mark: a drum head seen from above, with a sound burst in the middle. */
@Composable
fun LogoMark(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val c = center
        // tile
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFF1B2130), Color(0xFF0A0D13))),
            cornerRadius = CornerRadius(r * 0.46f)
        )
        // rim
        drawCircle(
            Brush.sweepGradient(listOf(Color(0xFFFFB27A), Ember, Color(0xFFD9481C), Ember, Color(0xFFFFB27A)), center = c),
            r * 0.70f, c
        )
        // head
        drawCircle(Brush.radialGradient(listOf(Cream, Color(0xFFCFC5B2)), center = c, radius = r * 0.6f), r * 0.58f, c)
        drawCircle(Color(0xFF1A1F2B), r * 0.46f, c)
        // lugs
        for (i in 0 until 8) {
            val a = i * PI / 4.0 + PI / 8.0
            drawCircle(
                Cream, r * 0.028f,
                Offset(c.x + (cos(a) * r * 0.64f).toFloat(), c.y + (sin(a) * r * 0.64f).toFloat())
            )
        }
        // sound bars
        val heights = floatArrayOf(0.16f, 0.30f, 0.42f, 0.30f, 0.16f)
        val bw = r * 0.07f
        val gap = r * 0.115f
        heights.forEachIndexed { i, h ->
            val x = c.x + (i - 2) * gap
            val hh = r * h
            drawRoundRect(
                if (i == 2) Ember else Cream,
                topLeft = Offset(x - bw / 2f, c.y - hh / 2f),
                size = Size(bw, hh),
                cornerRadius = CornerRadius(bw / 2f)
            )
        }
    }
}

/** Slim column on the left edge, next to the kit (not on top of the pads): GHOST, ACCENT and the ROLL switch. */
@Composable
private fun ModifierRail(vm: DrumViewModel) {
    if (!vm.railOn || !(vm.railGhost || vm.railAccent || vm.railRoll)) return
    val bh = if (vm.railSmall) 50.dp else 66.dp
    Column(
        Modifier
            .fillMaxHeight()
            .width(if (vm.railSmall) 66.dp else 78.dp)
            .background(Color(0xFF0A0D13))
            .padding(horizontal = 7.dp),
        verticalArrangement = Arrangement.spacedBy(if (vm.railSmall) 8.dp else 12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (vm.railGhost) HoldButton("GHOST", vm.ghostHeld, Color(0xFF7DD3FC), Modifier.fillMaxWidth().height(bh)) { vm.ghostHeld = it }
        if (vm.railAccent) HoldButton("ACCENT", vm.accentHeld, Ember, Modifier.fillMaxWidth().height(bh)) { vm.accentHeld = it }
        if (vm.railRoll) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(bh)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (vm.rollEnabled) RollRose.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.08f))
                    .border(1.dp, if (vm.rollEnabled) RollRose else Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                    .clickable { vm.updateRollEnabled(!vm.rollEnabled) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ROLL", color = if (vm.rollEnabled) RollRose else Color(0xFFE5E7EB), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(if (vm.rollEnabled) "on" else "off", color = Muted, fontSize = 10.sp)
                }
            }
        }
    }
}

/** A button that is active only while a finger is held on it, so the other hand can keep playing pads. */
@Composable
private fun HoldButton(label: String, active: Boolean, color: Color, modifier: Modifier, onHold: (Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) color.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, if (active) color else Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    hold(true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        hold(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) color else Color(0xFFE5E7EB), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BarButton(
    label: String,
    color: Color,
    active: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Row(
        Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(if (active) color.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (active) color else Color.White.copy(alpha = 0.10f), RoundedCornerShape(19.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        icon()
        Text(label, color = if (active) color else Color(0xFFE5E7EB), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TopBar(
    vm: DrumViewModel,
    mixerOpen: Boolean,
    metroOpen: Boolean,
    settingsOpen: Boolean,
    onMixer: () -> Unit,
    onMetro: () -> Unit,
    onSettings: () -> Unit,
    onStudio: () -> Unit
) {
    val recording = vm.isRecording
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(
        initialValue = 1f, targetValue = 0.35f,
        animationSpec = InfiniteRepeatableSpec(tween(650), RepeatMode.Reverse),
        label = "recPulse"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF131824), Color(0xFF080B12))))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LogoMark(38.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Row {
                Text("POCKET", color = Cream, fontSize = 17.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                Text(" DRUMS", color = Ember, fontSize = 17.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            }
            Text("synth drum kit", color = Muted, fontSize = 10.sp)
        }
        Spacer(Modifier.width(12.dp))

        // Playing tools stay on the bar; everything about setting the kit up lives under the gear.
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarButton("Mixer", Color(0xFF22C55E), active = mixerOpen, onClick = onMixer) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.width
                    for (i in 0 until 3) {
                        val x = w * (0.2f + 0.3f * i)
                        drawLine(Color(0xFF22C55E), Offset(x, size.height * 0.1f), Offset(x, size.height * 0.9f),
                            strokeWidth = 2.5f, cap = StrokeCap.Round)
                        drawCircle(Cream, w * 0.1f, Offset(x, size.height * (0.7f - 0.2f * i)))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            BarButton("Metro", MetroYellow, active = metroOpen || vm.metroRunning, onClick = onMetro) {
                val beat = vm.metroBeat
                Canvas(Modifier.size(18.dp)) {
                    val w = size.width
                    val h = size.height
                    val body = Path().apply {
                        moveTo(w * 0.22f, h * 0.94f)
                        lineTo(w * 0.78f, h * 0.94f)
                        lineTo(w * 0.62f, h * 0.06f)
                        lineTo(w * 0.38f, h * 0.06f)
                        close()
                    }
                    drawPath(body, MetroYellow, style = Stroke(width = 2.2f))
                    // pendulum: upright when stopped, swings left/right with the beat
                    val tipX = when {
                        beat < 0 -> 0.5f
                        beat % 2 == 0 -> 0.34f
                        else -> 0.66f
                    }
                    drawLine(Cream, Offset(w * 0.5f, h * 0.84f), Offset(w * tipX, h * 0.18f),
                        strokeWidth = 2.2f, cap = StrokeCap.Round)
                }
            }
        }

        BarButton("Studio", Ember, active = false, onClick = onStudio) { Text("16", color = Cream, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(6.dp))
        BarButton(
            if (vm.isPlaying) "Pause" else "Play",
            Color(0xFF3B82F6), active = vm.isPlaying, onClick = { vm.togglePlay() }
        ) {
            Icon(
                Icons.Default.PlayArrow, contentDescription = "Play recording and backing track",
                tint = if (vm.isPlaying) Color(0xFF3B82F6) else Color(0xFF93C5FD),
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        BarButton(
            if (recording) "Stop" else "Rec",
            Color(0xFFEF4444), active = recording, onClick = { vm.toggleRecord() }
        ) {
            Canvas(Modifier.size(14.dp)) {
                if (recording) {
                    drawRoundRect(Color(0xFFEF4444).copy(alpha = pulse), cornerRadius = CornerRadius(size.minDimension * 0.18f))
                } else {
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFFF8A8A), Color(0xFFB91C1C))))
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        IconButton(onClick = onSettings) {
            Icon(
                Icons.Default.Settings, contentDescription = "Settings",
                tint = if (settingsOpen) Ember else Cream,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

// ------------------------------------------------------------------ studio workspace

@Composable
private fun StudioPanel(vm: DrumViewModel, onMidi: () -> Unit, onWav: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color(0xFF0B1018)).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("ELECTRONIC DRUM STUDIO", color = Cream, fontSize = 18.sp, fontWeight = FontWeight.Black); Text("Sequencer · Presets · Export · Effects", color = Muted, fontSize = 11.sp) }
            TextButton(onClick = onClose) { Text("CLOSE") }
        }
        Surface(color = Color(0xFF151D29), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("16-STEP SEQUENCER", color = Cream, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Button(onClick = { vm.startSequencer() }) { Text(if(vm.sequencerRunning) "STOP" else "PLAY LOOP") }
                }
                Text("Choose a pad, then tap steps to program a repeating pattern.", color = Muted, fontSize = 11.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    vm.pads.filter { !it.hidden && it.enabled }.forEach { pad ->
                        FilterChip(selected = vm.sequencerPad == pad.id, onClick = { vm.selectSequencerPad(pad.id) }, label = { Text(pad.label, fontSize = 10.sp) })
                    }
                }
                for (row in 0..1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (col in 0..7) {
                        val i=row*8+col
                        Box(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(7.dp)).background(if(vm.sequencerSteps[i]) Ember else Color(0xFF273244)).clickable { vm.toggleStep(i) }, contentAlignment = Alignment.Center) {
                            Text("${i+1}", color=if(vm.sequencerSteps[i]) Color.Black else Cream, fontWeight=FontWeight.Bold, fontSize=12.sp)
                        }
                    }
                }
            }
        }
        Surface(color = Color(0xFF151D29), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("KIT PRESET MANAGER", color = Cream, fontWeight = FontWeight.Bold)
                Text("Save your current app settings as a named preset. Loading applies saved preferences after restarting.", color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.saveKitPreset("My Kit") }, modifier = Modifier.weight(1f)) { Text("SAVE MY KIT") }
                    OutlinedButton(onClick = { vm.loadKitPreset("My_Kit") }, modifier = Modifier.weight(1f)) { Text("LOAD MY KIT") }
                }
                Text(vm.kitPresetStatus, color = Ember, fontSize = 11.sp)
                vm.availableKitPresets().forEach { name -> TextButton(onClick = { vm.loadKitPreset(name) }) { Text("Load $name") } }
            }
        }
        Surface(color = Color(0xFF151D29), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ADVANCED RECORDING", color = Cream, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Overdub mode", color=Cream); Text("Keep the previous take when recording again", color=Muted, fontSize=10.sp) }
                    Switch(checked=vm.overdubEnabled, onCheckedChange={vm.overdubEnabled=it})
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={ vm.undoLastHit() }, modifier=Modifier.weight(1f)) { Text("UNDO LAST HIT") }
                    OutlinedButton(onClick={ vm.quantizeRecording() }, modifier=Modifier.weight(1f)) { Text("QUANTIZE 1/16") }
                }
            }
        }
        Surface(color = Color(0xFF151D29), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AUDIO EFFECTS", color = Cream, fontWeight = FontWeight.Bold)
                Text("Room / reverb", color = Muted, fontSize = 12.sp); Slider(value=vm.reverbAmount, onValueChange=vm::setReverb, valueRange=0f..0.8f)
                Text("Delay", color = Muted, fontSize = 12.sp); Slider(value=vm.delayAmount, onValueChange=vm::setDelay, valueRange=0f..0.7f)
            }
        }
        Surface(color = Color(0xFF151D29), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("EXPORT & MIDI", color = Cream, fontWeight = FontWeight.Bold)
                Text("MIDI export preserves event timing and velocity. WAV export renders a synthesized preview mix of the recorded hits.", color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick=onMidi, modifier=Modifier.weight(1f)) { Text("EXPORT MIDI") }
                    Button(onClick=onWav, modifier=Modifier.weight(1f)) { Text("EXPORT WAV") }
                }
                Text("MIDI channel: ${vm.midiChannel}", color=Muted, fontSize=12.sp)
                Slider(value=vm.midiChannel.toFloat(), onValueChange={vm.updateMidiChannel(it.toInt().coerceIn(1,16))}, valueRange=1f..16f, steps=14)
                Text("Use channel 10 for General MIDI drum maps, or choose another channel for custom routing.", color=Muted, fontSize=10.sp)
            }
        }
    }
}

// ------------------------------------------------------------------ settings

@Composable
private fun SettingsRow(title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
        Text("›", color = Muted, fontSize = 22.sp)
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, color: Color, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Cream)
        )
    }
}

/** A row of mutually exclusive choices. */
@Composable
private fun Segmented(options: List<String>, selected: Int, color: Color, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, name ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) color.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                    .border(1.dp, if (on) color else Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center
            ) {
                Text(name, color = if (on) color else Color(0xFFE5E7EB), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SettingsPanel(
    vm: DrumViewModel,
    onClose: () -> Unit,
    onOpenSounds: () -> Unit,
    onOpenDynamics: () -> Unit,
    onOpenRoll: () -> Unit,
    onOpenLayout: () -> Unit,
    onOpenLook: () -> Unit,
    onOpenTrack: () -> Unit,
    onResetSounds: () -> Unit
) {
    val kitPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importSoundKit(uris)
    }
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(340.dp)
            .pointerInput(Unit) { detectTapGestures { } },
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Sounds, kit and audio", fontSize = 12.sp, color = Muted)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            SectionLabel("Sounds")
            SettingsRow("Edit pad sounds", "Pitch, decay, tone, load a WAV / MP3 on one pad", Ember, onOpenSounds)
            SettingsRow("Import sound kit", "Pick several WAV / MP3 files: kick, snare, hihat, tom, crash, ride...", Ember) {
                kitPicker.launch(arrayOf("audio/*", "application/octet-stream"))
            }
            if (vm.wavStatus.isNotEmpty()) Text(vm.wavStatus, fontSize = 12.sp, color = Color(0xFFF59E0B))

            SectionLabel("Kit")
            SettingsRow("Look", "Colors, labels, pictures, stage", LookPink, onOpenLook)
            SettingsRow("Layout", "Move, resize, add or remove pads", Sky, onOpenLayout)

            SectionLabel("Playing")
            SettingsRow("Dynamics", "Touch strength, ghost notes, accents", Sky, onOpenDynamics)
            SettingsRow("Roll", "Hold a pad to roll: speed, loudness, which pads", RollRose, onOpenRoll)

            SectionLabel("Side buttons")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ToggleRow("Show side buttons", "Hide them to give the kit the whole screen", vm.railOn, Ember) { vm.updateRailOn(it) }
                if (vm.railOn) {
                    ToggleRow("GHOST", "Hold to play quiet ghost notes", vm.railGhost, Color(0xFF7DD3FC)) { vm.updateRailGhost(it) }
                    ToggleRow("ACCENT", "Hold to play full-force hits", vm.railAccent, Ember) { vm.updateRailAccent(it) }
                    ToggleRow("ROLL", "Quick on/off switch for rolling", vm.railRoll, RollRose) { vm.updateRailRoll(it) }
                    Spacer(Modifier.height(6.dp))
                    Text("Side", color = Muted, fontSize = 11.sp)
                    Segmented(listOf("Left", "Right"), if (vm.railRight) 1 else 0, Ember) { vm.updateRailRight(it == 1) }
                    Spacer(Modifier.height(4.dp))
                    Text("Button size", color = Muted, fontSize = 11.sp)
                    Segmented(listOf("Normal", "Small"), if (vm.railSmall) 1 else 0, Ember) { vm.updateRailSmall(it == 1) }
                    Spacer(Modifier.height(6.dp))
                }
            }

            SectionLabel("Audio")
            SettingsRow(
                "Backing track",
                vm.trackName ?: "Play along with an MP3, Bluetooth sync",
                TrackPurple, onOpenTrack
            )

            SectionLabel("Reset")
            OutlinedButton(onClick = onResetSounds, modifier = Modifier.fillMaxWidth()) {
                Text("Reset all sounds to synth", color = Color(0xFFF59E0B))
            }
        }
    }
}

@Composable
private fun DynamicsPanel(vm: DrumViewModel, onClose: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(340.dp)
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches so pads underneath don't fire
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Dynamics", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Touch strength, ghost notes, accents", fontSize = 12.sp, color = Muted)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            // live meter of the last hit, so you can tune the settings below while tapping pads
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(vm.lastVel.coerceIn(0.02f, 1f))
                            .fillMaxHeight()
                            .background(if (vm.lastVel < vm.ghostLevel + 0.05f) Sky else Ember)
                    )
                }
                Text(
                    if (vm.lastHitText.isEmpty()) "Tap a pad to see its velocity" else vm.lastHitText,
                    fontSize = 11.sp, color = Muted
                )
            }

            // Touch strength
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Touch strength", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Hard taps sound loud, light taps sound soft", fontSize = 11.sp, color = Muted)
                    }
                    Switch(
                        checked = vm.touchOn,
                        onCheckedChange = { vm.updateTouchOn(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Ember, checkedThumbColor = Cream)
                    )
                }
                if (vm.touchOn) {
                    ParamSlider(
                        label = "Effect", valueText = "${(vm.touchStrength * 100).roundToInt()}%",
                        value = vm.touchStrength, range = 0f..1f,
                        onChange = { vm.updateTouchStrength(it) },
                        onDone = { vm.saveTouchStrength() }
                    )
                    ParamSlider(
                        label = "Curve", valueText = when {
                            vm.touchCurve < 0.4f -> "needs harder hits"
                            vm.touchCurve > 0.6f -> "loud more easily"
                            else -> "linear"
                        },
                        value = vm.touchCurve, range = 0f..1f,
                        onChange = { vm.updateTouchCurve(it) },
                        onDone = { vm.saveTouchCurve() }
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Darker tone for soft hits", color = Color.White, fontSize = 13.sp)
                            Text("Soft hits get shorter and duller, not only quieter", fontSize = 11.sp, color = Muted)
                        }
                        Switch(
                            checked = vm.softTimbre,
                            onCheckedChange = { vm.updateSoftTimbre(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Ember, checkedThumbColor = Cream)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Screen reports: ${vm.touchSource}", fontSize = 11.sp, color = Muted, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.resetTouchCalibration() }) { Text("Relearn", fontSize = 12.sp) }
                    }
                    if (vm.lastHitText.isNotEmpty()) Text(vm.lastHitText, fontSize = 11.sp, color = Muted)
                }
            }

            // Ghost notes
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Ghost notes and accents", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Hold GHOST (left side of the screen) to play any pad as a quiet ghost note, or ACCENT for a full-force hit, while your other hand plays.", fontSize = 11.sp, color = Muted)
                ParamSlider(
                    label = "Ghost note level", valueText = "${(vm.ghostLevel * 100).roundToInt()}%",
                    value = vm.ghostLevel, range = 0.1f..0.6f,
                    onChange = { vm.updateGhostLevel(it) },
                    onDone = { vm.saveGhostLevel() }
                )
            }
        }
    }
}

@Composable
private fun RollPanel(vm: DrumViewModel, onClose: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(340.dp)
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches so pads underneath don't fire
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Roll", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Keep a finger on a pad to roll", fontSize = 12.sp, color = Muted)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Roll on hold", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Same as the ROLL button on the left", fontSize = 11.sp, color = Muted)
                }
                Switch(
                    checked = vm.rollEnabled,
                    onCheckedChange = { vm.updateRollEnabled(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = RollRose, checkedThumbColor = Cream)
                )
            }

            ParamSlider(
                label = "Hold before rolling", valueText = "${vm.rollDelayMs} ms",
                value = vm.rollDelayMs.toFloat(), range = 1f..800f,
                onChange = { vm.updateRollDelay(it.roundToInt()) },
                onDone = { vm.saveRoll() }
            )
            ParamSlider(
                label = "Speed", valueText = "${vm.rollRate} hits / sec",
                value = vm.rollRate.toFloat(), range = 6f..24f,
                onChange = { vm.updateRollRate(it.roundToInt()) },
                onDone = { vm.saveRoll() }
            )

            SectionLabel("Loudness while rolling")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Steady", "Build up", "Fade out").forEachIndexed { i, name ->
                    val on = vm.rollShape == i
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) RollRose.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f))
                            .border(1.dp, if (on) RollRose else Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                            .clickable { vm.updateRollShape(i) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(name, color = if (on) RollRose else Color(0xFFE5E7EB), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Natural feel", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Slightly uneven timing and volume, like two hands", fontSize = 11.sp, color = Muted)
                }
                Switch(
                    checked = vm.rollHumanize,
                    onCheckedChange = { vm.updateRollHumanize(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = RollRose, checkedThumbColor = Cream)
                )
            }

            SectionLabel("Pads that roll")
            listOf(
                ROLL_SNARE to "Snares",
                ROLL_TOM to "Toms",
                ROLL_KICK to "Kicks",
                ROLL_HAT to "Hi-hats",
                ROLL_CYMBAL to "Cymbals"
            ).forEach { (bit, name) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = (vm.rollGroups and bit) != 0,
                        onCheckedChange = { vm.toggleRollGroup(bit, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = RollRose, checkedThumbColor = Cream)
                    )
                }
            }
            Text(
                "Tip: hold GHOST or ACCENT while rolling to change the volume in the middle of a roll.",
                fontSize = 11.sp, color = Muted
            )
        }
    }
}

// ------------------------------------------------------------------ kit + multi-touch

/** Index of the pad under [pos] (smallest distance to a centre wins), or -1. Optionally returns the 0..1 distance. */
private fun pickPad(pads: List<Pad>, pos: Offset, s: Float, offX: Float, offY: Float, outDist: FloatArray? = null): Int {
    var best = -1
    var bestD = 1f
    for (pad in pads) {
        if (pad.hidden || !pad.enabled) continue
        val dx = pos.x - (offX + pad.cx * s)
        val dy = pos.y - (offY + pad.cy * s)
        val d = sqrt(dx * dx + dy * dy) / (pad.r * s)
        if (d <= bestD) { bestD = d; best = pad.id }
    }
    if (outDist != null) outDist[0] = bestD
    return best
}

/** Animated state of one cymbal: tilt in two axes (degrees), a ripple from the strike point, and where/how hard it was hit. */
private class CymbalMotion {
    val tiltX = Animatable(0f)
    val tiltY = Animatable(0f)
    val ripple = Animatable(1f)
    var sx = 0f
    var sy = 0f
    var vel = 1f
}

/** How far (degrees) a full-force hit tips each kind of cymbal. */
private fun cymbalAmp(t: PadType): Float = when (t) {
    PadType.CRASH, PadType.CRASH2 -> 11f
    PadType.SPLASH -> 9f
    PadType.RIDE -> 7f
    PadType.OPEN_HAT -> 5f
    PadType.CLOSED_HAT -> 2f
    else -> 6f
}

@Composable
private fun DrumKitView(
    vm: DrumViewModel,
    onPadHit: (Int) -> Unit,
    editMode: Boolean,
    editSelected: Int,
    onEditSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val flashes = remember { HashMap<Int, Animatable<Float, AnimationVector1D>>() }
    fun flashOf(id: Int) = flashes.getOrPut(id) { Animatable(0f) }
    val motions = remember { HashMap<Int, CymbalMotion>() }
    fun motionOf(id: Int) = motions.getOrPut(id) { CymbalMotion() }
    val onHit by rememberUpdatedState(onPadHit)
    val onSelect by rememberUpdatedState(onEditSelect)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // Flash/scale animation for every sound that plays (touch, playback, preview)
    LaunchedEffect(vm) {
        vm.hits.collect { id ->
            launch {
                val f = flashOf(id)
                f.snapTo(1f)
                f.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
            }
            val hitPad = vm.pads.getOrNull(id)
            if (vm.cymbal3d && hitPad != null && hitPad.isCymbal) {
                val m = motionOf(id)
                val (sx, sy) = vm.strikeOf(id)
                val v = vm.strikeVelOf(id)
                m.sx = sx
                m.sy = sy
                m.vel = v
                val amp = cymbalAmp(hitPad.type) * (0.35f + 0.65f * v)
                // The edge nearest the strike dips; a damped spring swings it back, overshooting a few times.
                launch {
                    m.tiltX.snapTo((m.tiltX.value + sy * amp).coerceIn(-18f, 18f))
                    m.tiltX.animateTo(0f, spring(dampingRatio = 0.16f, stiffness = 90f))
                }
                launch {
                    m.tiltY.snapTo((m.tiltY.value - sx * amp).coerceIn(-18f, 18f))
                    m.tiltY.animateTo(0f, spring(dampingRatio = 0.16f, stiffness = 90f))
                }
                launch {
                    m.ripple.snapTo(0f)
                    m.ripple.animateTo(1f, tween(750, easing = LinearOutSlowInEasing))
                }
            }
            // Closing the hi-hat stops an open hi-hat from swinging
            if (hitPad != null && hitPad.type == PadType.CLOSED_HAT) {
                vm.pads.filter { it.type == PadType.OPEN_HAT }.forEach { open ->
                    motions[open.id]?.let { m ->
                        launch { m.tiltX.animateTo(0f, tween(90)) }
                        launch { m.tiltY.animateTo(0f, tween(90)) }
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val s = min(wPx / DrumKit.REF_W, hPx / DrumKit.REF_H)
        val offX = (wPx - DrumKit.REF_W * s) / 2f
        val offY = (hPx - DrumKit.REF_H * s) / 2f

        // Stage: dark backdrop with a soft spotlight, then the mat
        Canvas(Modifier.fillMaxSize()) {
            val bg = vm.stageBg
            if (bg != null) {
                // picture backdrop, scaled to cover the whole stage
                val k = max(size.width / bg.width, size.height / bg.height)
                val dw = (bg.width * k).roundToInt()
                val dh = (bg.height * k).roundToInt()
                drawImage(
                    bg,
                    srcOffset = IntOffset.Zero, srcSize = IntSize(bg.width, bg.height),
                    dstOffset = IntOffset(((size.width - dw) / 2f).roundToInt(), ((size.height - dh) / 2f).roundToInt()),
                    dstSize = IntSize(dw, dh),
                    filterQuality = FilterQuality.Medium
                )
                drawRect(Color.Black.copy(alpha = 0.15f))
                return@Canvas
            }
            drawRect(Brush.verticalGradient(listOf(Color(0xFF10141D), Color(0xFF07090E))))
            drawRect(
                Brush.radialGradient(
                    listOf(vm.stageSpot.copy(alpha = 0.25f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 0.45f),
                    radius = size.width * 0.5f
                )
            )
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(lerp(vm.stageMat, Color.White, 0.04f), lerp(vm.stageMat, Color.Black, 0.30f))
                ),
                topLeft = Offset(offX + 110f * s, offY),
                size = Size(2150f * s, DrumKit.REF_H * s),
                cornerRadius = CornerRadius(60f * s)
            )
            drawRoundRect(
                Color.White.copy(alpha = 0.06f),
                topLeft = Offset(offX + 110f * s, offY),
                size = Size(2150f * s, DrumKit.REF_H * s),
                cornerRadius = CornerRadius(60f * s),
                style = Stroke(2f)
            )
        }

        // Pads
        vm.pads.filter { !it.hidden && it.enabled }.sortedBy { it.z }.forEach { pad ->
            key(pad.id) {
                PadView(
                    pad = pad,
                    flash = flashOf(pad.id),
                    rimFlash = if (pad.rimId >= 0) flashOf(pad.rimId) else null,
                    motion = if (vm.cymbal3d && pad.isCymbal) motionOf(pad.id) else null,
                    skin = vm.skins[pad.id],
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (offX + (pad.cx - pad.r) * s).roundToInt(),
                                (offY + (pad.cy - pad.r) * s).roundToInt()
                            )
                        }
                        .size(with(density) { (pad.r * 2f * s).toDp() })
                )
            }
        }

        // Layout editor: outline every pad, highlight the selected one
        if (editMode) {
            Canvas(Modifier.fillMaxSize()) {
                vm.pads.forEach { pad ->
                    if (pad.hidden || !pad.enabled) return@forEach
                    val c = Offset(offX + pad.cx * s, offY + pad.cy * s)
                    if (pad.id == editSelected) {
                        drawCircle(Sky.copy(alpha = 0.16f), pad.r * s, c)
                        drawCircle(Sky, pad.r * s, c, style = Stroke(width = 5f))
                    } else {
                        drawCircle(
                            Color.White.copy(alpha = 0.40f), pad.r * s, c,
                            style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                        )
                    }
                }
            }
        }

        // Touch layer: ONE pointer handler for the whole kit.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(s, offX, offY, editMode) {
                    if (editMode) {
                        // Edit: touch a pad to select it, drag to move it, pinch with two fingers to resize it.
                        awaitEachGesture {
                            val first = awaitFirstDown(requireUnconsumed = false)
                            first.consume()
                            val id = pickPad(vm.pads, first.position, s, offX, offY)
                            if (id < 0) return@awaitEachGesture
                            onSelect(id)
                            do {
                                val event = awaitPointerEvent()
                                val down = event.changes.filter { it.pressed }
                                if (down.size >= 2) {
                                    val a = down[0]
                                    val b = down[1]
                                    val prev = (a.previousPosition - b.previousPosition).getDistance()
                                    val cur = (a.position - b.position).getDistance()
                                    if (prev > 8f && cur > 0f) vm.resizePad(id, vm.pads[id].r * (cur / prev))
                                } else if (down.size == 1) {
                                    val c = down[0]
                                    val delta = c.position - c.previousPosition
                                    if (delta != Offset.Zero) vm.movePad(id, delta.x / s, delta.y / s)
                                }
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                            vm.saveLayout(id)
                        }
                    } else {
                        // Play: a pad fires on finger DOWN, and every additional finger that lands
                        // while others are held fires too. The outer ring of a drum fires its rim sound.
                        // A finger that stays on a pad starts a roll (see the Roll menu).
                        val rolls = HashMap<androidx.compose.ui.input.pointer.PointerId, Job>()

                        fun fire(pos: Offset, ptr: androidx.compose.ui.input.pointer.PointerId) {
                            val dist = FloatArray(1)
                            var id = pickPad(vm.pads, pos, s, offX, offY, dist)
                            if (id >= 0) {
                                val hit = vm.pads[id]
                                if (hit.rimId >= 0 && dist[0] >= DrumKit.RIM_START) id = hit.rimId
                                val vel = vm.padVelocity(TouchInfo.pressure, TouchInfo.size)
                                vm.pads.getOrNull(id)?.let { tp ->
                                    vm.noteStrike(
                                        id,
                                        ((pos.x - (offX + tp.cx * s)) / (tp.r * s)).coerceIn(-1f, 1f),
                                        ((pos.y - (offY + tp.cy * s)) / (tp.r * s)).coerceIn(-1f, 1f)
                                    )
                                }
                                vm.hit(id, vel)
                                onHit(id)
                                if (vm.rollAllowed(id)) {
                                    val padId = id
                                    rolls.remove(ptr)?.cancel()
                                    rolls[ptr] = scope.launch { vm.runRoll(padId, vel) { onHit(padId) } }
                                }
                            }
                        }

                        awaitEachGesture {
                            val first = awaitFirstDown(requireUnconsumed = false)
                            first.consume()
                            val active = hashSetOf(first.id)
                            try {
                                fire(first.position, first.id)
                                do {
                                    val event = awaitPointerEvent()
                                    for (c in event.changes) {
                                        if (c.changedToDown() && active.add(c.id)) {
                                            fire(c.position, c.id)
                                            c.consume()
                                        } else if (!c.pressed) {
                                            active.remove(c.id)
                                            rolls.remove(c.id)?.cancel()
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            } finally {
                                rolls.values.forEach { it.cancel() }
                                rolls.clear()
                            }
                        }
                    }
                }
        )
    }
}

// ------------------------------------------------------------------ pad drawing

@Composable
private fun PadView(
    pad: Pad,
    flash: Animatable<Float, AnimationVector1D>,
    rimFlash: Animatable<Float, AnimationVector1D>?,
    motion: CymbalMotion?,
    skin: PadSkin?,
    modifier: Modifier
) {
    val paint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            textAlign = AndroidPaint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    Canvas(
        modifier.graphicsLayer {
            val k = 1f - 0.08f * flash.value
            scaleX = k
            scaleY = k
            if (motion != null) {
                rotationX = motion.tiltX.value
                rotationY = motion.tiltY.value
                cameraDistance = 14f * density
            }
        }
    ) {
        val r = size.minDimension / 2f
        val c = center
        if (skin != null) {
            val img = skin.image
            val draw = {
                drawImage(
                    img,
                    srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                    dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    filterQuality = FilterQuality.Medium
                )
            }
            if (skin.round) clipPath(Path().apply { addOval(Rect(c, r)) }) { draw() } else draw()
        } else if (pad.isCymbal) drawCymbal(c, r, pad.color) else drawDrum(c, r, pad.color, pad.head)

        if (pad.showText && pad.shown.isNotEmpty()) {
            paint.textSize = r * 0.2f
            // long custom names shrink to fit the pad
            val tw = paint.measureText(pad.shown)
            if (tw > r * 1.5f) paint.textSize = paint.textSize * (r * 1.5f / tw)
            val headLum = pad.head.red * 0.299f + pad.head.green * 0.587f + pad.head.blue * 0.114f
            paint.color = when {
                skin != null -> 0xFFFFFFFF.toInt() // on a picture: white text with a dark outline glow
                pad.isCymbal -> 0xCC2B1608.toInt()
                headLum > 0.6f -> 0xFF14161B.toInt() // light heads get dark text
                else -> 0xFFFFFFFF.toInt()
            }
            if (skin != null) paint.setShadowLayer(r * 0.05f, 0f, 0f, 0xDD000000.toInt()) else paint.clearShadowLayer()
            drawIntoCanvas {
                it.nativeCanvas.drawText(pad.shown, c.x, c.y + r * 0.6f, paint)
            }
        }

        if (motion != null) {
            val circle = Path().apply { addOval(Rect(c, r)) }
            // light slides across the metal as it tilts: bright on one side, darker on the other
            val tx = (motion.tiltX.value / 12f).coerceIn(-1f, 1f)
            val ty = (motion.tiltY.value / 12f).coerceIn(-1f, 1f)
            val mag = min(1f, hypot(tx, ty))
            if (mag > 0.02f) {
                val shine = Offset(c.x - ty * r * 0.55f, c.y + tx * r * 0.55f)
                val shade = Offset(2f * c.x - shine.x, 2f * c.y - shine.y)
                clipPath(circle) {
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.40f * mag), Color.Transparent), center = shine, radius = r * 0.9f), r, c)
                    drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.28f * mag), Color.Transparent), center = shade, radius = r * 0.9f), r, c)
                }
            }
            // two shimmer rings spreading from the strike point
            val rp = motion.ripple.value
            if (rp < 1f) {
                val origin = Offset(c.x + motion.sx * r * 0.7f, c.y + motion.sy * r * 0.7f)
                clipPath(circle) {
                    for (j in 0..1) {
                        val q = (rp - j * 0.18f).coerceIn(0f, 1f)
                        if (q > 0f && q < 1f) {
                            drawCircle(
                                Color.White.copy(alpha = 0.35f * (1f - q) * (0.3f + 0.7f * motion.vel)),
                                r * 1.3f * q, origin, style = Stroke(r * 0.025f)
                            )
                        }
                    }
                }
            }
        }

        val f = flash.value
        if (f > 0f) drawCircle(Color.White.copy(alpha = 0.55f * f), r, c)

        // Rim hit: light up only the outer ring
        val rf = rimFlash?.value ?: 0f
        if (rf > 0f) {
            val inner = r * DrumKit.RIM_START
            drawCircle(
                Color.White.copy(alpha = 0.8f * rf), (r + inner) / 2f, c,
                style = Stroke(width = r - inner)
            )
        }
    }
}

private fun DrawScope.drawCymbal(c: Offset, r: Float, accent: Color) {
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFFFFE2B0), Color(0xFFE2A25A), Color(0xFFB8702F)),
            center = c, radius = r
        ), r, c
    )
    drawCircle(accent.copy(alpha = 0.75f), r * 0.88f, c, style = Stroke(width = r * 0.22f))
    for (i in 1..9) {
        drawCircle(
            Color.Black.copy(alpha = if (i % 2 == 0) 0.10f else 0.05f),
            r * i / 10f, c, style = Stroke(width = r * 0.012f)
        )
    }
    drawCircle(
        Brush.sweepGradient(
            listOf(
                Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0f),
                Color.Black.copy(alpha = 0.18f), Color.White.copy(alpha = 0f)
            ),
            center = c
        ), r, c
    )
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFFFFF1D6), Color(0xFFD99A52)), center = c, radius = r * 0.3f),
        r * 0.3f, c
    )
    drawCircle(Color(0x33000000), r * 0.3f, c, style = Stroke(r * 0.015f))
    drawCircle(Color(0xFF3A3A3A), r * 0.07f, c)
    drawCircle(Color(0xFFBDBDBD), r * 0.04f, c)
    drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.99f, c, style = Stroke(r * 0.02f))
}

private fun DrawScope.drawDrum(c: Offset, r: Float, rim: Color, head: Color) {
    drawCircle(Color(0xFF14161B), r, c)
    drawCircle(rim, r * 0.93f, c, style = Stroke(width = r * 0.11f))
    drawCircle(
        Brush.sweepGradient(
            listOf(Color(0xFFEAEAEA), Color(0xFF8A8F98), Color(0xFFEAEAEA), Color(0xFF8A8F98), Color(0xFFEAEAEA)),
            center = c
        ), r * 0.84f, c, style = Stroke(width = r * 0.05f)
    )
    drawCircle(
        Brush.radialGradient(
            listOf(lerp(head, Color.White, 0.25f), head, lerp(head, Color.Black, 0.35f)),
            center = c, radius = r * 0.8f
        ), r * 0.80f, c
    )
    drawCircle(Color.Black.copy(alpha = 0.28f), r * 0.45f, c)
    for (i in 0 until 8) {
        val a = i * PI / 4.0
        drawCircle(
            Color(0xFFCFCFCF), r * 0.025f,
            Offset(c.x + (cos(a) * r * 0.93f).toFloat(), c.y + (sin(a) * r * 0.93f).toFloat())
        )
    }
}

// ------------------------------------------------------------------ layout editor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LayoutPanel(
    vm: DrumViewModel,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit
) {
    var addOpen by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val onKit = vm.pads.filter { !it.hidden && it.enabled }
    val removed = vm.pads.filter { !it.hidden && !it.enabled }
    val pad = vm.pads.getOrNull(selected)?.takeIf { !it.hidden && it.enabled }

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(LayoutPanelWidth)
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Edit layout", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        "Drag a pad to move it. Pinch it with two fingers, or use the slider, to resize.",
                        fontSize = 12.sp, color = Muted
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                onKit.forEach { pd ->
                    FilterChip(
                        selected = pd.id == selected,
                        onClick = { onSelect(pd.id) },
                        label = { Text(pd.label, fontSize = 12.sp) }
                    )
                }
            }

            if (pad != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(pad.color))
                    Text(pad.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                ParamSlider(
                    label = "Size", valueText = "${pad.r.roundToInt()}",
                    value = pad.r, range = DrumKit.MIN_R..DrumKit.MAX_R,
                    onChange = { vm.resizePad(pad.id, it) },
                    onDone = { vm.saveLayout(pad.id) }
                )
                OutlinedButton(onClick = {
                    vm.removePad(pad.id)
                    onSelect(vm.pads.firstOrNull { !it.hidden && it.enabled }?.id ?: 0)
                }) { Text("Remove this pad") }
            } else {
                Text("Tap a pad on the kit to select it.", fontSize = 13.sp, color = Muted)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Sky, contentColor = Ink),
                    onClick = { addOpen = true }
                ) { Text("Add pad") }
                OutlinedButton(onClick = { confirmReset = true }) { Text("Reset layout") }
            }
            if (vm.layoutStatus.isNotEmpty()) {
                Text(vm.layoutStatus, fontSize = 12.sp, color = Color(0xFFF59E0B))
            }
            Text("Changes are saved automatically.", fontSize = 11.sp, color = Muted)
            Button(
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Ink),
                onClick = onClose
            ) { Text("Done") }
        }
    }

    if (addOpen) {
        AlertDialog(
            onDismissRequest = { addOpen = false },
            title = { Text("Add a pad") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (removed.isNotEmpty()) {
                        Text("Removed pads", fontSize = 12.sp, color = Muted)
                        removed.forEach { pd ->
                            TextButton(onClick = {
                                vm.restorePad(pd.id)
                                onSelect(pd.id)
                                addOpen = false
                            }) { Text("Restore ${pd.label}") }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Text("New pad", fontSize = 12.sp, color = Muted)
                    DrumKit.addable.forEach { type ->
                        TextButton(onClick = {
                            val id = vm.addPad(type)
                            if (id >= 0) onSelect(id)
                            addOpen = false
                        }) { Text(DrumKit.styleFor(type).label) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { addOpen = false }) { Text("Cancel") } }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset the layout?") },
            text = { Text("Every pad goes back to its original position and size, removed pads come back, and pads you added are deleted. Sounds stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetLayout()
                    onSelect(8)
                    confirmReset = false
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
            }
        )
    }
}

// ------------------------------------------------------------------ customize menu

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomizePanel(
    vm: DrumViewModel,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit
) {
    val pad = vm.pads[selected]
    val p = vm.params[selected]
    val defaults = SoundParams.defaultFor(pad.type)
    val wavName = vm.customNames[selected]
    var pickFor by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadWav(pickFor, uri)
    }

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(380.dp)
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches so pads underneath don't fire
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Customize sounds", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Tap a pad on the kit or pick one below", fontSize = 12.sp, color = Color(0xFF9AA3B2))
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                vm.pads.filter { vm.isActive(it) }.forEach { pd ->
                    FilterChip(
                        selected = pd.id == selected,
                        onClick = { onSelect(pd.id); vm.hit(pd.id) },
                        label = { Text(pd.label, fontSize = 12.sp) }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(pad.color))
                Text(pad.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }

            // Custom WAV sound
            Text(
                if (wavName != null) "Sound: $wavName" else "Sound: built-in synth",
                fontSize = 12.sp, color = Color(0xFF9AA3B2), maxLines = 1
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Ink), onClick = {
                    pickFor = selected
                    picker.launch(arrayOf("audio/*", "application/octet-stream"))
                }) { Text("Load WAV / MP3") }
                if (wavName != null) {
                    OutlinedButton(onClick = { vm.clearWav(selected) }) { Text("Use synth") }
                }
            }
            if (vm.wavStatus.isNotEmpty()) {
                Text(vm.wavStatus, fontSize = 12.sp, color = Color(0xFFF59E0B))
            }

            // Quick presets
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PresetChip("Default") { vm.applyPreset(selected, defaults) }
                PresetChip("Deep") {
                    vm.applyPreset(selected, defaults.copy(
                        pitchSemitones = defaults.pitchSemitones - 4f, decay = defaults.decay * 1.2f, tone = 0.3f))
                }
                PresetChip("Tight") {
                    vm.applyPreset(selected, defaults.copy(decay = defaults.decay * 0.6f, tone = 0.65f))
                }
                PresetChip("Bright") {
                    vm.applyPreset(selected, defaults.copy(pitchSemitones = defaults.pitchSemitones + 2f, tone = 0.9f))
                }
                PresetChip("Long") {
                    vm.applyPreset(selected, defaults.copy(decay = defaults.decay * 1.7f))
                }
            }

            ParamSlider(
                label = "Pitch", valueText = "%+.1f st".format(p.pitchSemitones),
                value = p.pitchSemitones, range = -12f..12f,
                onChange = { vm.setParams(selected, p.copy(pitchSemitones = it)) },
                onDone = { vm.commit(selected) }
            )
            ParamSlider(
                label = "Decay / length", valueText = "x%.2f".format(p.decay),
                value = p.decay, range = 0.3f..2f,
                onChange = { vm.setParams(selected, p.copy(decay = it)) },
                onDone = { vm.commit(selected) }
            )
            ParamSlider(
                label = "Tone (dark to bright)", valueText = "${(p.tone * 100).roundToInt()}%",
                value = p.tone, range = 0f..1f,
                onChange = { vm.setParams(selected, p.copy(tone = it)) },
                onDone = { vm.commit(selected) }
            )
            if (wavName == null) ParamSlider(
                label = pad.type.mixLabel, valueText = "${(p.mix * 100).roundToInt()}%",
                value = p.mix, range = 0f..1f,
                onChange = { vm.setParams(selected, p.copy(mix = it)) },
                onDone = { vm.commit(selected) }
            )
            ParamSlider(
                label = "Volume", valueText = "${(p.volume * 100).roundToInt()}%",
                value = p.volume, range = 0f..1f,
                onChange = { vm.setParams(selected, p.copy(volume = it)) },
                onDone = { vm.commit(selected) }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Ink), onClick = { vm.hit(selected) }) { Text("Test") }
                OutlinedButton(onClick = { vm.resetPad(selected) }) { Text("Reset this pad") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetChip(name: String, onClick: () -> Unit) {
    AssistChip(onClick = onClick, label = { Text(name, fontSize = 12.sp) })
}

@Composable
private fun ParamSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onDone: () -> Unit
) {
    Column {
        Row {
            Text(label, color = Color(0xFFD1D5DB), fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = Color(0xFF9AA3B2), fontSize = 13.sp)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            onValueChangeFinished = onDone,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = Ember, activeTrackColor = Ember, inactiveTrackColor = Color(0xFF2A3040)
            )
        )
    }
}


// ------------------------------------------------------------------ backing track

private fun clock(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
private fun TrackDialog(vm: DrumViewModel, onClose: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadTrack(uri)
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = PanelBg,
        title = { Text("Backing track", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    vm.trackName ?: "No track loaded. Pick an MP3 and the Play and Rec buttons will use it.",
                    color = if (vm.trackName != null) Color.White else Muted, fontSize = 13.sp
                )
                if (vm.trackStatus.isNotEmpty()) Text(vm.trackStatus, color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { picker.launch(arrayOf("audio/*")) }) {
                        Text(if (vm.trackName != null) "Change MP3" else "Load MP3")
                    }
                    if (vm.trackName != null) OutlinedButton(onClick = { vm.clearTrack() }) { Text("Remove") }
                }

                if (vm.trackName != null) {
                    // While dragging, show the finger position; seek once on release.
                    var drag by remember { mutableStateOf<Float?>(null) }
                    val length = vm.durationMs.coerceAtLeast(1L).toFloat()
                    val shown = drag?.toLong() ?: vm.positionMs
                    Text("${clock(shown)} / ${clock(vm.durationMs)}", color = Cream, fontSize = 13.sp)
                    Slider(
                        value = shown.toFloat().coerceIn(0f, length),
                        onValueChange = { drag = it },
                        onValueChangeFinished = { drag?.let { vm.seekTo(it.toLong()) }; drag = null },
                        valueRange = 0f..length,
                        enabled = !vm.isRecording && vm.durationMs > 0
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.togglePlay() }, enabled = !vm.isRecording) {
                            Text(if (vm.isPlaying) "Pause" else "Play")
                        }
                        OutlinedButton(onClick = { vm.restart() }, enabled = !vm.isRecording) { Text("Restart") }
                    }
                }

                Text("Track volume  ${(vm.trackVolume * 100).roundToInt()}%", color = Cream, fontSize = 13.sp)
                Slider(
                    value = vm.trackVolume, onValueChange = { vm.updateTrackVolume(it) },
                    onValueChangeFinished = { vm.saveTrackVolume() }
                )

                Text(
                    "Bluetooth sync  ${if (vm.syncOffsetMs >= 0) "+" else ""}${vm.syncOffsetMs} ms",
                    color = Cream, fontSize = 13.sp
                )
                Slider(
                    value = vm.syncOffsetMs.toFloat(), onValueChange = { vm.setSyncOffset(it.roundToInt()) },
                    onValueChangeFinished = { vm.saveSyncOffset() },
                    valueRange = -300f..500f
                )
                Text(
                    (if (vm.bluetoothOutput) "Bluetooth output detected. Keep-alive is on so the first hit is never swallowed. " else "") +
                        (if (vm.autoLatencyMs > 0) "System reports about ${vm.autoLatencyMs} ms of output delay (compensated automatically). " else "") +
                        "When you record over a song, hits are shifted back by this delay so they line up on playback. " +
                        "If a recording still sounds early or late, nudge this slider and record again.",
                    color = Muted, fontSize = 11.sp
                )
                if (vm.bluetoothOutput) Text(
                    "Playing live over Bluetooth always feels late (100-250 ms) because of the headphones' own buffer. " +
                        "Wired or USB audio is the only way to remove that.",
                    color = Muted, fontSize = 11.sp
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } }
    )
}

// ------------------------------------------------------------------ metronome

private fun tempoName(bpm: Int): String = when {
    bpm < 60 -> "Largo"
    bpm < 76 -> "Adagio"
    bpm < 108 -> "Andante"
    bpm < 120 -> "Moderato"
    bpm < 156 -> "Allegro"
    bpm < 176 -> "Vivace"
    else -> "Presto"
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 44.dp, height = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetronomePanel(vm: DrumViewModel, onClose: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(340.dp)
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches so pads underneath don't fire
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Metronome", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Keeps playing while you drum", fontSize = 12.sp, color = Muted)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            // beat lights: first beat of the bar is orange
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                for (i in 0 until vm.metroBeats) {
                    val on = vm.metroRunning && vm.metroBeat == i
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    on && i == 0 -> Ember
                                    on -> Sky
                                    else -> Color.White.copy(alpha = 0.10f)
                                }
                            )
                            .border(1.dp, if (i == 0) Ember else Color.White.copy(alpha = 0.25f), CircleShape)
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StepButton("-5") { vm.nudgeMetroBpm(-5) }
                StepButton("-1") { vm.nudgeMetroBpm(-1) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${vm.metroBpm}", color = Cream, fontSize = 44.sp, fontWeight = FontWeight.Black)
                    Text("BPM  ${tempoName(vm.metroBpm)}", color = Muted, fontSize = 12.sp)
                }
                StepButton("+1") { vm.nudgeMetroBpm(1) }
                StepButton("+5") { vm.nudgeMetroBpm(5) }
            }

            ParamSlider(
                label = "Tempo", valueText = "${vm.metroBpm} BPM",
                value = vm.metroBpm.toFloat(), range = 30f..250f,
                onChange = { vm.updateMetroBpm(it.roundToInt()) },
                onDone = { }
            )

            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { vm.tapTempo() }) {
                Text("Tap tempo")
            }

            Text("Beats per bar", color = Color(0xFFD1D5DB), fontSize = 13.sp)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (n in 1..8) {
                    FilterChip(
                        selected = vm.metroBeats == n,
                        onClick = { vm.updateMetroBeats(n) },
                        label = { Text("$n", fontSize = 13.sp) }
                    )
                }
            }

            ParamSlider(
                label = "Click volume", valueText = "${(vm.metroVolume * 100).roundToInt()}%",
                value = vm.metroVolume, range = 0f..1f,
                onChange = { vm.updateMetroVolume(it) },
                onDone = { vm.saveMetroVolume() }
            )

            Button(
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = if (vm.metroRunning) Color(0xFFEF4444) else Ember,
                    contentColor = Ink
                ),
                onClick = { vm.toggleMetronome() }
            ) { Text(if (vm.metroRunning) "Stop" else "Start") }
        }
    }
}

// ------------------------------------------------------------------ mixer (volume knobs)

@Composable
private fun MixerPanel(vm: DrumViewModel, onClose: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches so pads underneath don't fire
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mixer", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Drag a knob up / down. Tap it to hear the pad.", fontSize = 11.sp, color = Color(0xFF9AA3B2))
                }
                TextButton(onClick = { vm.resetMixer() }) { Text("Reset") }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close mixer", tint = Color.White)
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Knob(
                    label = "MASTER", value = vm.master, color = Color.White,
                    onChange = { vm.changeMaster(it) },
                    onDone = { vm.saveMixer() },
                    onTap = null
                )
                vm.pads.filter { vm.isActive(it) }.forEach { pad ->
                    Knob(
                        label = pad.label, value = vm.gains[pad.id], color = pad.color,
                        onChange = { vm.setGain(pad.id, it) },
                        onDone = { vm.saveMixer() },
                        onTap = { vm.preview(pad.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun Knob(
    label: String,
    value: Float,
    color: Color,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    onTap: (() -> Unit)?
) {
    val v by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val tap by rememberUpdatedState(onTap)

    Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(58.dp)
                .pointerInput(Unit) { detectTapGestures { tap?.invoke() } }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { done() },
                        onDragCancel = { done() }
                    ) { c, dy ->
                        c.consume()
                        change((v - dy / 250f).coerceIn(0f, 1f))
                    }
                }
        ) {
            val stroke = size.minDimension * 0.13f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val tl = Offset(stroke / 2f, stroke / 2f)
            drawArc(
                Color(0xFF2A3040), 135f, 270f, false,
                topLeft = tl, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
            )
            if (value > 0.005f) {
                drawArc(
                    color, 135f, 270f * value, false,
                    topLeft = tl, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            val body = size.minDimension * 0.30f
            drawCircle(Color(0xFF1B2030), body)
            drawCircle(Color(0xFF3A4156), body, style = Stroke(2f))
            val a = Math.toRadians((135f + 270f * value).toDouble())
            val c = center
            drawLine(
                Color.White,
                Offset(c.x + (cos(a) * body * 0.3).toFloat(), c.y + (sin(a) * body * 0.3).toFloat()),
                Offset(c.x + (cos(a) * body * 0.92).toFloat(), c.y + (sin(a) * body * 0.92).toFloat()),
                strokeWidth = 4f, cap = StrokeCap.Round
            )
        }
        Text("${(value * 100).roundToInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = color, fontSize = 10.sp, maxLines = 1, fontWeight = FontWeight.Bold)
    }
}


// ------------------------------------------------------------------ look (appearance) menu

private val Swatches: List<Color> = listOf(
    0xFFEF4444, 0xFFF97316, 0xFFF59E0B, 0xFFFACC15, 0xFF84CC16, 0xFF22C55E, 0xFF14B8A6, 0xFF06B6D4,
    0xFF38BDF8, 0xFF3B82F6, 0xFF8B5CF6, 0xFFC084FC, 0xFFF472B6, 0xFFE5E7EB, 0xFF6B7280, 0xFF1F2937
).map { Color(it) }

private val MatSwatches: List<Color> = listOf(
    0xFF151A22, 0xFF0F1B2A, 0xFF1F1418, 0xFF121A14, 0xFF1E1A2B, 0xFF000000, 0xFF2A2D33, 0xFF2B1F14
).map { Color(it) }

private fun toHsv(c: Color): Triple<Float, Float, Float> {
    val a = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), a)
    return Triple(a[0], a[1], a[2])
}

private fun fromHsv(h: Float, s: Float, v: Float): Color =
    Color(android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))))

private fun hexOf(c: Color): String = "#%06X".format(c.toArgb() and 0xFFFFFF)

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
}

/** A horizontal bar painted with [colors]; drag or tap anywhere on it to set value 0..1. */
@Composable
private fun GradientBar(value: Float, colors: List<Color>, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    change((down.position.x / size.width).coerceIn(0f, 1f))
                    do {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull() ?: break
                        if (c.pressed) {
                            change((c.position.x / size.width).coerceIn(0f, 1f))
                            c.consume()
                        }
                    } while (ev.changes.any { it.pressed })
                    done()
                }
            }
    ) {
        drawRoundRect(Brush.horizontalGradient(colors), cornerRadius = CornerRadius(size.height / 2f))
        val rr = size.height / 2f
        val x = (value * size.width).coerceIn(rr, size.width - rr)
        drawCircle(Color.Black.copy(alpha = 0.35f), rr - 1f, Offset(x, rr))
        drawCircle(Color.White, rr - 2f, Offset(x, rr), style = Stroke(width = 3f))
    }
}

/** Swatch grid plus optional hue / saturation / brightness bars. */
@Composable
private fun ColorPicker(
    color: Color,
    swatches: List<Color> = Swatches,
    sliders: Boolean = true,
    onChange: (Color) -> Unit,
    onDone: () -> Unit
) {
    // Keep hue/sat/value locally so dragging brightness to 0 doesn't lose the hue.
    var hsv by remember { mutableStateOf(toHsv(color)) }
    LaunchedEffect(color) {
        if (fromHsv(hsv.first, hsv.second, hsv.third) != color) hsv = toHsv(color)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        swatches.chunked(8).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { sw ->
                    val on = sw == color
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(sw)
                            .border(if (on) 3.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                            .clickable { onChange(sw); onDone() }
                    )
                }
            }
        }
        if (sliders) {
            val (h, sat, v) = hsv
            Text("Hue", color = Color(0xFFD1D5DB), fontSize = 12.sp)
            GradientBar(
                value = h / 360f,
                colors = List(7) { fromHsv(it * 60f, 1f, 1f) },
                onChange = { hsv = Triple(it * 360f, sat, v); onChange(fromHsv(it * 360f, sat, v)) },
                onDone = onDone
            )
            Text("Saturation", color = Color(0xFFD1D5DB), fontSize = 12.sp)
            GradientBar(
                value = sat,
                colors = listOf(fromHsv(h, 0f, v), fromHsv(h, 1f, v)),
                onChange = { hsv = Triple(h, it, v); onChange(fromHsv(h, it, v)) },
                onDone = onDone
            )
            Text("Brightness", color = Color(0xFFD1D5DB), fontSize = 12.sp)
            GradientBar(
                value = v,
                colors = listOf(Color.Black, fromHsv(h, sat, 1f)),
                onChange = { hsv = Triple(h, sat, it); onChange(fromHsv(h, sat, it)) },
                onDone = onDone
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(16.dp).clip(CircleShape).background(color).border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape))
                Text(hexOf(color), color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ThemeCard(theme: LookTheme, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            theme.colors.take(4).forEach { Box(Modifier.size(12.dp).clip(CircleShape).background(it)) }
        }
        Spacer(Modifier.height(5.dp))
        Text(theme.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LookPanel(
    vm: DrumViewModel,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit
) {
    var confirmReset by remember { mutableStateOf(false) }
    val onKit = vm.pads.filter { !it.hidden && it.enabled }
    val pad = onKit.firstOrNull { it.id == selected } ?: onKit.firstOrNull()
    var pickFor by remember { mutableIntStateOf(0) }
    val picPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadPadPicture(pickFor, uri)
    }
    val packPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importKitPack(uri)
    }
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadStageBackground(uri)
    }
    var target by remember(pad?.id) { mutableIntStateOf(0) } // 0 = rim / band, 1 = head

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .width(LookPanelWidth)
            .pointerInput(Unit) { detectTapGestures { } }, // swallow touches
        color = PanelBg,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Customize look", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Tap a pad on the kit or pick one below", fontSize = 12.sp, color = Muted)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("3D cymbal motion", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Cymbals tilt, wobble and shimmer when hit", fontSize = 11.sp, color = Muted)
                }
                Switch(
                    checked = vm.cymbal3d,
                    onCheckedChange = { vm.updateCymbal3d(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Ember, checkedThumbColor = Cream)
                )
            }

            SectionLabel("Kit themes")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LookThemes.all.forEach { t -> ThemeCard(t) { vm.applyTheme(t) } }
            }

            SectionLabel("Picture kit")
            Text(
                "Import a .realdrum kit (or a .zip with one inside) to give every drum and cymbal its own picture, plus the background.",
                fontSize = 12.sp, color = Muted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = LookPink, contentColor = Ink),
                    onClick = { packPicker.launch(arrayOf("*/*")) }
                ) { Text("Import kit") }
                if (vm.skins.isNotEmpty() || vm.stageBg != null) {
                    OutlinedButton(onClick = { vm.removeAllPictures() }) { Text("Remove pictures") }
                }
            }
            if (vm.skinStatus.isNotEmpty()) Text(vm.skinStatus, fontSize = 12.sp, color = Color(0xFFF59E0B))

            SectionLabel("Pad")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                onKit.forEach { pd ->
                    FilterChip(
                        selected = pd.id == pad?.id,
                        onClick = { onSelect(pd.id) },
                        label = { Text(pd.label, fontSize = 12.sp) }
                    )
                }
            }

            if (pad != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(pad.color))
                    Text(pad.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }

                // Picture for this pad
                val skin = vm.skins[pad.id]
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = LookPink, contentColor = Ink),
                        onClick = { pickFor = pad.id; picPicker.launch(arrayOf("image/*")) }
                    ) { Text(if (skin != null) "Change picture" else "Choose picture") }
                    if (skin != null) OutlinedButton(onClick = { vm.removePadPicture(pad.id) }) { Text("Remove") }
                }
                if (skin != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Crop to circle", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = skin.round,
                            onCheckedChange = { vm.togglePictureRound(pad.id, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Ember, checkedThumbColor = Cream)
                        )
                    }
                    Text("Colors below are hidden while a picture is on this pad.", fontSize = 11.sp, color = Muted)
                }

                val tgt = if (pad.isCymbal) 0 else target
                if (!pad.isCymbal) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = tgt == 0, onClick = { target = 0 }, label = { Text("Rim", fontSize = 12.sp) })
                        FilterChip(selected = tgt == 1, onClick = { target = 1 }, label = { Text("Drum head", fontSize = 12.sp) })
                    }
                } else {
                    Text("Band color", color = Color(0xFFD1D5DB), fontSize = 13.sp)
                }
                ColorPicker(
                    color = if (tgt == 0) pad.color else pad.head,
                    onChange = { if (tgt == 0) vm.setPadColor(pad.id, it) else vm.setPadHead(pad.id, it) },
                    onDone = { vm.saveLook(pad.id) }
                )

                // Label on the pad
                var text by remember(pad.id, vm.lookVersion) { mutableStateOf(pad.shown) }
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(12); vm.setPadText(pad.id, text) },
                    label = { Text("Label on the pad") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show label", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = pad.showText,
                        onCheckedChange = { vm.setPadTextVisible(pad.id, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Ember, checkedThumbColor = Cream)
                    )
                }
                OutlinedButton(onClick = { vm.resetPadLook(pad.id) }) { Text("Reset this pad's look") }
            } else {
                Text("Tap a pad on the kit to select it.", fontSize = 13.sp, color = Muted)
            }

            SectionLabel("Stage")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = LookPink, contentColor = Ink),
                    onClick = { bgPicker.launch(arrayOf("image/*")) }
                ) { Text(if (vm.stageBg != null) "Change background" else "Background picture") }
                if (vm.stageBg != null) OutlinedButton(onClick = { vm.removeStageBackground() }) { Text("Remove") }
            }
            Text("Spotlight", color = Color(0xFFD1D5DB), fontSize = 13.sp)
            ColorPicker(
                color = vm.stageSpot, sliders = false,
                onChange = { vm.updateStageSpot(it) }, onDone = { }
            )
            Text("Mat", color = Color(0xFFD1D5DB), fontSize = 13.sp)
            ColorPicker(
                color = vm.stageMat, swatches = MatSwatches, sliders = false,
                onChange = { vm.updateStageMat(it) }, onDone = { }
            )

            Text("Changes are saved automatically.", fontSize = 11.sp, color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Ink),
                    onClick = onClose
                ) { Text("Done") }
                OutlinedButton(onClick = { confirmReset = true }) { Text("Reset all looks") }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset the look?") },
            text = { Text("Every pad goes back to its original colors and label, and the stage to its original colors. Sounds and layout stay as they are.") },
            confirmButton = {
                TextButton(onClick = { vm.resetLook(); confirmReset = false }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
            }
        )
    }
}
