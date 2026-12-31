/*
 * Copyright (c) 2026 Auxio Project
 * LiteDialogs.kt is part of Auxio.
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
 
package org.oxycblt.auxio.lite

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.text.format.Formatter
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.RatingBar
import android.widget.ScrollView
import androidx.core.widget.doAfterTextChanged
import java.text.NumberFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.ListSettings
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.music.smart.Condition
import org.oxycblt.auxio.music.smart.SmartPlaylists
import org.oxycblt.auxio.playback.formatDurationMs
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.rating.RatingsRepository
import org.oxycblt.auxio.util.share
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

internal class LiteRatings(context: Context, private val repository: RatingsRepository) {
    private val values =
        NumberFormat.getInstance().let { format ->
            List(MAX_RATING + 1) { if (it == 0) "" else format.format(it / 2.0) }
        }
    private val texts = values.map {
        if (it.isEmpty()) "" else context.getString(R.string.fmt_rating, it)
    }

    fun value(song: Song) = values[index(song)]

    fun text(song: Song) = texts[index(song)]

    private fun index(song: Song) =
        (repository.ratings.value[song.uid] ?: 0).coerceIn(0, MAX_RATING)

    private companion object {
        const val MAX_RATING = 10
    }
}

internal class LiteDialogs(
    private val context: Context,
    private val scope: CoroutineScope,
    private val musicRepository: MusicRepository,
    private val playbackManager: PlaybackStateManager,
    private val ratingsRepository: RatingsRepository,
    private val smartPlaylists: SmartPlaylists,
    private val listSettings: ListSettings,
    private val playlistFiles: LitePlaylistFiles,
    private val listener: Listener,
) {
    interface Listener {
        fun onOpenAlbum(song: Song)

        fun onOpenArtist(song: Song)

        fun onSortSongs(parent: MusicParent)

        fun onOpenEqualizer()
    }

    private class Action(val name: Int, val run: () -> Unit)

    fun showShuffleMenu(onSongs: () -> Unit, onAlbums: () -> Unit) =
        showMenu(
            context.getString(R.string.lbl_shuffle),
            listOf(
                Action(R.string.lbl_shuffle_songs, onSongs),
                Action(R.string.lbl_shuffle_albums, onAlbums),
            ),
        )

    fun showQueueShuffleMenu() {
        val hasAlbums = playbackManager.queue.distinctBy { it.album.uid }.size > 1
        val actions =
            listOfNotNull(
                Action(R.string.lbl_shuffle_none) { playbackManager.shuffled(false) }
                    .takeIf { playbackManager.isShuffled },
                Action(R.string.lbl_shuffle_songs) { playbackManager.shuffled(true) },
                Action(R.string.lbl_shuffle_albums) { playbackManager.shuffleAlbums() }
                    .takeIf { hasAlbums },
            )
        if (actions.size == 1) {
            actions.first().run()
        } else {
            showMenu(context.getString(R.string.lbl_shuffle), actions)
        }
    }

    fun showSongMenu(song: Song, parent: MusicParent? = null, isPlayer: Boolean = false) {
        val actions =
            songActions { listOf(song) } +
                listOf(
                    Action(R.string.lbl_rate) { rate(song) },
                    Action(R.string.lbl_album_details) { listener.onOpenAlbum(song) },
                    Action(R.string.lbl_artist_details) { listener.onOpenArtist(song) },
                    Action(R.string.lbl_share) { context.share(song) },
                    Action(R.string.lbl_song_detail) { showDetails(song) },
                )
        val equalizer =
            if (isPlayer) Action(R.string.lbl_equalizer) { listener.onOpenEqualizer() } else null
        val remove =
            (parent as? Playlist)?.let { playlist ->
                Action(R.string.lbl_playlist_remove) {
                    edit(R.string.lng_playlist_song_removed) {
                        rewritePlaylist(playlist, playlist.songs - song)
                    }
                }
            }
        showMenu(song.name.resolve(context), actions + listOfNotNull(remove, equalizer))
    }

    fun showParentMenu(parent: MusicParent) {
        val actions =
            songActions { listSettings.songsOf(parent) } +
                if (parent.songs.isEmpty()) {
                    listOf()
                } else {
                    listOf(
                        Action(R.string.lbl_sort) { listener.onSortSongs(parent) },
                        Action(R.string.lbl_share) { context.share(parent) },
                    )
                }
        val playlistActions =
            if (parent is Playlist) {
                listOf(
                    Action(R.string.lbl_conditions) { editConditions(parent) },
                    Action(R.string.lbl_import) { playlistFiles.import(parent) },
                    Action(R.string.lbl_export) { playlistFiles.export(parent) },
                    Action(R.string.lbl_rename) { rename(parent) },
                    Action(R.string.lbl_delete) { delete(parent) },
                )
            } else {
                listOf()
            }
        showMenu(parent.name.resolve(context), actions + playlistActions)
    }

    private fun songActions(songs: () -> List<Song>): List<Action> {
        if (songs().isEmpty()) return listOf()
        return listOf(
            Action(R.string.lbl_play_next) {
                playbackManager.playNext(songs())
                context.showToast(R.string.lng_queue_added)
            },
            Action(R.string.lbl_queue_add) {
                playbackManager.addToQueue(songs())
                context.showToast(R.string.lng_queue_added)
            },
            Action(R.string.lbl_playlist_add) { addToPlaylist(songs()) },
        )
    }

    private fun showMenu(title: String, actions: List<Action>) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setItems(actions.map { context.getString(it.name) }.toTypedArray()) { _, which ->
                actions[which].run()
            }
            .show()
    }

    private fun addToPlaylist(songs: List<Song>) {
        val playlists =
            listSettings.playlistSort.playlists(musicRepository.library?.playlists ?: listOf())
        if (playlists.isEmpty()) {
            createPlaylist(songs)
            return
        }
        val names =
            listOf(context.getString(R.string.lbl_new_playlist)) +
                playlists.map { it.name.resolve(context) }
        AlertDialog.Builder(context)
            .setTitle(R.string.lbl_playlist_add)
            .setItems(names.toTypedArray()) { _, which ->
                if (which == 0) {
                    createPlaylist(songs)
                } else {
                    edit(R.string.lng_playlist_added) { addToPlaylist(songs, playlists[which - 1]) }
                }
            }
            .show()
    }

    fun createPlaylist(songs: List<Song>, name: String = "") =
        askName(R.string.lbl_new_playlist, name) { chosen ->
            edit(R.string.lng_playlist_created) { createPlaylist(chosen, songs) }
        }

    fun addPlaylist() =
        showMenu(
            context.getString(R.string.lbl_playlists),
            listOf(
                Action(R.string.lbl_new_playlist) { createPlaylist(listOf()) },
                Action(R.string.lbl_new_smart_playlist) { createSmartPlaylist() },
                Action(R.string.lbl_import_playlist) { playlistFiles.import(null) },
            ),
        )

    private fun createSmartPlaylist() =
        showConditions(R.string.lbl_new_smart_playlist, listOf(), canBeEmpty = false) { conditions
            ->
            askName(R.string.lbl_new_smart_playlist, "") { name ->
                edit(R.string.lng_playlist_created) { smartPlaylists.create(name, conditions) }
            }
        }

    private fun editConditions(playlist: Playlist) =
        showConditions(
            R.string.lbl_conditions,
            smartPlaylists.conditionsOf(playlist),
            canBeEmpty = true,
        ) { conditions ->
            scope.launch {
                withContext(Dispatchers.IO + NonCancellable) {
                    smartPlaylists.setConditions(playlist, conditions)
                }
            }
        }

    private fun showConditions(
        title: Int,
        initial: List<Condition>,
        canBeEmpty: Boolean,
        onDone: (List<Condition>) -> Unit,
    ) {
        val editor = LiteConditionsView(context, initial)
        val dialog =
            AlertDialog.Builder(context)
                .setTitle(title)
                .setView(ScrollView(context).apply { addView(editor, MATCH, WRAP) })
                .setPositiveButton(R.string.lbl_ok) { _, _ -> onDone(editor.conditions) }
                .setNegativeButton(R.string.lbl_cancel, null)
                .show()
        val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        editor.onCountChanged = { confirm.isEnabled = canBeEmpty || it > 0 }
    }

    private fun showDetails(song: Song) {
        val details =
            listOfNotNull(
                R.string.lbl_name to song.name.resolve(context),
                R.string.lbl_album to song.album.name.resolve(context),
                R.string.lbl_artists to song.artists.resolveNames(context),
                R.string.lbl_genres to song.genres.resolveNames(context),
                song.date?.let { R.string.lbl_date to it.resolve(context) },
                song.disc?.let { R.string.lbl_disc to it.resolve(context) },
                song.track?.let { R.string.lbl_track to it.toString() },
                R.string.lbl_duration to song.durationMs.formatDurationMs(true),
                R.string.lbl_format to song.format.resolve(context),
                R.string.lbl_bitrate to context.getString(R.string.fmt_bitrate, song.bitrateKbps),
                R.string.lbl_sample_rate to
                    context.getString(R.string.fmt_sample_rate, song.sampleRateHz),
                R.string.lbl_size to Formatter.formatFileSize(context, song.size),
                R.string.lbl_path to song.path.resolve(context),
            )
        AlertDialog.Builder(context)
            .setTitle(R.string.lbl_props)
            .setMessage(
                details.joinToString("\n\n") { (name, value) ->
                    "${context.getString(name)}\n$value"
                },
            )
            .setPositiveButton(R.string.lbl_ok, null)
            .show()
    }

    private fun rename(playlist: Playlist) =
        askName(R.string.lbl_rename, playlist.name.resolve(context)) { name ->
            edit(R.string.lng_playlist_renamed) { renamePlaylist(playlist, name) }
        }

    private fun delete(playlist: Playlist) {
        AlertDialog.Builder(context)
            .setTitle(R.string.lbl_confirm_delete_playlist)
            .setMessage(playlist.name.resolve(context))
            .setPositiveButton(R.string.lbl_delete) { _, _ ->
                edit(R.string.lng_playlist_deleted) { deletePlaylist(playlist) }
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun edit(message: Int, block: suspend MusicRepository.() -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO + NonCancellable) { musicRepository.block() }
            context.showToast(message)
        }
    }

    private fun askName(title: Int, initial: String, onDone: (String) -> Unit) {
        val input =
            EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                setHint(R.string.lbl_name)
                setText(initial)
                selectAll()
            }
        val frame =
            FrameLayout(context).apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(input, MATCH, WRAP)
            }
        val dialog =
            AlertDialog.Builder(context)
                .setTitle(title)
                .setView(frame)
                .setPositiveButton(R.string.lbl_ok) { _, _ -> onDone(input.text.trim().toString()) }
                .setNegativeButton(R.string.lbl_cancel, null)
                .create()
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        dialog.show()
        input.requestFocus()

        val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun check() {
            val name = input.text.trim().toString()
            confirm.isEnabled =
                name.isNotEmpty() && musicRepository.library?.findPlaylistByName(name) == null
        }
        input.doAfterTextChanged { check() }
        check()
    }

    fun rate(song: Song) {
        val current = ratingsRepository.ratings.value[song.uid] ?: 0
        val stars =
            RatingBar(context).apply {
                numStars = 5
                stepSize = 0.5f
                rating = current / 2f
                progressTintList = ColorStateList.valueOf(LiteStyle.accent)
                contentDescription = context.getString(R.string.lbl_rate)
            }
        val frame =
            FrameLayout(context).apply {
                setPadding(0, dp(16), 0, 0)
                addView(stars, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            }
        AlertDialog.Builder(context)
            .setTitle(song.name.resolve(context))
            .setView(frame)
            .setPositiveButton(R.string.lbl_ok) { _, _ ->
                val new = (stars.rating * 2).toInt()
                if (new != current) ratingsRepository.rate(song, new)
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .apply {
                if (current > 0) {
                    setNeutralButton(R.string.lbl_reset) { _, _ ->
                        ratingsRepository.rate(song, 0)
                    }
                }
            }
            .show()
    }
}
