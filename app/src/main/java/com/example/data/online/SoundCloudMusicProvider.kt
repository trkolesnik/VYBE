package com.example.data.online

import android.net.Uri
import android.util.Base64
import com.example.BuildConfig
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Official SoundCloud API v1/OAuth2 provider (`https://api.soundcloud.com`).
 *
 * Uses official OAuth2 `client_credentials` token exchange via `https://secure.soundcloud.com/oauth/token`
 * with `SOUNDCLOUD_CLIENT_ID` and `SOUNDCLOUD_CLIENT_SECRET` configured via AI Studio Secrets.
 * Never scrapes undocumented client_ids or bypasses access rules; strictly enforces `access == "playable"`
 * and duration >= 45s. When credentials are absent, safely reports disabled status without faking results.
 */
class SoundCloudMusicProvider(
    private val clientIdProvider: () -> String = { BuildConfig.SOUNDCLOUD_CLIENT_ID },
    private val clientSecretProvider: () -> String = { BuildConfig.SOUNDCLOUD_CLIENT_SECRET },
    private val tokenFetcher: suspend (url: String, params: Map<String, String>, headers: Map<String, String>) -> String = { url, params, headers ->
        VybeNetworkClient.postFormDetailed(url, params, headers).body
    },
    private val apiGetFetcher: suspend (url: String, headers: Map<String, String>) -> String = { url, headers ->
        VybeNetworkClient.getString(url, headers)
    },
) : MusicSourceProvider {

    override val sourceType: OnlineSourceType = OnlineSourceType.SOUNDCLOUD
    override val displayName: String = "SoundCloud"

    companion object {
        private const val OAUTH_TOKEN_URL = "https://secure.soundcloud.com/oauth/token"
        private const val API_BASE_URL = "https://api.soundcloud.com"
        private const val MIN_FULL_DURATION_MS = 45_000L
    }

    private val tokenMutex = Mutex()

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var tokenExpiresAtMs: Long = 0L

    @Volatile
    private var loggedUnconfigured = false

    private fun validCredentials(): Pair<String, String>? {
        val id = runCatching { clientIdProvider() }.getOrDefault("").trim()
        val secret = runCatching { clientSecretProvider() }.getOrDefault("").trim()
        if (id.isBlank() || secret.isBlank() || id.startsWith("MY_SOUNDCLOUD") || secret.startsWith("MY_SOUNDCLOUD")) {
            return null
        }
        return id to secret
    }

    private suspend fun getAccessToken(): String? {
        val creds = validCredentials() ?: return null
        val now = System.currentTimeMillis()
        cachedToken?.let { token ->
            if (now < tokenExpiresAtMs - 60_000L) return token
        }
        return tokenMutex.withLock {
            val recheckNow = System.currentTimeMillis()
            cachedToken?.let { token ->
                if (recheckNow < tokenExpiresAtMs - 60_000L) return@withLock token
            }
            val encodedAuth = Base64.encodeToString(
                "${creds.first}:${creds.second}".toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP,
            )
            val body = tokenFetcher(
                OAUTH_TOKEN_URL,
                mapOf("grant_type" to "client_credentials"),
                mapOf("Authorization" to "Basic $encodedAuth"),
            )
            val parsed = VybeNetworkClient.json.decodeFromString(SoundCloudTokenResponse.serializer(), body)
            val token = parsed.accessToken.trim()
            if (token.isBlank()) return@withLock null
            cachedToken = token
            tokenExpiresAtMs = System.currentTimeMillis() + (parsed.expiresIn.coerceAtLeast(120L) * 1000L)
            token
        }
    }

    override suspend fun searchTracks(query: String, limit: Int): List<Track> =
        searchBundle(query, limit).tracks.take(limit)

    override suspend fun searchAlbums(query: String, limit: Int): List<OnlineAlbumItem> = emptyList()

    override suspend fun searchArtists(query: String, limit: Int): List<OnlineArtistItem> =
        searchBundle(query, limit).artists.take(limit)

    override suspend fun searchPlaylists(query: String, limit: Int): List<OnlinePlaylistItem> =
        searchBundle(query, limit).playlists.take(limit)

    override suspend fun searchBundle(query: String, limit: Int): ProviderSearchBundle = coroutineScope {
        if (validCredentials() == null) {
            if (!loggedUnconfigured) {
                loggedUnconfigured = true
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    errorReason = "SOUNDCLOUD_CLIENT_ID / SOUNDCLOUD_CLIENT_SECRET не настроены",
                    message = "SoundCloud отключён: требуются официальные OAuth2 credentials в Secrets",
                )
            }
            return@coroutineScope ProviderSearchBundle()
        }

        val trimmed = query.trim()
        if (trimmed.isBlank()) return@coroutineScope ProviderSearchBundle()
        val encoded = Uri.encode(trimmed)
        val startMs = System.currentTimeMillis()

        val token = try {
            getAccessToken()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val code = (t as? HttpStatusException)?.code
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = OAUTH_TOKEN_URL,
                httpStatus = code,
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorReason = "Ошибка OAuth2 SoundCloud: ${t.message}",
                message = "Не удалось авторизоваться в официальном API SoundCloud",
            )
            return@coroutineScope ProviderSearchBundle(
                httpStatus = code,
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorMessage = "SoundCloud OAuth недоступен",
            )
        }

        if (token.isNullOrBlank()) {
            return@coroutineScope ProviderSearchBundle(
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorMessage = "SoundCloud не выдал OAuth2 токен",
            )
        }

        val authHeaders = mapOf("Authorization" to "OAuth $token")
        val tracksUrl = "$API_BASE_URL/tracks?q=$encoded&access=playable&limit=$limit&linked_partitioning=true"
        val usersUrl = "$API_BASE_URL/users?q=$encoded&limit=10"
        val playlistsUrl = "$API_BASE_URL/playlists?q=$encoded&limit=10"

        val tracksTask = async { runCatching { apiGetFetcher(tracksUrl, authHeaders) } }
        val usersTask = async { runCatching { apiGetFetcher(usersUrl, authHeaders) } }
        val playlistsTask = async { runCatching { apiGetFetcher(playlistsUrl, authHeaders) } }

        val tracksRes = tracksTask.await()
        val usersRes = usersTask.await()
        val playlistsRes = playlistsTask.await()
        val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)

        tracksRes.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            val code = (err as? HttpStatusException)?.code
            if (code == 401) {
                cachedToken = null
                tokenExpiresAtMs = 0L
            }
            val errType = if (code in 400..499 && code != 401 && code != 403 && code != 429) {
                OnlineErrorType.SEARCH_ERROR
            } else {
                OnlineErrorType.SOURCE_UNAVAILABLE
            }
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = tracksUrl,
                httpStatus = code,
                durationMs = durationMs,
                errorType = errType,
                errorReason = err.message ?: "Ошибка SoundCloud API",
                message = "Ошибка запроса к SoundCloud API",
            )
            return@coroutineScope ProviderSearchBundle(
                httpStatus = code,
                errorType = errType,
                errorMessage = err.message ?: "SoundCloud недоступен",
            )
        }
        usersRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        playlistsRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }

        val rawTracksJson = tracksRes.getOrThrow()
        val parsedTracks = parsePlayableTrackDtos(rawTracksJson)
        var skippedPreview = parsedTracks.skippedPreviewCount

        // Resolve progressive HTTP audio stream URLs via official /tracks/{id}/streams endpoint
        val resolvedTracks = parsedTracks.dtos.take(10).map { dto ->
            async {
                runCatching { resolveTrackWithStream(dto, authHeaders) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
        }.awaitAll().filterNotNull()

        val artists = usersRes.getOrNull()?.let(::parseUsersResponse).orEmpty()
        val playlists = playlistsRes.getOrNull()?.let(::parsePlaylistsResponse).orEmpty()

        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            query = trimmed,
            requestUrl = tracksUrl,
            httpStatus = 200,
            durationMs = durationMs,
            foundTracksCount = resolvedTracks.size,
            foundArtistsCount = artists.size,
            foundAlbumsCount = 0,
            availableFullStreamsCount = resolvedTracks.size,
            entityTypesSummary = "TRACK:${resolvedTracks.size}, ARTIST:${artists.size}, PLAYLIST:${playlists.size}",
            excludedPreviewReason = if (skippedPreview > 0) "Исключено Preview/недоступных (<45с): $skippedPreview" else null,
            message = "Поиск SoundCloud завершён",
        )

        ProviderSearchBundle(
            tracks = resolvedTracks,
            artists = artists,
            playlists = playlists,
            httpStatus = 200,
            excludedPreviewCount = skippedPreview,
        )
    }

    override suspend fun fetchTrendingTracks(limit: Int): List<Track> = emptyList()

    override suspend fun fetchArtistTracks(artistIdOrName: String, limit: Int): List<Track> = coroutineScope {
        val cleanId = artistIdOrName.removePrefix("sc_user_")
        if (cleanId.isBlank()) return@coroutineScope emptyList()
        val token = runCatching { getAccessToken() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return@coroutineScope emptyList()
        val authHeaders = mapOf("Authorization" to "OAuth $token")
        val body = runCatching {
            apiGetFetcher("$API_BASE_URL/users/$cleanId/tracks?limit=$limit", authHeaders)
        }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return@coroutineScope emptyList()
        val parsed = parsePlayableTrackDtos(body)
        parsed.dtos.take(12).map { dto ->
            async {
                runCatching { resolveTrackWithStream(dto, authHeaders) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    override suspend fun fetchArtistProfile(artist: OnlineArtistItem): ArtistProfileBundle? = coroutineScope {
        val cleanId = artist.id.removePrefix("sc_user_")
        if (cleanId.isBlank()) return@coroutineScope null
        val token = runCatching { getAccessToken() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return@coroutineScope null
        val authHeaders = mapOf("Authorization" to "OAuth $token")
        val userTask = async { runCatching { apiGetFetcher("$API_BASE_URL/users/$cleanId", authHeaders) } }
        val tracksTask = async { fetchArtistTracks(artist.id, limit = 20) }

        val userRes = userTask.await()
        userRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        val tracks = tracksTask.await()

        val userDto = userRes.getOrNull()?.let { raw ->
            runCatching { VybeNetworkClient.json.decodeFromString(SoundCloudUserDto.serializer(), raw) }.getOrNull()
        }
        val followers = userDto?.followersCount?.takeIf { it > 0 }?.let { "$it подписчиков • SoundCloud" }
        val genres = tracks.mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotBlank() } }.distinct().take(6)
        ArtistProfileBundle(
            artist = artist.copy(
                artworkUrl = userDto?.avatarUrl?.replace("-large.", "-t500x500.") ?: artist.artworkUrl,
            ),
            bio = userDto?.description?.trim()?.takeIf { it.isNotBlank() },
            listenersLabel = followers,
            genres = genres,
            tracks = tracks,
        )
    }

    override suspend fun fetchPlaylistTracks(playlistId: String): List<Track> = coroutineScope {
        val cleanId = playlistId.removePrefix("sc_pl_")
        if (cleanId.isBlank()) return@coroutineScope emptyList()
        val token = runCatching { getAccessToken() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return@coroutineScope emptyList()
        val authHeaders = mapOf("Authorization" to "OAuth $token")
        val body = runCatching {
            apiGetFetcher("$API_BASE_URL/playlists/$cleanId/tracks", authHeaders)
        }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return@coroutineScope emptyList()
        val parsed = parsePlayableTrackDtos(body)
        parsed.dtos.take(15).map { dto ->
            async {
                runCatching { resolveTrackWithStream(dto, authHeaders) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    internal data class ParsedPlayableTracks(
        val dtos: List<SoundCloudTrackDto>,
        val skippedPreviewCount: Int,
    )

    internal fun parsePlayableTrackDtos(jsonText: String): ParsedPlayableTracks {
        val items = runCatching {
            VybeNetworkClient.json.decodeFromString(SoundCloudTrackCollectionResponse.serializer(), jsonText).collection
        }.getOrElse {
            runCatching {
                VybeNetworkClient.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SoundCloudTrackDto.serializer()), jsonText)
            }.getOrDefault(emptyList())
        }

        val playable = ArrayList<SoundCloudTrackDto>()
        var skippedPreview = 0
        for (dto in items) {
            val access = dto.access?.lowercase().orEmpty()
            val durationMs = dto.duration ?: 0L
            if (access != "playable" || dto.streamable == false || durationMs < MIN_FULL_DURATION_MS) {
                skippedPreview++
                continue
            }
            if (dto.id <= 0L || dto.title.isNullOrBlank()) continue
            playable.add(dto)
        }
        return ParsedPlayableTracks(playable, skippedPreview)
    }

    private suspend fun resolveTrackWithStream(
        dto: SoundCloudTrackDto,
        authHeaders: Map<String, String>,
    ): Track? {
        val streamsBody = apiGetFetcher("$API_BASE_URL/tracks/${dto.id}/streams", authHeaders)
        val streams = runCatching {
            VybeNetworkClient.json.decodeFromString(SoundCloudStreamsResponse.serializer(), streamsBody)
        }.getOrNull() ?: return null

        val progressiveUrl = streams.httpMp3128Url?.takeIf { it.startsWith("http") }
            ?: streams.previewMp3128Url?.takeIf { false } // explicitly never fall back to preview_mp3_128_url
            ?: return null

        if (StrictFullTrackFilter.isPreviewOrBlockedUrl(progressiveUrl)) return null

        val artist = dto.user?.username?.trim()?.ifBlank { null } ?: "SoundCloud Artist"
        val artUrl = dto.artworkUrl?.replace("-large.", "-t500x500.")
            ?: dto.user?.avatarUrl?.replace("-large.", "-t500x500.")
        val canDownload = dto.downloadable == true && !dto.downloadUrl.isNullOrBlank() && dto.downloadUrl.startsWith("http")
        val dlUrl = if (canDownload) dto.downloadUrl else null
        val stableId = OnlineTrackIdGenerator.deterministicNegativeId("sc_${dto.id}")

        return Track(
            id = stableId,
            title = dto.title.orEmpty().trim(),
            artist = artist,
            album = "Сингл",
            albumId = OnlineTrackIdGenerator.deterministicNegativeId("sc_alb_${artist.lowercase()}"),
            durationMs = dto.duration ?: 0L,
            contentUri = progressiveUrl,
            albumArtUri = artUrl,
            filePath = "",
            folderName = "Онлайн • SoundCloud",
            folderPath = "",
            genre = dto.genre,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = System.currentTimeMillis() / 1000L,
            isOnline = true,
            sourceId = sourceType.key,
            sourceTrackId = dto.id.toString(),
            sourceName = "SoundCloud",
            streamUrl = progressiveUrl,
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
            licenseInfo = dto.license ?: "SoundCloud Official Stream",
        )
    }

    internal fun parseUsersResponse(jsonText: String): List<OnlineArtistItem> {
        val users = runCatching {
            VybeNetworkClient.json.decodeFromString(SoundCloudUsersCollectionResponse.serializer(), jsonText).collection
        }.getOrElse {
            runCatching {
                VybeNetworkClient.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SoundCloudUserDto.serializer()), jsonText)
            }.getOrDefault(emptyList())
        }
        return users.mapNotNull { u ->
            val name = u.username?.trim().orEmpty()
            if (name.isEmpty() || u.id <= 0L) return@mapNotNull null
            OnlineArtistItem(
                id = "sc_user_${u.id}",
                name = name,
                artworkUrl = u.avatarUrl?.replace("-large.", "-t500x500."),
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.SOUNDCLOUD,
                entityType = OnlineEntityType.ARTIST,
            )
        }
    }

    internal fun parsePlaylistsResponse(jsonText: String): List<OnlinePlaylistItem> {
        val lists = runCatching {
            VybeNetworkClient.json.decodeFromString(SoundCloudPlaylistsCollectionResponse.serializer(), jsonText).collection
        }.getOrElse {
            runCatching {
                VybeNetworkClient.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SoundCloudPlaylistDto.serializer()), jsonText)
            }.getOrDefault(emptyList())
        }
        return lists.mapNotNull { pl ->
            val title = pl.title?.trim().orEmpty()
            if (title.isEmpty() || pl.id <= 0L) return@mapNotNull null
            OnlinePlaylistItem(
                id = "sc_pl_${pl.id}",
                title = title,
                creator = pl.user?.username?.trim().orEmpty().ifBlank { "SoundCloud" },
                artworkUrl = pl.artworkUrl?.replace("-large.", "-t500x500."),
                trackCount = pl.trackCount ?: 0,
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.SOUNDCLOUD,
                entityType = OnlineEntityType.PLAYLIST,
            )
        }
    }
}

@Serializable
data class SoundCloudTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("expires_in") val expiresIn: Long = 3600L,
)

@Serializable
data class SoundCloudTrackCollectionResponse(
    val collection: List<SoundCloudTrackDto> = emptyList(),
)

@Serializable
data class SoundCloudUsersCollectionResponse(
    val collection: List<SoundCloudUserDto> = emptyList(),
)

@Serializable
data class SoundCloudPlaylistsCollectionResponse(
    val collection: List<SoundCloudPlaylistDto> = emptyList(),
)

@Serializable
data class SoundCloudUserDto(
    val id: Long = 0L,
    val username: String? = null,
    val description: String? = null,
    @SerialName("followers_count") val followersCount: Int? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class SoundCloudTrackDto(
    val id: Long = 0L,
    val title: String? = null,
    val genre: String? = null,
    val duration: Long? = null,
    val access: String? = null,
    val streamable: Boolean? = null,
    val downloadable: Boolean? = null,
    @SerialName("download_url") val downloadUrl: String? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    val license: String? = null,
    val user: SoundCloudUserDto? = null,
)

@Serializable
data class SoundCloudStreamsResponse(
    @SerialName("http_mp3_128_url") val httpMp3128Url: String? = null,
    @SerialName("preview_mp3_128_url") val previewMp3128Url: String? = null,
)

@Serializable
data class SoundCloudPlaylistDto(
    val id: Long = 0L,
    val title: String? = null,
    @SerialName("track_count") val trackCount: Int? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    val user: SoundCloudUserDto? = null,
)
