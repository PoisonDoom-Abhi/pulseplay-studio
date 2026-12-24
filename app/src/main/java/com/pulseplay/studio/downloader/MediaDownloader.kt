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

    fun updateEngine(): Result<String> {
        return try {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context)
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

    private fun normalizeUrl(raw: String): String {
        return raw.trim()
            .replace("://music.youtube.com/", "://www.youtube.com/")
            .replace("://m.youtube.com/", "://www.youtube.com/")
    }

    private fun countMediaFiles(dir: File): Int {
        if (!dir.exists()) return 0
        return dir.walkTopDown().count { it.isFile && it.extension.lowercase() in mediaExts }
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
        var lastErrorLine = ""

        return try {
            val cleanUrl = normalizeUrl(url)
            val isPlaylistUrl = cleanUrl.contains("list=")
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

            if (fastAndroidClient && !(includePlaylist && isPlaylistUrl)) {
                request.addOption("--extractor-args", "youtube:player_client=android,ios")
            }

            request.addOption("--newline")
            request.addOption("--no-warnings")
            request.addOption("--socket-timeout", "25")
            request.addOption("--concurrent-fragments", "4")
            request.addOption("--no-mtime")
            request.addOption("--retries", "3")
            request.addOption("--fragment-retries", "3")

            if (downloadThumbnails) {
                request.addOption("--write-thumbnail")
            }

            if (mode == DownloadMode.AUDIO) {
                request.addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                request.addOption("-x")
                request.addOption("--audio-format", audioFormat.ext)
                if (audioFormat == AudioFormatOption.MP3 || audioFormat == AudioFormatOption.M4A) {
                    request.addOption("--audio-quality", "0")
                }
                // WAV metadata embedding can crash ffmpeg in youtubedl-android — skip for WAV
                if (audioFormat != AudioFormatOption.WAV) {
                    request.addOption("--embed-metadata")
                }
            } else {
                val fmt = when (val h = videoQuality.maxHeight) {
                    null -> "bv*[ext=mp4]+ba[ext=m4a]/bv*+ba/b"
                    else -> "bv*[height<=$h][ext=mp4]+ba[ext=m4a]/bv*[height<=$h]+ba/b[height<=$h]/b"
                }
                request.addOption("-f", fmt)
                request.addOption("--merge-output-format", "mp4")
            }

            var currentItem = 0
            var totalItems = 0
            val itemRegex = Regex("""Downloading item (\d+) of (\d+)""")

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

                if (rawLine.contains("[ExtractAudio]") || (rawLine.contains("Deleting original file"))) {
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
            if (added > 0) {
                Result.success("Saved $added file(s) to ${outDir.name}/")
            } else {
                Result.success("Finished (${outDir.name}/)")
            }
        } catch (e: Exception) {
            // Classic yt-dlp playlist behavior: returns exit code 1 when even 1 private/deleted
            // track is skipped, EVEN IF all the other tracks downloaded cleanly!
            val added = (countMediaFiles(outDir) - beforeCount).coerceAtLeast(0)
            if (added > 0) {
                onItemComplete()
                Result.success("Saved $added file(s) to ${outDir.name}/ (skipped unavailable items)")
            } else {
                val msg = lastErrorLine.ifBlank { e.message ?: "Download failed" }
                Result.failure(RuntimeException(msg, e))
            }
        }
    }
}
