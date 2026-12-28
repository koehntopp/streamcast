# 0002 — Android stack and playback

Status: proposed (2026-12-28)

## Context

The app needs reliable background audio, lock-screen and Bluetooth/steering
wheel controls, and a testable architecture. Target users include cars with
Bluetooth head units.

## Decision

- Kotlin, Jetpack Compose, Material 3. minSdk 26 (Android 8.0), target current
  SDK. Confirmed 2026-12-28.
- Theme (decided 2026-12-28): dark, light, and auto (follow the system),
  default auto. The choice is persisted in Jetpack DataStore preferences and
  applied through a Compose theme wrapper around isSystemInDarkTheme. Both
  palettes are hand-checked for contrast; the amber accent works on dark and
  on light surfaces.
- Single Activity. ViewModels per feature (Library, Player) over a shared
  repository layer. Unidirectional data flow with StateFlow; UI renders state,
  sends events.
- Playback: Media3 ExoPlayer inside a MediaSessionService (foreground service,
  type mediaPlayback). This is what makes lock-screen controls, notification
  controls, Bluetooth play/pause and steering-wheel buttons work, and it is the
  precondition for any later Android Auto support.
- Storage: Room for subscriptions, episodes, chapters and play progress.
- Feed refresh: WorkManager periodic work (platform minimum ~15 min) plus
  manual pull-to-refresh. No instant push in v1.

## Consequences

- The foreground service needs the mediaPlayback permission declared, and
  Android 13+ needs POST_NOTIFICATIONS granted for the playback notification.
  First-run explanation required.
- WorkManager cannot guarantee new episodes appear immediately; the UI must not
  promise that.
- MediaSession wiring is testable with a fake media source; see ADR 0005.
