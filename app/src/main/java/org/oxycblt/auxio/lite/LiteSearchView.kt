/*
 * Copyright (c) 2026 Auxio Project
 * LiteSearchView.kt is part of Auxio.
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

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.search.SearchEngine

@SuppressLint("ViewConstructor")
internal class LiteSearchView(
    context: Context,
    private val scope: CoroutineScope,
    private val musicRepository: MusicRepository,
    private val searchEngine: SearchEngine,
    covers: LiteCovers,
    ratings: LiteRatings,
    private val rowFactory: LiteRowFactory,
    private val onClose: () -> Unit,
) : LinearLayout(context) {
    private val inputMethodManager = context.getSystemService(InputMethodManager::class.java)
    // A running search cannot be interrupted, so never run more than one at once.
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)

    private val input = EditText(context)
    private val clear = context.iconButton(R.string.desc_clear_search)
    private val emptyText = context.text(15f, LiteStyle.textDim)
    val list = LiteRowList(context, covers, ratings)

    private var job: Job? = null

    var query: String
        get() = input.text.toString()
        set(value) {
            input.setText(value)
            input.setSelection(value.length)
        }

    init {
        orientation = VERTICAL
        setBackgroundColor(LiteStyle.background)
        isClickable = true

        list.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
                }
            },
        )
        emptyText.setText(R.string.lng_no_results)
        emptyText.gravity = Gravity.CENTER_HORIZONTAL
        emptyText.setPadding(dp(16), dp(48), dp(16), 0)
        emptyText.isVisible = false

        val results =
            FrameLayout(context).apply {
                addView(list, MATCH, MATCH)
                addView(emptyText, MATCH, WRAP)
            }
        addView(createHeader(), MATCH, WRAP)
        addView(results, LayoutParams(MATCH, 0, 1f))
    }

    private fun createHeader(): LinearLayout {
        val close = context.iconButton(R.string.lbl_close_search)
        close.setImageResource(R.drawable.ic_back_24)
        close.setOnClickListener { onClose() }
        clear.setImageResource(R.drawable.ic_close_24)
        clear.isInvisible = true
        clear.setOnClickListener {
            query = ""
            showKeyboard()
        }
        input.apply {
            background = null
            textSize = 17f
            setTextColor(LiteStyle.text)
            setHintTextColor(LiteStyle.textDim)
            setHint(R.string.lng_search_library)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = 1
            setOnEditorActionListener { _, _, _ ->
                hideKeyboard()
                true
            }
            doAfterTextChanged { search() }
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(close, dp(56), dp(56))
            addView(input, LayoutParams(0, MATCH, 1f))
            addView(clear, dp(56), dp(56))
        }
    }

    fun setTopInset(top: Int) = updatePadding(top = top)

    fun showKeyboard() {
        input.requestFocus()
        // The view only receives focus after the current event.
        input.post { inputMethodManager.showSoftInput(input, 0) }
    }

    fun hideKeyboard() {
        inputMethodManager.hideSoftInputFromWindow(windowToken, 0)
        input.clearFocus()
    }

    fun search() {
        job?.cancel()
        val query = query.trim()
        clear.isInvisible = input.text.isEmpty()
        if (query.isEmpty()) {
            list.show(listOf())
            emptyText.isVisible = false
            return
        }

        job = scope.launch {
            val found =
                withContext(dispatcher) {
                    ensureActive()
                    find(query).also { ensureActive() }
                }
            list.show(found)
            emptyText.isVisible = found.isEmpty()
        }
    }

    private suspend fun find(query: String): List<LiteRow> {
        val library = musicRepository.library ?: return listOf()
        val results =
            searchEngine.search(
                SearchEngine.Items(
                    songs = library.songs,
                    albums = library.albums,
                    artists = library.artists,
                    genres = library.genres,
                    playlists = library.playlists,
                ),
                query,
            )
        val artists = SORT.artists(results.artists ?: listOf())
        val named = SORT.albums(results.albums ?: listOf())
        val byArtists = artists.flatMap { SORT.albums(it.explicitAlbums) }
        return buildList {
            fun <T> addAll(title: Int, music: List<T>, create: (T) -> LiteRow) {
                if (music.isNotEmpty()) add(LiteRow.Section(title))
                music.mapTo(this, create)
            }
            addAll(R.string.lbl_artists, artists, rowFactory::artist)
            addAll(R.string.lbl_albums, (named + byArtists).distinctBy { it.uid }) {
                rowFactory.album(it)
            }
            addAll(R.string.lbl_genres, SORT.genres(results.genres ?: listOf()), rowFactory::genre)
            addAll(
                R.string.lbl_playlists,
                SORT.playlists(results.playlists ?: listOf()),
                rowFactory::playlist,
            )
            addAll(R.string.lbl_songs, SORT.songs(results.songs ?: listOf())) {
                rowFactory.song(it)
            }
        }
    }

    private companion object {

        val SORT = Sort(Sort.Mode.ByName, Sort.Direction.ASCENDING)
    }
}
