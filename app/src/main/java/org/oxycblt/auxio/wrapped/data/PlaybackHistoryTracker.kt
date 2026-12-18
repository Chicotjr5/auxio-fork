/*
 * Copyright (c) 2026 Auxio Project
 * PlaybackHistoryTracker.kt is part of Auxio.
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

import android.os.SystemClock
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.playback.state.QueueChange
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

/**
 * Tracks real playback duration per song using a monotonic clock and persists qualifying
 * [ListeningEvent]s to [ListeningHistoryRepository].
 */
class PlaybackHistoryTracker(
    private val playbackManager: PlaybackStateManager,
    private val historyRepository: ListeningHistoryRepository,
    private val isTrackingAllowed: (Song) -> Boolean = { true },
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PlaybackStateManager.Listener {
    class Factory
    @Inject
    constructor(
        private val playbackManager: PlaybackStateManager,
        private val historyRepository: ListeningHistoryRepository,
        private val wrappedSettings: WrappedSettings,
    ) {
        fun create(): PlaybackHistoryTracker =
            PlaybackHistoryTracker(
                playbackManager = playbackManager,
                historyRepository = historyRepository,
                isTrackingAllowed = { song ->
                    !wrappedSettings.trackingPaused && !wrappedSettings.isExcluded(song)
                },
            )
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private var activeSong: Song? = null
    private var accumulatedMs: Long = 0L
    private var playingSinceElapsedMs: Long? = null
    private var maxObservedPositionMs: Long = 0L

    fun attach() {
        playbackManager.addListener(this)
    }

    fun release() {
        synchronized(this) {
            flushActiveLocked()
            activeSong = null
        }
        playbackManager.removeListener(this)
        scope.cancel()
    }

    override fun onNewPlayback(
        parent: MusicParent?,
        queue: List<Song>,
        index: Int,
        isShuffled: Boolean,
    ) {
        synchronized(this) { switchSongLocked(queue.getOrNull(index)) }
    }

    override fun onIndexMoved(index: Int) {
        synchronized(this) { switchSongLocked(playbackManager.currentSong) }
    }

    override fun onQueueChanged(queue: List<Song>, index: Int, change: QueueChange) {
        if (change.type == QueueChange.Type.SONG) {
            synchronized(this) { switchSongLocked(queue.getOrNull(index)) }
        }
    }

    override fun onProgressionChanged(progression: Progression) {
        synchronized(this) {
            val nowElapsed = elapsedRealtimeMs()
            val song = activeSong ?: playbackManager.currentSong?.also { activeSong = it }
            val currentPosMs = progression.calculateElapsedPositionMs()

            if (song != null) {
                val threshold = playThresholdMs(song.durationMs)
                if (
                    currentPosMs < REPEAT_LOOP_RESET_POS_MS &&
                        maxObservedPositionMs >= threshold &&
                        accumulatedMs + activeSegmentMsLocked(nowElapsed) >= MIN_TRACKED_MS
                ) {
                    // Detected a repeat-one or manual full rewind after a qualifying listen.
                    val wasPlaying = progression.isPlaying
                    flushActiveLocked(nowElapsed)
                    activeSong = song
                    maxObservedPositionMs = currentPosMs
                    playingSinceElapsedMs = if (wasPlaying) nowElapsed else null
                    return
                }
                if (currentPosMs > maxObservedPositionMs) {
                    maxObservedPositionMs = currentPosMs
                }
            }

            if (progression.isPlaying) {
                if (playingSinceElapsedMs == null) {
                    playingSinceElapsedMs = nowElapsed
                }
            } else {
                accumulateActiveSegmentLocked(nowElapsed)
            }
        }
    }

    override fun onSessionEnded() {
        synchronized(this) {
            flushActiveLocked()
            activeSong = null
        }
    }

    private fun switchSongLocked(nextSong: Song?) {
        val nowElapsed = elapsedRealtimeMs()
        val wasPlaying = playingSinceElapsedMs != null || playbackManager.progression.isPlaying
        if (activeSong?.uid != nextSong?.uid) {
            flushActiveLocked(nowElapsed, isSkipCandidate = nextSong != null)
            activeSong = nextSong
            accumulatedMs = 0L
            maxObservedPositionMs = 0L
            playingSinceElapsedMs = if (nextSong != null && wasPlaying) nowElapsed else null
        }
    }

    private fun accumulateActiveSegmentLocked(nowElapsed: Long) {
        val startedAt = playingSinceElapsedMs ?: return
        val delta = (nowElapsed - startedAt).coerceAtLeast(0L)
        accumulatedMs += delta
        playingSinceElapsedMs = null
    }

    private fun activeSegmentMsLocked(nowElapsed: Long): Long {
        val startedAt = playingSinceElapsedMs ?: return 0L
        return (nowElapsed - startedAt).coerceAtLeast(0L)
    }

    private fun flushActiveLocked(
        nowElapsed: Long = elapsedRealtimeMs(),
        isSkipCandidate: Boolean = false,
    ) {
        accumulateActiveSegmentLocked(nowElapsed)
        val song = activeSong
        val totalMs = accumulatedMs
        val observedMaxPosMs = maxObservedPositionMs
        accumulatedMs = 0L
        maxObservedPositionMs = 0L
        playingSinceElapsedMs = null

        if (song == null || !isTrackingAllowed(song)) {
            return
        }

        val meetsMinTracked = totalMs >= MIN_TRACKED_MS
        val countedPlay = meetsMinTracked && totalMs >= playThresholdMs(song.durationMs)
        val reachedNearEnd =
            song.durationMs > 0L &&
                observedMaxPosMs >= (song.durationMs - NATURAL_END_MARGIN_MS).coerceAtLeast(0L)
        val isSkipped = isSkipCandidate && !countedPlay && !reachedNearEnd && totalMs >= MIN_SKIP_MS
        if (!meetsMinTracked && !isSkipped) {
            return
        }

        val recordedMs = if (meetsMinTracked) totalMs else 0L
        val event =
            ListeningEvent(
                songUid = song.uid,
                playedAtMs = wallClockMs(),
                listenedMs = recordedMs,
                countedPlay = countedPlay,
                songTitleSnapshot = song.name.raw,
                artistNameSnapshot =
                    song.artists.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(", "),
                albumNameSnapshot = (song.album.name as? Name.Known)?.raw ?: "",
                skipped = isSkipped,
            )

        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { historyRepository.recordEvent(event) }
        }
    }

    companion object {
        const val MIN_SKIP_MS = 500L
        const val MIN_TRACKED_MS = 5_000L
        const val PLAY_THRESHOLD_MS = 30_000L
        private const val NATURAL_END_MARGIN_MS = 5_000L
        private const val REPEAT_LOOP_RESET_POS_MS = 3_000L

        fun playThresholdMs(durationMs: Long): Long =
            if (durationMs <= 0L) {
                PLAY_THRESHOLD_MS
            } else {
                minOf(PLAY_THRESHOLD_MS, (durationMs / 2L).coerceAtLeast(MIN_TRACKED_MS))
            }
    }
}
