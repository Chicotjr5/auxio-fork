/*
 * Copyright (c) 2026 Auxio Project
 * SleepTimerManager.kt is part of Auxio.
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

import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.oxycblt.auxio.playback.state.PlaybackStateManager

sealed interface SleepTimerState {
    data object Inactive : SleepTimerState

    data class Countdown(val remainingMs: Long, val fadeOut: Boolean) : SleepTimerState

    data object EndOfTrack : SleepTimerState
}

@Singleton
class SleepTimerManager
private constructor(
    private val playbackManager: PlaybackStateManager,
    private val elapsedRealtimeMs: () -> Long,
    dispatcher: CoroutineDispatcher,
) : PlaybackStateManager.Listener {
    @Inject
    constructor(
        playbackManager: PlaybackStateManager,
    ) : this(playbackManager, { SystemClock.elapsedRealtime() }, Dispatchers.Main)

    internal constructor(
        playbackManager: PlaybackStateManager,
        elapsedRealtimeMs: () -> Long,
        dispatcher: CoroutineDispatcher,
        @Suppress("UNUSED_PARAMETER") testMarker: Boolean,
    ) : this(playbackManager, elapsedRealtimeMs, dispatcher)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var timerJob: Job? = null
    private var listenerRegistered = false

    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Inactive)
    val state: StateFlow<SleepTimerState> = _state

    private val _volumeMultiplier = MutableStateFlow(1f)
    val volumeMultiplier: StateFlow<Float> = _volumeMultiplier

    val isFadingOut: Boolean
        get() = _volumeMultiplier.value < 1f

    fun startCountdown(durationMs: Long, fadeOut: Boolean = true) {
        if (durationMs <= 0L) {
            cancel()
            return
        }
        cancelInternal()
        val endElapsedMs = elapsedRealtimeMs() + durationMs
        _state.value = SleepTimerState.Countdown(durationMs, fadeOut)
        _volumeMultiplier.value = 1f

        timerJob = scope.launch {
            while (true) {
                val remaining = (endElapsedMs - elapsedRealtimeMs()).coerceAtLeast(0L)
                if (remaining <= 0L) {
                    playbackManager.playing(false)
                    _state.value = SleepTimerState.Inactive
                    _volumeMultiplier.value = 1f
                    break
                }
                _state.value = SleepTimerState.Countdown(remaining, fadeOut)
                _volumeMultiplier.value =
                    if (fadeOut && remaining < FADE_OUT_MS) {
                        (remaining.toFloat() / FADE_OUT_MS.toFloat()).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                val tickMs =
                    if (fadeOut && remaining <= FADE_OUT_MS + TICK_NORMAL_MS) {
                        TICK_FADE_MS
                    } else {
                        TICK_NORMAL_MS
                    }
                delay(minOf(tickMs, remaining))
            }
        }
    }

    fun startEndOfTrack() {
        cancelInternal()
        if (!listenerRegistered) {
            playbackManager.addListener(this)
            listenerRegistered = true
        }
        _state.value = SleepTimerState.EndOfTrack
        _volumeMultiplier.value = 1f
    }

    fun cancel() {
        cancelInternal()
        _state.value = SleepTimerState.Inactive
        _volumeMultiplier.value = 1f
    }

    override fun onIndexMoved(index: Int) {
        if (_state.value is SleepTimerState.EndOfTrack) {
            playbackManager.playing(false)
            cancel()
        }
    }

    override fun onSessionEnded() {
        if (_state.value !is SleepTimerState.Inactive) {
            cancel()
        }
    }

    private fun cancelInternal() {
        timerJob?.cancel()
        timerJob = null
        if (listenerRegistered) {
            playbackManager.removeListener(this)
            listenerRegistered = false
        }
    }

    companion object {
        const val FADE_OUT_MS = 10_000L
        private const val TICK_NORMAL_MS = 500L
        private const val TICK_FADE_MS = 200L
    }
}
