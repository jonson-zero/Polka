/*
 * Copyright (c) 2026 Auxio Project
 * LiteQueueView.kt is part of Auxio.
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
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.Job
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.mainCover
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.musikr.Song

@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
internal class LiteQueueView(
    context: Context,
    private val playbackManager: PlaybackStateManager,
    private val covers: LiteCovers,
    private val onClose: () -> Unit,
) : SwipeLayout(context) {
    private val adapter = QueueAdapter()
    private val layoutManager = LinearLayoutManager(context)
    private val touchHelper = ItemTouchHelper(TouchCallback())
    private val coverSize = dp(48)
    private val header = createHeader()
    private val list =
        RecyclerView(context).apply {
            layoutManager = this@LiteQueueView.layoutManager
            adapter = this@LiteQueueView.adapter
            setHasFixedSize(true)
            itemAnimator = null
            clipToPadding = false
            recycledViewPool.setMaxRecycledViews(0, 24)
        }

    private var songs = listOf<Song>()
    private var index = 0
    private var drag: Drag? = null

    var isActive = false
        set(value) {
            if (field == value) return
            field = value
            scrollToCurrent()
        }

    private class Drag(val songs: MutableList<Song>, val from: Int) {
        var to = from
    }

    init {
        setBackgroundColor(LiteStyle.background)
        isClickable = true
        touchHelper.attachToRecyclerView(list)
        val content =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(header, MATCH, WRAP)
                addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
            }
        addView(content, MATCH, MATCH)
    }

    fun setInsets(left: Int, top: Int, right: Int, bottom: Int) {
        updatePadding(left = left, top = top, right = right)
        list.updatePadding(bottom = bottom)
    }

    override fun onSwipe(direction: Swipe, startX: Float, startY: Float): Boolean {
        if (direction != Swipe.DOWN || startY > paddingTop + header.height) return false
        onClose()
        return true
    }

    private fun createHeader() =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            val close = context.iconButton(R.string.lbl_close_queue)
            close.setImageResource(R.drawable.ic_down_24)
            close.setOnClickListener { onClose() }
            val title = context.text(18f, LiteStyle.text)
            title.setText(R.string.lbl_queue)
            val clear = context.iconButton(R.string.lbl_clear_queue)
            clear.setImageResource(R.drawable.ic_clear_all_24)
            clear.setOnClickListener { confirmClear() }
            addView(close, dp(56), dp(56))
            addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(clear, dp(56), dp(56))
        }

    private fun confirmClear() {
        if (songs.size < 2) return
        AlertDialog.Builder(context)
            .setTitle(R.string.lbl_clear_queue)
            .setMessage(R.string.lng_clear_queue)
            .setPositiveButton(R.string.lbl_clear) { _, _ -> playbackManager.clearQueue() }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    fun replace(queue: List<Song>, index: Int) {
        drag = null
        songs = queue
        this.index = index
        adapter.notifyDataSetChanged()
        scrollToCurrent()
    }

    fun change(queue: List<Song>, index: Int, instructions: UpdateInstructions) {
        val oldSize = songs.size
        val isAlreadyShown = songs == queue
        drag = null
        songs = queue
        this.index = index
        if (!isActive) scrollToCurrent()
        when {
            instructions is UpdateInstructions.Add && oldSize + instructions.size == queue.size ->
                adapter.notifyItemRangeInserted(instructions.at, instructions.size)
            instructions is UpdateInstructions.Remove &&
                oldSize - instructions.size == queue.size ->
                adapter.notifyItemRangeRemoved(instructions.at, instructions.size)
            // Dragging has already moved the row.
            instructions is UpdateInstructions.Move && isAlreadyShown -> {}
            else -> {
                adapter.notifyDataSetChanged()
                return
            }
        }
        adapter.notifyItemRangeChanged(0, queue.size)
    }

    fun setIndex(index: Int) {
        val old = this.index
        if (old == index) return
        val wasVisible = isVisible(old)
        this.index = index
        adapter.notifyItemRangeChanged(min(old, index), abs(old - index) + 1)
        if (!isActive || (wasVisible && !isVisible(index))) {
            scrollToCurrent()
        }
    }

    private fun isVisible(position: Int) =
        position in
            layoutManager.findFirstCompletelyVisibleItemPosition()..layoutManager
                    .findLastCompletelyVisibleItemPosition()

    private fun scrollToCurrent() {
        layoutManager.scrollToPositionWithOffset((index - 1).coerceAtLeast(0), 0)
    }

    private fun drop() {
        val drag = drag ?: return
        this.drag = null
        if (drag.from == drag.to) return
        playbackManager.moveQueueItem(drag.from, drag.to)
    }

    private inner class QueueHolder(val view: QueueRowView) : RecyclerView.ViewHolder(view) {
        private var job: Job? = null

        init {
            view.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            view.setOnClickListener {
                val position = bindingAdapterPosition
                if (position in songs.indices) playbackManager.goto(position)
            }
            view.onHandleTouched = { touchHelper.startDrag(this) }
        }

        fun bind(song: Song, isCurrent: Boolean, isPlayed: Boolean) {
            job?.cancel()
            view.alpha = if (isPlayed) PLAYED_ALPHA else 1f
            val cover = song.mainCover
            val cached = cover?.let { covers.cached(it, coverSize) }
            view.bind(
                song.name.resolve(view.context),
                song.artists.resolveNames(view.context),
                cached,
                isCurrent,
            )
            if (cached == null && cover != null) {
                job = covers.load(cover, coverSize, view::setCover)
            }
        }
    }

    private inner class QueueAdapter : RecyclerView.Adapter<QueueHolder>() {
        override fun getItemCount() = songs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            QueueHolder(QueueRowView(parent.context, coverSize))

        override fun onBindViewHolder(holder: QueueHolder, position: Int) =
            holder.bind(songs[position], position == index, position < index)
    }

    private inner class TouchCallback :
        ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            ItemTouchHelper.START,
        ) {
        override fun isLongPressDragEnabled() = false

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                val copy = songs.toMutableList()
                drag = Drag(copy, viewHolder.bindingAdapterPosition)
                songs = copy
            }
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            val drag = drag ?: return false
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from !in songs.indices || to !in songs.indices) return false
            drag.songs.add(to, drag.songs.removeAt(from))
            drag.to = to
            when (index) {
                from -> index = to
                in (from + 1)..to -> index--
                in to until from -> index++
            }
            adapter.notifyItemMoved(from, to)
            return true
        }

        override fun clearView(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ) {
            super.clearView(recyclerView, viewHolder)
            // This can be called during a layout, when the list must not be changed.
            recyclerView.post { drop() }
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            val position = viewHolder.bindingAdapterPosition
            if (position in songs.indices) playbackManager.removeQueueItem(position)
        }
    }
}

private const val PLAYED_ALPHA = 0.45f

@SuppressLint("ViewConstructor")
internal class QueueRowView(context: Context, private val coverSize: Int) :
    CoverRowView(context, coverSize) {
    private val handle = context.getDrawable(R.drawable.ic_handle_24)?.mutate()
    private val handleWidth = dp(56)

    var onHandleTouched: (() -> Unit)? = null

    override val endSpace
        get() = handleWidth

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.x >= width - handleWidth) {
            onHandleTouched?.invoke()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val handle = handle ?: return
        val size = dp(24)
        val left = width - (handleWidth + size) / 2
        val top = (height - size) / 2
        handle.setBounds(left, top, left + size, top + size)
        handle.setTint(LiteStyle.textDim)
        handle.draw(canvas)
    }
}
