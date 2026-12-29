/*
 * Copyright (c) 2026 Auxio Project
 * Mp4ChapterParser.kt is part of Auxio.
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
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Lightweight parser for Nero chapter atoms (`moov -> udta -> chpl`) embedded in MP4/M4A files.
 * Walks box headers without loading large `mdat` media payloads into memory.
 */
object Mp4ChapterParser {
    private const val MAX_METADATA_BOX_BYTES = 16 * 1024 * 1024L

    fun parseChaptersFromUri(
        context: Context,
        uri: Uri,
        totalDurationMs: Long,
    ): List<DetectedSegment> {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    parseChaptersFromChannel(fis.channel, totalDurationMs)
                }
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseChapters(bytes: ByteArray, totalDurationMs: Long): List<DetectedSegment> {
        if (bytes.size < 8) return emptyList()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        return findChplInContainer(buffer, 0, bytes.size, totalDurationMs, depth = 0)
    }

    private fun parseChaptersFromChannel(
        channel: FileChannel,
        totalDurationMs: Long,
    ): List<DetectedSegment> {
        val fileSize = channel.size()
        var pos = 0L
        val headerBuf = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)

        while (pos + 8L <= fileSize) {
            headerBuf.clear()
            headerBuf.limit(8)
            channel.position(pos)
            if (readFully(channel, headerBuf) < 8) break
            headerBuf.flip()

            val size32 = headerBuf.int.toLong() and 0xFFFFFFFFL
            val type = readFourCC(headerBuf)
            var headerSize = 8L
            val boxSize =
                when (size32) {
                    0L -> fileSize - pos
                    1L -> {
                        headerBuf.clear()
                        headerBuf.limit(8)
                        if (readFully(channel, headerBuf) < 8) break
                        headerBuf.flip()
                        headerSize = 16L
                        headerBuf.long
                    }
                    else -> size32
                }
            if (boxSize < headerSize || pos + boxSize > fileSize) break

            if (type == "moov") {
                val payloadSize = boxSize - headerSize
                if (payloadSize in 8L..MAX_METADATA_BOX_BYTES) {
                    val moovBuf = ByteBuffer.allocate(payloadSize.toInt()).order(ByteOrder.BIG_ENDIAN)
                    channel.position(pos + headerSize)
                    if (readFully(channel, moovBuf) == payloadSize.toInt()) {
                        moovBuf.flip()
                        return findChplInContainer(
                            moovBuf,
                            0,
                            payloadSize.toInt(),
                            totalDurationMs,
                            depth = 1,
                        )
                    }
                }
                break
            }

            pos += boxSize
        }
        return emptyList()
    }

    private fun findChplInContainer(
        buffer: ByteBuffer,
        start: Int,
        end: Int,
        totalDurationMs: Long,
        depth: Int,
    ): List<DetectedSegment> {
        if (depth > 4) return emptyList()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = buffer.getInt(pos).toLong() and 0xFFFFFFFFL
            val type =
                String(
                    byteArrayOf(
                        buffer.get(pos + 4),
                        buffer.get(pos + 5),
                        buffer.get(pos + 6),
                        buffer.get(pos + 7),
                    ),
                    Charsets.ISO_8859_1,
                )
            var headerSize = 8L
            val boxSize =
                when (size32) {
                    0L -> (end - pos).toLong()
                    1L -> {
                        if (pos + 16 > end) break
                        headerSize = 16L
                        buffer.getLong(pos + 8)
                    }
                    else -> size32
                }
            if (boxSize < headerSize) break
            val boxEndLong = pos.toLong() + boxSize
            if (boxEndLong > end.toLong()) break
            val payloadStart = pos + headerSize.toInt()
            val boxEnd = boxEndLong.toInt()

            when (type) {
                "moov",
                "udta" -> {
                    val found =
                        findChplInContainer(buffer, payloadStart, boxEnd, totalDurationMs, depth + 1)
                    if (found.isNotEmpty()) return found
                }
                "chpl" -> {
                    return parseChplPayload(buffer, payloadStart, boxEnd, totalDurationMs)
                }
            }

            pos = boxEnd
        }
        return emptyList()
    }

    private fun parseChplPayload(
        buffer: ByteBuffer,
        start: Int,
        end: Int,
        totalDurationMs: Long,
    ): List<DetectedSegment> {
        // Version (1) + Flags (3) + Reserved (1 for v0, 4 for v1)
        if (start + 5 > end) return emptyList()
        val version = buffer.get(start).toInt() and 0xFF
        var pos = start + 4
        val count =
            if (version >= 1) {
                if (pos + 5 > end) return emptyList()
                pos += 4 // reserved
                buffer.get(pos).toInt() and 0xFF
            } else {
                buffer.get(pos).toInt() and 0xFF
            }
        pos += 1
        if (count <= 0) return emptyList()

        data class RawChapter(val startMs: Long, val title: String?)
        val raw = mutableListOf<RawChapter>()
        for (i in 0 until count) {
            if (pos + 9 > end) break
            val timestamp100ns = buffer.getLong(pos)
            pos += 8
            val titleLen = buffer.get(pos).toInt() and 0xFF
            pos += 1
            if (pos + titleLen > end) break
            val titleBytes = ByteArray(titleLen)
            for (b in 0 until titleLen) {
                titleBytes[b] = buffer.get(pos + b)
            }
            pos += titleLen
            val startMs = (timestamp100ns / 10_000L).coerceAtLeast(0L)
            val title = String(titleBytes, Charsets.UTF_8).trim().ifEmpty { null }
            raw.add(RawChapter(startMs, title))
        }

        val sorted = raw.sortedBy { it.startMs }
        if (sorted.isEmpty()) return emptyList()

        val result = mutableListOf<DetectedSegment>()
        for (i in sorted.indices) {
            val startMs = sorted[i].startMs
            val endMs =
                if (i + 1 < sorted.size) {
                    sorted[i + 1].startMs
                } else {
                    totalDurationMs
                }
            if (endMs > startMs) {
                result.add(DetectedSegment(startMs, endMs, sorted[i].title))
            }
        }
        return result
    }

    private fun readFully(channel: FileChannel, buffer: ByteBuffer): Int {
        var total = 0
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun readFourCC(buffer: ByteBuffer): String {
        val bytes = ByteArray(4)
        buffer.get(bytes)
        return String(bytes, Charsets.ISO_8859_1)
    }
}
