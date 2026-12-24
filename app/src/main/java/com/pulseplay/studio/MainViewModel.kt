package com.pulseplay.studio

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.pulseplay.studio.data.*
import com.pulseplay.studio.downloader.MediaDownloader
import com.pulseplay.studio.player.PlaybackService
import com.pulseplay.studio.player.PulsePlayWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = StorageManager(app)
    private val downloader = MediaDownloader(app, storage.audioDir, storage.videoDir)

    private var controller: MediaController? = null

    private val _settings = MutableStateFlow(storage.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _tracks = MutableStateFlow<List<LocalTrack>>(emptyList())
    val tracks: StateFlow<List<LocalTrack>> = _tracks.asStateFlow()

    private val _trashFiles = MutableStateFlow<List<File>>(emptyList())
    val trashFiles: StateFlow<List<File>> = _trashFiles.asStateFlow()

    private val _allFolders = MutableStateFlow<List<String>>(emptyList())
    val allFolders: StateFlow<List<String>> = _allFolders.asStateFlow()

    private val _duplicates = MutableStateFlow<List<List<LocalTrack>>>(emptyList())
    val duplicates: StateFlow<List<List<LocalTrack>>> = _duplicates.asStateFlow()

    private val _playlists = MutableStateFlow<List<UserPlaylist>>(emptyList())
    val playlists: StateFlow<List<UserPlaylist>> = _playlists.asStateFlow()

    private val _likedPaths = MutableStateFlow<Set<String>>(emptySet())
    val likedPaths: StateFlow<Set<String>> = _likedPaths.asStateFlow()

    private val _recentPaths = MutableStateFlow<List<String>>(emptyList())
    val recentPaths: StateFlow<List<String>> = _recentPaths.asStateFlow()

    private val _playCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val playCounts: StateFlow<Map<String, Int>> = _playCounts.asStateFlow()

    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    private val _queue = MutableStateFlow<List<LocalTrack>>(emptyList())
    val queue: StateFlow<List<LocalTrack>> = _queue.asStateFlow()

    private val _currentTrack = MutableStateFlow<LocalTrack?>(null)
    val currentTrack: StateFlow<LocalTrack?> = _currentTrack.asStateFlow()

    private val _currentLyrics = MutableStateFlow("")
    val currentLyrics: StateFlow<String> = _currentLyrics.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _speedMode = MutableStateFlow(_settings.value.defaultSpeedMode)
    val speedMode: StateFlow<SpeedMode> = _speedMode.asStateFlow()

    private val _customRate = MutableStateFlow(_settings.value.defaultSpeedMode.rate)
    val customRate: StateFlow<Float> = _customRate.asStateFlow()

    private val _customPitch = MutableStateFlow(_settings.value.defaultSpeedMode.pitch)
    val customPitch: StateFlow<Float> = _customPitch.asStateFlow()

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        _jobs.value = storage.loadDownloadHistory()
        // Show cached tracks INSTANTLY on app launch — zero manual rescan needed!
        _tracks.value = storage.loadCachedTracks()
        _playlists.value = storage.loadPlaylists()
        _likedPaths.value = storage.getLikedPaths()
        _recentPaths.value = storage.loadRecentPaths()
        _playCounts.value = storage.loadPlayCounts()
        _trashFiles.value = storage.scanTrash()
        _allFolders.value = storage.scanAllFolders()
        refreshLibrary(showToast = false)
        connectPlayer(app)
        startProgressLoop()
    }

    private fun connectPlayer(app: Application) {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener(
            {
                try {
                    val mc = future.get()
                    controller = mc
                    mc.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            _isPlaying.value = isPlaying
                            syncWidget()
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            val id = mediaItem?.mediaId
                            val nextTrack = _queue.value.find { it.path == id }
                                ?: _tracks.value.find { it.path == id }
                            _currentTrack.value = nextTrack
                            nextTrack?.let {
                                _currentLyrics.value = storage.loadLyricsFor(it.path)
                                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && !_settings.value.autoPlayNext) {
                                    mc.pause()
                                }
                            }
                            syncWidget()
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            _durationMs.value = mc.duration.coerceAtLeast(0L)
                        }
                    })
                } catch (_: Exception) {
                    _statusMessage.value = "Playback service unavailable"
                }
            },
            ContextCompat.getMainExecutor(app)
        )
    }

    private fun syncWidget() {
        val t = _currentTrack.value
        val title = t?.title ?: "PulsePlay Studio"
        val artist = t?.artist ?: "Tap to open library"
        storage.saveLastPlayed(title, artist, _isPlaying.value)
        PulsePlayWidgetProvider.updateAllWidgets(getApplication(), title, artist, _isPlaying.value)
    }

    private fun startProgressLoop() {
        viewModelScope.launch {
            while (true) {
                controller?.let { mc ->
                    if (mc.isPlaying || mc.duration > 0) {
                        _positionMs.value = mc.currentPosition.coerceAtLeast(0L)
                        _durationMs.value = mc.duration.coerceAtLeast(0L)
                    }
                }
                delay(400)
            }
        }
    }

    fun refreshLibrary(showToast: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val s = _settings.value
            val scanned = storage.scanTracks(s.excludedFolders, s.hideShortTracks)
            _tracks.value = scanned
            _trashFiles.value = storage.scanTrash()
            _allFolders.value = storage.scanAllFolders()
            _duplicates.value = storage.findDuplicateGroups(scanned)
            _playlists.value = storage.loadPlaylists()
            _likedPaths.value = storage.getLikedPaths()
            _recentPaths.value = storage.loadRecentPaths()
            _playCounts.value = storage.loadPlayCounts()
            if (showToast) {
                _statusMessage.value = "Scanned storage · ${scanned.size} items found"
            }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        storage.saveSettings(updated)
    }

    fun applyTheme(themeId: String) {
        updateSettings { it.copy(themeId = themeId) }
        _statusMessage.value = "Theme updated"
    }

    fun setBackgroundFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val path = storage.saveBackgroundFromUri(uri)
            if (path != null) {
                updateSettings { it.copy(backgroundImagePath = path) }
                _statusMessage.value = "Background image updated!"
            } else {
                _statusMessage.value = "Could not load selected image"
            }
        }
    }

    fun clearBackground() {
        storage.clearBackground()
        updateSettings { it.copy(backgroundImagePath = null) }
        _statusMessage.value = "Background reset to dark theme"
    }

    fun updateLibraryTabs(order: List<String>, hidden: Set<String>) {
        updateSettings { it.copy(libraryTabOrder = order, hiddenLibraryTabs = hidden) }
        _statusMessage.value = "Library tabs updated"
    }

    fun toggleExcludedFolder(folder: String) {
        updateSettings { cur ->
            val next = if (folder in cur.excludedFolders) cur.excludedFolders - folder else cur.excludedFolders + folder
            cur.copy(excludedFolders = next)
        }
        refreshLibrary()
    }

    fun restoreTrashFile(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            storage.restoreFromTrash(file)
            refreshLibrary()
            _statusMessage.value = "Restored ${file.name}"
        }
    }

    fun deleteTrashFilePermanently(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            storage.deletePermanently(file)
            _trashFiles.value = storage.scanTrash()
            _statusMessage.value = "Deleted permanently"
        }
    }

    fun emptyTrash() {
        viewModelScope.launch(Dispatchers.IO) {
            storage.emptyTrash()
            _trashFiles.value = emptyList()
            _statusMessage.value = "Trash emptied"
        }
    }

    fun resetPlayStats() {
        storage.resetPlayStats()
        _recentPaths.value = emptyList()
        _playCounts.value = emptyMap()
        _statusMessage.value = "Listening stats reset"
    }

    fun saveLyricsForCurrent(lyrics: String) {
        val t = _currentTrack.value ?: return
        storage.saveLyricsFor(t.path, lyrics)
        _currentLyrics.value = lyrics.trim()
        _statusMessage.value = "Lyrics saved!"
    }

    fun clearMessage() {
        _statusMessage.value = null
    }

    fun importAudioUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val cr = getApplication<Application>().contentResolver
            var count = 0
            for (uri in uris) {
                try {
                    var displayName = "imported_${System.currentTimeMillis()}_$count.mp3"
                    cr.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst() && idx >= 0) {
                            displayName = cursor.getString(idx) ?: displayName
                        }
                    }
                    val dest = File(storage.audioDir, displayName)
                    cr.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output ->
                            input.copyTo(output)
                        }
                    }
                    count++
                } catch (_: Exception) {
                }
            }
            refreshLibrary()
            _statusMessage.value = "Imported $count song${if (count == 1) "" else "s"}!"
        }
    }

    fun startDownload(
        url: String,
        mode: DownloadMode,
        audioFormat: AudioFormatOption,
        videoQuality: VideoQualityOption,
        includePlaylist: Boolean
    ) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            _statusMessage.value = "Paste a YouTube or playlist URL first"
            return
        }
        val jobId = UUID.randomUUID().toString().take(8)
        val isPl = includePlaylist && trimmed.contains("list=")
        val label = if (isPl) "Playlist (${mode.label})" else "${mode.label} download"
        val initialJob = DownloadJob(jobId, trimmed, label, "downloading", 0f, "Starting...", createdAt = System.currentTimeMillis())
        _jobs.value = listOf(initialJob) + _jobs.value
        storage.saveDownloadHistory(_jobs.value)

        val currentSettings = _settings.value
        viewModelScope.launch(Dispatchers.IO) {
            val result = downloader.download(
                processId = jobId,
                url = trimmed,
                mode = mode,
                audioFormat = audioFormat,
                videoQuality = videoQuality,
                includePlaylist = includePlaylist,
                downloadThumbnails = currentSettings.downloadThumbnails,
                fastAndroidClient = currentSettings.fastAndroidClient,
                onProgress = { pct, detail ->
                    updateJob(jobId, persist = false) { it.copy(status = "downloading", progress = pct, detail = detail) }
                },
                onItemComplete = {
                    refreshLibrary()
                }
            )

            result.onSuccess { msg ->
                updateJob(jobId, persist = true) { it.copy(status = "completed", progress = 100f, detail = msg, error = null) }
                refreshLibrary()
                _statusMessage.value = "Download complete!"
            }.onFailure { err ->
                updateJob(jobId, persist = true) {
                    it.copy(status = "error", detail = "Failed", error = err.message ?: "Unknown error")
                }
            }
        }
    }

    fun cancelDownload(jobId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            downloader.cancel(jobId)
            updateJob(jobId, persist = true) { it.copy(status = "error", detail = "Cancelled", error = "Cancelled by user") }
        }
    }

    fun retryJob(job: DownloadJob) {
        val isVideo = job.label.contains("Video", ignoreCase = true)
        val isPlaylist = job.label.contains("Playlist", ignoreCase = true)
        startDownload(
            url = job.url,
            mode = if (isVideo) DownloadMode.VIDEO else DownloadMode.AUDIO,
            audioFormat = AudioFormatOption.MP3,
            videoQuality = VideoQualityOption.Q1080,
            includePlaylist = isPlaylist
        )
    }

    fun clearDownloadHistory() {
        val active = _jobs.value.filter { it.status == "downloading" || it.status == "queued" }
        _jobs.value = active
        storage.saveDownloadHistory(active)
        _statusMessage.value = "History cleared"
    }

    fun updateYtDlpEngine() {
        _statusMessage.value = "Updating downloader engine..."
        viewModelScope.launch(Dispatchers.IO) {
            downloader.updateEngine()
                .onSuccess { _statusMessage.value = "Engine status: $it" }
                .onFailure { _statusMessage.value = "Update failed: ${it.message}" }
        }
    }

    private fun updateJob(id: String, persist: Boolean, transform: (DownloadJob) -> DownloadJob) {
        _jobs.value = _jobs.value.map { if (it.id == id) transform(it) else it }
        if (persist) storage.saveDownloadHistory(_jobs.value)
    }

    private fun toMediaItem(t: LocalTrack): MediaItem {
        return MediaItem.Builder()
            .setMediaId(t.path)
            .setUri(Uri.fromFile(File(t.path)))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).build())
            .build()
    }

    fun playTrack(track: LocalTrack, queueList: List<LocalTrack> = _tracks.value) {
        val mc = controller ?: return
        val playable = queueList.filter { !it.isVideo }.ifEmpty { listOf(track) }
        val startIndex = playable.indexOfFirst { it.path == track.path }.coerceAtLeast(0)
        _queue.value = playable
        mc.setMediaItems(playable.map(::toMediaItem), startIndex, 0L)
        mc.playbackParameters = PlaybackParameters(_customRate.value, _customPitch.value)
        mc.prepare()
        mc.play()
        _currentTrack.value = playable[startIndex]
        _currentLyrics.value = storage.loadLyricsFor(playable[startIndex].path)
        recordAndSync(playable[startIndex])
    }

    private fun recordAndSync(track: LocalTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            storage.recordPlay(track.path)
            _recentPaths.value = storage.loadRecentPaths()
            _playCounts.value = storage.loadPlayCounts()
        }
        syncWidget()
    }

    fun addToQueue(track: LocalTrack) {
        val mc = controller
        if (_currentTrack.value == null || mc == null || mc.mediaItemCount == 0) {
            playTrack(track, listOf(track))
            _statusMessage.value = "Playing \"${track.title}\""
            return
        }
        _queue.value = _queue.value + track
        mc.addMediaItem(toMediaItem(track))
        _statusMessage.value = "Added \"${track.title}\" to queue"
    }

    fun playNextInQueue(track: LocalTrack) {
        val mc = controller
        if (_currentTrack.value == null || mc == null || mc.mediaItemCount == 0) {
            playTrack(track, listOf(track))
            _statusMessage.value = "Playing \"${track.title}\""
            return
        }
        val insertIndex = (mc.currentMediaItemIndex + 1).coerceAtMost(_queue.value.size)
        val mutable = _queue.value.toMutableList()
        mutable.add(insertIndex, track)
        _queue.value = mutable
        mc.addMediaItem(insertIndex, toMediaItem(track))
        _statusMessage.value = "\"${track.title}\" will play next"
    }

    fun playQueueIndex(index: Int) {
        val mc = controller ?: return
        val list = _queue.value
        if (index !in list.indices) return
        mc.seekToDefaultPosition(index)
        mc.play()
        _currentTrack.value = list[index]
        _currentLyrics.value = storage.loadLyricsFor(list[index].path)
        recordAndSync(list[index])
    }

    fun removeFromQueue(index: Int) {
        val mc = controller ?: return
        val list = _queue.value
        if (index !in list.indices) return
        val mutable = list.toMutableList()
        mutable.removeAt(index)
        _queue.value = mutable
        mc.removeMediaItem(index)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val mc = controller ?: return
        val list = _queue.value
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val mutable = list.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        _queue.value = mutable
        mc.moveMediaItem(fromIndex, toIndex)
    }

    fun clearQueue() {
        val mc = controller ?: return
        val cur = _currentTrack.value
        if (cur != null) {
            val curIndex = mc.currentMediaItemIndex
            if (curIndex > 0) mc.removeMediaItems(0, curIndex)
            if (mc.mediaItemCount > 1) mc.removeMediaItems(1, mc.mediaItemCount)
            _queue.value = listOf(cur)
        } else {
            mc.clearMediaItems()
            _queue.value = emptyList()
        }
        _statusMessage.value = "Up next queue cleared"
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) mc.pause() else mc.play()
    }

    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) { controller?.seekTo(ms); _positionMs.value = ms }

    fun toggleShuffle() {
        val next = !_shuffleEnabled.value
        _shuffleEnabled.value = next
        controller?.shuffleModeEnabled = next
    }

    fun cycleRepeat() {
        val next = when (_repeatMode.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _repeatMode.value = next
        controller?.repeatMode = next
    }

    fun setSpeedMode(mode: SpeedMode) {
        _speedMode.value = mode
        _customRate.value = mode.rate
        _customPitch.value = mode.pitch
        controller?.playbackParameters = PlaybackParameters(mode.rate, mode.pitch)
    }

    fun setCustomSpeedAndPitch(rate: Float, pitch: Float) {
        _customRate.value = rate
        _customPitch.value = pitch
        controller?.playbackParameters = PlaybackParameters(rate, pitch)
    }

    fun toggleLike(track: LocalTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            _likedPaths.value = storage.toggleLiked(track.path)
        }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _playlists.value = storage.createPlaylist(name)
            _statusMessage.value = "Created playlist \"$name\""
        }
    }

    fun toggleTrackInPlaylist(playlistId: String, trackPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = _playlists.value.map { pl ->
                if (pl.id != playlistId) pl
                else {
                    val paths = if (trackPath in pl.trackPaths) pl.trackPaths - trackPath else pl.trackPaths + trackPath
                    pl.copy(trackPaths = paths)
                }
            }
            storage.savePlaylists(updated)
            _playlists.value = updated
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = _playlists.value.filterNot { it.id == playlistId }
            storage.savePlaylists(updated)
            _playlists.value = updated
        }
    }

    fun deleteTrack(track: LocalTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            storage.moveToTrash(track)
            refreshLibrary()
            _statusMessage.value = "Moved \"${track.title}\" to Trash"
        }
    }

    fun deleteTrackPermanently(track: LocalTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            storage.deleteFromPhoneStorage(track)
            refreshLibrary()
            _statusMessage.value = "Deleted \"${track.title}\" from phone storage"
        }
    }

    fun findMatchingVideo(track: LocalTrack): LocalTrack? {
        val norm = track.title.lowercase().replace(Regex("[^a-z0-9]"), "")
        if (norm.length < 2) return null
        return _tracks.value.firstOrNull { candidate ->
            candidate.isVideo && candidate.title.lowercase().replace(Regex("[^a-z0-9]"), "") == norm
        }
    }

    fun getLyricsForTrack(path: String): String = storage.loadLyricsFor(path)

    override fun onCleared() {
        controller?.release()
        super.onCleared()
    }
}
