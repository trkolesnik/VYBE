package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.db.DownloadEntity
import com.example.data.db.SavedTrackEntity
import com.example.data.db.TrackStatEntity
import com.example.domain.model.DownloadStatus
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import java.io.File

internal object TrackPersistenceMapper {

    fun artistKey(name: String): String =
        name.trim()
            .lowercase()
            .replace('ё', 'е')
            .replace(Regex("\\s+"), " ")

    fun primaryArtistName(artistField: String): String {
        val clean = artistField.trim()
        if (clean.isBlank()) return "Неизвестный исполнитель"
        val splitRegex = Regex("""(?i)\s*(?:,|&|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|×)\s*""")
        return clean.split(splitRegex).firstOrNull { it.isNotBlank() }?.trim() ?: clean
    }

    fun toSavedEntity(
        track: Track,
        existing: SavedTrackEntity? = null,
    ): SavedTrackEntity {
        val uniqueKey = "${track.sourceId.ifBlank { if (track.isOnline) "online" else "local" }}:${track.id}"
        return SavedTrackEntity(
            trackId = track.id,
            uniqueKey = uniqueKey,
            title = track.title,
            artist = track.artist,
            album = track.album.ifBlank { "Сингл" },
            albumId = track.albumId,
            durationMs = track.durationMs,
            contentUri = track.contentUri,
            streamUrl = track.streamUrl,
            downloadUrl = track.downloadUrl,
            artworkUrl = track.onlineArtUrl ?: track.albumArtUri,
            format = track.format.ifBlank { "MP3" },
            genre = track.genre,
            year = track.year,
            sourceId = track.sourceId.ifBlank { if (track.isOnline) "online" else "local" },
            sourceTrackId = track.sourceTrackId,
            sourceName = track.sourceName.ifBlank { if (track.isOnline) "Онлайн" else "Локальный файл" },
            isOnline = track.isOnline,
            isDownloadable = track.isDownloadable,
            isFullTrack = track.isFullTrack,
            playbackAvailability = track.playbackAvailability.name,
            licenseInfo = track.licenseInfo,
            localContentUri = track.localOfflineUri ?: existing?.localContentUri,
            localFilePath = existing?.localFilePath ?: track.filePath.takeIf { it.isNotBlank() },
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun toDomainTrack(
        entity: SavedTrackEntity,
        stat: TrackStatEntity?,
        completedDownload: DownloadEntity?,
        customArtPath: String? = null,
    ): Track {
        val verifiedOfflineUri = resolveVerifiedOfflineUri(entity, completedDownload)
        val availability = PlaybackAvailability.entries.firstOrNull { it.name == entity.playbackAvailability }
            ?: if (entity.isDownloadable) PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD else PlaybackAvailability.FULL_STREAM_ONLY
        val resolvedArt = entity.artworkUrl
        return Track(
            id = entity.trackId,
            title = entity.title,
            artist = entity.artist,
            album = entity.album.ifBlank { "Сингл" },
            albumId = entity.albumId,
            durationMs = entity.durationMs,
            contentUri = verifiedOfflineUri ?: entity.streamUrl ?: entity.contentUri,
            albumArtUri = if (!entity.isOnline) resolvedArt else null,
            filePath = entity.localFilePath ?: completedDownload?.localFilePath.orEmpty(),
            folderName = if (entity.isOnline) "Онлайн • ${entity.sourceName}" else "Музыка",
            folderPath = "",
            genre = entity.genre,
            sizeBytes = completedDownload?.bytesDownloaded ?: 0L,
            format = entity.format.ifBlank { "MP3" },
            dateAddedSec = entity.updatedAt / 1000L,
            year = entity.year,
            customArtPath = customArtPath,
            isFavorite = stat?.isFavorite ?: false,
            playCount = stat?.playCount ?: 0,
            lastPlayedAt = stat?.lastPlayedAt ?: 0L,
            isOnline = entity.isOnline,
            sourceId = entity.sourceId,
            sourceTrackId = entity.sourceTrackId,
            sourceName = entity.sourceName,
            streamUrl = entity.streamUrl,
            downloadUrl = entity.downloadUrl,
            isDownloadable = entity.isDownloadable,
            isPreview = availability == PlaybackAvailability.PREVIEW_ONLY,
            playbackAvailability = availability,
            onlineArtUrl = if (entity.isOnline) resolvedArt else null,
            licenseInfo = entity.licenseInfo,
            isFullTrack = entity.isFullTrack,
            localOfflineUri = verifiedOfflineUri,
        )
    }

    fun resolveVerifiedOfflineUri(
        entity: SavedTrackEntity,
        completedDownload: DownloadEntity?,
    ): String? {
        val candidateUri = completedDownload?.localContentUri?.takeIf { it.isNotBlank() }
            ?: entity.localContentUri?.takeIf { it.isNotBlank() }
        val candidatePath = completedDownload?.localFilePath?.takeIf { it.isNotBlank() }
            ?: entity.localFilePath?.takeIf { it.isNotBlank() }

        if (candidatePath != null && candidatePath.startsWith("/")) {
            val file = File(candidatePath)
            if (file.exists() && file.length() > 16_384L) {
                return candidateUri ?: Uri.fromFile(file).toString()
            }
            return null
        }
        if (candidateUri != null && candidateUri.startsWith("content://")) {
            return candidateUri
        }
        if (candidateUri != null && candidateUri.startsWith("file://")) {
            val path = Uri.parse(candidateUri).path
            if (path != null && File(path).exists()) return candidateUri
        }
        return null
    }

    fun isTrackPlayableOffline(context: Context, track: Track): Boolean {
        if (!track.isOnline) return true
        val offlineUri = track.localOfflineUri?.takeIf { it.isNotBlank() } ?: return false
        return verifyUriReadable(context, offlineUri)
    }

    fun verifyUriReadable(context: Context, uriString: String): Boolean {
        if (uriString.startsWith("file://")) {
            val path = Uri.parse(uriString).path ?: return false
            return File(path).exists() && File(path).length() > 16_384L
        }
        if (uriString.startsWith("/")) {
            val file = File(uriString)
            return file.exists() && file.length() > 16_384L
        }
        if (uriString.startsWith("content://")) {
            return runCatching {
                context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")?.use { true } ?: false
            }.getOrDefault(false)
        }
        return false
    }

    fun indexCompletedDownloadsByUrl(downloads: List<DownloadEntity>): Map<String, DownloadEntity> {
        return downloads
            .asSequence()
            .filter { it.status == DownloadStatus.COMPLETED.key && it.downloadUrl.isNotBlank() }
            .associateBy { it.downloadUrl }
    }
}
