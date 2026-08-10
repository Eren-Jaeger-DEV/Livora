package dev.livora.core.pipeline

/**
 * Contract for the muxer/transport layer.
 *
 * A muxer accepts encoded video (and optionally audio) bytes and delivers
 * them to a destination — RTMP ingest, local MP4 file, or both in parallel.
 *
 * The pipeline holds exactly ONE [VideoEncoder] and routes its output to one
 * or more [StreamMuxer] instances. This is how local recording and live
 * streaming share the same encoder without a second encode pass.
 */
interface StreamMuxer {

    /**
     * Connect to the destination (RTMP socket, file handle, etc.).
     * Suspending — performs the handshake before returning.
     *
     * @throws MuxerConnectionException on failure.
     */
    suspend fun connect(destination: StreamDestination)

    /**
     * Write a video packet to the destination.
     * Must only be called after a successful [connect].
     *
     * @param data Encoded video bytes (NAL units for H.264/HEVC).
     * @param presentationTimeUs Presentation timestamp in microseconds.
     * @param isKeyFrame True if this packet contains an IDR/keyframe.
     */
    suspend fun writeVideo(
        data: ByteArray,
        presentationTimeUs: Long,
        isKeyFrame: Boolean
    )

    /**
     * Write an audio packet. Optional — implementations may no-op this
     * if they only handle video (e.g. a clip-only muxer).
     */
    suspend fun writeAudio(
        data: ByteArray,
        presentationTimeUs: Long
    ) {}

    /**
     * Flush pending packets and close the connection cleanly.
     * After this, [connect] must be called again to reuse.
     */
    suspend fun disconnect()

    /** Returns true if currently connected and able to accept writes. */
    val isConnected: Boolean
}

/**
 * Where this muxer should send output.
 */
sealed class StreamDestination {
    /** RTMPS endpoint for a live streaming platform. */
    data class RtmpEndpoint(
        val url: String,
        /** Stream key held only in memory — never persisted in this class. */
        val streamKey: String
    ) : StreamDestination()

    /** Local MP4 file for recording/clip export. */
    data class LocalFile(val absolutePath: String) : StreamDestination()
}

class MuxerConnectionException(message: String, cause: Throwable? = null) : Exception(message, cause)
class MuxerWriteException(message: String, cause: Throwable? = null) : Exception(message, cause)
