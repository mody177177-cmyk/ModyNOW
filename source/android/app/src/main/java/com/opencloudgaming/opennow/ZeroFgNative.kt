package com.opencloudgaming.opennow

/**
 * JNI bridge to the real ZeroFG 1.3 Vulkan frame-generation engine
 * (vendored under cpp/zerofg, Apache-2.0). The native side owns the Vulkan
 * device/queue and records ZeroFG into its own command buffer; decoder
 * frames arrive as AHardwareBuffers copied by the GLES ingest thread, the
 * generated frame comes back in an AHardwareBuffer that GLES presents on
 * the existing surface, so pacing/input/overlays stay on the proven path.
 *
 * Every call reports failure as a non-empty error string instead of
 * throwing: the renderer then falls back to the GLES engines and shows the
 * reason in the diag line. Devices without Vulkan 1.3 /
 * synchronization2 / shaderStorageImageExtendedFormats simply never leave
 * the fallback.
 */
internal object ZeroFgNative {
    private val loaded: Boolean = runCatching {
        System.loadLibrary("opennow_native")
        true
    }.getOrDefault(false)

    /** "" when the Vulkan engine is ready, otherwise the exact reason. */
    fun init(): String =
        if (!loaded) "native library failed to load" else runCatching { nativeInit() }
            .getOrElse { "init exception: ${it.message}" }

    /** Device + Vulkan version once initialized, for the diag line. */
    fun info(): String = if (!loaded) "" else runCatching { nativeInfo() }.getOrDefault("")

    /** Milliseconds the last generation (record+submit+fence) took. */
    fun lastMs(): Double = if (!loaded) 0.0 else runCatching { nativeLastMs() }.getOrDefault(0.0)

    /** vkseq/in-pixel/out-pixel/fence diag proving content actually updates. */
    fun diag(): String = if (!loaded) "" else runCatching { nativeDiag() }.getOrDefault("")

    /** Allocate an RGBA8 AHardwareBuffer usable by GLES and Vulkan. 0 = fail. */
    fun allocBuffer(width: Int, height: Int): Long =
        if (!loaded) 0L else runCatching { nativeAllocBuffer(width, height) }.getOrDefault(0L)

    /** Last AHardwareBuffer_allocate return code (0 = ok), for diag. */
    fun allocError(): Int = if (!loaded) -1 else runCatching { nativeAllocError() }.getOrDefault(-1)

    fun freeBuffer(ptr: Long) {
        if (loaded && ptr != 0L) runCatching { nativeFreeBuffer(ptr) }
    }

    /**
     * Bind [ptr] as the image of GL texture [textureId] in the current EGL
     * context. Re-bind after Vulkan wrote the buffer so GLES re-specifies
     * the texture and sees the new content.
     */
    /** EGL errors from last bind attempt ("egl<preserved>/<none>"), diag. */
    fun bindError(): String =
        if (!loaded) "noload" else runCatching { nativeBindError() }.getOrDefault("exc")

    fun bindBufferToTexture(ptr: Long, textureId: Int): Boolean =
        loaded && ptr != 0L && runCatching { nativeBindBufferToTexture(ptr, textureId) }
            .getOrDefault(false)

    /**
     * Generate one frame per phase between prev/curr into [outs].
     * Fence-waits before returning. "" on success, error string otherwise.
     */
    /** mode: 0 = ZeroFG, 1 = Vulkan clear self-test, 2 = Vulkan copy self-test. */
    fun generate(
        prevPtr: Long,
        currPtr: Long,
        outs: LongArray,
        phases: FloatArray,
        width: Int,
        height: Int,
        seqPrev: Long,
        seqCurr: Long,
        mode: Int = 0,
    ): String = if (!loaded) {
        "native library failed to load"
    } else {
        runCatching {
            nativeGenerate(prevPtr, currPtr, outs, phases, width, height, seqPrev, seqCurr, mode)
        }.getOrElse { "generate exception: ${it.message}" }
    }

    /** Packed average luma of 4 input samples (high byte) / output (low). */
    fun lastLuma(): Int = if (!loaded) 0 else runCatching { nativeLastLuma() }.getOrDefault(0)

    private external fun nativeInit(): String
    private external fun nativeInfo(): String
    private external fun nativeLastMs(): Double
    private external fun nativeDiag(): String
    private external fun nativeAllocBuffer(width: Int, height: Int): Long
    private external fun nativeAllocError(): Int
    private external fun nativeFreeBuffer(ptr: Long)
    private external fun nativeBindBufferToTexture(ptr: Long, textureId: Int): Boolean
    private external fun nativeBindError(): String
    private external fun nativeGenerate(
        prevPtr: Long,
        currPtr: Long,
        outs: LongArray,
        phases: FloatArray,
        width: Int,
        height: Int,
        seqPrev: Long,
        seqCurr: Long,
        mode: Int,
    ): String
    private external fun nativeLastLuma(): Int
}
