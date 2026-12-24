package com.pulseplay.studio.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pulseplay.studio.MainActivity
import com.pulseplay.studio.data.*
import com.pulseplay.studio.lyrics.LyricsFetcher
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var storage: StorageManager
    private lateinit var downloader: MediaDownloader
    private lateinit var nm: NotificationManager

    override fun onCreate() {
        super.onCreate()
        storage = StorageManager(this)
        downloader = MediaDownloader(this, storage.audioDir, storage.videoDir)
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
        if (_jobsFlow.value.isEmpty()) {
            _jobsFlow.value = storage.loadDownloadHistory()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val jobId = intent.getStringExtra(EXTRA_JOB_ID)
                if (jobId != null) {
                    downloader.cancel(jobId)
                    updateJob(jobId, persist = true) {
                        it.copy(status = "error", detail = "Cancelled", error = "Cancelled by user")
                    }
                    nm.notify(NOTIF_ID, buildNotification("Download cancelled", "", 0, false))
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
                val modeName = intent.getStringExtra(EXTRA_MODE) ?: DownloadMode.AUDIO.name
                val audioFmtName = intent.getStringExtra(EXTRA_AUDIO_FMT) ?: AudioFormatOption.MP3.name
                val videoQName = intent.getStringExtra(EXTRA_VIDEO_Q) ?: VideoQualityOption.Q1080.name
                val includePlaylist = intent.getBooleanExtra(EXTRA_PLAYLIST, true)
                val jobId = intent.getStringExtra(EXTRA_JOB_ID) ?: UUID.randomUUID().toString().take(8)

                val mode = DownloadMode.entries.find { it.name == modeName } ?: DownloadMode.AUDIO
                val audioFmt = AudioFormatOption.entries.find { it.name == audioFmtName } ?: AudioFormatOption.MP3
                val videoQ = VideoQualityOption.entries.find { it.name == videoQName } ?: VideoQualityOption.Q1080

                val isPl = includePlaylist && url.contains("list=")
                val label = if (isPl) "Playlist (${mode.label})" else "${mode.label} download"
                val initial = DownloadJob(jobId, url, label, "downloading", 0f, "Starting...", createdAt = System.currentTimeMillis())
                _jobsFlow.value = listOf(initial) + _jobsFlow.value
                storage.saveDownloadHistory(_jobsFlow.value)

                startForeground(NOTIF_ID, buildNotification(label, "Starting...", 0, true, jobId))

                val settings = storage.loadSettings()
                scope.launch {
                    val result = downloader.download(
                        processId = jobId,
                        url = url,
                        mode = mode,
                        audioFormat = audioFmt,
                        videoQuality = videoQ,
                        includePlaylist = includePlaylist,
                        downloadThumbnails = settings.downloadThumbnails,
                        fastAndroidClient = settings.fastAndroidClient,
                        onProgress = { pct, detail ->
                            updateJob(jobId, persist = false) {
                                it.copy(status = "downloading", progress = pct, detail = detail)
                            }
                            nm.notify(NOTIF_ID, buildNotification(label, detail, pct.toInt(), true, jobId))
                        },
                        onItemComplete = {
                            storage.scanTracks(settings.excludedFolders, settings.hideShortTracks)
                            _libraryRefreshSignal.value = System.currentTimeMillis()
                        }
                    )

                    result.onSuccess { msg ->
                        // 1. Auto-fetch web lyrics for newly downloaded audio tracks
                        if (settings.autoFetchLyrics) {
                            val updatedTracks = storage.scanTracks(settings.excludedFolders, settings.hideShortTracks)
                            updatedTracks.filter { !it.isVideo }.take(10).forEach { t ->
                                if (storage.loadLyricsFor(t.path).isBlank()) {
                                    val found = LyricsFetcher.fetchLyrics(t.title, t.artist)
                                    if (!found.isNullOrBlank()) {
                                        storage.saveLyricsFor(t.path, found)
                                        LyricsFetcher.saveSidecarLrc(t.path, found)
                                    }
                                }
                            }
                        }

                        // 2. Automatically download companion MP4 video from the same link (when downloading Audio!)
                        var finalMsg = msg
                        if (mode == DownloadMode.AUDIO && settings.autoDownloadVideoWithAudio) {
                            updateJob(jobId, persist = false) {
                                it.copy(status = "downloading", progress = 92f, detail = "Fetching matching video...")
                            }
                            nm.notify(NOTIF_ID, buildNotification(label, "Fetching matching video...", 92, true, jobId))
                            val vidRes = downloader.download(
                                processId = "${jobId}_vid",
                                url = url,
                                mode = DownloadMode.VIDEO,
                                audioFormat = audioFmt,
                                videoQuality = VideoQualityOption.Q720,
                                includePlaylist = includePlaylist,
                                downloadThumbnails = false,
                                fastAndroidClient = settings.fastAndroidClient,
                                onProgress = { pct, detail ->
                                    nm.notify(NOTIF_ID, buildNotification("Companion video", detail, pct.toInt(), true, jobId))
                                }
                            )
                            if (vidRes.isSuccess) {
                                finalMsg = "$msg + video"
                            }
                        }

                        updateJob(jobId, persist = true) {
                            it.copy(status = "completed", progress = 100f, detail = finalMsg, error = null)
                        }
                        storage.scanTracks(settings.excludedFolders, settings.hideShortTracks)
                        _libraryRefreshSignal.value = System.currentTimeMillis()
                        nm.notify(NOTIF_ID + 1, buildNotification("Download complete", finalMsg, 100, false))
                    }.onFailure { err ->
                        val msg = err.message ?: "Download failed"
                        updateJob(jobId, persist = true) {
                            it.copy(status = "error", detail = "Failed", error = msg)
                        }
                        nm.notify(NOTIF_ID + 1, buildNotification("Download failed", msg.take(80), 0, false))
                    }

                    val stillRunning = _jobsFlow.value.any { it.status == "downloading" }
                    if (!stillRunning) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun updateJob(id: String, persist: Boolean, transform: (DownloadJob) -> DownloadJob) {
        _jobsFlow.value = _jobsFlow.value.map { if (it.id == id) transform(it) else it }
        if (persist) {
            storage.saveDownloadHistory(_jobsFlow.value)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps downloads running even when the app is closed"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        ongoing: Boolean,
        cancelJobId: String? = null
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)

        if (ongoing) {
            builder.setProgress(100, progress.coerceIn(0, 100), progress == 0)
            if (cancelJobId != null) {
                val cancelIntent = Intent(this, DownloadService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_JOB_ID, cancelJobId)
                }
                val cancelPending = PendingIntent.getService(
                    this, cancelJobId.hashCode(), cancelIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPending)
            }
        }
        return builder.build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "pulseplay_downloads"
        const val NOTIF_ID = 4201
        const val ACTION_START = "com.pulseplay.studio.DOWNLOAD_START"
        const val ACTION_CANCEL = "com.pulseplay.studio.DOWNLOAD_CANCEL"
        const val EXTRA_JOB_ID = "job_id"
        const val EXTRA_URL = "url"
        const val EXTRA_MODE = "mode"
        const val EXTRA_AUDIO_FMT = "audio_fmt"
        const val EXTRA_VIDEO_Q = "video_q"
        const val EXTRA_PLAYLIST = "playlist"

        private val _jobsFlow = MutableStateFlow<List<DownloadJob>>(emptyList())
        val jobsFlow: StateFlow<List<DownloadJob>> = _jobsFlow.asStateFlow()

        private val _libraryRefreshSignal = MutableStateFlow(0L)
        val libraryRefreshSignal: StateFlow<Long> = _libraryRefreshSignal.asStateFlow()

        fun seedHistory(jobs: List<DownloadJob>) {
            if (_jobsFlow.value.isEmpty() && jobs.isNotEmpty()) {
                _jobsFlow.value = jobs
            }
        }

        fun clearFinished() {
            _jobsFlow.value = _jobsFlow.value.filter { it.status == "downloading" || it.status == "queued" }
        }

        fun start(
            context: Context,
            url: String,
            mode: DownloadMode,
            audioFormat: AudioFormatOption,
            videoQuality: VideoQualityOption,
            includePlaylist: Boolean
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_JOB_ID, UUID.randomUUID().toString().take(8))
                putExtra(EXTRA_URL, url.trim())
                putExtra(EXTRA_MODE, mode.name)
                putExtra(EXTRA_AUDIO_FMT, audioFormat.name)
                putExtra(EXTRA_VIDEO_Q, videoQuality.name)
                putExtra(EXTRA_PLAYLIST, includePlaylist)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context, jobId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_JOB_ID, jobId)
            }
            context.startService(intent)
        }
    }
}
