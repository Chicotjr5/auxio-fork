/*
 * Copyright (c) 2022 Auxio Project
 * SongDetailDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.detail

import android.os.Bundle
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogSongDetailBinding
import org.oxycblt.auxio.detail.list.SongProperty
import org.oxycblt.auxio.detail.list.SongPropertyAdapter
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.wrapped.data.ListeningHistoryRepository
import org.oxycblt.auxio.wrapped.data.SongPlayStats
import org.oxycblt.auxio.wrapped.ui.WrappedFormatUtil
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingMaterialDialogFragment] that shows information about a Song.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@OptIn(ExperimentalCoroutinesApi::class)
@AndroidEntryPoint
class SongDetailDialog : ViewBindingMaterialDialogFragment<DialogSongDetailBinding>() {
    private val detailModel: DetailViewModel by activityViewModels()
    // Information about what song to display is initially within the navigation arguments
    // as a UID, as that is the only safe way to parcel an song.
    private val args: SongDetailDialogArgs by navArgs()
    private val detailAdapter = SongPropertyAdapter()

    @Inject lateinit var historyRepository: ListeningHistoryRepository

    private var currentProps: List<SongProperty> = emptyList()
    private var currentStats: SongPlayStats? = null
    private var currentSkipCount: Int = 0

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogSongDetailBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        super.onConfigDialog(builder)
        builder.setTitle(R.string.lbl_props).setPositiveButton(R.string.lbl_ok, null)
    }

    override fun onBindingCreated(binding: DialogSongDetailBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        binding.detailProperties.adapter = detailAdapter
        // DetailViewModel handles most initialization from the navigation argument.
        detailModel.setSong(args.songUid)
        detailModel.toShow.consume()
        collectImmediately(detailModel.currentSong, ::updateSong)
        collectImmediately(detailModel.currentSongProperties, ::updateSongProperties)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                detailModel.currentSong
                    .flatMapLatest { song ->
                        if (song != null) historyRepository.observeSongStats(song.uid)
                        else flowOf(null)
                    }
                    .collect(::updateSongStats)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                detailModel.currentSong
                    .flatMapLatest { song ->
                        if (song != null) historyRepository.observeSongSkipCount(song.uid)
                        else flowOf(0)
                    }
                    .collect(::updateSkipCount)
            }
        }
    }

    private fun updateSong(song: Song?) {
        L.d("No song to show, navigating away")
        if (song == null) {
            findNavController().navigateUp()
            return
        }
    }

    private fun updateSongProperties(songProperties: List<SongProperty>) {
        currentProps = songProperties
        renderProperties()
    }

    private fun updateSongStats(stats: SongPlayStats?) {
        currentStats = stats
        renderProperties()
    }

    private fun updateSkipCount(skipCount: Int) {
        currentSkipCount = skipCount
        renderProperties()
    }

    private fun renderProperties() {
        val props = currentProps.toMutableList()
        val stats = currentStats
        val ctx = requireContext()
        if (stats != null && stats.playCount > 0) {
            val playsStr = ctx.getPlural(R.plurals.fmt_wrapped_plays, stats.playCount)
            val lastStr =
                ctx.getString(
                    R.string.fmt_wrapped_last_played,
                    WrappedFormatUtil.formatRelativeOrShortDate(ctx, stats.lastPlayedAtMs),
                )
            props +=
                SongProperty(
                    R.string.lbl_wrapped_plays,
                    SongProperty.Value.Text(ctx.getString(R.string.fmt_two, playsStr, lastStr)),
                )
        }
        if (currentSkipCount > 0) {
            props +=
                SongProperty(
                    R.string.lbl_wrapped_skips,
                    SongProperty.Value.Text(
                        ctx.getPlural(R.plurals.fmt_wrapped_skips, currentSkipCount),
                    ),
                )
        }
        detailAdapter.update(props, UpdateInstructions.Replace(0))
    }
}
