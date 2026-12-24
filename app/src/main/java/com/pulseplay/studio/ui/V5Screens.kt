package com.pulseplay.studio.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pulseplay.studio.assistant.AssistantMessage
import com.pulseplay.studio.assistant.DailyPick
import com.pulseplay.studio.data.AppSettings
import com.pulseplay.studio.data.LocalTrack
import com.pulseplay.studio.notifications.CreatorUpload
import com.pulseplay.studio.notifications.FollowedCreator

@Composable
fun AssistantScreen(
    dailyPicks: List<DailyPick>,
    messages: List<AssistantMessage>,
    onAsk: (String) -> Unit,
    onAutoSortGenre: () -> Unit,
    onAutoSortArtist: () -> Unit,
    onDeleteAllPlaylists: () -> Unit,
    onDeleteArtistPlaylists: () -> Unit,
    onDeleteGenrePlaylists: () -> Unit,
    onMergeArtists: () -> Unit,
    onCleanDuplicates: () -> Unit,
    onPlayTrack: (LocalTrack, List<LocalTrack>) -> Unit,
    onAddToQueue: (LocalTrack) -> Unit
) {
    var prompt by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Daily Picks Hero Shelf
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark.copy(alpha = 0.92f)),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AutoAwesome, null, tint = AccentPink, modifier = Modifier.size(20.dp))
                            Text("Daily Recommended Picks", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextPrimary)
                        }
                        if (dailyPicks.isEmpty()) {
                            Text("Download or import a few songs and I'll curate personalized daily picks here!", fontSize = 12.sp, color = TextMuted)
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(dailyPicks, key = { it.track.path }) { pick ->
                                    Column(
                                        modifier = Modifier
                                            .width(150.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(SurfaceVariantDark)
                                            .clickable { onPlayTrack(pick.track, dailyPicks.map { it.track }) }
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(pick.track.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary)
                                        Text(pick.track.artist, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(pick.reason, fontSize = 10.sp, color = AccentPink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick Smart Manager Actions
            item {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = onAutoSortGenre,
                        label = { Text("Auto-Sort by Genre") },
                        leadingIcon = { Icon(Icons.Default.Category, null, tint = AccentPink, modifier = Modifier.size(16.dp)) }
                    )
                    AssistChip(
                        onClick = onAutoSortArtist,
                        label = { Text("Auto-Sort by Artist") },
                        leadingIcon = { Icon(Icons.Default.Person, null, tint = AccentPurple, modifier = Modifier.size(16.dp)) }
                    )
                    AssistChip(
                        onClick = onMergeArtists,
                        label = { Text("Merge Artists") },
                        leadingIcon = { Icon(Icons.Default.Merge, null, tint = AccentPink, modifier = Modifier.size(16.dp)) }
                    )
                    AssistChip(
                        onClick = { onAsk("delete playlists") },
                        label = { Text("Delete Playlists") },
                        leadingIcon = { Icon(Icons.Default.DeleteSweep, null, tint = Color(0xFFF87171), modifier = Modifier.size(16.dp)) }
                    )
                    AssistChip(
                        onClick = { onAsk("clean duplicates") },
                        label = { Text("Clean Duplicates") },
                        leadingIcon = { Icon(Icons.Default.CleaningServices, null, tint = AccentPurple, modifier = Modifier.size(16.dp)) }
                    )
                    AssistChip(
                        onClick = { onAsk("Library stats") },
                        label = { Text("Stats") },
                        leadingIcon = { Icon(Icons.Default.BarChart, null, tint = AccentPurple, modifier = Modifier.size(16.dp)) }
                    )
                }
            }

            // Assistant Conversation
            items(messages, key = { it.id }) { msg ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.fromAssistant) Alignment.Start else Alignment.End
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (msg.fromAssistant) SurfaceDark.copy(alpha = 0.94f)
                                else Brush.linearGradient(listOf(AccentPink, AccentPurple)).let { SurfaceVariantDark }
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(msg.text, fontSize = 13.sp, lineHeight = 19.sp, color = TextPrimary)
                        if (msg.actionLabel != null && msg.actionType != null) {
                            Button(
                                onClick = {
                                    when (msg.actionType) {
                                        "sort_genre" -> onAutoSortGenre()
                                        "sort_artist" -> onAutoSortArtist()
                                        "merge_artists" -> onMergeArtists()
                                        "delete_all_playlists" -> onDeleteAllPlaylists()
                                        "delete_artist_playlists" -> onDeleteArtistPlaylists()
                                        "delete_genre_playlists" -> onDeleteGenrePlaylists()
                                        "clean_duplicates" -> onCleanDuplicates()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentPink),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text(msg.actionLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        }
                        msg.suggestedTracks.forEach { t ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable { onPlayTrack(t, msg.suggestedTracks) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayArrow, null, tint = AccentPink, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary)
                                    Text(t.artist, fontSize = 10.sp, color = TextMuted, maxLines = 1)
                                }
                                IconButton(onClick = { onAddToQueue(t) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.AddToQueue, null, tint = TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Chat Input Bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                placeholder = { Text("Ask manager: sort, recommend, find…") },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    if (prompt.isNotBlank()) {
                        onAsk(prompt)
                        prompt = ""
                    }
                },
                modifier = Modifier.size(46.dp).clip(CircleShape).background(AccentPink)
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeLoginScreen(
    onSaveCookies: (youtubeCookies: String?, googleCookies: String?) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    var currentUrl by remember { mutableStateOf("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com") }

    Box(Modifier.fillMaxSize().background(BgDark)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark),
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                },
                title = { Text("Sign in to YouTube", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 17.sp) },
                actions = {
                    Button(
                        onClick = {
                            val cm = CookieManager.getInstance()
                            val yt = cm.getCookie("https://www.youtube.com")
                            val g = cm.getCookie("https://accounts.google.com")
                            onSaveCookies(yt, g)
                            onClose()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentPink),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) { Text("Save Login", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            )
            Text(
                "Sign in to YouTube / YouTube Music below, then tap 'Save Login' at the top right to let the downloader use your session.",
                fontSize = 11.sp,
                color = TextMuted,
                modifier = Modifier.fillMaxWidth().background(SurfaceVariantDark).padding(horizontal = 14.dp, vertical = 8.dp)
            )
            AndroidView(
                factory = { ctx ->
                    @SuppressLint("SetJavaScriptEnabled")
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (url != null) currentUrl = url
                            }
                        }
                        loadUrl(currentUrl)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun NotificationsDialog(
    settings: AppSettings,
    creators: List<FollowedCreator>,
    uploads: List<CreatorUpload>,
    onToggleCreatorAlerts: (Boolean) -> Unit,
    onToggleDailyAlerts: (Boolean) -> Unit,
    onFollowCreator: (String) -> Unit,
    onUnfollowCreator: (String) -> Unit,
    onCheckNow: () -> Unit,
    onDownloadUpload: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var handleInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Notification Settings", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                TextButton(onClick = onCheckNow) { Text("Check Now", color = AccentPink, fontSize = 12.sp) }
            }
        },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Artist / Creator alerts", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("Notify on new YouTube uploads", fontSize = 11.sp, color = TextMuted)
                        }
                        Switch(checked = settings.creatorAlertsEnabled, onCheckedChange = onToggleCreatorAlerts)
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Daily song recommendations", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("Fresh picks from your Manager", fontSize = 11.sp, color = TextMuted)
                        }
                        Switch(checked = settings.dailyPicksAlertsEnabled, onCheckedChange = onToggleDailyAlerts)
                    }
                }
                item {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                    Spacer(Modifier.height(4.dp))
                    Text("Follow a YouTube Creator / Artist", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = handleInput,
                            onValueChange = { handleInput = it },
                            placeholder = { Text("@handle or channel URL") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (handleInput.isNotBlank()) {
                                    onFollowCreator(handleInput.trim())
                                    handleInput = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentPink),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) { Text("Follow", fontSize = 12.sp) }
                    }
                }
                if (creators.isNotEmpty()) {
                    item { Text("Following (${creators.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextMuted) }
                    items(creators, key = { it.channelId }) { c ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onUnfollowCreator(c.channelId) }) { Text("Remove", color = Color(0xFFF87171), fontSize = 11.sp) }
                        }
                    }
                }
                if (uploads.isNotEmpty()) {
                    item {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                        Spacer(Modifier.height(4.dp))
                        Text("Latest Uploads", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AccentPink)
                    }
                    items(uploads, key = { it.videoId }) { u ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SurfaceVariantDark).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(u.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(u.creatorName, fontSize = 10.sp, color = TextMuted)
                            }
                            TextButton(onClick = { onDownloadUpload(u.url); onDismiss() }) { Text("Get", color = AccentPink, fontSize = 11.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = AccentPink) } }
    )
}
