/*
 * Copyright (c) 2026 Auxio Project
 * WrappedModels.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.domain

import java.time.DayOfWeek
import org.oxycblt.auxio.wrapped.data.ListeningEvent
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Song

data class WrappedSummary(
    val period: WrappedPeriod,
    val resolvedRange: ResolvedDateRange,
    val totalListenedMs: Long,
    val totalPlays: Int,
    val uniqueSongsCount: Int,
    val uniqueArtistsCount: Int,
    val uniqueAlbumsCount: Int,
    val uniqueGenresCount: Int,
    val topSongs: List<RankedSong>,
    val topArtists: List<RankedArtist>,
    val topAlbums: List<RankedAlbum>,
    val topGenres: List<RankedGenre>,
    val habits: ListeningHabits?,
    val firstEventMs: Long?,
    val hasAnyHistoryEver: Boolean,
    val comparison: PeriodComparison? = null,
    val mostSkippedSong: SkippedSong? = null,
    val totalSkips: Int = 0,
) {
    val isEmptyInRange: Boolean
        get() = totalListenedMs <= 0L && totalSkips == 0

    companion object {
        fun empty(period: WrappedPeriod, resolvedRange: ResolvedDateRange) =
            WrappedSummary(
                period = period,
                resolvedRange = resolvedRange,
                totalListenedMs = 0L,
                totalPlays = 0,
                uniqueSongsCount = 0,
                uniqueArtistsCount = 0,
                uniqueAlbumsCount = 0,
                uniqueGenresCount = 0,
                topSongs = emptyList(),
                topArtists = emptyList(),
                topAlbums = emptyList(),
                topGenres = emptyList(),
                habits = null,
                firstEventMs = null,
                hasAnyHistoryEver = false,
            )
    }
}

data class PeriodComparison(
    val previousListenedMs: Long,
    val previousPlays: Int,
    val durationDeltaPercent: Int?,
    val playsDeltaPercent: Int?,
)

data class RecentListeningItem(
    val event: ListeningEvent,
    val song: Song?,
)

data class SkippedSong(
    val song: Song,
    val skipCount: Int,
)

data class RankedSong(
    val rank: Int,
    val song: Song,
    val playCount: Int,
    val listenedMs: Long,
    val isNewInTop: Boolean = false,
)

data class RankedArtist(
    val rank: Int,
    val artist: Artist,
    val playCount: Int,
    val listenedMs: Long,
    val isNewInTop: Boolean = false,
)

data class RankedAlbum(
    val rank: Int,
    val album: Album,
    val playCount: Int,
    val listenedMs: Long,
    val isNewInTop: Boolean = false,
)

data class RankedGenre(
    val rank: Int,
    val genre: Genre,
    val playCount: Int,
    val listenedMs: Long,
    val isNewInTop: Boolean = false,
)

enum class ActivityGranularity {
    DAILY,
    WEEKLY,
    MONTHLY,
}

data class ActivityBucket(
    val label: String,
    val listenedMs: Long,
    val playCount: Int,
    val isPeak: Boolean,
)

data class ListeningHabits(
    val favoriteHour: Int,
    val favoriteDayOfWeek: DayOfWeek,
    val longestStreakDays: Int,
    val currentStreakDays: Int,
    val activityBuckets: List<ActivityBucket>,
    val activityGranularity: ActivityGranularity,
)
