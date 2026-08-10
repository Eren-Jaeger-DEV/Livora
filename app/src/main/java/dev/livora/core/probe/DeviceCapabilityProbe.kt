package dev.livora.core.probe

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private const val TAG = "[LiveraProbe]"

/**
 * Probes real-world hardware encoder capability.
 *
 * This is NOT based solely on MediaCodecInfo.getVideoCapabilities() advertised values —
 * those lie on a significant fraction of mid-range SoCs. Instead this runs a short
 * timed encode loop at each candidate tier and measures actual achieved fps.
 *
 * Must be called once on first launch, before any UI is shown that references
 * resolution/fps presets.
 */
class DeviceCapabilityProbe(private val powerManager: PowerManager?) {

    companion object {
        private const val BENCHMARK_DURATION_MS = 2000L
        private const val MIN_ACCEPTABLE_FPS_RATIO = 0.85f  // tolerate up to 15% frame drop
        private const val FRAME_DROP_HARD_LIMIT = 0.70f     // below this = tier fails

        // Candidate tiers from highest to lowest. Probe walks down until one passes.
        private val CANDIDATE_TIERS = listOf(
            EncodeCandidateConfig(
                label = "FLAGSHIP_1080p30",
                width = 1920, height = 1080, fps = 30,
                bitrateBps = 6_000_000,
                targetTier = DeviceTier.FLAGSHIP
            ),
            EncodeCandidateConfig(
                label = "MID_720p30",
                width = 1280, height = 720, fps = 30,
                bitrateBps = 3_000_000,
                targetTier = DeviceTier.MID
            ),
            EncodeCandidateConfig(
                label = "LOW_480p30",
                width = 854, height = 480, fps = 30,
                bitrateBps = 1_500_000,
                targetTier = DeviceTier.LOW
            )
        )
    }

    /**
     * Run the full probe. Suspends on IO dispatcher — never call on main thread.
     *
     * @return [DeviceProfile] populated entirely from real measurements.
     * @throws ProbeFailedException if no viable encoder is found at any tier.
     */
    suspend fun run(): DeviceProfile = withContext(Dispatchers.Default) {
        Log.i(TAG, "Starting capability probe")

        val codecInfo = selectBestHardwareEncoder() ?: run {
            Log.w(TAG, "No hardware H.264/HEVC encoder found, falling back to software")
            selectSoftwareEncoder()
        } ?: throw ProbeFailedException("Device has no viable video encoder")

        Log.i(TAG, "Selected encoder: ${codecInfo.name} (${codecInfo.supportedTypes.first()})")

        val codecMime = preferredMime(codecInfo)
        val videoCapabilities = codecInfo
            .getCapabilitiesForType(codecMime)
            .videoCapabilities

        // Walk candidate tiers from highest to lowest.
        var lastSuccessful: BenchmarkResult? = null
        var successTier: DeviceTier = DeviceTier.LOW

        for (candidate in CANDIDATE_TIERS) {
            // First check advertised support before spending time on a benchmark.
            if (!videoCapabilities.isSizeSupported(candidate.width, candidate.height)) {
                Log.i(TAG, "Skipping ${candidate.label}: size not advertised as supported")
                continue
            }
            if (!videoCapabilities.areSizeAndRateSupported(
                    candidate.width.toDouble(), candidate.height.toDouble(), candidate.fps.toDouble()
                )
            ) {
                Log.i(TAG, "Skipping ${candidate.label}: fps not advertised as supported")
                continue
            }

            Log.i(TAG, "Benchmarking ${candidate.label}...")
            val result = runEncodeBenchmark(codecInfo.name, codecMime, candidate)

            Log.i(
                TAG,
                "${candidate.label}: achieved ${result.achievedFps} fps " +
                    "(${result.framesEncoded} frames in ${result.durationMs}ms)"
            )

            if (result.achievedFps / candidate.fps >= MIN_ACCEPTABLE_FPS_RATIO) {
                lastSuccessful = result
                successTier = candidate.targetTier
                Log.i(TAG, "${candidate.label} PASSED")
                break   // highest tier that passes is our tier
            } else {
                Log.w(TAG, "${candidate.label} FAILED (fps ratio below threshold)")
            }
        }

        val best = lastSuccessful
            ?: throw ProbeFailedException("All candidate tiers failed benchmark")

        val thermalHeadroom = readThermalHeadroom()

        DeviceProfile(
            primaryCodecMime = codecMime,
            encoderName = codecInfo.name,
            maxValidatedWidth = best.candidate.width,
            maxValidatedHeight = best.candidate.height,
            maxValidatedBitrateBps = best.candidate.bitrateBps,
            supports60fps = probe60fps(codecInfo.name, codecMime, best.candidate),
            thermalHeadroomAfterBenchmark = thermalHeadroom,
            tier = successTier,
            recordedAtMs = System.currentTimeMillis()
        ).also {
            Log.i(TAG, "Probe complete: tier=${it.tier} encoder=${it.encoderName} " +
                "thermal=${it.thermalHeadroomAfterBenchmark}")
        }
    }

    // -------------------------------------------------------------------------
    // Encoder selection
    // -------------------------------------------------------------------------

    private fun selectBestHardwareEncoder(): MediaCodecInfo? {
        val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        val hevcHw = codecs.firstOrNull { it.isEncoder && !it.isSoftwareOnly && it.supportsType("video/hevc") }
        val avcHw = codecs.firstOrNull { it.isEncoder && !it.isSoftwareOnly && it.supportsType("video/avc") }
        // Prefer HEVC for efficiency, fall back to AVC for compatibility
        return hevcHw ?: avcHw
    }

    private fun selectSoftwareEncoder(): MediaCodecInfo? {
        val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        return codecs.firstOrNull { it.isEncoder && it.supportsType("video/avc") }
    }

    private fun preferredMime(info: MediaCodecInfo): String {
        return if (info.supportsType("video/hevc")) "video/hevc" else "video/avc"
    }

    // -------------------------------------------------------------------------
    // Encode benchmark
    // -------------------------------------------------------------------------

    private suspend fun runEncodeBenchmark(
        encoderName: String,
        mime: String,
        candidate: EncodeCandidateConfig
    ): BenchmarkResult = withContext(Dispatchers.Default) {
        val format = MediaFormat.createVideoFormat(mime, candidate.width, candidate.height).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, candidate.bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, candidate.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
        }

        val codec = MediaCodec.createByCodecName(encoderName)
        var inputSurface: Surface? = null
        var framesEncoded = 0
        val startMs = System.currentTimeMillis()
        var endMs = startMs

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()

            // We feed synthetic frames by locking the surface canvas for the duration.
            // Real frames come from MediaProjection in production; here we just measure
            // encoder throughput.
            val frameIntervalMs = (1000L / candidate.fps)
            val deadlineMs = startMs + BENCHMARK_DURATION_MS

            while (System.currentTimeMillis() < deadlineMs) {
                val canvas = inputSurface.lockHardwareCanvas()
                if (canvas != null) {
                    canvas.drawARGB(255, 0, 0, 0)
                    inputSurface.unlockCanvasAndPost(canvas)
                    framesEncoded++
                }
                delay(frameIntervalMs)
            }
            endMs = System.currentTimeMillis()

            // Drain encoder
            val bufferInfo = MediaCodec.BufferInfo()
            withTimeoutOrNull(1000) {
                var eos = false
                codec.signalEndOfInputStream()
                while (!eos) {
                    val idx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    if (idx >= 0) {
                        eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(idx, false)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Benchmark exception for ${candidate.label}: ${e.message}")
            endMs = System.currentTimeMillis()
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { inputSurface?.release() }
        }

        val durationMs = (endMs - startMs).coerceAtLeast(1)
        val achievedFps = framesEncoded * 1000f / durationMs

        BenchmarkResult(candidate, framesEncoded, durationMs, achievedFps)
    }

    private suspend fun probe60fps(
        encoderName: String,
        mime: String,
        baseCandidate: EncodeCandidateConfig
    ): Boolean {
        val candidate60 = baseCandidate.copy(fps = 60, label = "${baseCandidate.label}_60fps")
        return runCatching {
            val result = runEncodeBenchmark(encoderName, mime, candidate60)
            result.achievedFps / 60f >= MIN_ACCEPTABLE_FPS_RATIO
        }.getOrElse { false }
    }

    // -------------------------------------------------------------------------
    // Thermal
    // -------------------------------------------------------------------------

    @Suppress("NewApi")  // Guarded by version check
    private fun readThermalHeadroom(): Float {
        if (Build.VERSION.SDK_INT < 30 || powerManager == null) return -1f
        return runCatching { powerManager.getThermalHeadroom(5) }.getOrElse { -1f }
    }

    // -------------------------------------------------------------------------
    // Internal types
    // -------------------------------------------------------------------------

    private data class EncodeCandidateConfig(
        val label: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrateBps: Int,
        val targetTier: DeviceTier
    )

    private data class BenchmarkResult(
        val candidate: EncodeCandidateConfig,
        val framesEncoded: Int,
        val durationMs: Long,
        val achievedFps: Float
    )
}

class ProbeFailedException(message: String) : Exception(message)

private fun MediaCodecInfo.supportsType(mime: String): Boolean =
    supportedTypes.any { it.equals(mime, ignoreCase = true) }

private val MediaCodecInfo.isSoftwareOnly: Boolean
    get() = name.startsWith("OMX.google") || name.startsWith("c2.android")
