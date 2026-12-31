/*
 * Copyright (c) 2026 Auxio Project
 * LiteRows.kt is part of Auxio.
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
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.mainCover
import org.oxycblt.auxio.list.ListSettings
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.state.ShuffleMode
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.covers.Cover

internal sealed interface LiteRow {
    class Section(val title: Int) : LiteRow

    class Title(
        val title: String,
        val subtitle: String,
        val onPlay: (ShuffleMode) -> Unit,
        val onMore: () -> Unit,
    ) : LiteRow

    class Item(
        val title: String,
        val subtitle: String,
        val cover: Cover?,
        val song: Song? = null,
        val isMovable: Boolean = false,
        val isSmart: () -> Boolean = { false },
        val onTouch: () -> Unit = {},
        val onMore: () -> Unit,
        val onClick: () -> Unit,
    ) : LiteRow
}

internal class LiteRowFactory(
    private val context: Context,
    private val listSettings: ListSettings,
    private val listener: Listener,
) {
    interface Listener {
        fun isSmart(playlist: Playlist): Boolean

        fun onPrepareAlbum(album: Album)

        fun onOpenAlbum(album: Album)

        fun onPrepareParent(parent: MusicParent)

        fun onOpenParent(parent: MusicParent)

        fun onPlaySong(song: Song, parent: MusicParent?)

        fun onPlayParent(parent: MusicParent, shuffle: ShuffleMode)

        fun onParentMenu(parent: MusicParent)

        fun onSongMenu(song: Song, parent: MusicParent?)
    }

    fun album(album: Album, subtitle: String = album.artists.resolveNames(context)) =
        LiteRow.Item(
            album.name.resolve(context),
            subtitle,
            album.mainCover,
            onTouch = { listener.onPrepareAlbum(album) },
            onMore = { listener.onParentMenu(album) },
            onClick = { listener.onOpenAlbum(album) },
        )

    fun artist(artist: Artist) = parent(artist, albumCount(artist), artist.covers.covers)

    fun playlist(playlist: Playlist) = parent(playlist, songCount(playlist), playlist.covers.covers)

    fun genre(genre: Genre) = parent(genre, songCount(genre), genre.covers.covers)

    private fun parent(parent: MusicParent, subtitle: String, covers: List<Cover>) =
        LiteRow.Item(
            parent.name.resolve(context),
            subtitle,
            covers.firstOrNull(),
            isSmart = { parent is Playlist && listener.isSmart(parent) },
            onTouch = { listener.onPrepareParent(parent) },
            onMore = { listener.onParentMenu(parent) },
            onClick = { listener.onOpenParent(parent) },
        )

    fun song(song: Song, parent: MusicParent? = null): LiteRow.Item {
        val artists = song.artists.resolveNames(context)
        val album = song.album.name.resolve(context)
        return LiteRow.Item(
            song.name.resolve(context),
            "$artists · $album",
            song.mainCover,
            song,
            isMovable = parent is Playlist,
            onMore = { listener.onSongMenu(song, parent) },
            onClick = { listener.onPlaySong(song, parent) },
        )
    }

    private companion object {
        val ALBUM_SORT = Sort(Sort.Mode.ByDate, Sort.Direction.DESCENDING)
    }

    fun page(parent: MusicParent): List<LiteRow> = buildList {
        add(
            LiteRow.Title(
                parent.name.resolve(context),
                if (parent is Artist && parent.allAlbums.isNotEmpty()) {
                    "${albumCount(parent)} · ${songCount(parent)}"
                } else {
                    songCount(parent)
                },
                onPlay = { listener.onPlayParent(parent, it) },
                onMore = { listener.onParentMenu(parent) },
            ),
        )
        if (parent is Artist) {
            val albums = ALBUM_SORT.albums(parent.allAlbums)
            if (albums.isNotEmpty()) add(LiteRow.Section(R.string.lbl_albums))
            albums.mapTo(this) { album(it, songCount(it)) }
            add(LiteRow.Section(R.string.lbl_songs))
        }
        listSettings.songsOf(parent).mapTo(this) { song(it, parent) }
    }

    private val Artist.allAlbums
        get() = (explicitAlbums + implicitAlbums).distinctBy { it.uid }

    private fun albumCount(artist: Artist): String {
        val count = artist.allAlbums.size
        return if (count > 0) context.getPlural(R.plurals.fmt_album_count, count)
        else songCount(artist)
    }

    private fun songCount(parent: MusicParent) =
        context.getPlural(R.plurals.fmt_song_count, parent.songs.size)
}

internal fun ListSettings.songsOf(parent: MusicParent): List<Song> =
    when (parent) {
        is Album -> albumSongSort.songs(parent.songs)
        is Artist -> artistSongSort.songs(parent.songs)
        is Playlist -> parent.songs
        else -> genreSongSort.songs(parent.songs)
    }

@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
internal class LiteRowList(
    context: Context,
    private val covers: LiteCovers,
    private val ratings: LiteRatings,
) : RecyclerView(context) {
    private val coverSize = dp(ROW_COVER_SIZE_DP)
    private val rowAdapter = RowAdapter()
    private var rows = listOf<LiteRow>()
    private var current: Song? = null
    private val touchHelper = ItemTouchHelper(MoveCallback())
    private var movedRows: List<LiteRow>? = null
    private val smartIcon =
        context.getDrawable(R.drawable.ic_smart_24)?.mutate()?.apply { setTint(LiteStyle.textDim) }

    var onSongsMoved: ((List<Song>) -> Unit)? = null

    init {
        // Must come first to get touches before the handles that move songs.
        addScrollbar()
        touchHelper.attachToRecyclerView(this)
        layoutManager = LinearLayoutManager(context)
        adapter = rowAdapter
        setHasFixedSize(true)
        itemAnimator = null
        clipToPadding = false
        recycledViewPool.setMaxRecycledViews(TYPE_ITEM, 24)
        recycledViewPool.setMaxRecycledViews(TYPE_MOVABLE, 24)
    }

    val isEmpty
        get() = rows.isEmpty()

    fun show(rows: List<LiteRow>, keepPosition: Boolean = false) {
        this.rows = rows
        rowAdapter.notifyDataSetChanged()
        if (!keepPosition) scrollToPosition(0)
    }

    fun refresh() = rowAdapter.notifyDataSetChanged()

    fun setCurrent(song: Song?) {
        if (song == current) return
        val old = current
        current = song
        rows.forEachIndexed { index, row ->
            val rowSong = (row as? LiteRow.Item)?.song
            if (rowSong != null && (rowSong == old || rowSong == song)) {
                rowAdapter.notifyItemChanged(index)
            }
        }
    }

    private class SectionHolder(val view: TextView) : ViewHolder(view)

    private class TitleHolder(view: LinearLayout) : ViewHolder(view) {
        private val title = view.context.text(22f, LiteStyle.text)
        private val subtitle = view.context.text(14f, LiteStyle.textDim)
        private var row: LiteRow.Title? = null

        init {
            val space = view.dp(16)
            view.layoutParams = LayoutParams(MATCH, WRAP)
            view.orientation = LinearLayout.VERTICAL
            view.setPadding(space, space, 0, 0)
            title.maxLines = 3
            view.addView(title)
            view.addView(subtitle)
            val more = view.context.iconButton(R.string.lbl_more)
            more.setImageResource(R.drawable.ic_more_24)
            more.setOnClickListener { row?.onMore?.invoke() }
            val buttons =
                LinearLayout(view.context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(button(R.string.lbl_play, ShuffleMode.OFF))
                    addView(button(R.string.lbl_shuffle, ShuffleMode.ON))
                    addView(more, dp(48), dp(48))
                }
            view.addView(buttons)
        }

        private fun button(name: Int, mode: ShuffleMode) =
            itemView.context.text(14f, LiteStyle.accent).apply {
                setText(name)
                setPadding(0, dp(14), dp(20), dp(14))
                addTouchFeedback()
                setOnClickListener { row?.onPlay?.invoke(mode) }
            }

        fun bind(row: LiteRow.Title) {
            this.row = row
            title.text = row.title
            subtitle.text = row.subtitle
        }
    }

    private inner class ItemHolder(val view: CoverRowView) : ViewHolder(view) {
        private var item: LiteRow.Item? = null
        private var job: Job? = null

        init {
            view.layoutParams = LayoutParams(MATCH, WRAP)
            (view as? QueueRowView)?.onHandleTouched = { touchHelper.startDrag(this) }
            view.setOnClickListener { item?.onClick?.invoke() }
            view.setOnLongClickListener {
                item?.onMore?.invoke()
                true
            }
            @SuppressLint("ClickableViewAccessibility")
            view.setOnTouchListener { _, event ->
                if (
                    event.actionMasked == MotionEvent.ACTION_DOWN &&
                        scrollState == SCROLL_STATE_IDLE
                ) {
                    item?.onTouch?.invoke()
                }
                false
            }
        }

        fun bind(item: LiteRow.Item) {
            this.item = item
            job?.cancel()
            val cached = item.cover?.let { covers.cached(it, coverSize) }
            val rating = item.song?.let(ratings::text).orEmpty()
            view.bind(
                item.title,
                if (rating.isEmpty()) item.subtitle else "$rating · ${item.subtitle}",
                cached,
                item.song != null && item.song == current,
            )
            val isSmart = item.isSmart()
            view.setIcon(smartIcon.takeIf { isSmart })
            if (isSmart) {
                val name = context.getString(R.string.lbl_smart_playlist)
                view.contentDescription = "${view.contentDescription}, $name"
            }
            if (cached == null && item.cover != null) {
                job = covers.load(item.cover, coverSize, view::setCover)
            }
        }
    }

    private inner class MoveCallback :
        ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun isLongPressDragEnabled() = false

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: ViewHolder,
            target: ViewHolder,
        ): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from !in rows.indices || target.itemViewType != TYPE_MOVABLE) return false
            val moved = rows.toMutableList()
            moved.add(to, moved.removeAt(from))
            rows = moved
            movedRows = moved
            rowAdapter.notifyItemMoved(from, to)
            return true
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            val moved = movedRows ?: return
            movedRows = null
            if (moved !== rows) return
            onSongsMoved?.invoke(moved.mapNotNull { (it as? LiteRow.Item)?.song })
        }

        override fun onSwiped(viewHolder: ViewHolder, direction: Int) {}
    }

    private inner class RowAdapter : Adapter<ViewHolder>() {
        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) =
            when (val row = rows[position]) {
                is LiteRow.Section -> TYPE_SECTION
                is LiteRow.Title -> TYPE_TITLE
                is LiteRow.Item -> if (row.isMovable) TYPE_MOVABLE else TYPE_ITEM
            }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            when (viewType) {
                TYPE_SECTION -> {
                    val section = parent.context.text(14f, LiteStyle.accent)
                    section.setPadding(dp(16), dp(16), dp(16), dp(8))
                    SectionHolder(section)
                }
                TYPE_TITLE -> TitleHolder(LinearLayout(parent.context))
                TYPE_MOVABLE -> ItemHolder(QueueRowView(parent.context, coverSize))
                else -> ItemHolder(CoverRowView(parent.context, coverSize))
            }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is LiteRow.Section -> (holder as SectionHolder).view.setText(row.title)
                is LiteRow.Title -> (holder as TitleHolder).bind(row)
                is LiteRow.Item -> (holder as ItemHolder).bind(row)
            }
        }
    }

    companion object {
        const val ROW_COVER_SIZE_DP = 48
        private const val TYPE_SECTION = 0
        private const val TYPE_TITLE = 1
        private const val TYPE_ITEM = 2
        private const val TYPE_MOVABLE = 3
    }
}
