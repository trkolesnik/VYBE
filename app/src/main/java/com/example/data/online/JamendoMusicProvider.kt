package com.example.data.online

import android.net.Uri
import com.example.BuildConfig
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineEntityType
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlineSourceType
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Jamendo API v3 provider for full-length Creative Commons music and artist-permitted downloads.
 * Requires JAMENDO_CLIENT_ID configured in AI Studio Secrets; gracefully returns disabled notice if unconfigured.
 */
class JamendoMusicProvider(
    private val clientIdProvider: () -> String = { BuildConfig.JAMENDO_CLIENT_ID },
    private val jsonFetcher: suspend (url: String) -> String = { url -> VybeNetworkClient.getString(url) },
) : MusicSourceProvider {

    override val sourceType: OnlineSourceType = OnlineSourceType.JAMENDO
    override val displayName: String = "Jamendo"

    companion object {
        private const val BASE_URL = "https://api.jamendo.com/v3.0"
        private const val MIN_FULL_DURATION_SEC = 45
    }

    @Volatile
    private var loggedMissingKey = false

    private fun validClientId(): String? {
        val raw = runCatching { clientIdProvider() }.getOrDefault("").trim()
        if (raw.isBlank() || raw.startsWith("MY_JAMENDO")) return null
        return raw
    }

    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val clientId = validClientId() ?: return emptyList()
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val url = "$BASE_URL/tracks/?client_id=$clientId&format=json&limit=$limit&search=$encoded&audioformat=mp32"
        return parseTracksResponse(jsonFetcher(url))
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<OnlineAlbumItem> {
        val clientId = validClientId() ?: return emptyList()
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val url = "$BASE_URL/albums/?client_id=$clientId&format=json&limit=$limit&namesearch=$encoded"
        return parseAlbumsResponse(jsonFetcher(url))
    }

    override suspend fun searchArtists(query: String, limit: Int): List<OnlineArtistItem> {
        val clientId = validClientId() ?: return emptyList()
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val url = "$BASE_URL/artists/?client_id=$clientId&format=json&limit=$limit&namesearch=$encoded"
        return parseArtistsResponse(jsonFetcher(url))
    }

    override suspend fun searchBundle(query: String, limit: Int): ProviderSearchBundle = coroutineScope {
        val clientId = validClientId()
        if (clientId == null) {
            if (!loggedMissingKey) {
                loggedMissingKey = true
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    errorReason = "JAMENDO_CLIENT_ID не задан",
                    message = "Источник Jamendo отключён: укажите JAMENDO_CLIENT_ID в Secrets",
                )
            }
            return@coroutineScope ProviderSearchBundle()
        }
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@coroutineScope ProviderSearchBundle()
        val encoded = Uri.encode(trimmed)
        val startMs = System.currentTimeMillis()
        val tracksUrl = "$BASE_URL/tracks/?client_id=$clientId&format=json&limit=$limit&search=$encoded&audioformat=mp32"

        val tracksTask = async { runCatching { jsonFetcher(tracksUrl) } }
        val albumsTask = async { runCatching { jsonFetcher("$BASE_URL/albums/?client_id=$clientId&format=json&limit=10&namesearch=$encoded") } }
        val artistsTask = async { runCatching { jsonFetcher("$BASE_URL/artists/?client_id=$clientId&format=json&limit=10&namesearch=$encoded") } }

        val tracksRes = tracksTask.await()
        val albumsRes = albumsTask.await()
        val artistsRes = artistsTask.await()
        val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)

        tracksRes.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            val code = (err as? HttpStatusException)?.code
            val errorType = if (code in 400..499 && code != 429) OnlineErrorType.SEARCH_ERROR else OnlineErrorType.SOURCE_UNAVAILABLE
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = tracksUrl,
                httpStatus = code,
                durationMs = durationMs,
                errorType = errorType,
                errorReason = "HTTP ${code ?: 0}: ${err.message.orEmpty()}",
                message = "Ошибка запроса Jamendo",
            )
            return@coroutineScope ProviderSearchBundle(httpStatus = code, errorType = errorType, errorMessage = "Jamendo недоступен")
        }
        albumsRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        artistsRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }

        val tracks = parseTracksResponse(tracksRes.getOrThrow())
        val albums = albumsRes.getOrNull()?.let { parseAlbumsResponse(it) }.orEmpty()
        val artists = artistsRes.getOrNull()?.let { parseArtistsResponse(it) }.orEmpty()

        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            query = trimmed,
            requestUrl = tracksUrl,
            httpStatus = 200,
            durationMs = durationMs,
            foundTracksCount = tracks.size,
            foundArtistsCount = artists.size,
            foundAlbumsCount = albums.size,
            availableFullStreamsCount = tracks.size,
            entityTypesSummary = "TRACK:${tracks.size}, ARTIST:${artists.size}, ALBUM:${albums.size}",
            message = "Поиск Jamendo выполнен",
        )
        ProviderSearchBundle(tracks = tracks, albums = albums, artists = artists, httpStatus = 200)
    }

    override suspend fun fetchTrendingTracks(limit: Int): List<Track> {
        val clientId = validClientId() ?: return emptyList()
        val url = "$BASE_URL/tracks/?client_id=$clientId&format=json&limit=$limit&order=popularity_total&audioformat=mp32"
        val startMs = System.currentTimeMillis()
        val tracks = parseTracksResponse(jsonFetcher(url))
        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            requestUrl = url,
            httpStatus = 200,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            foundTracksCount = tracks.size,
            availableFullStreamsCount = tracks.size,
            message = "Тренды Jamendo загружены",
        )
        return tracks
    }

    override suspend fun fetchAlbumTracks(albumId: String): List<Track> {
        val clientId = validClientId() ?: return emptyList()
        val cleanId = albumId.removePrefix("jamendo_alb_")
        if (cleanId.isBlank()) return emptyList()
        val url = "$BASE_URL/tracks/?client_id=$clientId&format=json&album_id=$cleanId&limit=50&audioformat=mp32"
        return parseTracksResponse(jsonFetcher(url))
    }

    override suspend fun fetchArtistTracks(artistIdOrName: String, limit: Int): List<Track> {
        val clientId = validClientId() ?: return emptyList()
        val cleanId = artistIdOrName.removePrefix("jamendo_art_")
        if (cleanId.isBlank()) return emptyList()
        val url = "$BASE_URL/tracks/?client_id=$clientId&format=json&artist_id=$cleanId&limit=$limit&audioformat=mp32"
        return parseTracksResponse(jsonFetcher(url))
    }

    fun parseTracksResponse(jsonText: String): List<Track> {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(JamendoTracksResponse.serializer(), jsonText)
        }.getOrNull() ?: return emptyList()
        return parsed.results.mapNotNull { it.toTrack() }
    }

    fun parseAlbumsResponse(jsonText: String): List<OnlineAlbumItem> {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(JamendoAlbumsResponse.serializer(), jsonText)
        }.getOrNull() ?: return emptyList()
        return parsed.results.mapNotNull { dto ->
            val title = dto.name.trim()
            val id = dto.id.trim()
            if (title.isEmpty() || id.isEmpty()) return@mapNotNull null
            OnlineAlbumItem(
                id = "jamendo_alb_$id",
                title = title,
                artist = dto.artistName.trim().ifBlank { "Jamendo" },
                artworkUrl = dto.image?.takeIf { it.startsWith("http") },
                year = dto.releaseDate?.take(4)?.toIntOrNull(),
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.JAMENDO,
                entityType = OnlineEntityType.ALBUM,
            )
        }
    }

    fun parseArtistsResponse(jsonText: String): List<OnlineArtistItem> {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(JamendoArtistsResponse.serializer(), jsonText)
        }.getOrNull() ?: return emptyList()
        return parsed.results.mapNotNull { dto ->
            val name = dto.name.trim()
            val id = dto.id.trim()
            if (name.isEmpty() || id.isEmpty()) return@mapNotNull null
            OnlineArtistItem(
                id = "jamendo_art_$id",
                name = name,
                artworkUrl = dto.image?.takeIf { it.startsWith("http") },
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.JAMENDO,
                entityType = OnlineEntityType.ARTIST,
            )
        }
    }

    private fun JamendoTrackDto.toTrack(): Track? {
        val stream = audio.trim()
        if (!stream.startsWith("http")) return null
        val trackTitle = name.trim().ifBlank { return null }
        if (duration < MIN_FULL_DURATION_SEC) return null

        val artist = artistName.trim().ifBlank { "Неизвестный исполнитель" }
        val album = albumName?.trim()?.takeIf { it.isNotEmpty() } ?: "Сингл"
        val art = (albumImage ?: image)?.takeIf { it.startsWith("http") }
        val canDownload = audiodownloadAllowed && audiodownload.trim().startsWith("http")
        val dlUrl = if (canDownload) audiodownload.trim() else null
        val stableId = OnlineTrackIdGenerator.deterministicNegativeId("jamendo_${id}_$stream")

        return Track(
            id = stableId,
            title = trackTitle,
            artist = artist,
            album = album,
            albumId = OnlineTrackIdGenerator.deterministicNegativeId("jamendo_alb_${albumId ?: id}"),
            durationMs = duration * 1000L,
            contentUri = stream,
            albumArtUri = art,
            filePath = "",
            folderName = "Онлайн • Jamendo",
            folderPath = "",
            genre = null,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = System.currentTimeMillis() / 1000L,
            year = releaseDate?.take(4)?.toIntOrNull(),
            isOnline = true,
            sourceId = sourceType.key,
            sourceTrackId = id,
            sourceName = "Jamendo • CC",
            streamUrl = stream,
            downloadUrl = dlUrl,
            isDownloadable = canDownload,
            isPreview = false,
            isFullTrack = true,
            playbackAvailability = if (canDownload) {
                PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD
            } else {
                PlaybackAvailability.FULL_STREAM_ONLY
            },
            onlineArtUrl = art,
            licenseInfo = licenseCcUrl?.takeIf { it.isNotBlank() } ?: "Jamendo Creative Commons",
        )
    }
}

@Serializable
data class JamendoTracksResponse(
    val results: List<JamendoTrackDto> = emptyList(),
)

@Serializable
data class JamendoTrackDto(
    val id: String = "",
    val name: String = "",
    val duration: Int = 0,
    @SerialName("artist_name") val artistName: String = "",
    @SerialName("album_name") val albumName: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("album_image") val albumImage: String? = null,
    val image: String? = null,
    val audio: String = "",
    val audiodownload: String = "",
    @SerialName("audiodownload_allowed") val audiodownloadAllowed: Boolean = false,
    @SerialName("license_ccurl") val licenseCcUrl: String? = null,
    @SerialName("releasedate") val releaseDate: String? = null,
)

@Serializable
data class JamendoAlbumsResponse(
    val results: List<JamendoAlbumDto> = emptyList(),
)

@Serializable
data class JamendoAlbumDto(
    val id: String = "",
    val name: String = "",
    @SerialName("artist_name") val artistName: String = "",
    val image: String? = null,
    @SerialName("releasedate") val releaseDate: String? = null,
)

@Serializable
data class JamendoArtistsResponse(
    val results: List<JamendoArtistDto> = emptyList(),
)

@Serializable
data class JamendoArtistDto(
    val id: String = "",
    val name: String = "",
    val image: String? = null,
)
