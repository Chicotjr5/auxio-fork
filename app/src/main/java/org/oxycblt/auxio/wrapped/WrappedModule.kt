/*
 * Copyright (c) 2026 Auxio Project
 * WrappedModule.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.oxycblt.auxio.wrapped.data.ListeningHistoryDatabase
import org.oxycblt.auxio.wrapped.data.ListeningHistoryRepository
import org.oxycblt.auxio.wrapped.data.ListeningHistoryRepositoryImpl
import org.oxycblt.auxio.wrapped.data.WrappedSettings
import org.oxycblt.auxio.wrapped.data.WrappedSettingsImpl

@Module
@InstallIn(SingletonComponent::class)
interface WrappedModule {
    @Binds
    @Singleton
    fun historyRepository(impl: ListeningHistoryRepositoryImpl): ListeningHistoryRepository

    @Binds @Singleton fun wrappedSettings(impl: WrappedSettingsImpl): WrappedSettings
}

@Module
@InstallIn(SingletonComponent::class)
class WrappedRoomModule {
    @Singleton
    @Provides
    fun listeningHistoryDatabase(@ApplicationContext context: Context): ListeningHistoryDatabase =
        Room.databaseBuilder(
                context.applicationContext,
                ListeningHistoryDatabase::class.java,
                "listening_history.db",
            )
            .addMigrations(ListeningHistoryDatabase.MIGRATION_1_2)
            .build()

    @Provides
    fun listeningHistoryDao(database: ListeningHistoryDatabase) = database.listeningHistoryDao()
}
