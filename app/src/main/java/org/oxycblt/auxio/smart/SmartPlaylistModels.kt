/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistModels.kt is part of Auxio.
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
 
package org.oxycblt.auxio.smart

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.wrapped.data.SongPlayStats
import org.oxycblt.auxio.wrapped.data.SongSkipCount
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song

enum class SmartPlaylistType(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val emptyRes: Int,
    @DrawableRes val iconRes: Int,
) {
    FAVORITES(
        "favorites",
        R.string.lbl_smart_favorites,
        R.string.lng_empty_favorites,
        R.drawable.ic_favorite_24,
    ),
    MOST_PLAYED(
        "most_played",
        R.string.lbl_smart_most_played,
        R.string.lng_empty_most_played,
        R.drawable.ic_wrapped_24,
    ),
    RECENTLY_ADDED(
        "recently_added",
        R.string.lbl_smart_recently_added,
        R.string.lng_empty_recently_added,
        R.drawable.ic_time_24,
    ),
    NEVER_PLAYED(
        "never_played",
        R.string.lbl_smart_never_played,
        R.string.lng_empty_never_played,
        R.drawable.ic_song_24,
    ),
    RECENTLY_PLAYED(
        "recently_played",
        R.string.lbl_smart_recently_played,
        R.string.lng_empty_recently_played,
        R.drawable.ic_time_24,
    ),
    FORGOTTEN(
        "forgotten",
        R.string.lbl_smart_forgotten,
        R.string.lng_empty_forgotten,
        R.drawable.ic_calendar_24,
    ),
    MOST_SKIPPED(
        "most_skipped",
        R.string.lbl_smart_most_skipped,
        R.string.lng_empty_most_skipped,
        R.drawable.ic_skip_next_24,
    );

    companion object {
        fun fromId(id: String): SmartPlaylistType? = entries.firstOrNull { it.id == id }
    }
}

data class SmartPlaylist(val type: SmartPlaylistType, val songs: List<Song>) : Item()

object SmartPlaylistCalculator {
    const val DEFAULT_LIMIT = 100
    const val FORGOTTEN_MIN_PLAYS = 3
    const val FORGOTTEN_AGE_MS = 30L * 24L * 60L * 60L * 1000L

    fun compute(
        type: SmartPlaylistType,
        songs: Collection<Song>,
        favoriteAddedMs: Map<Music.UID, Long>,
        statsByUid: Map<Music.UID, SongPlayStats>,
        limit: Int = DEFAULT_LIMIT,
        skipCountsByUid: Map<Music.UID, Int> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<Song> =
        when (type) {
            SmartPlaylistType.FAVORITES ->
                songs
                    .filter { it.uid in favoriteAddedMs }
                    .sortedWith(
                        compareByDescending<Song> { favoriteAddedMs[it.uid] ?: 0L }
                            .thenBy { it.name.raw.lowercase() },
                    )

            SmartPlaylistType.MOST_PLAYED ->
                songs
                    .filter { (statsByUid[it.uid]?.playCount ?: 0) > 0 }
                    .sortedWith(
                        compareByDescending<Song> { statsByUid[it.uid]?.playCount ?: 0 }
                            .thenByDescending { statsByUid[it.uid]?.totalListenedMs ?: 0L }
                            .thenByDescending { statsByUid[it.uid]?.lastPlayedAtMs ?: 0L }
                            .thenBy { it.name.raw.lowercase() },
                    )
                    .take(limit)

            SmartPlaylistType.RECENTLY_ADDED ->
                songs
                    .sortedWith(
                        compareByDescending<Song> { it.addedMs }.thenBy { it.name.raw.lowercase() },
                    )
                    .take(limit)

            SmartPlaylistType.NEVER_PLAYED ->
                songs
                    .filter { (statsByUid[it.uid]?.playCount ?: 0) == 0 }
                    .sortedWith(
                        compareByDescending<Song> { it.addedMs }.thenBy { it.name.raw.lowercase() },
                    )

            SmartPlaylistType.RECENTLY_PLAYED ->
                songs
                    .filter { (statsByUid[it.uid]?.lastPlayedAtMs ?: 0L) > 0L }
                    .sortedWith(
                        compareByDescending<Song> { statsByUid[it.uid]?.lastPlayedAtMs ?: 0L }
                            .thenBy { it.name.raw.lowercase() },
                    )
                    .take(limit)

            SmartPlaylistType.FORGOTTEN ->
                songs
                    .filter { song ->
                        val st = statsByUid[song.uid]
                        st != null &&
                            st.playCount >= FORGOTTEN_MIN_PLAYS &&
                            st.lastPlayedAtMs > 0L &&
                            nowMs - st.lastPlayedAtMs >= FORGOTTEN_AGE_MS
                    }
                    .sortedWith(
                        compareByDescending<Song> { statsByUid[it.uid]?.playCount ?: 0 }
                            .thenBy { statsByUid[it.uid]?.lastPlayedAtMs ?: Long.MAX_VALUE }
                            .thenBy { it.name.raw.lowercase() },
                    )
                    .take(limit)

            SmartPlaylistType.MOST_SKIPPED ->
                songs
                    .filter { (skipCountsByUid[it.uid] ?: 0) > 0 }
                    .sortedWith(
                        compareByDescending<Song> { skipCountsByUid[it.uid] ?: 0 }
                            .thenBy { it.name.raw.lowercase() },
                    )
                    .take(limit)
        }

    fun computeAll(
        songs: Collection<Song>,
        favoriteAddedMs: Map<Music.UID, Long>,
        stats: List<SongPlayStats>,
        limit: Int = DEFAULT_LIMIT,
        skipCounts: List<SongSkipCount> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<SmartPlaylist> {
        val statsByUid = stats.associateBy { it.songUid }
        val skipCountsByUid = skipCounts.associate { it.songUid to it.skipCount }
        return SmartPlaylistType.entries.map { type ->
            SmartPlaylist(
                type = type,
                songs =
                    compute(
                        type = type,
                        songs = songs,
                        favoriteAddedMs = favoriteAddedMs,
                        statsByUid = statsByUid,
                        limit = limit,
                        skipCountsByUid = skipCountsByUid,
                        nowMs = nowMs,
                    ),
            )
        }
    }
}
