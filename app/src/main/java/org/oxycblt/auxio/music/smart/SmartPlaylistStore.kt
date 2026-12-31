/*
 * Copyright (c) 2026 Auxio Project
 * SmartPlaylistStore.kt is part of Auxio.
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

import android.content.Context
import android.util.AtomicFile
import androidx.core.util.readText
import androidx.core.util.writeText
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.oxycblt.musikr.Music
import timber.log.Timber as L

@Singleton
class SmartPlaylistStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(context.filesDir.resolve("smart_playlists.json"))
    private val lock = Mutex()
    private val state = MutableStateFlow<Map<Music.UID, SmartPlaylist>?>(null)

    /** Null until loaded. */
    val playlists: StateFlow<Map<Music.UID, SmartPlaylist>?> = state

    suspend fun load() = lock.withLock { current() }

    /** @param block Returns null to turn the playlist into a regular one. */
    suspend fun edit(uid: Music.UID, block: (SmartPlaylist?) -> SmartPlaylist?) = lock.withLock {
        val old = current()
        val playlist = block(old[uid])
        val new = if (playlist != null) old + (uid to playlist) else old - uid
        if (new != old) {
            file.writeText(SmartPlaylistFormat.write(new))
            state.value = new
        }
    }

    private fun current() =
        state.value
            ?: try {
                    if (file.baseFile.exists()) SmartPlaylistFormat.read(file.readText())
                    else mapOf()
                } catch (e: Exception) {
                    L.e("Unable to read smart playlists")
                    L.e(e.stackTraceToString())
                    mapOf()
                }
                .also { state.value = it }
}

internal object SmartPlaylistFormat {
    private const val KEY_PLAYLISTS = "playlists"
    private const val KEY_CONDITIONS = "conditions"
    private const val KEY_ADDED = "added"
    private const val KEY_EXCLUDED = "excluded"
    private const val KEY_FIELD = "field"
    private const val KEY_COMPARISON = "comparison"
    private const val KEY_VALUE = "value"

    fun write(playlists: Map<Music.UID, SmartPlaylist>): String {
        val entries = JSONObject()
        for ((uid, playlist) in playlists) {
            val conditions = JSONArray()
            for (condition in playlist.conditions) {
                conditions.put(
                    JSONObject()
                        .put(KEY_FIELD, condition.field.key)
                        .put(KEY_COMPARISON, condition.comparison.key)
                        .put(KEY_VALUE, condition.value),
                )
            }
            entries.put(
                uid.toString(),
                JSONObject()
                    .put(KEY_CONDITIONS, conditions)
                    .put(KEY_ADDED, JSONArray(playlist.added.map { it.toString() }))
                    .put(KEY_EXCLUDED, JSONArray(playlist.excluded.map { it.toString() })),
            )
        }
        return JSONObject().put(KEY_PLAYLISTS, entries).toString()
    }

    fun read(text: String): Map<Music.UID, SmartPlaylist> {
        val entries = JSONObject(text).getJSONObject(KEY_PLAYLISTS)
        val result = HashMap<Music.UID, SmartPlaylist>()
        for (key in entries.keys()) {
            val uid = Music.UID.fromString(key) ?: continue
            val entry = entries.getJSONObject(key)
            val conditions = entry.getJSONArray(KEY_CONDITIONS)
            result[uid] =
                SmartPlaylist(
                    (0 until conditions.length()).map {
                        readCondition(conditions.getJSONObject(it))
                    },
                    entry.getJSONArray(KEY_ADDED).uids(),
                    entry.getJSONArray(KEY_EXCLUDED).uids(),
                )
        }
        return result
    }

    private fun readCondition(json: JSONObject) =
        Condition(
            Field.entries.first { it.key == json.getString(KEY_FIELD) },
            Comparison.entries.first { it.key == json.getString(KEY_COMPARISON) },
            json.getInt(KEY_VALUE),
        )

    private fun JSONArray.uids() =
        (0 until length()).mapNotNullTo(HashSet()) { Music.UID.fromString(getString(it)) }
}
