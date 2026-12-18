/*
 * Copyright (c) 2026 Auxio Project
 * HistoryPortabilityTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.auxio.wrapped.WrappedTestFixtures

class HistoryPortabilityTest {
    @Test
    fun auxioJsonRoundTrip_preservesEventsAndMatchesLibrary() {
        val artist = WrappedTestFixtures.fakeArtist("Daft Punk")
        val album = WrappedTestFixtures.fakeAlbum("Discovery", listOf(artist))
        val song = WrappedTestFixtures.fakeSong("One More Time", 320_000L, album, listOf(artist))

        val original =
            listOf(
                ListeningEvent(
                    id = 1L,
                    songUid = song.uid,
                    playedAtMs = 1_765_000_000_000L,
                    listenedMs = 180_000L,
                    countedPlay = true,
                    songTitleSnapshot = "One More Time",
                    artistNameSnapshot = "Daft Punk",
                    albumNameSnapshot = "Discovery",
                ),
            )

        val json = HistoryPortability.exportJson(original, exportedAtMs = 1_765_000_100_000L)
        val parsed = HistoryPortability.parseImport(json, listOf(song))

        assertEquals(0, parsed.skippedInvalid)
        assertEquals(1, parsed.matchedInLibrary)
        assertEquals(1, parsed.events.size)
        assertEquals(song.uid, parsed.events[0].songUid)
        assertEquals(1_765_000_000_000L, parsed.events[0].playedAtMs)
        assertEquals(180_000L, parsed.events[0].listenedMs)
        assertTrue(parsed.events[0].countedPlay)
    }

    @Test
    fun auxioCsvRoundTrip_handlesCommasAndQuotes() {
        val song = WrappedTestFixtures.fakeSong("Hello, \"World\"")
        val original =
            listOf(
                ListeningEvent(
                    id = 1L,
                    songUid = song.uid,
                    playedAtMs = 1_765_000_000_000L,
                    listenedMs = 45_000L,
                    countedPlay = true,
                    songTitleSnapshot = "Hello, \"World\"",
                    artistNameSnapshot = "Artist, Inc.",
                    albumNameSnapshot = "Album \"A\"",
                ),
            )

        val csv = HistoryPortability.exportCsv(original)
        val parsed = HistoryPortability.parseImport(csv, listOf(song))

        assertEquals(0, parsed.skippedInvalid)
        assertEquals(1, parsed.events.size)
        assertEquals("Hello, \"World\"", parsed.events[0].songTitleSnapshot)
        assertEquals("Artist, Inc.", parsed.events[0].artistNameSnapshot)
        assertEquals("Album \"A\"", parsed.events[0].albumNameSnapshot)
    }

    @Test
    fun importsSpotifyExtendedAndLegacy_skippingQuickSkipsAndNullTracks() {
        val artist = WrappedTestFixtures.fakeArtist("Radiohead")
        val album = WrappedTestFixtures.fakeAlbum("OK Computer", listOf(artist))
        val song = WrappedTestFixtures.fakeSong("Paranoid Android", 383_000L, album, listOf(artist))

        val extendedJson =
            """
            [
              {
                "ts": "2026-12-10T20:15:30Z",
                "ms_played": 210000,
                "master_metadata_track_name": "Paranoid Android",
                "master_metadata_album_artist_name": "Radiohead",
                "master_metadata_album_album_name": "OK Computer"
              },
              {
                "ts": "2026-12-10T20:20:00Z",
                "ms_played": 2000,
                "master_metadata_track_name": "Paranoid Android",
                "master_metadata_album_artist_name": "Radiohead"
              },
              {
                "ts": "2026-12-10T20:25:00Z",
                "ms_played": 60000,
                "master_metadata_track_name": null
              }
            ]
            """
                .trimIndent()

        val extParsed = HistoryPortability.parseImport(extendedJson, listOf(song))
        assertEquals(1, extParsed.events.size)
        assertEquals(2, extParsed.skippedInvalid)
        assertEquals(1, extParsed.matchedInLibrary)
        assertEquals(song.uid, extParsed.events[0].songUid)
        assertTrue(extParsed.events[0].countedPlay)

        val legacyJson =
            """
            [
              {
                "endTime": "2026-12-10 21:00",
                "artistName": "Unknown Artist",
                "trackName": "Unknown Song",
                "msPlayed": 12000
              }
            ]
            """
                .trimIndent()

        val legParsed = HistoryPortability.parseImport(legacyJson, listOf(song))
        assertEquals(1, legParsed.events.size)
        assertEquals(0, legParsed.matchedInLibrary)
        assertFalse(legParsed.events[0].countedPlay)

        val legParsed2 = HistoryPortability.parseImport(legacyJson, listOf(song))
        assertEquals(legParsed.events[0].songUid, legParsed2.events[0].songUid)
    }

    @Test
    fun importsLastFmCsv_andListenBrainzJsonl_andDeduplicates() {
        val lastFmCsv =
            """
            "Artist, One","Album One","Track One","17 Dec 2026, 20:15"
            "Artist Two","Album Two","Track Two","17 Dec 2026 21:00"
            """
                .trimIndent()

        val lastFmParsed = HistoryPortability.parseImport(lastFmCsv)
        assertEquals(2, lastFmParsed.events.size)
        assertEquals(0, lastFmParsed.skippedInvalid)
        assertEquals("Artist, One", lastFmParsed.events[0].artistNameSnapshot)

        val lbJsonl =
            """
            {"listened_at":1765999000,"track_metadata":{"artist_name":"Artist A","track_name":"Song A","release_name":"Album A","additional_info":{"duration_ms":240000}}}
            {"listened_at":1765999500,"track_metadata":{"artist_name":"Artist B","track_name":"Song B"}}
            """
                .trimIndent()

        val lbParsed = HistoryPortability.parseImport(lbJsonl)
        assertEquals(2, lbParsed.events.size)
        assertEquals(240_000L, lbParsed.events[0].listenedMs)
        assertEquals(180_000L, lbParsed.events[1].listenedMs)

        val first = lbParsed.events[0]
        val existingKeys = setOf(EventDedupKey(first.playedAtMs, first.songUid, first.listenedMs))
        val (toInsert, skipped) =
            HistoryPortability.deduplicate(lbParsed.events + lbParsed.events[1], existingKeys)
        assertEquals(1, toInsert.size)
        assertEquals(2, skipped)
    }

    @Test
    fun jsonRoundTrip_preservesFavorites() {
        val artist = WrappedTestFixtures.fakeArtist("Artist")
        val album = WrappedTestFixtures.fakeAlbum("Album", listOf(artist))
        val song = WrappedTestFixtures.fakeSong("Fav Song", 180_000L, album, listOf(artist))
        val favorites = mapOf(song.uid to 1_765_000_000_000L)
        val json =
            HistoryPortability.exportJson(
                emptyList(),
                exportedAtMs = 1_765_000_000_000L,
                favorites = favorites,
            )
        val parsed = HistoryPortability.parseImport(json, listOf(song))
        assertEquals(favorites, parsed.favorites)
    }
}
