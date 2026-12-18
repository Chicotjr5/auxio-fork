/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistDetailFragment.kt is part of Auxio.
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

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.ItemTouchHelper
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentSmartPlaylistDetailBinding
import org.oxycblt.auxio.databinding.ItemSongBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.detail.Show
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.adapter.FavoriteIndicator
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.adapter.SimpleDiffCallback
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.list.menu.Menu
import org.oxycblt.auxio.list.recycler.SwipeToQueueCallback
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.PlaylistDecision
import org.oxycblt.auxio.music.PlaylistMessage
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackDecision
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collect
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.inflater
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

@AndroidEntryPoint
class SmartPlaylistDetailFragment : ViewBindingFragment<FragmentSmartPlaylistDetailBinding>() {
    private val smartModel: SmartPlaylistViewModel by activityViewModels()
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    @Inject lateinit var favoritesRepository: FavoritesRepository
    private var swipeHelper: ItemTouchHelper? = null
    private val listModel: ListViewModel by activityViewModels()
    private val args: SmartPlaylistDetailFragmentArgs by navArgs()

    private lateinit var smartType: SmartPlaylistType
    private var currentSongs: List<Song> = emptyList()
    private val songAdapter =
        SmartSongAdapter(
            onClick = { song -> playbackModel.playFrom(song, currentSongs) },
            onMenu = { song -> listModel.openMenu(R.menu.song, song, PlaySong.ByItself) },
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterTransition = MaterialSharedAxis(MaterialSharedAxis.X, true)
        returnTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.X, true)
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentSmartPlaylistDetailBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentSmartPlaylistDetailBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)
        val resolved = SmartPlaylistType.fromId(args.smartType)
        if (resolved == null) {
            findNavController().navigateUp()
            return
        }
        smartType = resolved

        binding.smartPlaylistToolbar.apply {
            title = getString(smartType.titleRes)
            setNavigationOnClickListener { findNavController().navigateUp() }
        }
        binding.smartPlaylistEmptyMsg.text = getString(smartType.emptyRes)
        binding.smartPlaylistRecycler.adapter = songAdapter
        swipeHelper =
            SwipeToQueueCallback.attach(
                recyclerView = binding.smartPlaylistRecycler,
                songForPosition = { pos -> songAdapter.currentList.getOrNull(pos) },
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

        binding.smartPlaylistPlay.setOnClickListener {
            if (currentSongs.isNotEmpty()) {
                playbackModel.play(currentSongs)
            }
        }
        binding.smartPlaylistShuffle.setOnClickListener {
            if (currentSongs.isNotEmpty()) {
                playbackModel.shuffle(currentSongs)
            }
        }
        binding.smartPlaylistSave.setOnClickListener {
            if (currentSongs.isNotEmpty()) {
                musicModel.createPlaylist(songs = currentSongs)
            }
        }

        collectImmediately(smartModel.smartPlaylists, ::updatePlaylists)
        collectImmediately(favoritesRepository.favoriteAddedMs) { favs ->
            songAdapter.setFavorites(favs.keys)
        }
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
        collect(listModel.menu.flow, ::handleMenu)
        collect(detailModel.toShow.flow, ::handleShow)
        collect(musicModel.playlistDecision.flow, ::handlePlaylistDecision)
        collectImmediately(musicModel.playlistMessage.flow, ::handlePlaylistMessage)
        collect(playbackModel.playbackDecision.flow, ::handlePlaybackDecision)
    }

    override fun onDestroyBinding(binding: FragmentSmartPlaylistDetailBinding) {
        super.onDestroyBinding(binding)
        swipeHelper?.attachToRecyclerView(null)
        swipeHelper = null
        binding.smartPlaylistRecycler.adapter = null
    }

    private fun updatePlaylists(playlists: List<SmartPlaylist>) {
        val playlist =
            playlists.firstOrNull { it.type == smartType } ?: SmartPlaylist(smartType, emptyList())
        currentSongs = playlist.songs
        val binding = requireBinding()
        binding.smartPlaylistToolbar.subtitle =
            if (currentSongs.isNotEmpty()) {
                requireContext().getPlural(R.plurals.fmt_song_count, currentSongs.size)
            } else {
                getString(R.string.def_song_count)
            }
        binding.smartPlaylistActions.isVisible = currentSongs.isNotEmpty()
        binding.smartPlaylistRecycler.isInvisible = currentSongs.isEmpty()
        binding.smartPlaylistEmpty.isInvisible = currentSongs.isNotEmpty()
        songAdapter.update(currentSongs, UpdateInstructions.Diff)
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        songAdapter.setPlaying(song, isPlaying)
    }

    private fun handleMenu(menu: Menu?) {
        if (menu == null) return
        when (menu) {
            is Menu.ForSong ->
                findNavController()
                    .navigateSafe(SmartPlaylistDetailFragmentDirections.openSongMenu(menu.parcel))
            else -> {}
        }
    }

    private fun handleShow(show: Show?) {
        when (show) {
            is Show.SongDetails ->
                findNavController()
                    .navigateSafe(SmartPlaylistDetailFragmentDirections.showSong(show.song.uid))
            is Show.SongAlbumDetails ->
                findNavController()
                    .navigateSafe(
                        SmartPlaylistDetailFragmentDirections.showAlbum(show.song.album.uid),
                    )
            is Show.AlbumDetails ->
                findNavController()
                    .navigateSafe(SmartPlaylistDetailFragmentDirections.showAlbum(show.album.uid))
            is Show.ArtistDetails ->
                findNavController()
                    .navigateSafe(SmartPlaylistDetailFragmentDirections.showArtist(show.artist.uid))
            is Show.SongArtistDecision ->
                findNavController()
                    .navigateSafe(
                        SmartPlaylistDetailFragmentDirections.showArtistChoices(show.song.uid),
                    )
            else -> {}
        }
    }

    private fun handlePlaylistDecision(decision: PlaylistDecision?) {
        if (decision == null) return
        when (decision) {
            is PlaylistDecision.New ->
                findNavController()
                    .navigateSafe(
                        SmartPlaylistDetailFragmentDirections.newPlaylist(
                            decision.songs.map { it.uid }.toTypedArray(),
                            decision.template,
                            decision.reason,
                        ),
                    )
            is PlaylistDecision.Add ->
                findNavController()
                    .navigateSafe(
                        SmartPlaylistDetailFragmentDirections.addToPlaylist(
                            decision.songs.map { it.uid }.toTypedArray(),
                        ),
                    )
            else -> {}
        }
    }

    private fun handlePlaylistMessage(message: PlaylistMessage?) {
        if (message == null) return
        requireContext().showToast(message.stringRes)
        musicModel.playlistMessage.consume()
    }

    private fun handlePlaybackDecision(decision: PlaybackDecision?) {
        when (decision) {
            is PlaybackDecision.PlayFromArtist ->
                findNavController()
                    .navigateSafe(
                        SmartPlaylistDetailFragmentDirections.playFromArtist(decision.song.uid),
                    )
            is PlaybackDecision.PlayFromGenre ->
                findNavController()
                    .navigateSafe(
                        SmartPlaylistDetailFragmentDirections.playFromGenre(decision.song.uid),
                    )
            null -> {}
        }
    }

    private class SmartSongAdapter(
        private val onClick: (Song) -> Unit,
        private val onMenu: (Song) -> Unit,
    ) : SelectionIndicatorAdapter<Song, SmartSongViewHolder>(DIFF_CALLBACK) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            SmartSongViewHolder.from(parent)

        override fun onBindViewHolder(holder: SmartSongViewHolder, position: Int) {
            holder.bind(getItem(position), onClick, onMenu)
        }

        private companion object {
            val DIFF_CALLBACK =
                object : SimpleDiffCallback<Song>() {
                    override fun areContentsTheSame(oldItem: Song, newItem: Song) =
                        oldItem.name == newItem.name && oldItem.artists == newItem.artists
                }
        }
    }

    private class SmartSongViewHolder private constructor(private val binding: ItemSongBinding) :
        SelectionIndicatorAdapter.ViewHolder(binding.root), FavoriteIndicator {

        fun bind(song: Song, onClick: (Song) -> Unit, onMenu: (Song) -> Unit) {
            binding.songAlbumCover.bind(song)
            binding.songName.text = song.name.resolve(binding.context)
            binding.songInfo.text = song.artists.resolveNames(binding.context)
            binding.root.setOnClickListener { onClick(song) }
            binding.songMenu.setOnClickListener { onMenu(song) }
        }

        override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
            binding.root.isSelected = isActive
            binding.songAlbumCover.setPlaying(isPlaying)
        }

        override fun updateSelectionIndicator(isSelected: Boolean) {
            binding.root.isActivated = isSelected
        }

        override fun updateFavoriteIndicator(isFavorite: Boolean) {
            binding.songFavoriteIndicator.isVisible = isFavorite
        }

        companion object {
            fun from(parent: ViewGroup) =
                SmartSongViewHolder(ItemSongBinding.inflate(parent.context.inflater, parent, false))
        }
    }
}
