package com.pulseplay.studio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.media3.common.Player
import com.pulseplay.studio.data.*
import com.pulseplay.studio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val sharedUrlState = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractSharedUrl(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            PulsePlayTheme(accent = ThemeAccent.fromId(settings.themeId)) {
                PulsePlayStudioApp(
                    vm = viewModel,
                    initialUrl = sharedUrlState.value,
                    onConsumeUrl = { sharedUrlState.value = "" }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractSharedUrl(intent)
    }

    private fun extractSharedUrl(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (shared.isNotBlank()) sharedUrlState.value = shared
        }
    }
}

private enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    LIBRARY("Library", Icons.Default.LibraryMusic),
    DOWNLOAD("Download", Icons.Default.Download),
    SETTINGS("Settings", Icons.Default.Settings)
}

private val COVER_PALETTES = listOf(
    listOf(Color(0xFFFF2D55), Color(0xFF6D28D9)),
    listOf(Color(0xFFEC4899), Color(0xFFF97316)),
    listOf(Color(0xFF06B6D4), Color(0xFF4F46E5)),
    listOf(Color(0xFF10B981), Color(0xFF2563EB)),
    listOf(Color(0xFFF43F5E), Color(0xFF8B5CF6)),
    listOf(Color(0xFFA855F7), Color(0xFFEC4899))
)

private fun paletteFor(seed: String): List<Color> {
    val idx = (seed.hashCode() and Int.MAX_VALUE) % COVER_PALETTES.size
    return COVER_PALETTES[idx]
}

@Composable
private fun AppBackgroundLayer(imagePath: String?, dim: Float) {
    val bgBitmap by produceState<Bitmap?>(initialValue = null, key1 = imagePath) {
        value = if (!imagePath.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                try {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                    BitmapFactory.decodeFile(imagePath, opts)
                } catch (_: Exception) { null }
            }
        } else null
    }

    Box(modifier = Modifier.fillMaxSize().background(BgDark)) {
        if (bgBitmap != null) {
            Image(
                bitmap = bgBitmap!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim.coerceIn(0.25f, 0.9f))))
        }
    }
}

@Composable
private fun CoverArtBox(
    thumbnailPath: String?,
    seed: String,
    isVideo: Boolean = false,
    size: Dp? = null,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = thumbnailPath) {
        value = if (!thumbnailPath.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                try {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(thumbnailPath, opts)
                } catch (_: Exception) { null }
            }
        } else null
    }

    val sizedModifier = if (size != null) modifier.size(size) else modifier
    Box(
        modifier = sizedModifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(paletteFor(seed))),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                if (isVideo) Icons.Default.Videocam else Icons.Default.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(if (size != null && size < 56.dp) 22.dp else 44.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulsePlayStudioApp(
    vm: MainViewModel,
    initialUrl: String,
    onConsumeUrl: () -> Unit
) {
    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var librarySubTab by remember { mutableStateOf(LibrarySubTab.ALL_MUSIC) }
    var showFullPlayer by remember { mutableStateOf(false) }
    var showThemeConfigurator by remember { mutableStateOf(false) }
    var showYouTubeLogin by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var showHistoryScreen by remember { mutableStateOf(false) }
    var showManagerScreen by remember { mutableStateOf(false) }
    var prefillDownloadUrl by remember { mutableStateOf("") }
    var playlistPickerTrack by remember { mutableStateOf<LocalTrack?>(null) }
    var deleteConfirmTrack by remember { mutableStateOf<LocalTrack?>(null) }

    val settings by vm.settings.collectAsState()
    val dailyPicks by vm.dailyPicks.collectAsState()
    val assistantMessages by vm.assistantMessages.collectAsState()
    val followedCreators by vm.followedCreators.collectAsState()
    val creatorUploads by vm.creatorUploads.collectAsState()
    val tracks by vm.tracks.collectAsState()
    val trashFiles by vm.trashFiles.collectAsState()
    val allFolders by vm.allFolders.collectAsState()
    val duplicates by vm.duplicates.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val likedPaths by vm.likedPaths.collectAsState()
    val recentPaths by vm.recentPaths.collectAsState()
    val playCounts by vm.playCounts.collectAsState()
    val jobs by vm.jobs.collectAsState()
    val currentTrack by vm.currentTrack.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()

    val pendingDelete by vm.pendingDeleteRequest.collectAsState()
    val availableUpdate by vm.availableUpdate.collectAsState()
    val updateProgress by vm.updateProgress.collectAsState()
    val readyUpdateApk by vm.readyUpdateApk.collectAsState()

    val deleteSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val tracksToRemove = pendingDelete?.first
        if (result.resultCode == android.app.Activity.RESULT_OK && !tracksToRemove.isNullOrEmpty()) {
            vm.onSystemDeleteConfirmed(tracksToRemove)
        } else {
            vm.clearPendingDelete()
        }
    }

    LaunchedEffect(pendingDelete) {
        pendingDelete?.let { (_, sender) ->
            deleteSenderLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    LaunchedEffect(Unit) {
        vm.checkForAppUpdate(silent = true)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearMessage()
        }
    }

    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) currentTab = AppTab.DOWNLOAD
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) vm.importAudioUris(uris) }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.refreshLibrary(showToast = true)
        }
    }
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(Unit) {
        val alreadyGranted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (!alreadyGranted) {
            permissionLauncher.launch(audioPermission)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifOk = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!notifOk) notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val bgPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { vm.setBackgroundFromUri(it) } }

    val cookiesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { vm.importCookiesUri(it) } }

    if (showManagerScreen) {
        BackHandler { showManagerScreen = false }
        Scaffold(
            containerColor = BgDark,
            contentColor = TextPrimary,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark),
                    navigationIcon = {
                        IconButton(onClick = { showManagerScreen = false }) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                    },
                    title = { Text("Smart Manager", fontWeight = FontWeight.Bold, color = Color.White) }
                )
            }
        ) { p ->
            Box(Modifier.padding(p).fillMaxSize()) {
                AssistantScreen(
                    dailyPicks = emptyList(),
                    messages = assistantMessages,
                    onAsk = { vm.askAssistant(it) },
                    onAutoSortGenre = { vm.autoCreateGenrePlaylists() },
                    onAutoSortArtist = { vm.autoCreateArtistPlaylists() },
                    onDeleteAllPlaylists = { vm.deleteAllPlaylists() },
                    onDeleteArtistPlaylists = { vm.deletePlaylistsWithPrefix("Artist ·", "Artist") },
                    onDeleteGenrePlaylists = { vm.deletePlaylistsWithPrefix("Genre ·", "Genre") },
                    onMergeArtists = { vm.mergeDuplicateArtists() },
                    onCleanDuplicates = { vm.cleanDuplicateSongs() },
                    onPlayTrack = { t, list -> vm.playTrack(t, list); showManagerScreen = false },
                    onAddToQueue = { vm.addToQueue(it) }
                )
            }
        }
        return
    }

    if (showHistoryScreen) {
        BackHandler { showHistoryScreen = false }
        val histTracks = recentPaths.mapNotNull { path -> tracks.find { it.path == path } }
        Scaffold(
            containerColor = BgDark,
            contentColor = TextPrimary,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark),
                    navigationIcon = {
                        IconButton(onClick = { showHistoryScreen = false }) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                    },
                    title = { Text("Listening History", fontWeight = FontWeight.Bold, color = Color.White) },
                    actions = {
                        if (histTracks.isNotEmpty()) {
                            TextButton(onClick = { vm.resetPlayStats() }) { Text("Clear", color = Color(0xFFF87171)) }
                        }
                    }
                )
            }
        ) { p ->
            if (histTracks.isEmpty()) {
                Box(Modifier.padding(p).fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No listening history yet — play any song!", color = TextMuted)
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(p)) {
                    items(histTracks, key = { "hist_${it.path}" }) { t ->
                        val count = playCounts[t.path] ?: 0
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SurfaceDark)
                                .clickable { vm.playTrack(t, histTracks); showHistoryScreen = false }.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArtBox(thumbnailPath = t.thumbnailPath, seed = t.title, size = 46.dp, cornerRadius = 10.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${t.artist} · $count play${if (count == 1) "" else "s"}", fontSize = 11.sp, color = TextMuted, maxLines = 1)
                            }
                            Icon(Icons.Default.PlayArrow, null, tint = AccentPink)
                        }
                    }
                }
            }
        }
        return
    }

    if (showYouTubeLogin) {
        YouTubeLoginScreen(
            onSaveCookies = { yt, g -> vm.saveWebViewCookies(yt, g) },
            onClose = { showYouTubeLogin = false }
        )
        return
    }

    if (showThemeConfigurator) {
        BackHandler { showThemeConfigurator = false }
        ConfigureThemeScreen(
            settings = settings,
            onApplyTheme = { id -> vm.applyTheme(id) },
            onDimChange = { d -> vm.updateSettings { it.copy(backgroundDim = d) } },
            onPickBackground = { bgPickerLauncher.launch(arrayOf("image/*")) },
            onClearBackground = { vm.clearBackground() },
            onClose = { showThemeConfigurator = false }
        )
        return
    }

    if (showFullPlayer && currentTrack != null) {
        FullPlayerScreen(
            vm = vm,
            track = currentTrack!!,
            isLiked = currentTrack!!.path in likedPaths,
            onClose = { showFullPlayer = false },
            onAddToPlaylist = { playlistPickerTrack = currentTrack }
        )
        playlistPickerTrack?.let { track ->
            PlaylistPickerDialog(
                track = track,
                playlists = playlists,
                tracks = tracks,
                onDismiss = { playlistPickerTrack = null },
                onToggle = { plId -> vm.toggleTrackInPlaylist(plId, track.path) },
                onCreateNewAndAdd = { name -> vm.createPlaylistAndAddTrack(name, track.path) }
            )
        }
        return
    }

    // Pressing Back on Library / Download / Settings returns to Home instead of closing the app!
    BackHandler(enabled = currentTab != AppTab.HOME) {
        currentTab = AppTab.HOME
    }

    val visibleLibraryTabs = remember(settings.libraryTabOrder, settings.hiddenLibraryTabs) {
        settings.libraryTabOrder
            .mapNotNull { LibrarySubTab.fromId(it) }
            .filter { it.id !in settings.hiddenLibraryTabs }
            .ifEmpty { listOf(LibrarySubTab.ALL_MUSIC) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AppBackgroundLayer(imagePath = settings.backgroundImagePath, dim = settings.backgroundDim)

        Scaffold(
            containerColor = Color.Transparent,
            contentColor = TextPrimary,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (settings.backgroundImagePath != null) Color.Black.copy(alpha = 0.25f) else BgDark
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Brush.linearGradient(listOf(AccentPink, AccentPurple))),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                            Text("PulsePlay Studio", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = TextPrimary)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showNotificationsDialog = true }) {
                            Icon(Icons.Default.Notifications, "Notifications", tint = TextPrimary)
                        }
                        IconButton(onClick = { showHistoryScreen = true }) {
                            Icon(Icons.Default.History, "History", tint = TextPrimary)
                        }
                        IconButton(onClick = { showManagerScreen = true }) {
                            Icon(Icons.Default.AutoAwesome, "Smart Manager", tint = AccentPink)
                        }
                    }
                )
            },
            bottomBar = {
                Column {
                    currentTrack?.let { track ->
                        MiniPlayerBar(
                            track = track,
                            isPlaying = isPlaying,
                            isLiked = track.path in likedPaths,
                            onOpen = { showFullPlayer = true },
                            onTogglePlay = { vm.togglePlayPause() },
                            onNext = { vm.next() },
                            onToggleLike = { vm.toggleLike(track) }
                        )
                    }
                    NavigationBar(containerColor = Color(0xE60E0E14)) {
                        AppTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = {
                                    if (tab == AppTab.LIBRARY) librarySubTab = visibleLibraryTabs.first()
                                    currentTab = tab
                                },
                                icon = { Icon(tab.icon, tab.label) },
                                label = { Text(tab.label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                when (currentTab) {
                    AppTab.HOME -> HomeScreen(
                        tracks = tracks,
                        playlists = playlists,
                        likedPaths = likedPaths,
                        recentPaths = recentPaths,
                        playCounts = playCounts,
                        dailyPicks = dailyPicks,
                        onPlay = { t, list -> vm.playTrack(t, list) },
                        onOpenLibraryPlaylists = {
                            librarySubTab = LibrarySubTab.PLAYLISTS
                            currentTab = AppTab.LIBRARY
                        },
                        onOpenAllMusic = {
                            librarySubTab = LibrarySubTab.ALL_MUSIC
                            currentTab = AppTab.LIBRARY
                        },
                        onOpenDownload = { currentTab = AppTab.DOWNLOAD }
                    )
                    AppTab.LIBRARY -> LibraryScreen(
                        visibleTabs = visibleLibraryTabs,
                        selectedSubTab = if (librarySubTab in visibleLibraryTabs) librarySubTab else visibleLibraryTabs.first(),
                        onSelectSubTab = { librarySubTab = it },
                        tracks = tracks,
                        playlists = playlists,
                        likedPaths = likedPaths,
                        currentTrack = currentTrack,
                        onPlay = { t, list -> vm.playTrack(t, list) },
                        onPlayNext = { vm.playNextInQueue(it) },
                        onAddToQueue = { vm.addToQueue(it) },
                        onToggleLike = { vm.toggleLike(it) },
                        onAddToPlaylist = { playlistPickerTrack = it },
                        onCreatePlaylist = { vm.createPlaylist(it) },
                        onAddTracksToPlaylist = { plId, paths -> vm.addTracksToPlaylist(plId, paths) },
                        onDeletePlaylist = { vm.deletePlaylist(it) },
                        onRemoveFromPlaylist = { plId, path -> vm.toggleTrackInPlaylist(plId, path) },
                        onDelete = { deleteConfirmTrack = it },
                        onImportFile = { importLauncher.launch(arrayOf("audio/*")) }
                    )
                    AppTab.DOWNLOAD -> DownloadScreen(
                        jobs = jobs,
                        settings = settings,
                        initialUrl = prefillDownloadUrl.ifBlank { initialUrl },
                        onConsumeUrl = {
                            prefillDownloadUrl = ""
                            onConsumeUrl()
                        },
                        onStartDownload = { url, mode, aFmt, vQ, includePl ->
                            vm.startDownload(url, mode, aFmt, vQ, includePl)
                        },
                        onRetry = { vm.retryJob(it) },
                        onCancel = { vm.cancelDownload(it) },
                        onClearHistory = { vm.clearDownloadHistory() },
                        onUpdateEngine = { vm.updateYtDlpEngine() }
                    )
                    AppTab.SETTINGS -> SettingsMenuScreen(
                        settings = settings,
                        allFolders = allFolders,
                        trashFiles = trashFiles,
                        duplicates = duplicates,
                        onOpenTheme = { showThemeConfigurator = true },
                        onScanStorage = { permissionLauncher.launch(audioPermission) },
                        onUpdateTabs = { order, hidden -> vm.updateLibraryTabs(order, hidden) },
                        onToggleExcludedFolder = { vm.toggleExcludedFolder(it) },
                        onUpdateSettings = { vm.updateSettings(it) },
                        onRestoreTrash = { vm.restoreTrashFile(it) },
                        onDeleteTrashPermanent = { vm.deleteTrashFilePermanently(it) },
                        onEmptyTrash = { vm.emptyTrash() },
                        onDeleteDuplicate = { vm.deleteTrackPermanently(it) },
                        onDeleteAllDuplicates = { vm.deleteAllDuplicateExtrasPermanently() },
                        onTrashDuplicate = { vm.deleteTrack(it) },
                        onCheckForUpdates = { vm.checkForAppUpdate(silent = false) },
                        onOpenYouTubeLogin = { showYouTubeLogin = true },
                        onOpenNotifications = { showNotificationsDialog = true },
                        followedCount = followedCreators.size,
                        onImportCookies = { cookiesLauncher.launch(arrayOf("text/plain", "*/*")) },
                        hasCookies = vm.hasCookies(),
                        onClearCookies = { vm.clearCookies() },
                        onUpdateEngine = { vm.updateYtDlpEngine() },
                        onClearHistory = { vm.clearDownloadHistory() },
                        onResetStats = { vm.resetPlayStats() }
                    )
                }
            }
        }
    }

    playlistPickerTrack?.let { track ->
        PlaylistPickerDialog(
            track = track,
            playlists = playlists,
            tracks = tracks,
            onDismiss = { playlistPickerTrack = null },
            onToggle = { plId -> vm.toggleTrackInPlaylist(plId, track.path) },
            onCreateNewAndAdd = { name -> vm.createPlaylistAndAddTrack(name, track.path) }
        )
    }

    deleteConfirmTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTrack = null },
            title = { Text("Remove \"${track.title}\"?", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Text("Move it to Trash (can restore later), or permanently delete the file from your phone storage?") },
            dismissButton = {
                TextButton(onClick = {
                    vm.deleteTrack(track)
                    deleteConfirmTrack = null
                }) { Text("Move to Trash", color = Color.White) }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTrackPermanently(track)
                    deleteConfirmTrack = null
                }) { Text("Delete from Phone", color = Color(0xFFF87171), fontWeight = FontWeight.Bold) }
            }
        )
    }

    if (showNotificationsDialog) {
        NotificationsDialog(
            settings = settings,
            creators = followedCreators,
            uploads = creatorUploads,
            onToggleCreatorAlerts = { c -> vm.updateSettings { it.copy(creatorAlertsEnabled = c) } },
            onToggleDailyAlerts = { d -> vm.updateSettings { it.copy(dailyPicksAlertsEnabled = d) } },
            onFollowCreator = { vm.followCreator(it) },
            onUnfollowCreator = { vm.unfollowCreator(it) },
            onCheckNow = { vm.checkCreatorUpdates(showToast = true) },
            onDownloadUpload = { url ->
                prefillDownloadUrl = url
                currentTab = AppTab.DOWNLOAD
            },
            onDismiss = { showNotificationsDialog = false }
        )
    }

    readyUpdateApk?.let { (update, _) ->
        AlertDialog(
            onDismissRequest = { vm.dismissReadyUpdate() },
            title = { Text("Update Ready: ${update.tagName}") },
            text = { Text("${update.title} has already finished downloading in the background. Tap Install Now to update cleanly in-place!") },
            dismissButton = { TextButton(onClick = { vm.dismissReadyUpdate() }) { Text("Later") } },
            confirmButton = {
                Button(onClick = { vm.installReadyUpdate() }, colors = ButtonDefaults.buttonColors(containerColor = AccentPink)) {
                    Text("Install Now", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    availableUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { if (updateProgress == null) vm.dismissUpdate() },
            title = { Text("Update Available: ${update.tagName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${update.title} (${formatSize(update.sizeBytes)})\nInstall directly inside the app — your songs, playlists & themes stay intact.",
                        fontSize = 13.sp,
                        color = TextMuted
                    )
                    updateProgress?.let { p ->
                        LinearProgressIndicator(
                            progress = { p },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = AccentPink
                        )
                        Text("Downloading update: ${(p * 100).toInt()}%", fontSize = 12.sp, color = AccentPink)
                    }
                }
            },
            dismissButton = {
                if (updateProgress == null) {
                    TextButton(onClick = { vm.dismissUpdate() }) { Text("Later") }
                }
            },
            confirmButton = {
                if (updateProgress == null) {
                    TextButton(onClick = { vm.downloadAndInstallUpdate(update) }) {
                        Text("Download & Install", color = AccentPink, fontWeight = FontWeight.Bold)
                    }
                }
            }
        )
    }
}

// ---------------- CONFIGURE THEME SCREEN (SCREENSHOT 5!) ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureThemeScreen(
    settings: AppSettings,
    onApplyTheme: (String) -> Unit,
    onDimChange: (Float) -> Unit,
    onPickBackground: () -> Unit,
    onClearBackground: () -> Unit,
    onClose: () -> Unit
) {
    var draftThemeId by remember { mutableStateOf(settings.themeId) }
    val draftAccent = ThemeAccent.fromId(draftThemeId)

    Box(Modifier.fillMaxSize().background(BgDark)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark),
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                },
                title = { Text("Configure theme", fontWeight = FontWeight.Bold, color = Color.White) },
                actions = {
                    TextButton(onClick = { onApplyTheme(draftThemeId); onClose() }) {
                        Icon(Icons.Default.Check, null, tint = Color(draftAccent.primaryHex))
                        Spacer(Modifier.width(4.dp))
                        Text("Apply", color = Color(draftAccent.primaryHex), fontWeight = FontWeight.Bold)
                    }
                }
            )

            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Choose an accent color and change the background, then tap Apply.",
                    fontSize = 13.sp,
                    color = TextMuted
                )

                // Live Preview Phone Card
                Box(
                    modifier = Modifier
                        .width(240.dp)
                        .height(340.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(2.dp, Color(draftAccent.primaryHex), RoundedCornerShape(18.dp))
                ) {
                    AppBackgroundLayer(imagePath = settings.backgroundImagePath, dim = settings.backgroundDim)
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("ALL MUSIC", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(draftAccent.primaryHex))
                                Text("ALBUMS", fontSize = 10.sp, color = TextMuted)
                                Text("ARTISTS", fontSize = 10.sp, color = TextMuted)
                            }
                            HorizontalDivider(color = Color(draftAccent.primaryHex), thickness = 2.dp)
                            repeat(5) { idx ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(7.dp))
                                            .background(Brush.linearGradient(listOf(Color(draftAccent.primaryHex), Color(draftAccent.secondaryHex)))),
                                        contentAlignment = Alignment.Center
                                    ) { Icon(Icons.Default.MusicNote, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                                    Column {
                                        Text(
                                            if (idx == 0) "Playing right now" else "Track ${idx + 1}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (idx == 0) Color(draftAccent.primaryHex) else Color.White
                                        )
                                        Text("PulsePlay Studio", fontSize = 9.sp, color = TextMuted)
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Now Playing", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            Box(
                                modifier = Modifier.size(24.dp).clip(CircleShape).background(Color(draftAccent.primaryHex)),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                        }
                    }
                }

                // 10 Accent Color Swatches Row
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeAccent.entries.forEach { t ->
                        val selected = draftThemeId == t.id
                        Box(
                            modifier = Modifier
                                .size(if (selected) 44.dp else 36.dp)
                                .clip(CircleShape)
                                .background(Color(t.primaryHex))
                                .then(if (selected) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                                .clickable { draftThemeId = t.id },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                Button(
                    onClick = onPickBackground,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(draftAccent.primaryHex))
                ) {
                    Icon(Icons.Default.Wallpaper, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Change background", fontWeight = FontWeight.Bold)
                }

                if (settings.backgroundImagePath != null) {
                    Column(Modifier.fillMaxWidth()) {
                        Text("Background dim: ${(settings.backgroundDim * 100).toInt()}%", fontSize = 12.sp, color = TextMuted)
                        Slider(
                            value = settings.backgroundDim,
                            onValueChange = onDimChange,
                            valueRange = 0.25f..0.85f,
                            colors = SliderDefaults.colors(thumbColor = Color(draftAccent.primaryHex), activeTrackColor = Color(draftAccent.primaryHex))
                        )
                    }
                    OutlinedButton(onClick = onClearBackground, modifier = Modifier.fillMaxWidth()) {
                        Text("Reset background to dark")
                    }
                }
            }
        }
    }
}

// ---------------- SETTINGS MENU (MATCHING SCREENSHOTS 2, 3 & 4!) ----------------
@Composable
private fun SettingsMenuScreen(
    settings: AppSettings,
    allFolders: List<String>,
    trashFiles: List<File>,
    duplicates: List<List<LocalTrack>>,
    onOpenTheme: () -> Unit,
    onScanStorage: () -> Unit,
    onUpdateTabs: (List<String>, Set<String>) -> Unit,
    onToggleExcludedFolder: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRestoreTrash: (File) -> Unit,
    onDeleteTrashPermanent: (File) -> Unit,
    onEmptyTrash: () -> Unit,
    onDeleteDuplicate: (LocalTrack) -> Unit,
    onDeleteAllDuplicates: () -> Unit,
    onTrashDuplicate: (LocalTrack) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenYouTubeLogin: () -> Unit,
    onOpenNotifications: () -> Unit,
    followedCount: Int,
    onImportCookies: () -> Unit,
    hasCookies: Boolean,
    onClearCookies: () -> Unit,
    onUpdateEngine: () -> Unit,
    onClearHistory: () -> Unit,
    onResetStats: () -> Unit
) {
    var showHelpDialog by remember { mutableStateOf(false) }
    var showSoundDialog by remember { mutableStateOf(false) }
    var showDuplicatesDialog by remember { mutableStateOf(false) }
    var showSortTabsDialog by remember { mutableStateOf(false) }
    var showExcludedDialog by remember { mutableStateOf(false) }
    var showTrashDialog by remember { mutableStateOf(false) }
    var showAudioFocusDialog by remember { mutableStateOf(false) }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text(
                "SETTINGS",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                color = TextMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        item { SettingsRow(Icons.Default.HelpOutline, "Why are some songs not showing?", null) { showHelpDialog = true } }
        item {
            SettingsRow(
                Icons.Default.GraphicEq,
                "Sound effects & Mix",
                "Default preset: ${settings.defaultSpeedMode.label}. Disable effects if audio distorts on headphones."
            ) { showSoundDialog = true }
        }
        item {
            SettingsRow(
                Icons.Default.ContentCopy,
                "Find duplicate songs",
                if (duplicates.isEmpty()) "No duplicates found" else "${duplicates.size} duplicate group(s) detected"
            ) { showDuplicatesDialog = true }
        }
        item {
            SettingsRow(
                Icons.Default.Search,
                "Scan music in storage",
                "Update missing songs or newly downloaded tracks"
            ) { onScanStorage() }
        }
        item {
            SettingsRow(
                Icons.Default.ViewAgenda,
                "Sort tabs and hide tabs",
                "Hide rarely viewed Library tabs for cleaner navigation"
            ) { showSortTabsDialog = true }
        }
        item {
            SettingsRow(
                Icons.Default.FolderOff,
                "List of excluded folders",
                if (settings.excludedFolders.isEmpty()) "No excluded folders" else "${settings.excludedFolders.size} folder(s) excluded"
            ) { showExcludedDialog = true }
        }
        item {
            SettingsRow(
                Icons.Default.Brush,
                "Change theme",
                "Accent color & custom gallery background wallpaper"
            ) { onOpenTheme() }
        }
        item {
            SettingsRow(
                Icons.Default.DeleteOutline,
                "Manage the trash",
                if (trashFiles.isEmpty()) "Trash is empty" else "${trashFiles.size} file(s) · restore or remove from device"
            ) { showTrashDialog = true }
        }
        item {
            SettingsRow(
                Icons.Default.PauseCircleOutline,
                "What to do when another app plays audio",
                settings.audioFocusBehavior.subtitle
            ) { showAudioFocusDialog = true }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.PlayCircleOutline,
                "Keep playing when app closes",
                "Turn off to stop audio when you swipe the app away",
                settings.continueInBackground
            ) { checked -> onUpdateSettings { it.copy(continueInBackground = checked) } }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.SkipNext,
                "Auto-play next song",
                "Continue automatically through the Up Next queue",
                settings.autoPlayNext
            ) { checked -> onUpdateSettings { it.copy(autoPlayNext = checked) } }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.Timer,
                "Hide short tracks (<350 KB)",
                "Skip tiny clips or notification audio files",
                settings.hideShortTracks
            ) { checked -> onUpdateSettings { it.copy(hideShortTracks = checked) }; onScanStorage() }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.Bolt,
                "Fast Android download client",
                "Avoids YouTube 'Sleeping 5.00 seconds' throttling loop",
                settings.fastAndroidClient
            ) { checked -> onUpdateSettings { it.copy(fastAndroidClient = checked) } }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.Image,
                "Download cover thumbnails",
                "Save album covers beside downloaded tracks",
                settings.downloadThumbnails
            ) { checked -> onUpdateSettings { it.copy(downloadThumbnails = checked) } }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.Videocam,
                "Auto-download matching video (MP4)",
                "Saves the video too when downloading audio from the same link",
                settings.autoDownloadVideoWithAudio
            ) { checked -> onUpdateSettings { it.copy(autoDownloadVideoWithAudio = checked) } }
        }
        item {
            SettingsSwitchListRow(
                Icons.Default.Lyrics,
                "Auto-fetch lyrics from web",
                "Automatically finds synced .lrc lyrics on lrclib.net",
                settings.autoFetchLyrics
            ) { checked -> onUpdateSettings { it.copy(autoFetchLyrics = checked) } }
        }
        item { SettingsRow(Icons.Default.CloudDownload, "Check for app updates", "Download & install new PulsePlay versions directly inside the app") { onCheckForUpdates() } }
        item {
            SettingsRow(
                Icons.Default.NotificationsActive,
                "Notification settings & Followed artists",
                if (followedCount == 0) "Follow YouTube creators for new upload alerts & daily picks" else "Following $followedCount creator(s) · tap to manage or check now"
            ) { onOpenNotifications() }
        }
        item {
            SettingsRow(
                Icons.Default.AccountCircle,
                if (hasCookies) "YouTube account connected (tap to update)" else "Sign in to YouTube",
                if (hasCookies) "Logged in — downloads use your YouTube session" else "Log in inside the app to bypass stubborn HTTP 403 errors"
            ) { onOpenYouTubeLogin() }
        }
        item {
            SettingsRow(
                Icons.Default.Key,
                if (hasCookies) "Replace cookies.txt manually" else "Import YouTube cookies.txt (optional)",
                "Alternative manual cookie import for advanced use"
            ) { onImportCookies() }
        }
        if (hasCookies) {
            item { SettingsRow(Icons.Default.NoEncryption, "Clear imported cookies", "Remove saved yt_cookies.txt") { onClearCookies() } }
        }
        item { SettingsRow(Icons.Default.SystemUpdate, "Update yt-dlp engine", "Refresh the embedded downloader without reinstalling") { onUpdateEngine() } }
        item { SettingsRow(Icons.Default.History, "Clear download history", "Remove completed and failed download records") { onClearHistory() } }
        item { SettingsRow(Icons.Default.RestartAlt, "Reset listening stats", "Clear Last Played & Most Listened counts") { onResetStats() } }
        item {
            Text(
                "App version 5.4",
                fontSize = 12.sp,
                color = TextMuted,
                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            title = { Text("Why are some songs not showing?") },
            text = {
                Text(
                    "• Check 'List of excluded folders' — a folder may be hidden.\n" +
                    "• Turn off 'Hide short tracks' if a clip is very small.\n" +
                    "• Tap 'Scan music in storage' after downloading or importing files.\n" +
                    "• Video files (MP4/MKV) appear inside Library → Local."
                )
            },
            confirmButton = { TextButton(onClick = { showHelpDialog = false }) { Text("Got it") } }
        )
    }

    if (showSoundDialog) {
        AlertDialog(
            onDismissRequest = { showSoundDialog = false },
            title = { Text("Default Sound Preset") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpeedMode.entries.forEach { m ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                onUpdateSettings { it.copy(defaultSpeedMode = m) }
                                showSoundDialog = false
                            }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${m.label} (${m.rate}×)")
                            if (settings.defaultSpeedMode == m) Icon(Icons.Default.Check, null, tint = AccentPink)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSoundDialog = false }) { Text("Close") } }
        )
    }

    if (showDuplicatesDialog) {
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { showDuplicatesDialog = false },
            title = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Duplicates (${duplicates.size})", fontWeight = FontWeight.Bold)
                    if (duplicates.isNotEmpty()) {
                        TextButton(onClick = onDeleteAllDuplicates) {
                            Text("Delete All", color = Color(0xFFF87171), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !android.os.Environment.isExternalStorageManager()) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    val i = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(i)
                                } catch (_: Exception) {}
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Allow direct delete (stops popups)", fontSize = 11.sp, color = AccentPink)
                        }
                    }
                    if (duplicates.isEmpty()) {
                        Text("No duplicate song titles left in your library!", color = Color(0xFF86EFAC))
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 330.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(duplicates, key = { it.first().id }) { group ->
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SurfaceVariantDark).padding(10.dp)) {
                                    Text("${group.first().title} (${group.size} copies)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    group.forEach { t ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "${t.folderLabel} · ${t.format} · ${formatSize(t.sizeBytes)}",
                                                fontSize = 11.sp,
                                                color = TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(onClick = { onTrashDuplicate(t) }) { Text("Trash", fontSize = 11.sp) }
                                            TextButton(onClick = { onDeleteDuplicate(t) }) { Text("Delete", color = Color(0xFFF87171), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDuplicatesDialog = false }) { Text("Done") } }
        )
    }

    if (showSortTabsDialog) {
        SortTabsDialog(
            currentOrder = settings.libraryTabOrder,
            currentHidden = settings.hiddenLibraryTabs,
            onDismiss = { showSortTabsDialog = false },
            onApply = { order, hidden ->
                onUpdateTabs(order, hidden)
                showSortTabsDialog = false
            }
        )
    }

    if (showExcludedDialog) {
        AlertDialog(
            onDismissRequest = { showExcludedDialog = false },
            title = { Text("Excluded Folders") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Checked folders are hidden from your Library.", fontSize = 12.sp, color = TextMuted)
                    allFolders.forEach { folder ->
                        val excluded = folder in settings.excludedFolders
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onToggleExcludedFolder(folder) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = excluded, onCheckedChange = { onToggleExcludedFolder(folder) })
                            Text(folder, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExcludedDialog = false }) { Text("Done") } }
        )
    }

    if (showTrashDialog) {
        AlertDialog(
            onDismissRequest = { showTrashDialog = false },
            title = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Trash (${trashFiles.size})")
                    if (trashFiles.isNotEmpty()) TextButton(onClick = onEmptyTrash) { Text("Empty", color = Color(0xFFF87171)) }
                }
            },
            text = {
                if (trashFiles.isEmpty()) {
                    Text("Trash is empty.", color = TextMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(trashFiles, key = { it.absolutePath }) { file ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(file.name.replace(Regex("^\\d+_"), ""), modifier = Modifier.weight(1f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { onRestoreTrash(file) }) { Text("Restore", fontSize = 11.sp, color = AccentPink) }
                                IconButton(onClick = { onDeleteTrashPermanent(file) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.DeleteForever, null, tint = Color(0xFFF87171), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTrashDialog = false }) { Text("Done") } }
        )
    }

    if (showAudioFocusDialog) {
        AlertDialog(
            onDismissRequest = { showAudioFocusDialog = false },
            title = { Text("When another app plays audio") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioFocusBehavior.entries.forEach { b ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                onUpdateSettings { it.copy(audioFocusBehavior = b) }
                                showAudioFocusDialog = false
                            }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.label, fontWeight = FontWeight.SemiBold)
                                Text(b.subtitle, fontSize = 11.sp, color = TextMuted)
                            }
                            if (settings.audioFocusBehavior == b) Icon(Icons.Default.Check, null, tint = AccentPink)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioFocusDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = AccentPink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, fontSize = 12.sp, color = TextMuted, lineHeight = 16.sp)
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(start = 56.dp))
    }
}

@Composable
private fun SettingsSwitchListRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = AccentPink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                Text(subtitle, fontSize = 12.sp, color = TextMuted, lineHeight = 16.sp)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(start = 56.dp))
    }
}

// ---------------- SORT TABS & HIDE TABS MODAL (SCREENSHOT 4!) ----------------
@Composable
private fun SortTabsDialog(
    currentOrder: List<String>,
    currentHidden: Set<String>,
    onDismiss: () -> Unit,
    onApply: (List<String>, Set<String>) -> Unit
) {
    val order = remember { mutableStateListOf<String>().apply { addAll(currentOrder) } }
    val hidden = remember { mutableStateListOf<String>().apply { addAll(currentHidden) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1F1D3A),
        title = {
            Column {
                Text("Sort tabs and hide tabs", fontWeight = FontWeight.Bold, color = Color.White)
                Text("Uncheck to hide · Use arrows to reorder", fontSize = 12.sp, color = TextMuted)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                order.forEachIndexed { idx, id ->
                    val tab = LibrarySubTab.fromId(id) ?: return@forEachIndexed
                    val isVisible = id !in hidden
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isVisible,
                            onCheckedChange = { checked ->
                                if (checked) hidden.remove(id) else if (order.size - hidden.size > 1) hidden.add(id)
                            }
                        )
                        Text(tab.label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        if (idx > 0) {
                            IconButton(onClick = {
                                val item = order.removeAt(idx)
                                order.add(idx - 1, item)
                            }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.KeyboardArrowUp, null, tint = Color.White)
                            }
                        }
                        if (idx < order.lastIndex) {
                            IconButton(onClick = {
                                val item = order.removeAt(idx)
                                order.add(idx + 1, item)
                            }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.KeyboardArrowDown, null, tint = Color.White)
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL", color = Color.White) } },
        confirmButton = {
            TextButton(onClick = { onApply(order.toList(), hidden.toSet()) }) {
                Text("APPLY", color = AccentPink, fontWeight = FontWeight.Bold)
            }
        }
    )
}

// ---------------- DOWNLOAD TAB (PREMIUM DROPDOWNS + CLEAN UPDATE ICON!) ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadScreen(
    jobs: List<DownloadJob>,
    settings: AppSettings,
    initialUrl: String,
    onConsumeUrl: () -> Unit,
    onStartDownload: (String, DownloadMode, AudioFormatOption, VideoQualityOption, Boolean) -> Unit,
    onRetry: (DownloadJob) -> Unit,
    onCancel: (String) -> Unit,
    onClearHistory: () -> Unit,
    onUpdateEngine: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var url by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(DownloadMode.AUDIO) }
    var audioFormat by remember { mutableStateOf(AudioFormatOption.MP3) }
    var videoQuality by remember { mutableStateOf(VideoQualityOption.Q1080) }
    var includePlaylist by remember { mutableStateOf(true) }
    var expandedErrorJob by remember { mutableStateOf<DownloadJob?>(null) }

    var modeExpanded by remember { mutableStateOf(false) }
    var formatExpanded by remember { mutableStateOf(false) }
    var qualityExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            url = initialUrl.trim()
            onConsumeUrl()
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark.copy(alpha = 0.92f)), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Download Video, Audio or Playlist", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = onUpdateEngine) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = "Update yt-dlp", tint = AccentPink)
                        }
                    }

                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Paste YouTube or YouTube Music link…") },
                        leadingIcon = { Icon(Icons.Default.Link, null, tint = AccentPink) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (url.isNotEmpty()) {
                                    IconButton(onClick = { url = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear link", tint = TextMuted)
                                    }
                                } else {
                                    IconButton(onClick = {
                                        clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { url = it }
                                    }) {
                                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste link", tint = AccentPurple)
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    // Premium Dropdown: Audio vs Video
                    ExposedDropdownMenuBox(expanded = modeExpanded, onExpandedChange = { modeExpanded = it }) {
                        OutlinedTextField(
                            value = mode.label,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Download Type") },
                            leadingIcon = { Icon(if (mode == DownloadMode.AUDIO) Icons.Default.Audiotrack else Icons.Default.Videocam, null, tint = AccentPink) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modeExpanded) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = modeExpanded, onDismissRequest = { modeExpanded = false }) {
                            DownloadMode.entries.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m.label) },
                                    leadingIcon = { Icon(if (m == DownloadMode.AUDIO) Icons.Default.Audiotrack else Icons.Default.Videocam, null) },
                                    onClick = { mode = m; modeExpanded = false }
                                )
                            }
                        }
                    }

                    // Premium Dropdown: Format (Audio) or Quality (Video)
                    if (mode == DownloadMode.AUDIO) {
                        ExposedDropdownMenuBox(expanded = formatExpanded, onExpandedChange = { formatExpanded = it }) {
                            OutlinedTextField(
                                value = audioFormat.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Audio Format") },
                                leadingIcon = { Icon(Icons.Default.HighQuality, null, tint = AccentPurple) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = formatExpanded) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = formatExpanded, onDismissRequest = { formatExpanded = false }) {
                                AudioFormatOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.label) },
                                        onClick = { audioFormat = opt; formatExpanded = false }
                                    )
                                }
                            }
                        }
                    } else {
                        ExposedDropdownMenuBox(expanded = qualityExpanded, onExpandedChange = { qualityExpanded = it }) {
                            OutlinedTextField(
                                value = videoQuality.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Video Quality (MP4)") },
                                leadingIcon = { Icon(Icons.Default.HighQuality, null, tint = AccentPurple) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = qualityExpanded) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = qualityExpanded, onDismissRequest = { qualityExpanded = false }) {
                                VideoQualityOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.label) },
                                        onClick = { videoQuality = opt; qualityExpanded = false }
                                    )
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Download full playlist", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (settings.fastAndroidClient) "Fast Android/TV mode ON" else "Standard mode", fontSize = 11.sp, color = TextMuted)
                        }
                        Switch(checked = includePlaylist, onCheckedChange = { includePlaylist = it })
                    }

                    Button(
                        onClick = { onStartDownload(url, mode, audioFormat, videoQuality, includePlaylist) },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentPink)
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download Now", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (jobs.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Download History (${jobs.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    TextButton(onClick = onClearHistory) { Text("Clear", color = Color(0xFFF87171)) }
                }
            }
            items(jobs, key = { it.id }) { job ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark.copy(alpha = 0.92f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = if (job.status == "error") Modifier.clickable { expandedErrorJob = job } else Modifier
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(job.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                job.status.uppercase(),
                                fontSize = 11.sp,
                                color = when (job.status) {
                                    "completed" -> Color(0xFF86EFAC)
                                    "error" -> Color(0xFFFCA5A5)
                                    else -> AccentPurple
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(job.url, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(
                            progress = { (job.progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = if (job.status == "error") Color(0xFFEF4444) else AccentPink
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${formatDate(job.createdAt)} · ${job.error ?: job.detail}", fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (job.status == "error") TextButton(onClick = { onRetry(job) }) { Text("Retry", color = AccentPink) }
                            if (job.status == "downloading") TextButton(onClick = { onCancel(job.id) }) { Text("Cancel", color = Color(0xFFF87171)) }
                        }
                    }
                }
            }
        }
    }

    expandedErrorJob?.let { job ->
        AlertDialog(
            onDismissRequest = { expandedErrorJob = null },
            title = { Text("Download Error Details") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("URL:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AccentPink)
                    Text(job.url, fontSize = 12.sp, color = TextPrimary)
                    Text("Error:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFFF87171))
                    Text(job.error ?: job.detail, fontSize = 12.sp, color = TextMuted)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString("${job.url}\n\n${job.error ?: job.detail}"))
                    expandedErrorJob = null
                }) { Text("Copy") }
            },
            confirmButton = { TextButton(onClick = { expandedErrorJob = null }) { Text("Close") } }
        )
    }
}

// ---------------- HOME TAB ----------------
@Composable
private fun HomeScreen(
    tracks: List<LocalTrack>,
    playlists: List<UserPlaylist>,
    likedPaths: Set<String>,
    recentPaths: List<String>,
    playCounts: Map<String, Int>,
    dailyPicks: List<com.pulseplay.studio.assistant.DailyPick>,
    onPlay: (LocalTrack, List<LocalTrack>) -> Unit,
    onOpenLibraryPlaylists: () -> Unit,
    onOpenAllMusic: () -> Unit,
    onOpenDownload: () -> Unit
) {
    val audioTracks = remember(tracks) { tracks.filter { !it.isVideo } }
    val lastPlayed = remember(audioTracks, recentPaths) { recentPaths.mapNotNull { path -> audioTracks.find { it.path == path } }.take(10) }
    val mostListened = remember(audioTracks, playCounts) {
        audioTracks.filter { (playCounts[it.path] ?: 0) > 0 }.sortedByDescending { playCounts[it.path] ?: 0 }.take(6)
    }
    val likedTracks = remember(audioTracks, likedPaths) { audioTracks.filter { it.path in likedPaths } }

    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { if (likedTracks.isNotEmpty()) onPlay(likedTracks.first(), likedTracks) }, label = { Text("Liked (${likedTracks.size})") }, leadingIcon = { Icon(Icons.Default.Favorite, null, tint = AccentPink, modifier = Modifier.size(16.dp)) })
                AssistChip(onClick = { if (audioTracks.isNotEmpty()) onPlay(audioTracks.random(), audioTracks.shuffled()) }, label = { Text("Shuffle All") }, leadingIcon = { Icon(Icons.Default.Shuffle, null, tint = AccentPurple, modifier = Modifier.size(16.dp)) })
                AssistChip(onClick = onOpenAllMusic, label = { Text("All Music (${audioTracks.size})") }, leadingIcon = { Icon(Icons.Default.LibraryMusic, null, modifier = Modifier.size(16.dp)) })
                AssistChip(onClick = onOpenDownload, label = { Text("Download") }, leadingIcon = { Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp)) })
            }
        }
        if (audioTracks.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark.copy(alpha = 0.9f)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.MusicNote, null, tint = AccentPink, modifier = Modifier.size(44.dp))
                        Text("Welcome to PulsePlay Studio", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Download songs or playlists from YouTube, and your Home feed will show Last Played, Most Listened, and Playlists.", color = TextMuted, fontSize = 13.sp)
                        Button(onClick = onOpenDownload, colors = ButtonDefaults.buttonColors(containerColor = AccentPink)) { Text("Go to Download") }
                    }
                }
            }
        }
        // Daily Recommendations moved onto Home page!
        if (dailyPicks.isNotEmpty()) {
            item {
                SectionHeader("Daily Picks for You", null, {})
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(dailyPicks, key = { "dp_${it.track.path}" }) { pick ->
                        Column(
                            modifier = Modifier.width(142.dp).clickable { onPlay(pick.track, dailyPicks.map { it.track }) }
                        ) {
                            CoverArtBox(thumbnailPath = pick.track.thumbnailPath, seed = pick.track.title + pick.reason, size = 142.dp, cornerRadius = 14.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(pick.track.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pick.reason, fontSize = 10.sp, color = AccentPink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (lastPlayed.isNotEmpty()) {
            item {
                SectionHeader("Last Played", "See all", onOpenAllMusic)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(lastPlayed, key = { "lp_${it.path}" }) { t ->
                        Column(modifier = Modifier.width(132.dp).clickable { onPlay(t, lastPlayed) }) {
                            CoverArtBox(thumbnailPath = t.thumbnailPath, seed = t.title + t.artist, size = 132.dp, cornerRadius = 14.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(t.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (mostListened.isNotEmpty()) {
            item { SectionHeader("Most Listened", null, {}) }
            itemsIndexed(mostListened, key = { _, t -> "ml_${t.path}" }) { idx, t ->
                val count = playCounts[t.path] ?: 0
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SurfaceDark.copy(alpha = 0.9f)).clickable { onPlay(t, mostListened) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${idx + 1}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = AccentPink, modifier = Modifier.width(24.dp))
                    CoverArtBox(thumbnailPath = t.thumbnailPath, seed = t.title, size = 46.dp, cornerRadius = 10.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${t.artist} · $count play${if (count == 1) "" else "s"}", fontSize = 11.sp, color = TextMuted, maxLines = 1)
                    }
                    Icon(Icons.Default.PlayArrow, null, tint = TextPrimary)
                }
            }
        }
        if (playlists.isNotEmpty() || likedTracks.isNotEmpty()) {
            item {
                SectionHeader("Your Playlists", "Manage", onOpenLibraryPlaylists)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Column(modifier = Modifier.width(132.dp).clickable { if (likedTracks.isNotEmpty()) onPlay(likedTracks.first(), likedTracks) }) {
                            Box(modifier = Modifier.size(132.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(AccentPink, AccentPurple))), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(44.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Liked Songs", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${likedTracks.size} songs", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                    items(playlists, key = { "hp_${it.id}" }) { pl ->
                        val firstCover = pl.trackPaths.firstNotNullOfOrNull { p -> tracks.find { it.path == p }?.thumbnailPath }
                        Column(modifier = Modifier.width(132.dp).clickable {
                            val list = pl.trackPaths.mapNotNull { p -> tracks.find { it.path == p } }
                            if (list.isNotEmpty()) onPlay(list.first(), list) else onOpenLibraryPlaylists()
                        }) {
                            CoverArtBox(thumbnailPath = firstCover, seed = pl.name, size = 132.dp, cornerRadius = 14.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(pl.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.trackPaths.size} songs", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                }
            }
        }
        if (audioTracks.isNotEmpty()) {
            item {
                SectionHeader("Recently Added", "All Music", onOpenAllMusic)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(audioTracks.take(10), key = { "ra_${it.path}" }) { t ->
                        Column(modifier = Modifier.width(132.dp).clickable { onPlay(t, audioTracks) }) {
                            CoverArtBox(thumbnailPath = t.thumbnailPath, seed = t.title, size = 132.dp, cornerRadius = 14.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(t.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, actionLabel: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextPrimary)
        if (actionLabel != null) Text(actionLabel, color = AccentPink, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.clickable { onAction() })
    }
}

// ---------------- LIBRARY (SORTABLE & HIDEABLE SUB-MENUS) ----------------
@Composable
private fun LibraryScreen(
    visibleTabs: List<LibrarySubTab>,
    selectedSubTab: LibrarySubTab,
    onSelectSubTab: (LibrarySubTab) -> Unit,
    tracks: List<LocalTrack>,
    playlists: List<UserPlaylist>,
    likedPaths: Set<String>,
    currentTrack: LocalTrack?,
    onPlay: (LocalTrack, List<LocalTrack>) -> Unit,
    onPlayNext: (LocalTrack) -> Unit,
    onAddToQueue: (LocalTrack) -> Unit,
    onToggleLike: (LocalTrack) -> Unit,
    onAddToPlaylist: (LocalTrack) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onAddTracksToPlaylist: (String, List<String>) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onDelete: (LocalTrack) -> Unit,
    onImportFile: () -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var selectedArtist by remember { mutableStateOf<String?>(null) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = selectedAlbum != null || selectedArtist != null || selectedGenre != null) {
        selectedAlbum = null
        selectedArtist = null
        selectedGenre = null
    }

    val audioTracks = remember(tracks, query) {
        tracks.filter { !it.isVideo }.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true) }
    }
    // All Music shows PulsePlay's own downloads/imports (device files live inside the Local folder card!)
    val appMusicTracks = remember(audioTracks) {
        audioTracks.filter { !it.isDeviceFile }
    }
    val deviceAudioTracks = remember(audioTracks) {
        audioTracks.filter { it.isDeviceFile }
    }
    val recentlyAddedTracks = remember(tracks, query) {
        tracks.filter { !it.isVideo }
            .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true) }
            .sortedByDescending { it.addedAt }
    }
    val allFiltered = remember(tracks, query) {
        tracks.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            visibleTabs.forEach { tab ->
                FilterChip(
                    selected = selectedSubTab == tab,
                    onClick = { selectedAlbum = null; selectedArtist = null; onSelectSubTab(tab) },
                    label = { Text(tab.label) }
                )
            }
        }
        if (selectedSubTab != LibrarySubTab.PLAYLISTS) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                placeholder = { Text("Search music, albums, artists…") },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
        }
        when (selectedSubTab) {
            LibrarySubTab.ALL_MUSIC -> {
                if (appMusicTracks.isEmpty() && deviceAudioTracks.isEmpty()) {
                    EmptyLibraryCard(onImportFile)
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(bottom = 20.dp)
                    ) {
                        // Local folder card holds detected phone music cleanly instead of flooding All Music!
                        if (deviceAudioTracks.isNotEmpty()) {
                            item(key = "local_folder_card") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Brush.linearGradient(listOf(AccentPurple.copy(alpha = 0.35f), SurfaceDark)))
                                        .clickable { onSelectSubTab(LibrarySubTab.LOCAL) }
                                        .padding(9.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                                            .background(Brush.linearGradient(listOf(AccentPurple, AccentPink))),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Folder, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("Local", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                                    Text("${deviceAudioTracks.size} phone song${if (deviceAudioTracks.size == 1) "" else "s"}", fontSize = 11.sp, color = TextMuted, maxLines = 1)
                                }
                            }
                        }
                        gridItems(appMusicTracks, key = { it.id }) { track ->
                            AlbumCoverCard(track, currentTrack?.path == track.path, track.path in likedPaths, { onPlay(track, appMusicTracks) }, { onPlayNext(track) }, { onAddToQueue(track) }, { onToggleLike(track) }, { onAddToPlaylist(track) }, { onDelete(track) })
                        }
                    }
                }
            }
            LibrarySubTab.RECENTLY_ADDED -> if (recentlyAddedTracks.isEmpty()) EmptyLibraryCard(onImportFile) else LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                gridItems(recentlyAddedTracks, key = { "ra_${it.id}" }) { track ->
                    AlbumCoverCard(track, currentTrack?.path == track.path, track.path in likedPaths, { onPlay(track, recentlyAddedTracks) }, { onPlayNext(track) }, { onAddToQueue(track) }, { onToggleLike(track) }, { onAddToPlaylist(track) }, { onDelete(track) })
                }
            }
            LibrarySubTab.GENRES -> {
                val grouped = remember(audioTracks) { com.pulseplay.studio.assistant.MusicAssistant.groupByGenre(audioTracks) }
                if (selectedGenre != null) {
                    val genreTracks = grouped[selectedGenre] ?: emptyList()
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedGenre = null }) { Icon(Icons.Default.ArrowBack, null) }
                            Text(selectedGenre!!, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { if (genreTracks.isNotEmpty()) onPlay(genreTracks.first(), genreTracks) }) { Text("Play All") }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(genreTracks, key = { it.id }) { t -> LocalFileRow(t, { onPlay(t, genreTracks) }, { onPlayNext(t) }, { onAddToQueue(t) }, { shareTrackFile(context, t) }, { onDelete(t) }) }
                        }
                    }
                } else if (grouped.isEmpty()) EmptyLibraryCard(onImportFile) else LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    gridItems(grouped.entries.sortedByDescending { it.value.size }, key = { it.key }) { (genre, list) ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(paletteFor(genre)))
                                .clickable { selectedGenre = genre }
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Category, null, tint = Color.White, modifier = Modifier.size(26.dp))
                            Text(genre, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Color.White, maxLines = 1)
                            Text("${list.size} song${if (list.size == 1) "" else "s"}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                }
            }
            LibrarySubTab.ALBUMS -> {
                val grouped = remember(audioTracks) { audioTracks.groupBy { it.albumName } }
                if (selectedAlbum != null) {
                    val albumTracks = grouped[selectedAlbum] ?: emptyList()
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedAlbum = null }) { Icon(Icons.Default.ArrowBack, null) }
                            Text(selectedAlbum!!, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { if (albumTracks.isNotEmpty()) onPlay(albumTracks.first(), albumTracks) }) { Text("Play All") }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(albumTracks, key = { it.id }) { t -> LocalFileRow(t, { onPlay(t, albumTracks) }, { onPlayNext(t) }, { onAddToQueue(t) }, { shareTrackFile(context, t) }, { onDelete(t) }) }
                        }
                    }
                } else if (grouped.isEmpty()) EmptyLibraryCard(onImportFile) else LazyVerticalGrid(
                    columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    gridItems(grouped.entries.toList(), key = { it.key }) { (album, list) ->
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceDark.copy(alpha = 0.9f)).clickable { selectedAlbum = album }.padding(10.dp)) {
                            CoverArtBox(thumbnailPath = list.firstOrNull()?.thumbnailPath, seed = album, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                            Spacer(Modifier.height(8.dp))
                            Text(album, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${list.size} track${if (list.size == 1) "" else "s"}", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                }
            }
            LibrarySubTab.ARTISTS -> {
                val grouped = remember(audioTracks) { audioTracks.groupBy { it.artist } }
                if (selectedArtist != null) {
                    val artistTracks = grouped[selectedArtist] ?: emptyList()
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedArtist = null }) { Icon(Icons.Default.ArrowBack, null) }
                            Text(selectedArtist!!, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { if (artistTracks.isNotEmpty()) onPlay(artistTracks.first(), artistTracks) }) { Text("Play All") }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(artistTracks, key = { it.id }) { t -> LocalFileRow(t, { onPlay(t, artistTracks) }, { onPlayNext(t) }, { onAddToQueue(t) }, { shareTrackFile(context, t) }, { onDelete(t) }) }
                        }
                    }
                } else if (grouped.isEmpty()) EmptyLibraryCard(onImportFile) else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(grouped.entries.toList(), key = { it.key }) { (artist, list) ->
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SurfaceDark.copy(alpha = 0.9f)).clickable { selectedArtist = artist }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CoverArtBox(thumbnailPath = list.firstOrNull()?.thumbnailPath, seed = artist, size = 50.dp, cornerRadius = 25.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(artist, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${list.size} song${if (list.size == 1) "" else "s"}", fontSize = 12.sp, color = TextMuted)
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                        }
                    }
                }
            }
            LibrarySubTab.PLAYLISTS -> PlaylistsContent(playlists, tracks, likedPaths, onCreatePlaylist, onAddTracksToPlaylist, onDeletePlaylist, { list -> if (list.isNotEmpty()) onPlay(list.first(), list) }, onPlay, onAddToQueue, onRemoveFromPlaylist)
            LibrarySubTab.LOCAL -> {
                val localAudios = allFiltered.filter { !it.isVideo }
                val localVideos = allFiltered.filter { it.isVideo }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Downloaded Files on Device", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            TextButton(onClick = onImportFile) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)); Text("Import") }
                        }
                    }
                    if (localAudios.isEmpty() && localVideos.isEmpty()) item { EmptyLibraryCard(onImportFile) }
                    if (localAudios.isNotEmpty()) {
                        item { Text("Audio Files (${localAudios.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                        items(localAudios, key = { "a_${it.id}" }) { t -> LocalFileRow(t, { onPlay(t, localAudios) }, { onPlayNext(t) }, { onAddToQueue(t) }, { shareTrackFile(context, t) }, { onDelete(t) }) }
                    }
                    if (localVideos.isNotEmpty()) {
                        item { Text("Video Files (${localVideos.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
                        items(localVideos, key = { "v_${it.id}" }) { t -> LocalFileRow(t, { onPlay(t, listOf(t)) }, { onPlayNext(t) }, { onAddToQueue(t) }, { shareTrackFile(context, t) }, { onDelete(t) }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryCard(onImportFile: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Album, null, tint = TextMuted, modifier = Modifier.size(48.dp))
            Text("No songs yet — download music or import local files!", color = TextMuted, fontSize = 13.sp)
            OutlinedButton(onClick = onImportFile) { Icon(Icons.Default.FileUpload, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Import from Phone") }
        }
    }
}

@Composable
private fun AlbumCoverCard(track: LocalTrack, isCurrent: Boolean, isLiked: Boolean, onPlay: () -> Unit, onPlayNext: () -> Unit, onAddToQueue: () -> Unit, onToggleLike: () -> Unit, onAddToPlaylist: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (isCurrent) AccentPink.copy(alpha = 0.2f) else SurfaceDark.copy(alpha = 0.9f)).clickable { onPlay() }.padding(9.dp)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverArtBox(thumbnailPath = track.thumbnailPath, seed = track.title + track.artist, isVideo = track.isVideo, cornerRadius = 12.dp, modifier = Modifier.fillMaxSize())
            Box(modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp).size(30.dp).clip(CircleShape).background(if (isCurrent) AccentPink else Color.Black.copy(alpha = 0.65f)), contentAlignment = Alignment.Center) {
                Icon(if (isCurrent) Icons.Default.GraphicEq else Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            if (isLiked) Icon(Icons.Default.Favorite, null, tint = AccentPink, modifier = Modifier.align(Alignment.TopStart).padding(7.dp).size(18.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.MoreVert, "Options", tint = TextMuted, modifier = Modifier.size(18.dp)) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Play Next") }, onClick = { menuOpen = false; onPlayNext() }, leadingIcon = { Icon(Icons.Default.PlaylistPlay, null) })
                    DropdownMenuItem(text = { Text("Add to Queue") }, onClick = { menuOpen = false; onAddToQueue() }, leadingIcon = { Icon(Icons.Default.AddToQueue, null) })
                    DropdownMenuItem(text = { Text(if (isLiked) "Unlike" else "Like Song") }, onClick = { menuOpen = false; onToggleLike() }, leadingIcon = { Icon(if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) })
                    DropdownMenuItem(text = { Text("Add to Playlist") }, onClick = { menuOpen = false; onAddToPlaylist() }, leadingIcon = { Icon(Icons.Default.PlaylistAdd, null) })
                    DropdownMenuItem(text = { Text("Move to Trash", color = Color(0xFFF87171)) }, onClick = { menuOpen = false; onDelete() }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = Color(0xFFF87171)) })
                }
            }
        }
    }
}

@Composable
private fun LocalFileRow(track: LocalTrack, onPlay: () -> Unit, onPlayNext: () -> Unit, onAddToQueue: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SurfaceDark.copy(alpha = 0.9f)).clickable { onPlay() }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CoverArtBox(thumbnailPath = track.thumbnailPath, seed = track.title, isVideo = track.isVideo, size = 48.dp, cornerRadius = 10.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.folderLabel} · ${track.format} · ${formatSize(track.sizeBytes)}", fontSize = 11.sp, color = TextMuted, maxLines = 1)
        }
        if (!track.isVideo) {
            IconButton(onClick = onPlayNext, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.PlaylistPlay, "Play Next", tint = TextMuted, modifier = Modifier.size(20.dp)) }
            IconButton(onClick = onAddToQueue, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.AddToQueue, "Queue", tint = TextMuted, modifier = Modifier.size(18.dp)) }
        }
        IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Share, "Share", tint = AccentPurple, modifier = Modifier.size(18.dp)) }
        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Delete, "Trash", tint = Color(0xFFF87171), modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun PlaylistsContent(
    playlists: List<UserPlaylist>,
    tracks: List<LocalTrack>,
    likedPaths: Set<String>,
    onCreatePlaylist: (String) -> Unit,
    onAddTracksToPlaylist: (String, List<String>) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlayQueue: (List<LocalTrack>) -> Unit,
    onPlayTrack: (LocalTrack, List<LocalTrack>) -> Unit,
    onAddToQueue: (LocalTrack) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var showBatchAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    val likedTracks = remember(tracks, likedPaths) { tracks.filter { it.path in likedPaths } }
    val selectedPlaylist = playlists.find { it.id == selectedPlaylistId }

    BackHandler(enabled = selectedPlaylist != null) {
        selectedPlaylistId = null
    }

    selectedPlaylist?.let { pl ->
        val plTracks = pl.trackPaths.mapNotNull { path -> tracks.find { it.path == path } }
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selectedPlaylistId = null }) { Icon(Icons.Default.ArrowBack, "Back") }
                Text(pl.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onPlayQueue(plTracks) }) { Icon(Icons.Default.PlayArrow, "Play all") }
                IconButton(onClick = { onDeletePlaylist(pl.id); selectedPlaylistId = null }) { Icon(Icons.Default.Delete, "Delete", tint = Color(0xFFF87171)) }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { showBatchAdd = true },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPink),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlaylistAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add songs", fontWeight = FontWeight.Bold)
                }
                if (plTracks.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { onPlayQueue(plTracks.shuffled()) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Shuffle, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Shuffle")
                    }
                }
            }
            if (plTracks.isEmpty()) Text("No songs yet. Tap \"Add songs\" above to batch-add songs to this playlist!", color = TextMuted, fontSize = 13.sp)
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(plTracks, key = { it.path }) { t ->
                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SurfaceDark.copy(alpha = 0.9f)).clickable { onPlayTrack(t, plTracks) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CoverArtBox(thumbnailPath = t.thumbnailPath, seed = t.title, size = 44.dp, cornerRadius = 9.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) { Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(t.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1) }
                        IconButton(onClick = { onAddToQueue(t) }) { Icon(Icons.Default.AddToQueue, "Queue", tint = TextMuted) }
                        IconButton(onClick = { onRemoveFromPlaylist(pl.id, t.path) }) { Icon(Icons.Default.Close, "Remove", tint = TextMuted) }
                    }
                }
            }
        }

        if (showBatchAdd) {
            BatchAddSongsDialog(
                playlistName = pl.name,
                allAudioTracks = tracks.filter { !it.isVideo },
                existingPaths = pl.trackPaths.toSet(),
                onDismiss = { showBatchAdd = false },
                onAddSelected = { paths ->
                    onAddTracksToPlaylist(pl.id, paths)
                    showBatchAdd = false
                }
            )
        }
        return
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Your Playlists", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Button(onClick = { showCreate = true }, colors = ButtonDefaults.buttonColors(containerColor = AccentPink)) { Text("+ New") }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark.copy(alpha = 0.9f)), modifier = Modifier.fillMaxWidth().clickable { onPlayQueue(likedTracks) }, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(AccentPink, AccentPurple))), contentAlignment = Alignment.Center) { Icon(Icons.Default.Favorite, null, tint = Color.White) }
                    Spacer(Modifier.width(14.dp))
                    Column { Text("Liked Songs", fontWeight = FontWeight.Bold, fontSize = 15.sp); Text("${likedTracks.size} songs", fontSize = 12.sp, color = TextMuted) }
                }
            }
        }
        items(playlists, key = { it.id }) { pl ->
            val firstCover = pl.trackPaths.firstNotNullOfOrNull { p -> tracks.find { it.path == p }?.thumbnailPath }
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark.copy(alpha = 0.9f)), modifier = Modifier.fillMaxWidth().clickable { selectedPlaylistId = pl.id }, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverArtBox(thumbnailPath = firstCover, seed = pl.name, size = 52.dp, cornerRadius = 12.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { Text(pl.name, fontWeight = FontWeight.Bold, fontSize = 15.sp); Text("${pl.trackPaths.size} songs", fontSize = 12.sp, color = TextMuted) }
                    Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New Playlist") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, placeholder = { Text("e.g. Nightcore Gym Mix") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { onCreatePlaylist(newName); newName = ""; showCreate = false }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun BatchAddSongsDialog(
    playlistName: String,
    allAudioTracks: List<LocalTrack>,
    existingPaths: Set<String>,
    onDismiss: () -> Unit,
    onAddSelected: (List<String>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }
    val available = remember(allAudioTracks, existingPaths, search) {
        allAudioTracks.filter { it.path !in existingPaths }.filter {
            search.isBlank() || it.title.contains(search, ignoreCase = true) || it.artist.contains(search, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add songs to \"$playlistName\"", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search songs…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${selected.size} selected", fontSize = 12.sp, color = AccentPink, fontWeight = FontWeight.Bold)
                    Row {
                        TextButton(onClick = {
                            selected.clear()
                            selected.addAll(available.map { it.path })
                        }) { Text("Select All", fontSize = 12.sp) }
                        TextButton(onClick = { selected.clear() }) { Text("Clear", fontSize = 12.sp, color = TextMuted) }
                    }
                }
                if (available.isEmpty()) {
                    Text("No more songs available to add.", fontSize = 13.sp, color = TextMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(available, key = { it.path }) { t ->
                            val isChecked = t.path in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isChecked) AccentPink.copy(alpha = 0.16f) else SurfaceVariantDark)
                                    .clickable {
                                        if (isChecked) selected.remove(t.path) else selected.add(t.path)
                                    }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked && t.path !in selected) selected.add(t.path)
                                        else if (!checked) selected.remove(t.path)
                                    }
                                )
                                CoverArtBox(thumbnailPath = t.thumbnailPath, seed = t.title, size = 34.dp, cornerRadius = 7.dp)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(t.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            Button(
                enabled = selected.isNotEmpty(),
                onClick = { onAddSelected(selected.toList()) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentPink)
            ) {
                Text("Add (${selected.size})")
            }
        }
    )
}

@Composable
private fun MiniPlayerBar(track: LocalTrack, isPlaying: Boolean, isLiked: Boolean, onOpen: () -> Unit, onTogglePlay: () -> Unit, onNext: () -> Unit, onToggleLike: () -> Unit) {
    Surface(color = Color(0xEC191926), modifier = Modifier.fillMaxWidth().clickable { onOpen() }) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverArtBox(thumbnailPath = track.thumbnailPath, seed = track.title, size = 42.dp, cornerRadius = 9.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary)
                Text(track.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1)
            }
            IconButton(onClick = onToggleLike, modifier = Modifier.size(34.dp)) { Icon(if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isLiked) AccentPink else TextPrimary, modifier = Modifier.size(20.dp)) }
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(36.dp)) { Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = TextPrimary) }
            IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.SkipNext, null, tint = TextPrimary) }
        }
    }
}

// ---------------- FULL SCREEN PLAYER (SCREENSHOT 1 PILL ACTIONS + MIX + SLIDING UP NEXT / LYRICS!) ----------------
@Composable
private fun FullPlayerScreen(
    vm: MainViewModel,
    track: LocalTrack,
    isLiked: Boolean,
    onClose: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val pos by vm.positionMs.collectAsState()
    val dur by vm.durationMs.collectAsState()
    val speedMode by vm.speedMode.collectAsState()
    val customRate by vm.customRate.collectAsState()
    val customPitch by vm.customPitch.collectAsState()
    val shuffle by vm.shuffleEnabled.collectAsState()
    val repeat by vm.repeatMode.collectAsState()
    val queue by vm.queue.collectAsState()
    val lyrics by vm.currentLyrics.collectAsState()
    val fetchingLyrics by vm.fetchingLyrics.collectAsState()

    var showMixDialog by remember { mutableStateOf(false) }
    var activeDrawerTab by remember { mutableStateOf<Int?>(null) }
    var editingLyrics by remember { mutableStateOf(false) }
    var lyricsDraft by remember { mutableStateOf("") }
    var videoMode by remember { mutableStateOf(track.isVideo) }
    var showVideoCaptions by remember { mutableStateOf(true) }

    // If the track IS a standalone video file, treat itself as the video — so Song | Video switcher ALWAYS works!
    val matchingVideo = remember(track.path) { if (track.isVideo) track else vm.findMatchingVideo(track) }
    val videoPlayer = remember(matchingVideo?.path, videoMode) {
        if (videoMode && matchingVideo != null) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(File(matchingVideo.path))))
                prepare()
                seekTo(pos.coerceAtLeast(0L))
                playWhenReady = true
            }
        } else null
    }
    DisposableEffect(videoPlayer) {
        onDispose { videoPlayer?.release() }
    }
    LaunchedEffect(track.path) {
        videoMode = track.isVideo
    }

    // Pick a readable caption line based on playback progress when lyrics exist
    val captionLine = remember(lyrics, pos, dur) {
        val lines = lyrics.lines().map { it.trim().replace(Regex("^\\[\\d+:\\d+([.:]\\d+)?]\\s*"), "") }.filter { it.isNotBlank() }
        if (lines.isEmpty() || dur <= 0L) ""
        else {
            val idx = ((pos.toFloat() / dur.toFloat()) * lines.size).toInt().coerceIn(0, lines.lastIndex)
            lines[idx]
        }
    }

    // Layered Android Back Button handler:
    // Closes Lyrics/Mix dialog -> collapses UP NEXT/LYRICS drawer -> exits Video mode -> minimizes Player!
    BackHandler {
        when {
            editingLyrics -> editingLyrics = false
            showMixDialog -> showMixDialog = false
            activeDrawerTab != null -> activeDrawerTab = null
            videoMode -> videoMode = false
            else -> onClose()
        }
    }

    Surface(color = BgDark, contentColor = TextPrimary, modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            AppBackgroundLayer(imagePath = settings.backgroundImagePath, dim = 0.72f)
            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(AccentPurple.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.5f)))))

            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close", tint = TextPrimary, modifier = Modifier.size(30.dp)) }

                    // YouTube Music–style Song | Video switcher when a matching local video is detected!
                    if (matchingVideo != null) {
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(Color.White.copy(alpha = 0.12f)).padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (!videoMode) AccentPink else Color.Transparent)
                                    .clickable { videoMode = false }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) { Text("Song", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (videoMode) AccentPink else Color.Transparent)
                                    .clickable {
                                        if (isPlaying) vm.togglePlayPause() // Pause audio track while inline video plays audio
                                        videoMode = true
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) { Text("Video", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                    } else {
                        Text("NOW PLAYING", fontSize = 12.sp, letterSpacing = 1.5.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    }

                    TextButton(onClick = { showMixDialog = true }) {
                        Icon(Icons.Default.Tune, null, tint = AccentPink, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("MIX", color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                }

                // Cover Art OR Inline Video Player with Live Lyrics Captions!
                if (videoMode && videoPlayer != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = videoPlayer
                                    useController = true
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (showVideoCaptions && captionLine.isNotBlank()) {
                            Text(
                                text = captionLine,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 44.dp, start = 12.dp, end = 12.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                } else {
                    CoverArtBox(
                        thumbnailPath = track.thumbnailPath,
                        seed = track.title + track.artist,
                        isVideo = track.isVideo,
                        size = 290.dp,
                        cornerRadius = 24.dp,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(track.title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, fontSize = 14.sp, color = TextMuted, maxLines = 1)
                        }
                        IconButton(onClick = { vm.toggleLike(track) }) {
                            Icon(if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isLiked) AccentPink else Color.White, modifier = Modifier.size(28.dp))
                        }
                    }

                    // Pill Action Row (Share removed as requested!)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerPill(Icons.Default.PlaylistAdd, "Save", onAddToPlaylist)
                        PlayerPill(Icons.Default.Tune, "Mix") { showMixDialog = true }
                        PlayerPill(Icons.Default.Lyrics, "Lyrics") { activeDrawerTab = 1 }
                        if (videoMode) {
                            PlayerPill(
                                if (showVideoCaptions) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionOff,
                                if (showVideoCaptions) "CC On" else "CC Off"
                            ) { showVideoCaptions = !showVideoCaptions }
                        }
                    }

                    Slider(
                        value = if (dur > 0) pos.toFloat() / dur.toFloat() else 0f,
                        onValueChange = { if (dur > 0) vm.seekTo((it * dur).toLong()) },
                        colors = SliderDefaults.colors(thumbColor = AccentPink, activeTrackColor = AccentPink, inactiveTrackColor = Color.White.copy(alpha = 0.25f))
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatMs(pos), fontSize = 12.sp, color = TextMuted)
                        Text(formatMs(dur), fontSize = 12.sp, color = TextMuted)
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.toggleShuffle() }) { Icon(Icons.Default.Shuffle, null, tint = if (shuffle) AccentPink else TextPrimary) }
                        IconButton(onClick = { vm.previous() }) { Icon(Icons.Default.SkipPrevious, null, tint = TextPrimary, modifier = Modifier.size(36.dp)) }
                        IconButton(
                            onClick = { vm.togglePlayPause() },
                            modifier = Modifier.size(66.dp).clip(CircleShape).background(Color.White)
                        ) { Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = BgDark, modifier = Modifier.size(36.dp)) }
                        IconButton(onClick = { vm.next() }) { Icon(Icons.Default.SkipNext, null, tint = TextPrimary, modifier = Modifier.size(36.dp)) }
                        IconButton(onClick = { vm.cycleRepeat() }) { Icon(if (repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, null, tint = if (repeat != Player.REPEAT_MODE_OFF) AccentPink else TextPrimary) }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.09f))
                            .pointerInput(Unit) { detectVerticalDragGestures { _, d -> if (d < -18f && activeDrawerTab == null) activeDrawerTab = 0 } }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Text("UP NEXT (${queue.size})", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, color = if (activeDrawerTab == 0) AccentPink else TextPrimary, modifier = Modifier.clickable { activeDrawerTab = 0 }.padding(horizontal = 20.dp, vertical = 4.dp))
                        Text("LYRICS", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, color = if (activeDrawerTab == 1) AccentPink else TextPrimary, modifier = Modifier.clickable { activeDrawerTab = 1 }.padding(horizontal = 20.dp, vertical = 4.dp))
                    }
                }
            }

            AnimatedVisibility(visible = activeDrawerTab != null, enter = slideInVertically { it }, exit = slideOutVertically { it }, modifier = Modifier.align(Alignment.BottomCenter)) {
                Surface(
                    color = Color(0xFF141422),
                    contentColor = TextPrimary,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.76f).pointerInput(Unit) { detectVerticalDragGestures { _, d -> if (d > 28f) activeDrawerTab = null } }
                ) {
                    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp)) {
                        Box(modifier = Modifier.align(Alignment.CenterHorizontally).width(42.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)))
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            Text("UP NEXT", fontWeight = FontWeight.ExtraBold, color = if (activeDrawerTab == 0) AccentPink else TextMuted, modifier = Modifier.clickable { activeDrawerTab = 0 }.padding(8.dp))
                            Text("LYRICS", fontWeight = FontWeight.ExtraBold, color = if (activeDrawerTab == 1) AccentPink else TextMuted, modifier = Modifier.clickable { activeDrawerTab = 1 }.padding(8.dp))
                            IconButton(onClick = { activeDrawerTab = null }) { Icon(Icons.Default.KeyboardArrowDown, "Collapse", tint = TextPrimary) }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                        Spacer(Modifier.height(10.dp))

                        if (activeDrawerTab == 0) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${queue.size} songs in queue", fontSize = 12.sp, color = TextMuted)
                                TextButton(onClick = { vm.clearQueue() }) { Text("Clear Up Next", color = Color(0xFFF87171)) }
                            }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                itemsIndexed(queue, key = { idx, t -> "${idx}_${t.path}" }) { idx, qt ->
                                    val isCur = track.path == qt.path
                                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (isCur) AccentPink.copy(alpha = 0.22f) else SurfaceVariantDark).clickable { vm.playQueueIndex(idx) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        CoverArtBox(thumbnailPath = qt.thumbnailPath, seed = qt.title, size = 38.dp, cornerRadius = 8.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(qt.title, fontSize = 13.sp, fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary)
                                            Text(qt.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1)
                                        }
                                        if (idx > 0) IconButton(onClick = { vm.moveQueueItem(idx, idx - 1) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.KeyboardArrowUp, null, tint = TextPrimary, modifier = Modifier.size(18.dp)) }
                                        if (idx < queue.lastIndex) IconButton(onClick = { vm.moveQueueItem(idx, idx + 1) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.KeyboardArrowDown, null, tint = TextPrimary, modifier = Modifier.size(18.dp)) }
                                        IconButton(onClick = { vm.removeFromQueue(idx) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Close, null, tint = Color(0xFFF87171), modifier = Modifier.size(16.dp)) }
                                    }
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(track.title, fontSize = 13.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Row {
                                    TextButton(enabled = !fetchingLyrics, onClick = { vm.fetchLyricsForTrack(track, silent = false) }) {
                                        Text(if (fetchingLyrics) "Searching..." else "Find Online", color = AccentPurple, fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { lyricsDraft = lyrics; editingLyrics = true }) {
                                        Text(if (lyrics.isBlank()) "Add" else "Edit", color = AccentPink, fontSize = 12.sp)
                                    }
                                }
                            }
                            if (lyrics.isBlank()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Default.Lyrics, null, tint = TextMuted, modifier = Modifier.size(40.dp))
                                        Text("No lyrics saved yet.", color = TextMuted, fontSize = 13.sp)
                                        Text("Drop a .lrc/.txt file beside the track or tap Add Lyrics.", color = TextMuted, fontSize = 11.sp)
                                    }
                                }
                            } else {
                                // YouTube Music–style tappable synced lyrics!
                                val parsedLines = remember(lyrics) {
                                    val tsRegex = Regex("""^\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]\s*(.*)$""")
                                    lyrics.lines().mapNotNull { raw ->
                                        val trimmed = raw.trim()
                                        if (trimmed.isBlank()) return@mapNotNull null
                                        val m = tsRegex.find(trimmed)
                                        if (m != null) {
                                            val min = m.groupValues[1].toLongOrNull() ?: 0L
                                            val sec = m.groupValues[2].toLongOrNull() ?: 0L
                                            val fracStr = m.groupValues[3]
                                            val msPart = when (fracStr.length) {
                                                1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                                                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                                                3 -> fracStr.toLongOrNull() ?: 0L
                                                else -> 0L
                                            }
                                            val text = m.groupValues[4].trim()
                                            if (text.isBlank()) null else (min * 60_000L + sec * 1_000L + msPart) to text
                                        } else {
                                            null to trimmed
                                        }
                                    }
                                }
                                val hasTimestamps = remember(parsedLines) { parsedLines.any { it.first != null } }
                                val activeIdx = remember(parsedLines, pos, dur) {
                                    if (parsedLines.isEmpty()) -1
                                    else if (hasTimestamps) {
                                        parsedLines.indexOfLast { it.first != null && pos >= it.first!! }
                                    } else if (dur > 0L) {
                                        ((pos.toFloat() / dur.toFloat()) * parsedLines.size).toInt().coerceIn(0, parsedLines.lastIndex)
                                    } else -1
                                }

                                LazyColumn(
                                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(parsedLines) { idx, (tsMs, text) ->
                                        val isActive = idx == activeIdx
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isActive) AccentPink.copy(alpha = 0.2f) else Color.Transparent)
                                                .clickable {
                                                    val targetMs = tsMs ?: if (dur > 0L && parsedLines.isNotEmpty()) {
                                                        (idx.toFloat() / parsedLines.size.toFloat() * dur).toLong()
                                                    } else null
                                                    if (targetMs != null) vm.seekTo(targetMs)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = text,
                                                fontSize = if (isActive) 19.sp else 16.sp,
                                                lineHeight = 25.sp,
                                                color = if (isActive) Color.White else TextMuted,
                                                fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (tsMs != null) {
                                                Text(
                                                    text = formatMs(tsMs),
                                                    fontSize = 11.sp,
                                                    color = if (isActive) AccentPink else TextMuted.copy(alpha = 0.7f),
                                                    modifier = Modifier.padding(start = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMixDialog) {
        AlertDialog(
            onDismissRequest = { showMixDialog = false },
            title = { Text("Audio Mix & Speed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpeedMode.entries.forEach { m ->
                            FilterChip(selected = speedMode == m && customRate == m.rate, onClick = { vm.setSpeedMode(m) }, label = { Text(m.label) })
                        }
                    }
                    Text("Speed: ${String.format(Locale.US, "%.2fx", customRate)}", fontSize = 13.sp)
                    Slider(value = customRate, onValueChange = { vm.setCustomSpeedAndPitch(it, customPitch) }, valueRange = 0.5f..1.8f, colors = SliderDefaults.colors(thumbColor = AccentPink, activeTrackColor = AccentPink))
                    Text("Pitch: ${String.format(Locale.US, "%.2fx", customPitch)}", fontSize = 13.sp)
                    Slider(value = customPitch, onValueChange = { vm.setCustomSpeedAndPitch(customRate, it) }, valueRange = 0.5f..1.8f, colors = SliderDefaults.colors(thumbColor = AccentPurple, activeTrackColor = AccentPurple))
                }
            },
            confirmButton = { TextButton(onClick = { showMixDialog = false }) { Text("Done") } }
        )
    }

    if (editingLyrics) {
        AlertDialog(
            onDismissRequest = { editingLyrics = false },
            title = { Text("Edit Lyrics") },
            text = { OutlinedTextField(value = lyricsDraft, onValueChange = { lyricsDraft = it }, placeholder = { Text("Paste song lyrics here…") }, modifier = Modifier.fillMaxWidth().height(220.dp)) },
            confirmButton = { TextButton(onClick = { vm.saveLyricsForCurrent(lyricsDraft); editingLyrics = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editingLyrics = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PlayerPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(Color.White.copy(alpha = 0.12f)).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
private fun PlaylistPickerDialog(
    track: LocalTrack,
    playlists: List<UserPlaylist>,
    tracks: List<LocalTrack>,
    onDismiss: () -> Unit,
    onToggle: (String) -> Unit,
    onCreateNewAndAdd: (String) -> Unit
) {
    var showCreatePrompt by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    if (showCreatePrompt) {
        AlertDialog(
            onDismissRequest = { showCreatePrompt = false },
            title = { Text("Create New Playlist") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("e.g. Nightcore Favorites") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { showCreatePrompt = false }) { Text("Cancel") } },
            confirmButton = {
                Button(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        onCreateNewAndAdd(newName.trim())
                        newName = ""
                        showCreatePrompt = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPink)
                ) { Text("Create & Add") }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Add to playlist", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                // If playlists already exist, show crisp "+" button RIGHT ABOVE the playlist list!
                if (playlists.isNotEmpty()) {
                    IconButton(
                        onClick = { showCreatePrompt = true },
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(AccentPink)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "New playlist", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        text = {
            if (playlists.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.QueueMusic, null, tint = TextMuted, modifier = Modifier.size(44.dp))
                    Text("No playlists", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                    Button(
                        onClick = { showCreatePrompt = true },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentPink),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create new playlist", fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        val included = track.path in pl.trackPaths
                        val firstCover = pl.trackPaths.firstNotNullOfOrNull { p -> tracks.find { it.path == p }?.thumbnailPath }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (included) AccentPink.copy(alpha = 0.2f) else SurfaceVariantDark)
                                .border(1.dp, if (included) AccentPink else Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                                .clickable { onToggle(pl.id) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArtBox(thumbnailPath = firstCover, seed = pl.name, size = 40.dp, cornerRadius = 8.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pl.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary)
                                Text("${pl.trackPaths.size} song${if (pl.trackPaths.size == 1) "" else "s"}", fontSize = 11.sp, color = TextMuted)
                            }
                            Text(
                                if (included) "✓ Added" else "+ Add",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (included) AccentPink else TextPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = AccentPink, fontWeight = FontWeight.Bold) } }
    )
}

private fun shareTrackFile(context: Context, track: LocalTrack, viewOnly: Boolean = false) {
    try {
        val file = File(track.path)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = if (track.isVideo) "video/*" else "audio/*"
        val intent = if (viewOnly) {
            Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        } else {
            Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        context.startActivity(Intent.createChooser(intent, if (viewOnly) "Open with" else "Share file"))
    } catch (_: Exception) {}
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "${totalSec / 60}:${(totalSec % 60).toString().padStart(2, '0')}"
}

private fun formatSize(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}

private fun formatDate(ts: Long): String = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ts))
