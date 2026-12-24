package com.pulseplay.studio.downloader

import android.content.Context
import com.pulseplay.studio.data.AudioFormatOption
import com.pulseplay.studio.data.DownloadMode
import com.pulseplay.studio.data.VideoQualityOption
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

class MediaDownloader(
    private val context: Context,
    private val audioDir: File,
    private val videoDir: File
) {
    private val mediaExts = setOf("mp3", "m4a", "wav", "flac", "opus", "ogg", "mp4", "mkv", "webm")
    private val cookiesFile: File
        get() = File(context.filesDir, "yt_cookies.txt")
    private val archiveFile: File
        get() = File(context.filesDir, "downloaded_archive.txt")

    @Volatile
    private var updatedNightlyThisSession = false

    fun hasCookies(): Boolean = cookiesFile.exists() && cookiesFile.length() > 50

    fun updateEngine(nightly: Boolean = true): Result<String> {
        return try {
            val channel = if (nightly) YoutubeDL.UpdateChannel._NIGHTLY else YoutubeDL.UpdateChannel._STABLE
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, channel)
            Result.success(status?.name ?: "Updated")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun cancel(processId: String) {
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {
        }
    }

    /**
     * Extracts & normalizes a single clean YouTube / YouTube Music URL.
     * Fixes accidental double-pastes like:
     *   "https://music.youtube.com/playlist?list=https://music.youtube.com/playlist?list=PLxxxx"
     */
    fun sanitizeUrl(raw: String, includePlaylist: Boolean): String {
        val text = raw.trim().replace(Regex("[?&]drli=\\d+"), "")

        // Look for the LAST real YouTube playlist ID (e.g. PL..., OLAK..., UU..., FL..., RD...)
        val playlistMatches = Regex("""[?&]list=((?:PL|OLAK|UU|FL|RD|LL)[A-Za-z0-9_-]{8,})""").findAll(text).toList()
        val videoMatches = Regex("""(?:[?&]v=|youtu\.be/|/shorts/)([A-Za-z0-9_-]{11})""").findAll(text).toList()

        if (includePlaylist && playlistMatches.isNotEmpty()) {
            val plId = playlistMatches.last().groupValues[1]
            return "https://www.youtube.com/playlist?list=$plId"
        }

        if (videoMatches.isNotEmpty()) {
            val vidId = videoMatches.last().groupValues[1]
            return "https://www.youtube.com/watch?v=$vidId"
        }

        // Fallback: take the last http(s) URL token in the string
        val urls = Regex("""https?://[^\s]+""").findAll(text).map { it.value }.toList()
        val candidate = urls.lastOrNull() ?: text
        return candidate
            .replace("://music.youtube.com/", "://www.youtube.com/")
            .replace("://m.youtube.com/", "://www.youtube.com/")
    }

    private fun countMediaFiles(dir: File): Int {
        if (!dir.exists()) return 0
        return dir.walkTopDown().count { it.isFile && it.extension.lowercase() in mediaExts }
    }

    private data class Strategy(
        val name: String,
        val clientArg: String?,
        val audioFormat: String,
        val videoFormat: String,
        val allowThumb: Boolean,
        val allowMetadata: Boolean,
        val clearCache: Boolean = false
    )

    private fun buildStrategies(videoQuality: VideoQualityOption): List<Strategy> {
        val h = videoQuality.maxHeight
        val primaryVid = if (h == null) "bv*+ba/b/best" else "bv*[height<=$h]+ba/b[height<=$h]/b/best"
        return listOf(
            Strategy(
                name = "Default (latest yt-dlp)",
                clientArg = null,
                audioFormat = "ba/bestaudio/b/best",
                videoFormat = primaryVid,
                allowThumb = true,
                allowMetadata = true,
                clearCache = false
            ),
            Strategy(
                name = "Web/TV Embedded",
                clientArg = "youtube:player-client=web_embedded,web,tv",
                audioFormat = "b/ba/best",
                videoFormat = "b/best",
                allowThumb = false,
                allowMetadata = false,
                clearCache = true
            ),
            Strategy(
                name = "Android Client",
                clientArg = "youtube:player_client=android",
                audioFormat = "b/ba/best",
                videoFormat = "b/best",
                allowThumb = false,
                allowMetadata = false,
                clearCache = false
            ),
            Strategy(
                name = "Universal Stream (18)",
                clientArg = "youtube:player_client=android_vr,ios,mweb",
                audioFormat = "18/b/ba",
                videoFormat = "18/b",
                allowThumb = false,
                allowMetadata = false,
                clearCache = false
            )
        )
    }

    fun download(
        processId: String,
        url: String,
        mode: DownloadMode,
        audioFormat: AudioFormatOption,
        videoQuality: VideoQualityOption,
        includePlaylist: Boolean,
        downloadThumbnails: Boolean = true,
        fastAndroidClient: Boolean = true,
        onProgress: (Float, String) -> Unit,
        onItemComplete: () -> Unit = {}
    ): Result<String> {
        val outDir = if (mode == DownloadMode.AUDIO) audioDir else videoDir
        if (!outDir.exists()) outDir.mkdirs()
        val beforeCount = countMediaFiles(outDir)
        val cleanUrl = sanitizeUrl(url, includePlaylist)
        val isPlaylistUrl = cleanUrl.contains("list=")

        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return Result.failure(RuntimeException("Invalid link — paste a valid YouTube or YouTube Music URL."))
        }

        fun executeStrategy(strategy: Strategy): Result<String> {
            val request = YoutubeDLRequest(cleanUrl)

            if (includePlaylist && isPlaylistUrl) {
                request.addOption(
                    "-o",
                    "${outDir.absolutePath}/%(playlist_title|Playlist)s/%(playlist_index)02d - %(title).90s.%(ext)s"
                )
                request.addOption("--yes-playlist")
                request.addOption("--ignore-errors")
                request.addOption("--skip-unavailable-fragments")
                request.addOption("--no-abort-on-error")
            } else {
                request.addOption("-o", "${outDir.absolutePath}/%(title).100s.%(ext)s")
                request.addOption("--no-playlist")
            }

            if (strategy.clearCache) {
                request.addOption("--rm-cache-dir")
            }

            strategy.clientArg?.let { request.addOption("--extractor-args", it) }

            if (hasCookies()) {
                request.addOption("--cookies", cookiesFile.absolutePath)
            }

            request.addOption("--newline")
            request.addOption("--no-warnings")
            request.addOption("--geo-bypass")
            request.addOption("--http-chunk-size", "10M")
            request.addOption("--socket-timeout", "25")
            request.addOption("--concurrent-fragments", "4")
            request.addOption("--no-mtime")
            request.addOption("--retries", "3")
            request.addOption("--fragment-retries", "3")
            // Automatically ignore already-downloaded songs (by video ID & filename!)
            request.addOption("--download-archive", archiveFile.absolutePath)
            request.addOption("--no-overwrites")

            if (downloadThumbnails && strategy.allowThumb) {
                request.addOption("--write-thumbnail")
            }

            if (mode == DownloadMode.AUDIO) {
                request.addOption("-f", strategy.audioFormat)
                request.addOption("-x")
                request.addOption("--audio-format", audioFormat.ext)
                if (audioFormat == AudioFormatOption.MP3 || audioFormat == AudioFormatOption.M4A) {
                    request.addOption("--audio-quality", "0")
                }
                if (audioFormat != AudioFormatOption.WAV && strategy.allowMetadata) {
                    request.addOption("--embed-metadata")
                    request.addOption("--parse-metadata", "title:%(artist)s - %(title)s")
                    if (audioFormat == AudioFormatOption.MP3 || audioFormat == AudioFormatOption.M4A) {
                        request.addOption("--embed-thumbnail")
                    }
                    // Also grab subtitles/lyrics sidecar if available on YouTube
                    request.addOption("--write-subs")
                    request.addOption("--write-auto-subs")
                    request.addOption("--sub-langs", "en.*,en")
                    request.addOption("--sub-format", "lrc/vtt/srt")
                }
            } else {
                request.addOption("-f", strategy.videoFormat)
                request.addOption("--merge-output-format", "mp4")
            }

            var lastErrorLine = ""
            var currentItem = 0
            var totalItems = 0
            val itemRegex = Regex("""Downloading item (\d+) of (\d+)""")

            return try {
                YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                    val rawLine = line.trim()
                    if (rawLine.startsWith("ERROR:")) {
                        lastErrorLine = rawLine
                    }
                    val match = itemRegex.find(rawLine)
                    if (match != null) {
                        currentItem = match.groupValues[1].toIntOrNull() ?: currentItem
                        totalItems = match.groupValues[2].toIntOrNull() ?: totalItems
                        onProgress(
                            if (totalItems > 0) ((currentItem - 1).toFloat() / totalItems * 100f) else 0f,
                            "Track $currentItem of $totalItems · Fetching..."
                        )
                        return@execute
                    }
                    if (rawLine.startsWith("[info] Writing video thumbnail") ||
                        rawLine.startsWith("[info] Downloading")
                    ) {
                        val prefix = if (totalItems > 0) "Track $currentItem/$totalItems · " else ""
                        onProgress(progress.coerceIn(0f, 98f), "${prefix}Preparing media...")
                        return@execute
                    }
                    if (rawLine.contains("[ExtractAudio]") || rawLine.contains("Deleting original file")) {
                        val prefix = if (totalItems > 0) "Track $currentItem/$totalItems · " else ""
                        onProgress(99f, "${prefix}Saving audio...")
                        onItemComplete()
                        return@execute
                    }
                    val prefix = if (totalItems > 0) "Track $currentItem/$totalItems · " else ""
                    val detail = when {
                        etaInSeconds > 0 -> "${prefix}${progress.toInt()}% · ETA ${etaInSeconds}s"
                        rawLine.startsWith("[download]") -> "${prefix}${rawLine.removePrefix("[download]").trim().take(48)}"
                        rawLine.isNotEmpty() -> "${prefix}${rawLine.take(48)}"
                        else -> "${prefix}Downloading..."
                    }
                    val computedPct = if (totalItems > 0 && currentItem > 0) {
                        (((currentItem - 1) + (progress.coerceIn(0f, 100f) / 100f)) / totalItems * 100f)
                    } else {
                        progress.coerceIn(0f, 100f)
                    }
                    onProgress(computedPct.coerceIn(0f, 100f), detail)
                }

                val added = (countMediaFiles(outDir) - beforeCount).coerceAtLeast(0)
                if (added > 0) Result.success("Saved $added new file(s) to ${outDir.name}/ (duplicates skipped)")
                else Result.success("Already downloaded — duplicates skipped (${outDir.name}/)")
            } catch (e: Exception) {
                val added = (countMediaFiles(outDir) - beforeCount).coerceAtLeast(0)
                if (added > 0) {
                    onItemComplete()
                    Result.success("Saved $added file(s) to ${outDir.name}/ (skipped unavailable)")
                } else {
                    Result.failure(RuntimeException(lastErrorLine.ifBlank { e.message ?: "Download failed" }, e))
                }
            }
        }

        val strategies = buildStrategies(videoQuality)
        var lastResult = executeStrategy(strategies[0])
        if (lastResult.isSuccess) return lastResult

        // On any failure (403, format, API page), update yt-dlp to NIGHTLY once per session & retry
        val firstErr = lastResult.exceptionOrNull()?.message.orEmpty()
        if (!updatedNightlyThisSession && (firstErr.contains("403", true) || firstErr.contains("format", true) || firstErr.contains("Forbidden", true) || firstErr.contains("API page", true))) {
            onProgress(5f, "Updating yt-dlp nightly...")
            updateEngine(nightly = true)
            updatedNightlyThisSession = true
            lastResult = executeStrategy(strategies[0])
            if (lastResult.isSuccess) return lastResult
        }

        for (i in 1 until strategies.size) {
            val s = strategies[i]
            onProgress(5f, "Retrying with ${s.name}...")
            lastResult = executeStrategy(s)
            if (lastResult.isSuccess) return lastResult
        }

        return lastResult
    }
}
