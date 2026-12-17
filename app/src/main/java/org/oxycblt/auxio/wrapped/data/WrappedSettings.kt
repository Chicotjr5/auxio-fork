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

    override var trackingPaused: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_wrapped_paused), false)
        set(value) {
            sharedPreferences.edit {
                putBoolean(getString(R.string.set_key_wrapped_paused), value)
                apply()
            }
        }

    override var excludedGenres: Set<String>
        get() =
            sharedPreferences
                .getStringSet(getString(R.string.set_key_wrapped_excluded_genres), null)
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotEmpty() }
                ?.toSet() ?: emptySet()
        set(value) {
            val normalized = value.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            sharedPreferences.edit {
                putStringSet(getString(R.string.set_key_wrapped_excluded_genres), normalized)
                apply()
            }
        }

    override var excludedFolders: Set<String>
        get() =
            sharedPreferences
                .getStringSet(getString(R.string.set_key_wrapped_excluded_folders), null)
                ?.toSet() ?: emptySet()
        set(value) {
            sharedPreferences.edit {
                putStringSet(getString(R.string.set_key_wrapped_excluded_folders), value.toSet())
                apply()
            }
        }

    override fun isExcluded(song: Song): Boolean {
        val folder = song.path.directory.components.toString()
        val folders = excludedFolders
        if (folders.any { excluded -> folder == excluded || folder.startsWith("$excluded/") }) {
            return true
        }
        val genres = excludedGenres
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
            getString(R.string.set_key_wrapped_paused),
            getString(R.string.set_key_wrapped_excluded_genres),
            getString(R.string.set_key_wrapped_excluded_folders) ->
                listener.onWrappedSettingsChanged()
        }
    }
}
