/*
 * Copyright (c) 2026 Auxio Project
 * RatingsTest.kt is part of Auxio.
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingsTest {
    private val pc = "/home/me/Музыка"
    private val phone = "/storage/emulated/0/Music"
    private val first = track(phone, "Band/One/01.mp3", "First", "Band", "Guest")
    private val second = track(phone, "Band/Two/01.mp3", "Second", "Band")
    private val new = track(phone, "New/Album/x.mp3", "X", "New")
    private val library = listOf(first, second, new)

    private inner class Phone(val songs: List<RatedTrack> = library) {
        var ratings = emptyList<SongRating>()
        var now = 100L

        fun rate(track: RatedTrack, rating: Int) {
            val index = matchTracks(songs, ratings.map { it.track })[songs.indexOf(track)]
            val old = index?.let { ratings[it] }
            val row = old ?: SongRating(track.path, track.title, track.artists, 0)
            ratings =
                ratings.filter { it !== old } +
                    row.copy(rating = rating, ratedAtMs = now++, isEdited = true)
        }

        fun import(vararg entries: String) {
            ratings = importRatings(ratings, RatingsFile.parse(file(*entries)), songs)
        }

        fun export() = RatingsFile.format(ratings, songs)

        fun ratingOf(track: RatedTrack) =
            matchTracks(songs, ratings.map { it.track })[songs.indexOf(track)]?.let {
                ratings[it].rating
            } ?: 0

        fun all() = songs.map(::ratingOf)
    }

    private fun track(root: String, path: String, title: String, vararg artists: String) =
        RatedTrack("$root/$path", title, artists.toList())

    private fun entry(track: RatedTrack, rating: Int) =
        JSONObject()
            .put("trackPath", track.path.replace(phone, pc))
            .put("rating", rating)
            .put("artist", track.artists.first())
            .put("artists", JSONArray(track.artists))
            .put("title", track.title)
            .toString()

    private fun file(vararg entries: String) =
        """{"version": 1, "lastBackupDate": 5, "ratings": [${entries.joinToString()}]}"""

    @Test
    fun import_takesRatings() {
        val phone = Phone()
        phone.import(entry(first, 9), entry(second, 4))
        assertEquals(listOf(9, 4, 0), phone.all())
    }

    @Test
    fun import_sameFileAgain_keepsRatingsFromHere() {
        val phone = Phone()
        phone.import(entry(first, 6), entry(second, 4))
        phone.rate(first, 8)
        phone.rate(second, 0)
        phone.rate(new, 7)
        repeat(2) { phone.import(entry(first, 6), entry(second, 4)) }
        assertEquals(listOf(8, 0, 7), phone.all())
    }

    @Test
    fun import_changedThere_isTaken() {
        val phone = Phone()
        phone.import(entry(first, 6), entry(second, 4))
        phone.rate(new, 7)
        phone.import(entry(first, 10), entry(second, 0))
        assertEquals(listOf(10, 0, 7), phone.all())
    }

    @Test
    fun import_changedOnBoth_keepsRatingFromHereOnce() {
        val phone = Phone()
        phone.import(entry(first, 6))
        phone.rate(first, 8)
        phone.import(entry(first, 3))
        assertEquals(8, phone.ratingOf(first))
        phone.import(entry(first, 2))
        assertEquals(2, phone.ratingOf(first))
    }

    @Test
    fun import_acceptedThereAndChangedBack_isTaken() {
        val phone = Phone()
        phone.import(entry(first, 6))
        phone.rate(first, 8)
        phone.import(entry(first, 8))
        phone.import(entry(first, 6))
        assertEquals(6, phone.ratingOf(first))
    }

    @Test
    fun import_missingInFile_keepsRating() {
        val phone = Phone()
        phone.import(entry(first, 6))
        phone.import()
        assertEquals(6, phone.ratingOf(first))
    }

    @Test
    fun import_versionsOfOneSong_haveOwnRatings() {
        val original = track(phone, "Band/(2008) Five/16.mp3", "Cashier", "Band")
        val reissue = track(phone, "Band/(2013) Five/05.mp3", "Cashier", "Band")
        val phone = Phone(listOf(original, reissue))
        phone.rate(reissue, 8)
        phone.import(entry(original, 3))
        assertEquals(listOf(3, 8), phone.all())
    }

    @Test
    fun export_marksWhatWasRatedHere() {
        val phone = Phone()
        phone.import(entry(first, 6), entry(second, 4))
        phone.rate(second, 0)
        phone.rate(new, 7)
        val entries = RatingsFile.parse(phone.export()).associateBy { it.title }
        assertEquals(0L, entries.getValue("First").ratedAtMs)
        assertEquals(0 to 100L, entries.getValue("Second").let { it.rating to it.ratedAtMs })
        assertEquals(7 to 101L, entries.getValue("X").let { it.rating to it.ratedAtMs })
        assertEquals("$pc/New/Album/x.mp3", entries.getValue("X").path)
    }

    @Test
    fun export_unchangedRatings_giveSameText() {
        val phone = Phone()
        phone.import(entry(first, 6), entry(second, 4))
        phone.rate(new, 7)
        val text = phone.export()
        phone.ratings = phone.ratings.reversed()
        assertEquals(text, phone.export())
    }

    @Test
    fun restore_afterDataLoss_bringsEverythingBack() {
        val old = Phone()
        old.import(entry(first, 6), entry(second, 4))
        old.rate(first, 8)
        old.rate(second, 0)
        old.rate(new, 7)
        val text = old.export()

        val phone = Phone()
        phone.rate(new, 2)
        phone.ratings = restoreRatings(phone.ratings, RatingsFile.parse(text), library)
        phone.import(entry(first, 6), entry(second, 4))
        assertEquals(listOf(8, 0, 2), phone.all())
    }

    @Test
    fun parse_incompleteFile_throws() {
        val phone = Phone()
        phone.import(entry(first, 6), entry(second, 4))
        val text = phone.export()
        for (length in text.indices) {
            assertThrows(JSONException::class.java) { RatingsFile.parse(text.take(length)) }
        }
        assertThrows(JSONException::class.java) { RatingsFile.parse("{}") }
    }

    @Test
    fun match_movedFile_usesTags() {
        fun isMatch(vararg artists: String) =
            matchTracks(listOf(first), listOf(track(pc, "a.mp3", "FIRST ", *artists))).isNotEmpty()
        assertTrue(isMatch("guest", "band"))
        assertTrue(isMatch("Band"))
        assertFalse(isMatch("Other"))
    }

    @Test
    fun match_sameDiscFolder_needsTitle() {
        val disc = track(phone, "Band/A/CD1/01.mp3", "Intro", "Band")
        fun isMatch(title: String) =
            matchTracks(listOf(disc), listOf(track(pc, "Band/B/CD1/01.mp3", title, "Other")))
                .isNotEmpty()
        assertFalse(isMatch("Start"))
        assertTrue(isMatch("Intro"))
    }
}
