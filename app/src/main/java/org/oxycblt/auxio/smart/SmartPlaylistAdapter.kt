/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistAdapter.kt is part of Auxio.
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

import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemCollapsibleHeaderBinding
import org.oxycblt.auxio.databinding.ItemParentBinding
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter
import org.oxycblt.auxio.list.recycler.BasicHeaderViewHolder
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.inflater

data class CollapsibleHeader(
    @StringRes val titleRes: Int,
    val count: Int,
    val expanded: Boolean,
) : Item()

class SmartPlaylistAdapter(private val listener: Listener) :
    FlexibleListAdapter<Item, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    interface Listener {
        fun onToggleSmartPlaylists()

        fun onSmartPlaylistClick(item: SmartPlaylist)

        fun onSmartPlaylistPlay(item: SmartPlaylist)

        fun onSmartPlaylistShuffle(item: SmartPlaylist)

        fun onSmartPlaylistSave(item: SmartPlaylist)
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is BasicHeader -> BasicHeaderViewHolder.VIEW_TYPE
            is CollapsibleHeader -> CollapsibleHeaderViewHolder.VIEW_TYPE
            is SmartPlaylist -> SmartPlaylistViewHolder.VIEW_TYPE_SMART_PLAYLIST
            else -> error("Unsupported item type at position $position")
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        when (viewType) {
            BasicHeaderViewHolder.VIEW_TYPE -> BasicHeaderViewHolder.from(parent)
            CollapsibleHeaderViewHolder.VIEW_TYPE -> CollapsibleHeaderViewHolder.from(parent)
            SmartPlaylistViewHolder.VIEW_TYPE_SMART_PLAYLIST -> SmartPlaylistViewHolder.from(parent)
            else -> error("Unsupported viewType $viewType")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is BasicHeader -> (holder as BasicHeaderViewHolder).bind(item)
            is CollapsibleHeader -> (holder as CollapsibleHeaderViewHolder).bind(item, listener)
            is SmartPlaylist -> (holder as SmartPlaylistViewHolder).bind(item, listener)
        }
    }

    private class CollapsibleHeaderViewHolder
    private constructor(private val binding: ItemCollapsibleHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: CollapsibleHeader, listener: Listener) {
            binding.collapsibleTitle.text = binding.context.getString(item.titleRes, item.count)
            binding.collapsibleArrow.rotation = if (item.expanded) 180f else 0f
            binding.root.setOnClickListener { listener.onToggleSmartPlaylists() }
        }

        companion object {
            const val VIEW_TYPE = IntegerTable.VIEW_TYPE_COLLAPSIBLE_HEADER

            fun from(parent: ViewGroup) =
                CollapsibleHeaderViewHolder(
                    ItemCollapsibleHeaderBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private class SmartPlaylistViewHolder
    private constructor(private val binding: ItemParentBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SmartPlaylist, listener: Listener) {
            val ctx = binding.context
            val title = ctx.getString(item.type.titleRes)
            binding.parentImage.bind(item.songs, title, item.type.iconRes)
            binding.parentName.text = title
            binding.parentInfo.text =
                if (item.songs.isNotEmpty()) {
                    ctx.getPlural(R.plurals.fmt_song_count, item.songs.size)
                } else {
                    ctx.getString(R.string.def_song_count)
                }
            binding.root.setOnClickListener { listener.onSmartPlaylistClick(item) }
            binding.parentMenu.isVisible = item.songs.isNotEmpty()
            binding.parentMenu.setOnClickListener { anchor -> showPopup(anchor, item, listener) }
        }

        private fun showPopup(anchor: View, item: SmartPlaylist, listener: Listener) {
            PopupMenu(anchor.context, anchor).apply {
                menu.add(0, ID_PLAY, 0, R.string.lbl_play)
                menu.add(0, ID_SHUFFLE, 1, R.string.lbl_shuffle)
                menu.add(0, ID_SAVE, 2, R.string.lbl_save_queue)
                setOnMenuItemClickListener { menuItem ->
                    when (menuItem.itemId) {
                        ID_PLAY -> listener.onSmartPlaylistPlay(item)
                        ID_SHUFFLE -> listener.onSmartPlaylistShuffle(item)
                        ID_SAVE -> listener.onSmartPlaylistSave(item)
                        else -> return@setOnMenuItemClickListener false
                    }
                    true
                }
                show()
            }
        }

        companion object {
            const val VIEW_TYPE_SMART_PLAYLIST = IntegerTable.VIEW_TYPE_SMART_PLAYLIST
            private const val ID_PLAY = 1
            private const val ID_SHUFFLE = 2
            private const val ID_SAVE = 3

            fun from(parent: ViewGroup) =
                SmartPlaylistViewHolder(
                    ItemParentBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private companion object {
        val DIFF_CALLBACK =
            object : DiffUtil.ItemCallback<Item>() {
                override fun areItemsTheSame(oldItem: Item, newItem: Item): Boolean =
                    when {
                        oldItem is BasicHeader && newItem is BasicHeader ->
                            oldItem.titleRes == newItem.titleRes
                        oldItem is CollapsibleHeader && newItem is CollapsibleHeader ->
                            oldItem.titleRes == newItem.titleRes
                        oldItem is SmartPlaylist && newItem is SmartPlaylist ->
                            oldItem.type == newItem.type
                        else -> false
                    }

                override fun areContentsTheSame(oldItem: Item, newItem: Item): Boolean =
                    when {
                        oldItem is BasicHeader && newItem is BasicHeader -> oldItem == newItem
                        oldItem is CollapsibleHeader && newItem is CollapsibleHeader ->
                            oldItem == newItem
                        oldItem is SmartPlaylist && newItem is SmartPlaylist -> oldItem == newItem
                        else -> false
                    }
            }
    }
}
