/*
 * Copyright (c) 2026 Auxio Project
 * SleepTimerDialog.kt is part of Auxio.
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
import androidx.core.view.isVisible
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogSleepTimerBinding
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast

@AndroidEntryPoint
class SleepTimerDialog : ViewBindingMaterialDialogFragment<DialogSleepTimerBinding>() {
    @Inject lateinit var sleepTimerManager: SleepTimerManager

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogSleepTimerBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        super.onConfigDialog(builder)
        builder
            .setTitle(R.string.lbl_sleep_timer)
            .setPositiveButton(R.string.lbl_ok) { _, _ ->
                val raw = requireBinding().sleepCustomInput.text?.toString()?.trim().orEmpty()
                val minutes = raw.toLongOrNull()
                if (minutes != null && minutes > 0L) {
                    val fadeOut = requireBinding().sleepFadeSwitch.isChecked
                    sleepTimerManager.startCountdown(minutes * 60_000L, fadeOut)
                    requireContext().showToast(R.string.lng_sleep_timer_started)
                }
            }
            .setNegativeButton(R.string.lbl_cancel, null)
    }

    override fun onBindingCreated(binding: DialogSleepTimerBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        val presets =
            listOf(
                binding.sleepPreset5 to 5L,
                binding.sleepPreset10 to 10L,
                binding.sleepPreset15 to 15L,
                binding.sleepPreset30 to 30L,
                binding.sleepPreset45 to 45L,
                binding.sleepPreset60 to 60L,
            )
        for ((chip, minutes) in presets) {
            chip.setOnClickListener {
                sleepTimerManager.startCountdown(
                    minutes * 60_000L,
                    binding.sleepFadeSwitch.isChecked,
                )
                requireContext().showToast(R.string.lng_sleep_timer_started)
                dismiss()
            }
        }

        binding.sleepEndOfTrackBtn.setOnClickListener {
            sleepTimerManager.startEndOfTrack()
            requireContext().showToast(R.string.lng_sleep_timer_end_of_track)
            dismiss()
        }

        binding.sleepTimerCancelBtn.setOnClickListener { sleepTimerManager.cancel() }

        collectImmediately(sleepTimerManager.state, ::updateState)
    }

    private fun updateState(state: SleepTimerState) {
        val binding = requireBinding()
        when (state) {
            is SleepTimerState.Inactive -> {
                binding.sleepTimerStatusCard.isVisible = false
            }
            is SleepTimerState.Countdown -> {
                binding.sleepTimerStatusCard.isVisible = true
                val totalSeconds = (state.remainingMs / 1000L).coerceAtLeast(0L)
                val minutes = totalSeconds / 60L
                val seconds = totalSeconds % 60L
                val formatted = String.format(Locale.US, "%d:%02d", minutes, seconds)
                binding.sleepTimerStatusText.text =
                    getString(R.string.fmt_sleep_remaining, formatted)
            }
            is SleepTimerState.EndOfTrack -> {
                binding.sleepTimerStatusCard.isVisible = true
                binding.sleepTimerStatusText.text = getString(R.string.lbl_sleep_end_of_track)
            }
        }
    }
}
