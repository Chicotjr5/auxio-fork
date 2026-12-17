/*
 * Copyright (c) 2026 Auxio Project
 * FolderTreeBuilder.kt is part of Auxio.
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
 
package org.oxycblt.auxio.folders

import org.oxycblt.musikr.fs.Volume

data class FolderLocation(val volumeKey: String, val segments: List<String>)

data class SongEntry<T>(
    val item: T,
    val volumeKey: String,
    val volumeLabel: String,
    val segments: List<String>,
    val sortKey: String,
)

data class FolderNode<T>(
    val name: String,
    val location: FolderLocation,
    val subfolderCount: Int,
    val totalSongCount: Int,
    val previewItems: List<T>,
    val allItems: List<T>,
)

data class FolderViewState<T>(
    val currentLocation: FolderLocation?,
    val rootLocation: FolderLocation?,
    val breadcrumb: String,
    val canNavigateUp: Boolean,
    val folders: List<FolderNode<T>>,
    val directSongs: List<T>,
    val allSongsRecursive: List<T>,
)

object FolderTreeBuilder {
    fun <T> computeRoot(entries: List<SongEntry<T>>): FolderLocation? {
        if (entries.isEmpty()) return null
        val volumeKeys = entries.mapTo(HashSet()) { it.volumeKey }
        if (volumeKeys.size > 1) return null
        val volumeKey = volumeKeys.first()
        var prefix = entries.first().segments
        for (i in 1 until entries.size) {
            val segs = entries[i].segments
            val maxLen = minOf(prefix.size, segs.size)
            var common = 0
            while (common < maxLen && prefix[common] == segs[common]) {
                common++
            }
            if (common < prefix.size) {
                prefix = prefix.subList(0, common)
            }
            if (prefix.isEmpty()) break
        }
        return FolderLocation(volumeKey, prefix)
    }

    fun <T> build(
        entries: List<SongEntry<T>>,
        requested: FolderLocation?,
        storageLabel: String,
    ): FolderViewState<T> {
        if (entries.isEmpty()) {
            return FolderViewState(
                currentLocation = null,
                rootLocation = null,
                breadcrumb = storageLabel,
                canNavigateUp = false,
                folders = emptyList(),
                directSongs = emptyList(),
                allSongsRecursive = emptyList(),
            )
        }

        val root = computeRoot(entries)
        val current =
            if (requested != null && hasEntriesInSubtree(entries, requested)) {
                requested
            } else {
                root
            }

        if (current == null) {
            val byVolume = entries.groupBy { it.volumeKey }
            val volumeFolders =
                byVolume.entries
                    .map { (volKey, volEntries) ->
                        val sorted = sortEntriesRecursive(volEntries)
                        val label = volEntries.first().volumeLabel
                        val subfolderNames =
                            volEntries.mapNotNullTo(HashSet()) { it.segments.firstOrNull() }
                        FolderNode(
                            name = label,
                            location = FolderLocation(volKey, emptyList()),
                            subfolderCount = subfolderNames.size,
                            totalSongCount = sorted.size,
                            previewItems = sorted.take(4),
                            allItems = sorted,
                        )
                    }
                    .sortedBy { it.name.lowercase() }
            return FolderViewState(
                currentLocation = null,
                rootLocation = null,
                breadcrumb = storageLabel,
                canNavigateUp = false,
                folders = volumeFolders,
                directSongs = emptyList(),
                allSongsRecursive = sortEntriesRecursive(entries),
            )
        }

        val inSubtree = entries.filter {
            it.volumeKey == current.volumeKey &&
                it.segments.size >= current.segments.size &&
                it.segments.take(current.segments.size) == current.segments
        }
        val depth = current.segments.size
        val directSongs =
            inSubtree.filter { it.segments.size == depth }.sortedBy { it.sortKey }.map { it.item }

        val folders =
            inSubtree
                .filter { it.segments.size > depth }
                .groupBy { it.segments[depth] }
                .entries
                .map { (childName, childEntries) ->
                    val sorted = sortEntriesRecursive(childEntries)
                    val childSubfolders =
                        childEntries.mapNotNullTo(HashSet()) { it.segments.getOrNull(depth + 1) }
                    FolderNode(
                        name = childName,
                        location = FolderLocation(current.volumeKey, current.segments + childName),
                        subfolderCount = childSubfolders.size,
                        totalSongCount = sorted.size,
                        previewItems = sorted.take(4),
                        allItems = sorted,
                    )
                }
                .sortedBy { it.name.lowercase() }

        val volumeLabel = inSubtree.firstOrNull()?.volumeLabel ?: storageLabel
        val breadcrumb =
            if (current.segments.isEmpty()) {
                volumeLabel
            } else {
                current.segments.joinToString(" / ")
            }

        return FolderViewState(
            currentLocation = current,
            rootLocation = root,
            breadcrumb = breadcrumb,
            canNavigateUp = current != root,
            folders = folders,
            directSongs = directSongs,
            allSongsRecursive = sortEntriesRecursive(inSubtree),
        )
    }

    fun navigateUp(current: FolderLocation?, root: FolderLocation?): FolderLocation? {
        if (current == null || current == root) return root
        if (current.segments.isEmpty()) return null
        return FolderLocation(current.volumeKey, current.segments.dropLast(1))
    }

    private fun <T> hasEntriesInSubtree(
        entries: List<SongEntry<T>>,
        location: FolderLocation,
    ): Boolean = entries.any {
        it.volumeKey == location.volumeKey &&
            it.segments.size >= location.segments.size &&
            it.segments.take(location.segments.size) == location.segments
    }

    private fun <T> sortEntriesRecursive(entries: List<SongEntry<T>>): List<T> =
        entries
            .sortedWith(
                compareBy<SongEntry<T>> { it.segments.joinToString("/") }.thenBy { it.sortKey },
            )
            .map { it.item }
}

fun Volume.stableKey(): String =
    when (this) {
        is Volume.Internal -> "internal"
        is Volume.External -> "external:${id ?: ""}"
        is Volume.ThirdParty -> "third:$uri"
    }
