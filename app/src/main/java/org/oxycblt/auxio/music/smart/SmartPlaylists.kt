/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylists.kt is part of Auxio.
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

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.rating.RatedLibrary
import org.oxycblt.auxio.rating.RatingsRepository
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import timber.log.Timber as L

/** Keeps the songs of smart playlists up to date. */
@Singleton
class SmartPlaylists
@Inject
constructor(
    private val store: SmartPlaylistStore,
    private val musicRepository: MusicRepository,
    ratingsRepository: RatingsRepository,
) : MusicRepository.UpdateListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val edits = MutableStateFlow(0)

    val playlists
        get() = store.playlists

    init {
        musicRepository.addUpdateListener(this)
        scope.launch {
            store.load()
            // Ratings are only known some time after the library. Checking before that would remove
            // every song.
            combine(ratingsRepository.library.filterNotNull(), store.playlists, edits) { rated, _, _
                    ->
                    rated
                }
                .conflate()
                .collect(::updateAll)
        }
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.userLibrary) edits.update { it + 1 }
    }

    fun conditionsOf(playlist: Playlist) =
        store.playlists.value?.get(playlist.uid)?.conditions.orEmpty()

    suspend fun create(name: String, conditions: List<Condition>) {
        val uid = musicRepository.createPlaylist(name, listOf()) ?: return
        store.edit(uid) { SmartPlaylist(conditions) }
    }

    /** Without conditions, this becomes a regular playlist with the same songs. */
    suspend fun setConditions(playlist: Playlist, conditions: List<Condition>) =
        store.edit(playlist.uid) { old ->
            if (conditions.isEmpty()) null
            else old?.copy(conditions = conditions) ?: SmartPlaylist(conditions)
        }

    private suspend fun updateAll(rated: RatedLibrary) {
        for (uid in store.playlists.value.orEmpty().keys) {
            try {
                update(uid, rated)
            } catch (e: Exception) {
                L.e("Unable to update smart playlist")
                L.e(e.stackTraceToString())
            }
        }
    }

    private suspend fun update(uid: Music.UID, rated: RatedLibrary) {
        var removed = listOf<Music.UID>()
        musicRepository.updatePlaylist(uid) { library, playlist ->
            val smartPlaylist = store.playlists.value?.get(uid) ?: return@updatePlaylist null
            val update =
                smartPlaylist.update(
                    playlist.songs.mapTo(HashSet()) { it.uid },
                    factsOf(library, rated),
                )
            removed = update.removed
            // If the app is stopped before the playlist is written, songs that are still marked as
            // added are handled next time. Unmarked ones would look like added by the user.
            store.edit(uid) { old ->
                old?.copy(
                    added = update.playlist.added + update.removed,
                    excluded = update.playlist.excluded,
                )
            }
            val added = update.added.mapNotNull(library::findSong)
            MusicRepository.PlaylistUpdate(
                SORT.songs(added),
                update.removed.mapNotNull(library::findSong),
            )
        }
        if (removed.isNotEmpty()) {
            store.edit(uid) { it?.copy(added = it.added - removed.toSet()) }
        }
    }

    private fun factsOf(library: Library, rated: RatedLibrary): Map<Music.UID, SongFacts> {
        val facts = HashMap<Music.UID, SongFacts>()
        for (song in library.songs) {
            if (song.uid in rated.songs) facts[song.uid] = SongFacts(rated.ratings[song.uid])
        }
        return facts
    }

    private companion object {
        val SORT = Sort(Sort.Mode.ByArtist, Sort.Direction.ASCENDING)
    }
}
