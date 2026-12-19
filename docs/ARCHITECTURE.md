# Blue architecture

This document records the current source layout and the boundaries new features must respect. It intentionally describes the existing structure rather than moving working Android components in a documentation-only change.

## Runtime layers

```text
Compose UI (MainActivity)
        |
        +---- MusicRepository ---- account/library/search data
        |
        +---- PlayerController --- shared ExoPlayer
                                      |
                                      +---- BlueMusicService
                                      |       MediaSession + system controls
                                      |
                                      +---- playback/ token and HTTP support
        |
        +---- TrackDownloader ---- DownloadNotificationService
        |
        +---- LocalMusicStore ---- local music persistence
```

## Source ownership

| Area | Current files | Responsibility |
| --- | --- | --- |
| UI and navigation | `MainActivity.kt`, `AccountSelection.kt`, `AccountLoginActivity.kt` | Compose screens, UI state, and account interaction surfaces. |
| Remote music data | `MusicRepository.kt` | Account-backed library and search operations. |
| Playback | `PlayerController.kt`, `BlueMusicService.kt` | Shared playback control, MediaSession lifecycle, and system media integration. |
| Playback support | `playback/` | Token acquisition/service and HTTP support used by playback. |
| Downloads | `TrackDownloader.kt`, `DownloadNotificationService.kt` | Download operations, progress, and foreground notification. |
| Local data | `LocalMusicStore.kt` | Local music storage and metadata. |
| Account/session | `MusicSessionStore.kt`, `MusicSessionValidator.kt`, `YouTubeAccountParser.kt` | Session persistence, validation, and account parsing. |
| Android integration | `AndroidManifest.xml`, `res/` | Permissions, components, themes, and app resources. |

## Invariants for safe extensions

- There must be one authoritative playback engine shared by the UI and the MediaSession service. A new screen must not instantiate its own player.
- The MediaSession service must remain discoverable by Android system media controllers. Keep its manifest service declaration, exported state, intent filter, and foreground playback type aligned with `BlueMusicService`.
- UI code requests operations through existing repository/controller boundaries; it should not own service lifecycle or duplicate network/session logic.
- Session credentials are private runtime data. Do not place them in source, resources, logs, test fixtures, or documentation.
- Download progress and playback state have different lifecycles. Do not couple download completion to the player's foreground service.
- Any package/file move involving Android components must update manifest class names and all call sites in the same change.

## Suggested future package layout

The current app code mostly lives in `com.tomasthrawat.blue`, with playback token support already in `playback/`. A future, dedicated refactor may group classes into `ui/`, `data/`, `player/`, `downloads/`, and `account/`. Do not perform that move opportunistically while adding features: first establish tests, move one responsibility at a time, update manifest references where applicable, and require a clean Android CI build after each step.