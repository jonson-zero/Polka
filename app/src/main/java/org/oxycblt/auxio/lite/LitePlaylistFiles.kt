/*
 * Copyright (c) 2026 Auxio Project
 * LitePlaylistFiles.kt is part of Auxio.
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
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.playlist.ExportConfig
import org.oxycblt.musikr.playlist.ExternalPlaylistManager
import org.oxycblt.musikr.playlist.m3u.M3U

/** Has to be created in onCreate, as activity results can only be registered before the start. */
internal class LitePlaylistFiles(
    private val activity: ComponentActivity,
    private val musicRepository: MusicRepository,
    savedInstanceState: Bundle?,
    private val onImported: (List<Song>, String?) -> Unit,
) {
    private val manager = ExternalPlaylistManager.from(activity)
    private var target = savedInstanceState?.getString(KEY_TARGET)
    private var config =
        ExportConfig(
            absolute = savedInstanceState?.getBoolean(KEY_ABSOLUTE) == true,
            windowsPaths = savedInstanceState?.getBoolean(KEY_WINDOWS) == true,
        )

    private val importLauncher =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readFile(uri)
        }

    private val exportLauncher =
        activity.registerForActivityResult(
            ActivityResultContracts.CreateDocument(M3U.MIME_TYPE),
        ) { uri ->
            if (uri != null) writeFile(uri)
        }

    fun save(outState: Bundle) {
        outState.putString(KEY_TARGET, target)
        outState.putBoolean(KEY_ABSOLUTE, config.absolute)
        outState.putBoolean(KEY_WINDOWS, config.windowsPaths)
    }

    fun import(playlist: Playlist?) {
        if (playlist == null) {
            chooseImport(null)
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.lbl_import_playlist)
            .setMessage(R.string.lng_replace_playlist)
            .setPositiveButton(R.string.lbl_import) { _, _ -> chooseImport(playlist) }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun chooseImport(playlist: Playlist?) {
        target = playlist?.uid?.toString()
        launch { importLauncher.launch(IMPORT_TYPES) }
    }

    fun export(playlist: Playlist) {
        val options = booleanArrayOf(false, false)
        AlertDialog.Builder(activity)
            .setTitle(R.string.lbl_export_playlist)
            .setMultiChoiceItems(
                arrayOf(
                    activity.getString(R.string.lbl_absolute_paths),
                    activity.getString(R.string.lbl_windows_paths),
                ),
                options,
            ) { _, which, isChecked ->
                options[which] = isChecked
            }
            .setPositiveButton(R.string.lbl_export) { _, _ ->
                target = playlist.uid.toString()
                config = ExportConfig(absolute = options[0], windowsPaths = options[1])
                val name = playlist.name.resolve(activity).replace(UNSAFE_CHARACTERS, "_")
                launch { exportLauncher.launch("$name.m3u") }
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun launch(block: () -> Unit) =
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            activity.showToast(R.string.err_no_app)
        }

    private fun findTarget() =
        target?.let(Music.UID::fromString)?.let(musicRepository::find) as? Playlist

    private fun readFile(uri: Uri) {
        activity.lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) { manager.import(uri) }
            val library = musicRepository.library
            val songs =
                if (imported == null || library == null) listOf()
                else
                    withContext(Dispatchers.Default) {
                        imported.paths.mapNotNull {
                            it.firstNotNullOfOrNull(library::findSongByPath)
                        }
                    }
            if (imported == null || songs.isEmpty()) {
                activity.showToast(R.string.err_import_failed)
                return@launch
            }
            if (songs.size < imported.paths.size) {
                val text =
                    activity.getString(
                        R.string.fmt_playlist_imported_part,
                        songs.size,
                        imported.paths.size,
                    )
                Toast.makeText(activity.applicationContext, text, Toast.LENGTH_LONG).show()
            }
            if (target == null) {
                onImported(songs, imported.name)
                return@launch
            }
            val playlist = findTarget()
            if (playlist == null) {
                activity.showToast(R.string.err_import_failed)
                return@launch
            }
            withContext(Dispatchers.IO + NonCancellable) {
                musicRepository.rewritePlaylist(playlist, songs)
            }
            if (songs.size == imported.paths.size) {
                activity.showToast(R.string.lng_playlist_imported)
            }
        }
    }

    private fun writeFile(uri: Uri) {
        val playlist = findTarget()
        if (playlist == null) {
            activity.showToast(R.string.err_export_failed)
            return
        }
        val config = config
        activity.lifecycleScope.launch {
            val isExported =
                withContext(Dispatchers.IO + NonCancellable) {
                    manager.export(playlist, uri, config)
                }
            activity.showToast(
                if (isExported) R.string.lng_playlist_exported else R.string.err_export_failed,
            )
        }
    }

    private companion object {
        const val KEY_TARGET = "playlist_file_target"
        const val KEY_ABSOLUTE = "playlist_file_absolute"
        const val KEY_WINDOWS = "playlist_file_windows"
        val UNSAFE_CHARACTERS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
        // The type of the same file depends on the app that provides it.
        val IMPORT_TYPES =
            arrayOf(
                M3U.MIME_TYPE,
                "audio/mpegurl",
                "application/x-mpegurl",
                "application/vnd.apple.mpegurl",
                "application/octet-stream",
            )
    }
}
