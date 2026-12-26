/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistViewModel.kt is part of Auxio.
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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.wrapped.data.ListeningHistoryRepository
import org.oxycblt.musikr.Library

@HiltViewModel
class SmartPlaylistViewModel
@Inject
constructor(
    private val musicRepository: MusicRepository,
    favoritesRepository: FavoritesRepository,
    historyRepository: ListeningHistoryRepository,
) : ViewModel(), MusicRepository.UpdateListener {
    private val libraryFlow = MutableStateFlow<Library?>(musicRepository.library)

    val smartPlaylists: StateFlow<List<SmartPlaylist>> =
        combine(
                libraryFlow,
                favoritesRepository.favoriteAddedMs,
                historyRepository.observeAllSongStats(),
                historyRepository.observeAllSkipCounts(),
            ) { library, favorites, stats, skipCounts ->
                val songs = library?.songs ?: emptyList()
                SmartPlaylistCalculator.computeAll(
                    songs = songs,
                    favoriteAddedMs = favorites,
                    stats = stats,
                    skipCounts = skipCounts,
                )
            }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = emptyList(),
            )

    val rediscoverItems: StateFlow<List<RediscoverItem>> =
        combine(libraryFlow, historyRepository.observeAllSongStats()) { library, stats ->
                if (library == null) {
                    emptyList()
                } else {
                    RediscoverCalculator.compute(
                        playlists = library.playlists,
                        songs = library.songs,
                        statsByUid = stats.associateBy { it.songUid },
                    )
                }
            }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = emptyList(),
            )

    init {
        musicRepository.addUpdateListener(this)
    }

    override fun onCleared() {
        musicRepository.removeUpdateListener(this)
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        libraryFlow.value = musicRepository.library
    }

    fun find(type: SmartPlaylistType): SmartPlaylist =
        smartPlaylists.value.firstOrNull { it.type == type } ?: SmartPlaylist(type, emptyList())
}
