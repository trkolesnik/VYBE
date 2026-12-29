package com.example.data.online

import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track

/**
 * Strict full-track filter that categorically excludes 15s/30s previews, demos,
 * promo snippets, truncated clips, webpage URLs (/artist/, /album/, /song/),
 * and excluded sources (Deezer, iTunes, Free Music Archive, hitmoz.com).
 */
object StrictFullTrackFilter {

    const val MIN_FULL_DURATION_MS = 45_000L

    private val PREVIEW_URL_TOKENS = listOf(
        "cdns-preview",
        "dzcdn.net",
        "deezer.com",
        "audio-ssl.itunes.apple.com",
        "itunes.apple.com",
        "freemusicarchive",
        "preview-mp3",
        "/preview",
        "preview=",
        "_preview",
        "preview_",
        "_30s",
        "_15s",
        "30sec",
        "15sec",
        "snippet",
        "teaser",
        "trailer",
        "hitmoz.com",
    )

    private val BLOCKED_SOURCE_TOKENS = listOf(
        "deezer",
        "itunes",
        "freemusicarchive",
        "free music archive",
        "hitmoz",
    )

    private val NON_AUDIO_PAGE_PATH_SEGMENTS = listOf(
        "/artist/",
        "/artists/",
        "/album/",
        "/albums/",
        "/playlist/",
        "/playlists/",
        "/collection/",
        "/genre/",
        "/search",
    )

    private val FRAGMENT_MARKER_REGEX = Regex(
        """(?:^|[\s(\[\-_/.,])(preview|snippet|teaser|trailer|sample|demo|promo|30s|15s|30с|15с|превью|фрагмент|демо|промо|трейлер|огрызок|отрывок)(?:$|[\s)\]\-_/.,])""",
        RegexOption.IGNORE_CASE,
    )

    fun rejectionReason(track: Track): String? {
        if (!track.isOnline) return null
        if (track.isLive) {
            val liveUrl = track.streamUrl?.trim().orEmpty().ifBlank { track.contentUri.trim() }
            if (!liveUrl.startsWith("http://", ignoreCase = true) &&
                !liveUrl.startsWith("https://", ignoreCase = true)
            ) {
                return "Некорректная ссылка на эфир"
            }
            return null
        }
        if (!track.isFullTrack || track.isPreview || track.playbackAvailability == PlaybackAvailability.PREVIEW_ONLY) {
            return "Короткий фрагмент недоступен для воспроизведения"
        }
        if (track.playbackAvailability == PlaybackAvailability.UNAVAILABLE) {
            return "Аудиопоток недоступен"
        }
        val sourceKeyLower = "${track.sourceId} ${track.sourceName}".lowercase()
        if (BLOCKED_SOURCE_TOKENS.any { sourceKeyLower.contains(it) }) {
            return "Исключённый источник (${track.sourceName})"
        }

        val url = track.streamUrl?.trim().orEmpty().ifBlank { track.contentUri.trim() }
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return "Некорректная ссылка на аудиопоток"
        }
        if (isPreviewOrBlockedUrl(url)) {
            return "URL относится к Preview или заблокированному домену"
        }
        if (isWebPageUrlNotAudio(url)) {
            return "URL указывает на HTML-страницу, а не на аудиофайл"
        }
        if (track.title.isBlank() || track.artist.isBlank()) {
            return "Неполные метаданные трека"
        }
        if (track.durationMs in 1L until MIN_FULL_DURATION_MS) {
            return "Длительность ${track.durationMs / 1000L}с меньше 45с (вероятно Preview)"
        }
        if (hasFragmentMarkers(track)) {
            return "Название или теги содержат маркер Preview/Demo"
        }
        return null
    }

    fun isFullTrackCandidate(track: Track): Boolean = rejectionReason(track) == null

    fun isPreviewOrBlockedUrl(url: String): Boolean {
        val lower = url.lowercase()
        return PREVIEW_URL_TOKENS.any { token -> lower.contains(token) }
    }

    fun isWebPageUrlNotAudio(url: String): Boolean {
        val lowerPath = url.substringBefore('?').substringBefore('#').lowercase()
        if (lowerPath.endsWith(".html") || lowerPath.endsWith(".htm") || lowerPath.endsWith(".php")) {
            return true
        }
        val isExplicitAudioFile = lowerPath.endsWith(".mp3") ||
            lowerPath.endsWith(".m4a") ||
            lowerPath.endsWith(".ogg") ||
            lowerPath.endsWith(".flac") ||
            lowerPath.endsWith(".aac") ||
            lowerPath.endsWith(".wav") ||
            lowerPath.contains("/get/music/") ||
            lowerPath.contains("/stream") ||
            lowerPath.contains("/download")
        if (isExplicitAudioFile) return false
        return NON_AUDIO_PAGE_PATH_SEGMENTS.any { lowerPath.contains(it) }
    }

    fun hasFragmentMarkers(track: Track): Boolean {
        val fields = listOfNotNull(
            track.title,
            track.format,
            track.sourceName,
            track.licenseInfo,
        )
        return fields.any { text ->
            val lower = text.lowercase()
            lower.contains("30с") ||
                lower.contains("15с") ||
                lower.contains("30s") ||
                lower.contains("15s") ||
                lower.contains("превью") ||
                FRAGMENT_MARKER_REGEX.containsMatchIn(lower)
        }
    }

    fun normalizeTrack(track: Track): Track {
        val cleanTitle = track.title.replace(Regex("\\s+"), " ").trim()
        val cleanArtist = track.artist.replace(Regex("\\s+"), " ").trim()
        val cleanAlbum = track.album.replace(Regex("\\s+"), " ").trim().ifBlank { "Сингл" }
        val cleanFormat = track.format
            .replace("• CC", "", ignoreCase = true)
            .replace("30с", "", ignoreCase = true)
            .trim()
            .ifBlank { "MP3" }
        val resolvedSourceId = track.sourceId.ifBlank {
            when {
                track.isLive -> "radio"
                track.sourceName.contains("LMusic", ignoreCase = true) -> "lmusic"
                track.sourceName.contains("Hitmos", ignoreCase = true) -> "hitmos"
                track.sourceName.contains("Каталог", ignoreCase = true) -> "hitmos"
                else -> "online"
            }
        }
        return track.copy(
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum,
            format = cleanFormat,
            sourceId = resolvedSourceId,
        )
    }

    fun matchesQuery(track: Track, query: String): Boolean {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return true
        val haystack = normalizeForCompare("${track.title} ${track.artist} ${track.album}")
        return tokens.any { token -> haystack.contains(token) }
    }

    fun matchesEntityQuery(text: String, query: String): Boolean {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return true
        val haystack = normalizeForCompare(text)
        return tokens.any { token -> haystack.contains(token) }
    }

    private val ARTIST_CREDIT_SPLIT_REGEX = Regex(
        """(?i)\s*(?:,|&|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\bи\b|×|/)\s*""",
    )

    fun isTrackByArtist(track: Track, targetArtistName: String): Boolean {
        val normTarget = normalizeForCompare(targetArtistName)
        if (normTarget.isBlank()) return false
        val normTrackArtist = normalizeForCompare(track.artist)
        if (normTrackArtist == normTarget) return true
        val artistCredits = track.artist
            .split(ARTIST_CREDIT_SPLIT_REGEX)
            .map { normalizeForCompare(it) }
            .filter { it.isNotBlank() }
        return artistCredits.any { it == normTarget }
    }

    private val SPEED_EDIT_MARKERS = listOf(
        "slowed",
        "reverb",
        "sped up",
        "speed up",
        "nightcore",
        "8d audio",
        "8d",
        "замедл",
        "ускорен",
        "bass boosted",
    )

    private val ALT_VERSION_MARKERS = listOf(
        "remix",
        "ремикс",
        "cover",
        "кавер",
        "karaoke",
        "караоке",
        "instrumental",
        "минус",
        "live",
    )

    fun relevanceScore(track: Track, query: String): Int {
        var score = 0
        // Priority #1: primary catalog, #2: lmusic.kz
        if (track.sourceId == "hitmos") {
            score += 10_000
        } else if (track.sourceId == "lmusic") {
            score += 8_500
        }
        val normQuery = normalizeForCompare(query)
        val normTitle = normalizeForCompare(track.title)
        val normArtist = normalizeForCompare(track.artist)
        val normAlbum = normalizeForCompare(track.album)
        val tokens = tokenize(query)

        if (normQuery.isNotBlank()) {
            if (normTitle == normQuery || normArtist == normQuery) score += 2_000
            if (normTitle.contains(normQuery)) score += 900
            if (normArtist.contains(normQuery)) score += 700
            if (normAlbum.contains(normQuery)) score += 450
            if (tokens.isNotEmpty() && tokens.all { t ->
                    normTitle.contains(t) || normArtist.contains(t) || normAlbum.contains(t)
                }
            ) {
                score += 600
            }
        }

        // Penalize slowed/reverb/sped-up/nightcore/remix edits unless user explicitly searched for them
        val titleAndAlbum = "$normTitle $normAlbum"
        val userAskedForSpeedEdit = SPEED_EDIT_MARKERS.any { normQuery.contains(it) }
        if (!userAskedForSpeedEdit && SPEED_EDIT_MARKERS.any { titleAndAlbum.contains(it) }) {
            score -= 4_000
        }
        val userAskedForAltVersion = ALT_VERSION_MARKERS.any { normQuery.contains(it) }
        if (!userAskedForAltVersion && ALT_VERSION_MARKERS.any { titleAndAlbum.contains(it) }) {
            score -= 1_200
        }

        if (track.isDownloadable) score += 120
        if (!track.onlineArtUrl.isNullOrBlank()) score += 80
        if (track.durationMs >= 90_000L) score += 50
        return score
    }

    fun deduplicateAndRank(tracks: List<Track>, query: String = ""): List<Track> {
        val grouped = LinkedHashMap<String, Track>()
        val sortedByQuality = tracks.sortedByDescending { relevanceScore(it, query) }

        for (raw in sortedByQuality) {
            val track = normalizeTrack(raw)
            val key = "${normalizeForCompare(track.artist)}|${normalizeForCompare(track.title)}"
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = track
            } else {
                val mergedArt = existing.onlineArtUrl ?: track.onlineArtUrl
                val preferNew = existing.sourceId != "hitmos" && track.sourceId == "hitmos"
                grouped[key] = if (preferNew) {
                    track.copy(onlineArtUrl = track.onlineArtUrl ?: mergedArt)
                } else {
                    existing.copy(onlineArtUrl = mergedArt)
                }
            }
        }
        return grouped.values.sortedByDescending { relevanceScore(it, query) }
    }

    internal fun normalizeForCompare(raw: String): String {
        return raw.lowercase()
            .replace('ё', 'е')
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tokenize(raw: String): List<String> {
        return normalizeForCompare(raw)
            .split(' ')
            .filter { it.length >= 2 }
            .distinct()
    }
}
