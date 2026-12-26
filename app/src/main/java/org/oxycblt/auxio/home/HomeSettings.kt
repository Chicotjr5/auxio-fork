/*
 * Copyright (c) 2023 Auxio Project
 * HomeSettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.home.tabs.HomeTab
import org.oxycblt.auxio.home.tabs.Tab
import org.oxycblt.auxio.settings.Settings
import org.oxycblt.auxio.util.unlikelyToBeNull
import timber.log.Timber as L

/**
 * User configuration specific to the home UI.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
interface HomeSettings : Settings<HomeSettings.Listener> {
    /** The tabs to show in the home UI. */
    var homeTabs: Array<Tab>
    /** Whether to hide artists considered "collaborators" from the home UI. */
    val shouldHideCollaborators: Boolean

    /**
     * Grid column count for [tab]: `0` for original layout, or `2`, `3`, `4` for grid columns.
     */
    fun getGridColumns(tab: HomeTab): Int

    /** Persist the grid column count for [tab] (`0` for original, or `2..4`). */
    fun setGridColumns(tab: HomeTab, columns: Int)

    interface Listener {
        /** Called when the [homeTabs] configuration changes. */
        fun onTabsChanged() {}

        /** Called when the [shouldHideCollaborators] configuration changes. */
        fun onHideCollaboratorsChanged() {}

        /** Called when the grid mode configuration changes for [tab]. */
        fun onGridModeChanged(tab: HomeTab) {}
    }
}

class HomeSettingsImpl @Inject constructor(@ApplicationContext context: Context) :
    Settings.Impl<HomeSettings.Listener>(context), HomeSettings {
    override var homeTabs: Array<Tab>
        get() =
            Tab.fromIntCode(
                sharedPreferences.getInt(
                    getString(R.string.set_key_home_tabs_v3),
                    Tab.SEQUENCE_DEFAULT,
                ),
            ) ?: unlikelyToBeNull(Tab.fromIntCode(Tab.SEQUENCE_DEFAULT))
        set(value) {
            sharedPreferences.edit {
                putInt(getString(R.string.set_key_home_tabs_v3), Tab.toIntCode(value))
                apply()
            }
        }

    override val shouldHideCollaborators: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_hide_collaborators), false)

    override fun getGridColumns(tab: HomeTab): Int {
        val colsKey = gridColumnsKey(tab)
        if (sharedPreferences.contains(colsKey)) {
            val saved = sharedPreferences.getInt(colsKey, 0)
            return if (saved in 2..4) saved else 0
        }
        return if (sharedPreferences.getBoolean(legacyGridModeKey(tab), false)) 2 else 0
    }

    override fun setGridColumns(tab: HomeTab, columns: Int) {
        val normalized = if (columns in 2..4) columns else 0
        sharedPreferences.edit {
            putInt(gridColumnsKey(tab), normalized)
            apply()
        }
    }

    private fun gridColumnsKey(tab: HomeTab): String = "$GRID_COLS_KEY_PREFIX${tab.name.lowercase()}"

    private fun legacyGridModeKey(tab: HomeTab): String =
        "$LEGACY_GRID_MODE_KEY_PREFIX${tab.name.lowercase()}"

    override fun migrate() {
        val v1Key = getString(R.string.set_key_home_tabs)
        val v2Key = getString(R.string.set_key_home_tabs_v2)
        val v3Key = getString(R.string.set_key_home_tabs_v3)

        if (sharedPreferences.contains(OLD_KEY_LIB_TABS)) {
            L.d("Migrating legacy v0 tab setting")
            val oldTabs =
                Tab.fromLegacyIntCode(sharedPreferences.getInt(OLD_KEY_LIB_TABS, 0))
                    ?.toMutableList()
            if (oldTabs != null) {
                val playlistIndex = oldTabs.indexOfFirst { it.type == HomeTab.PLAYLISTS }
                if (playlistIndex > -1) {
                    oldTabs[playlistIndex] = Tab.Visible(HomeTab.PLAYLISTS)
                }
                val migrated =
                    Tab.appendFolders(Tab.insertWrappedAfterPlaylists(oldTabs.toTypedArray()))
                sharedPreferences.edit {
                    putInt(v3Key, Tab.toIntCode(migrated))
                    remove(OLD_KEY_LIB_TABS)
                }
            } else {
                sharedPreferences.edit { remove(OLD_KEY_LIB_TABS) }
            }
        }

        if (
            sharedPreferences.contains(v1Key) &&
                !sharedPreferences.contains(v2Key) &&
                !sharedPreferences.contains(v3Key)
        ) {
            L.d("Migrating v1 tab setting to include Wrapped and Folders")
            val legacyTabs = Tab.fromLegacyIntCode(sharedPreferences.getInt(v1Key, 0))
            val migrated =
                if (legacyTabs != null) {
                    Tab.appendFolders(Tab.insertWrappedAfterPlaylists(legacyTabs))
                } else {
                    unlikelyToBeNull(Tab.fromIntCode(Tab.SEQUENCE_DEFAULT))
                }
            sharedPreferences.edit {
                putInt(v3Key, Tab.toIntCode(migrated))
                remove(v1Key)
            }
        }

        if (sharedPreferences.contains(v2Key) && !sharedPreferences.contains(v3Key)) {
            L.d("Migrating v2 tab setting to include Folders")
            val v2Tabs = Tab.fromLegacyV2IntCode(sharedPreferences.getInt(v2Key, 0))
            val migrated =
                if (v2Tabs != null) {
                    Tab.appendFolders(v2Tabs)
                } else {
                    unlikelyToBeNull(Tab.fromIntCode(Tab.SEQUENCE_DEFAULT))
                }
            sharedPreferences.edit {
                putInt(v3Key, Tab.toIntCode(migrated))
                remove(v2Key)
            }
        }
    }

    override fun onSettingChanged(key: String, listener: HomeSettings.Listener) {
        when (key) {
            getString(R.string.set_key_home_tabs_v3) -> {
                L.d("Dispatching tab setting change")
                listener.onTabsChanged()
            }
            getString(R.string.set_key_hide_collaborators) -> {
                L.d("Dispatching collaborator setting change")
                listener.onHideCollaboratorsChanged()
            }
            else -> {
                if (key.startsWith(GRID_COLS_KEY_PREFIX)) {
                    val tabName = key.removePrefix(GRID_COLS_KEY_PREFIX).uppercase()
                    val tab = HomeTab.entries.firstOrNull { it.name == tabName } ?: return
                    L.d("Dispatching grid mode setting change for $tab")
                    listener.onGridModeChanged(tab)
                }
            }
        }
    }

    companion object {
        const val OLD_KEY_LIB_TABS = "auxio_lib_tabs"
        const val GRID_COLS_KEY_PREFIX = "auxio_grid_cols_"
        const val LEGACY_GRID_MODE_KEY_PREFIX = "auxio_grid_mode_"
    }
}
