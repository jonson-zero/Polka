/*
 * Copyright (c) 2026 Auxio Project
 * RatingsRepository.kt is part of Auxio.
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

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name
import timber.log.Timber as L

/** @param songs The songs that were checked for a rating. */
class RatedLibrary(val songs: Set<Music.UID>, val ratings: Map<Music.UID, Int>)

interface RatingsRepository {
    /** From 1 to 10, songs without a rating are missing. */
    val ratings: StateFlow<Map<Music.UID, Int>>

    /** Null until the ratings are loaded for the first time. */
    val library: StateFlow<RatedLibrary?>

    fun refresh()

    /** @param rating From 0 (no rating) to 10. */
    fun rate(song: Song, rating: Int)

    fun useFolder(treeUri: Uri)
}

@Singleton
class RatingsRepositoryImpl
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val dao: RatingsDao,
    private val ratingsFolder: RatingsFolder,
) : RatingsRepository, MusicRepository.UpdateListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val folderKey = context.getString(R.string.set_key_ratings_folder)
    private var songs = Songs(null)
    override val ratings = MutableStateFlow<Map<Music.UID, Int>>(emptyMap())
    override val library = MutableStateFlow<RatedLibrary?>(null)

    init {
        musicRepository.addUpdateListener(this)
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.deviceLibrary) {
            refresh()
        }
    }

    override fun refresh() = locked {
        syncWithFolder(withImport = true)
        publish()
    }

    override fun rate(song: Song, rating: Int) {
        require(rating in 0..RatingsFile.MAX_RATING) { "Invalid rating $rating" }
        ratings.value =
            if (rating > 0) ratings.value + (song.uid to rating) else ratings.value - song.uid
        locked {
            save(song, rating)
            val isSynced = syncWithFolder(withImport = false)
            publish()
            if (!isSynced) {
                toast(R.string.err_ratings_file)
            }
        }
    }

    override fun useFolder(treeUri: Uri) = locked {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            syncWith(treeUri, withImport = true, isNew = true)
            prefs.edit { putString(folderKey, treeUri.toString()) }
            publish()
            toast(R.string.lng_ratings_folder_set)
        } catch (e: Exception) {
            L.e("Unable to use ratings folder")
            L.e(e.stackTraceToString())
            toast(R.string.err_ratings_file)
        }
    }

    private fun locked(block: suspend () -> Unit) {
        scope.launch {
            lock.withLock {
                try {
                    block()
                } catch (e: Exception) {
                    L.e("Ratings operation failed")
                    L.e(e.stackTraceToString())
                }
            }
        }
    }

    private suspend fun toast(res: Int) = withContext(Dispatchers.Main) { context.showToast(res) }

    private suspend fun save(song: Song, rating: Int) {
        val songs = songs()
        val saved = dao.getRatings()
        val index = songs.uids.indexOf(song.uid)
        val old = matchTracks(songs.tracks, saved.map { it.track })[index]?.let { saved[it] }
        val (path, title, artists) = song.toTrack()
        dao.put(
            (old ?: SongRating(path, title, artists, rating)).copy(
                rating = rating,
                ratedAtMs = System.currentTimeMillis(),
                isEdited = true,
            ),
        )
    }

    private suspend fun publish() {
        val songs = songs()
        if (songs.uids.isEmpty()) {
            return
        }
        val saved = dao.getRatings()
        val pairs = matchTracks(songs.tracks, saved.map { it.track })
        val result = HashMap<Music.UID, Int>()
        for ((song, rating) in pairs) {
            if (saved[rating].rating > 0) {
                result[songs.uids[song]] = saved[rating].rating
            }
        }
        L.d("Found ratings for ${result.size} of ${songs.uids.size} songs")
        ratings.value = result
        library.value = RatedLibrary(songs.uids.toSet(), result)
    }

    /** Returns false if a folder is set, but can't be used right now. */
    private suspend fun syncWithFolder(withImport: Boolean): Boolean {
        val folder = prefs.getString(folderKey, null)?.toUri() ?: return true
        return try {
            syncWith(folder, withImport)
            true
        } catch (e: Exception) {
            L.e("Ratings file is not available")
            L.e(e.stackTraceToString())
            false
        }
    }

    private suspend fun syncWith(folder: Uri, withImport: Boolean, isNew: Boolean = false) {
        val exported = ratingsFolder.readExport(folder)
        val library = songs().tracks
        if (library.isEmpty()) {
            return
        }
        var saved = dao.getRatings()
        var state = dao.getState()
        if ((state == null || isNew) && !exported.isNullOrBlank()) {
            saved = restoreRatings(saved, RatingsFile.parse(exported), library)
            state = ExchangeState(importedHash = "")
            dao.replaceAll(saved, state)
        }
        val imported = if (withImport) readImport(folder) else null
        if (imported != null && imported.hash != state?.importedHash) {
            saved = importRatings(saved, imported.ratings, library)
            state = ExchangeState(importedHash = imported.hash)
            dao.replaceAll(saved, state)
        }
        if (state == null) {
            dao.putState(ExchangeState(importedHash = ""))
        }
        if (saved.isEmpty()) {
            return
        }
        val text = RatingsFile.format(saved, library)
        if (text != exported) {
            ratingsFolder.writeExport(folder, text)
        }
    }

    private class Import(val ratings: List<SongRating>, val hash: String)

    private fun readImport(folder: Uri): Import? {
        val text = ratingsFolder.readImport(folder) ?: return null
        return try {
            Import(RatingsFile.parse(text), text.hash())
        } catch (e: JSONException) {
            // Most likely still being copied, so it will be read the next time.
            L.w("Imported ratings are not complete")
            L.w(e.stackTraceToString())
            null
        }
    }

    private class Songs(val source: Library?) {
        val uids = source?.songs.orEmpty().map { it.uid }
        val tracks = source?.songs.orEmpty().map { it.toTrack() }
    }

    private fun songs(): Songs {
        val current = musicRepository.library
        return songs.takeIf { it.source === current } ?: Songs(current).also { songs = it }
    }

    private fun String.hash() =
        MessageDigest.getInstance("SHA-256").digest(encodeToByteArray()).joinToString("") {
            "%02x".format(it)
        }
}

private fun Song.toTrack() =
    RatedTrack(
        path = "/" + (path.volume.components?.child(path.components) ?: path.components),
        title = name.raw,
        artists = artists.mapNotNull { (it.name as? Name.Known)?.raw },
    )
