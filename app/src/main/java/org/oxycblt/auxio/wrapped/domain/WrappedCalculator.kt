/*
 * Copyright (c) 2026 Auxio Project
 * WrappedCalculator.kt is part of Auxio.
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
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt
import org.oxycblt.auxio.wrapped.data.ListeningEvent
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

object WrappedCalculator {
    private const val MAX_TOP_SONGS = 25
    private const val MAX_TOP_ENTITIES = 5

    private class Accumulator(var playCount: Int = 0, var listenedMs: Long = 0L) {
        fun add(event: ListeningEvent) {
            if (event.countedPlay) playCount++
            listenedMs += event.listenedMs
        }
    }

    fun calculate(
        events: List<ListeningEvent>,
        library: Library?,
        period: WrappedPeriod,
        resolvedRange: ResolvedDateRange,
        firstEventMs: Long?,
        previousEvents: List<ListeningEvent> = emptyList(),
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): WrappedSummary {
        val hasAnyHistoryEver = firstEventMs != null || events.isNotEmpty()
        if (events.isEmpty()) {
            return WrappedSummary(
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
                firstEventMs = firstEventMs,
                hasAnyHistoryEver = hasAnyHistoryEver,
            )
        }

        var totalListenedMs = 0L
        var totalPlays = 0
        var totalSkips = 0
        val uniqueSongUids = HashSet<Music.UID>()
        val uniqueArtistKeys = HashSet<String>()
        val uniqueAlbumKeys = HashSet<String>()
        val uniqueGenreUids = HashSet<Music.UID>()

        val songAcc = LinkedHashMap<Music.UID, Pair<Song, Accumulator>>()
        val artistAcc = LinkedHashMap<Music.UID, Pair<Artist, Accumulator>>()
        val albumAcc = LinkedHashMap<Music.UID, Pair<Album, Accumulator>>()
        val genreAcc = LinkedHashMap<Music.UID, Pair<Genre, Accumulator>>()
        val skipAcc = LinkedHashMap<Music.UID, Pair<Song, Int>>()

        for (event in events) {
            val song = library?.findSong(event.songUid)
            if (event.skipped) {
                totalSkips++
                if (song != null) {
                    val prevCount = skipAcc[song.uid]?.second ?: 0
                    skipAcc[song.uid] = song to (prevCount + 1)
                }
            }

            if (event.listenedMs <= 0L) {
                continue
            }

            totalListenedMs += event.listenedMs
            if (event.countedPlay) totalPlays++
            uniqueSongUids += event.songUid

            if (song != null) {
                songAcc.getOrPut(song.uid) { song to Accumulator() }.second.add(event)

                for (artist in song.artists) {
                    uniqueArtistKeys += artist.uid.toString()
                    artistAcc.getOrPut(artist.uid) { artist to Accumulator() }.second.add(event)
                }

                val album = song.album
                uniqueAlbumKeys += album.uid.toString()
                albumAcc.getOrPut(album.uid) { album to Accumulator() }.second.add(event)

                for (genre in song.genres) {
                    uniqueGenreUids += genre.uid
                    genreAcc.getOrPut(genre.uid) { genre to Accumulator() }.second.add(event)
                }
            } else {
                if (event.artistNameSnapshot.isNotBlank()) {
                    uniqueArtistKeys += "snap:${event.artistNameSnapshot}"
                }
                if (event.albumNameSnapshot.isNotBlank()) {
                    uniqueAlbumKeys += "snap:${event.albumNameSnapshot}"
                }
            }
        }

        val comparator =
            Comparator<Pair<Music, Accumulator>> { a, b ->
                val playCmp = b.second.playCount.compareTo(a.second.playCount)
                if (playCmp != 0) return@Comparator playCmp
                val msCmp = b.second.listenedMs.compareTo(a.second.listenedMs)
                if (msCmp != 0) return@Comparator msCmp
                val nameA = (a.first.name as? Name.Known)?.raw ?: ""
                val nameB = (b.first.name as? Name.Known)?.raw ?: ""
                nameA.compareTo(nameB, ignoreCase = true)
            }

        val prevSnapshot =
            if (period !is WrappedPeriod.AllTime && previousEvents.isNotEmpty()) {
                buildPreviousSnapshot(previousEvents, library, comparator)
            } else {
                null
            }

        val topSongs =
            songAcc.values.sortedWith(comparator).take(MAX_TOP_SONGS).mapIndexed { idx, (song, acc)
                ->
                val rank = idx + 1
                RankedSong(
                    rank = rank,
                    song = song,
                    playCount = acc.playCount,
                    listenedMs = acc.listenedMs,
                    isNewInTop =
                        prevSnapshot != null &&
                            rank <= MAX_TOP_ENTITIES &&
                            song.uid !in prevSnapshot.topSongUids,
                )
            }

        val topArtists =
            artistAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapIndexed {
                idx,
                (artist, acc) ->
                val rank = idx + 1
                RankedArtist(
                    rank = rank,
                    artist = artist,
                    playCount = acc.playCount,
                    listenedMs = acc.listenedMs,
                    isNewInTop = prevSnapshot != null && artist.uid !in prevSnapshot.topArtistUids,
                )
            }

        val topAlbums =
            albumAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapIndexed {
                idx,
                (album, acc) ->
                val rank = idx + 1
                RankedAlbum(
                    rank = rank,
                    album = album,
                    playCount = acc.playCount,
                    listenedMs = acc.listenedMs,
                    isNewInTop = prevSnapshot != null && album.uid !in prevSnapshot.topAlbumUids,
                )
            }

        val topGenres =
            genreAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapIndexed {
                idx,
                (genre, acc) ->
                val rank = idx + 1
                RankedGenre(
                    rank = rank,
                    genre = genre,
                    playCount = acc.playCount,
                    listenedMs = acc.listenedMs,
                    isNewInTop = prevSnapshot != null && genre.uid !in prevSnapshot.topGenreUids,
                )
            }

        val comparison = prevSnapshot?.let { prev ->
            PeriodComparison(
                previousListenedMs = prev.totalListenedMs,
                previousPlays = prev.totalPlays,
                durationDeltaPercent = deltaPercent(totalListenedMs, prev.totalListenedMs),
                playsDeltaPercent = deltaPercent(totalPlays.toLong(), prev.totalPlays.toLong()),
            )
        }

        val mostSkippedSong =
            skipAcc.values
                .sortedWith(
                    compareByDescending<Pair<Song, Int>> { it.second }
                        .thenBy { it.first.name.raw.lowercase(locale) },
                )
                .firstOrNull()
                ?.let { (song, count) -> SkippedSong(song = song, skipCount = count) }

        val listeningEvents = events.filter { it.listenedMs > 0L }
        val habits =
            if (listeningEvents.isNotEmpty()) {
                calculateHabits(listeningEvents, period, resolvedRange, today, zoneId, locale)
            } else {
                null
            }

        return WrappedSummary(
            period = period,
            resolvedRange = resolvedRange,
            totalListenedMs = totalListenedMs,
            totalPlays = totalPlays,
            uniqueSongsCount = uniqueSongUids.size,
            uniqueArtistsCount = uniqueArtistKeys.size,
            uniqueAlbumsCount = uniqueAlbumKeys.size,
            uniqueGenresCount = uniqueGenreUids.size,
            topSongs = topSongs,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topGenres = topGenres,
            habits = habits,
            firstEventMs = firstEventMs,
            hasAnyHistoryEver = hasAnyHistoryEver,
            comparison = comparison,
            mostSkippedSong = mostSkippedSong,
            totalSkips = totalSkips,
        )
    }

    private class PreviousSnapshot(
        val totalListenedMs: Long,
        val totalPlays: Int,
        val topSongUids: Set<Music.UID>,
        val topArtistUids: Set<Music.UID>,
        val topAlbumUids: Set<Music.UID>,
        val topGenreUids: Set<Music.UID>,
    )

    private fun buildPreviousSnapshot(
        previousEvents: List<ListeningEvent>,
        library: Library?,
        comparator: Comparator<Pair<Music, Accumulator>>,
    ): PreviousSnapshot {
        var totalListenedMs = 0L
        var totalPlays = 0
        val songAcc = LinkedHashMap<Music.UID, Pair<Song, Accumulator>>()
        val artistAcc = LinkedHashMap<Music.UID, Pair<Artist, Accumulator>>()
        val albumAcc = LinkedHashMap<Music.UID, Pair<Album, Accumulator>>()
        val genreAcc = LinkedHashMap<Music.UID, Pair<Genre, Accumulator>>()

        for (event in previousEvents) {
            totalListenedMs += event.listenedMs
            if (event.countedPlay) totalPlays++
            val song = library?.findSong(event.songUid) ?: continue
            songAcc.getOrPut(song.uid) { song to Accumulator() }.second.add(event)
            for (artist in song.artists) {
                artistAcc.getOrPut(artist.uid) { artist to Accumulator() }.second.add(event)
            }
            val album = song.album
            albumAcc.getOrPut(album.uid) { album to Accumulator() }.second.add(event)
            for (genre in song.genres) {
                genreAcc.getOrPut(genre.uid) { genre to Accumulator() }.second.add(event)
            }
        }

        return PreviousSnapshot(
            totalListenedMs = totalListenedMs,
            totalPlays = totalPlays,
            topSongUids =
                songAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapTo(HashSet()) {
                    it.first.uid
                },
            topArtistUids =
                artistAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapTo(HashSet()) {
                    it.first.uid
                },
            topAlbumUids =
                albumAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapTo(HashSet()) {
                    it.first.uid
                },
            topGenreUids =
                genreAcc.values.sortedWith(comparator).take(MAX_TOP_ENTITIES).mapTo(HashSet()) {
                    it.first.uid
                },
        )
    }

    private fun deltaPercent(current: Long, previous: Long): Int? {
        if (previous <= 0L) return null
        return (((current - previous) * 100.0) / previous.toDouble()).roundToInt()
    }

    private fun calculateHabits(
        events: List<ListeningEvent>,
        period: WrappedPeriod,
        resolvedRange: ResolvedDateRange,
        today: LocalDate,
        zoneId: ZoneId,
        locale: Locale,
    ): ListeningHabits {
        val hourTotals = LongArray(24)
        val dayOfWeekTotals = HashMap<DayOfWeek, Long>()
        val activeDates = HashSet<LocalDate>()
        val dateAcc = HashMap<LocalDate, Accumulator>()

        for (event in events) {
            val zdt = Instant.ofEpochMilli(event.playedAtMs).atZone(zoneId)
            hourTotals[zdt.hour] += event.listenedMs
            dayOfWeekTotals[zdt.dayOfWeek] =
                (dayOfWeekTotals[zdt.dayOfWeek] ?: 0L) + event.listenedMs
            val date = zdt.toLocalDate()
            activeDates += date
            dateAcc.getOrPut(date) { Accumulator() }.add(event)
        }

        val favoriteHour = hourTotals.indices.maxByOrNull { hourTotals[it] } ?: 0
        val favoriteDayOfWeek =
            dayOfWeekTotals.entries
                .sortedWith(
                    compareByDescending<Map.Entry<DayOfWeek, Long>> { it.value }
                        .thenBy { it.key.value },
                )
                .firstOrNull()
                ?.key ?: DayOfWeek.MONDAY

        val sortedDates = activeDates.sorted()
        val (longestStreak, currentStreak) = computeStreaks(sortedDates, today)

        val (granularity, buckets) =
            buildActivityBuckets(
                dateAcc = dateAcc,
                sortedDates = sortedDates,
                period = period,
                resolvedRange = resolvedRange,
                today = today,
                locale = locale,
            )

        return ListeningHabits(
            favoriteHour = favoriteHour,
            favoriteDayOfWeek = favoriteDayOfWeek,
            longestStreakDays = longestStreak,
            currentStreakDays = currentStreak,
            activityBuckets = buckets,
            activityGranularity = granularity,
        )
    }

    private fun computeStreaks(sortedDates: List<LocalDate>, today: LocalDate): Pair<Int, Int> {
        if (sortedDates.isEmpty()) return 0 to 0

        var longest = 1
        var run = 1
        for (i in 1 until sortedDates.size) {
            if (sortedDates[i] == sortedDates[i - 1].plusDays(1)) {
                run++
                if (run > longest) longest = run
            } else {
                run = 1
            }
        }

        val dateSet = sortedDates.toHashSet()
        var anchor =
            when {
                today in dateSet -> today
                today.minusDays(1) in dateSet -> today.minusDays(1)
                else -> return longest to 0
            }

        var current = 0
        while (anchor in dateSet) {
            current++
            anchor = anchor.minusDays(1)
        }

        return longest to current
    }

    private fun buildActivityBuckets(
        dateAcc: Map<LocalDate, Accumulator>,
        sortedDates: List<LocalDate>,
        period: WrappedPeriod,
        resolvedRange: ResolvedDateRange,
        today: LocalDate,
        locale: Locale,
    ): Pair<ActivityGranularity, List<ActivityBucket>> {
        val start = resolvedRange.startDate ?: sortedDates.firstOrNull() ?: today
        val end = resolvedRange.endDate ?: today
        val totalDays = ChronoUnit.DAYS.between(start, end).coerceAtLeast(0L) + 1L

        val granularity =
            when {
                period is WrappedPeriod.ThisYear || period is WrappedPeriod.AllTime ->
                    ActivityGranularity.MONTHLY
                totalDays <= 35L -> ActivityGranularity.DAILY
                totalDays <= 120L -> ActivityGranularity.WEEKLY
                else -> ActivityGranularity.MONTHLY
            }

        val rawBuckets =
            when (granularity) {
                ActivityGranularity.DAILY -> {
                    val list = mutableListOf<Triple<String, Long, Int>>()
                    var cur = start
                    while (!cur.isAfter(end)) {
                        val acc = dateAcc[cur]
                        val label =
                            if (period is WrappedPeriod.ThisWeek) {
                                cur.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
                            } else {
                                cur.dayOfMonth.toString()
                            }
                        list += Triple(label, acc?.listenedMs ?: 0L, acc?.playCount ?: 0)
                        cur = cur.plusDays(1)
                    }
                    list
                }
                ActivityGranularity.WEEKLY -> {
                    val list = mutableListOf<Triple<String, Long, Int>>()
                    var weekStart = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    while (!weekStart.isAfter(end)) {
                        val weekEnd = weekStart.plusDays(6)
                        var ms = 0L
                        var plays = 0
                        var d = weekStart
                        while (!d.isAfter(weekEnd)) {
                            dateAcc[d]?.let {
                                ms += it.listenedMs
                                plays += it.playCount
                            }
                            d = d.plusDays(1)
                        }
                        val label = "${weekStart.dayOfMonth}/${weekStart.monthValue}"
                        list += Triple(label, ms, plays)
                        weekStart = weekStart.plusWeeks(1)
                    }
                    list
                }
                ActivityGranularity.MONTHLY -> {
                    val startYm = YearMonth.from(start)
                    val endYm = YearMonth.from(end)
                    val monthlyAcc = HashMap<YearMonth, Accumulator>()
                    for ((date, acc) in dateAcc) {
                        val ym = YearMonth.from(date)
                        val target = monthlyAcc.getOrPut(ym) { Accumulator() }
                        target.playCount += acc.playCount
                        target.listenedMs += acc.listenedMs
                    }
                    val list = mutableListOf<Triple<String, Long, Int>>()
                    var curYm =
                        if (period is WrappedPeriod.ThisYear) {
                            YearMonth.of(today.year, 1)
                        } else {
                            startYm
                        }
                    val finalYm =
                        if (period is WrappedPeriod.ThisYear) {
                            YearMonth.of(today.year, 12)
                        } else {
                            endYm
                        }
                    while (!curYm.isAfter(finalYm)) {
                        val acc = monthlyAcc[curYm]
                        val label = curYm.month.getDisplayName(TextStyle.NARROW, locale)
                        list += Triple(label, acc?.listenedMs ?: 0L, acc?.playCount ?: 0)
                        curYm = curYm.plusMonths(1)
                    }
                    list
                }
            }

        val maxMs = rawBuckets.maxOfOrNull { it.second } ?: 0L
        val buckets = rawBuckets.map { (label, ms, plays) ->
            ActivityBucket(
                label = label,
                listenedMs = ms,
                playCount = plays,
                isPeak = maxMs > 0L && ms == maxMs,
            )
        }
        return granularity to buckets
    }
}
