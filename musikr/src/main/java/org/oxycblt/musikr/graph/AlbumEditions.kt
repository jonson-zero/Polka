/*
 * Copyright (c) 2024 Auxio Project
 * AlbumEditions.kt is part of Auxio.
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
 
package org.oxycblt.musikr.graph

import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.tag.interpret.PreSong

internal class AlbumEdition(val root: Path, val songs: List<SongVertex>)

/**
 * Splits songs tagged as one album into its editions, such as an original and a remaster.
 *
 * Folders are separate editions when they repeat each other's track numbers. Folders that continue
 * each other, like the discs of one release, stay together.
 */
internal fun splitEditions(songs: Collection<SongVertex>): List<AlbumEdition> {
    val folders = songs.groupBy { it.preSong.path.directory }
    val roots =
        folders.entries.groupBy({ releaseRoot(it.key) }, { it.value }).entries.sortedBy {
            it.key.components.unixString
        }

    class Group(val root: Path) {
        val songs = mutableListOf<SongVertex>()
        val positions = mutableSetOf<Pair<Int, Int>>()
    }

    val groups = mutableListOf<Group>()
    for ((root, rootFolders) in roots) {
        val rootSongs = rootFolders.flatten()
        val positions = rootSongs.mapNotNullTo(mutableSetOf()) { it.preSong.position }
        val group =
            groups.find { group -> positions.none { it in group.positions } }
                ?: Group(root).also { groups.add(it) }
        group.songs.addAll(rootSongs)
        group.positions.addAll(positions)
    }
    return groups.map { AlbumEdition(it.root, it.songs) }
}

private val PreSong.position: Pair<Int, Int>?
    get() = track?.let { (disc?.number ?: 1) to it }

private val DISC_MARKER =
    Regex("""(?<![\p{L}\d])(?:cd|dis[ck]|диск)[\s._#№-]*\d{1,2}(?!\d)""", RegexOption.IGNORE_CASE)

/** The folder of the whole release when [directory] only holds one of its discs. */
private fun releaseRoot(directory: Path): Path {
    val name = directory.name ?: return directory
    val marker = DISC_MARKER.find(name) ?: return directory
    val parent = directory.directory
    return if (name.take(marker.range.first).none { it.isLetterOrDigit() }) {
        parent
    } else {
        parent.file(name.removeRange(marker.range))
    }
}
