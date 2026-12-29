package com.example.service

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import java.util.concurrent.Executors

@UnstableApi
class VybeBitmapLoader(private val context: Context) : BitmapLoader {

    private val executor: ListeningExecutorService =
        MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String): Boolean {
        return mimeType.startsWith("image/")
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        return executor.submit<Bitmap> {
            BitmapFactory.decodeByteArray(data, 0, data.size)
                ?: createFallbackVybeBitmap()
        }
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        return executor.submit<Bitmap> {
            loadFromUri(uri) ?: createFallbackVybeBitmap()
        }
    }

    private fun loadFromUri(uri: Uri): Bitmap? {
        val scheme = uri.scheme?.lowercase().orEmpty()
        val rawStr = uri.toString()
        // Priority 0: Remote HTTP(S) artwork URL (for online tracks & Mini Capsule)
        if (scheme == "http" || scheme == "https") {
            val isHitmos = rawStr.contains("hitmos.fm", ignoreCase = true)
            val isLmusic = rawStr.contains("lmusic.kz", ignoreCase = true) || rawStr.contains("rs-cont.ru", ignoreCase = true)
            val referer = when {
                isLmusic -> "https://lmusic.kz/"
                isHitmos -> "https://hitmos.fm/"
                else -> null
            }
            val request = okhttp3.Request.Builder()
                .url(rawStr)
                .header(
                    "User-Agent",
                    if (isHitmos || isLmusic) com.example.data.online.VybeNetworkClient.BROWSER_USER_AGENT
                    else com.example.data.online.VybeNetworkClient.USER_AGENT,
                )
                .apply { if (referer != null) header("Referer", referer) }
                .get()
                .build()
            runCatching {
                com.example.data.online.VybeNetworkClient.httpClient.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.bytes()?.let { bytes ->
                            decodeSampled(bytes, 512)
                        }
                    } else {
                        null
                    }
                }
            }.getOrNull()?.let { return it }
            return null
        }

        // Priority 1: Local custom cover file (file:// or raw absolute path)
        if (scheme == "file" || rawStr.startsWith("/")) {
            val filePath = if (scheme == "file") uri.path else rawStr
            if (!filePath.isNullOrBlank()) {
                val file = File(filePath)
                if (file.exists() && file.isFile) {
                    runCatching { decodeSampled(file.readBytes(), 512) }.getOrNull()?.let { return it }
                }
            }
        }

        // Priority 2: Embedded artwork inside audio file (URI + FileDescriptor fallback)
        tryMediaMetadataRetriever { it.setDataSource(context, uri) }?.let { return it }
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                tryMediaMetadataRetriever { it.setDataSource(pfd.fileDescriptor) }
            }
        }.getOrNull()?.let { return it }

        // Priority 3: System MediaStore thumbnail
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(512, 512), null)
            }.getOrNull()?.let { return it }
        }

        // Priority 4: MediaStore albumart content URI via ALBUM_ID lookup
        queryAlbumArtBitmap(uri)?.let { return it }

        // Priority 5: Direct input stream (if uri points to an image)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                decodeSampled(stream.readBytes(), 512)
            }
        }.getOrNull()
    }

    private inline fun tryMediaMetadataRetriever(
        crossinline configure: (MediaMetadataRetriever) -> Unit,
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            configure(retriever)
            val embedded = retriever.embeddedPicture ?: return null
            decodeSampled(embedded, 512)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun queryAlbumArtBitmap(audioUri: Uri): Bitmap? {
        return runCatching {
            val projection = arrayOf(MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DATA)
            context.contentResolver.query(audioUri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

                if (albumIdCol >= 0) {
                    val albumId = cursor.getLong(albumIdCol)
                    val artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId,
                    )
                    runCatching {
                        context.contentResolver.openInputStream(artUri)?.use { stream ->
                            decodeSampled(stream.readBytes(), 512)
                        }
                    }.getOrNull()?.let { return@use it }
                }

                if (dataCol >= 0) {
                    val filePath = cursor.getString(dataCol)
                    if (!filePath.isNullOrBlank()) {
                        val parent = File(filePath).parentFile
                        val names = setOf("cover.jpg", "folder.jpg", "album.jpg", "front.jpg", "cover.png", "folder.png")
                        val cover = parent?.listFiles()?.firstOrNull {
                            it.isFile && it.canRead() && it.name.lowercase() in names
                        }
                        if (cover != null) {
                            return@use decodeSampled(cover.readBytes(), 512)
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun decodeSampled(bytes: ByteArray, reqMax: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var inSampleSize = 1
        while (opts.outWidth / inSampleSize > reqMax * 2 || opts.outHeight / inSampleSize > reqMax * 2) {
            inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { this.inSampleSize = inSampleSize },
        )
    }

    private fun createFallbackVybeBitmap(): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                size.toFloat(),
                size.toFloat(),
                0xFF141414.toInt(),
                0xFF000000.toInt(),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x44FFDB4D
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val cx = size / 2f
        val cy = size / 2f
        canvas.drawCircle(cx, cy, size * 0.30f, ringPaint)

        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFDB4D.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 11f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val w = size * 0.28f
        val h = size * 0.18f
        val path = Path().apply {
            moveTo(cx - w * 0.72f, cy - h * 0.35f)
            lineTo(cx - w * 0.22f, cy + h * 0.55f)
            lineTo(cx + w * 0.06f, cy - h * 0.52f)
            lineTo(cx + w * 0.34f, cy + h * 0.38f)
            lineTo(cx + w * 0.72f, cy - h * 0.35f)
        }
        canvas.drawPath(path, wavePaint)
        return bmp
    }
}
