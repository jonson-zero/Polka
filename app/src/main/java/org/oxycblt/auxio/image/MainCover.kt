/*
 * Copyright (c) 2026 Auxio Project
 * MainCover.kt is part of Auxio.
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
 
package org.oxycblt.auxio.image

import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.covers.Cover

/** The most common cover of the songs of this album. */
val Album.mainCover: Cover?
    get() = covers.covers.groupBy { it.id }.maxByOrNull { it.value.size }?.value?.firstOrNull()

/** The cover of this song, or the one of its album if it has none. */
val Song.mainCover: Cover?
    get() = cover ?: album.mainCover
