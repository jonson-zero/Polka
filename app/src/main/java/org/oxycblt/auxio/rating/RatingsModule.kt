/*
 * Copyright (c) 2026 Auxio Project
 * RatingsModule.kt is part of Auxio.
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
 
package org.oxycblt.auxio.rating

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface RatingsModule {
    @Binds fun ratingsRepository(impl: RatingsRepositoryImpl): RatingsRepository
}

@Module
@InstallIn(SingletonComponent::class)
class RatingsDatabaseModule {
    @Singleton
    @Provides
    fun database(@ApplicationContext context: Context) =
        Room.databaseBuilder(context, RatingsDatabase::class.java, "song_ratings.db")
            // Unlike the default, this doesn't lose the last ratings if the device shuts down.
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

    @Provides fun ratingsDao(database: RatingsDatabase) = database.ratingsDao()
}
