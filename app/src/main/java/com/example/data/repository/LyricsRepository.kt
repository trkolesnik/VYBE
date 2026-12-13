package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.db.TrackLyricsDao
import com.example.data.db.TrackLyricsEntity
import com.example.data.online.LrclibClient
import com.example.data.online.VybeNetworkClient
import com.example.domain.model.LyricsSource
import com.example.domain.model.Track
import com.example.domain.model.TrackLyrics
import com.example.util.EmbeddedLyricsExtractor
import com.example.util.LrcParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Collections

class LyricsRepository(
    private val context: Context,
    private val lyricsDao: TrackLyricsDao,
    private val lrclibClient: LrclibClient = LrclibClient(),
    private val networkChecker: () -> Boolean = { VybeNetworkClient.isNetworkAvailable(context) },
) {

    private val attemptedAutoSignatures = Collections.synchronizedSet(HashSet<String>())

    fun trackKey(track: Track): String = "track_${track.id}"

    fun stableSignature(track: Track): String {
        val normTitle = track.title.trim().lowercase()
        val normArtist = track.artist.trim().lowercase()
        val sec = (track.durationMs / 1000L).coerceAtLeast(0L)
        return "$normTitle|$normArtist|$sec"
    }

    fun observeLyricsForTrack(track: Track?): Flow<TrackLyrics?> {
        if (track == null) return kotlinx.coroutines.flow.flowOf(null)
        val sig = stableSignature(track)
        return lyricsDao.observeForTrack(track.id, sig)
            .map { entity ->
                if (entity != null) {
                    val parsed = LrcParser.parse(entity.rawContent)
                    TrackLyrics(
                        trackKey = entity.trackKey,
                        rawContent = entity.rawContent,
                        lines = parsed.lines,
                        isSynced = parsed.isSynced,
                        offsetMs = entity.offsetMs,
                        source = LyricsSource.fromKey(entity.source),
                        updatedAt = entity.updatedAt,
                    )
                } else if (!track.isOnline) {
                    val discovered = EmbeddedLyricsExtractor.discoverLyrics(
                        context = context,
                        contentUri = track.contentUri,
                        filePath = track.filePath,
                    )
                    if (discovered != null) {
                        val parsed = LrcParser.parse(discovered.rawContent)
                        if (parsed.lines.isNotEmpty()) {
                            TrackLyrics(
                                trackKey = trackKey(track),
                                rawContent = discovered.rawContent,
                                lines = parsed.lines,
                                isSynced = parsed.isSynced,
                                offsetMs = parsed.metadataOffsetMs,
                                source = discovered.source,
                                updatedAt = 0L,
                            )
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
            .flowOn(Dispatchers.IO)
    }

    /**
     * VYBE Smart Lyrics:
     * 1. Check Room cache
     * 2. Check embedded tags / local .lrc/.txt
     * 3. If enabled & online, query LRCLIB with title + artist + duration tolerance
     * 4. Persist matched lyrics into Room for offline reuse
     */
    suspend fun autoFetchOnlineLyricsIfNeeded(
        track: Track,
        autoSearchEnabled: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!autoSearchEnabled) return@withContext false
        val sig = stableSignature(track)
        if (!attemptedAutoSignatures.add(sig)) return@withContext false

        // 1. Already cached in Room?
        val existing = lyricsDao.getByTrackId(track.id) ?: lyricsDao.getBySignature(sig)
        if (existing != null && existing.rawContent.isNotBlank()) return@withContext false

        // 2. Embedded or local sidecar lyrics already present?
        if (!track.isOnline) {
            val local = EmbeddedLyricsExtractor.discoverLyrics(
                context = context,
                contentUri = track.contentUri,
                filePath = track.filePath,
            )
            if (local != null && local.rawContent.isNotBlank()) {
                return@withContext false
            }
        }

        // 3. Query LRCLIB if connected
        if (!networkChecker()) return@withContext false
        searchAndSaveFromLrclib(track)
    }

    suspend fun searchOnlineLyricsNow(track: Track): Result<TrackLyrics?> = withContext(Dispatchers.IO) {
        if (!networkChecker()) {
            return@withContext Result.failure(IllegalStateException("Нет подключения к интернету"))
        }
        runCatching {
            val match = lrclibClient.findLyricsForTrack(track) ?: return@runCatching null
            val parsed = LrcParser.parse(match.content)
            if (parsed.lines.isEmpty()) return@runCatching null
            val now = System.currentTimeMillis()
            val entity = TrackLyricsEntity(
                trackKey = trackKey(track),
                trackId = track.id,
                stableSignature = stableSignature(track),
                rawContent = match.content,
                isSynced = parsed.isSynced,
                offsetMs = parsed.metadataOffsetMs,
                source = LyricsSource.ONLINE_LRCLIB.key,
                updatedAt = now,
            )
            lyricsDao.upsert(entity)
            TrackLyrics(
                trackKey = entity.trackKey,
                rawContent = match.content,
                lines = parsed.lines,
                isSynced = parsed.isSynced,
                offsetMs = parsed.metadataOffsetMs,
                source = LyricsSource.ONLINE_LRCLIB,
                updatedAt = now,
            )
        }
    }

    private suspend fun searchAndSaveFromLrclib(track: Track): Boolean {
        val match = lrclibClient.findLyricsForTrack(track) ?: return false
        val parsed = LrcParser.parse(match.content)
        if (parsed.lines.isEmpty()) return false
        val entity = TrackLyricsEntity(
            trackKey = trackKey(track),
            trackId = track.id,
            stableSignature = stableSignature(track),
            rawContent = match.content,
            isSynced = parsed.isSynced,
            offsetMs = parsed.metadataOffsetMs,
            source = LyricsSource.ONLINE_LRCLIB.key,
            updatedAt = System.currentTimeMillis(),
        )
        lyricsDao.upsert(entity)
        return true
    }

    suspend fun saveLyrics(
        track: Track,
        rawContent: String,
        offsetMs: Long = 0L,
        source: LyricsSource = LyricsSource.MANUAL,
    ) = withContext(Dispatchers.IO) {
        val cleaned = rawContent.trim()
        if (cleaned.isEmpty()) {
            deleteLyrics(track)
            return@withContext
        }
        val parsed = LrcParser.parse(cleaned)
        val effectiveOffset = if (offsetMs != 0L) offsetMs else parsed.metadataOffsetMs
        val entity = TrackLyricsEntity(
            trackKey = trackKey(track),
            trackId = track.id,
            stableSignature = stableSignature(track),
            rawContent = cleaned,
            isSynced = parsed.isSynced,
            offsetMs = effectiveOffset,
            source = source.key,
            updatedAt = System.currentTimeMillis(),
        )
        lyricsDao.upsert(entity)
    }

    suspend fun updateOffset(
        track: Track,
        currentLyrics: TrackLyrics,
        newOffsetMs: Long,
    ) = withContext(Dispatchers.IO) {
        val clamped = newOffsetMs.coerceIn(-15_000L, 15_000L)
        val existing = lyricsDao.getByTrackId(track.id) ?: lyricsDao.getBySignature(stableSignature(track))
        if (existing != null) {
            lyricsDao.updateOffset(existing.trackKey, clamped, System.currentTimeMillis())
        } else {
            // Persist discovered embedded/sidecar lyrics with the user's sync offset
            lyricsDao.upsert(
                TrackLyricsEntity(
                    trackKey = trackKey(track),
                    trackId = track.id,
                    stableSignature = stableSignature(track),
                    rawContent = currentLyrics.rawContent,
                    isSynced = currentLyrics.isSynced,
                    offsetMs = clamped,
                    source = currentLyrics.source.key,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    suspend fun importLyricsFromUri(
        track: Track,
        uri: Uri,
        fileName: String?,
    ): Result<TrackLyrics> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Не удалось прочитать выбранный файл")
            val text = EmbeddedLyricsExtractor.decodeBytesSmart(bytes).trim()
            if (text.isBlank()) error("Выбранный файл пуст")
            val parsed = LrcParser.parse(text)
            val source = if (parsed.isSynced || fileName.orEmpty().endsWith(".lrc", ignoreCase = true)) {
                LyricsSource.IMPORTED_LRC
            } else {
                LyricsSource.IMPORTED_TXT
            }
            val now = System.currentTimeMillis()
            val entity = TrackLyricsEntity(
                trackKey = trackKey(track),
                trackId = track.id,
                stableSignature = stableSignature(track),
                rawContent = text,
                isSynced = parsed.isSynced,
                offsetMs = parsed.metadataOffsetMs,
                source = source.key,
                updatedAt = now,
            )
            lyricsDao.upsert(entity)
            TrackLyrics(
                trackKey = entity.trackKey,
                rawContent = text,
                lines = parsed.lines,
                isSynced = parsed.isSynced,
                offsetMs = parsed.metadataOffsetMs,
                source = source,
                updatedAt = now,
            )
        }
    }

    suspend fun deleteLyrics(track: Track) = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getByTrackId(track.id) ?: lyricsDao.getBySignature(stableSignature(track))
        lyricsDao.deleteByKey(existing?.trackKey ?: trackKey(track))
    }
}
