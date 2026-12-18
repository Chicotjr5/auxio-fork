/*
 * Copyright (c) 2026 Auxio Project
 * WrappedStoriesAdapter.kt is part of Auxio.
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

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemWrappedStoryHabitsBinding
import org.oxycblt.auxio.databinding.ItemWrappedStoryIntroBinding
import org.oxycblt.auxio.databinding.ItemWrappedStorySummaryBinding
import org.oxycblt.auxio.databinding.ItemWrappedStoryTopEntityBinding
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.inflater
import org.oxycblt.auxio.wrapped.domain.ListeningHabits
import org.oxycblt.auxio.wrapped.domain.RankedAlbum
import org.oxycblt.auxio.wrapped.domain.RankedArtist
import org.oxycblt.auxio.wrapped.domain.RankedGenre
import org.oxycblt.auxio.wrapped.domain.RankedSong
import org.oxycblt.auxio.wrapped.domain.SkippedSong
import org.oxycblt.auxio.wrapped.domain.WrappedSummary
import org.oxycblt.musikr.Song

sealed interface WrappedStorySlide {
    data class Intro(val summary: WrappedSummary) : WrappedStorySlide

    data class TopArtist(val artists: List<RankedArtist>) : WrappedStorySlide

    data class TopSong(val songs: List<RankedSong>) : WrappedStorySlide

    data class TopAlbum(val albums: List<RankedAlbum>) : WrappedStorySlide

    data class TopGenre(val genres: List<RankedGenre>) : WrappedStorySlide

    data class MostSkipped(val skipped: SkippedSong) : WrappedStorySlide

    data class Habits(val habits: ListeningHabits) : WrappedStorySlide

    data class Summary(val summary: WrappedSummary) : WrappedStorySlide
}

class WrappedStoriesAdapter(private val listener: Listener) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    interface Listener {
        fun onPlaySong(song: Song)

        fun onShareCard()

        fun onCreatePlaylist()
    }

    private var slides: List<WrappedStorySlide> = emptyList()

    fun submitSlides(newSlides: List<WrappedStorySlide>): Boolean {
        if (slides == newSlides) return false
        slides = newSlides
        notifyDataSetChanged()
        return true
    }

    override fun getItemCount(): Int = slides.size

    override fun getItemViewType(position: Int): Int =
        when (slides[position]) {
            is WrappedStorySlide.Intro -> VIEW_TYPE_INTRO
            is WrappedStorySlide.TopArtist,
            is WrappedStorySlide.TopSong,
            is WrappedStorySlide.TopAlbum,
            is WrappedStorySlide.TopGenre,
            is WrappedStorySlide.MostSkipped -> VIEW_TYPE_TOP_ENTITY
            is WrappedStorySlide.Habits -> VIEW_TYPE_HABITS
            is WrappedStorySlide.Summary -> VIEW_TYPE_SUMMARY
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        when (viewType) {
            VIEW_TYPE_INTRO ->
                IntroViewHolder(
                    ItemWrappedStoryIntroBinding.inflate(parent.context.inflater, parent, false),
                )
            VIEW_TYPE_TOP_ENTITY ->
                TopEntityViewHolder(
                    ItemWrappedStoryTopEntityBinding.inflate(
                        parent.context.inflater,
                        parent,
                        false,
                    ),
                )
            VIEW_TYPE_HABITS ->
                HabitsViewHolder(
                    ItemWrappedStoryHabitsBinding.inflate(parent.context.inflater, parent, false),
                )
            VIEW_TYPE_SUMMARY ->
                SummaryViewHolder(
                    ItemWrappedStorySummaryBinding.inflate(parent.context.inflater, parent, false),
                )
            else -> error("Unknown story slide viewType: $viewType")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        holder.itemView.findViewWithTag<View>("story_card")?.apply {
            scaleX = 1f
            scaleY = 1f
        }
        when (val slide = slides[position]) {
            is WrappedStorySlide.Intro -> (holder as IntroViewHolder).bind(slide.summary)
            is WrappedStorySlide.TopArtist -> (holder as TopEntityViewHolder).bindArtists(slide)
            is WrappedStorySlide.TopSong ->
                (holder as TopEntityViewHolder).bindSongs(slide, listener)
            is WrappedStorySlide.TopAlbum -> (holder as TopEntityViewHolder).bindAlbums(slide)
            is WrappedStorySlide.TopGenre -> (holder as TopEntityViewHolder).bindGenres(slide)
            is WrappedStorySlide.MostSkipped ->
                (holder as TopEntityViewHolder).bindMostSkipped(slide.skipped, listener)
            is WrappedStorySlide.Habits -> (holder as HabitsViewHolder).bind(slide.habits)
            is WrappedStorySlide.Summary ->
                (holder as SummaryViewHolder).bind(slide.summary, listener)
        }
    }

    private class IntroViewHolder(private val binding: ItemWrappedStoryIntroBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(summary: WrappedSummary) {
            val ctx = binding.context
            binding.storyIntroDuration.text =
                WrappedFormatUtil.formatDuration(ctx, summary.totalListenedMs)
            val plays = ctx.getPlural(R.plurals.fmt_wrapped_plays, summary.totalPlays)
            val songs = ctx.getPlural(R.plurals.fmt_song_count, summary.uniqueSongsCount)
            val artists = ctx.getPlural(R.plurals.fmt_artist_count, summary.uniqueArtistsCount)
            binding.storyIntroStats.text = ctx.getString(R.string.fmt_three, plays, songs, artists)
        }
    }

    private class TopEntityViewHolder(private val binding: ItemWrappedStoryTopEntityBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bindArtists(slide: WrappedStorySlide.TopArtist) {
            val ctx = binding.context
            val top = slide.artists.first()
            binding.storyEntityKicker.setText(R.string.lbl_wrapped_story_top_artist)
            binding.storyEntityCover.bind(top.artist)
            binding.storyEntityTitle.text = top.artist.name.resolve(ctx)
            binding.storyEntitySubtitle.text =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, top.playCount, top.listenedMs)
            binding.storyEntityPlayBtn.isVisible = false
            populateRunners(
                slide.artists.drop(1).map {
                    "${it.rank}. ${it.artist.name.resolve(ctx)}"
                },
            )
        }

        fun bindSongs(slide: WrappedStorySlide.TopSong, listener: Listener) {
            val ctx = binding.context
            val top = slide.songs.first()
            binding.storyEntityKicker.setText(R.string.lbl_wrapped_story_top_song)
            binding.storyEntityCover.bind(top.song)
            binding.storyEntityTitle.text = top.song.name.resolve(ctx)
            binding.storyEntitySubtitle.text =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, top.playCount, top.listenedMs)
            binding.storyEntityPlayBtn.isVisible = true
            binding.storyEntityPlayBtn.setOnClickListener { listener.onPlaySong(top.song) }
            populateRunners(
                slide.songs.drop(1).take(4).map {
                    "${it.rank}. ${it.song.name.resolve(ctx)}"
                },
            )
        }

        fun bindAlbums(slide: WrappedStorySlide.TopAlbum) {
            val ctx = binding.context
            val top = slide.albums.first()
            binding.storyEntityKicker.setText(R.string.lbl_wrapped_story_top_album)
            binding.storyEntityCover.bind(top.album)
            binding.storyEntityTitle.text = top.album.name.resolve(ctx)
            binding.storyEntitySubtitle.text =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, top.playCount, top.listenedMs)
            binding.storyEntityPlayBtn.isVisible = false
            populateRunners(
                slide.albums.drop(1).map {
                    "${it.rank}. ${it.album.name.resolve(ctx)}"
                },
            )
        }

        fun bindGenres(slide: WrappedStorySlide.TopGenre) {
            val ctx = binding.context
            val top = slide.genres.first()
            binding.storyEntityKicker.setText(R.string.lbl_wrapped_story_top_genre)
            binding.storyEntityCover.bind(top.genre)
            binding.storyEntityTitle.text = top.genre.name.resolve(ctx)
            binding.storyEntitySubtitle.text =
                WrappedFormatUtil.formatPlaysAndDuration(ctx, top.playCount, top.listenedMs)
            binding.storyEntityPlayBtn.isVisible = false
            populateRunners(
                slide.genres.drop(1).map {
                    "${it.rank}. ${it.genre.name.resolve(ctx)}"
                },
            )
        }

        fun bindMostSkipped(skipped: SkippedSong, listener: Listener) {
            val ctx = binding.context
            val song = skipped.song
            binding.storyEntityKicker.setText(R.string.lbl_wrapped_story_most_skipped)
            binding.storyEntityCover.bind(song)
            binding.storyEntityTitle.text = song.name.resolve(ctx)
            binding.storyEntitySubtitle.text =
                ctx.getPlural(R.plurals.fmt_wrapped_skips, skipped.skipCount)
            binding.storyEntityPlayBtn.isVisible = true
            binding.storyEntityPlayBtn.setOnClickListener { listener.onPlaySong(song) }
            populateRunners(emptyList())
        }

        private fun populateRunners(lines: List<String>) {
            val container = binding.storyEntityRunners
            container.removeAllViews()
            container.isVisible = lines.isNotEmpty()
            val ctx = binding.context
            val secondaryColor = ctx.getAttrColorCompat(android.R.attr.textColorSecondary)
            for (line in lines) {
                val tv =
                    TextView(ctx).apply {
                        text = line
                        setTextAppearance(MR.style.TextAppearance_Material3_BodyMedium)
                        setTextColor(secondaryColor)
                        textAlignment = View.TEXT_ALIGNMENT_CENTER
                    }
                container.addView(tv)
            }
        }
    }

    private class HabitsViewHolder(private val binding: ItemWrappedStoryHabitsBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(habits: ListeningHabits) {
            val ctx = binding.context
            binding.storyHabitsHour.text =
                "${ctx.getString(R.string.lbl_wrapped_favorite_hour)}: ${WrappedFormatUtil.formatHour(ctx, habits.favoriteHour)}"
            binding.storyHabitsDay.text =
                "${ctx.getString(R.string.lbl_wrapped_favorite_day)}: ${WrappedFormatUtil.formatDayOfWeek(habits.favoriteDayOfWeek)}"
            binding.storyHabitsStreak.text =
                "${ctx.getString(R.string.lbl_wrapped_longest_streak)}: ${ctx.getPlural(R.plurals.fmt_wrapped_streak_days, habits.longestStreakDays)}"
            binding.storyHabitsChart.setBuckets(habits.activityBuckets)
        }
    }

    private class SummaryViewHolder(private val binding: ItemWrappedStorySummaryBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(summary: WrappedSummary, listener: Listener) {
            val ctx = binding.context
            binding.storySummaryDuration.text =
                WrappedFormatUtil.formatDuration(ctx, summary.totalListenedMs)
            binding.storySummarySongs.text =
                ctx.getPlural(R.plurals.fmt_song_count, summary.uniqueSongsCount)
            binding.storySummaryPlays.text =
                ctx.getPlural(R.plurals.fmt_wrapped_plays, summary.totalPlays)

            val topArtist = summary.topArtists.firstOrNull()?.artist?.name?.resolve(ctx)
            binding.storySummaryTopArtist.isVisible = topArtist != null
            if (topArtist != null) {
                binding.storySummaryTopArtist.text =
                    "${ctx.getString(R.string.lbl_wrapped_story_top_artist)}: $topArtist"
            }

            val topSong = summary.topSongs.firstOrNull()?.song
            val topAlbum = summary.topAlbums.firstOrNull()?.album
            binding.storySummaryCoversRow.isVisible = topSong != null || topAlbum != null

            binding.storySummarySongContainer.isVisible = topSong != null
            if (topSong != null) {
                binding.storySummarySongCover.bind(topSong)
                binding.storySummarySongTitle.text = topSong.name.resolve(ctx)
            }

            binding.storySummaryAlbumContainer.isVisible = topAlbum != null
            if (topAlbum != null) {
                binding.storySummaryAlbumCover.bind(topAlbum)
                binding.storySummaryAlbumTitle.text = topAlbum.name.resolve(ctx)
            }

            binding.storySummaryShareBtn.setOnClickListener { listener.onShareCard() }
            binding.storySummaryPlaylistBtn.isVisible = summary.topSongs.isNotEmpty()
            binding.storySummaryPlaylistBtn.setOnClickListener { listener.onCreatePlaylist() }
        }
    }

    private companion object {
        const val VIEW_TYPE_INTRO = 1
        const val VIEW_TYPE_TOP_ENTITY = 2
        const val VIEW_TYPE_HABITS = 3
        const val VIEW_TYPE_SUMMARY = 4
    }
}
