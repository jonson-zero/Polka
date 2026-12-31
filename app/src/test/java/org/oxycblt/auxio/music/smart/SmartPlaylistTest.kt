/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.music.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oxycblt.musikr.Music

class SmartPlaylistTest {
    private val a = uid(1)
    private val b = uid(2)
    private val c = uid(3)
    private val d = uid(4)
    private val good = SmartPlaylist(listOf(rating(Comparison.AT_LEAST, 8)))

    private fun uid(n: Int) =
        checkNotNull(Music.UID.fromString("uas00000000-0000-0000-0000-00000000000$n"))

    private fun rating(comparison: Comparison, value: Int) =
        Condition(Field.RATING, comparison, value)

    private fun facts(vararg ratings: Pair<Music.UID, Int?>) = ratings.associate { (uid, rating) ->
        uid to SongFacts(rating)
    }

    private fun matching(comparison: Comparison) =
        (listOf(null) + (1..4)).filter { rating(comparison, 2).matches(SongFacts(it)) }

    @Test
    fun comparisons() {
        assertEquals(listOf(2, 3, 4), matching(Comparison.AT_LEAST))
        assertEquals(listOf(1, 2), matching(Comparison.AT_MOST))
        assertEquals(listOf(3, 4), matching(Comparison.MORE))
        assertEquals(listOf(1), matching(Comparison.LESS))
        assertEquals(listOf(2), matching(Comparison.EQUAL))
        assertEquals(listOf(1, 3, 4), matching(Comparison.NOT_EQUAL))
        assertEquals(listOf(null), matching(Comparison.MISSING))
    }

    @Test
    fun update_addsMatching() {
        val update = good.update(setOf(b), facts(a to 9, b to 10, c to 7, d to null))
        assertEquals(listOf(a), update.added)
        assertEquals(setOf(a), update.playlist.added)
        assertTrue(update.removed.isEmpty())
    }

    @Test
    fun update_needsAllConditions() {
        val range = SmartPlaylist(listOf(rating(Comparison.MORE, 4), rating(Comparison.LESS, 8)))
        assertEquals(listOf(b), range.update(setOf(), facts(a to 9, b to 6, c to 2)).added)
    }

    @Test
    fun update_removesOnlyWhatItAdded() {
        val update = good.copy(added = setOf(a)).update(setOf(a, b), facts(a to 3, b to 3))
        assertEquals(listOf(a), update.removed)
        assertTrue(update.playlist.added.isEmpty())
    }

    @Test
    fun update_keepsSongsThatAreNotInTheLibrary() {
        val playlist = good.copy(added = setOf(a), excluded = setOf(b))
        val update = playlist.update(setOf(), facts(c to 1))
        assertEquals(playlist, update.playlist)
        assertTrue(update.added.isEmpty() && update.removed.isEmpty())
    }

    @Test
    fun update_isStable() {
        val facts = facts(a to 9, b to 2)
        val first = good.update(setOf(b), facts)
        val second = first.playlist.update(setOf(a, b), facts)
        assertEquals(first.playlist, second.playlist)
        assertTrue(second.added.isEmpty() && second.removed.isEmpty())
    }

    @Test
    fun removedByUser_staysRemovedWhileItMatches() {
        val removed = good.copy(added = setOf(a)).onUserRewrote(setOf(a, b), setOf(b))
        val update = removed.update(setOf(b), facts(a to 9))
        assertTrue(update.added.isEmpty())

        val lowered = update.playlist.update(setOf(b), facts(a to 2)).playlist
        assertEquals(listOf(a), lowered.update(setOf(b), facts(a to 10)).added)
    }

    @Test
    fun addedByUser_isNeverRemoved() {
        val playlist = good.copy(excluded = setOf(a)).onUserAdded(setOf(a))
        assertTrue(playlist.update(setOf(a), facts(a to 9)).added.isEmpty())
        assertTrue(playlist.update(setOf(a), facts(a to 1)).removed.isEmpty())
    }

    @Test
    fun movedByUser_changesNothing() {
        val playlist = good.copy(added = setOf(a, b))
        assertEquals(playlist, playlist.onUserRewrote(setOf(a, b), setOf(b, a)))
    }

    @Test
    fun format_roundTrip() {
        val playlists =
            mapOf(
                uid(8) to good.copy(added = setOf(a, b), excluded = setOf(c)),
                uid(9) to SmartPlaylist(Comparison.entries.map { rating(it, 5) }),
            )
        assertEquals(playlists, SmartPlaylistFormat.read(SmartPlaylistFormat.write(playlists)))
        assertFalse(playlists.isEmpty())
    }
}
