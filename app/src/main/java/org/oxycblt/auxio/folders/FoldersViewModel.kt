/*
 * Copyright (c) 2026 Auxio Project
 * FoldersViewModel.kt is part of Auxio.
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

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Song

@HiltViewModel
class FoldersViewModel
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
) : ViewModel(), MusicRepository.UpdateListener {
    private val libraryFlow = MutableStateFlow<Library?>(musicRepository.library)
    private val requestedLocation = MutableStateFlow<FolderLocation?>(null)
    private val storageLabel = context.getString(R.string.lbl_folders_storage)

    val state: StateFlow<FolderViewState<Song>> =
        combine(libraryFlow, requestedLocation) { library, requested ->
                val entries =
                    library?.songs?.map { song ->
                        SongEntry(
                            item = song,
                            volumeKey = song.path.volume.stableKey(),
                            volumeLabel = song.path.volume.resolveName(context),
                            segments = song.path.directory.components.components,
                            sortKey = song.name.raw.lowercase(),
                        )
                    } ?: emptyList()
                FolderTreeBuilder.build(entries, requested, storageLabel)
            }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue =
                    FolderViewState(
                        currentLocation = null,
                        rootLocation = null,
                        breadcrumb = storageLabel,
                        canNavigateUp = false,
                        folders = emptyList(),
                        directSongs = emptyList(),
                        allSongsRecursive = emptyList(),
                    ),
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

    fun openFolder(location: FolderLocation) {
        requestedLocation.value = location
    }

    fun navigateUp(): Boolean {
        val currentState = state.value
        if (!currentState.canNavigateUp) return false
        requestedLocation.value =
            FolderTreeBuilder.navigateUp(currentState.currentLocation, currentState.rootLocation)
        return true
    }
}
