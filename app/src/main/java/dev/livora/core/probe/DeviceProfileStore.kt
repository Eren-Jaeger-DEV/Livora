package dev.livora.core.probe

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.deviceProfileStore: DataStore<Preferences> by preferencesDataStore("device_profile")

/**
 * Persists and retrieves [DeviceProfile] from DataStore.
 *
 * Using DataStore rather than SharedPreferences for coroutine-native access
 * and type-safe preference keys.
 */
class DeviceProfileStore(private val context: Context) {

    private object Keys {
        val CODEC_MIME = stringPreferencesKey("codec_mime")
        val ENCODER_NAME = stringPreferencesKey("encoder_name")
        val MAX_WIDTH = intPreferencesKey("max_width")
        val MAX_HEIGHT = intPreferencesKey("max_height")
        val MAX_BITRATE = intPreferencesKey("max_bitrate_bps")
        val SUPPORTS_60FPS = booleanPreferencesKey("supports_60fps")
        val THERMAL_HEADROOM = floatPreferencesKey("thermal_headroom")
        val TIER = stringPreferencesKey("tier")
        val RECORDED_AT_MS = longPreferencesKey("recorded_at_ms")
    }

    val profile: Flow<DeviceProfile?> = context.deviceProfileStore.data.map { prefs ->
        val mime = prefs[Keys.CODEC_MIME] ?: return@map null
        val encoder = prefs[Keys.ENCODER_NAME] ?: return@map null
        val width = prefs[Keys.MAX_WIDTH] ?: return@map null
        val height = prefs[Keys.MAX_HEIGHT] ?: return@map null
        val bitrate = prefs[Keys.MAX_BITRATE] ?: return@map null
        val supports60 = prefs[Keys.SUPPORTS_60FPS] ?: false
        val thermal = prefs[Keys.THERMAL_HEADROOM] ?: -1f
        val tierName = prefs[Keys.TIER] ?: return@map null
        val recordedAt = prefs[Keys.RECORDED_AT_MS] ?: return@map null

        DeviceProfile(
            primaryCodecMime = mime,
            encoderName = encoder,
            maxValidatedWidth = width,
            maxValidatedHeight = height,
            maxValidatedBitrateBps = bitrate,
            supports60fps = supports60,
            thermalHeadroomAfterBenchmark = thermal,
            tier = DeviceTier.valueOf(tierName),
            recordedAtMs = recordedAt
        )
    }

    suspend fun save(profile: DeviceProfile) {
        context.deviceProfileStore.edit { prefs ->
            prefs[Keys.CODEC_MIME] = profile.primaryCodecMime
            prefs[Keys.ENCODER_NAME] = profile.encoderName
            prefs[Keys.MAX_WIDTH] = profile.maxValidatedWidth
            prefs[Keys.MAX_HEIGHT] = profile.maxValidatedHeight
            prefs[Keys.MAX_BITRATE] = profile.maxValidatedBitrateBps
            prefs[Keys.SUPPORTS_60FPS] = profile.supports60fps
            prefs[Keys.THERMAL_HEADROOM] = profile.thermalHeadroomAfterBenchmark
            prefs[Keys.TIER] = profile.tier.name
            prefs[Keys.RECORDED_AT_MS] = profile.recordedAtMs
        }
    }

    /** Returns true if a profile exists, meaning Phase 0 has already run. */
    val hasProfile: Flow<Boolean> = profile.map { it != null }
}
