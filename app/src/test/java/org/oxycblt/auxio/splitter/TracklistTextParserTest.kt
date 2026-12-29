/*
 * Copyright (c) 2026 Auxio Project
 * TracklistTextParserTest.kt is part of Auxio.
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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TracklistTextParserTest {
    @Test
    fun parseTracklist_handlesCommonYoutubeFormats() {
        val text =
            """
            Tracklist:
            00:00 First Track
            [03:45] - Second Track
            3. 07:10 | Third Track
            1:02:15 Fourth Track
            """.trimIndent()

        val result = TracklistTextParser.parseTracklist(text, totalDurationMs = 4_000_000L)
        assertEquals(4, result.size)
        assertEquals(0L, result[0].startMs)
        assertEquals(225_000L, result[0].endMs)
        assertEquals("First Track", result[0].title)
        assertEquals(225_000L, result[1].startMs)
        assertEquals("Second Track", result[1].title)
        assertEquals(430_000L, result[2].startMs)
        assertEquals("Third Track", result[2].title)
        assertEquals(3_735_000L, result[3].startMs)
        assertEquals(4_000_000L, result[3].endMs)
        assertEquals("Fourth Track", result[3].title)
    }

    @Test
    fun parseTracklist_handlesTrailingTimestamps() {
        val text =
            """
            Intro Song - 00:00
            Eurobeat Speed - 02:30
            Final Lap - 05:15
            """.trimIndent()

        val result = TracklistTextParser.parseTracklist(text, totalDurationMs = 480_000L)
        assertEquals(3, result.size)
        assertEquals("Intro Song", result[0].title)
        assertEquals(0L, result[0].startMs)
        assertEquals("Eurobeat Speed", result[1].title)
        assertEquals(150_000L, result[1].startMs)
        assertEquals("Final Lap", result[2].title)
        assertEquals(315_000L, result[2].startMs)
        assertEquals(480_000L, result[2].endMs)
    }

    @Test
    fun parseTracklist_rejectsSingleOrNonTracklistText() {
        assertTrue(TracklistTextParser.parseTracklist("Just a description", 600_000L).isEmpty())
        assertTrue(TracklistTextParser.parseTracklist("00:00 Only one track", 600_000L).isEmpty())
    }
}
