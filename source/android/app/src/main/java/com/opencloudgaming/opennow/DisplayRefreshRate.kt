package com.opencloudgaming.opennow

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class DisplayRefreshMode(
    val id: Int,
    val refreshRate: Float,
    val physicalWidth: Int,
    val physicalHeight: Int,
)

internal object DisplayRefreshDiagnostics {
    @Volatile
    private var latestSnapshot = "display.refresh=unavailable"

    fun update(
        active: Boolean,
        requestedFps: Int,
        currentMode: DisplayRefreshMode?,
        selectedMode: DisplayRefreshMode?,
        supportedModes: List<DisplayRefreshMode>,
        preferredModeId: Int,
        preferredRefreshRate: Float,
        applied: Boolean,
        error: Throwable? = null,
    ) {
        latestSnapshot = buildString {
            appendLine("display.refresh.active=$active requestedFps=$requestedFps applied=$applied")
            appendLine("display.refresh.current=${currentMode.debugLabel()} selected=${selectedMode.debugLabel()}")
            appendLine("display.refresh.preferredModeId=$preferredModeId preferredRefreshRate=${preferredRefreshRate.formatRefreshRate()}")
            appendLine("display.refresh.supported=${supportedModes.supportedModesLabel()}")
            error?.let {
                appendLine("display.refresh.error=${it.javaClass.simpleName}:${it.message.orEmpty().take(120)}")
            }
        }.trimEnd()
    }

    fun snapshot(): String = latestSnapshot

    @Volatile
    private var latestCompact = "modes=? req=?"

    // Compact form for the in-stream diag overlay: one screenshot must
    // prove whether the panel even exposes a >120Hz mode (system/user
    // refresh setting can cap supportedModes at 120) and what we asked
    // the window for vs the actual disp= rate next to it.
    fun compact(): String = latestCompact

    internal fun updateCompact(
        supportedModes: List<DisplayRefreshMode>,
        selectedMode: DisplayRefreshMode?,
        preferredRefreshRate: Float,
        lockRefreshRate: Int? = null,
        peakRefreshRate: Int? = null,
    ) {
        val rates = supportedModes.map { it.refreshRate.roundToInt() }
            .distinct().sorted().joinToString("/")
        latestCompact = "modes=" + rates.ifEmpty { "none" } +
            " req=" + (selectedMode?.let { "${it.id}:${preferredRefreshRate.roundToInt()}" } ?: "none") +
            " lock=" + (lockRefreshRate?.toString() ?: "?") + " peak=" + (peakRefreshRate?.toString() ?: "?")
    }
}

internal fun selectStreamDisplayMode(
    supportedModes: List<DisplayRefreshMode>,
    currentMode: DisplayRefreshMode?,
    requestedFps: Int,
): DisplayRefreshMode? {
    if (supportedModes.isEmpty()) return null
    val target = requestedFps.coerceIn(MIN_STREAM_DISPLAY_FPS, MAX_STREAM_DISPLAY_FPS).toFloat()
    // v0.29: FG 3x (target >120) forces the panel's MAXIMUM refresh mode.
    // v0.28 tablet diag still showed disp=120Hz/source40/displayed120:
    // cadence/resolution matching kept landing on a 120Hz mode. Prefer a
    // same-resolution mode only if it reaches the target, else take the
    // highest-rate mode whatever its resolution.
    if (target > 120f) {
        val sameRes = currentMode?.let { current ->
            supportedModes.filter {
                it.physicalWidth == current.physicalWidth &&
                    it.physicalHeight == current.physicalHeight &&
                    it.refreshRate + STREAM_REFRESH_TOLERANCE_FPS >= target
            }
        }.orEmpty()
        return sameRes.maxByOrNull { it.refreshRate }
            ?: supportedModes.maxByOrNull { it.refreshRate }
    }
    val resolutionMatched = currentMode?.let { current ->
        supportedModes.filter { mode ->
            mode.physicalWidth == current.physicalWidth && mode.physicalHeight == current.physicalHeight
        }
    }.orEmpty()
    val candidates = resolutionMatched.ifEmpty { supportedModes }
    val cadenceMatched = candidates.filter { mode ->
        mode.refreshRate + STREAM_REFRESH_TOLERANCE_FPS >= target &&
            streamCadenceError(mode.refreshRate, target) <= STREAM_CADENCE_TOLERANCE
    }
    // Prefer one display refresh per stream frame when available. Retaining 120 Hz for a
    // 60 FPS texture stream lets small arrival-time variations alternate between 8/25 ms
    // presentations instead of a steady 16.7 ms cadence, and keeps the display running faster.
    return cadenceMatched.minByOrNull { it.refreshRate }
        ?: candidates
            .filter { it.refreshRate + STREAM_REFRESH_TOLERANCE_FPS >= target }
            .minByOrNull { it.refreshRate }
        // v0.28: resolution-matched modes may top out at 120Hz while a
        // 180/185Hz mode exists at another resolution; 3x FG needs that
        // mode or presents cap at 120 and source consumption falls to 40.
        ?: supportedModes
            .filter { it.refreshRate + STREAM_REFRESH_TOLERANCE_FPS >= target }
            .minByOrNull { it.refreshRate }
        ?: candidates.maxByOrNull { it.refreshRate }
}

private fun streamCadenceError(refreshRate: Float, streamFps: Float): Float {
    if (refreshRate <= 0f || streamFps <= 0f) return Float.MAX_VALUE
    val ratio = refreshRate / streamFps
    return abs(ratio - ratio.roundToInt().coerceAtLeast(1))
}

/** v0.31 forced Hz: mode matching the selected rate exactly.
 *  Exact rate first (same resolution preferred), else the closest rate
 *  at/above the selection, else panel maximum. 90 selected must not
 *  land on 180 via cadence matching, and 180 must not land on 120. */
internal fun selectExactHzDisplayMode(
    supportedModes: List<DisplayRefreshMode>,
    currentMode: DisplayRefreshMode?,
    selectedHz: Int,
): DisplayRefreshMode? {
    if (supportedModes.isEmpty()) return null
    val target = selectedHz.toFloat()
    fun sameRes(mode: DisplayRefreshMode): Boolean = currentMode != null &&
        mode.physicalWidth == currentMode.physicalWidth &&
        mode.physicalHeight == currentMode.physicalHeight
    val exact = supportedModes.filter { abs(it.refreshRate - target) <= 1f }
    if (exact.isNotEmpty()) {
        return exact.firstOrNull { sameRes(it) }
            ?: exact.maxByOrNull { it.physicalWidth * it.physicalHeight }
    }
    val above = supportedModes.filter { it.refreshRate > target }
    if (above.isNotEmpty()) {
        val minRate = above.minOf { it.refreshRate }
        val closest = above.filter { abs(it.refreshRate - minRate) <= 1f }
        return closest.firstOrNull { sameRes(it) }
            ?: closest.maxByOrNull { it.physicalWidth * it.physicalHeight }
    }
    return supportedModes.maxByOrNull { it.refreshRate }
}

internal fun normalizedStreamDisplayFps(requestedFps: Int): Float =
    requestedFps.coerceIn(MIN_STREAM_DISPLAY_FPS, MAX_STREAM_DISPLAY_FPS).toFloat()

private fun List<DisplayRefreshMode>.supportedModesLabel(): String =
    if (isEmpty()) {
        "[]"
    } else {
        sortedWith(compareBy<DisplayRefreshMode> { it.physicalWidth * it.physicalHeight }.thenBy { it.refreshRate }.thenBy { it.id })
            .joinToString(prefix = "[", postfix = "]") { it.debugLabel() }
    }

private fun DisplayRefreshMode?.debugLabel(): String =
    this?.let { "id=${it.id}:${it.physicalWidth}x${it.physicalHeight}@${it.refreshRate.formatRefreshRate()}Hz" } ?: "none"

private fun Float.formatRefreshRate(): String {
    val rounded = (this * 100f).roundToInt() / 100f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
}

private const val MIN_STREAM_DISPLAY_FPS = 30
private const val MAX_STREAM_DISPLAY_FPS = 360
private const val STREAM_REFRESH_TOLERANCE_FPS = 0.5f
private const val STREAM_CADENCE_TOLERANCE = 0.01f


/** v0.34 in-app refresh unlock (no ADB): with the user-granted
 *  WRITE_SETTINGS permission, write the ZTE/RedMagic system settings
 *  that lock the panel rate. Restore writes the safe defaults. */
internal object RefreshUnlock {
    fun canWrite(context: android.content.Context): Boolean =
        android.provider.Settings.System.canWrite(context)

    fun requestPermission(context: android.content.Context) {
        runCatching {
            context.startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:" + context.packageName),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun unlock(context: android.content.Context, hz: Int): Boolean = runCatching {
        val r = context.contentResolver
        android.provider.Settings.System.putInt(r, "lock_refresh_rate", 1)
        android.provider.Settings.System.putInt(r, "peak_refresh_rate", hz)
        // v0.35: min stays 60. v0.34 wrote min=185; pinning the panel
        // minimum to max rate coincided with dead touch + gamepad on
        // the RedMagic tablet (touch sampling / input pipeline pinned
        // with the panel). Peak + lock is the unlock; min must not pin.
        android.provider.Settings.System.putInt(r, "min_refresh_rate", 60)
        true
    }.getOrDefault(false)

    fun restore(context: android.content.Context): Boolean = runCatching {
        val r = context.contentResolver
        android.provider.Settings.System.putInt(r, "lock_refresh_rate", 0)
        android.provider.Settings.System.putInt(r, "peak_refresh_rate", 120)
        android.provider.Settings.System.putInt(r, "min_refresh_rate", 60)
        true
    }.getOrDefault(false)

    fun read(context: android.content.Context, key: String): Int? = runCatching {
        android.provider.Settings.System.getInt(context.contentResolver, key)
    }.getOrNull()
}
