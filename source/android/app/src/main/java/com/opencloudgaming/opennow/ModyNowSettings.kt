package com.opencloudgaming.opennow

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.InputDevice
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * ModyNOW additions: frame generation preference, support links, Legal & FAQ.
 *
 * Frame generation is real motion interpolation on this device: optical flow
 * is estimated between consecutive streamed frames and generated frame(s) are
 * warped/blended between them (see ModyNowFrameGenRenderer). It adds about
 * one source frame of latency and can show artifacts around fast HUD text.
 */
/**
 * Single in-memory source of truth for ModyNOW live settings.
 *
 * v0.6/v0.7 relied on the video surface polling SharedPreferences 4x/second.
 * That chain had too many silent failure modes (direct-surface path never
 * polled, display refresh rate never re-applied, HDR bypass invisible), and
 * Mody's phone showed FG toggles doing nothing twice. Now every
 * control writes this state object directly, the renderer reads the same
 * object, listeners (display refresh rate) are notified immediately, and
 * SharedPreferences are only the persistence layer underneath.
 *
 * Pure Kotlin (no Android types) so the chain is unit-testable on the JVM.
 */
internal class ModyNowLiveState {
    @Volatile var frameGenerationFactor: Int = 2
        private set
    @Volatile var showStats: Boolean = true
        private set
    /** 0 = ModyNOW engine (fallback), 2 = real ZeroFG Vulkan (default).
     *  1 was ZeroFG-style GLES, removed in v0.24; it migrates to 2. */
    @Volatile var fgEngine: Int = 2
        private set
    /** Published by the video surface so the panel can warn about HDR. */
    @Volatile var hdrStreamActive: Boolean = false
    /** Performance mode for strong devices (gaming tablets): full FG
     *  quality, no perf-guard downscale, sustained-performance hint.
     *  Default off (balanced); thermal guard only at extreme status. */
    @Volatile private var performanceModeUser: Boolean = false
    /** v0.35: effective performance mode. Auto-on when the selected
     *  rate is >120Hz or FG is 3x -- sustaining 170-185 displayed
     *  needs sustained clocks + doubled guard thresholds, and asking
     *  the user to also flip this switch was a silent failure mode
     *  (displayed dropped from 170 at 3x). User switch still forces
     *  it on at lower rates. Diag perf= shows this effective value. */
    /** v0.43: tablet-sized display (smallest width >=600dp), published
     *  by the video surface. Screenshot: perf=off q=0 drop=1513 at
     *  1920x1200 2x/120Hz -- balanced guard downgraded FG quality and
     *  dropped frames on a device that easily holds sustained clocks. */
    @Volatile var tabletDisplay: Boolean = false
    val performanceMode: Boolean
        get() = performanceModeUser || tabletDisplay || targetHz > 120 || frameGenerationFactor >= 3
    /** User display-rate cap (Hz selector), options are the device's
     *  actual supportedModes rates. Default = panel maximum.
     *  Effective target = min(selected, panel max, factor x fps). */
    @Volatile var targetHz: Int = 240
        private set

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    private fun notifyListeners() { listeners.forEach { runCatching { it() } } }

    fun setFrameGenerationFactor(factor: Int) {
        val coerced = factor.coerceIn(1, 3)
        if (coerced == frameGenerationFactor) return
        frameGenerationFactor = coerced
        notifyListeners()
    }

    fun setFgEngine(engine: Int) {
        // ZeroFG-style (1) removed in v0.24: treat as ZeroFG Vulkan.
        val coerced = if (engine == 1) 2 else engine.coerceIn(0, 2)
        if (coerced == fgEngine) return
        fgEngine = coerced
        notifyListeners()
    }

    fun setPerformanceMode(on: Boolean) {
        if (on == performanceModeUser) return
        performanceModeUser = on
        notifyListeners()
    }

    fun setTargetHz(hz: Int) {
        val coerced = hz.coerceIn(30, 240)
        if (coerced == targetHz) return
        targetHz = coerced
        notifyListeners()
    }

    fun setShowStats(show: Boolean) {
        if (show == showStats) return
        showStats = show
        notifyListeners()
    }

    /** Load persisted values without notifying (startup only). */
    fun load(factor: Int, stats: Boolean, engine: Int = 2, performance: Boolean = false, hz: Int = 240) {
        frameGenerationFactor = factor.coerceIn(1, 3)
        showStats = stats
        fgEngine = if (engine == 1) 2 else engine.coerceIn(0, 2)
        performanceModeUser = performance
        targetHz = hz.coerceIn(30, 240)
    }
}

internal object ModyNowPrefs {
    private const val PREFS = "modynow"
    private const val KEY_FG = "frame_generation_factor"
    private const val KEY_STATS = "frame_generation_stats"
    private const val KEY_ENGINE = "frame_generation_engine"
    private const val KEY_PERF = "performance_mode"
    private const val KEY_HZ = "target_hz"

    /** The live state every reader/writer shares. */
    val live = ModyNowLiveState()

    @Volatile private var loaded = false

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        live.load(
            factor = prefs.getInt(KEY_FG, 2),
            stats = prefs.getBoolean(KEY_STATS, true),
            // Fresh installs default to ZeroFG Vulkan (v0.24, phone-proven
            // smoother/cleaner); an explicitly saved ModyNOW (0) is kept,
            // saved ZeroFG-style (1) migrates to Vulkan in load().
            engine = prefs.getInt(KEY_ENGINE, 2),
            performance = prefs.getBoolean(KEY_PERF, false),
            hz = prefs.getInt(KEY_HZ, availableHz(context).maxOrNull() ?: 120),
        )
    }

    fun frameGenerationFactor(context: Context): Int {
        ensureLoaded(context)
        return live.frameGenerationFactor
    }

    fun setFrameGenerationFactor(context: Context, factor: Int) {
        ensureLoaded(context)
        live.setFrameGenerationFactor(factor)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_FG, live.frameGenerationFactor).apply()
    }

    fun fgEngine(context: Context): Int {
        ensureLoaded(context)
        return live.fgEngine
    }

    fun setFgEngine(context: Context, engine: Int) {
        ensureLoaded(context)
        live.setFgEngine(engine)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_ENGINE, live.fgEngine).apply()
    }

    fun performanceMode(context: Context): Boolean {
        ensureLoaded(context)
        return live.performanceMode
    }

    fun setPerformanceMode(context: Context, on: Boolean) {
        ensureLoaded(context)
        live.setPerformanceMode(on)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PERF, on).apply()
    }

    /** Actual refresh rates this panel exposes (supportedModes),
     *  distinct and sorted -- the Hz selector shows exactly these,
     *  capped at the panel maximum by construction. */
    fun availableHz(context: Context): List<Int> {
        val rates = runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) {
                context.display
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE)
                    as android.view.WindowManager).defaultDisplay
            }
            display?.supportedModes.orEmpty()
                .map { kotlin.math.round(it.refreshRate).toInt() }
                .distinct().sorted()
        }.getOrDefault(emptyList())
        return rates.ifEmpty { listOf(60, 120) }
    }

    fun targetHz(context: Context): Int {
        ensureLoaded(context)
        return live.targetHz
    }

    fun setTargetHz(context: Context, hz: Int) {
        ensureLoaded(context)
        live.setTargetHz(hz)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_HZ, live.targetHz).apply()
    }

    fun showFrameGenStats(context: Context): Boolean {
        ensureLoaded(context)
        return live.showStats
    }

    fun setShowFrameGenStats(context: Context, show: Boolean) {
        ensureLoaded(context)
        live.setShowStats(show)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_STATS, live.showStats).apply()
    }

    // Custom crosshair overlay (legit aim helper: a static center marker,
    // no enemy tracking of any kind). Default off.
    fun crosshairEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("crosshair_enabled", false)

    fun setCrosshairEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("crosshair_enabled", enabled).apply()
    }

    /** 0 = cross + dot, 1 = dot only, 2 = circle + dot. */
    fun crosshairStyle(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("crosshair_style", 0).coerceIn(0, 2)

    fun setCrosshairStyle(context: Context, style: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("crosshair_style", style.coerceIn(0, 2)).apply()
    }

    /** 0 = white, 1 = green, 2 = cyan, 3 = magenta. */
    fun crosshairColor(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("crosshair_color", 1).coerceIn(0, 3)

    fun setCrosshairColor(context: Context, color: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("crosshair_color", color.coerceIn(0, 3)).apply()
    }

    fun crosshairSize(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("crosshair_size", 1f).coerceIn(0.5f, 2f)

    fun setCrosshairSize(context: Context, size: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putFloat("crosshair_size", size.coerceIn(0.5f, 2f)).apply()
    }

    // Stretched display: horizontal stretch applied to the stream picture on
    // this device (the game resolution itself is server-side and unchanged).
    // Presets mimic the classic stretched look: a 4:3 picture shown stretched
    // to 16:9 is 133% wide. 0 = native, 1 = 16:10, 2 = 4:3, 3 = 5:4,
    // 4 = custom percent.
    fun stretchPreset(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("stretch_preset", 0).coerceIn(0, 4)

    fun setStretchPreset(context: Context, preset: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("stretch_preset", preset.coerceIn(0, 4)).apply()
    }

    fun stretchCustomPercent(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("stretch_custom_percent", 120f).coerceIn(100f, 150f)

    fun setStretchCustomPercent(context: Context, percent: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putFloat("stretch_custom_percent", percent.coerceIn(100f, 150f)).apply()
    }

    /** Horizontal display stretch factor, 1.0 = native aspect. */
    fun stretchFactor(context: Context): Float = when (stretchPreset(context)) {
        1 -> (16f / 9f) / (16f / 10f) // 16:10 stretched to 16:9 = 111%
        2 -> (16f / 9f) / (4f / 3f)   // 4:3 stretched to 16:9 = 133%
        3 -> (16f / 9f) / (5f / 4f)   // 5:4 stretched to 16:9 = 142%
        4 -> stretchCustomPercent(context) / 100f
        else -> 1f
    }
}

/** ModyNOW community and support links. */
internal object ModyNowLinks {
    const val DISCORD_URL = "https://discord.gg/uBWfCFhQnF"
    const val TIKTOK_URL = "https://www.tiktok.com/@modytherealgoat"

    // TODO: point this at the real donation page (Ko-fi / GitHub Sponsors)
    // once it exists. Until then it opens the Discord, where support is
    // coordinated. Swapping the donation destination is this one line.
    const val DONATION_URL = DISCORD_URL
}

private fun openLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

@Composable
internal fun ModyNowPanel() {
    val context = LocalContext.current
    var factor by remember { mutableIntStateOf(ModyNowPrefs.frameGenerationFactor(context)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text("Frame generation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "GeForce NOW sends up to 60 FPS on the free tier. Frame generation creates real " +
                "in-between frames on this device: motion between streamed frames is estimated " +
                "and generated frames are shown between the real ones (2x turns 60 FPS into " +
                "120 displayed FPS on a 120 Hz phone). It adds about one frame of latency and " +
                "can show artifacts around fast HUD text. It does not change your GeForce NOW " +
                "tier, resolution, queue, ads, or session length. Note: frame generation " +
                "needs SDR texture frames, so HDR is turned off automatically " +
                "for streams while it is enabled.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row {
            listOf(1 to "Off", 2 to "2x", 3 to "3x").forEach { (value, label) ->
                FilterChip(
                    selected = factor == value,
                    onClick = {
                        factor = value
                        ModyNowPrefs.setFrameGenerationFactor(context, value)
                    },
                    label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        var fgEngine by remember { mutableIntStateOf(ModyNowPrefs.fgEngine(context)) }
        Text("FG engine", style = MaterialTheme.typography.bodyLarge)
        Text(
            "ZeroFG (Vulkan) is the default: the real ZeroFG 1.3 engine generating " +
                "frames on the GPU via Vulkan (needs Vulkan 1.3; otherwise it falls " +
                "back automatically and the stats diag line says why). ModyNOW is " +
                "the fallback engine if Vulkan misbehaves - real frames are never " +
                "affected either way.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row {
            listOf(2 to "ZeroFG (Vulkan)", 0 to "ModyNOW").forEach { (value, label) ->
                FilterChip(
                    selected = fgEngine == value,
                    onClick = {
                        fgEngine = value
                        ModyNowPrefs.setFgEngine(context, value)
                    },
                    label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        var showStats by remember {
            androidx.compose.runtime.mutableStateOf(ModyNowPrefs.showFrameGenStats(context))
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Frame generation stats", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Small overlay during streams: source FPS, displayed FPS, FG state.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = showStats,
                onCheckedChange = {
                    showStats = it
                    ModyNowPrefs.setShowFrameGenStats(context, it)
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        var perfMode by remember {
            androidx.compose.runtime.mutableStateOf(ModyNowPrefs.performanceMode(context))
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Performance mode", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "For strong devices like gaming tablets: full frame-generation " +
                        "quality, no quality downscaling, sustained-performance hint. " +
                        "Uses more battery and heat. Auto-on above 120 Hz or at FG 3x.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = perfMode,
                onCheckedChange = {
                    perfMode = it
                    ModyNowPrefs.setPerformanceMode(context, it)
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        var targetHz by remember { mutableIntStateOf(ModyNowPrefs.targetHz(context)) }
        Text("Display rate (Hz)", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Forced display rate during streams: the panel is switched to " +
                "exactly this rate and presents are paced to it (90 = 90 Hz " +
                "shown, 180 + FG 3x = 180 FPS). Options are your panel's real rates.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        ModyNowChipRow(
            options = ModyNowPrefs.availableHz(context).map { it to it.toString() },
            selected = targetHz,
        ) { value ->
            targetHz = value
            ModyNowPrefs.setTargetHz(context, value)
        }
        Spacer(Modifier.height(10.dp))
        var unlockStatus by remember {
            androidx.compose.runtime.mutableStateOf(
                "lock=" + (RefreshUnlock.read(context, "lock_refresh_rate")?.toString() ?: "?") +
                    " peak=" + (RefreshUnlock.read(context, "peak_refresh_rate")?.toString() ?: "?"),
            )
        }
        Text("Refresh unlock (RedMagic/ZTE)", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Some tablets cap non-whitelisted apps at 120 Hz. Unlock writes " +
                "the system refresh lock at the selected Hz, min stays 60 " +
                "(needs the " +
                "modify-system-settings permission). Restore puts 120/60 back. " +
                "Current: " + unlockStatus,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row {
            TextButton(onClick = {
                if (!RefreshUnlock.canWrite(context)) {
                    RefreshUnlock.requestPermission(context)
                    unlockStatus = "allow permission, then tap Unlock again"
                } else {
                    val ok = RefreshUnlock.unlock(context, targetHz)
                    unlockStatus = (if (ok) "unlocked " else "failed ") +
                        "lock=" + (RefreshUnlock.read(context, "lock_refresh_rate")?.toString() ?: "?") +
                        " peak=" + (RefreshUnlock.read(context, "peak_refresh_rate")?.toString() ?: "?")
                }
            }) { Text("Unlock " + targetHz + " Hz") }
            TextButton(onClick = {
                if (!RefreshUnlock.canWrite(context)) {
                    RefreshUnlock.requestPermission(context)
                } else {
                    RefreshUnlock.restore(context)
                    unlockStatus = "restored lock=" +
                        (RefreshUnlock.read(context, "lock_refresh_rate")?.toString() ?: "?") +
                        " peak=" + (RefreshUnlock.read(context, "peak_refresh_rate")?.toString() ?: "?")
                }
            }) { Text("Restore") }
        }
        Spacer(Modifier.height(18.dp))
        HorizontalDivider()
        Spacer(Modifier.height(18.dp))
        Text("Stretched display", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "Stretches the stream picture wider on this device, like stretched resolution " +
                "on PC (4:3 shown as 16:9 is 133% wide). The game resolution on the server " +
                "stays the same. Also adjustable in-game in the stream settings panel.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        var stretchPreset by remember { mutableIntStateOf(ModyNowPrefs.stretchPreset(context)) }
        ModyNowChipRow(
            options = listOf(0 to "Native", 1 to "16:10", 2 to "4:3", 3 to "5:4", 4 to "Custom"),
            selected = stretchPreset,
        ) { value ->
            stretchPreset = value
            ModyNowPrefs.setStretchPreset(context, value)
        }
        if (stretchPreset == 4) {
            Spacer(Modifier.height(8.dp))
            var stretchPercent by remember {
                androidx.compose.runtime.mutableFloatStateOf(ModyNowPrefs.stretchCustomPercent(context))
            }
            Text(
                "Horizontal stretch: " + stretchPercent.toInt() + "%",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = stretchPercent,
                onValueChange = {
                    stretchPercent = it
                    ModyNowPrefs.setStretchCustomPercent(context, it)
                },
                valueRange = 100f..150f,
            )
        }
        Spacer(Modifier.height(18.dp))
        HorizontalDivider()
        Spacer(Modifier.height(18.dp))
        Text("Crosshair overlay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "A static center marker you configure. It does not detect or track enemies and " +
                "does not aim for you. Gyro aiming and stick/mouse sensitivity live in the " +
                "input settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        var crosshairOn by remember {
            androidx.compose.runtime.mutableStateOf(ModyNowPrefs.crosshairEnabled(context))
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Show crosshair", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(
                checked = crosshairOn,
                onCheckedChange = {
                    crosshairOn = it
                    ModyNowPrefs.setCrosshairEnabled(context, it)
                },
            )
        }
        if (crosshairOn) {
            var crossStyle by remember { mutableIntStateOf(ModyNowPrefs.crosshairStyle(context)) }
            Row {
                listOf(0 to "Cross", 1 to "Dot", 2 to "Circle").forEach { (value, label) ->
                    FilterChip(
                        selected = crossStyle == value,
                        onClick = {
                            crossStyle = value
                            ModyNowPrefs.setCrosshairStyle(context, value)
                        },
                        label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            var crossColor by remember { mutableIntStateOf(ModyNowPrefs.crosshairColor(context)) }
            Row {
                listOf(0 to "White", 1 to "Green", 2 to "Cyan", 3 to "Magenta").forEach { (value, label) ->
                    FilterChip(
                        selected = crossColor == value,
                        onClick = {
                            crossColor = value
                            ModyNowPrefs.setCrosshairColor(context, value)
                        },
                        label = { Text(label) },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            var crossSize by remember {
                androidx.compose.runtime.mutableFloatStateOf(ModyNowPrefs.crosshairSize(context))
            }
            Text("Crosshair size: " + (crossSize * 100).toInt() + "%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = crossSize,
                onValueChange = {
                    crossSize = it
                    ModyNowPrefs.setCrosshairSize(context, it)
                },
                valueRange = 0.5f..2f,
            )
        }
        Spacer(Modifier.height(18.dp))
        HorizontalDivider()
        Spacer(Modifier.height(18.dp))
        Text("Connected input devices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        var deviceRefresh by remember { mutableIntStateOf(0) }
        val devices = remember(deviceRefresh) {
            InputDevice.getDeviceIds().toList().mapNotNull { id -> InputDevice.getDevice(id) }
                .filter { !it.isVirtual }
                .map { device ->
                    val kinds = buildList {
                        if (device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                            device.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
                        ) add("controller")
                        if (device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC) add("keyboard")
                        if (device.sources and InputDevice.SOURCE_MOUSE == InputDevice.SOURCE_MOUSE ||
                            device.sources and InputDevice.SOURCE_MOUSE_RELATIVE == InputDevice.SOURCE_MOUSE_RELATIVE
                        ) add("mouse")
                    }
                    device.name + if (kinds.isEmpty()) "" else " (" + kinds.joinToString(", ") + ")"
                }
        }
        Text(
            if (devices.isEmpty()) {
                "No physical controller, keyboard, or mouse detected. Connect one " +
                    "(Bluetooth or USB), then tap Refresh."
            } else {
                devices.joinToString("\n")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { deviceRefresh++ }) { Text("Refresh") }
        Spacer(Modifier.height(18.dp))
        HorizontalDivider()
        Spacer(Modifier.height(18.dp))
        Text("Support ModyNOW", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "ModyNOW is free and runs no servers. If it helps you play, you can support " +
                "development or just hang out with the community.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = { openLink(context, ModyNowLinks.DONATION_URL) }) {
            Text("Donate / support development")
        }
        TextButton(onClick = { openLink(context, ModyNowLinks.DISCORD_URL) }) {
            Text("Discord server")
        }
        TextButton(onClick = { openLink(context, ModyNowLinks.TIKTOK_URL) }) {
            Text("TikTok: @modytherealgoat")
        }
        Spacer(Modifier.height(18.dp))
        HorizontalDivider()
        Spacer(Modifier.height(18.dp))
        Text("Legal & FAQ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        val entries = listOf(
            "Is ModyNOW affiliated with NVIDIA?" to
                "No. ModyNOW is an independent, unofficial community client. It is not affiliated " +
                "with, endorsed by, or sponsored by NVIDIA. NVIDIA and GeForce NOW are trademarks " +
                "of NVIDIA Corporation.",
            "Do I need my own account?" to
                "Yes. You sign in with your own GeForce NOW account. Your subscription tier and " +
                "region decide which games and stream settings you can use.",
            "Is it really free?" to
                "The app is free and we run no servers. Streaming happens on NVIDIA's GeForce NOW " +
                "service; the free tier keeps its queue, ads, 1-hour sessions, and up to 1080p/60 FPS. " +
                "Frame generation runs on your own device.",
            "Why can distant detail look softer with frame generation?" to
                "Generated frames are warped from the real frames around them. Fine distant " +
                "detail moves only a pixel or two, and where the motion estimate is unsure " +
                "the app blends instead of warping, which softens that detail. Real frames " +
                "are never softened.",
            "What does stretched display do?" to
                "It stretches the picture wider on your device, like stretched resolution " +
                "on PC. Models look wider and the image fills more of the screen. It does " +
                "not change the resolution the server renders.",
            "Does frame generation bypass limits?" to
                "No. It never changes what NVIDIA sends or your tier entitlements. Generated frames " +
                "are made locally on your device from frames you already received. They add " +
                "about one frame of latency and can show artifacts around fast HUD elements.",
            "Where do my credentials go?" to
                "Sign-in happens with NVIDIA or your GeForce NOW provider. ModyNOW has no servers " +
                "of its own and does not collect your password. Session tokens are stored on this " +
                "device by the app, like in OpenNOW.",
            "Could it stop working?" to
                "Yes. Because this is an unofficial client, NVIDIA or providers can change their " +
                "service at any time and login or streaming may break until the app is updated. " +
                "Use at your own risk and follow NVIDIA's terms of service.",
            "Credits and license" to
                "ModyNOW is based on OpenNOW (OpenCloudGaming), used under the MIT License. " +
                "The original copyright and license notices are kept in the source repository. " +
                "Game artwork and names belong to their respective owners. " +
                "The ZeroFG (Vulkan) FG mode includes the ZeroFG 1.3 frame-generation " +
                "engine (https://github.com/ZeroFGLabs/ZeroFG, Copyright 2026 " +
                "hy300leosquizz and the ZeroFG contributors), used under the Apache " +
                "License 2.0; its license and attribution notices are kept in the " +
                "source repository.",
        )
        entries.forEach { (q, a) ->
            Text(q, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(a, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
        }
    }
}
