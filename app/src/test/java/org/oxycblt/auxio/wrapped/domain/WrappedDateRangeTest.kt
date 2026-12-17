/*
 * Copyright (c) 2026 Auxio Project
 * WrappedDateRangeTest.kt is part of Auxio.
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

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WrappedDateRangeTest {
    private val madridZone = ZoneId.of("Europe/Madrid")

    @Test
    fun thisWeek_startsOnMonday_whenTodayIsWednesday() {
        val wednesday = LocalDate.of(2026, 12, 16)
        val range = WrappedPeriod.ThisWeek.resolve(today = wednesday, zoneId = madridZone)
        assertEquals(LocalDate.of(2026, 12, 14), range.startDate)
        assertEquals(wednesday, range.endDate)
        assertEquals(
            LocalDate.of(2026, 12, 14).atStartOfDay(madridZone).toInstant().toEpochMilli(),
            range.startInclusiveMs,
        )
        assertEquals(
            LocalDate.of(2026, 12, 17).atStartOfDay(madridZone).toInstant().toEpochMilli(),
            range.endExclusiveMs,
        )
    }

    @Test
    fun thisWeek_startsOnSameMonday_whenTodayIsMonday() {
        val monday = LocalDate.of(2026, 12, 14)
        val range = WrappedPeriod.ThisWeek.resolve(today = monday, zoneId = madridZone)
        assertEquals(monday, range.startDate)
        assertEquals(monday, range.endDate)
    }

    @Test
    fun thisWeek_handlesSundayAndYearBoundary() {
        // Sunday Jan 4, 2026 -> Monday was Dec 29, 2025
        val sunday = LocalDate.of(2026, 1, 4)
        val range = WrappedPeriod.ThisWeek.resolve(today = sunday, zoneId = madridZone)
        assertEquals(LocalDate.of(2025, 12, 29), range.startDate)
        assertEquals(sunday, range.endDate)
    }

    @Test
    fun thisMonth_startsOnFirstDayOfMonth() {
        val today = LocalDate.of(2026, 12, 17)
        val range = WrappedPeriod.ThisMonth.resolve(today = today, zoneId = madridZone)
        assertEquals(LocalDate.of(2026, 12, 1), range.startDate)
        assertEquals(today, range.endDate)
    }

    @Test
    fun thisYear_startsOnJanFirst() {
        val today = LocalDate.of(2026, 12, 17)
        val range = WrappedPeriod.ThisYear.resolve(today = today, zoneId = madridZone)
        assertEquals(LocalDate.of(2026, 1, 1), range.startDate)
        assertEquals(today, range.endDate)
    }

    @Test
    fun allTime_coversFullRange() {
        val range =
            WrappedPeriod.AllTime.resolve(today = LocalDate.of(2026, 12, 17), zoneId = madridZone)
        assertEquals(0L, range.startInclusiveMs)
        assertEquals(Long.MAX_VALUE, range.endExclusiveMs)
        assertNull(range.startDate)
        assertNull(range.endDate)
    }

    @Test
    fun custom_normalizesSwappedDatesAndConvertsUtcPickerMillisSafely() {
        val start = LocalDate.of(2026, 11, 5)
        val end = LocalDate.of(2026, 11, 20)
        val utcStart = localDateToUtcMillis(start)
        val utcEnd = localDateToUtcMillis(end)

        assertEquals(start, utcMillisToLocalDate(utcStart))
        assertEquals(end, utcMillisToLocalDate(utcEnd))

        val range =
            WrappedPeriod.Custom(end, start)
                .resolve(
                    today = LocalDate.of(2026, 12, 17),
                    zoneId = ZoneId.of("America/New_York"),
                )
        assertEquals(start, range.startDate)
        assertEquals(end, range.endDate)
    }
}
