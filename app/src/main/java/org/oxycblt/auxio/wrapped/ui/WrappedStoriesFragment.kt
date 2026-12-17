/*
 * Copyright (c) 2026 Auxio Project
 * WrappedStoriesFragment.kt is part of Auxio.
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
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.R as AR
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.R as MR
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentWrappedStoriesBinding
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.wrapped.WrappedViewModel
import org.oxycblt.auxio.wrapped.domain.WrappedSummary
import org.oxycblt.auxio.wrapped.share.WrappedCardRenderer
import org.oxycblt.musikr.Song

@AndroidEntryPoint
class WrappedStoriesFragment :
    ViewBindingFragment<FragmentWrappedStoriesBinding>(), WrappedStoriesAdapter.Listener {
    private val wrappedModel: WrappedViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()

    @Inject lateinit var cardRenderer: WrappedCardRenderer

    private val storiesAdapter = WrappedStoriesAdapter(this)
    private var lastSummary: WrappedSummary? = null
    private var slideCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterTransition = MaterialSharedAxis(MaterialSharedAxis.Y, true)
        returnTransition = MaterialSharedAxis(MaterialSharedAxis.Y, false)
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.Y, true)
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.Y, false)
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentWrappedStoriesBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentWrappedStoriesBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(binding.wrappedStoriesRoot) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.wrappedStoriesTopBar.updatePadding(
                top = sysBars.top + resources.getDimensionPixelSize(R.dimen.spacing_small),
            )
            binding.wrappedStoriesPager.updatePadding(bottom = sysBars.bottom)
            insets
        }

        binding.wrappedStoriesPager.adapter = storiesAdapter
        binding.wrappedStoriesPager.registerOnPageChangeCallback(
            object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    updateProgressBars(position)
                }
            },
        )

        binding.wrappedStoriesCloseBtn.setOnClickListener { findNavController().navigateUp() }
        binding.wrappedStoriesShareBtn.setOnClickListener { onShareCard() }

        collectImmediately(wrappedModel.summary, ::updateSummary)
    }

    override fun onDestroyBinding(binding: FragmentWrappedStoriesBinding) {
        super.onDestroyBinding(binding)
        binding.wrappedStoriesPager.adapter = null
    }

    private fun updateSummary(summary: WrappedSummary) {
        lastSummary = summary
        val binding = requireBinding()
        binding.wrappedStoriesPeriodLabel.text =
            WrappedFormatUtil.formatPeriodLabel(requireContext(), summary)

        if (summary.isEmptyInRange) {
            findNavController().navigateUp()
            return
        }

        val slides = buildSlides(summary)
        slideCount = slides.size
        storiesAdapter.submitSlides(slides)
        rebuildProgressBars(slides.size, binding.wrappedStoriesPager.currentItem)
    }

    private fun buildSlides(summary: WrappedSummary): List<WrappedStorySlide> {
        val slides = mutableListOf<WrappedStorySlide>()
        slides += WrappedStorySlide.Intro(summary)
        if (summary.topArtists.isNotEmpty())
            slides += WrappedStorySlide.TopArtist(summary.topArtists)
        if (summary.topSongs.isNotEmpty()) slides += WrappedStorySlide.TopSong(summary.topSongs)
        if (summary.topAlbums.isNotEmpty()) slides += WrappedStorySlide.TopAlbum(summary.topAlbums)
        if (summary.topGenres.isNotEmpty()) slides += WrappedStorySlide.TopGenre(summary.topGenres)
        summary.habits?.let { slides += WrappedStorySlide.Habits(it) }
        slides += WrappedStorySlide.Summary(summary)
        return slides
    }

    private fun rebuildProgressBars(count: Int, activePos: Int) {
        val container = requireBinding().wrappedStoriesProgressContainer
        container.removeAllViews()
        val gapPx = resources.getDimensionPixelSize(R.dimen.spacing_tiny)
        for (i in 0 until count) {
            val bar = View(requireContext())
            val params =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i < count - 1) marginEnd = gapPx
                }
            container.addView(bar, params)
        }
        updateProgressBars(activePos)
    }

    private fun updateProgressBars(activePos: Int) {
        val container = requireBinding().wrappedStoriesProgressContainer
        val activeColor = requireContext().getAttrColorCompat(AR.attr.colorPrimary).defaultColor
        val inactiveColor =
            requireContext().getAttrColorCompat(MR.attr.colorSurfaceContainerHighest).defaultColor
        for (i in 0 until container.childCount) {
            container
                .getChildAt(i)
                .setBackgroundColor(if (i <= activePos) activeColor else inactiveColor)
        }
    }

    override fun onPlaySong(song: Song) {
        playbackModel.play(song, homeModel.playWith)
    }

    override fun onShareCard() {
        val summary = lastSummary ?: return
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val uri = cardRenderer.renderAndGetUri(ctx, summary)
            if (uri != null) {
                cardRenderer.launchShareIntent(ctx, uri)
            } else {
                ctx.showToast(R.string.err_share_failed)
            }
        }
    }

    override fun onCreatePlaylist() {
        val songs = wrappedModel.topSongsForPlaylist()
        if (songs.isEmpty()) return
        val template =
            WrappedFormatUtil.formatPlaylistTemplate(
                requireContext(),
                wrappedModel.selectedPeriod.value,
            )
        findNavController().navigateUp()
        musicModel.createPlaylist(songs = songs, template = template)
    }
}
