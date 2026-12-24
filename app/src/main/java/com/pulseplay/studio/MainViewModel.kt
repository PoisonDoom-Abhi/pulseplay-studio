package com.pulseplay.studio

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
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
import com.pulseplay.studio.assistant.AssistantMessage
import com.pulseplay.studio.assistant.DailyPick
import com.pulseplay.studio.assistant.MusicAssistant
import com.pulseplay.studio.data.*
import com.pulseplay.studio.downloader.DownloadService
import com.pulseplay.studio.downloader.MediaDownloader
import com.pulseplay.studio.lyrics.LyricsFetcher
import com.pulseplay.studio.notifications.CreatorNotifier
import com.pulseplay.studio.notifications.CreatorUpload
import com.pulseplay.studio.notifications.FollowedCreator
import com.pulseplay.studio.player.PlaybackService
import com.pulseplay.studio.player.PulsePlayWidgetProvider
import com.pulseplay.studio.updater.AppUpdateInfo
import com.pulseplay.studio.updater.AppUpdater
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

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _updateProgress = MutableStateFlow<Float?>(null)
    val updateProgress: StateFlow<Float?> = _updateProgress.asStateFlow()

    private val _readyUpdateApk = MutableStateFlow<Pair<AppUpdateInfo, File>?>(null)
    val readyUpdateApk: StateFlow<Pair<AppUpdateInfo, File>?> = _readyUpdateApk.asStateFlow()

    private val _fetchingLyrics = MutableStateFlow(false)
    val fetchingLyrics: StateFlow<Boolean> = _fetchingLyrics.asStateFlow()

    private val _pendingDeleteRequest = MutableStateFlow<Pair<List<LocalTrack>, android.content.IntentSender>?>(null)
    val pendingDeleteRequest: StateFlow<Pair<List<LocalTrack>, android.content.IntentSender>?> = _pendingDeleteRequest.asStateFlow()

    private val _assistantMessages = MutableStateFlow<List<AssistantMessage>>(
        listOf(
            AssistantMessage(
                id = "welcome",
                fromAssistant = true,
                text = "Hi! I'm your PulsePlay Manager. Ask me to sort songs by genre/artist, recommend daily picks, check stats, or find tracks in your library!"
            )
        )
    )
    val assistantMessages: StateFlow<List<AssistantMessage>> = _assistantMessages.asStateFlow()

    private val _dailyPicks = MutableStateFlow<List<DailyPick>>(emptyList())
    val dailyPicks: StateFlow<List<DailyPick>> = _dailyPicks.asStateFlow()

    private val _followedCreators = MutableStateFlow<List<FollowedCreator>>(emptyList())
    val followedCreators: StateFlow<List<FollowedCreator>> = _followedCreators.asStateFlow()

    private val _creatorUploads = MutableStateFlow<List<CreatorUpload>>(emptyList())
    val creatorUploads: StateFlow<List<CreatorUpload>> = _creatorUploads.asStateFlow()

    init {
        val savedHistory = storage.loadDownloadHistory()
        DownloadService.seedHistory(savedHistory)
        _jobs.value = DownloadService.jobsFlow.value.ifEmpty { savedHistory }
        // Show cached tracks INSTANTLY on app launch — zero manual rescan needed!
        _tracks.value = storage.loadCachedTracks()
        _playlists.value = storage.loadPlaylists()
        _likedPaths.value = storage.getLikedPaths()
        _recentPaths.value = storage.loadRecentPaths()
        _playCounts.value = storage.loadPlayCounts()
        _trashFiles.value = storage.scanTrash()
        _allFolders.value = storage.scanAllFolders()
        _followedCreators.value = storage.loadFollowedCreators()
        _dailyPicks.value = MusicAssistant.generateDailyPicks(_tracks.value, _likedPaths.value, _playCounts.value)

        // Restore last played song AND the ENTIRE queue immediately on launch!
        val (lastPath, lastPos) = storage.getLastPlayedState()
        val savedQueuePaths = storage.loadLastQueue()
        val trackMap = _tracks.value.associateBy { it.path }
        val restoredQueue = savedQueuePaths.mapNotNull { trackMap[it] }
        if (restoredQueue.isNotEmpty()) {
            _queue.value = restoredQueue
        }
        if (!lastPath.isNullOrBlank()) {
            trackMap[lastPath]?.let { restored ->
                _currentTrack.value = restored
                _positionMs.value = lastPos
                _currentLyrics.value = storage.loadLyricsFor(restored.path)
                if (_queue.value.isEmpty()) _queue.value = listOf(restored)
            }
        }

        refreshLibrary(showToast = false)
        connectPlayer(app)
        startProgressLoop()

        if (_settings.value.creatorAlertsEnabled && _followedCreators.value.isNotEmpty()) {
            checkCreatorUpdates(showToast = false)
        }

        viewModelScope.launch {
            DownloadService.jobsFlow.collect { list ->
                _jobs.value = list
            }
        }
        viewModelScope.launch {
            DownloadService.libraryRefreshSignal.collect { ts ->
                if (ts > 0L) refreshLibrary(showToast = false)
            }
        }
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
        if (t != null) {
            storage.saveLastPlayedState(t.path, _positionMs.value)
        }
        storage.saveLastPlayed(title, artist, _isPlaying.value)
        PulsePlayWidgetProvider.updateAllWidgets(getApplication(), title, artist, _isPlaying.value)
    }

    private fun startProgressLoop() {
        viewModelScope.launch {
            var ticks = 0
            while (true) {
                controller?.let { mc ->
                    if (mc.isPlaying || mc.duration > 0) {
                        val posNow = mc.currentPosition.coerceAtLeast(0L)
                        _positionMs.value = posNow
                        _durationMs.value = mc.duration.coerceAtLeast(0L)
                        if (ticks % 5 == 0) {
                            _currentTrack.value?.let { storage.saveLastPlayedState(it.path, posNow) }
                        }
                    }
                }
                ticks++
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
            _dailyPicks.value = MusicAssistant.generateDailyPicks(scanned, _likedPaths.value, _playCounts.value)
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
        DownloadService.start(
            context = getApplication(),
            url = trimmed,
            mode = mode,
            audioFormat = audioFormat,
            videoQuality = videoQuality,
            includePlaylist = includePlaylist
        )
        _statusMessage.value = "Downloading in background (safe to close app)"
    }

    fun cancelDownload(jobId: String) {
        DownloadService.cancel(getApplication(), jobId)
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
        DownloadService.clearFinished()
        val active = DownloadService.jobsFlow.value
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
        // Allow standalone video files to play directly in the player (even with no separate audio file!)
        val playable = if (track.isVideo) {
            listOf(track)
        } else {
            queueList.filter { !it.isVideo }.ifEmpty { listOf(track) }
        }
        val startIndex = playable.indexOfFirst { it.path == track.path }.coerceAtLeast(0)
        _queue.value = playable
        storage.saveLastQueue(playable.map { it.path })
        mc.setMediaItems(playable.map(::toMediaItem), startIndex, 0L)
        mc.playbackParameters = PlaybackParameters(_customRate.value, _customPitch.value)
        mc.prepare()
        mc.play()
        val chosen = playable[startIndex]
        _currentTrack.value = chosen
        val existingLyrics = storage.loadLyricsFor(chosen.path)
        _currentLyrics.value = existingLyrics
        if (existingLyrics.isBlank() && _settings.value.autoFetchLyrics) {
            fetchLyricsForTrack(chosen, silent = true)
        }
        recordAndSync(chosen)
    }

    fun fetchLyricsForTrack(track: LocalTrack, silent: Boolean = false) {
        if (_fetchingLyrics.value) return
        _fetchingLyrics.value = true
        viewModelScope.launch {
            val found = LyricsFetcher.fetchLyrics(track.title, track.artist)
            _fetchingLyrics.value = false
            if (!found.isNullOrBlank()) {
                storage.saveLyricsFor(track.path, found)
                LyricsFetcher.saveSidecarLrc(track.path, found)
                if (_currentTrack.value?.path == track.path) {
                    _currentLyrics.value = found
                }
                if (!silent) _statusMessage.value = "Lyrics downloaded!"
            } else if (!silent) {
                _statusMessage.value = "No lyrics found online for \"${track.title}\""
            }
        }
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        val cur = _currentTrack.value
        if (mc.mediaItemCount == 0 && cur != null) {
            // Resume FULL restored queue starting right at the saved track & saved position!
            val resumeQueue = _queue.value.ifEmpty { listOf(cur) }
            val startIdx = resumeQueue.indexOfFirst { it.path == cur.path }.coerceAtLeast(0)
            val resumePos = _positionMs.value
            mc.setMediaItems(resumeQueue.map(::toMediaItem), startIdx, resumePos)
            mc.playbackParameters = PlaybackParameters(_customRate.value, _customPitch.value)
            mc.prepare()
            mc.play()
            return
        }
        if (mc.isPlaying) mc.pause() else mc.play()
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
        val updatedQ = _queue.value + track
        _queue.value = updatedQ
        storage.saveLastQueue(updatedQ.map { it.path })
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
        storage.saveLastQueue(mutable.map { it.path })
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
        storage.saveLastQueue(mutable.map { it.path })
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

    fun createPlaylistAndAddTrack(name: String, trackPath: String) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val created = storage.createPlaylist(name).toMutableList()
            if (created.isNotEmpty()) {
                val first = created[0]
                created[0] = first.copy(trackPaths = listOf(trackPath))
                storage.savePlaylists(created)
            }
            _playlists.value = created
            _statusMessage.value = "Added to new playlist \"$name\""
        }
    }

    fun addTracksToPlaylist(playlistId: String, trackPaths: List<String>) {
        if (trackPaths.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val updated = _playlists.value.map { pl ->
                if (pl.id != playlistId) pl
                else {
                    val merged = (pl.trackPaths + trackPaths).distinct()
                    pl.copy(trackPaths = merged)
                }
            }
            storage.savePlaylists(updated)
            _playlists.value = updated
            _statusMessage.value = "Added ${trackPaths.size} song${if (trackPaths.size == 1) "" else "s"} to playlist"
        }
    }

    fun importCookiesUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val dest = File(getApplication<Application>().filesDir, "yt_cookies.txt")
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                _statusMessage.value = "Cookies imported! YouTube 403s should now be bypassed."
            } catch (e: Exception) {
                _statusMessage.value = "Cookie import failed: ${e.message}"
            }
        }
    }

    fun hasCookies(): Boolean = downloader.hasCookies()

    fun clearCookies() {
        val f = File(getApplication<Application>().filesDir, "yt_cookies.txt")
        if (f.exists()) f.delete()
        _statusMessage.value = "YouTube login cleared"
    }

    fun saveWebViewCookies(youtubeCookies: String?, googleCookies: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val sb = StringBuilder("# Netscape HTTP Cookie File\n")
                fun appendCookies(domain: String, header: String?) {
                    if (header.isNullOrBlank()) return
                    header.split(";").forEach { part ->
                        val kv = part.trim().split("=", limit = 2)
                        if (kv.size == 2 && kv[0].isNotBlank()) {
                            sb.append(domain).append("\tTRUE\t/\tTRUE\t0\t")
                                .append(kv[0].trim()).append("\t")
                                .append(kv[1].trim()).append("\n")
                        }
                    }
                }
                appendCookies(".youtube.com", youtubeCookies)
                appendCookies(".google.com", googleCookies)
                val dest = File(getApplication<Application>().filesDir, "yt_cookies.txt")
                dest.writeText(sb.toString())
                _statusMessage.value = "YouTube login saved! Downloads will now use your session."
            } catch (e: Exception) {
                _statusMessage.value = "Could not save login: ${e.message}"
            }
        }
    }

    // --- Intelligent Music Assistant ---
    fun askAssistant(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        val userMsg = AssistantMessage(id = "u_${System.currentTimeMillis()}", fromAssistant = false, text = trimmed)
        val reply = MusicAssistant.replyToPrompt(
            prompt = trimmed,
            tracks = _tracks.value,
            playlists = _playlists.value,
            likedPaths = _likedPaths.value,
            playCounts = _playCounts.value,
            duplicateCount = _duplicates.value.size
        )
        _assistantMessages.value = _assistantMessages.value + userMsg + reply
    }

    fun deleteAllPlaylists() {
        viewModelScope.launch(Dispatchers.IO) {
            storage.savePlaylists(emptyList())
            _playlists.value = emptyList()
            _statusMessage.value = "All playlists deleted (song files kept safe)"
        }
    }

    fun deletePlaylistsWithPrefix(prefix: String, label: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val remaining = _playlists.value.filterNot { it.name.startsWith(prefix) }
            storage.savePlaylists(remaining)
            _playlists.value = remaining
            _statusMessage.value = "Deleted all $label playlists"
        }
    }

    fun mergeDuplicateArtists() {
        viewModelScope.launch(Dispatchers.IO) {
            // Remove all old unmerged "Artist · ..." playlists and rebuild cleanly using canonicalArtistName!
            val nonArtist = _playlists.value.filterNot { it.name.startsWith("Artist ·") }.toMutableList()
            val groups = MusicAssistant.groupByArtist(_tracks.value)
            groups.entries.sortedByDescending { it.value.size }.forEach { (artist, list) ->
                if (list.isNotEmpty() && artist != "Device Audio") {
                    nonArtist.add(
                        UserPlaylist(
                            id = java.util.UUID.randomUUID().toString(),
                            name = "Artist · $artist",
                            trackPaths = list.map { it.path }.distinct()
                        )
                    )
                }
            }
            storage.savePlaylists(nonArtist)
            _playlists.value = nonArtist
            _statusMessage.value = "Merged artists into ${groups.size} clean playlist(s)!"
        }
    }

    fun cleanDuplicateSongs() {
        viewModelScope.launch(Dispatchers.IO) {
            val groups = storage.findDuplicateGroups(_tracks.value)
            var trashed = 0
            groups.forEach { list ->
                // Keep largest file (highest quality), move the rest to Trash
                val extras = list.sortedByDescending { it.sizeBytes }.drop(1)
                extras.forEach { t ->
                    if (storage.moveToTrash(t)) trashed++
                }
            }
            refreshLibrary(showToast = false)
            _statusMessage.value = "Moved $trashed duplicate copy/copies to Trash!"
        }
    }

    fun autoCreateGenrePlaylists() {
        viewModelScope.launch(Dispatchers.IO) {
            val groups = MusicAssistant.groupByGenre(_tracks.value)
            val current = storage.loadPlaylists().toMutableList()
            var createdCount = 0
            groups.forEach { (genre, list) ->
                if (list.isEmpty()) return@forEach
                val name = "Genre · $genre"
                val existingIdx = current.indexOfFirst { it.name == name }
                if (existingIdx >= 0) {
                    current[existingIdx] = current[existingIdx].copy(trackPaths = list.map { it.path })
                } else {
                    current.add(0, UserPlaylist(id = java.util.UUID.randomUUID().toString(), name = name, trackPaths = list.map { it.path }))
                    createdCount++
                }
            }
            storage.savePlaylists(current)
            _playlists.value = current
            _statusMessage.value = "Organized ${groups.size} genre playlist(s) ($createdCount new)!"
        }
    }

    fun autoCreateArtistPlaylists() {
        mergeDuplicateArtists()
    }

    // --- Creator / Artist Update Notifications ---
    fun followCreator(input: String) {
        if (input.isBlank()) return
        _statusMessage.value = "Looking up creator..."
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = CreatorNotifier.resolveChannel(input)
            if (resolved == null) {
                _statusMessage.value = "Could not find channel — paste a YouTube channel URL or @handle"
                return@launch
            }
            val current = storage.loadFollowedCreators().toMutableList()
            if (current.any { it.channelId == resolved.channelId }) {
                _statusMessage.value = "Already following ${resolved.name}"
                return@launch
            }
            val latest = CreatorNotifier.fetchLatestUpload(resolved)
            val saved = resolved.copy(lastVideoId = latest?.videoId ?: "")
            current.add(0, saved)
            storage.saveFollowedCreators(current)
            _followedCreators.value = current
            if (latest != null) _creatorUploads.value = listOf(latest) + _creatorUploads.value
            _statusMessage.value = "Now following ${resolved.name}!"
        }
    }

    fun unfollowCreator(channelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = _followedCreators.value.filterNot { it.channelId == channelId }
            storage.saveFollowedCreators(updated)
            _followedCreators.value = updated
        }
    }

    fun checkCreatorUpdates(showToast: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val creators = storage.loadFollowedCreators().toMutableList()
            val uploads = mutableListOf<CreatorUpload>()
            var newCount = 0
            val ctx = getApplication<Application>()

            for (i in creators.indices) {
                val c = creators[i]
                val latest = CreatorNotifier.fetchLatestUpload(c) ?: continue
                uploads.add(latest)
                if (c.lastVideoId.isNotBlank() && latest.videoId != c.lastVideoId) {
                    newCount++
                    if (_settings.value.creatorAlertsEnabled) {
                        CreatorNotifier.showUploadNotification(ctx, latest)
                    }
                    creators[i] = c.copy(lastVideoId = latest.videoId)
                } else if (c.lastVideoId.isBlank()) {
                    creators[i] = c.copy(lastVideoId = latest.videoId)
                }
            }
            storage.saveFollowedCreators(creators)
            _followedCreators.value = creators
            _creatorUploads.value = uploads
            if (showToast) {
                _statusMessage.value = if (newCount > 0) "$newCount new upload(s) found!" else "All followed creators checked — up to date."
            }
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
            removeTrackLocallyAndRefresh(track)
            _statusMessage.value = "Moved \"${track.title}\" to Trash"
        }
    }

    fun deleteTrackPermanently(track: LocalTrack) {
        deleteTracksPermanentlyBatch(listOf(track))
    }

    /**
     * Deletes one or multiple tracks permanently. On Android 11+ without All-Files Access,
     * batches ALL remaining URIs into ONE single system confirmation popup instead of one per file!
     */
    fun deleteTracksPermanentlyBatch(targets: List<LocalTrack>) {
        if (targets.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val deletedNow = mutableListOf<LocalTrack>()
            val needsSystemPermission = mutableListOf<LocalTrack>()

            for (t in targets) {
                if (storage.deleteFromPhoneStorage(t)) deletedNow.add(t)
                else needsSystemPermission.add(t)
            }

            if (deletedNow.isNotEmpty()) {
                val removedPaths = deletedNow.map { it.path }.toSet()
                val remaining = _tracks.value.filterNot { it.path in removedPaths }
                _tracks.value = remaining
                _duplicates.value = storage.findDuplicateGroups(remaining)
                storage.saveCachedTracks(remaining)
                _trashFiles.value = storage.scanTrash()
            }

            if (needsSystemPermission.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val uris = needsSystemPermission.mapNotNull { storage.getMediaStoreUriFor(it) }
                if (uris.isNotEmpty()) {
                    val sender = MediaStore.createDeleteRequest(
                        getApplication<Application>().contentResolver,
                        uris
                    ).intentSender
                    _pendingDeleteRequest.value = needsSystemPermission to sender
                } else {
                    _statusMessage.value = "Could not delete ${needsSystemPermission.size} file(s)"
                }
            } else if (deletedNow.isNotEmpty()) {
                _statusMessage.value = "Deleted ${deletedNow.size} file(s) from phone storage"
            }
        }
    }

    fun deleteAllDuplicateExtrasPermanently() {
        val extras = _duplicates.value.flatMap { group ->
            group.sortedByDescending { it.sizeBytes }.drop(1)
        }
        if (extras.isEmpty()) {
            _statusMessage.value = "No duplicate copies to delete"
            return
        }
        deleteTracksPermanentlyBatch(extras)
    }

    fun onSystemDeleteConfirmed(tracksDeleted: List<LocalTrack>) {
        _pendingDeleteRequest.value = null
        val removedPaths = tracksDeleted.map { it.path }.toSet()
        val remaining = _tracks.value.filterNot { it.path in removedPaths }
        _tracks.value = remaining
        _duplicates.value = storage.findDuplicateGroups(remaining)
        storage.saveCachedTracks(remaining)
        _trashFiles.value = storage.scanTrash()
        _statusMessage.value = "Deleted ${tracksDeleted.size} file(s) from phone storage"
    }

    fun clearPendingDelete() {
        _pendingDeleteRequest.value = null
    }

    private fun removeTrackLocallyAndRefresh(track: LocalTrack) {
        val remaining = _tracks.value.filterNot { it.path == track.path }
        _tracks.value = remaining
        _duplicates.value = storage.findDuplicateGroups(remaining)
        storage.saveCachedTracks(remaining)
        _trashFiles.value = storage.scanTrash()
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val currentCode = try {
                val pInfo = app.packageManager.getPackageInfo(app.packageName, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pInfo.longVersionCode.toInt()
                else @Suppress("DEPRECATION") pInfo.versionCode
            } catch (_: Exception) {
                53
            }
            val update = AppUpdater.checkForUpdate(currentCode)
            if (update != null) {
                if (silent) {
                    CreatorNotifier.showUpdateNotification(app, update.tagName, update.title)
                    // Automatically download the update APK in the background!
                    _statusMessage.value = "Downloading update ${update.tagName} in background..."
                    val apk = AppUpdater.downloadApk(app, update.apkUrl) { pct ->
                        _updateProgress.value = pct
                    }
                    _updateProgress.value = null
                    if (apk != null) {
                        _readyUpdateApk.value = update to apk
                        _statusMessage.value = "Update ${update.tagName} ready — tap Install!"
                    }
                } else {
                    _availableUpdate.value = update
                }
            } else if (!silent) {
                _statusMessage.value = "You're already on the latest version!"
            }
        }
    }

    fun installReadyUpdate() {
        val pair = _readyUpdateApk.value ?: return
        _readyUpdateApk.value = null
        AppUpdater.installApk(getApplication(), pair.second)
    }

    fun dismissReadyUpdate() {
        _readyUpdateApk.value = null
    }

    fun dismissUpdate() {
        _availableUpdate.value = null
        _updateProgress.value = null
    }

    fun downloadAndInstallUpdate(update: AppUpdateInfo) {
        viewModelScope.launch {
            _updateProgress.value = 0f
            val apk = AppUpdater.downloadApk(getApplication(), update.apkUrl) { pct ->
                _updateProgress.value = pct
            }
            _updateProgress.value = null
            if (apk != null) {
                _availableUpdate.value = null
                AppUpdater.installApk(getApplication(), apk)
            } else {
                _statusMessage.value = "Update download failed — check internet"
            }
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
