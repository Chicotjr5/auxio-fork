/*
 * Copyright (c) 2022 Auxio Project
 * PlaybackBarFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.widget.TooltipCompat
import androidx.fragment.app.activityViewModels
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentPlaybackBarBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.smart.FavoritesRepository
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingFragment] that shows the current playback state in a compact manner.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class PlaybackBarFragment : ViewBindingFragment<FragmentPlaybackBarBinding>() {
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    @Inject lateinit var favoritesRepository: FavoritesRepository
    private var favoriteAnimator: AnimatorSet? = null

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentPlaybackBarBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentPlaybackBarBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)

        // --- UI SETUP ---
        binding.root.apply {
            setOnClickListener { playbackModel.openPlayback() }
            setOnLongClickListener {
                playbackModel.song.value?.let(detailModel::showAlbum)
                true
            }
        }

        // Set up marquee on song information
        binding.playbackSong.isSelected = true
        binding.playbackInfo.isSelected = true

        // Set up actions
        binding.playbackPlayPause.setOnClickListener { playbackModel.togglePlaying() }

        // -- VIEWMODEL SETUP ---
        collectImmediately(playbackModel.song, ::updateSong)
        collectImmediately(playbackModel.isPlaying, ::updatePlaying)
        collectImmediately(playbackModel.positionDs, ::updatePosition)
        collectImmediately(
            playbackModel.currentBarAction,
            playbackModel.repeatMode,
            playbackModel.isShuffled,
            ::updateBarAction,
        )
        collectImmediately(playbackModel.song, favoritesRepository.favoriteAddedMs) { _, _ ->
            if (playbackModel.currentBarAction.value == ActionMode.FAVORITE) {
                updateFavoriteBarAction()
            }
        }
    }

    override fun onDestroyBinding(binding: FragmentPlaybackBarBinding) {
        super.onDestroyBinding(binding)
        favoriteAnimator?.cancel()
        favoriteAnimator = null
        binding.playbackSecondaryAction.clearPendingIcon()
        // Marquee elements leak if they are not disabled when the views are destroyed.
        binding.playbackSong.isSelected = false
        binding.playbackInfo.isSelected = false
    }

    private fun updateSong(song: Song?) {
        if (song == null) {
            // Nothing to do.
            return
        }

        val context = requireContext()
        val binding = requireBinding()
        binding.playbackCover.bind(song)
        binding.playbackSong.text = song.name.resolve(context)
        binding.playbackInfo.text = song.artists.resolveNames(context)
        binding.playbackProgressBar.max = song.durationMs.msToDs().toInt()
    }

    private fun updatePlaying(isPlaying: Boolean) {
        requireBinding().playbackPlayPause.isChecked = isPlaying
    }

    private fun updatePosition(positionDs: Long) {
        requireBinding().playbackProgressBar.progress = positionDs.toInt()
    }

    private fun updateBarAction(
        actionMode: ActionMode,
        repeatMode: RepeatMode,
        isShuffled: Boolean,
    ) {
        val binding = requireBinding()
        if (
            binding.playbackSecondaryAction.tag != actionMode && actionMode != ActionMode.FAVORITE
        ) {
            favoriteAnimator?.cancel()
            favoriteAnimator = null
            binding.playbackSecondaryAction.apply {
                scaleX = 1f
                scaleY = 1f
                isEnabled = true
                TooltipCompat.setTooltipText(this, null)
            }
        }
        when (actionMode) {
            ActionMode.NEXT -> {
                L.d("Using skip next action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setIconResource(R.drawable.ic_skip_next_24)
                        contentDescription = getString(R.string.desc_skip_next)
                        setOnClickListener { playbackModel.next() }
                        isChecked = false
                        tag = actionMode
                    }
                }
            }
            ActionMode.REPEAT -> {
                L.d("Using repeat mode action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        contentDescription = getString(R.string.desc_change_repeat)
                        setOnClickListener { playbackModel.toggleRepeatMode() }
                        tag = actionMode
                    }
                    setIconResource(repeatMode.icon)
                    isChecked = repeatMode != RepeatMode.NONE
                }
            }
            ActionMode.SHUFFLE -> {
                L.d("Using shuffle action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setIconResource(R.drawable.sel_shuffle_state_24)
                        contentDescription = getString(R.string.desc_shuffle)
                        setOnClickListener { playbackModel.toggleShuffled() }
                        tag = actionMode
                    }
                    isChecked = isShuffled
                }
            }
            ActionMode.FAVORITE -> {
                L.d("Using favorite action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setOnClickListener {
                            val current = playbackModel.song.value ?: return@setOnClickListener
                            val added = favoritesRepository.toggle(current.uid)
                            animateFavoriteButton(added)
                            requireContext()
                                .showToast(
                                    if (added) {
                                        R.string.lng_favorite_added
                                    } else {
                                        R.string.lng_favorite_removed
                                    },
                                )
                        }
                        tag = actionMode
                    }
                }
                updateFavoriteBarAction()
            }
        }
    }

    private fun updateFavoriteBarAction() {
        val binding = binding ?: return
        val song = playbackModel.song.value
        val isFav = song != null && song.uid in favoritesRepository.favoriteAddedMs.value
        val title =
            getString(if (isFav) R.string.lbl_favorite_remove else R.string.lbl_favorite_add)
        val iconRes = if (isFav) R.drawable.ic_favorite_24 else R.drawable.ic_favorite_border_24
        binding.playbackSecondaryAction.apply {
            isEnabled = song != null
            isChecked = isFav
            setIconResource(iconRes)
            contentDescription = title
            TooltipCompat.setTooltipText(this, title)
        }
    }

    private fun animateFavoriteButton(added: Boolean) {
        val button = binding?.playbackSecondaryAction ?: return
        favoriteAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            button.scaleX = 1f
            button.scaleY = 1f
            return
        }
        val peak = if (added) 1.32f else 0.85f
        val up =
            AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(button, View.SCALE_X, 1f, peak),
                    ObjectAnimator.ofFloat(button, View.SCALE_Y, 1f, peak),
                )
                duration = if (added) 130L else 100L
                interpolator = FastOutSlowInInterpolator()
            }
        val down =
            AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(button, View.SCALE_X, peak, 1f),
                    ObjectAnimator.ofFloat(button, View.SCALE_Y, peak, 1f),
                )
                duration = if (added) 260L else 160L
                interpolator = if (added) OvershootInterpolator(2.0f) else DecelerateInterpolator()
            }
        favoriteAnimator =
            AnimatorSet().apply {
                playSequentially(up, down)
                start()
            }
    }
}
