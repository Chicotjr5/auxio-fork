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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.R as AR
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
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
import org.oxycblt.auxio.util.recycler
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
    private val progressFills = mutableListOf<View>()
    private var lastSummary: WrappedSummary? = null
    private var slideCount = 0
    private var progressAnimator: ValueAnimator? = null
    private var cardAnimator: Animator? = null
    private var animatedCard: View? = null
    private var progressCancelled = false
    private var isAutoPlayEnabled = true
    private var isUserDragging = false
    private var hasAnimatedFirstPage = false
    private var pendingAnimationPosition = RecyclerView.NO_POSITION
    private var lastAnimatedPosition = RecyclerView.NO_POSITION

    private val pageChangeCallback =
        object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                startProgressFor(position)
                if (hasAnimatedFirstPage || position > 0) {
                    pendingAnimationPosition = position
                    if (binding?.wrappedStoriesPager?.scrollState == ViewPager2.SCROLL_STATE_IDLE) {
                        consumePendingAnimation()
                    }
                } else {
                    hasAnimatedFirstPage = true
                    lastAnimatedPosition = position
                }
            }

            override fun onPageScrollStateChanged(state: Int) {
                when (state) {
                    ViewPager2.SCROLL_STATE_DRAGGING -> {
                        isUserDragging = true
                        progressAnimator?.pause()
                        cancelCardAnimator()
                    }
                    ViewPager2.SCROLL_STATE_IDLE -> {
                        isUserDragging = false
                        val current = binding?.wrappedStoriesPager?.currentItem ?: 0
                        if (isAutoPlayEnabled && isResumed && current < slideCount - 1) {
                            progressAnimator?.resume()
                        }
                        consumePendingAnimation()
                    }
                    else -> Unit
                }
            }
        }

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

        binding.wrappedStoriesPager.apply {
            adapter = storiesAdapter
            recycler().apply {
                clipChildren = false
                clipToPadding = false
            }
            registerOnPageChangeCallback(pageChangeCallback)
        }

        binding.wrappedStoriesAutoplayBtn.setOnClickListener { toggleAutoPlay() }
        binding.wrappedStoriesCloseBtn.setOnClickListener { findNavController().navigateUp() }
        binding.wrappedStoriesShareBtn.setOnClickListener { onShareCard() }

        updateAutoplayButton(binding.wrappedStoriesPager.currentItem)
        collectImmediately(wrappedModel.summary, ::updateSummary)
    }

    override fun onResume() {
        super.onResume()
        val current = binding?.wrappedStoriesPager?.currentItem ?: 0
        if (isAutoPlayEnabled && !isUserDragging && current < slideCount - 1) {
            progressAnimator?.resume()
        }
    }

    override fun onPause() {
        super.onPause()
        progressAnimator?.pause()
    }

    override fun onDestroyBinding(binding: FragmentWrappedStoriesBinding) {
        cancelProgressAnimator()
        cancelCardAnimator()
        pendingAnimationPosition = RecyclerView.NO_POSITION
        lastAnimatedPosition = RecyclerView.NO_POSITION
        hasAnimatedFirstPage = false
        binding.wrappedStoriesConfetti.clear()
        progressFills.clear()
        binding.wrappedStoriesPager.unregisterOnPageChangeCallback(pageChangeCallback)
        binding.wrappedStoriesPager.adapter = null
        super.onDestroyBinding(binding)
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
        val changed = storiesAdapter.submitSlides(slides)
        slideCount = slides.size
        if (changed || progressFills.size != slides.size) {
            val currentPos =
                binding.wrappedStoriesPager.currentItem.coerceIn(
                    0,
                    (slides.size - 1).coerceAtLeast(0),
                )
            rebuildProgressBars(slides.size, currentPos)
            startProgressFor(currentPos)
        }
    }

    private fun buildSlides(summary: WrappedSummary): List<WrappedStorySlide> {
        val slides = mutableListOf<WrappedStorySlide>()
        slides += WrappedStorySlide.Intro(summary)
        if (summary.topArtists.isNotEmpty()) {
            slides += WrappedStorySlide.TopArtist(summary.topArtists)
        }
        if (summary.topSongs.isNotEmpty()) slides += WrappedStorySlide.TopSong(summary.topSongs)
        if (summary.topAlbums.isNotEmpty()) slides += WrappedStorySlide.TopAlbum(summary.topAlbums)
        if (summary.topGenres.isNotEmpty()) slides += WrappedStorySlide.TopGenre(summary.topGenres)
        summary.mostSkippedSong?.let { slides += WrappedStorySlide.MostSkipped(it) }
        summary.habits?.let { slides += WrappedStorySlide.Habits(it) }
        slides += WrappedStorySlide.Summary(summary)
        return slides
    }

    private fun rebuildProgressBars(count: Int, activePos: Int) {
        val container = requireBinding().wrappedStoriesProgressContainer
        container.removeAllViews()
        progressFills.clear()
        val gapPx = resources.getDimensionPixelSize(R.dimen.spacing_tiny)
        val cornerRadius = resources.displayMetrics.density * 2f
        val activeColor = requireContext().getAttrColorCompat(AR.attr.colorPrimary).defaultColor
        val inactiveColor =
            requireContext().getAttrColorCompat(MR.attr.colorSurfaceContainerHighest).defaultColor

        for (i in 0 until count) {
            val track =
                FrameLayout(requireContext()).apply {
                    background =
                        GradientDrawable().apply {
                            setColor(inactiveColor)
                            this.cornerRadius = cornerRadius
                        }
                    clipToOutline = true
                }
            val fill =
                View(requireContext()).apply {
                    background =
                        GradientDrawable().apply {
                            setColor(activeColor)
                            this.cornerRadius = cornerRadius
                        }
                    pivotX = 0f
                    scaleX = if (i < activePos) 1f else 0f
                }
            track.addView(
                fill,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            progressFills += fill

            val params =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i < count - 1) marginEnd = gapPx
                }
            container.addView(track, params)
        }
    }

    private fun startProgressFor(position: Int) {
        cancelProgressAnimator()
        if (slideCount <= 0 || progressFills.isEmpty()) return

        for (i in progressFills.indices) {
            progressFills[i].scaleX = if (i < position) 1f else 0f
        }

        val isLastSlide = position >= slideCount - 1
        updateAutoplayButton(position)
        if (isLastSlide) {
            progressFills[position].scaleX = 1f
            return
        }

        val activeFill = progressFills.getOrNull(position) ?: return
        progressCancelled = false
        val animator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = AUTO_ADVANCE_MS
                interpolator = LinearInterpolator()
                addUpdateListener { anim -> activeFill.scaleX = anim.animatedValue as Float }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (
                                !progressCancelled &&
                                    isAutoPlayEnabled &&
                                    isResumed &&
                                    position < slideCount - 1
                            ) {
                                binding?.wrappedStoriesPager?.setCurrentItem(position + 1, true)
                            }
                        }
                    },
                )
            }
        progressAnimator = animator
        animator.start()
        if (!isAutoPlayEnabled || isUserDragging || !isResumed) {
            animator.pause()
        }
    }

    private fun cancelProgressAnimator() {
        progressCancelled = true
        progressAnimator?.cancel()
        progressAnimator = null
    }

    private fun toggleAutoPlay() {
        val pager = binding?.wrappedStoriesPager ?: return
        val current = pager.currentItem
        isAutoPlayEnabled = !isAutoPlayEnabled
        if (isAutoPlayEnabled) {
            if (current >= slideCount - 1 && slideCount > 1) {
                pager.setCurrentItem(0, true)
            } else {
                val anim = progressAnimator
                if (anim == null || !anim.isStarted) {
                    startProgressFor(current)
                } else {
                    anim.resume()
                }
            }
        } else {
            progressAnimator?.pause()
        }
        updateAutoplayButton(pager.currentItem)
    }

    private fun updateAutoplayButton(position: Int) {
        val btn = binding?.wrappedStoriesAutoplayBtn ?: return
        val isLastSlide = slideCount > 0 && position >= slideCount - 1
        btn.isVisible = slideCount > 1 && !isLastSlide
        btn.setIconResource(
            if (isAutoPlayEnabled) R.drawable.ic_pause_24 else R.drawable.ic_play_24,
        )
        btn.contentDescription =
            getString(
                if (isAutoPlayEnabled) {
                    R.string.desc_wrapped_autoplay_pause
                } else {
                    R.string.desc_wrapped_autoplay_play
                },
            )
    }

    private fun cancelCardAnimator() {
        cardAnimator?.cancel()
        cardAnimator = null
        animatedCard?.apply {
            scaleX = 1f
            scaleY = 1f
        }
        animatedCard = null
    }

    private fun consumePendingAnimation() {
        val pager = binding?.wrappedStoriesPager ?: return
        val pos = pendingAnimationPosition
        if (pos == RecyclerView.NO_POSITION) return
        if (pager.currentItem != pos) {
            pendingAnimationPosition = RecyclerView.NO_POSITION
            return
        }
        pendingAnimationPosition = RecyclerView.NO_POSITION
        if (pos == lastAnimatedPosition) return
        lastAnimatedPosition = pos
        hasAnimatedFirstPage = true
        animateCardAndConfetti(pos)
    }

    private fun animateCardAndConfetti(position: Int, retryCount: Int = 0) {
        val b = binding ?: return
        if (b.wrappedStoriesPager.currentItem != position) return
        val holder = b.wrappedStoriesPager.recycler().findViewHolderForAdapterPosition(position)
        if (holder == null) {
            if (retryCount < 6) {
                b.wrappedStoriesPager.post { animateCardAndConfetti(position, retryCount + 1) }
            }
            return
        }

        val card = holder.itemView.findViewWithTag<View>("story_card") ?: return
        cancelCardAnimator()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            card.scaleX = 1f
            card.scaleY = 1f
            return
        }

        animatedCard = card
        card.scaleX = 0.96f
        card.scaleY = 0.96f

        val expand =
            AnimatorSet().apply {
                duration = 300L
                interpolator = FastOutSlowInInterpolator()
                playTogether(
                    ObjectAnimator.ofFloat(card, View.SCALE_X, 0.96f, 1.04f),
                    ObjectAnimator.ofFloat(card, View.SCALE_Y, 0.96f, 1.04f),
                )
            }

        val contract =
            AnimatorSet().apply {
                duration = 260L
                interpolator = AccelerateDecelerateInterpolator()
                playTogether(
                    ObjectAnimator.ofFloat(card, View.SCALE_X, 1.04f, 0.97f),
                    ObjectAnimator.ofFloat(card, View.SCALE_Y, 1.04f, 0.97f),
                )
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationStart(animation: Animator) {
                            emitConfettiFromCard(card)
                        }
                    },
                )
            }

        val settle =
            AnimatorSet().apply {
                duration = 280L
                interpolator = DecelerateInterpolator()
                playTogether(
                    ObjectAnimator.ofFloat(card, View.SCALE_X, 0.97f, 1.0f),
                    ObjectAnimator.ofFloat(card, View.SCALE_Y, 0.97f, 1.0f),
                )
            }

        cardAnimator =
            AnimatorSet().apply {
                playSequentially(expand, contract, settle)
                start()
            }
    }

    private fun emitConfettiFromCard(card: View) {
        val confetti = binding?.wrappedStoriesConfetti ?: return
        if (!card.isAttachedToWindow || !confetti.isAttachedToWindow) return

        val cardLoc = IntArray(2)
        val confettiLoc = IntArray(2)
        card.getLocationInWindow(cardLoc)
        confetti.getLocationInWindow(confettiLoc)

        val left = (cardLoc[0] - confettiLoc[0]).toFloat()
        val top = (cardLoc[1] - confettiLoc[1]).toFloat()
        val width = card.width * card.scaleX
        val height = card.height * card.scaleY
        confetti.burstFromCardSides(RectF(left, top, left + width, top + height))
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

    private companion object {
        const val AUTO_ADVANCE_MS = 5_000L
    }
}
