/*
 * Copyright (c) 2026 Auxio Project
 * PlaybackHistoryTrackerTest.kt is part of Auxio.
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

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.state.PlaybackStateHolder
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.state.StateAck
import org.oxycblt.auxio.wrapped.WrappedTestFixtures
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackHistoryTrackerTest {
    private class FakeHistoryRepo : ListeningHistoryRepository {
        val recorded = mutableListOf<ListeningEvent>()

        override suspend fun recordEvent(event: ListeningEvent) {
            recorded += event
        }

        override fun observeInRange(startMs: Long, endMs: Long): Flow<List<ListeningEvent>> =
            flowOf(recorded)

        override fun observeFirstEventMs(): Flow<Long?> =
            flowOf(recorded.minOfOrNull { it.playedAtMs })

        override suspend fun recordEvents(events: List<ListeningEvent>) {
            recorded += events
        }

        override suspend fun getAllEvents(): List<ListeningEvent> = recorded.toList()

        override fun observeRecent(limit: Int): Flow<List<ListeningEvent>> =
            flowOf(recorded.sortedByDescending { it.playedAtMs }.take(limit))

        override suspend fun deleteEvent(id: Long) {
            recorded.removeAll { it.id == id }
        }

        override suspend fun clearAll() {
            recorded.clear()
        }

        override fun observeAllSongStats(): Flow<List<SongPlayStats>> = flowOf(emptyList())

        override fun observeSongStats(songUid: org.oxycblt.musikr.Music.UID): Flow<SongPlayStats?> =
            flowOf(null)

        override fun observeAllSkipCounts(): Flow<List<SongSkipCount>> = flowOf(emptyList())

        override fun observeSongSkipCount(songUid: org.oxycblt.musikr.Music.UID): Flow<Int> =
            flowOf(0)

        override suspend fun getDeduplicationKeys(): List<EventDedupKey> = recorded.map {
            EventDedupKey(it.playedAtMs, it.songUid, it.listenedMs)
        }
    }

    private class FakePlaybackManager : PlaybackStateManager {
        override var progression: Progression = Progression.nil()
        override var repeatMode: RepeatMode = RepeatMode.NONE
        override var parent: MusicParent? = null
        override var currentSong: Song? = null
        override var queue: List<Song> = emptyList()
        override var index: Int = -1
        override val isShuffled: Boolean = false
        override val currentAudioSessionId: Int? = null

        override fun addListener(listener: PlaybackStateManager.Listener) {}

        override fun removeListener(listener: PlaybackStateManager.Listener) {}

        override fun registerStateHolder(stateHolder: PlaybackStateHolder) {}

        override fun unregisterStateHolder(stateHolder: PlaybackStateHolder) {}

        override fun play(command: PlaybackCommand) {}

        override fun next() {}

        override fun prev() {}

        override fun goto(index: Int) {}

        override fun playNext(songs: List<Song>) {}

        override fun addToQueue(songs: List<Song>) {}

        override fun moveQueueItem(src: Int, dst: Int) {}

        override fun removeQueueItem(at: Int) {}

        override fun shuffled(shuffled: Boolean) {}

        override fun ack(stateHolder: PlaybackStateHolder, ack: StateAck) {}

        override fun playDeferred(action: DeferredPlayback) {}

        override fun requestAction(stateHolder: PlaybackStateHolder) {}

        override fun playing(isPlaying: Boolean) {}

        override fun repeatMode(repeatMode: RepeatMode) {}

        override fun seekTo(positionMs: Long) {}

        override fun endSession() {}

        override fun toSavedState(): PlaybackStateManager.SavedState? = null

        override fun applySavedState(
            savedState: PlaybackStateManager.SavedState,
            destructive: Boolean,
        ) {}
    }

    @Test
    fun excludesPauseTime_andCountsPlayAtThreshold() {
        var elapsed = 1_000L
        var wall = 100_000L
        val repo = FakeHistoryRepo()
        val mgr = FakePlaybackManager()
        val tracker =
            PlaybackHistoryTracker(
                playbackManager = mgr,
                historyRepository = repo,
                elapsedRealtimeMs = { elapsed },
                wallClockMs = { wall },
                ioDispatcher = UnconfinedTestDispatcher(),
            )

        val song1 = WrappedTestFixtures.fakeSong("Track 1", durationMs = 180_000L)
        val song2 = WrappedTestFixtures.fakeSong("Track 2", durationMs = 180_000L)

        mgr.currentSong = song1
        tracker.onNewPlayback(null, listOf(song1, song2), 0, false)
        tracker.onProgressionChanged(Progression.from(true, true, 0L))

        // Listen 20s, pause 60s, listen 15s -> 35s total (>= 30s threshold)
        elapsed += 20_000L
        tracker.onProgressionChanged(Progression.from(false, false, 20_000L))
        elapsed += 60_000L
        tracker.onProgressionChanged(Progression.from(true, true, 20_000L))
        elapsed += 15_000L

        mgr.currentSong = song2
        tracker.onIndexMoved(1)

        assertEquals(1, repo.recorded.size)
        assertEquals(35_000L, repo.recorded[0].listenedMs)
        assertTrue(repo.recorded[0].countedPlay)
    }

    @Test
    fun discardsQuickSkipUnderFiveSeconds_andHandlesShortSongHalfThreshold() {
        var elapsed = 0L
        val repo = FakeHistoryRepo()
        val mgr = FakePlaybackManager()
        val tracker =
            PlaybackHistoryTracker(
                playbackManager = mgr,
                historyRepository = repo,
                elapsedRealtimeMs = { elapsed },
                wallClockMs = { 500_000L },
                ioDispatcher = UnconfinedTestDispatcher(),
            )

        val quickSkip = WrappedTestFixtures.fakeSong("Skip", durationMs = 200_000L)
        val shortInterlude = WrappedTestFixtures.fakeSong("Interlude", durationMs = 20_000L)

        mgr.currentSong = quickSkip
        tracker.onNewPlayback(null, listOf(quickSkip, shortInterlude), 0, false)
        tracker.onProgressionChanged(Progression.from(true, true, 0L))
        elapsed += 3_000L // < 5s -> skip event with listenedMs = 0
        mgr.currentSong = shortInterlude
        tracker.onIndexMoved(1)
        assertEquals(1, repo.recorded.size)
        assertEquals(quickSkip.uid, repo.recorded[0].songUid)
        assertEquals(0L, repo.recorded[0].listenedMs)
        assertFalse(repo.recorded[0].countedPlay)
        assertTrue(repo.recorded[0].skipped)

        // Short 20s song: threshold is 10s (50%). Listen 11s -> countedPlay = true, not skipped
        elapsed += 11_000L
        tracker.onSessionEnded()

        assertEquals(2, repo.recorded.size)
        assertEquals(shortInterlude.uid, repo.recorded[1].songUid)
        assertEquals(11_000L, repo.recorded[1].listenedMs)
        assertTrue(repo.recorded[1].countedPlay)
        assertFalse(repo.recorded[1].skipped)

        // Partial listen (8s of 200s song) ended by session stop -> recorded time, not skipped
        mgr.currentSong = quickSkip
        tracker.onNewPlayback(null, listOf(quickSkip), 0, false)
        tracker.onProgressionChanged(Progression.from(true, true, 0L))
        elapsed += 8_000L
        tracker.release()

        assertEquals(3, repo.recorded.size)
        assertEquals(8_000L, repo.recorded[2].listenedMs)
        assertFalse(repo.recorded[2].countedPlay)
        assertFalse(repo.recorded[2].skipped)
    }

    @Test
    fun skipTracking_respectsMinDuration_partialSwitch_andNaturalEnd() {
        var elapsed = 0L
        val repo = FakeHistoryRepo()
        val mgr = FakePlaybackManager()
        val tracker =
            PlaybackHistoryTracker(
                playbackManager = mgr,
                historyRepository = repo,
                elapsedRealtimeMs = { elapsed },
                wallClockMs = { 500_000L },
                ioDispatcher = UnconfinedTestDispatcher(),
            )

        val song1 = WrappedTestFixtures.fakeSong("Song 1", durationMs = 200_000L)
        val song2 = WrappedTestFixtures.fakeSong("Song 2", durationMs = 200_000L)

        // < 500ms -> discarded completely
        mgr.currentSong = song1
        tracker.onNewPlayback(null, listOf(song1, song2), 0, false)
        tracker.onProgressionChanged(Progression.from(true, true, 0L))
        elapsed += 300L
        mgr.currentSong = song2
        tracker.onIndexMoved(1)
        assertEquals(0, repo.recorded.size)

        // Partial listen (8s of 200s) switched to next song -> listenedMs = 8000, skipped = true
        elapsed += 8_000L
        mgr.currentSong = song1
        tracker.onIndexMoved(0)
        assertEquals(1, repo.recorded.size)
        assertEquals(song2.uid, repo.recorded[0].songUid)
        assertEquals(8_000L, repo.recorded[0].listenedMs)
        assertFalse(repo.recorded[0].countedPlay)
        assertTrue(repo.recorded[0].skipped)

        // Seek near natural end (197s of 200s) after 2s -> not counted as skip, < 5s -> discarded
        tracker.onProgressionChanged(Progression.from(true, true, 197_000L))
        elapsed += 2_000L
        mgr.currentSong = song2
        tracker.onIndexMoved(1)
        assertEquals(1, repo.recorded.size)

        // Session ended after 2s -> not a skip
        elapsed += 2_000L
        tracker.onSessionEnded()
        assertEquals(1, repo.recorded.size)
    }

    @Test
    fun discardsListen_whenTrackingIsDisallowed() {
        var elapsed = 0L
        val repo = FakeHistoryRepo()
        val mgr = FakePlaybackManager()
        val tracker =
            PlaybackHistoryTracker(
                playbackManager = mgr,
                historyRepository = repo,
                isTrackingAllowed = { false },
                elapsedRealtimeMs = { elapsed },
                wallClockMs = { 500_000L },
                ioDispatcher = UnconfinedTestDispatcher(),
            )

        val song = WrappedTestFixtures.fakeSong("Excluded Song", durationMs = 200_000L)
        mgr.currentSong = song
        tracker.onNewPlayback(null, listOf(song), 0, false)
        tracker.onProgressionChanged(Progression.from(true, true, 0L))
        elapsed += 40_000L
        tracker.onSessionEnded()

        assertEquals(0, repo.recorded.size)
    }
}
