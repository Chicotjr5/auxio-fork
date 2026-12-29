/*
 * Copyright (c) 2026 Auxio Project
 * OggOpusChapterParser.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.splitter

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Pure Kotlin RFC 3533 / RFC 7845 reader for `OpusTags` Vorbis comments in `.opus` files.
 * Supports multi-page `OpusTags` packets (e.g. when a large `METADATA_BLOCK_PICTURE` is embedded)
 * without loading audio pages into memory.
 *
 * Priority 1: Standard Vorbis chapter tags (`CHAPTER001=00:00:00.000`, `CHAPTER001NAME=...`).
 * Priority 2: Embedded YouTube-style tracklists in `DESCRIPTION`, `COMMENT`, `SYNOPSIS`, `LYRICS`.
 */
object OggOpusChapterParser {
    private const val MAX_HEADER_BYTES = 12 * 1024 * 1024
    private const val OGG_HEADER_SIZE = 27
    private val OPUS_TAGS_MAGIC = "OpusTags".toByteArray(Charsets.US_ASCII)
    private val CHAPTER_TIME_KEY = Regex("^CHAPTER(\\d+)$")
    private val CHAPTER_NAME_KEY = Regex("^CHAPTER(\\d+)NAME$")
    private val TRACKLIST_KEYS = listOf("DESCRIPTION", "COMMENT", "SYNOPSIS", "LYRICS")

    fun parseFromUri(context: Context, uri: Uri, totalDurationMs: Long): List<DetectedSegment> {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                parseFromInputStream(input, totalDurationMs)
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseFromInputStream(input: InputStream, totalDurationMs: Long): List<DetectedSegment> {
        val header = ByteArray(OGG_HEADER_SIZE)
        val packetBuf = ByteArrayOutputStream()
        var collectingTagsPacket = false
        var packetIndex = 0
        var totalBytesRead = 0

        while (totalBytesRead < MAX_HEADER_BYTES) {
            if (!readFully(input, header, OGG_HEADER_SIZE)) return emptyList()
            totalBytesRead += OGG_HEADER_SIZE

            // Verify "OggS" capture pattern
            if (
                header[0] != 'O'.code.toByte() ||
                    header[1] != 'g'.code.toByte() ||
                    header[2] != 'g'.code.toByte() ||
                    header[3] != 'S'.code.toByte()
            ) {
                return emptyList()
            }

            val pageSegments = header[26].toInt() and 0xFF
            val segmentTable = ByteArray(pageSegments)
            if (pageSegments > 0) {
                if (!readFully(input, segmentTable, pageSegments)) return emptyList()
                totalBytesRead += pageSegments
            }

            var i = 0
            while (i < pageSegments) {
                var lacingLen = 0
                var packetEnded = false
                while (i < pageSegments) {
                    val seg = segmentTable[i].toInt() and 0xFF
                    lacingLen += seg
                    i++
                    if (seg < 255) {
                        packetEnded = true
                        break
                    }
                }

                if (packetIndex == 1 || collectingTagsPacket) {
                    if (totalBytesRead + lacingLen > MAX_HEADER_BYTES) {
                        return emptyList()
                    }
                    val chunk = ByteArray(lacingLen)
                    if (lacingLen > 0 && !readFully(input, chunk, lacingLen)) return emptyList()
                    totalBytesRead += lacingLen
                    packetBuf.write(chunk)
                    collectingTagsPacket = !packetEnded
                    if (packetEnded) {
                        val packet = packetBuf.toByteArray()
                        return parseOpusTagsPacket(packet, totalDurationMs)
                    }
                } else {
                    if (!skipFully(input, lacingLen.toLong())) return emptyList()
                    totalBytesRead += lacingLen
                    if (packetEnded) {
                        packetIndex++
                    }
                }
            }
        }
        return emptyList()
    }

    fun parseOpusTagsPacket(packet: ByteArray, totalDurationMs: Long): List<DetectedSegment> {
        if (packet.size < OPUS_TAGS_MAGIC.size + 8) return emptyList()
        for (i in OPUS_TAGS_MAGIC.indices) {
            if (packet[i] != OPUS_TAGS_MAGIC[i]) return emptyList()
        }

        val buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        var pos = OPUS_TAGS_MAGIC.size

        // Vendor string
        if (pos + 4 > packet.size) return emptyList()
        val vendorLen = buf.getInt(pos)
        pos += 4
        if (vendorLen < 0 || pos.toLong() + vendorLen.toLong() > packet.size.toLong()) {
            return emptyList()
        }
        pos += vendorLen

        // User comment list count
        if (pos + 4 > packet.size) return emptyList()
        val commentCount = buf.getInt(pos)
        pos += 4
        if (commentCount < 0) return emptyList()

        val chapterTimes = mutableMapOf<Int, Long>()
        val chapterNames = mutableMapOf<Int, String>()
        val tracklistCandidates = mutableMapOf<String, MutableList<String>>()

        for (i in 0 until commentCount) {
            if (pos + 4 > packet.size) break
            val entryLen = buf.getInt(pos)
            pos += 4
            if (entryLen < 0 || pos.toLong() + entryLen.toLong() > packet.size.toLong()) break

            val entryStart = pos
            pos += entryLen

            // Find '=' delimiter without decoding huge binary METADATA_BLOCK_PICTURE values.
            var eqPos = -1
            val keyScanLimit = minOf(entryStart + 64, pos)
            for (k in entryStart until keyScanLimit) {
                if (packet[k] == '='.code.toByte()) {
                    eqPos = k
                    break
                }
            }
            if (eqPos <= entryStart) continue

            val key =
                String(packet, entryStart, eqPos - entryStart, Charsets.US_ASCII)
                    .uppercase(Locale.ROOT)
            if (key == "METADATA_BLOCK_PICTURE" || key == "COVERART") continue

            val valStart = eqPos + 1
            val valLen = pos - valStart
            if (valLen <= 0) continue

            val chapterTimeMatch = CHAPTER_TIME_KEY.matchEntire(key)
            if (chapterTimeMatch != null) {
                val idx = chapterTimeMatch.groupValues[1].toIntOrNull() ?: continue
                val value = String(packet, valStart, valLen, Charsets.UTF_8).trim()
                val timeMs = parseChapterTimestampMs(value) ?: continue
                chapterTimes[idx] = timeMs
                continue
            }

            val chapterNameMatch = CHAPTER_NAME_KEY.matchEntire(key)
            if (chapterNameMatch != null) {
                val idx = chapterNameMatch.groupValues[1].toIntOrNull() ?: continue
                val value = String(packet, valStart, valLen, Charsets.UTF_8).trim()
                if (value.isNotEmpty()) chapterNames[idx] = value
                continue
            }

            if (key in TRACKLIST_KEYS) {
                val value = String(packet, valStart, valLen, Charsets.UTF_8)
                tracklistCandidates.getOrPut(key) { mutableListOf() }.add(value)
            }
        }

        // Priority 1: Vorbis CHAPTERxxx / CHAPTERxxxNAME tags
        if (chapterTimes.size >= 2) {
            val ordered =
                chapterTimes.entries
                    .sortedWith(compareBy<Map.Entry<Int, Long>> { it.value }.thenBy { it.key })
            val segments = mutableListOf<DetectedSegment>()
            for (i in ordered.indices) {
                val startMs = ordered[i].value.coerceAtLeast(0L)
                val endMs =
                    if (i + 1 < ordered.size) {
                        ordered[i + 1].value
                    } else {
                        totalDurationMs.coerceAtLeast(startMs + 1000L)
                    }
                if (endMs > startMs) {
                    segments.add(DetectedSegment(startMs, endMs, chapterNames[ordered[i].key]))
                }
            }
            if (segments.size >= 2) return segments
        }

        // Priority 2: YouTube-style tracklist in DESCRIPTION / COMMENT / SYNOPSIS / LYRICS
        for (key in TRACKLIST_KEYS) {
            val values = tracklistCandidates[key] ?: continue
            for (value in values) {
                val segments = TracklistTextParser.parseTracklist(value, totalDurationMs)
                if (segments.size >= 2) return segments
            }
        }

        return emptyList()
    }

    /** Parses `HH:MM:SS.mmm`, `HH:MM:SS`, `MM:SS.mmm`, or `MM:SS` into milliseconds. */
    internal fun parseChapterTimestampMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val dotIdx = trimmed.indexOf('.')
        val basePart = if (dotIdx >= 0) trimmed.substring(0, dotIdx) else trimmed
        val fracPart = if (dotIdx >= 0) trimmed.substring(dotIdx + 1) else ""

        val baseMs = SplitTimeParser.parseTimeMs(basePart) ?: return null
        if (fracPart.isEmpty()) return baseMs
        if (!fracPart.all { it.isDigit() }) return null
        val millis =
            when {
                fracPart.length >= 3 -> fracPart.substring(0, 3).toLongOrNull() ?: 0L
                fracPart.length == 2 -> (fracPart.toLongOrNull() ?: 0L) * 10L
                else -> (fracPart.toLongOrNull() ?: 0L) * 100L
            }
        return baseMs + millis
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int): Boolean {
        var offset = 0
        while (offset < len) {
            val read = input.read(buf, offset, len - offset)
            if (read <= 0) return false
            offset += read
        }
        return true
    }

    private fun skipFully(input: InputStream, count: Long): Boolean {
        var remaining = count
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) return false
                remaining -= 1L
            }
        }
        return true
    }
}
