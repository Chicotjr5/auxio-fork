/*
 * Copyright (c) 2023 Auxio Project
 * PlaylistListFragment.kt is part of Auxio.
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
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentHomeListBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.home.HomeFragmentDirections
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.home.tabs.HomeTab
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.ListFragment
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.SelectableListListener
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.list.recycler.BasicHeaderViewHolder
import org.oxycblt.auxio.list.recycler.FastScrollRecyclerView
import org.oxycblt.auxio.list.recycler.PlaylistGridViewHolder
import org.oxycblt.auxio.list.recycler.PlaylistViewHolder
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.formatDurationMsPopup
import org.oxycblt.auxio.smart.CollapsibleHeader
import org.oxycblt.auxio.smart.RediscoverCarouselAdapter
import org.oxycblt.auxio.smart.RediscoverItem
import org.oxycblt.auxio.smart.SmartPlaylist
import org.oxycblt.auxio.smart.SmartPlaylistAdapter
import org.oxycblt.auxio.smart.SmartPlaylistViewModel
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.setFullWidthLookup
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

/**
 * A [ListFragment] that shows a list of [Playlist]s.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class PlaylistListFragment :
    ListFragment<Playlist, FragmentHomeListBinding>(),
    FastScrollRecyclerView.PopupProvider,
    FastScrollRecyclerView.Listener,
    SmartPlaylistAdapter.Listener,
    RediscoverCarouselAdapter.Listener {
    private val homeModel: HomeViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    private val smartModel: SmartPlaylistViewModel by activityViewModels()
    override val listModel: ListViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()
    private val rediscoverAdapter = RediscoverCarouselAdapter(this)
    private val userHeaderAdapter = UserPlaylistsHeaderAdapter()
    private val playlistAdapter = PlaylistAdapter(this)
    private val smartAdapter = SmartPlaylistAdapter(this)
    private var baseSpanCount = 1
    private var smartPlaylistsExpanded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        smartPlaylistsExpanded =
            savedInstanceState?.getBoolean(KEY_SMART_PLAYLISTS_EXPANDED, false) ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SMART_PLAYLISTS_EXPANDED, smartPlaylistsExpanded)
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentHomeListBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentHomeListBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.homeRecycler.apply {
            id = R.id.home_playlist_recycler
            baseSpanCount = (layoutManager as? GridLayoutManager)?.spanCount ?: 1
            adapter =
                ConcatAdapter(rediscoverAdapter, userHeaderAdapter, playlistAdapter, smartAdapter)
            (layoutManager as? GridLayoutManager)?.setFullWidthLookup { pos ->
                val playlistStart = rediscoverAdapter.itemCount + userHeaderAdapter.itemCount
                val playlistEnd = playlistStart + playlistAdapter.itemCount
                pos !in playlistStart until playlistEnd
            }
            popupProvider = this@PlaylistListFragment
            listener = this@PlaylistListFragment
        }

        binding.homeNoMusicPlaceholder.apply {
            setImageResource(R.drawable.ic_playlist_48)
            contentDescription = getString(R.string.lbl_playlists)
        }
        binding.homeNoMusicMsg.text = getString(R.string.lng_empty_playlists)

        collectImmediately(smartModel.rediscoverItems, ::updateRediscover)
        collectImmediately(homeModel.playlistList, smartModel.smartPlaylists, ::updateAllPlaylists)
        collectImmediately(homeModel.gridColumns, ::updateGridMode)
        collectImmediately(
            homeModel.empty,
            homeModel.playlistList,
            musicModel.indexingState,
            ::updateNoMusicIndicator,
        )
        collectImmediately(listModel.selected, ::updateSelection)
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
    }

    override fun onDestroyBinding(binding: FragmentHomeListBinding) {
        super.onDestroyBinding(binding)
        binding.homeRecycler.apply {
            adapter = null
            popupProvider = null
            listener = null
        }
    }

    override fun getPopupData(pos: Int): FastScrollRecyclerView.PopupProvider.PopupData? {
        val adjusted = pos - (rediscoverAdapter.itemCount + userHeaderAdapter.itemCount)
        if (adjusted !in 0 until playlistAdapter.itemCount) return null
        val playlist = homeModel.playlistList.value.getOrNull(adjusted) ?: return null
        // Change how we display the popup depending on the current sort mode.
        return when (homeModel.playlistSort.mode) {
            // By Name -> Use Name
            is Sort.Mode.ByName ->
                FastScrollRecyclerView.PopupProvider.PopupData(playlist.name.thumb() ?: "?")

            // Duration -> Use compact bucket duration
            is Sort.Mode.ByDuration ->
                FastScrollRecyclerView.PopupProvider.PopupData(
                    playlist.durationMs.formatDurationMsPopup(),
                )

            // Count -> Use song count
            is Sort.Mode.ByCount ->
                FastScrollRecyclerView.PopupProvider.PopupData(playlist.songs.size.toString())

            // Unsupported sort, error gracefully
            else -> null
        }
    }

    override fun onFastScrollingChanged(isFastScrolling: Boolean) {
        homeModel.setFastScrolling(isFastScrolling)
    }

    override fun onRealClick(item: Playlist) {
        detailModel.showPlaylist(item)
    }

    override fun onOpenMenu(item: Playlist) {
        listModel.openMenu(R.menu.playlist, item)
    }

    override fun onToggleSmartPlaylists() {
        smartPlaylistsExpanded = !smartPlaylistsExpanded
        updateSmartItems(smartModel.smartPlaylists.value)
    }

    override fun onSmartPlaylistClick(item: SmartPlaylist) {
        requireParentFragment()
            .findNavController()
            .navigateSafe(HomeFragmentDirections.showSmartPlaylist(item.type.id))
    }

    override fun onSmartPlaylistPlay(item: SmartPlaylist) {
        if (item.songs.isNotEmpty()) {
            playbackModel.play(item.songs)
        }
    }

    override fun onSmartPlaylistShuffle(item: SmartPlaylist) {
        if (item.songs.isNotEmpty()) {
            playbackModel.shuffle(item.songs)
        }
    }

    override fun onSmartPlaylistSave(item: SmartPlaylist) {
        if (item.songs.isNotEmpty()) {
            musicModel.createPlaylist(songs = item.songs)
        }
    }

    override fun onRediscoverPlaylistClick(playlist: Playlist) {
        detailModel.showPlaylist(playlist)
    }

    override fun onRediscoverPlaylistPlay(playlist: Playlist) {
        if (playlist.songs.isNotEmpty()) {
            playbackModel.play(playlist.songs)
        }
    }

    override fun onRediscoverSongClick(song: Song) {
        playbackModel.play(song, homeModel.playWith)
    }

    override fun onRediscoverSongPlay(song: Song) {
        playbackModel.play(song, homeModel.playWith)
    }

    private fun updateRediscover(items: List<RediscoverItem>) {
        rediscoverAdapter.submitList(items)
    }

    private fun updateAllPlaylists(
        playlists: List<Playlist>,
        smartPlaylists: List<SmartPlaylist>,
    ) {
        userHeaderAdapter.setVisible(playlists.isNotEmpty())
        playlistAdapter.update(playlists, homeModel.playlistInstructions.consume())
        updateSmartItems(smartPlaylists)
    }

    private fun updateSmartItems(smartPlaylists: List<SmartPlaylist>) {
        val smartItems =
            buildList<Item> {
                if (smartPlaylists.isNotEmpty()) {
                    add(
                        CollapsibleHeader(
                            titleRes = R.string.fmt_smart_playlists_header,
                            count = smartPlaylists.size,
                            expanded = smartPlaylistsExpanded,
                        ),
                    )
                    if (smartPlaylistsExpanded) {
                        addAll(smartPlaylists)
                    }
                }
            }
        smartAdapter.update(smartItems, UpdateInstructions.Diff)
    }

    private fun updateGridMode(gridColumns: Map<HomeTab, Int>) {
        val cols = gridColumns[HomeTab.PLAYLISTS] ?: 0
        val isGrid = cols >= 2
        val targetSpan = if (isGrid) cols else baseSpanCount
        val binding = requireBinding()
        val lm = binding.homeRecycler.layoutManager as? GridLayoutManager
        val viewTypeChanged = playlistAdapter.isGridMode != isGrid
        val spanChanged = lm != null && lm.spanCount != targetSpan
        if (!viewTypeChanged && !spanChanged) return
        playlistAdapter.isGridMode = isGrid
        lm?.spanCount = targetSpan
        if (viewTypeChanged) {
            binding.homeRecycler.recycledViewPool.clear()
            playlistAdapter.notifyDataSetChanged()
        } else {
            binding.homeRecycler.requestLayout()
            playlistAdapter.notifyItemRangeChanged(0, playlistAdapter.itemCount)
        }
    }

    private fun updateNoMusicIndicator(
        empty: Boolean,
        playlists: List<Playlist>,
        indexingState: IndexingState?,
    ) {
        val binding = requireBinding()
        binding.homeRecycler.isInvisible = empty
        binding.homeNoMusic.isInvisible = !empty
        binding.homeNoMusicAction.isInvisible =
            !(indexingState == null || (empty && indexingState is IndexingState.Completed))
        binding.homeNoMusicAction.text = getString(R.string.set_locations)
        binding.homeNoMusicAction.setOnClickListener { homeModel.startChooseMusicLocations() }
    }

    private fun updateSelection(selection: List<Music>) {
        playlistAdapter.setSelected(selection.filterIsInstanceTo(mutableSetOf()))
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        // Only highlight the playlist if it is currently playing, and if the currently
        // playing song is also contained within.
        val playlist = (parent as? Playlist)?.takeIf { it.songs.contains(song) }
        playlistAdapter.setPlaying(playlist, isPlaying)
    }

    private class UserPlaylistsHeaderAdapter : RecyclerView.Adapter<BasicHeaderViewHolder>() {
        private var visible = false

        fun setVisible(isVisible: Boolean) {
            if (visible == isVisible) return
            visible = isVisible
            if (isVisible) notifyItemInserted(0) else notifyItemRemoved(0)
        }

        override fun getItemCount(): Int = if (visible) 1 else 0

        override fun getItemViewType(position: Int): Int = BasicHeaderViewHolder.VIEW_TYPE

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            BasicHeaderViewHolder.from(parent)

        override fun onBindViewHolder(holder: BasicHeaderViewHolder, position: Int) {
            holder.bind(BasicHeader(R.string.lbl_playlists))
        }
    }

    /**
     * A [SelectionIndicatorAdapter] that shows a list of [Playlist]s using [PlaylistViewHolder] or
     * [PlaylistGridViewHolder].
     */
    private class PlaylistAdapter(private val listener: SelectableListListener<Playlist>) :
        SelectionIndicatorAdapter<Playlist, SelectionIndicatorAdapter.ViewHolder>(
            PlaylistViewHolder.DIFF_CALLBACK,
        ) {
        var isGridMode: Boolean = false

        override fun getItemViewType(position: Int): Int =
            if (isGridMode) PlaylistGridViewHolder.VIEW_TYPE else PlaylistViewHolder.VIEW_TYPE

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): SelectionIndicatorAdapter.ViewHolder =
            if (viewType == PlaylistGridViewHolder.VIEW_TYPE) {
                PlaylistGridViewHolder.from(parent)
            } else {
                PlaylistViewHolder.from(parent)
            }

        override fun onBindViewHolder(holder: SelectionIndicatorAdapter.ViewHolder, position: Int) {
            val playlist = getItem(position)
            when (holder) {
                is PlaylistGridViewHolder -> holder.bind(playlist, listener)
                is PlaylistViewHolder -> holder.bind(playlist, listener)
            }
        }
    }

    private companion object {
        const val KEY_SMART_PLAYLISTS_EXPANDED = "smart_playlists_expanded"
    }
}
