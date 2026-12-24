package com.pulseplay.studio.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pulseplay.studio.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class FollowedCreator(
    val name: String,
    val channelId: String,
    val lastVideoId: String = ""
)

data class CreatorUpload(
    val creatorName: String,
    val videoId: String,
    val title: String,
    val url: String
)

object CreatorNotifier {
    private const val CHANNEL_ID = "pulseplay_creators"

    suspend fun resolveChannel(input: String): FollowedCreator? = withContext(Dispatchers.IO) {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return@withContext null

        // Direct UC... channel ID
        val directId = Regex("""(UC[A-Za-z0-9_-]{22})""").find(trimmed)?.groupValues?.get(1)
        if (directId != null) {
            val feedName = fetchFeedName(directId) ?: trimmed.take(24)
            return@withContext FollowedCreator(name = feedName, channelId = directId)
        }

        // Resolve @handle or custom channel URL by fetching page HTML
        val url = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("@") -> "https://www.youtube.com/$trimmed"
            else -> "https://www.youtube.com/@$trimmed"
        }
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val cid = Regex(""""externalId":"(UC[A-Za-z0-9_-]{22})"""").find(html)?.groupValues?.get(1)
                ?: Regex("""channel/(UC[A-Za-z0-9_-]{22})""").find(html)?.groupValues?.get(1)
                ?: return@withContext null

            val title = Regex("""<meta property="og:title" content="([^"]+)"""").find(html)?.groupValues?.get(1)
                ?: trimmed.removePrefix("@")

            FollowedCreator(name = title, channelId = cid)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFeedName(channelId: String): String? {
        return try {
            val xml = URL("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId").readText()
            Regex("""<title>([^<]+)</title>""").find(xml)?.groupValues?.get(1)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchLatestUpload(creator: FollowedCreator): CreatorUpload? = withContext(Dispatchers.IO) {
        try {
            val xml = URL("https://www.youtube.com/feeds/videos.xml?channel_id=${creator.channelId}").readText()
            val entry = Regex("""<entry>([\s\S]*?)</entry>""").find(xml)?.groupValues?.get(1) ?: return@withContext null
            val vidId = Regex("""<yt:videoId>([^<]+)</yt:videoId>""").find(entry)?.groupValues?.get(1) ?: return@withContext null
            val title = Regex("""<title>([^<]+)</title>""").find(entry)?.groupValues?.get(1) ?: "New Upload"
            CreatorUpload(
                creatorName = creator.name,
                videoId = vidId,
                title = title.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'"),
                url = "https://www.youtube.com/watch?v=$vidId"
            )
        } catch (_: Exception) {
            null
        }
    }

    fun showUploadNotification(context: Context, upload: CreatorUpload) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Artist & Creator Updates", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, upload.url)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context, upload.videoId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("New from ${upload.creatorName}")
            .setContentText(upload.title)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(upload.videoId.hashCode(), n)
    }

    fun showUpdateNotification(context: Context, tagName: String, title: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Artist & Creator Updates", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 9013, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("PulsePlay update available: $tagName")
            .setContentText("$title — open app to install")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(9013, n)
    }

    fun showDailyPickNotification(context: Context, trackTitle: String, artist: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Artist & Creator Updates", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 9012, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Daily Pick for You")
            .setContentText("$trackTitle · $artist")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(9012, n)
    }
}
