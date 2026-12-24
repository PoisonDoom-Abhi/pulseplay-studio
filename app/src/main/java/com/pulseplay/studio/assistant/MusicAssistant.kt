package com.pulseplay.studio.assistant

import com.pulseplay.studio.data.LocalTrack
import java.util.Calendar

data class AssistantMessage(
    val id: String,
    val fromAssistant: Boolean,
    val text: String,
    val actionLabel: String? = null,
    val actionType: String? = null, // sort_genre | sort_artist | refresh_picks | open_download
    val suggestedTracks: List<LocalTrack> = emptyList()
)

data class DailyPick(
    val track: LocalTrack,
    val reason: String
)

object MusicAssistant {

    private val genreKeywords: List<Pair<String, List<String>>> = listOf(
        "Nightcore" to listOf("nightcore", "sped up", "speed up", "chipmunk", "hits hard", "hyper"),
        "Phonk" to listOf("phonk", "drift", "cowbell", "brazilian", "montagem", "funk"),
        "Dubstep & EDM" to listOf("dubstep", "edm", "remix", "bass", "drop", "trap", "house", "techno", "electro", "synth", "future bass", "dnb", "drum and bass"),
        "Rock & Metal" to listOf("rock", "metal", "guitar", "punk", "alt", "grunge", "numetal", "evanescence", "linkin", "skillet", "bring me", "invincible", "comatose"),
        "Anime & OST" to listOf("anime", "ost", "opening", "ending", "op ", "ed ", "theme", "amv", "vocaloid", "hatsune", "miku"),
        "Lo-Fi & Chill" to listOf("lofi", "lo-fi", "chill", "ambient", "sleep", "study", "rain", "piano", "acoustic", "slowed", "reverb"),
        "Hip-Hop & Rap" to listOf("rap", "hip hop", "hip-hop", "freestyle", "beat", "cypher", "drill"),
        "Pop" to listOf("pop", "cover", "female version", "male version", "lyrics", "lyric", "dance")
    )

    fun classifyGenre(track: LocalTrack): String {
        val haystack = "${track.title} ${track.artist} ${track.albumName} ${track.folderLabel}".lowercase()
        for ((genre, keywords) in genreKeywords) {
            if (keywords.any { haystack.contains(it) }) return genre
        }
        return "General"
    }

    fun groupByGenre(tracks: List<LocalTrack>): Map<String, List<LocalTrack>> {
        return tracks.filter { !it.isVideo }.groupBy { classifyGenre(it) }
    }

    fun groupByArtist(tracks: List<LocalTrack>): Map<String, List<LocalTrack>> {
        return tracks.filter { !it.isVideo }.groupBy { it.artist.ifBlank { "Unknown Artist" } }
    }

    fun generateDailyPicks(
        tracks: List<LocalTrack>,
        likedPaths: Set<String>,
        playCounts: Map<String, Int>,
        limit: Int = 6
    ): List<DailyPick> {
        val audio = tracks.filter { !it.isVideo }
        if (audio.isEmpty()) return emptyList()

        // Find user's favorite genre based on likes + play counts
        val genreScores = mutableMapOf<String, Int>()
        audio.forEach { t ->
            val g = classifyGenre(t)
            val bonus = (if (t.path in likedPaths) 3 else 0) + (playCounts[t.path] ?: 0)
            genreScores[g] = (genreScores[g] ?: 0) + bonus
        }
        val topGenre = genreScores.maxByOrNull { it.value }?.key

        // Deterministic daily shuffle so picks stay consistent all day and refresh each morning
        val cal = Calendar.getInstance()
        val daySeed = cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)
        val rng = java.util.Random(daySeed)

        val picks = mutableListOf<DailyPick>()
        val used = mutableSetOf<String>()

        // 1. Top most played / liked favorites
        audio.filter { it.path in likedPaths || (playCounts[it.path] ?: 0) > 0 }
            .sortedByDescending { (playCounts[it.path] ?: 0) + if (it.path in likedPaths) 2 else 0 }
            .take(2)
            .forEach { t ->
                if (used.add(t.path)) {
                    val count = playCounts[t.path] ?: 0
                    val reason = if (count > 0) "Because you played it $count×" else "From your Liked Songs"
                    picks.add(DailyPick(t, reason))
                }
            }

        // 2. Fresh tracks in top genre
        if (topGenre != null) {
            audio.filter { it.path !in used && classifyGenre(it) == topGenre }
                .shuffled(rng)
                .take(2)
                .forEach { t ->
                    if (used.add(t.path)) picks.add(DailyPick(t, "Matches your $topGenre vibe"))
                }
        }

        // 3. Random rediscoveries from the rest of the library
        audio.filter { it.path !in used }
            .shuffled(rng)
            .take((limit - picks.size).coerceAtLeast(0))
            .forEach { t ->
                if (used.add(t.path)) picks.add(DailyPick(t, "Daily rediscovery · ${classifyGenre(t)}"))
            }

        return picks.take(limit)
    }

    fun replyToPrompt(
        prompt: String,
        tracks: List<LocalTrack>,
        likedPaths: Set<String>,
        playCounts: Map<String, Int>,
        duplicateCount: Int
    ): AssistantMessage {
        val q = prompt.trim().lowercase()
        val audio = tracks.filter { !it.isVideo }
        val id = "${System.currentTimeMillis()}"

        return when {
            q.contains("genre") || q.contains("sort") || q.contains("organize") -> {
                val groups = groupByGenre(audio)
                val summary = if (groups.isEmpty()) "No audio tracks yet." else {
                    groups.entries.sortedByDescending { it.value.size }
                        .joinToString("\n") { "• ${it.key}: ${it.value.size} song(s)" }
                }
                AssistantMessage(
                    id = id,
                    fromAssistant = true,
                    text = "I scanned ${audio.size} song(s) and grouped them by genre:\n$summary\n\nTap below to auto-create genre playlists!",
                    actionLabel = "Create Genre Playlists",
                    actionType = "sort_genre"
                )
            }
            q.contains("artist") -> {
                val groups = groupByArtist(audio)
                val summary = if (groups.isEmpty()) "No artists found yet." else {
                    groups.entries.sortedByDescending { it.value.size }.take(8)
                        .joinToString("\n") { "• ${it.key}: ${it.value.size} song(s)" }
                }
                AssistantMessage(
                    id = id,
                    fromAssistant = true,
                    text = "Found ${groups.size} artist(s):\n$summary\n\nTap below to auto-create artist playlists!",
                    actionLabel = "Create Artist Playlists",
                    actionType = "sort_artist"
                )
            }
            q.contains("recommend") || q.contains("daily") || q.contains("suggest") || q.contains("pick") -> {
                val picks = generateDailyPicks(audio, likedPaths, playCounts, 5)
                AssistantMessage(
                    id = id,
                    fromAssistant = true,
                    text = if (picks.isEmpty()) "Add a few songs first and I'll curate daily picks for you!" else "Here are your top recommended songs for today:",
                    suggestedTracks = picks.map { it.track }
                )
            }
            q.contains("duplicate") -> {
                AssistantMessage(
                    id = id,
                    fromAssistant = true,
                    text = if (duplicateCount == 0) "Your library is spotless — zero duplicate song groups found!" else "I found $duplicateCount duplicate song group(s). Open Settings → Find duplicate songs to clean them up."
                )
            }
            q.contains("stat") || q.contains("summary") || q.contains("info") -> {
                val genres = groupByGenre(audio)
                val topGenre = genres.maxByOrNull { it.value.size }?.key ?: "None"
                val topArtist = groupByArtist(audio).maxByOrNull { it.value.size }?.key ?: "None"
                AssistantMessage(
                    id = id,
                    fromAssistant = true,
                    text = "Library Summary:\n• Total songs: ${audio.size}\n• Liked songs: ${likedPaths.size}\n• Top genre: $topGenre\n• Top artist: $topArtist\n• Duplicates: $duplicateCount group(s)"
                )
            }
            else -> {
                // Keyword search inside library to "add/find songs"
                val words = q.replace(Regex("^(add|find|play|show|search)\\s+"), "").trim()
                val matches = if (words.length >= 2) {
                    audio.filter {
                        it.title.lowercase().contains(words) ||
                            it.artist.lowercase().contains(words) ||
                            classifyGenre(it).lowercase().contains(words)
                    }.take(8)
                } else emptyList()

                if (matches.isNotEmpty()) {
                    AssistantMessage(
                        id = id,
                        fromAssistant = true,
                        text = "Found ${matches.size} matching song(s) for \"$words\":",
                        suggestedTracks = matches
                    )
                } else {
                    AssistantMessage(
                        id = id,
                        fromAssistant = true,
                        text = "Try asking me:\n• \"Sort by genre\"\n• \"Group by artist\"\n• \"Recommend songs\"\n• \"Library stats\"\n• \"Find nightcore\" or any artist name!"
                    )
                }
            }
        }
    }
}
