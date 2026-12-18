/*
 * Copyright (c) 2021 Auxio Project
 * SearchViewModel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.smart.FavoritesRepository
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * An [ViewModel] that keeps performs search operations and tracks their results.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@HiltViewModel
class SearchViewModel
@Inject
constructor(
    private val musicRepository: MusicRepository,
    private val searchEngine: SearchEngine,
    private val searchSettings: SearchSettings,
    private val playbackSettings: PlaybackSettings,
    private val favoritesRepository: FavoritesRepository,
) : ViewModel(), MusicRepository.UpdateListener {
    private var lastQuery: String? = null
    private var currentSearchJob: Job? = null

    /** The results of the last [search] call, if any. */
    val searchResults: StateFlow<List<Item>>
        field = MutableStateFlow(listOf<Item>())

    val recentQueries: StateFlow<List<String>>
        field = MutableStateFlow(searchSettings.recentQueries)

    val onlyFavorites: StateFlow<Boolean>
        field = MutableStateFlow(searchSettings.onlyFavorites)

    /** The [PlaySong] instructions to use when playing a [Song]. */
    val playWith
        get() = playbackSettings.playInListWith

    init {
        musicRepository.addUpdateListener(this)
    }

    override fun onCleared() {
        musicRepository.removeUpdateListener(this)
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.deviceLibrary || changes.userLibrary) {
            L.d("Music changed, re-searching library")
            search(lastQuery)
        }
    }

    /**
     * Asynchronously search the music library. Results will be pushed to [searchResults]. Will
     * cancel any previous search operations started prior.
     *
     * @param query The query to search the music library for.
     */
    fun search(query: String?) {
        // Cancel the previous background search.
        currentSearchJob?.cancel()
        lastQuery = query

        val library = musicRepository.library
        if (query.isNullOrEmpty() || library == null) {
            L.d("Cannot search for the current query, aborting")
            searchResults.value = listOf()
            return
        }

        // Searching is time-consuming, so do it in the background.
        L.d("Searching music library for $query")
        currentSearchJob =
            viewModelScope.launch(Dispatchers.Default) {
                searchResults.value = searchImpl(library, query).also { yield() }
            }
    }

    private suspend fun searchImpl(library: Library, query: String): List<Item> {
        val filters = searchSettings.filters
        val favoritesOnly = onlyFavorites.value
        val favUids = favoritesRepository.favoriteAddedMs.value.keys

        val sourceSongs =
            if (favoritesOnly) library.songs.filter { it.uid in favUids } else library.songs
        val sourceAlbums =
            if (favoritesOnly) library.albums.filter { it.songs.any { s -> s.uid in favUids } }
            else library.albums
        val sourceArtists =
            if (favoritesOnly) library.artists.filter { it.songs.any { s -> s.uid in favUids } }
            else library.artists
        val sourceGenres =
            if (favoritesOnly) library.genres.filter { it.songs.any { s -> s.uid in favUids } }
            else library.genres
        val sourcePlaylists =
            if (favoritesOnly) library.playlists.filter { it.songs.any { s -> s.uid in favUids } }
            else library.playlists

        val items =
            if (!filters.isEmpty()) {
                SearchEngine.Items(
                    songs = if (MusicType.SONGS in filters) sourceSongs else null,
                    albums = if (MusicType.ALBUMS in filters) sourceAlbums else null,
                    artists = if (MusicType.ARTISTS in filters) sourceArtists else null,
                    genres = if (MusicType.GENRES in filters) sourceGenres else null,
                    playlists = if (MusicType.PLAYLISTS in filters) sourcePlaylists else null,
                )
            } else {
                SearchEngine.Items(
                    songs = sourceSongs,
                    albums = sourceAlbums,
                    artists = sourceArtists,
                    genres = sourceGenres,
                    playlists = sourcePlaylists,
                )
            }

        val results = searchEngine.search(items, query)

        return buildList {
            results.artists?.let {
                L.d("Adding ${it.size} artists to search results")
                val header = BasicHeader(R.string.lbl_artists)
                add(header)
                addAll(SORT.artists(it))
            }
            results.albums?.let {
                L.d("Adding ${it.size} albums to search results")
                val header = BasicHeader(R.string.lbl_albums)
                if (isNotEmpty()) {
                    add(PlainDivider(header))
                }

                add(header)
                addAll(SORT.albums(it))
            }
            results.playlists?.let {
                L.d("Adding ${it.size} playlists to search results")
                val header = BasicHeader(R.string.lbl_playlists)
                if (isNotEmpty()) {
                    add(PlainDivider(header))
                }

                add(header)
                addAll(SORT.playlists(it))
            }
            results.genres?.let {
                L.d("Adding ${it.size} genres to search results")
                val header = BasicHeader(R.string.lbl_genres)
                if (isNotEmpty()) {
                    add(PlainDivider(header))
                }

                add(header)
                addAll(SORT.genres(it))
            }
            results.songs?.let {
                L.d("Adding ${it.size} songs to search results")
                val header = BasicHeader(R.string.lbl_songs)
                if (isNotEmpty()) {
                    add(PlainDivider(header))
                }

                add(header)
                addAll(SORT.songs(it))
            }
        }
    }

    /** The current filters used for search. */
    val filters: Set<MusicType>
        get() = searchSettings.filters

    /**
     * Update the filters used by search. Will trigger a research.
     *
     * @param filters The new filters to use.
     */
    fun updateFilters(filters: Set<MusicType>) {
        if (searchSettings.filters == filters) return
        searchSettings.filters = filters
        search(lastQuery)
    }

    fun setOnlyFavorites(enabled: Boolean) {
        if (onlyFavorites.value == enabled) return
        searchSettings.onlyFavorites = enabled
        onlyFavorites.value = enabled
        search(lastQuery)
    }

    fun saveRecentQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        val updated = buildList {
            add(trimmed)
            addAll(searchSettings.recentQueries.filterNot { it.equals(trimmed, true) })
        }
            .take(MAX_RECENT)
        searchSettings.recentQueries = updated
        recentQueries.value = searchSettings.recentQueries
    }

    fun removeRecentQuery(query: String) {
        val updated = searchSettings.recentQueries.filterNot { it == query }
        searchSettings.recentQueries = updated
        recentQueries.value = searchSettings.recentQueries
    }

    fun clearRecentQueries() {
        searchSettings.recentQueries = emptyList()
        recentQueries.value = emptyList()
    }

    private companion object {
        const val MAX_RECENT = 10
        val SORT = Sort(Sort.Mode.ByName, Sort.Direction.ASCENDING)
    }
}
