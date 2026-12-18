/*
 * Copyright (c) 2026 Auxio Project
 * ListeningHistoryDatabase.kt is part of Auxio.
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

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.oxycblt.musikr.Music

/**
 * Dedicated Room database storing local listening history for the Wrapped feature. Kept separate
 * from PersistenceDatabase so queue schema changes never wipe listening statistics.
 */
@Database(entities = [ListeningEvent::class], version = 2, exportSchema = false)
@TypeConverters(Music.UID.TypeConverters::class)
abstract class ListeningHistoryDatabase : RoomDatabase() {
    abstract fun listeningHistoryDao(): ListeningHistoryDao

    companion object {
        val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE listening_events ADD COLUMN skipped INTEGER NOT NULL DEFAULT 0",
                    )
                }
            }
    }
}

@Entity(
    tableName = "listening_events",
    indices = [Index(value = ["playedAtMs"]), Index(value = ["songUid"])],
)
data class ListeningEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val songUid: Music.UID,
    val playedAtMs: Long,
    val listenedMs: Long,
    val countedPlay: Boolean,
    val songTitleSnapshot: String,
    val artistNameSnapshot: String,
    val albumNameSnapshot: String,
    val skipped: Boolean = false,
)

@Dao
interface ListeningHistoryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(event: ListeningEvent)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(events: List<ListeningEvent>)

    @Query(
        "SELECT * FROM listening_events WHERE playedAtMs >= :startMs AND playedAtMs < :endMs ORDER BY playedAtMs ASC",
    )
    fun observeInRange(startMs: Long, endMs: Long): Flow<List<ListeningEvent>>

    @Query("SELECT * FROM listening_events ORDER BY playedAtMs ASC")
    suspend fun getAll(): List<ListeningEvent>

    @Query(
        "SELECT * FROM listening_events WHERE listenedMs > 0 ORDER BY playedAtMs DESC LIMIT :limit",
    )
    fun observeRecent(limit: Int): Flow<List<ListeningEvent>>

    @Query("DELETE FROM listening_events WHERE id = :id") suspend fun deleteById(id: Long)

    @Query("DELETE FROM listening_events") suspend fun deleteAll()

    @Query(
        "SELECT songUid, SUM(CASE WHEN countedPlay THEN 1 ELSE 0 END) AS playCount, MAX(playedAtMs) AS lastPlayedAtMs, SUM(listenedMs) AS totalListenedMs FROM listening_events WHERE listenedMs > 0 GROUP BY songUid",
    )
    fun observeAllSongStats(): Flow<List<SongPlayStats>>

    @Query(
        "SELECT songUid, SUM(CASE WHEN countedPlay THEN 1 ELSE 0 END) AS playCount, MAX(playedAtMs) AS lastPlayedAtMs, SUM(listenedMs) AS totalListenedMs FROM listening_events WHERE songUid = :songUid AND listenedMs > 0 GROUP BY songUid",
    )
    fun observeSongStats(songUid: Music.UID): Flow<SongPlayStats?>

    @Query(
        "SELECT songUid, COUNT(*) AS skipCount FROM listening_events WHERE skipped = 1 GROUP BY songUid",
    )
    fun observeAllSkipCounts(): Flow<List<SongSkipCount>>

    @Query(
        "SELECT COUNT(*) FROM listening_events WHERE songUid = :songUid AND skipped = 1",
    )
    fun observeSongSkipCount(songUid: Music.UID): Flow<Int>

    @Query("SELECT playedAtMs, songUid, listenedMs FROM listening_events")
    suspend fun getDeduplicationKeys(): List<EventDedupKey>

    @Query("SELECT MIN(playedAtMs) FROM listening_events") fun observeFirstEventMs(): Flow<Long?>
}

data class SongPlayStats(
    val songUid: Music.UID,
    val playCount: Int,
    val lastPlayedAtMs: Long,
    val totalListenedMs: Long,
)

data class SongSkipCount(
    val songUid: Music.UID,
    val skipCount: Int,
)

data class EventDedupKey(
    val playedAtMs: Long,
    val songUid: Music.UID,
    val listenedMs: Long,
)
