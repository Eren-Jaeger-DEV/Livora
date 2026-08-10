package dev.livora

import android.app.Application
import android.util.Log
import dev.livora.core.probe.DeviceCapabilityProbe
import dev.livora.core.probe.DeviceProfileStore
import dev.livora.core.probe.ProbeFailedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "[LivoraApp]"

/**
 * Application entry point.
 *
 * Responsibilities:
 *   1. On first launch: run Phase 0 device capability probe in the background.
 *   2. Expose [deviceProfileStore] as a process-wide singleton so Activities
 *      and Services can observe the profile without re-running the probe.
 *
 * The probe runs asynchronously — the UI shows a splash/onboarding screen
 * while it completes. Nothing in the UI should offer resolution/fps/bitrate
 * choices until the probe result is available.
 */
class LivoraApp : Application() {

    val deviceProfileStore: DeviceProfileStore by lazy { DeviceProfileStore(this) }
    private val appScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "[INFO] Livora app starting")
        maybeRunCapabilityProbe()
    }

    private fun maybeRunCapabilityProbe() {
        appScope.launch {
            val alreadyProbed = deviceProfileStore.hasProfile.first()
            if (alreadyProbed) {
                Log.i(TAG, "[INFO] Device profile already exists — skipping probe")
                return@launch
            }

            Log.i(TAG, "[INFO] No device profile found — running Phase 0 probe")
            val powerManager = getSystemService(POWER_SERVICE) as android.os.PowerManager
            val probe = DeviceCapabilityProbe(powerManager)

            val profile = try {
                probe.run()
            } catch (e: ProbeFailedException) {
                Log.e(TAG, "[FAIL] Capability probe failed: ${e.message}")
                // The app should surface an error and potentially refuse to offer
                // streaming if no viable encoder was found. Handled in MainActivity.
                return@launch
            }

            deviceProfileStore.save(profile)
            Log.i(TAG, "[PASS] Device profile saved: tier=${profile.tier}")
        }
    }
}
