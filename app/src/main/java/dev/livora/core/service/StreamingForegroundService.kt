package dev.livora.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import dev.livora.R
import dev.livora.core.reliability.StreamSessionStateMachine
import dev.livora.core.reliability.StreamState
import dev.livora.core.thermal.DegradationListener
import dev.livora.core.thermal.DegradationStep
import dev.livora.core.thermal.ThermalGovernor
import dev.livora.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val TAG = "[LivoraService]"
private const val NOTIFICATION_CHANNEL_ID = "livora_streaming"
private const val NOTIFICATION_ID = 1001
private const val WAKELOCK_TAG = "dev.livora:streaming_session"

/**
 * Long-running foreground service that owns the streaming pipeline.
 *
 * This service is the process boundary that keeps encoding alive
 * while the user returns to the game. It must NOT be stopped by the
 * system — this is enforced by:
 *   1. FOREGROUND_SERVICE type declarations in the manifest
 *   2. A PARTIAL_WAKE_LOCK held for the session duration
 *   3. stopWithTask=false in the manifest
 *
 * The service exposes a [LocalBinder] so bound UI components can observe
 * [StreamSessionStateMachine.state] directly without IPC overhead.
 */
class StreamingForegroundService : LifecycleService(), DegradationListener {

    // Binder for local (same-process) clients
    inner class LocalBinder : Binder() {
        val service: StreamingForegroundService get() = this@StreamingForegroundService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    val stateMachine = StreamSessionStateMachine(
        onStateChange = { state -> onStreamStateChanged(state) }
    )

    private var thermalGovernor: ThermalGovernor? = null
    private var wakeLock: PowerManager.WakeLock? = null

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "[INFO] Service created")
        createNotificationChannel()

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        thermalGovernor = ThermalGovernor(powerManager, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_START_STREAM -> handleStartStream()
            ACTION_STOP_STREAM -> handleStopStream()
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    override fun onDestroy() {
        serviceScope.cancel()
        releaseWakeLock()
        thermalGovernor?.stop()
        Log.i(TAG, "[INFO] Service destroyed")
        super.onDestroy()
    }

    // -------------------------------------------------------------------------
    // Stream control
    // -------------------------------------------------------------------------

    private fun handleStartStream() {
        Log.i(TAG, "[INFO] Starting stream session")
        startForeground(NOTIFICATION_ID, buildNotification("Connecting..."))
        acquireWakeLock()
        stateMachine.startConnecting()
        thermalGovernor?.start()
    }

    private fun handleStopStream() {
        Log.i(TAG, "[INFO] Stopping stream session by user request")
        stateMachine.stopByUser()
        thermalGovernor?.stop()
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // -------------------------------------------------------------------------
    // State observation
    // -------------------------------------------------------------------------

    private fun onStreamStateChanged(state: StreamState) {
        Log.i(TAG, "[INFO] Stream state -> ${state::class.simpleName}")

        val notificationText = when (state) {
            is StreamState.Connecting -> "Connecting..."
            is StreamState.Live -> "Live"
            is StreamState.Degraded -> "Live (degraded: ${state.reason})"
            is StreamState.Reconnecting -> "Reconnecting (attempt ${state.attempt})..."
            is StreamState.Resumed -> "Reconnected"
            is StreamState.Ended -> {
                releaseWakeLock()
                thermalGovernor?.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            is StreamState.Idle -> return
        }

        updateNotification(notificationText)
    }

    // -------------------------------------------------------------------------
    // Thermal governance
    // -------------------------------------------------------------------------

    override fun onDegradationStepChanged(step: DegradationStep, headroom: Float) {
        Log.w(TAG, "[WARN] Thermal degradation: $step (headroom=$headroom)")
        // TODO (Phase 2): wire into encoder/compositor to apply each step
        updateNotification(
            when (step) {
                DegradationStep.NONE -> "Live"
                DegradationStep.OVERLAYS_REDUCED -> "Live (overlays reduced)"
                DegradationStep.BITRATE_REDUCED -> "Live (bitrate reduced)"
                DegradationStep.FPS_CAPPED_30 -> "Live (30fps cap active)"
                DegradationStep.USER_ACTION_REQUIRED -> "Live - thermal warning"
            }
        )
    }

    // -------------------------------------------------------------------------
    // Notification
    // -------------------------------------------------------------------------

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Livora Streaming",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active streaming session"
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(status: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, StreamingForegroundService::class.java).apply {
                action = ACTION_STOP_STREAM
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Livora")
            .setContentText(status)
            .setSmallIcon(R.drawable.ic_stream_notification)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_stop, "Stop", stopIntent)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification(status: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(status))
    }

    // -------------------------------------------------------------------------
    // Wake lock
    // -------------------------------------------------------------------------

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            WAKELOCK_TAG
        ).also { it.acquire(8 * 60 * 60 * 1_000L) } // max 8 hours
        Log.i(TAG, "[INFO] Wake lock acquired")
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
                Log.i(TAG, "[INFO] Wake lock released")
            }
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START_STREAM = "dev.livora.action.START_STREAM"
        const val ACTION_STOP_STREAM = "dev.livora.action.STOP_STREAM"

        fun startIntent(context: Context): Intent =
            Intent(context, StreamingForegroundService::class.java)
                .apply { action = ACTION_START_STREAM }

        fun stopIntent(context: Context): Intent =
            Intent(context, StreamingForegroundService::class.java)
                .apply { action = ACTION_STOP_STREAM }
    }
}
