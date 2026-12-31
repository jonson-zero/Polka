/*
 * Copyright (c) 2026 Auxio Project
 * RatingsMerge.kt is part of Auxio.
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

/**
 * Applies what has changed in [file] since the last import. If a song was also rated here in the
 * meantime, the rating from here is kept. Songs missing from the file keep their ratings too, since
 * they may just be missing on the other device.
 */
fun importRatings(
    ratings: List<SongRating>,
    file: List<SongRating>,
    library: List<RatedTrack>,
): List<SongRating> {
    val pairs = matchRatings(ratings.map { it.track }, file.map { it.track }, library)
    val updated = ratings.mapIndexed { i, old ->
        val new = pairs[i]?.let { file[it].rating } ?: return@mapIndexed old.copy(isEdited = false)
        if (new == old.imported || old.isEdited) {
            old.copy(imported = new, isEdited = false)
        } else {
            old.copy(rating = new, ratedAtMs = 0, imported = new)
        }
    }
    return updated +
        file
            .without(pairs.values, ratings)
            .filter { it.rating > 0 }
            .map {
                it.copy(ratedAtMs = 0, imported = it.rating)
            }
}

/** Brings back the ratings from an exported [file] that are not known here. */
fun restoreRatings(
    ratings: List<SongRating>,
    file: List<SongRating>,
    library: List<RatedTrack>,
): List<SongRating> {
    val pairs = matchRatings(ratings.map { it.track }, file.map { it.track }, library)
    return ratings + file.without(pairs.values, ratings)
}

private fun List<SongRating>.without(
    indices: Collection<Int>,
    ratings: List<SongRating>,
): List<SongRating> {
    val used = indices.toSet()
    val paths = ratings.mapTo(HashSet()) { it.path }
    return filterIndexed { i, rating -> i !in used && rating.path !in paths }
}
