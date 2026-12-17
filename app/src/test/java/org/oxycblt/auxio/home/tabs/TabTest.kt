/*
 * Copyright (c) 2026 Auxio Project
 * TabTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TabTest {
    @Test
    fun defaultSequence_placesWrappedAfterPlaylistsAndFoldersLast() {
        val tabs = Tab.fromIntCode(Tab.SEQUENCE_DEFAULT)
        assertNotNull(tabs)
        val expected =
            listOf(
                Tab.Visible(HomeTab.SONGS),
                Tab.Visible(HomeTab.ALBUMS),
                Tab.Visible(HomeTab.ARTISTS),
                Tab.Visible(HomeTab.GENRES),
                Tab.Visible(HomeTab.PLAYLISTS),
                Tab.Visible(HomeTab.WRAPPED),
                Tab.Visible(HomeTab.FOLDERS),
            )
        assertEquals(expected, tabs!!.toList())
    }

    @Test
    fun roundTrip_preservesCustomOrderAndVisibility() {
        val custom =
            arrayOf(
                Tab.Invisible(HomeTab.GENRES),
                Tab.Visible(HomeTab.FOLDERS),
                Tab.Visible(HomeTab.WRAPPED),
                Tab.Visible(HomeTab.SONGS),
                Tab.Invisible(HomeTab.ALBUMS),
                Tab.Visible(HomeTab.PLAYLISTS),
                Tab.Visible(HomeTab.ARTISTS),
            )
        val encoded = Tab.toIntCode(custom)
        val decoded = Tab.fromIntCode(encoded)
        assertNotNull(decoded)
        assertEquals(custom.toList(), decoded!!.toList())
    }

    @Test
    fun v1Migration_insertsWrappedAndAppendsFoldersPreservingOrderAndVisibility() {
        // Legacy 5-tab sequence: Invisible(SONGS), Visible(PLAYLISTS), Visible(ARTISTS),
        // Invisible(ALBUMS), Visible(GENRES)
        val legacyInt = 0b0000_1100_1010_0001_1011
        val legacyTabs = Tab.fromLegacyIntCode(legacyInt)
        assertNotNull(legacyTabs)

        val migrated = Tab.appendFolders(Tab.insertWrappedAfterPlaylists(legacyTabs!!))
        assertEquals(
            listOf(
                Tab.Invisible(HomeTab.SONGS),
                Tab.Visible(HomeTab.PLAYLISTS),
                Tab.Visible(HomeTab.WRAPPED),
                Tab.Visible(HomeTab.ARTISTS),
                Tab.Invisible(HomeTab.ALBUMS),
                Tab.Visible(HomeTab.GENRES),
                Tab.Visible(HomeTab.FOLDERS),
            ),
            migrated.toList(),
        )
    }

    @Test
    fun v2Migration_appendsFoldersPreservingOrderAndVisibility() {
        val v2Int = 0b1000_1100_1101_0001_1010_1011
        val v2Tabs = Tab.fromLegacyV2IntCode(v2Int)
        assertNotNull(v2Tabs)

        val migrated = Tab.appendFolders(v2Tabs!!)
        assertEquals(
            listOf(
                Tab.Visible(HomeTab.SONGS),
                Tab.Visible(HomeTab.PLAYLISTS),
                Tab.Visible(HomeTab.WRAPPED),
                Tab.Invisible(HomeTab.ALBUMS),
                Tab.Visible(HomeTab.ARTISTS),
                Tab.Visible(HomeTab.GENRES),
                Tab.Visible(HomeTab.FOLDERS),
            ),
            migrated.toList(),
        )
    }

    @Test
    fun invalidIntCode_returnsNull() {
        assertNull(Tab.fromIntCode(0))
    }
}
