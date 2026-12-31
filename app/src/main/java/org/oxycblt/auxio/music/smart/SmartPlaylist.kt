/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylist.kt is part of Auxio.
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

import org.oxycblt.musikr.Music

/** @param rating From 1 to 10, or null if the song is not rated. */
data class SongFacts(val rating: Int?)

enum class Field(val key: String, val valueOf: (SongFacts) -> Int?) {
    RATING("rating", SongFacts::rating),
}

enum class Comparison(val key: String, private val test: (Int, Int) -> Boolean) {
    AT_LEAST("atLeast", { a, b -> a >= b }),
    AT_MOST("atMost", { a, b -> a <= b }),
    MORE("more", { a, b -> a > b }),
    LESS("less", { a, b -> a < b }),
    EQUAL("equal", { a, b -> a == b }),
    NOT_EQUAL("notEqual", { a, b -> a != b }),
    MISSING("missing", { _, _ -> false });

    /** A missing value only matches [MISSING], so unrated songs are not "less than one star". */
    fun matches(actual: Int?, expected: Int) =
        if (actual == null) this == MISSING else test(actual, expected)
}

data class Condition(val field: Field, val comparison: Comparison, val value: Int) {
    fun matches(facts: SongFacts) = comparison.matches(field.valueOf(facts), value)
}

/**
 * A regular playlist that songs are also added to automatically.
 *
 * @param conditions Songs that match all of these are added.
 * @param added Songs that were added automatically. They are removed again once they stop matching,
 *   unlike those added by the user.
 * @param excluded Songs that match, but were removed by the user.
 */
data class SmartPlaylist(
    val conditions: List<Condition>,
    val added: Set<Music.UID> = setOf(),
    val excluded: Set<Music.UID> = setOf(),
) {
    data class Update(
        val playlist: SmartPlaylist,
        val added: List<Music.UID>,
        val removed: List<Music.UID>,
    )

    /**
     * @param songs The current songs of the playlist.
     * @param facts The songs to check. All others are left as they are.
     */
    fun update(songs: Set<Music.UID>, facts: Map<Music.UID, SongFacts>): Update {
        val matching = LinkedHashSet<Music.UID>()
        for ((uid, songFacts) in facts) {
            if (conditions.isNotEmpty() && conditions.all { it.matches(songFacts) }) {
                matching.add(uid)
            }
        }
        val outdated = { uid: Music.UID -> uid in facts && uid !in matching }
        val stillExcluded = excluded.filterNotTo(HashSet(), outdated)
        val toAdd = matching.filter { it !in songs && it !in stillExcluded }
        return Update(
            copy(added = added.filterNotTo(HashSet(), outdated) + toAdd, excluded = stillExcluded),
            added = toAdd,
            removed = added.filter { it in songs && outdated(it) },
        )
    }

    fun onUserRewrote(before: Set<Music.UID>, after: Set<Music.UID>): SmartPlaylist {
        val removed = before - after
        return copy(added = added - removed, excluded = excluded + removed)
            .onUserAdded(after - before)
    }

    fun onUserAdded(songs: Set<Music.UID>) =
        copy(added = added - songs, excluded = excluded - songs)
}
