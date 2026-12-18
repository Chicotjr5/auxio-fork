/*
 * Copyright (c) 2026 Auxio Project
 * WrappedSettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.settings.Settings
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

/** Privacy & exclusion preferences for Wrapped listening history tracking. */
interface WrappedSettings : Settings<WrappedSettings.Listener> {
    var trackingPaused: Boolean
    var excludedGenres: Set<String>
    var excludedFolders: Set<String>

    fun isExcluded(song: Song): Boolean

    interface Listener {
        fun onWrappedSettingsChanged() {}
    }
}

class WrappedSettingsImpl @Inject constructor(@ApplicationContext context: Context) :
    Settings.Impl<WrappedSettings.Listener>(context), WrappedSettings {

    @Volatile
    private var cachedTrackingPaused: Boolean =
        sharedPreferences.getBoolean(getString(R.string.set_key_wrapped_paused), false)

    @Volatile private var cachedExcludedGenres: Set<String> = readExcludedGenres()

    @Volatile private var cachedExcludedFolders: Set<String> = readExcludedFolders()

    // Keep an always-on strong listener so @Volatile caches stay fresh even when no UI listener
    // is registered on Settings.Impl.
    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            getString(R.string.set_key_wrapped_paused) ->
                cachedTrackingPaused =
                    sharedPreferences.getBoolean(
                        getString(R.string.set_key_wrapped_paused),
                        false,
                    )
            getString(R.string.set_key_wrapped_excluded_genres) ->
                cachedExcludedGenres = readExcludedGenres()
            getString(R.string.set_key_wrapped_excluded_folders) ->
                cachedExcludedFolders = readExcludedFolders()
        }
    }

    init {
        sharedPreferences.registerOnSharedPreferenceChangeListener(prefChangeListener)
    }

    override var trackingPaused: Boolean
        get() = cachedTrackingPaused
        set(value) {
            cachedTrackingPaused = value
            sharedPreferences.edit {
                putBoolean(getString(R.string.set_key_wrapped_paused), value)
            }
        }

    override var excludedGenres: Set<String>
        get() = cachedExcludedGenres
        set(value) {
            val normalized = value.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            cachedExcludedGenres = normalized
            sharedPreferences.edit {
                putStringSet(getString(R.string.set_key_wrapped_excluded_genres), normalized)
            }
        }

    override var excludedFolders: Set<String>
        get() = cachedExcludedFolders
        set(value) {
            val copy = value.toSet()
            cachedExcludedFolders = copy
            sharedPreferences.edit {
                putStringSet(getString(R.string.set_key_wrapped_excluded_folders), copy)
            }
        }

    override fun isExcluded(song: Song): Boolean {
        val folder = song.path.directory.components.toString()
        val folders = cachedExcludedFolders
        if (folders.any { excluded -> folder == excluded || folder.startsWith("$excluded/") }) {
            return true
        }
        val genres = cachedExcludedGenres
        if (genres.isNotEmpty()) {
            val hasExcludedGenre =
                song.genres.any { genre ->
                    val raw = (genre.name as? Name.Known)?.raw?.trim()?.lowercase()
                    raw != null && raw in genres
                }
            if (hasExcludedGenre) return true
        }
        return false
    }

    override fun onSettingChanged(key: String, listener: WrappedSettings.Listener) {
        when (key) {
            getString(R.string.set_key_wrapped_paused) -> {
                cachedTrackingPaused =
                    sharedPreferences.getBoolean(getString(R.string.set_key_wrapped_paused), false)
                listener.onWrappedSettingsChanged()
            }
            getString(R.string.set_key_wrapped_excluded_genres) -> {
                cachedExcludedGenres = readExcludedGenres()
                listener.onWrappedSettingsChanged()
            }
            getString(R.string.set_key_wrapped_excluded_folders) -> {
                cachedExcludedFolders = readExcludedFolders()
                listener.onWrappedSettingsChanged()
            }
        }
    }

    private fun readExcludedGenres(): Set<String> =
        sharedPreferences
            .getStringSet(getString(R.string.set_key_wrapped_excluded_genres), null)
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet() ?: emptySet()

    private fun readExcludedFolders(): Set<String> =
        sharedPreferences
            .getStringSet(getString(R.string.set_key_wrapped_excluded_folders), null)
            ?.toSet() ?: emptySet()
}
