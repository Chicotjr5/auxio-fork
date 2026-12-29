/*
 * Copyright (c) 2026 Auxio Project
 * TracklistTextParser.kt is part of Auxio.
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
 
package org.oxycblt.auxio.splitter

/**
 * Parses YouTube-style tracklists embedded in `DESCRIPTION`, `COMMENT`, `SYNOPSIS`, or `LYRICS`
 * tags (e.g. `00:00 Track 1`, `[03:45] - Track 2`, `1. 07:10 | Track 3`, `Track 4 - 11:02`).
 */
object TracklistTextParser {
    private const val TS_GROUP = """(\d{1,2}:\d{2}(?::\d{2})?)"""
    private val LEADING_TS_REGEX =
        Regex("""^\s*(?:\d{1,3}[.)]\s+)?[\[(]?$TS_GROUP[\])]?\s*(?:[-–—|:•]\s*)?(.*)$""")
    private val TRAILING_TS_REGEX =
        Regex("""^\s*(?:\d{1,3}[.)]\s+)?(.+?)\s*(?:[-–—|:•]\s*)[\[(]?$TS_GROUP[\])]?\s*$""")
    private val TRAILING_NO_SEP_TS_REGEX =
        Regex("""^\s*(?:\d{1,3}[.)]\s+)?(.+?)\s+[\[(]?$TS_GROUP[\])]?\s*$""")

    fun parseTracklist(text: String, totalDurationMs: Long): List<DetectedSegment> {
        if (text.isBlank()) return emptyList()

        data class RawEntry(val startMs: Long, val title: String?)
        val entries = mutableListOf<RawEntry>()

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val parsed = parseLine(line) ?: continue
            val (startMs, rawTitle) = parsed
            if (startMs < 0L) continue
            if (totalDurationMs > 0L && startMs >= totalDurationMs) continue

            val cleanTitle = cleanTitle(rawTitle)
            entries.add(RawEntry(startMs, cleanTitle))
        }

        if (entries.size < 2) return emptyList()

        // Require strictly ascending timestamps to avoid false positives in arbitrary prose.
        val sorted = mutableListOf<RawEntry>()
        for (entry in entries) {
            val prev = sorted.lastOrNull()
            if (prev == null || entry.startMs > prev.startMs) {
                sorted.add(entry)
            }
        }
        if (sorted.size < 2) return emptyList()

        val result = mutableListOf<DetectedSegment>()
        for (i in sorted.indices) {
            val startMs = sorted[i].startMs
            val endMs =
                if (i + 1 < sorted.size) {
                    sorted[i + 1].startMs
                } else {
                    totalDurationMs.coerceAtLeast(startMs + 1000L)
                }
            if (endMs > startMs) {
                result.add(DetectedSegment(startMs, endMs, sorted[i].title))
            }
        }
        return if (result.size >= 2) result else emptyList()
    }

    private fun parseLine(line: String): Pair<Long, String>? {
        LEADING_TS_REGEX.matchEntire(line)?.let { match ->
            val timeMs = SplitTimeParser.parseTimeMs(match.groupValues[1]) ?: return null
            val title = match.groupValues[2].trim()
            if (title.isNotEmpty()) return Pair(timeMs, title)
        }

        TRAILING_TS_REGEX.matchEntire(line)?.let { match ->
            val title = match.groupValues[1].trim()
            val timeMs = SplitTimeParser.parseTimeMs(match.groupValues[2]) ?: return null
            if (title.isNotEmpty()) return Pair(timeMs, title)
        }

        TRAILING_NO_SEP_TS_REGEX.matchEntire(line)?.let { match ->
            val title = match.groupValues[1].trim()
            val timeMs = SplitTimeParser.parseTimeMs(match.groupValues[2]) ?: return null
            if (title.isNotEmpty()) return Pair(timeMs, title)
        }

        return null
    }

    private fun cleanTitle(raw: String): String? {
        val cleaned =
            raw.trim()
                .trimStart('-', '–', '—', '|', ':', '•', ' ')
                .trimEnd('-', '–', '—', '|', ':', '•', ' ')
                .trim()
        return cleaned.ifEmpty { null }
    }
}
