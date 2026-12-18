/*
 * Copyright (c) 2026 Auxio Project
 * WrappedAdapter.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemWrappedHabitsBinding
import org.oxycblt.auxio.databinding.ItemWrappedHeroBinding
import org.oxycblt.auxio.databinding.ItemWrappedPlaylistActionBinding
import org.oxycblt.auxio.databinding.ItemWrappedRankedItemBinding
import org.oxycblt.auxio.databinding.ItemWrappedRecentBinding
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter
import org.oxycblt.auxio.list.recycler.BasicHeaderViewHolder
import org.oxycblt.auxio.list.recycler.DividerViewHolder
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.inflater
import org.oxycblt.auxio.wrapped.domain.ListeningHabits
import org.oxycblt.auxio.wrapped.domain.RankedAlbum
import org.oxycblt.auxio.wrapped.domain.RankedArtist
import org.oxycblt.auxio.wrapped.domain.RankedGenre
import org.oxycblt.auxio.wrapped.domain.RankedSong
import org.oxycblt.auxio.wrapped.domain.RecentListeningItem
import org.oxycblt.auxio.wrapped.domain.SkippedSong
import org.oxycblt.auxio.wrapped.domain.WrappedSummary
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Song

sealed interface WrappedListItem {
    data class Hero(val summary: WrappedSummary) : WrappedListItem

    data class Habits(val habits: ListeningHabits) : WrappedListItem

    data class SongRow(val ranked: RankedSong) : WrappedListItem

    data class ArtistRow(val ranked: RankedArtist) : WrappedListItem

    data class AlbumRow(val ranked: RankedAlbum) : WrappedListItem

    data class GenreRow(val ranked: RankedGenre) : WrappedListItem

    data class MostSkippedRow(val skipped: SkippedSong) : WrappedListItem

    data class RecentRow(val item: RecentListeningItem) : WrappedListItem

    data object CreatePlaylistAction : WrappedListItem
}

class WrappedAdapter(private val listener: Listener) :
    FlexibleListAdapter<Item, RecyclerView.ViewHolder>(DIFF_CALLBACK) {
    interface Listener {
        fun onOpenStories()

        fun onShareCard()

        fun onCreateTopPlaylist()

        fun onSongClick(song: Song)

        fun onSongMenu(song: Song)

        fun onArtistClick(artist: Artist)

        fun onArtistMenu(artist: Artist)

        fun onAlbumClick(album: Album)

        fun onAlbumMenu(album: Album)

        fun onGenreClick(genre: Genre)

        fun onGenreMenu(genre: Genre)

        fun onRecentClick(item: RecentListeningItem)

        fun onRecentDelete(item: RecentListeningItem)
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is WrappedListItem.Hero -> IntegerTable.VIEW_TYPE_WRAPPED_HERO
            is WrappedListItem.Habits -> IntegerTable.VIEW_TYPE_WRAPPED_HABITS
            is WrappedListItem.SongRow -> IntegerTable.VIEW_TYPE_WRAPPED_SONG
            is WrappedListItem.ArtistRow -> IntegerTable.VIEW_TYPE_WRAPPED_ARTIST
            is WrappedListItem.AlbumRow -> IntegerTable.VIEW_TYPE_WRAPPED_ALBUM
            is WrappedListItem.GenreRow -> IntegerTable.VIEW_TYPE_WRAPPED_GENRE
            is WrappedListItem.MostSkippedRow -> IntegerTable.VIEW_TYPE_WRAPPED_MOST_SKIPPED
            is WrappedListItem.CreatePlaylistAction ->
                IntegerTable.VIEW_TYPE_WRAPPED_PLAYLIST_ACTION
            is WrappedListItem.RecentRow -> IntegerTable.VIEW_TYPE_WRAPPED_RECENT
            is BasicHeader -> BasicHeaderViewHolder.VIEW_TYPE
            is PlainDivider -> DividerViewHolder.VIEW_TYPE
            else -> error("Unknown Wrapped item type at position $position")
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        when (viewType) {
            IntegerTable.VIEW_TYPE_WRAPPED_HERO -> HeroViewHolder.from(parent)
            IntegerTable.VIEW_TYPE_WRAPPED_HABITS -> HabitsViewHolder.from(parent)
            IntegerTable.VIEW_TYPE_WRAPPED_SONG,
            IntegerTable.VIEW_TYPE_WRAPPED_ARTIST,
            IntegerTable.VIEW_TYPE_WRAPPED_ALBUM,
            IntegerTable.VIEW_TYPE_WRAPPED_GENRE,
            IntegerTable.VIEW_TYPE_WRAPPED_MOST_SKIPPED -> RankedItemViewHolder.from(parent)
            IntegerTable.VIEW_TYPE_WRAPPED_PLAYLIST_ACTION -> PlaylistActionViewHolder.from(parent)
            IntegerTable.VIEW_TYPE_WRAPPED_RECENT -> RecentItemViewHolder.from(parent)
            BasicHeaderViewHolder.VIEW_TYPE -> BasicHeaderViewHolder.from(parent)
            DividerViewHolder.VIEW_TYPE -> DividerViewHolder.from(parent)
            else -> error("Unknown Wrapped viewType: $viewType")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is WrappedListItem.Hero -> (holder as HeroViewHolder).bind(item.summary, listener)
            is WrappedListItem.Habits -> (holder as HabitsViewHolder).bind(item.habits)
            is WrappedListItem.SongRow ->
                (holder as RankedItemViewHolder).bindSong(item.ranked, listener)
            is WrappedListItem.ArtistRow ->
                (holder as RankedItemViewHolder).bindArtist(item.ranked, listener)
            is WrappedListItem.AlbumRow ->
                (holder as RankedItemViewHolder).bindAlbum(item.ranked, listener)
            is WrappedListItem.GenreRow ->
                (holder as RankedItemViewHolder).bindGenre(item.ranked, listener)
            is WrappedListItem.MostSkippedRow ->
                (holder as RankedItemViewHolder).bindSkippedSong(item.skipped, listener)
            is WrappedListItem.CreatePlaylistAction ->
                (holder as PlaylistActionViewHolder).bind(listener)
            is WrappedListItem.RecentRow ->
                (holder as RecentItemViewHolder).bind(item.item, listener)
            is BasicHeader -> (holder as BasicHeaderViewHolder).bind(item)
            is PlainDivider -> Unit
        }
    }

    private class HeroViewHolder private constructor(private val binding: ItemWrappedHeroBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(summary: WrappedSummary, listener: Listener) {
            val ctx = binding.context
            binding.wrappedHeroPeriod.text = WrappedFormatUtil.formatPeriodLabel(ctx, summary)
            binding.wrappedHeroDuration.text =
                WrappedFormatUtil.formatDuration(ctx, summary.totalListenedMs)
            val delta = summary.comparison?.durationDeltaPercent
            binding.wrappedHeroDelta.isVisible = delta != null
            if (delta != null) {
                binding.wrappedHeroDelta.text = WrappedFormatUtil.formatDelta(ctx, delta)
            }
            binding.wrappedHeroPlaysValue.text = summary.totalPlays.toString()
            binding.wrappedHeroSongsValue.text = summary.uniqueSongsCount.toString()
            binding.wrappedHeroArtistsValue.text = summary.uniqueArtistsCount.toString()
            binding.wrappedHeroStoriesBtn.setOnClickListener { listener.onOpenStories() }
            binding.wrappedHeroShareBtn.setOnClickListener { listener.onShareCard() }
            binding.wrappedHeroPlaylistBtn.isEnabled = summary.topSongs.isNotEmpty()
            binding.wrappedHeroPlaylistBtn.setOnClickListener { listener.onCreateTopPlaylist() }
        }

        companion object {
            fun from(parent: ViewGroup) =
                HeroViewHolder(
                    ItemWrappedHeroBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private class HabitsViewHolder
    private constructor(private val binding: ItemWrappedHabitsBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(habits: ListeningHabits) {
            val ctx = binding.context
            binding.wrappedHabitsHourValue.text =
                WrappedFormatUtil.formatHour(ctx, habits.favoriteHour)
            binding.wrappedHabitsDayValue.text =
                WrappedFormatUtil.formatDayOfWeek(habits.favoriteDayOfWeek)
            binding.wrappedHabitsStreakValue.text =
                ctx.getPlural(R.plurals.fmt_wrapped_streak_days, habits.longestStreakDays)
            binding.wrappedHabitsChart.setBuckets(habits.activityBuckets)
        }

        companion object {
            fun from(parent: ViewGroup) =
                HabitsViewHolder(
                    ItemWrappedHabitsBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private class RankedItemViewHolder
    private constructor(private val binding: ItemWrappedRankedItemBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bindSong(ranked: RankedSong, listener: Listener) {
            val ctx = binding.context
            val song = ranked.song
            binding.wrappedItemRank.text = ctx.getString(R.string.fmt_wrapped_rank, ranked.rank)
            binding.wrappedItemCover.bind(song)
            binding.wrappedItemName.text = song.name.resolve(ctx)
            val stats =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, ranked.playCount, ranked.listenedMs)
            binding.wrappedItemInfo.text =
                ctx.getString(R.string.fmt_two, song.artists.resolveNames(ctx), stats)
            binding.wrappedItemBadge.isVisible = ranked.isNewInTop
            binding.root.setOnClickListener { listener.onSongClick(song) }
            binding.wrappedItemMenu.setOnClickListener { listener.onSongMenu(song) }
        }

        fun bindArtist(ranked: RankedArtist, listener: Listener) {
            val ctx = binding.context
            val artist = ranked.artist
            binding.wrappedItemRank.text = ctx.getString(R.string.fmt_wrapped_rank, ranked.rank)
            binding.wrappedItemCover.bind(artist)
            binding.wrappedItemName.text = artist.name.resolve(ctx)
            binding.wrappedItemInfo.text =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, ranked.playCount, ranked.listenedMs)
            binding.wrappedItemBadge.isVisible = ranked.isNewInTop
            binding.root.setOnClickListener { listener.onArtistClick(artist) }
            binding.wrappedItemMenu.setOnClickListener { listener.onArtistMenu(artist) }
        }

        fun bindAlbum(ranked: RankedAlbum, listener: Listener) {
            val ctx = binding.context
            val album = ranked.album
            binding.wrappedItemRank.text = ctx.getString(R.string.fmt_wrapped_rank, ranked.rank)
            binding.wrappedItemCover.bind(album)
            binding.wrappedItemName.text = album.name.resolve(ctx)
            val stats =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, ranked.playCount, ranked.listenedMs)
            binding.wrappedItemInfo.text =
                ctx.getString(R.string.fmt_two, album.artists.resolveNames(ctx), stats)
            binding.wrappedItemBadge.isVisible = ranked.isNewInTop
            binding.root.setOnClickListener { listener.onAlbumClick(album) }
            binding.wrappedItemMenu.setOnClickListener { listener.onAlbumMenu(album) }
        }

        fun bindGenre(ranked: RankedGenre, listener: Listener) {
            val ctx = binding.context
            val genre = ranked.genre
            binding.wrappedItemRank.text = ctx.getString(R.string.fmt_wrapped_rank, ranked.rank)
            binding.wrappedItemCover.bind(genre)
            binding.wrappedItemName.text = genre.name.resolve(ctx)
            binding.wrappedItemInfo.text =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, ranked.playCount, ranked.listenedMs)
            binding.wrappedItemBadge.isVisible = ranked.isNewInTop
            binding.root.setOnClickListener { listener.onGenreClick(genre) }
            binding.wrappedItemMenu.setOnClickListener { listener.onGenreMenu(genre) }
        }

        fun bindSkippedSong(skipped: SkippedSong, listener: Listener) {
            val ctx = binding.context
            val song = skipped.song
            binding.wrappedItemRank.text = ctx.getString(R.string.fmt_wrapped_rank, 1)
            binding.wrappedItemCover.bind(song)
            binding.wrappedItemName.text = song.name.resolve(ctx)
            val skips = ctx.getPlural(R.plurals.fmt_wrapped_skips, skipped.skipCount)
            binding.wrappedItemInfo.text =
                ctx.getString(R.string.fmt_two, song.artists.resolveNames(ctx), skips)
            binding.wrappedItemBadge.isVisible = false
            binding.root.setOnClickListener { listener.onSongClick(song) }
            binding.wrappedItemMenu.setOnClickListener { listener.onSongMenu(song) }
        }

        companion object {
            fun from(parent: ViewGroup) =
                RankedItemViewHolder(
                    ItemWrappedRankedItemBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private class PlaylistActionViewHolder
    private constructor(private val binding: ItemWrappedPlaylistActionBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(listener: Listener) {
            binding.wrappedCreatePlaylistBtn.setOnClickListener { listener.onCreateTopPlaylist() }
        }

        companion object {
            fun from(parent: ViewGroup) =
                PlaylistActionViewHolder(
                    ItemWrappedPlaylistActionBinding.inflate(
                        parent.context.inflater,
                        parent,
                        false,
                    ),
                )
        }
    }

    private class RecentItemViewHolder
    private constructor(private val binding: ItemWrappedRecentBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: RecentListeningItem, listener: Listener) {
            val ctx = binding.context
            val song = item.song
            val title = song?.name?.resolve(ctx) ?: item.event.songTitleSnapshot.ifBlank { "?" }
            val artist =
                song?.artists?.resolveNames(ctx) ?: item.event.artistNameSnapshot.ifBlank { "?" }
            val whenStr = WrappedFormatUtil.formatRelativeOrShortDate(ctx, item.event.playedAtMs)

            if (song != null) {
                binding.wrappedRecentCover.bind(song)
            } else {
                binding.wrappedRecentCover.bind(emptyList(), title, R.drawable.ic_song_24)
            }
            binding.wrappedRecentTitle.text = title
            binding.wrappedRecentInfo.text = ctx.getString(R.string.fmt_two, artist, whenStr)
            binding.root.isEnabled = song != null
            binding.root.setOnClickListener { listener.onRecentClick(item) }
            binding.wrappedRecentDelete.setOnClickListener { listener.onRecentDelete(item) }
        }

        companion object {
            fun from(parent: ViewGroup) =
                RecentItemViewHolder(
                    ItemWrappedRecentBinding.inflate(parent.context.inflater, parent, false),
                )
        }
    }

    private companion object {
        val DIFF_CALLBACK =
            object : DiffUtil.ItemCallback<Item>() {
                override fun areItemsTheSame(oldItem: Item, newItem: Item): Boolean =
                    when {
                        oldItem is WrappedListItem.Hero && newItem is WrappedListItem.Hero -> true
                        oldItem is WrappedListItem.Habits && newItem is WrappedListItem.Habits ->
                            true
                        oldItem is WrappedListItem.SongRow && newItem is WrappedListItem.SongRow ->
                            oldItem.ranked.song.uid == newItem.ranked.song.uid
                        oldItem is WrappedListItem.ArtistRow &&
                            newItem is WrappedListItem.ArtistRow ->
                            oldItem.ranked.artist.uid == newItem.ranked.artist.uid
                        oldItem is WrappedListItem.AlbumRow &&
                            newItem is WrappedListItem.AlbumRow ->
                            oldItem.ranked.album.uid == newItem.ranked.album.uid
                        oldItem is WrappedListItem.GenreRow &&
                            newItem is WrappedListItem.GenreRow ->
                            oldItem.ranked.genre.uid == newItem.ranked.genre.uid
                        oldItem is WrappedListItem.MostSkippedRow &&
                            newItem is WrappedListItem.MostSkippedRow ->
                            oldItem.skipped.song.uid == newItem.skipped.song.uid
                        oldItem is WrappedListItem.CreatePlaylistAction &&
                            newItem is WrappedListItem.CreatePlaylistAction -> true
                        oldItem is WrappedListItem.RecentRow &&
                            newItem is WrappedListItem.RecentRow ->
                            oldItem.item.event.id == newItem.item.event.id
                        oldItem is BasicHeader && newItem is BasicHeader ->
                            oldItem.titleRes == newItem.titleRes
                        oldItem is PlainDivider && newItem is PlainDivider ->
                            oldItem.anchor == newItem.anchor
                        else -> false
                    }

                @SuppressLint("DiffUtilEquals")
                override fun areContentsTheSame(oldItem: Item, newItem: Item): Boolean =
                    oldItem == newItem
            }
    }
}
