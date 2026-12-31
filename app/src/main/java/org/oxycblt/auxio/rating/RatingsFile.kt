/*
 * Copyright (c) 2026 Auxio Project
 * RatingsFile.kt is part of Auxio.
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

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The format that ratings are imported and exported in. */
object RatingsFile {
    const val MAX_RATING = 10

    private const val VERSION = 1
    private const val KEY_VERSION = "version"
    private const val KEY_DATE = "lastBackupDate"
    private const val KEY_RATINGS = "ratings"
    private const val KEY_PATH = "trackPath"
    private const val KEY_RATING = "rating"
    private const val KEY_ARTIST = "artist"
    private const val KEY_ARTISTS = "artists"
    private const val KEY_TITLE = "title"
    private const val KEY_RATED_AT = "ratedAt"
    private const val KEY_IMPORTED = "imported"

    /** @throws JSONException If the text is not a complete ratings file. */
    fun parse(text: String): List<SongRating> {
        val array = JSONObject(text).getJSONArray(KEY_RATINGS)
        return (0 until array.length())
            .map { array.getJSONObject(it).toRating() }
            .distinctBy { it.path }
    }

    /**
     * Gives the same text for the same ratings, so that an outdated file can be told by comparing.
     *
     * @param library Used to find out what the music folder is called where the ratings came from.
     */
    fun format(ratings: List<SongRating>, library: List<RatedTrack>): String {
        val folders = MusicFolders(library, ratings.map { it.track })
        val array = JSONArray()
        for (rating in ratings.sortedBy { it.path }) {
            array.put(rating.toJson(folders.translate(rating.path)))
        }
        return JSONObject()
            .put(KEY_VERSION, VERSION)
            .put(KEY_DATE, ratings.maxOfOrNull { it.ratedAtMs } ?: 0)
            .put(KEY_RATINGS, array)
            .toString(2)
    }

    private fun JSONObject.toRating() =
        SongRating(
            path = getString(KEY_PATH),
            title = optString(KEY_TITLE),
            artists =
                optJSONArray(KEY_ARTISTS)?.let { array ->
                    (0 until array.length()).map { array.optString(it) }
                } ?: listOf(optString(KEY_ARTIST)),
            rating = optInt(KEY_RATING).coerceIn(0, MAX_RATING),
            ratedAtMs = optLong(KEY_RATED_AT),
            imported = optInt(KEY_IMPORTED).coerceIn(0, MAX_RATING),
        )

    private fun SongRating.toJson(path: String) =
        JSONObject()
            .put(KEY_PATH, path)
            .put(KEY_TITLE, title)
            .put(KEY_ARTIST, artists.firstOrNull().orEmpty())
            .put(KEY_ARTISTS, JSONArray(artists))
            .put(KEY_RATING, rating)
            .put(KEY_RATED_AT, ratedAtMs)
            .put(KEY_IMPORTED, imported)
}

/** Finds out which folder of the other device holds the same music as a folder here. */
private class MusicFolders(library: List<RatedTrack>, remote: List<RatedTrack>) {
    private val roots =
        matchTracks(library, remote)
            .mapNotNull { (l, r) -> rootsOf(library[l].path, remote[r].path) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }

    fun translate(path: String): String {
        val (local, remote) = roots.find { path.startsWith(it.first + "/") } ?: return path
        return remote + path.removePrefix(local).replace('/', remote.pathSeparator)
    }

    private fun rootsOf(local: String, remote: String): Pair<String, String>? {
        val common = commonSuffix(local.pathParts(), remote.pathParts())
        if (common < 2 || local == remote) {
            return null
        }
        val separator = remote.pathSeparator
        return local.split('/').dropLast(common).joinToString("/") to
            remote.split(separator).dropLast(common).joinToString("$separator")
    }
}
