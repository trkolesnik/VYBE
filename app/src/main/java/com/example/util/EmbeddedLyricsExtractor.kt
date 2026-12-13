package com.example.util

import android.content.Context
import android.net.Uri
import com.example.domain.model.LyricsSource
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class DiscoveredLyrics(
    val rawContent: String,
    val source: LyricsSource,
)

object EmbeddedLyricsExtractor {

    private const val MAX_TAG_READ_BYTES = 1024 * 1024 // 1 MB guard

    fun discoverLyrics(context: Context, contentUri: String, filePath: String): DiscoveredLyrics? {
        // Priority 1: Embedded tags inside audio file (ID3v2 USLT/SYLT or FLAC Vorbis LYRICS)
        readEmbeddedLyrics(context, contentUri)?.let { raw ->
            return DiscoveredLyrics(rawContent = raw, source = LyricsSource.EMBEDDED)
        }

        // Priority 2: Local sidecar .lrc file next to audio file
        readSidecarLyrics(filePath)?.let { discovered ->
            return discovered
        }

        return null
    }

    fun readSidecarLyrics(filePath: String): DiscoveredLyrics? {
        if (filePath.isBlank() || filePath.startsWith("content://")) return null
        return runCatching {
            val audioFile = File(filePath)
            val parent = audioFile.parentFile ?: return@runCatching null
            if (!parent.exists() || !parent.isDirectory) return@runCatching null
            val baseName = audioFile.nameWithoutExtension
            val lrcFile = File(parent, "$baseName.lrc")
            if (lrcFile.exists() && lrcFile.isFile && lrcFile.canRead()) {
                val text = decodeBytesSmart(lrcFile.readBytes())
                if (text.isNotBlank()) {
                    return@runCatching DiscoveredLyrics(text, LyricsSource.LOCAL_LRC)
                }
            }
            val txtFile = File(parent, "$baseName.txt")
            if (txtFile.exists() && txtFile.isFile && txtFile.canRead()) {
                val text = decodeBytesSmart(txtFile.readBytes())
                if (text.isNotBlank()) {
                    return@runCatching DiscoveredLyrics(text, LyricsSource.IMPORTED_TXT)
                }
            }
            null
        }.getOrNull()
    }

    fun readEmbeddedLyrics(context: Context, contentUri: String): String? {
        return runCatching {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                readEmbeddedFromStream(stream)
            }
        }.getOrNull()
    }

    internal fun readEmbeddedFromStream(rawStream: InputStream): String? {
        val stream = BufferedInputStream(rawStream, 16 * 1024)
        stream.mark(16)
        val header = ByteArray(10)
        val read = readFully(stream, header, 10)
        if (read < 4) return null

        // Check ID3v2 ("ID3")
        if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
            if (read < 10) return null
            val versionMajor = header[3].toInt() and 0xFF
            val flags = header[5].toInt() and 0xFF
            val tagSize = decodeSynchsafeInt(header, 6)
            if (tagSize <= 0 || tagSize > MAX_TAG_READ_BYTES * 4) return null
            val tagBytes = ByteArray(tagSize.coerceAtMost(MAX_TAG_READ_BYTES))
            val got = readFully(stream, tagBytes, tagBytes.size)
            return parseId3v2Lyrics(versionMajor, flags, tagBytes, got)
        }

        // Check FLAC ("fLaC")
        if (
            header[0] == 'f'.code.toByte() &&
            header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() &&
            header[3] == 'C'.code.toByte()
        ) {
            stream.reset()
            stream.skip(4)
            return parseFlacVorbisLyrics(stream)
        }

        return null
    }

    private fun parseId3v2Lyrics(
        versionMajor: Int,
        tagFlags: Int,
        data: ByteArray,
        length: Int,
    ): String? {
        var pos = 0
        val hasExtendedHeader = (tagFlags and 0x40) != 0
        if (hasExtendedHeader && length >= 4) {
            val extSize = if (versionMajor == 4) decodeSynchsafeInt(data, 0) else decodeBigEndianInt(data, 0)
            pos += if (versionMajor == 4) extSize.coerceAtLeast(4) else (extSize + 4).coerceAtLeast(4)
        }

        var unsyncedCandidate: String? = null

        while (pos + 10 <= length) {
            if (data[pos] == 0.toByte()) break
            if (versionMajor == 2) {
                if (pos + 6 > length) break
                val frameId = String(data, pos, 3, Charsets.ISO_8859_1)
                val frameSize = ((data[pos + 3].toInt() and 0xFF) shl 16) or
                    ((data[pos + 4].toInt() and 0xFF) shl 8) or
                    (data[pos + 5].toInt() and 0xFF)
                pos += 6
                if (frameSize <= 0 || pos + frameSize > length) break
                if (frameId == "ULT") {
                    parseUsltPayload(data, pos, frameSize)?.let { unsyncedCandidate = it }
                }
                pos += frameSize
            } else {
                val frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                val frameSize = if (versionMajor == 4) {
                    decodeSynchsafeInt(data, pos + 4)
                } else {
                    decodeBigEndianInt(data, pos + 4)
                }
                pos += 10
                if (frameSize <= 0 || pos + frameSize > length) break

                when (frameId) {
                    "SYLT" -> {
                        val synced = parseSyltPayload(data, pos, frameSize)
                        if (!synced.isNullOrBlank()) return synced
                    }
                    "USLT" -> {
                        val unsynced = parseUsltPayload(data, pos, frameSize)
                        if (!unsynced.isNullOrBlank()) unsyncedCandidate = unsynced
                    }
                }
                pos += frameSize
            }
        }
        return unsyncedCandidate
    }

    private fun parseUsltPayload(data: ByteArray, offset: Int, size: Int): String? {
        if (size < 5) return null
        val encoding = data[offset].toInt() and 0xFF
        // Bytes offset+1..offset+3 are language
        val contentStart = offset + 4
        val contentEnd = offset + size
        val descriptorEnd = findNullTerminator(data, contentStart, contentEnd, encoding)
        val lyricsStart = if (descriptorEnd < contentEnd) {
            descriptorEnd + if (encoding == 1 || encoding == 2) 2 else 1
        } else {
            contentStart
        }
        if (lyricsStart >= contentEnd) return null
        return decodeId3String(data, lyricsStart, contentEnd - lyricsStart, encoding)
            .trim('\u0000', ' ', '\r', '\n')
            .takeIf { it.isNotBlank() }
    }

    private fun parseSyltPayload(data: ByteArray, offset: Int, size: Int): String? {
        if (size < 7) return null
        val encoding = data[offset].toInt() and 0xFF
        val timestampFormat = data[offset + 4].toInt() and 0xFF // 2 = milliseconds
        if (timestampFormat != 2) return null

        var pos = offset + 6
        val end = offset + size
        val descEnd = findNullTerminator(data, pos, end, encoding)
        pos = if (descEnd < end) descEnd + if (encoding == 1 || encoding == 2) 2 else 1 else return null

        val termLen = if (encoding == 1 || encoding == 2) 2 else 1
        val sb = StringBuilder()
        while (pos < end) {
            val textEnd = findNullTerminator(data, pos, end, encoding)
            val text = decodeId3String(data, pos, (textEnd - pos).coerceAtLeast(0), encoding)
                .replace("\r", "")
                .replace("\n", " ")
                .trim()
            val tsPos = textEnd + termLen
            if (tsPos + 4 > end) break
            val tsMs = decodeBigEndianInt(data, tsPos).toLong() and 0xFFFFFFFFL
            sb.appendLine("${LrcParser.formatTimestamp(tsMs)} $text".trimEnd())
            pos = tsPos + 4
        }
        return sb.toString().trim().takeIf { it.isNotBlank() }
    }

    private fun parseFlacVorbisLyrics(stream: InputStream): String? {
        var isLast = false
        var guard = 0
        while (!isLast && guard++ < 64) {
            val hdr = ByteArray(4)
            if (readFully(stream, hdr, 4) < 4) break
            val typeByte = hdr[0].toInt() and 0xFF
            isLast = (typeByte and 0x80) != 0
            val blockType = typeByte and 0x7F
            val blockLength = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            if (blockLength < 0 || blockLength > MAX_TAG_READ_BYTES) break

            if (blockType == 4) { // VORBIS_COMMENT
                val commentBytes = ByteArray(blockLength)
                if (readFully(stream, commentBytes, blockLength) < blockLength) break
                return parseVorbisCommentBlock(commentBytes)
            } else {
                skipFully(stream, blockLength.toLong())
            }
        }
        return null
    }

    private fun parseVorbisCommentBlock(data: ByteArray): String? {
        if (data.size < 8) return null
        var pos = 0
        val vendorLen = decodeLittleEndianInt(data, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > data.size) return null
        pos += vendorLen
        val count = decodeLittleEndianInt(data, pos)
        pos += 4

        var unsynced: String? = null
        for (i in 0 until count.coerceIn(0, 256)) {
            if (pos + 4 > data.size) break
            val len = decodeLittleEndianInt(data, pos)
            pos += 4
            if (len < 0 || pos + len > data.size) break
            val entry = String(data, pos, len, Charsets.UTF_8)
            pos += len
            val eqIdx = entry.indexOf('=')
            if (eqIdx > 0) {
                val key = entry.substring(0, eqIdx).uppercase()
                val value = entry.substring(eqIdx + 1).trim()
                if (value.isNotBlank()) {
                    if (key == "SYNCEDLYRICS" || key == "LYRICS_SYNCED") return value
                    if (key == "LYRICS" || key == "UNSYNCEDLYRICS") unsynced = value
                }
            }
        }
        return unsynced
    }

    fun decodeBytesSmart(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // UTF-16 LE / BE BOM
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // Strict UTF-8 check, fallback to Windows-1251 for Cyrillic plain/lrc files
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            utf8Decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            runCatching { String(bytes, Charset.forName("windows-1251")) }
                .getOrElse { String(bytes, Charsets.UTF_8) }
        }
    }

    private fun decodeId3String(data: ByteArray, offset: Int, length: Int, encoding: Int): String {
        if (length <= 0) return ""
        val charset = when (encoding) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(data, offset, length, charset)
    }

    private fun findNullTerminator(data: ByteArray, start: Int, end: Int, encoding: Int): Int {
        var i = start
        if (encoding == 1 || encoding == 2) {
            while (i + 1 < end) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) return i
                i += 2
            }
        } else {
            while (i < end) {
                if (data[i] == 0.toByte()) return i
                i++
            }
        }
        return end
    }

    private fun decodeSynchsafeInt(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)
    }

    private fun decodeBigEndianInt(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    private fun decodeLittleEndianInt(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readFully(stream: InputStream, buf: ByteArray, len: Int): Int {
        var total = 0
        while (total < len) {
            val n = stream.read(buf, total, len - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped <= 0) {
                if (stream.read() < 0) break
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }
}
