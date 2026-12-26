/*
 * Copyright (c) 2026 Auxio Project
 * AudioEffectsDialog.kt is part of Auxio.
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

import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogAudioEffectsBinding
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import timber.log.Timber as L

@AndroidEntryPoint
class AudioEffectsDialog : ViewBindingMaterialDialogFragment<DialogAudioEffectsBinding>() {
    @Inject lateinit var playbackSettings: PlaybackSettings
    @Inject lateinit var equalizerController: EqualizerController
    private val playbackModel: PlaybackViewModel by activityViewModels()

    private var equalizerLauncher: ActivityResultLauncher<Intent>? = null
    private val speedChips = mutableListOf<Pair<Float, Chip>>()
    private val pitchChips = mutableListOf<Pair<Float, Chip>>()
    private val bandSliders = mutableListOf<Slider>()
    private val bandValueLabels = mutableListOf<TextView>()
    private val eqPresetChips = mutableListOf<Chip>()
    private var builtBandCount = -1
    private var builtPresetCount = -1
    private var isUpdatingEqUi = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        equalizerLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                // Nothing to do
            }
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogAudioEffectsBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        super.onConfigDialog(builder)
        builder
            .setTitle(R.string.lbl_audio_effects)
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.lbl_reset, null)
    }

    override fun onStart() {
        super.onStart()
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
            resetActiveSection()
        }
    }

    override fun onBindingCreated(binding: DialogAudioEffectsBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.audioEffectsTabs.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                updateVisibleSection(binding, checkedId)
            }
        }
        updateVisibleSection(binding, binding.audioEffectsTabs.checkedButtonId)

        setupSpeedSection(binding)
        setupPitchSection(binding)
        setupEqualizerSection(binding)
    }

    override fun onDestroyBinding(binding: DialogAudioEffectsBinding) {
        super.onDestroyBinding(binding)
        speedChips.clear()
        pitchChips.clear()
        bandSliders.clear()
        bandValueLabels.clear()
        eqPresetChips.clear()
        builtBandCount = -1
        builtPresetCount = -1
    }

    private fun updateVisibleSection(binding: DialogAudioEffectsBinding, checkedId: Int) {
        binding.sectionSpeed.isVisible = checkedId == R.id.tab_speed
        binding.sectionPitch.isVisible = checkedId == R.id.tab_pitch
        binding.sectionEqualizer.isVisible = checkedId == R.id.tab_equalizer
    }

    private fun setupSpeedSection(binding: DialogAudioEffectsBinding) {
        val initialSpeed = playbackSettings.playbackSpeed.coerceIn(SPEED_MIN, SPEED_MAX)
        binding.playbackSpeedSlider.value = initialSpeed
        binding.playbackSpeedValue.text = formatMultiplier(initialSpeed)

        populatePresetChips(
            chipGroup = binding.speedPresetChips,
            presets = SPEED_PRESETS,
            targetList = speedChips,
        ) { preset ->
            playbackSettings.playbackSpeed = preset
            binding.playbackSpeedSlider.value = preset
            binding.playbackSpeedValue.text = formatMultiplier(preset)
        }
        syncPresetChipSelection(speedChips, initialSpeed)

        binding.playbackSpeedSlider.addOnChangeListener { _, value, fromUser ->
            binding.playbackSpeedValue.text = formatMultiplier(value)
            syncPresetChipSelection(speedChips, value)
            if (fromUser) {
                playbackSettings.playbackSpeed = value
            }
        }

        binding.playbackSkipSilenceSwitch.isChecked = playbackSettings.skipSilence
        binding.playbackSkipSilenceSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (playbackSettings.skipSilence != isChecked) {
                playbackSettings.skipSilence = isChecked
            }
        }
    }

    private fun setupPitchSection(binding: DialogAudioEffectsBinding) {
        val initialPitch = playbackSettings.playbackPitch.coerceIn(PITCH_MIN, PITCH_MAX)
        binding.playbackPitchSlider.value = initialPitch
        binding.playbackPitchValue.text = formatMultiplier(initialPitch)

        populatePresetChips(
            chipGroup = binding.pitchPresetChips,
            presets = PITCH_PRESETS,
            targetList = pitchChips,
        ) { preset ->
            playbackSettings.playbackPitch = preset
            binding.playbackPitchSlider.value = preset
            binding.playbackPitchValue.text = formatMultiplier(preset)
        }
        syncPresetChipSelection(pitchChips, initialPitch)

        binding.playbackPitchSlider.addOnChangeListener { _, value, fromUser ->
            binding.playbackPitchValue.text = formatMultiplier(value)
            syncPresetChipSelection(pitchChips, value)
            if (fromUser) {
                playbackSettings.playbackPitch = value
            }
        }
    }

    private fun setupEqualizerSection(binding: DialogAudioEffectsBinding) {
        binding.eqEnableSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingEqUi) {
                equalizerController.setEnabled(isChecked)
            }
        }
        binding.eqBassSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isUpdatingEqUi) {
                equalizerController.setBassBoostStrength(value.toInt())
            }
        }
        binding.btnSystemEqualizer.setOnClickListener { launchSystemEqualizer() }
        collectImmediately(equalizerController.state, ::renderEqualizerState)
    }

    private fun launchSystemEqualizer() {
        L.d("Launching system equalizer")
        val equalizerIntent =
            Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, playbackModel.currentAudioSessionId)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        try {
            requireNotNull(equalizerLauncher) { "Equalizer panel launcher was not available" }
                .launch(equalizerIntent)
        } catch (e: ActivityNotFoundException) {
            context?.showToast(R.string.err_equalizer_unavailable)
        }
    }

    private fun resetActiveSection() {
        val binding = requireBinding()
        when (binding.audioEffectsTabs.checkedButtonId) {
            R.id.tab_speed -> {
                playbackSettings.playbackSpeed = 1.0f
                playbackSettings.skipSilence = false
                binding.playbackSpeedSlider.value = 1.0f
                binding.playbackSpeedValue.text = formatMultiplier(1.0f)
                binding.playbackSkipSilenceSwitch.isChecked = false
                syncPresetChipSelection(speedChips, 1.0f)
            }
            R.id.tab_pitch -> {
                playbackSettings.playbackPitch = 1.0f
                binding.playbackPitchSlider.value = 1.0f
                binding.playbackPitchValue.text = formatMultiplier(1.0f)
                syncPresetChipSelection(pitchChips, 1.0f)
            }
            R.id.tab_equalizer -> {
                equalizerController.reset()
            }
        }
    }

    private fun renderEqualizerState(state: EqualizerState) {
        val binding = binding ?: return
        isUpdatingEqUi = true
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
                eqPresetChips.clear()
                binding.eqPresetChips.removeAllViews()
                state.presetNames.forEachIndexed { index, name ->
                    val chip =
                        Chip(requireContext()).apply {
                            text = name
                            isCheckable = true
                            setOnClickListener { equalizerController.usePreset(index) }
                        }
                    eqPresetChips += chip
                    binding.eqPresetChips.addView(chip)
                }
            }
            eqPresetChips.forEachIndexed { index, chip ->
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
                                            String.format(Locale.US, "%.1f kHz", freqHz / 1000f)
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
                                if (fromUser && !isUpdatingEqUi) {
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
                bandValueLabels.getOrNull(i)?.text =
                    String.format(Locale.US, "%+.1f dB", level / 100f)
            }

            binding.eqBassSlider.isEnabled = state.isEnabled
            binding.eqBassSlider.value =
                ((state.bassBoostStrength + 25) / 50 * 50).coerceIn(0, 1000).toFloat()
        } finally {
            isUpdatingEqUi = false
        }
    }

    private fun populatePresetChips(
        chipGroup: ChipGroup,
        presets: List<Float>,
        targetList: MutableList<Pair<Float, Chip>>,
        onSelect: (Float) -> Unit,
    ) {
        targetList.clear()
        chipGroup.removeAllViews()
        val ctx = requireContext()
        for (preset in presets) {
            val chip =
                Chip(ctx).apply {
                    text = formatMultiplier(preset)
                    isCheckable = true
                    setOnClickListener { onSelect(preset) }
                }
            targetList += preset to chip
            chipGroup.addView(chip)
        }
    }

    private fun syncPresetChipSelection(chips: List<Pair<Float, Chip>>, value: Float) {
        for ((preset, chip) in chips) {
            chip.isChecked = abs(preset - value) < 0.001f
        }
    }

    private fun formatMultiplier(value: Float): String = String.format(Locale.US, "%.2f×", value)

    private companion object {
        const val SPEED_MIN = 0.5f
        const val SPEED_MAX = 2.5f
        const val PITCH_MIN = 0.5f
        const val PITCH_MAX = 2.0f
        val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val PITCH_PRESETS = listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.25f)
    }
}
