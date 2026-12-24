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
            .replace(Regex("""[♪♫♬♩★☆♥❤🔥⚡✨]+"""), " ")
            .replace(Regex("""^\d{1,3}\s*[-._]\s*"""), "")
            .replace(Regex("""^\s*(?:nightcore|sped\s*up|slowed(?:\s*\+\s*reverb)?)\s*[-–:|]\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\([^)]*(?:lyric|official|audio|video|hd|4k|nightcore|sped|speed|slowed|reverb|remix|mv|hits|female|male|version|cover|bass|boosted|edit|full|prod|feat|ft\.)[^)]*\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\[[^\]]*(?:lyric|official|audio|video|hd|4k|nightcore|sped|speed|slowed|reverb|remix|mv|hits|female|male|version|cover|bass|boosted|edit|full|prod|feat|ft\.)[^\]]*\]""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s*(?:[-–|]\s*)?(?:lyrics?|lyric video|official video|official audio|official music video|audio|mv|full version|female version|male version|sped up|slowed \+ reverb).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[|•]+"""), " ")
            .replace(Regex("""\s+[-–]\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun normalizeForMatch(s: String): String =
        s.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()

    private fun isGenericArtist(artist: String): Boolean {
        val a = artist.trim().lowercase()
        return a.isBlank() || a in setOf("unknown", "unknown artist", "pulseplay local", "device audio", "nightcore", "<unknown>")
    }

    private fun titleMatches(candidateTitle: String, wantTitle: String): Boolean {
        val wantWords = normalizeForMatch(wantTitle).split(" ").filter { it.length >= 2 }
        if (wantWords.isEmpty()) return false
        val candNorm = normalizeForMatch(candidateTitle)
        val matched = wantWords.count { candNorm.contains(it) }
        return matched.toFloat() / wantWords.size.toFloat() >= 0.6f
    }

    private fun isMostlyLatin(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        val latin = letters.count { it in 'a'..'z' || it in 'A'..'Z' || it in 'À'..'ÿ' }
        return latin.toFloat() / letters.length.toFloat() >= 0.78f
    }

    /**
     * Multi-provider accurate lyrics fetcher (100% free, zero API keys):
     * 1. Genius.com (primary — highest accuracy for songs, covers & Nightcore!).
     * 2. lrclib.net (only accepted if track title actually matches!).
     * 3. api.lyrics.ovh (final fallback).
     */
    suspend fun fetchLyrics(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val cleanTitle = stripNoise(title)
        val cleanArtist = if (isGenericArtist(artist)) "" else stripNoise(
            artist.split(",").firstOrNull().orEmpty()
        )
        if (cleanTitle.isBlank()) return@withContext null

        val (inferredArtist, inferredTitle) = if (cleanTitle.contains(" - ")) {
            val parts = cleanTitle.split(Regex("""\s+-\s+"""), limit = 2)
            parts[0].trim() to parts[1].trim()
        } else {
            cleanArtist to cleanTitle
        }

        val searchArtist = if (cleanArtist.isNotBlank()) cleanArtist else inferredArtist
        val searchTitle = inferredTitle.ifBlank { cleanTitle }

        // 1. Primary: Genius.com public search + lyrics container scraper
        val geniusQueries = buildList {
            if (searchArtist.isNotBlank()) add("$searchArtist $searchTitle")
            add(searchTitle)
            if (cleanTitle != searchTitle) add(cleanTitle)
        }.distinct()

        for (q in geniusQueries) {
            tryGenius(q, searchTitle)?.let { return@withContext it }
        }

        // 2. Fallback: lrclib.net (strict title verification so wrong songs aren't saved!)
        if (searchArtist.isNotBlank()) {
            tryLrclibGet(searchTitle, searchArtist)?.let { return@withContext it }
        }
        for (q in geniusQueries) {
            tryLrclibSearch(q, searchTitle)?.let { return@withContext it }
        }

        // 3. Final fallback: api.lyrics.ovh
        if (searchArtist.isNotBlank()) {
            tryLyricsOvh(searchArtist, searchTitle)?.let { return@withContext it }
        }

        null
    }

    private fun tryGenius(query: String, wantTitle: String): String? {
        return try {
            val q = URLEncoder.encode(query, "UTF-8")
            val body = httpGet("https://genius.com/api/search/multi?per_page=5&q=$q") ?: return null
            val sections = JSONObject(body).optJSONObject("response")?.optJSONArray("sections") ?: return null
            var bestUrl: String? = null
            val wantLatin = isMostlyLatin(wantTitle)

            for (s in 0 until sections.length()) {
                val sec = sections.getJSONObject(s)
                if (sec.optString("type") != "song") continue
                val hits = sec.optJSONArray("hits") ?: continue
                for (h in 0 until hits.length()) {
                    val result = hits.getJSONObject(h).optJSONObject("result") ?: continue
                    val hitTitle = result.optString("title", "")
                    val hitUrl = result.optString("url", "")
                    if (hitUrl.isBlank()) continue
                    if (titleMatches(hitTitle, wantTitle) && (!wantLatin || isMostlyLatin(hitTitle))) {
                        bestUrl = hitUrl
                        break
                    }
                }
                if (bestUrl != null) break
            }

            if (bestUrl == null) return null
            val html = httpGet(bestUrl) ?: return null
            extractGeniusLyrics(html)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractGeniusLyrics(html: String): String? {
        val containerRegex = Regex("""<div[^>]*data-lyrics-container="true"[^>]*>([\s\S]*?)</div>""")
        val chunks = containerRegex.findAll(html).map { it.groupValues[1] }.toList()
        if (chunks.isEmpty()) return null

        val joined = chunks.joinToString("\n") { chunk ->
            chunk
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""<[^>]+>"""), "")
        }
        val decoded = joined
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

        // Strip Genius's contributor/header boilerplate before the first real lyric line
        val lines = decoded.lines().toMutableList()
        while (lines.isNotEmpty() && (
                lines.first().contains("Contributors", true) ||
                    lines.first().contains("Lyrics", true) && lines.first().length < 80 && lines.first().contains("Translations", true) ||
                    lines.first().isBlank()
                )
        ) {
            lines.removeAt(0)
        }
        val finalText = lines.joinToString("\n").trim()
        return finalText.takeIf { it.length >= 20 }
    }

    private fun tryLrclibGet(trackName: String, artistName: String): String? {
        return try {
            val t = URLEncoder.encode(trackName, "UTF-8")
            val a = URLEncoder.encode(artistName, "UTF-8")
            val body = httpGet("https://lrclib.net/api/get?track_name=$t&artist_name=$a") ?: return null
            val json = JSONObject(body)
            val foundTitle = json.optString("trackName", trackName)
            if (!titleMatches(foundTitle, trackName)) return null
            json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                ?: json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryLrclibSearch(query: String, wantTitle: String): String? {
        return try {
            val wantLatin = isMostlyLatin(wantTitle)
            val q = URLEncoder.encode(query, "UTF-8")
            val body = httpGet("https://lrclib.net/api/search?q=$q") ?: return null
            val arr = JSONArray(body)
            var plainFallback: String? = null
            for (i in 0 until arr.length().coerceAtMost(10)) {
                val item = arr.getJSONObject(i)
                val candTitle = item.optString("trackName", "")
                if (!titleMatches(candTitle, wantTitle)) continue
                val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                val plain = item.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced != null && (!wantLatin || isMostlyLatin(synced))) return synced
                if (plain != null && (!wantLatin || isMostlyLatin(plain)) && plainFallback == null) plainFallback = plain
            }
            plainFallback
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
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            )
            setRequestProperty("Accept", "text/html,application/json,*/*")
        }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }
}
