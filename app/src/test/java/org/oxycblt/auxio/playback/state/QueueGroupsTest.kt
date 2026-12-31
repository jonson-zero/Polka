/*
 * Copyright (c) 2026 Auxio Project
 * QueueGroupsTest.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueGroupsTest {
    private data class Item(val album: String, val track: Int?)

    private val groups = QueueGroups<Item>(compareBy { it.track }) { it.album }

    private fun items(vararg names: String) = names.map { Item(it.take(1), it.drop(1).toInt()) }

    @Test
    fun shuffle_startsWithCurrentAlbumAndKeepsTracksInOrder() {
        val items = items("b2", "a3", "c1", "a1", "b1", "a2")
        repeat(50) {
            val result = groups.shuffle(items, 1).map { items[it] }
            assertEquals(items("a1", "a2", "a3"), result.take(3))
            assertEquals(items.toSet(), result.toSet())
            assertTrue(groups.isGrouped(result))
        }
    }

    @Test
    fun shuffle_changesAlbumOrder() {
        val items = items("a1", "b1", "c1", "d1", "e1")
        val firsts = List(200) { groups.shuffle(items, -1).first() }.toSet()
        assertEquals(items.indices.toSet(), firsts)
    }

    @Test
    fun shuffle_keepsRepeatedAndUnnumberedSongs() {
        val items = listOf(Item("a", null), Item("b", 1), Item("a", null), Item("b", 1))
        assertEquals(listOf(0, 1, 2, 3), groups.shuffle(items, 0).sorted())
        assertEquals(0, groups.shuffle(listOf(), -1).size)
    }

    @Test
    fun isGrouped_rejectsMixedSongs() {
        assertFalse(groups.isGrouped(items("a1", "b1", "a2")))
        assertFalse(groups.isGrouped(items("a2", "a1", "b1")))
    }

    @Test
    fun next_skipsRestOfAlbum() {
        val items = items("a1", "a2", "b1", "b2")
        assertEquals(2, groups.next(items, 0))
        assertNull(groups.next(items, 2))
    }

    @Test
    fun previous_goesToStartOfPreviousAlbum() {
        val items = items("a1", "a2", "b1", "b2")
        assertEquals(0, groups.previous(items, 3))
        assertEquals(0, groups.previous(items, 1))
        assertEquals(2, groups.previous(items + items("c1"), 4))
    }
}
