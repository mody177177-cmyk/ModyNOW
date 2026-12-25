package com.opencloudgaming.opennow

import android.content.Context
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.TextView
import android.graphics.Color
import android.view.Gravity as ViewGravity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/** Uses the live renderer layout for input, including the enclosing Compose zoom and pan. */
internal class StreamInputLayout {
    var renderer: StreamVideoSurface? = null
    var coordinates: LayoutCoordinates? = null

    fun windowOriginInRoot(): Offset {
        val layout = coordinates?.takeIf { it.isAttached } ?: return Offset.Zero
        return layout.localToRoot(Offset.Zero) - layout.localToWindow(Offset.Zero)
    }

    fun rootSize() = coordinates?.takeIf { it.isAttached }?.findRootCoordinates()?.size

    fun videoBounds(eventOriginInRoot: Offset? = null): StreamVideoBounds? {
        val layout = coordinates?.takeIf { it.isAttached } ?: return null
        val video = renderer?.laidOutVideoBounds() ?: return null
        // Activity events are window-local. Compose interop events are translated from the root
        // to the receiving node's origin but still use the root's pixel scale.
        fun inEventSpace(point: Offset): Offset = if (eventOriginInRoot == null) {
            layout.localToWindow(point)
        } else {
            layout.localToRoot(point) - eventOriginInRoot
        }
        val start = inEventSpace(Offset(video.left, video.top))
        val end = inEventSpace(Offset(video.left + video.width, video.top + video.height))
        val width = end.x - start.x
        val height = end.y - start.y
        return if (width > 0f && height > 0f) StreamVideoBounds(start.x, start.y, width, height) else null
    }
}

internal fun aspectFitStreamSurfaceSize(
    frameWidth: Int,
    frameHeight: Int,
    containerWidth: Int,
    containerHeight: Int,
): Pair<Int, Int> {
    if (frameWidth <= 0 || frameHeight <= 0 || containerWidth <= 0 || containerHeight <= 0) {
        return containerWidth.coerceAtLeast(0) to containerHeight.coerceAtLeast(0)
    }
    val scale = minOf(
        containerWidth.toFloat() / frameWidth,
        containerHeight.toFloat() / frameHeight,
    )
    return (frameWidth * scale).toInt().coerceIn(1, containerWidth) to
        (frameHeight * scale).toInt().coerceIn(1, containerHeight)
}

/** Owns separate surface producers so MediaCodec and EGL never connect to the same Surface. */
class StreamVideoSurface(context: Context, private val hdr: Boolean, preferDirectSdr: Boolean = false) : FrameLayout(context), VideoSink {
    private val sdr = if (hdr) null else object : SurfaceViewRenderer(context) {
        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val frame = decodedSize
            if (stretchToFit && frame != null) {
                // WebRTC derives its EGL crop from these layout arguments. Give it the full
                // decoded aspect while the actual SurfaceView spans the destination viewport.
                super.onLayout(changed, 0, 0, frame.first, frame.second)
            } else {
                super.onLayout(changed, left, top, right, bottom)
            }
        }
    }
    private val direct = if (hdr || preferDirectSdr) SurfaceView(context) else null
    // ModyNOW frame generation presents through its own surface so generated
    // frames can be shown between real ones.
    internal val frameGen = ModyNowFrameGenRenderer()
    private val fgView = if (hdr) null else SurfaceView(context)
    private val fgStats = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 14f
        setBackgroundColor(0x99000000.toInt())
        setPadding(20, 10, 20, 10)
        visibility = GONE
        // Never take focus or touches: physical controller/keyboard/mouse
        // input must reach the activity untouched.
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        // SurfaceViews punch through below regular views, but be explicit so
        // the stats always draw above the stream.
        elevation = 24f
    }
    // Static custom crosshair (legit aim helper, no tracking). Drawn above
    // the stream, never focusable/clickable.
    private val crosshair = ModyNowCrosshairView(context)
    @Volatile internal var frameGenActive = false
        private set
    private var fgFactorCheckedAt = 0L
    private val surfaces = listOfNotNull(direct, sdr, fgView)
    @Volatile private var textureRequired = !preferDirectSdr
    @Volatile internal var acceptingFrames = true
        private set
    private var released = false
    internal val prefersDirectSdr: Boolean get() = !hdr && direct != null && !textureRequired && acceptingFrames
    private val surfaceView: SurfaceView get() = when {
        hdr || prefersDirectSdr -> direct!!
        frameGenActive && fgView != null -> fgView
        else -> sdr!!
    }
    val holder: SurfaceHolder get() = surfaceView.holder
    @Volatile internal var decoderTarget: DecoderSurfaceTarget? = null
        private set
    private var events: RendererCommon.RendererEvents? = null
    @Volatile private var decodedSize: Pair<Int, Int>? = null
    internal var stretchToFit = false
        private set
    private var hardwareScalerRequested = false
    private var firstFrame = true
    @Volatile private var recordingSink: VideoSink? = null
    @Volatile private var surfaceSourceFps = 0f
    private var surfaceFrameCount = 0
    private var surfaceStatWindowStart = 0L
    private var lastFgFactor = -1
    private var lastEngine = -1

    // SDR can switch to texture frames before recording; HDR must keep opaque ten-bit output.
    internal val supportsDirectRecording: Boolean get() = sdr != null
    internal fun currentDecodedSize(): Pair<Int, Int>? = decodedSize

    internal fun laidOutVideoBounds(): StreamVideoBounds? {
        if (!acceptingFrames || decodedSize == null || !isAttachedToWindow || width <= 0 || height <= 0) return null
        val video = surfaceView
        if (video.visibility != VISIBLE || video.width <= 0 || video.height <= 0) return null
        return StreamVideoBounds(video.x, video.y, video.width.toFloat(), video.height.toFloat())
    }

    /** Copies only the active video layer, including the direct decoder path. Call on the UI thread. */
    internal suspend fun captureScreenshot(): android.graphics.Bitmap {
        check(acceptingFrames && currentDecodedSize() != null) { "No video frame available" }
        val source = surfaceView
        return copyStreamScreenshot(source) { acceptingFrames && surfaceView === source }
    }

    internal fun setRecordingSink(sink: VideoSink?) {
        if (sink != null) requestTextureOutput("recording needs texture frames")
        recordingSink = sink
    }

    internal fun addSurfaceCallback(callback: SurfaceHolder.Callback) = surfaces.forEach { it.holder.addCallback(callback) }
    internal fun removeSurfaceCallback(callback: SurfaceHolder.Callback) = surfaces.forEach { it.holder.removeCallback(callback) }

    internal fun requestTextureOutput(reason: String) {
        if (hdr || !acceptingFrames || textureRequired) return
        // Decoder workers observe the flag immediately. View mutations remain on the UI thread.
        textureRequired = true
        decoderTarget = null
        NativeInputDiagnostics.addRetained("surface-fallback", "video output switched to EGL textures reason=$reason")
        post {
            if (acceptingFrames) {
                direct?.visibility = GONE
                sdr?.visibility = VISIBLE
                requestLayout()
            }
        }
    }

    init {
        // Video surfaces are display-only. Keeping them non-focusable stops
        // the FG surface/stats from stealing window focus or pointer
        // capture from physical mouse/keyboard/controller input.
        isFocusable = false
        isFocusableInTouchMode = false
        surfaces.forEach { child ->
            child.isFocusable = false
            child.isFocusableInTouchMode = false
            child.isClickable = false
        }
        clipChildren = false
        clipToPadding = false
        surfaces.forEach { child ->
            child.visibility = if (child === surfaceView) VISIBLE else GONE
            addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }
        // Crosshair first, stats last: stats must always draw on top.
        addView(crosshair, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(fgStats, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, ViewGravity.TOP or ViewGravity.START))
        // Publish HDR state so the in-game panel can warn that FG/upscaling
        // cannot run on the HDR path instead of silently doing nothing.
        ModyNowPrefs.frameGenerationFactor(context) // ensure live state loaded
        ModyNowPrefs.live.hdrStreamActive = hdr
        fgView?.holder?.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                // Vote for FG presentation rate on this layer. Without a
                // frame-rate vote SurfaceFlinger may treat the layer as
                // 60Hz content and consume presents at half rate, filling
                // the BufferQueue until swapBuffers blocks ~one interval
                // (swap=9.7ms, source 30/displayed 60 in v0.11 diag).
                // v0.28: vote from panel MAX rate, not current mode: a
                // fixed/current 120 vote capped 3x at 120 displayed on a
                // 180/185Hz tablet (3 presents x 8.3ms = 25ms cycle, so
                // only 40 source/s consumed, source read 40 not 60).
                voteFrameRate(holder.surface)
                // Cap the FG present buffer at 2048 wide: presenting at
                // 2560-3120px twice per source frame is sustained GPU load
                // the phone cannot hold; after minutes it thermally
                // throttled and source fps collapsed (v0.9 report). The
                // compositor scales the buffer to the view; input bounds
                // use the view. Pass the capped size immediately, not the
                // view size, so first frames are not full-panel either.
                val viewWidth = fgView.width
                val viewHeight = fgView.height
                // Performance mode (gaming tablets) presents uncapped;
                // balanced keeps the 2048 cap that phones can sustain.
                // v0.35: 3x caps present at 1920 even in performance
                // mode -- three full-res presents per source frame was
                // work~18ms and displayed fell from 170. Compositor
                // upscales; generated-frame detail loss is minor.
                val presentCap = when {
                    ModyNowPrefs.live.frameGenerationFactor >= 3 -> 1920
                    ModyNowPrefs.live.performanceMode -> 4096
                    else -> 2048
                }
                if (viewWidth > presentCap && viewHeight > 0) {
                    val cappedHeight = viewHeight * presentCap / viewWidth
                    holder.setFixedSize(presentCap, cappedHeight)
                    frameGen.setSurface(holder.surface, presentCap, cappedHeight)
                } else {
                    frameGen.setSurface(holder.surface, viewWidth, viewHeight)
                }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                frameGen.resize(width, height)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                frameGen.setSurface(null, 0, 0)
            }
        })
        direct?.holder?.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                voteFrameRate(holder.surface)
                decoderTarget = when {
                    !acceptingFrames || (!hdr && !prefersDirectSdr) -> null
                    hdr && StreamHdr.displayProfile(context) == null -> null
                    else -> DecoderSurfaceTarget(holder.surface)
                }
                if (hdr && acceptingFrames && decoderTarget == null) NativeInputDiagnostics.add("HDR surface unavailable: display no longer supports HDR10")
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) { decoderTarget = null }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
        })
    }

    fun init(context: EglBase.Context, events: RendererCommon.RendererEvents, config: IntArray,
        drawer: RendererCommon.GlDrawer) {
        this.events = events
        frameGen.setSharedContext(context)
        sdr?.init(context, object : RendererCommon.RendererEvents {
            override fun onFirstFrameRendered() {
                if (acceptingFrames) events.onFirstFrameRendered()
            }
            override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                if (!acceptingFrames) return
                val quarterTurns = ((rotation % 360) + 360) % 360
                publishSize(if (quarterTurns == 90 || quarterTurns == 270) height else width,
                    if (quarterTurns == 90 || quarterTurns == 270) width else height)
                events.onFrameResolutionChanged(width, height, rotation)
            }
        }, config, drawer)
    }

    private fun publishSize(width: Int, height: Int): Boolean {
        val previous = decodedSize
        if (width <= 0 || height <= 0 || (previous?.first == width && previous.second == height)) return false
        decodedSize = width to height
        post {
            // The EGL crop must be recomputed even if a stretched view stays the same size.
            sdr?.requestLayout()
            requestLayout()
        }
        return true
    }

    override fun onFrame(frame: VideoFrame) {
        if (!acceptingFrames) return
        val statNow = android.os.SystemClock.elapsedRealtime()
        if (surfaceStatWindowStart == 0L) surfaceStatWindowStart = statNow
        surfaceFrameCount++
        if (statNow - surfaceStatWindowStart >= 1000) {
            surfaceSourceFps = surfaceFrameCount * 1000f / (statNow - surfaceStatWindowStart)
            surfaceFrameCount = 0
            surfaceStatWindowStart = statNow
        }
        val opaque = frame.buffer as? MediaCodecSurfaceBuffer
        if (opaque != null) {
            // v0.6 bug: on the direct MediaCodec surface path this state was
            // never re-read, so toggling FG/upscaling in the in-game panel
            // did nothing and stats never appeared. Check here too and
            // switch the decoder to texture frames when needed.
            if (updateFrameGenState()) {
                requestTextureOutput("frame generation/upscaling enabled in-game")
                return
            }
            if ((!hdr && !prefersDirectSdr) || !opaque.present()) return
            if (publishSize(frame.rotatedWidth, frame.rotatedHeight)) {
                events?.onFrameResolutionChanged(frame.rotatedWidth, frame.rotatedHeight, 0)
            }
            if (firstFrame) {
                firstFrame = false
                events?.onFirstFrameRendered()
            }
        } else if (sdr != null) {
            // A renderer may be recreated while an existing decoder has already fallen back.
            // Follow the frame type rather than leaving that new direct surface black.
            if (prefersDirectSdr) requestTextureOutput("decoder produced texture frames")
            publishSize(frame.rotatedWidth, frame.rotatedHeight)
            recordingSink?.onFrame(frame)
            if (updateFrameGenState()) {
                frame.retain()
                frameGen.offer(frame)
                if (!firstFrame) return
                firstFrame = false
                events?.onFirstFrameRendered()
                return
            }
            sdr.onFrame(frame)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val frame = decodedSize
        // Direct MediaCodec uses SCALE_TO_FIT. Size the actual output plane so OEM
        // compositors do not have to honor a separate View transform for stretch.
        val (videoWidth, videoHeight) = if (stretchToFit) {
            width to height
        } else {
            aspectFitStreamSurfaceSize(frame?.first ?: 0, frame?.second ?: 0, width, height)
        }
        val x = (width - videoWidth) / 2
        val y = (height - videoHeight) / 2
        surfaces.forEach { surface ->
            surface.layout(x, y, x + videoWidth, y + videoHeight)
        }
        // This override never calls super.onLayout, so FrameLayout never
        // positions fgStats: it stayed at 0x0 and the FG stats were
        // invisible in v0.2. Lay it out explicitly, top-left with margin.
        fgStats.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST),
        )
        val statsX = x + 24
        val statsY = y + 24
        fgStats.layout(statsX, statsY, statsX + fgStats.measuredWidth, statsY + fgStats.measuredHeight)
        crosshair.layout(x, y, x + videoWidth, y + videoHeight)
    }

    fun setEnableHardwareScaler(enabled: Boolean) {
        hardwareScalerRequested = enabled
        // WebRTC sizes fixed buffers for a center crop. Stretch needs the entire picture
        // at the destination aspect, so draw into a layout-sized EGL buffer in that mode.
        sdr?.setEnableHardwareScaler(enabled && !stretchToFit)
    }

    fun setMirror(mirror: Boolean) { sdr?.setMirror(mirror) }
    fun setScalingType(type: RendererCommon.ScalingType) { sdr?.setScalingType(type) }

    fun updateStretchToFit(enabled: Boolean) {
        if (stretchToFit == enabled) return
        stretchToFit = enabled
        if (hardwareScalerRequested) sdr?.setEnableHardwareScaler(!enabled)
        sdr?.requestLayout()
        requestLayout()
    }

    private fun voteFrameRate(surface: android.view.Surface) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        runCatching {
            val panelMaxHz = display?.supportedModes
                ?.maxByOrNull { it.refreshRate }?.refreshRate
                ?: display?.refreshRate ?: 120f
            // v0.31 forced Hz: vote the selected rate exactly.
            val vote = minOf(panelMaxHz, ModyNowPrefs.live.targetHz.toFloat())
                .coerceAtLeast(30f)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(
                    vote,
                    android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    // ALWAYS, not ONLY_IF_SEAMLESS: seamless-only let the
                    // OEM keep 120Hz on the 185Hz tablet (3x stuck at 120).
                    android.view.Surface.CHANGE_FRAME_RATE_ALWAYS,
                )
            } else {
                surface.setFrameRate(
                    vote,
                    android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                )
            }
        }
    }

    @Volatile private var padDiagCache = "pad=none"
    @Volatile private var padDiagAtMs = 0L
    private fun padDiag(): String {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - padDiagAtMs < 2000) return padDiagCache
        padDiagAtMs = now
        padDiagCache = runCatching {
            val pad = android.view.InputDevice.getDeviceIds().asList()
                .mapNotNull { android.view.InputDevice.getDevice(it) }
                .firstOrNull { AndroidControllerInput.isControllerDevice(it) }
            if (pad == null) "pad=none" else
                "pad=" + pad.name.replace(Regex("[^A-Za-z0-9]+"), "-").take(24) +
                    (if (NativeStreamInputRouter.isStreamUiActive()) ":ui" else ":game")
        }.getOrDefault("pad=?")
        return padDiagCache
    }

    /** Returns true when frames should go to the frame-generation renderer. */
    private fun updateFrameGenState(): Boolean {
        // Direct in-memory live state, written by the panel/settings the
        // moment a chip is tapped. No prefs polling in the chain anymore:
        // v0.6/v0.7 toggles silently did nothing on Mody's phone.
        ModyNowPrefs.live.tabletDisplay =
            context.resources.configuration.smallestScreenWidthDp >= 600
        frameGen.factor = ModyNowPrefs.live.frameGenerationFactor
        frameGen.engine = ModyNowPrefs.live.fgEngine
        if (frameGen.performanceMode != ModyNowPrefs.live.performanceMode) {
            frameGen.performanceMode = ModyNowPrefs.live.performanceMode
            // Sustained-performance hint: tells the OEM power HAL this
            // window wants steady clocks (gaming tablets hold them
            // easily). UI-thread only, best-effort.
            val perf = frameGen.performanceMode
            post {
                runCatching {
                    (context as? android.app.Activity)?.window
                        ?.setSustainedPerformanceMode(perf)
                }
            }
        }
        if (frameGen.factor != lastFgFactor || frameGen.engine != lastEngine) {
            lastFgFactor = frameGen.factor
            lastEngine = frameGen.engine
            // Changing FG settings retries a previously failed GL path
            // instead of staying broken until the next stream.
            frameGen.clearFailure()
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - fgFactorCheckedAt > 250) {
            fgFactorCheckedAt = now
            // View mutations belong on the UI thread; onFrame runs on the
            // decoder thread. v0.6 touched the crosshair view from here.
            // Feed thermal status so FG quality steps down before
            // the phone throttles hard enough to starve the decoder.
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                runCatching {
                    val pm = context.getSystemService(android.content.Context.POWER_SERVICE)
                        as android.os.PowerManager
                    frameGen.thermalStatus = pm.currentThermalStatus
                }
            }
            // Frame-rate vote follows FG factor and panel rate: 2x on a
            // 185Hz tablet votes 120 (seamless switch if the panel can),
            // 3x votes up to 180. A fixed 120 vote fought high-refresh
            // panels and presents bunched (tablet p95=18.2ms).
            surfaces.forEach { runCatching { it.holder.surface?.let { s -> voteFrameRate(s) } } }
            post {
                if (!acceptingFrames) return@post
                crosshair.refreshFromPrefs()
                if (!fgStatsLoop) updateFgStats()
            }
        }
        val active = !hdr && fgView != null && !frameGen.failed &&
            frameGen.factor >= 2
        if (active != frameGenActive) {
            frameGenActive = active
            if (active) requestTextureOutput("frame generation needs texture frames")
            post {
                if (!acceptingFrames) return@post
                fgView?.visibility = if (active) VISIBLE else GONE
                if (active) sdr?.visibility = GONE else if (!prefersDirectSdr) sdr?.visibility = VISIBLE
                updateFgStats()
                requestLayout()
            }
        }
        return active
    }

    @Volatile private var fgStatsLoop = false

    private fun updateFgStats() {
        // Stats follow the user's toggle only. v0.6 also required the FG
        // renderer to be active, so with FG off / direct surface / a GL
        // failure the overlay silently vanished.
        val show = ModyNowPrefs.showFrameGenStats(context)
        val wasVisible = fgStats.visibility == VISIBLE
        fgStats.visibility = if (show) VISIBLE else GONE
        // bringToFront on every 500ms tick can disturb focus/pointer
        // capture; only reorder when the overlay first appears.
        if (show && !wasVisible) fgStats.bringToFront()
        if (!show) {
            fgStatsLoop = false
            return
        }
        fgStatsLoop = true
        val stretchFactor = ModyNowPrefs.stretchFactor(context)
        val stretchLabel = if (stretchFactor > 1.001f) {
            "  stretch " + (stretchFactor * 100f).toInt() + "%"
        } else {
            ""
        }
        val fgLabel = if (frameGen.factor >= 2) {
            "FG " + frameGen.factor + "x" + if (frameGen.fgQuality < 2) " (auto)" else ""
        } else {
            "FG off"
        }
        val sourceFps = if (frameGenActive) frameGen.sourceFps else surfaceSourceFps
        val displayedFps = if (frameGenActive) frameGen.displayedFps else surfaceSourceFps
        val pathLabel = when {
            frameGen.failed -> "  FG error"
            hdr -> "  HDR (FG off)"
            frameGenActive -> ""
            prefersDirectSdr -> "  direct"
            else -> ""
        }
        val inputLabel = if (NativeStreamInputRouter.isStreamUiActive()) {
            "  input: UI"
        } else {
            "  input: game"
        }
        // Diagnostics line: one screenshot shows exactly where the chain
        // panel -> live state -> renderer -> presents stands.
        val path = when {
            hdr -> "HDR"
            frameGenActive -> "GL"
            prefersDirectSdr -> "direct"
            else -> "SDR"
        }
        val displayHz = runCatching { display?.refreshRate ?: 0f }.getOrDefault(0f)
        val diag = "diag setFG=" + ModyNowPrefs.live.frameGenerationFactor +
            " rendFG=" + frameGen.factor +
            " eng=" + when (frameGen.engine) {
                2 -> if (frameGen.vkFallback != null) "zerofg-vk-fallback" else "zerofg-vk"
                else -> "mody"
            } +
            (if (frameGen.engine == 2) {
                " vk=" + String.format(java.util.Locale.US, "%.1f", frameGen.vkMs) +
                    " st=" + frameGen.vkStage + " " + frameGen.vkAhbDiag + " " + frameGen.vkDiag
            } else {
                ""
            }) +
            " path=" + path +
            " gen=" + frameGen.generatedFrames +
            " arr=" + frameGen.arrivalFps.toInt() +
            " qd=" + frameGen.queueDepth +
            (if (frameGen.engine == 2) "" else
                " held=" + String.format(java.util.Locale.US, "%.1f", frameGen.heldMs) + "ms") +
            " swap=" + String.format(java.util.Locale.US, "%.1f", frameGen.swapMs) + "ms" +
            " vs=" + String.format(java.util.Locale.US, "%.1f", frameGen.vsyncIntervalMs) + "ms" +
            " disp=" + displayHz.toInt() + "Hz " + DisplayRefreshDiagnostics.compact() +
            " work=" + String.format(java.util.Locale.US, "%.1f", frameGen.presentMs) + "ms" +
            " p95=" + String.format(java.util.Locale.US, "%.1f", frameGen.frameP95Ms) + "ms" +
            " q=" + frameGen.fgQuality +
            " drop=" + frameGen.droppedFrames +
            " therm=" + frameGen.thermalStatus +
            " loop=" + String.format(java.util.Locale.US, "%.1f", frameGen.loopMs) + "ms" +
            " wait=" + String.format(java.util.Locale.US, "%.1f", frameGen.waitMs) + "ms" +
            " perf=" + if (frameGen.performanceMode) "on" else "off" +
            " hz=" + ModyNowPrefs.live.targetHz +
            " touch=" + if (NativeStreamInputRouter.isTouchControllerVisible()) "on" else "off" +
            " " + padDiag() +
            (frameGen.failureReason?.let { " err=" + it.take(60) } ?: "")
        // v0.38: pad counters on line 1 (they were at the end of the
        // long diag line and got clipped off-screen), plus last pad
        // edge + age and measured pad report rate for BT diagnosis.
        // v0.43: decisive input values FIRST on line 1, short enough to
        // never clip: inputmode/evage/cap/padev were at the end of a
        // long line and invisible in the v0.42 screenshot.
        val padLine = " inputmode=" + NativeStreamInputRouter.inputModeDiag +
            " evage=" + NativeStreamInputRouter.padEventAgeLastMs +
            "/" + NativeStreamInputRouter.padEventAgeMaxMs + "ms" +
            " cap=" + if (android.os.Build.VERSION.SDK_INT >= 26 && hasPointerCapture()) "on" else "off" +
            " padev=" + NativeStreamInputRouter.padEventsReceived +
            "/" + NativeStreamInputRouter.padEdgesSent
        val padLine2 = "lastpad=" + NativeStreamInputRouter.lastPadDiag +
            ":" + NativeStreamInputRouter.lastPadAgeMs() + "ms" +
            " padrate=" + NativeStreamInputRouter.padRatePerSec + "/s" +
            " kbmfix=" + if (NativeStreamInputRouter.kbmFixEnabled) "on" else "off" +
            " padpath=" + NativeStreamInputRouter.padPathDiag +
            " rs=" + NativeStreamInputRouter.padResends +
            " states=" + NativeStreamInputRouter.padStateSent +
            " lastkey=" + NativeStreamInputRouter.lastKeyDiag +
            " esc=" + NativeStreamInputRouter.escapeSentCount
        fgStats.text = fgLabel + " source " +
            sourceFps.toInt() + " displayed " + displayedFps.toInt() +
            stretchLabel + pathLabel + inputLabel + padLine +
            "\n" + padLine2 + "\n" + diag
        // Bounds are fixed in onLayout; without this the growing diag
        // text is clipped at the height measured for earlier text.
        fgStats.requestLayout()
        postDelayed({ if (acceptingFrames) updateFgStats() }, 1000)
    }

    /** Called on Main before the native worker tears down the renderer. */
    internal fun prepareForRelease() {
        frameGen.stop()
        acceptingFrames = false
        recordingSink = null
        decoderTarget = null
        // Hide the retiring view without asking SurfaceView to destroy its EGL window while
        // WebRTC can still be inside eglSwapBuffers. Android can still detach the view itself.
        alpha = 0f
    }

    /** Called on the native lifecycle worker. WebRTC waits for its EGL thread here. */
    internal fun release() {
        if (released) return
        released = true
        sdr?.release()
        post { visibility = GONE }
    }
}
