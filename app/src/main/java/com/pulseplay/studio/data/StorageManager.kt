package com.pulseplay.studio.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class StorageManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("pulseplay_store", Context.MODE_PRIVATE)

    val audioDir: File
        get() = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "Music").apply {
            if (!exists()) mkdirs()
        }

    val videoDir: File
        get() = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "Videos").apply {
            if (!exists()) mkdirs()
        }

    val trashDir: File
        get() = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, ".trash").apply {
            if (!exists()) mkdirs()
        }

    private val thumbCacheDir: File
        get() = File(appContext.cacheDir, "covers").apply {
            if (!exists()) mkdirs()
        }

    private val bgFile: File
        get() = File(appContext.filesDir, "custom_background.jpg")

    private val audioExtensions = setOf("mp3", "m4a", "wav", "flac", "opus", "ogg")
    private val videoExtensions = setOf("mp4", "mkv", "webm")
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

    fun hasAudioPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun scanAllFolders(): List<String> {
        val folders = mutableSetOf("Music", "Videos")
        audioDir.listFiles()?.filter { it.isDirectory }?.forEach { folders.add("Music/${it.name}") }
        videoDir.listFiles()?.filter { it.isDirectory }?.forEach { folders.add("Videos/${it.name}") }
        return folders.sorted()
    }

    private fun dedupKey(title: String, sizeBytes: Long, isVideo: Boolean): String {
        val normTitle = title.lowercase().replace(Regex("[^a-z0-9]"), "")
        return "${if (isVideo) "v" else "a"}_${normTitle}_${sizeBytes / 1024}"
    }

    private fun canonical(file: File): String = try { file.canonicalPath } catch (_: Exception) { file.absolutePath }

    // --- Instant Cached Track List (no manual rescan on app launch!) ---
    fun loadCachedTracks(): List<LocalTrack> {
        val raw = prefs.getString("tracks_cache_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.getString("path")
                    if (!File(path).exists()) continue
                    add(
                        LocalTrack(
                            id = path,
                            title = o.getString("title"),
                            artist = o.getString("artist"),
                            path = path,
                            format = o.getString("format"),
                            sizeBytes = o.getLong("sizeBytes"),
                            isVideo = o.optBoolean("isVideo", false),
                            isDeviceFile = o.optBoolean("isDeviceFile", false),
                            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                            thumbnailPath = o.optString("thumbnailPath").ifBlank { null },
                            folderLabel = o.optString("folderLabel", "Music"),
                            albumName = o.optString("albumName", "Singles")
                        )
                    )
                }
            }.sortedByDescending { it.addedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCachedTracks(tracks: List<LocalTrack>) {
        val arr = JSONArray()
        tracks.forEach { t ->
            arr.put(
                JSONObject()
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("path", t.path)
                    .put("format", t.format)
                    .put("sizeBytes", t.sizeBytes)
                    .put("isVideo", t.isVideo)
                    .put("isDeviceFile", t.isDeviceFile)
                    .put("addedAt", t.addedAt)
                    .put("thumbnailPath", t.thumbnailPath ?: "")
                    .put("folderLabel", t.folderLabel)
                    .put("albumName", t.albumName)
            )
        }
        prefs.edit().putString("tracks_cache_json", arr.toString()).apply()
    }

    fun scanTracks(excludedFolders: Set<String> = emptySet(), hideShort: Boolean = false): List<LocalTrack> {
        val tracks = mutableListOf<LocalTrack>()
        val seenPaths = mutableSetOf<String>()
        val seenKeys = mutableSetOf<String>()

        // 1. Scan app's own Music/ folder (isDeviceFile = false -> shown in All Music!)
        audioDir.walkTopDown().filter { it.isFile && it.extension.lowercase() in audioExtensions }.forEach { file ->
            val canon = canonical(file)
            if (canon in seenPaths) return@forEach
            val album = file.parentFile?.let { parent ->
                if (parent == audioDir) "Singles" else parent.name
            } ?: "Singles"
            val relFolder = if (album == "Singles") "Music" else "Music/$album"
            if (relFolder in excludedFolders) return@forEach
            if (hideShort && file.length() < 350_000L) return@forEach

            val (parsedArtist, title) = parseName(file.nameWithoutExtension)
            val embeddedArtist = extractEmbeddedArtist(file)
            val artist = embeddedArtist ?: parsedArtist
            val key = dedupKey(title, file.length(), false)
            if (!seenKeys.add(key)) return@forEach
            seenPaths.add(canon)

            tracks.add(
                LocalTrack(
                    id = canon,
                    title = title,
                    artist = artist,
                    path = canon,
                    format = file.extension.uppercase(),
                    sizeBytes = file.length(),
                    isVideo = false,
                    isDeviceFile = false,
                    addedAt = file.lastModified(),
                    thumbnailPath = findThumbnailFor(file),
                    folderLabel = relFolder,
                    albumName = album
                )
            )
        }

        // 2. Scan device-wide storage via MediaStore (isDeviceFile = true -> shown under Local folder!)
        if (hasAudioPermission()) {
            val projection = arrayOf(
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.DURATION
            )
            try {
                appContext.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                    null,
                    "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

                    while (cursor.moveToNext()) {
                        val path = cursor.getString(dataCol) ?: continue
                        val file = File(path)
                        if (!file.exists() || !file.isFile) continue
                        if (file.extension.lowercase() !in audioExtensions) continue
                        val canon = canonical(file)
                        if (canon in seenPaths) continue

                        val durMs = cursor.getLong(durCol)
                        val size = cursor.getLong(sizeCol).let { if (it > 0) it else file.length() }
                        if (hideShort && (durMs in 1..29_999L || size < 350_000L)) continue

                        val folderName = file.parentFile?.name ?: "Storage"
                        if (folderName in excludedFolders) continue

                        val rawTitle = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                        val rawArtist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown"
                        val rawAlbum = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: folderName

                        val key = dedupKey(rawTitle, size, false)
                        if (!seenKeys.add(key)) continue
                        seenPaths.add(canon)

                        tracks.add(
                            LocalTrack(
                                id = canon,
                                title = rawTitle,
                                artist = rawArtist,
                                path = canon,
                                format = file.extension.uppercase(),
                                sizeBytes = size,
                                isVideo = false,
                                isDeviceFile = true,
                                addedAt = cursor.getLong(dateCol) * 1000L,
                                thumbnailPath = findThumbnailFor(file),
                                folderLabel = folderName,
                                albumName = rawAlbum
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 3. Scan app's own Videos/ folder
        videoDir.walkTopDown().filter { it.isFile && it.extension.lowercase() in videoExtensions }.forEach { file ->
            val canon = canonical(file)
            if (canon in seenPaths) return@forEach
            val album = file.parentFile?.let { parent ->
                if (parent == videoDir) "Videos" else parent.name
            } ?: "Videos"
            val relFolder = if (album == "Videos") "Videos" else "Videos/$album"
            if (relFolder in excludedFolders) return@forEach

            val (artist, title) = parseName(file.nameWithoutExtension)
            val key = dedupKey(title, file.length(), true)
            if (!seenKeys.add(key)) return@forEach
            seenPaths.add(canon)

            tracks.add(
                LocalTrack(
                    id = canon,
                    title = title,
                    artist = artist,
                    path = canon,
                    format = file.extension.uppercase(),
                    sizeBytes = file.length(),
                    isVideo = true,
                    isDeviceFile = false,
                    addedAt = file.lastModified(),
                    thumbnailPath = findThumbnailFor(file),
                    folderLabel = relFolder,
                    albumName = album
                )
            )
        }

        val sorted = tracks.sortedByDescending { it.addedAt }
        saveCachedTracks(sorted)
        return sorted
    }

    fun scanTrash(): List<File> =
        trashDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun moveToTrash(track: LocalTrack): Boolean {
        val src = File(track.path)
        if (!src.exists()) return false
        val dst = File(trashDir, "${System.currentTimeMillis()}_${src.name}")
        return src.renameTo(dst) || (src.copyTo(dst, overwrite = true).let { deleteFromPhoneStorage(track) })
    }

    fun getMediaStoreUriFor(track: LocalTrack): Uri? {
        val baseUri = if (track.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        return try {
            appContext.contentResolver.query(
                baseUri,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(track.path),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    Uri.withAppendedPath(baseUri, id.toString())
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun deleteFromPhoneStorage(track: LocalTrack): Boolean {
        var deleted = false
        val file = File(track.path)
        if (file.exists()) {
            deleted = file.delete()
        }
        // Also remove MediaStore record if it's a device-wide file
        try {
            val uri = if (track.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val rows = appContext.contentResolver.delete(
                uri,
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(track.path)
            )
            if (rows > 0) deleted = true
        } catch (_: Exception) {
        }
        track.thumbnailPath?.let { tp ->
            val tf = File(tp)
            if (tf.exists() && tf.parentFile == thumbCacheDir) tf.delete()
        }
        return deleted && !File(track.path).exists()
    }

    fun restoreFromTrash(file: File): Boolean {
        val cleanName = file.name.replace(Regex("^\\d+_"), "")
        val isVideo = file.extension.lowercase() in videoExtensions
        val dst = File(if (isVideo) videoDir else audioDir, cleanName)
        return file.renameTo(dst) || (file.copyTo(dst, overwrite = true).let { file.delete() })
    }

    fun deletePermanently(file: File): Boolean = if (file.exists()) file.delete() else false

    fun emptyTrash() { trashDir.listFiles()?.forEach { it.delete() } }

    fun findDuplicateGroups(tracks: List<LocalTrack>): List<List<LocalTrack>> =
        tracks.filter { !it.isVideo }
            .groupBy { it.title.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .filter { it.key.isNotBlank() && it.value.size > 1 }
            .values
            .toList()

    fun saveBackgroundFromUri(uri: Uri): String? = try {
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(bgFile).use { output -> input.copyTo(output) }
        }
        bgFile.absolutePath
    } catch (_: Exception) { null }

    fun clearBackground() { if (bgFile.exists()) bgFile.delete() }

    private fun findThumbnailFor(mediaFile: File): String? {
        val dir = mediaFile.parentFile ?: return null
        val base = mediaFile.nameWithoutExtension
        for (ext in imageExtensions) {
            val sidecar = File(dir, "$base.$ext")
            if (sidecar.exists() && sidecar.length() > 100) return sidecar.absolutePath
        }
        val key = mediaFile.absolutePath.hashCode().toUInt().toString(16)
        val cached = File(thumbCacheDir, "$key.jpg")
        if (cached.exists() && cached.length() > 100) return cached.absolutePath

        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(mediaFile.absolutePath)
            val art = mmr.embeddedPicture
            if (art != null && art.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(art, 0, art.size)
                if (bmp != null) {
                    FileOutputStream(cached).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 85, out) }
                    bmp.recycle()
                    cached.absolutePath
                } else null
            } else null
        } catch (_: Exception) { null } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    fun loadSettings(): AppSettings {
        val speedName = prefs.getString("pref_default_speed", SpeedMode.NORMAL.name)
        val speed = SpeedMode.entries.find { it.name == speedName } ?: SpeedMode.NORMAL
        val focusName = prefs.getString("pref_audio_focus", AudioFocusBehavior.PAUSE_DUCK.name)
        val focus = AudioFocusBehavior.entries.find { it.name == focusName } ?: AudioFocusBehavior.PAUSE_DUCK
        val bgPath = prefs.getString("pref_bg_path", null)?.takeIf { File(it).exists() }

        val orderRaw = prefs.getString("pref_tab_order", null)
        val defaultOrder = LibrarySubTab.entries.map { it.id }
        val tabOrder = if (orderRaw.isNullOrBlank()) defaultOrder else {
            orderRaw.split(",").filter { LibrarySubTab.fromId(it) != null }.let { parsed ->
                parsed + defaultOrder.filterNot { it in parsed }
            }
        }

        return AppSettings(
            themeId = prefs.getString("pref_theme_id", ThemeAccent.VIOLET.id) ?: ThemeAccent.VIOLET.id,
            backgroundImagePath = bgPath,
            backgroundDim = prefs.getFloat("pref_bg_dim", 0.62f),
            continueInBackground = prefs.getBoolean("pref_continue_bg", true),
            autoPlayNext = prefs.getBoolean("pref_autoplay_next", true),
            audioFocusBehavior = focus,
            downloadThumbnails = prefs.getBoolean("pref_dl_thumbs", true),
            fastAndroidClient = prefs.getBoolean("pref_fast_android", true),
            hideShortTracks = prefs.getBoolean("pref_hide_short", false),
            creatorAlertsEnabled = prefs.getBoolean("pref_creator_alerts", true),
            dailyPicksAlertsEnabled = prefs.getBoolean("pref_daily_alerts", true),
            autoDownloadVideoWithAudio = prefs.getBoolean("pref_auto_dl_video", true),
            autoFetchLyrics = prefs.getBoolean("pref_auto_fetch_lyrics", true),
            defaultSpeedMode = speed,
            excludedFolders = prefs.getStringSet("pref_excluded_folders", emptySet())?.toSet() ?: emptySet(),
            libraryTabOrder = tabOrder,
            hiddenLibraryTabs = prefs.getStringSet("pref_hidden_tabs", emptySet())?.toSet() ?: emptySet()
        )
    }

    fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putString("pref_theme_id", s.themeId)
            .putString("pref_bg_path", s.backgroundImagePath)
            .putFloat("pref_bg_dim", s.backgroundDim)
            .putBoolean("pref_continue_bg", s.continueInBackground)
            .putBoolean("pref_autoplay_next", s.autoPlayNext)
            .putString("pref_audio_focus", s.audioFocusBehavior.name)
            .putBoolean("pref_dl_thumbs", s.downloadThumbnails)
            .putBoolean("pref_fast_android", s.fastAndroidClient)
            .putBoolean("pref_hide_short", s.hideShortTracks)
            .putBoolean("pref_creator_alerts", s.creatorAlertsEnabled)
            .putBoolean("pref_daily_alerts", s.dailyPicksAlertsEnabled)
            .putBoolean("pref_auto_dl_video", s.autoDownloadVideoWithAudio)
            .putBoolean("pref_auto_fetch_lyrics", s.autoFetchLyrics)
            .putString("pref_default_speed", s.defaultSpeedMode.name)
            .putStringSet("pref_excluded_folders", s.excludedFolders)
            .putString("pref_tab_order", s.libraryTabOrder.joinToString(","))
            .putStringSet("pref_hidden_tabs", s.hiddenLibraryTabs)
            .apply()
    }

    fun recordPlay(path: String) {
        val recents = loadRecentPaths().toMutableList()
        recents.remove(path)
        recents.add(0, path)
        prefs.edit().putString("recent_paths_json", JSONArray(recents.take(30)).toString()).apply()

        val counts = loadPlayCounts().toMutableMap()
        counts[path] = (counts[path] ?: 0) + 1
        val obj = JSONObject()
        counts.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString("play_counts_json", obj.toString()).apply()
    }

    fun loadRecentPaths(): List<String> = try {
        val arr = JSONArray(prefs.getString("recent_paths_json", "[]") ?: "[]")
        List(arr.length()) { arr.getString(it) }
    } catch (_: Exception) { emptyList() }

    fun loadPlayCounts(): Map<String, Int> = try {
        val obj = JSONObject(prefs.getString("play_counts_json", "{}") ?: "{}")
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) { val k = keys.next(); put(k, obj.optInt(k, 0)) }
        }
    } catch (_: Exception) { emptyMap() }

    fun resetPlayStats() { prefs.edit().remove("recent_paths_json").remove("play_counts_json").apply() }

    fun loadLyricsFor(trackPath: String): String {
        val saved = prefs.getString("lyrics_${trackPath.hashCode()}", null)
        if (!saved.isNullOrBlank()) return saved
        val file = File(trackPath)
        val dir = file.parentFile ?: return ""
        val base = file.nameWithoutExtension
        for (ext in listOf("lrc", "txt")) {
            val sidecar = File(dir, "$base.$ext")
            if (sidecar.exists()) return try { sidecar.readText() } catch (_: Exception) { "" }
        }
        return ""
    }

    fun saveLyricsFor(trackPath: String, lyrics: String) {
        prefs.edit().putString("lyrics_${trackPath.hashCode()}", lyrics.trim()).apply()
    }

    fun getLikedPaths(): Set<String> = prefs.getStringSet("liked_paths", emptySet())?.toSet() ?: emptySet()

    fun toggleLiked(path: String): Set<String> {
        val updated = getLikedPaths().toMutableSet()
        if (!updated.add(path)) updated.remove(path)
        prefs.edit().putStringSet("liked_paths", updated).apply()
        return updated
    }

    fun loadPlaylists(): List<UserPlaylist> = try {
        val arr = JSONArray(prefs.getString("playlists_json", "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val pathArr = obj.optJSONArray("trackPaths") ?: JSONArray()
                add(UserPlaylist(obj.getString("id"), obj.getString("name"), List(pathArr.length()) { pathArr.getString(it) }, obj.optLong("createdAt", System.currentTimeMillis())))
            }
        }.sortedByDescending { it.createdAt }
    } catch (_: Exception) { emptyList() }

    fun savePlaylists(playlists: List<UserPlaylist>) {
        val arr = JSONArray()
        playlists.forEach { pl ->
            arr.put(JSONObject().put("id", pl.id).put("name", pl.name).put("createdAt", pl.createdAt).put("trackPaths", JSONArray(pl.trackPaths)))
        }
        prefs.edit().putString("playlists_json", arr.toString()).apply()
    }

    fun createPlaylist(name: String): List<UserPlaylist> {
        val list = loadPlaylists().toMutableList()
        list.add(0, UserPlaylist(id = UUID.randomUUID().toString(), name = name.trim()))
        savePlaylists(list)
        return list
    }

    fun loadDownloadHistory(): List<DownloadJob> = try {
        val arr = JSONArray(prefs.getString("download_history_json", "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val savedStatus = obj.optString("status", "error")
                val normalizedStatus = if (savedStatus == "downloading" || savedStatus == "queued") "error" else savedStatus
                val normalizedError = if (savedStatus == "downloading" || savedStatus == "queued") "Interrupted when app closed — tap Retry" else obj.optString("error").ifBlank { null }
                add(DownloadJob(obj.getString("id"), obj.getString("url"), obj.optString("label", "Download"), normalizedStatus, if (normalizedStatus == "completed") 100f else obj.optDouble("progress", 0.0).toFloat(), obj.optString("detail", ""), normalizedError, obj.optLong("createdAt", System.currentTimeMillis())))
            }
        }.sortedByDescending { it.createdAt }
    } catch (_: Exception) { emptyList() }

    fun saveDownloadHistory(jobs: List<DownloadJob>) {
        val arr = JSONArray()
        jobs.take(100).forEach { j ->
            arr.put(JSONObject().put("id", j.id).put("url", j.url).put("label", j.label).put("status", j.status).put("progress", j.progress.toDouble()).put("detail", j.detail).put("error", j.error ?: "").put("createdAt", j.createdAt))
        }
        prefs.edit().putString("download_history_json", arr.toString()).apply()
    }

    fun saveLastQueue(paths: List<String>) {
        prefs.edit().putString("last_queue_paths_json", JSONArray(paths.take(200)).toString()).apply()
    }

    fun loadLastQueue(): List<String> = try {
        val arr = JSONArray(prefs.getString("last_queue_paths_json", "[]") ?: "[]")
        List(arr.length()) { arr.getString(it) }
    } catch (_: Exception) {
        emptyList()
    }

    fun saveLastPlayedState(path: String, positionMs: Long) {
        prefs.edit()
            .putString("last_track_path", path)
            .putLong("last_track_pos_ms", positionMs.coerceAtLeast(0L))
            .apply()
    }

    fun getLastPlayedState(): Pair<String?, Long> =
        prefs.getString("last_track_path", null) to prefs.getLong("last_track_pos_ms", 0L)

    fun saveLastPlayed(title: String, artist: String, isPlaying: Boolean) {
        prefs.edit().putString("widget_title", title).putString("widget_artist", artist).putBoolean("widget_playing", isPlaying).apply()
    }

    fun loadFollowedCreators(): List<com.pulseplay.studio.notifications.FollowedCreator> = try {
        val arr = JSONArray(prefs.getString("followed_creators_json", "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(com.pulseplay.studio.notifications.FollowedCreator(o.getString("name"), o.getString("channelId"), o.optString("lastVideoId", "")))
            }
        }
    } catch (_: Exception) { emptyList() }

    fun saveFollowedCreators(creators: List<com.pulseplay.studio.notifications.FollowedCreator>) {
        val arr = JSONArray()
        creators.forEach { c ->
            arr.put(JSONObject().put("name", c.name).put("channelId", c.channelId).put("lastVideoId", c.lastVideoId))
        }
        prefs.edit().putString("followed_creators_json", arr.toString()).apply()
    }

    fun getLastPlayed(): Triple<String, String, Boolean> = Triple(
        prefs.getString("widget_title", "PulsePlay Studio") ?: "PulsePlay Studio",
        prefs.getString("widget_artist", "Tap to open library") ?: "Tap to open library",
        prefs.getBoolean("widget_playing", false)
    )

    private fun extractEmbeddedArtist(mediaFile: File): String? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(mediaFile.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    private fun parseName(raw: String): Pair<String, String> {
        val cleaned = raw.replace(Regex("^\\d{1,3}\\s*[-._]\\s*"), "").trim()
        val parts = cleaned.split(Regex("\\s+[-–]\\s+"))
        return if (parts.size >= 2) parts[0].trim() to parts.drop(1).joinToString(" - ").trim()
        else "Unknown" to cleaned.ifEmpty { "Untitled" }
    }
}
