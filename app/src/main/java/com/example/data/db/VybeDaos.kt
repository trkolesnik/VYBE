package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackStatDao {
    @Query("SELECT * FROM track_stats")
    fun observeAllStats(): Flow<List<TrackStatEntity>>

    @Query("SELECT * FROM track_stats WHERE trackId = :trackId")
    suspend fun getStat(trackId: Long): TrackStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStat(stat: TrackStatEntity)

    @Query("SELECT * FROM playback_history ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecentHistory(limit: Int = 50): Flow<List<PlaybackHistoryEntity>>

    @Insert
    suspend fun insertHistory(entry: PlaybackHistoryEntity)

    @Query("DELETE FROM playback_history WHERE id NOT IN (SELECT id FROM playback_history ORDER BY playedAt DESC LIMIT 200)")
    suspend fun trimHistory()

    @Query("DELETE FROM playback_history")
    suspend fun clearHistory()
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY isSystemFavorites DESC, createdAt ASC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE isSystemFavorites = 1 LIMIT 1")
    suspend fun getFavoritesPlaylist(): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun getPlaylistById(id: Long): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :newName WHERE id = :playlistId AND isSystemFavorites = 0")
    suspend fun renamePlaylist(playlistId: Long, newName: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId AND isSystemFavorites = 0")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId ASC, sortOrder ASC")
    fun observeAllPlaylistTracks(): Flow<List<PlaylistTrackCrossRef>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY sortOrder ASC")
    suspend fun getTracksForPlaylist(playlistId: Long): List<PlaylistTrackCrossRef>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun nextSortOrder(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(crossRef: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long)

    @Query("UPDATE playlist_tracks SET sortOrder = :sortOrder WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun updateSortOrder(playlistId: Long, trackId: Long, sortOrder: Int)

    @Transaction
    suspend fun reorderPlaylist(playlistId: Long, orderedTrackIds: List<Long>) {
        orderedTrackIds.forEachIndexed { index, trackId ->
            updateSortOrder(playlistId, trackId, index)
        }
    }
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 15")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuery(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}

@Dao
interface TrackLyricsDao {
    @Query("SELECT * FROM track_lyrics WHERE trackId = :trackId LIMIT 1")
    suspend fun getByTrackId(trackId: Long): TrackLyricsEntity?

    @Query("SELECT * FROM track_lyrics WHERE stableSignature = :signature LIMIT 1")
    suspend fun getBySignature(signature: String): TrackLyricsEntity?

    @Query("SELECT * FROM track_lyrics WHERE trackId = :trackId OR stableSignature = :signature LIMIT 1")
    fun observeForTrack(trackId: Long, signature: String): Flow<TrackLyricsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TrackLyricsEntity)

    @Query("UPDATE track_lyrics SET offsetMs = :offsetMs, updatedAt = :updatedAt WHERE trackKey = :trackKey")
    suspend fun updateOffset(trackKey: String, offsetMs: Long, updatedAt: Long)

    @Query("DELETE FROM track_lyrics WHERE trackKey = :trackKey")
    suspend fun deleteByKey(trackKey: String)
}

@Dao
interface CustomArtworkDao {
    @Query("SELECT * FROM custom_artwork")
    fun observeAll(): Flow<List<CustomArtworkEntity>>

    @Query("SELECT * FROM custom_artwork WHERE targetKey = :targetKey LIMIT 1")
    suspend fun getByKey(targetKey: String): CustomArtworkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CustomArtworkEntity)

    @Query("DELETE FROM custom_artwork WHERE targetKey = :targetKey")
    suspend fun deleteByKey(targetKey: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE trackKey = :trackKey ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestByTrackKey(trackKey: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE downloadUrl = :url AND status IN ('queued', 'downloading', 'completed') LIMIT 1")
    suspend fun findActiveOrCompletedByUrl(url: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Query("UPDATE downloads SET status = :status, progressPercent = :progress, bytesDownloaded = :bytes, totalBytes = :totalBytes, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateState(
        id: Long,
        status: String,
        progress: Int,
        bytes: Long,
        totalBytes: Long,
        errorMessage: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE downloads SET status = 'completed', progressPercent = 100, bytesDownloaded = :bytes, totalBytes = :bytes, localContentUri = :contentUri, localFilePath = :filePath, errorMessage = NULL, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markCompleted(
        id: Long,
        bytes: Long,
        contentUri: String?,
        filePath: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE downloads SET title = :title, artist = :artist, album = :album, durationMs = :durationMs, artworkUrl = :artworkUrl, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateExtractedMetadata(
        id: Long,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        artworkUrl: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('completed', 'failed', 'cancelled')")
    suspend fun clearFinished()
}

@Dao
interface SavedTrackDao {
    @Query("SELECT * FROM saved_tracks ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SavedTrackEntity>>

    @Query("SELECT * FROM saved_tracks WHERE trackId = :trackId LIMIT 1")
    suspend fun getById(trackId: Long): SavedTrackEntity?

    @Query("SELECT * FROM saved_tracks WHERE uniqueKey = :uniqueKey LIMIT 1")
    suspend fun getByUniqueKey(uniqueKey: String): SavedTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SavedTrackEntity>)

    @Query("UPDATE saved_tracks SET localContentUri = :localUri, localFilePath = :localPath, updatedAt = :updatedAt WHERE trackId = :trackId")
    suspend fun attachLocalFile(
        trackId: Long,
        localUri: String?,
        localPath: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )
}

@Dao
interface FavoriteArtistDao {
    @Query("SELECT * FROM favorite_artists ORDER BY isFavorite DESC, playCount DESC, addedAt DESC")
    fun observeAll(): Flow<List<FavoriteArtistEntity>>

    @Query("SELECT * FROM favorite_artists WHERE isFavorite = 1 ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<FavoriteArtistEntity>>

    @Query("SELECT * FROM favorite_artists WHERE artistKey = :artistKey LIMIT 1")
    suspend fun getByKey(artistKey: String): FavoriteArtistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteArtistEntity)

    @Query("DELETE FROM favorite_artists WHERE artistKey = :artistKey")
    suspend fun deleteByKey(artistKey: String)
}

@Dao
interface WaveDao {
    @Query("SELECT * FROM wave_feedback ORDER BY createdAt DESC LIMIT 300")
    fun observeFeedback(): Flow<List<WaveFeedbackEntity>>

    @Query("SELECT * FROM wave_feedback ORDER BY createdAt DESC LIMIT 300")
    suspend fun getAllFeedback(): List<WaveFeedbackEntity>

    @Insert
    suspend fun insertFeedback(entity: WaveFeedbackEntity)

    @Query("DELETE FROM wave_feedback WHERE feedbackType = 'BLOCKED_ARTIST' AND LOWER(artist) = LOWER(:artist)")
    suspend fun unblockArtist(artist: String)

    @Query("SELECT * FROM cached_recommendations ORDER BY score DESC, updatedAt DESC")
    fun observeCachedRecommendations(): Flow<List<CachedRecommendationEntity>>

    @Query("SELECT * FROM cached_recommendations WHERE category = :category ORDER BY score DESC LIMIT :limit")
    suspend fun getByCategory(category: String, limit: Int = 40): List<CachedRecommendationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecommendations(items: List<CachedRecommendationEntity>)

    @Query("DELETE FROM cached_recommendations WHERE category = :category")
    suspend fun clearCategory(category: String)
}

