/*
 * Copyright (c) 2026 Auxio Project
 * WrappedCalculatorTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.auxio.wrapped.WrappedTestFixtures
import org.oxycblt.auxio.wrapped.data.ListeningEvent

class WrappedCalculatorTest {
    private val zone = ZoneId.of("UTC")

    @Test
    fun emptyEvents_distinguishesNewUserVsEmptyRange() {
        val today = LocalDate.of(2026, 12, 17)
        val range = WrappedPeriod.ThisWeek.resolve(today, zone)

        val newUser =
            WrappedCalculator.calculate(
                events = emptyList(),
                library = null,
                period = WrappedPeriod.ThisWeek,
                resolvedRange = range,
                firstEventMs = null,
                today = today,
                zoneId = zone,
            )
        assertFalse(newUser.hasAnyHistoryEver)
        assertTrue(newUser.isEmptyInRange)

        val existingUser =
            WrappedCalculator.calculate(
                events = emptyList(),
                library = null,
                period = WrappedPeriod.ThisWeek,
                resolvedRange = range,
                firstEventMs = 1_000_000L,
                today = today,
                zoneId = zone,
            )
        assertTrue(existingUser.hasAnyHistoryEver)
        assertTrue(existingUser.isEmptyInRange)
    }

    @Test
    fun aggregatesRankingsHabitsStreaksAndDeletedSongsCorrectly() {
        val artistA = WrappedTestFixtures.fakeArtist("Artist A")
        val artistB = WrappedTestFixtures.fakeArtist("Artist B")
        val album1 = WrappedTestFixtures.fakeAlbum("Album 1", listOf(artistA))
        val album2 = WrappedTestFixtures.fakeAlbum("Album 2", listOf(artistB))
        val genreRock = WrappedTestFixtures.fakeGenre("Rock")
        val genreJazz = WrappedTestFixtures.fakeGenre("Jazz")

        val song1 =
            WrappedTestFixtures.fakeSong(
                "Song 1",
                200_000L,
                album1,
                listOf(artistA),
                listOf(genreRock),
            )
        val song2 =
            WrappedTestFixtures.fakeSong(
                "Song 2",
                180_000L,
                album2,
                listOf(artistB),
                listOf(genreJazz),
            )
        val deletedUid = WrappedTestFixtures.uid('s')
        val library = WrappedTestFixtures.fakeLibrary(listOf(song1, song2))

        fun ts(day: Int, hour: Int): Long =
            LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

        val events =
            listOf(
                // Dec 14 (Mon) 21:00
                ListeningEvent(
                    1,
                    song1.uid,
                    ts(14, 21),
                    120_000L,
                    true,
                    "Song 1",
                    "Artist A",
                    "Album 1",
                ),
                // Dec 15 (Tue) 21:00
                ListeningEvent(
                    2,
                    song1.uid,
                    ts(15, 21),
                    90_000L,
                    true,
                    "Song 1",
                    "Artist A",
                    "Album 1",
                ),
                // Dec 16 (Wed) 21:00 - Song 2 + deleted song
                ListeningEvent(
                    3,
                    song2.uid,
                    ts(16, 21),
                    60_000L,
                    true,
                    "Song 2",
                    "Artist B",
                    "Album 2",
                ),
                ListeningEvent(
                    4,
                    deletedUid,
                    ts(16, 10),
                    30_000L,
                    true,
                    "Old Song",
                    "Old Artist",
                    "Old Album",
                ),
            )

        val today = LocalDate.of(2026, 12, 17)
        val range = WrappedPeriod.ThisWeek.resolve(today, zone)
        val summary =
            WrappedCalculator.calculate(
                events = events,
                library = library,
                period = WrappedPeriod.ThisWeek,
                resolvedRange = range,
                firstEventMs = events.first().playedAtMs,
                today = today,
                zoneId = zone,
            )

        assertEquals(300_000L, summary.totalListenedMs)
        assertEquals(4, summary.totalPlays)
        assertEquals(3, summary.uniqueSongsCount)
        assertEquals(3, summary.uniqueArtistsCount)
        assertEquals(song1.uid, summary.topSongs.first().song.uid)
        assertEquals(2, summary.topSongs.first().playCount)
        assertEquals(artistA.uid, summary.topArtists.first().artist.uid)
        assertEquals(album1.uid, summary.topAlbums.first().album.uid)
        assertEquals(genreRock.uid, summary.topGenres.first().genre.uid)

        val habits = summary.habits
        assertNotNull(habits)
        assertEquals(21, habits!!.favoriteHour)
        assertEquals(DayOfWeek.MONDAY, habits.favoriteDayOfWeek)
        assertEquals(3, habits.longestStreakDays)
        assertEquals(3, habits.currentStreakDays)
        assertEquals(ActivityGranularity.DAILY, habits.activityGranularity)
        assertEquals(4, habits.activityBuckets.size)
        assertTrue(habits.activityBuckets[0].isPeak)
    }

    @Test
    fun calculatesComparisonAndNewInTop_andPreviousPeriod() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 17)
        val weekRange = WrappedPeriod.ThisWeek.resolve(today, zone)
        val prevRange = weekRange.previousPeriod(WrappedPeriod.ThisWeek, zone)
        assertNotNull(prevRange)
        assertEquals(LocalDate.of(2026, 12, 10), prevRange!!.startDate)
        assertEquals(LocalDate.of(2026, 12, 13), prevRange.endDate)
        assertEquals(
            null,
            WrappedPeriod.AllTime.resolve(today, zone).previousPeriod(WrappedPeriod.AllTime, zone),
        )

        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val songOld = WrappedTestFixtures.fakeSong("Old", 180_000L, album, listOf(artist))
        val songNew = WrappedTestFixtures.fakeSong("New", 180_000L, album, listOf(artist))
        val library = WrappedTestFixtures.fakeLibrary(listOf(songOld, songNew))

        val prevEvents =
            listOf(
                ListeningEvent(1, songOld.uid, 1000L, 100_000L, true, "Old", "Artist", "Album"),
            )
        val curEvents =
            listOf(
                ListeningEvent(2, songNew.uid, 2000L, 100_000L, true, "New", "Artist", "Album"),
                ListeningEvent(3, songNew.uid, 3000L, 50_000L, true, "New", "Artist", "Album"),
            )

        val summary =
            WrappedCalculator.calculate(
                events = curEvents,
                library = library,
                period = WrappedPeriod.ThisWeek,
                resolvedRange = weekRange,
                firstEventMs = 1000L,
                previousEvents = prevEvents,
                today = today,
                zoneId = zone,
            )

        val comparison = summary.comparison!!
        assertEquals(50, comparison.durationDeltaPercent)
        assertEquals(100, comparison.playsDeltaPercent)
        assertTrue(summary.topSongs.first().isNewInTop)
    }

    @Test
    fun calculatesMostSkippedSong_withoutInflatingListeningStats() {
        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val songA = WrappedTestFixtures.fakeSong("Alpha", 180_000L, album, listOf(artist))
        val songB = WrappedTestFixtures.fakeSong("Beta", 180_000L, album, listOf(artist))
        val library = WrappedTestFixtures.fakeLibrary(listOf(songA, songB))

        val today = LocalDate.of(2026, 12, 17)
        val weekRange = WrappedPeriod.ThisWeek.resolve(today, zone)

        val events =
            listOf(
                ListeningEvent(
                    1,
                    songB.uid,
                    1000L,
                    0L,
                    false,
                    "Beta",
                    "Artist",
                    "Album",
                    skipped = true,
                ),
                ListeningEvent(
                    2,
                    songA.uid,
                    2000L,
                    0L,
                    false,
                    "Alpha",
                    "Artist",
                    "Album",
                    skipped = true,
                ),
                ListeningEvent(
                    3,
                    songB.uid,
                    3000L,
                    8_000L,
                    false,
                    "Beta",
                    "Artist",
                    "Album",
                    skipped = true,
                ),
            )

        val summary =
            WrappedCalculator.calculate(
                events = events,
                library = library,
                period = WrappedPeriod.ThisWeek,
                resolvedRange = weekRange,
                firstEventMs = 1000L,
                today = today,
                zoneId = zone,
            )

        assertFalse(summary.isEmptyInRange)
        assertEquals(3, summary.totalSkips)
        assertEquals(8_000L, summary.totalListenedMs)
        assertEquals(0, summary.totalPlays)
        assertEquals(1, summary.uniqueSongsCount)
        assertEquals(songB.uid, summary.mostSkippedSong?.song?.uid)
        assertEquals(2, summary.mostSkippedSong?.skipCount)
        assertNotNull(summary.habits)
    }
}
