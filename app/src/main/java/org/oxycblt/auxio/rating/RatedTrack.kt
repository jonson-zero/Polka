/*
 * Copyright (c) 2026 Auxio Project
 * RatedTrack.kt is part of Auxio.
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

import java.text.Normalizer

/** What identifies a rated song across devices and after the file is moved. */
data class RatedTrack(val path: String, val title: String, val artists: List<String>) {
    internal val key by lazy { TrackKey(this) }
}

internal val String.pathSeparator
    get() = if ('/' !in this && '\\' in this) '\\' else '/'

internal fun String.pathParts() = split(pathSeparator).map { it.normalized() }

internal fun commonSuffix(a: List<String>, b: List<String>): Int {
    var n = 0
    while (n < a.size && n < b.size && a[a.size - 1 - n] == b[b.size - 1 - n]) {
        n++
    }
    return n
}

// Some systems store accents in file names as separate characters, so unify them.
private fun String.normalized() = Normalizer.normalize(this, Normalizer.Form.NFC).trim().lowercase()

/**
 * Pairs up the same songs from two lists. Every item is used once, and the most certain pairs are
 * made first, so that another version of a song with the same name gets a pair of its own.
 *
 * @return The index in [right] for each paired index in [left].
 */
internal fun matchTracks(
    left: List<RatedTrack>,
    right: List<RatedTrack>,
    withMoved: Boolean = true,
): Map<Int, Int> {
    val pairs = HashMap<Int, Int>()
    val used = BooleanArray(right.size)
    fun pair(l: Int, r: Int) {
        pairs[l] = r
        used[r] = true
    }

    val byPath = HashMap<String, Int>()
    right.forEachIndexed { r, track -> byPath.putIfAbsent(track.path, r) }
    left.forEachIndexed { l, track ->
        byPath[track.path]?.takeIf { !used[it] }?.let { pair(l, it) }
    }

    // The music folder differs between devices, but the folders inside it are the same.
    val byFileName = right.indices.filter { !used[it] }.groupBy { right[it].key.fileName }
    for (l in left.indices) {
        if (l in pairs) continue
        val key = left[l].key
        byFileName[key.fileName]
            ?.filter { !used[it] }
            ?.map { it to key.sharedFolders(right[it].key) }
            ?.maxByOrNull { it.second }
            ?.takeIf { it.second > 0 }
            ?.let { pair(l, it.first) }
    }

    if (!withMoved) {
        return pairs
    }
    val byTitle = right.indices.filter { !used[it] }.groupBy { right[it].key.title }
    for (l in left.indices) {
        if (l in pairs) continue
        val key = left[l].key
        if (key.title.isEmpty() || key.artists.isEmpty()) continue
        val candidates = byTitle[key.title]?.filter { !used[it] } ?: continue
        val match =
            candidates.find { right[it].key.artists == key.artists }
                ?: candidates.find { right[it].key.mainArtist == key.mainArtist }
        match?.let { pair(l, it) }
    }
    return pairs
}

/**
 * Pairs up two lists of ratings by the songs in [library] they belong to, since only the library
 * can tell a moved song from another version of it.
 */
internal fun matchRatings(
    left: List<RatedTrack>,
    right: List<RatedTrack>,
    library: List<RatedTrack>,
): Map<Int, Int> {
    val rightBySong = matchTracks(library, right)
    val pairs = HashMap<Int, Int>()
    for ((song, l) in matchTracks(library, left)) {
        rightBySong[song]?.let { pairs[l] = it }
    }
    val used = pairs.values.toSet()
    val restLeft = left.indices.filter { it !in pairs }
    val restRight = right.indices.filter { it !in used }
    matchTracks(restLeft.map { left[it] }, restRight.map { right[it] }, withMoved = false)
        .forEach { (l, r) -> pairs[restLeft[l]] = restRight[r] }
    return pairs
}

internal class TrackKey(track: RatedTrack) {
    private val parts = track.path.pathParts()
    val fileName = parts.last()
    val title = track.title.normalized()
    val mainArtist = track.artists.firstOrNull()?.normalized()
    val artists = track.artists.map { it.normalized() }.filter { it.isNotEmpty() }.sorted()

    /** The length of the common path, or 0 if it is not enough to be the same song. */
    fun sharedFolders(other: TrackKey): Int {
        val common = commonSuffix(parts, other.parts)
        // A file and one folder, like "CD1/01.mp3", are the same in many albums.
        val isEnough = common >= 3 || (common == 2 && title == other.title)
        return if (isEnough) common else 0
    }
}
