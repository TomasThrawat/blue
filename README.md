# Blue

Blue is an Android music player built with Kotlin and Jetpack Compose. Its YouTube Music account, library, search and playback paths use one session and the same InnerTubeX stream-extraction stack used by Metrolist.

## Account and library

- Connect opens YouTube's account sign-in flow in an in-app WebView and returns to YouTube Music.
- Blue stores the authenticated web session and the associated visitor/account context in private app storage. Android backup is disabled.
- The Library reads the account's **Liked music** playlist (`VLLM`) and follows continuation pages.
- Search and liked songs use the same InnerTube session and parsed song metadata.
- Song artwork is displayed from the returned thumbnail metadata. The catalogue starts empty; there are no bundled demo tracks.
- Shuffle creates a shuffled queue from the currently loaded songs.

## Playback

Blue uses InnerTubeX's stream extractor and QuackJS-backed player cipher handling, then sends the resolved audio URL and its required request headers to Media3 ExoPlayer. The app does not implement its own signature-cipher parser or a separate Google Sign-In / YouTube Data API account path.

InnerTubeX is an independent upstream dependency: [MetrolistGroup/innertubex](https://github.com/MetrolistGroup/innertubex). InnerTubeX is licensed under GPL-3.0; review its license and the obligations that apply when distributing Blue with this dependency. Blue does not copy Metrolist source files.

YouTube's web interfaces and stream availability can change. Playback availability can depend on YouTube's client requirements and session state. Sign in again when the stored session expires.

## Build

- JDK 25
- Android SDK 37.2 (compile SDK; target SDK remains 35)
- Gradle 9.9.4

GitHub Actions builds the debug APK on pushes and pull requests to `main`.
