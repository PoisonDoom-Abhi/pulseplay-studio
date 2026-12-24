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

    fun download(
        url: String,
        mode: DownloadMode,
        audioFormat: AudioFormatOption,
        videoQuality: VideoQualityOption,
        includePlaylist: Boolean,
        downloadThumbnails: Boolean = true,
        fastAndroidClient: Boolean = true,
        onProgress: (Float, String) -> Unit
    ): Result<String> {
        return try {
            val cleanUrl = url.trim()
            val isPlaylistUrl = cleanUrl.contains("list=")
            val request = YoutubeDLRequest(cleanUrl)
            val outDir = if (mode == DownloadMode.AUDIO) audioDir else videoDir
            if (!outDir.exists()) outDir.mkdirs()

            if (includePlaylist && isPlaylistUrl) {
                // Safe output template: avoid %(playlist_index,01)02d TypeError crash!
                request.addOption(
                    "-o",
                    "${outDir.absolutePath}/%(playlist_title|Playlist)s/%(playlist_index)02d - %(title).90s.%(ext)s"
                )
                request.addOption("--yes-playlist")
                request.addOption("--lazy-playlist")
                request.addOption("--ignore-errors")
                request.addOption("--skip-unavailable-fragments")
                request.addOption("--no-abort-on-error")
            } else {
                request.addOption("-o", "${outDir.absolutePath}/%(title).100s.%(ext)s")
                request.addOption("--no-playlist")
            }

            // Fix "Sleeping 5.00 seconds" loop & playlist extraction failures:
            // Use resilient clients for playlists vs. single tracks.
            if (fastAndroidClient) {
                val clientArg = if (includePlaylist && isPlaylistUrl) {
                    "youtube:player_client=android_vr,android,web"
                } else {
                    "youtube:player_client=android,tv_embedded,ios"
                }
                request.addOption("--extractor-args", clientArg)
            }
            request.addOption("--sleep-requests", "0")
            request.addOption("--sleep-interval", "0")
            request.addOption("--max-sleep-interval", "0")
            request.addOption("--sleep-subtitles", "0")
            request.addOption("--socket-timeout", "30")
            request.addOption("--concurrent-fragments", "4")
            request.addOption("--no-mtime")
            request.addOption("--retries", "5")
            request.addOption("--fragment-retries", "5")
            request.addOption("--no-check-formats")

            if (downloadThumbnails) {
                request.addOption("--write-thumbnail")
                request.addOption("--convert-thumbnails", "jpg")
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

            YoutubeDL.getInstance().execute(request) { progress, etaInSeconds, line ->
                val cleanLine = line.trim().take(72)
                val detail = when {
                    etaInSeconds > 0 -> "ETA ${etaInSeconds}s · $cleanLine"
                    cleanLine.isNotEmpty() -> cleanLine
                    else -> "Downloading..."
                }
                onProgress(progress.coerceIn(0f, 100f), detail)
            }
            Result.success("Saved to ${outDir.name}/")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
