/*
 * Copyright (c) 2026 Auxio Project
 * ListeningHistoryRepository.kt is part of Auxio.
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

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import org.oxycblt.musikr.Music
import timber.log.Timber as L

interface ListeningHistoryRepository {
    suspend fun recordEvent(event: ListeningEvent)

    suspend fun recordEvents(events: List<ListeningEvent>)

    fun observeInRange(startMs: Long, endMs: Long): Flow<List<ListeningEvent>>

    fun observeFirstEventMs(): Flow<Long?>

    suspend fun getAllEvents(): List<ListeningEvent>

    fun observeRecent(limit: Int = 50): Flow<List<ListeningEvent>>

    suspend fun deleteEvent(id: Long)

    suspend fun clearAll()

    fun observeAllSongStats(): Flow<List<SongPlayStats>>

    fun observeSongStats(songUid: Music.UID): Flow<SongPlayStats?>

    fun observeAllSkipCounts(): Flow<List<SongSkipCount>>

    fun observeSongSkipCount(songUid: Music.UID): Flow<Int>

    suspend fun getDeduplicationKeys(): List<EventDedupKey>
}

class ListeningHistoryRepositoryImpl @Inject constructor(private val dao: ListeningHistoryDao) :
    ListeningHistoryRepository {
    override suspend fun recordEvent(event: ListeningEvent) {
        try {
            dao.insert(event)
        } catch (e: Exception) {
            L.e("Unable to record listening event")
            L.e(e.stackTraceToString())
        }
    }

    override suspend fun recordEvents(events: List<ListeningEvent>) {
        if (events.isEmpty()) return
        try {
            dao.insertAll(events)
        } catch (e: Exception) {
            L.e("Unable to record listening events")
            L.e(e.stackTraceToString())
        }
    }

    override fun observeInRange(startMs: Long, endMs: Long): Flow<List<ListeningEvent>> =
        dao.observeInRange(startMs, endMs).catch { e ->
            L.e("Unable to observe listening events")
            L.e(e.stackTraceToString())
            emit(emptyList())
        }

    override fun observeFirstEventMs(): Flow<Long?> =
        dao.observeFirstEventMs().catch { e ->
            L.e("Unable to observe first listening event timestamp")
            L.e(e.stackTraceToString())
            emit(null)
        }

    override suspend fun getAllEvents(): List<ListeningEvent> =
        try {
            dao.getAll()
        } catch (e: Exception) {
            L.e("Unable to read all listening events")
            L.e(e.stackTraceToString())
            emptyList()
        }

    override fun observeRecent(limit: Int): Flow<List<ListeningEvent>> =
        dao.observeRecent(limit).catch { e ->
            L.e("Unable to observe recent listening events")
            L.e(e.stackTraceToString())
            emit(emptyList())
        }

    override suspend fun deleteEvent(id: Long) {
        try {
            dao.deleteById(id)
        } catch (e: Exception) {
            L.e("Unable to delete listening event $id")
            L.e(e.stackTraceToString())
        }
    }

    override suspend fun clearAll() {
        try {
            dao.deleteAll()
        } catch (e: Exception) {
            L.e("Unable to clear listening history")
            L.e(e.stackTraceToString())
        }
    }

    override fun observeAllSongStats(): Flow<List<SongPlayStats>> =
        dao.observeAllSongStats().catch { e ->
            L.e("Unable to observe song play stats")
            L.e(e.stackTraceToString())
            emit(emptyList())
        }

    override fun observeSongStats(songUid: Music.UID): Flow<SongPlayStats?> =
        dao.observeSongStats(songUid).catch { e ->
            L.e("Unable to observe play stats for $songUid")
            L.e(e.stackTraceToString())
            emit(null)
        }

    override fun observeAllSkipCounts(): Flow<List<SongSkipCount>> =
        dao.observeAllSkipCounts().catch { e ->
            L.e("Unable to observe song skip counts")
            L.e(e.stackTraceToString())
            emit(emptyList())
        }

    override fun observeSongSkipCount(songUid: Music.UID): Flow<Int> =
        dao.observeSongSkipCount(songUid).catch { e ->
            L.e("Unable to observe skip count for $songUid")
            L.e(e.stackTraceToString())
            emit(0)
        }

    override suspend fun getDeduplicationKeys(): List<EventDedupKey> =
        try {
            dao.getDeduplicationKeys()
        } catch (e: Exception) {
            L.e("Unable to load deduplication keys")
            L.e(e.stackTraceToString())
            emptyList()
        }
}
