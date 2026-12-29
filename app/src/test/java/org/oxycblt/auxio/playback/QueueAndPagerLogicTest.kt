/*
 * Copyright (c) 2026 Auxio Project
 * QueueAndPagerLogicTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.playback.queue.canMoveQueueItem

class QueueAndPagerLogicTest {
    @Test
    fun mergePagerCommand_withNullPending_returnsIncoming() {
        val incoming = PagerCommand(update = UpdateInstructions.Move(3, 1), scroll = 1)
        assertEquals(incoming, mergePagerCommand(null, incoming))
    }

    @Test
    fun mergePagerCommand_preservesPendingMoveWhenIndexMovedArrives() {
        val pending = PagerCommand(update = UpdateInstructions.Move(3, 0), scroll = 0)
        val indexMoved = PagerCommand(update = null, scroll = 0)

        val merged = mergePagerCommand(pending, indexMoved)
        assertEquals(UpdateInstructions.Move(3, 0), merged.update)
        assertEquals(0, merged.scroll)
    }

    @Test
    fun mergePagerCommand_coalescesMultipleUpdatesToReplaceAll() {
        val first = PagerCommand(update = UpdateInstructions.Move(3, 2), scroll = null)
        val second = PagerCommand(update = UpdateInstructions.Move(2, 1), scroll = 1)

        val merged = mergePagerCommand(first, second)
        assertEquals(UpdateInstructions.Replace(0), merged.update)
        assertEquals(1, merged.scroll)
    }

    @Test
    fun mergePagerCommand_scrollOnlyUpdatesKeepLatestScroll() {
        val first = PagerCommand(update = null, scroll = 1)
        val second = PagerCommand(update = null, scroll = 2)

        val merged = mergePagerCommand(first, second)
        assertEquals(null, merged.update)
        assertEquals(2, merged.scroll)
    }

    @Test
    fun canMoveQueueItem_allowsFutureToFutureMoves() {
        assertTrue(canMoveQueueItem(from = 3, to = 2, currentIndex = 1, queueSize = 5))
        assertTrue(canMoveQueueItem(from = 2, to = 4, currentIndex = 1, queueSize = 5))
    }

    @Test
    fun canMoveQueueItem_blocksMoveOntoOrBeforeCurrentIndex() {
        assertFalse(canMoveQueueItem(from = 3, to = 1, currentIndex = 1, queueSize = 5))
        assertFalse(canMoveQueueItem(from = 3, to = 0, currentIndex = 1, queueSize = 5))
    }

    @Test
    fun canMoveQueueItem_blocksDraggingCurrentOrPastItems() {
        assertFalse(canMoveQueueItem(from = 1, to = 3, currentIndex = 1, queueSize = 5))
        assertFalse(canMoveQueueItem(from = 0, to = 3, currentIndex = 1, queueSize = 5))
    }

    @Test
    fun canMoveQueueItem_blocksSameOrOutOfBoundsIndices() {
        assertFalse(canMoveQueueItem(from = 2, to = 2, currentIndex = 1, queueSize = 5))
        assertFalse(canMoveQueueItem(from = -1, to = 2, currentIndex = 0, queueSize = 5))
        assertFalse(canMoveQueueItem(from = 2, to = 5, currentIndex = 0, queueSize = 5))
    }
}
