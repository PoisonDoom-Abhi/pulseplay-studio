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
        val trimmed = raw.trim()
        // music.youtube.com URLs trigger extra rate-limit sleeps; www.youtube.com resolves faster & cleaner.
        return trimmed
            .replace("://music.youtube.com/", "://www.youtube.com/")
            .replace("://m.youtube.com/", "://www.youtube.com/")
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
        return try {
            val cleanUrl = normalizeUrl(url)
            val isPlaylistUrl = cleanUrl.contains("list=")
            val request = YoutubeDLRequest(cleanUrl)
            val outDir = if (mode == DownloadMode.AUDIO) audioDir else videoDir
            if (!outDir.exists()) outDir.mkdirs()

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
            request.addOption("--socket-timeout", "20")
            request.addOption("--concurrent-fragments", "4")
            request.addOption("--no-mtime")
            request.addOption("--retries", "3")
            request.addOption("--fragment-retries", "3")
            request.addOption("--no-check-formats")

            // Write native thumbnail (.webp/.jpg/.png) directly — NO slow ffmpeg conversion step!
            // Android BitmapFactory decodes .webp/.jpg/.png natively.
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
                request.addOption("--embed-metadata")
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

                // Ignore noisy thumbnail write lines so the progress bar & label stay clean!
                if (rawLine.startsWith("[info] Writing video thumbnail") ||
                    rawLine.startsWith("[info] Downloading")
                ) {
                    val prefix = if (totalItems > 0) "Track $currentItem/$totalItems · " else ""
                    onProgress(progress.coerceIn(0f, 99f), "${prefix}Preparing media...")
                    return@execute
                }

                if (rawLine.contains("[ExtractAudio]") || rawLine.contains("Destination:") && rawLine.contains(".mp3")) {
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
            Result.success(if (totalItems > 0) "Downloaded $totalItems item(s) to ${outDir.name}/" else "Saved to ${outDir.name}/")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
