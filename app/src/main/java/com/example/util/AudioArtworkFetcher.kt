package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.DataSource
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.memory.MemoryCache
import coil.request.Options
import coil.size.pxOrElse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.io.File

data class TrackArtworkRequest(
    val trackUri: String,
    val albumArtUri: String?,
    val trackId: Long,
    val customArtPath: String? = null,
    val filePath: String? = null,
    val onlineArtUrl: String? = null,
    val title: String = "",
    val artist: String = "",
)

class TrackArtworkKeyer : Keyer<TrackArtworkRequest> {
    override fun key(data: TrackArtworkRequest, options: Options): String {
        val w = options.size.width.pxOrElse { 512 }
        val h = options.size.height.pxOrElse { 512 }
        val bucket = maxOf(w, h).coerceAtLeast(128).let {
            when {
                it <= 256 -> 256
                it <= 512 -> 512
                else -> 1024
            }
        }
        val customHash = data.customArtPath?.hashCode() ?: 0
        val onlineHash = data.onlineArtUrl?.hashCode() ?: 0
        return "vybe_art_${data.trackId}_${data.trackUri.hashCode()}_${customHash}_${onlineHash}_$bucket"
    }
}

class AudioArtworkFetcher(
    private val context: Context,
    private val data: TrackArtworkRequest,
    private val options: Options,
    private val onlineArtLookup: (suspend (title: String, artist: String) -> String?)? = null,
) : Fetcher {

    companion object {
        private val FOLDER_COVER_NAMES = listOf(
            "cover.jpg",
            "cover.jpeg",
            "cover.png",
            "folder.jpg",
            "folder.jpeg",
            "folder.png",
            "album.jpg",
            "album.png",
            "front.jpg",
            "front.png",
        )
    }

    override suspend fun fetch(): FetchResult? {
        val isLowRam = DeviceProfile.isLowRam(context)
        val hardCap = if (isLowRam) 384 else 768
        val targetWidth = options.size.width.pxOrElse { 384 }.coerceIn(96, hardCap)
        val targetHeight = options.size.height.pxOrElse { 384 }.coerceIn(96, hardCap)
        val maxDim = maxOf(targetWidth, targetHeight)

        // Priority 1: User-selected custom artwork override or locally persisted download cover
        val localCoverCandidate = data.customArtPath
            ?: data.onlineArtUrl?.takeIf { it.startsWith("/") || it.startsWith("file://") }?.removePrefix("file://")
        loadCustomFileBitmap(localCoverCandidate, maxDim)?.let { customBitmap ->
            return DrawableResult(
                drawable = customBitmap.toDrawable(context.resources),
                isSampled = true,
                dataSource = DataSource.DISK,
            )
        }

        val isRemoteTrack = data.trackUri.startsWith("http://", ignoreCase = true) ||
            data.trackUri.startsWith("https://", ignoreCase = true)

        if (!isRemoteTrack && data.trackUri.isNotBlank()) {
            // For compact list/grid thumbnails (<= 256px), prefer OS-cached MediaStore thumbnails first
            // to avoid opening up to 3 sequential MediaMetadataRetriever descriptors per visible row.
            if (maxDim <= 256) {
                extractSystemMetadataArtwork(maxDim)?.let { systemBitmap ->
                    return DrawableResult(
                        drawable = systemBitmap.toDrawable(context.resources),
                        isSampled = true,
                        dataSource = DataSource.DISK,
                    )
                }
                extractEmbeddedArtwork(maxDim)?.let { embeddedBitmap ->
                    return DrawableResult(
                        drawable = embeddedBitmap.toDrawable(context.resources),
                        isSampled = true,
                        dataSource = DataSource.DISK,
                    )
                }
            } else {
                // Full player / large hero covers: prefer high-resolution embedded art first
                extractEmbeddedArtwork(maxDim)?.let { embeddedBitmap ->
                    return DrawableResult(
                        drawable = embeddedBitmap.toDrawable(context.resources),
                        isSampled = true,
                        dataSource = DataSource.DISK,
                    )
                }
                extractSystemMetadataArtwork(maxDim)?.let { systemBitmap ->
                    return DrawableResult(
                        drawable = systemBitmap.toDrawable(context.resources),
                        isSampled = true,
                        dataSource = DataSource.DISK,
                    )
                }
            }

            // Priority 4: Folder cover file next to the audio file (cover.jpg, folder.jpg, etc.)
            extractFolderCover(maxDim)?.let { folderBitmap ->
                return DrawableResult(
                    drawable = folderBitmap.toDrawable(context.resources),
                    isSampled = true,
                    dataSource = DataSource.DISK,
                )
            }
        }

        // Priority 5: Direct online artwork URL (or albumArtUri if http/https) or online catalog lookup
        val remoteUrl = data.onlineArtUrl?.takeIf { it.startsWith("http") }
            ?: data.albumArtUri?.takeIf { it.startsWith("http") }
            ?: onlineArtLookup?.invoke(data.title, data.artist)

        if (!remoteUrl.isNullOrBlank()) {
            val remoteBytes = com.example.data.online.VybeNetworkClient.getBytes(
                url = remoteUrl,
                referer = if (remoteUrl.contains("hitmos.fm", ignoreCase = true)) "https://hitmos.fm/" else null,
            )
            if (remoteBytes != null) {
                decodeSampledBitmap(remoteBytes, maxDim)?.let { remoteBitmap ->
                    return DrawableResult(
                        drawable = remoteBitmap.toDrawable(context.resources),
                        isSampled = true,
                        dataSource = DataSource.NETWORK,
                    )
                }
            }
        }

        // Priority 6: Return null so UI shows custom VYBE geometric placeholder without flicker
        return null
    }

    private fun loadCustomFileBitmap(path: String?, maxDimension: Int): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return decodeSampledFile(file, maxDimension)
    }

    private fun extractEmbeddedArtwork(maxDimension: Int): Bitmap? {
        val uri = Uri.parse(data.trackUri)

        // Attempt A: ContentResolver URI
        tryMediaMetadataRetriever(maxDimension) { retriever ->
            retriever.setDataSource(context, uri)
        }?.let { return it }

        // Attempt B: ParcelFileDescriptor (more reliable on Android 14/15 for FLAC/OPUS/M4A)
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                tryMediaMetadataRetriever(maxDimension) { retriever ->
                    retriever.setDataSource(pfd.fileDescriptor)
                }
            }
        }.getOrNull()?.let { return it }

        // Attempt C: Direct file path if readable
        val path = data.filePath
        if (!path.isNullOrBlank() && !path.startsWith("content://") && File(path).canRead()) {
            tryMediaMetadataRetriever(maxDimension) { retriever ->
                retriever.setDataSource(path)
            }?.let { return it }
        }

        return null
    }

    private inline fun tryMediaMetadataRetriever(
        maxDimension: Int,
        crossinline configure: (MediaMetadataRetriever) -> Unit,
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            configure(retriever)
            val bytes = retriever.embeddedPicture ?: return null
            decodeSampledBitmap(bytes, maxDimension)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractSystemMetadataArtwork(maxDimension: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val uri = Uri.parse(data.trackUri)
                val thumb = context.contentResolver.loadThumbnail(uri, Size(maxDimension, maxDimension), null)
                if (thumb != null) return thumb
            } catch (_: Exception) {
            }
        }

        val artUriString = data.albumArtUri ?: return null
        return try {
            val artUri = Uri.parse(artUriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(artUri)?.use { s ->
                BitmapFactory.decodeStream(s, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            context.contentResolver.openInputStream(artUri)?.use { s ->
                BitmapFactory.decodeStream(s, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractFolderCover(maxDimension: Int): Bitmap? {
        val path = data.filePath ?: return null
        if (path.isBlank() || path.startsWith("content://")) return null
        return runCatching {
            val parent = File(path).parentFile ?: return@runCatching null
            if (!parent.exists() || !parent.isDirectory) return@runCatching null
            val match = parent.listFiles()?.firstOrNull { file ->
                file.isFile && file.canRead() && file.name.lowercase() in FOLDER_COVER_NAMES
            } ?: return@runCatching null
            decodeSampledFile(match, maxDimension)
        }.getOrNull()
    }

    private fun decodeSampledFile(file: File, reqMaxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqMaxDim)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
        }.getOrNull()
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqMaxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val rawWidth = bounds.outWidth
        val rawHeight = bounds.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) return null

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = calculateInSampleSize(rawWidth, rawHeight, reqMaxDim)
            this.inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }

    private fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, reqMaxDim: Int): Int {
        var inSampleSize = 1
        while (rawWidth / inSampleSize > reqMaxDim * 2 || rawHeight / inSampleSize > reqMaxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    class Factory(
        private val context: Context,
        private val onlineArtLookup: (suspend (title: String, artist: String) -> String?)? = null,
    ) : Fetcher.Factory<TrackArtworkRequest> {
        override fun create(
            data: TrackArtworkRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher {
            return AudioArtworkFetcher(
                context = context.applicationContext,
                data = data,
                options = options,
                onlineArtLookup = onlineArtLookup,
            )
        }
    }
}

object VybeImageLoaderFactory {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun create(
        context: Context,
        onlineArtLookup: (suspend (title: String, artist: String) -> String?)? = null,
    ): ImageLoader {
        val appContext = context.applicationContext
        val isLowRam = DeviceProfile.isLowRam(appContext)
        val cacheDir = File(appContext.cacheDir, "vybe_artwork_cache")
        val fetcherLimit = if (isLowRam) 2 else 4
        val decoderLimit = if (isLowRam) 1 else 2

        return ImageLoader.Builder(appContext)
            .components {
                add(TrackArtworkKeyer())
                add(AudioArtworkFetcher.Factory(appContext, onlineArtLookup))
            }
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(if (isLowRam) 0.10 else 0.16)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir)
                    .maxSizeBytes(if (isLowRam) 32L * 1024L * 1024L else 64L * 1024L * 1024L)
                    .build()
            }
            .bitmapConfig(if (isLowRam) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888)
            .allowRgb565(true)
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(fetcherLimit))
            .decoderDispatcher(Dispatchers.IO.limitedParallelism(decoderLimit))
            .crossfade(if (isLowRam) 160 else 220)
            .build()
    }

    fun getArtworkCacheSizeBytes(context: Context): Long {
        val dir = File(context.applicationContext.cacheDir, "vybe_artwork_cache")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
