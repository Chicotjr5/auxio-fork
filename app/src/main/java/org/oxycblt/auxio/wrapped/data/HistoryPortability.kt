/*
 * Copyright (c) 2026 Auxio Project
 * HistoryPortability.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.oxycblt.auxio.smart.FavoritesCodec
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

data class ImportResult(
    val imported: Int,
    val skippedDuplicates: Int,
    val skippedInvalid: Int,
    val matchedInLibrary: Int,
    val importedFavorites: Int = 0,
)

data class ParsedImport(
    val events: List<ListeningEvent>,
    val skippedInvalid: Int,
    val matchedInLibrary: Int,
    val favorites: Map<Music.UID, Long> = emptyMap(),
)

object HistoryPortability {
    private const val EXPORT_VERSION = 2
    private const val DEFAULT_SCROBBLE_DURATION_MS = 180_000L

    private val SPOTIFY_LEGACY_FORMATTERS =
        listOf(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        )

    private val LASTFM_DATE_FORMATTERS =
        listOf(
            DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US),
        )

    fun exportJson(
        events: List<ListeningEvent>,
        exportedAtMs: Long = System.currentTimeMillis(),
        favorites: Map<Music.UID, Long> = emptyMap(),
    ): String {
        val array = JSONArray()
        for (event in events) {
            array.put(
                JSONObject().apply {
                    put("songUid", event.songUid.toString())
                    put("playedAtMs", event.playedAtMs)
                    put("listenedMs", event.listenedMs)
                    put("countedPlay", event.countedPlay)
                    put("songTitle", event.songTitleSnapshot)
                    put("artistName", event.artistNameSnapshot)
                    put("albumName", event.albumNameSnapshot)
                    put("skipped", event.skipped)
                },
            )
        }
        return JSONObject()
            .apply {
                put("version", EXPORT_VERSION)
                put("exportedAtMs", exportedAtMs)
                put("events", array)
                if (favorites.isNotEmpty()) {
                    val favObj = JSONObject()
                    for ((uid, ts) in favorites) {
                        favObj.put(uid.toString(), ts)
                    }
                    put("favorites", favObj)
                }
            }
            .toString(2)
    }

    fun exportCsv(events: List<ListeningEvent>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "songUid,playedAtMs,listenedMs,countedPlay,songTitle,artistName,albumName,skipped",
        )
        for (event in events) {
            sb.append(csvEscape(event.songUid.toString()))
                .append(',')
                .append(event.playedAtMs)
                .append(',')
                .append(event.listenedMs)
                .append(',')
                .append(event.countedPlay)
                .append(',')
                .append(csvEscape(event.songTitleSnapshot))
                .append(',')
                .append(csvEscape(event.artistNameSnapshot))
                .append(',')
                .append(csvEscape(event.albumNameSnapshot))
                .append(',')
                .append(event.skipped)
                .append('\n')
        }
        return sb.toString()
    }

    fun parseImport(
        rawText: String,
        librarySongs: Collection<Song> = emptyList(),
    ): ParsedImport {
        val text = rawText.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return ParsedImport(emptyList(), 0, 0)

        val matcher = LibraryMatcher(librarySongs)

        return when {
            text.startsWith("{") -> parseJsonObjectOrJsonl(text, matcher)
            text.startsWith("[") -> parseJsonArray(JSONArray(text), matcher)
            else -> parseCsv(text, matcher)
        }
    }

    fun deduplicate(
        incoming: List<ListeningEvent>,
        existingKeys: Set<EventDedupKey>,
    ): Pair<List<ListeningEvent>, Int> {
        val seen = HashSet<EventDedupKey>(existingKeys.size + incoming.size)
        seen.addAll(existingKeys)
        val toInsert = ArrayList<ListeningEvent>(incoming.size)
        var skipped = 0
        for (event in incoming) {
            val key = EventDedupKey(event.playedAtMs, event.songUid, event.listenedMs)
            if (seen.add(key)) {
                toInsert += event
            } else {
                skipped++
            }
        }
        return toInsert to skipped
    }

    private fun parseJsonObjectOrJsonl(text: String, matcher: LibraryMatcher): ParsedImport {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size > 1 && lines.all { it.startsWith("{") && it.endsWith("}") }) {
            val arr = JSONArray()
            var invalid = 0
            for (line in lines) {
                try {
                    arr.put(JSONObject(line))
                } catch (_: Exception) {
                    invalid++
                }
            }
            val parsed = parseListenBrainzArray(arr, matcher)
            return parsed.copy(skippedInvalid = parsed.skippedInvalid + invalid)
        }

        try {
            val obj = JSONObject(text)
            if (obj.has("events")) {
                val base = parseAuxioJson(obj.getJSONArray("events"), matcher)
                val favObj = obj.optJSONObject("favorites")
                val favorites =
                    if (favObj != null) {
                        val decoded = FavoritesCodec.decode(favObj.toString())
                        val mapped = LinkedHashMap<Music.UID, Long>(decoded.size)
                        for ((rawUid, ts) in decoded) {
                            val uid = Music.UID.fromString(rawUid) ?: continue
                            mapped[uid] = ts
                        }
                        mapped
                    } else {
                        emptyMap()
                    }
                return base.copy(favorites = favorites)
            }
            val payload = obj.optJSONObject("payload")
            if (payload != null && payload.has("listens")) {
                return parseListenBrainzArray(payload.getJSONArray("listens"), matcher)
            }
            if (obj.has("listens")) {
                return parseListenBrainzArray(obj.getJSONArray("listens"), matcher)
            }
            if (obj.has("listened_at") && obj.has("track_metadata")) {
                val arr = JSONArray().apply { put(obj) }
                return parseListenBrainzArray(arr, matcher)
            }
        } catch (_: Exception) {
            // Invalid JSON object
        }

        return ParsedImport(emptyList(), 1, 0)
    }

    private fun parseJsonArray(array: JSONArray, matcher: LibraryMatcher): ParsedImport {
        if (array.length() == 0) return ParsedImport(emptyList(), 0, 0)
        val first = array.optJSONObject(0) ?: return ParsedImport(emptyList(), array.length(), 0)
        return when {
            first.has("listened_at") -> parseListenBrainzArray(array, matcher)
            first.has("ts") || first.has("master_metadata_track_name") ->
                parseSpotifyExtended(array, matcher)
            first.has("endTime") || first.has("trackName") -> parseSpotifyLegacy(array, matcher)
            first.has("songUid") && first.has("playedAtMs") -> parseAuxioJson(array, matcher)
            else -> ParsedImport(emptyList(), array.length(), 0)
        }
    }

    private fun parseAuxioJson(array: JSONArray, matcher: LibraryMatcher): ParsedImport {
        val events = ArrayList<ListeningEvent>(array.length())
        var invalid = 0
        var matchedCount = 0

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                invalid++
                continue
            }
            val rawUid = obj.optString("songUid", "").trim()
            val playedAtMs = obj.optLong("playedAtMs", -1L)
            val listenedMs = obj.optLong("listenedMs", -1L)
            val title = obj.optString("songTitle", "").trim()
            val artist = obj.optString("artistName", "").trim()
            val album = obj.optString("albumName", "").trim()
            val countedPlay = obj.optBoolean("countedPlay", true)
            val skipped = obj.optBoolean("skipped", false)

            if (playedAtMs <= 0L || listenedMs < 0L || (listenedMs == 0L && !skipped)) {
                invalid++
                continue
            }

            val parsedUid = rawUid.takeIf { it.isNotEmpty() }?.let { Music.UID.fromString(it) }
            val matched = (parsedUid?.let { matcher.findByUid(it) }) ?: matcher.match(title, artist)
            if (matched != null) matchedCount++

            val finalUid = matched?.uid ?: parsedUid ?: syntheticUid(title, artist)
            events +=
                ListeningEvent(
                    songUid = finalUid,
                    playedAtMs = playedAtMs,
                    listenedMs = listenedMs,
                    countedPlay = countedPlay,
                    songTitleSnapshot = title.ifEmpty { matched?.name?.raw ?: "" },
                    artistNameSnapshot = artist.ifEmpty { matched?.joinedArtists() ?: "" },
                    albumNameSnapshot =
                        album.ifEmpty { (matched?.album?.name as? Name.Known)?.raw ?: "" },
                    skipped = skipped,
                )
        }

        return ParsedImport(events, invalid, matchedCount)
    }

    private fun parseSpotifyExtended(array: JSONArray, matcher: LibraryMatcher): ParsedImport {
        val events = ArrayList<ListeningEvent>(array.length())
        var invalid = 0
        var matchedCount = 0

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                invalid++
                continue
            }
            val title = obj.optNullableString("master_metadata_track_name")
            val msPlayed = obj.optLong("ms_played", -1L)
            val ts = obj.optNullableString("ts")
            val playedAtMs = ts?.let { parseIsoInstantMs(it) }

            if (
                title.isNullOrBlank() ||
                    playedAtMs == null ||
                    msPlayed < PlaybackHistoryTracker.MIN_TRACKED_MS
            ) {
                invalid++
                continue
            }

            val artist = obj.optNullableString("master_metadata_album_artist_name") ?: ""
            val album = obj.optNullableString("master_metadata_album_album_name") ?: ""
            val matched = matcher.match(title, artist)
            if (matched != null) matchedCount++

            val threshold = PlaybackHistoryTracker.playThresholdMs(matched?.durationMs ?: 0L)
            events +=
                ListeningEvent(
                    songUid = matched?.uid ?: syntheticUid(title, artist),
                    playedAtMs = playedAtMs,
                    listenedMs = msPlayed,
                    countedPlay = msPlayed >= threshold,
                    songTitleSnapshot = title,
                    artistNameSnapshot = artist,
                    albumNameSnapshot = album,
                )
        }

        return ParsedImport(events, invalid, matchedCount)
    }

    private fun parseSpotifyLegacy(array: JSONArray, matcher: LibraryMatcher): ParsedImport {
        val events = ArrayList<ListeningEvent>(array.length())
        var invalid = 0
        var matchedCount = 0

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                invalid++
                continue
            }
            val title = obj.optNullableString("trackName")
            val msPlayed = obj.optLong("msPlayed", -1L)
            val endTime = obj.optNullableString("endTime")
            val playedAtMs = endTime?.let { parseWithFormatters(it, SPOTIFY_LEGACY_FORMATTERS) }

            if (
                title.isNullOrBlank() ||
                    playedAtMs == null ||
                    msPlayed < PlaybackHistoryTracker.MIN_TRACKED_MS
            ) {
                invalid++
                continue
            }

            val artist = obj.optNullableString("artistName") ?: ""
            val matched = matcher.match(title, artist)
            if (matched != null) matchedCount++

            val threshold = PlaybackHistoryTracker.playThresholdMs(matched?.durationMs ?: 0L)
            events +=
                ListeningEvent(
                    songUid = matched?.uid ?: syntheticUid(title, artist),
                    playedAtMs = playedAtMs,
                    listenedMs = msPlayed,
                    countedPlay = msPlayed >= threshold,
                    songTitleSnapshot = title,
                    artistNameSnapshot = artist,
                    albumNameSnapshot = (matched?.album?.name as? Name.Known)?.raw ?: "",
                )
        }

        return ParsedImport(events, invalid, matchedCount)
    }

    private fun parseListenBrainzArray(array: JSONArray, matcher: LibraryMatcher): ParsedImport {
        val events = ArrayList<ListeningEvent>(array.length())
        var invalid = 0
        var matchedCount = 0

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                invalid++
                continue
            }
            val listenedAtSec = obj.optLong("listened_at", -1L)
            val meta = obj.optJSONObject("track_metadata")
            val title = meta?.optNullableString("track_name")
            if (listenedAtSec <= 0L || title.isNullOrBlank()) {
                invalid++
                continue
            }

            val artist = meta.optNullableString("artist_name") ?: ""
            val album = meta.optNullableString("release_name") ?: ""
            val additional = meta.optJSONObject("additional_info")
            val rawDurationMs =
                when {
                    additional == null -> null
                    additional.has("duration_ms") ->
                        additional.optLong("duration_ms", -1L).takeIf { it > 0L }
                    additional.has("duration") ->
                        additional.optLong("duration", -1L).takeIf { it > 0L }?.times(1000L)
                    else -> null
                }

            val matched = matcher.match(title, artist)
            if (matched != null) matchedCount++

            val listenedMs = rawDurationMs ?: matched?.durationMs ?: DEFAULT_SCROBBLE_DURATION_MS
            events +=
                ListeningEvent(
                    songUid = matched?.uid ?: syntheticUid(title, artist),
                    playedAtMs = listenedAtSec * 1000L,
                    listenedMs = listenedMs,
                    countedPlay = true,
                    songTitleSnapshot = title,
                    artistNameSnapshot = artist,
                    albumNameSnapshot = album,
                )
        }

        return ParsedImport(events, invalid, matchedCount)
    }

    private fun parseCsv(text: String, matcher: LibraryMatcher): ParsedImport {
        val rows = parseCsvRows(text)
        if (rows.isEmpty()) return ParsedImport(emptyList(), 0, 0)

        val firstLower = rows.first().map { it.trim().lowercase(Locale.US) }
        if (firstLower.size >= 4 && firstLower[0] == "songuid" && firstLower[1] == "playedatms") {
            return parseAuxioCsv(rows.drop(1), matcher)
        }

        val hasHeader = firstLower.any {
            it in setOf("artist", "track", "uts", "utc_time", "date", "album", "song")
        }
        val dataRows = if (hasHeader) rows.drop(1) else rows
        val headerMap =
            if (hasHeader) {
                firstLower.withIndex().associate { it.value to it.index }
            } else {
                null
            }

        val events = ArrayList<ListeningEvent>(dataRows.size)
        var invalid = 0
        var matchedCount = 0

        for (row in dataRows) {
            if (row.size < 4) {
                invalid++
                continue
            }
            val artist: String
            val album: String
            val title: String
            val playedAtMs: Long?

            if (headerMap != null) {
                val utsIdx = headerMap["uts"]
                val dateIdx = headerMap["utc_time"] ?: headerMap["date"] ?: headerMap["timestamp"]
                val artistIdx = headerMap["artist"] ?: headerMap["artist_name"] ?: 0
                val albumIdx = headerMap["album"] ?: headerMap["album_name"] ?: 1
                val trackIdx =
                    headerMap["track"] ?: headerMap["track_name"] ?: headerMap["song"] ?: 2

                artist = row.getOrNull(artistIdx)?.trim() ?: ""
                album = row.getOrNull(albumIdx)?.trim() ?: ""
                title = row.getOrNull(trackIdx)?.trim() ?: ""
                playedAtMs =
                    utsIdx?.let { row.getOrNull(it)?.trim()?.toLongOrNull()?.times(1000L) }
                        ?: dateIdx?.let { parseLastFmDate(row.getOrNull(it)?.trim().orEmpty()) }
            } else {
                // Default Last.fm 4-column export: artist,album,track,date
                artist = row[0].trim()
                album = row[1].trim()
                title = row[2].trim()
                playedAtMs = parseLastFmDate(row[3].trim())
            }

            if (title.isBlank() || playedAtMs == null || playedAtMs <= 0L) {
                invalid++
                continue
            }

            val matched = matcher.match(title, artist)
            if (matched != null) matchedCount++

            events +=
                ListeningEvent(
                    songUid = matched?.uid ?: syntheticUid(title, artist),
                    playedAtMs = playedAtMs,
                    listenedMs = matched?.durationMs ?: DEFAULT_SCROBBLE_DURATION_MS,
                    countedPlay = true,
                    songTitleSnapshot = title,
                    artistNameSnapshot = artist,
                    albumNameSnapshot = album,
                )
        }

        return ParsedImport(events, invalid, matchedCount)
    }

    private fun parseAuxioCsv(rows: List<List<String>>, matcher: LibraryMatcher): ParsedImport {
        val events = ArrayList<ListeningEvent>(rows.size)
        var invalid = 0
        var matchedCount = 0

        for (row in rows) {
            if (row.size < 7) {
                invalid++
                continue
            }
            val rawUid = row[0].trim()
            val playedAtMs = row[1].trim().toLongOrNull()
            val listenedMs = row[2].trim().toLongOrNull()
            val countedPlay = row[3].trim().toBooleanStrictOrNull() ?: true
            val title = row[4].trim()
            val artist = row[5].trim()
            val album = row[6].trim()
            val skipped = row.getOrNull(7)?.trim()?.toBooleanStrictOrNull() ?: false

            if (
                playedAtMs == null ||
                    playedAtMs <= 0L ||
                    listenedMs == null ||
                    listenedMs < 0L ||
                    (listenedMs == 0L && !skipped)
            ) {
                invalid++
                continue
            }

            val parsedUid = rawUid.takeIf { it.isNotEmpty() }?.let { Music.UID.fromString(it) }
            val matched = (parsedUid?.let { matcher.findByUid(it) }) ?: matcher.match(title, artist)
            if (matched != null) matchedCount++

            events +=
                ListeningEvent(
                    songUid = matched?.uid ?: parsedUid ?: syntheticUid(title, artist),
                    playedAtMs = playedAtMs,
                    listenedMs = listenedMs,
                    countedPlay = countedPlay,
                    songTitleSnapshot = title.ifEmpty { matched?.name?.raw ?: "" },
                    artistNameSnapshot = artist.ifEmpty { matched?.joinedArtists() ?: "" },
                    albumNameSnapshot =
                        album.ifEmpty { (matched?.album?.name as? Name.Known)?.raw ?: "" },
                    skipped = skipped,
                )
        }

        return ParsedImport(events, invalid, matchedCount)
    }

    private fun parseIsoInstantMs(raw: String): Long? =
        try {
            Instant.parse(raw).toEpochMilli()
        } catch (_: Exception) {
            null
        }

    private fun parseLastFmDate(raw: String): Long? {
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { epoch ->
            return if (epoch < 10_000_000_000L) epoch * 1000L else epoch
        }
        parseIsoInstantMs(raw)?.let {
            return it
        }
        return parseWithFormatters(raw, LASTFM_DATE_FORMATTERS)
    }

    private fun parseWithFormatters(raw: String, formatters: List<DateTimeFormatter>): Long? {
        for (formatter in formatters) {
            try {
                return LocalDateTime.parse(raw, formatter).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }

    private fun syntheticUid(title: String, artist: String): Music.UID {
        val key = "auxio-import|${normalize(title)}|${normalize(artist)}"
        val uuid = UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8))
        return checkNotNull(Music.UID.fromString("uas$uuid")) {
            "Failed to construct synthetic Music.UID for $uuid"
        }
    }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun csvEscape(value: String): String {
        val needsQuotes =
            value.contains(',') ||
                value.contains('"') ||
                value.contains('\n') ||
                value.contains('\r')
        if (!needsQuotes) return value
        return buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }

    private fun parseCsvRows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        currentRow += field.toString()
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
                        currentRow.clear()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += field.toString()
            if (currentRow.any { it.isNotEmpty() }) rows += currentRow.toList()
        }
        return rows
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        return optString(key, "").takeIf { it.isNotEmpty() }
    }

    private fun Song.joinedArtists(): String =
        artists.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(", ")

    private class LibraryMatcher(songs: Collection<Song>) {
        private val byUid = HashMap<Music.UID, Song>(songs.size)
        private val byTitleArtist = HashMap<Pair<String, String>, Song>(songs.size)
        private val byTitleOnly = HashMap<String, Song?>()

        init {
            for (song in songs) {
                byUid[song.uid] = song
                val normTitle = normalize(song.name.raw)
                if (normTitle.isEmpty()) continue

                if (byTitleOnly.containsKey(normTitle)) {
                    byTitleOnly[normTitle] = null
                } else {
                    byTitleOnly[normTitle] = song
                }

                val joined = normalize(song.joinedArtists())
                if (joined.isNotEmpty()) {
                    byTitleArtist.putIfAbsent(normTitle to joined, song)
                }
                for (artist in song.artists) {
                    val normArtist = normalize((artist.name as? Name.Known)?.raw.orEmpty())
                    if (normArtist.isNotEmpty()) {
                        byTitleArtist.putIfAbsent(normTitle to normArtist, song)
                    }
                }
            }
        }

        fun findByUid(uid: Music.UID): Song? = byUid[uid]

        fun match(title: String, artist: String): Song? {
            val normTitle = normalize(title)
            if (normTitle.isEmpty()) return null
            val normArtist = normalize(artist)
            if (normArtist.isNotEmpty()) {
                byTitleArtist[normTitle to normArtist]?.let {
                    return it
                }
            }
            return byTitleOnly[normTitle]
        }
    }
}
