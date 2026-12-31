/*
 * Copyright (c) 2026 Auxio Project
 * QueueGroups.kt is part of Auxio.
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

import org.oxycblt.musikr.Song

/** Splits a queue into groups of items that belong together, such as the songs of an album. */
class QueueGroups<T>(private val order: Comparator<T>, private val keyOf: (T) -> Any) {
    /**
     * Shuffle the groups, but keep the items within each of them in order.
     *
     * @param start The index of the item whose group is put first, or -1 if there is none.
     * @return The indices of [items] in their new order.
     */
    fun shuffle(items: List<T>, start: Int): IntArray {
        val groups = items.indices.groupBy { keyOf(items[it]) }
        val first = items.getOrNull(start)?.let(keyOf)
        val keys = groups.keys.shuffled().sortedByDescending { it == first }
        val indexOrder = Comparator<Int> { a, b -> order.compare(items[a], items[b]) }
        return keys.flatMap { groups.getValue(it).sortedWith(indexOrder) }.toIntArray()
    }

    /** Whether [items] could be a result of [shuffle]. */
    fun isGrouped(items: List<T>): Boolean {
        val seen = HashSet<Any>()
        for (i in items.indices) {
            val key = keyOf(items[i])
            if (i > 0 && keyOf(items[i - 1]) == key) {
                if (order.compare(items[i - 1], items[i]) > 0) return false
            } else if (!seen.add(key)) {
                return false
            }
        }
        return true
    }

    /** The start of the group after the one at [index], or null if it is the last one. */
    fun next(items: List<T>, index: Int): Int? {
        val key = keyOf(items[index])
        return (index + 1 until items.size).firstOrNull { keyOf(items[it]) != key }
    }

    /** The start of the group before the one at [index], or of the first one. */
    fun previous(items: List<T>, index: Int): Int =
        startOf(items, (startOf(items, index) - 1).coerceAtLeast(0))

    private fun startOf(items: List<T>, index: Int): Int {
        val key = keyOf(items[index])
        var start = index
        while (start > 0 && keyOf(items[start - 1]) == key) start--
        return start
    }

    companion object {
        val ALBUMS = QueueGroups<Song>(compareBy({ it.disc }, { it.track })) { it.album.uid }
    }
}
