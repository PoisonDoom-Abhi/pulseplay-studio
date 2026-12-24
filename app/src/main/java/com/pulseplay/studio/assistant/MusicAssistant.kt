package com.pulseplay.studio.assistant

import com.pulseplay.studio.data.LocalTrack
import com.pulseplay.studio.data.UserPlaylist
import java.util.Calendar
import java.util.Locale

data class AssistantMessage(
    val id: String,
    val fromAssistant: Boolean,
    val text: String,
    val actionLabel: String? = null,
    val actionType: String? = null,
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

    /**
     * Normalizes messy artist metadata like "seraphina rossi, Seraphina Rossi" or
     * "Seraphina Rossi feat. Someone" into a single clean canonical primary artist name.
     */
    fun canonicalArtistName(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isBlank() || cleaned.equals("<unknown>", true)) return "Unknown Artist"

        // Split on commas, semicolons, slashes, feat./ft., etc., and dedup case-insensitively
        val parts = cleaned
            .split(Regex("""\s*(?:,|;|/|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|&)\s*""", RegexOption.IGNORE_CASE))
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }

        val unique = LinkedHashMap<String, String>()
        for (p in parts) {
            val key = p.lowercase(Locale.ROOT)
            if (key !in unique) {
                unique[key] = toTitleCase(p)
            }
        }
        return unique.values.firstOrNull() ?: "Unknown Artist"
    }

    private fun toTitleCase(s: String): String {
        return s.split(" ").joinToString(" ") { word ->
            if (word.length <= 1) word.uppercase(Locale.ROOT)
            else if (word.all { it.isUpperCase() } && word.length <= 3) word
            else word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    fun classifyGenre(track: LocalTrack): String {
        val haystack = "${track.title} ${track.artist} ${track.albumName} ${track.folderLabel}".lowercase(Locale.ROOT)
        for ((genre, keywords) in genreKeywords) {
            if (keywords.any { haystack.contains(it) }) return genre
        }
        return "General"
    }

    fun groupByGenre(tracks: List<LocalTrack>): Map<String, List<LocalTrack>> {
        return tracks.filter { !it.isVideo }.groupBy { classifyGenre(it) }
    }

    fun groupByArtist(tracks: List<LocalTrack>): Map<String, List<LocalTrack>> {
        return tracks
            .filter { !it.isVideo }
            .groupBy { canonicalArtistName(it.artist) }
    }

    fun generateDailyPicks(
        tracks: List<LocalTrack>,
        likedPaths: Set<String>,
        playCounts: Map<String, Int>,
        limit: Int = 6
    ): List<DailyPick> {
        val audio = tracks.filter { !it.isVideo }
        if (audio.isEmpty()) return emptyList()

        val genreScores = mutableMapOf<String, Int>()
        audio.forEach { t ->
            val g = classifyGenre(t)
            val bonus = (if (t.path in likedPaths) 3 else 0) + (playCounts[t.path] ?: 0)
            genreScores[g] = (genreScores[g] ?: 0) + bonus
        }
        val topGenre = genreScores.maxByOrNull { it.value }?.key

        val cal = Calendar.getInstance()
        val daySeed = cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)
        val rng = java.util.Random(daySeed)

        val picks = mutableListOf<DailyPick>()
        val used = mutableSetOf<String>()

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

        if (topGenre != null) {
            audio.filter { it.path !in used && classifyGenre(it) == topGenre }
                .shuffled(rng)
                .take(2)
                .forEach { t ->
                    if (used.add(t.path)) picks.add(DailyPick(t, "Matches your $topGenre vibe"))
                }
        }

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
        playlists: List<UserPlaylist>,
        likedPaths: Set<String>,
        playCounts: Map<String, Int>,
        duplicateCount: Int
    ): AssistantMessage {
        val q = prompt.trim().lowercase(Locale.ROOT)
        val audio = tracks.filter { !it.isVideo }
        val id = "${System.currentTimeMillis()}"

        return when {
            // 1. Delete / Wipe / Clear / Remove Playlists commands (many natural phrasings!)
            (q.contains("delete") || q.contains("remove") || q.contains("clear") || q.contains("wipe") || q.contains("erase") || q.contains("drop") || q.contains("nuke") || q.contains("get rid")) && q.contains("playlist") -> {
                when {
                    q.contains("artist") -> {
                        val count = playlists.count { it.name.startsWith("Artist ·") }
                        AssistantMessage(
                            id, true,
                            if (count == 0) "You don't have any auto-created Artist playlists to delete."
                            else "Ready to delete all $count Artist playlist(s) (your song files stay safe).",
                            actionLabel = if (count > 0) "Delete Artist Playlists ($count)" else null,
                            actionType = if (count > 0) "delete_artist_playlists" else null
                        )
                    }
                    q.contains("genre") -> {
                        val count = playlists.count { it.name.startsWith("Genre ·") }
                        AssistantMessage(
                            id, true,
                            if (count == 0) "You don't have any auto-created Genre playlists to delete."
                            else "Ready to delete all $count Genre playlist(s) (your song files stay safe).",
                            actionLabel = if (count > 0) "Delete Genre Playlists ($count)" else null,
                            actionType = if (count > 0) "delete_genre_playlists" else null
                        )
                    }
                    else -> {
                        AssistantMessage(
                            id, true,
                            if (playlists.isEmpty()) "You have no playlists to delete right now."
                            else "Ready to delete all ${playlists.size} playlist(s). Your downloaded songs on disk will NOT be deleted.",
                            actionLabel = if (playlists.isNotEmpty()) "Delete All Playlists (${playlists.size})" else null,
                            actionType = if (playlists.isNotEmpty()) "delete_all_playlists" else null
                        )
                    }
                }
            }

            // 2. Merge / Combine / Unify / Fix duplicate artists
            q.contains("merge") || q.contains("combine") || q.contains("unify") || q.contains("multiple artist") || q.contains("fix artist") || q.contains("duplicate artist") || q.contains("same artist") || q.contains("fix name") -> {
                val mergedGroups = groupByArtist(audio)
                val preview = mergedGroups.entries.sortedByDescending { it.value.size }.take(6)
                    .joinToString("\n") { "• ${it.key}: ${it.value.size} song(s)" }
                AssistantMessage(
                    id, true,
                    "I normalized case differences & duplicate comma-separated names (e.g. \"seraphina rossi, Seraphina Rossi\" → \"Seraphina Rossi\") into ${mergedGroups.size} clean artist group(s):\n$preview\n\nTap below to merge your Artist playlists!",
                    actionLabel = "Merge Duplicate Artists",
                    actionType = "merge_artists"
                )
            }

            // 3. Delete / clean duplicate songs
            q.contains("duplicate") && (q.contains("delete") || q.contains("remove") || q.contains("clean") || q.contains("fix") || q.contains("wipe") || q.contains("kill") || q.contains("erase")) -> {
                AssistantMessage(
                    id, true,
                    if (duplicateCount == 0) "No duplicate songs found — your library is already clean!"
                    else "Found $duplicateCount duplicate song group(s). I can keep the largest/best file in each group and move the extra copies to Trash.",
                    actionLabel = if (duplicateCount > 0) "Clean Extra Copies ($duplicateCount)" else null,
                    actionType = if (duplicateCount > 0) "clean_duplicates" else null
                )
            }

            q.contains("duplicate") -> {
                AssistantMessage(
                    id, true,
                    if (duplicateCount == 0) "Your library is spotless — zero duplicate song groups found!"
                    else "Found $duplicateCount duplicate song group(s). Ask \"clean duplicates\" or tap below to move extra copies to Trash.",
                    actionLabel = if (duplicateCount > 0) "Clean Extra Copies ($duplicateCount)" else null,
                    actionType = if (duplicateCount > 0) "clean_duplicates" else null
                )
            }

            // 4. Sort by genre
            q.contains("genre") || q.contains("sort") || q.contains("organize") -> {
                val groups = groupByGenre(audio)
                val summary = if (groups.isEmpty()) "No audio tracks yet." else {
                    groups.entries.sortedByDescending { it.value.size }
                        .joinToString("\n") { "• ${it.key}: ${it.value.size} song(s)" }
                }
                AssistantMessage(
                    id, true,
                    "I scanned ${audio.size} song(s) and grouped them by genre:\n$summary",
                    actionLabel = if (groups.isNotEmpty()) "Create Genre Playlists" else null,
                    actionType = if (groups.isNotEmpty()) "sort_genre" else null
                )
            }

            // 5. Group by artist (clean canonical names!)
            q.contains("artist") -> {
                val groups = groupByArtist(audio)
                val summary = if (groups.isEmpty()) "No artists found yet." else {
                    groups.entries.sortedByDescending { it.value.size }.take(8)
                        .joinToString("\n") { "• ${it.key}: ${it.value.size} song(s)" }
                }
                AssistantMessage(
                    id, true,
                    "Found ${groups.size} clean artist(s) (merged duplicates automatically):\n$summary",
                    actionLabel = if (groups.isNotEmpty()) "Create Merged Artist Playlists" else null,
                    actionType = if (groups.isNotEmpty()) "sort_artist" else null
                )
            }

            // 6. Recommend / daily / vibe / mood / most listened
            q.contains("recommend") || q.contains("daily") || q.contains("suggest") || q.contains("pick") || q.contains("vibe") || q.contains("what should i") || q.contains("something good") || q.contains("most played") || q.contains("top song") -> {
                val picks = generateDailyPicks(audio, likedPaths, playCounts, 5)
                AssistantMessage(
                    id, true,
                    if (picks.isEmpty()) "Add a few songs first and I'll curate daily picks for you!" else "Here are your top recommended songs for today:",
                    suggestedTracks = picks.map { it.track }
                )
            }

            // 7. Stats / Who do I listen to most
            q.contains("stat") || q.contains("summary") || q.contains("info") || q.contains("how many") || q.contains("who do i listen") || q.contains("top artist") -> {
                val genres = groupByGenre(audio)
                val topGenre = genres.maxByOrNull { it.value.size }?.key ?: "None"
                val topArtist = groupByArtist(audio).maxByOrNull { it.value.size }?.key ?: "None"
                AssistantMessage(
                    id, true,
                    "Library Summary:\n• Total songs: ${audio.size}\n• Playlists: ${playlists.size}\n• Liked songs: ${likedPaths.size}\n• Top genre: $topGenre\n• Top artist: $topArtist\n• Duplicates: $duplicateCount group(s)"
                )
            }

            else -> {
                val words = q.replace(Regex("^(add|find|play|show|search)\\s+"), "").trim()
                val matches = if (words.length >= 2) {
                    audio.filter {
                        it.title.lowercase(Locale.ROOT).contains(words) ||
                            canonicalArtistName(it.artist).lowercase(Locale.ROOT).contains(words) ||
                            classifyGenre(it).lowercase(Locale.ROOT).contains(words)
                    }.take(8)
                } else emptyList()

                if (matches.isNotEmpty()) {
                    AssistantMessage(id, true, "Found ${matches.size} matching song(s) for \"$words\":", suggestedTracks = matches)
                } else {
                    AssistantMessage(
                        id, true,
                        "I understand commands like:\n• \"delete playlists\"\n• \"delete artist playlists\" / \"delete genre playlists\"\n• \"merge artists\"\n• \"clean duplicates\"\n• \"sort by genre\" / \"group by artist\"\n• \"recommend songs\" / \"stats\"\n• \"find <song or artist>\""
                    )
                }
            }
        }
    }
}
