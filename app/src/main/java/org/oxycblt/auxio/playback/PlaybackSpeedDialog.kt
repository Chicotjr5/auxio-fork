/*
 * Copyright (c) 2026 Auxio Project
 * PlaybackSpeedDialog.kt is part of Auxio.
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

import android.os.Bundle
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogPlaybackSpeedBinding
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment

@AndroidEntryPoint
class PlaybackSpeedDialog : ViewBindingMaterialDialogFragment<DialogPlaybackSpeedBinding>() {
    @Inject lateinit var playbackSettings: PlaybackSettings

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogPlaybackSpeedBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        super.onConfigDialog(builder)
        builder
            .setTitle(R.string.lbl_playback_speed)
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.lbl_reset, null)
    }

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? AlertDialog ?: return
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            playbackSettings.playbackSpeed = 1.0f
            playbackSettings.playbackPitch = 1.0f
            val binding = requireBinding()
            binding.playbackSpeedSlider.value = 1.0f
            binding.playbackPitchSlider.value = 1.0f
            binding.playbackSpeedValue.text = formatMultiplier(1.0f)
            binding.playbackPitchValue.text = formatMultiplier(1.0f)
        }
    }

    override fun onBindingCreated(
        binding: DialogPlaybackSpeedBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)

        val initialSpeed = playbackSettings.playbackSpeed.coerceIn(0.5f, 2.5f)
        val initialPitch = playbackSettings.playbackPitch.coerceIn(0.5f, 2.0f)

        binding.playbackSpeedSlider.value = initialSpeed
        binding.playbackSpeedValue.text = formatMultiplier(initialSpeed)
        binding.playbackSpeedSlider.addOnChangeListener { _, value, fromUser ->
            binding.playbackSpeedValue.text = formatMultiplier(value)
            if (fromUser) {
                playbackSettings.playbackSpeed = value
            }
        }

        binding.playbackPitchSlider.value = initialPitch
        binding.playbackPitchValue.text = formatMultiplier(initialPitch)
        binding.playbackPitchSlider.addOnChangeListener { _, value, fromUser ->
            binding.playbackPitchValue.text = formatMultiplier(value)
            if (fromUser) {
                playbackSettings.playbackPitch = value
            }
        }

        binding.playbackSkipSilenceSwitch.isChecked = playbackSettings.skipSilence
        binding.playbackSkipSilenceSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (playbackSettings.skipSilence != isChecked) {
                playbackSettings.skipSilence = isChecked
            }
        }
    }

    private fun formatMultiplier(value: Float): String = String.format(Locale.US, "%.2f×", value)
}
