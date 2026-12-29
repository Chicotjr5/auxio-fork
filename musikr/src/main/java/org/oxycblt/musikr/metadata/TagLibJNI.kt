/*
 * Copyright (c) 2024 Auxio Project
 * TagLibJNI.kt is part of Auxio.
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
 
package org.oxycblt.musikr.metadata

import java.io.FileInputStream
import org.oxycblt.musikr.fs.File

internal object TagLibJNI {
    private const val MAX_COVER_BYTES = 10 * 1024 * 1024

    init {
        System.loadLibrary("tagJNI")
    }

    /**
     * Open a file and extract a tag.
     *
     * Note: This method is blocking and should be handled as such if calling from a coroutine.
     */
    fun open(deviceFile: File, fis: FileInputStream): MetadataResult {
        val inputStream = NativeInputStream(deviceFile, fis)
        val tag = openNative(inputStream)
        inputStream.close()
        return tag
    }

    fun writeTags(
        filePath: String,
        title: String?,
        artist: String?,
        album: String?,
        genre: String?,
    ): Boolean = writeTagsNative(filePath, title, artist, album, genre)

    fun writeMetadataWithCover(
        filePath: String,
        title: String?,
        artist: String?,
        album: String?,
        genre: String?,
        trackNumber: Int,
        coverBytes: ByteArray?,
        coverMime: String?,
    ): Boolean {
        val safeCoverBytes = coverBytes?.takeIf { it.isNotEmpty() && it.size <= MAX_COVER_BYTES }
        val safeCoverMime = if (safeCoverBytes != null) coverMime else null
        return writeMetadataWithCoverNative(
            filePath,
            title,
            artist,
            album,
            genre,
            trackNumber,
            safeCoverBytes,
            safeCoverMime,
        )
    }

    private external fun openNative(inputStream: NativeInputStream): MetadataResult

    private external fun writeTagsNative(
        filePath: String,
        title: String?,
        artist: String?,
        album: String?,
        genre: String?,
    ): Boolean

    private external fun writeMetadataWithCoverNative(
        filePath: String,
        title: String?,
        artist: String?,
        album: String?,
        genre: String?,
        trackNumber: Int,
        coverBytes: ByteArray?,
        coverMime: String?,
    ): Boolean
}
