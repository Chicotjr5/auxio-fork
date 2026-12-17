/*
 * Copyright (c) 2026 Auxio Project
 * SleepTimerManagerTest.kt is part of Auxio.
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

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.state.PlaybackStateHolder
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.state.StateAck
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerManagerTest {
    private class StubPlaybackManager : PlaybackStateManager {
        override var progression: Progression = Progression.nil()
        override var repeatMode: RepeatMode = RepeatMode.NONE
        override var parent: MusicParent? = null
        override var currentSong: Song? = null
        override var queue: List<Song> = emptyList()
        override var index: Int = -1
        override val isShuffled: Boolean = false
        override val currentAudioSessionId: Int? = null

        val playingCalls = mutableListOf<Boolean>()
        val listeners = mutableListOf<PlaybackStateManager.Listener>()

        override fun addListener(listener: PlaybackStateManager.Listener) {
            listeners += listener
        }

        override fun removeListener(listener: PlaybackStateManager.Listener) {
            listeners -= listener
        }

        override fun playing(isPlaying: Boolean) {
            playingCalls += isPlaying
        }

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
    fun countdown_fadesVolumeAndPausesOnExpiry() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mgr = StubPlaybackManager()
        val timer =
            SleepTimerManager(
                playbackManager = mgr,
                elapsedRealtimeMs = { testScheduler.currentTime },
                dispatcher = dispatcher,
                testMarker = true,
            )

        timer.startCountdown(durationMs = 15_000L, fadeOut = true)
        assertTrue(timer.state.value is SleepTimerState.Countdown)

        advanceTimeBy(10_000L)
        assertTrue(timer.volumeMultiplier.value < 1f)
        assertEquals(0, mgr.playingCalls.size)

        advanceTimeBy(6_000L)
        assertEquals(listOf(false), mgr.playingCalls)
        assertEquals(SleepTimerState.Inactive, timer.state.value)
        assertEquals(1f, timer.volumeMultiplier.value)
    }

    @Test
    fun endOfTrack_pausesOnIndexMoved() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mgr = StubPlaybackManager()
        val timer =
            SleepTimerManager(
                playbackManager = mgr,
                elapsedRealtimeMs = { testScheduler.currentTime },
                dispatcher = dispatcher,
                testMarker = true,
            )

        timer.startEndOfTrack()
        assertEquals(SleepTimerState.EndOfTrack, timer.state.value)
        assertEquals(1, mgr.listeners.size)

        mgr.listeners.toList().forEach { it.onIndexMoved(1) }

        assertEquals(listOf(false), mgr.playingCalls)
        assertEquals(SleepTimerState.Inactive, timer.state.value)
        assertEquals(0, mgr.listeners.size)
    }
}
