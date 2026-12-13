package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackStatEntity::class,
        PlaybackHistoryEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        SearchHistoryEntity::class,
        TrackLyricsEntity::class,
        CustomArtworkEntity::class,
        DownloadEntity::class,
        SavedTrackEntity::class,
        FavoriteArtistEntity::class,
        WaveFeedbackEntity::class,
        CachedRecommendationEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class VybeDatabase : RoomDatabase() {
    abstract fun trackStatDao(): TrackStatDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun trackLyricsDao(): TrackLyricsDao
    abstract fun customArtworkDao(): CustomArtworkDao
    abstract fun downloadDao(): DownloadDao
    abstract fun savedTrackDao(): SavedTrackDao
    abstract fun favoriteArtistDao(): FavoriteArtistDao
    abstract fun waveDao(): WaveDao

    companion object {
        @Volatile
        private var INSTANCE: VybeDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_lyrics` (
                        `trackKey` TEXT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `stableSignature` TEXT NOT NULL,
                        `rawContent` TEXT NOT NULL,
                        `isSynced` INTEGER NOT NULL,
                        `offsetMs` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_track_lyrics_trackId` ON `track_lyrics` (`trackId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_track_lyrics_stableSignature` ON `track_lyrics` (`stableSignature`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_artwork` (
                        `targetKey` TEXT NOT NULL,
                        `targetType` TEXT NOT NULL,
                        `targetId` INTEGER NOT NULL,
                        `imagePath` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`targetKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_custom_artwork_targetType_targetId` ON `custom_artwork` (`targetType`, `targetId`)",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloads` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `downloadUrl` TEXT NOT NULL,
                        `artworkUrl` TEXT,
                        `format` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `progressPercent` INTEGER NOT NULL,
                        `bytesDownloaded` INTEGER NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `localContentUri` TEXT,
                        `localFilePath` TEXT,
                        `errorMessage` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_downloads_trackKey` ON `downloads` (`trackKey`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_downloads_status` ON `downloads` (`status`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_downloads_updatedAt` ON `downloads` (`updatedAt`)",
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_tracks` (
                        `trackId` INTEGER NOT NULL,
                        `uniqueKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumId` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `contentUri` TEXT NOT NULL,
                        `streamUrl` TEXT,
                        `downloadUrl` TEXT,
                        `artworkUrl` TEXT,
                        `format` TEXT NOT NULL,
                        `genre` TEXT,
                        `year` INTEGER,
                        `sourceId` TEXT NOT NULL,
                        `sourceTrackId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `isOnline` INTEGER NOT NULL,
                        `isDownloadable` INTEGER NOT NULL,
                        `isFullTrack` INTEGER NOT NULL,
                        `playbackAvailability` TEXT NOT NULL,
                        `licenseInfo` TEXT,
                        `localContentUri` TEXT,
                        `localFilePath` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_saved_tracks_uniqueKey` ON `saved_tracks` (`uniqueKey`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_saved_tracks_updatedAt` ON `saved_tracks` (`updatedAt`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorite_artists` (
                        `artistKey` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `sourceArtistId` TEXT NOT NULL,
                        `artworkUrl` TEXT,
                        `bio` TEXT,
                        `genres` TEXT,
                        `isFavorite` INTEGER NOT NULL,
                        `playCount` INTEGER NOT NULL,
                        `lastPlayedAt` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`artistKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorite_artists_isFavorite` ON `favorite_artists` (`isFavorite`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorite_artists_playCount` ON `favorite_artists` (`playCount`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wave_feedback` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `artist` TEXT NOT NULL,
                        `genre` TEXT,
                        `feedbackType` TEXT NOT NULL,
                        `scoreDelta` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wave_feedback_createdAt` ON `wave_feedback` (`createdAt`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wave_feedback_feedbackType` ON `wave_feedback` (`feedbackType`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_recommendations` (
                        `trackId` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `score` REAL NOT NULL,
                        `reason` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_recommendations_category_score` ON `cached_recommendations` (`category`, `score`)",
                )
            }
        }

        fun getInstance(context: Context): VybeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VybeDatabase::class.java,
                    "vybe_music.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
