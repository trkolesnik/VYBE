package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.data.db.CustomArtworkDao
import com.example.data.db.CustomArtworkEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class CustomArtworkManager(
    private val context: Context,
    private val customArtworkDao: CustomArtworkDao,
) {
    companion object {
        const val TYPE_TRACK = "TRACK"
        const val TYPE_ALBUM = "ALBUM"
        const val TYPE_PLAYLIST = "PLAYLIST"

        fun targetKey(type: String, id: Long): String = "${type.lowercase()}_$id"
    }

    private val coversDir: File
        get() = File(context.filesDir, "custom_covers").apply {
            if (!exists()) mkdirs()
        }

    fun observeAllCustomArtwork(): Flow<List<CustomArtworkEntity>> = customArtworkDao.observeAll()

    suspend fun getCustomArtworkPath(type: String, id: Long): String? {
        val path = customArtworkDao.getByKey(targetKey(type, id))?.imagePath ?: return null
        return path.takeIf { File(it).exists() }
    }

    suspend fun saveCustomCoverBytes(
        type: String,
        targetId: Long,
        rawBytes: ByteArray,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeDownsampledFromBytes(rawBytes, maxDim = 1024)
                ?: error("Не удалось декодировать обложку")
            persistBitmapAsCover(type, targetId, bitmap)
        }
    }

    suspend fun saveCustomCover(
        type: String,
        targetId: Long,
        sourceUri: Uri,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeDownsampledFromUri(sourceUri, maxDim = 1024)
                ?: error("Не удалось декодировать изображение")
            persistBitmapAsCover(type, targetId, bitmap)
        }
    }

    private suspend fun persistBitmapAsCover(
        type: String,
        targetId: Long,
        bitmap: Bitmap,
    ): String {
        val key = targetKey(type, targetId)
        val existing = customArtworkDao.getByKey(key)
        if (existing != null) {
            runCatching { File(existing.imagePath).delete() }
        }

        val destFile = File(coversDir, "${key}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(destFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bitmap.recycle()

        customArtworkDao.upsert(
            CustomArtworkEntity(
                targetKey = key,
                targetType = type,
                targetId = targetId,
                imagePath = destFile.absolutePath,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        return destFile.absolutePath
    }

    suspend fun removeCustomCover(type: String, targetId: Long) = withContext(Dispatchers.IO) {
        val key = targetKey(type, targetId)
        val existing = customArtworkDao.getByKey(key)
        if (existing != null) {
            runCatching { File(existing.imagePath).delete() }
            customArtworkDao.deleteByKey(key)
        }
    }

    private fun decodeDownsampledFromUri(uri: Uri, maxDim: Int): Bitmap? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        return decodeDownsampledFromBytes(bytes, maxDim)
    }

    private fun decodeDownsampledFromBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outWidth / inSampleSize > maxDim * 2 || bounds.outHeight / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
