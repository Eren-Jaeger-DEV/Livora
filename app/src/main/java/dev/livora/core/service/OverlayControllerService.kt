package dev.livora.core.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log

private const val TAG = "[LivoraOverlay]"

/**
 * Hosts the Game Mode floating controller overlay.
 *
 * Intentionally a separate Service from [StreamingForegroundService] — a crash
 * or ANR in the controller UI cannot take down the encoding pipeline.
 *
 * Implementation note (Phase 3):
 *   The controller renders via SYSTEM_ALERT_WINDOW on a WindowManager Surface.
 *   The surface used by the controller must NOT be the same VirtualDisplay
 *   that MediaProjection captures. See architecture spec §5 (MediaProjection
 *   self-capture problem) for the VirtualDisplay/Presentation approach.
 *
 * This is a stub for Phase 1 — the service boundary and manifest declarations
 * are established now so Phase 3 doesn't require an architectural retrofit.
 */
class OverlayControllerService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "[INFO] Overlay controller service created (stub)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "[INFO] Overlay controller start command")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "[INFO] Overlay controller service destroyed")
        super.onDestroy()
    }
}
