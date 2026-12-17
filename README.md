# Blue

Independent Android music player built with Kotlin and Jetpack Compose.

## Implemented UI
- Home, Search and Library navigation.
- Search over the sample catalogue by title, artist and album.
- Liked-songs collection (currently in-memory preview state).
- Full-screen now-playing design with seek control and previous/play/next controls.
- Compact mini-player.

## Not implemented yet
Google/YouTube Music sign-in, real account liked-song sync, actual audio playback, persistent library storage, background playback and downloads. All displayed tracks are sample data and player controls are UI-only. The next phase is supported account/library capabilities and local-media playback, without extracting YouTube Music audio or bypassing access restrictions.

## Minim reference
Blue is an independent project, not a fork. Minim contains feature areas including account/cloud sync, library database, search/discovery, playlists/import, lyrics/captions, artwork, playback service, queue controls, sleep timer and offline management. Minim is GPL-3.0; any source code reused from it must comply with that license. This UI increment was written independently and no Minim source files were copied.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. GitHub Actions runs the Android debug build on pushes and pull requests.
