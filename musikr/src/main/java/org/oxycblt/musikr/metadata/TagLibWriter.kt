/*
 * Copyright (c) 2026 Auxio Project
 * TagLibWriter.kt is part of Auxio.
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

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream

/** Writes basic audio metadata tags (title, artist, album, genre) via TagLib and SAF/MediaStore. */
object TagLibWriter {
    fun writeTags(
        context: Context,
        uri: Uri,
        displayName: String?,
        title: String,
        artist: String,
        album: String,
        genre: String,
    ): Boolean {
        val ext =
            displayName
                ?.substringAfterLast('.', "")
                ?.takeIf { it.isNotBlank() && it.length <= 10 }
                ?.let { ".$it" } ?: ".bin"
        val tempFile = File.createTempFile("auxio_tag_", ext, context.cacheDir)
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return false
            inputStream.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }

            if (!TagLibJNI.writeTags(tempFile.absolutePath, title, artist, album, genre)) {
                return false
            }

            val pfd = openWritableDescriptor(context, uri) ?: return false
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { output ->
                    val written = tempFile.inputStream().use { input -> input.copyTo(output) }
                    output.flush()
                    try {
                        output.channel.truncate(written)
                    } catch (_: Exception) {
                        // Some non-seekable streams may not support truncate; best effort.
                    }
                    try {
                        descriptor.fileDescriptor.sync()
                    } catch (_: Exception) {}
                }
            }
            return true
        } finally {
            tempFile.delete()
        }
    }

    /** Writes audio metadata tags and optional cover art directly to a local file (.opus/.m4a). */
    fun writeFileMetadataWithCover(
        file: File,
        title: String,
        artist: String,
        album: String,
        genre: String = "",
        trackNumber: Int = 0,
        coverBytes: ByteArray? = null,
        coverMime: String? = null,
    ): Boolean =
        TagLibJNI.writeMetadataWithCover(
            filePath = file.absolutePath,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            trackNumber = trackNumber,
            coverBytes = coverBytes,
            coverMime = coverMime,
        )

    private fun openWritableDescriptor(context: Context, uri: Uri): ParcelFileDescriptor? {
        val resolver = context.contentResolver
        for (mode in arrayOf("rwt", "wt", "rw", "w")) {
            try {
                return resolver.openFileDescriptor(uri, mode)
            } catch (e: SecurityException) {
                throw e
            } catch (_: IllegalArgumentException) {
                // Mode unsupported by provider; try next fallback.
            }
        }
        return null
    }
}
