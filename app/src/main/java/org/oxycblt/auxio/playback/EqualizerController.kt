/*
 * Copyright (c) 2026 Auxio Project
 * EqualizerController.kt is part of Auxio.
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

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import androidx.core.content.edit
import androidx.media3.common.C
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import timber.log.Timber as L

data class EqualizerState(
    val isAvailable: Boolean = false,
    val isEnabled: Boolean = false,
    val bandCount: Int = 0,
    val bandFreqHz: List<Int> = emptyList(),
    val minBandLevelMb: Short = -1500,
    val maxBandLevelMb: Short = 1500,
    val bandLevelsMb: List<Short> = emptyList(),
    val presetNames: List<String> = emptyList(),
    val currentPreset: Int = -1,
    val bassBoostStrength: Int = 0,
)

@Singleton
class EqualizerController @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    private var savedEnabled: Boolean = prefs.getBoolean(KEY_ENABLED, false)
    private var savedPreset: Int = prefs.getInt(KEY_PRESET, -1)
    private var savedBands: MutableList<Short> = readBands()
    private var savedBass: Int = prefs.getInt(KEY_BASS, 0).coerceIn(0, MAX_BASS_STRENGTH)

    private val _state = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = _state

    fun attach(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) {
            return
        }
        synchronized(lock) {
            if (attachedSessionId == audioSessionId && equalizer != null) {
                return
            }
            releaseLocked()
            attachedSessionId = audioSessionId
            try {
                val eq = Equalizer(0, audioSessionId)
                equalizer = eq
                val bandCount = eq.numberOfBands.toInt().coerceAtLeast(0)
                val range = eq.bandLevelRange
                val minLevel = range.getOrElse(0) { -1500 }
                val maxLevel = range.getOrElse(1) { 1500 }

                if (savedBands.size != bandCount) {
                    val fresh = MutableList(bandCount) { 0.toShort() }
                    for (i in 0 until minOf(savedBands.size, bandCount)) {
                        fresh[i] = savedBands[i].coerceIn(minLevel, maxLevel)
                    }
                    savedBands = fresh
                }

                if (savedPreset in 0 until eq.numberOfPresets.toInt()) {
                    eq.usePreset(savedPreset.toShort())
                    for (i in 0 until bandCount) {
                        savedBands[i] = eq.getBandLevel(i.toShort())
                    }
                } else {
                    savedPreset = -1
                    for (i in 0 until bandCount) {
                        val level = savedBands[i].coerceIn(minLevel, maxLevel)
                        savedBands[i] = level
                        eq.setBandLevel(i.toShort(), level)
                    }
                }
                eq.enabled = savedEnabled

                try {
                    val bb = BassBoost(0, audioSessionId)
                    bassBoost = bb
                    if (bb.strengthSupported) {
                        bb.setStrength(savedBass.toShort())
                    }
                    bb.enabled = savedEnabled && savedBass > 0
                } catch (e: Exception) {
                    L.w("BassBoost unavailable: ${e.message}")
                    try {
                        bassBoost?.release()
                    } catch (_: Exception) {}
                    bassBoost = null
                }
            } catch (e: Exception) {
                L.w("Equalizer unavailable: ${e.message}")
                releaseLocked()
            }
            publishStateLocked()
        }
    }

    fun release() {
        synchronized(lock) {
            releaseLocked()
            attachedSessionId = C.AUDIO_SESSION_ID_UNSET
            publishStateLocked()
        }
    }

    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            savedEnabled = enabled
            prefs.edit { putBoolean(KEY_ENABLED, enabled) }
            try {
                equalizer?.enabled = enabled
                bassBoost?.enabled = enabled && savedBass > 0
            } catch (e: Exception) {
                L.w("Failed to toggle equalizer: ${e.message}")
            }
            publishStateLocked()
        }
    }

    fun setBandLevel(band: Int, levelMb: Short) {
        synchronized(lock) {
            val eq = equalizer ?: return
            try {
                if (band !in 0 until eq.numberOfBands.toInt()) return
                val range = eq.bandLevelRange
                val minLevel = range.getOrElse(0) { -1500 }
                val maxLevel = range.getOrElse(1) { 1500 }
                val clamped = levelMb.coerceIn(minLevel, maxLevel)
                eq.setBandLevel(band.toShort(), clamped)
                if (band < savedBands.size) {
                    savedBands[band] = clamped
                }
                savedPreset = -1
                persistBandsLocked()
                prefs.edit { putInt(KEY_PRESET, -1) }
            } catch (e: Exception) {
                L.w("Failed to set band level: ${e.message}")
            }
            publishStateLocked()
        }
    }

    fun usePreset(preset: Int) {
        synchronized(lock) {
            val eq = equalizer ?: return
            try {
                if (preset !in 0 until eq.numberOfPresets.toInt()) return
                eq.usePreset(preset.toShort())
                savedPreset = preset
                val count = eq.numberOfBands.toInt()
                savedBands = MutableList(count) { i -> eq.getBandLevel(i.toShort()) }
                persistBandsLocked()
                prefs.edit { putInt(KEY_PRESET, preset) }
            } catch (e: Exception) {
                L.w("Failed to apply preset: ${e.message}")
            }
            publishStateLocked()
        }
    }

    fun setBassBoostStrength(strength: Int) {
        synchronized(lock) {
            val clamped = strength.coerceIn(0, MAX_BASS_STRENGTH)
            savedBass = clamped
            prefs.edit { putInt(KEY_BASS, clamped) }
            try {
                bassBoost?.let { bb ->
                    if (bb.strengthSupported) {
                        bb.setStrength(clamped.toShort())
                    }
                    bb.enabled = savedEnabled && clamped > 0
                }
            } catch (e: Exception) {
                L.w("Failed to set bass boost: ${e.message}")
            }
            publishStateLocked()
        }
    }

    fun reset() {
        synchronized(lock) {
            savedPreset = -1
            savedBass = 0
            val eq = equalizer
            if (eq != null) {
                try {
                    val count = eq.numberOfBands.toInt()
                    savedBands = MutableList(count) { 0.toShort() }
                    for (i in 0 until count) {
                        eq.setBandLevel(i.toShort(), 0)
                    }
                    bassBoost?.let { bb ->
                        if (bb.strengthSupported) bb.setStrength(0)
                        bb.enabled = false
                    }
                } catch (e: Exception) {
                    L.w("Failed to reset equalizer: ${e.message}")
                }
            } else {
                savedBands.clear()
            }
            persistBandsLocked()
            prefs.edit {
                putInt(KEY_PRESET, -1)
                putInt(KEY_BASS, 0)
            }
            publishStateLocked()
        }
    }

    private fun releaseLocked() {
        try {
            equalizer?.release()
        } catch (_: Exception) {}
        try {
            bassBoost?.release()
        } catch (_: Exception) {}
        equalizer = null
        bassBoost = null
    }

    private fun publishStateLocked() {
        val eq = equalizer
        if (eq == null) {
            _state.value =
                EqualizerState(
                    isAvailable = false,
                    isEnabled = savedEnabled,
                    bassBoostStrength = savedBass,
                )
            return
        }
        try {
            val count = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minLevel = range.getOrElse(0) { -1500 }
            val maxLevel = range.getOrElse(1) { 1500 }
            val freqs = List(count) { i -> eq.getCenterFreq(i.toShort()) / 1000 }
            val levels = List(count) { i -> eq.getBandLevel(i.toShort()) }
            val presets =
                List(eq.numberOfPresets.toInt()) { i -> eq.getPresetName(i.toShort()).toString() }
            _state.value =
                EqualizerState(
                    isAvailable = true,
                    isEnabled = savedEnabled,
                    bandCount = count,
                    bandFreqHz = freqs,
                    minBandLevelMb = minLevel,
                    maxBandLevelMb = maxLevel,
                    bandLevelsMb = levels,
                    presetNames = presets,
                    currentPreset = savedPreset,
                    bassBoostStrength = savedBass,
                )
        } catch (e: Exception) {
            L.w("Failed to read equalizer state: ${e.message}")
            _state.value = EqualizerState(isAvailable = false)
        }
    }

    private fun readBands(): MutableList<Short> {
        val raw = prefs.getString(KEY_BANDS, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i -> arr.optInt(i, 0).toShort() }
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun persistBandsLocked() {
        val arr = JSONArray()
        for (b in savedBands) {
            arr.put(b.toInt())
        }
        prefs.edit { putString(KEY_BANDS, arr.toString()) }
    }

    private companion object {
        const val PREFS_NAME = "auxio_equalizer"
        const val KEY_ENABLED = "enabled"
        const val KEY_PRESET = "preset"
        const val KEY_BANDS = "bands"
        const val KEY_BASS = "bass"
        const val MAX_BASS_STRENGTH = 1000
    }
}
