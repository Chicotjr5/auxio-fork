/*
 * Copyright (c) 2026 Auxio Project
 * SplitTimeParserTest.kt is part of Auxio.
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTimeParserTest {
    @Test
    fun parseTimeMs_acceptsSecondsMinutesHours() {
        assertEquals(0L, SplitTimeParser.parseTimeMs("00:00"))
        assertEquals(45_000L, SplitTimeParser.parseTimeMs("45"))
        assertEquals(225_000L, SplitTimeParser.parseTimeMs("03:45"))
        assertEquals(3_723_000L, SplitTimeParser.parseTimeMs("1:02:03"))
        assertEquals(225_000L, SplitTimeParser.parseTimeMs(" 03:45 "))
    }

    @Test
    fun parseTimeMs_rejectsInvalidFormats() {
        assertNull(SplitTimeParser.parseTimeMs(""))
        assertNull(SplitTimeParser.parseTimeMs("abc"))
        assertNull(SplitTimeParser.parseTimeMs("03:60"))
        assertNull(SplitTimeParser.parseTimeMs("1:60:00"))
        assertNull(SplitTimeParser.parseTimeMs("1:2:3:4"))
        assertNull(SplitTimeParser.parseTimeMs("-01:10"))
    }

    @Test
    fun formatTimeMs_formatsUnderAndOverOneHour() {
        assertEquals("00:00", SplitTimeParser.formatTimeMs(0L))
        assertEquals("03:05", SplitTimeParser.formatTimeMs(185_000L))
        assertEquals("1:02:03", SplitTimeParser.formatTimeMs(3_723_000L))
    }

    @Test
    fun sanitizeFileName_removesIllegalCharsAndFallsBack() {
        assertEquals("Track_1_Live", SplitTimeParser.sanitizeFileName("Track/1:Live", "fallback"))
        assertEquals("Clean Name", SplitTimeParser.sanitizeFileName("  ..Clean   Name.. ", "fallback"))
        assertEquals("fallback", SplitTimeParser.sanitizeFileName("...", "fallback"))
        assertEquals("fallback", SplitTimeParser.sanitizeFileName("", "fallback"))
    }

    @Test
    fun validateSegments_catchesRangeDurationTitleAndDuplicates() {
        val valid =
            listOf(
                SplitTrackDraft(1, 0L, 60_000L, "One", "one"),
                SplitTrackDraft(2, 60_000L, 120_000L, "Two", "two"),
            )
        assertTrue(SplitTimeParser.validateSegments(valid, 120_000L).isEmpty())

        val badRange = listOf(SplitTrackDraft(1, 60_000L, 30_000L, "One", "one"))
        assertEquals(
            ValidationError.INVALID_RANGE,
            SplitTimeParser.validateSegments(badRange, 120_000L)[1],
        )

        val exceeds = listOf(SplitTrackDraft(1, 0L, 200_000L, "One", "one"))
        assertEquals(
            ValidationError.EXCEEDS_DURATION,
            SplitTimeParser.validateSegments(exceeds, 120_000L)[1],
        )

        val duplicate =
            listOf(
                SplitTrackDraft(1, 0L, 60_000L, "One", "Same"),
                SplitTrackDraft(2, 60_000L, 120_000L, "Two", "same"),
            )
        assertEquals(
            ValidationError.DUPLICATE_FILENAME,
            SplitTimeParser.validateSegments(duplicate, 120_000L)[2],
        )
    }
}
