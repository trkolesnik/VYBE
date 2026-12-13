package com.example.data.online

import android.content.Context
import com.example.data.db.CachedRecommendationEntity
import com.example.data.db.DownloadDao
import com.example.data.db.FavoriteArtistDao
import com.example.data.db.SavedTrackDao
import com.example.data.db.TrackStatDao
import com.example.data.db.WaveDao
import com.example.data.repository.TrackPersistenceMapper
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.ArtistProfileData
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSearchResult
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class OnlineMusicRepository(
    private val context: Context,
    private val trackStatDao: TrackStatDao,
    private val providers: List<MusicSourceProvider> = listOf(
        HitmosMusicProvider(),
        SoundCloudMusicProvider(),
        AudiusMusicProvider(),
        JamendoMusicProvider(),
        InternetArchiveMusicProvider(),
    ),
    private val streamVerifier: StreamVerificationService = OkHttpStreamVerifier(),
    private val networkChecker: () -> Boolean = { VybeNetworkClient.isNetworkAvailable(context) },
    private val downloadDao: DownloadDao? = null,
    private val favoriteArtistDao: FavoriteArtistDao? = null,
    private val savedTrackDao: SavedTrackDao? = null,
    private val waveDao: WaveDao? = null,
) {
    private val _rawTrending = MutableStateFlow<List<Track>>(emptyList())
    private val _isTrendingLoading = MutableStateFlow(false)
    val isTrendingLoading: StateFlow<Boolean> = _isTrendingLoading.asStateFlow()

    private val _trendingError = MutableStateFlow<String?>(null)
    val trendingError: StateFlow<String?> = _trendingError.asStateFlow()

    private val _knownOnlineMap = ConcurrentHashMap<Long, Track>()
    private val _knownOnlineByCompositeKey = ConcurrentHashMap<String, Track>()
    private val trendingMutex = Mutex()

    val isOnlineAvailable: Boolean
        get() = networkChecker()

    val trendingTracksFlow: Flow<List<Track>> = combine(
        _rawTrending,
        trackStatDao.observeAllStats(),
        downloadDao?.observeAll() ?: MutableStateFlow(emptyList()),
    ) { raw, stats, downloads ->
        val favMap = stats.associateBy { it.trackId }
        val dlByUrl = TrackPersistenceMapper.indexCompletedDownloadsByUrl(downloads)
        raw.map { t ->
            val st = favMap[t.id]
            val dl = t.downloadUrl?.let { dlByUrl[it] } ?: t.streamUrl?.let { dlByUrl[it] }
            val verifiedOffline = dl?.let {
                TrackPersistenceMapper.resolveVerifiedOfflineUri(
                    TrackPersistenceMapper.toSavedEntity(t),
                    it,
                )
            } ?: t.localOfflineUri
            t.copy(
                isFavorite = st?.isFavorite ?: t.isFavorite,
                playCount = st?.playCount ?: t.playCount,
                lastPlayedAt = st?.lastPlayedAt ?: t.lastPlayedAt,
                localOfflineUri = verifiedOffline,
            )
        }
    }

    val favoriteIdsFlow: Flow<Set<Long>> = trackStatDao.observeAllStats().map { stats ->
        stats.asSequence().filter { it.isFavorite }.mapTo(HashSet()) { it.trackId }
    }

    fun getKnownOnlineTrack(trackId: Long): Track? = _knownOnlineMap[trackId]

    fun getKnownOnlineTrack(trackId: Long, sourceId: String?): Track? {
        if (!sourceId.isNullOrBlank()) {
            _knownOnlineByCompositeKey["$sourceId:$trackId"]?.let { return it }
        }
        val candidate = _knownOnlineMap[trackId] ?: return null
        if (!sourceId.isNullOrBlank() && candidate.sourceId.isNotBlank() && candidate.sourceId != sourceId) {
            return null
        }
        return candidate
    }

    fun allKnownOnlineTracks(): List<Track> = _knownOnlineMap.values.toList()

    fun registerTracks(tracks: List<Track>) {
        tracks.forEach { t ->
            if (t.isOnline && StrictFullTrackFilter.isFullTrackCandidate(t)) {
                val normalized = StrictFullTrackFilter.normalizeTrack(t)
                _knownOnlineMap[normalized.id] = normalized
                _knownOnlineByCompositeKey["${normalized.sourceId}:${normalized.id}"] = normalized
            }
        }
    }

    private fun orderedProviders(): List<MusicSourceProvider> =
        providers
            .filter {
                val key = it.sourceType.key.lowercase()
                key != "deezer" && key != "itunes"
            }
            .sortedBy { it.sourceType.priority }

    suspend fun loadTrending(forceRefresh: Boolean = false) {
        if (!forceRefresh && _rawTrending.value.isNotEmpty()) return
        trendingMutex.withLock {
            if (!forceRefresh && _rawTrending.value.isNotEmpty()) return
            if (!networkChecker()) {
                val cached = loadCachedCategoryTracks("POPULAR")
                if (cached.isNotEmpty()) {
                    registerTracks(cached)
                    _rawTrending.value = cached
                    _trendingError.value = null
                } else {
                    _trendingError.value = OnlineErrorType.SOURCE_UNAVAILABLE.title
                }
                OnlineDiagnosticsLogger.log(
                    providerName = "OnlineCatalog",
                    errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                    errorReason = "Нет подключения к интернету",
                    message = "Нет подключения к интернету при загрузке популярного (кэш=${cached.size})",
                )
                return
            }
            _isTrendingLoading.value = true
            _trendingError.value = null
            try {
                val verified = withContext(Dispatchers.IO) {
                    val collected = coroutineScope {
                        orderedProviders()
                            .map { provider ->
                                async {
                                    runCatching { provider.fetchTrendingTracks(limit = 16) }
                                        .onFailure { if (it is CancellationException) throw it }
                                        .getOrDefault(emptyList())
                                }
                            }.awaitAll().flatten()
                    }
                    val candidates = StrictFullTrackFilter.deduplicateAndRank(
                        collected.filter { StrictFullTrackFilter.isFullTrackCandidate(it) },
                    )
                    verifyTracksConcurrently(candidates.take(28))
                }
                registerTracks(verified)
                persistSnapshotsAndCache("POPULAR", verified)
                _rawTrending.value = verified
                if (verified.isEmpty()) {
                    _trendingError.value = OnlineErrorType.FULL_VERSION_UNAVAILABLE.title
                }
            } finally {
                _isTrendingLoading.value = false
            }
        }
    }

    private suspend fun loadCachedCategoryTracks(category: String): List<Track> {
        val sDao = savedTrackDao ?: return emptyList()
        val statMap = trackStatDao.observeAllStats().first().associateBy { it.trackId }
        val dlByUrl = downloadDao?.observeAll()?.first()
            ?.let { TrackPersistenceMapper.indexCompletedDownloadsByUrl(it) }
            .orEmpty()
        val cachedIds = waveDao?.getByCategory(category, limit = 28)?.map { it.trackId }.orEmpty()
        val mapped = cachedIds.mapNotNull { id ->
            val entity = sDao.getById(id) ?: return@mapNotNull null
            val dl = entity.downloadUrl?.let { dlByUrl[it] } ?: entity.streamUrl?.let { dlByUrl[it] }
            TrackPersistenceMapper.toDomainTrack(entity, statMap[id], dl)
        }
        return mapped
    }

    private suspend fun persistSnapshotsAndCache(category: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        savedTrackDao?.let { sDao ->
            val entities = tracks.filter { it.isOnline }.map { track ->
                val existing = sDao.getById(track.id)
                TrackPersistenceMapper.toSavedEntity(track, existing)
            }
            if (entities.isNotEmpty()) {
                sDao.upsertAll(entities)
            }
        }
        waveDao?.let { wDao ->
            wDao.clearCategory(category)
            val now = System.currentTimeMillis()
            val recs = tracks.mapIndexed { index, track ->
                CachedRecommendationEntity(
                    trackId = track.id,
                    category = category,
                    score = (tracks.size - index).toDouble(),
                    reason = "Популярное в VYBE",
                    updatedAt = now,
                )
            }
            wDao.upsertRecommendations(recs)
        }
    }

    /**
     * Unified Multi-Source Full Track Search Engine (Priority #1 Hitmos.fm):
     * 1. Queries full-track catalogs concurrently (Hitmos.fm, SoundCloud, Audius, Jamendo, Internet Archive)
     * 2. Separates Track, Artist, Album, and Playlist entities
     * 3. Never uses Deezer, iTunes Preview, Free Music Archive, or <45s previews
     * 4. Verifies actual audio stream availability & full track length
     * 5. Preserves structured cancellation and logs complete sanitized diagnostics
     */
    suspend fun searchCatalog(query: String): OnlineSearchResult {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return OnlineSearchResult()
        if (!networkChecker()) {
            OnlineDiagnosticsLogger.log(
                providerName = "SearchEngine",
                query = trimmed,
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorReason = "Нет подключения к интернету",
                message = "Поиск отклонён: нет подключения к интернету",
            )
            return OnlineSearchResult(
                errorType = OnlineErrorType.SOURCE_UNAVAILABLE,
                errorTitle = OnlineErrorType.SOURCE_UNAVAILABLE.title,
                errorMessage = "Нет подключения к интернету. Локальная библиотека доступна полностью.",
                isOffline = true,
            )
        }

        val searchStartMs = System.currentTimeMillis()
        return withContext(Dispatchers.IO) {
            coroutineScope {
                val activeProviders = orderedProviders()
                val bundleTasks = activeProviders.map { provider ->
                    async {
                        provider to runCatching { provider.searchBundle(trimmed, limit = 20) }
                            .onFailure { if (it is CancellationException) throw it }
                    }
                }
                val bundleResults = bundleTasks.awaitAll()

                val allRawTracks = ArrayList<Track>()
                val allAlbums = ArrayList<OnlineAlbumItem>()
                val allArtists = ArrayList<OnlineArtistItem>()
                val allPlaylists = ArrayList<OnlinePlaylistItem>()
                val providerErrors = ArrayList<OnlineErrorType>()
                var excludedPreviewsCount = 0
                var providerSuccessCount = 0

                for ((provider, result) in bundleResults) {
                    val bundle = result.getOrNull()
                    if (bundle == null) {
                        val err = result.exceptionOrNull()
                        if (err is CancellationException) throw err
                        val code = (err as? HttpStatusException)?.code
                        val errType = if (code in 400..499 && code != 403 && code != 429) {
                            OnlineErrorType.SEARCH_ERROR
                        } else {
                            OnlineErrorType.SOURCE_UNAVAILABLE
                        }
                        providerErrors.add(errType)
                        OnlineDiagnosticsLogger.log(
                            providerName = provider.displayName,
                            query = trimmed,
                            httpStatus = code,
                            errorType = errType,
                            errorReason = err?.message ?: "unknown",
                            message = "Сбой searchBundle: ${err?.message ?: "unknown"}",
                        )
                    } else {
                        if (bundle.errorType != null) {
                            providerErrors.add(bundle.errorType)
                        } else {
                            providerSuccessCount++
                        }
                        excludedPreviewsCount += bundle.excludedPreviewCount
                        allRawTracks.addAll(bundle.tracks)
                        allAlbums.addAll(bundle.albums)
                        allArtists.addAll(bundle.artists)
                        allPlaylists.addAll(bundle.playlists)
                    }
                }

                val relevantCandidates = ArrayList<Track>()
                for (candidate in allRawTracks) {
                    if (!StrictFullTrackFilter.matchesQuery(candidate, trimmed)) continue
                    val rejection = StrictFullTrackFilter.rejectionReason(candidate)
                    if (rejection == null) {
                        relevantCandidates.add(candidate)
                    } else {
                        excludedPreviewsCount++
                        OnlineDiagnosticsLogger.log(
                            providerName = candidate.sourceName.ifBlank { candidate.sourceId },
                            query = trimmed,
                            excludedPreviewReason = rejection,
                            errorReason = rejection,
                            message = "Отброшен кандидат «${candidate.artist} — ${candidate.title}»",
                        )
                    }
                }

                val dedupedCandidates = StrictFullTrackFilter.deduplicateAndRank(relevantCandidates, trimmed)
                val verifiedTracks = verifyTracksConcurrently(dedupedCandidates.take(36))
                val rankedVerified = StrictFullTrackFilter.deduplicateAndRank(verifiedTracks, trimmed)

                val albums = allAlbums
                    .sortedBy { it.sourceType.priority }
                    .distinctBy { "${StrictFullTrackFilter.normalizeForCompare(it.title)}|${StrictFullTrackFilter.normalizeForCompare(it.artist)}" }
                val artists = allArtists
                    .sortedBy { it.sourceType.priority }
                    .distinctBy { StrictFullTrackFilter.normalizeForCompare(it.name) }
                val playlists = allPlaylists
                    .sortedBy { it.sourceType.priority }
                    .distinctBy { "${StrictFullTrackFilter.normalizeForCompare(it.title)}|${StrictFullTrackFilter.normalizeForCompare(it.creator)}" }

                registerTracks(rankedVerified)
                val totalDurationMs = (System.currentTimeMillis() - searchStartMs).coerceAtLeast(0L)

                var detectedErrorType: OnlineErrorType? = null
                var detectedErrorMessage: String? = null

                if (rankedVerified.isEmpty()) {
                    detectedErrorType = when {
                        dedupedCandidates.isNotEmpty() -> OnlineErrorType.FULL_VERSION_UNAVAILABLE
                        providerSuccessCount == 0 && providerErrors.isNotEmpty() -> {
                            when {
                                providerErrors.all { it == OnlineErrorType.PARSE_ERROR } -> OnlineErrorType.PARSE_ERROR
                                providerErrors.any { it == OnlineErrorType.PARSE_ERROR } &&
                                    providerErrors.none { it == OnlineErrorType.SOURCE_UNAVAILABLE } -> OnlineErrorType.PARSE_ERROR
                                providerErrors.any { it == OnlineErrorType.SEARCH_ERROR } &&
                                    providerErrors.none { it == OnlineErrorType.SOURCE_UNAVAILABLE } -> OnlineErrorType.SEARCH_ERROR
                                else -> OnlineErrorType.SOURCE_UNAVAILABLE
                            }
                        }
                        excludedPreviewsCount > 0 -> OnlineErrorType.PREVIEW_ONLY_SOURCE
                        else -> OnlineErrorType.TRACK_NOT_FOUND
                    }

                    detectedErrorMessage = when (detectedErrorType) {
                        OnlineErrorType.SOURCE_UNAVAILABLE ->
                            "Онлайн-источники сейчас не отвечают. Проверьте сеть или попробуйте позже."
                        OnlineErrorType.SEARCH_ERROR ->
                            "Не удалось выполнить поисковый запрос к онлайн-каталогу."
                        OnlineErrorType.PARSE_ERROR ->
                            "Источник вернул некорректный формат ответа. Подробности в диагностике."
                        OnlineErrorType.FULL_VERSION_UNAVAILABLE ->
                            "Найдены записи (${dedupedCandidates.size}), но их полные аудиопотоки недоступны для воспроизведения."
                        OnlineErrorType.PREVIEW_ONLY_SOURCE ->
                            "Найдены только короткие фрагменты. Полная версия трека на разрешённых источниках не найдена."
                        OnlineErrorType.TRACK_NOT_FOUND ->
                            "По запросу «$trimmed» композиции не найдены."
                        else -> detectedErrorType.defaultMessage
                    }

                    OnlineDiagnosticsLogger.log(
                        providerName = "SearchEngine",
                        query = trimmed,
                        durationMs = totalDurationMs,
                        foundTracksCount = 0,
                        foundArtistsCount = artists.size,
                        foundAlbumsCount = albums.size,
                        availableFullStreamsCount = 0,
                        entityTypesSummary = "TRACK:0, ARTIST:${artists.size}, ALBUM:${albums.size}, PLAYLIST:${playlists.size}",
                        excludedPreviewReason = if (excludedPreviewsCount > 0) "Исключено коротких/неполных: $excludedPreviewsCount" else null,
                        fullUnavailableReason = if (dedupedCandidates.isNotEmpty()) {
                            "Не прошли проверку потока: ${dedupedCandidates.size}"
                        } else null,
                        errorReason = detectedErrorMessage,
                        errorType = detectedErrorType,
                        message = detectedErrorMessage,
                    )
                } else {
                    OnlineDiagnosticsLogger.log(
                        providerName = "SearchEngine",
                        query = trimmed,
                        durationMs = totalDurationMs,
                        foundTracksCount = rankedVerified.size,
                        foundArtistsCount = artists.size,
                        foundAlbumsCount = albums.size,
                        availableFullStreamsCount = rankedVerified.size,
                        entityTypesSummary = "TRACK:${rankedVerified.size}, ARTIST:${artists.size}, ALBUM:${albums.size}, PLAYLIST:${playlists.size}",
                        excludedPreviewReason = if (excludedPreviewsCount > 0) "Отброшено Preview: $excludedPreviewsCount" else null,
                        message = "Поиск успешен; приоритетный источник: ${rankedVerified.first().sourceName}",
                    )
                }

                OnlineSearchResult(
                    tracks = rankedVerified,
                    albums = albums,
                    artists = artists,
                    playlists = playlists,
                    errorType = detectedErrorType,
                    errorTitle = detectedErrorType?.title,
                    errorMessage = detectedErrorMessage,
                    isOffline = false,
                    fullTrackNotFound = detectedErrorType == OnlineErrorType.FULL_VERSION_UNAVAILABLE ||
                        detectedErrorType == OnlineErrorType.PREVIEW_ONLY_SOURCE ||
                        detectedErrorType == OnlineErrorType.TRACK_NOT_FOUND,
                )
            }
        }
    }

    suspend fun fetchAlbumTracks(album: OnlineAlbumItem): List<Track> {
        if (!networkChecker()) return emptyList()
        return withContext(Dispatchers.IO) {
            val directProvider = providers.firstOrNull { it.sourceType == album.sourceType }
            val directRaw = directProvider?.let {
                runCatching { it.fetchAlbumTracks(album.id) }
                    .onFailure { err -> if (err is CancellationException) throw err }
                    .getOrDefault(emptyList())
            }.orEmpty()
                .filter { StrictFullTrackFilter.isFullTrackCandidate(it) }

            val candidatePool = if (directRaw.isNotEmpty()) {
                directRaw
            } else {
                val query = "${album.artist} ${album.title}".trim()
                coroutineScope {
                    orderedProviders()
                        .map { p ->
                            async {
                                runCatching { p.searchTracks(query, limit = 16) }
                                    .onFailure { if (it is CancellationException) throw it }
                                    .getOrDefault(emptyList())
                            }
                        }
                        .awaitAll()
                        .flatten()
                        .filter { StrictFullTrackFilter.isFullTrackCandidate(it) }
                }
            }

            val deduped = StrictFullTrackFilter.deduplicateAndRank(candidatePool, "${album.artist} ${album.title}")
            val verified = verifyTracksConcurrently(deduped.take(30))
            registerTracks(verified)
            OnlineDiagnosticsLogger.log(
                providerName = album.sourceName,
                query = "album:${album.title}",
                foundTracksCount = verified.size,
                availableFullStreamsCount = verified.size,
                entityTypesSummary = "ALBUM->TRACK:${verified.size}",
                fullUnavailableReason = if (verified.isEmpty()) "Полные треки альбома недоступны" else null,
                message = "Открытие альбома «${album.title}»",
            )
            verified
        }
    }

    suspend fun fetchArtistTracks(artist: OnlineArtistItem): List<Track> {
        if (!networkChecker()) return emptyList()
        return withContext(Dispatchers.IO) {
            val directProvider = providers.firstOrNull { it.sourceType == artist.sourceType }
            val directRaw = directProvider?.let {
                runCatching { it.fetchArtistTracks(artist.id, limit = 30) }
                    .onFailure { err -> if (err is CancellationException) throw err }
                    .getOrDefault(emptyList())
            }.orEmpty()
                .filter { StrictFullTrackFilter.isFullTrackCandidate(it) }

            val directMatched = directRaw.filter { StrictFullTrackFilter.isTrackByArtist(it, artist.name) }
            val candidatePool = when {
                directMatched.isNotEmpty() -> directMatched
                directRaw.isNotEmpty() && artist.id.startsWith("hitmos_path:") -> directRaw
                else -> {
                    coroutineScope {
                        orderedProviders()
                            .map { p ->
                                async {
                                    runCatching { p.searchTracks(artist.name, limit = 25) }
                                        .onFailure { if (it is CancellationException) throw it }
                                        .getOrDefault(emptyList())
                                }
                            }
                            .awaitAll()
                            .flatten()
                            .filter {
                                StrictFullTrackFilter.isFullTrackCandidate(it) &&
                                    StrictFullTrackFilter.isTrackByArtist(it, artist.name)
                            }
                    }
                }
            }

            val deduped = StrictFullTrackFilter.deduplicateAndRank(candidatePool, artist.name)
            val verified = enrichWithLocalStats(verifyTracksConcurrently(deduped.take(30)))
            registerTracks(verified)
            OnlineDiagnosticsLogger.log(
                providerName = artist.sourceName,
                query = "artist:${artist.name}",
                foundTracksCount = verified.size,
                availableFullStreamsCount = verified.size,
                entityTypesSummary = "ARTIST->TRACK:${verified.size}",
                fullUnavailableReason = if (verified.isEmpty()) "Полные треки исполнителя недоступны" else null,
                message = "Открытие исполнителя «${artist.name}»",
            )
            verified
        }
    }

    suspend fun fetchArtistProfile(
        artist: OnlineArtistItem,
        localTracks: List<Track> = emptyList(),
        localAlbums: List<AlbumGroup> = emptyList(),
        allLocalArtists: List<ArtistGroup> = emptyList(),
    ): ArtistProfileData = withContext(Dispatchers.IO) {
        val artistKey = TrackPersistenceMapper.artistKey(artist.name)
        val storedArtist = favoriteArtistDao?.getByKey(artistKey)

        val matchedLocalTracks = localTracks.filter {
            StrictFullTrackFilter.isTrackByArtist(it, artist.name)
        }
        val matchedLocalAlbums = localAlbums.filter { alb ->
            StrictFullTrackFilter.normalizeForCompare(alb.artist) == StrictFullTrackFilter.normalizeForCompare(artist.name) ||
                alb.tracks.any { StrictFullTrackFilter.isTrackByArtist(it, artist.name) }
        }

        val bundle: ArtistProfileBundle? = if (artist.sourceId != "local" && networkChecker()) {
            val preferredProvider = providers.firstOrNull { it.sourceType == artist.sourceType }
            val primary = preferredProvider?.let {
                runCatching { it.fetchArtistProfile(artist) }
                    .onFailure { err -> if (err is CancellationException) throw err }
                    .getOrNull()
            }
            if (primary != null && primary.tracks.isNotEmpty()) {
                primary
            } else {
                // Try Hitmos and other active providers cleanly with strict artist filter
                val fallbackTracks = coroutineScope {
                    orderedProviders()
                        .map { p ->
                            async {
                                runCatching { p.searchTracks(artist.name, limit = 25) }
                                    .onFailure { if (it is CancellationException) throw it }
                                    .getOrDefault(emptyList())
                            }
                        }
                        .awaitAll()
                        .flatten()
                        .filter {
                            StrictFullTrackFilter.isFullTrackCandidate(it) &&
                                StrictFullTrackFilter.isTrackByArtist(it, artist.name)
                        }
                }
                primary?.copy(
                    tracks = StrictFullTrackFilter.deduplicateAndRank(primary.tracks + fallbackTracks, artist.name),
                ) ?: ArtistProfileBundle(
                    artist = artist,
                    tracks = StrictFullTrackFilter.deduplicateAndRank(fallbackTracks, artist.name),
                )
            }
        } else {
            null
        }

        val onlineVerified = if (bundle != null && bundle.tracks.isNotEmpty()) {
            val verified = verifyTracksConcurrently(
                StrictFullTrackFilter.deduplicateAndRank(
                    bundle.tracks.filter {
                        StrictFullTrackFilter.isFullTrackCandidate(it) &&
                            (StrictFullTrackFilter.isTrackByArtist(it, artist.name) || artist.id.startsWith("hitmos_path:"))
                    },
                    artist.name,
                ).take(35),
            )
            registerTracks(verified)
            enrichWithLocalStats(verified)
        } else {
            emptyList()
        }

        // Also include saved/downloaded tracks for this artist when offline or as local backup
        val savedForArtist = savedTrackDao?.observeAll()?.first().orEmpty()
            .let { entities ->
                val statMap = trackStatDao.observeAllStats().first().associateBy { it.trackId }
                val dlByUrl = downloadDao?.observeAll()?.first()
                    ?.let { TrackPersistenceMapper.indexCompletedDownloadsByUrl(it) }
                    .orEmpty()
                entities.mapNotNull { entity ->
                    val dl = entity.downloadUrl?.let { dlByUrl[it] } ?: entity.streamUrl?.let { dlByUrl[it] }
                    val domain = TrackPersistenceMapper.toDomainTrack(entity, statMap[entity.trackId], dl)
                    if (StrictFullTrackFilter.isTrackByArtist(domain, artist.name)) domain else null
                }
            }

        val combinedTracks = buildList {
            addAll(matchedLocalTracks)
            val existingKeys = matchedLocalTracks.mapTo(HashSet()) {
                "${StrictFullTrackFilter.normalizeForCompare(it.artist)}|${StrictFullTrackFilter.normalizeForCompare(it.title)}"
            }
            (onlineVerified + savedForArtist).forEach { track ->
                val key = "${StrictFullTrackFilter.normalizeForCompare(track.artist)}|${StrictFullTrackFilter.normalizeForCompare(track.title)}"
                if (existingKeys.add(key)) {
                    add(track)
                }
            }
        }

        val topTracks = combinedTracks
            .sortedWith(
                compareByDescending<Track> { it.playCount }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { StrictFullTrackFilter.relevanceScore(it, artist.name) },
            )
            .take(10)

        val resolvedArt = bundle?.artist?.artworkUrl
            ?: artist.artworkUrl
            ?: storedArtist?.artworkUrl
            ?: matchedLocalTracks.firstNotNullOfOrNull { it.customArtPath ?: it.albumArtUri ?: it.onlineArtUrl }
            ?: combinedTracks.firstNotNullOfOrNull { it.onlineArtUrl ?: it.albumArtUri }

        val resolvedBio = bundle?.bio?.takeIf { it.isNotBlank() } ?: storedArtist?.bio
        val resolvedGenres = (bundle?.genres.orEmpty() +
            combinedTracks.mapNotNull { it.genre?.trim()?.takeIf { g -> g.isNotEmpty() } } +
            storedArtist?.genres?.split(",")?.map { it.trim() }.orEmpty())
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(6)

        val similarLocal = if (resolvedGenres.isNotEmpty()) {
            val genreSet = resolvedGenres.map { it.lowercase() }.toSet()
            allLocalArtists.filter { other ->
                !other.name.equals(artist.name, ignoreCase = true) &&
                    other.tracks.any { t -> t.genre?.trim()?.lowercase() in genreSet }
            }.take(8)
        } else {
            emptyList()
        }

        val resolvedSourceId = bundle?.artist?.sourceId?.takeIf { it.isNotBlank() }
            ?: artist.sourceId.ifBlank { if (matchedLocalTracks.isNotEmpty()) "local" else "online" }
        val resolvedSourceName = when {
            matchedLocalTracks.isNotEmpty() && onlineVerified.isNotEmpty() -> "Медиатека и ${artist.sourceName}"
            matchedLocalTracks.isNotEmpty() && onlineVerified.isEmpty() -> "Локальная библиотека"
            else -> bundle?.artist?.sourceName ?: artist.sourceName
        }

        ArtistProfileData(
            artistKey = artistKey,
            name = artist.name,
            sourceId = resolvedSourceId,
            sourceArtistId = bundle?.artist?.id ?: artist.id,
            sourceName = resolvedSourceName,
            artworkUrl = resolvedArt,
            bio = resolvedBio,
            listenersLabel = bundle?.listenersLabel,
            genres = resolvedGenres,
            isOnline = onlineVerified.isNotEmpty() || artist.sourceId != "local",
            isFollowed = storedArtist?.isFavorite == true,
            totalPlays = maxOf(
                storedArtist?.playCount ?: 0,
                combinedTracks.sumOf { it.playCount },
            ),
            topTracks = topTracks,
            allTracks = combinedTracks,
            localAlbums = matchedLocalAlbums,
            onlineAlbums = bundle?.albums.orEmpty(),
            similarArtists = bundle?.similarArtists.orEmpty(),
            similarLocalArtists = similarLocal,
        )
    }

    suspend fun searchAlbumsForDiscovery(queries: List<String>, limit: Int = 10): List<OnlineAlbumItem> {
        if (!networkChecker()) return emptyList()
        return withContext(Dispatchers.IO) {
            val collected = coroutineScope {
                queries.take(3).flatMap { q ->
                    orderedProviders().take(3).map { p ->
                        async {
                            runCatching { p.searchAlbums(q, limit = 6) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrDefault(emptyList())
                        }
                    }
                }.awaitAll().flatten()
            }
            collected
                .filter { !it.title.isBlank() && !it.artworkUrl.isNullOrBlank() }
                .sortedBy { it.sourceType.priority }
                .distinctBy { "${StrictFullTrackFilter.normalizeForCompare(it.title)}|${StrictFullTrackFilter.normalizeForCompare(it.artist)}" }
                .take(limit)
        }
    }

    suspend fun searchTracksForWave(queries: List<String>, limitPerQuery: Int = 12): List<Track> {
        if (!networkChecker() || queries.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            val raw = coroutineScope {
                queries.take(4).flatMap { q ->
                    orderedProviders().take(3).map { p ->
                        async {
                            runCatching { p.searchTracks(q, limit = limitPerQuery) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrDefault(emptyList())
                        }
                    }
                }.awaitAll().flatten()
            }
            val filtered = raw.filter { StrictFullTrackFilter.isFullTrackCandidate(it) }
            val deduped = StrictFullTrackFilter.deduplicateAndRank(filtered)
            val verified = verifyTracksConcurrently(deduped.take(30))
            val enriched = enrichWithLocalStats(verified)
            registerTracks(enriched)
            enriched
        }
    }

    private suspend fun enrichWithLocalStats(tracks: List<Track>): List<Track> {
        if (tracks.isEmpty()) return tracks
        val statMap = trackStatDao.observeAllStats().first().associateBy { it.trackId }
        val dlByUrl = downloadDao?.observeAll()?.first()
            ?.let { TrackPersistenceMapper.indexCompletedDownloadsByUrl(it) }
            .orEmpty()
        return tracks.map { t ->
            val st = statMap[t.id]
            val dl = t.downloadUrl?.let { dlByUrl[it] } ?: t.streamUrl?.let { dlByUrl[it] }
            val verifiedOffline = dl?.let {
                TrackPersistenceMapper.resolveVerifiedOfflineUri(
                    TrackPersistenceMapper.toSavedEntity(t),
                    it,
                )
            } ?: t.localOfflineUri
            t.copy(
                isFavorite = st?.isFavorite ?: t.isFavorite,
                playCount = st?.playCount ?: t.playCount,
                lastPlayedAt = st?.lastPlayedAt ?: t.lastPlayedAt,
                localOfflineUri = verifiedOffline,
            )
        }
    }

    suspend fun fetchPlaylistTracks(playlist: OnlinePlaylistItem): List<Track> {
        if (!networkChecker()) return emptyList()
        return withContext(Dispatchers.IO) {
            val directProvider = providers.firstOrNull { it.sourceType == playlist.sourceType }
            val directRaw = directProvider?.let {
                runCatching { it.fetchPlaylistTracks(playlist.id) }
                    .onFailure { err -> if (err is CancellationException) throw err }
                    .getOrDefault(emptyList())
            }.orEmpty()
                .filter { StrictFullTrackFilter.isFullTrackCandidate(it) }

            val candidatePool = if (directRaw.isNotEmpty()) {
                directRaw
            } else {
                val query = "${playlist.title} ${playlist.creator}".trim()
                coroutineScope {
                    orderedProviders()
                        .map { p ->
                            async {
                                runCatching { p.searchTracks(query, limit = 20) }
                                    .onFailure { if (it is CancellationException) throw it }
                                    .getOrDefault(emptyList())
                            }
                        }
                        .awaitAll()
                        .flatten()
                        .filter { StrictFullTrackFilter.isFullTrackCandidate(it) }
                }
            }

            val deduped = StrictFullTrackFilter.deduplicateAndRank(candidatePool, playlist.title)
            val verified = verifyTracksConcurrently(deduped.take(30))
            registerTracks(verified)
            OnlineDiagnosticsLogger.log(
                providerName = playlist.sourceName,
                query = "playlist:${playlist.title}",
                foundTracksCount = verified.size,
                availableFullStreamsCount = verified.size,
                entityTypesSummary = "PLAYLIST->TRACK:${verified.size}",
                fullUnavailableReason = if (verified.isEmpty()) "Полные треки плейлиста недоступны" else null,
                message = "Открытие плейлиста «${playlist.title}»",
            )
            verified
        }
    }

    /**
     * Kept for AudioArtworkFetcher signature compatibility; returns null cleanly because
     * Deezer/iTunes artwork lookups are excluded in VYBE 3.0.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun lookupOnlineArtworkFallback(title: String, artist: String): String? = null

    private suspend fun verifyTracksConcurrently(candidates: List<Track>): List<Track> = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope emptyList()
        val semaphore = Semaphore(permits = 8)
        candidates.map { candidate ->
            async {
                semaphore.withPermit {
                    val result = runCatching { streamVerifier.verifyFullAudioStream(candidate) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                    if (result?.isAvailableFullTrack == true) {
                        val finalUrl = result.resolvedUrl?.takeIf { it.startsWith("http") } ?: candidate.streamUrl
                        val updatedSize = if (result.contentLengthBytes > 0L) {
                            result.contentLengthBytes
                        } else {
                            candidate.sizeBytes
                        }
                        candidate.copy(
                            contentUri = finalUrl ?: candidate.contentUri,
                            streamUrl = finalUrl ?: candidate.streamUrl,
                            sizeBytes = updatedSize,
                        )
                    } else {
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }
}
