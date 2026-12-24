# PulsePlay Studio (All-in-One Android App)

A native Android (**Kotlin + Jetpack Compose + Material 3**) all-in-one app combining:
- **On-device Downloader (`youtubedl-android` + `ffmpeg`):** Download single videos, audio (**MP3, M4A, WAV, FLAC, OPUS**), **4K / 2K / 1080p / 720p / 480p MP4**, and **full playlists** directly on your phone — **no PC or server needed!**
- **Background Music Player (`Media3 ExoPlayer`):** Lock-screen & notification controls, Shuffle, Repeat (`Off / All / One`), seek bar, and **Nightcore Mode** (`Slowed 0.85×`, `Normal`, `Nightcore 1.25×`, `Hyper 1.35×`).
- **Playlists & Library:** Every downloaded track auto-appears in **Library**, plus **Liked Songs**, custom **Playlists**, and search.
- **Share from YouTube:** Tap **Share → PulsePlay Studio** on any YouTube / YouTube Music link to pre-fill the URL automatically.

## Easiest Way to Get the `.apk` on Your Phone (GitHub Actions — Zero Installs!)
1. Create a free GitHub repository (e.g. `pulseplay-studio`).
2. Upload all files inside this folder to the repo (including `.github/workflows/build-apk.yml`).
3. Open the **Actions** tab on GitHub — **`Build PulsePlay Studio APK`** runs automatically (~4–6 min).
4. On your **Android phone**, open the finished workflow run → tap **`PulsePlayStudio-APK`** to download `PulsePlayStudio-debug.apk` → open it to install!

## Alternative: Build Locally in Android Studio
1. Install **Android Studio** on your PC.
2. Open `C:\Users\lenov\.gemini\antigravity\scratch\pulseplay-studio`.
3. Wait for Gradle sync, then click **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Copy `app/build/outputs/apk/debug/app-debug.apk` to your phone and install.

## Note
Personal use only — only download content you own or have permission to save.
Tap the **update icon** (top-right inside the app) anytime YouTube changes something to update the embedded `yt-dlp` engine without reinstalling the app.
