/*
 * Copyright (c) 2026 Auxio Project
 * RediscoverCalculatorTest.kt is part of Auxio.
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
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.covers.CoverCollection
import org.oxycblt.musikr.tag.Name

class RediscoverCalculatorTest {
    private val dayMs = 24L * 60L * 60L * 1000L
    private val nowMs = 100L * dayMs

    private fun fakePlaylist(name: String, songs: List<Song>): Playlist =
        object : Playlist {
            override val uid: Music.UID = WrappedTestFixtures.uid('p')
            override val name: Name.Known = WrappedTestFixtures.knownName(name)
            override val songs: List<Song> = songs
            override val durationMs: Long = songs.sumOf { it.durationMs }
            override val covers: CoverCollection = CoverCollection.from(emptyList())
        }

    @Test
    fun emptyInputs_returnsEmptyList() {
        val result =
            RediscoverCalculator.compute(
                playlists = emptyList(),
                songs = emptyList(),
                statsByUid = emptyMap(),
                nowMs = nowMs,
            )
        assertTrue(result.isEmpty())
    }

    @Test
    fun playlists_filtersRecentAndEmpty_andPrioritizesOlderBeforeNeverPlayed() {
        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val oldSong = WrappedTestFixtures.fakeSong("Old", 180_000L, album, listOf(artist))
        val recentSong = WrappedTestFixtures.fakeSong("Recent", 180_000L, album, listOf(artist))
        val neverSong = WrappedTestFixtures.fakeSong("Never", 180_000L, album, listOf(artist))

        val oldPlaylist = fakePlaylist("Old Mix", listOf(oldSong))
        val recentPlaylist = fakePlaylist("Recent Mix", listOf(recentSong))
        val neverPlaylist = fakePlaylist("Unplayed Mix", listOf(neverSong))
        val emptyPlaylist = fakePlaylist("Empty", emptyList())

        val stats =
            mapOf(
                oldSong.uid to SongPlayStats(oldSong.uid, 3, nowMs - 20L * dayMs, 300_000L),
                recentSong.uid to SongPlayStats(recentSong.uid, 2, nowMs - 2L * dayMs, 200_000L),
            )

        val result =
            RediscoverCalculator.compute(
                playlists = listOf(emptyPlaylist, neverPlaylist, recentPlaylist, oldPlaylist),
                songs = emptyList(),
                statsByUid = stats,
                nowMs = nowMs,
            )

        assertEquals(2, result.size)
        assertEquals(oldPlaylist, (result[0] as RediscoverItem.ForgottenPlaylist).playlist)
        assertEquals(neverPlaylist, (result[1] as RediscoverItem.ForgottenPlaylist).playlist)
    }

    @Test
    fun forgottenSongs_sortedByPlayCountDescThenOldest_andRespectsLimit() {
        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val s1 = WrappedTestFixtures.fakeSong("A", 180_000L, album, listOf(artist))
        val s2 = WrappedTestFixtures.fakeSong("B", 180_000L, album, listOf(artist))
        val s3 = WrappedTestFixtures.fakeSong("C", 180_000L, album, listOf(artist))
        val sRecent = WrappedTestFixtures.fakeSong("Recent", 180_000L, album, listOf(artist))

        val stats =
            mapOf(
                s1.uid to SongPlayStats(s1.uid, 5, nowMs - 15L * dayMs, 500_000L),
                s2.uid to SongPlayStats(s2.uid, 5, nowMs - 30L * dayMs, 500_000L),
                s3.uid to SongPlayStats(s3.uid, 2, nowMs - 40L * dayMs, 200_000L),
                sRecent.uid to SongPlayStats(sRecent.uid, 10, nowMs - 1L * dayMs, 900_000L),
            )

        val result =
            RediscoverCalculator.compute(
                playlists = emptyList(),
                songs = listOf(s1, s2, s3, sRecent),
                statsByUid = stats,
                nowMs = nowMs,
                limit = 2,
            )

        assertEquals(2, result.size)
        assertEquals(s2, (result[0] as RediscoverItem.ForgottenSong).song)
        assertEquals(s1, (result[1] as RediscoverItem.ForgottenSong).song)
    }
}
