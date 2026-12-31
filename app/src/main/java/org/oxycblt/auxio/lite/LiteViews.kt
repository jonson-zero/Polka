/*
 * Copyright (c) 2026 Auxio Project
 * LiteViews.kt is part of Auxio.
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
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.min

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

internal fun Context.dp(value: Number) =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    )

private fun Context.textPaint(sp: Float, textColor: Int, bold: Boolean = false) =
    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
        color = textColor
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

private val Paint.lineHeight
    get() = fontMetrics.run { descent - ascent }

internal fun View.dp(value: Int) = context.dp(value).toInt()

internal fun Context.text(sp: Float, textColor: Int) =
    TextView(this).apply {
        textSize = sp
        setTextColor(textColor)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

internal fun Context.iconButton(description: Int) =
    ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(LiteStyle.text)
        contentDescription = context.getString(description)
        addTouchFeedback()
    }

/** A ripple keeps animating for over a second and redraws the whole list for each frame. */
internal fun View.addTouchFeedback() {
    foreground =
        StateListDrawable().apply {
            val highlight = ColorDrawable(LiteStyle.pressed)
            addState(intArrayOf(android.R.attr.state_pressed), highlight)
            addState(intArrayOf(android.R.attr.state_focused), highlight)
        }
}

internal class CoverPainter(context: Context) {
    private val radius = if (LiteStyle.areCoversRound) context.dp(12) else 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LiteStyle.empty }
    private val matrix = Matrix()

    var bitmap: Bitmap? = null
        set(value) {
            if (field === value) return
            field = value
            paint.shader = value?.let {
                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
        }

    fun draw(canvas: Canvas, left: Float, top: Float, size: Float) {
        val bitmap = bitmap
        if (bitmap != null) {
            matrix.setScale(size / bitmap.width, size / bitmap.height)
            matrix.postTranslate(left, top)
            paint.shader.setLocalMatrix(matrix)
        }
        canvas.drawRoundRect(
            left,
            top,
            left + size,
            top + size,
            radius,
            radius,
            if (bitmap != null) paint else emptyPaint,
        )
    }
}

internal class LiteCoverView(context: Context) : View(context) {
    private val cover = CoverPainter(context)

    fun setCover(bitmap: Bitmap?) {
        cover.bitmap = bitmap
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size =
            min(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) = cover.draw(canvas, 0f, 0f, width.toFloat())
}

internal class AlbumTileView(
    context: Context,
    spacing: Int,
    private val hasCaptions: Boolean,
) : View(context) {
    private val inset = context.dp(spacing) / 2
    private val cover = CoverPainter(context)
    private val titlePaint = context.textPaint(14f, LiteStyle.text, bold = true)
    private val subtitlePaint = context.textPaint(12f, LiteStyle.textDim)
    private val gap = context.dp(4)
    private var title = ""
    private var subtitle = ""
    private var shownTitle: CharSequence = ""
    private var shownSubtitle: CharSequence = ""

    var onTouched: (() -> Unit)? = null

    init {
        addTouchFeedback()
    }

    fun bind(title: String, subtitle: String, bitmap: Bitmap?) {
        this.title = title
        this.subtitle = subtitle
        contentDescription = "$title, $subtitle"
        cover.bitmap = bitmap
        ellipsize()
        invalidate()
    }

    fun setCover(bitmap: Bitmap?) {
        cover.bitmap = bitmap
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onTouched?.invoke()
        }
        return super.onTouchEvent(event)
    }

    private fun ellipsize() {
        val available = width - 2 * maxOf(inset, 2 * gap)
        if (available <= 0) return
        shownTitle = TextUtils.ellipsize(title, titlePaint, available, TextUtils.TruncateAt.END)
        shownSubtitle =
            TextUtils.ellipsize(subtitle, subtitlePaint, available, TextUtils.TruncateAt.END)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val text =
            if (hasCaptions) titlePaint.lineHeight + subtitlePaint.lineHeight + 4 * gap else 0f
        setMeasuredDimension(width, (width + text).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = ellipsize()

    override fun onDraw(canvas: Canvas) {
        val size = width - 2 * inset
        cover.draw(canvas, inset, inset, size)
        if (!hasCaptions) return
        val start = maxOf(inset, 2 * gap)
        var y = inset + size + 1.5f * gap - titlePaint.fontMetrics.ascent
        canvas.drawText(shownTitle, 0, shownTitle.length, start, y, titlePaint)
        y += titlePaint.fontMetrics.descent - subtitlePaint.fontMetrics.ascent
        canvas.drawText(shownSubtitle, 0, shownSubtitle.length, start, y, subtitlePaint)
    }
}

internal open class CoverRowView(context: Context, private val coverSize: Int) : View(context) {
    private val cover = CoverPainter(context)
    private val titlePaint = context.textPaint(16f, LiteStyle.text)
    private val subtitlePaint = context.textPaint(13f, LiteStyle.textDim)
    private val space = context.dp(16)
    private val textStart = 2 * space + coverSize
    private val rowHeight =
        maxOf(
                coverSize + context.dp(12),
                titlePaint.lineHeight + subtitlePaint.lineHeight + context.dp(12),
            )
            .toInt()
    private var title = ""
    private var subtitle = ""
    private var shownTitle: CharSequence = ""
    private var shownSubtitle: CharSequence = ""
    private val iconSize = context.dp(16).toInt()
    private val iconSpace = context.dp(6)
    private var icon: Drawable? = null

    /** Shown before the subtitle. */
    fun setIcon(icon: Drawable?) {
        if (icon == this.icon) return
        this.icon = icon
        ellipsize()
        invalidate()
    }

    private val subtitleStart
        get() = if (icon != null) iconSize + iconSpace else 0f

    protected open val endSpace: Int
        get() = 0

    init {
        addTouchFeedback()
        // Items are drawn above each other while they are moved.
        setBackgroundColor(LiteStyle.background)
    }

    fun bind(title: String, subtitle: String, bitmap: Bitmap?, isCurrent: Boolean) {
        this.title = title
        this.subtitle = subtitle
        contentDescription = "$title, $subtitle"
        titlePaint.color = if (isCurrent) LiteStyle.accent else LiteStyle.text
        cover.bitmap = bitmap
        ellipsize()
        invalidate()
    }

    fun setCover(bitmap: Bitmap?) {
        cover.bitmap = bitmap
        invalidate()
    }

    private fun ellipsize() {
        val available = width - textStart - maxOf(space, endSpace.toFloat())
        if (available <= 0) return
        shownTitle = TextUtils.ellipsize(title, titlePaint, available, TextUtils.TruncateAt.END)
        shownSubtitle =
            TextUtils.ellipsize(
                subtitle,
                subtitlePaint,
                available - subtitleStart,
                TextUtils.TruncateAt.END,
            )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rowHeight)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = ellipsize()

    override fun onDraw(canvas: Canvas) {
        cover.draw(canvas, space, (height - coverSize) / 2f, coverSize.toFloat())
        var y = (height - titlePaint.lineHeight - subtitlePaint.lineHeight) / 2
        y -= titlePaint.fontMetrics.ascent
        canvas.drawText(shownTitle, 0, shownTitle.length, textStart, y, titlePaint)
        y += titlePaint.fontMetrics.descent - subtitlePaint.fontMetrics.ascent
        val x = textStart + subtitleStart
        canvas.drawText(shownSubtitle, 0, shownSubtitle.length, x, y, subtitlePaint)
        icon?.let {
            val center =
                y + (subtitlePaint.fontMetrics.ascent + subtitlePaint.fontMetrics.descent) / 2
            val left = textStart.toInt()
            val top = (center - iconSize / 2f).toInt()
            it.setBounds(left, top, left + iconSize, top + iconSize)
            it.draw(canvas)
        }
    }
}

internal enum class Swipe {
    UP,
    DOWN,
    LEFT,
    RIGHT,
}

internal abstract class SwipeLayout(context: Context) : FrameLayout(context) {
    private val detector =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                private val minDistance = dp(48)
                private val minVelocity = dp(300)

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    val dx = e2.x - (e1 ?: return false).x
                    val dy = e2.y - e1.y
                    val direction =
                        when {
                            abs(dy) > 2 * abs(dx) ->
                                if (abs(dy) < minDistance || abs(velocityY) < minVelocity) null
                                else if (dy < 0) Swipe.UP else Swipe.DOWN
                            abs(dx) > 2 * abs(dy) ->
                                if (abs(dx) < minDistance || abs(velocityX) < minVelocity) null
                                else if (dx < 0) Swipe.LEFT else Swipe.RIGHT
                            else -> null
                        }
                    return direction != null && onSwipe(direction, e1.x, e1.y)
                }
            },
        )

    protected abstract fun onSwipe(direction: Swipe, startX: Float, startY: Float): Boolean

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (detector.onTouchEvent(event)) {
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            return true
        }
        return super.dispatchTouchEvent(event)
    }
}

internal class SongRowView(context: Context, private val coverSize: Int) : View(context) {
    private val cover = CoverPainter(context)
    private val titlePaint = context.textPaint(16f, LiteStyle.text)
    private val dimPaint = context.textPaint(13f, LiteStyle.textDim)
    private val rowHeight = maxOf(coverSize + context.dp(12), titlePaint.lineHeight * 2).toInt()
    private val inset = context.dp(16)
    private val coverStart = inset + dimPaint.measureText("000") + context.dp(6)
    private val titleStart = coverStart + coverSize + context.dp(12)
    private var number = ""
    private var title = ""
    private var duration = ""
    private var shownTitle: CharSequence = ""

    init {
        addTouchFeedback()
    }

    fun bind(
        number: String,
        title: String,
        duration: String,
        bitmap: Bitmap?,
        isCurrent: Boolean,
    ) {
        this.number = number
        this.title = title
        this.duration = duration
        contentDescription = title
        titlePaint.color = if (isCurrent) LiteStyle.accent else LiteStyle.text
        cover.bitmap = bitmap
        ellipsize()
        invalidate()
    }

    fun setCover(bitmap: Bitmap?) {
        cover.bitmap = bitmap
        invalidate()
    }

    private fun ellipsize() {
        val available = width - titleStart - 2 * inset - dimPaint.measureText(duration)
        if (available <= 0) return
        shownTitle = TextUtils.ellipsize(title, titlePaint, available, TextUtils.TruncateAt.END)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rowHeight)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = ellipsize()

    override fun onDraw(canvas: Canvas) {
        val center = height / 2f
        val titleY = center - (titlePaint.ascent() + titlePaint.descent()) / 2
        val dimY = center - (dimPaint.ascent() + dimPaint.descent()) / 2
        canvas.drawText(number, inset, dimY, dimPaint)
        cover.draw(canvas, coverStart, (height - coverSize) / 2f, coverSize.toFloat())
        canvas.drawText(shownTitle, 0, shownTitle.length, titleStart, titleY, titlePaint)
        canvas.drawText(duration, width - inset - dimPaint.measureText(duration), dimY, dimPaint)
    }
}
