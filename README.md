# Livora

Native Android vertical streaming platform. Built for creators who stream mobile gameplay.

## Current Status

**Phase 0 + Phase 1 foundation — in active development.**

| Phase | Status | Description |
|---|---|---|
| Phase 0 | In Progress | Device capability probe — hardware encoder benchmark, thermal headroom, device tier assignment |
| Phase 1 | Scaffolded | Core pipeline interfaces — MediaProjection, GPU compositor, MediaCodec encoder, RTMP muxer |
| Phase 2 | Planned | Reliability — state machine, ConnectivityManager reconnect, thermal governance |
| Phase 3 | Planned | Creator features — overlays, scenes, Game Mode controller |
| Phase 4 | Planned | Recording and clips |
| Phase 5 | Planned | Advanced platform — multistreaming, backend, analytics |

## Architecture

Native Kotlin + Jetpack Compose. No cross-platform runtime.

```
Screen/Game Surface (MediaProjection)
        |
        v
GPU Compositor (OpenGL ES) -- merges screen + facecam + overlays
        |
        v
MediaCodec (hardware H.264/HEVC encoder, device-profile-tuned)
        |
        v
RTMP Muxer --> YouTube Live
        |
        +-> Local MP4 (recording / replay buffer)
```

Key architectural decisions:

- **Phase 0 first.** Hardware encoder capability is probed on first launch before any UI shows resolution choices. Advertised MediaCodecInfo values lie on Mediatek mid-range SoCs. We benchmark.
- **GPU compositing.** Overlays are blended via an OpenGL ES render pass writing directly into the encoder input surface. No Compose canvas in the video path.
- **Formal state machine.** IDLE -> CONNECTING -> LIVE -> DEGRADED -> RECONNECTING -> RESUMED/ENDED. Application-layer rejections (invalid stream key, quota) never trigger the network reconnect loop.
- **Active thermal governance.** A degradation ladder (overlays off -> bitrate reduced -> 30fps cap -> user prompt) runs continuously during sessions. Never silently drops the stream.

## Requirements

- **Android SDK 26+** (minSdk)
- **Target SDK 35**
- Java 21 / Kotlin 2.0

## Build

1. Open in Android Studio (Hedgehog or newer).
2. Android SDK 35 + build tools 35.x required.
3. Run on a physical device — the encoder benchmark requires real hardware.
4. `./gradlew assembleDebug`

## Project Structure

```
app/src/main/java/dev/livora/
  core/
    probe/        -- Phase 0: DeviceCapabilityProbe, DeviceProfile, DeviceProfileStore
    pipeline/     -- Phase 1: VideoEncoder, StreamMuxer, GpuCompositor interfaces
    reliability/  -- StreamState sealed class, StreamSessionStateMachine
    service/      -- StreamingForegroundService, OverlayControllerService
    thermal/      -- ThermalGovernor, DegradationStep
  ui/
    screens/      -- HomeScreen, ProbeScreen
    viewmodel/    -- MainViewModel
    theme/        -- Color, Typography, Theme
```

## Docs

Development blog: [`docs/`](docs/)

## License

Proprietary. All rights reserved.
