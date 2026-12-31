/*
 * Copyright (c) 2026 Auxio Project
 * LitePlayerView.kt is part of Auxio.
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
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import kotlin.math.min
import kotlinx.coroutines.Job
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.mainCover
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.formatDurationMs
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.musikr.Song

@SuppressLint("ViewConstructor")
internal class LitePlayerView(
    context: Context,
    private val playbackManager: PlaybackStateManager,
    private val covers: LiteCovers,
    private val ratings: LiteRatings,
    private val listener: Listener,
) : SwipeLayout(context) {
    interface Listener {
        fun onClosePlayer()

        fun onOpenQueue()

        fun onOpenAlbum(song: Song)

        fun onOpenArtist(song: Song)

        fun onRate(song: Song)

        fun onShuffleMenu()

        fun onSongMenu(song: Song)
    }

    private val isLandscape =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val coverSize =
        resources.displayMetrics.run {
            if (isLandscape) min(heightPixels, widthPixels / 2) else widthPixels - 2 * dp(24)
        }
    private val cover = LiteCoverView(context)
    private val title = context.text(22f, LiteStyle.text)
    private val artist = context.text(16f, LiteStyle.textDim)
    private val album = context.text(14f, LiteStyle.accent)
    private val rating = context.text(16f, LiteStyle.textDim)
    private val elapsed = context.text(12f, LiteStyle.textDim)
    private val duration = context.text(12f, LiteStyle.textDim)
    private val seekBar = SeekBar(context)
    private val shuffle = context.iconButton(R.string.desc_shuffle)
    private val previous = context.iconButton(R.string.desc_skip_prev)
    private val playPause = context.iconButton(R.string.desc_play_pause)
    private val next = context.iconButton(R.string.desc_skip_next)
    private val repeat = context.iconButton(R.string.desc_change_repeat)
    private var song: Song? = null
    private var coverJob: Job? = null
    private var nextCoverJob: Job? = null
    private var isSeeking = false

    var isActive = false
        set(value) {
            field = value
            updatePosition()
        }

    private val positionUpdater = Runnable { updatePosition() }

    init {
        setBackgroundColor(LiteStyle.background)
        isClickable = true
        setUpControls()

        val coverFrame =
            FrameLayout(context).apply {
                val space = dp(24)
                setPadding(space, dp(8), space, dp(8))
                addView(cover, LayoutParams(MATCH, MATCH, Gravity.CENTER))
            }
        val content = LinearLayout(context)
        if (isLandscape) {
            content.addView(coverFrame, LinearLayout.LayoutParams(0, MATCH, 1f))
            content.addView(createControls(), LinearLayout.LayoutParams(0, MATCH, 1f))
        } else {
            content.orientation = LinearLayout.VERTICAL
            content.addView(createTopBar(), MATCH, WRAP)
            content.addView(coverFrame, LinearLayout.LayoutParams(MATCH, 0, 1f))
            content.addView(createControls(), MATCH, WRAP)
        }
        addView(content, MATCH, MATCH)
    }

    override fun onSwipe(direction: Swipe, startX: Float, startY: Float): Boolean {
        if (seekBar.contains(startX, startY)) return false
        when (direction) {
            Swipe.UP -> listener.onOpenQueue()
            Swipe.DOWN -> listener.onClosePlayer()
            Swipe.LEFT -> playbackManager.next()
            Swipe.RIGHT -> playbackManager.prev()
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(positionUpdater)
    }

    private fun createTopBar() =
        LinearLayout(context).apply {
            val close = context.iconButton(R.string.lbl_close_player)
            close.setImageResource(R.drawable.ic_down_24)
            close.setOnClickListener { listener.onClosePlayer() }
            val more = context.iconButton(R.string.lbl_more)
            more.setImageResource(R.drawable.ic_more_24)
            more.setOnClickListener { song?.let(listener::onSongMenu) }
            addView(close, dp(56), dp(48))
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(more, dp(56), dp(48))
        }

    private fun createControls() =
        LinearLayout(context).apply {
            val space = dp(24)
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            for (text in arrayOf(title, artist)) {
                text.setPadding(space, dp(3), space, dp(3))
                addView(text, MATCH, WRAP)
            }
            album.setPadding(space, dp(3), 0, dp(3))
            rating.gravity = Gravity.CENTER_VERTICAL
            rating.compoundDrawablePadding = dp(6)
            rating.setPadding(space, dp(12), space, dp(12))
            val albumRow =
                LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(album, LinearLayout.LayoutParams(0, WRAP, 1f))
                    addView(rating, WRAP, WRAP)
                }
            addView(albumRow, MATCH, WRAP)
            addView(seekBar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
            val times =
                LinearLayout(context).apply {
                    setPadding(space, 0, space, 0)
                    addView(elapsed, LinearLayout.LayoutParams(0, WRAP, 1f))
                    addView(duration, WRAP, WRAP)
                }
            addView(times, MATCH, WRAP)
            val buttons =
                LinearLayout(context).apply {
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    for (button in arrayOf(shuffle, previous, playPause, next, repeat)) {
                        addView(button, LinearLayout.LayoutParams(0, dp(72), 1f))
                    }
                }
            addView(buttons, MATCH, WRAP)
            val queue =
                context.text(15f, LiteStyle.text).apply {
                    setText(R.string.lbl_queue)
                    gravity = Gravity.CENTER_HORIZONTAL
                    val handle =
                        GradientDrawable().apply {
                            setSize(dp(32), dp(4))
                            cornerRadius = dp(2).toFloat()
                            setColor(LiteStyle.textDim)
                        }
                    setCompoundDrawablesWithIntrinsicBounds(null, handle, null, null)
                    compoundDrawablePadding = dp(8)
                    setPadding(0, dp(10), 0, dp(10))
                    addTouchFeedback()
                    setOnClickListener { listener.onOpenQueue() }
                }
            addView(queue, MATCH, WRAP)
        }

    private fun setUpControls() {
        playPause.scaleType = ImageView.ScaleType.FIT_CENTER
        playPause.setPadding(0, dp(8), 0, dp(8))
        previous.setImageResource(R.drawable.ic_skip_prev_40)
        next.setImageResource(R.drawable.ic_skip_next_40)
        shuffle.setOnClickListener { playbackManager.shuffled(!playbackManager.isShuffled) }
        shuffle.setOnLongClickListener {
            listener.onShuffleMenu()
            true
        }
        previous.setOnClickListener { playbackManager.prev() }
        previous.setOnLongClickListener {
            playbackManager.prevAlbum()
            true
        }
        playPause.setOnClickListener {
            playbackManager.playing(!playbackManager.progression.isPlaying)
        }
        next.setOnClickListener { playbackManager.next() }
        next.setOnLongClickListener {
            playbackManager.nextAlbum()
            true
        }
        repeat.setOnClickListener {
            playbackManager.repeatMode(playbackManager.repeatMode.increment())
        }
        album.addTouchFeedback()
        album.setOnClickListener { song?.let(listener::onOpenAlbum) }
        artist.addTouchFeedback()
        artist.setOnClickListener { song?.let(listener::onOpenArtist) }
        rating.addTouchFeedback()
        rating.setOnClickListener { song?.let(listener::onRate) }
        title.setOnLongClickListener {
            song?.let(listener::onSongMenu)
            true
        }

        seekBar.setPadding(dp(24), dp(10), dp(24), dp(10))
        seekBar.progressTintList = ColorStateList.valueOf(LiteStyle.accent)
        seekBar.thumbTintList = ColorStateList.valueOf(LiteStyle.accent)
        seekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    elapsed.text = progress.toLong().formatDurationMs(true)
                    if (!isSeeking) {
                        // Keyboards and accessibility services change the progress without a touch.
                        playbackManager.seekTo(progress.toLong())
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar) {
                    isSeeking = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    isSeeking = false
                    playbackManager.seekTo(bar.progress.toLong())
                }
            },
        )
    }

    fun update() {
        val song = playbackManager.currentSong
        if (song != null && song != this.song) {
            val isSameCover = song.mainCover != null && song.mainCover == this.song?.mainCover
            this.song = song
            title.text = song.name.resolve(context)
            artist.text = song.artists.resolveNames(context)
            album.text = song.album.name.resolve(context)
            duration.text = song.durationMs.formatDurationMs(false)
            seekBar.max = song.durationMs.toInt()
            updateRating()
            if (!isSameCover) updateCover(song)
        }
        shuffle.setState(
            if (playbackManager.isShuffled) R.drawable.ic_shuffle_on_24
            else R.drawable.ic_shuffle_off_24,
            playbackManager.isShuffled,
        )
        updateRepeatMode()
        updateProgression()
        prepareNextCover()
    }

    fun updateRating() {
        val value = song?.let(ratings::value).orEmpty()
        val color = if (value.isEmpty()) LiteStyle.text else LiteStyle.accent
        rating.text = value
        rating.setTextColor(color)
        rating.compoundDrawableTintList = ColorStateList.valueOf(color)
        rating.setCompoundDrawablesRelativeWithIntrinsicBounds(
            0,
            0,
            if (value.isEmpty()) R.drawable.ic_star_off_24 else R.drawable.ic_star_on_24,
            0,
        )
        rating.contentDescription = "${context.getString(R.string.lbl_rate)} $value"
    }

    fun updateRepeatMode() {
        val mode = playbackManager.repeatMode
        repeat.setState(mode.icon, mode.icon != R.drawable.ic_repeat_off_24)
    }

    fun updateProgression() {
        playPause.setImageResource(
            if (playbackManager.progression.isPlaying) R.drawable.ic_pause_24
            else R.drawable.ic_play_24,
        )
        updatePosition()
    }

    private fun updatePosition() {
        removeCallbacks(positionUpdater)
        if (!isSeeking) {
            val position =
                playbackManager.progression
                    .calculateElapsedPositionMs()
                    .coerceIn(0L, seekBar.max.toLong())
            seekBar.progress = position.toInt()
            val text = position.formatDurationMs(true)
            if (elapsed.text != text) elapsed.text = text
        }
        if (isActive && playbackManager.progression.isPlaying) {
            postDelayed(positionUpdater, POSITION_INTERVAL_MS)
        }
    }

    private fun updateCover(song: Song) {
        coverJob?.cancel()
        val songCover = song.mainCover
        val cached = songCover?.let {
            covers.cached(it, coverSize) ?: covers.cached(it, covers.tileSize)
        }
        cover.setCover(cached)
        if (songCover != null) {
            coverJob = covers.load(songCover, coverSize, cover::setCover)
        }
    }

    private fun prepareNextCover() {
        nextCoverJob?.cancel()
        val nextCover =
            playbackManager.queue.getOrNull(playbackManager.index + 1)?.mainCover ?: return
        if (nextCover != song?.mainCover && covers.cached(nextCover, coverSize) == null) {
            nextCoverJob = covers.load(nextCover, coverSize) {}
        }
    }

    private fun ImageView.setState(icon: Int, isEnabled: Boolean) {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(if (isEnabled) LiteStyle.accent else LiteStyle.text)
    }

    private fun View.contains(x: Float, y: Float): Boolean {
        val own = IntArray(2)
        val parent = IntArray(2)
        getLocationInWindow(own)
        this@LitePlayerView.getLocationInWindow(parent)
        val left = own[0] - parent[0]
        val top = own[1] - parent[1]
        return x >= left && x < left + width && y >= top && y < top + height
    }

    private companion object {
        const val POSITION_INTERVAL_MS = 500L
    }
}
