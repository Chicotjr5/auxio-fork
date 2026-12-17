/*
 * Copyright (c) 2026 Auxio Project
 * WrappedDateRange.kt is part of Auxio.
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

sealed interface WrappedPeriod {
    data object ThisWeek : WrappedPeriod

    data object ThisMonth : WrappedPeriod

    data object ThisYear : WrappedPeriod

    data object AllTime : WrappedPeriod

    data class Custom(val startDate: LocalDate, val endDate: LocalDate) : WrappedPeriod {
        fun normalized(): Custom = if (startDate <= endDate) this else Custom(endDate, startDate)
    }
}

data class ResolvedDateRange(
    val startInclusiveMs: Long,
    val endExclusiveMs: Long,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
)

fun WrappedPeriod.resolve(
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): ResolvedDateRange {
    val tomorrowStartMs = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
    return when (this) {
        is WrappedPeriod.ThisWeek -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            ResolvedDateRange(
                startInclusiveMs = monday.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                endExclusiveMs = tomorrowStartMs,
                startDate = monday,
                endDate = today,
            )
        }
        is WrappedPeriod.ThisMonth -> {
            val firstOfMonth = today.withDayOfMonth(1)
            ResolvedDateRange(
                startInclusiveMs = firstOfMonth.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                endExclusiveMs = tomorrowStartMs,
                startDate = firstOfMonth,
                endDate = today,
            )
        }
        is WrappedPeriod.ThisYear -> {
            val firstOfYear = today.withDayOfYear(1)
            ResolvedDateRange(
                startInclusiveMs = firstOfYear.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                endExclusiveMs = tomorrowStartMs,
                startDate = firstOfYear,
                endDate = today,
            )
        }
        is WrappedPeriod.AllTime -> {
            ResolvedDateRange(
                startInclusiveMs = 0L,
                endExclusiveMs = Long.MAX_VALUE,
                startDate = null,
                endDate = null,
            )
        }
        is WrappedPeriod.Custom -> {
            val norm = normalized()
            ResolvedDateRange(
                startInclusiveMs = norm.startDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                endExclusiveMs =
                    norm.endDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                startDate = norm.startDate,
                endDate = norm.endDate,
            )
        }
    }
}

/** Convert MaterialDatePicker UTC midnight millis to a [LocalDate] without timezone off-by-one. */
fun utcMillisToLocalDate(utcMillis: Long): LocalDate =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()

fun localDateToUtcMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun ResolvedDateRange.previousPeriod(
    period: WrappedPeriod,
    zoneId: ZoneId = ZoneId.systemDefault(),
): ResolvedDateRange? {
    if (period is WrappedPeriod.AllTime) return null
    val start = startDate ?: return null
    val end = endDate ?: return null
    val days = ChronoUnit.DAYS.between(start, end).coerceAtLeast(0L) + 1L
    val prevEnd = start.minusDays(1)
    val prevStart = prevEnd.minusDays(days - 1)
    return ResolvedDateRange(
        startInclusiveMs = prevStart.atStartOfDay(zoneId).toInstant().toEpochMilli(),
        endExclusiveMs = prevEnd.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
        startDate = prevStart,
        endDate = prevEnd,
    )
}
