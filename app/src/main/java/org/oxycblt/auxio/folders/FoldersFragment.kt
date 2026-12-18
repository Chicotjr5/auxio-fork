/*
 * Copyright (c) 2026 Auxio Project
 * FoldersFragment.kt is part of Auxio.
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

import android.os.Bundle
import android.view.LayoutInflater
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.ItemTouchHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentFoldersBinding
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.home.tabs.HomeTab
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.list.recycler.SwipeToQueueCallback
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.smart.FavoritesRepository
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

@AndroidEntryPoint
class FoldersFragment : ViewBindingFragment<FragmentFoldersBinding>(), FoldersAdapter.Listener {
    private val foldersModel: FoldersViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    private val listModel: ListViewModel by activityViewModels()

    private val foldersAdapter = FoldersAdapter(this)
    @Inject lateinit var favoritesRepository: FavoritesRepository
    private var swipeHelper: ItemTouchHelper? = null
    private var lastLocation: FolderLocation? = null
    private var backCallback: OnBackPressedCallback? = null

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentFoldersBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentFoldersBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.homeFoldersRecycler.adapter = foldersAdapter
        swipeHelper =
            SwipeToQueueCallback.attach(
                recyclerView = binding.homeFoldersRecycler,
                songForPosition = { pos ->
                    (foldersAdapter.currentList.getOrNull(pos) as? FolderListItem.SongRow)?.song
                },
                canSwipe = { true },
                onPlayNext = { song ->
                    playbackModel.playNext(song)
                    context?.showToast(R.string.lng_play_next_added)
                },
                onAddToQueue = { song ->
                    playbackModel.addToQueue(song)
                    context?.showToast(R.string.lng_queue_added)
                },
            )
        binding.foldersUpBtn.setOnClickListener { foldersModel.navigateUp() }
        binding.foldersPlayBtn.setOnClickListener {
            val songs = foldersModel.state.value.allSongsRecursive
            if (songs.isNotEmpty()) {
                playbackModel.play(songs)
            }
        }
        binding.foldersShuffleBtn.setOnClickListener {
            val songs = foldersModel.state.value.allSongsRecursive
            if (songs.isNotEmpty()) {
                playbackModel.shuffle(songs)
            }
        }

        val callback =
            object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    foldersModel.navigateUp()
                }
            }
        backCallback = callback
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, callback)

        collectImmediately(foldersModel.state, ::updateState)
        collectImmediately(favoritesRepository.favoriteAddedMs) { favs ->
            foldersAdapter.setFavorites(favs.keys)
        }
        collectImmediately(homeModel.currentTabType) { updateBackEnabled() }
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
    }

    override fun onDestroyBinding(binding: FragmentFoldersBinding) {
        super.onDestroyBinding(binding)
        swipeHelper?.attachToRecyclerView(null)
        swipeHelper = null
        binding.homeFoldersRecycler.adapter = null
        backCallback = null
    }

    private fun updateState(state: FolderViewState<Song>) {
        val binding = requireBinding()
        val isEmpty = state.folders.isEmpty() && state.directSongs.isEmpty()
        binding.foldersHeader.isVisible = !isEmpty
        binding.foldersDivider.isVisible = !isEmpty
        binding.homeFoldersRecycler.isInvisible = isEmpty
        binding.foldersEmpty.isInvisible = !isEmpty

        binding.foldersUpBtn.isVisible = state.canNavigateUp
        binding.foldersBreadcrumb.text = state.breadcrumb
        binding.foldersPlayBtn.isVisible = state.allSongsRecursive.isNotEmpty()
        binding.foldersShuffleBtn.isVisible = state.allSongsRecursive.isNotEmpty()

        val items = buildList {
            state.folders.forEach { add(FolderListItem.FolderRow(it)) }
            state.directSongs.forEach { add(FolderListItem.SongRow(it)) }
        }
        foldersAdapter.update(items, UpdateInstructions.Diff)

        if (lastLocation != state.currentLocation) {
            lastLocation = state.currentLocation
            binding.homeFoldersRecycler.scrollToPosition(0)
        }
        updateBackEnabled()
    }

    private fun updateBackEnabled() {
        backCallback?.isEnabled =
            homeModel.currentTabType.value == HomeTab.FOLDERS &&
                foldersModel.state.value.canNavigateUp
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        foldersAdapter.setPlayingSong(song, isPlaying)
    }

    override fun onFolderClick(node: FolderNode<Song>) {
        foldersModel.openFolder(node.location)
    }

    override fun onFolderPlay(node: FolderNode<Song>) {
        if (node.allItems.isNotEmpty()) {
            playbackModel.play(node.allItems)
        }
    }

    override fun onFolderShuffle(node: FolderNode<Song>) {
        if (node.allItems.isNotEmpty()) {
            playbackModel.shuffle(node.allItems)
        }
    }

    override fun onFolderSaveAsPlaylist(node: FolderNode<Song>) {
        if (node.allItems.isNotEmpty()) {
            musicModel.createPlaylist(songs = node.allItems, template = node.name)
        }
    }

    override fun onSongClick(song: Song) {
        val songs = foldersModel.state.value.directSongs
        if (songs.isNotEmpty()) {
            playbackModel.playFrom(song, songs)
        }
    }

    override fun onSongMenu(song: Song) {
        listModel.openMenu(R.menu.song, song, PlaySong.ByItself)
    }
}
