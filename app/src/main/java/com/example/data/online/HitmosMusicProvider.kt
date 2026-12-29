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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Priority #1 Music Source Provider for Hitmos.fm (https://hitmos.fm/ -> https://rus.hitmos.fm/).
 *
 * Supports both:
 * 1. Modern Next.js App Router Flight RSC payloads (`self.__next_f.push([1,"..."])`), where search results,
 *    artist/album/collection pages, and home charts expose structured JSON track `list` arrays plus
 *    `search_artists`, `search_albums`, and `search_collections` card sections (ignoring SSR sidebar noise).
 * 2. Classic `data-musmeta` / `.tracks__item` DOM markup as a secondary fallback.
 *
 * Strictly excludes hitmoz.com, rejects <45s previews/non-audio page URLs, preserves CancellationException,
 * and emits detailed sanitized diagnostics.
 */
class HitmosMusicProvider private constructor(
    private val detailedFetcher: suspend (url: String, referer: String) -> HttpResponsePayload,
    private val _marker: Boolean,
) : MusicSourceProvider {

    constructor() : this(
        detailedFetcher = { url, ref -> VybeNetworkClient.getHtmlDetailed(url, referer = ref) },
        _marker = true,
    )

    constructor(htmlFetcher: suspend (url: String, referer: String) -> String) : this(
        detailedFetcher = { url, ref ->
            val startMs = System.currentTimeMillis()
            val body = htmlFetcher(url, ref)
            HttpResponsePayload(
                code = if (body.isNotBlank()) 200 else 503,
                body = body,
                finalUrl = url,
                contentType = "text/html",
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            )
        },
        _marker = false,
    )

    override val sourceType: OnlineSourceType = OnlineSourceType.HITMOS
    override val displayName: String = "Каталог"

    companion object {
        val MIRROR_HOSTS = listOf(
            "https://hitmos.fm",
            "https://rus.hitmos.fm",
        )
        private const val MIN_FULL_DURATION_MS = 45_000L

        fun withDetailedFetcher(
            detailedFetcher: suspend (url: String, referer: String) -> HttpResponsePayload,
        ): HitmosMusicProvider = HitmosMusicProvider(detailedFetcher, true)
    }

    override suspend fun searchTracks(query: String, limit: Int): List<Track> =
        searchBundle(query, limit).tracks.take(limit)

    override suspend fun searchAlbums(query: String, limit: Int): List<OnlineAlbumItem> =
        searchBundle(query, limit).albums.take(limit)

    override suspend fun searchArtists(query: String, limit: Int): List<OnlineArtistItem> =
        searchBundle(query, limit).artists.take(limit)

    override suspend fun searchPlaylists(query: String, limit: Int): List<OnlinePlaylistItem> =
        searchBundle(query, limit).playlists.take(limit)

    override suspend fun searchBundle(query: String, limit: Int): ProviderSearchBundle {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return ProviderSearchBundle()
        val encoded = Uri.encode(trimmed)

        var lastHttpStatus: Int? = null
        var lastErrorType: OnlineErrorType? = null
        var lastErrorMessage: String? = null

        for (host in MIRROR_HOSTS) {
            val url = "$host/search?q=$encoded"
            val payloadResult = runCatching { detailedFetcher(url, "$host/") }
            val err = payloadResult.exceptionOrNull()
            if (err != null) {
                if (err is CancellationException) throw err
                lastHttpStatus = (err as? HttpStatusException)?.code
                lastErrorType = classifyHttpError(lastHttpStatus)
                lastErrorMessage = err.message ?: "Не удалось подключиться к $host"
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = trimmed,
                    requestUrl = url,
                    httpStatus = lastHttpStatus,
                    errorType = lastErrorType,
                    errorReason = lastErrorMessage,
                    message = "Ошибка запроса к $host: $lastErrorMessage",
                )
                continue
            }

            val payload = payloadResult.getOrThrow()
            lastHttpStatus = payload.code
            val html = payload.body
            val resolvedUrl = payload.finalUrl.ifBlank { url }
            if (html.isBlank()) {
                lastErrorType = OnlineErrorType.SOURCE_UNAVAILABLE
                lastErrorMessage = "Пустой ответ от $host"
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = trimmed,
                    requestUrl = resolvedUrl,
                    httpStatus = payload.code,
                    durationMs = payload.durationMs,
                    errorType = lastErrorType,
                    errorReason = lastErrorMessage,
                    message = "Пустой HTML-ответ от $host",
                )
                continue
            }

            if (looksLikeBotChallengeOrErrorPage(html)) {
                lastErrorType = OnlineErrorType.SOURCE_UNAVAILABLE
                lastErrorMessage = "Источник $host вернул страницу защиты/ограничения"
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = trimmed,
                    requestUrl = resolvedUrl,
                    httpStatus = payload.code,
                    durationMs = payload.durationMs,
                    errorType = lastErrorType,
                    errorReason = lastErrorMessage,
                    message = "Страница защиты/ограничения от $host",
                )
                continue
            }

            val resolvedOrigin = extractOrigin(resolvedUrl) ?: host
            val flightPayload = extractNextFlightPayload(html)
            val hasFlight = flightPayload.isNotBlank()

            val flightTracksOutcome = if (hasFlight) {
                parseTracksFromFlight(
                    flightText = flightPayload,
                    baseOrigin = resolvedOrigin,
                    preferSearchTracksSection = true,
                    onlyPrimaryList = false,
                )
            } else {
                ParseTracksOutcome(emptyList(), 0, 0)
            }

            val htmlTracksOutcome = if (flightTracksOutcome.tracks.isEmpty()) {
                parseTracksDetailedFromDom(html, resolvedOrigin)
            } else {
                ParseTracksOutcome(emptyList(), 0, 0)
            }

            val combinedRawTracks = deduplicateTrackList(flightTracksOutcome.tracks + htmlTracksOutcome.tracks)
            val tracks = combinedRawTracks.take(limit)
            val skippedShort = flightTracksOutcome.skippedShortCount + htmlTracksOutcome.skippedShortCount
            val skippedNoStream = flightTracksOutcome.skippedNoStreamCount + htmlTracksOutcome.skippedNoStreamCount

            val flightArtists = if (hasFlight) parseArtistsFromFlight(flightPayload, resolvedOrigin) else emptyList()
            val artists = when {
                flightArtists.isNotEmpty() -> flightArtists
                !hasFlight -> parseArtistsFromHtml(html, resolvedOrigin)
                else -> emptyList()
            }.ifEmpty {
                tracks.distinctBy { it.artist.lowercase() }
                    .map { t ->
                        OnlineArtistItem(
                            id = "hitmos_artist_q_${Uri.encode(t.artist)}",
                            name = t.artist,
                            artworkUrl = t.onlineArtUrl,
                            sourceId = sourceType.key,
                            sourceName = displayName,
                            sourceType = OnlineSourceType.HITMOS,
                            entityType = OnlineEntityType.ARTIST,
                        )
                    }
            }

            val flightAlbums = if (hasFlight) parseAlbumsFromFlight(flightPayload, resolvedOrigin) else emptyList()
            val explicitAlbums = when {
                flightAlbums.isNotEmpty() -> flightAlbums
                !hasFlight -> parseAlbumsFromHtml(html, resolvedOrigin)
                else -> emptyList()
            }
            val derivedAlbums = if (explicitAlbums.isEmpty() && tracks.isNotEmpty()) {
                tracks.filter { !it.album.equals("Сингл", ignoreCase = true) }
                    .distinctBy { "${it.album.lowercase()}|${it.artist.lowercase()}" }
                    .map { t ->
                        OnlineAlbumItem(
                            id = "hitmos_q_${Uri.encode("${t.artist} ${t.album}")}",
                            title = t.album,
                            artist = t.artist,
                            artworkUrl = t.onlineArtUrl,
                            sourceId = sourceType.key,
                            sourceName = displayName,
                            sourceType = OnlineSourceType.HITMOS,
                            entityType = OnlineEntityType.ALBUM,
                        )
                    }
            } else {
                explicitAlbums
            }

            val flightPlaylists = if (hasFlight) parseCollectionsFromFlight(flightPayload, resolvedOrigin) else emptyList()
            val playlists = when {
                flightPlaylists.isNotEmpty() -> flightPlaylists
                !hasFlight -> parsePlaylistsFromHtml(html, resolvedOrigin)
                else -> emptyList()
            }

            val hasHitmosMarkup = hasFlight ||
                html.contains("tracks__list", ignoreCase = true) ||
                html.contains("data-musmeta", ignoreCase = true) ||
                html.contains("p-info", ignoreCase = true) ||
                html.contains("hitmos", ignoreCase = true)

            if (tracks.isEmpty() && artists.isEmpty() && derivedAlbums.isEmpty() && playlists.isEmpty() && !hasHitmosMarkup) {
                lastErrorType = OnlineErrorType.PARSE_ERROR
                lastErrorMessage = "Неожиданная HTML-структура ответа $host"
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = trimmed,
                    requestUrl = resolvedUrl,
                    httpStatus = payload.code,
                    durationMs = payload.durationMs,
                    foundTracksCount = 0,
                    foundArtistsCount = 0,
                    foundAlbumsCount = 0,
                    availableFullStreamsCount = 0,
                    errorType = OnlineErrorType.PARSE_ERROR,
                    errorReason = lastErrorMessage,
                    message = "Ответ $host (${html.length} байт) не содержит ожидаемой разметки Hitmos.fm",
                )
                continue
            }

            val summary = buildString {
                append("TRACK:${tracks.size}")
                append(", ARTIST:${artists.size}")
                append(", ALBUM:${derivedAlbums.size}")
                if (playlists.isNotEmpty()) append(", PLAYLIST:${playlists.size}")
            }
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = resolvedUrl,
                httpStatus = payload.code,
                durationMs = payload.durationMs,
                foundTracksCount = tracks.size,
                foundArtistsCount = artists.size,
                foundAlbumsCount = derivedAlbums.size,
                availableFullStreamsCount = tracks.count { it.isFullTrack && !it.streamUrl.isNullOrBlank() },
                entityTypesSummary = summary,
                excludedPreviewReason = if (skippedShort > 0) "Отброшено коротких (<45с): $skippedShort" else null,
                fullUnavailableReason = if (skippedNoStream > 0) "Элементов без аудиопотока: $skippedNoStream" else null,
                message = "Поиск на $resolvedOrigin завершён (Flight=$hasFlight)",
            )

            return ProviderSearchBundle(
                tracks = tracks,
                albums = derivedAlbums.take(12),
                artists = artists.take(12),
                playlists = playlists.take(12),
                httpStatus = payload.code,
                excludedPreviewCount = skippedShort,
            )
        }

        return ProviderSearchBundle(
            httpStatus = lastHttpStatus,
            errorType = lastErrorType ?: OnlineErrorType.SOURCE_UNAVAILABLE,
            errorMessage = lastErrorMessage ?: "Источник Hitmos.fm временно недоступен",
        )
    }

    override suspend fun fetchTrendingTracks(limit: Int): List<Track> {
        for (host in MIRROR_HOSTS) {
            val url = "$host/"
            val payloadResult = runCatching { detailedFetcher(url, url) }
            val err = payloadResult.exceptionOrNull()
            if (err != null) {
                if (err is CancellationException) throw err
                continue
            }
            val payload = payloadResult.getOrThrow()
            if (payload.body.isBlank() || looksLikeBotChallengeOrErrorPage(payload.body)) continue
            val origin = extractOrigin(payload.finalUrl) ?: host
            val parsed = parseTracksFromPage(payload.body, origin, preferSearchTracksSection = false, onlyPrimaryList = false)
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                requestUrl = payload.finalUrl.ifBlank { url },
                httpStatus = payload.code,
                durationMs = payload.durationMs,
                foundTracksCount = parsed.size,
                availableFullStreamsCount = parsed.size,
                entityTypesSummary = "TRACK:${parsed.size}",
                message = "Популярное с $origin",
            )
            if (parsed.isNotEmpty()) return parsed.take(limit)
        }
        return emptyList()
    }

    override suspend fun fetchAlbumTracks(albumId: String): List<Track> {
        if (albumId.startsWith("hitmos_path:")) {
            val path = albumId.removePrefix("hitmos_path:")
            for (host in MIRROR_HOSTS) {
                val url = resolveUrl(path, host) ?: continue
                val payloadResult = runCatching { detailedFetcher(url, "$host/") }
                val err = payloadResult.exceptionOrNull()
                if (err != null) {
                    if (err is CancellationException) throw err
                    continue
                }
                val payload = payloadResult.getOrThrow()
                if (payload.body.isBlank()) continue
                val parsed = parseTracksFromPage(
                    html = payload.body,
                    baseOrigin = extractOrigin(payload.finalUrl) ?: host,
                    preferSearchTracksSection = false,
                    onlyPrimaryList = true,
                )
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = "album:$path",
                    requestUrl = payload.finalUrl.ifBlank { url },
                    httpStatus = payload.code,
                    durationMs = payload.durationMs,
                    foundTracksCount = parsed.size,
                    availableFullStreamsCount = parsed.size,
                    message = "Треки альбома Hitmos.fm",
                )
                if (parsed.isNotEmpty()) return parsed
            }
        }
        val query = Uri.decode(albumId.removePrefix("hitmos_q_"))
        if (query.isBlank() || query.startsWith("hitmos_path:")) return emptyList()
        return searchTracks(query, limit = 25)
    }

    override suspend fun fetchArtistTracks(artistIdOrName: String, limit: Int): List<Track> {
        if (artistIdOrName.startsWith("hitmos_path:")) {
            val path = artistIdOrName.removePrefix("hitmos_path:")
            for (host in MIRROR_HOSTS) {
                val url = resolveUrl(path, host) ?: continue
                val payloadResult = runCatching { detailedFetcher(url, "$host/") }
                val err = payloadResult.exceptionOrNull()
                if (err != null) {
                    if (err is CancellationException) throw err
                    continue
                }
                val payload = payloadResult.getOrThrow()
                if (payload.body.isBlank()) continue
                val parsed = parseTracksFromPage(
                    html = payload.body,
                    baseOrigin = extractOrigin(payload.finalUrl) ?: host,
                    preferSearchTracksSection = false,
                    onlyPrimaryList = true,
                )
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = "artist:$path",
                    requestUrl = payload.finalUrl.ifBlank { url },
                    httpStatus = payload.code,
                    durationMs = payload.durationMs,
                    foundTracksCount = parsed.size,
                    availableFullStreamsCount = parsed.size,
                    message = "Треки исполнителя",
                )
                val strictParsed = parsed.filter { StrictFullTrackFilter.isTrackByArtist(it, path) }
                if (strictParsed.isNotEmpty()) return strictParsed.take(limit)
                if (parsed.isNotEmpty()) return parsed.take(limit)
            }
        }
        val query = Uri.decode(artistIdOrName.removePrefix("hitmos_artist_q_"))
        if (query.isBlank() || query.startsWith("hitmos_path:")) return emptyList()
        return searchTracks(query, limit = (limit * 2).coerceAtMost(40))
            .filter { StrictFullTrackFilter.isTrackByArtist(it, query) }
            .take(limit)
    }

    override suspend fun fetchArtistProfile(artist: OnlineArtistItem): ArtistProfileBundle? {
        val targetNorm = StrictFullTrackFilter.normalizeForCompare(artist.name)

        suspend fun loadFromPath(path: String): ArtistProfileBundle? {
            for (host in MIRROR_HOSTS) {
                val url = resolveUrl(path, host) ?: continue
                val payloadResult = runCatching { detailedFetcher(url, "$host/") }
                val err = payloadResult.exceptionOrNull()
                if (err != null) {
                    if (err is CancellationException) throw err
                    continue
                }
                val payload = payloadResult.getOrThrow()
                if (payload.body.isBlank() || looksLikeBotChallengeOrErrorPage(payload.body)) continue
                val origin = extractOrigin(payload.finalUrl) ?: host
                val flight = extractNextFlightPayload(payload.body)
                val rawTracks = parseTracksFromPage(
                    html = payload.body,
                    baseOrigin = origin,
                    preferSearchTracksSection = false,
                    onlyPrimaryList = true,
                )
                val strictTracks = rawTracks.filter { StrictFullTrackFilter.isTrackByArtist(it, artist.name) }
                val tracks = if (strictTracks.isNotEmpty()) {
                    strictTracks
                } else {
                    rawTracks.filter { t ->
                        val normA = StrictFullTrackFilter.normalizeForCompare(t.artist)
                        normA.isNotBlank() && targetNorm.isNotBlank() && (normA == targetNorm || normA.contains(targetNorm) || targetNorm.contains(normA))
                    }
                }
                val pageAlbums = parseAlbumsFromHtml(payload.body, origin)
                val derivedAlbums = tracks
                    .filter { !it.album.equals("Сингл", ignoreCase = true) }
                    .distinctBy { it.album.lowercase() }
                    .map { t ->
                        OnlineAlbumItem(
                            id = "hitmos_q_${Uri.encode("${t.artist} ${t.album}")}",
                            title = t.album,
                            artist = artist.name,
                            artworkUrl = t.onlineArtUrl,
                            sourceId = sourceType.key,
                            sourceName = displayName,
                            sourceType = OnlineSourceType.HITMOS,
                            entityType = OnlineEntityType.ALBUM,
                        )
                    }
                val combinedAlbums = (pageAlbums + derivedAlbums)
                    .distinctBy { StrictFullTrackFilter.normalizeForCompare(it.title) }
                val similar = parseArtistsFromHtml(payload.body, origin)
                    .filter {
                        StrictFullTrackFilter.normalizeForCompare(it.name) != targetNorm &&
                            it.name.isNotBlank()
                    }
                    .take(12)
                val heroPhoto = extractArtistPagePhoto(payload.body, flight, origin)
                    ?: artist.artworkUrl
                    ?: tracks.firstOrNull { !it.onlineArtUrl.isNullOrBlank() }?.onlineArtUrl
                val bio = extractCleanArtistBio(payload.body)
                return ArtistProfileBundle(
                    artist = artist.copy(artworkUrl = heroPhoto),
                    bio = bio,
                    tracks = tracks,
                    albums = combinedAlbums,
                    similarArtists = similar,
                )
            }
            return null
        }

        if (artist.id.startsWith("hitmos_path:")) {
            val loaded = loadFromPath(artist.id.removePrefix("hitmos_path:"))
            if (loaded != null && loaded.tracks.isNotEmpty()) return loaded
        }

        val bundle = searchBundle(artist.name, limit = 30)
        val matchedArtistCard = bundle.artists.firstOrNull {
            it.id.startsWith("hitmos_path:") &&
                StrictFullTrackFilter.normalizeForCompare(it.name) == targetNorm
        }
        if (matchedArtistCard != null) {
            val loaded = loadFromPath(matchedArtistCard.id.removePrefix("hitmos_path:"))
            if (loaded != null && loaded.tracks.isNotEmpty()) return loaded
        }

        val strictTracks = bundle.tracks.filter { StrictFullTrackFilter.isTrackByArtist(it, artist.name) }
        val strictAlbums = bundle.albums.filter {
            StrictFullTrackFilter.normalizeForCompare(it.artist) == targetNorm
        }
        val fallbackAlbums = if (strictAlbums.isEmpty()) {
            strictTracks
                .filter { !it.album.equals("Сингл", ignoreCase = true) }
                .distinctBy { it.album.lowercase() }
                .map { t ->
                    OnlineAlbumItem(
                        id = "hitmos_q_${Uri.encode("${t.artist} ${t.album}")}",
                        title = t.album,
                        artist = artist.name,
                        artworkUrl = t.onlineArtUrl,
                        sourceId = sourceType.key,
                        sourceName = displayName,
                        sourceType = OnlineSourceType.HITMOS,
                        entityType = OnlineEntityType.ALBUM,
                    )
                }
        } else {
            strictAlbums
        }

        val resolvedPhoto = artist.artworkUrl
            ?: matchedArtistCard?.artworkUrl
            ?: strictTracks.firstOrNull { !it.onlineArtUrl.isNullOrBlank() }?.onlineArtUrl

        return ArtistProfileBundle(
            artist = artist.copy(artworkUrl = resolvedPhoto),
            tracks = strictTracks,
            albums = fallbackAlbums,
            similarArtists = emptyList(),
        )
    }

    private fun extractArtistPagePhoto(html: String, flightText: String, baseOrigin: String): String? {
        val headerWindow = html.take(30_000)
        val classPhoto = Regex(
            """class\s*=\s*["'][^"']*(?:artist|p-info|avatar|hero)[^"']*["'][^>]*>[^<]*<img\b[^>]*\b(?:data-src|src)\s*=\s*["']([^"']+)["']""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        ).find(headerWindow)?.groupValues?.getOrNull(1)
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeUnless { isPlaceholderImage(it) }
        if (classPhoto != null) return classPhoto

        val ogImage = Regex(
            """<meta\b[^>]*property\s*=\s*["']og:image["'][^>]*content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        ).find(headerWindow)?.groupValues?.getOrNull(1)
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeUnless { isPlaceholderImage(it) }
        if (ogImage != null) return ogImage

        if (flightText.isNotBlank()) {
            val idx = flightText.indexOf("\"artist\"")
                .takeIf { it >= 0 }
                ?: 0
            val slice = flightText.substring(idx, (idx + 6000).coerceAtMost(flightText.length))
            val src = Regex(""""(?:avatar|photo|image|img|src)"\s*:\s*"((?:\\.|[^"\\])+)"""")
                .find(slice)?.groupValues?.getOrNull(1)
                ?.let(::decodeEscapedJsonFragment)
                ?.let { resolveUrl(it, baseOrigin) }
                ?.takeUnless { isPlaceholderImage(it) }
            if (src != null) return src
        }
        return null
    }

    private fun extractCleanArtistBio(html: String): String? {
        val bio = extractClassText(html, "artist__desc")
            ?: extractClassText(html, "artist__bio")
            ?: extractClassText(html, "p-info__desc")
            ?: return null
        val lower = bio.lowercase()
        if (lower.contains("скачать") || lower.contains("бесплатно") || lower.contains("hitmos") || lower.contains("mp3")) {
            return null
        }
        return bio.takeIf { it.length >= 20 }
    }

    override suspend fun fetchPlaylistTracks(playlistId: String): List<Track> {
        if (playlistId.startsWith("hitmos_path:")) {
            val path = playlistId.removePrefix("hitmos_path:")
            for (host in MIRROR_HOSTS) {
                val url = resolveUrl(path, host) ?: continue
                val payloadResult = runCatching { detailedFetcher(url, "$host/") }
                val err = payloadResult.exceptionOrNull()
                if (err != null) {
                    if (err is CancellationException) throw err
                    continue
                }
                val payload = payloadResult.getOrThrow()
                if (payload.body.isBlank()) continue
                val parsed = parseTracksFromPage(
                    html = payload.body,
                    baseOrigin = extractOrigin(payload.finalUrl) ?: host,
                    preferSearchTracksSection = false,
                    onlyPrimaryList = true,
                )
                OnlineDiagnosticsLogger.log(
                    providerName = displayName,
                    query = "playlist:$path",
                    requestUrl = payload.finalUrl.ifBlank { url },
                    httpStatus = payload.code,
                    durationMs = payload.durationMs,
                    foundTracksCount = parsed.size,
                    availableFullStreamsCount = parsed.size,
                    message = "Треки подборки",
                )
                if (parsed.isNotEmpty()) return parsed
            }
        }
        return emptyList()
    }

    private data class ParseTracksOutcome(
        val tracks: List<Track>,
        val skippedShortCount: Int,
        val skippedNoStreamCount: Int,
    )

    fun parseTracksFromHtml(html: String, baseOrigin: String = "https://hitmos.fm"): List<Track> {
        return parseTracksFromPage(
            html = html,
            baseOrigin = baseOrigin,
            preferSearchTracksSection = true,
            onlyPrimaryList = false,
        )
    }

    private fun parseTracksFromPage(
        html: String,
        baseOrigin: String,
        preferSearchTracksSection: Boolean,
        onlyPrimaryList: Boolean,
    ): List<Track> {
        val flightPayload = extractNextFlightPayload(html)
        val flightTracks = if (flightPayload.isNotBlank()) {
            parseTracksFromFlight(
                flightText = flightPayload,
                baseOrigin = baseOrigin,
                preferSearchTracksSection = preferSearchTracksSection,
                onlyPrimaryList = onlyPrimaryList,
            ).tracks
        } else {
            emptyList()
        }
        if (flightTracks.isNotEmpty()) return flightTracks
        return parseTracksDetailedFromDom(html, baseOrigin).tracks
    }

    /**
     * Extracts and decodes all Next.js App Router Flight RSC string payloads pushed via
     * `self.__next_f.push([1,"..."])` (or `[0,"..."]`, `[2,"..."]`, single/double quoted).
     */
    internal fun extractNextFlightPayload(html: String): String {
        if (html.isBlank()) return ""
        val sb = StringBuilder()
        var searchFrom = 0
        val marker = "__next_f.push("
        while (searchFrom < html.length) {
            val idx = html.indexOf(marker, searchFrom)
            if (idx < 0) break
            var cursor = idx + marker.length
            while (cursor < html.length && html[cursor].isWhitespace()) cursor++
            if (cursor >= html.length || html[cursor] != '[') {
                searchFrom = cursor
                continue
            }
            cursor++
            while (cursor < html.length && (html[cursor].isWhitespace() || html[cursor].isDigit())) cursor++
            while (cursor < html.length && html[cursor].isWhitespace()) cursor++
            if (cursor >= html.length || html[cursor] != ',') {
                searchFrom = cursor
                continue
            }
            cursor++
            while (cursor < html.length && html[cursor].isWhitespace()) cursor++
            if (cursor >= html.length || (html[cursor] != '"' && html[cursor] != '\'')) {
                searchFrom = cursor
                continue
            }
            val quoteChar = html[cursor++]
            val decoded = decodeJsStringLiteral(html, cursor, quoteChar)
            if (decoded != null) {
                if (decoded.first.isNotBlank()) {
                    sb.append(decoded.first).append('\n')
                }
                searchFrom = decoded.second
            } else {
                searchFrom = cursor
            }
        }
        return sb.toString()
    }

    private fun decodeJsStringLiteral(source: String, startIndex: Int, quoteChar: Char): Pair<String, Int>? {
        val out = StringBuilder(256)
        var i = startIndex
        while (i < source.length) {
            val ch = source[i]
            if (ch == quoteChar) {
                return out.toString() to (i + 1)
            }
            if (ch == '\\' && i + 1 < source.length) {
                val next = source[i + 1]
                when (next) {
                    '"' -> { out.append('"'); i += 2 }
                    '\'' -> { out.append('\''); i += 2 }
                    '\\' -> { out.append('\\'); i += 2 }
                    '/' -> { out.append('/'); i += 2 }
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'b' -> { out.append('\b'); i += 2 }
                    'f' -> { out.append('\u000C'); i += 2 }
                    'u' -> {
                        if (i + 5 < source.length) {
                            val hex = source.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                            } else {
                                out.append(next)
                                i += 2
                            }
                        } else {
                            out.append(next)
                            i += 2
                        }
                    }
                    else -> {
                        out.append(next)
                        i += 2
                    }
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return null
    }

    private fun parseTracksFromFlight(
        flightText: String,
        baseOrigin: String,
        preferSearchTracksSection: Boolean,
        onlyPrimaryList: Boolean,
    ): ParseTracksOutcome {
        if (flightText.isBlank()) return ParseTracksOutcome(emptyList(), 0, 0)

        val scopedText = if (preferSearchTracksSection) {
            val markerIdx = flightText.indexOf("\"place\":\"search_tracks\"")
                .takeIf { it >= 0 }
                ?: flightText.indexOf("\"search_tracks\"")
            if (markerIdx >= 0) {
                // Capture generous window containing `"list":[...]` of the search_tracks component
                val winStart = (markerIdx - 2500).coerceAtLeast(0)
                val winEnd = (markerIdx + 120_000).coerceAtMost(flightText.length)
                flightText.substring(winStart, winEnd)
            } else {
                flightText
            }
        } else {
            flightText
        }

        val listArrays = findListJsonArrays(scopedText)
        val arraysToParse = if (onlyPrimaryList && listArrays.size > 1) {
            listOf(listArrays.first())
        } else {
            listArrays
        }

        val tracks = ArrayList<Track>()
        var skippedShort = 0
        var skippedNoStream = 0

        for (arrayJson in arraysToParse) {
            val jsonArray = runCatching {
                VybeNetworkClient.json.parseToJsonElement(arrayJson).jsonArray
            }.getOrNull() ?: continue

            for (elem in jsonArray) {
                val obj = elem as? JsonObject ?: continue
                when (val res = parseFlightTrackObject(obj, baseOrigin)) {
                    is BlockParseResult.Success -> tracks.add(res.track)
                    BlockParseResult.TooShort -> skippedShort++
                    BlockParseResult.NotPlayableAudio -> skippedNoStream++
                    BlockParseResult.Ignore -> Unit
                }
            }
        }

        return ParseTracksOutcome(
            tracks = deduplicateTrackList(tracks),
            skippedShortCount = skippedShort,
            skippedNoStreamCount = skippedNoStream,
        )
    }

    private fun findListJsonArrays(text: String): List<String> {
        val results = ArrayList<String>()
        val listKeyRegex = Regex(""""list"\s*:\s*\[""")
        var index = 0
        while (index < text.length) {
            val match = listKeyRegex.find(text, index) ?: break
            val openBracketIdx = match.range.last
            val extracted = extractBalancedJsonArray(text, openBracketIdx)
            if (extracted != null) {
                if (extracted.first.length > 10 && extracted.first.contains("\"title\"")) {
                    results.add(extracted.first)
                }
                index = extracted.second
            } else {
                index = openBracketIdx + 1
            }
        }
        return results
    }

    private fun extractBalancedJsonArray(text: String, openBracketIdx: Int): Pair<String, Int>? {
        if (openBracketIdx < 0 || openBracketIdx >= text.length || text[openBracketIdx] != '[') return null
        var depth = 0
        var inString = false
        var escaped = false
        var i = openBracketIdx
        while (i < text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(openBracketIdx, i + 1) to (i + 1)
                        }
                    }
                }
            }
            i++
        }
        return null
    }

    private fun parseFlightTrackObject(obj: JsonObject, baseOrigin: String): BlockParseResult {
        val rawTitle = obj.str("title")?.let(::unescapeHtml)?.trim() ?: return BlockParseResult.Ignore
        if (rawTitle.isBlank()) return BlockParseResult.Ignore

        val artistsFromArray = (obj["artists"] as? JsonArray)
            ?.mapNotNull { el -> (el as? JsonObject)?.str("name")?.trim()?.takeIf { it.isNotEmpty() } }
            ?.joinToString(", ")
            ?.takeIf { it.isNotBlank() }

        val artist = obj.str("artist")?.trim()?.takeIf { it.isNotEmpty() }
            ?: artistsFromArray
            ?: "Неизвестный исполнитель"

        val album = when (val albEl = obj["album"]) {
            is JsonPrimitive -> albEl.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            is JsonObject -> albEl.str("title")?.trim()?.takeIf { it.isNotEmpty() }
                ?: albEl.str("name")?.trim()?.takeIf { it.isNotEmpty() }
            else -> null
        } ?: "Сингл"

        val playUrl = obj.str("play")
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeIf { isValidAudioStreamCandidate(it) }
        val downloadUrl = obj.str("download")
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeIf { isValidAudioStreamCandidate(it) }
        val altUrl = obj.str("url")
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeIf { isValidAudioStreamCandidate(it) }

        val streamUrl = playUrl ?: downloadUrl ?: altUrl ?: return BlockParseResult.NotPlayableAudio
        val finalDownloadUrl = downloadUrl ?: streamUrl

        val durationNumeric = (obj["duration"] as? JsonPrimitive)?.doubleOrNull
        val durationText = obj.str("time") ?: obj.str("durationFormatted")
        val durationMs = parseDurationMs(rawNumeric = durationNumeric, rawText = durationText)
        if (durationMs in 1L until MIN_FULL_DURATION_MS) {
            return BlockParseResult.TooShort
        }

        val rawImage = obj.str("image") ?: obj.str("img") ?: obj.str("cover")
        val artUrl = rawImage
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeUnless { isPlaceholderImage(it) }

        val ext = streamUrl.substringBefore('?').substringAfterLast('.', "mp3").lowercase()
            .takeIf { it in setOf("mp3", "m4a", "ogg", "flac", "wav", "aac") } ?: "mp3"

        val rawId = obj.str("id").orEmpty().ifBlank {
            streamUrl.substringAfterLast('/').substringBefore('?').ifBlank { rawTitle }
        }
        val stableKey = "hitmos_${rawId}_${artist.lowercase()}_${rawTitle.lowercase()}_$streamUrl"
        val stableId = OnlineTrackIdGenerator.deterministicNegativeId(stableKey)

        return BlockParseResult.Success(
            Track(
                id = stableId,
                title = rawTitle,
                artist = unescapeHtml(artist),
                album = unescapeHtml(album),
                albumId = OnlineTrackIdGenerator.deterministicNegativeId("hitmos_alb_${artist.lowercase()}_${album.lowercase()}"),
                durationMs = durationMs,
                contentUri = streamUrl,
                albumArtUri = artUrl,
                filePath = "",
                folderName = "Онлайн",
                folderPath = "",
                genre = null,
                sizeBytes = 0L,
                format = ext.uppercase(),
                dateAddedSec = System.currentTimeMillis() / 1000L,
                isOnline = true,
                sourceId = sourceType.key,
                sourceTrackId = rawId,
                sourceName = "Каталог",
                streamUrl = streamUrl,
                downloadUrl = finalDownloadUrl,
                isDownloadable = true,
                isPreview = false,
                isFullTrack = true,
                playbackAvailability = PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD,
                onlineArtUrl = artUrl,
                licenseInfo = "Полный трек",
            ),
        )
    }

    private fun JsonObject.str(key: String): String? {
        val el = this[key] ?: return null
        return runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
    }

    internal fun parseArtistsFromFlight(flightText: String, baseOrigin: String = "https://hitmos.fm"): List<OnlineArtistItem> {
        val section = sliceFlightSection(
            flightText = flightText,
            sectionKey = "\"data-reco\":\"search_artists\"",
            stopMarkers = listOf("\"data-reco\":\"search_albums\"", "\"data-reco\":\"search_collections\"", "\"search_tracks\""),
        ) ?: return emptyList()

        val cards = extractFlightCards(section, pathPrefix = "/artist/", baseOrigin = baseOrigin)
        return cards.distinctBy { it.title.lowercase() }.map { card ->
            OnlineArtistItem(
                id = "hitmos_path:${card.path}",
                name = card.title,
                artworkUrl = card.imageUrl,
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.HITMOS,
                entityType = OnlineEntityType.ARTIST,
            )
        }
    }

    internal fun parseAlbumsFromFlight(flightText: String, baseOrigin: String = "https://hitmos.fm"): List<OnlineAlbumItem> {
        val section = sliceFlightSection(
            flightText = flightText,
            sectionKey = "\"data-reco\":\"search_albums\"",
            stopMarkers = listOf("\"data-reco\":\"search_collections\"", "\"search_tracks\"", "\"data-reco\":"),
        ) ?: return emptyList()

        val cards = extractFlightCards(section, pathPrefix = "/album/", baseOrigin = baseOrigin)
        return cards.distinctBy { "${it.title.lowercase()}|${it.subtitle.orEmpty().lowercase()}" }.map { card ->
            OnlineAlbumItem(
                id = "hitmos_path:${card.path}",
                title = card.title,
                artist = card.subtitle?.takeIf { it.isNotBlank() } ?: "Исполнитель",
                artworkUrl = card.imageUrl,
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.HITMOS,
                entityType = OnlineEntityType.ALBUM,
            )
        }
    }

    internal fun parseCollectionsFromFlight(flightText: String, baseOrigin: String = "https://hitmos.fm"): List<OnlinePlaylistItem> {
        val section = sliceFlightSection(
            flightText = flightText,
            sectionKey = "\"data-reco\":\"search_collections\"",
            stopMarkers = listOf("\"search_tracks\"", "\"data-reco\":", "\"footer\""),
        ) ?: return emptyList()

        val cards = extractFlightCards(section, pathPrefix = "/collection/", baseOrigin = baseOrigin)
        return cards.distinctBy { it.title.lowercase() }.map { card ->
            OnlinePlaylistItem(
                id = "hitmos_path:${card.path}",
                title = card.title,
                creator = card.subtitle?.takeIf { it.isNotBlank() } ?: "Редакция",
                artworkUrl = card.imageUrl,
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.HITMOS,
                entityType = OnlineEntityType.PLAYLIST,
            )
        }
    }

    private fun sliceFlightSection(
        flightText: String,
        sectionKey: String,
        stopMarkers: List<String>,
    ): String? {
        val start = flightText.indexOf(sectionKey)
        if (start < 0) return null
        val maxEnd = (start + 45_000).coerceAtMost(flightText.length)
        var end = maxEnd
        val searchStart = start + sectionKey.length
        for (marker in stopMarkers) {
            val stopIdx = flightText.indexOf(marker, searchStart)
            if (stopIdx > searchStart && stopIdx < end) {
                end = stopIdx
            }
        }
        return flightText.substring(start, end)
    }

    private data class FlightCardData(
        val path: String,
        val title: String,
        val subtitle: String?,
        val imageUrl: String?,
    )

    private fun extractFlightCards(
        section: String,
        pathPrefix: String,
        baseOrigin: String,
    ): List<FlightCardData> {
        val hrefRegex = Regex(""""href"\s*:\s*"(${Regex.escape(pathPrefix)}(?:\\.|[^"\\])+)"""")
        val titleRegex = Regex(""""title"\s*:\s*"((?:\\.|[^"\\])+)"""")
        val srcRegex = Regex(""""src"\s*:\s*"((?:\\.|[^"\\])+)"""")
        val subtitleRegex = Regex(""""card__subtitle"[^}]*"children"\s*:\s*"((?:\\.|[^"\\])+)"""")

        val matches = hrefRegex.findAll(section).toList()
        if (matches.isEmpty()) return emptyList()

        val cards = ArrayList<FlightCardData>(matches.size)
        for (i in matches.indices) {
            val m = matches[i]
            val path = decodeEscapedJsonFragment(m.groupValues[1]).trim()
            if (path.isBlank()) continue
            val blockEnd = if (i + 1 < matches.size) matches[i + 1].range.first else section.length
            val window = section.substring(m.range.first, minOf(blockEnd, m.range.first + 2500))

            val title = titleRegex.find(window)?.groupValues?.getOrNull(1)
                ?.let(::decodeEscapedJsonFragment)
                ?.trim()
                ?.takeIf { it.length >= 2 }
                ?: continue
            val subtitle = subtitleRegex.find(window)?.groupValues?.getOrNull(1)
                ?.let(::decodeEscapedJsonFragment)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val imageUrl = srcRegex.find(window)?.groupValues?.getOrNull(1)
                ?.let(::decodeEscapedJsonFragment)
                ?.let { resolveUrl(it, baseOrigin) }
                ?.takeUnless { isPlaceholderImage(it) }

            cards.add(FlightCardData(path = path, title = title, subtitle = subtitle, imageUrl = imageUrl))
        }
        return cards
    }

    private fun decodeEscapedJsonFragment(raw: String): String {
        return runCatching {
            VybeNetworkClient.json.parseToJsonElement("\"$raw\"").jsonPrimitive.content
        }.getOrElse {
            raw.replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\/", "/")
                .replace("\\n", " ")
        }
    }

    private fun deduplicateTrackList(tracks: List<Track>): List<Track> {
        val map = LinkedHashMap<String, Track>(tracks.size)
        for (t in tracks) {
            val key = t.sourceTrackId.ifBlank { "${t.artist.lowercase()}|${t.title.lowercase()}" }
            if (!map.containsKey(key)) {
                map[key] = t
            }
        }
        return map.values.toList()
    }

    private fun classifyHttpError(httpStatus: Int?): OnlineErrorType {
        return if (httpStatus in 400..499 && httpStatus != 403 && httpStatus != 429) {
            OnlineErrorType.SEARCH_ERROR
        } else {
            OnlineErrorType.SOURCE_UNAVAILABLE
        }
    }

    private fun parseTracksDetailedFromDom(html: String, baseOrigin: String): ParseTracksOutcome {
        if (html.isBlank()) return ParseTracksOutcome(emptyList(), 0, 0)
        val blocks = splitTrackBlocks(html)
        val out = ArrayList<Track>(blocks.size)
        var skippedShort = 0
        var skippedNoStream = 0

        for (block in blocks) {
            when (val res = parseSingleTrackBlockResult(block, baseOrigin)) {
                is BlockParseResult.Success -> out.add(res.track)
                BlockParseResult.TooShort -> skippedShort++
                BlockParseResult.NotPlayableAudio -> skippedNoStream++
                BlockParseResult.Ignore -> Unit
            }
        }
        return ParseTracksOutcome(out, skippedShort, skippedNoStream)
    }

    fun parseAlbumsFromHtml(html: String, baseOrigin: String = "https://hitmos.fm"): List<OnlineAlbumItem> {
        if (html.isBlank()) return emptyList()
        val flight = extractNextFlightPayload(html)
        if (flight.isNotBlank()) {
            val fromFlight = parseAlbumsFromFlight(flight, baseOrigin)
            if (fromFlight.isNotEmpty()) return fromFlight
        }
        val anchorRegex = Regex(
            """<a\b[^>]*href=["'](/album/[^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val results = LinkedHashMap<String, OnlineAlbumItem>()
        for (match in anchorRegex.findAll(html)) {
            val path = match.groupValues[1].trim()
            val inner = unescapeHtml(stripHtmlTags(match.groupValues[2])).trim()
            if (inner.length < 2 || path.isBlank()) continue
            val parts = inner.split("—", " - ", limit = 2).map { it.trim() }.filter { it.isNotEmpty() }
            val title = if (parts.size == 2) parts[1] else inner
            val artist = if (parts.size == 2) parts[0] else "Исполнитель"
            val key = "${title.lowercase()}|${artist.lowercase()}"
            if (!results.containsKey(key)) {
                results[key] = OnlineAlbumItem(
                    id = "hitmos_path:$path",
                    title = title,
                    artist = artist,
                    artworkUrl = null,
                    sourceId = sourceType.key,
                    sourceName = displayName,
                    sourceType = OnlineSourceType.HITMOS,
                    entityType = OnlineEntityType.ALBUM,
                )
            }
        }
        return results.values.toList()
    }

    fun parseArtistsFromHtml(html: String, baseOrigin: String = "https://hitmos.fm"): List<OnlineArtistItem> {
        if (html.isBlank()) return emptyList()
        val flight = extractNextFlightPayload(html)
        if (flight.isNotBlank()) {
            val fromFlight = parseArtistsFromFlight(flight, baseOrigin)
            if (fromFlight.isNotEmpty()) return fromFlight
        }
        val anchorRegex = Regex(
            """<a\b[^>]*href=["'](/artist/[^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val results = LinkedHashMap<String, OnlineArtistItem>()
        for (match in anchorRegex.findAll(html)) {
            val path = match.groupValues[1].trim()
            val name = unescapeHtml(stripHtmlTags(match.groupValues[2])).trim()
            if (name.length < 2 || path.isBlank()) continue
            val key = name.lowercase()
            if (!results.containsKey(key)) {
                results[key] = OnlineArtistItem(
                    id = "hitmos_path:$path",
                    name = name,
                    artworkUrl = null,
                    sourceId = sourceType.key,
                    sourceName = displayName,
                    sourceType = OnlineSourceType.HITMOS,
                    entityType = OnlineEntityType.ARTIST,
                )
            }
        }
        return results.values.toList()
    }

    fun parsePlaylistsFromHtml(html: String, baseOrigin: String = "https://hitmos.fm"): List<OnlinePlaylistItem> {
        if (html.isBlank()) return emptyList()
        val flight = extractNextFlightPayload(html)
        if (flight.isNotBlank()) {
            val fromFlight = parseCollectionsFromFlight(flight, baseOrigin)
            if (fromFlight.isNotEmpty()) return fromFlight
        }
        val anchorRegex = Regex(
            """<a\b[^>]*href=["'](/(?:playlist|collection|compilation)/[^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val results = LinkedHashMap<String, OnlinePlaylistItem>()
        for (match in anchorRegex.findAll(html)) {
            val path = match.groupValues[1].trim()
            val title = unescapeHtml(stripHtmlTags(match.groupValues[2])).trim()
            if (title.length < 2 || path.isBlank()) continue
            val key = title.lowercase()
            if (!results.containsKey(key)) {
                results[key] = OnlinePlaylistItem(
                    id = "hitmos_path:$path",
                    title = title,
                    creator = "Редакция",
                    artworkUrl = null,
                    sourceId = sourceType.key,
                    sourceName = displayName,
                    sourceType = OnlineSourceType.HITMOS,
                    entityType = OnlineEntityType.PLAYLIST,
                )
            }
        }
        return results.values.toList()
    }

    /**
     * Splits HTML strictly into complete track item blocks without breaking at nested elements.
     */
    private fun splitTrackBlocks(html: String): List<String> {
        val liTrackRegex = Regex(
            """<li\b[^>]*class\s*=\s*["'][^"']*\btracks__item\b[^"']*["'][^>]*>.*?</li>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val liMatches = liTrackRegex.findAll(html).map { it.value }.toList()
        if (liMatches.isNotEmpty()) return liMatches

        val markerRegex = Regex(
            """<(?:li|div|article)\b[^>]*\bdata-musmeta\s*=[^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        val starts = markerRegex.findAll(html).map { it.range.first }.toList()
        if (starts.isEmpty()) return emptyList()

        val blocks = ArrayList<String>(starts.size)
        for (i in starts.indices) {
            val start = starts[i]
            val nextStart = if (i + 1 < starts.size) starts[i + 1] else html.length
            val end = minOf(nextStart, start + 6000)
            blocks.add(html.substring(start, end))
        }
        return blocks
    }

    private sealed interface BlockParseResult {
        data class Success(val track: Track) : BlockParseResult
        data object TooShort : BlockParseResult
        data object NotPlayableAudio : BlockParseResult
        data object Ignore : BlockParseResult
    }

    private fun parseSingleTrackBlockResult(block: String, baseOrigin: String): BlockParseResult {
        val musMetaJson = extractAttrValue(block, "data-musmeta")?.let { unescapeHtml(it) }
        val metaDto = musMetaJson?.let { raw ->
            runCatching {
                VybeNetworkClient.json.decodeFromString(HitmosMusMetaDto.serializer(), raw)
            }.getOrNull()
        }

        val domTitle = extractClassText(block, "track__title")
        val domArtist = extractClassText(block, "track__desc")
        val domAlbum = Regex(
            """<a\b[^>]*href=["']/album/[^"']+["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        ).find(block)?.groupValues?.getOrNull(1)?.let { unescapeHtml(stripHtmlTags(it)).trim() }

        val title = metaDto?.title?.trim()?.takeIf { it.isNotEmpty() }?.let { unescapeHtml(it) }
            ?: domTitle?.takeIf { it.isNotEmpty() }
            ?: return BlockParseResult.Ignore
        val artist = metaDto?.artist?.trim()?.takeIf { it.isNotEmpty() }?.let { unescapeHtml(it) }
            ?: domArtist?.takeIf { it.isNotEmpty() }
            ?: "Неизвестный исполнитель"
        val album = metaDto?.album?.trim()?.takeIf { it.isNotEmpty() }?.let { unescapeHtml(it) }
            ?: domAlbum?.takeIf { it.isNotEmpty() }
            ?: "Сингл"

        val downloadHref = extractDownloadHref(block)
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeIf { isValidAudioStreamCandidate(it) }
        val metaUrl = metaDto?.url?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeIf { isValidAudioStreamCandidate(it) }

        val streamUrl = metaUrl ?: downloadHref ?: return BlockParseResult.NotPlayableAudio
        val finalDownloadUrl = downloadHref ?: streamUrl

        val domDurationText = extractClassText(block, "track__fulltime")
            ?: extractClassText(block, "track__time")
        val durationMs = parseDurationMs(
            rawNumeric = metaDto?.duration,
            rawText = metaDto?.time ?: domDurationText,
        )

        if (durationMs in 1L until MIN_FULL_DURATION_MS) {
            return BlockParseResult.TooShort
        }

        val rawImg = metaDto?.img?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractBackgroundImageUrl(block)
            ?: extractImgSrc(block)
        val artUrl = rawImg
            ?.let { resolveUrl(it, baseOrigin) }
            ?.takeUnless { isPlaceholderImage(it) }

        val ext = streamUrl.substringBefore('?').substringAfterLast('.', "mp3").lowercase()
            .takeIf { it in setOf("mp3", "m4a", "ogg", "flac", "wav", "aac") } ?: "mp3"

        val rawSourceTrackId = metaDto?.id?.trim().orEmpty().ifBlank {
            streamUrl.substringAfterLast('/').substringBefore('?').ifBlank { title }
        }
        val stableKey = "hitmos_${rawSourceTrackId}_${artist.lowercase()}_${title.lowercase()}_$streamUrl"
        val stableId = OnlineTrackIdGenerator.deterministicNegativeId(stableKey)

        return BlockParseResult.Success(
            Track(
                id = stableId,
                title = title,
                artist = artist,
                album = album,
                albumId = OnlineTrackIdGenerator.deterministicNegativeId("hitmos_alb_${artist.lowercase()}_${album.lowercase()}"),
                durationMs = durationMs,
                contentUri = streamUrl,
                albumArtUri = artUrl,
                filePath = "",
                folderName = "Онлайн",
                folderPath = "",
                genre = null,
                sizeBytes = 0L,
                format = ext.uppercase(),
                dateAddedSec = System.currentTimeMillis() / 1000L,
                isOnline = true,
                sourceId = sourceType.key,
                sourceTrackId = rawSourceTrackId,
                sourceName = "Каталог",
                streamUrl = streamUrl,
                downloadUrl = finalDownloadUrl,
                isDownloadable = true,
                isPreview = false,
                isFullTrack = true,
                playbackAvailability = PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD,
                onlineArtUrl = artUrl,
                licenseInfo = "Полный трек",
            ),
        )
    }

    private fun isValidAudioStreamCandidate(url: String): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        if (url.contains("hitmoz.com", ignoreCase = true)) return false
        if (StrictFullTrackFilter.isWebPageUrlNotAudio(url)) return false
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        if (path.contains("/song/") && !path.endsWith(".mp3") && !path.endsWith(".m4a")) return false
        return path.contains("/get/music/") ||
            path.endsWith(".mp3") ||
            path.endsWith(".m4a") ||
            path.endsWith(".ogg") ||
            path.endsWith(".flac") ||
            path.endsWith(".aac") ||
            path.endsWith(".wav")
    }

    private fun looksLikeBotChallengeOrErrorPage(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("cf-browser-verification") ||
            lower.contains("just a moment...") ||
            lower.contains("checking your browser") ||
            lower.contains("attention required! | cloudflare") ||
            (lower.contains("captcha") && !lower.contains("tracks__item") && !lower.contains("__next_f"))
    }

    private fun extractOrigin(url: String): String? {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val scheme = parsed.scheme ?: return null
        val host = parsed.host ?: return null
        return "$scheme://$host"
    }

    private fun extractAttrValue(html: String, attrName: String): String? {
        val singleQuote = Regex("""\b$attrName\s*=\s*'([^']*)'""", RegexOption.IGNORE_CASE)
        singleQuote.find(html)?.groupValues?.getOrNull(1)?.let { return it }

        val doubleQuote = Regex("""\b$attrName\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return doubleQuote.find(html)?.groupValues?.getOrNull(1)
    }

    private fun extractClassText(html: String, className: String): String? {
        val regex = Regex(
            """<(div|span|a|p|h[1-6])\b[^>]*class\s*=\s*["'][^"']*\b$className\b[^"']*["'][^>]*>(.*?)</\1>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val match = regex.find(html)?.groupValues?.getOrNull(2) ?: return null
        return unescapeHtml(stripHtmlTags(match)).trim().takeIf { it.isNotEmpty() }
    }

    private fun extractDownloadHref(block: String): String? {
        val aRegex = Regex("""<a\b([^>]*)>""", RegexOption.IGNORE_CASE)
        for (match in aRegex.findAll(block)) {
            val attrs = match.groupValues[1]
            val href = extractAttrValue(attrs, "href") ?: continue
            val cls = extractAttrValue(attrs, "class").orEmpty()
            if (cls.contains("download", ignoreCase = true) ||
                href.contains("/get/music/", ignoreCase = true) ||
                href.substringBefore('?').endsWith(".mp3", ignoreCase = true)
            ) {
                return href
            }
        }
        return extractAttrValue(block, "data-url")
    }

    private fun extractBackgroundImageUrl(block: String): String? {
        val bgRegex = Regex(
            """track__img[^>]*style\s*=\s*["'][^"']*url\(\s*['"]?([^'")]+)['"]?\s*\)""",
            RegexOption.IGNORE_CASE,
        )
        return bgRegex.find(block)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractImgSrc(block: String): String? {
        val imgRegex = Regex(
            """<img\b[^>]*\b(?:data-src|src)\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        return imgRegex.find(block)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun parseDurationMs(rawNumeric: Double?, rawText: String?): Long {
        if (rawNumeric != null && rawNumeric > 0.0) {
            return (rawNumeric * 1000.0).toLong()
        }
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) return 0L
        text.toLongOrNull()?.let { secs ->
            return if (secs > 0L) secs * 1000L else 0L
        }
        val parts = text.split(':').mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun resolveUrl(raw: String, baseOrigin: String): String? {
        val trimmed = raw.trim().replace("\\/", "/")
        if (trimmed.isEmpty() || trimmed.startsWith("javascript:", ignoreCase = true)) return null
        return when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "${baseOrigin.trimEnd('/')}$trimmed"
            else -> "${baseOrigin.trimEnd('/')}/$trimmed"
        }
    }

    private fun isPlaceholderImage(url: String): Boolean {
        val lower = url.lowercase()
        return lower.endsWith(".svg") ||
            lower.contains("no-cover") ||
            lower.contains("nocover") ||
            lower.contains("placeholder") ||
            lower.contains("default_cover")
    }

    private fun stripHtmlTags(raw: String): String =
        raw.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun unescapeHtml(raw: String): String {
        return raw
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }
}

@Serializable
data class HitmosMusMetaDto(
    val id: String? = null,
    val artist: String? = null,
    val title: String? = null,
    val album: String? = null,
    val url: String? = null,
    val img: String? = null,
    val duration: Double? = null,
    val time: String? = null,
)
