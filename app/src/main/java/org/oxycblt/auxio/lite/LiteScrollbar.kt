/*
 * Copyright (c) 2026 Auxio Project
 * LiteScrollbar.kt is part of Auxio.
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

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

internal fun RecyclerView.addScrollbar() {
    val scrollbar = LiteScrollbar(this)
    addItemDecoration(scrollbar)
    addOnItemTouchListener(scrollbar)
    addOnScrollListener(scrollbar.scrollListener)
}

private class LiteScrollbar(private val list: RecyclerView) :
    RecyclerView.ItemDecoration(), RecyclerView.OnItemTouchListener {
    private val width = list.context.dp(4)
    private val dragWidth = list.context.dp(6)
    private val height = list.context.dp(48)
    private val margin = list.context.dp(3)
    private val outline = list.context.dp(1)
    private val touchWidth = list.context.dp(28)
    private val touchMargin = list.context.dp(8)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = RectF()

    private var alpha = 0f
    private var isShown = false
    private var animator: ValueAnimator? = null
    private var drag: Drag? = null
    private val hide = Runnable { setShown(false) }

    private class Drag(val touchOffset: Float, val rowHeight: Float, val scrollable: Float) {
        var fraction = 0f
    }

    val scrollListener =
        object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy == 0 || !isNeeded()) return
                setShown(true)
                hideLater()
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE && isShown) excludeBackGesture()
            }
        }

    private val isAtLeft
        get() = list.layoutDirection == View.LAYOUT_DIRECTION_RTL

    private val scrollable
        get() = (list.computeVerticalScrollRange() - list.computeVerticalScrollExtent()).toFloat()

    private val trackTop
        get() = list.paddingTop + margin

    private val trackLength
        get() = list.height - list.paddingBottom - margin - height - trackTop

    private fun isNeeded() =
        trackLength > 0 &&
            list.computeVerticalScrollRange() >= 2 * list.computeVerticalScrollExtent()

    private fun setShown(isShown: Boolean) {
        if (this.isShown == isShown) return
        this.isShown = isShown
        if (!isShown) ViewCompat.setSystemGestureExclusionRects(list, listOf())
        animator?.cancel()
        animator =
            ValueAnimator.ofFloat(alpha, if (isShown) 1f else 0f).apply {
                duration = if (isShown) SHOW_MS else HIDE_MS
                addUpdateListener {
                    alpha = it.animatedValue as Float
                    list.invalidate()
                }
                start()
            }
    }

    private fun hideLater() {
        list.removeCallbacks(hide)
        if (drag == null) list.postDelayed(hide, HIDE_DELAY_MS)
    }

    private fun updateThumb() {
        val fraction =
            drag?.fraction
                ?: when {
                    !list.canScrollVertically(1) -> 1f
                    !list.canScrollVertically(-1) -> 0f
                    else -> list.computeVerticalScrollOffset() / scrollable.coerceAtLeast(1f)
                }.coerceIn(0f, 1f)
        val width = if (drag != null) dragWidth else width
        val left = if (isAtLeft) margin else list.width - margin - width
        val top = trackTop + fraction * trackLength
        thumb.set(left, top, left + width, top + height)
    }

    /** Without this, holding the thumb and moving slightly sideways would go back. */
    private fun excludeBackGesture() {
        updateThumb()
        val left = if (isAtLeft) 0 else (list.width - touchWidth).toInt()
        val rect =
            Rect(
                left,
                (thumb.top - touchMargin).toInt(),
                left + touchWidth.toInt(),
                (thumb.bottom + touchMargin).toInt(),
            )
        ViewCompat.setSystemGestureExclusionRects(list, listOf(rect))
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (alpha == 0f || !isNeeded()) return
        updateThumb()
        paint.color = if (drag != null) LiteStyle.accent else LiteStyle.textDim
        paint.alpha = (alpha * 255).roundToInt()
        // Keeps the thumb visible on top of covers with a similar color.
        outlinePaint.color = LiteStyle.background
        outlinePaint.alpha = (alpha * 160).roundToInt()
        val radius = thumb.width() / 2
        thumb.inset(-outline, -outline)
        canvas.drawRoundRect(thumb, radius + outline, radius + outline, outlinePaint)
        thumb.inset(outline, outline)
        canvas.drawRoundRect(thumb, radius, radius, paint)
    }

    override fun onInterceptTouchEvent(list: RecyclerView, event: MotionEvent): Boolean {
        if (drag != null) return true
        if (event.actionMasked != MotionEvent.ACTION_DOWN || !isShown || !isNeeded()) return false
        updateThumb()
        val isOnThumb =
            (if (isAtLeft) event.x <= touchWidth else event.x >= list.width - touchWidth) &&
                event.y in thumb.top - touchMargin..thumb.bottom + touchMargin
        if (!isOnThumb) return false
        list.stopScroll()
        val spans = (list.layoutManager as? GridLayoutManager)?.spanCount ?: 1
        val rows = (list.adapter?.itemCount ?: 0).ceilDiv(spans)
        // The estimated height changes with the rows on screen, which would make the list jump.
        drag =
            Drag(
                event.y - thumb.top,
                list.computeVerticalScrollRange().toFloat() / rows,
                scrollable,
            )
        list.removeCallbacks(hide)
        list.parent.requestDisallowInterceptTouchEvent(true)
        drag?.fraction = (thumb.top - trackTop) / trackLength
        list.invalidate()
        return true
    }

    override fun onTouchEvent(list: RecyclerView, event: MotionEvent) {
        val drag = drag ?: return
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val top = event.y - drag.touchOffset - trackTop
                val fraction = (top / trackLength).coerceIn(0f, 1f)
                if (fraction == drag.fraction) return
                drag.fraction = fraction
                scrollTo(drag)
                list.invalidate()
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                this.drag = null
                excludeBackGesture()
                hideLater()
                list.invalidate()
            }
        }
    }

    private fun scrollTo(drag: Drag) {
        val manager = list.layoutManager as LinearLayoutManager
        val spans = (manager as? GridLayoutManager)?.spanCount ?: 1
        val offset = drag.fraction * drag.scrollable
        val row = (offset / drag.rowHeight).toInt()
        val rowOffset = (row * drag.rowHeight - offset).roundToInt()
        manager.scrollToPositionWithOffset(row * spans, rowOffset)
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    private fun Int.ceilDiv(other: Int) = ((this + other - 1) / other).coerceAtLeast(1)

    private companion object {
        const val SHOW_MS = 150L
        const val HIDE_MS = 500L
        const val HIDE_DELAY_MS = 1500L
    }
}
