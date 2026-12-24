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

    private fun stripNoise(raw: String): String {
        return raw
            // Strip emojis & musical note glyphs
            .replace(Regex("""[♪♫♬♩★☆♥❤🔥⚡✨]+"""), " ")
            // Strip leading track numbers like "01 - "
            .replace(Regex("""^\d{1,3}\s*[-._]\s*"""), "")
            // Strip leading "Nightcore - " / "Nightcore : "
            .replace(Regex("""^\s*(?:nightcore|sped\s*up|slowed(?:\s*\+\s*reverb)?)\s*[-–:|]\s*""", RegexOption.IGNORE_CASE), "")
            // Strip any parenthetical or bracketed remix/version/lyrics tags
            .replace(Regex("""\([^)]*(?:lyric|official|audio|video|hd|4k|nightcore|sped|speed|slowed|reverb|remix|mv|hits|female|male|version|cover|bass|boosted|edit|full|prod|feat|ft\.)[^)]*\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\[[^\]]*(?:lyric|official|audio|video|hd|4k|nightcore|sped|speed|slowed|reverb|remix|mv|hits|female|male|version|cover|bass|boosted|edit|full|prod|feat|ft\.)[^\]]*\]""", RegexOption.IGNORE_CASE), " ")
            // Strip trailing bare descriptors like "- Lyrics", "| Official Video", "ft. X"
            .replace(Regex("""\s*(?:[-–|]\s*)?(?:lyrics?|lyric video|official video|official audio|official music video|audio|mv|full version|female version|male version|sped up|slowed \+ reverb).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
            // Collapse stray punctuation & spaces
            .replace(Regex("""[|•]+"""), " ")
            .replace(Regex("""\s+[-–]\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun isGenericArtist(artist: String): Boolean {
        val a = artist.trim().lowercase()
        return a.isBlank() || a in setOf("unknown", "unknown artist", "pulseplay local", "device audio", "nightcore", "<unknown>")
    }

    /**
     * Multi-stage, multi-provider lyrics fetcher (100% free, zero API keys):
     * 1. Aggressively cleans Nightcore / YouTube Music title noise.
     * 2. Tries lrclib.net exact -> search(artist + title) -> search(title) -> search(short title).
     * 3. Falls back to api.lyrics.ovh when lrclib.net misses.
     */
    suspend fun fetchLyrics(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val cleanTitle = stripNoise(title)
        val cleanArtist = if (isGenericArtist(artist)) "" else stripNoise(
            artist.split(",").firstOrNull().orEmpty()
        )
        if (cleanTitle.isBlank()) return@withContext null

        // If the cleaned title still contains "Artist - Song", split it too
        val (inferredArtist, inferredTitle) = if (cleanTitle.contains(" - ")) {
            val parts = cleanTitle.split(Regex("""\s+-\s+"""), limit = 2)
            parts[0].trim() to parts[1].trim()
        } else {
            cleanArtist to cleanTitle
        }

        val searchArtist = if (cleanArtist.isNotBlank()) cleanArtist else inferredArtist
        val searchTitle = inferredTitle.ifBlank { cleanTitle }

        // 1. lrclib.net exact match
        if (searchArtist.isNotBlank()) {
            tryLrclibGet(searchTitle, searchArtist)?.let { return@withContext it }
        }

        // 2. lrclib.net search cascade (most specific -> broadest)
        val queries = buildList {
            if (searchArtist.isNotBlank()) add("$searchArtist $searchTitle")
            add(searchTitle)
            if (cleanTitle != searchTitle) add(cleanTitle)
            val words = searchTitle.split(" ").filter { it.length > 1 }
            if (words.size > 4) add(words.take(4).joinToString(" "))
        }.distinct()

        for (q in queries) {
            tryLrclibSearch(q)?.let { return@withContext it }
        }

        // 3. Backup provider: api.lyrics.ovh
        if (searchArtist.isNotBlank()) {
            tryLyricsOvh(searchArtist, searchTitle)?.let { return@withContext it }
        }

        null
    }

    private fun tryLrclibGet(trackName: String, artistName: String): String? {
        return try {
            val t = URLEncoder.encode(trackName, "UTF-8")
            val a = URLEncoder.encode(artistName, "UTF-8")
            val body = httpGet("https://lrclib.net/api/get?track_name=$t&artist_name=$a") ?: return null
            val json = JSONObject(body)
            json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                ?: json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        } catch (_: Exception) {
            null
        }
    }

    private fun isMostlyLatin(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        val latin = letters.count { it in 'a'..'z' || it in 'A'..'Z' || it in 'À'..'ÿ' }
        return latin.toFloat() / letters.length.toFloat() >= 0.78f
    }

    private fun preferMatchingLanguage(candidate: String, wantLatin: Boolean): Boolean {
        return !wantLatin || isMostlyLatin(candidate)
    }

    private fun tryLrclibSearch(query: String): String? {
        return try {
            val wantLatin = isMostlyLatin(query)
            val q = URLEncoder.encode(query, "UTF-8")
            val body = httpGet("https://lrclib.net/api/search?q=$q") ?: return null
            val arr = JSONArray(body)
            var plainFallback: String? = null
            var foreignFallback: String? = null
            for (i in 0 until arr.length().coerceAtMost(10)) {
                val item = arr.getJSONObject(i)
                val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                val plain = item.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced != null) {
                    if (preferMatchingLanguage(synced, wantLatin)) return synced
                    if (foreignFallback == null) foreignFallback = synced
                }
                if (plain != null) {
                    if (preferMatchingLanguage(plain, wantLatin) && plainFallback == null) plainFallback = plain
                    if (foreignFallback == null) foreignFallback = plain
                }
            }
            plainFallback ?: foreignFallback
        } catch (_: Exception) {
            null
        }
    }

    private fun tryLyricsOvh(artist: String, title: String): String? {
        return try {
            val a = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
            val t = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
            val body = httpGet("https://api.lyrics.ovh/v1/$a/$t") ?: return null
            JSONObject(body).optString("lyrics").takeIf { it.isNotBlank() && it != "null" }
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
            setRequestProperty("User-Agent", "PulsePlayStudio/5.3 (Android)")
        }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }
}
