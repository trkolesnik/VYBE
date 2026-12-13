package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "track_stats")
data class TrackStatEntity(
    @PrimaryKey val trackId: Long,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val isFavorite: Boolean = false,
)

@Entity(
    tableName = "playback_history",
    indices = [Index(value = ["playedAt"])],
)
data class PlaybackHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val playedAt: Long,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val isSystemFavorites: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["playlistId", "sortOrder"])],
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: Long,
    val sortOrder: Int,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "track_lyrics",
    indices = [
        Index(value = ["trackId"]),
        Index(value = ["stableSignature"]),
    ],
)
data class TrackLyricsEntity(
    @PrimaryKey val trackKey: String,
    val trackId: Long,
    val stableSignature: String,
    val rawContent: String,
    val isSynced: Boolean,
    val offsetMs: Long = 0L,
    val source: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "custom_artwork",
    indices = [
        Index(value = ["targetType", "targetId"]),
    ],
)
data class CustomArtworkEntity(
    @PrimaryKey val targetKey: String,
    val targetType: String,
    val targetId: Long,
    val imagePath: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["trackKey"]),
        Index(value = ["status"]),
        Index(value = ["updatedAt"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val sourceName: String,
    val downloadUrl: String,
    val artworkUrl: String?,
    val format: String,
    val durationMs: Long,
    val status: String,
    val progressPercent: Int = 0,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val localContentUri: String? = null,
    val localFilePath: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "saved_tracks",
    indices = [
        Index(value = ["uniqueKey"], unique = true),
        Index(value = ["updatedAt"]),
    ],
)
data class SavedTrackEntity(
    @PrimaryKey val trackId: Long,
    val uniqueKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val contentUri: String,
    val streamUrl: String?,
    val downloadUrl: String?,
    val artworkUrl: String?,
    val format: String,
    val genre: String?,
    val year: Int?,
    val sourceId: String,
    val sourceTrackId: String,
    val sourceName: String,
    val isOnline: Boolean,
    val isDownloadable: Boolean,
    val isFullTrack: Boolean,
    val playbackAvailability: String,
    val licenseInfo: String?,
    val localContentUri: String? = null,
    val localFilePath: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "favorite_artists",
    indices = [
        Index(value = ["isFavorite"]),
        Index(value = ["playCount"]),
    ],
)
data class FavoriteArtistEntity(
    @PrimaryKey val artistKey: String,
    val name: String,
    val sourceId: String = "local",
    val sourceArtistId: String = "",
    val artworkUrl: String? = null,
    val bio: String? = null,
    val genres: String? = null,
    val isFavorite: Boolean = true,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "wave_feedback",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["feedbackType"]),
    ],
)
data class WaveFeedbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val artist: String,
    val genre: String? = null,
    val feedbackType: String,
    val scoreDelta: Int,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "cached_recommendations",
    indices = [
        Index(value = ["category", "score"]),
    ],
)
data class CachedRecommendationEntity(
    @PrimaryKey val trackId: Long,
    val category: String,
    val score: Double,
    val reason: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

