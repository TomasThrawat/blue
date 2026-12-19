# Contributing to Blue

Blue is an Android application built with Kotlin, Jetpack Compose, and Media3. Keep changes small, preserve existing behavior, and validate the complete app after changing shared playback, account, download, or navigation code.

## Repository map

- `app/src/main/java/com/tomasthrawat/blue/MainActivity.kt` — Compose UI, screen state, navigation, and user interactions.
- `MusicRepository.kt` — account-backed library, search, and remote music data.
- `PlayerController.kt` — the app-facing playback API and shared player access.
- `BlueMusicService.kt` — Media3 session service and system media controls.
- `TrackDownloader.kt` and `DownloadNotificationService.kt` — download work and its foreground notification/progress UI.
- `LocalMusicStore.kt` — locally stored music metadata and files.
- `MusicSessionStore.kt`, `MusicSessionValidator.kt`, and `YouTubeAccountParser.kt` — account/session parsing, storage, and validation.
- `playback/` — playback token acquisition, token service, and HTTP support.
- `app/src/main/res/` — Android resources and launcher assets.
- `.github/workflows/` — automated build validation.

## Change boundaries

1. Keep one playback engine. Do not create a second ExoPlayer or MediaSession for a screen or feature; use the existing shared player and `BlueMusicService` session.
2. Treat `PlayerController` as the UI-facing playback boundary. Keep Media3 service lifecycle and notification behavior in the playback/service layer.
3. Keep remote account/library requests in `MusicRepository`; do not duplicate request or parsing logic inside Compose screens.
4. Keep persistent local music data in `LocalMusicStore`; keep download execution and progress in the downloader/service layer.
5. Keep account/session validation centralized in the existing session classes. Never log or commit cookies, tokens, or account data.
6. Keep Android manifest declarations, permissions, service names, and Kotlin package paths synchronized when moving or adding Android components.
7. Do not move or rename existing classes as part of an unrelated feature. If a package reorganization is needed, make it a dedicated change and update imports, manifest component names, tests, and documentation together.
8. Prefer adding focused files under an existing responsibility over growing `MainActivity.kt` with networking, persistence, or service lifecycle code.

## Before opening a pull request

- Build the debug variant with `gradle --no-daemon :app:assembleDebug`.
- Run `gradle --no-daemon :app:testDebugUnitTest` when tests exist or are added.
- Review the diff for accidental changes to unrelated files, manifest entries, permissions, dependencies, and generated artifacts.
- For playback changes, verify in-app play/pause/seek/next/previous, background playback, and the Android media notification.
- For downloads, verify success, failure, cancellation, and progress reporting.
- For account/session changes, verify sign-in, session validation, expiry handling, and that secrets are not logged.
- Ensure the GitHub Actions Android CI check passes before merging.

## Pull request scope

Keep each pull request focused. Describe the behavior changed, compatibility implications, and the checks actually run. Do not claim device-level verification based only on a successful CI build.