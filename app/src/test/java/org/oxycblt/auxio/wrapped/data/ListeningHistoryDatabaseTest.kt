/*
 * Copyright (c) 2026 Auxio Project
 * ListeningHistoryDatabaseTest.kt is part of Auxio.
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

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.oxycblt.auxio.wrapped.WrappedTestFixtures
import org.oxycblt.musikr.Music
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class ListeningHistoryDatabaseTest {
    @Test
    fun migration_1_to_2_preservesDataAndDefaultsSkippedToFalse() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test-listening-history-migration.db"
        context.deleteDatabase(dbName)

        val songUid = WrappedTestFixtures.uid('s')
        val serializedUid = Music.UID.TypeConverters.fromMusicUID(songUid)

        val v1Callback =
            object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `listening_events` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `songUid` TEXT NOT NULL,
                            `playedAtMs` INTEGER NOT NULL,
                            `listenedMs` INTEGER NOT NULL,
                            `countedPlay` INTEGER NOT NULL,
                            `songTitleSnapshot` TEXT NOT NULL,
                            `artistNameSnapshot` TEXT NOT NULL,
                            `albumNameSnapshot` TEXT NOT NULL
                        )
                        """
                            .trimIndent(),
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_listening_events_playedAtMs` ON `listening_events` (`playedAtMs`)",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_listening_events_songUid` ON `listening_events` (`songUid`)",
                    )
                }

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int,
                ) = Unit
            }

        val helper =
            FrameworkSQLiteOpenHelperFactory()
                .create(
                    SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(dbName)
                        .callback(v1Callback)
                        .build(),
                )
        try {
            helper.writableDatabase.use { sqlDb ->
                sqlDb.execSQL(
                    """
                    INSERT INTO `listening_events` (
                        `songUid`, `playedAtMs`, `listenedMs`, `countedPlay`,
                        `songTitleSnapshot`, `artistNameSnapshot`, `albumNameSnapshot`
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """
                        .trimIndent(),
                    arrayOf<Any>(
                        serializedUid ?: error("Unexpected null serialized UID"),
                        1_700_000_000_000L,
                        45_000L,
                        1,
                        "Legacy Song",
                        "Legacy Artist",
                        "Legacy Album",
                    ),
                )
            }
        } finally {
            helper.close()
        }

        val migratedDb =
            Room.databaseBuilder(context, ListeningHistoryDatabase::class.java, dbName)
                .addMigrations(ListeningHistoryDatabase.MIGRATION_1_2)
                .allowMainThreadQueries()
                .build()
        try {
            val dao = migratedDb.listeningHistoryDao()
            val existing = dao.getAll()
            assertEquals(1, existing.size)
            assertEquals(songUid, existing.first().songUid)
            assertEquals(45_000L, existing.first().listenedMs)
            assertTrue(existing.first().countedPlay)
            assertFalse(existing.first().skipped)

            dao.insert(
                ListeningEvent(
                    songUid = songUid,
                    playedAtMs = 1_700_000_010_000L,
                    listenedMs = 0L,
                    countedPlay = false,
                    songTitleSnapshot = "Legacy Song",
                    artistNameSnapshot = "Legacy Artist",
                    albumNameSnapshot = "Legacy Album",
                    skipped = true,
                ),
            )
            val afterInsert = dao.getAll()
            assertEquals(2, afterInsert.size)
            assertTrue(afterInsert.last().skipped)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun dao_statsAndRecentExcludeSkipOnlyRows_whileFirstEventIncludesThem() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db =
            Room.inMemoryDatabaseBuilder(context, ListeningHistoryDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        try {
            val dao = db.listeningHistoryDao()
            val songA = WrappedTestFixtures.uid('s')
            val songB = WrappedTestFixtures.uid('s')

            dao.insertAll(
                listOf(
                    ListeningEvent(
                        songUid = songA,
                        playedAtMs = 1000L,
                        listenedMs = 0L,
                        countedPlay = false,
                        songTitleSnapshot = "Song A",
                        artistNameSnapshot = "Artist A",
                        albumNameSnapshot = "Album A",
                        skipped = true,
                    ),
                    ListeningEvent(
                        songUid = songA,
                        playedAtMs = 2000L,
                        listenedMs = 60_000L,
                        countedPlay = true,
                        songTitleSnapshot = "Song A",
                        artistNameSnapshot = "Artist A",
                        albumNameSnapshot = "Album A",
                        skipped = false,
                    ),
                    ListeningEvent(
                        songUid = songA,
                        playedAtMs = 3000L,
                        listenedMs = 0L,
                        countedPlay = false,
                        songTitleSnapshot = "Song A",
                        artistNameSnapshot = "Artist A",
                        albumNameSnapshot = "Album A",
                        skipped = true,
                    ),
                    ListeningEvent(
                        songUid = songB,
                        playedAtMs = 4000L,
                        listenedMs = 0L,
                        countedPlay = false,
                        songTitleSnapshot = "Song B",
                        artistNameSnapshot = "Artist B",
                        albumNameSnapshot = "Album B",
                        skipped = true,
                    ),
                ),
            )

            val statsA = dao.observeSongStats(songA).first()
            assertEquals(1, statsA?.playCount)
            assertEquals(60_000L, statsA?.totalListenedMs)
            assertEquals(2000L, statsA?.lastPlayedAtMs)

            assertNull(dao.observeSongStats(songB).first())

            val allStats = dao.observeAllSongStats().first()
            assertEquals(1, allStats.size)
            assertEquals(songA, allStats.first().songUid)

            val recent = dao.observeRecent(10).first()
            assertEquals(1, recent.size)
            assertEquals(60_000L, recent.first().listenedMs)

            val inRange = dao.observeInRange(0L, 5000L).first()
            assertEquals(4, inRange.size)

            assertEquals(1000L, dao.observeFirstEventMs().first())
            assertEquals(2, dao.observeSongSkipCount(songA).first())
            assertEquals(1, dao.observeSongSkipCount(songB).first())
            val allSkips =
                dao.observeAllSkipCounts().first().associate { it.songUid to it.skipCount }
            assertEquals(mapOf(songA to 2, songB to 1), allSkips)
        } finally {
            db.close()
        }
    }
}
