package com.pulseplay.studio.data

data class LocalTrack(
    val id: String,
    val title: String,
    val artist: String,
    val path: String,
    val format: String,
    val sizeBytes: Long,
    val isVideo: Boolean = false,
    val isDeviceFile: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val thumbnailPath: String? = null,
    val folderLabel: String = "Music",
    val albumName: String = "Singles"
)

data class UserPlaylist(
    val id: String,
    val name: String,
    val trackPaths: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

data class DownloadJob(
    val id: String,
    val url: String,
    val label: String,
    val status: String, // queued | downloading | completed | error
    val progress: Float = 0f,
    val detail: String = "",
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

enum class DownloadMode(val label: String) {
    AUDIO("Audio Only"),
    VIDEO("Video (MP4)")
}

enum class AudioFormatOption(val ext: String, val label: String) {
    MP3("mp3", "MP3 · 320 kbps"),
    M4A("m4a", "M4A · AAC"),
    WAV("wav", "WAV · Lossless"),
    FLAC("flac", "FLAC · Lossless"),
    OPUS("opus", "OPUS · Compact")
}

enum class VideoQualityOption(val maxHeight: Int?, val label: String) {
    Q2160(2160, "4K Ultra HD (2160p)"),
    Q1440(1440, "2K Quad HD (1440p)"),
    Q1080(1080, "1080p Full HD"),
    Q720(720, "720p HD"),
    Q480(480, "480p Data Saver"),
    BEST(null, "Best Available")
}

enum class SpeedMode(val rate: Float, val pitch: Float, val label: String) {
    SLOWED(0.85f, 0.90f, "Slowed"),
    NORMAL(1.0f, 1.0f, "Normal"),
    NIGHTCORE(1.25f, 1.20f, "Nightcore"),
    HYPER(1.35f, 1.28f, "Hyper")
}

enum class AudioFocusBehavior(val label: String, val subtitle: String) {
    PAUSE_DUCK("Pause & Duck", "Pause · Lower volume for short sounds"),
    PAUSE_ONLY("Always Pause", "Pause whenever another app plays audio"),
    IGNORE("Keep Playing", "Play over other apps without pausing")
}

enum class LibrarySubTab(val id: String, val label: String) {
    ALL_MUSIC("ALL_MUSIC", "All Music"),
    RECENTLY_ADDED("RECENTLY_ADDED", "Recently Added"),
    GENRES("GENRES", "Genres"),
    ALBUMS("ALBUMS", "Albums"),
    ARTISTS("ARTISTS", "Artists"),
    PLAYLISTS("PLAYLISTS", "Playlists"),
    LOCAL("LOCAL", "Local");

    companion object {
        fun fromId(id: String): LibrarySubTab? = entries.find { it.id == id }
    }
}

enum class ThemeAccent(val id: String, val label: String, val primaryHex: Long, val secondaryHex: Long) {
    VIOLET("violet", "Royal Purple", 0xFF9B5CFF, 0xFFFF2D55),
    ROSE("rose", "Neon Rose", 0xFFFF2D55, 0xFF9B5CFF),
    CRIMSON("crimson", "Crimson Red", 0xFFE53935, 0xFFFF7043),
    MAGENTA("magenta", "Berry Pink", 0xFFD81B60, 0xFF8E24AA),
    BLUE("blue", "Electric Blue", 0xFF3B82F6, 0xFF00D4FF),
    CYAN("cyan", "Ocean Cyan", 0xFF00B8D4, 0xFF0288D1),
    EMERALD("emerald", "Emerald", 0xFF10B981, 0xFF00897B),
    FOREST("forest", "Forest Green", 0xFF2E7D32, 0xFF66BB6A),
    AMBER("amber", "Solar Amber", 0xFFFB8C00, 0xFFF4511E),
    GOLD("gold", "Sunset Gold", 0xFFFFB300, 0xFFFF6F00);

    companion object {
        fun fromId(id: String?): ThemeAccent = entries.find { it.id == id } ?: VIOLET
    }
}

data class AppSettings(
    val themeId: String = ThemeAccent.VIOLET.id,
    val backgroundImagePath: String? = null,
    val backgroundDim: Float = 0.62f,
    val continueInBackground: Boolean = true,
    val autoPlayNext: Boolean = true,
    val audioFocusBehavior: AudioFocusBehavior = AudioFocusBehavior.PAUSE_DUCK,
    val downloadThumbnails: Boolean = true,
    val fastAndroidClient: Boolean = true,
    val hideShortTracks: Boolean = false,
    val creatorAlertsEnabled: Boolean = true,
    val dailyPicksAlertsEnabled: Boolean = true,
    val autoDownloadVideoWithAudio: Boolean = true,
    val autoFetchLyrics: Boolean = true,
    val defaultSpeedMode: SpeedMode = SpeedMode.NORMAL,
    val excludedFolders: Set<String> = emptySet(),
    val libraryTabOrder: List<String> = LibrarySubTab.entries.map { it.id },
    val hiddenLibraryTabs: Set<String> = emptySet()
)
