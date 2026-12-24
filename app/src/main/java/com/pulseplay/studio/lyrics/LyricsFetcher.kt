package com.pulseplay.studio.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object LyricsFetcher {

    private fun cleanQuery(raw: String): String {
        return raw
            .replace(Regex("""\([^)]*(?:lyrics|lyric|official|audio|video|hd|4k|nightcore|sped up|slowed|remix|mv)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\[[^\]]*(?:lyrics|lyric|official|audio|video|hd|4k|nightcore|sped up|slowed|remix|mv)[^\]]*\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[-–|]\s*(?:lyrics|lyric video|official video|official audio).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /**
     * Fetches synced LRC lyrics (preferred) or plain lyrics from lrclib.net (free, no API key required).
     */
    suspend fun fetchLyrics(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val cleanTitle = cleanQuery(title)
        val cleanArtist = if (artist.equals("Unknown", true) || artist.equals("Unknown Artist", true) || artist.equals("PulsePlay Local", true) || artist.equals("Device Audio", true)) "" else cleanQuery(artist)
        if (cleanTitle.isBlank()) return@withContext null

        // 1. Exact get endpoint
        if (cleanArtist.isNotBlank()) {
            try {
                val qTitle = URLEncoder.encode(cleanTitle, "UTF-8")
                val qArtist = URLEncoder.encode(cleanArtist, "UTF-8")
                val body = httpGet("https://lrclib.net/api/get?track_name=$qTitle&artist_name=$qArtist")
                if (body != null) {
                    val json = JSONObject(body)
                    val synced = json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                    val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                    if (synced != null) return@withContext synced
                    if (plain != null) return@withContext plain
                }
            } catch (_: Exception) {
            }
        }

        // 2. Fallback search endpoint
        try {
            val queryStr = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
            val q = URLEncoder.encode(queryStr, "UTF-8")
            val body = httpGet("https://lrclib.net/api/search?q=$q") ?: return@withContext null
            val arr = JSONArray(body)
            var plainFallback: String? = null
            for (i in 0 until arr.length().coerceAtMost(5)) {
                val item = arr.getJSONObject(i)
                val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced != null) return@withContext synced
                if (plainFallback == null) {
                    plainFallback = item.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                }
            }
            return@withContext plainFallback
        } catch (_: Exception) {
            null
        }
    }

    fun saveSidecarLrc(trackPath: String, lyrics: String) {
        try {
            val file = File(trackPath)
            val parent = file.parentFile ?: return
            val ext = if (lyrics.contains(Regex("""\[\d+:\d+"""))) "lrc" else "txt"
            File(parent, "${file.nameWithoutExtension}.$ext").writeText(lyrics)
        } catch (_: Exception) {
        }
    }

    private fun httpGet(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "PulsePlayStudio/5.1 (Android)")
        }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }
}
