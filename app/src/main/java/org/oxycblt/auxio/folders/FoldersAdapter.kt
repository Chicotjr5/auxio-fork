/*
 * Copyright (c) 2026 Auxio Project
 * FoldersAdapter.kt is part of Auxio.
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

import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemFolderBinding
import org.oxycblt.auxio.databinding.ItemSongBinding
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.inflater
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song

sealed class FolderListItem : Item() {
    data class FolderRow(val node: FolderNode<Song>) : FolderListItem()

    data class SongRow(val song: Song) : FolderListItem()
}

class FoldersAdapter(private val listener: Listener) :
    FlexibleListAdapter<FolderListItem, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    interface Listener {
        fun onFolderClick(node: FolderNode<Song>)

        fun onFolderPlay(node: FolderNode<Song>)

        fun onFolderShuffle(node: FolderNode<Song>)

        fun onFolderSaveAsPlaylist(node: FolderNode<Song>)

        fun onSongClick(song: Song)

        fun onSongMenu(song: Song)
    }

    private var playingSongUid: Music.UID? = null
    private var isPlaying: Boolean = false
    private var favoriteUids: Set<Music.UID> = emptySet()

    fun setFavorites(uids: Set<Music.UID>) {
        val oldFavorites = favoriteUids
        val newFavorites = uids.toSet()
        if (newFavorites == oldFavorites) return
        favoriteUids = newFavorites
        currentList.forEachIndexed { index, item ->
            if (
                item is FolderListItem.SongRow &&
                    ((item.song.uid in oldFavorites) xor (item.song.uid in newFavorites))
            ) {
                notifyItemChanged(index)
            }
        }
    }

    fun setPlayingSong(song: Song?, playing: Boolean) {
        val newUid = song?.uid
        if (playingSongUid == newUid && isPlaying == playing) return
        val oldUid = playingSongUid
        playingSongUid = newUid
        isPlaying = playing
        currentList.forEachIndexed { index, item ->
            if (
                item is FolderListItem.SongRow &&
                    (item.song.uid == oldUid || item.song.uid == newUid)
            ) {
                notifyItemChanged(index)
            }
        }
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is FolderListItem.FolderRow -> IntegerTable.VIEW_TYPE_FOLDER
            is FolderListItem.SongRow -> IntegerTable.VIEW_TYPE_FOLDER_SONG
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        when (viewType) {
            IntegerTable.VIEW_TYPE_FOLDER -> FolderViewHolder.from(parent)
            IntegerTable.VIEW_TYPE_FOLDER_SONG -> FolderSongViewHolder.from(parent)
            else -> error("Unsupported viewType $viewType")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is FolderListItem.FolderRow -> (holder as FolderViewHolder).bind(item.node, listener)
            is FolderListItem.SongRow -> {
                val active = item.song.uid == playingSongUid
                (holder as FolderSongViewHolder).bind(
                    song = item.song,
                    isActive = active,
                    isPlaying = active && isPlaying,
                    isFavorite = item.song.uid in favoriteUids,
                    listener = listener,
                )
            }
        }
    }

    private class FolderViewHolder private constructor(private val binding: ItemFolderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(node: FolderNode<Song>, listener: Listener) {
            val ctx = binding.context
            binding.folderName.text = node.name
            val songsText = ctx.getPlural(R.plurals.fmt_song_count, node.totalSongCount)
            binding.folderInfo.text =
                if (node.subfolderCount > 0) {
                    val subText = ctx.getPlural(R.plurals.fmt_folder_count, node.subfolderCount)
                    ctx.getString(R.string.fmt_two, subText, songsText)
                } else {
                    songsText
                }
            binding.root.setOnClickListener { listener.onFolderClick(node) }
            binding.folderMenu.setOnClickListener { anchor -> showPopup(anchor, node, listener) }
        }

        private fun showPopup(anchor: View, node: FolderNode<Song>, listener: Listener) {
            PopupMenu(anchor.context, anchor).apply {
                menu.add(0, ID_PLAY, 0, R.string.lbl_play)
                menu.add(0, ID_SHUFFLE, 1, R.string.lbl_shuffle)
                menu.add(0, ID_SAVE, 2, R.string.lbl_save_queue)
                setOnMenuItemClickListener { menuItem ->
                    when (menuItem.itemId) {
                        ID_PLAY -> listener.onFolderPlay(node)
                        ID_SHUFFLE -> listener.onFolderShuffle(node)
                        ID_SAVE -> listener.onFolderSaveAsPlaylist(node)
                        else -> return@setOnMenuItemClickListener false
                    }
                    true
                }
                show()
            }
        }

        companion object {
            private const val ID_PLAY = 1
            private const val ID_SHUFFLE = 2
            private const val ID_SAVE = 3

            fun from(parent: ViewGroup) =
                FolderViewHolder(ItemFolderBinding.inflate(parent.context.inflater, parent, false))
        }
    }

    private class FolderSongViewHolder private constructor(private val binding: ItemSongBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(
            song: Song,
            isActive: Boolean,
            isPlaying: Boolean,
            isFavorite: Boolean,
            listener: Listener,
        ) {
            binding.songAlbumCover.bind(song)
            binding.songName.text = song.name.resolve(binding.context)
            binding.songInfo.text = song.artists.resolveNames(binding.context)
            binding.root.isSelected = isActive
            binding.songAlbumCover.setPlaying(isPlaying)
            binding.songFavoriteIndicator.isVisible = isFavorite
            binding.root.setOnClickListener { listener.onSongClick(song) }
            binding.songMenu.setOnClickListener { listener.onSongMenu(song) }
        }

        companion object {
            fun from(parent: ViewGroup) =
                FolderSongViewHolder(
                    ItemSongBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private companion object {
        val DIFF_CALLBACK =
            object : DiffUtil.ItemCallback<FolderListItem>() {
                override fun areItemsTheSame(
                    oldItem: FolderListItem,
                    newItem: FolderListItem,
                ): Boolean =
                    when {
                        oldItem is FolderListItem.FolderRow &&
                            newItem is FolderListItem.FolderRow ->
                            oldItem.node.location == newItem.node.location
                        oldItem is FolderListItem.SongRow && newItem is FolderListItem.SongRow ->
                            oldItem.song.uid == newItem.song.uid
                        else -> false
                    }

                override fun areContentsTheSame(
                    oldItem: FolderListItem,
                    newItem: FolderListItem,
                ): Boolean =
                    when {
                        oldItem is FolderListItem.FolderRow &&
                            newItem is FolderListItem.FolderRow ->
                            oldItem.node.name == newItem.node.name &&
                                oldItem.node.totalSongCount == newItem.node.totalSongCount &&
                                oldItem.node.subfolderCount == newItem.node.subfolderCount
                        oldItem is FolderListItem.SongRow && newItem is FolderListItem.SongRow ->
                            oldItem.song.name == newItem.song.name &&
                                oldItem.song.artists == newItem.song.artists
                        else -> false
                    }
            }
    }
}
