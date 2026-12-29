/*
 * Copyright (c) 2026 Auxio Project
 * OggOpusChapterParserTest.kt is part of Auxio.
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

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OggOpusChapterParserTest {
    private fun buildOpusTagsPacket(comments: List<String>, vendor: String = "AuxioTest"): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("OpusTags".toByteArray(Charsets.US_ASCII))
        fun writeLeInt(value: Int) {
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
            out.write(b)
        }
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        writeLeInt(vendorBytes.size)
        out.write(vendorBytes)
        writeLeInt(comments.size)
        for (comment in comments) {
            val bytes = comment.toByteArray(Charsets.UTF_8)
            writeLeInt(bytes.size)
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun buildOggPage(packetChunk: ByteArray, continued: Boolean): ByteArray {
        val segments = mutableListOf<Int>()
        var remaining = packetChunk.size
        while (remaining >= 255) {
            segments.add(255)
            remaining -= 255
        }
        segments.add(remaining)
        val header = ByteArray(27)
        header[0] = 'O'.code.toByte()
        header[1] = 'g'.code.toByte()
        header[2] = 'g'.code.toByte()
        header[3] = 'S'.code.toByte()
        header[5] = if (continued) 1 else 0
        header[26] = segments.size.toByte()
        val out = ByteArrayOutputStream()
        out.write(header)
        for (seg in segments) out.write(seg)
        out.write(packetChunk)
        return out.toByteArray()
    }

    @Test
    fun parseFromInputStream_readsMultiPageOpusChaptersWithPicture() {
        val fakePicture = "A".repeat(20_000)
        val tagsPacket =
            buildOpusTagsPacket(
                listOf(
                    "TITLE=Eurobeat Mix",
                    "METADATA_BLOCK_PICTURE=$fakePicture",
                    "CHAPTER001=00:00:00.000",
                    "CHAPTER001NAME=Running In The 90s",
                    "CHAPTER002=00:03:24.500",
                    "CHAPTER002NAME=Deja Vu",
                    "CHAPTER003=00:07:10.250",
                    "CHAPTER003NAME=Gas Gas Gas",
                ),
            )

        val opusHead = ByteArray(19).apply {
            "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(this)
        }
        val streamBytes = ByteArrayOutputStream()
        streamBytes.write(buildOggPage(opusHead, continued = false))

        // Split tagsPacket across 2 pages to verify multi-page reassembly.
        val firstChunk = tagsPacket.copyOfRange(0, 1020)
        val secondChunk = tagsPacket.copyOfRange(1020, tagsPacket.size)
        val page1Header = ByteArray(27).apply {
            this[0] = 'O'.code.toByte()
            this[1] = 'g'.code.toByte()
            this[2] = 'g'.code.toByte()
            this[3] = 'S'.code.toByte()
            this[26] = 4 // 4 * 255 = 1020 (no terminating <255 segment)
        }
        streamBytes.write(page1Header)
        streamBytes.write(byteArrayOf(255.toByte(), 255.toByte(), 255.toByte(), 255.toByte()))
        streamBytes.write(firstChunk)
        streamBytes.write(buildOggPage(secondChunk, continued = true))

        val segments =
            OggOpusChapterParser.parseFromInputStream(
                ByteArrayInputStream(streamBytes.toByteArray()),
                totalDurationMs = 600_000L,
            )

        assertEquals(3, segments.size)
        assertEquals(0L, segments[0].startMs)
        assertEquals(204_500L, segments[0].endMs)
        assertEquals("Running In The 90s", segments[0].title)
        assertEquals(204_500L, segments[1].startMs)
        assertEquals(430_250L, segments[1].endMs)
        assertEquals("Deja Vu", segments[1].title)
        assertEquals(430_250L, segments[2].startMs)
        assertEquals(600_000L, segments[2].endMs)
        assertEquals("Gas Gas Gas", segments[2].title)
    }

    @Test
    fun parseOpusTagsPacket_fallsBackToDescriptionTracklist() {
        val tagsPacket =
            buildOpusTagsPacket(
                listOf(
                    "DESCRIPTION=00:00 Track One\n03:00 Track Two\n06:15 Track Three",
                ),
            )
        val segments = OggOpusChapterParser.parseOpusTagsPacket(tagsPacket, totalDurationMs = 500_000L)
        assertEquals(3, segments.size)
        assertEquals("Track One", segments[0].title)
        assertEquals("Track Two", segments[1].title)
        assertEquals(180_000L, segments[1].startMs)
        assertEquals("Track Three", segments[2].title)
        assertEquals(375_000L, segments[2].startMs)
    }

    @Test
    fun parseOpusTagsPacket_returnsEmptyOnInvalidPacket() {
        assertTrue(OggOpusChapterParser.parseOpusTagsPacket(ByteArray(0), 60_000L).isEmpty())
    }
}
