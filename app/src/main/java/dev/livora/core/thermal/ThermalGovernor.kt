package dev.livora.core.thermal

import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "[LivoraThermal]"

/**
 * Current active degradation step the app has applied.
 *
 * The app walks *down* this ladder automatically as thermal or battery
 * pressure increases. It never silently terminates the stream — the
 * bottom of the ladder prompts the user instead.
 */
enum class DegradationStep {
    /** All features enabled. Normal operation. */
    NONE,

    /** Animated overlays and GIF alerts disabled. */
    OVERLAYS_REDUCED,

    /** Bitrate dropped by [ThermalGovernor.BITRATE_REDUCTION_FACTOR]. */
    BITRATE_REDUCED,

    /** Frame rate capped at 30fps regardless of user selection. */
    FPS_CAPPED_30,

    /**
     * Thermal pressure is at maximum. Cannot safely degrade further
     * automatically — the user must be notified and decide.
     */
    USER_ACTION_REQUIRED
}

/**
 * Actively monitors thermal and battery state during a live session and
 * applies the degradation ladder defined in the v2 architecture spec.
 *
 * This is NOT passive monitoring — it takes action.
 *
 * API 30+ uses [PowerManager.getThermalHeadroom]; below 30, it uses
 * [PowerManager.currentThermalStatus] (API 29) or falls back to a noop
 * implementation. All version checks are guarded at runtime.
 */
class ThermalGovernor(
    private val powerManager: PowerManager,
    private val listener: DegradationListener
) {
    companion object {
        private const val POLL_INTERVAL_MS = 5_000L
        private const val HEADROOM_MODERATE = 0.65f  // walk to step 1 below this
        private const val HEADROOM_SERIOUS = 0.40f   // walk to step 2
        private const val HEADROOM_SEVERE = 0.20f    // walk to step 3
        private const val HEADROOM_CRITICAL = 0.05f  // walk to step 4 (user prompt)

        const val BITRATE_REDUCTION_FACTOR = 0.65f   // reduce to 65% of configured bitrate
    }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var pollJob: Job? = null

    private val _currentStep = MutableStateFlow(DegradationStep.NONE)
    val currentStep: StateFlow<DegradationStep> = _currentStep.asStateFlow()

    /** Start polling. Call when a stream session goes Live. */
    fun start() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                evaluate()
            }
        }
        Log.i(TAG, "[INFO] Thermal governor started")
    }

    /** Stop polling. Call when the stream session ends. */
    fun stop() {
        pollJob?.cancel()
        _currentStep.value = DegradationStep.NONE
        Log.i(TAG, "[INFO] Thermal governor stopped")
    }

    private fun evaluate() {
        val headroom = readHeadroom()
        Log.i(TAG, "[INFO] Thermal headroom: $headroom")

        val newStep = when {
            headroom < 0f -> DegradationStep.NONE   // API not available, no action
            headroom <= HEADROOM_CRITICAL -> DegradationStep.USER_ACTION_REQUIRED
            headroom <= HEADROOM_SEVERE -> DegradationStep.FPS_CAPPED_30
            headroom <= HEADROOM_SERIOUS -> DegradationStep.BITRATE_REDUCED
            headroom <= HEADROOM_MODERATE -> DegradationStep.OVERLAYS_REDUCED
            else -> DegradationStep.NONE
        }

        // Only advance the ladder downward — never auto-recover upward without
        // a full headroom reset. This prevents oscillation.
        val currentOrdinal = _currentStep.value.ordinal
        val newOrdinal = newStep.ordinal

        if (newOrdinal > currentOrdinal) {
            Log.w(TAG, "[WARN] Degradation: ${_currentStep.value} -> $newStep (headroom=$headroom)")
            _currentStep.value = newStep
            listener.onDegradationStepChanged(newStep, headroom)
        }
    }

    @Suppress("NewApi")
    private fun readHeadroom(): Float {
        return when {
            Build.VERSION.SDK_INT >= 30 ->
                runCatching { powerManager.getThermalHeadroom(5) }.getOrElse { -1f }
            Build.VERSION.SDK_INT == 29 ->
                // Map THERMAL_STATUS_* to a rough headroom equivalent
                mapThermalStatusToHeadroom(powerManager.currentThermalStatus)
            else -> -1f
        }
    }

    @Suppress("NewApi")
    private fun mapThermalStatusToHeadroom(status: Int): Float = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> 1.0f
        PowerManager.THERMAL_STATUS_LIGHT -> 0.70f
        PowerManager.THERMAL_STATUS_MODERATE -> 0.50f
        PowerManager.THERMAL_STATUS_SEVERE -> 0.30f
        PowerManager.THERMAL_STATUS_CRITICAL -> 0.10f
        PowerManager.THERMAL_STATUS_EMERGENCY -> 0.02f
        PowerManager.THERMAL_STATUS_SHUTDOWN -> 0.0f
        else -> -1f
    }
}

interface DegradationListener {
    /**
     * Called when the degradation step changes (always advances, never retreats
     * automatically). Implementations should apply the step immediately:
     *   - [DegradationStep.OVERLAYS_REDUCED] -> disable animated overlay layers
     *   - [DegradationStep.BITRATE_REDUCED]  -> request encoder bitrate change
     *   - [DegradationStep.FPS_CAPPED_30]    -> drop encoder fps
     *   - [DegradationStep.USER_ACTION_REQUIRED] -> surface a warning dialog
     *
     * @param headroom The thermal headroom value that triggered this step.
     */
    fun onDegradationStepChanged(step: DegradationStep, headroom: Float)
}
