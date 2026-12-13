package com.example.data.online

import android.net.Uri
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineEntityType
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSourceType
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Keyless public REST provider for Audius (https://api.audius.co/v1).
 * Separates Tracks, Artists, Albums (is_album=true), and Playlists (is_album=false).
 * Only full non-gated available tracks >= 45s are returned.
 */
class AudiusMusicProvider(
    private val jsonFetcher: suspend (url: String) -> String = { url -> VybeNetworkClient.getString(url) },
) : MusicSourceProvider {

    override val sourceType: OnlineSourceType = OnlineSourceType.AUDIUS
    override val displayName: String = "Audius"

    companion object {
        private const val BASE_URL = "https://api.audius.co/v1"
        private const val APP_NAME = "VYBE"
        private const val MIN_FULL_DURATION_SEC = 45
    }

    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val body = jsonFetcher("$BASE_URL/tracks/search?query=$encoded&limit=$limit&app_name=$APP_NAME")
        return parseTracksResponse(body)
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<OnlineAlbumItem> {
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val body = jsonFetcher("$BASE_URL/playlists/search?query=$encoded&limit=$limit&app_name=$APP_NAME")
        return parsePlaylistsResponse(body).albums
    }

    override suspend fun searchArtists(query: String, limit: Int): List<OnlineArtistItem> {
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val body = jsonFetcher("$BASE_URL/users/search?query=$encoded&limit=$limit&app_name=$APP_NAME")
        return parseUsersAsArtists(body)
    }

    override suspend fun searchPlaylists(query: String, limit: Int): List<OnlinePlaylistItem> {
        val encoded = Uri.encode(query.trim())
        if (encoded.isBlank()) return emptyList()
        val body = jsonFetcher("$BASE_URL/playlists/search?query=$encoded&limit=$limit&app_name=$APP_NAME")
        return parsePlaylistsResponse(body).playlists
    }

    override suspend fun searchBundle(query: String, limit: Int): ProviderSearchBundle = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@coroutineScope ProviderSearchBundle()
        val encoded = Uri.encode(trimmed)
        val startMs = System.currentTimeMillis()
        val tracksUrl = "$BASE_URL/tracks/search?query=$encoded&limit=$limit&app_name=$APP_NAME"

        val tracksTask = async { runCatching { jsonFetcher(tracksUrl) } }
        val playlistsTask = async { runCatching { jsonFetcher("$BASE_URL/playlists/search?query=$encoded&limit=12&app_name=$APP_NAME") } }
        val usersTask = async { runCatching { jsonFetcher("$BASE_URL/users/search?query=$encoded&limit=10&app_name=$APP_NAME") } }

        val tracksRes = tracksTask.await()
        val playlistsRes = playlistsTask.await()
        val usersRes = usersTask.await()
        val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)

        tracksRes.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            val httpCode = (err as? HttpStatusException)?.code
            val errorType = if (httpCode in 400..499 && httpCode != 429) {
                OnlineErrorType.SEARCH_ERROR
            } else {
                OnlineErrorType.SOURCE_UNAVAILABLE
            }
            val reason = err.message ?: "Audius временно недоступен"
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = tracksUrl,
                httpStatus = httpCode,
                durationMs = durationMs,
                errorType = errorType,
                errorReason = reason,
                message = "Ошибка запроса Audius: $reason",
            )
            return@coroutineScope ProviderSearchBundle(
                httpStatus = httpCode,
                errorType = errorType,
                errorMessage = reason,
            )
        }
        playlistsRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        usersRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }

        val tracksBody = tracksRes.getOrThrow()
        val parsedTracksDto = runCatching {
            VybeNetworkClient.json.decodeFromString(AudiusTrackListResponse.serializer(), tracksBody)
        }.getOrNull()
        if (parsedTracksDto == null) {
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = tracksUrl,
                httpStatus = 200,
                durationMs = durationMs,
                errorType = OnlineErrorType.PARSE_ERROR,
                errorReason = "Не удалось разобрать JSON-ответ Audius",
                message = "Не удалось разобрать JSON-ответ Audius",
            )
            return@coroutineScope ProviderSearchBundle(
                httpStatus = 200,
                errorType = OnlineErrorType.PARSE_ERROR,
                errorMessage = "Ошибка разбора JSON от Audius",
            )
        }

        val tracks = mutableListOf<Track>()
        var skippedShort = 0
        for (dto in parsedTracksDto.data) {
            if ((dto.duration ?: 0) in 1 until MIN_FULL_DURATION_SEC) {
                skippedShort++
            }
            dto.toTrack()?.let { tracks.add(it) }
        }

        val plParsed = playlistsRes.getOrNull()?.let { parsePlaylistsResponse(it) } ?: ParsedCollections()
        val artists = usersRes.getOrNull()?.let { parseUsersAsArtists(it) }.orEmpty()

        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            query = trimmed,
            requestUrl = tracksUrl,
            httpStatus = 200,
            durationMs = durationMs,
            foundTracksCount = tracks.size,
            foundArtistsCount = artists.size,
            foundAlbumsCount = plParsed.albums.size,
            availableFullStreamsCount = tracks.size,
            entityTypesSummary = "TRACK:${tracks.size}, ARTIST:${artists.size}, ALBUM:${plParsed.albums.size}, PLAYLIST:${plParsed.playlists.size}",
            excludedPreviewReason = if (skippedShort > 0) "Исключено коротких (<45с): $skippedShort" else null,
            message = "Поиск Audius выполнен успешно",
        )

        ProviderSearchBundle(
            tracks = tracks,
            albums = plParsed.albums,
            artists = artists,
            playlists = plParsed.playlists,
            httpStatus = 200,
            excludedPreviewCount = skippedShort,
        )
    }

    override suspend fun fetchTrendingTracks(limit: Int): List<Track> {
        val url = "$BASE_URL/tracks/trending?limit=$limit&app_name=$APP_NAME"
        val startMs = System.currentTimeMillis()
        val body = jsonFetcher(url)
        val tracks = parseTracksResponse(body)
        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            requestUrl = url,
            httpStatus = 200,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            foundTracksCount = tracks.size,
            availableFullStreamsCount = tracks.size,
            entityTypesSummary = "TRACK:${tracks.size}",
            message = "Загружены тренды Audius",
        )
        return tracks
    }

    override suspend fun fetchAlbumTracks(albumId: String): List<Track> {
        val cleanId = albumId.removePrefix("audius_pl_").removePrefix("audius_alb_")
        if (cleanId.isBlank()) return emptyList()
        val body = jsonFetcher("$BASE_URL/playlists/$cleanId/tracks?app_name=$APP_NAME")
        return parseTracksResponse(body)
    }

    override suspend fun fetchPlaylistTracks(playlistId: String): List<Track> = fetchAlbumTracks(playlistId)

    override suspend fun fetchArtistTracks(artistIdOrName: String, limit: Int): List<Track> {
        val cleanId = artistIdOrName.removePrefix("audius_user_")
        if (cleanId.isBlank()) return emptyList()
        val body = jsonFetcher("$BASE_URL/users/$cleanId/tracks?limit=$limit&app_name=$APP_NAME")
        return parseTracksResponse(body)
    }

    override suspend fun fetchArtistProfile(artist: OnlineArtistItem): ArtistProfileBundle? = coroutineScope {
        val cleanId = artist.id.removePrefix("audius_user_")
        if (cleanId.isBlank()) return@coroutineScope null
        val userTask = async { runCatching { jsonFetcher("$BASE_URL/users/$cleanId?app_name=$APP_NAME") } }
        val tracksTask = async { runCatching { jsonFetcher("$BASE_URL/users/$cleanId/tracks?limit=30&app_name=$APP_NAME") } }
        val playlistsTask = async { runCatching { jsonFetcher("$BASE_URL/users/$cleanId/albums?app_name=$APP_NAME") } }

        val userRes = userTask.await()
        val tracksRes = tracksTask.await()
        val albumsRes = playlistsTask.await()

        userRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        tracksRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        albumsRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }

        val userDto = userRes.getOrNull()?.let { raw ->
            runCatching { VybeNetworkClient.json.decodeFromString(AudiusSingleUserResponse.serializer(), raw).data }.getOrNull()
        }
        val tracks = tracksRes.getOrNull()?.let { parseTracksResponse(it) }.orEmpty()
        val albums = albumsRes.getOrNull()?.let { parsePlaylistsResponse(it).albums }.orEmpty()
        val genres = tracks.mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotBlank() } }.distinct().take(6)

        val topGenre = genres.firstOrNull()
        val similarArtists = if (topGenre != null) {
            runCatching {
                val encoded = Uri.encode(topGenre)
                val relBody = jsonFetcher("$BASE_URL/tracks/search?query=$encoded&limit=15&app_name=$APP_NAME")
                parseTracksResponse(relBody)
                    .mapNotNull { t ->
                        val normSelf = StrictFullTrackFilter.normalizeForCompare(artist.name)
                        if (StrictFullTrackFilter.normalizeForCompare(t.artist) == normSelf) null
                        else OnlineArtistItem(
                            id = "audius_q_${Uri.encode(t.artist)}",
                            name = t.artist,
                            artworkUrl = t.onlineArtUrl,
                            genre = t.genre,
                            sourceId = sourceType.key,
                            sourceName = displayName,
                            sourceType = OnlineSourceType.AUDIUS,
                            entityType = OnlineEntityType.ARTIST,
                        )
                    }
                    .distinctBy { StrictFullTrackFilter.normalizeForCompare(it.name) }
                    .take(8)
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val followersLabel = userDto?.followerCount?.takeIf { it > 0 }?.let { "$it подписчиков • Audius" }
        ArtistProfileBundle(
            artist = artist.copy(
                artworkUrl = userDto?.profilePicture?.bestUrl() ?: artist.artworkUrl ?: tracks.firstOrNull()?.onlineArtUrl,
            ),
            bio = userDto?.bio?.trim()?.takeIf { it.isNotBlank() },
            listenersLabel = followersLabel,
            genres = genres,
            tracks = tracks,
            albums = albums,
            similarArtists = similarArtists,
        )
    }

    fun parseTracksResponse(jsonText: String): List<Track> {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(AudiusTrackListResponse.serializer(), jsonText)
        }.getOrNull() ?: return emptyList()
        return parsed.data.mapNotNull { it.toTrack() }
    }

    private data class ParsedCollections(
        val albums: List<OnlineAlbumItem> = emptyList(),
        val playlists: List<OnlinePlaylistItem> = emptyList(),
    )

    private fun parsePlaylistsResponse(jsonText: String): ParsedCollections {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(AudiusPlaylistListResponse.serializer(), jsonText)
        }.getOrNull() ?: return ParsedCollections()

        val albums = mutableListOf<OnlineAlbumItem>()
        val playlists = mutableListOf<OnlinePlaylistItem>()

        for (pl in parsed.data) {
            val title = pl.playlistName?.trim().orEmpty()
            val id = pl.id?.trim().orEmpty()
            if (title.isEmpty() || id.isEmpty()) continue
            val owner = pl.user?.name?.trim().orEmpty().ifBlank { "Audius" }
            val art = pl.artwork?.bestUrl()
            val count = pl.trackCount ?: 0

            if (pl.isAlbum == true) {
                albums.add(
                    OnlineAlbumItem(
                        id = "audius_alb_$id",
                        title = title,
                        artist = owner,
                        artworkUrl = art,
                        trackCount = count,
                        sourceId = sourceType.key,
                        sourceName = displayName,
                        sourceType = OnlineSourceType.AUDIUS,
                        entityType = OnlineEntityType.ALBUM,
                    ),
                )
            } else {
                playlists.add(
                    OnlinePlaylistItem(
                        id = "audius_pl_$id",
                        title = title,
                        creator = owner,
                        artworkUrl = art,
                        trackCount = count,
                        sourceId = sourceType.key,
                        sourceName = displayName,
                        sourceType = OnlineSourceType.AUDIUS,
                        entityType = OnlineEntityType.PLAYLIST,
                    ),
                )
            }
        }
        return ParsedCollections(albums = albums, playlists = playlists)
    }

    fun parsePlaylistsAsAlbums(jsonText: String): List<OnlineAlbumItem> = parsePlaylistsResponse(jsonText).albums

    fun parseUsersAsArtists(jsonText: String): List<OnlineArtistItem> {
        val parsed = runCatching {
            VybeNetworkClient.json.decodeFromString(AudiusUserListResponse.serializer(), jsonText)
        }.getOrNull() ?: return emptyList()
        return parsed.data.mapNotNull { user ->
            val name = user.name?.trim().orEmpty()
            val id = user.id?.trim().orEmpty()
            if (name.isEmpty() || id.isEmpty()) return@mapNotNull null
            OnlineArtistItem(
                id = "audius_user_$id",
                name = name,
                artworkUrl = user.profilePicture?.bestUrl(),
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.AUDIUS,
                entityType = OnlineEntityType.ARTIST,
            )
        }
    }

    private fun AudiusTrackDto.toTrack(): Track? {
        if (isUnlisted == true || isStreamGated == true || isAvailable == false) return null
        val trackId = id?.trim()?.ifBlank { null } ?: return null
        val trackTitle = title?.trim()?.ifBlank { null } ?: return null
        val durationSec = duration ?: 0
        if (durationSec < MIN_FULL_DURATION_SEC) return null

        val artistName = user?.name?.trim()?.ifBlank { null }
            ?: user?.handle?.trim()?.ifBlank { null }
            ?: "Неизвестный исполнитель"
        val streamUrl = "$BASE_URL/tracks/$trackId/stream?app_name=$APP_NAME"
        val canDownload = isDownloadable == true || downloadable == true
        val dlUrl = if (canDownload) "$BASE_URL/tracks/$trackId/download?app_name=$APP_NAME" else null
        val artUrl = artwork?.bestUrl() ?: user?.profilePicture?.bestUrl()

        val stableId = OnlineTrackIdGenerator.deterministicNegativeId("audius_$trackId")
        val year = releaseDate?.take(4)?.toIntOrNull()

        return Track(
            id = stableId,
            title = trackTitle,
            artist = artistName,
            album = "Сингл",
            albumId = OnlineTrackIdGenerator.deterministicNegativeId("audius_alb_$artistName"),
            durationMs = durationSec * 1000L,
            contentUri = streamUrl,
            albumArtUri = artUrl,
            filePath = "",
            folderName = "Онлайн • Audius",
            folderPath = "",
            genre = genre,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = System.currentTimeMillis() / 1000L,
            year = year,
            isOnline = true,
            sourceId = sourceType.key,
            sourceTrackId = trackId,
            sourceName = "Audius",
            streamUrl = streamUrl,
            downloadUrl = dlUrl,
            isDownloadable = canDownload,
            isPreview = false,
            isFullTrack = true,
            playbackAvailability = if (canDownload) {
                PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD
            } else {
                PlaybackAvailability.FULL_STREAM_ONLY
            },
            onlineArtUrl = artUrl,
            licenseInfo = if (canDownload) {
                "Audius • Полный трек (загрузка разрешена автором)"
            } else {
                "Audius • Полный поток (только прослушивание)"
            },
        )
    }
}

@Serializable
data class AudiusArtworkDto(
    @SerialName("1000x1000") val x1000: String? = null,
    @SerialName("480x480") val x480: String? = null,
    @SerialName("150x150") val x150: String? = null,
    val large: String? = null,
    val medium: String? = null,
    val small: String? = null,
) {
    fun bestUrl(): String? = x480 ?: x1000 ?: large ?: medium ?: x150 ?: small
}

@Serializable
data class AudiusUserDto(
    val id: String? = null,
    val name: String? = null,
    val handle: String? = null,
    val bio: String? = null,
    @SerialName("follower_count") val followerCount: Int? = null,
    @SerialName("profile_picture") val profilePicture: AudiusArtworkDto? = null,
)

@Serializable
data class AudiusSingleUserResponse(
    val data: AudiusUserDto? = null,
)

@Serializable
data class AudiusTrackDto(
    val id: String? = null,
    val title: String? = null,
    val genre: String? = null,
    val duration: Int? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("is_unlisted") val isUnlisted: Boolean? = null,
    @SerialName("is_stream_gated") val isStreamGated: Boolean? = null,
    @SerialName("is_available") val isAvailable: Boolean? = null,
    @SerialName("is_downloadable") val isDownloadable: Boolean? = null,
    val downloadable: Boolean? = null,
    val artwork: AudiusArtworkDto? = null,
    val user: AudiusUserDto? = null,
)

@Serializable
data class AudiusTrackListResponse(
    val data: List<AudiusTrackDto> = emptyList(),
)

@Serializable
data class AudiusUserListResponse(
    val data: List<AudiusUserDto> = emptyList(),
)

@Serializable
data class AudiusPlaylistDto(
    val id: String? = null,
    @SerialName("playlist_name") val playlistName: String? = null,
    @SerialName("track_count") val trackCount: Int? = null,
    @SerialName("is_album") val isAlbum: Boolean? = null,
    val artwork: AudiusArtworkDto? = null,
    val user: AudiusUserDto? = null,
)

@Serializable
data class AudiusPlaylistListResponse(
    val data: List<AudiusPlaylistDto> = emptyList(),
)
