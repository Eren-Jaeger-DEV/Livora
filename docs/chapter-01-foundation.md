# Chapter 01 — Foundation: Phase 0 and Phase 1 Scaffold

**Date:** 2026-08-10
**Commit range:** Initial commit

---

## Context

Starting from an empty repository. The architecture spec (v2) was already defined before any code was written — this chapter documents the translation of that spec into working structure.

---

## What Was Built

### Gradle Configuration

- Root `settings.gradle.kts` + `build.gradle.kts` using Kotlin DSL throughout.
- Version catalog (`gradle/libs.versions.toml`) as the single source of truth for all dependency versions. This is the right approach for a project that will gain modules.
- `gradle.properties`: configuration cache enabled, parallel builds, 4 GB JVM heap, `nonTransitiveRClass` enforced.
- App `build.gradle.kts`: minSdk 26 (95%+ device coverage), targetSdk 35, Java 21 + Kotlin 2.0, Compose compiler plugin.

### Phase 0 — Device Capability Probe

The most important decision in the whole project: probe real encoder performance *before* building anything else.

**`DeviceCapabilityProbe`** runs on first launch:
1. Enumerates hardware H.264/HEVC encoders via `MediaCodecList`. Prefers HEVC for efficiency.
2. Checks advertised support (resolution, fps) via `MediaCodecInfo.VideoCapabilities`.
3. Runs a real 2-second encode benchmark at each candidate tier (FLAGSHIP 1080p30, MID 720p30, LOW 480p30).
4. Measures achieved fps vs target. Requires 85% of target fps to pass.
5. Separately probes 60fps support at the highest passing tier.
6. Reads `PowerManager.getThermalHeadroom()` (API 30+) immediately after the benchmark.
7. Persists the result as a `DeviceProfile` to DataStore.

Why benchmark instead of trusting `MediaCodecInfo`? Advertised capabilities and real-world sustained performance diverge on Mediatek mid-range chips. A device advertising 1080p60 support may only sustain 720p30 under thermal load. We need to know this before showing the user preset options.

**`DeviceProfile`** — immutable snapshot. All fields are measured, none are guessed.

**`DeviceProfileStore`** — DataStore-backed persistence. Typed preference keys, coroutine-native. Returns `null` if no profile exists (probe hasn't run), which the ViewModel uses to show the probe screen.

### Phase 1 — Pipeline Interfaces

Three interfaces define the video pipeline. All are behind abstractions — implementations can be swapped without touching the rest of the system.

**`VideoEncoder`** (`VideoEncoder.kt`):
- `configure(EncoderConfig)` — takes config derived from `DeviceProfile`, never a hardcoded default.
- `inputSurface()` — returns the Surface the GPU compositor writes frames into. This is the core design: no CPU frame copy between compositor and encoder.
- `setOutputListener(EncoderOutputListener)` — push model for encoded data.

**`StreamMuxer`** (`StreamMuxer.kt`):
- Sealed `StreamDestination` class: `RtmpEndpoint` or `LocalFile`. The stream key lives only in memory during the session.
- `connect` / `writeVideo` / `writeAudio` / `disconnect` — the pipeline holds one encoder and fans out to multiple muxers. That's how local recording and live streaming share an encode pass.

**`GpuCompositor`** (`GpuCompositor.kt`):
- `initialize(encoderInputSurface)` — binds to the encoder's input surface.
- `screenInputSurface()` — what `MediaProjection`'s `VirtualDisplay` renders into.
- `setFacecamTexture` / `setOverlay` / `renderFrame` — compositing API.
- OpenGL ES implementation comes in Phase 1 execution. Vulkan is a future swap-in.

### Reliability — State Machine

`StreamState` sealed class models all states: `Idle`, `Connecting`, `Live`, `Degraded`, `Reconnecting`, `Resumed`, `Ended(EndCause)`.

`EndCause` enum is the critical addition: `AUTH_REJECTED` and `API_REJECTION` are explicitly gated behind `endWithApplicationRejection()` — they can never be triggered by the network reconnect loop. This prevents infinite-retrying on a bad stream key.

`StreamSessionStateMachine`:
- Enforces transition guards — only valid transitions proceed; others are logged as `[WARN]`.
- Exponential backoff: 1s, 2s, 4s, 8s, cap at 15s.
- `onNetworkAvailable()` cancels the current backoff and retries immediately — driven by `ConnectivityManager.NetworkCallback` in Phase 2.
- Staleness window check on resume — buffered frames older than 10s are dropped rather than flushed.

### Thermal Governance

`ThermalGovernor` polls `PowerManager.getThermalHeadroom()` every 5 seconds during a live session. The degradation ladder:

1. Overlays reduced (headroom < 0.65)
2. Bitrate reduced to 65% (headroom < 0.40)
3. 30fps cap (headroom < 0.20)
4. User prompt (headroom < 0.05)

The ladder only walks downward. Auto-recovery up the ladder requires a full headroom reset — this prevents bitrate/fps oscillation that would be visible to viewers.

API 29 fallback maps `THERMAL_STATUS_*` integers to headroom equivalents.

### Services

`StreamingForegroundService`:
- `LifecycleService` for coroutine-lifecycle integration.
- `PARTIAL_WAKE_LOCK` held for the session duration — keeps CPU alive when user switches to the game.
- `LocalBinder` for in-process observation from Activities — no IPC overhead.
- Manifest: `foregroundServiceType="mediaProjection|camera|microphone"` — required for API 34+ split-type declarations.
- `stopWithTask=false` — encoding survives when the user minimizes the controller.

`OverlayControllerService`:
- Separate `Service` component — crash isolation from the encoding pipeline.
- Stub for Phase 3. The service boundary is established now to avoid a manifest + process refactor later.

### UI

- `LivoraTheme`: always dark, broadcast studio palette. Deep blacks (`#080C12`), electric blue accent (`#2B7FFF`), live red (`#E5303E`).
- `ProbeScreen`: shown during the 2-3 second first-launch benchmark. Pulse animation on status text.
- `HomeScreen`: displays real `DeviceProfile` data. Tier card (green/orange/red) + capability tiles. Go Live button (wired in Phase 1 execution).
- `MainViewModel`: derives `isProbeRunning` from whether DataStore has a profile — no separate boolean flag.

---

## What Is Deliberately Not Here Yet

- MediaCodec encoder implementation — interface is defined, impl is Phase 1 execution.
- RTMP muxer implementation — `rtmp-rtsp-stream-client-java` to be integrated in Phase 1.
- OpenGL ES compositor implementation — interface defined, GL code is Phase 1.
- `ConnectivityManager.NetworkCallback` wiring — state machine handles the call, callback registration is Phase 2.
- Real overlay rendering for Game Mode — stub service exists, Phase 3.
- Inter font files — need to be downloaded and placed in `res/font/`.

---

## Open Technical Risks Tracked

1. MediaProjection self-capture (architecture spec §5): `VirtualDisplay` with `DISPLAY_FLAG_PRIVATE` approach needs a spike before Game Mode UX is committed. The `OverlayControllerService` stub is intentionally not implemented until this is resolved.
2. `rtmp-rtsp-stream-client-java` maintenance status: verify before Phase 1 integration.
3. `lockHardwareCanvas()` on encoder input surface: some device/API combinations may not support this in the benchmark loop — fallback to `lockCanvas()` may be needed.
