/*
 * Copyright (c) 2026 Auxio Project
 * FolderTreeBuilderTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.folders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeBuilderTest {

    @Test
    fun emptyLibrary_returnsEmptyState() {
        val state = FolderTreeBuilder.build<String>(emptyList(), null, "Storage")
        assertNull(state.currentLocation)
        assertFalse(state.canNavigateUp)
        assertTrue(state.folders.isEmpty())
        assertTrue(state.directSongs.isEmpty())
    }

    @Test
    fun singleVolume_collapsesCommonPrefixAndNavigatesUpAndDown() {
        val entries =
            listOf(
                SongEntry("s1", "internal", "Internal", listOf("Music", "Rock"), "a"),
                SongEntry("s2", "internal", "Internal", listOf("Music", "Rock", "Live"), "b"),
                SongEntry("s3", "internal", "Internal", listOf("Music", "Pop"), "c"),
            )

        val rootState = FolderTreeBuilder.build(entries, null, "Storage")
        assertEquals(FolderLocation("internal", listOf("Music")), rootState.rootLocation)
        assertEquals("Music", rootState.breadcrumb)
        assertFalse(rootState.canNavigateUp)
        assertEquals(listOf("Pop", "Rock"), rootState.folders.map { it.name })
        assertEquals(1, rootState.folders[0].totalSongCount)
        assertEquals(2, rootState.folders[1].totalSongCount)
        assertEquals(1, rootState.folders[1].subfolderCount)
        assertTrue(rootState.directSongs.isEmpty())

        val rockLoc = FolderLocation("internal", listOf("Music", "Rock"))
        val rockState = FolderTreeBuilder.build(entries, rockLoc, "Storage")
        assertTrue(rockState.canNavigateUp)
        assertEquals("Music / Rock", rockState.breadcrumb)
        assertEquals(listOf("Live"), rockState.folders.map { it.name })
        assertEquals(listOf("s1"), rockState.directSongs)
        assertEquals(
            FolderLocation("internal", listOf("Music")),
            FolderTreeBuilder.navigateUp(rockState.currentLocation, rockState.rootLocation),
        )
    }

    @Test
    fun multiVolume_listsVolumesAtRootAndFallsBackOnInvalidLocation() {
        val entries =
            listOf(
                SongEntry("s1", "internal", "Internal", listOf("Music"), "a"),
                SongEntry("s2", "external:1234", "SD Card", listOf("Tunes"), "b"),
            )

        val rootState = FolderTreeBuilder.build(entries, null, "Storage")
        assertNull(rootState.currentLocation)
        assertEquals("Storage", rootState.breadcrumb)
        assertFalse(rootState.canNavigateUp)
        assertEquals(listOf("Internal", "SD Card"), rootState.folders.map { it.name })

        val fallback =
            FolderTreeBuilder.build(
                entries,
                FolderLocation("internal", listOf("Deleted")),
                "Storage",
            )
        assertNull(fallback.currentLocation)
        assertEquals(2, fallback.folders.size)
    }
}
