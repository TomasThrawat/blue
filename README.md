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


## YouTube Music account (liked music)
- Connect YouTube Music opens a Google sign-in WebView and keeps the web session in private app storage (backups are disabled). Disconnect in Library clears it.
- The Library shows your YouTube Music "Liked music" playlist (all pages, not capped at 1,000) using the unofficial YouTube Music web API, which can change without notice.
- Offline downloads are not implemented in Blue: "Download in YouTube Music" opens the official Liked music playlist in the YouTube Music app, where its own download feature applies.

## Device music and downloads
- The Device tab imports audio through Android's system document picker and plays selected local files with AndroidX Media3 ExoPlayer.
- Direct HTTPS audio-file URLs can be queued with Android DownloadManager and saved under the public `Music/Blue` folder. Only use URLs for files you own or are authorized to download.
- YouTube and YouTube Music page URLs are not direct audio-file downloads; YouTube Music playback and offline downloads remain in the official app.
