package com.example.data.cloud

import androidx.annotation.Keep
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import java.security.MessageDigest

object CloudDocIds {
    fun forTrack(trackId: Long): String {
        val raw = trackId.toString()
        return if (trackId < 0L) "t_n${raw.removePrefix("-")}" else "t_p$raw"
    }

    fun forPlaylist(localPlaylistId: Long): String {
        val raw = localPlaylistId.toString()
        return if (localPlaylistId < 0L) "pl_n${raw.removePrefix("-")}" else "pl_p$raw"
    }

    fun forArtist(artistKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(artistKey.trim().lowercase().toByteArray(Charsets.UTF_8))
        val hex = buildString(24) {
            for (i in 0 until 12) {
                append(String.format("%02x", digest[i]))
            }
        }
        return "art_$hex"
    }
}

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    val lastSyncedAt: Timestamp? = null,
) {
    fun toCreateMap(): Map<String, Any> = buildMap<String, Any?> {
        put("userId", userId)
        put("displayName", displayName.trim().ifBlank { "Слушатель VYBE" }.take(120))
        put("email", email.trim().take(254))
        put("photoUrl", photoUrl?.trim()?.takeIf { it.startsWith("https://") }?.take(1024))
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
        put("lastSyncedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun toUpdateMap(): Map<String, Any> = buildMap<String, Any?> {
        put("displayName", displayName.trim().ifBlank { "Слушатель VYBE" }.take(120))
        put("email", email.trim().take(254))
        put("photoUrl", photoUrl?.trim()?.takeIf { it.startsWith("https://") }?.take(1024))
        put("updatedAt", FieldValue.serverTimestamp())
        put("lastSyncedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }
}

@Keep
@IgnoreExtraProperties
data class CloudFavoriteTrack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val trackId: Long = 0L,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val contentUri: String = "",
    val streamUrl: String? = null,
    val downloadUrl: String? = null,
    val artworkUrl: String? = null,
    val sourceId: String = "online",
    val sourceTrackId: String? = null,
    val sourceName: String = "Каталог",
    val format: String = "MP3",
    val genre: String? = null,
    val downloadable: Boolean = false,
    val live: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
) {
    fun toCreateMap(): Map<String, Any> = buildMap<String, Any?> {
        put("userId", userId)
        put("trackId", trackId)
        putAll(mutableFields())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun toUpdateMap(): Map<String, Any> = buildMap<String, Any?> {
        putAll(mutableFields())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    private fun mutableFields(): Map<String, Any?> = mapOf(
        "title" to title.trim().ifBlank { "Без названия" }.take(240),
        "artist" to artist.trim().ifBlank { "Неизвестный исполнитель" }.take(240),
        "album" to album.trim().ifBlank { "Сингл" }.take(240),
        "durationMs" to durationMs.coerceIn(0L, 86_400_000L),
        "contentUri" to contentUri.trim().ifBlank { streamUrl?.trim().orEmpty() }.take(1500),
        "streamUrl" to streamUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "downloadUrl" to downloadUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "artworkUrl" to artworkUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "sourceId" to sourceId.trim().ifBlank { "online" }.take(64),
        "sourceTrackId" to sourceTrackId?.trim()?.takeIf { it.isNotEmpty() }?.take(160),
        "sourceName" to sourceName.trim().ifBlank { "Каталог" }.take(80),
        "format" to format.trim().ifBlank { "MP3" }.take(24),
        "genre" to genre?.trim()?.takeIf { it.isNotEmpty() }?.take(80),
        "downloadable" to downloadable,
        "live" to live,
    )

    fun toDomainTrack(): Track {
        val isOnlineTrack = sourceId != "local"
        return Track(
            id = trackId,
            title = title.ifBlank { "Без названия" },
            artist = artist.ifBlank { "Неизвестный исполнитель" },
            album = album.ifBlank { "Сингл" },
            albumId = if (isOnlineTrack) trackId else -1L,
            durationMs = durationMs,
            contentUri = streamUrl?.takeIf { it.isNotBlank() } ?: contentUri,
            albumArtUri = if (!isOnlineTrack) artworkUrl else null,
            filePath = "",
            folderName = if (isOnlineTrack) "Онлайн" else "Музыка",
            folderPath = "",
            genre = genre,
            sizeBytes = 0L,
            format = format.ifBlank { "MP3" },
            dateAddedSec = (updatedAt?.toDate()?.time ?: System.currentTimeMillis()) / 1000L,
            isFavorite = true,
            isOnline = isOnlineTrack,
            sourceId = sourceId,
            sourceTrackId = sourceTrackId.orEmpty(),
            sourceName = sourceName.ifBlank { if (isOnlineTrack) "Каталог" else "Локальный файл" },
            streamUrl = streamUrl,
            downloadUrl = downloadUrl,
            isDownloadable = downloadable,
            isLive = live,
            playbackAvailability = if (downloadable) {
                PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD
            } else {
                PlaybackAvailability.FULL_STREAM_ONLY
            },
            onlineArtUrl = if (isOnlineTrack) artworkUrl else null,
            isFullTrack = true,
        )
    }

    companion object {
        fun fromTrack(userId: String, track: Track): CloudFavoriteTrack? {
            val uri = track.streamUrl?.takeIf { it.isNotBlank() }
                ?: track.contentUri.takeIf { it.isNotBlank() }
                ?: return null
            return CloudFavoriteTrack(
                userId = userId,
                trackId = track.id,
                title = track.title.ifBlank { "Без названия" },
                artist = track.artist.ifBlank { "Неизвестный исполнитель" },
                album = track.album.ifBlank { "Сингл" },
                durationMs = track.durationMs.coerceIn(0L, 86_400_000L),
                contentUri = uri,
                streamUrl = track.streamUrl,
                downloadUrl = track.downloadUrl,
                artworkUrl = track.onlineArtUrl ?: track.albumArtUri,
                sourceId = track.sourceId.ifBlank { if (track.isOnline) "online" else "local" },
                sourceTrackId = track.sourceTrackId.takeIf { it.isNotBlank() },
                sourceName = track.sourceName.ifBlank { if (track.isOnline) "Каталог" else "Локальный файл" },
                format = track.format.ifBlank { "MP3" },
                genre = track.genre,
                downloadable = track.isDownloadable,
                live = track.isLive,
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudFavoriteArtist(
    @DocumentId val id: String = "",
    val userId: String = "",
    val artistKey: String = "",
    val name: String = "",
    val artworkUrl: String? = null,
    val genres: String? = null,
    val sourceId: String? = null,
    val sourceArtistId: String? = null,
    val playCount: Long = 0L,
    val followed: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
) {
    fun toCreateMap(): Map<String, Any> = buildMap<String, Any?> {
        put("userId", userId)
        put("artistKey", artistKey.trim().take(200))
        putAll(mutableFields())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun toUpdateMap(): Map<String, Any> = buildMap<String, Any?> {
        putAll(mutableFields())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    private fun mutableFields(): Map<String, Any?> = mapOf(
        "name" to name.trim().ifBlank { "Исполнитель" }.take(200),
        "artworkUrl" to artworkUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "genres" to genres?.trim()?.takeIf { it.isNotEmpty() }?.take(300),
        "sourceId" to sourceId?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
        "sourceArtistId" to sourceArtistId?.trim()?.takeIf { it.isNotEmpty() }?.take(160),
        "playCount" to playCount.coerceIn(0L, 10_000_000L),
        "followed" to followed,
    )
}

@Keep
@IgnoreExtraProperties
data class CloudRecentTrack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val trackId: Long = 0L,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val contentUri: String = "",
    val streamUrl: String? = null,
    val downloadUrl: String? = null,
    val artworkUrl: String? = null,
    val sourceId: String = "online",
    val sourceTrackId: String? = null,
    val sourceName: String = "Каталог",
    val format: String = "MP3",
    val playCount: Long = 1L,
    val playedAtMs: Long = 0L,
    val live: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
) {
    fun toCreateMap(): Map<String, Any> = buildMap<String, Any?> {
        put("userId", userId)
        put("trackId", trackId)
        putAll(mutableFields())
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    fun toUpdateMap(): Map<String, Any> = buildMap<String, Any?> {
        putAll(mutableFields())
        put("updatedAt", FieldValue.serverTimestamp())
    }.filterValues { it != null }.mapValues { it.value!! }

    private fun mutableFields(): Map<String, Any?> = mapOf(
        "title" to title.trim().ifBlank { "Без названия" }.take(240),
        "artist" to artist.trim().ifBlank { "Неизвестный исполнитель" }.take(240),
        "album" to album.trim().ifBlank { "Сингл" }.take(240),
        "durationMs" to durationMs.coerceIn(0L, 86_400_000L),
        "contentUri" to contentUri.trim().ifBlank { streamUrl?.trim().orEmpty() }.take(1500),
        "streamUrl" to streamUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "downloadUrl" to downloadUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "artworkUrl" to artworkUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(1500),
        "sourceId" to sourceId.trim().ifBlank { "online" }.take(64),
        "sourceTrackId" to sourceTrackId?.trim()?.takeIf { it.isNotEmpty() }?.take(160),
        "sourceName" to sourceName.trim().ifBlank { "Каталог" }.take(80),
        "format" to format.trim().ifBlank { "MP3" }.take(24),
        "playCount" to playCount.coerceIn(0L, 10_000_000L),
        "playedAtMs" to playedAtMs.coerceAtLeast(0L),
        "live" to live,
    )

    fun toDomainTrack(): Track {
        val isOnlineTrack = sourceId != "local"
        return Track(
            id = trackId,
            title = title.ifBlank { "Без названия" },
            artist = artist.ifBlank { "Неизвестный исполнитель" },
            album = album.ifBlank { "Сингл" },
            albumId = if (isOnlineTrack) trackId else -1L,
            durationMs = durationMs,
            contentUri = streamUrl?.takeIf { it.isNotBlank() } ?: contentUri,
            albumArtUri = if (!isOnlineTrack) artworkUrl else null,
            filePath = "",
            folderName = if (isOnlineTrack) "Онлайн" else "Музыка",
            folderPath = "",
            genre = null,
            sizeBytes = 0L,
            format = format.ifBlank { "MP3" },
            dateAddedSec = playedAtMs / 1000L,
            playCount = playCount.toInt(),
            lastPlayedAt = playedAtMs,
            isOnline = isOnlineTrack,
            sourceId = sourceId,
            sourceTrackId = sourceTrackId.orEmpty(),
            sourceName = sourceName.ifBlank { if (isOnlineTrack) "Каталог" else "Локальный файл" },
            streamUrl = streamUrl,
            downloadUrl = downloadUrl,
            isDownloadable = !downloadUrl.isNullOrBlank(),
            isLive = live,
            playbackAvailability = if (!downloadUrl.isNullOrBlank()) {
                PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD
            } else {
                PlaybackAvailability.FULL_STREAM_ONLY
            },
            onlineArtUrl = if (isOnlineTrack) artworkUrl else null,
            isFullTrack = true,
        )
    }

    companion object {
        fun fromTrack(
            userId: String,
            track: Track,
            playCount: Int,
            playedAtMs: Long,
        ): CloudRecentTrack? {
            val uri = track.streamUrl?.takeIf { it.isNotBlank() }
                ?: track.contentUri.takeIf { it.isNotBlank() }
                ?: return null
            return CloudRecentTrack(
                userId = userId,
                trackId = track.id,
                title = track.title.ifBlank { "Без названия" },
                artist = track.artist.ifBlank { "Неизвестный исполнитель" },
                album = track.album.ifBlank { "Сингл" },
                durationMs = track.durationMs.coerceIn(0L, 86_400_000L),
                contentUri = uri,
                streamUrl = track.streamUrl,
                downloadUrl = track.downloadUrl,
                artworkUrl = track.onlineArtUrl ?: track.albumArtUri,
                sourceId = track.sourceId.ifBlank { if (track.isOnline) "online" else "local" },
                sourceTrackId = track.sourceTrackId.takeIf { it.isNotBlank() },
                sourceName = track.sourceName.ifBlank { if (track.isOnline) "Каталог" else "Локальный файл" },
                format = track.format.ifBlank { "MP3" },
                playCount = playCount.coerceAtLeast(1).toLong(),
                playedAtMs = playedAtMs.coerceAtLeast(0L),
                live = track.isLive,
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudPlaylist(
    @DocumentId val id: String = "",
    val userId: String = "",
    val localPlaylistId: Long = 0L,
    val name: String = "",
    val systemFavorites: Boolean = false,
    val trackIds: List<Long> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
) {
    fun toCreateMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "localPlaylistId" to localPlaylistId,
        "name" to name.trim().ifBlank { "Плейлист" }.take(160),
        "systemFavorites" to systemFavorites,
        "trackIds" to trackIds.distinct().take(500),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
    )

    fun toUpdateMap(): Map<String, Any> = mapOf(
        "name" to name.trim().ifBlank { "Плейлист" }.take(160),
        "trackIds" to trackIds.distinct().take(500),
        "updatedAt" to FieldValue.serverTimestamp(),
    )
}
