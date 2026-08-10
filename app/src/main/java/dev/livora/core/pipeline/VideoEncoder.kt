package dev.livora.core.pipeline

import android.view.Surface

/**
 * Contract for the hardware video encoder stage of the pipeline.
 *
 * Implementations wrap MediaCodec. The surface returned by [inputSurface]
 * is what the GPU compositor writes frames into — no CPU frame copy.
 *
 * Output side delivers encoded bytes via [EncoderOutputListener].
 */
interface VideoEncoder {

    /**
     * Prepare the encoder with the given configuration.
     * Must be called before [start].
     *
     * @throws EncoderConfigException if the device cannot satisfy the config.
     */
    fun configure(config: EncoderConfig)

    /**
     * Returns the Surface that the compositor should render into.
     * Only valid after [configure] and before [release].
     */
    fun inputSurface(): Surface

    /** Start encoding. Frames presented to [inputSurface] will be encoded. */
    fun start()

    /** Register a listener to receive encoded output buffers. */
    fun setOutputListener(listener: EncoderOutputListener)

    /**
     * Signal that no more input frames will be submitted.
     * The encoder will flush remaining frames and call
     * [EncoderOutputListener.onEndOfStream].
     */
    fun signalEndOfInput()

    /** Release all resources. Encoder is unusable after this. */
    fun release()
}

/**
 * Encoder configuration derived from [DeviceProfile] and user-selected preset.
 * All fields are validated before being passed here — no defaults inside the encoder.
 */
data class EncoderConfig(
    val codecMime: String,
    val encoderName: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateBps: Int,
    /** I-frame interval in seconds. 2s for live streaming. */
    val iFrameIntervalSeconds: Int = 2
)

/** Receives raw encoded video data from the encoder. */
interface EncoderOutputListener {
    /** Called for each encoded video packet ready to be muxed. */
    fun onEncodedFrame(data: ByteArray, presentationTimeUs: Long, isKeyFrame: Boolean)

    /** Called when the encoder has flushed and shut down cleanly. */
    fun onEndOfStream()

    /** Called on an unrecoverable encoder error. Pipeline must be torn down. */
    fun onEncoderError(cause: Throwable)
}

class EncoderConfigException(message: String) : Exception(message)
