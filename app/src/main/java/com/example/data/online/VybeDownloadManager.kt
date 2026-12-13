package com.example.data.online

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.db.DownloadDao
import com.example.data.db.DownloadEntity
import com.example.data.db.SavedTrackDao
import com.example.data.repository.CustomArtworkManager
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadStatus
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

sealed class DownloadEnqueueResult {
    data class Started(val recordId: Long) : DownloadEnqueueResult()
    data class AlreadyExists(val message: String) : DownloadEnqueueResult()
    data class NotPermitted(val message: String) : DownloadEnqueueResult()
}

private data class ExtractedAudioMeta(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long = 0L,
    val embeddedCoverBytes: ByteArray? = null,
)

class VybeDownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val customArtworkManager: CustomArtworkManager? = null,
    private val savedTrackDao: SavedTrackDao? = null,
    private val findScannedTrackId: suspend (contentUri: String?, filePath: String?) -> Long? = { _, _ -> null },
    private val onTrackDownloaded: suspend () -> Unit,
) {
    companion object {
        private const val DOWNLOAD_CHANNEL_ID = "vybe_downloads_channel"
        private const val MIN_VALID_AUDIO_BYTES = 100_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()

    val downloadsFlow: Flow<List<DownloadRecord>> = downloadDao.observeAll().map { entities ->
        entities.map { it.toDomain() }
    }

    init {
        ensureDownloadChannel()
    }

    suspend fun enqueueDownload(track: Track): DownloadEnqueueResult {
        val url = track.downloadUrl?.takeIf { it.startsWith("http") }
        if (track.isPreview ||
            track.playbackAvailability == com.example.domain.model.PlaybackAvailability.PREVIEW_ONLY ||
            track.playbackAvailability == com.example.domain.model.PlaybackAvailability.UNAVAILABLE ||
            !track.isDownloadable ||
            url == null
        ) {
            return DownloadEnqueueResult.NotPermitted(
                "Этот источник не разрешает загрузку полной версии трека.",
            )
        }

        val existing = downloadDao.findActiveOrCompletedByUrl(url)
        if (existing != null) {
            val status = DownloadStatus.fromKey(existing.status)
            if (status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING) {
                return DownloadEnqueueResult.AlreadyExists("Трек уже загружается")
            }
            if (status == DownloadStatus.COMPLETED && verifyLocalArtifactExists(existing)) {
                return DownloadEnqueueResult.AlreadyExists("Трек уже сохранён в Music/VYBE")
            }
        }

        val now = System.currentTimeMillis()
        val ext = resolveExtension(track)
        val recordId = downloadDao.insert(
            DownloadEntity(
                trackKey = "online_${track.id}",
                title = track.title,
                artist = track.artist,
                album = track.album,
                sourceName = track.sourceName,
                downloadUrl = url,
                artworkUrl = track.onlineArtUrl,
                format = ext.uppercase(),
                durationMs = track.durationMs,
                status = DownloadStatus.QUEUED.key,
                progressPercent = 0,
                bytesDownloaded = 0L,
                totalBytes = track.sizeBytes,
                createdAt = now,
                updatedAt = now,
            ),
        )
        launchDownloadJob(recordId)
        return DownloadEnqueueResult.Started(recordId)
    }

    fun cancelDownload(downloadId: Long) {
        activeJobs.remove(downloadId)?.cancel()
        scope.launch {
            val existing = downloadDao.getById(downloadId) ?: return@launch
            if (existing.status == DownloadStatus.QUEUED.key || existing.status == DownloadStatus.DOWNLOADING.key) {
                downloadDao.updateState(
                    id = downloadId,
                    status = DownloadStatus.CANCELLED.key,
                    progress = existing.progressPercent,
                    bytes = existing.bytesDownloaded,
                    totalBytes = existing.totalBytes,
                    errorMessage = "Отменено пользователем",
                )
            }
        }
    }

    fun retryDownload(downloadId: Long) {
        scope.launch {
            val entity = downloadDao.getById(downloadId) ?: return@launch
            if (entity.status == DownloadStatus.DOWNLOADING.key) return@launch
            downloadDao.updateState(
                id = downloadId,
                status = DownloadStatus.QUEUED.key,
                progress = 0,
                bytes = 0L,
                totalBytes = entity.totalBytes,
                errorMessage = null,
            )
            launchDownloadJob(downloadId)
        }
    }

    fun deleteDownloadRecord(downloadId: Long) {
        activeJobs.remove(downloadId)?.cancel()
        scope.launch {
            downloadDao.deleteById(downloadId)
        }
    }

    fun clearFinishedDownloads() {
        scope.launch {
            downloadDao.clearFinished()
        }
    }

    private fun launchDownloadJob(downloadId: Long) {
        val job = scope.launch {
            val entity = downloadDao.getById(downloadId) ?: return@launch
            try {
                executeDownload(entity)
            } catch (_: CancellationException) {
                downloadDao.updateState(
                    id = downloadId,
                    status = DownloadStatus.CANCELLED.key,
                    progress = entity.progressPercent,
                    bytes = entity.bytesDownloaded,
                    totalBytes = entity.totalBytes,
                    errorMessage = "Загрузка отменена",
                )
            } catch (t: Throwable) {
                downloadDao.updateState(
                    id = downloadId,
                    status = DownloadStatus.FAILED.key,
                    progress = 0,
                    bytes = 0L,
                    totalBytes = entity.totalBytes,
                    errorMessage = t.message ?: "Ошибка загрузки файла",
                )
            } finally {
                activeJobs.remove(downloadId)
            }
        }
        activeJobs[downloadId] = job
    }

    private suspend fun executeDownload(entity: DownloadEntity) = withContext(Dispatchers.IO) {
        if (!VybeNetworkClient.isNetworkAvailable(context)) {
            error("Нет подключения к интернету")
        }

        downloadDao.updateState(
            id = entity.id,
            status = DownloadStatus.DOWNLOADING.key,
            progress = 0,
            bytes = 0L,
            totalBytes = entity.totalBytes,
            errorMessage = null,
        )

        val isHitmos = entity.downloadUrl.contains("hitmos.fm", ignoreCase = true)
        val request = Request.Builder()
            .url(entity.downloadUrl)
            .header("User-Agent", if (isHitmos) VybeNetworkClient.BROWSER_USER_AGENT else VybeNetworkClient.USER_AGENT)
            .apply { if (isHitmos) header("Referer", "https://hitmos.fm/") }
            .get()
            .build()

        val call = VybeNetworkClient.downloadClient.newCall(request)
        call.execute().use { response ->
            if (!response.isSuccessful) {
                error("Сервер вернул код ${response.code}")
            }
            val mimeHeader = response.header("Content-Type")?.lowercase().orEmpty()
            if (mimeHeader.contains("text/html") || mimeHeader.contains("application/json")) {
                error("Источник вернул страницу вместо аудиофайла")
            }

            val body = response.body ?: error("Пустой ответ от сервера")
            val contentLength = body.contentLength().takeIf { it > 0L } ?: entity.totalBytes
            val ext = entity.format.lowercase().ifBlank { "mp3" }
            val safeName = buildSafeFileName(entity.artist, entity.title, ext)
            val mimeType = mimeTypeForExtension(ext)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Audio.Media.TITLE, entity.title)
                    put(MediaStore.Audio.Media.ARTIST, entity.artist)
                    put(MediaStore.Audio.Media.ALBUM, entity.album)
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/VYBE")
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Не удалось создать файл в Music/VYBE")

                var written = 0L
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var lastUpdateMs = 0L
                            var lastPercent = -1
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                written += read

                                val now = System.currentTimeMillis()
                                val pct = if (contentLength > 0L) {
                                    ((written * 100L) / contentLength).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                                if (pct != lastPercent && (now - lastUpdateMs > 250L || pct == 99)) {
                                    lastUpdateMs = now
                                    lastPercent = pct
                                    downloadDao.updateState(
                                        id = entity.id,
                                        status = DownloadStatus.DOWNLOADING.key,
                                        progress = pct,
                                        bytes = written,
                                        totalBytes = maxOf(contentLength, written),
                                        errorMessage = null,
                                    )
                                }
                            }
                            if (!isActive) throw CancellationException()
                            out.flush()
                        }
                    } ?: error("Не удалось открыть поток записи")

                    if (written < MIN_VALID_AUDIO_BYTES) {
                        error("Загруженный файл слишком мал или повреждён")
                    }

                    val extracted = extractAudioMetadata(uri = itemUri, file = null)
                    if (extracted.durationMs in 1L until StrictFullTrackFilter.MIN_FULL_DURATION_MS) {
                        error("Загружен короткий фрагмент вместо полной композиции")
                    }

                    val finalTitle = extracted.title?.takeIf { it.isNotBlank() } ?: entity.title
                    val finalArtist = extracted.artist?.takeIf { it.isNotBlank() } ?: entity.artist
                    val finalAlbum = extracted.album?.takeIf { it.isNotBlank() } ?: entity.album
                    val finalDuration = extracted.durationMs.takeIf { it > 0L } ?: entity.durationMs

                    val publishValues = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                        put(MediaStore.Audio.Media.TITLE, finalTitle)
                        put(MediaStore.Audio.Media.ARTIST, finalArtist)
                        put(MediaStore.Audio.Media.ALBUM, finalAlbum)
                        if (finalDuration > 0L) {
                            put(MediaStore.Audio.Media.DURATION, finalDuration)
                        }
                    }
                    resolver.update(itemUri, publishValues, null, null)

                    val savedLocalCover = persistOfflineCover(
                        downloadId = entity.id,
                        embeddedBytes = extracted.embeddedCoverBytes,
                        remoteCoverUrl = entity.artworkUrl,
                        isHitmos = isHitmos,
                    )

                    val relPath = "${Environment.DIRECTORY_MUSIC}/VYBE/$safeName"
                    downloadDao.updateExtractedMetadata(
                        id = entity.id,
                        title = finalTitle,
                        artist = finalArtist,
                        album = finalAlbum,
                        durationMs = finalDuration,
                        artworkUrl = savedLocalCover ?: entity.artworkUrl,
                    )
                    downloadDao.markCompleted(
                        id = entity.id,
                        bytes = written,
                        contentUri = itemUri.toString(),
                        filePath = relPath,
                    )
                    entity.trackKey.removePrefix("online_").toLongOrNull()?.let { savedTrackId ->
                        runCatching {
                            savedTrackDao?.attachLocalFile(
                                trackId = savedTrackId,
                                localUri = itemUri.toString(),
                                localPath = relPath,
                            )
                        }
                    }
                    onTrackDownloaded()
                    linkCoverToLibraryTrack(
                        contentUri = itemUri.toString(),
                        filePath = relPath,
                        coverPath = savedLocalCover,
                    )
                    postCompletionNotification(finalTitle, finalArtist, entity.id.toInt())
                } catch (t: Throwable) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw t
                }
            } else {
                @Suppress("DEPRECATION")
                val musicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "VYBE",
                )
                if (!musicDir.exists()) musicDir.mkdirs()
                val targetFile = File(musicDir, safeName)
                var written = 0L
                try {
                    FileOutputStream(targetFile).use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var lastUpdateMs = 0L
                            var lastPercent = -1
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                written += read
                                val now = System.currentTimeMillis()
                                val pct = if (contentLength > 0L) {
                                    ((written * 100L) / contentLength).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                                if (pct != lastPercent && (now - lastUpdateMs > 250L || pct == 99)) {
                                    lastUpdateMs = now
                                    lastPercent = pct
                                    downloadDao.updateState(
                                        id = entity.id,
                                        status = DownloadStatus.DOWNLOADING.key,
                                        progress = pct,
                                        bytes = written,
                                        totalBytes = maxOf(contentLength, written),
                                        errorMessage = null,
                                    )
                                }
                            }
                            if (!isActive) throw CancellationException()
                            out.flush()
                        }
                    }

                    if (written < MIN_VALID_AUDIO_BYTES) {
                        error("Загруженный файл слишком мал или повреждён")
                    }

                    val extracted = extractAudioMetadata(uri = null, file = targetFile)
                    if (extracted.durationMs in 1L until StrictFullTrackFilter.MIN_FULL_DURATION_MS) {
                        error("Загружен короткий фрагмент вместо полной композиции")
                    }

                    val finalTitle = extracted.title?.takeIf { it.isNotBlank() } ?: entity.title
                    val finalArtist = extracted.artist?.takeIf { it.isNotBlank() } ?: entity.artist
                    val finalAlbum = extracted.album?.takeIf { it.isNotBlank() } ?: entity.album
                    val finalDuration = extracted.durationMs.takeIf { it > 0L } ?: entity.durationMs

                    val savedLocalCover = persistOfflineCover(
                        downloadId = entity.id,
                        embeddedBytes = extracted.embeddedCoverBytes,
                        remoteCoverUrl = entity.artworkUrl,
                        isHitmos = isHitmos,
                    )

                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(targetFile.absolutePath),
                        arrayOf(mimeType),
                        null,
                    )

                    val fileUri = Uri.fromFile(targetFile).toString()
                    downloadDao.updateExtractedMetadata(
                        id = entity.id,
                        title = finalTitle,
                        artist = finalArtist,
                        album = finalAlbum,
                        durationMs = finalDuration,
                        artworkUrl = savedLocalCover ?: entity.artworkUrl,
                    )
                    downloadDao.markCompleted(
                        id = entity.id,
                        bytes = written,
                        contentUri = fileUri,
                        filePath = targetFile.absolutePath,
                    )
                    entity.trackKey.removePrefix("online_").toLongOrNull()?.let { savedTrackId ->
                        runCatching {
                            savedTrackDao?.attachLocalFile(
                                trackId = savedTrackId,
                                localUri = fileUri,
                                localPath = targetFile.absolutePath,
                            )
                        }
                    }
                    onTrackDownloaded()
                    linkCoverToLibraryTrack(
                        contentUri = fileUri,
                        filePath = targetFile.absolutePath,
                        coverPath = savedLocalCover,
                    )
                    postCompletionNotification(finalTitle, finalArtist, entity.id.toInt())
                } catch (t: Throwable) {
                    runCatching { if (targetFile.exists()) targetFile.delete() }
                    throw t
                }
            }
        }
    }

    private fun extractAudioMetadata(uri: Uri?, file: File?): ExtractedAudioMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri != null) {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    retriever.setDataSource(pfd.fileDescriptor)
                }
            } else if (file != null && file.exists()) {
                retriever.setDataSource(file.absolutePath)
            } else {
                return ExtractedAudioMeta()
            }

            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val cover = retriever.embeddedPicture

            ExtractedAudioMeta(
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                embeddedCoverBytes = cover,
            )
        } catch (_: Throwable) {
            ExtractedAudioMeta()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun persistOfflineCover(
        downloadId: Long,
        embeddedBytes: ByteArray?,
        remoteCoverUrl: String?,
        isHitmos: Boolean,
    ): String? {
        val coverBytes = embeddedBytes?.takeIf { it.isNotEmpty() }
            ?: remoteCoverUrl?.takeIf { it.startsWith("http") }?.let { url ->
                VybeNetworkClient.getBytes(
                    url = url,
                    referer = if (isHitmos) "https://hitmos.fm/" else null,
                )
            }
            ?: return null

        val dir = File(context.filesDir, "download_covers").apply { if (!exists()) mkdirs() }
        val file = File(dir, "dl_$downloadId.jpg")
        return runCatching {
            FileOutputStream(file).use { it.write(coverBytes) }
            file.absolutePath
        }.getOrNull()
    }

    private suspend fun linkCoverToLibraryTrack(
        contentUri: String?,
        filePath: String?,
        coverPath: String?,
    ) {
        val artManager = customArtworkManager ?: return
        if (coverPath.isNullOrBlank()) return
        val file = File(coverPath)
        if (!file.exists()) return
        val trackId = findScannedTrackId(contentUri, filePath) ?: return
        if (trackId > 0L) {
            runCatching {
                artManager.saveCustomCoverBytes(
                    type = CustomArtworkManager.TYPE_TRACK,
                    targetId = trackId,
                    rawBytes = file.readBytes(),
                )
            }
        }
    }

    private fun verifyLocalArtifactExists(entity: DownloadEntity): Boolean {
        val uriStr = entity.localContentUri
        if (!uriStr.isNullOrBlank() && uriStr.startsWith("content://")) {
            return runCatching {
                context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")?.use { true } ?: false
            }.getOrDefault(false)
        }
        val path = entity.localFilePath
        if (!path.isNullOrBlank() && path.startsWith("/")) {
            return File(path).exists() && File(path).length() > MIN_VALID_AUDIO_BYTES
        }
        return false
    }

    private fun resolveExtension(track: Track): String {
        val urlPath = Uri.parse(track.downloadUrl.orEmpty()).path.orEmpty().lowercase()
        return when {
            urlPath.endsWith(".flac") -> "flac"
            urlPath.endsWith(".ogg") -> "ogg"
            urlPath.endsWith(".m4a") -> "m4a"
            urlPath.endsWith(".wav") -> "wav"
            else -> "mp3"
        }
    }

    private fun mimeTypeForExtension(ext: String): String = when (ext.lowercase()) {
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        else -> "audio/mpeg"
    }

    internal fun buildSafeFileName(artist: String, title: String, ext: String): String {
        val raw = "${artist.trim()} - ${title.trim()}"
        val sanitized = raw
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(90)
            .ifBlank { "vybe_track_${System.currentTimeMillis()}" }
        return "$sanitized.${ext.lowercase()}"
    }

    private fun ensureDownloadChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    context.getString(R.string.download_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.download_channel_description)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun postCompletionNotification(title: String, artist: String, notifId: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val notification = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vybe_notification)
            .setContentTitle("Загрузка завершена: $title")
            .setContentText("$artist • Сохранено в Music/VYBE")
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(9000 + notifId, notification)
        }
    }

    private fun DownloadEntity.toDomain(): DownloadRecord = DownloadRecord(
        id = id,
        trackKey = trackKey,
        title = title,
        artist = artist,
        album = album,
        sourceName = sourceName,
        downloadUrl = downloadUrl,
        artworkUrl = artworkUrl,
        format = format,
        durationMs = durationMs,
        status = DownloadStatus.fromKey(status),
        progressPercent = progressPercent,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        localContentUri = localContentUri,
        localFilePath = localFilePath,
        errorMessage = errorMessage,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
