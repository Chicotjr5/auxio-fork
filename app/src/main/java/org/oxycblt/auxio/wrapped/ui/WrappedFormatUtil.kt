/*
 * Copyright (c) 2026 Auxio Project
 * WrappedFormatUtil.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.ui

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import org.oxycblt.auxio.R
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.wrapped.domain.WrappedPeriod
import org.oxycblt.auxio.wrapped.domain.WrappedSummary

object WrappedFormatUtil {
    private val shortDateFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

    fun formatDuration(context: Context, durationMs: Long): String {
        if (durationMs <= 0L) return context.getString(R.string.lbl_wrapped_duration_lt_min)
        val totalMinutes = durationMs / 60_000L
        if (totalMinutes < 1L) return context.getString(R.string.lbl_wrapped_duration_lt_min)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) {
            context.getString(R.string.fmt_wrapped_duration_hm, hours.toInt(), minutes.toInt())
        } else {
            context.getString(R.string.fmt_wrapped_duration_m, minutes.toInt())
        }
    }

    fun formatPeriodLabel(context: Context, summary: WrappedSummary): String {
        val range = summary.resolvedRange
        val fmt = shortDateFormatter
        return when (summary.period) {
            is WrappedPeriod.AllTime -> {
                val first = summary.firstEventMs
                if (first != null) {
                    val date =
                        Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault()).toLocalDate()
                    context.getString(R.string.fmt_wrapped_since, date.format(fmt))
                } else {
                    context.getString(R.string.lbl_wrapped_all_time)
                }
            }
            else -> {
                val s = range.startDate
                val e = range.endDate
                if (s != null && e != null) {
                    context.getString(R.string.fmt_date_range, s.format(fmt), e.format(fmt))
                } else {
                    context.getString(R.string.lbl_wrapped)
                }
            }
        }
    }

    fun formatPeriodTitle(context: Context, period: WrappedPeriod): String =
        when (period) {
            is WrappedPeriod.ThisWeek -> context.getString(R.string.lbl_wrapped_this_week)
            is WrappedPeriod.ThisMonth -> context.getString(R.string.lbl_wrapped_this_month)
            is WrappedPeriod.ThisYear -> context.getString(R.string.lbl_wrapped_this_year)
            is WrappedPeriod.AllTime -> context.getString(R.string.lbl_wrapped_all_time)
            is WrappedPeriod.Custom -> {
                val norm = period.normalized()
                val fmt = shortDateFormatter
                context.getString(
                    R.string.fmt_date_range,
                    norm.startDate.format(fmt),
                    norm.endDate.format(fmt),
                )
            }
        }

    fun formatHour(context: Context, hour: Int): String {
        val clamped = hour.coerceIn(0, 23)
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a"
        return LocalTime.of(clamped, 0)
            .format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    fun formatDayOfWeek(dayOfWeek: DayOfWeek): String =
        dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()).replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }

    fun formatPlaysAndDuration(context: Context, playCount: Int, listenedMs: Long): String {
        val plays = context.getPlural(R.plurals.fmt_wrapped_plays, playCount)
        val duration = formatDuration(context, listenedMs)
        return context.getString(R.string.fmt_two, plays, duration)
    }

    fun formatDelta(context: Context, deltaPercent: Int): String =
        when {
            deltaPercent > 0 -> context.getString(R.string.fmt_wrapped_delta_up, deltaPercent)
            deltaPercent < 0 -> context.getString(R.string.fmt_wrapped_delta_down, -deltaPercent)
            else -> context.getString(R.string.lbl_wrapped_delta_same)
        }

    fun formatRelativeOrShortDate(context: Context, epochMs: Long): String {
        val now = System.currentTimeMillis()
        val diff = (now - epochMs).coerceAtLeast(0L)
        return if (diff < DateUtils.DAY_IN_MILLIS * 7L) {
            DateUtils.getRelativeTimeSpanString(
                    epochMs,
                    now,
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE,
                )
                .toString()
        } else {
            val date = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()
            date.format(shortDateFormatter)
        }
    }

    fun formatPlaylistTemplate(context: Context, period: WrappedPeriod): String {
        val label =
            when (period) {
                is WrappedPeriod.Custom -> {
                    val norm = period.normalized()
                    val fmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
                    "${norm.startDate.format(fmt)} - ${norm.endDate.format(fmt)}"
                }
                else -> formatPeriodTitle(context, period)
            }
        return context.getString(R.string.fmt_wrapped_playlist_name, label)
    }
}
