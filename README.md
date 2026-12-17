# Blue

An independent Android music-player project built with Kotlin and Jetpack Compose.

## Current status
The first commit provides a native Android project and a dark violet UI prototype:
- Home, Search, and Library navigation
- Liked-songs preview using demo data
- Mini-player UI with local play/pause and next-track state

Google/YouTube Music sign-in, account library synchronization, and real streaming are not implemented yet. The preview clearly labels the account sync as unavailable.

## YouTube Music
The next phase will investigate supported account authorization and library access. Blue will use official playback/offline options where available; it will not extract YouTube Music audio files or bypass access restrictions.

## Minim source
Blue is a separate project, not a fork. Minim (TomasThrawat/Minim) is GPL-3.0. Any Minim source reused later must retain notices and comply with GPL-3.0. Reused components will be documented as they are integrated.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. GitHub Actions builds a debug APK on pushes and pull requests.
