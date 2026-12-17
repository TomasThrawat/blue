# Blue

Independent Android music-player project built with Kotlin and Jetpack Compose.

## Current implementation
- Dark violet Home, Search, Library and full-screen player UI.
- Local sample catalogue and search.
- Google authorization request for the read-only YouTube scope.
- YouTube Data API liked-videos fetch with pagination (up to 1,000 results).
- YouTube liked video items can be opened in the official YouTube Music app.

## Important limitations
The YouTube Data API returns the authenticated channel's liked YouTube videos. It does not guarantee a YouTube Music-only library, so the list may contain non-music videos. The app does not extract YouTube Music audio, bypass restrictions, or implement unauthorized downloads. Actual playback of YouTube items is handed to the official YouTube Music app. The in-app sample player is still a UI preview, not a connected audio engine.

## Google Cloud setup required
Before account linking can work on a real install:
1. Create a Google Cloud project and enable YouTube Data API v3.
2. Configure the OAuth consent screen and register an Android OAuth client for package `com.tomasthrawat.blue` using the signing certificate SHA-1 for the build you install.
3. Ensure the OAuth app is in an allowed testing/publishing state for the account.
4. Build and install Blue, then grant the requested YouTube read-only permission.

No client secret or password is embedded in this app. Authorization uses Google's Android authorization client and the least-privilege YouTube read-only scope.

## Minim reference
Blue is independent and is not a fork. The Minim repository contains account/cloud sync, local library database, search/discovery, playlist import, lyrics/captions, artwork, playback service, queue controls, sleep timer and offline-management modules. Minim is GPL-3.0; any source code reused from it must comply with that license. The current Blue code does not copy Minim source files.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. GitHub Actions builds the debug APK.


## Local audio playback and authorized downloads

- Import one or more audio files from device storage using Android's document picker.
- Local files are played in-app using AndroidX Media3 ExoPlayer.
- Batch download accepts direct HTTPS audio-file URLs only for files you own or are licensed to download. Android Download Manager handles downloads and system notifications.
- YouTube liked-video metadata and YouTube Music catalog search are not downloadable audio sources. YouTube playback remains in the official embedded player; this app does not extract or save YouTube streams.

Note: local playback currently lives in the app process; a persistent MediaSession foreground service and lock-screen controls are not included in this change.


## Background playback and search reliability

- Local audio imported with Android's document picker is played by a `MediaSessionService` backed by Media3 ExoPlayer. Android's media-session notification exposes play/pause and track metadata, and the session provides lock-screen/system media controls while playback is active.
- Audio focus is handled by ExoPlayer. The playback service is separate from the activity, so local playback can continue when the UI is closed.
- YouTube Music liked items remain video/catalog entries. They open through the official embedded YouTube player; this app does not extract protected streams, turn them into local audio files, or download them.
- Search requests now retry transient network failures and HTTP 429/5xx responses with bounded delays. Parser unit tests cover song entries, browse entries, and empty responses. The YouTube Music search endpoint is an undocumented web interface, so upstream changes or access restrictions can still interrupt live search.
- Background playback and lock-screen controls apply to imported local audio and other authorized direct audio sources, not the embedded YouTube player.
