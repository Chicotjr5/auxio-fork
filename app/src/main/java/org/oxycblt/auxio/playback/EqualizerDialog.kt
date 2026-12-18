/*
 * Copyright (c) 2026 Auxio Project
 * EqualizerDialog.kt is part of Auxio.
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

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogEqualizerBinding
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.collectImmediately

@AndroidEntryPoint
class EqualizerDialog : ViewBindingMaterialDialogFragment<DialogEqualizerBinding>() {
    @Inject lateinit var equalizerController: EqualizerController

    private val bandSliders = mutableListOf<Slider>()
    private val bandValueLabels = mutableListOf<TextView>()
    private val presetChips = mutableListOf<Chip>()
    private var builtBandCount = -1
    private var builtPresetCount = -1
    private var isUpdatingUi = false

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogEqualizerBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        builder
            .setTitle(R.string.lbl_equalizer)
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.lbl_equalizer_reset, null)
    }

    override fun onStart() {
        super.onStart()
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
            equalizerController.reset()
        }
    }

    override fun onBindingCreated(binding: DialogEqualizerBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        binding.eqEnableSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingUi) {
                equalizerController.setEnabled(isChecked)
            }
        }
        binding.eqBassSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isUpdatingUi) {
                equalizerController.setBassBoostStrength(value.toInt())
            }
        }
        collectImmediately(equalizerController.state, ::renderState)
    }

    override fun onDestroyBinding(binding: DialogEqualizerBinding) {
        super.onDestroyBinding(binding)
        bandSliders.clear()
        bandValueLabels.clear()
        presetChips.clear()
        builtBandCount = -1
        builtPresetCount = -1
    }

    private fun renderState(state: EqualizerState) {
        val binding = binding ?: return
        isUpdatingUi = true
        try {
            val minVal = state.minBandLevelMb.toFloat()
            val maxVal = state.maxBandLevelMb.toFloat()
            val validRange = minVal < maxVal
            binding.eqEnableSwitch.isEnabled = state.isAvailable && validRange
            binding.eqEnableSwitch.isChecked = state.isEnabled
            binding.eqUnavailableMsg.isVisible = !state.isAvailable || !validRange
            binding.eqControlsContainer.isVisible = state.isAvailable && validRange
            if (!state.isAvailable || !validRange) return

            if (builtPresetCount != state.presetNames.size) {
                builtPresetCount = state.presetNames.size
                presetChips.clear()
                binding.eqPresetChips.removeAllViews()
                state.presetNames.forEachIndexed { index, name ->
                    val chip =
                        Chip(requireContext()).apply {
                            text = name
                            isCheckable = true
                            setOnClickListener { equalizerController.usePreset(index) }
                        }
                    presetChips += chip
                    binding.eqPresetChips.addView(chip)
                }
            }
            presetChips.forEachIndexed { index, chip ->
                chip.isChecked = index == state.currentPreset
            }

            if (builtBandCount != state.bandCount) {
                builtBandCount = state.bandCount
                bandSliders.clear()
                bandValueLabels.clear()
                binding.eqBandsContainer.removeAllViews()
                val ctx = requireContext()
                for (i in 0 until state.bandCount) {
                    val header =
                        LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            val freqHz = state.bandFreqHz.getOrElse(i) { 0 }
                            val freqLabel =
                                TextView(ctx).apply {
                                    text =
                                        if (freqHz >= 1000) {
                                            String.format("%.1f kHz", freqHz / 1000f)
                                        } else {
                                            "$freqHz Hz"
                                        }
                                    layoutParams =
                                        LinearLayout.LayoutParams(
                                            0,
                                            LinearLayout.LayoutParams.WRAP_CONTENT,
                                            1f,
                                        )
                                }
                            val dbLabel = TextView(ctx)
                            bandValueLabels += dbLabel
                            addView(freqLabel)
                            addView(dbLabel)
                        }
                    val slider =
                        Slider(ctx).apply {
                            valueFrom = minVal
                            valueTo = maxVal
                            addOnChangeListener { _, value, fromUser ->
                                if (fromUser && !isUpdatingUi) {
                                    equalizerController.setBandLevel(i, value.toInt().toShort())
                                }
                            }
                        }
                    bandSliders += slider
                    binding.eqBandsContainer.addView(header)
                    binding.eqBandsContainer.addView(slider)
                }
            }

            for (i in 0 until state.bandCount) {
                val level = state.bandLevelsMb.getOrElse(i) { 0 }
                bandSliders.getOrNull(i)?.apply {
                    isEnabled = state.isEnabled
                    value = level.toFloat().coerceIn(valueFrom, valueTo)
                }
                bandValueLabels.getOrNull(i)?.text = String.format("%+.1f dB", level / 100f)
            }

            binding.eqBassSlider.isEnabled = state.isEnabled
            binding.eqBassSlider.value =
                ((state.bassBoostStrength + 25) / 50 * 50).coerceIn(0, 1000).toFloat()
        } finally {
            isUpdatingUi = false
        }
    }
}
