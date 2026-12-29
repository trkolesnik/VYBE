package com.example.data.recommendation

import android.content.Context
import com.example.data.db.CachedRecommendationEntity
import com.example.data.db.FavoriteArtistDao
import com.example.data.db.FavoriteArtistEntity
import com.example.data.db.PlaybackHistoryEntity
import com.example.data.db.TrackStatDao
import com.example.data.db.TrackStatEntity
import com.example.data.db.WaveDao
import com.example.data.db.WaveFeedbackEntity
import com.example.data.online.OnlineMusicRepository
import com.example.data.online.StrictFullTrackFilter
import com.example.data.online.VybeNetworkClient
import com.example.data.repository.MusicRepository
import com.example.data.repository.TrackPersistenceMapper
import com.example.domain.model.MoodCollection
import com.example.domain.model.Track
import com.example.domain.model.WaveFeedbackType
import com.example.domain.model.WaveMood
import com.example.domain.model.WaveUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TasteProfile(
    val artistWeights: Map<String, Double> = emptyMap(),
    val genreWeights: Map<String, Double> = emptyMap(),
    val trackFeedbackScores: Map<Long, Double> = emptyMap(),
    val blockedArtistKeys: Set<String> = emptySet(),
    val blockedArtistNames: Set<String> = emptySet(),
    val recentTrackIds: Set<Long> = emptySet(),
    val favoriteTrackIds: Set<Long> = emptySet(),
    val topArtists: List<String> = emptyList(),
    val topGenres: List<String> = emptyList(),
    val likedFeedbackCount: Int = 0,
)

class MyWaveEngine(
    private val context: Context,
    private val musicRepository: MusicRepository,
    private val onlineRepository: OnlineMusicRepository,
    private val trackStatDao: TrackStatDao,
    private val favoriteArtistDao: FavoriteArtistDao,
    private val waveDao: WaveDao,
    private val networkChecker: () -> Boolean = { VybeNetworkClient.isNetworkAvailable(context) },
) {
    private val _waveState = MutableStateFlow(WaveUiState())
    val waveState: StateFlow<WaveUiState> = _waveState.asStateFlow()

    private val waveMutex = Mutex()

    private val tasteProfileFlow: Flow<TasteProfile> = combine(
        trackStatDao.observeAllStats(),
        trackStatDao.observeRecentHistory(limit = 20),
        favoriteArtistDao.observeAll(),
        waveDao.observeFeedback(),
        musicRepository.unifiedTrackMapFlow,
    ) { stats, history, artists, feedback, trackMap ->
        buildTasteProfile(
            stats = stats,
            history = history,
            favoriteArtists = artists,
            feedback = feedback,
            trackLookup = trackMap,
        )
    }

    val personalRecommendationsFlow: Flow<List<Track>> = combine(
        musicRepository.allTracksFlow,
        musicRepository.savedTracksFlow,
        onlineRepository.trendingTracksFlow,
        tasteProfileFlow,
    ) { localTracks, savedTracks, trendingTracks, profile ->
        val isOnline = networkChecker()
        val pool = mergeDistinctTracks(trendingTracks + savedTracks + localTracks)
            .filter { track ->
                val aKey = TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(track.artist))
                aKey !in profile.blockedArtistKeys &&
                    (profile.trackFeedbackScores[track.id] ?: 0.0) > -4.0 &&
                    (isOnline || TrackPersistenceMapper.isTrackPlayableOffline(context, track))
            }
        val ranked = rankTracksForTaste(
            candidates = pool,
            profile = profile,
            mood = WaveMood.POPULAR,
            allowRecentWhenScarce = true,
        )
        interleaveByArtist(ranked).take(16)
    }

    val moodCollectionsFlow: Flow<List<MoodCollection>> = combine(
        musicRepository.allTracksFlow,
        musicRepository.savedTracksFlow,
        onlineRepository.trendingTracksFlow,
        tasteProfileFlow,
    ) { localTracks, savedTracks, trendingTracks, profile ->
        val isOnline = networkChecker()
        val pool = mergeDistinctTracks(localTracks + savedTracks + trendingTracks)
            .filter { track ->
                val aKey = TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(track.artist))
                aKey !in profile.blockedArtistKeys &&
                    (isOnline || TrackPersistenceMapper.isTrackPlayableOffline(context, track))
            }
        buildMoodCollections(pool, profile)
    }

    suspend fun startOrRefreshWave(
        mood: WaveMood = _waveState.value.selectedMood,
        forceRefresh: Boolean = false,
    ): List<Track> = waveMutex.withLock {
        val current = _waveState.value
        if (!forceRefresh && current.selectedMood == mood && current.queue.size >= 4) {
            return@withLock current.queue
        }

        val stats = trackStatDao.observeAllStats().first()
        val history = trackStatDao.observeRecentHistory(20).first()
        val favoriteArtists = favoriteArtistDao.observeAll().first()
        val feedback = waveDao.getAllFeedback()
        val localTracks = musicRepository.allTracksFlow.first()
        val savedTracks = musicRepository.savedTracksFlow.first()
        val trendingTracks = onlineRepository.trendingTracksFlow.first()

        val trackLookup = LinkedHashMap<Long, Track>()
        (trendingTracks + savedTracks + localTracks).forEach { trackLookup[it.id] = it }

        val profile = buildTasteProfile(
            stats = stats,
            history = history,
            favoriteArtists = favoriteArtists,
            feedback = feedback,
            trackLookup = trackLookup,
        )

        val isOnline = networkChecker()
        _waveState.value = _waveState.value.copy(
            selectedMood = mood,
            isLoading = true,
            isOfflineMode = !isOnline,
            blockedArtists = profile.blockedArtistNames,
            likedFeedbackCount = profile.likedFeedbackCount,
            statusNote = if (isOnline) "Подбираем треки для волны «${mood.label}»…" else "Офлайн-режим: собираем волну из медиатеки",
        )

        return@withLock try {
            val onlineCandidates = if (isOnline) {
                val queries = buildWaveQueries(mood, profile)
                runCatching { onlineRepository.searchTracksForWave(queries, limitPerQuery = 12) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }

            if (onlineCandidates.isNotEmpty()) {
                musicRepository.saveTrackSnapshots(onlineCandidates)
                cacheWaveRecommendations(mood, onlineCandidates, profile)
            }

            val cachedIds = waveDao.getByCategory(cacheKeyForMood(mood), limit = 30).map { it.trackId }
            val cachedResolved = if (cachedIds.isNotEmpty()) {
                musicRepository.resolveSnapshotByIds(cachedIds).values.toList()
            } else {
                emptyList()
            }

            val rawPool = mergeDistinctTracks(onlineCandidates + trendingTracks + savedTracks + localTracks + cachedResolved)
            val eligiblePool = rawPool.filter { track ->
                val aKey = TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(track.artist))
                val blocked = aKey in profile.blockedArtistKeys
                val disliked = (profile.trackFeedbackScores[track.id] ?: 0.0) <= -5.0
                val playable = isOnline || TrackPersistenceMapper.isTrackPlayableOffline(context, track)
                !blocked && !disliked && playable
            }

            val ranked = rankTracksForTaste(
                candidates = eligiblePool,
                profile = profile,
                mood = mood,
                allowRecentWhenScarce = true,
            )
            val queue = interleaveByArtist(ranked).take(25)
            val note = when {
                queue.isEmpty() && !isOnline ->
                    "Нет скачанных или локальных треков для офлайн-волны"
                queue.isEmpty() ->
                    "Попробуйте другое настроение или послушайте несколько треков"
                !isOnline ->
                    "Офлайн-волна (${mood.label}): локальные и скачанные треки"
                else ->
                    "Настроено под ваш вкус • ${mood.label}"
            }

            _waveState.value = _waveState.value.copy(
                selectedMood = mood,
                isLoading = false,
                isWaveActive = queue.isNotEmpty(),
                isOfflineMode = !isOnline,
                queue = queue,
                statusNote = note,
                blockedArtists = profile.blockedArtistNames,
                likedFeedbackCount = profile.likedFeedbackCount,
            )
            queue
        } catch (ce: CancellationException) {
            _waveState.value = _waveState.value.copy(isLoading = false)
            throw ce
        } catch (_: Exception) {
            _waveState.value = _waveState.value.copy(
                isLoading = false,
                statusNote = "Не удалось обновить волну",
            )
            emptyList()
        }
    }

    suspend fun selectMood(mood: WaveMood) {
        _waveState.value = _waveState.value.copy(selectedMood = mood)
        startOrRefreshWave(mood = mood, forceRefresh = true)
    }

    fun setWaveActive(active: Boolean) {
        if (_waveState.value.isWaveActive != active) {
            _waveState.value = _waveState.value.copy(isWaveActive = active)
        }
    }

    suspend fun submitFeedback(
        track: Track,
        type: WaveFeedbackType,
        onSkipToNext: () -> Unit = {},
    ) {
        val primaryArtist = TrackPersistenceMapper.primaryArtistName(track.artist)
        val artistKey = TrackPersistenceMapper.artistKey(primaryArtist)

        withContext(Dispatchers.IO) {
            if (track.isOnline) {
                musicRepository.saveTrackSnapshot(track)
            }
            waveDao.insertFeedback(
                WaveFeedbackEntity(
                    trackId = track.id,
                    artist = primaryArtist,
                    genre = track.genre,
                    feedbackType = type.key,
                    scoreDelta = type.scoreDelta,
                ),
            )
            if (type == WaveFeedbackType.LIKED && !track.isFavorite) {
                musicRepository.toggleFavorite(track)
            }
        }

        val currentQueue = _waveState.value.queue
        when (type) {
            WaveFeedbackType.LIKED -> {
                val updated = currentQueue.map { item ->
                    if (item.id == track.id) item.copy(isFavorite = true) else item
                }
                _waveState.value = _waveState.value.copy(
                    queue = updated,
                    likedFeedbackCount = _waveState.value.likedFeedbackCount + 1,
                    statusNote = "Учтено: больше похожего на «${track.title}»",
                )
            }

            WaveFeedbackType.DISLIKED -> {
                val filtered = currentQueue.filterNot { it.id == track.id }
                _waveState.value = _waveState.value.copy(
                    queue = filtered,
                    statusNote = "Трек «${track.title}» пропущен и исключён из волны",
                )
                onSkipToNext()
                if (filtered.size < 4) {
                    startOrRefreshWave(forceRefresh = true)
                }
            }

            WaveFeedbackType.BLOCKED_ARTIST -> {
                val filtered = currentQueue.filterNot {
                    TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(it.artist)) == artistKey
                }
                _waveState.value = _waveState.value.copy(
                    queue = filtered,
                    blockedArtists = _waveState.value.blockedArtists + primaryArtist,
                    statusNote = "Исполнитель $primaryArtist скрыт из рекомендаций",
                )
                onSkipToNext()
                if (filtered.size < 4) {
                    startOrRefreshWave(forceRefresh = true)
                }
            }

            WaveFeedbackType.MORE_LIKE_THIS -> {
                val reordered = currentQueue.sortedByDescending { item ->
                    var boost = 0
                    if (TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(item.artist)) == artistKey) {
                        boost += 10
                    }
                    if (!track.genre.isNullOrBlank() && item.genre.equals(track.genre, ignoreCase = true)) {
                        boost += 5
                    }
                    boost
                }
                _waveState.value = _waveState.value.copy(
                    queue = reordered,
                    likedFeedbackCount = _waveState.value.likedFeedbackCount + 1,
                    statusNote = "Больше треков в стиле $primaryArtist",
                )
            }

            WaveFeedbackType.LESS_LIKE_THIS -> {
                val reordered = currentQueue.sortedByDescending { item ->
                    var boost = 0
                    if (TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(item.artist)) == artistKey) {
                        boost -= 10
                    }
                    if (!track.genre.isNullOrBlank() && item.genre.equals(track.genre, ignoreCase = true)) {
                        boost -= 5
                    }
                    boost
                }
                _waveState.value = _waveState.value.copy(
                    queue = reordered,
                    statusNote = "Меньше треков в стиле $primaryArtist",
                )
            }
        }
    }

    suspend fun unblockArtist(artistName: String) {
        withContext(Dispatchers.IO) {
            waveDao.unblockArtist(artistName)
        }
        val key = TrackPersistenceMapper.artistKey(artistName)
        val remaining = _waveState.value.blockedArtists.filterNot {
            TrackPersistenceMapper.artistKey(it) == key
        }.toSet()
        _waveState.value = _waveState.value.copy(
            blockedArtists = remaining,
            statusNote = "Исполнитель $artistName снова может появляться в волне",
        )
    }

    private suspend fun cacheWaveRecommendations(
        mood: WaveMood,
        tracks: List<Track>,
        profile: TasteProfile,
    ) {
        val category = cacheKeyForMood(mood)
        waveDao.clearCategory(category)
        val now = System.currentTimeMillis()
        val entities = tracks.take(25).map { track ->
            CachedRecommendationEntity(
                trackId = track.id,
                category = category,
                score = scoreTrackAffinity(track, profile, mood),
                reason = mood.label,
                updatedAt = now,
            )
        }
        if (entities.isNotEmpty()) {
            waveDao.upsertRecommendations(entities)
        }
    }

    private fun cacheKeyForMood(mood: WaveMood): String = "WAVE_${mood.key}"

    internal fun buildWaveQueries(mood: WaveMood, profile: TasteProfile): List<String> {
        val queries = LinkedHashSet<String>()
        when (mood) {
            WaveMood.FAVORITES -> {
                profile.topArtists.take(3).forEach { queries.add(it) }
                profile.topGenres.take(2).forEach { queries.add(it) }
                if (queries.isEmpty()) {
                    queries.addAll(listOf("популярное", "top hits"))
                }
            }
            WaveMood.DISCOVERY -> {
                queries.addAll(mood.seedQueries.take(2))
                profile.topGenres.take(2).forEach { queries.add("$it new") }
                profile.topArtists.firstOrNull()?.let { queries.add(it) }
            }
            else -> {
                profile.topArtists.take(2).forEach { queries.add(it) }
                mood.seedQueries.take(2).forEach { queries.add(it) }
                profile.topGenres.firstOrNull()?.let { queries.add(it) }
            }
        }
        return queries.filter { it.isNotBlank() }.take(4)
    }

    private fun buildMoodCollections(
        pool: List<Track>,
        profile: TasteProfile,
    ): List<MoodCollection> {
        if (pool.isEmpty()) {
            return listOf(
                MoodCollection("mood_popular", WaveMood.POPULAR.label, WaveMood.POPULAR.subtitle, "ВОЛНА", WaveMood.POPULAR, emptyList()),
                MoodCollection("mood_energetic", WaveMood.ENERGETIC.label, WaveMood.ENERGETIC.subtitle, "ДРАЙВ", WaveMood.ENERGETIC, emptyList()),
                MoodCollection("mood_calm", WaveMood.CALM.label, WaveMood.CALM.subtitle, "ЧИЛЛ", WaveMood.CALM, emptyList()),
                MoodCollection("mood_night", WaveMood.NIGHT_DRIVE.label, WaveMood.NIGHT_DRIVE.subtitle, "НОЧЬ", WaveMood.NIGHT_DRIVE, emptyList()),
            )
        }
        return listOf(
            WaveMood.POPULAR to "ХИТЫ",
            WaveMood.FAVORITES to "ДЛЯ ВАС",
            WaveMood.ENERGETIC to "РИТМ",
            WaveMood.CALM to "АТМОСФЕРА",
            WaveMood.NIGHT_DRIVE to "ДОРОГА",
            WaveMood.DISCOVERY to "НОВОЕ",
        ).mapNotNull { (mood, badge) ->
            val ranked = rankTracksForTaste(pool, profile, mood, allowRecentWhenScarce = true)
            val selected = interleaveByArtist(ranked).take(12)
            if (selected.isEmpty() && mood != WaveMood.POPULAR) {
                null
            } else {
                MoodCollection(
                    id = "mood_${mood.key}",
                    title = mood.label,
                    subtitle = mood.subtitle,
                    badge = badge,
                    mood = mood,
                    tracks = selected,
                )
            }
        }
    }

    internal fun buildTasteProfile(
        stats: List<TrackStatEntity>,
        history: List<PlaybackHistoryEntity>,
        favoriteArtists: List<FavoriteArtistEntity>,
        feedback: List<WaveFeedbackEntity>,
        trackLookup: Map<Long, Track>,
    ): TasteProfile {
        val artistWeights = HashMap<String, Double>()
        val artistDisplayByKey = HashMap<String, String>()
        val genreWeights = HashMap<String, Double>()
        val trackFeedbackScores = HashMap<Long, Double>()
        val blockedKeys = HashSet<String>()
        val blockedNames = HashSet<String>()
        val favoriteTrackIds = HashSet<Long>()
        var likedCount = 0

        favoriteArtists.forEach { entity ->
            val key = TrackPersistenceMapper.artistKey(entity.name)
            artistDisplayByKey[key] = entity.name
            val weight = (if (entity.isFavorite) 6.0 else 0.0) + (entity.playCount.coerceAtMost(30) * 0.4)
            if (weight > 0.0) {
                artistWeights[key] = (artistWeights[key] ?: 0.0) + weight
            }
            entity.genres?.split(",")?.forEach { rawGenre ->
                val g = rawGenre.trim().lowercase()
                if (g.isNotEmpty()) {
                    genreWeights[g] = (genreWeights[g] ?: 0.0) + (if (entity.isFavorite) 2.5 else 0.8)
                }
            }
        }

        stats.forEach { st ->
            if (st.isFavorite) favoriteTrackIds.add(st.trackId)
            val track = trackLookup[st.trackId] ?: return@forEach
            val primary = TrackPersistenceMapper.primaryArtistName(track.artist)
            val key = TrackPersistenceMapper.artistKey(primary)
            artistDisplayByKey.putIfAbsent(key, primary)
            val trackWeight = (if (st.isFavorite) 4.0 else 0.0) + (st.playCount.coerceAtMost(20) * 0.5)
            if (trackWeight > 0.0) {
                artistWeights[key] = (artistWeights[key] ?: 0.0) + trackWeight
                track.genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { g ->
                    genreWeights[g] = (genreWeights[g] ?: 0.0) + trackWeight * 0.6
                }
            }
        }

        feedback.forEach { fb ->
            val fbType = WaveFeedbackType.fromKey(fb.feedbackType) ?: return@forEach
            val aKey = TrackPersistenceMapper.artistKey(fb.artist)
            trackFeedbackScores[fb.trackId] = (trackFeedbackScores[fb.trackId] ?: 0.0) + fb.scoreDelta
            if (fbType == WaveFeedbackType.BLOCKED_ARTIST) {
                blockedKeys.add(aKey)
                blockedNames.add(fb.artist.trim())
            } else {
                artistWeights[aKey] = (artistWeights[aKey] ?: 0.0) + fb.scoreDelta * 0.8
                fb.genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { g ->
                    genreWeights[g] = (genreWeights[g] ?: 0.0) + fb.scoreDelta * 0.5
                }
                if (fbType == WaveFeedbackType.LIKED || fbType == WaveFeedbackType.MORE_LIKE_THIS) {
                    likedCount++
                }
            }
        }

        val recentIds = history
            .sortedByDescending { it.playedAt }
            .map { it.trackId }
            .distinct()
            .take(12)
            .toSet()

        val topArtists = artistWeights.entries
            .filter { it.key !in blockedKeys && it.value > 0.5 }
            .sortedByDescending { it.value }
            .mapNotNull { artistDisplayByKey[it.key] }
            .take(6)

        val topGenres = genreWeights.entries
            .filter { it.value > 0.5 }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(5)

        return TasteProfile(
            artistWeights = artistWeights,
            genreWeights = genreWeights,
            trackFeedbackScores = trackFeedbackScores,
            blockedArtistKeys = blockedKeys,
            blockedArtistNames = blockedNames,
            recentTrackIds = recentIds,
            favoriteTrackIds = favoriteTrackIds,
            topArtists = topArtists,
            topGenres = topGenres,
            likedFeedbackCount = likedCount,
        )
    }

    internal fun rankTracksForTaste(
        candidates: List<Track>,
        profile: TasteProfile,
        mood: WaveMood,
        allowRecentWhenScarce: Boolean = true,
    ): List<Track> {
        val nonRecent = candidates.filterNot { it.id in profile.recentTrackIds }
        val effective = if (nonRecent.size >= 4 || !allowRecentWhenScarce) nonRecent else candidates
        return effective.sortedByDescending { track ->
            scoreTrackAffinity(track, profile, mood)
        }
    }

    internal fun scoreTrackAffinity(
        track: Track,
        profile: TasteProfile,
        mood: WaveMood,
    ): Double {
        val aKey = TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(track.artist))
        if (aKey in profile.blockedArtistKeys) return -10_000.0

        var score = 0.0
        score += (profile.artistWeights[aKey] ?: 0.0) * 1.6

        val genreLower = track.genre?.trim()?.lowercase().orEmpty()
        if (genreLower.isNotEmpty()) {
            score += (profile.genreWeights[genreLower] ?: 0.0) * 1.2
        }

        score += profile.trackFeedbackScores[track.id] ?: 0.0
        if (track.id in profile.favoriteTrackIds || track.isFavorite) {
            score += if (mood == WaveMood.FAVORITES) 14.0 else 3.5
        }
        if (track.id in profile.recentTrackIds) {
            score -= 12.0
        }
        if (!track.localOfflineUri.isNullOrBlank() || !track.isOnline) {
            score += 1.5
        }
        if (track.sourceId == "hitmos") {
            score += 2.0
        } else if (track.sourceId == "lmusic") {
            score += 1.5
        }

        // Mood shaping
        val textBlob = "${track.title} ${track.album} $genreLower".lowercase()
        when (mood) {
            WaveMood.CALM -> {
                if (listOf("ambient", "chill", "lo-fi", "lofi", "acoustic", "piano", "jazz", "sleep").any { textBlob.contains(it) }) {
                    score += 7.0
                }
                if (track.durationMs >= 210_000L) score += 2.0
            }
            WaveMood.ENERGETIC -> {
                if (listOf("electronic", "dance", "rock", "pop", "rap", "hip-hop", "house", "bass", "club").any { textBlob.contains(it) }) {
                    score += 7.0
                }
                if (track.durationMs in 90_000L..230_000L) score += 1.5
            }
            WaveMood.NIGHT_DRIVE -> {
                if (listOf("synth", "phonk", "night", "drive", "deep", "house", "dark", "wave").any { textBlob.contains(it) }) {
                    score += 7.5
                }
            }
            WaveMood.DISCOVERY -> {
                if (track.playCount == 0) score += 6.0 else score -= 2.5
                if (track.isOnline) score += 2.0
            }
            WaveMood.FAVORITES -> {
                if (track.playCount > 0) score += track.playCount.coerceAtMost(10) * 0.8
            }
            WaveMood.POPULAR -> {
                if (track.isOnline) score += 2.5
            }
        }
        return score
    }

    internal fun interleaveByArtist(tracks: List<Track>): List<Track> {
        if (tracks.size <= 2) return tracks
        val remaining = tracks.toMutableList()
        val result = ArrayList<Track>(tracks.size)
        var lastArtistKey = ""
        while (remaining.isNotEmpty()) {
            val idx = remaining.indexOfFirst {
                TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(it.artist)) != lastArtistKey
            }.let { if (it >= 0) it else 0 }
            val picked = remaining.removeAt(idx)
            result.add(picked)
            lastArtistKey = TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(picked.artist))
        }
        return result
    }

    private fun mergeDistinctTracks(tracks: List<Track>): List<Track> {
        val seenIds = HashSet<Long>(tracks.size)
        val seenKeys = HashSet<String>(tracks.size)
        val out = ArrayList<Track>(tracks.size)
        for (t in tracks) {
            val textKey = "${StrictFullTrackFilter.normalizeForCompare(t.artist)}|${StrictFullTrackFilter.normalizeForCompare(t.title)}"
            if (seenIds.add(t.id) && seenKeys.add(textKey)) {
                out.add(t)
            }
        }
        return out
    }
}
