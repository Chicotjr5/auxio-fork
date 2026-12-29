/*
 * Copyright (c) 2026 Auxio Project
 * Mp4ChapterParserTest.kt is part of Auxio.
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

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4ChapterParserTest {
    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        val out = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        out.putInt(size)
        out.put(type.toByteArray(Charsets.ISO_8859_1))
        out.put(payload)
        return out.array()
    }

    @Test
    fun parseChapters_readsSyntheticChplAtom() {
        val chplPayload = ByteArrayOutputStream()
        chplPayload.write(byteArrayOf(1, 0, 0, 0)) // version 1 + flags
        chplPayload.write(byteArrayOf(0, 0, 0, 0)) // reserved
        chplPayload.write(2) // 2 chapters

        fun writeChapter(startMs: Long, title: String) {
            val ts = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            ts.putLong(startMs * 10_000L)
            chplPayload.write(ts.array())
            val titleBytes = title.toByteArray(Charsets.UTF_8)
            chplPayload.write(titleBytes.size)
            chplPayload.write(titleBytes)
        }

        writeChapter(0L, "Intro")
        writeChapter(90_000L, "Main Theme")

        val chpl = box("chpl", chplPayload.toByteArray())
        val udta = box("udta", chpl)
        val moov = box("moov", udta)

        val segments = Mp4ChapterParser.parseChapters(moov, totalDurationMs = 210_000L)
        assertEquals(2, segments.size)
        assertEquals(0L, segments[0].startMs)
        assertEquals(90_000L, segments[0].endMs)
        assertEquals("Intro", segments[0].title)
        assertEquals(90_000L, segments[1].startMs)
        assertEquals(210_000L, segments[1].endMs)
        assertEquals("Main Theme", segments[1].title)
    }

    @Test
    fun parseChapters_returnsEmptyOnMalformedOrEmpty() {
        assertTrue(Mp4ChapterParser.parseChapters(ByteArray(0), 60_000L).isEmpty())
        assertTrue(Mp4ChapterParser.parseChapters(byteArrayOf(0, 0, 0, 2, 'm'.code.toByte()), 60_000L).isEmpty())
    }
}
