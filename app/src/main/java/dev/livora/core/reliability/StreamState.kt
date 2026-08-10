package dev.livora.core.reliability

/**
 * All possible states of the streaming session lifecycle.
 *
 * State transitions are enforced by [StreamSessionStateMachine].
 * No silent state mutations — every transition is logged and
 * optionally observed via the exposed StateFlow.
 */
sealed class StreamState {

    /** No session active. Initial state on app start. */
    data object Idle : StreamState()

    /** RTMP handshake in progress. */
    data object Connecting : StreamState()

    /** Stream is live and healthy. */
    data object Live : StreamState()

    /**
     * Stream is live but degraded — packet loss detected, RTT rising,
     * or encoder buffer is backing up. Still connected, actively
     * monitoring for recovery.
     *
     * @param reason Human-readable diagnostic string for UI/logging.
     */
    data class Degraded(val reason: String) : StreamState()

    /**
     * Socket closed or send failures exceeded threshold.
     * Buffering encoded frames locally (bounded ring buffer).
     * Attempting exponential-backoff reconnection.
     *
     * @param attempt Current reconnect attempt number (1-indexed).
     * @param nextAttemptInMs Milliseconds until next attempt.
     */
    data class Reconnecting(val attempt: Int, val nextAttemptInMs: Long) : StreamState()

    /**
     * Reconnect succeeded. Flushing buffered frames if within
     * the staleness window, then transitioning to [Live].
     */
    data object Resumed : StreamState()

    /**
     * Session ended — either gracefully by user, by max reconnect
     * attempts exhausted, or by an application-layer rejection that
     * must not trigger a network-level retry (e.g. invalid stream key,
     * API quota, ToS enforcement).
     *
     * @param cause Discriminated reason so the UI can show the right message.
     */
    data class Ended(val cause: EndCause) : StreamState()
}

/**
 * Why a session ended. Critical to distinguish these — application-layer
 * rejections must NEVER trigger the same reconnect loop as a WiFi drop.
 */
enum class EndCause {
    /** User explicitly stopped the stream. */
    USER_STOPPED,

    /** Max reconnect attempts exhausted after a network failure. */
    MAX_RETRIES_EXHAUSTED,

    /** YouTube / ingest server rejected the stream key or credentials. */
    AUTH_REJECTED,

    /** YouTube API quota exceeded or ToS enforcement. */
    API_REJECTION,

    /** A non-recoverable encoder or MediaProjection error. */
    ENCODER_FATAL,

    /** RTMP initial handshake timed out. */
    CONNECTION_TIMEOUT
}
