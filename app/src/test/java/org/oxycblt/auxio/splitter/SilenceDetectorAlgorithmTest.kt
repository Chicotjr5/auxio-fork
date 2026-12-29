/*
 * Copyright (c) 2026 Auxio Project
 * SilenceDetectorAlgorithmTest.kt is part of Auxio.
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

class SilenceDetectorAlgorithmTest {
    @Test
    fun detectSegments_splitsOnLongSilenceValley() {
        // 200ms per window: 200 windows = 40s song, 10 windows = 2s silence, 200 windows = 40s song
        val rms = FloatArray(410) { -12f }
        for (i in 200 until 210) rms[i] = -60f

        val result =
            SilenceSegmentAlgorithm.detectSegments(
                rmsWindowDb = rms,
                windowMs = 200L,
                totalDurationMs = 82_000L,
            )

        assertEquals(2, result.size)
        assertEquals(0L, result[0].startMs)
        assertEquals(41_000L, result[0].endMs)
        assertEquals(41_000L, result[1].startMs)
        assertEquals(82_000L, result[1].endMs)
    }

    @Test
    fun detectSegments_ignoresShortSilence() {
        // Only 3 windows = 600ms silence (< 1500ms default)
        val rms = FloatArray(400) { -12f }
        for (i in 200 until 203) rms[i] = -60f

        val result =
            SilenceSegmentAlgorithm.detectSegments(
                rmsWindowDb = rms,
                windowMs = 200L,
                totalDurationMs = 80_000L,
            )

        assertEquals(1, result.size)
        assertEquals(0L, result[0].startMs)
        assertEquals(80_000L, result[0].endMs)
    }

    @Test
    fun detectSegments_mergesTooShortTrack() {
        // 40s song, 2s silence, 10s short tail (< 25s minTrackMs)
        val rms = FloatArray(260) { -12f }
        for (i in 200 until 210) rms[i] = -60f

        val result =
            SilenceSegmentAlgorithm.detectSegments(
                rmsWindowDb = rms,
                windowMs = 200L,
                totalDurationMs = 52_000L,
            )

        assertEquals(1, result.size)
        assertEquals(0L, result[0].startMs)
        assertEquals(52_000L, result[0].endMs)
    }

    @Test
    fun detectSegments_handlesEmptyInput() {
        assertTrue(SilenceSegmentAlgorithm.detectSegments(FloatArray(0), 200L, 10_000L).isEmpty())
    }
}
