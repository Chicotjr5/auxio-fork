/*
 * Copyright (c) 2021 Auxio Project
 * SongListFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home.list

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import dagger.hilt.android.AndroidEntryPoint
import java.util.Calendar
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentHomeListBinding
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.home.tabs.HomeTab
import org.oxycblt.auxio.list.ListFragment
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.SelectableListListener
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.recycler.FastScrollRecyclerView
import org.oxycblt.auxio.list.recycler.SongGridViewHolder
import org.oxycblt.auxio.list.recycler.SongViewHolder
import org.oxycblt.auxio.list.recycler.SwipeToQueueCallback
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.formatDurationMsPopup
import org.oxycblt.auxio.smart.FavoritesRepository
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

/**
 * A [ListFragment] that shows a list of [Song]s.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class SongListFragment :
    ListFragment<Song, FragmentHomeListBinding>(),
    FastScrollRecyclerView.PopupProvider,
    FastScrollRecyclerView.Listener {
    private val homeModel: HomeViewModel by activityViewModels()
    override val listModel: ListViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()
    @Inject lateinit var favoritesRepository: FavoritesRepository
    private val songAdapter = SongAdapter(this)
    private var swipeHelper: ItemTouchHelper? = null
    private var baseSpanCount = 1

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentHomeListBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentHomeListBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.homeRecycler.apply {
            id = R.id.home_song_recycler
            baseSpanCount = (layoutManager as? GridLayoutManager)?.spanCount ?: 1
            adapter = songAdapter
            popupProvider = this@SongListFragment
            listener = this@SongListFragment
        }
        swipeHelper =
            SwipeToQueueCallback.attach(
                recyclerView = binding.homeRecycler,
                songForPosition = { pos -> songAdapter.currentList.getOrNull(pos) },
                canSwipe = { !songAdapter.isGridMode && listModel.selected.value.isEmpty() },
                onPlayNext = { song ->
                    playbackModel.playNext(song)
                    context?.showToast(R.string.lng_play_next_added)
                },
                onAddToQueue = { song ->
                    playbackModel.addToQueue(song)
                    context?.showToast(R.string.lng_queue_added)
                },
            )

        binding.homeNoMusicPlaceholder.apply {
            setImageResource(R.drawable.ic_song_48)
            contentDescription = getString(R.string.lbl_songs)
        }
        binding.homeNoMusicMsg.text = getString(R.string.lng_empty_songs)

        binding.homeNoMusicAction.setOnClickListener { homeModel.startChooseMusicLocations() }

        collectImmediately(homeModel.songList, ::updateSongs)
        collectImmediately(homeModel.gridColumns, ::updateGridMode)
        collectImmediately(homeModel.empty, musicModel.indexingState, ::updateNoMusicIndicator)
        collectImmediately(listModel.selected, ::updateSelection)
        collectImmediately(favoritesRepository.favoriteAddedMs) { favs ->
            songAdapter.setFavorites(favs.keys)
        }
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
    }

    override fun onDestroyBinding(binding: FragmentHomeListBinding) {
        super.onDestroyBinding(binding)
        swipeHelper?.attachToRecyclerView(null)
        swipeHelper = null
        binding.homeRecycler.apply {
            adapter = null
            popupProvider = null
            listener = null
        }
    }

    override fun getPopupData(pos: Int): FastScrollRecyclerView.PopupProvider.PopupData? {
        val song = homeModel.songList.value.getOrNull(pos) ?: return null
        // Change how we display the popup depending on the current sort mode.
        // Note: We don't use the more correct individual artist name here, as sorts are largely
        // based off the names of the parent objects and not the child objects.
        return when (homeModel.songSort.mode) {
            // Name -> Use name
            is Sort.Mode.ByName ->
                FastScrollRecyclerView.PopupProvider.PopupData(song.name.thumb() ?: "?")

            // Artist -> Use name of first artist
            is Sort.Mode.ByArtist ->
                FastScrollRecyclerView.PopupProvider.PopupData(
                    song.album.artists[0].name.thumb() ?: "?",
                )

            // Album -> Use Album Name
            is Sort.Mode.ByAlbum ->
                FastScrollRecyclerView.PopupProvider.PopupData(song.album.name.thumb() ?: "?")

            // Date -> Use song first, *then* year of the range minimum
            is Sort.Mode.ByDate -> {
                val year = (song.date?.year ?: song.album.dates?.min?.year) ?: return null
                FastScrollRecyclerView.PopupProvider.PopupData(getString(R.string.fmt_number, year))
            }

            // Duration -> Use compact bucket duration
            is Sort.Mode.ByDuration ->
                FastScrollRecyclerView.PopupProvider.PopupData(
                    song.durationMs.formatDurationMsPopup(),
                )

            // Last added -> Use year
            is Sort.Mode.ByDateAdded -> {
                val calendar = Calendar.getInstance()
                calendar.timeInMillis = song.addedMs
                FastScrollRecyclerView.PopupProvider.PopupData(
                    getString(R.string.fmt_number, calendar.get(Calendar.YEAR)),
                )
            }

            // Unsupported sort, error gracefully
            else -> null
        }
    }

    override fun onFastScrollingChanged(isFastScrolling: Boolean) {
        homeModel.setFastScrolling(isFastScrolling)
    }

    override fun onRealClick(item: Song) {
        playbackModel.play(item, homeModel.playWith)
    }

    override fun onOpenMenu(item: Song) {
        listModel.openMenu(R.menu.song, item, homeModel.playWith)
    }

    private fun updateSongs(songs: List<Song>) {
        songAdapter.update(songs, homeModel.songInstructions.consume())
    }

    private fun updateGridMode(gridColumns: Map<HomeTab, Int>) {
        val cols = gridColumns[HomeTab.SONGS] ?: 0
        val isGrid = cols >= 2
        val targetSpan = if (isGrid) cols else baseSpanCount
        val binding = requireBinding()
        val lm = binding.homeRecycler.layoutManager as? GridLayoutManager
        val viewTypeChanged = songAdapter.isGridMode != isGrid
        val spanChanged = lm != null && lm.spanCount != targetSpan
        if (!viewTypeChanged && !spanChanged) return
        songAdapter.isGridMode = isGrid
        lm?.spanCount = targetSpan
        if (viewTypeChanged) {
            binding.homeRecycler.recycledViewPool.clear()
            songAdapter.notifyDataSetChanged()
        } else {
            binding.homeRecycler.requestLayout()
            songAdapter.notifyItemRangeChanged(0, songAdapter.itemCount)
        }
    }

    private fun updateNoMusicIndicator(empty: Boolean, indexingState: IndexingState?) {
        val binding = requireBinding()
        binding.homeRecycler.isInvisible = empty
        binding.homeNoMusic.isInvisible = !empty
        binding.homeNoMusicAction.isVisible =
            indexingState == null || (empty && indexingState is IndexingState.Completed)
    }

    private fun updateSelection(selection: List<Music>) {
        songAdapter.setSelected(selection.filterIsInstanceTo(mutableSetOf()))
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        // Only indicate playback that is from all songs
        songAdapter.setPlaying(song.takeIf { parent == null }, isPlaying)
    }

    /**
     * A [SelectionIndicatorAdapter] that shows a list of [Song]s using [SongViewHolder].
     *
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    private class SongAdapter(private val listener: SelectableListListener<Song>) :
        SelectionIndicatorAdapter<Song, SelectionIndicatorAdapter.ViewHolder>(
            SongViewHolder.DIFF_CALLBACK,
        ) {
        var isGridMode: Boolean = false

        override fun getItemViewType(position: Int): Int =
            if (isGridMode) SongGridViewHolder.VIEW_TYPE else SongViewHolder.VIEW_TYPE

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): SelectionIndicatorAdapter.ViewHolder =
            if (viewType == SongGridViewHolder.VIEW_TYPE) {
                SongGridViewHolder.from(parent)
            } else {
                SongViewHolder.from(parent)
            }

        override fun onBindViewHolder(holder: SelectionIndicatorAdapter.ViewHolder, position: Int) {
            val song = getItem(position)
            when (holder) {
                is SongGridViewHolder -> holder.bind(song, listener)
                is SongViewHolder -> holder.bind(song, listener)
            }
        }
    }
}
