package com.example.data.online

import android.net.Uri
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlineSourceType
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Legal Open-Audio / Creative Commons & Public Domain provider backed by Internet Archive (archive.org).
 * Strictly excludes Free Music Archive (collection:freemusicarchive) and any preview/short clips (<45s).
 */
class InternetArchiveMusicProvider : MusicSourceProvider {
    override val sourceType: OnlineSourceType = OnlineSourceType.ARCHIVE
    override val displayName: String = "Internet Archive (CC)"

    companion object {
        private const val ADVANCED_SEARCH_URL = "https://archive.org/advancedsearch.php"
        private const val METADATA_URL = "https://archive.org/metadata"
    }

    override suspend fun searchTracks(query: String, limit: Int): List<Track> =
        searchBundle(query, limit).tracks

    override suspend fun searchBundle(query: String, limit: Int): ProviderSearchBundle = coroutineScope {
        val cleanQuery = query.trim().replace("\"", "")
        if (cleanQuery.isBlank()) return@coroutineScope ProviderSearchBundle()

        val searchExpr =
            "mediatype:(audio) AND (collection:(netlabels) OR collection:(opensource_audio) OR collection:(audio_music)) AND NOT collection:(freemusicarchive) AND (title:(\"$cleanQuery\") OR creator:(\"$cleanQuery\") OR album:(\"$cleanQuery\") OR subject:(\"$cleanQuery\"))"
        val encodedQ = Uri.encode(searchExpr)
        val rows = limit.coerceIn(1, 10)
        val url =
            "$ADVANCED_SEARCH_URL?q=$encodedQ&fl[]=identifier,title,creator,album,year,licenseurl,collection&sort[]=downloads+desc&rows=$rows&page=1&output=json"

        val payloadRes = runCatching { VybeNetworkClient.getDetailed(url) }
        val err = payloadRes.exceptionOrNull()
        if (err != null) {
            if (err is CancellationException) throw err
            val code = (err as? HttpStatusException)?.code
            val errorType = if (code in 400..499 && code != 429) OnlineErrorType.SEARCH_ERROR else OnlineErrorType.SOURCE_UNAVAILABLE
            val reason = err.message ?: "Internet Archive недоступен"
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = cleanQuery,
                requestUrl = url,
                httpStatus = code,
                errorType = errorType,
                errorReason = reason,
                message = "Ошибка поиска Internet Archive: $reason",
            )
            return@coroutineScope ProviderSearchBundle(
                httpStatus = code,
                errorType = errorType,
                errorMessage = reason,
            )
        }

        val payload = payloadRes.getOrThrow()
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(ArchiveSearchResponse.serializer(), payload.body)
        }.getOrNull()
        if (parsed == null) {
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = cleanQuery,
                requestUrl = url,
                httpStatus = payload.code,
                durationMs = payload.durationMs,
                errorType = OnlineErrorType.PARSE_ERROR,
                errorReason = "Ошибка разбора JSON от Internet Archive",
                message = "Ошибка разбора JSON от Internet Archive",
            )
            return@coroutineScope ProviderSearchBundle(
                httpStatus = payload.code,
                errorType = OnlineErrorType.PARSE_ERROR,
                errorMessage = "Ошибка разбора ответа Internet Archive",
            )
        }

        val docs = parsed.response?.docs.orEmpty()
            .filter { !it.identifier.isNullOrBlank() && !isExcludedFmaDoc(it) }
        val tracks = docs.take(8).map { doc ->
            async {
                runCatching { fetchFirstAudioTrack(doc) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
        }.awaitAll().filterNotNull()

        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            query = cleanQuery,
            requestUrl = url,
            httpStatus = payload.code,
            durationMs = payload.durationMs,
            foundTracksCount = tracks.size,
            foundArtistsCount = 0,
            foundAlbumsCount = 0,
            availableFullStreamsCount = tracks.size,
            entityTypesSummary = "TRACK:${tracks.size}",
            message = "Поиск Internet Archive завершён",
        )

        ProviderSearchBundle(
            tracks = tracks,
            httpStatus = payload.code,
        )
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<OnlineAlbumItem> = emptyList()

    override suspend fun searchArtists(query: String, limit: Int): List<OnlineArtistItem> = emptyList()

    override suspend fun fetchTrendingTracks(limit: Int): List<Track> = coroutineScope {
        val searchExpr =
            "mediatype:(audio) AND (collection:(netlabels) OR collection:(opensource_audio)) AND NOT collection:(freemusicarchive)"
        val encodedQ = Uri.encode(searchExpr)
        val rows = limit.coerceIn(1, 8)
        val url =
            "$ADVANCED_SEARCH_URL?q=$encodedQ&fl[]=identifier,title,creator,album,year,licenseurl,collection&sort[]=downloads+desc&rows=$rows&page=1&output=json"
        val payloadRes = runCatching { VybeNetworkClient.getDetailed(url) }
        val err = payloadRes.exceptionOrNull()
        if (err != null) {
            if (err is CancellationException) throw err
            return@coroutineScope emptyList()
        }
        val payload = payloadRes.getOrThrow()
        val docs = parseSearchDocs(payload.body)
        val tracks = docs.take(6).map { doc ->
            async {
                runCatching { fetchFirstAudioTrack(doc) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
        }.awaitAll().filterNotNull()
        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            requestUrl = url,
            httpStatus = payload.code,
            durationMs = payload.durationMs,
            foundTracksCount = tracks.size,
            availableFullStreamsCount = tracks.size,
            entityTypesSummary = "TRACK:${tracks.size}",
            message = "Загружены тренды Internet Archive",
        )
        tracks
    }

    fun parseSearchDocs(jsonText: String): List<ArchiveSearchDoc> {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(ArchiveSearchResponse.serializer(), jsonText)
        }.getOrNull() ?: return emptyList()
        return parsed.response?.docs.orEmpty()
            .filter { !it.identifier.isNullOrBlank() && !isExcludedFmaDoc(it) }
    }

    fun parseTrackFromFilesMetadata(
        doc: ArchiveSearchDoc,
        metadataJson: String,
    ): Track? {
        if (isExcludedFmaDoc(doc)) return null
        val identifier = doc.identifier?.trim()?.ifBlank { null } ?: return null
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(ArchiveFilesResponse.serializer(), metadataJson)
        }.getOrNull() ?: return null

        val files = parsed.result
        val audioFile = files
            .filter { file ->
                val name = file.name.lowercase()
                val isSupportedAudio = name.endsWith(".mp3") || name.endsWith(".ogg") || name.endsWith(".m4a") || name.endsWith(".flac")
                val isPreviewClip = name.contains("preview") || name.contains("sample") || name.contains("_30s") || name.contains("_15s") || name.contains("demo")
                val isFmaFile = name.contains("freemusicarchive")
                val lenSec = file.length?.toDoubleOrNull()?.toLong() ?: -1L
                val isTooShort = lenSec in 0L..44L
                isSupportedAudio && !isPreviewClip && !isFmaFile && !isTooShort
            }
            .sortedByDescending { file ->
                val fmt = file.name.lowercase()
                when {
                    fmt.endsWith(".mp3") -> 3
                    fmt.endsWith(".m4a") -> 2
                    fmt.endsWith(".ogg") -> 1
                    else -> 0
                }
            }
            .firstOrNull() ?: return null

        val encodedFileName = Uri.encode(audioFile.name).replace("%2F", "/")
        val fileUrl = "https://archive.org/download/$identifier/$encodedFileName"
        val artUrl = "https://archive.org/services/img/$identifier"

        val title = audioFile.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: audioFile.name.substringBeforeLast('.')
        val artist = audioFile.artist?.trim()?.takeIf { it.isNotEmpty() && !containsFmaMarker(it) }
            ?: doc.creator?.trim()?.takeIf { it.isNotEmpty() && !containsFmaMarker(it) }
            ?: "Неизвестный исполнитель"
        val album = audioFile.album?.trim()?.takeIf { it.isNotEmpty() && !containsFmaMarker(it) }
            ?: doc.album?.trim()?.takeIf { it.isNotEmpty() && !containsFmaMarker(it) }
            ?: "Open Audio (CC)"

        if (containsFmaMarker(title)) return null

        val durationSec = audioFile.length?.toDoubleOrNull()?.toLong()?.coerceAtLeast(0L) ?: 0L
        if (durationSec in 1L until 45L) return null
        val sizeBytes = audioFile.size?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val ext = audioFile.name.substringAfterLast('.', "MP3").uppercase()
        val stableId = OnlineTrackIdGenerator.deterministicNegativeId("archive_${identifier}_${audioFile.name}")

        return Track(
            id = stableId,
            title = title,
            artist = artist,
            album = album,
            albumId = OnlineTrackIdGenerator.deterministicNegativeId("archive_alb_$identifier"),
            durationMs = durationSec * 1000L,
            contentUri = fileUrl,
            albumArtUri = artUrl,
            filePath = "",
            folderName = "Онлайн • Open Audio",
            folderPath = "",
            genre = null,
            sizeBytes = sizeBytes,
            format = ext,
            dateAddedSec = System.currentTimeMillis() / 1000L,
            year = doc.year?.take(4)?.toIntOrNull(),
            isOnline = true,
            sourceId = sourceType.key,
            sourceTrackId = identifier,
            sourceName = "Internet Archive • CC",
            streamUrl = fileUrl,
            downloadUrl = fileUrl,
            isDownloadable = true,
            isPreview = false,
            isFullTrack = true,
            playbackAvailability = PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD,
            onlineArtUrl = artUrl,
            licenseInfo = doc.licenseurl?.takeIf { it.isNotBlank() } ?: "Creative Commons / Public Domain",
        )
    }

    private fun isExcludedFmaDoc(doc: ArchiveSearchDoc): Boolean {
        if (containsFmaMarker(doc.identifier) || containsFmaMarker(doc.creator) || containsFmaMarker(doc.title) || containsFmaMarker(doc.album)) {
            return true
        }
        val col = doc.collection ?: return false
        return when (col) {
            is JsonPrimitive -> containsFmaMarker(col.contentOrNull)
            is JsonArray -> col.any { (it as? JsonPrimitive)?.contentOrNull?.let(::containsFmaMarker) == true }
            else -> containsFmaMarker(col.toString())
        }
    }

    private fun containsFmaMarker(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val lower = value.lowercase()
        return lower.contains("freemusicarchive") || lower.contains("free music archive")
    }

    private suspend fun fetchFirstAudioTrack(doc: ArchiveSearchDoc): Track? {
        val identifier = doc.identifier?.trim()?.ifBlank { null } ?: return null
        val metaJson = VybeNetworkClient.getString("$METADATA_URL/$identifier/files")
        return parseTrackFromFilesMetadata(doc, metaJson)
    }
}

@Serializable
data class ArchiveSearchResponse(
    val response: ArchiveSearchBody? = null,
)

@Serializable
data class ArchiveSearchBody(
    val docs: List<ArchiveSearchDoc> = emptyList(),
)

@Serializable
data class ArchiveSearchDoc(
    val identifier: String? = null,
    val title: String? = null,
    val creator: String? = null,
    val album: String? = null,
    val year: String? = null,
    val licenseurl: String? = null,
    val collection: JsonElement? = null,
)

@Serializable
data class ArchiveFilesResponse(
    val result: List<ArchiveFileDto> = emptyList(),
)

@Serializable
data class ArchiveFileDto(
    val name: String = "",
    val format: String? = null,
    val size: String? = null,
    val length: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
)
