/*
 * Copyright (c) 2026 Auxio Project
 * RediscoverModels.kt is part of Auxio.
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

import org.oxycblt.auxio.wrapped.data.SongPlayStats
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

sealed class RediscoverItem {
    abstract val lastPlayedAtMs: Long?

    data class ForgottenPlaylist(val playlist: Playlist, override val lastPlayedAtMs: Long?) :
        RediscoverItem()

    data class ForgottenSong(
        val song: Song,
        override val lastPlayedAtMs: Long?,
        val playCount: Int,
    ) : RediscoverItem()
}

object RediscoverCalculator {
    const val DEFAULT_THRESHOLD_MS = 14L * 24L * 60L * 60L * 1000L
    const val DEFAULT_LIMIT = 12
    const val MAX_PLAYLISTS = 5

    fun compute(
        playlists: Collection<Playlist>,
        songs: Collection<Song>,
        statsByUid: Map<Music.UID, SongPlayStats>,
        nowMs: Long = System.currentTimeMillis(),
        thresholdMs: Long = DEFAULT_THRESHOLD_MS,
        limit: Int = DEFAULT_LIMIT,
    ): List<RediscoverItem> {
        if (limit <= 0) return emptyList()

        val forgottenPlaylists =
            playlists
                .asSequence()
                .filter { it.songs.isNotEmpty() }
                .mapNotNull { playlist ->
                    val lastPlayed =
                        playlist.songs
                            .mapNotNull { song ->
                                statsByUid[song.uid]?.lastPlayedAtMs?.takeIf { it > 0L }
                            }
                            .maxOrNull()
                    if (lastPlayed == null || nowMs - lastPlayed >= thresholdMs) {
                        RediscoverItem.ForgottenPlaylist(playlist, lastPlayed)
                    } else {
                        null
                    }
                }
                .sortedWith(
                    compareBy<RediscoverItem.ForgottenPlaylist> { it.lastPlayedAtMs == null }
                        .thenBy { it.lastPlayedAtMs ?: Long.MAX_VALUE }
                        .thenBy { it.playlist.name.raw.lowercase() },
                )
                .take(MAX_PLAYLISTS)
                .toList()

        val forgottenSongs =
            songs
                .asSequence()
                .mapNotNull { song ->
                    val stats = statsByUid[song.uid] ?: return@mapNotNull null
                    if (
                        stats.playCount >= 1 &&
                            stats.lastPlayedAtMs > 0L &&
                            nowMs - stats.lastPlayedAtMs >= thresholdMs
                    ) {
                        RediscoverItem.ForgottenSong(
                            song = song,
                            lastPlayedAtMs = stats.lastPlayedAtMs,
                            playCount = stats.playCount,
                        )
                    } else {
                        null
                    }
                }
                .sortedWith(
                    compareByDescending<RediscoverItem.ForgottenSong> { it.playCount }
                        .thenBy { it.lastPlayedAtMs ?: Long.MAX_VALUE }
                        .thenBy { it.song.name.raw.lowercase() },
                )
                .toList()

        val result = ArrayList<RediscoverItem>(minOf(limit, forgottenPlaylists.size + forgottenSongs.size))
        var pIdx = 0
        var sIdx = 0
        while (result.size < limit && (pIdx < forgottenPlaylists.size || sIdx < forgottenSongs.size)) {
            if (pIdx < forgottenPlaylists.size) {
                result.add(forgottenPlaylists[pIdx++])
            }
            if (result.size < limit && sIdx < forgottenSongs.size) {
                result.add(forgottenSongs[sIdx++])
            }
        }
        return result
    }
}
