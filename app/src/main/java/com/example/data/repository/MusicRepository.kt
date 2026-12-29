package com.example.data.repository

import com.example.data.db.DownloadDao
import com.example.data.db.DownloadEntity
import com.example.data.db.FavoriteArtistDao
import com.example.data.db.FavoriteArtistEntity
import com.example.data.db.PlaybackHistoryEntity
import com.example.data.db.PlaylistDao
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistTrackCrossRef
import com.example.data.db.SavedTrackDao
import com.example.data.db.SearchHistoryDao
import com.example.data.db.SearchHistoryEntity
import com.example.data.db.TrackStatDao
import com.example.data.db.TrackStatEntity
import com.example.data.local.MediaStoreScanner
import com.example.data.prefs.UserSettings
import com.example.data.prefs.VybePreferences
import com.example.domain.model.FavoriteArtistItem
import com.example.domain.model.PlaylistWithTracks
import com.example.domain.model.SortOption
import com.example.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MusicRepository(
    private val scanner: MediaStoreScanner,
    private val trackStatDao: TrackStatDao,
    private val playlistDao: PlaylistDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val preferences: VybePreferences,
    private val customArtworkManager: CustomArtworkManager? = null,
    private val savedTrackDao: SavedTrackDao? = null,
    private val favoriteArtistDao: FavoriteArtistDao? = null,
    private val downloadDao: DownloadDao? = null,
) {
    private val scanMutex = Mutex()
    private val _rawTracks = MutableStateFlow<List<Track>>(emptyList())
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _hasScannedOnce = MutableStateFlow(false)
    val hasScannedOnce: StateFlow<Boolean> = _hasScannedOnce.asStateFlow()

    val settingsFlow: Flow<UserSettings> = preferences.settingsFlow

    private val customArtworkFlow = customArtworkManager?.observeAllCustomArtwork()
        ?: MutableStateFlow(emptyList())

    private val savedTrackEntitiesFlow = savedTrackDao?.observeAll()
        ?: MutableStateFlow(emptyList())

    private val downloadsEntitiesFlow = downloadDao?.observeAll()
        ?: MutableStateFlow(emptyList())

    val trackStatsMapFlow: Flow<Map<Long, TrackStatEntity>> =
        trackStatDao.observeAllStats()
            .map { list -> list.associateBy { it.trackId } }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    val completedDownloadsByUrlFlow: Flow<Map<String, DownloadEntity>> =
        downloadsEntitiesFlow
            .map { TrackPersistenceMapper.indexCompletedDownloadsByUrl(it) }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    val allTracksFlow: Flow<List<Track>> = combine(
        _rawTracks,
        trackStatsMapFlow,
        preferences.settingsFlow,
        customArtworkFlow,
    ) { rawTracks, statMap, settings, customArts ->
        val customArtMap = customArts.associateBy { it.targetKey }
        val enriched = rawTracks.map { track ->
            val stat = statMap[track.id]
            val trackCustom = customArtMap[CustomArtworkManager.targetKey(CustomArtworkManager.TYPE_TRACK, track.id)]?.imagePath
            val albumCustom = customArtMap[CustomArtworkManager.targetKey(CustomArtworkManager.TYPE_ALBUM, track.albumId)]?.imagePath
            val effectiveCustom = trackCustom ?: albumCustom
            track.copy(
                customArtPath = effectiveCustom,
                isFavorite = stat?.isFavorite ?: false,
                playCount = stat?.playCount ?: 0,
                lastPlayedAt = stat?.lastPlayedAt ?: 0L,
            )
        }
        sortTracks(enriched, settings.sortOption, settings.sortAscending)
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val savedTracksFlow: Flow<List<Track>> = combine(
        savedTrackEntitiesFlow,
        trackStatsMapFlow,
        completedDownloadsByUrlFlow,
        customArtworkFlow,
    ) { savedEntities, statMap, dlByUrl, customArts ->
        val customArtMap = customArts.associateBy { it.targetKey }
        savedEntities.map { entity ->
            val dl = entity.downloadUrl?.let { dlByUrl[it] }
                ?: entity.streamUrl?.let { dlByUrl[it] }
            val customArt = customArtMap[CustomArtworkManager.targetKey(CustomArtworkManager.TYPE_TRACK, entity.trackId)]?.imagePath
            TrackPersistenceMapper.toDomainTrack(
                entity = entity,
                stat = statMap[entity.trackId],
                completedDownload = dl,
                customArtPath = customArt,
            )
        }
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val unifiedTrackMapFlow: Flow<Map<Long, Track>> = combine(
        allTracksFlow,
        savedTracksFlow,
    ) { localTracks, savedTracks ->
        val map = LinkedHashMap<Long, Track>(localTracks.size + savedTracks.size)
        savedTracks.forEach { map[it.id] = it }
        localTracks.forEach { map[it.id] = it }
        map
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val recentHistoryTracksFlow: Flow<List<Track>> = combine(
        unifiedTrackMapFlow,
        trackStatDao.observeRecentHistory(limit = 60),
    ) { trackMap, history ->
        val seen = HashSet<Long>()
        history.mapNotNull { entry ->
            if (seen.add(entry.trackId)) trackMap[entry.trackId] else null
        }
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val playlistsFlow: Flow<List<PlaylistWithTracks>> = combine(
        playlistDao.observePlaylists(),
        playlistDao.observeAllPlaylistTracks(),
        unifiedTrackMapFlow,
        customArtworkFlow,
    ) { playlists, refs, trackMap, customArts ->
        val refsByPlaylist = refs.groupBy { it.playlistId }
        val customArtMap = customArts.associateBy { it.targetKey }
        playlists.map { playlist ->
            val playlistTracks = refsByPlaylist[playlist.id]
                .orEmpty()
                .sortedBy { it.sortOrder }
                .mapNotNull { trackMap[it.trackId] }
            val customCover = customArtMap[
                CustomArtworkManager.targetKey(CustomArtworkManager.TYPE_PLAYLIST, playlist.id),
            ]?.imagePath
            PlaylistWithTracks(
                id = playlist.id,
                name = playlist.name,
                isSystemFavorites = playlist.isSystemFavorites,
                createdAt = playlist.createdAt,
                tracks = playlistTracks,
                customArtPath = customCover,
            )
        }
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val favoriteArtistsFlow: Flow<List<FavoriteArtistItem>> =
        (favoriteArtistDao?.observeFavorites() ?: MutableStateFlow(emptyList())).map { entities ->
            entities.map { entity -> entity.toDomainItem() }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val allArtistStatsFlow: Flow<List<FavoriteArtistItem>> =
        (favoriteArtistDao?.observeAll() ?: MutableStateFlow(emptyList())).map { entities ->
            entities.map { entity -> entity.toDomainItem() }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()

    val searchHistoryFlow: Flow<List<String>> = searchHistoryDao.observeSearchHistory()
        .map { list -> list.map { it.query } }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()

    fun hasAudioPermission(): Boolean = scanner.hasAudioPermission()

    suspend fun ensureSystemFavoritesPlaylist(): Long {
        val existing = playlistDao.getFavoritesPlaylist()
        if (existing != null) return existing.id
        return playlistDao.insertPlaylist(
            PlaylistEntity(
                name = "Любимые",
                isSystemFavorites = true,
            ),
        )
    }

    suspend fun scanLibrary() {
        scanMutex.withLock {
            _isScanning.value = true
            try {
                ensureSystemFavoritesPlaylist()
                val settings = preferences.settingsFlow.first()
                val minMs = if (settings.hideShortTracks) settings.minDurationSec * 1000L else 0L
                val scanned = scanner.scanDeviceAudio(
                    minDurationMs = minMs,
                    excludedFolders = settings.excludedFolders,
                    safFolderUris = settings.safFolderUris,
                )
                _rawTracks.value = scanned
                _hasScannedOnce.value = true
            } finally {
                _isScanning.value = false
            }
        }
    }

    suspend fun findTrackIdByContentOrPath(contentUri: String?, filePath: String?): Long? {
        val current = _rawTracks.value.ifEmpty { allTracksFlow.first() }
        val cleanUri = contentUri?.trim()?.takeIf { it.isNotEmpty() }
        val cleanPath = filePath?.trim()?.takeIf { it.isNotEmpty() }
        val fileName = cleanPath?.substringAfterLast('/')
        return current.firstOrNull { track ->
            (cleanUri != null && track.contentUri == cleanUri) ||
                (cleanPath != null && (track.filePath == cleanPath || track.filePath.endsWith(cleanPath))) ||
                (fileName != null && track.filePath.substringAfterLast('/') == fileName)
        }?.id
    }

    suspend fun saveTrackSnapshot(track: Track) {
        val dao = savedTrackDao ?: return
        if (!track.isOnline) return
        val existing = dao.getById(track.id)
        dao.upsert(TrackPersistenceMapper.toSavedEntity(track, existing))
    }

    suspend fun saveTrackSnapshots(tracks: List<Track>) {
        val dao = savedTrackDao ?: return
        val online = tracks.filter { it.isOnline }
        if (online.isEmpty()) return
        val entities = online.map { track ->
            val existing = dao.getById(track.id)
            TrackPersistenceMapper.toSavedEntity(track, existing)
        }
        dao.upsertAll(entities)
    }

    suspend fun resolveSnapshotByIds(ids: List<Long>): Map<Long, Track> {
        val dao = savedTrackDao ?: return emptyMap()
        val statMap = trackStatDao.observeAllStats().first().associateBy { it.trackId }
        val dlByUrl = TrackPersistenceMapper.indexCompletedDownloadsByUrl(downloadsEntitiesFlow.first())
        val map = LinkedHashMap<Long, Track>(ids.size)
        for (id in ids) {
            if (id < 0L) {
                val entity = dao.getById(id) ?: continue
                val dl = entity.downloadUrl?.let { dlByUrl[it] } ?: entity.streamUrl?.let { dlByUrl[it] }
                map[id] = TrackPersistenceMapper.toDomainTrack(entity, statMap[id], dl)
            }
        }
        return map
    }

    suspend fun recordTrackPlayed(track: Track) {
        if (track.isOnline) {
            saveTrackSnapshot(track)
        }
        recordTrackPlayed(track.id, track)
    }

    suspend fun recordTrackPlayed(trackId: Long, fallbackTrack: Track? = null) {
        val resolvedTrack = fallbackTrack
            ?: _rawTracks.value.firstOrNull { it.id == trackId }
            ?: savedTrackDao?.getById(trackId)?.let { TrackPersistenceMapper.toDomainTrack(it, null, null) }

        if (fallbackTrack != null && fallbackTrack.isOnline) {
            saveTrackSnapshot(fallbackTrack)
        }

        val now = System.currentTimeMillis()
        val existing = trackStatDao.getStat(trackId)
        val updated = existing?.copy(
            playCount = existing.playCount + 1,
            lastPlayedAt = now,
        ) ?: TrackStatEntity(
            trackId = trackId,
            playCount = 1,
            lastPlayedAt = now,
            isFavorite = false,
        )
        trackStatDao.upsertStat(updated)
        trackStatDao.insertHistory(PlaybackHistoryEntity(trackId = trackId, playedAt = now))
        trackStatDao.trimHistory()

        if (resolvedTrack != null && favoriteArtistDao != null) {
            val primaryArtist = TrackPersistenceMapper.primaryArtistName(resolvedTrack.artist)
            if (primaryArtist.isNotBlank() && !primaryArtist.equals("Неизвестный исполнитель", ignoreCase = true)) {
                val key = TrackPersistenceMapper.artistKey(primaryArtist)
                val existingArtist = favoriteArtistDao.getByKey(key)
                val artUrl = resolvedTrack.onlineArtUrl ?: resolvedTrack.albumArtUri
                if (existingArtist != null) {
                    favoriteArtistDao.upsert(
                        existingArtist.copy(
                            playCount = existingArtist.playCount + 1,
                            lastPlayedAt = now,
                            artworkUrl = existingArtist.artworkUrl ?: artUrl,
                        ),
                    )
                } else {
                    favoriteArtistDao.upsert(
                        FavoriteArtistEntity(
                            artistKey = key,
                            name = primaryArtist,
                            sourceId = resolvedTrack.sourceId.ifBlank { if (resolvedTrack.isOnline) "online" else "local" },
                            sourceArtistId = "",
                            artworkUrl = artUrl,
                            genres = resolvedTrack.genre,
                            isFavorite = false,
                            playCount = 1,
                            lastPlayedAt = now,
                            addedAt = now,
                        ),
                    )
                }
            }
        }
    }

    suspend fun toggleFavorite(track: Track): Boolean = toggleFavorite(track.id, track)

    suspend fun toggleFavorite(trackId: Long, fallbackTrack: Track? = null): Boolean {
        if (fallbackTrack != null && fallbackTrack.isOnline) {
            saveTrackSnapshot(fallbackTrack)
        }
        val existing = trackStatDao.getStat(trackId)
        val nextFav = !(existing?.isFavorite ?: false)
        val updated = existing?.copy(isFavorite = nextFav) ?: TrackStatEntity(
            trackId = trackId,
            isFavorite = nextFav,
        )
        trackStatDao.upsertStat(updated)

        val favPlaylistId = ensureSystemFavoritesPlaylist()
        if (nextFav) {
            val nextOrder = playlistDao.nextSortOrder(favPlaylistId)
            playlistDao.insertPlaylistTrack(
                PlaylistTrackCrossRef(
                    playlistId = favPlaylistId,
                    trackId = trackId,
                    sortOrder = nextOrder,
                ),
            )
        } else {
            playlistDao.removeTrackFromPlaylist(favPlaylistId, trackId)
        }
        return nextFav
    }

    suspend fun toggleFavoriteArtist(
        name: String,
        sourceId: String = "local",
        sourceArtistId: String = "",
        artworkUrl: String? = null,
        bio: String? = null,
        genres: String? = null,
    ): Boolean {
        val dao = favoriteArtistDao ?: return false
        val cleanName = name.trim()
        if (cleanName.isBlank()) return false
        val key = TrackPersistenceMapper.artistKey(cleanName)
        val existing = dao.getByKey(key)
        val now = System.currentTimeMillis()
        val nextFavorite = !(existing?.isFavorite ?: false)
        val updated = existing?.copy(
            name = cleanName,
            sourceId = if (sourceArtistId.isNotBlank() && sourceId != "local") sourceId else existing.sourceId,
            sourceArtistId = sourceArtistId.ifBlank { existing.sourceArtistId },
            artworkUrl = artworkUrl ?: existing.artworkUrl,
            bio = bio?.takeIf { it.isNotBlank() } ?: existing.bio,
            genres = genres?.takeIf { it.isNotBlank() } ?: existing.genres,
            isFavorite = nextFavorite,
            addedAt = if (nextFavorite) now else existing.addedAt,
        ) ?: FavoriteArtistEntity(
            artistKey = key,
            name = cleanName,
            sourceId = sourceId,
            sourceArtistId = sourceArtistId,
            artworkUrl = artworkUrl,
            bio = bio,
            genres = genres,
            isFavorite = true,
            playCount = 0,
            lastPlayedAt = 0L,
            addedAt = now,
        )
        dao.upsert(updated)
        return nextFavorite
    }

    suspend fun isArtistFollowed(name: String): Boolean {
        val dao = favoriteArtistDao ?: return false
        return dao.getByKey(TrackPersistenceMapper.artistKey(name))?.isFavorite == true
    }

    suspend fun getArtistStats(name: String): FavoriteArtistEntity? {
        return favoriteArtistDao?.getByKey(TrackPersistenceMapper.artistKey(name))
    }

    suspend fun createPlaylist(name: String): Long {
        val trimmed = name.trim().ifBlank { "Новый плейлист" }
        return playlistDao.insertPlaylist(
            PlaylistEntity(name = trimmed, isSystemFavorites = false),
        )
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            playlistDao.renamePlaylist(playlistId, trimmed)
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, track: Track) {
        if (track.isOnline) {
            saveTrackSnapshot(track)
        }
        addTrackToPlaylist(playlistId, track.id)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        val playlist = playlistDao.getPlaylistById(playlistId) ?: return
        val nextOrder = playlistDao.nextSortOrder(playlistId)
        playlistDao.insertPlaylistTrack(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = trackId,
                sortOrder = nextOrder,
            ),
        )
        if (playlist.isSystemFavorites) {
            val existing = trackStatDao.getStat(trackId)
            trackStatDao.upsertStat(
                existing?.copy(isFavorite = true) ?: TrackStatEntity(trackId = trackId, isFavorite = true),
            )
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        val playlist = playlistDao.getPlaylistById(playlistId) ?: return
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
        if (playlist.isSystemFavorites) {
            val existing = trackStatDao.getStat(trackId)
            if (existing != null) {
                trackStatDao.upsertStat(existing.copy(isFavorite = false))
            }
        }
    }

    suspend fun moveTrackInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {
        val current = playlistDao.getTracksForPlaylist(playlistId).toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        playlistDao.reorderPlaylist(playlistId, current.map { it.trackId })
    }

    suspend fun saveSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.length >= 2) {
            searchHistoryDao.upsertQuery(SearchHistoryEntity(query = trimmed))
        }
    }

    suspend fun deleteSearchQuery(query: String) {
        searchHistoryDao.deleteQuery(query)
    }

    suspend fun clearSearchHistory() {
        searchHistoryDao.clearAll()
    }

    suspend fun clearPlaybackHistory() {
        trackStatDao.clearHistory()
    }

    suspend fun getAllArtistEntitiesSnapshot(): List<FavoriteArtistEntity> {
        return favoriteArtistDao?.observeAll()?.first().orEmpty()
    }

    suspend fun mergeCloudFavoriteTrack(track: Track) {
        if (track.isOnline) {
            saveTrackSnapshot(track)
        }
        val existing = trackStatDao.getStat(track.id)
        if (existing?.isFavorite != true) {
            trackStatDao.upsertStat(
                existing?.copy(isFavorite = true) ?: TrackStatEntity(
                    trackId = track.id,
                    isFavorite = true,
                ),
            )
            val favPlaylistId = ensureSystemFavoritesPlaylist()
            val nextOrder = playlistDao.nextSortOrder(favPlaylistId)
            playlistDao.insertPlaylistTrack(
                PlaylistTrackCrossRef(
                    playlistId = favPlaylistId,
                    trackId = track.id,
                    sortOrder = nextOrder,
                ),
            )
        }
    }

    suspend fun mergeCloudFavoriteArtist(
        artistKey: String,
        name: String,
        artworkUrl: String?,
        genres: String?,
        sourceId: String?,
        sourceArtistId: String?,
        playCount: Int,
        followed: Boolean,
    ) {
        val dao = favoriteArtistDao ?: return
        if (artistKey.isBlank() || name.isBlank()) return
        val existing = dao.getByKey(artistKey)
        if (existing == null) {
            dao.upsert(
                FavoriteArtistEntity(
                    artistKey = artistKey,
                    name = name,
                    sourceId = sourceId?.takeIf { it.isNotBlank() } ?: "online",
                    sourceArtistId = sourceArtistId.orEmpty(),
                    artworkUrl = artworkUrl,
                    genres = genres,
                    isFavorite = followed,
                    playCount = playCount.coerceAtLeast(0),
                    lastPlayedAt = 0L,
                    addedAt = System.currentTimeMillis(),
                ),
            )
        } else {
            val mergedFollowed = existing.isFavorite || followed
            val mergedPlays = maxOf(existing.playCount, playCount)
            if (mergedFollowed != existing.isFavorite || mergedPlays != existing.playCount ||
                (existing.artworkUrl == null && artworkUrl != null)
            ) {
                dao.upsert(
                    existing.copy(
                        isFavorite = mergedFollowed,
                        playCount = mergedPlays,
                        artworkUrl = existing.artworkUrl ?: artworkUrl,
                        genres = existing.genres ?: genres,
                    ),
                )
            }
        }
    }

    suspend fun mergeCloudRecentTrack(track: Track, playCount: Int, playedAtMs: Long) {
        if (track.isOnline) {
            saveTrackSnapshot(track)
        }
        val existing = trackStatDao.getStat(track.id)
        val mergedPlays = maxOf(existing?.playCount ?: 0, playCount)
        val mergedLastPlayed = maxOf(existing?.lastPlayedAt ?: 0L, playedAtMs)
        val hadNewerPlay = existing == null || playedAtMs > existing.lastPlayedAt
        trackStatDao.upsertStat(
            existing?.copy(
                playCount = mergedPlays,
                lastPlayedAt = mergedLastPlayed,
            ) ?: TrackStatEntity(
                trackId = track.id,
                playCount = mergedPlays,
                lastPlayedAt = mergedLastPlayed,
                isFavorite = false,
            ),
        )
        if (hadNewerPlay && playedAtMs > 0L) {
            trackStatDao.insertHistory(PlaybackHistoryEntity(trackId = track.id, playedAt = playedAtMs))
            trackStatDao.trimHistory()
        }
    }

    suspend fun mergeCloudPlaylist(name: String, trackIds: List<Long>) {
        if (name.isBlank()) return
        val existingPlaylists = playlistDao.observePlaylists().first()
        val matched = existingPlaylists.firstOrNull {
            !it.isSystemFavorites && it.name.equals(name, ignoreCase = true)
        }
        val playlistId = matched?.id ?: createPlaylist(name)
        var nextOrder = playlistDao.nextSortOrder(playlistId)
        val currentIds = playlistDao.getTracksForPlaylist(playlistId).map { it.trackId }.toHashSet()
        trackIds.forEach { tid ->
            if (currentIds.add(tid)) {
                playlistDao.insertPlaylistTrack(
                    PlaylistTrackCrossRef(
                        playlistId = playlistId,
                        trackId = tid,
                        sortOrder = nextOrder++,
                    ),
                )
            }
        }
    }

    private fun FavoriteArtistEntity.toDomainItem(): FavoriteArtistItem = FavoriteArtistItem(
        artistKey = artistKey,
        name = name,
        sourceId = sourceId,
        sourceArtistId = sourceArtistId,
        artworkUrl = artworkUrl,
        bio = bio,
        genres = genres,
        isFavorite = isFavorite,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
    )

    private fun sortTracks(
        tracks: List<Track>,
        option: SortOption,
        ascending: Boolean,
    ): List<Track> {
        val comparator: Comparator<Track> = when (option) {
            SortOption.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            SortOption.ARTIST -> compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            SortOption.ALBUM -> compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.album }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            SortOption.DATE_ADDED -> compareBy { it.dateAddedSec }
            SortOption.DURATION -> compareBy { it.durationMs }
        }
        return if (ascending) tracks.sortedWith(comparator) else tracks.sortedWith(comparator.reversed())
    }
}
