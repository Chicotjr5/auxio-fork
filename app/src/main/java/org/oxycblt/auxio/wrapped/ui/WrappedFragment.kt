/*
 * Copyright (c) 2026 Auxio Project
 * WrappedFragment.kt is part of Auxio.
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

import android.os.Bundle
import android.view.LayoutInflater
import androidx.core.util.Pair
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentWrappedBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.wrapped.WrappedViewModel
import org.oxycblt.auxio.wrapped.domain.RecentListeningItem
import org.oxycblt.auxio.wrapped.domain.WrappedPeriod
import org.oxycblt.auxio.wrapped.domain.WrappedSummary
import org.oxycblt.auxio.wrapped.domain.localDateToUtcMillis
import org.oxycblt.auxio.wrapped.domain.utcMillisToLocalDate
import org.oxycblt.auxio.wrapped.share.ShareCardVariant
import org.oxycblt.auxio.wrapped.share.WrappedCardRenderer
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Song

@AndroidEntryPoint
class WrappedFragment : ViewBindingFragment<FragmentWrappedBinding>(), WrappedAdapter.Listener {
    private val wrappedModel: WrappedViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    private val listModel: ListViewModel by activityViewModels()

    @Inject lateinit var cardRenderer: WrappedCardRenderer

    private val wrappedAdapter = WrappedAdapter(this)
    private var lastSummary: WrappedSummary? = null

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentWrappedBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentWrappedBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.homeWrappedRecycler.adapter = wrappedAdapter

        binding.wrappedChipWeek.setOnClickListener {
            wrappedModel.selectPeriod(WrappedPeriod.ThisWeek)
        }
        binding.wrappedChipMonth.setOnClickListener {
            wrappedModel.selectPeriod(WrappedPeriod.ThisMonth)
        }
        binding.wrappedChipYear.setOnClickListener {
            wrappedModel.selectPeriod(WrappedPeriod.ThisYear)
        }
        binding.wrappedChipAllTime.setOnClickListener {
            wrappedModel.selectPeriod(WrappedPeriod.AllTime)
        }
        binding.wrappedChipCustom.setOnClickListener { openCustomDatePicker() }
        binding.wrappedManageBtn.setOnClickListener { openManageDialog() }
        binding.wrappedEmptyImport.setOnClickListener { openManageDialog() }
        binding.wrappedResumeBtn.setOnClickListener { wrappedModel.setTrackingPaused(false) }

        collectImmediately(wrappedModel.selectedPeriod, ::updatePeriodChips)
        collectImmediately(wrappedModel.trackingPaused) { paused ->
            requireBinding().wrappedPausedBanner.isVisible = paused
        }
        collectImmediately(wrappedModel.summary, wrappedModel.recentItems, ::updateContent)
    }

    override fun onDestroyBinding(binding: FragmentWrappedBinding) {
        super.onDestroyBinding(binding)
        binding.homeWrappedRecycler.adapter = null
    }

    private fun updatePeriodChips(period: WrappedPeriod) {
        val binding = requireBinding()
        val checkedId =
            when (period) {
                is WrappedPeriod.ThisWeek -> R.id.wrapped_chip_week
                is WrappedPeriod.ThisMonth -> R.id.wrapped_chip_month
                is WrappedPeriod.ThisYear -> R.id.wrapped_chip_year
                is WrappedPeriod.AllTime -> R.id.wrapped_chip_all_time
                is WrappedPeriod.Custom -> R.id.wrapped_chip_custom
            }
        if (binding.wrappedPeriodChips.checkedChipId != checkedId) {
            binding.wrappedPeriodChips.check(checkedId)
        }
        binding.wrappedChipCustom.text =
            if (period is WrappedPeriod.Custom) {
                WrappedFormatUtil.formatPeriodTitle(requireContext(), period)
            } else {
                getString(R.string.lbl_wrapped_custom)
            }
    }

    private fun updateContent(summary: WrappedSummary, recentItems: List<RecentListeningItem>) {
        lastSummary = summary
        val binding = requireBinding()
        val isEmpty = summary.isEmptyInRange

        binding.homeWrappedRecycler.isInvisible = isEmpty
        binding.wrappedEmpty.isInvisible = !isEmpty

        if (isEmpty) {
            wrappedAdapter.update(emptyList(), UpdateInstructions.Diff)
            if (!summary.hasAnyHistoryEver) {
                binding.wrappedEmptyMsg.text = getString(R.string.lng_empty_wrapped_new_user)
                binding.wrappedEmptyAction.text = getString(R.string.lbl_wrapped_shuffle_play)
                binding.wrappedEmptyAction.setOnClickListener { playbackModel.shuffleAll() }
            } else {
                binding.wrappedEmptyMsg.text = getString(R.string.lng_empty_wrapped_range)
                binding.wrappedEmptyAction.text = getString(R.string.lbl_wrapped_view_all_time)
                binding.wrappedEmptyAction.setOnClickListener {
                    wrappedModel.selectPeriod(WrappedPeriod.AllTime)
                }
            }
            return
        }

        val items = buildItems(summary, recentItems)
        wrappedAdapter.update(items, UpdateInstructions.Diff)
    }

    private fun buildItems(
        summary: WrappedSummary,
        recentItems: List<RecentListeningItem>,
    ): List<Item> {
        val items = mutableListOf<Item>()
        if (!summary.isEmptyInRange) {
            items += WrappedListItem.Hero(summary)

            summary.habits?.let { habits ->
                val header = BasicHeader(R.string.lbl_wrapped_habits)
                items += PlainDivider(header)
                items += header
                items += WrappedListItem.Habits(habits)
            }

            if (summary.topSongs.isNotEmpty()) {
                val header = BasicHeader(R.string.lbl_wrapped_top_songs)
                items += PlainDivider(header)
                items += header
                summary.topSongs.take(UI_TOP_SONGS_LIMIT).forEach {
                    items += WrappedListItem.SongRow(it)
                }
                items += WrappedListItem.CreatePlaylistAction
            }

            if (summary.topArtists.isNotEmpty()) {
                val header = BasicHeader(R.string.lbl_wrapped_top_artists)
                items += PlainDivider(header)
                items += header
                summary.topArtists.forEach { items += WrappedListItem.ArtistRow(it) }
            }

            if (summary.topAlbums.isNotEmpty()) {
                val header = BasicHeader(R.string.lbl_wrapped_top_albums)
                items += PlainDivider(header)
                items += header
                summary.topAlbums.forEach { items += WrappedListItem.AlbumRow(it) }
            }

            if (summary.topGenres.isNotEmpty()) {
                val header = BasicHeader(R.string.lbl_wrapped_top_genres)
                items += PlainDivider(header)
                items += header
                summary.topGenres.forEach { items += WrappedListItem.GenreRow(it) }
            }

            summary.mostSkippedSong?.let { skipped ->
                val header = BasicHeader(R.string.lbl_wrapped_most_skipped)
                items += PlainDivider(header)
                items += header
                items += WrappedListItem.MostSkippedRow(skipped)
            }
        }

        if (recentItems.isNotEmpty()) {
            val header = BasicHeader(R.string.lbl_wrapped_recent)
            if (items.isNotEmpty()) {
                items += PlainDivider(header)
            }
            items += header
            recentItems.take(UI_RECENT_LIMIT).forEach { items += WrappedListItem.RecentRow(it) }
        }

        return items
    }

    private fun openManageDialog() {
        WrappedManageDialog().show(childFragmentManager, TAG_MANAGE_DIALOG)
    }

    private fun openCustomDatePicker() {
        val currentPeriod = wrappedModel.selectedPeriod.value
        val builder =
            MaterialDatePicker.Builder.dateRangePicker()
                .setTitleText(R.string.lbl_wrapped_pick_dates)

        if (currentPeriod is WrappedPeriod.Custom) {
            val norm = currentPeriod.normalized()
            builder.setSelection(
                Pair(
                    localDateToUtcMillis(norm.startDate),
                    localDateToUtcMillis(norm.endDate),
                ),
            )
        }

        val picker = builder.build()
        picker.addOnPositiveButtonClickListener { selection ->
            val startMs = selection.first ?: return@addOnPositiveButtonClickListener
            val endMs = selection.second ?: return@addOnPositiveButtonClickListener
            wrappedModel.selectCustomRange(
                utcMillisToLocalDate(startMs),
                utcMillisToLocalDate(endMs),
            )
        }
        picker.addOnCancelListener { updatePeriodChips(wrappedModel.selectedPeriod.value) }
        picker.addOnNegativeButtonClickListener {
            updatePeriodChips(wrappedModel.selectedPeriod.value)
        }
        picker.show(childFragmentManager, TAG_DATE_PICKER)
    }

    override fun onOpenStories() {
        homeModel.showWrappedStories()
    }

    override fun onShareCard() {
        val summary = lastSummary ?: return
        val ctx = requireContext()
        val variants = buildList {
            add(getString(R.string.lbl_wrapped_share_summary_4_5) to ShareCardVariant.SUMMARY_4_5)
            add(getString(R.string.lbl_wrapped_share_summary_9_16) to ShareCardVariant.SUMMARY_9_16)
            if (summary.topSongs.isNotEmpty()) {
                add(
                    getString(R.string.lbl_wrapped_share_top_songs_9_16) to
                        ShareCardVariant.TOP_SONGS_9_16,
                )
            }
            if (summary.topArtists.isNotEmpty()) {
                add(
                    getString(R.string.lbl_wrapped_share_top_artists_9_16) to
                        ShareCardVariant.TOP_ARTISTS_9_16,
                )
            }
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.lbl_wrapped_share_card)
            .setItems(variants.map { it.first }.toTypedArray()) { _, which ->
                val variant = variants[which].second
                viewLifecycleOwner.lifecycleScope.launch {
                    val uri = cardRenderer.renderAndGetUri(ctx, summary, variant)
                    if (uri != null) {
                        cardRenderer.launchShareIntent(ctx, uri)
                    } else {
                        ctx.showToast(R.string.err_share_failed)
                    }
                }
            }
            .show()
    }

    override fun onCreateTopPlaylist() {
        val songs = wrappedModel.topSongsForPlaylist()
        if (songs.isEmpty()) return
        val template =
            WrappedFormatUtil.formatPlaylistTemplate(
                requireContext(),
                wrappedModel.selectedPeriod.value,
            )
        musicModel.createPlaylist(songs = songs, template = template)
    }

    override fun onSongClick(song: Song) {
        playbackModel.play(song, homeModel.playWith)
    }

    override fun onSongMenu(song: Song) {
        listModel.openMenu(R.menu.song, song, homeModel.playWith)
    }

    override fun onArtistClick(artist: Artist) {
        detailModel.showArtist(artist)
    }

    override fun onArtistMenu(artist: Artist) {
        listModel.openMenu(R.menu.parent, artist)
    }

    override fun onAlbumClick(album: Album) {
        detailModel.showAlbum(album)
    }

    override fun onAlbumMenu(album: Album) {
        listModel.openMenu(R.menu.album, album)
    }

    override fun onGenreClick(genre: Genre) {
        detailModel.showGenre(genre)
    }

    override fun onGenreMenu(genre: Genre) {
        listModel.openMenu(R.menu.parent, genre)
    }

    override fun onRecentClick(item: RecentListeningItem) {
        val song = item.song ?: return
        playbackModel.play(song, homeModel.playWith)
    }

    override fun onRecentDelete(item: RecentListeningItem) {
        wrappedModel.deleteEvent(item.event.id)
    }

    private companion object {
        const val UI_TOP_SONGS_LIMIT = 10
        const val UI_RECENT_LIMIT = 20
        const val TAG_DATE_PICKER = "wrapped_date_picker"
        const val TAG_MANAGE_DIALOG = "wrapped_manage_dialog"
    }
}
