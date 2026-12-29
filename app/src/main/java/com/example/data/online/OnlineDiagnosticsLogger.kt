package com.example.data.online

import androidx.compose.runtime.Immutable
import com.example.domain.model.OnlineErrorType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
data class DiagnosticLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val providerName: String,
    val query: String? = null,
    val requestUrl: String? = null,
    val httpStatus: Int? = null,
    val durationMs: Long? = null,
    val resultCount: Int? = null,
    val foundTracksCount: Int? = null,
    val foundArtistsCount: Int? = null,
    val foundAlbumsCount: Int? = null,
    val availableFullStreamsCount: Int? = null,
    val entityTypesSummary: String? = null,
    val excludedPreviewReason: String? = null,
    val fullUnavailableReason: String? = null,
    val playbackError: String? = null,
    val errorReason: String? = null,
    val errorType: OnlineErrorType? = null,
    val message: String,
)

/**
 * Thread-safe diagnostic logger for online music providers, preview exclusions,
 * stream verification, and ExoPlayer playback events. Never records secrets, tokens, or PII.
 */
object OnlineDiagnosticsLogger {

    private const val MAX_ENTRIES = 250
    private val lock = Any()
    private val buffer = ArrayDeque<DiagnosticLogEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticLogEntry>> = _entries.asStateFlow()

    fun log(
        providerName: String,
        message: String,
        query: String? = null,
        requestUrl: String? = null,
        httpStatus: Int? = null,
        durationMs: Long? = null,
        resultCount: Int? = null,
        foundTracksCount: Int? = null,
        foundArtistsCount: Int? = null,
        foundAlbumsCount: Int? = null,
        availableFullStreamsCount: Int? = null,
        entityTypesSummary: String? = null,
        excludedPreviewReason: String? = null,
        fullUnavailableReason: String? = null,
        playbackError: String? = null,
        errorReason: String? = null,
        errorType: OnlineErrorType? = null,
    ) {
        val sanitizedMessage = sanitizeSensitiveTokens(message)
        val sanitizedUrl = requestUrl?.let(::sanitizeSensitiveTokens)?.take(240)
        val resolvedTracksCount = foundTracksCount ?: resultCount
        val resolvedErrorReason = (errorReason ?: playbackError ?: fullUnavailableReason ?: excludedPreviewReason)
            ?.let(::sanitizeSensitiveTokens)
        val entry = DiagnosticLogEntry(
            timestampMs = System.currentTimeMillis(),
            providerName = providerName,
            query = query?.take(120),
            requestUrl = sanitizedUrl,
            httpStatus = httpStatus,
            durationMs = durationMs,
            resultCount = resolvedTracksCount,
            foundTracksCount = resolvedTracksCount,
            foundArtistsCount = foundArtistsCount,
            foundAlbumsCount = foundAlbumsCount,
            availableFullStreamsCount = availableFullStreamsCount,
            entityTypesSummary = entityTypesSummary,
            excludedPreviewReason = excludedPreviewReason?.let(::sanitizeSensitiveTokens),
            fullUnavailableReason = fullUnavailableReason?.let(::sanitizeSensitiveTokens),
            playbackError = playbackError?.let(::sanitizeSensitiveTokens),
            errorReason = resolvedErrorReason,
            errorType = errorType,
            message = sanitizedMessage,
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun formatReport(): String {
        val snapshot = _entries.value
        val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("=== VYBE 6.0 Online Search & Playback Diagnostics ===")
        sb.appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        sb.appendLine("Entries: ${snapshot.size}")
        sb.appendLine()
        for (item in snapshot) {
            val time = fmt.format(Date(item.timestampMs))
            sb.append("[$time] [${item.providerName}]")
            if (item.httpStatus != null) sb.append(" HTTP=${item.httpStatus}")
            if (item.durationMs != null) sb.append(" time=${item.durationMs}ms")
            if (!item.query.isNullOrBlank()) sb.append(" query=\"${item.query}\"")
            if (item.foundTracksCount != null) sb.append(" tracks=${item.foundTracksCount}")
            if (item.foundArtistsCount != null) sb.append(" artists=${item.foundArtistsCount}")
            if (item.foundAlbumsCount != null) sb.append(" albums=${item.foundAlbumsCount}")
            if (item.availableFullStreamsCount != null) sb.append(" fullStreams=${item.availableFullStreamsCount}")
            if (!item.entityTypesSummary.isNullOrBlank()) sb.append(" types={${item.entityTypesSummary}}")
            if (item.errorType != null) sb.append(" errorType=${item.errorType.name}")
            sb.appendLine()
            if (!item.requestUrl.isNullOrBlank()) {
                sb.appendLine("  url: ${item.requestUrl}")
            }
            sb.appendLine("  msg: ${item.message}")
            if (!item.errorReason.isNullOrBlank()) {
                sb.appendLine("  errorReason: ${item.errorReason}")
            }
            if (!item.excludedPreviewReason.isNullOrBlank()) {
                sb.appendLine("  excludedPreview: ${item.excludedPreviewReason}")
            }
            if (!item.fullUnavailableReason.isNullOrBlank()) {
                sb.appendLine("  fullUnavailable: ${item.fullUnavailableReason}")
            }
            if (!item.playbackError.isNullOrBlank()) {
                sb.appendLine("  playbackError: ${item.playbackError}")
            }
        }
        return sb.toString()
    }

    internal fun sanitizeSensitiveTokens(input: String): String {
        return input
            .replace(
                Regex(
                    """([?&](?:client_id|client_secret|api_key|oauth_token|access_token|refresh_token|token|secret|signature|X-Amz-Signature|X-Amz-Credential)=)[^&\s]+""",
                    RegexOption.IGNORE_CASE,
                ),
                "$1***",
            )
            .replace(
                Regex("""((?:Bearer|Basic|OAuth)\s+)[A-Za-z0-9\-._~+/=]+""", RegexOption.IGNORE_CASE),
                "$1***",
            )
            .replace(
                Regex("""((?:client_secret|access_token|refresh_token|secret)\s*[:=]\s*["']?)[^\s"',}]+""", RegexOption.IGNORE_CASE),
                "$1***",
            )
    }
}
