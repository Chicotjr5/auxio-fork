/*
 * Copyright (c) 2026 Auxio Project
 * RediscoverCarouselAdapter.kt is part of Auxio.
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

import android.content.Context
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemRediscoverCardBinding
import org.oxycblt.auxio.databinding.ItemRediscoverSectionBinding
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.inflater
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

class RediscoverCarouselAdapter(private val listener: Listener) :
    RecyclerView.Adapter<RediscoverCarouselAdapter.SectionViewHolder>() {

    interface Listener {
        fun onRediscoverPlaylistClick(playlist: Playlist)

        fun onRediscoverPlaylistPlay(playlist: Playlist)

        fun onRediscoverSongClick(song: Song)

        fun onRediscoverSongPlay(song: Song)
    }

    private var items: List<RediscoverItem> = emptyList()
    private val cardAdapter = CardAdapter(listener)

    fun submitList(newItems: List<RediscoverItem>) {
        val wasVisible = items.isNotEmpty()
        val isVisible = newItems.isNotEmpty()
        items = newItems
        cardAdapter.submitList(newItems)
        when {
            !wasVisible && isVisible -> notifyItemInserted(0)
            wasVisible && !isVisible -> notifyItemRemoved(0)
        }
    }

    override fun getItemCount(): Int = if (items.isEmpty()) 0 else 1

    override fun getItemViewType(position: Int): Int = VIEW_TYPE_SECTION

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SectionViewHolder =
        SectionViewHolder.from(parent, cardAdapter)

    override fun onBindViewHolder(holder: SectionViewHolder, position: Int) {
        // CardAdapter holds the live list directly
    }

    class SectionViewHolder
    private constructor(
        binding: ItemRediscoverSectionBinding,
        cardAdapter: RecyclerView.Adapter<*>,
    ) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.rediscoverCarousel.apply {
                adapter = cardAdapter
                itemAnimator = null
            }
        }

        companion object {
            fun from(parent: ViewGroup, cardAdapter: RecyclerView.Adapter<*>) =
                SectionViewHolder(
                    ItemRediscoverSectionBinding.inflate(parent.context.inflater, parent, false),
                    cardAdapter,
                )
        }
    }

    private class CardAdapter(private val listener: Listener) :
        ListAdapter<RediscoverItem, CardViewHolder>(DIFF_CALLBACK) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            CardViewHolder.from(parent)

        override fun onBindViewHolder(holder: CardViewHolder, position: Int) {
            holder.bind(getItem(position), listener)
        }
    }

    private class CardViewHolder private constructor(private val binding: ItemRediscoverCardBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: RediscoverItem, listener: Listener) {
            val ctx = binding.context
            when (item) {
                is RediscoverItem.ForgottenPlaylist -> {
                    binding.rediscoverCover.bind(item.playlist)
                    binding.rediscoverTitle.text = item.playlist.name.resolve(ctx)
                    binding.rediscoverSubtitle.text = formatLastPlayed(ctx, item.lastPlayedAtMs)
                    binding.root.setOnClickListener {
                        listener.onRediscoverPlaylistClick(item.playlist)
                    }
                    binding.rediscoverPlay.setOnClickListener {
                        listener.onRediscoverPlaylistPlay(item.playlist)
                    }
                }
                is RediscoverItem.ForgottenSong -> {
                    binding.rediscoverCover.bind(item.song)
                    binding.rediscoverTitle.text = item.song.name.resolve(ctx)
                    binding.rediscoverSubtitle.text = formatLastPlayed(ctx, item.lastPlayedAtMs)
                    binding.root.setOnClickListener {
                        listener.onRediscoverSongClick(item.song)
                    }
                    binding.rediscoverPlay.setOnClickListener {
                        listener.onRediscoverSongPlay(item.song)
                    }
                }
            }
        }

        private fun formatLastPlayed(ctx: Context, lastPlayedAtMs: Long?): String {
            if (lastPlayedAtMs == null || lastPlayedAtMs <= 0L) {
                return ctx.getString(R.string.lbl_never_played_badge)
            }
            val elapsedMs = (System.currentTimeMillis() - lastPlayedAtMs).coerceAtLeast(0L)
            val days = (elapsedMs / DAY_MS).toInt().coerceAtLeast(1)
            return when {
                days >= 60 -> ctx.getString(R.string.fmt_months_ago, days / 30)
                days >= 14 -> ctx.getString(R.string.fmt_weeks_ago, days / 7)
                else -> ctx.getString(R.string.fmt_days_ago, days)
            }
        }

        companion object {
            private const val DAY_MS = 24L * 60L * 60L * 1000L

            fun from(parent: ViewGroup) =
                CardViewHolder(
                    ItemRediscoverCardBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    companion object {
        const val VIEW_TYPE_SECTION = IntegerTable.VIEW_TYPE_REDISCOVER_SECTION

        private val DIFF_CALLBACK =
            object : DiffUtil.ItemCallback<RediscoverItem>() {
                override fun areItemsTheSame(
                    oldItem: RediscoverItem,
                    newItem: RediscoverItem,
                ): Boolean =
                    when {
                        oldItem is RediscoverItem.ForgottenPlaylist &&
                            newItem is RediscoverItem.ForgottenPlaylist ->
                            oldItem.playlist.uid == newItem.playlist.uid
                        oldItem is RediscoverItem.ForgottenSong &&
                            newItem is RediscoverItem.ForgottenSong ->
                            oldItem.song.uid == newItem.song.uid
                        else -> false
                    }

                override fun areContentsTheSame(
                    oldItem: RediscoverItem,
                    newItem: RediscoverItem,
                ): Boolean = oldItem == newItem
            }
    }
}
