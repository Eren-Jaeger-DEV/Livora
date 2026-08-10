package dev.livora.core.probe

/**
 * Tiers a device based on the real-world encoder benchmark results.
 * Tier is determined at Phase 0 and gates which presets are offered in the UI.
 */
enum class DeviceTier {
    /** Cannot sustain 720p30 encode. Only 480p is offered. */
    LOW,

    /** Sustained 720p30, possibly 720p60 with throttling risk. */
    MID,

    /** Sustained 1080p30+, 720p60 stable. */
    FLAGSHIP
}

/**
 * Immutable snapshot of what the device's video encoder can actually deliver
 * under real-world thermal load. Produced by [DeviceCapabilityProbe] on first
 * launch and cached to DataStore.
 *
 * All resolution/fps/bitrate values here are *validated* — meaning an actual
 * encode loop ran and sustained the target without dropping frames beyond
 * the acceptable threshold.
 */
data class DeviceProfile(
    /** Codec MIME type selected as primary, e.g. "video/avc" (H.264) or "video/hevc" */
    val primaryCodecMime: String,

    /** Hardware encoder name as reported by MediaCodecInfo.getName() */
    val encoderName: String,

    /** Validated maximum width at 30fps without frame drops */
    val maxValidatedWidth: Int,

    /** Validated maximum height at 30fps without frame drops */
    val maxValidatedHeight: Int,

    /** Validated maximum bitrate (bps) at the max validated resolution */
    val maxValidatedBitrateBps: Int,

    /** Whether 60fps was validated without degradation at max resolution */
    val supports60fps: Boolean,

    /**
     * Thermal headroom reading (0.0 - 1.0) captured immediately after the
     * benchmark run. Lower = device was already thermally stressed.
     * -1.0 if thermal API not available (API < 30).
     */
    val thermalHeadroomAfterBenchmark: Float,

    val tier: DeviceTier,

    /** Unix timestamp (ms) when this profile was recorded */
    val recordedAtMs: Long
)
