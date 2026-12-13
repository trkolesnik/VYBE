package com.example.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.domain.model.Track
import com.example.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MediaStoreScanner(private val context: Context) {

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus")
        private val ALBUM_ART_URI = Uri.parse("content://media/external/audio/albumart")
    }

    fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun scanDeviceAudio(
        minDurationMs: Long,
        excludedFolders: Set<String>,
        safFolderUris: Set<String>,
    ): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        val seenPathsOrUris = HashSet<String>()

        if (hasAudioPermission()) {
            val genreMap = loadGenreMap()
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }

            val projection = buildList {
                add(MediaStore.Audio.Media._ID)
                add(MediaStore.Audio.Media.TITLE)
                add(MediaStore.Audio.Media.ARTIST)
                add(MediaStore.Audio.Media.ALBUM)
                add(MediaStore.Audio.Media.ALBUM_ID)
                add(MediaStore.Audio.Media.DURATION)
                add(MediaStore.Audio.Media.DATA)
                add(MediaStore.Audio.Media.SIZE)
                add(MediaStore.Audio.Media.MIME_TYPE)
                add(MediaStore.Audio.Media.DATE_ADDED)
                add(MediaStore.Audio.Media.YEAR)
                add(MediaStore.Audio.Media.IS_MUSIC)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Audio.Media.RELATIVE_PATH)
                    add(MediaStore.Audio.Media.DISPLAY_NAME)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    add(MediaStore.Audio.AudioColumns.GENRE)
                }
            }.toTypedArray()

            val selection = "${MediaStore.Audio.Media.DURATION} >= ?"
            val selectionArgs = arrayOf(minDurationMs.toString())

            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val yearCol = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
                val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val displayNameCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                } else {
                    -1
                }
                val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.AudioColumns.GENRE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val duration = cursor.getLong(durationCol)
                    if (duration < minDurationMs) continue

                    val isMusic = if (isMusicCol >= 0) cursor.getInt(isMusicCol) != 0 else true
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                    val displayName = if (displayNameCol >= 0) cursor.getString(displayNameCol).orEmpty() else ""
                    val mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) else null

                    val effectivePath = rawPath.ifBlank { "$relPath$displayName" }
                    val format = Formatters.resolveAudioFormat(mimeType, effectivePath)
                    val ext = effectivePath.substringAfterLast('.', "").lowercase(Locale.US)

                    // Filter out non-music short system sounds if not supported audio music
                    if (!isMusic && ext !in SUPPORTED_EXTENSIONS) continue
                    if (ext.isNotEmpty() && ext !in SUPPORTED_EXTENSIONS && format == "AUDIO") continue

                    val folderPath = resolveFolderPath(rawPath, relPath)
                    if (folderPath in excludedFolders) continue

                    val folderName = resolveFolderName(folderPath)
                    val contentUri = ContentUris.withAppendedId(collection, id).toString()
                    val albumId = cursor.getLong(albumIdCol)
                    val albumArtUri = ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()

                    val rawTitleCandidate = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.').ifBlank { "Без названия" }
                    val rawArtistCandidate = cursor.getString(artistCol)?.takeIf {
                        it.isNotBlank() && it != "<unknown>"
                    }
                    val (rawTitle, rawArtist) = resolveTitleAndArtist(
                        title = rawTitleCandidate,
                        artist = rawArtistCandidate,
                    )
                    val rawAlbum = cursor.getString(albumCol)?.takeIf {
                        it.isNotBlank() && it != "<unknown>"
                    } ?: "Сингл"

                    val genre = (if (genreCol >= 0) cursor.getString(genreCol) else null)
                        ?.takeIf { it.isNotBlank() }
                        ?: genreMap[id]

                    val rawYear = if (yearCol >= 0) cursor.getInt(yearCol).takeIf { it in 1900..2100 } else null

                    seenPathsOrUris.add(contentUri)
                    if (rawPath.isNotBlank()) seenPathsOrUris.add(rawPath)

                    tracks.add(
                        Track(
                            id = id,
                            title = rawTitle,
                            artist = rawArtist,
                            album = rawAlbum,
                            albumId = albumId,
                            durationMs = duration,
                            contentUri = contentUri,
                            albumArtUri = albumArtUri,
                            filePath = effectivePath,
                            folderName = folderName,
                            folderPath = folderPath,
                            genre = genre,
                            sizeBytes = cursor.getLong(sizeCol),
                            format = format,
                            dateAddedSec = cursor.getLong(dateAddedCol),
                            year = rawYear,
                        ),
                    )
                }
            }
        }

        // Also scan any additional folders picked via Storage Access Framework
        for (treeUriStr in safFolderUris) {
            runCatching {
                val treeUri = Uri.parse(treeUriStr)
                scanSafTree(treeUri, minDurationMs, excludedFolders, seenPathsOrUris, tracks)
            }
        }

        tracks
    }

    private fun scanSafTree(
        treeUri: Uri,
        minDurationMs: Long,
        excludedFolders: Set<String>,
        seen: MutableSet<String>,
        outTracks: MutableList<Track>,
    ) {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val folderPath = "SAF:$treeDocId"
        if (folderPath in excludedFolders) return
        val folderName = treeDocId.substringAfterLast('/').substringAfterLast(':').ifBlank { "Папка SAF" }

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val docId = cursor.getString(idCol)
                val name = cursor.getString(nameCol).orEmpty()
                val mime = cursor.getString(mimeCol).orEmpty()
                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                if (!mime.startsWith("audio/") && ext !in SUPPORTED_EXTENSIONS) continue

                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                if (docUri in seen) continue

                val meta = extractSafMetadata(Uri.parse(docUri), name)
                if (meta.durationMs < minDurationMs) continue

                seen.add(docUri)
                val syntheticId = -kotlin.math.abs(docUri.hashCode().toLong()).coerceAtLeast(1L)
                val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                val lastModSec = if (modCol >= 0) cursor.getLong(modCol) / 1000L else 0L

                outTracks.add(
                    Track(
                        id = syntheticId,
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        albumId = kotlin.math.abs(meta.album.hashCode().toLong()),
                        durationMs = meta.durationMs,
                        contentUri = docUri,
                        albumArtUri = null,
                        filePath = name,
                        folderName = folderName,
                        folderPath = folderPath,
                        genre = meta.genre,
                        sizeBytes = sizeBytes,
                        format = Formatters.resolveAudioFormat(mime, name),
                        dateAddedSec = lastModSec,
                        year = meta.year,
                    ),
                )
            }
        }
    }

    private data class SafMeta(
        val title: String,
        val artist: String,
        val album: String,
        val genre: String?,
        val durationMs: Long,
        val year: Int?,
    )

    private fun extractSafMetadata(uri: Uri, fallbackName: String): SafMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val rawTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackName.substringBeforeLast('.')
            val rawArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() && it != "<unknown>" }
            val (title, artist) = resolveTitleAndArtist(rawTitle, rawArtist)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Сингл"
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                ?.takeIf { it.isNotBlank() }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 }
            SafMeta(title, artist, album, genre, durationMs, year)
        } catch (_: Exception) {
            val (title, artist) = resolveTitleAndArtist(fallbackName.substringBeforeLast('.'), null)
            SafMeta(title, artist, "Сингл", null, 0L, null)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    internal fun resolveTitleAndArtist(title: String, artist: String?): Pair<String, String> {
        val cleanTitle = title.trim()
        val cleanArtist = artist?.trim()?.takeIf {
            it.isNotBlank() && !it.equals("Неизвестный исполнитель", ignoreCase = true)
        }
        if (cleanArtist != null) {
            return cleanTitle to cleanArtist
        }
        val separators = listOf(" — ", " – ", " - ")
        for (sep in separators) {
            val idx = cleanTitle.indexOf(sep)
            if (idx > 0 && idx + sep.length < cleanTitle.length) {
                val parsedArtist = cleanTitle.substring(0, idx).trim()
                val parsedTitle = cleanTitle.substring(idx + sep.length).trim()
                if (parsedArtist.isNotEmpty() && parsedTitle.isNotEmpty()) {
                    return parsedTitle to parsedArtist
                }
            }
        }
        return cleanTitle to "Неизвестный исполнитель"
    }

    private fun loadGenreMap(): Map<Long, String> {
        val map = HashMap<Long, String>()
        runCatching {
            val genresUri = MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI
            val genreProjection = arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME)
            context.contentResolver.query(genresUri, genreProjection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Genres._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.NAME)
                while (cursor.moveToNext()) {
                    val genreId = cursor.getLong(idCol)
                    val genreName = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: continue
                    val membersUri = MediaStore.Audio.Genres.Members.getContentUri("external", genreId)
                    context.contentResolver.query(
                        membersUri,
                        arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID),
                        null,
                        null,
                        null,
                    )?.use { memberCursor ->
                        val audioIdCol = memberCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.Members.AUDIO_ID)
                        while (memberCursor.moveToNext()) {
                            map[memberCursor.getLong(audioIdCol)] = genreName
                        }
                    }
                }
            }
        }
        return map
    }

    private fun resolveFolderPath(rawPath: String, relativePath: String): String {
        if (rawPath.isNotBlank()) {
            val parent = File(rawPath).parent
            if (!parent.isNullOrBlank()) return parent
        }
        return relativePath.trimEnd('/').ifBlank { "Музыка" }
    }

    private fun resolveFolderName(folderPath: String): String {
        val trimmed = folderPath.trimEnd('/')
        val segment = trimmed.substringAfterLast('/').substringAfterLast(':')
        return segment.ifBlank { "Внутренняя память" }
    }
}
