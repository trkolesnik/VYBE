package com.example.data.online

import com.example.domain.model.Track
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class StreamVerificationResult(
    val isAvailableFullTrack: Boolean,
    val resolvedUrl: String? = null,
    val contentLengthBytes: Long = -1L,
    val contentType: String? = null,
    val reason: String? = null,
)

interface StreamVerificationService {
    suspend fun verifyFullAudioStream(track: Track): StreamVerificationResult
}

/**
 * Verifies real HTTP reachability, MIME content-type, payload integrity, and byte length
 * before displaying a track as a playable full version. Never trusts declared metadata alone.
 */
class OkHttpStreamVerifier(
    private val client: OkHttpClient = defaultVerifierClient,
) : StreamVerificationService {

    companion object {
        private const val CACHE_TTL_MS = 10 * 60_000L
        const val MIN_FULL_AUDIO_BYTES = 450_000L
        private const val MIN_LONG_TRACK_BYTES = 600_000L

        private val defaultVerifierClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(4500, TimeUnit.MILLISECONDS)
                .readTimeout(4500, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }

    private data class CachedResult(
        val timestampMs: Long,
        val result: StreamVerificationResult,
    )

    private val cache = ConcurrentHashMap<String, CachedResult>()

    override suspend fun verifyFullAudioStream(track: Track): StreamVerificationResult {
        val filterReason = StrictFullTrackFilter.rejectionReason(track)
        if (filterReason != null) {
            OnlineDiagnosticsLogger.log(
                providerName = track.sourceName.ifBlank { track.sourceId },
                message = "Исключён кандидат «${track.title}»",
                excludedPreviewReason = filterReason,
            )
            return StreamVerificationResult(false, reason = filterReason)
        }
        val url = track.streamUrl?.trim().orEmpty().ifBlank { track.contentUri.trim() }
        if (track.isLive) {
            return StreamVerificationResult(
                isAvailableFullTrack = true,
                resolvedUrl = url,
                contentType = "audio/mpeg",
            )
        }
        val now = System.currentTimeMillis()
        cache[url]?.let { cached ->
            if (now - cached.timestampMs < CACHE_TTL_MS) {
                return cached.result
            }
        }

        val result = verifyUncached(url, track.durationMs)
        if (!result.isAvailableFullTrack) {
            OnlineDiagnosticsLogger.log(
                providerName = track.sourceName.ifBlank { track.sourceId },
                message = "Поток трека «${track.title}» не прошёл проверку",
                fullUnavailableReason = result.reason ?: "Поток недоступен",
            )
        }
        cache[url] = CachedResult(now, result)
        return result
    }

    private fun verifyUncached(url: String, declaredDurationMs: Long): StreamVerificationResult {
        val isHitmos = url.contains("hitmos.fm", ignoreCase = true)
        val isLmusic = url.contains("lmusic.kz", ignoreCase = true) || url.contains("rs-cont.ru", ignoreCase = true)
        val userAgent = if (isHitmos || isLmusic) VybeNetworkClient.BROWSER_USER_AGENT else VybeNetworkClient.USER_AGENT
        val referer = when {
            isLmusic -> "https://lmusic.kz/"
            isHitmos -> "https://hitmos.fm/"
            else -> null
        }

        // Step 1: Try HEAD first
        val headReq = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", userAgent)
            .apply { if (referer != null) header("Referer", referer) }
            .build()

        var needsRangeProbe = false
        var headLength = -1L
        var headType: String? = null
        var headResolvedUrl = url

        runCatching {
            client.newCall(headReq).execute().use { resp ->
                headResolvedUrl = resp.request.url.toString()
                if (StrictFullTrackFilter.isPreviewOrBlockedUrl(headResolvedUrl)) {
                    return StreamVerificationResult(false, reason = "Redirected to preview/blocked URL")
                }
                if (resp.code == 405 || resp.code == 501 || resp.code == 403) {
                    needsRangeProbe = true
                } else if (!resp.isSuccessful) {
                    return StreamVerificationResult(false, reason = "HTTP ${resp.code}")
                } else {
                    headType = resp.header("Content-Type")?.lowercase()
                    headLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    if (isNonAudioMime(headType)) {
                        return StreamVerificationResult(false, reason = "Invalid Content-Type: $headType")
                    }
                    if (headLength <= 0L) {
                        needsRangeProbe = true
                    }
                }
            }
        }.onFailure {
            needsRangeProbe = true
        }

        if (!needsRangeProbe) {
            return validateMeasuredStream(
                resolvedUrl = headResolvedUrl,
                totalBytes = headLength,
                contentType = headType,
                declaredDurationMs = declaredDurationMs,
                prefixBytes = null,
            )
        }

        // Step 2: Range probe GET bytes=0-65535 (verifies content bytes & Content-Range total without downloading full file)
        val rangeReq = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-65535")
            .apply { if (referer != null) header("Referer", referer) }
            .build()

        return runCatching {
            client.newCall(rangeReq).execute().use { resp ->
                val resolvedUrl = resp.request.url.toString()
                if (StrictFullTrackFilter.isPreviewOrBlockedUrl(resolvedUrl)) {
                    return@use StreamVerificationResult(false, reason = "Redirected to preview/blocked URL")
                }
                if (!resp.isSuccessful && resp.code != 206) {
                    return@use StreamVerificationResult(false, reason = "Range HTTP ${resp.code}")
                }
                val contentType = resp.header("Content-Type")?.lowercase()
                if (isNonAudioMime(contentType)) {
                    return@use StreamVerificationResult(false, reason = "Non-audio Content-Type: $contentType")
                }

                val rangeTotal = parseContentRangeTotal(resp.header("Content-Range"))
                val headerLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val totalBytes = when {
                    rangeTotal > 0L -> rangeTotal
                    resp.code == 200 && headerLength > 0L -> headerLength
                    else -> -1L
                }

                val prefix = ByteArray(512)
                val readCount = resp.body?.byteStream()?.use { stream ->
                    var offset = 0
                    while (offset < prefix.size) {
                        val n = stream.read(prefix, offset, prefix.size - offset)
                        if (n <= 0) break
                        offset += n
                    }
                    offset
                } ?: 0

                if (readCount <= 0) {
                    return@use StreamVerificationResult(false, reason = "Empty audio stream")
                }

                validateMeasuredStream(
                    resolvedUrl = resolvedUrl,
                    totalBytes = totalBytes,
                    contentType = contentType,
                    declaredDurationMs = declaredDurationMs,
                    prefixBytes = prefix.copyOf(readCount),
                )
            }
        }.getOrElse { err ->
            StreamVerificationResult(false, reason = err.message ?: "Network probe failed")
        }
    }

    internal fun validateMeasuredStream(
        resolvedUrl: String,
        totalBytes: Long,
        contentType: String?,
        declaredDurationMs: Long,
        prefixBytes: ByteArray?,
    ): StreamVerificationResult {
        if (StrictFullTrackFilter.isPreviewOrBlockedUrl(resolvedUrl)) {
            return StreamVerificationResult(false, reason = "Preview URL blocked")
        }
        if (isNonAudioMime(contentType)) {
            return StreamVerificationResult(false, reason = "Non-audio MIME: $contentType")
        }
        if (prefixBytes != null && looksLikeHtmlOrJson(prefixBytes)) {
            return StreamVerificationResult(false, reason = "Payload is HTML/JSON instead of audio")
        }
        if (totalBytes > 0L) {
            if (totalBytes < MIN_FULL_AUDIO_BYTES) {
                return StreamVerificationResult(
                    false,
                    contentLengthBytes = totalBytes,
                    reason = "Stream too small ($totalBytes bytes) — possible preview/fragment",
                )
            }
            if (declaredDurationMs >= 120_000L && totalBytes < MIN_LONG_TRACK_BYTES) {
                return StreamVerificationResult(
                    false,
                    contentLengthBytes = totalBytes,
                    reason = "Size ($totalBytes bytes) inconsistent with full track duration",
                )
            }
        } else {
            // Chunked stream without Content-Length: require explicit audio MIME and full declared duration
            val explicitAudioMime = contentType != null && (
                contentType.contains("audio/") ||
                    contentType.contains("application/ogg") ||
                    contentType.contains("octet-stream")
                )
            if (!explicitAudioMime || declaredDurationMs < StrictFullTrackFilter.MIN_FULL_DURATION_MS) {
                return StreamVerificationResult(
                    false,
                    reason = "Unknown length and insufficient audio/duration proof",
                )
            }
        }

        return StreamVerificationResult(
            isAvailableFullTrack = true,
            resolvedUrl = resolvedUrl,
            contentLengthBytes = totalBytes,
            contentType = contentType,
        )
    }

    private fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slash = header.substringAfter('/', "").trim()
        return slash.toLongOrNull() ?: -1L
    }

    private fun isNonAudioMime(mime: String?): Boolean {
        if (mime.isNullOrBlank()) return false
        return mime.contains("text/html") ||
            mime.contains("text/plain") ||
            mime.contains("application/json") ||
            mime.contains("application/xml") ||
            mime.contains("image/")
    }

    private fun looksLikeHtmlOrJson(bytes: ByteArray): Boolean {
        val head = bytes.decodeToString(0, minOf(bytes.size, 64)).trimStart().lowercase()
        return head.startsWith("<!doctype") ||
            head.startsWith("<html") ||
            head.startsWith("<head") ||
            head.startsWith("{")
    }
}
