package com.example.util

import com.example.domain.model.LyricLine
import java.util.Locale

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val metadataOffsetMs: Long = 0L,
)

object LrcParser {

    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_TAG_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val METADATA_TAG_REGEX = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun parse(raw: String): ParsedLyrics {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        if (normalized.isBlank()) {
            return ParsedLyrics(lines = emptyList(), isSynced = false)
        }

        var metadataOffset = 0L
        val timedEntries = mutableListOf<Pair<Int, LyricLine>>()
        val plainLines = mutableListOf<LyricLine>()

        val rawLines = normalized.split('\n')
        rawLines.forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                plainLines.add(LyricLine(timestampMs = -1L, text = ""))
                return@forEachIndexed
            }

            OFFSET_TAG_REGEX.find(trimmed)?.let { match ->
                metadataOffset = match.groupValues[1].toLongOrNull() ?: metadataOffset
                return@forEachIndexed
            }

            val matches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val lyricText = TIME_TAG_REGEX.replace(trimmed, "").trim()
                for (match in matches) {
                    val mins = match.groupValues[1].toLongOrNull() ?: 0L
                    val secs = match.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = match.groupValues[3]
                    val millis = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> (fracStr.take(3).toLongOrNull() ?: 0L)
                    }
                    val totalMs = mins * 60_000L + secs * 1_000L + millis
                    timedEntries.add(index to LyricLine(timestampMs = totalMs, text = lyricText))
                }
            } else if (!METADATA_TAG_REGEX.matches(trimmed)) {
                plainLines.add(LyricLine(timestampMs = -1L, text = trimmed))
            }
        }

        if (timedEntries.isNotEmpty()) {
            val sortedTimed = timedEntries
                .sortedWith(compareBy<Pair<Int, LyricLine>> { it.second.timestampMs }.thenBy { it.first })
                .map { it.second }
                // Collapse trailing empty synced markers if another line exists, keep instrumental breaks
                .dropLastWhile { it.text.isBlank() }
            return ParsedLyrics(
                lines = sortedTimed,
                isSynced = true,
                metadataOffsetMs = metadataOffset,
            )
        }

        val cleanedPlain = plainLines
            .dropWhile { it.text.isBlank() }
            .dropLastWhile { it.text.isBlank() }
        return ParsedLyrics(
            lines = cleanedPlain,
            isSynced = false,
            metadataOffsetMs = 0L,
        )
    }

    fun formatTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSec = safe / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        val centis = (safe % 1000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", mins, secs, centis)
    }

    fun formatLrc(lines: List<LyricLine>, offsetMs: Long = 0L): String {
        return buildString {
            if (offsetMs != 0L) {
                appendLine("[offset:$offsetMs]")
            }
            lines.forEach { line ->
                if (line.timestampMs >= 0L) {
                    appendLine("${formatTimestamp(line.timestampMs)} ${line.text}".trimEnd())
                } else if (line.text.isNotBlank()) {
                    appendLine(line.text)
                }
            }
        }.trimEnd()
    }

    /**
     * Returns the range of line indices matching the active timestamp.
     * Supports multiple lines sharing the exact same timestamp (e.g. translations/duets).
     */
    fun findActiveIndices(
        lines: List<LyricLine>,
        positionMs: Long,
        offsetMs: Long = 0L,
    ): IntRange {
        if (lines.isEmpty()) return IntRange.EMPTY
        val effectivePos = positionMs + offsetMs
        var activeIdx = -1
        for (i in lines.indices) {
            val ts = lines[i].timestampMs
            if (ts < 0L) continue
            if (ts <= effectivePos) {
                activeIdx = i
            } else {
                break
            }
        }
        if (activeIdx < 0) return IntRange.EMPTY
        val activeTs = lines[activeIdx].timestampMs
        var start = activeIdx
        while (start > 0 && lines[start - 1].timestampMs == activeTs) {
            start--
        }
        var end = activeIdx
        while (end < lines.lastIndex && lines[end + 1].timestampMs == activeTs) {
            end++
        }
        return start..end
    }
}
