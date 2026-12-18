/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistCalculatorTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.auxio.wrapped.WrappedTestFixtures
import org.oxycblt.auxio.wrapped.data.SongPlayStats
import org.oxycblt.auxio.wrapped.data.SongSkipCount

class SmartPlaylistCalculatorTest {

    @Test
    fun favoritesCodec_roundTripAndMalformedHandling() {
        val original = mapOf("uas123" to 1_700_000_000_000L, "uas456" to 1_700_000_123_456L)
        val encoded = FavoritesCodec.encode(original)
        assertEquals(original, FavoritesCodec.decode(encoded))
        assertTrue(FavoritesCodec.decode("not-json").isEmpty())
        assertTrue(FavoritesCodec.decode(null).isEmpty())
    }

    @Test
    fun computesFavoritesMostPlayedRecentlyAddedAndNeverPlayed() {
        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val songA = WrappedTestFixtures.fakeSong("Alpha", 180_000L, album, listOf(artist))
        val songB = WrappedTestFixtures.fakeSong("Beta", 180_000L, album, listOf(artist))
        val songC = WrappedTestFixtures.fakeSong("Gamma", 180_000L, album, listOf(artist))
        val songs = listOf(songA, songB, songC)

        val favorites = mapOf(songA.uid to 100L, songC.uid to 300L)
        val stats =
            listOf(
                SongPlayStats(
                    songA.uid,
                    playCount = 2,
                    lastPlayedAtMs = 500L,
                    totalListenedMs = 100L,
                ),
                SongPlayStats(
                    songB.uid,
                    playCount = 5,
                    lastPlayedAtMs = 400L,
                    totalListenedMs = 200L,
                ),
                SongPlayStats(songC.uid, playCount = 0, lastPlayedAtMs = 0L, totalListenedMs = 0L),
            )

        val result = SmartPlaylistCalculator.computeAll(songs, favorites, stats, limit = 2)
        val byType = result.associateBy { it.type }

        assertEquals(
            listOf(songC, songA),
            byType.getValue(SmartPlaylistType.FAVORITES).songs,
        )
        assertEquals(
            listOf(songB, songA),
            byType.getValue(SmartPlaylistType.MOST_PLAYED).songs,
        )
        assertEquals(
            listOf(songC),
            byType.getValue(SmartPlaylistType.NEVER_PLAYED).songs,
        )
        assertEquals(2, byType.getValue(SmartPlaylistType.RECENTLY_ADDED).songs.size)
    }

    @Test
    fun computesRecentlyPlayed_forgotten_andMostSkipped() {
        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val songA = WrappedTestFixtures.fakeSong("Alpha", 200_000L, album, listOf(artist))
        val songB = WrappedTestFixtures.fakeSong("Beta", 200_000L, album, listOf(artist))
        val songC = WrappedTestFixtures.fakeSong("Gamma", 200_000L, album, listOf(artist))
        val songs = listOf(songA, songB, songC)

        val nowMs = 100L * 24L * 60L * 60L * 1000L
        val oldTs = nowMs - 40L * 24L * 60L * 60L * 1000L
        val recentTs = nowMs - 2L * 24L * 60L * 60L * 1000L

        val stats =
            listOf(
                SongPlayStats(
                    songA.uid,
                    playCount = 5,
                    lastPlayedAtMs = oldTs,
                    totalListenedMs = 500L,
                ),
                SongPlayStats(
                    songB.uid,
                    playCount = 2,
                    lastPlayedAtMs = recentTs,
                    totalListenedMs = 200L,
                ),
            )
        val skips =
            listOf(SongSkipCount(songC.uid, skipCount = 4), SongSkipCount(songA.uid, skipCount = 1))

        val result =
            SmartPlaylistCalculator.computeAll(
                songs = songs,
                favoriteAddedMs = emptyMap(),
                stats = stats,
                limit = 10,
                skipCounts = skips,
                nowMs = nowMs,
            )
        val byType = result.associateBy { it.type }

        assertEquals(listOf(songB, songA), byType.getValue(SmartPlaylistType.RECENTLY_PLAYED).songs)
        assertEquals(listOf(songA), byType.getValue(SmartPlaylistType.FORGOTTEN).songs)
        assertEquals(listOf(songC, songA), byType.getValue(SmartPlaylistType.MOST_SKIPPED).songs)
    }
}
