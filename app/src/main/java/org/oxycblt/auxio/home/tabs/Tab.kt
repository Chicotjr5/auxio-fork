/*
 * Copyright (c) 2021 Auxio Project
 * Tab.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home.tabs

import timber.log.Timber as L

/**
 * A representation of a home tab suitable for configuration.
 *
 * @param type The [HomeTab] in the home view this instance corresponds to.
 * @author Alexander Capehart (OxygenCobalt)
 */
sealed class Tab(open val type: HomeTab) {
    /**
     * A visible tab. This will be visible in the home and tab configuration views.
     *
     * @param type The [HomeTab] in the home view this instance corresponds to.
     */
    data class Visible(override val type: HomeTab) : Tab(type)

    /**
     * An invisible tab. This will be visible in the tab configuration view, but not in the home
     * view.
     *
     * @param type The [HomeTab] in the home view this instance corresponds to.
     */
    data class Invisible(override val type: HomeTab) : Tab(type)

    companion object {
        // Like other IO-bound datatypes in Auxio, tabs are stored in a binary format. However, tabs
        // cannot be serialized on their own. Instead, they are saved as a sequence of tabs as shown
        // below:
        //
        // 0bTAB1_TAB2_TAB3_TAB4_TAB5_TAB6
        //
        // Where TABN is a chunk representing a tab at position N.
        // Each chunk in a sequence is represented as:
        //
        // VTTT
        //
        // Where V is a bit representing the visibility and T is a 3-bit integer representing the
        // HomeTab index for this tab.

        /** The maximum index that a well-formed tab sequence should be. */
        const val MAX_SEQUENCE_IDX = 6

        /** The maximum index of the legacy 5-tab sequence format. */
        private const val LEGACY_MAX_SEQUENCE_IDX = 4

        /** The maximum index of the legacy 6-tab sequence format (without [HomeTab.FOLDERS]). */
        private const val LEGACY_V2_MAX_SEQUENCE_IDX = 5

        /**
         * The default tab sequence, in integer form. This represents all seven visible tabs ordered
         * as "Songs", "Albums", "Artists", "Genres", "Playlists", "Wrapped", and "Folders".
         */
        const val SEQUENCE_DEFAULT = 0b1000_1001_1010_1011_1100_1101_1110

        /** Maps between the integer code in the tab sequence and its [HomeTab]. */
        private val MODE_TABLE =
            arrayOf(
                HomeTab.SONGS,
                HomeTab.ALBUMS,
                HomeTab.ARTISTS,
                HomeTab.GENRES,
                HomeTab.PLAYLISTS,
                HomeTab.WRAPPED,
                HomeTab.FOLDERS,
            )

        /**
         * Convert an array of [Tab]s into its integer representation.
         *
         * @param tabs The array of [Tab]s to convert.
         * @return An integer representation of the [Tab] array.
         */
        fun toIntCode(tabs: Array<Tab>): Int {
            val distinct = tabs.distinctBy { it.type }
            if (tabs.size != distinct.size) {
                L.w(
                    "Tab sequences should not have duplicates [old: ${tabs.size} new: ${distinct.size}]",
                )
            }

            var sequence = 0
            var shift = MAX_SEQUENCE_IDX * 4
            for (tab in distinct) {
                val bin =
                    when (tab) {
                        is Visible -> 1.shl(3) or MODE_TABLE.indexOf(tab.type)
                        is Invisible -> MODE_TABLE.indexOf(tab.type)
                    }

                sequence = sequence or bin.shl(shift)
                shift -= 4
            }

            return sequence
        }

        /**
         * Convert a [Tab] integer representation into its corresponding array of [Tab]s.
         *
         * @param intCode The integer representation of the [Tab]s.
         * @return An array of [Tab]s corresponding to the sequence, or null if invalid.
         */
        fun fromIntCode(intCode: Int): Array<Tab>? = decode(intCode, MAX_SEQUENCE_IDX)

        /**
         * Decode a legacy 5-tab integer sequence (without [HomeTab.WRAPPED]).
         *
         * @param intCode The legacy integer representation.
         * @return The decoded 5-tab array, or null if invalid.
         */
        fun fromLegacyIntCode(intCode: Int): Array<Tab>? = decode(intCode, LEGACY_MAX_SEQUENCE_IDX)

        /**
         * Decode a legacy 6-tab integer sequence (with [HomeTab.WRAPPED] but without
         * [HomeTab.FOLDERS]).
         */
        fun fromLegacyV2IntCode(intCode: Int): Array<Tab>? =
            decode(intCode, LEGACY_V2_MAX_SEQUENCE_IDX)

        /**
         * Insert [Tab.Visible] for [HomeTab.WRAPPED] immediately after [HomeTab.PLAYLISTS] in a
         * legacy tab array, preserving all existing tabs' order and visibility.
         */
        fun insertWrappedAfterPlaylists(legacyTabs: Array<Tab>): Array<Tab> {
            val filtered =
                legacyTabs.filterNot { it.type == HomeTab.WRAPPED }.distinctBy { it.type }
            val result = mutableListOf<Tab>()
            var inserted = false
            for (tab in filtered) {
                result += tab
                if (tab.type == HomeTab.PLAYLISTS) {
                    result += Visible(HomeTab.WRAPPED)
                    inserted = true
                }
            }
            if (!inserted) {
                result += Visible(HomeTab.WRAPPED)
            }
            return result.toTypedArray()
        }

        /** Append [Tab.Visible] for [HomeTab.FOLDERS] if not already present. */
        fun appendFolders(tabs: Array<Tab>): Array<Tab> {
            if (tabs.any { it.type == HomeTab.FOLDERS }) {
                return tabs
            }
            return (tabs.toList() + Visible(HomeTab.FOLDERS)).toTypedArray()
        }

        private fun decode(intCode: Int, maxIdx: Int): Array<Tab>? {
            val tabs = mutableListOf<Tab>()
            val validIndices = 0..maxIdx

            for (shift in (0..maxIdx * 4).reversed() step 4) {
                val chunk = intCode.shr(shift) and 0b1111
                val index = chunk and 7
                if (index !in validIndices) continue
                val mode = MODE_TABLE.getOrNull(index) ?: continue

                tabs +=
                    if (chunk and 1.shl(3) != 0) {
                        Visible(mode)
                    } else {
                        Invisible(mode)
                    }
            }

            val distinct = tabs.distinctBy { it.type }
            if (tabs.size != distinct.size) {
                L.w(
                    "Tab sequences should not have duplicates [old: ${tabs.size} new: ${distinct.size}]",
                )
            }

            val expectedSize = maxIdx + 1
            if (distinct.size != expectedSize) {
                L.e("Sequence size was ${distinct.size}, expected $expectedSize")
                return null
            }

            return distinct.toTypedArray()
        }
    }
}
