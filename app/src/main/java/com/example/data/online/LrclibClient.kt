package com.example.data.online

import android.net.Uri
import com.example.domain.model.Track
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Legal lyrics auto-discovery client powered by LRCLIB (https://lrclib.net).
 * Strictly enforces track + artist (+ duration tolerance) matching — never queries by title alone.
 */
class LrclibClient {

    companion object {
        private const val BASE_URL = "https://lrclib.net/api"
        private val UNKNOWN_ARTISTS = setOf(
            "",
            "unknown",
            "unknown artist",
            "неизвестный исполнитель",
            "<unknown>",
            "various artists",
        )
    }

    data class LrclibMatch(
        val content: String,
        val isSynced: Boolean,
        val trackName: String,
        val artistName: String,
        val durationSec: Int,
    )

    suspend fun findLyricsForTrack(track: Track): LrclibMatch? {
        val cleanTitle = cleanTitleForMatch(track.title)
        val cleanArtist = cleanArtistForMatch(track.artist)
        if (cleanTitle.isBlank() || cleanArtist.lowercase() in UNKNOWN_ARTISTS) {
            return null
        }

        val durationSec = (track.durationMs / 1000L).toInt()
        val enforceDuration = !track.isPreview && durationSec > 15

        // Step 1: Try exact /api/get when duration is meaningful
        if (enforceDuration) {
            val getUrl = buildString {
                append("$BASE_URL/get?track_name=${Uri.encode(cleanTitle)}")
                append("&artist_name=${Uri.encode(cleanArtist)}")
                if (track.album.isNotBlank() && track.album != "Сингл" && track.album != "Неизвестный альбом") {
                    append("&album_name=${Uri.encode(track.album.trim())}")
                }
                append("&duration=$durationSec")
            }
            val exactBody = runCatching { VybeNetworkClient.getString(getUrl) }.getOrNull()
            if (!exactBody.isNullOrBlank()) {
                val dto = runCatching {
                    VybeNetworkClient.json.decodeFromString(LrclibRecordDto.serializer(), exactBody)
                }.getOrNull()
                if (dto != null) {
                    val picked = selectBestMatch(listOf(dto), cleanTitle, cleanArtist, durationSec, enforceDuration)
                    if (picked != null) return picked
                }
            }
        }

        // Step 2: Fallback to /api/search with BOTH track_name and artist_name, then validate strictly
        val searchUrl =
            "$BASE_URL/search?track_name=${Uri.encode(cleanTitle)}&artist_name=${Uri.encode(cleanArtist)}"
        val searchBody = runCatching { VybeNetworkClient.getString(searchUrl) }.getOrNull() ?: return null
        val list = runCatching {
            VybeNetworkClient.json.decodeFromString<List<LrclibRecordDto>>(searchBody)
        }.getOrNull().orEmpty()

        return selectBestMatch(list, cleanTitle, cleanArtist, durationSec, enforceDuration)
    }

    fun selectBestMatch(
        candidates: List<LrclibRecordDto>,
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Int,
        enforceDuration: Boolean,
    ): LrclibMatch? {
        val normTitle = normalize(targetTitle)
        val normArtist = normalize(targetArtist)
        if (normTitle.isBlank() || normArtist.isBlank() || normArtist in UNKNOWN_ARTISTS) return null

        val scored = candidates.mapNotNull { item ->
            val synced = item.syncedLyrics?.trim()?.takeIf { it.isNotEmpty() }
            val plain = item.plainLyrics?.trim()?.takeIf { it.isNotEmpty() }
            val chosenContent = synced ?: plain ?: return@mapNotNull null

            val candTitle = normalize(cleanTitleForMatch(item.trackName.orEmpty()))
            val candArtist = normalize(cleanArtistForMatch(item.artistName.orEmpty()))

            // Strict title match check
            val titleMatches = candTitle == normTitle ||
                (candTitle.length >= 4 && normTitle.length >= 4 && (candTitle.contains(normTitle) || normTitle.contains(candTitle)))
            if (!titleMatches) return@mapNotNull null

            // Strict artist match check (never match unrelated artist!)
            val artistMatches = candArtist == normArtist ||
                candArtist.contains(normArtist) ||
                normArtist.contains(candArtist)
            if (!artistMatches) return@mapNotNull null

            // Strict duration tolerance check when full duration is known
            val candDuration = item.duration?.toInt() ?: 0
            if (enforceDuration && candDuration > 0 && targetDurationSec > 0) {
                if (abs(candDuration - targetDurationSec) > 10) {
                    return@mapNotNull null
                }
            }

            var score = 0
            if (candTitle == normTitle) score += 50
            if (candArtist == normArtist) score += 50
            if (synced != null) score += 30
            if (enforceDuration && candDuration > 0) {
                score -= abs(candDuration - targetDurationSec)
            }
            score to LrclibMatch(
                content = chosenContent,
                isSynced = synced != null,
                trackName = item.trackName.orEmpty(),
                artistName = item.artistName.orEmpty(),
                durationSec = candDuration,
            )
        }

        return scored.maxByOrNull { it.first }?.second
    }

    internal fun cleanTitleForMatch(raw: String): String {
        return raw
            .replace(Regex("\\s*\\((feat\\.|ft\\.|featuring)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*\\[(feat\\.|ft\\.|featuring)[^]]*]", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    internal fun cleanArtistForMatch(raw: String): String {
        return raw
            .split(Regex("\\s*(feat\\.|ft\\.|&|,)\\s*", RegexOption.IGNORE_CASE))
            .firstOrNull()
            ?.trim()
            .orEmpty()
    }

    private fun normalize(text: String): String {
        return text.lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}

@Serializable
data class LrclibRecordDto(
    val id: Long = 0L,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)
