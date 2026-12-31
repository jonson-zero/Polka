/*
 * Copyright (c) 2026 Auxio Project
 * RatingsDatabase.kt is part of Auxio.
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

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import org.json.JSONArray

@Database(entities = [SongRating::class, ExchangeState::class], version = 1)
@TypeConverters(RatingsDatabase.Converters::class)
abstract class RatingsDatabase : RoomDatabase() {
    abstract fun ratingsDao(): RatingsDao

    class Converters {
        @TypeConverter fun fromList(list: List<String>) = JSONArray(list).toString()

        @TypeConverter
        fun toList(text: String) =
            JSONArray(text).let { array -> (0 until array.length()).map { array.getString(it) } }
    }
}

@Dao
interface RatingsDao {
    @Query("SELECT * FROM SongRating") suspend fun getRatings(): List<SongRating>

    @Query("SELECT * FROM ExchangeState WHERE id = 0") suspend fun getState(): ExchangeState?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(rating: SongRating)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putState(state: ExchangeState)

    @Insert suspend fun insertAll(ratings: List<SongRating>)

    @Query("DELETE FROM SongRating") suspend fun clear()

    @Transaction
    suspend fun replaceAll(ratings: List<SongRating>, state: ExchangeState) {
        clear()
        insertAll(ratings)
        putState(state)
    }
}

/**
 * @param rating From 0 to 10. Removed ratings stay as 0, so that the removal is exported too.
 * @param ratedAtMs When the song was rated here, 0 if the rating was imported.
 * @param imported The rating this song had in the last imported file.
 * @param isEdited Whether the song was rated here after the last import.
 */
@Entity
data class SongRating(
    @PrimaryKey val path: String,
    val title: String,
    val artists: List<String>,
    val rating: Int,
    val ratedAtMs: Long = 0,
    val imported: Int = 0,
    val isEdited: Boolean = false,
) {
    val track
        get() = RatedTrack(path, title, artists)
}

/** @param importedHash The contents of the last imported file. */
@Entity data class ExchangeState(@PrimaryKey val id: Int = 0, val importedHash: String)
