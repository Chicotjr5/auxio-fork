/*
 * Copyright (c) 2026 Auxio Project
 * WrappedViewModel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.smart.FavoritesRepository
import org.oxycblt.auxio.wrapped.data.HistoryPortability
import org.oxycblt.auxio.wrapped.data.ImportResult
import org.oxycblt.auxio.wrapped.data.ListeningHistoryRepository
import org.oxycblt.auxio.wrapped.data.WrappedSettings
import org.oxycblt.auxio.wrapped.domain.RecentListeningItem
import org.oxycblt.auxio.wrapped.domain.WrappedCalculator
import org.oxycblt.auxio.wrapped.domain.WrappedPeriod
import org.oxycblt.auxio.wrapped.domain.WrappedSummary
import org.oxycblt.auxio.wrapped.domain.previousPeriod
import org.oxycblt.auxio.wrapped.domain.resolve
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class WrappedViewModel
@Inject
constructor(
    private val historyRepository: ListeningHistoryRepository,
    private val musicRepository: MusicRepository,
    private val wrappedSettings: WrappedSettings,
    private val favoritesRepository: FavoritesRepository,
) : ViewModel(), MusicRepository.UpdateListener, WrappedSettings.Listener {
    private val libraryFlow = MutableStateFlow<Library?>(musicRepository.library)

    private val _selectedPeriod = MutableStateFlow<WrappedPeriod>(WrappedPeriod.ThisWeek)
    val selectedPeriod: StateFlow<WrappedPeriod> = _selectedPeriod

    private val _trackingPaused = MutableStateFlow(wrappedSettings.trackingPaused)
    val trackingPaused: StateFlow<Boolean> = _trackingPaused

    private val _excludedGenres = MutableStateFlow(wrappedSettings.excludedGenres)
    val excludedGenres: StateFlow<Set<String>> = _excludedGenres

    private val _excludedFolders = MutableStateFlow(wrappedSettings.excludedFolders)
    val excludedFolders: StateFlow<Set<String>> = _excludedFolders

    val summary: StateFlow<WrappedSummary> =
        _selectedPeriod
            .flatMapLatest { period ->
                val resolved = period.resolve()
                val prevResolved = resolved.previousPeriod(period)
                val prevFlow =
                    if (prevResolved != null) {
                        historyRepository.observeInRange(
                            prevResolved.startInclusiveMs,
                            prevResolved.endExclusiveMs,
                        )
                    } else {
                        flowOf(emptyList())
                    }
                combine(
                    historyRepository.observeInRange(
                        resolved.startInclusiveMs,
                        resolved.endExclusiveMs,
                    ),
                    prevFlow,
                    historyRepository.observeFirstEventMs(),
                    libraryFlow,
                ) { events, prevEvents, firstEventMs, library ->
                    WrappedCalculator.calculate(
                        events = events,
                        library = library,
                        period = period,
                        resolvedRange = resolved,
                        firstEventMs = firstEventMs,
                        previousEvents = prevEvents,
                    )
                }
            }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue =
                    WrappedSummary.empty(
                        WrappedPeriod.ThisWeek,
                        WrappedPeriod.ThisWeek.resolve(),
                    ),
            )

    val recentItems: StateFlow<List<RecentListeningItem>> =
        combine(historyRepository.observeRecent(RECENT_LIMIT), libraryFlow) { events, library ->
                events.map { event ->
                    RecentListeningItem(event = event, song = library?.findSong(event.songUid))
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
        wrappedSettings.registerListener(this)
    }

    override fun onCleared() {
        musicRepository.removeUpdateListener(this)
        wrappedSettings.unregisterListener(this)
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        libraryFlow.value = musicRepository.library
    }

    override fun onWrappedSettingsChanged() {
        _trackingPaused.value = wrappedSettings.trackingPaused
        _excludedGenres.value = wrappedSettings.excludedGenres
        _excludedFolders.value = wrappedSettings.excludedFolders
    }

    fun selectPeriod(period: WrappedPeriod) {
        _selectedPeriod.value = period
    }

    fun selectCustomRange(startDate: LocalDate, endDate: LocalDate) {
        _selectedPeriod.value = WrappedPeriod.Custom(startDate, endDate).normalized()
    }

    fun topSongsForPlaylist(): List<Song> = summary.value.topSongs.map { it.song }

    fun setTrackingPaused(paused: Boolean) {
        wrappedSettings.trackingPaused = paused
        _trackingPaused.value = paused
    }

    fun setExcludedGenres(genres: Set<String>) {
        wrappedSettings.excludedGenres = genres
        _excludedGenres.value = wrappedSettings.excludedGenres
    }

    fun setExcludedFolders(folders: Set<String>) {
        wrappedSettings.excludedFolders = folders
        _excludedFolders.value = wrappedSettings.excludedFolders
    }

    fun availableGenres(): List<String> =
        libraryFlow.value
            ?.genres
            ?.mapNotNull { (it.name as? Name.Known)?.raw?.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinctBy { it.lowercase() }
            ?.sortedBy { it.lowercase() } ?: emptyList()

    fun availableFolders(): List<String> =
        libraryFlow.value
            ?.songs
            ?.map { it.path.directory.components.toString() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.sorted() ?: emptyList()

    fun deleteEvent(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { historyRepository.deleteEvent(id) }
    }

    fun clearAllHistory() {
        viewModelScope.launch(Dispatchers.IO) { historyRepository.clearAll() }
    }

    suspend fun buildExportJson(): String =
        withContext(Dispatchers.IO) {
            HistoryPortability.exportJson(
                events = historyRepository.getAllEvents(),
                favorites = favoritesRepository.favoriteAddedMs.value,
            )
        }

    suspend fun buildExportCsv(): String =
        withContext(Dispatchers.IO) {
            HistoryPortability.exportCsv(historyRepository.getAllEvents())
        }

    suspend fun importHistory(rawText: String): ImportResult {
        val songs = libraryFlow.value?.songs ?: emptyList()
        val parsed =
            withContext(Dispatchers.Default) { HistoryPortability.parseImport(rawText, songs) }
        return withContext(Dispatchers.IO) {
            val existingKeys = historyRepository.getDeduplicationKeys().toHashSet()
            val (toInsert, skippedDupes) =
                HistoryPortability.deduplicate(parsed.events, existingKeys)
            toInsert.chunked(IMPORT_BATCH_SIZE).forEach { batch ->
                historyRepository.recordEvents(batch)
            }
            val importedFavorites =
                if (parsed.favorites.isNotEmpty()) {
                    favoritesRepository.importFavorites(parsed.favorites)
                } else {
                    0
                }
            ImportResult(
                imported = toInsert.size,
                skippedDuplicates = skippedDupes,
                skippedInvalid = parsed.skippedInvalid,
                matchedInLibrary = parsed.matchedInLibrary,
                importedFavorites = importedFavorites,
            )
        }
    }

    private companion object {
        const val RECENT_LIMIT = 50
        const val IMPORT_BATCH_SIZE = 500
    }
}
