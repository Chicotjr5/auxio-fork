/*
 * Copyright (c) 2026 Auxio Project
 * SplitterModels.kt is part of Auxio.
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

import android.net.Uri
import java.util.Locale

enum class SplitOutputFormat(val extension: String, val mimeType: String, val lossless: Boolean) {
    OPUS("opus", "audio/ogg", true),
    M4A_LOSSLESS("m4a", "audio/mp4", true),
    M4A_TRANSCODED("m4a", "audio/mp4", false),
}

data class SplitSource(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val hasVideo: Boolean,
    val audioMimeType: String,
    val outputFormat: SplitOutputFormat,
    val defaultArtist: String = "",
    val defaultAlbum: String = "",
    val defaultCoverBytes: ByteArray? = null,
    val defaultCoverMime: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SplitSource) return false
        return uri == other.uri &&
            displayName == other.displayName &&
            durationMs == other.durationMs &&
            hasVideo == other.hasVideo &&
            audioMimeType == other.audioMimeType &&
            outputFormat == other.outputFormat &&
            defaultArtist == other.defaultArtist &&
            defaultAlbum == other.defaultAlbum &&
            defaultCoverBytes.contentEquals(other.defaultCoverBytes) &&
            defaultCoverMime == other.defaultCoverMime
    }

    override fun hashCode(): Int {
        var result = uri.hashCode()
        result = 31 * result + displayName.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + hasVideo.hashCode()
        result = 31 * result + audioMimeType.hashCode()
        result = 31 * result + outputFormat.hashCode()
        result = 31 * result + defaultArtist.hashCode()
        result = 31 * result + defaultAlbum.hashCode()
        result = 31 * result + (defaultCoverBytes?.contentHashCode() ?: 0)
        result = 31 * result + (defaultCoverMime?.hashCode() ?: 0)
        return result
    }
}

data class SplitTrackDraft(
    val id: Long,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val fileName: String,
    val isFileNameCustom: Boolean = false,
    val artist: String = "",
    val album: String = "",
    val coverBytes: ByteArray? = null,
    val coverMime: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SplitTrackDraft) return false
        return id == other.id &&
            startMs == other.startMs &&
            endMs == other.endMs &&
            title == other.title &&
            fileName == other.fileName &&
            isFileNameCustom == other.isFileNameCustom &&
            artist == other.artist &&
            album == other.album &&
            coverBytes.contentEquals(other.coverBytes) &&
            coverMime == other.coverMime
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + startMs.hashCode()
        result = 31 * result + endMs.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + isFileNameCustom.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + (coverBytes?.contentHashCode() ?: 0)
        result = 31 * result + (coverMime?.hashCode() ?: 0)
        return result
    }
}

data class DetectedSegment(val startMs: Long, val endMs: Long, val title: String? = null)

enum class ValidationError {
    INVALID_RANGE,
    EXCEEDS_DURATION,
    EMPTY_TITLE,
    EMPTY_FILENAME,
    DUPLICATE_FILENAME,
}

object SplitTimeParser {
    private val ILLEGAL_FILE_CHARS = Regex("[/\\\\:*?\"<>|\\u0000-\\u001F]")
    private const val MAX_FILENAME_LENGTH = 120

    /** Parses `ss`, `mm:ss`, or `hh:mm:ss` into milliseconds, or null if invalid. */
    fun parseTimeMs(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(":")
        if (parts.size > 3 || parts.any { it.isEmpty() || !it.all { ch -> ch.isDigit() } }) {
            return null
        }

        val totalSeconds =
            when (parts.size) {
                1 -> parts[0].toLongOrNull() ?: return null
                2 -> {
                    val minutes = parts[0].toLongOrNull() ?: return null
                    val seconds = parts[1].toLongOrNull() ?: return null
                    if (seconds >= 60L) return null
                    minutes * 60L + seconds
                }
                3 -> {
                    val hours = parts[0].toLongOrNull() ?: return null
                    val minutes = parts[1].toLongOrNull() ?: return null
                    val seconds = parts[2].toLongOrNull() ?: return null
                    if (minutes >= 60L || seconds >= 60L) return null
                    hours * 3600L + minutes * 60L + seconds
                }
                else -> return null
            }

        return totalSeconds * 1000L
    }

    /** Formats milliseconds as `mm:ss` (under 1 hour) or `h:mm:ss` (1 hour or more). */
    fun formatTimeMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) + 500L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** Removes filesystem-illegal characters and trims dots/whitespace from a file base name. */
    fun sanitizeFileName(raw: String, fallback: String): String {
        val cleaned =
            raw.replace(ILLEGAL_FILE_CHARS, "_")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.')
                .trim()
                .take(MAX_FILENAME_LENGTH)
                .trimEnd('.', ' ')
        return cleaned.ifEmpty { fallback }
    }

    /** Validates all track drafts and returns a map of draft ID to its first validation error. */
    fun validateSegments(
        drafts: List<SplitTrackDraft>,
        totalDurationMs: Long,
    ): Map<Long, ValidationError> {
        val errors = linkedMapOf<Long, ValidationError>()
        val seenFileNames = mutableMapOf<String, Long>()

        for (draft in drafts) {
            val normalizedName = draft.fileName.trim()
            val error =
                when {
                    draft.startMs < 0L || draft.endMs <= draft.startMs -> ValidationError.INVALID_RANGE
                    totalDurationMs > 0L && draft.endMs > totalDurationMs + 1000L ->
                        ValidationError.EXCEEDS_DURATION
                    draft.title.isBlank() -> ValidationError.EMPTY_TITLE
                    normalizedName.isEmpty() -> ValidationError.EMPTY_FILENAME
                    else -> {
                        val key = sanitizeFileName(normalizedName, "").lowercase(Locale.ROOT)
                        if (key.isEmpty()) {
                            ValidationError.EMPTY_FILENAME
                        } else if (seenFileNames.containsKey(key)) {
                            ValidationError.DUPLICATE_FILENAME
                        } else {
                            seenFileNames[key] = draft.id
                            null
                        }
                    }
                }
            if (error != null) {
                errors[draft.id] = error
            }
        }
        return errors
    }
}
