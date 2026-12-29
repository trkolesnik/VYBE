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

/**
 * Online catalog provider for https://lmusic.kz.
 *
 * Parses `.c-card-mp3` cards directly from SSR HTML responses:
 * - `data-mp3_id`, `data-artist_name`, `data-song_name`, `data-cover_url`,
 *   `data-src_url` (`/api/stream/<id>`), `data-download_url` (`/api/download/<id>`),
 *   duration (`.c-card-mp3__duration`), artist links (`/artist/<slug>`), and album links (`/album/<slug>`).
 */
class LmusicKzMusicProvider private constructor(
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

    override val sourceType: OnlineSourceType = OnlineSourceType.LMUSIC
    override val displayName: String = "LMusic"

    companion object {
        const val BASE_URL = "https://lmusic.kz"
        private const val MIN_FULL_DURATION_MS = 45_000L

        fun withDetailedFetcher(
            detailedFetcher: suspend (url: String, referer: String) -> HttpResponsePayload,
        ): LmusicKzMusicProvider = LmusicKzMusicProvider(detailedFetcher, true)

        private val CARD_BLOCK_REGEX = Regex(
            """<div\b[^>]*class\s*=\s*["'](?:[^"']*\s)?c-card-mp3(?:\s[^"']*)?["'][^>]*>([\s\S]*?)(?=<div\b[^>]*class\s*=\s*["'](?:[^"']*\s)?c-card-mp3(?:\s[^"']*)?["']|</section>|</main>|$)""",
            RegexOption.IGNORE_CASE,
        )
        private val ATTR_REGEX = Regex("""\bdata-([a-z0-9_]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
        private val DURATION_REGEX = Regex("""c-card-mp3__duration[^>]*>\s*(\d{1,2}:\d{2}(?::\d{2})?)\s*<""", RegexOption.IGNORE_CASE)
        private val ARTIST_HREF_REGEX = Regex("""href\s*=\s*["'](/artist/[a-zA-Z0-9_\-]+)["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        private val ALBUM_LINK_REGEX = Regex("""<a\b[^>]*href\s*=\s*["'](/album/[a-zA-Z0-9_\-]+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        private val IMG_SRC_REGEX = Regex("""data-src\s*=\s*["']([^"']+)["']|src\s*=\s*["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
        private val TAG_STRIP_REGEX = Regex("""<[^>]+>""")
        private val ARTIST_HEADER_IMG_REGEX = Regex(
            """c-artist-header[\s\S]{0,600}?(?:data-src|src)\s*=\s*["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        private val OG_IMAGE_REGEX = Regex(
            """<meta\b[^>]*property\s*=\s*["']og:image["'][^>]*content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
    }

    override suspend fun searchTracks(query: String, limit: Int): List<Track> =
        searchBundle(query, limit).tracks.take(limit)

    override suspend fun searchAlbums(query: String, limit: Int): List<OnlineAlbumItem> =
        searchBundle(query, limit).albums.take(limit)

    override suspend fun searchArtists(query: String, limit: Int): List<OnlineArtistItem> =
        searchBundle(query, limit).artists.take(limit)

    override suspend fun searchPlaylists(query: String, limit: Int): List<OnlinePlaylistItem> = emptyList()

    override suspend fun searchBundle(query: String, limit: Int): ProviderSearchBundle {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return ProviderSearchBundle()

        val encoded = Uri.encode(trimmed)
        val url = "$BASE_URL/search?q=$encoded"
        val payloadResult = runCatching { detailedFetcher(url, "$BASE_URL/") }
        val err = payloadResult.exceptionOrNull()
        if (err != null) {
            if (err is CancellationException) throw err
            val code = (err as? HttpStatusException)?.code
            OnlineDiagnosticsLogger.log(
                providerName = displayName,
                query = trimmed,
                requestUrl = url,
                httpStatus = code,
                errorType = if (code in 400..499 && code != 403 && code != 429) {
                    OnlineErrorType.SEARCH_ERROR
                } else {
                    OnlineErrorType.SOURCE_UNAVAILABLE
                },
                errorReason = err.message ?: "Network error",
                message = "Ошибка запроса к каталогу 2",
            )
            return ProviderSearchBundle(
                httpStatus = code,
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorMessage = err.message,
            )
        }

        val payload = payloadResult.getOrThrow()
        val html = payload.body
        if (html.isBlank()) {
            return ProviderSearchBundle(
                httpStatus = payload.code,
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorMessage = "Пустой ответ сервера",
            )
        }

        val origin = extractOrigin(payload.finalUrl) ?: BASE_URL
        val parsed = parseTracksDetailed(html, origin)
        val artists = parseArtistsFromHtml(html, origin, parsed.tracks)
        val albums = parseAlbumsFromHtml(html, origin)

        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            query = trimmed,
            requestUrl = payload.finalUrl.ifBlank { url },
            httpStatus = payload.code,
            durationMs = payload.durationMs,
            foundTracksCount = parsed.tracks.size,
            foundArtistsCount = artists.size,
            foundAlbumsCount = albums.size,
            availableFullStreamsCount = parsed.tracks.size,
            entityTypesSummary = "TRACK:${parsed.tracks.size}, ARTIST:${artists.size}, ALBUM:${albums.size}",
            message = "Поиск завершён",
        )

        return ProviderSearchBundle(
            tracks = parsed.tracks.take(limit),
            albums = albums.take(12),
            artists = artists.take(12),
            httpStatus = payload.code,
            excludedPreviewCount = parsed.skippedShortCount,
        )
    }

    override suspend fun fetchTrendingTracks(limit: Int): List<Track> {
        val payloadResult = runCatching { detailedFetcher("$BASE_URL/", "$BASE_URL/") }
        val err = payloadResult.exceptionOrNull()
        if (err != null) {
            if (err is CancellationException) throw err
            return emptyList()
        }
        val payload = payloadResult.getOrThrow()
        if (payload.body.isBlank()) return emptyList()
        val origin = extractOrigin(payload.finalUrl) ?: BASE_URL
        val parsed = parseTracksDetailed(payload.body, origin).tracks
        OnlineDiagnosticsLogger.log(
            providerName = displayName,
            requestUrl = payload.finalUrl.ifBlank { "$BASE_URL/" },
            httpStatus = payload.code,
            durationMs = payload.durationMs,
            foundTracksCount = parsed.size,
            availableFullStreamsCount = parsed.size,
            message = "Популярное загружено",
        )
        return parsed.take(limit)
    }

    override suspend fun fetchAlbumTracks(albumId: String): List<Track> {
        val path = if (albumId.startsWith("lmusic_path:")) {
            albumId.removePrefix("lmusic_path:")
        } else {
            return emptyList()
        }
        val url = resolveUrl(path, BASE_URL) ?: return emptyList()
        val payload = runCatching { detailedFetcher(url, "$BASE_URL/") }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return emptyList()
        if (payload.body.isBlank()) return emptyList()
        return parseTracksDetailed(payload.body, extractOrigin(payload.finalUrl) ?: BASE_URL).tracks
    }

    override suspend fun fetchArtistTracks(artistIdOrName: String, limit: Int): List<Track> {
        if (artistIdOrName.startsWith("lmusic_path:")) {
            val path = artistIdOrName.removePrefix("lmusic_path:")
            val url = resolveUrl(path, BASE_URL) ?: return emptyList()
            val payload = runCatching { detailedFetcher(url, "$BASE_URL/") }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return emptyList()
            if (payload.body.isBlank()) return emptyList()
            return parseTracksDetailed(payload.body, extractOrigin(payload.finalUrl) ?: BASE_URL)
                .tracks
                .take(limit)
        }
        val query = Uri.decode(artistIdOrName.removePrefix("lmusic_artist_q_"))
        if (query.isBlank()) return emptyList()
        return searchTracks(query, limit = (limit * 2).coerceAtMost(40))
            .filter { StrictFullTrackFilter.isTrackByArtist(it, query) }
            .take(limit)
    }

    override suspend fun fetchArtistProfile(artist: OnlineArtistItem): ArtistProfileBundle? {
        val targetNorm = StrictFullTrackFilter.normalizeForCompare(artist.name)

        suspend fun loadFromPath(path: String): ArtistProfileBundle? {
            val url = resolveUrl(path, BASE_URL) ?: return null
            val payload = runCatching { detailedFetcher(url, "$BASE_URL/") }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return null
            if (payload.body.isBlank()) return null
            val origin = extractOrigin(payload.finalUrl) ?: BASE_URL
            val rawTracks = parseTracksDetailed(payload.body, origin).tracks
            val matched = rawTracks.filter { StrictFullTrackFilter.isTrackByArtist(it, artist.name) }
            val tracks = matched.ifEmpty { rawTracks }
            val hero = ARTIST_HEADER_IMG_REGEX.find(payload.body)?.groupValues?.getOrNull(1)
                ?.takeUnless { isPlaceholderImage(it) }
                ?: OG_IMAGE_REGEX.find(payload.body)?.groupValues?.getOrNull(1)
                    ?.let { resolveUrl(it, origin) }
                    ?.takeUnless { isPlaceholderImage(it) }
                ?: artist.artworkUrl
                ?: tracks.firstNotNullOfOrNull { it.onlineArtUrl }
            val albums = parseAlbumsFromHtml(payload.body, origin)
            return ArtistProfileBundle(
                artist = artist.copy(artworkUrl = hero),
                tracks = tracks,
                albums = albums,
            )
        }

        if (artist.id.startsWith("lmusic_path:")) {
            val loaded = loadFromPath(artist.id.removePrefix("lmusic_path:"))
            if (loaded != null && loaded.tracks.isNotEmpty()) return loaded
        }

        val bundle = searchBundle(artist.name, limit = 30)
        val matchedCard = bundle.artists.firstOrNull {
            it.id.startsWith("lmusic_path:") &&
                StrictFullTrackFilter.normalizeForCompare(it.name) == targetNorm
        }
        if (matchedCard != null) {
            val loaded = loadFromPath(matchedCard.id.removePrefix("lmusic_path:"))
            if (loaded != null && loaded.tracks.isNotEmpty()) return loaded
        }

        val strictTracks = bundle.tracks.filter { StrictFullTrackFilter.isTrackByArtist(it, artist.name) }
        if (strictTracks.isEmpty()) return null
        return ArtistProfileBundle(
            artist = artist.copy(
                artworkUrl = artist.artworkUrl
                    ?: matchedCard?.artworkUrl
                    ?: strictTracks.firstNotNullOfOrNull { it.onlineArtUrl },
            ),
            tracks = strictTracks,
        )
    }

    internal data class ParseOutcome(
        val tracks: List<Track>,
        val skippedShortCount: Int,
    )

    internal fun parseTracksDetailed(html: String, baseOrigin: String = BASE_URL): ParseOutcome {
        if (html.isBlank()) return ParseOutcome(emptyList(), 0)
        val tracks = ArrayList<Track>()
        var skippedShort = 0
        val seenIds = HashSet<String>()

        for (match in CARD_BLOCK_REGEX.findAll(html)) {
            val fullCard = match.value
            val openTagEnd = fullCard.indexOf('>').takeIf { it > 0 } ?: continue
            val openTag = fullCard.substring(0, openTagEnd)
            val attrs = LinkedHashMap<String, String>()
            for (attr in ATTR_REGEX.findAll(openTag)) {
                val key = attr.groupValues[1].lowercase()
                val value = attr.groupValues[2].ifEmpty { attr.groupValues[3] }
                attrs[key] = unescapeHtml(value).trim()
            }

            val mp3Id = attrs["mp3_id"].orEmpty()
            val pageUrl = attrs["url"].orEmpty()
            if (pageUrl.contains("-rington", ignoreCase = true)) {
                skippedShort++
                continue
            }

            val title = attrs["song_name"].orEmpty()
            val artist = attrs["artist_name"].orEmpty().ifBlank { "Неизвестный исполнитель" }
            if (title.isBlank()) continue

            val rawStream = attrs["src_url"].orEmpty().ifBlank {
                if (mp3Id.isNotBlank()) "/api/stream/$mp3Id" else ""
            }
            val streamUrl = resolveUrl(rawStream, baseOrigin) ?: continue
            val rawDownload = attrs["download_url"].orEmpty().ifBlank {
                if (mp3Id.isNotBlank()) "/api/download/$mp3Id" else rawStream
            }
            val downloadUrl = resolveUrl(rawDownload, baseOrigin) ?: streamUrl

            val durationText = DURATION_REGEX.find(fullCard)?.groupValues?.getOrNull(1)
            val durationMs = parseDurationMs(durationText)
            if (durationMs in 1L until MIN_FULL_DURATION_MS) {
                skippedShort++
                continue
            }

            val coverUrl = attrs["cover_url"]
                ?.let { resolveUrl(it, baseOrigin) }
                ?.takeUnless { isPlaceholderImage(it) }

            val dedupKey = mp3Id.ifBlank { "${artist.lowercase()}|${title.lowercase()}" }
            if (!seenIds.add(dedupKey)) continue

            val stableId = OnlineTrackIdGenerator.deterministicNegativeId("lmusic_${mp3Id}_${artist.lowercase()}_${title.lowercase()}")
            tracks.add(
                Track(
                    id = stableId,
                    title = title,
                    artist = artist,
                    album = "Сингл",
                    albumId = OnlineTrackIdGenerator.deterministicNegativeId("lmusic_alb_${artist.lowercase()}"),
                    durationMs = durationMs,
                    contentUri = streamUrl,
                    albumArtUri = coverUrl,
                    filePath = "",
                    folderName = "Онлайн",
                    folderPath = "",
                    genre = null,
                    sizeBytes = 0L,
                    format = "MP3",
                    dateAddedSec = System.currentTimeMillis() / 1000L,
                    isOnline = true,
                    sourceId = sourceType.key,
                    sourceTrackId = mp3Id,
                    sourceName = displayName,
                    streamUrl = streamUrl,
                    downloadUrl = downloadUrl,
                    isDownloadable = true,
                    isPreview = false,
                    isFullTrack = true,
                    playbackAvailability = PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD,
                    onlineArtUrl = coverUrl,
                    licenseInfo = "Полный трек",
                ),
            )
        }

        return ParseOutcome(tracks = tracks, skippedShortCount = skippedShort)
    }

    internal fun parseArtistsFromHtml(
        html: String,
        baseOrigin: String = BASE_URL,
        tracks: List<Track> = emptyList(),
    ): List<OnlineArtistItem> {
        val artByArtist = tracks
            .filter { !it.onlineArtUrl.isNullOrBlank() }
            .associateBy({ StrictFullTrackFilter.normalizeForCompare(it.artist) }, { it.onlineArtUrl })
        val seen = LinkedHashMap<String, OnlineArtistItem>()
        for (m in ARTIST_HREF_REGEX.findAll(html)) {
            val path = m.groupValues[1].trim()
            val name = unescapeHtml(m.groupValues[2]).trim()
            if (path.isBlank() || name.length < 2) continue
            val norm = StrictFullTrackFilter.normalizeForCompare(name)
            if (seen.containsKey(norm)) continue
            seen[norm] = OnlineArtistItem(
                id = "lmusic_path:$path",
                name = name,
                artworkUrl = artByArtist[norm],
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.LMUSIC,
                entityType = OnlineEntityType.ARTIST,
            )
            if (seen.size >= 16) break
        }
        return seen.values.toList()
    }

    internal fun parseAlbumsFromHtml(html: String, baseOrigin: String = BASE_URL): List<OnlineAlbumItem> {
        val seen = LinkedHashMap<String, OnlineAlbumItem>()
        for (m in ALBUM_LINK_REGEX.findAll(html)) {
            val rawPath = m.groupValues[1].substringBefore('#').trim()
            if (rawPath.isBlank() || seen.containsKey(rawPath)) continue
            val inner = m.groupValues[2]
            val title = unescapeHtml(inner.replace(TAG_STRIP_REGEX, " ").replace(Regex("\\s+"), " ").trim())
            if (title.length < 2 || title.equals("Альбомы", ignoreCase = true)) continue
            val img = IMG_SRC_REGEX.find(inner)?.let {
                it.groupValues[1].ifBlank { it.groupValues[2] }
            }?.let { resolveUrl(it, baseOrigin) }?.takeUnless { isPlaceholderImage(it) }
            seen[rawPath] = OnlineAlbumItem(
                id = "lmusic_path:$rawPath",
                title = title,
                artist = "Сборник",
                artworkUrl = img,
                sourceId = sourceType.key,
                sourceName = displayName,
                sourceType = OnlineSourceType.LMUSIC,
                entityType = OnlineEntityType.ALBUM,
            )
            if (seen.size >= 14) break
        }
        return seen.values.toList()
    }

    private fun parseDurationMs(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val parts = raw.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun resolveUrl(raw: String?, baseOrigin: String): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$baseOrigin$trimmed"
            else -> "$baseOrigin/$trimmed"
        }
    }

    private fun extractOrigin(url: String): String? {
        val m = Regex("""^(https?://[^/?#]+)""", RegexOption.IGNORE_CASE).find(url) ?: return null
        return m.groupValues[1]
    }

    private fun isPlaceholderImage(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("data:") || lower.contains("favicon") || lower.contains("no-cover")
    }

    private fun unescapeHtml(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .trim()
}
