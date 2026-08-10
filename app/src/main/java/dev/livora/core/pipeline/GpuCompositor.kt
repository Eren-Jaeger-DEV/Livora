package dev.livora.core.pipeline

import android.view.Surface

/**
 * Contract for the GPU compositing stage.
 *
 * The compositor sits between the screen capture surface and the encoder input
 * surface. It blends the game/screen frame with optional overlays (facecam, text,
 * alerts) entirely on the GPU — no CPU frame copy, no Compose canvas in this path.
 *
 * Implementations use OpenGL ES (Phase 1) or Vulkan (future). The interface
 * isolates the rest of the pipeline from that choice.
 */
interface GpuCompositor {

    /**
     * Initialize GL/Vulkan context and compile shaders.
     * Must be called on a thread with an active GL context (or Vulkan instance).
     *
     * @param encoderInputSurface The Surface provided by [VideoEncoder.inputSurface].
     *   The compositor renders its final frame into this surface, which the encoder
     *   reads directly.
     */
    fun initialize(encoderInputSurface: Surface)

    /**
     * The surface the compositor exposes for incoming screen/game frames.
     * Bind this to a SurfaceTexture that receives the MediaProjection VirtualDisplay output.
     *
     * Only valid after [initialize].
     */
    fun screenInputSurface(): Surface

    /**
     * Attach or detach a face-cam texture.
     * Pass null to remove the facecam layer.
     */
    fun setFacecamTexture(textureId: Int?)

    /**
     * Add or update a text overlay.
     *
     * @param id Stable identifier for this overlay — reuse to update, pass null
     *   to remove an existing overlay with this id.
     * @param config Layout and style config, or null to remove.
     */
    fun setOverlay(id: String, config: OverlayConfig?)

    /** Push a composed frame to the encoder surface. Call at the target fps rate. */
    fun renderFrame()

    /** Release GL context, textures, and encoder surface binding. */
    fun release()
}

/**
 * Configuration for a single overlay layer.
 * Intentionally minimal for Phase 1 — expanded in Phase 3.
 */
data class OverlayConfig(
    /** Normalized position (0.0-1.0) from top-left. */
    val xNorm: Float,
    val yNorm: Float,
    /** Normalized size (0.0-1.0) relative to output frame. */
    val widthNorm: Float,
    val heightNorm: Float,
    val opacity: Float = 1.0f
)
